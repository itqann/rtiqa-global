package com.rtiqa.mobile.ui.games.garden

import android.content.Context
import android.media.AudioAttributes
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
import java.util.Locale

internal data class SpeechPart(val phrase: String, val arabic: Boolean, val slow: Boolean = false)

/** One offline engine. Sequential utterances allow a pause and a language change between models. */
internal class GardenVoice(private val context: Context) {
    private val handler = Handler(Looper.getMainLooper())
    private var engine: TextToSpeech? = null
    private var ready = false
    private var generation = 0
    private var utterance = 0L
    private var pending = emptyList<SpeechPart>()
    private var finished: (() -> Unit)? = null
    var unavailable by mutableStateOf(false)
        private set
    var speaking by mutableStateOf(false)
        private set
    var slowSpeech = false

    fun read(phrase: String, arabic: Boolean, slow: Boolean = false, onFinished: (() -> Unit)? = null) =
        readSeries(listOf(SpeechPart(phrase, arabic, slow)), onFinished)

    fun readSeries(parts: List<SpeechPart>, onFinished: (() -> Unit)? = null) {
        stop()
        pending = parts.filter { it.phrase.isNotBlank() }
        if (pending.isEmpty()) return
        finished = onFinished
        unavailable = false
        speaking = true
        if (ready) {
            playNext()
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
                    try {
                        engine?.setAudioAttributes(AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build())
                        val listenerStatus = engine?.setOnUtteranceProgressListener(object : android.speech.tts.UtteranceProgressListener() {
                            override fun onStart(utteranceId: String?) = Unit
                            override fun onDone(utteranceId: String?) {
                                handler.post {
                                    if (request != generation || utteranceId != utterance.toString()) return@post
                                    // A short audible boundary prevents two language models running together.
                                    handler.postDelayed({
                                        if (request == generation && utteranceId == utterance.toString()) playNext()
                                    }, 220L)
                                }
                            }
                            @Deprecated("Legacy TTS callback")
                            override fun onError(utteranceId: String?) {
                                handler.post {
                                    if (request == generation && utteranceId == utterance.toString()) fail()
                                }
                            }
                        })
                        if (listenerStatus != TextToSpeech.SUCCESS) fail() else playNext()
                    } catch (_: RuntimeException) { fail() }
                }
            }
            handler.postDelayed({ if (generation == request && !ready) fail() }, 6000L)
        } catch (_: RuntimeException) { fail() }
    }

    private fun playNext() {
        val part = pending.firstOrNull()
        if (part == null) {
            speaking = false
            val callback = finished
            finished = null
            callback?.invoke()
            return
        }
        pending = pending.drop(1)
        val language = if (part.arabic) "ar" else "en"
        val id = (++utterance).toString()
        val tts = engine
        try {
            // Never pay for or transmit learner content to a cloud voice.
            val voice = tts?.voices.orEmpty().filter {
                it.locale.language == language && !it.isNetworkConnectionRequired &&
                    TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features.orEmpty()
            }.sortedWith(compareByDescending<android.speech.tts.Voice> { it.quality }
                .thenByDescending { it.locale == Locale.getDefault() }
                .thenBy { it.latency }.thenBy { it.name }).firstOrNull()
            if (tts == null || voice == null || tts.setVoice(voice) != TextToSpeech.SUCCESS ||
                tts.setPitch(1f) != TextToSpeech.SUCCESS ||
                tts.setSpeechRate(if (part.slow || slowSpeech) .78f else .95f) != TextToSpeech.SUCCESS ||
                tts.speak(part.phrase, TextToSpeech.QUEUE_FLUSH, null, id) != TextToSpeech.SUCCESS
            ) fail()
            else {
                val request = generation
                // Broken engines must not leave the screen permanently in a speaking state.
                handler.postDelayed({
                    if (request == generation && id == utterance.toString() && speaking) fail()
                }, (12000L + part.phrase.length * 150L).coerceAtMost(90000L))
            }
        } catch (_: RuntimeException) { fail() }
    }

    fun stop() {
        utterance++
        pending = emptyList()
        finished = null
        speaking = false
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
    label: String? = null, slow: Boolean = false, onFinished: (() -> Unit)? = null) {
    val player = LocalGardenVoice.current
    val text = LocalGardenText.current
    TextButton(onClick = { player.read(phrase, arabic, slow, onFinished) }, modifier = Modifier.testTag(tag)) {
        Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = null)
        Spacer(Modifier.width(6.dp))
        Text(label ?: text.getString(R.string.garden_listen))
    }
    if (player.unavailable && tag == "garden_listen") {
        Text(text.getString(R.string.garden_voice_missing), textAlign = TextAlign.Center,
            modifier = Modifier.testTag("garden_no_voice"))
    }
}
