package com.rtiqa.mobile.ui.games.garden

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.rtiqa.mobile.R

/** One engine for the screen, including when instruction and exercise languages differ. */
internal class GardenVoice(private val context: Context) {
    private val handler = Handler(Looper.getMainLooper())
    private var engine: TextToSpeech? = null
    private var ready = false
    private var generation = 0
    private var utterance = 0L
    private var pending: (() -> Unit)? = null
    var unavailable by mutableStateOf(false)
        private set

    fun read(phrase: String, arabic: Boolean, slow: Boolean = false) {
        val language = if (arabic) "ar" else "en"
        unavailable = false
        val id = (++utterance).toString()
        pending = {
            val tts = engine
            try {
                val voice = tts?.voices.orEmpty().filter {
                    it.locale.language == language && !it.isNetworkConnectionRequired &&
                        TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features.orEmpty()
                }.maxByOrNull { it.quality }
                if (tts == null || voice == null || tts.setVoice(voice) != TextToSpeech.SUCCESS ||
                    tts.setSpeechRate(if (slow) .68f else .9f) != TextToSpeech.SUCCESS ||
                    tts.speak(phrase, TextToSpeech.QUEUE_FLUSH, null, id) != TextToSpeech.SUCCESS
                ) fail()
            } catch (_: RuntimeException) { fail() }
        }
        if (ready) {
            flush()
            return
        }
        if (engine != null) return
        val request = ++generation
        try {
            engine = TextToSpeech(context) { status ->
                handler.post {
                    if (request != generation) return@post
                    if (status != TextToSpeech.SUCCESS) {
                        fail()
                        return@post
                    }
                    ready = true
                    engine?.setOnUtteranceProgressListener(object : android.speech.tts.UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) = Unit
                        override fun onDone(utteranceId: String?) = Unit
                        @Deprecated("Legacy TTS callback")
                        override fun onError(utteranceId: String?) {
                            handler.post {
                                if (request == generation && utteranceId == utterance.toString()) fail()
                            }
                        }
                    })
                    flush()
                }
            }
            handler.postDelayed({ if (generation == request && !ready) fail() }, 6000L)
        } catch (_: RuntimeException) { fail() }
    }

    private fun flush() {
        val play = pending
        pending = null
        play?.invoke()
    }

    fun stop() {
        utterance++
        pending = null
        runCatching { engine?.stop() }
    }

    private fun fail() {
        unavailable = true
        close()
    }

    fun close() {
        generation++
        ready = false
        stop()
        runCatching { engine?.shutdown() }
        engine = null
    }
}

internal val LocalGardenVoice = staticCompositionLocalOf<GardenVoice> { error("Missing garden voice") }

@Composable
internal fun rememberGardenVoice(): GardenVoice {
    val context = LocalContext.current.applicationContext
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val player = remember(context) { GardenVoice(context) }
    DisposableEffect(lifecycle, player) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_STOP) player.close() }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            player.close()
        }
    }
    return player
}

@Composable
internal fun ListenButton(phrase: String, arabic: Boolean, tag: String = "garden_listen",
    label: String? = null, slow: Boolean = false) {
    val player = LocalGardenVoice.current
    val text = LocalGardenText.current
    TextButton(onClick = { player.read(phrase, arabic, slow) }, modifier = Modifier.testTag(tag)) {
        Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = null)
        Spacer(Modifier.width(6.dp))
        Text(label ?: text.getString(R.string.garden_listen))
    }
    if (player.unavailable && tag == "garden_listen") {
        Text(text.getString(R.string.garden_voice_missing), textAlign = TextAlign.Center,
            modifier = Modifier.testTag("garden_no_voice"))
    }
}
