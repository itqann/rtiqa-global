package com.rtiqa.mobile.ui.tournaments

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TournamentsHubScreen(
    viewModel: TournamentsViewModel,
    isArabic: Boolean,
    onBack: () -> Unit,
    onStartTournament: (TournamentItem) -> Unit,
    onViewLeaderboard: (TournamentItem) -> Unit
) {
    val uiState by viewModel.uiState.collectAsState()
    var selectedTab by remember { mutableIntStateOf(0) } // 0: All, 1: Global, 2: National
    var selectedTournamentForStages by remember { mutableStateOf<TournamentItem?>(null) }
    var selectedTournamentForTeam by remember { mutableStateOf<TournamentItem?>(null) }
    var teamNameInput by remember { mutableStateOf("") }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.EmojiEvents,
                            contentDescription = null,
                            tint = Color(0xFFF59E0B)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (isArabic) "البطولات والمسابقات التعليمية 🏆" else "Educational Tournaments 🏆",
                            fontWeight = FontWeight.Bold,
                            fontSize = 18.sp
                        )
                    }
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("tournaments_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = if (isArabic) "رجوع" else "Back"
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp)
        ) {
            // Scope Filter Row
            LazyRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item {
                    FilterChip(
                        selected = uiState.selectedScope == null,
                        onClick = { viewModel.setScopeFilter(null) },
                        label = { Text(if (isArabic) "جميع المستويات" else "All Scopes") },
                        modifier = Modifier.testTag("filter_all_scopes")
                    )
                }
                items(TournamentScope.entries.toTypedArray()) { scope ->
                    FilterChip(
                        selected = uiState.selectedScope == scope,
                        onClick = { viewModel.setScopeFilter(scope) },
                        label = { Text(scope.getLabel(isArabic)) },
                        modifier = Modifier.testTag("filter_scope_${scope.name}")
                    )
                }
            }

            // Category Filter Row
            LazyRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item {
                    FilterChip(
                        selected = uiState.selectedCategory == null,
                        onClick = { viewModel.setCategoryFilter(null) },
                        label = { Text(if (isArabic) "كل المجالات" else "All Disciplines") }
                    )
                }
                items(TournamentCategory.entries.toTypedArray()) { category ->
                    FilterChip(
                        selected = uiState.selectedCategory == category,
                        onClick = { viewModel.setCategoryFilter(category) },
                        label = { Text(category.getLabel(isArabic)) }
                    )
                }
            }

            if (uiState.isLoading) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(modifier = Modifier.testTag("tournaments_loading"))
                }
            } else if (uiState.tournaments.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (isArabic) "لا توجد بطولات متاحة حالياً في هذا التصنيف" else "No tournaments found for this filter",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .weight(1f),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    contentPadding = PaddingValues(bottom = 24.dp)
                ) {
                    items(uiState.tournaments, key = { it.id }) { tournament ->
                        TournamentCard(
                            tournament = tournament,
                            isArabic = isArabic,
                            onRegister = {
                                viewModel.registerForTournament(tournament.id) {}
                            },
                            onStart = {
                                viewModel.selectTournament(tournament)
                                onStartTournament(tournament)
                            },
                            onLeaderboard = {
                                viewModel.selectTournament(tournament)
                                onViewLeaderboard(tournament)
                            },
                            onViewStages = {
                                viewModel.loadStages(tournament.id)
                                selectedTournamentForStages = tournament
                            },
                            onRegisterTeam = {
                                selectedTournamentForTeam = tournament
                                teamNameInput = ""
                            }
                        )
                    }
                }
            }
        }

        if (selectedTournamentForStages != null) {
            val tourn = selectedTournamentForStages!!
            AlertDialog(
                onDismissRequest = { selectedTournamentForStages = null },
                title = { Text(if (isArabic) "مراحل البطولة ومسار التأهيل 🏆" else "Tournament Stages & Brackets 🏆") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = if (isArabic) "البطولة: ${tourn.title(true)}" else "Tournament: ${tourn.title(false)}",
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        if (uiState.stages.isEmpty()) {
                            CircularProgressIndicator(modifier = Modifier.align(Alignment.CenterHorizontally))
                        } else {
                            uiState.stages.forEach { stage ->
                                Card(
                                    colors = CardDefaults.cardColors(
                                        containerColor = if (stage.isCurrent) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant
                                    )
                                ) {
                                    Column(modifier = Modifier.padding(12.dp)) {
                                        Text(stage.label(isArabic), fontWeight = FontWeight.Bold)
                                        Text(
                                            text = if (isArabic) "درجة العبور: ${stage.passingScore} | الحد الأقصى للمتأهلين: ${stage.maxQualifiers}" else "Passing: ${stage.passingScore} | Max Qualifiers: ${stage.maxQualifiers}",
                                            style = MaterialTheme.typography.bodySmall
                                        )
                                    }
                                }
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { selectedTournamentForStages = null }) {
                        Text(if (isArabic) "إغلاق" else "Close")
                    }
                },
                dismissButton = {
                    TextButton(onClick = {
                        val t = selectedTournamentForStages
                        selectedTournamentForStages = null
                        if (t != null) {
                            selectedTournamentForTeam = t
                            teamNameInput = ""
                        }
                    }) {
                        Text(if (isArabic) "تسجيل فريق جماعي" else "Register Team")
                    }
                }
            )
        }

        if (selectedTournamentForTeam != null) {
            val tourn = selectedTournamentForTeam!!
            AlertDialog(
                onDismissRequest = { selectedTournamentForTeam = null },
                title = { Text(if (isArabic) "تسجيل فريق جماعي جديد 👥" else "Register New Team 👥") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(if (isArabic) "أدخل اسم الفريق المشارك في البطولة:" else "Enter team name for the tournament:")
                        OutlinedTextField(
                            value = teamNameInput,
                            onValueChange = { teamNameInput = it },
                            label = { Text(if (isArabic) "اسم الفريق" else "Team Name") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                },
                confirmButton = {
                    Button(
                        onClick = {
                            if (teamNameInput.isNotBlank()) {
                                viewModel.registerTeam(tourn.id, teamNameInput) {
                                    selectedTournamentForTeam = null
                                }
                            }
                        }
                    ) {
                        Text(if (isArabic) "تأكيد التسجيل" else "Confirm Registration")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { selectedTournamentForTeam = null }) {
                        Text(if (isArabic) "إلغاء" else "Cancel")
                    }
                }
            )
        }
    }
}


@Composable
fun TournamentCard(
    tournament: TournamentItem,
    isArabic: Boolean,
    onRegister: () -> Unit,
    onStart: () -> Unit,
    onLeaderboard: () -> Unit,
    onViewStages: () -> Unit,
    onRegisterTeam: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("tournament_item_${tournament.slug}"),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            // Header Row: Scope & Status Badge
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                AssistChip(
                    onClick = {},
                    label = { Text(tournament.scope.getLabel(isArabic), fontSize = 12.sp) }
                )
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    OutlinedButton(
                        onClick = onViewStages,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        modifier = Modifier.height(28.dp)
                    ) {
                        Text(if (isArabic) "المراحل والفرق" else "Stages & Teams", fontSize = 10.sp)
                    }
                    AssistChip(
                        onClick = {},
                        label = { Text(tournament.status.getLabel(isArabic), fontSize = 12.sp) },
                        colors = AssistChipDefaults.assistChipColors(
                            labelColor = if (tournament.status == TournamentStatus.ACTIVE) Color(0xFF10B981) else MaterialTheme.colorScheme.primary
                        )
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Title & Description
            Text(
                text = tournament.title(isArabic),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = tournament.description(isArabic),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(modifier = Modifier.height(12.dp))

            // Stats Row: Duration, Questions, Rewards
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.Timer,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "${tournament.durationMinutes} ${if (isArabic) "دقيقة" else "min"}",
                        style = MaterialTheme.typography.labelMedium
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.Star,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = Color(0xFFF59E0B)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "+${tournament.rewardXp} XP",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFFF59E0B)
                    )
                }

                Text(
                    text = "${tournament.totalQuestions} ${if (isArabic) "أسئلة" else "questions"}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Actions Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onLeaderboard,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("leaderboard_btn_${tournament.id}")
                ) {
                    Icon(
                        imageVector = Icons.Default.EmojiEvents,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(if (isArabic) "لوحة الشرف" else "Leaderboard", fontSize = 13.sp)
                }

                if (tournament.userStatus == "SUBMITTED") {
                    FilledTonalButton(
                        onClick = onLeaderboard,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(if (isArabic) "مكتملة (${tournament.userScore ?: 100} نقطة)" else "Completed", fontSize = 13.sp)
                    }
                } else if (!tournament.isRegistered && tournament.status == TournamentStatus.UPCOMING) {
                    Button(
                        onClick = onRegister,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("register_btn_${tournament.id}")
                    ) {
                        Text(if (isArabic) "تسجيل في البطولة" else "Register", fontSize = 13.sp)
                    }
                } else {
                    Button(
                        onClick = onStart,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("start_btn_${tournament.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Default.PlayArrow,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(if (isArabic) "بدء المنافسة" else "Start Match", fontSize = 13.sp)
                    }
                }
            }
        }
    }
}

