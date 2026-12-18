package com.rtiqa.mobile.ui.games

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun GamePlayTopBar(
    title: String,
    difficulty: GameDifficulty,
    ageGroup: AgeGroup,
    isArabic: Boolean,
    streak: Int,
    timerText: String?,
    isWarningTime: Boolean = false,
    onBack: () -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier.testTag("game_back_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = if (isArabic) "رجوع" else "Back"
                )
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = title,
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = if (isArabic) {
                        "${difficulty.displayNameAr} • ${ageGroup.displayNameAr} (${ageGroup.ageRangeLabel})"
                    } else {
                        "${difficulty.displayNameEn} • ${ageGroup.displayNameEn} (${ageGroup.ageRangeLabel})"
                    },
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (streak >= 2) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = Color(0xFFF59E0B).copy(alpha = 0.16f)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.LocalFireDepartment,
                                contentDescription = null,
                                tint = Color(0xFFF59E0B),
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(2.dp))
                            Text(
                                text = "${streak}x",
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp,
                                color = Color(0xFFD97706)
                            )
                        }
                    }
                }
                if (timerText != null) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (isWarningTime) Color(0xFFEF4444).copy(alpha = 0.15f)
                        else MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.Timer,
                                contentDescription = if (isArabic) "الوقت" else "Timer",
                                tint = if (isWarningTime) Color(0xFFEF4444) else MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = timerText,
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp,
                                color = if (isWarningTime) Color(0xFFEF4444) else MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun GameVerifiedResultCard(
    submissionResult: GameSubmissionResult?,
    isArabic: Boolean,
    gameType: GameType,
    onPlayAgain: () -> Unit,
    onReturnToHub: () -> Unit,
    memoryDetails: String? = null,
    onRetrySave: (() -> Unit)? = null
) {
    AnimatedVisibility(visible = true, enter = fadeIn()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(top = 12.dp, bottom = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("game_result_card_${gameType.name}"),
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
            ) {
                if (submissionResult == null) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        CircularProgressIndicator()
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = if (isArabic) "جارٍ التحقق من النتيجة وحفظها..." else "Verifying and saving round...",
                            fontWeight = FontWeight.Medium
                        )
                        if (onRetrySave != null) {
                            Spacer(modifier = Modifier.height(10.dp))
                            OutlinedButton(onClick = onRetrySave) {
                                Text(if (isArabic) "إعادة محاولة الحفظ" else "Retry saving")
                            }
                        }
                    }
                } else {
                    val rec = submissionResult.record
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(
                                    Brush.linearGradient(
                                        listOf(
                                            MaterialTheme.colorScheme.primary,
                                            MaterialTheme.colorScheme.tertiary
                                        )
                                    )
                                )
                                .padding(24.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(
                                    imageVector = Icons.Default.EmojiEvents,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(44.dp)
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    text = if (if (gameType == GameType.MEMORY_MATRIX) rec.correctCount == rec.totalCount else rec.correctCount > 0) {
                                        if (isArabic) "اكتملت الجولة بنجاح!" else "Round Completed!"
                                    } else {
                                        if (isArabic) "انتهت الجولة" else "Round Ended"
                                    },
                                    color = Color.White,
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = if (isArabic) gameType.titleAr else gameType.titleEn,
                                    color = Color.White.copy(alpha = 0.85f),
                                    fontSize = 13.sp
                                )
                            }
                        }

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceEvenly
                            ) {
                                ResultMetricTile(
                                    label = if (isArabic) "النتيجة" else "Score",
                                    value = "${rec.score}/${rec.maxScore}",
                                    accent = MaterialTheme.colorScheme.primary
                                )
                                ResultMetricTile(
                                    label = if (isArabic) "الدقة" else "Accuracy",
                                    value = "${rec.accuracyPercent}%",
                                    accent = MaterialTheme.colorScheme.secondary
                                )
                                ResultMetricTile(
                                    label = if (gameType == GameType.MEMORY_MATRIX) {
                                        if (isArabic) "الأزواج" else "Pairs"
                                    } else if (isArabic) "الإجابات" else "Solved",
                                    value = "${rec.correctCount}/${rec.totalCount}",
                                    accent = MaterialTheme.colorScheme.tertiary
                                )
                            }

                            if (gameType == GameType.MEMORY_MATRIX) {
                                memoryDetails?.let {
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Text(it, modifier = Modifier.testTag("memory_round_summary"), style = MaterialTheme.typography.bodyMedium)
                                }
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    if (isArabic) "الدقة تقيس الأزواج الصحيحة مقارنة بالمحاولات؛ أما عدد الأزواج فيقيس اكتمال الجولة."
                                    else "Accuracy reflects successful matches relative to attempts; pairs show round completion.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (rec.isVerified) Text(
                                    if (isArabic) "اعتمد الخادم اتساق الجولة للتقدم الشخصي." else "Round consistency validated for personal progress.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                ) else Text(
                                    if (rec.syncStatus == GameSyncStatus.SYNCED || rec.recordType == "TRAINING") {
                                        if (isArabic) "نتيجة تدريبية؛ ليست إنجازًا معتمدًا." else "Practice result; not a verified achievement."
                                    } else if (rec.syncStatus == GameSyncStatus.LOCAL_ONLY) {
                                        if (isArabic) "مكافأة محلية للضيف، غير معتمدة من الخادم."
                                        else "Local guest reward; not validated by the server."
                                    } else {
                                        if (isArabic) "المكافأة محلية وتقديرية حتى اعتماد الخادم."
                                        else "Local estimated rewards until server validation."
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Spacer(modifier = Modifier.height(16.dp))

                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(16.dp),
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(14.dp),
                                    horizontalArrangement = Arrangement.SpaceAround,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Text(
                                            text = if (isArabic) "نقاط الخبرة XP" else "XP Earned",
                                            fontSize = 11.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Text(
                                            text = "+${rec.xpEarned} XP",
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 18.sp,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Text(
                                            text = if (isArabic) "العملات" else "Coins",
                                            fontSize = 11.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Text(
                                            text = "+${rec.coinsEarned}",
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 18.sp,
                                            color = Color(0xFFD97706)
                                        )
                                    }
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Text(
                                            text = if (isArabic) "الزمن" else "Time",
                                            fontSize = 11.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Text(
                                            text = "${rec.durationSeconds}s",
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 16.sp
                                        )
                                    }
                                }
                            }

                            if (rec.correctCount == 0) {
                                Spacer(modifier = Modifier.height(10.dp))
                                Text(
                                    text = if (isArabic) "تحتاج إلى إجابة صحيحة واحدة على الأقل لكسب نقاط XP."
                                    else "At least one correct answer is required to earn XP.",
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.error
                                )
                            } else if (submissionResult.capReachedToday) {
                                Spacer(modifier = Modifier.height(10.dp))
                                Text(
                                    text = if (isArabic) "بلغت الحد اليومي لنقاط الألعاب (${GameScoringEngine.DAILY_GAME_XP_CAP} XP). يمكنك مواصلة التدريب للمتعة!"
                                    else "Daily game XP cap (${GameScoringEngine.DAILY_GAME_XP_CAP} XP) reached. Keep training anytime!",
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            } else if (submissionResult.diminishedRewardApplied) {
                                Spacer(modifier = Modifier.height(10.dp))
                                Text(
                                    text = if (isArabic) "لتشجيع التنوّع الذهني، تقل المكافأة بعد 5 جولات يومية في نفس اللعبة."
                                    else "To encourage cognitive variety, XP scales down after 5 daily rounds in the same game.",
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = when (rec.syncStatus) {
                                    GameSyncStatus.QUEUED_FOR_SYNC -> if (isArabic) "تم الحفظ محليًا وإدراج السجل في طابور المزامنة الآمن." else "Saved locally and queued for secure cloud sync."
                                    GameSyncStatus.QUEUED_PENDING_INSERT -> if (isArabic) "تم الحفظ محليًا وفي انتظار إعادة الإدراج في طابور المزامنة." else "Saved locally and pending sync queue insertion."
                                    GameSyncStatus.SYNCED -> if (isArabic) "تم الحفظ والمزامنة." else "Saved and synced."
                                    GameSyncStatus.LOCAL_ONLY -> if (isArabic) "تم الحفظ محليًا على الجهاز (وضع دون إنترنت / ضيف)." else "Saved locally on device (offline / guest mode)."
                                },
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )

                            Spacer(modifier = Modifier.height(20.dp))
                            Button(
                                onClick = onReturnToHub,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("game_return_hub_btn_${gameType.name}"),
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                Text(
                                    text = if (isArabic) "العودة إلى مركز الألعاب" else "Return to Games Hub",
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Spacer(modifier = Modifier.height(10.dp))
                            OutlinedButton(
                                onClick = onPlayAgain,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("game_play_again_btn_${gameType.name}"),
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Replay,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = if (isArabic) "العب جولة جديدة" else "Play Another Round",
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ResultMetricTile(label: String, value: String, accent: Color) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = label,
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = value,
            fontWeight = FontWeight.Bold,
            fontSize = 18.sp,
            color = accent
        )
    }
}
