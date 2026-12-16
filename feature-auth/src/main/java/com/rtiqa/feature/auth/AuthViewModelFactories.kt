package com.rtiqa.feature.auth

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.rtiqa.core.domain.model.UserProfile
import com.rtiqa.core.domain.repository.AuthRepositoryContract
import com.rtiqa.core.domain.result.RtiqaResult
import com.rtiqa.core.domain.usecase.LoginUseCase
import com.rtiqa.core.domain.usecase.ObserveUserSessionUseCase
import com.rtiqa.core.domain.usecase.RegisterUseCase
import com.rtiqa.core.domain.usecase.ResetPasswordUseCase
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow

class LoginViewModelFactory(
    private val authRepository: AuthRepositoryContract
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        val loginUseCase = LoginUseCase(authRepository)
        val observeUserSessionUseCase = ObserveUserSessionUseCase(authRepository)
        val resetPasswordUseCase = ResetPasswordUseCase(authRepository)
        return LoginViewModel(loginUseCase, observeUserSessionUseCase, resetPasswordUseCase) as T
    }
}

class RegisterViewModelFactory(
    private val authRepository: AuthRepositoryContract
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        val registerUseCase = RegisterUseCase(authRepository)
        val observeUserSessionUseCase = ObserveUserSessionUseCase(authRepository)
        return RegisterViewModel(registerUseCase, observeUserSessionUseCase) as T
    }
}
