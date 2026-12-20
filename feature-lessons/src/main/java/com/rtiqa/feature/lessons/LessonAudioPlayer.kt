package com.rtiqa.feature.lessons

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.rtiqa.core.design.tokens.RdsIcons
import kotlinx.coroutines.delay

/**
 * Real lesson audio player backed by AndroidX Media3 / ExoPlayer.
 * Validates URL schemes strictly and reports real playback position in seconds for resume sync.
 */
@Composable
fun LessonAudioPlayer(
    audioUrl: String?,
    modifier: Modifier = Modifier,
    title: String = "مقطع صوتي مصاحب للدرس",
    isArabic: Boolean = true,
    initialPositionSeconds: Int = 0,
    onPositionChanged: ((Int) -> Unit)? = null
) {
    if (!isSafeHttpUrl(audioUrl)) return
    val safeUrl = audioUrl!!.trim()

    val context = LocalContext.current
    var isPlaying by remember { mutableStateOf(false) }
    var isLoading by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var positionMs by remember { mutableLongStateOf(initialPositionSeconds.coerceAtLeast(0) * 1000L) }
    var durationMs by remember { mutableLongStateOf(0L) }

    val exoPlayer = remember(safeUrl) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(safeUrl))
            if (initialPositionSeconds > 0) {
                seekTo(initialPositionSeconds * 1000L)
            }
            prepare()
            playWhenReady = false
        }
    }

    LaunchedEffect(exoPlayer, isPlaying) {
        while (isPlaying) {
            positionMs = exoPlayer.currentPosition.coerceAtLeast(0L)
            durationMs = exoPlayer.duration.takeIf { it > 0L } ?: durationMs
            delay(500L)
        }
    }

    LaunchedEffect(exoPlayer, isPlaying) {
        if (!isPlaying && onPositionChanged != null) {
            val seconds = (exoPlayer.currentPosition.coerceAtLeast(0L) / 1000L).toInt()
            if (seconds > 0) onPositionChanged(seconds)
        }
    }

    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                when (playbackState) {
                    Player.STATE_BUFFERING -> {
                        isLoading = true
                        errorMessage = null
                    }
                    Player.STATE_READY -> {
                        isLoading = false
                        errorMessage = null
                        durationMs = exoPlayer.duration.takeIf { it > 0L } ?: 0L
                    }
                    Player.STATE_ENDED -> {
                        isPlaying = false
                        isLoading = false
                        positionMs = 0L
                        exoPlayer.seekTo(0)
                        exoPlayer.pause()
                    }
                    Player.STATE_IDLE -> {
                        isLoading = false
                    }
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                isLoading = false
                isPlaying = false
                errorMessage = if (isArabic) "تعذر تشغيل المقطع الصوتي" else "Unable to play audio"
            }
        }

        exoPlayer.addListener(listener)

        onDispose {
            val finalSec = (exoPlayer.currentPosition.coerceAtLeast(0L) / 1000L).toInt()
            if (finalSec > 0) {
                onPositionChanged?.invoke(finalSec)
            }
            exoPlayer.removeListener(listener)
            exoPlayer.stop()
            exoPlayer.release()
        }
    }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp)
            .testTag("lesson_audio_player"),
        colors = CardDefaults.cardColors(
            containerColor = if (errorMessage != null) {
                MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f)
            } else {
                MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.45f)
            }
        ),
        shape = RoundedCornerShape(14.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = {
                        when {
                            errorMessage != null -> {
                                errorMessage = null
                                isLoading = true
                                exoPlayer.prepare()
                                exoPlayer.play()
                            }
                            isPlaying -> exoPlayer.pause()
                            else -> exoPlayer.play()
                        }
                    },
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(
                            if (errorMessage != null) MaterialTheme.colorScheme.error
                            else MaterialTheme.colorScheme.tertiary
                        )
                        .testTag("audio_play_pause_button")
                ) {
                    when {
                        isLoading -> CircularProgressIndicator(
                            modifier = Modifier.size(22.dp),
                            strokeWidth = 2.5.dp,
                            color = MaterialTheme.colorScheme.onTertiary
                        )
                        errorMessage != null -> Icon(
                            imageVector = RdsIcons.Refresh,
                            contentDescription = if (isArabic) "إعادة المحاولة" else "Retry",
                            tint = MaterialTheme.colorScheme.onError,
                            modifier = Modifier.size(24.dp)
                        )
                        isPlaying -> Icon(
                            imageVector = RdsIcons.Pause,
                            contentDescription = if (isArabic) "إيقاف مؤقت" else "Pause",
                            tint = MaterialTheme.colorScheme.onTertiary,
                            modifier = Modifier.size(24.dp)
                        )
                        else -> Icon(
                            imageVector = RdsIcons.Play,
                            contentDescription = if (isArabic) "تشغيل المقطع الصوتي" else "Play audio",
                            tint = MaterialTheme.colorScheme.onTertiary,
                            modifier = Modifier.size(26.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.width(12.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = if (errorMessage != null) MaterialTheme.colorScheme.onErrorContainer
                        else MaterialTheme.colorScheme.onTertiaryContainer
                    )

                    val statusText = when {
                        errorMessage != null -> errorMessage!!
                        isLoading -> if (isArabic) "جاري تحميل المقطع الصوتي..." else "Loading audio..."
                        isPlaying -> if (isArabic) "جاري الاستماع الآن" else "Playing now"
                        durationMs > 0L -> "${formatAudioTime(positionMs)} / ${formatAudioTime(durationMs)}"
                        else -> if (isArabic) "متاح للاستماع • انقر للتشغيل" else "Ready to play"
                    }

                    Text(
                        text = statusText,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (errorMessage != null) MaterialTheme.colorScheme.error
                        else MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.85f)
                    )
                }
            }

            if (durationMs > 0L) {
                Spacer(modifier = Modifier.height(6.dp))
                Slider(
                    value = (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f),
                    onValueChange = { fraction ->
                        val target = (fraction * durationMs).toLong()
                        positionMs = target
                        exoPlayer.seekTo(target)
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("audio_seek_slider")
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = formatAudioTime(positionMs),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onTertiaryContainer
                    )
                    Text(
                        text = formatAudioTime(durationMs),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onTertiaryContainer
                    )
                }
            }
        }
    }
}

private fun formatAudioTime(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val mins = totalSec / 60L
    val secs = totalSec % 60L
    return "%02d:%02d".format(mins, secs)
}
