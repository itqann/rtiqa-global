package com.rtiqa.mobile.ui.tournaments

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.rtiqa.core.network.api.NetworkLogicCupStanding

@Composable
fun TournamentLeaderboardScreen(entries: List<NetworkLogicCupStanding>, isArabic: Boolean) {
    Text(if (isArabic) "الترتيب العالمي" else "Global leaderboard", style = MaterialTheme.typography.headlineSmall)
    if (entries.isEmpty()) Text(if (isArabic) "لا توجد نتائج مسجلة." else "No results recorded.")
    if (entries.size == 100) Text(if (isArabic) "أول ١٠٠ مشارك. يظهر مركزك في سجل مشاركاتك." else "Top 100 entrants. Find your rank in My participation.")
    entries.forEach { entry ->
        Card(Modifier.fillMaxWidth().testTag("logic_cup_standing_${entry.number}")) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                val label = when {
                    entry.isCurrentUser && isArabic -> "أنت"
                    entry.isCurrentUser -> "You"
                    isArabic -> "المشارك ${entry.number}"
                    else -> "Participant ${entry.number}"
                }
                Text(if (isArabic) "المركز ${entry.rank} · ${label}" else "Rank ${entry.rank} · ${label}",
                    style = MaterialTheme.typography.titleMedium)
                Text(if (isArabic) "${entry.score} نقطة" else "${entry.score} points")
                cupMedal(entry.rank, isArabic)?.let { Text(it) }
            }
        }
    }
}

internal fun cupMedal(rank: Int, isArabic: Boolean): String? = when (rank) {
    1 -> if (isArabic) "🥇 ميدالية ذهبية" else "🥇 Gold medal"
    2 -> if (isArabic) "🥈 ميدالية فضية" else "🥈 Silver medal"
    3 -> if (isArabic) "🥉 ميدالية برونزية" else "🥉 Bronze medal"
    else -> null
}
