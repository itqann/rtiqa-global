package com.rtiqa.mobile.ui.games

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.ui.platform.LocalDensity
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
    onRetrySave: (() -> Unit)? = null,
    memoryReview: (@Composable () -> Unit)? = null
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
                    val showLocalLimits = gameType != GameType.MEMORY_MATRIX || rec.syncStatus != GameSyncStatus.SYNCED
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
                            if (gameType == GameType.MEMORY_MATRIX) {
                                MemoryOutcome(rec, isArabic, memoryDetails)
                            } else Row(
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
                                    label = if (isArabic) "الإجابات" else "Solved",
                                    value = "${rec.correctCount}/${rec.totalCount}",
                                    accent = MaterialTheme.colorScheme.tertiary
                                )
                            }

                            Spacer(modifier = Modifier.height(16.dp))

                            if (gameType != GameType.MEMORY_MATRIX) Surface(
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
                            } else if (showLocalLimits && submissionResult.capReachedToday) {
                                Spacer(modifier = Modifier.height(10.dp))
                                Text(
                                    text = if (isArabic) "بلغت الحد اليومي لنقاط الألعاب (${GameScoringEngine.DAILY_GAME_XP_CAP} XP). يمكنك مواصلة التدريب للمتعة!"
                                    else "Daily game XP cap (${GameScoringEngine.DAILY_GAME_XP_CAP} XP) reached. Keep training anytime!",
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            } else if (showLocalLimits && submissionResult.diminishedRewardApplied) {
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
                                    .heightIn(min = 48.dp)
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
                                    .heightIn(min = 48.dp)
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
                            memoryReview?.invoke()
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


@Composable
private fun MemoryOutcome(record: GameScoreRecord, isArabic: Boolean, details: String?) {
    val pending = record.syncStatus == GameSyncStatus.QUEUED_FOR_SYNC ||
        record.syncStatus == GameSyncStatus.QUEUED_PENDING_INSERT
    val practice = record.recordType == "TRAINING" ||
        (record.syncStatus == GameSyncStatus.SYNCED && !record.isVerified)
    val status = when {
        practice && pending -> if (isArabic) "تدريب • النقاط تقديرية حتى المزامنة" else "Practice • estimated XP until sync"
        practice -> if (isArabic) "تدريب • دون عملات" else "Practice • no coins"
        pending -> if (isArabic) "مكافأة تقديرية حتى المزامنة" else "Estimated rewards until sync"
        record.isVerified -> if (isArabic) "إنجاز معتمد" else "Verified achievement"
        else -> if (isArabic) "مكافأة محلية للضيف" else "Local guest reward"
    }
    // Isolate numbers and signs from the Arabic paragraph direction.
    fun number(value: String) = if (isArabic) "\u2066$value\u2069" else value
    val attempts = record.mistakesCount?.let { it + record.correctCount }
    val score = number("${record.score}/${record.maxScore}")
    val accuracy = number("${record.accuracyPercent}%")
    val pairs = number("${record.correctCount}/${record.totalCount}")
    val xp = number("+${record.xpEarned} XP")
    val coins = number("+${record.coinsEarned}")
    val time = if (isArabic) "${record.durationSeconds} ث" else "${record.durationSeconds}s"
    val summary = when {
        attempts == null -> if (isArabic) "تُحسب الدقة من عدد المطابقات الصحيحة مقارنة بجميع المحاولات."
            else "Accuracy is the share of attempts that matched."
        attempts == 0 -> if (isArabic) "لم تسجّل أي محاولة." else "No attempts recorded."
        isArabic -> "المطابقات الصحيحة ${record.correctCount} من أصل $attempts. عدد الأخطاء ${record.mistakesCount}. الدقة $accuracy."
        else -> "You matched ${record.correctCount} of $attempts attempts ($accuracy accuracy), with ${record.mistakesCount} missed."
    }
    val labels = if (isArabic) listOf("النتيجة", "الدقة", "الأزواج", "الخبرة", "العملات", "الوقت")
        else listOf("Score", "Accuracy", "Pairs", "XP", "Coins", "Time")
    val values = listOf(score, accuracy, pairs, xp, coins, time)
    val accents = listOf(MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.secondary,
        MaterialTheme.colorScheme.tertiary)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val compact = maxWidth < (310 * LocalDensity.current.fontScale).dp
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (compact) {
                labels.forEachIndexed { i, label ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                        Text(values[i], fontWeight = FontWeight.Bold, color = accents[i % 3])
                    }
                }
            } else {
                for (offset in listOf(0, 3)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                        for (i in offset..offset + 2) ResultMetricTile(labels[i], values[i], accents[i % 3])
                    }
                }
            }
        }
    }
    Spacer(Modifier.height(14.dp))
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(status, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium)
            Text(summary, Modifier.testTag("memory_round_summary"), style = MaterialTheme.typography.bodyMedium)
            details?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
        }
    }
}
