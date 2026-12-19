package com.rtiqa.mobile.ui.screens

import android.app.Activity
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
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
import androidx.compose.material.icons.filled.Image as PhotoIcon
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.rtiqa.core.ai.StudyLevel
import com.rtiqa.mobile.data.repository.TutorIssue
import com.rtiqa.mobile.ui.components.AiTutorBubble
import com.rtiqa.mobile.ui.viewmodel.AiTutorViewModel
import com.rtiqa.mobile.ui.viewmodel.TutorState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private fun TutorIssue.label(ar: Boolean) = when (this) {
    TutorIssue.SIGN_IN -> if (ar) "سجّل الدخول لاستخدام السحابة." else "Sign in to use cloud tutoring."
    TutorIssue.UNAVAILABLE -> if (ar) "الخدمة السحابية غير متاحة لهذا الحساب الآن. يمكنك التعلّم على الجهاز." else "Cloud tutoring is unavailable for this account right now. On-device tools are available."
    TutorIssue.OFFLINE -> if (ar) "تعذّر الاتصال. لن نعيد إرسال سؤالك تلقائيًا." else "Connection failed. Your question won't be sent again automatically."
    TutorIssue.LIMIT -> if (ar) "بلغت حد الطلبات. جرّب لاحقًا أو تابع على الجهاز." else "Request limit reached. Try later or study on device."
    TutorIssue.BLOCKED -> if (ar) "تعذّرت الإجابة بأمان. استخدم سؤالًا تعليميًا دون معلومات شخصية." else "Try a study question without personal information."
    TutorIssue.INVALID -> if (ar) "تحقق من السؤال والصورة أو افتح الدرس مجددًا." else "Check the question and image, or reopen the lesson."
    TutorIssue.SAVE -> if (ar) "تعذّر تحديث المحادثة المحفوظة. أعد المحاولة." else "Could not update saved chat. Please retry."
    TutorIssue.IMAGE -> if (ar) "تعذّر استخدام الصورة. اختر صورة أصغر وتأكد من تفعيل السحابة." else "Choose a smaller image and make sure cloud tutoring is enabled."
    TutorIssue.SPEECH -> if (ar) "تعذّر استخدام الصوت. تحقق من توفر اللغة على الجهاز." else "Voice unavailable. Check installed languages."
}

private fun StudyLevel.label(ar: Boolean): String = when (this) {
    StudyLevel.PRIMARY -> if (ar) "مبسّط للصغار" else "Young learner"
    StudyLevel.STANDARD -> if (ar) "متوسط" else "Standard"
    StudyLevel.ADVANCED -> if (ar) "متقدم" else "Advanced"
}

@Composable
fun AiTutorScreen(s: TutorState, vm: AiTutorViewModel, ar: Boolean, online: Boolean) {
    fun lang(a: String, e: String) = if (ar) a else e
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val list = rememberLazyListState()
    var menu by remember { mutableStateOf(false) }
    var consent by remember { mutableStateOf(false) }
    var clear by remember { mutableStateOf(false) }
    var photo by remember { mutableStateOf<TutorPhoto?>(null) }
    var importing by remember { mutableStateOf(false) }
    val ready = !s.busy && !importing
    val reader = rememberTutorReader(ar) { vm.issue(TutorIssue.SPEECH) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null && s.cloud) scope.launch {
            importing = true
            try { photo = prepareTutorPhoto(context, uri) }
            catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { vm.issue(TutorIssue.IMAGE) }
            finally { importing = false }
        }
    }
    val speech = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { answer ->
        if (answer.resultCode == Activity.RESULT_OK && s.cloud) {
            val phrase = answer.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
            if (phrase.isNullOrBlank()) vm.issue(TutorIssue.SPEECH)
            else vm.edit((s.draft + " " + phrase).trim().take(1000))
        }
    }
    val questions = buildList {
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
                val status = when {
                    s.cloud && online -> lang("Gemini عبر رتقاء", "Gemini via Rtiqa")
                    else -> lang("على الجهاز", "On device")
                }
                Text("$status · ${s.level.label(ar)}", style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary, modifier = Modifier.testTag("tutor_mode"))
            }
            Box {
                IconButton(onClick = { menu = true }, modifier = Modifier.testTag("tutor_options")) {
                    Icon(Icons.Default.MoreVert, lang("خيارات المعلم", "Tutor options"))
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    if (s.owner?.signedIn == true) {
                        DropdownMenuItem(text = { Text(if (s.cloud) lang("استخدم الجهاز فقط", "Use device only")
                            else lang("استخدام Gemini", "Use Gemini")) },
                            enabled = ready && (online || s.cloud), onClick = {
                                menu = false
                                if (s.cloud) { photo = null; vm.setCloud(false) } else consent = true
                            })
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
                        onClick = { menu = false; clear = true }, enabled = !importing)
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
                Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
                    Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(if (s.lesson == null) lang("ماذا نكتشف اليوم؟", "What shall we explore?")
                            else lang("نتعلّم من هذا الدرس", "Study this lesson"),
                            style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text(when {
                            s.cloud && online -> lang("اسأل عن فكرة، أو أرسل صورة مسألة بعد إخفاء البيانات الشخصية. راجع الإجابة مع مصادرك.",
                                "Ask a question or attach a problem without personal details. Check the answer against your sources.")
                            s.lesson != null -> lang("اطلب ملخصًا أو اكتب كلمة من النص، ثم اختبر فهمك بتمرين من الدرس.",
                                "Ask for a summary or enter a term from the text. Check your understanding with a lesson exercise.")
                            else -> lang("أساعدك في الحساب والتمارين وخطط الدراسة حتى بلا إنترنت. افتح درسًا واختر «اسأل المعلم» للمراجعة.",
                                "Try arithmetic, practice or a study plan even offline. Open a lesson and choose Ask the tutor to review it.")
                        }, style = MaterialTheme.typography.bodyLarge)
                        if (!s.cloud && online && s.owner?.signedIn == true) {
                            OutlinedButton(onClick = { consent = true }, enabled = ready, modifier = Modifier.testTag("tutor_cloud")) {
                                Text(lang("تحقق من توفر Gemini", "Check Gemini access"))
                            }
                        } else if (s.owner?.signedIn != true) {
                            Text(lang("للدخول إلى الخدمات السحابية، سجّل الدخول أولًا.", "Sign in to check cloud access."),
                                style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
            s.turns.forEach { turn ->
                item { AiTutorBubble((if (turn.image) lang("صورة مرفقة\n", "Attached image\n") else "") + turn.question, true, ar) }
                item { AiTutorBubble(turn.answer, false, ar, turn.cloud, reader) }
            }
            s.pending?.let { pending -> item { AiTutorBubble(pending, true, ar) } }
        }
        if (!ready) LinearProgressIndicator(Modifier.fillMaxWidth())
        s.issue?.let { issue ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(issue.label(ar), color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f).testTag("ai_error_message"))
                IconButton(onClick = { vm.issue(null) }) { Icon(Icons.Default.Close, lang("إغلاق", "Dismiss")) }
            }
        }
        if (photo == null) LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(questions) { prompt ->
                SuggestionChip(onClick = { vm.send(prompt, ar, online) }, label = { Text(prompt) },
                    enabled = ready && s.draft.isBlank())
            }
        } else Row(verticalAlignment = Alignment.CenterVertically) {
            photo?.let { Image(it.preview.asImageBitmap(), null, Modifier.size(46.dp)) }
            Text(lang("تأكد من إخفاء البيانات الشخصية", "Remove personal details first"), Modifier.weight(1f).padding(8.dp),
                style = MaterialTheme.typography.bodySmall)
            IconButton(onClick = { photo = null }) { Icon(Icons.Default.Close, lang("إزالة الصورة", "Remove image")) }
        }
        Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (s.cloud && online) {
                IconButton(enabled = ready, onClick = {
                    try { picker.launch("image/*") } catch (_: Exception) { vm.issue(TutorIssue.IMAGE) }
                }) { Icon(Icons.Default.PhotoIcon, lang("اختيار صورة", "Attach image")) }
                IconButton(enabled = ready, onClick = {
                    try {
                        speech.launch(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                            putExtra(RecognizerIntent.EXTRA_LANGUAGE, if (ar) "ar" else "en")
                            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                        })
                    } catch (_: Exception) { vm.issue(TutorIssue.SPEECH) }
                }) { Icon(Icons.Default.Mic, lang("إملاء السؤال", "Dictate question")) }
            }
            OutlinedTextField(value = s.draft, onValueChange = vm::edit, enabled = ready,
                placeholder = { Text(lang("اكتب سؤالك…", "Ask a question…"), maxLines = 1) },
                modifier = Modifier.weight(1f).testTag("ai_chat_input"),
                shape = RoundedCornerShape(20.dp), maxLines = 3,
                supportingText = if (s.draft.length >= 900) { { Text("${s.draft.length}/1000") } } else null)
            Spacer(Modifier.width(4.dp))
            FilledIconButton(onClick = { vm.send(s.draft, ar, online, photo?.jpeg); photo = null },
                enabled = ready && s.draft.isNotBlank() && (photo == null || online && s.cloud),
                modifier = Modifier.testTag("ai_send_button")) {
                Icon(Icons.AutoMirrored.Filled.Send, lang("إرسال", "Send"))
            }
        }
    }
    if (consent || clear) AlertDialog(
        onDismissRequest = { consent = false; clear = false },
        title = { Text(if (clear) lang("مسح المحادثة؟", "Clear chat?") else lang("استخدام Gemini", "Use Gemini")) },
        text = { Text(if (clear) lang("سيُمسح السجل المحفوظ على هذا الجهاز.", "This also erases the saved chat on this device.")
            else lang("عند الموافقة، يرسل خادم رتقاء أسئلتك الجديدة وصور المسائل التي تختارها ومقتطفًا من الدرس وآخر ثلاث محادثات نصية سحابية إلى Gemini. لا تُرفق معلومات شخصية. الإملاء يستخدم خدمة الصوت في هاتفك. يمكنك العودة للوضع المحلي من الخيارات.",
                "Rtiqa will send your new questions, selected images, a lesson excerpt and up to three recent cloud exchanges to Gemini. Omit personal details. Dictation uses your phone’s speech service. Switch back to device mode in options.")) },
        confirmButton = { TextButton(onClick = {
            if (clear) { photo = null; vm.clear() } else vm.setCloud(true)
            consent = false
            clear = false
        }) { Text(if (clear) lang("مسح", "Clear") else lang("أوافق", "I agree")) } },
        dismissButton = { TextButton(onClick = { clear = false; consent = false }) { Text(lang("إلغاء", "Cancel")) } }
    )
}
