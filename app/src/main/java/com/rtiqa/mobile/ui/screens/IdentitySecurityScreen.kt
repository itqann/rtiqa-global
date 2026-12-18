package com.rtiqa.mobile.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.rtiqa.core.network.api.NetworkUserDto
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
fun IdentitySecurityScreen(
    isArabic: Boolean,
    onBack: () -> Unit,
    loadProfile: suspend () -> NetworkUserDto?,
    rename: suspend (String) -> Boolean,
    logoutEverywhere: () -> Unit,
    requestReview: suspend (String) -> Unit
) {
    fun label(ar: String, en: String) = if (isArabic) ar else en
    var account by remember { mutableStateOf<NetworkUserDto?>(null) }
    var busy by remember { mutableStateOf(true) }
    var pending by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val actions = mapOf(
        "EXPORT" to label("طلب نسخة من بياناتي", "Request my data"),
        "ERASURE" to label("طلب حذف حسابي", "Request account deletion"),
        "REVOKE_CONSENT" to label("سحب موافقات القاصرين المرتبطة بحسابي", "Withdraw linked guardian consents")
    )
    LaunchedEffect(Unit) {
        try { account = loadProfile() }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { account = null }
        finally { busy = false }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)) {
        TextButton(onClick = onBack) { Text(label("رجوع", "Back")) }
        Text(label("الهوية والخصوصية", "Identity and privacy"), style = MaterialTheme.typography.headlineSmall)
        if (busy) CircularProgressIndicator()
        if (account == null && !busy) Text(label("سجّل الدخول وتحقق من الاتصال", "Sign in and check your connection"))
        account?.let { user ->
            Text(user.email)
            var name by remember(user.name) { mutableStateOf(user.name) }
            OutlinedTextField(value = name, onValueChange = { name = it }, singleLine = true,
                enabled = !busy, label = { Text(label("اسم العرض", "Display name")) })
            Button(enabled = !busy && name.trim() != user.name && name.trim().length in 2..80,
                onClick = {
                    busy = true
                    scope.launch {
                        try {
                            check(rename(name))
                            account = loadProfile()
                            check(account?.name == name.trim())
                            message = label("حُفظ اسم العرض.", "Display name saved.")
                        } catch (e: CancellationException) { throw e }
                        catch (_: Exception) { message = label("تعذّر تأكيد الحفظ.", "Could not confirm the update.") }
                        finally { busy = false }
                    }
                }) { Text(label("حفظ الاسم", "Save name")) }
            val safety = user.childSafety
            Text(when {
                safety == null -> label("تعذّر التحقق من حالة الحماية", "Safety status unavailable")
                !safety.isChildMode -> label("حساب بالغ", "Adult account")
                safety.parentConsentVerified -> label("موافقة ولي الأمر سارية", "Guardian consent is active")
                else -> label("المحتوى محجوب لحين التحقق", "Content restricted pending verification")
            })
            actions.forEach { (action, title) ->
                OutlinedButton(enabled = !busy, onClick = { pending = action }) { Text(title) }
            }
        }
        OutlinedButton(enabled = !busy, onClick = { pending = "SIGN_OUT" }) {
            Text(label("تسجيل الخروج من كل الأجهزة", "Sign out on all devices"))
        }
        if (message.isNotEmpty()) Text(message)
    }
    pending?.let { action ->
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text(actions[action] ?: label("إنهاء كل الجلسات", "End all sessions")) },
            text = { Text(if (action == "SIGN_OUT")
                label("ستحتاج إلى تسجيل الدخول مجددًا على كل الأجهزة.", "You will need to sign in again on each device.")
            else if (action == "REVOKE_CONSENT")
                label("يتوقف الوصول المرتبط بالموافقات فورًا.", "Linked consent access stops immediately.")
            else label("سيُسجّل طلب للمراجعة والتحقق من الهوية.", "This submits a request for identity verification and review.")) },
            dismissButton = { TextButton(onClick = { pending = null }) { Text(label("إلغاء","Cancel")) } },
            confirmButton = {
                Button(onClick = {
                    pending = null
                    if (action == "SIGN_OUT") {
                        logoutEverywhere()
                        return@Button
                    }
                    busy = true
                    scope.launch {
                        try {
                            requestReview(action)
                            message = label("استُلم طلبك للمراجعة.", "Your request was received for review.")
                            if (action == "REVOKE_CONSENT") {
                                account = null
                                account = loadProfile()
                            }
                        } catch (e: CancellationException) { throw e }
                        catch (_: Exception) { message = label("تعذّر تأكيد الحالة. تحقق من الاتصال.", "Could not confirm status. Check your connection.") }
                        finally { busy = false }
                    }
                }) { Text(label("تأكيد", "Confirm")) }
            }
        )
    }
}
