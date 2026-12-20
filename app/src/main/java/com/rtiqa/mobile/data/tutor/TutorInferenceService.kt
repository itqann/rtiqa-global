package com.rtiqa.mobile.data.tutor

import android.app.ActivityManager
import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.*
import com.rtiqa.core.ai.StudyGeneration
import com.rtiqa.core.ai.StudyPrompt
import dev.ffmpegkit.llama.Llama
import dev.ffmpegkit.llama.LlamaConfig
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private const val QUESTION = 1
private const val ANSWER = 2
private const val MEMORY = 3
private const val DAMAGED = 4
private const val FAILED = 5
internal class InsufficientMemory : Exception()

private fun memory(context: Context) = ActivityManager.MemoryInfo().also {
    context.getSystemService(ActivityManager::class.java)?.getMemoryInfo(it)
}

internal fun modelSupported(context: Context): Boolean =
    android.os.Process.is64Bit() && "arm64-v8a" in Build.SUPPORTED_ABIS &&
        memory(context).totalMem >= 2700L * 1024 * 1024

/** Private bound service in :tutor. Native load failures cannot bring down the chat process. */
class TutorInferenceService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val incoming = Messenger(Handler(Looper.getMainLooper()) { message ->
        val target = message.replyTo
        if (message.what != QUESTION || target == null) return@Handler true
        val text = message.data.getString("question") ?: return@Handler true
        val instruction = message.data.getString("instruction") ?: return@Handler true
        val ar = message.data.getBoolean("ar")
        scope.launch {
            val response = try {
                val output = lock.withLock { infer(text, instruction, ar) }
                if (output == null) Message.obtain(null, FAILED)
                else Message.obtain(null, ANSWER).apply { data = Bundle().apply { putString("answer", output) } }
            } catch (e: CancellationException) {
                throw e
            } catch (_: WrongModel) {
                Message.obtain(null, DAMAGED)
            } catch (_: InsufficientMemory) {
                Message.obtain(null, MEMORY)
            } catch (_: LinkageError) {
                Message.obtain(null, FAILED)
            } catch (_: Exception) {
                Message.obtain(null, FAILED)
            }
            ensureActive()
            try { target.send(response) } catch (_: RemoteException) { /* The caller has gone away. */ }
        }
        true
    })

    private suspend fun infer(text: String, instruction: String, ar: Boolean): String? {
        if (!modelSupported(this) || (text + instruction).toByteArray().size > 1600) return null
        val info = memory(this)
        if (info.lowMemory || info.availMem < info.threshold + 950L * 1024 * 1024) throw InsufficientMemory()
        val weights = TutorWeights(noBackupFilesDir)
        weights.verify()
        currentCoroutineContext().ensureActive()
        val settings = LlamaConfig(contextSize = 2048, threads = Runtime.getRuntime().availableProcessors().coerceIn(1, 4),
            gpuLayers = 0, temperature = 0.7f, topP = 0.8f, topK = 20, seed = 37)
        // Acquire and release on the same side of the cancellation boundary. Never reuse a student's context.
        val model = withContext(NonCancellable) { Llama.loadModel(weights.installed.absolutePath, settings) }
        try {
            currentCoroutineContext().ensureActive()
            val output = Llama.complete(model, text, instruction, StudyGeneration.MAX_TOKENS)
            return StudyGeneration.visibleAnswer(output.text, output.tokensGenerated, ar)
        } finally {
            Llama.releaseModel(model)
        }
    }

    override fun onBind(intent: Intent): IBinder = incoming.binder
    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private companion object { val lock = Mutex() }
}

/** A single-use reply channel prevents late results from crossing turns or owners. */
internal suspend fun Context.inferOnPhone(prompt: StudyPrompt, ar: Boolean): String? = withTimeoutOrNull(90_000L) {
    val result = CompletableDeferred<String?>()
    val receive = Messenger(Handler(Looper.getMainLooper()) { msg ->
        when (msg.what) {
            ANSWER -> result.complete(msg.data.getString("answer"))
            MEMORY -> result.completeExceptionally(InsufficientMemory())
            DAMAGED -> result.completeExceptionally(WrongModel())
            else -> result.complete(null)
        }
        true
    })
    val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, service: IBinder) {
            if (!result.isActive) return
            val request = Message.obtain(null, QUESTION).apply {
                data = Bundle().apply {
                    putString("question", prompt.question)
                    putString("instruction", prompt.instruction)
                    putBoolean("ar", ar)
                }
                replyTo = receive
            }
            try { Messenger(service).send(request) } catch (_: RemoteException) { result.complete(null) }
        }
        override fun onServiceDisconnected(name: ComponentName) { result.complete(null) }
        override fun onBindingDied(name: ComponentName) { result.complete(null) }
        override fun onNullBinding(name: ComponentName) { result.complete(null) }
    }
    val intent = Intent(this@inferOnPhone, TutorInferenceService::class.java)
    if (!bindService(intent, connection, Context.BIND_AUTO_CREATE)) return@withTimeoutOrNull null
    try { result.await() }
    finally {
        result.cancel()
        unbindService(connection)
    }
}
