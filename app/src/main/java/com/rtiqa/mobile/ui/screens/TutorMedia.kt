package com.rtiqa.mobile.ui.screens

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.speech.tts.TextToSpeech
import android.util.Base64
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import java.io.ByteArrayOutputStream
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal class TutorPhoto(val preview: Bitmap, val jpeg: String)

internal suspend fun prepareTutorPhoto(context: Context, uri: Uri): TutorPhoto = withContext(Dispatchers.IO) {
    require(uri.scheme == "content")
    val resolver = context.contentResolver
    // Take a single bounded snapshot so the provider cannot swap files between probing and decoding.
    val source = checkNotNull(resolver.openInputStream(uri)).use { input ->
        val buffer = ByteArray(16384)
        val output = ByteArrayOutputStream()
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            require(count > 0 && output.size() + count <= 10_000_000)
            output.write(buffer, 0, count)
        }
        output.toByteArray()
    }
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(source, 0, source.size, options)
    require(options.outWidth in 1..16000 && options.outHeight in 1..16000)
    options.inJustDecodeBounds = false
    options.inSampleSize = 1
    while (maxOf(options.outWidth, options.outHeight) > 1280 * options.inSampleSize) options.inSampleSize *= 2
    val bitmap = checkNotNull(BitmapFactory.decodeByteArray(source, 0, source.size, options))
    val bytes = ByteArrayOutputStream()
    for (quality in listOf(86, 70, 52, 35)) {
        bytes.reset()
        check(bitmap.compress(Bitmap.CompressFormat.JPEG, quality, bytes))
        if (bytes.size() <= 255_000) break
    }
    require(bytes.size() in 1..255_000)
    TutorPhoto(Bitmap.createScaledBitmap(bitmap, 92, 92, true),
        Base64.encodeToString(bytes.toByteArray(), Base64.NO_WRAP))
}

/** No fallback to a network TTS voice. Stop audio on backgrounding and when the owner changes. */
@Composable
internal fun rememberTutorReader(arabic: Boolean, unavailable: () -> Unit): (String) -> Unit {
    val context = LocalContext.current.applicationContext
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var ready by remember(arabic) { mutableStateOf(false) }
    var engine by remember(arabic) { mutableStateOf<TextToSpeech?>(null) }
    DisposableEffect(lifecycle, arabic) {
        val speaker = runCatching {
            TextToSpeech(context) { status -> ready = status == TextToSpeech.SUCCESS }
        }.getOrNull()
        engine = speaker
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) speaker?.stop()
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            speaker?.stop()
            speaker?.shutdown()
        }
    }
    return { text ->
        val ok = runCatching {
            val tts = checkNotNull(engine)
            if (tts.isSpeaking) {
                tts.stop()
            } else {
                check(ready)
                val language = if (arabic) "ar" else Locale.ENGLISH.language
                val voice = tts.voices.orEmpty().first { it.locale.language == language && !it.isNetworkConnectionRequired }
                check(tts.setVoice(voice) == TextToSpeech.SUCCESS)
                text.chunked(3000).forEachIndexed { index, part ->
                    val mode = if (index == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
                    check(tts.speak(part, mode, null, "tutor-$index") == TextToSpeech.SUCCESS)
                }
            }
        }.isSuccess
        if (!ok) unavailable()
    }
}
