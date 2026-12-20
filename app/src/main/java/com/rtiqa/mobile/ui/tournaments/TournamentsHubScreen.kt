package com.rtiqa.mobile.ui.tournaments

import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.rtiqa.core.network.api.NetworkLogicCup
import kotlinx.coroutines.delay
import java.text.DateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TournamentsHubScreen(
    viewModel: TournamentsViewModel,
    account: String?,
    isArabic: Boolean,
    onBack: () -> Unit,
    onSignIn: () -> Unit
) {
    val observed by viewModel.uiState.collectAsState()
    val state = if (observed.owner == account) observed else TournamentsUiState(busy = true)
    val cup = state.cup
    var panel by rememberSaveable(account) { mutableStateOf("hub") }
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    val scroll = rememberScrollState()
    val remaining = state.localDeadline?.minus(now)
    val isPlaying = panel == "play" && cup?.participantStatus == "IN_PROGRESS" && cup.questions.isNotEmpty()

    LaunchedEffect(account) { viewModel.enter(account) }
    LaunchedEffect(panel, state.questionIndex) { scroll.scrollTo(0) }
    LaunchedEffect(state.localDeadline, state.localTransition) {
        val deadline = state.localDeadline?.takeIf { cup?.participantStatus == "IN_PROGRESS" }
        val refreshAt = listOfNotNull(deadline, state.localTransition).minOrNull()
        now = SystemClock.elapsedRealtime()
        if (refreshAt != null) {
            while (now < refreshAt) {
                delay(minOf(1000, refreshAt - now))
                now = SystemClock.elapsedRealtime()
            }
            viewModel.refresh()
        }
    }
    LaunchedEffect(cup?.participantStatus, panel) {
        if (panel == "play" && cup?.participantStatus == "SUBMITTED") panel = "history"
    }

    val exit = { if (panel == "hub") onBack() else panel = "hub" }
    BackHandler(panel != "hub") { exit() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (isArabic) cup?.titleAr ?: "كأس المنطق" else cup?.titleEn ?: "Logic Cup") },
                navigationIcon = {
                    IconButton(onClick = exit) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, if (isArabic) "رجوع" else "Back")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).verticalScroll(scroll).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            state.error?.let { code ->
                Text(cupMessage(code, isArabic), color = MaterialTheme.colorScheme.error)
                if (code == "SIGN_IN") {
                    TextButton(onClick = onSignIn) { Text(if (isArabic) "تسجيل الدخول" else "Sign in") }
                }
            }
            when {
                isPlaying -> TournamentPlayScreen(
                    state, remaining ?: 0, isArabic, viewModel::selectAnswer, viewModel::selectQuestion,
                    viewModel::submit
                )
                cup == null -> Unit
                cup.status == "UNAVAILABLE" -> Text(if (isArabic) "لم يُعلن موعد كأس المنطق بعد." else "The Logic Cup dates have yet to be announced.")
                panel == "leaderboard" -> TournamentLeaderboardScreen(cup.leaderboard, isArabic)
                panel == "history" -> ParticipationHistory(cup, isArabic)
                else -> {
                    Text(if (isArabic) cup.descriptionAr else cup.descriptionEn, style = MaterialTheme.typography.titleLarge)
                    Text(if (isArabic) "${cup.totalQuestions} أسئلة · ${cup.durationMinutes} دقيقة · مشاركة فردية"
                        else "${cup.totalQuestions} questions · ${cup.durationMinutes} minutes · Individual")
                    cup.startsAt?.let {
                        Text(if (isArabic) "البداية ${cupDate(it, true)}" else "Starts ${cupDate(it, false)}")
                    }
                    cup.endsAt?.let {
                        Text(if (isArabic) "النهاية ${cupDate(it, true)}" else "Ends ${cupDate(it, false)}")
                    }
                    Text(if (isArabic) "تُنشر النتائج بعد الإغلاق. يتشارك أصحاب النقاط المتساوية المركز والميدالية. يظهر المشاركون بأرقام مجهولة."
                        else "Results appear after closing. Equal scores share a rank and medal. Participants appear under anonymous numbers.")
                    when {
                        cup.status == "COMPLETED" -> Button(onClick = { panel = "leaderboard" }, modifier = Modifier.testTag("logic_cup_leaderboard")) {
                            Text(if (isArabic) "الترتيب العالمي" else "Global leaderboard")
                        }
                        cup.participantStatus == "SUBMITTED" -> Text(if (isArabic) "استلمنا إجاباتك." else "We received your answers.")
                        cup.eligibility == "SIGN_IN" -> Button(onClick = onSignIn) {
                            Text(if (isArabic) "سجّل الدخول للمشاركة" else "Sign in to compete")
                        }
                        cup.eligibility == "CONSENT_REQUIRED" -> Text(cupMessage(cup.eligibility, isArabic))
                        cup.participantStatus == "EXPIRED" -> Text(cupMessage("EXPIRED", isArabic))
                        cup.participantStatus == "IN_PROGRESS" -> Button(
                            onClick = { panel = "play"; viewModel.refresh() },
                            enabled = !state.busy,
                            modifier = Modifier.testTag("logic_cup_resume")
                        ) { Text(if (isArabic) "استئناف المحاولة" else "Resume attempt") }
                        cup.status == "FINISHING" -> Text(cupMessage("CLOSED", isArabic))
                        cup.participantStatus == "REGISTERED" && cup.status == "ACTIVE" -> {
                            var confirm by rememberSaveable { mutableStateOf(false) }
                            Button(onClick = { confirm = true }, enabled = !state.busy, modifier = Modifier.testTag("logic_cup_start")) {
                                Text(if (isArabic) "ابدأ التحدي" else "Start challenge")
                            }
                            if (confirm) AlertDialog(
                                onDismissRequest = { confirm = false },
                                title = { Text(if (isArabic) "بدء المحاولة" else "Start your attempt") },
                                text = {
                                    Text(if (isArabic) "لديك محاولة واحدة. يبدأ المؤقت عند التأكيد ويستمر عند انقطاع الاتصال. أرسل إجاباتك قبل انتهاء الوقت."
                                        else "You have one attempt. The timer starts on confirmation and keeps running if you go offline. Submit before time runs out.")
                                },
                                confirmButton = {
                                    Button(onClick = { confirm = false; panel = "play"; viewModel.start() },
                                        modifier = Modifier.testTag("logic_cup_confirm_start")) {
                                        Text(if (isArabic) "ابدأ الآن" else "Start now")
                                    }
                                },
                                dismissButton = {
                                    TextButton(onClick = { confirm = false }) { Text(if (isArabic) "إلغاء" else "Cancel") }
                                }
                            )
                        }
                        cup.participantStatus == "REGISTERED" -> Text(if (isArabic) "تم التسجيل. عُد عند بدء البطولة." else "You're registered. Come back when the cup starts.")
                        cup.participantStatus == null -> Button(
                            onClick = viewModel::register, enabled = !state.busy,
                            modifier = Modifier.testTag("logic_cup_register")
                        ) { Text(if (isArabic) "التسجيل الفردي" else "Register individually") }
                    }
                    if (account != null) OutlinedButton(
                        onClick = { panel = "history" },
                        modifier = Modifier.testTag("logic_cup_history")
                    ) { Text(if (isArabic) "سجل مشاركاتي" else "My participation") }
                }
            }
            if ((!isPlaying || state.pendingSubmission || (remaining ?: 0) <= 0) && !state.busy) {
                TextButton(onClick = viewModel::refresh, modifier = Modifier.testTag("logic_cup_refresh")) {
                    Text(if (isArabic) "تحديث" else "Refresh")
                }
            }
        }
    }
}

@Composable
private fun ParticipationHistory(cup: NetworkLogicCup, isArabic: Boolean) {
    Text(if (isArabic) "سجل مشاركاتي" else "My participation", style = MaterialTheme.typography.headlineSmall)
    Text(when (cup.participantStatus) {
        "REGISTERED" -> if (isArabic) "مسجّل" else "Registered"
        "IN_PROGRESS" -> if (isArabic) "محاولة جارية" else "Attempt in progress"
        "EXPIRED" -> cupMessage("EXPIRED", isArabic)
        "SUBMITTED" -> if (isArabic) "تم تسليم الإجابات" else "Answers submitted"
        else -> if (isArabic) "لا توجد مشاركة مسجّلة." else "No participation recorded."
    })
    cup.submittedAt?.let { Text(cupDate(it, isArabic)) }
    if (cup.participantStatus == "SUBMITTED") {
        if (cup.score == null) {
            Text(if (isArabic) "تظهر نتيجتك بعد انتهاء البطولة." else "Your result appears when the cup closes.")
        } else {
            Text(if (isArabic) "النتيجة ${cup.score} نقطة" else "Score ${cup.score} points", modifier = Modifier.testTag("logic_cup_score"))
            Text(if (isArabic) "الإجابات الصحيحة ${cup.correctCount} من ${cup.totalQuestions}"
                else "Correct answers ${cup.correctCount} of ${cup.totalQuestions}")
            cup.rank?.let { rank ->
                Text(if (isArabic) "المركز العالمي ${rank}" else "Global rank ${rank}")
                cupMedal(rank, isArabic)?.let { Text(it, modifier = Modifier.testTag("logic_cup_medal")) }
            }
        }
    }
}

private fun cupDate(epoch: Long, isArabic: Boolean): String =
    DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, Locale.forLanguageTag(if (isArabic) "ar" else "en"))
        .format(Date(epoch))

private fun cupMessage(code: String, isArabic: Boolean): String = when (code) {
    "SIGN_IN" -> if (isArabic) "سجّل الدخول لمتابعة المشاركة." else "Sign in to continue."
    "CONSENT_REQUIRED" -> if (isArabic) "المشاركة تتطلب تحققًا ساريًا من الأهلية أو موافقة ولي الأمر."
        else "Participation requires valid adult verification or guardian consent."
    "CLOSED" -> if (isArabic) "أُغلق التسجيل وبدء المحاولات." else "Registration and new attempts are closed."
    "EXPIRED" -> if (isArabic) "انتهى وقت المحاولة ولم تُسلَّم الإجابات." else "Your time ran out before a submission was received."
    "NOT_STARTED" -> if (isArabic) "لا توجد محاولة جارية الآن." else "There is no active attempt right now."
    "INVALID" -> if (isArabic) "تعذّر قبول الإجابات. حدّث المحاولة وأعد التحقق منها." else "The answers could not be accepted. Refresh and check them."
    else -> if (isArabic) "تعذّر الاتصال بكأس المنطق. حاول مجددًا." else "Could not reach the Logic Cup. Try again."
}
