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

/** Bind only on a tap. Never fall back to a different language or a network voice. */
private class GardenVoice(private val context: Context, private val language: String) {
    private var engine: TextToSpeech? = null
    var unavailable by mutableStateOf(false)
        private set
    var loading by mutableStateOf(false)
        private set
    private var generation = 0

    fun read(phrase: String) {
        unavailable = false
        if (loading) return
        engine?.let {
            say(it, phrase)
            return
        }
        loading = true
        val request = ++generation
        try {
            engine = TextToSpeech(context) { status ->
                Handler(Looper.getMainLooper()).post {
                    if (request != generation) return@post
                    loading = false
                    val ready = engine
                    if (status == TextToSpeech.SUCCESS && ready != null) say(ready, phrase)
                    else fail()
                }
            }
        } catch (_: RuntimeException) {
            fail()
        }
    }

    private fun say(tts: TextToSpeech, phrase: String) {
        try {
            val voice = tts.voices.orEmpty().filter {
                it.locale.language == language && !it.isNetworkConnectionRequired &&
                    TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features.orEmpty()
            }.maxByOrNull { it.quality }
            if (voice == null || tts.setVoice(voice) != TextToSpeech.SUCCESS ||
                tts.speak(phrase, TextToSpeech.QUEUE_FLUSH, null, "garden") != TextToSpeech.SUCCESS
            ) fail()
        } catch (_: RuntimeException) {
            fail()
        }
    }

    private fun fail() {
        unavailable = true
        close()
    }

    fun close() {
        generation++
        loading = false
        engine?.stop()
        engine?.shutdown()
        engine = null
    }
}

@Composable
internal fun ListenButton(phrase: String, arabic: Boolean, tag: String = "garden_listen", label: String? = null) {
    val context = LocalContext.current.applicationContext
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val player = remember(context, arabic) { GardenVoice(context, if (arabic) "ar" else "en") }
    val text = LocalGardenText.current
    DisposableEffect(lifecycle, player) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_STOP) player.close() }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            player.close()
        }
    }
    TextButton(onClick = { player.read(phrase) }, enabled = !player.loading,
        modifier = Modifier.testTag(tag)) {
        Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = null)
        Spacer(Modifier.width(6.dp))
        Text(label ?: text.getString(R.string.garden_listen))
    }
    if (player.unavailable) {
        Text(text.getString(R.string.garden_voice_missing), textAlign = TextAlign.Center,
            modifier = Modifier.testTag("garden_no_voice"))
    }
}
