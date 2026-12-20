package com.rtiqa.mobile.ui.screens

import android.speech.tts.TextToSpeech
import android.speech.tts.Voice
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

internal fun installedTutorVoice(voices: Set<Voice>, language: String): Voice? =
    voices.filter {
        it.locale.language == language && !it.isNetworkConnectionRequired &&
            TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features.orEmpty()
    }.maxByOrNull { it.quality }

/** Keep only the latest request while the engine initializes. Empty text stops playback. */
@Composable
internal fun rememberTutorReader(
    arabic: Boolean, interrupt: Boolean = false, unavailable: () -> Unit
): (String) -> Unit {
    val context = LocalContext.current.applicationContext
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var status by remember(arabic, lifecycle) { mutableStateOf<Int?>(null) }
    var engine by remember(arabic, lifecycle) { mutableStateOf<TextToSpeech?>(null) }
    var queued by remember(arabic, lifecycle) { mutableStateOf<String?>(null) }
    val onUnavailable by rememberUpdatedState(unavailable)
    DisposableEffect(lifecycle, arabic) {
        val speaker = runCatching { TextToSpeech(context) { status = it } }.getOrNull()
        engine = speaker
        if (speaker == null) status = TextToSpeech.ERROR
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                queued = null
                speaker?.stop()
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            speaker?.stop()
            speaker?.shutdown()
        }
    }
    LaunchedEffect(queued, status, engine) {
        val text = queued ?: return@LaunchedEffect
        val initialized = status ?: return@LaunchedEffect
        queued = null
        if (!lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return@LaunchedEffect
        val ok = runCatching {
            val tts = checkNotNull(engine)
            check(initialized == TextToSpeech.SUCCESS)
            if (!interrupt && tts.isSpeaking) {
                tts.stop()
            } else {
                val language = if (arabic) "ar" else "en"
                val voice = checkNotNull(installedTutorVoice(tts.voices.orEmpty(), language))
                check(tts.setVoice(voice) == TextToSpeech.SUCCESS)
                text.chunked(3000).forEachIndexed { index, part ->
                    val mode = if (index == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
                    check(tts.speak(part, mode, null, "tutor-$index") == TextToSpeech.SUCCESS)
                }
            }
        }.isSuccess
        if (!ok) onUnavailable()
    }
    return { text ->
        if (text.isBlank()) {
            queued = null
            engine?.stop()
        } else queued = text
    }
}
