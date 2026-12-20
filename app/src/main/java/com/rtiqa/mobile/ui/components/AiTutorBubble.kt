package com.rtiqa.mobile.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@Composable
fun AiTutorBubble(
    text: String, user: Boolean, arabic: Boolean,
    cloud: Boolean = false, speak: ((String) -> Unit)? = null, generated: Boolean = false
) {
    val colors = MaterialTheme.colorScheme
    Box(Modifier.fillMaxWidth(), contentAlignment = if (user) Alignment.CenterEnd else Alignment.CenterStart) {
        Surface(
            modifier = Modifier.fillMaxWidth(if (user) 0.86f else 0.96f),
            shape = RoundedCornerShape(18.dp, 18.dp, if (user) 4.dp else 18.dp, if (user) 18.dp else 4.dp),
            color = if (user) colors.primary else colors.surfaceContainerLow,
            contentColor = if (user) colors.onPrimary else colors.onSurface
        ) {
            Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                if (!user) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val source = if (generated) (if (arabic) "نموذج على الجهاز" else "On-device model")
                            else if (cloud) (if (arabic) "من الخادم" else "From server")
                            else if (arabic) "على الجهاز" else "On device"
                        Text(if (arabic) "رتقاء · $source" else "Rtiqa · $source",
                            Modifier.weight(1f), style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold, color = colors.primary)
                        if (speak != null) IconButton(onClick = { speak(text) }) {
                            Icon(Icons.AutoMirrored.Filled.VolumeUp, if (arabic) "قراءة الرد أو إيقافه" else "Read or stop")
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                }
                SelectionContainer { Text(text, style = MaterialTheme.typography.bodyLarge) }
                if (generated) Text(
                    if (arabic) "قد يخطئ النموذج. راجع الشرح مع كتابك أو معلّمك." else "The model can make mistakes. Check with your textbook or teacher.",
                    Modifier.padding(top = 8.dp), style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant
                )
            }
        }
    }
}
