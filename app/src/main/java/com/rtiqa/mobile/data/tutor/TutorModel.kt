package com.rtiqa.mobile.data.tutor

import android.content.Context
import android.net.Uri
import com.rtiqa.core.ai.StudyPrompt
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

enum class PackIssue { INCOMPATIBLE, FILE, STORAGE, MEMORY, TRANSFER, INFERENCE }
data class PackState(
    val installed: Boolean = false,
    val partial: Boolean = false,
    val percent: Int? = null,
    val issue: PackIssue? = null
)

interface TutorModel {
    val status: StateFlow<PackState>
    suspend fun install(source: Uri?)
    suspend fun remove()
    suspend fun answer(prompt: StudyPrompt, arabic: Boolean): String?
}

internal class PhoneTutorModel(context: Context) : TutorModel {
    private val app = context.applicationContext
    private val supported = modelSupported(app)
    private val weights = TutorWeights(app.noBackupFilesDir)
    private val mutable = MutableStateFlow(snapshot())
    override val status = mutable.asStateFlow()

    private fun snapshot(issue: PackIssue? = null) = PackState(
        installed = weights.installed.isFile && supported && issue != PackIssue.FILE,
        partial = weights.downloaded > 0,
        issue = if (supported) issue else PackIssue.INCOMPATIBLE
    )

    private suspend fun manage(operation: suspend () -> Unit) = withContext(Dispatchers.IO) {
        lock.withLock {
            var issue: PackIssue? = null
            try {
                mutable.value = snapshot().copy(percent = 0)
                operation()
            } catch (e: CancellationException) { throw e }
              catch (_: WrongModel) { issue = PackIssue.FILE }
              catch (_: NoStorage) { issue = PackIssue.STORAGE }
              catch (_: Exception) { issue = PackIssue.TRANSFER }
            finally { mutable.value = snapshot(issue) }
        }
    }

    override suspend fun install(source: Uri?) {
        if (!supported) return
        manage {
            fun progress(bytes: Long) {
                val percent = (100 * bytes / MODEL_BYTES).coerceAtMost(99L).toInt()
                if (mutable.value.percent != percent) mutable.value = mutable.value.copy(percent = percent)
            }
            if (source == null) weights.download(::progress)
            else {
                if (source.scheme != "content") throw WrongModel()
                val input = app.contentResolver.openInputStream(source) ?: throw WrongModel()
                input.use { weights.importFile(it, ::progress) }
            }
        }
    }

    override suspend fun remove() = manage { weights.erase() }

    override suspend fun answer(prompt: StudyPrompt, arabic: Boolean): String? = lock.withLock {
        if (!supported || !weights.installed.isFile) return@withLock null
        try {
            val result = app.inferOnPhone(prompt, arabic)
            mutable.value = snapshot(if (result == null) PackIssue.INFERENCE else null)
            result
        } catch (e: CancellationException) { throw e }
          catch (_: InsufficientMemory) { mutable.value = snapshot(PackIssue.MEMORY); null }
          catch (_: WrongModel) { mutable.value = snapshot(PackIssue.FILE).copy(installed = false); null }
          catch (_: Exception) { mutable.value = snapshot(PackIssue.INFERENCE); null }
    }

    private companion object { val lock = Mutex() }
}
