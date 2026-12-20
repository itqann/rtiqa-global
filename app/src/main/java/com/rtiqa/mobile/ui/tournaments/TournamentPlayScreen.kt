package com.rtiqa.mobile.ui.tournaments

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import java.util.Locale

@Composable
fun TournamentPlayScreen(
    state: TournamentsUiState,
    remainingMs: Long,
    isArabic: Boolean,
    onAnswer: (String, Int) -> Unit,
    onQuestion: (Int) -> Unit,
    onSubmit: () -> Unit
) {
    val questions = state.cup?.questions.orEmpty()
    val question = questions.getOrNull(state.questionIndex) ?: return
    val seconds = (remainingMs.coerceAtLeast(0) + 999) / 1000
    val time = String.format(Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60)
    var confirm by rememberSaveable { mutableStateOf(false) }
    val editing = !state.busy && !state.pendingSubmission && remainingMs > 0

    Text(if (isArabic) "الوقت المتبقي ${time}" else "Time remaining ${time}", style = MaterialTheme.typography.titleMedium)
    Text(if (isArabic) "السؤال ${state.questionIndex + 1} من ${questions.size}" else "Question ${state.questionIndex + 1} of ${questions.size}")
    Text(if (isArabic) question.promptAr else question.promptEn, style = MaterialTheme.typography.headlineSmall)
    Column(Modifier.selectableGroup()) {
        (if (isArabic) question.optionsAr else question.optionsEn).forEachIndexed { index, option ->
            val selected = state.answers[question.id] == index
            Row(
                Modifier.fillMaxWidth().selectable(selected, editing, Role.RadioButton) { onAnswer(question.id, index) }
                    .testTag("logic_cup_option_${index}").padding(vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                RadioButton(selected = selected, onClick = null, enabled = editing)
                Text(option)
            }
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { onQuestion(state.questionIndex - 1) }, enabled = state.questionIndex > 0) {
            Text(if (isArabic) "السابق" else "Previous")
        }
        OutlinedButton(onClick = { onQuestion(state.questionIndex + 1) }, enabled = state.questionIndex + 1 < questions.size,
            modifier = Modifier.testTag("logic_cup_next")) {
            Text(if (isArabic) "التالي" else "Next")
        }
    }
    if (state.pendingSubmission) {
        Text(if (isArabic) "بانتظار تأكيد الاستلام. أعد الإرسال عند عودة الاتصال."
            else "Waiting for receipt. Retry when you're connected.")
    }
    Button(
        onClick = { if (state.pendingSubmission) onSubmit() else confirm = true },
        enabled = !state.busy && state.answers.isNotEmpty() && (remainingMs > 0 || state.pendingSubmission),
        modifier = Modifier.testTag("logic_cup_submit")
    ) {
        Text(when {
            state.pendingSubmission && isArabic -> "إعادة الإرسال"
            state.pendingSubmission -> "Retry submission"
            isArabic -> "تسليم الإجابات"
            else -> "Submit answers"
        })
    }
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text(if (isArabic) "تأكيد التسليم" else "Confirm submission") },
        text = { Text(if (isArabic) "أجبت عن ${state.answers.size} من ${questions.size}. تُحتسب الأسئلة المتروكة بصفر."
            else "You answered ${state.answers.size} of ${questions.size}. Unanswered questions earn zero points.") },
        confirmButton = {
            Button(
                onClick = { confirm = false; onSubmit() }, enabled = editing,
                modifier = Modifier.testTag("logic_cup_confirm_submit")
            ) { Text(if (isArabic) "تأكيد التسليم" else "Confirm submission") }
        },
        dismissButton = {
            TextButton(onClick = { confirm = false }) { Text(if (isArabic) "إلغاء" else "Cancel") }
        }
    )
}
