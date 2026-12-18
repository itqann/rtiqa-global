package com.rtiqa.feature.auth

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rtiqa.core.ui.button.RdsPrimaryButton
import com.rtiqa.core.ui.input.RdsTextField
import com.rtiqa.feature.auth.R

@Composable
fun RegisterScreen(
    viewModel: RegisterViewModel,
    resend: suspend (String) -> com.rtiqa.core.domain.result.RtiqaResult<Unit>,
    confirm: suspend (String, String) -> com.rtiqa.core.domain.result.RtiqaResult<Unit>,
    onNavigateToLogin: () -> Unit,
    onBack: () -> Unit,
    isArabic: Boolean = true,
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsState()
    var repeated by remember { mutableStateOf("") }
    var mismatch by remember { mutableStateOf(false) }

    androidx.compose.runtime.LaunchedEffect(uiState.awaitingConfirmation) {
        if (uiState.awaitingConfirmation) repeated = ""
    }

    Scaffold(
        modifier = modifier.testTag("register_screen"),
        topBar = {
            AuthTopAppBar(
                title = stringResource(R.string.create_account),
                onBack = onBack,
                backButtonTestTag = "register_back_button"
            )
        }
    ) { innerPadding ->
        AuthScreenLayout(innerPadding = innerPadding) {
            if (uiState.awaitingConfirmation) {
                EmailConfirmation(uiState.email.trim(), resend, confirm, onNavigateToLogin)
                return@AuthScreenLayout
            }
            AuthHeader(
                icon = Icons.Default.Person,
                iconContentDescription = stringResource(R.string.create_account),
                title = stringResource(R.string.create_account),
                subtitle = stringResource(R.string.welcome_subtitle),
                titleFontSize = 26.sp
            )

            AuthCard {
                RdsTextField(
                    value = uiState.name,
                    onValueChange = { viewModel.onAction(RegisterUiAction.NameChanged(it)) },
                    label = stringResource(R.string.full_name),
                    leadingIcon = Icons.Default.Person,
                    testTag = "register_name_input"
                )

                Spacer(modifier = Modifier.height(16.dp))

                AuthEmailField(
                    value = uiState.email,
                    onValueChange = { viewModel.onAction(RegisterUiAction.EmailChanged(it)) },
                    testTag = "register_email_input"
                )

                Spacer(modifier = Modifier.height(16.dp))

                androidx.compose.material3.Text(stringResource(R.string.password_policy))
                AuthPasswordField(
                    value = uiState.password,
                    onValueChange = {
                        mismatch = false
                        viewModel.onAction(RegisterUiAction.PasswordChanged(it))
                    },
                    testTag = "register_password_input"
                )

                AuthPasswordField(
                    value = repeated, label = stringResource(R.string.confirm_password),
                    onValueChange = { repeated = it; mismatch = false },
                    testTag = "register_repeat_password"
                )
                AuthErrorMessage(message = if (mismatch) stringResource(R.string.mismatch)
                    else authMessage(uiState.errorMessage))

                Spacer(modifier = Modifier.height(24.dp))

                RdsPrimaryButton(
                    text = stringResource(R.string.create_account),
                    onClick = {
                        mismatch = uiState.password != repeated
                        if (!mismatch && !uiState.isLoading) {
                            viewModel.onAction(RegisterUiAction.SubmitRegister)
                        }
                    },
                    isLoading = uiState.isLoading,
                    modifier = Modifier.fillMaxWidth(),
                    testTag = "register_submit_button"
                )
            }

            Spacer(modifier = Modifier.height(24.dp))

            AuthBottomPrompt(
                promptText = stringResource(R.string.already_have_account),
                actionText = stringResource(R.string.login),
                onActionClick = { if (!uiState.isLoading) onNavigateToLogin() },
                testTag = "register_login_link"
            )
        }
    }
}
