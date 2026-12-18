package com.rtiqa.feature.auth

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import com.rtiqa.core.domain.result.RtiqaResult
import kotlinx.coroutines.launch

@Composable
internal fun authMessage(reason: String?): String? = reason?.let {
    stringResource(when (it) {
        "credentials" -> R.string.auth_credentials
        "unconfirmed" -> R.string.auth_pending
        "throttled" -> R.string.auth_wait
        "unavailable" -> R.string.auth_down
        "google_failed" -> R.string.google_sign_in_failed
        else -> R.string.auth_invalid
    })
}

@Composable
internal fun EmailConfirmation(
    email: String,
    resend: suspend (String) -> RtiqaResult<Unit>,
    confirm: suspend (String, String) -> RtiqaResult<Unit>,
    onLogin: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var code by remember(email) { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var message by remember(email) { mutableStateOf<Int?>(null) }
    fun send(verify: Boolean) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                val result = if (verify) confirm(email, code) else resend(email)
                code = ""
                message = when {
                    result is RtiqaResult.Success -> if (verify) R.string.confirmed else R.string.resend_info
                    result is RtiqaResult.Error && result.error.message == "throttled" -> R.string.auth_wait
                    result is RtiqaResult.Error && result.error.message == "unavailable" -> R.string.auth_down
                    else -> R.string.invalid_code
                }
            } finally { busy = false }
        }
    }
    AuthCard {
        Text(stringResource(R.string.confirm_title), style = MaterialTheme.typography.titleLarge)
        Text(email)
        if (message != R.string.confirmed) {
            Text(stringResource(R.string.confirm_hint))
            OutlinedTextField(
                value = code, onValueChange = { code = it.filter { ch -> ch in '0'..'9' }.take(10) },
                label = { Text(stringResource(R.string.recovery_code)) },
                singleLine = true, enabled = !busy, modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword)
            )
            Button(enabled = !busy && code.length in 6..10, onClick = { send(true) }) {
                Text(stringResource(R.string.confirm_title))
            }
            TextButton(enabled = !busy, onClick = { send(false) }) { Text(stringResource(R.string.resend)) }
        }
        if (busy) CircularProgressIndicator()
        message?.let { Text(stringResource(it)) }
        OutlinedButton(enabled = !busy, onClick = onLogin) { Text(stringResource(R.string.login)) }
    }
}
