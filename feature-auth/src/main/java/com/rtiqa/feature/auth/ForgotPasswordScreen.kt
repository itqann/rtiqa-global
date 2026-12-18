package com.rtiqa.feature.auth

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import kotlinx.coroutines.launch
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rtiqa.core.ui.button.RdsPrimaryButton
import com.rtiqa.core.domain.result.RtiqaResult

@Composable
fun ForgotPasswordScreen(
    viewModel: LoginViewModel,
    completeRecovery: suspend (String, String, String) -> RtiqaResult<Unit>,
    onBack: () -> Unit,
    isArabic: Boolean = true,
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsState()
    var code by remember(uiState.email) { mutableStateOf("") }
    var password by remember(uiState.email) { mutableStateOf("") }
    var repeatPassword by remember(uiState.email) { mutableStateOf("") }
    val mismatch = stringResource(R.string.mismatch)
    val changed = stringResource(R.string.recovery_done)
    val context = androidx.compose.ui.platform.LocalContext.current
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val failure = stringResource(R.string.recovery_failed)
    val unavailable = stringResource(R.string.auth_down)
    val throttled = stringResource(R.string.auth_wait)
    val sent = stringResource(R.string.recovery_sent)
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(key1 = viewModel) {
        viewModel.uiEvent.collect { event ->
            when (event) {
                is LoginUiEvent.ShowMessage -> snackbarHostState.showSnackbar(if (event.message == "RECOVERY_REQUESTED") sent else failure)
                else -> {}
            }
        }
    }

    Scaffold(
        modifier = modifier.testTag("forgot_password_screen"),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            AuthTopAppBar(
                title = stringResource(R.string.reset_password),
                onBack = onBack,
                backButtonTestTag = "forgot_password_back_button"
            )
        }
    ) { innerPadding ->
        AuthScreenLayout(innerPadding = innerPadding) {
            AuthHeader(
                icon = Icons.Default.Lock,
                iconContentDescription = stringResource(R.string.reset_password),
                title = stringResource(R.string.forgot_password_question),
                subtitle = stringResource(R.string.reset_password_instruction),
                titleFontSize = 24.sp
            )

            AuthCard {
                AuthEmailField(
                    value = uiState.email,
                    onValueChange = { viewModel.onAction(LoginUiAction.EmailChanged(it)) },
                    isError = uiState.emailError != null,
                    errorMessage = authMessage(uiState.emailError),
                    testTag = "forgot_password_email_input"
                )

                AuthErrorMessage(message = authMessage(uiState.errorMessage))

                Spacer(modifier = Modifier.height(24.dp))

                RdsPrimaryButton(
                    text = stringResource(R.string.send_reset_link),
                    onClick = { if (!busy) viewModel.onAction(LoginUiAction.RequestPasswordReset) },
                    isLoading = uiState.isLoading,
                    modifier = Modifier.fillMaxWidth(),
                    testTag = "forgot_password_submit_button"
                )
                androidx.compose.material3.OutlinedTextField(
                    value = code, onValueChange = { code = it.filter { ch -> ch in '0'..'9' }.take(10) },
                    label = { androidx.compose.material3.Text(stringResource(R.string.recovery_code)) },
                    singleLine = true, modifier = Modifier.fillMaxWidth()
                )
                androidx.compose.material3.Text(stringResource(R.string.password_policy))
                AuthPasswordField(value = password, onValueChange = { password = it })
                AuthPasswordField(value = repeatPassword, onValueChange = { repeatPassword = it },
                    label = stringResource(R.string.confirm_password), testTag = "repeat_password")
                RdsPrimaryButton(
                    text = stringResource(R.string.recovery_confirm),
                    onClick = {
                        if (!busy && !uiState.isLoading) scope.launch {
                            busy = true
                            try {
                                if (password != repeatPassword) {
                                    snackbarHostState.showSnackbar(mismatch)
                                } else if (code.length !in 6..10 ||
                                    !com.rtiqa.core.domain.validation.PasswordValidator.validate(password).isValid()) {
                                    snackbarHostState.showSnackbar(failure)
                                } else {
                                    val result = completeRecovery(uiState.email, code, password)
                                    if (result !is RtiqaResult.Success) {
                                        val reason = (result as? RtiqaResult.Error)?.error?.message
                                        snackbarHostState.showSnackbar(when (reason) {
                                            "unavailable" -> unavailable
                                            "throttled" -> throttled
                                            else -> failure
                                        })
                                        return@launch
                                    }
                                    password = ""
                                    code = ""
                                    repeatPassword = ""
                                    android.widget.Toast.makeText(context, changed, android.widget.Toast.LENGTH_LONG).show()
                                    onBack()
                                }
                            } catch (e: kotlinx.coroutines.CancellationException) {
                                throw e
                            } catch (_: Exception) {
                                snackbarHostState.showSnackbar(failure)
                            } finally { busy = false }
                        }
                    },
                    isLoading = busy, modifier = Modifier.fillMaxWidth(),
                    testTag = "confirm_reset"
                )
            }
        }
    }
}
