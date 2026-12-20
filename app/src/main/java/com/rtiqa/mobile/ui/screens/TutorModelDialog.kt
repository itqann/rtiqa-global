package com.rtiqa.mobile.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.rtiqa.mobile.data.tutor.PackIssue
import com.rtiqa.mobile.ui.viewmodel.AiTutorViewModel

@Composable
internal fun TutorModelDialog(vm: AiTutorViewModel, ar: Boolean, active: Boolean, dismiss: () -> Unit) {
    fun l(a: String, e: String) = if (ar) a else e
    val pack = vm.model ?: return
    val state by pack.status.collectAsState()
    val context = LocalContext.current
    var remove by remember { mutableStateOf(false) }
    var notices by remember { mutableStateOf(false) }
    var pickerError by remember { mutableStateOf(false) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.installModel(uri)
    }
    if (notices) {
        val text = remember(context) {
            context.assets.open("tutor-notices.txt").bufferedReader().use { it.readText() }
        }
        AlertDialog(onDismissRequest = { notices = false },
            title = { Text(l("تراخيص النموذج والمحرّك", "Model and runtime notices")) },
            text = { Text(text, Modifier.verticalScroll(rememberScrollState()), style = MaterialTheme.typography.bodySmall) },
            confirmButton = { TextButton(onClick = { notices = false }) { Text(l("رجوع", "Back")) } })
        return
    }
    if (remove) {
        AlertDialog(onDismissRequest = { remove = false },
            title = { Text(l("حذف ملف النموذج من الجهاز؟", "Delete the model from this device?")) },
            text = { Text(l("لن يتغيّر تقدّمك أو سجلّ المحادثة. سيُحذف الملف لجميع مستخدمي الجهاز.",
                "This removes the file for everyone using this device. Progress and chat stay unchanged.")) },
            confirmButton = { TextButton(onClick = { vm.removeModel(); remove = false }) { Text(l("حذف", "Delete")) } },
            dismissButton = { TextButton(onClick = { remove = false }) { Text(l("إلغاء", "Cancel")) } })
        return
    }
    val error = when (state.issue) {
        PackIssue.INCOMPATIBLE -> l("يحتاج النموذج إلى هاتف ARM بمعمارية 64 بت وذاكرة مناسبة. الأنشطة الأساسية متاحة دائمًا.",
            "The model requires a 64-bit ARM phone with sufficient memory. The core activities are still available.")
        PackIssue.STORAGE -> l("حرّر مساحة تخزين ثم أعد المحاولة.", "Free up storage and retry.")
        PackIssue.FILE -> l("الملف ناقص أو غير مطابق للنسخة المعتمدة.", "The file is incomplete or differs from the supported model.")
        PackIssue.TRANSFER -> l("تعذّر إتمام العملية. تحقّق من الاتصال ومساحة التخزين ثم أعد المحاولة.",
            "Could not complete this action. Check connectivity and storage, then try again.")
        PackIssue.MEMORY -> l("الذاكرة المتاحة غير كافية الآن. أغلق بعض التطبيقات وحاول مجددًا.",
            "Not enough free memory right now. Close other apps and retry.")
        PackIssue.INFERENCE -> l("تعذّر تقديم شرح مناسب. جرّب سؤالًا أقصر.", "No suitable explanation was available. Try a shorter question.")
        null -> null
    }
    val percent = state.percent
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(l("نموذج الشرح على الجهاز", "On-device explanations")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Qwen3-0.6B · Q8_0", style = MaterialTheme.typography.titleMedium)
                Text(l("يساعد في شرح الأسئلة الدراسية بالعربية والإنجليزية دون اتصال. يعمل على الهاتف وقد يخطئ. لا تكتب معلومات شخصية.",
                    "Explain study questions in Arabic or English offline. The model runs on this phone and can be wrong. Omit personal details."))
                if (error != null) Text(error, color = MaterialTheme.colorScheme.error)
                when {
                    percent != null -> {
                        LinearProgressIndicator(progress = { percent / 100f }, modifier = Modifier.fillMaxWidth())
                        Text(l("تجهيز النموذج $percent٪", "Preparing model $percent%"))
                        OutlinedButton(onClick = vm::stopTransfer) { Text(l("إيقاف", "Stop")) }
                    }
                    state.installed -> {
                        Text(l("الملف جاهز. يخصّ التفعيل هذه المحادثة فقط. تبقى التمارين والتصحيح على الجهاز.",
                            "The file is ready. Enabling applies to this chat only. Practice and grading stay on the phone."))
                        Button(modifier = Modifier.fillMaxWidth().testTag("tutor_model_enable"), onClick = {
                            vm.enableModel(!active)
                            dismiss()
                        }) {
                            Text(if (active) l("إيقاف النموذج", "Turn model off") else l("تشغيل النموذج", "Use model"))
                        }
                    }
                    state.issue != PackIssue.INCOMPATIBLE -> {
                        Text(l("تنزيل اختياري بحجم ٦٣٩ ميغابايت تقريبًا. يفضّل اتصال واي فاي. يتصل التنزيل بموقع Hugging Face دون إرسال محادثاتك.",
                            "Optional download of about 639 MB. Wi-Fi recommended. The download connects to Hugging Face without sending chats."))
                        Button(onClick = { pickerError = false; vm.installModel(null) },
                            modifier = Modifier.fillMaxWidth().testTag("tutor_model_download")) {
                            Text(if (state.partial) l("متابعة التنزيل", "Resume download") else l("تنزيل النموذج", "Download model"))
                        }
                        OutlinedButton(onClick = {
                            pickerError = false
                            try { pick.launch(arrayOf("*/*")) } catch (_: Exception) { pickerError = true }
                        }, modifier = Modifier.fillMaxWidth().testTag("tutor_model_import")) {
                            Text(l("استيراد ملف من الجهاز", "Import file from device"))
                        }
                        Text("Qwen3-0.6B-Q8_0.gguf", style = MaterialTheme.typography.labelSmall)
                        if (pickerError) Text(l("تعذّر فتح تطبيق الملفات.", "Cannot open the file picker."))
                    }
                }
                if (percent == null && (state.installed || state.partial || state.issue == PackIssue.FILE)) {
                    TextButton(onClick = { remove = true }) { Text(l("حذف الملف", "Delete file")) }
                }
                TextButton(onClick = { notices = true }) { Text(l("التراخيص", "Licenses")) }
            }
        },
        confirmButton = { TextButton(onClick = dismiss) { Text(l("إغلاق", "Close")) } }
    )
}
