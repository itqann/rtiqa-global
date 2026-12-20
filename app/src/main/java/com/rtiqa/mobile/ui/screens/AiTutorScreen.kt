package com.rtiqa.mobile.ui.screens

import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.rtiqa.core.ai.StudyLevel
import com.rtiqa.core.ai.StudyPath
import com.rtiqa.mobile.data.repository.TutorIssue
import com.rtiqa.mobile.ui.components.AiTutorBubble
import com.rtiqa.mobile.ui.viewmodel.AiTutorViewModel
import com.rtiqa.mobile.ui.viewmodel.TutorState

private fun TutorIssue.label(ar: Boolean) = when (this) {
    TutorIssue.MODEL -> if (ar) "تعذّر توليد شرح مناسب. راجع حالة النموذج أو اطرح سؤالًا أقصر." else "No suitable explanation. Check model status or try a shorter question."
    TutorIssue.SUBJECT -> if (ar) "اسأل عن مادة دراسية في ٣٢٠ حرفًا أو أقل، وتجنّب البيانات الشخصية." else "Ask a study question in 320 characters or less without personal details."
    TutorIssue.SIGN_IN -> if (ar) "هذه المراجعة تتطلب جلسة مدرسية سارية." else "This review needs an active school session."
    TutorIssue.UNAVAILABLE -> if (ar) "تعذّر جلب التمرين من رتقاء. يمكنك استخدام تمارين الجهاز." else "Rtiqa practice is unavailable. On-device exercises are available."
    TutorIssue.OFFLINE -> if (ar) "تعذّر الاتصال. يمكنك متابعة التعلّم على الجهاز." else "Connection failed. You can continue on device."
    TutorIssue.LIMIT -> if (ar) "بلغت حد الاستخدام. خذ استراحة." else "You reached your usage limit. Take a break."
    TutorIssue.BLOCKED -> if (ar) "تعذّر إعداد تمرين مناسب من هذا النص." else "Could not prepare a suitable exercise from this text."
    TutorIssue.INVALID -> if (ar) "افتح الدرس مجددًا للمراجعة." else "Reopen the lesson to review it."
    TutorIssue.SAVE -> if (ar) "تعذّر تحديث المحادثة المحفوظة. أعد المحاولة." else "Could not update saved chat. Please retry."
    TutorIssue.SPEECH -> if (ar) "تعذّر استخدام الصوت. تحقق من توفر اللغة على الجهاز." else "Voice unavailable. Check installed languages."
}

private fun StudyLevel.label(ar: Boolean): String = when (this) {
    StudyLevel.PRIMARY -> if (ar) "مبسّط للصغار" else "Young learner"
    StudyLevel.STANDARD -> if (ar) "متوسط" else "Standard"
    StudyLevel.ADVANCED -> if (ar) "متقدم" else "Advanced"
}

@Composable
fun AiTutorScreen(s: TutorState, vm: AiTutorViewModel, ar: Boolean, online: Boolean, garden: (() -> Unit)? = null) {
    fun lang(a: String, e: String) = if (ar) a else e
    var modelDialog by remember { mutableStateOf(false) }
    val pack = vm.model
    val packState = pack?.status?.collectAsState()?.value
    val packTitle = when {
        packState?.percent != null -> lang("تجهيز النموذج ${packState.percent}٪", "Preparing model ${packState.percent}%")
        s.modelEnabled -> lang("إعدادات النموذج", "Model settings")
        packState?.installed == true -> lang("تشغيل النموذج", "Use model")
        else -> lang("نموذج الشرح دون إنترنت", "Offline language model")
    }
    var paths by rememberSaveable { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var review by remember { mutableStateOf(false) }
    var clear by remember { mutableStateOf(false) }
    val ready = !s.busy
    val guided = s.guided
    if (guided != null) {
        if (guided.ar == ar) GuidedTutor(guided, s.owner?.signedIn != true, vm)
        else LaunchedEffect(ar) { vm.startGuided(guided.path, ar) }
        return
    }
    if (paths) {
        StudyPaths(ar, { paths = false }, { path ->
            paths = false
            vm.startGuided(path, ar)
        }, garden)
        return
    }
    val list = rememberLazyListState()
    val reader = rememberTutorReader(ar) { vm.issue(TutorIssue.SPEECH) }
    val school = s.lesson != null && s.owner?.signedIn == true && s.owner.org != null
    val serverLabel = if (school) lang("مراجعة من المدرسة", "School review") else lang("تمرين اليوم", "Daily exercise")
    fun fetch() {
        if (school) review = true else vm.requestExercise(ar)
    }
    val questions = buildList {
        if (s.modelEnabled && s.exercise == null) {
            add(if (s.lesson != null) lang("اشرح هذا الدرس بمثال", "Explain this lesson with an example")
                else lang("لماذا تبدو السماء زرقاء؟", "Why is the sky blue?"))
        }
        if (s.exercise != null) add(lang("تلميح", "Hint"))
        if (s.lesson != null) add(lang("لخّص الدرس", "Summarize the lesson"))
        add(lang("اختبرني", "Quiz me"))
        if (s.lesson == null) add(lang("كم حاصل ضرب ٢٥ × ١٢؟", "What is 25 × 12?"))
        add(lang("خطة دراسة لأسبوعين", "Two-week study plan"))
        if (s.lesson == null) add(lang("اشرح الخلية العصبية الاصطناعية", "Explain a perceptron"))
    }

    LaunchedEffect(s.turns.lastOrNull(), s.pending) {
        if (s.turns.isNotEmpty() || s.pending != null) {
            list.scrollToItem(if (s.pending == null) s.turns.size * 2 - 1 else s.turns.size * 2)
        }
    }

    Column(Modifier.fillMaxSize().imePadding().padding(horizontal = 14.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.AutoAwesome, null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(lang("المعلم الذكي", "Smart tutor"), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                val status = if (s.modelEnabled) lang("نموذج محلي · Qwen3", "Qwen3 · On device")
                    else lang("أسئلتك على الجهاز", "Questions stay on device")
                Text("$status · ${s.level.label(ar)}", style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary, modifier = Modifier.testTag("tutor_mode"))
            }
            IconButton(onClick = { paths = true }, enabled = ready, modifier = Modifier.testTag("tutor_all_paths")) {
                Icon(Icons.AutoMirrored.Filled.MenuBook, lang("مسارات التعلّم", "Study paths"))
            }
            Box {
                IconButton(onClick = { menu = true }, modifier = Modifier.testTag("tutor_options")) {
                    Icon(Icons.Default.MoreVert, lang("خيارات المعلم", "Tutor options"))
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    if (pack != null) {
                        DropdownMenuItem(text = { Text(packTitle) }, enabled = ready,
                            onClick = { menu = false; modelDialog = true })
                    }
                    if (s.owner?.signedIn == true) {
                        DropdownMenuItem(text = { Text(if (s.saving) lang("إيقاف الحفظ وحذف النسخة", "Stop saving and erase copy")
                            else lang("احفظ آخر محادثة مشفّرة", "Save latest chat encrypted")) },
                            enabled = ready, onClick = { menu = false; vm.setSaving(!s.saving) })
                        HorizontalDivider()
                    }
                    StudyLevel.entries.forEach { depth ->
                        DropdownMenuItem(text = { Text(depth.label(ar)) }, enabled = ready,
                            onClick = { menu = false; vm.level(depth) })
                    }
                    HorizontalDivider()
                    DropdownMenuItem(text = { Text(lang("مسح المحادثة", "Clear chat")) },
                        onClick = { menu = false; clear = true }, enabled = true)
                }
            }
        }
        s.lesson?.let { lesson ->
            Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.secondaryContainer) {
                Row(Modifier.fillMaxWidth().padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(lesson.title, Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodyMedium)
                    IconButton(onClick = { vm.selectLesson(null) }, enabled = ready) {
                        Icon(Icons.Default.Close, lang("العودة للأسئلة العامة", "Return to general questions"))
                    }
                }
            }
        }
        if (s.saving || s.graded > 0) Text(listOfNotNull(
            lang("حفظ مشفّر · آخر ١٢ ردًا", "Encrypted · Last 12 replies").takeIf { s.saving },
            lang("إجابات صحيحة ${s.correct} من ${s.graded}", "Correct ${s.correct} of ${s.graded}").takeIf { s.graded > 0 }
        ).joinToString(" · "), style = MaterialTheme.typography.labelSmall)
        Spacer(Modifier.height(6.dp))
        LazyColumn(state = list, modifier = Modifier.weight(1f).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (s.turns.isEmpty() && s.pending == null) item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (s.lesson == null) GuidedEntry(ar, ready, { vm.startGuided(StudyPath.COUNT, ar) }, { paths = true })
                    Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
                        Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(if (s.lesson == null) lang("ماذا نكتشف اليوم؟", "What shall we explore?")
                                else lang("نتعلّم من هذا الدرس", "Study this lesson"),
                                style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Text(when {
                                s.lesson != null -> lang("اطلب ملخصًا أو اكتب كلمة من النص، ثم اختبر فهمك بتمرين من الدرس.",
                                    "Ask for a summary or enter a term from the text. Check your understanding with a lesson exercise.")
                                else -> lang("أساعدك في الحساب والتمارين وخطط الدراسة حتى بلا إنترنت. افتح درسًا واختر «اسأل المعلم» للمراجعة.",
                                    "Try arithmetic, practice or a study plan even offline. Open a lesson and choose Ask the tutor to review it.")
                            }, style = MaterialTheme.typography.bodyLarge)
                            if (pack != null && packState?.issue != com.rtiqa.mobile.data.tutor.PackIssue.INCOMPATIBLE) {
                                FilledTonalButton(onClick = { modelDialog = true }, enabled = ready,
                                    modifier = Modifier.fillMaxWidth().testTag("tutor_model")) { Text(packTitle) }
                            }
                            if (online && (s.lesson == null || school)) {
                                OutlinedButton(onClick = ::fetch, enabled = ready && s.draft.isBlank(),
                                    modifier = Modifier.testTag("tutor_server")) { Text(serverLabel) }
                            }
                        }
                    }
                }
            }
            s.turns.forEach { turn ->
                item { AiTutorBubble(turn.question, true, ar) }
                item { AiTutorBubble(turn.answer, false, ar, turn.cloud, reader, turn.generated) }
            }
            s.pending?.let { pending -> item { AiTutorBubble(pending, true, ar) } }
        }
        if (!ready) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            if (s.pending != null) TextButton(onClick = vm::stopAnswer, modifier = Modifier.testTag("tutor_stop")) {
                Text(lang("إيقاف", "Stop"))
            }
        }
        s.issue?.let { issue ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(issue.label(ar), color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f).testTag("ai_error_message"))
                IconButton(onClick = { vm.issue(null) }) { Icon(Icons.Default.Close, lang("إغلاق", "Dismiss")) }
            }
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (online && s.turns.isNotEmpty() && (s.lesson == null || school) && s.exercise == null) item {
                SuggestionChip(onClick = ::fetch, enabled = ready && s.draft.isBlank(), label = { Text(serverLabel) })
            }
            items(questions) { prompt ->
                SuggestionChip(onClick = { vm.send(prompt, ar) }, label = { Text(prompt) },
                    enabled = ready && s.draft.isBlank())
            }
        }
        Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(value = s.draft, onValueChange = vm::edit, enabled = ready,
                placeholder = { Text(lang("اكتب سؤالك…", "Ask a question…"), maxLines = 1) },
                modifier = Modifier.weight(1f).testTag("ai_chat_input"),
                shape = RoundedCornerShape(20.dp), maxLines = 3,
                supportingText = if (s.draft.length >= 900) { { Text("${s.draft.length}/1000") } } else null)
            Spacer(Modifier.width(4.dp))
            FilledIconButton(onClick = { vm.send(s.draft, ar) },
                enabled = ready && s.draft.isNotBlank(),
                modifier = Modifier.testTag("ai_send_button")) {
                Icon(Icons.AutoMirrored.Filled.Send, lang("إرسال", "Send"))
            }
        }
    }
    if (modelDialog) TutorModelDialog(vm, ar, s.modelEnabled) { modelDialog = false }
    if (review || clear) AlertDialog(
        onDismissRequest = { review = false; clear = false },
        title = { Text(if (clear) lang("مسح المحادثة؟", "Clear chat?") else serverLabel) },
        text = { Text(if (clear) lang("سيُمسح السجل المحفوظ على هذا الجهاز.", "This also erases the saved chat on this device.")
            else lang("لإعداد تمرين، يتلقى خادم رتقاء رقم الدرس واللغة والمستوى ضمن جلسة المدرسة. تبقى محادثتك وإجابتك على الجهاز.",
                "Rtiqa receives the lesson ID, language and level in your school session to prepare one exercise. Chat and answers stay on this device.")) },
        confirmButton = { TextButton(onClick = {
            if (clear) vm.clear() else vm.requestExercise(ar)
            review = false
            clear = false
        }) { Text(if (clear) lang("مسح", "Clear") else lang("احصل على التمرين", "Get exercise")) } },
        dismissButton = { TextButton(onClick = { clear = false; review = false }) { Text(lang("إلغاء", "Cancel")) } }
    )
}
