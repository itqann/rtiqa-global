package com.rtiqa.feature.auth

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.rtiqa.core.domain.repository.AuthRepositoryContract
import com.rtiqa.core.domain.usecase.LoginUseCase
import com.rtiqa.core.domain.usecase.RegisterUseCase
import com.rtiqa.core.domain.usecase.ResetPasswordUseCase

class LoginViewModelFactory(
    private val authRepository: AuthRepositoryContract
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        val loginUseCase = LoginUseCase(authRepository)
        val resetPasswordUseCase = ResetPasswordUseCase(authRepository)
        return LoginViewModel(loginUseCase, resetPasswordUseCase,
            authRepository as? com.rtiqa.core.domain.repository.GoogleLoginContract) as T
    }
}

class RegisterViewModelFactory(
    private val authRepository: AuthRepositoryContract
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        val registerUseCase = RegisterUseCase(authRepository)
        return RegisterViewModel(registerUseCase) as T
    }
}
