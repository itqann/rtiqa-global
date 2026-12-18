package com.rtiqa.feature.auth

import com.rtiqa.core.domain.model.UserProfile
import com.rtiqa.core.domain.repository.AuthRepositoryContract
import com.rtiqa.core.domain.result.RtiqaResult
import com.rtiqa.core.domain.usecase.LoginUseCase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LoginViewModelTest {

    private val testDispatcher = StandardTestDispatcher()

    private class FakeAuthRepository : AuthRepositoryContract {
        private val session = MutableStateFlow<UserProfile?>(null)

        override fun observeUserSession(): Flow<UserProfile?> = session

        override suspend fun login(email: String, pass: String): RtiqaResult<UserProfile> {
            val user = UserProfile("u1", "Alex", email, null, 100, 3, false, false)
            session.value = user
            return RtiqaResult.Success(user)
        }

        override suspend fun register(name: String, email: String, pass: String): RtiqaResult<Unit> =
            RtiqaResult.Success(Unit)

        override suspend fun logout(): RtiqaResult<Unit> {
            session.value = null
            return RtiqaResult.Success(Unit)
        }

        override suspend fun getCurrentUserId(): String? = session.value?.id

        override suspend fun resetPassword(email: String): RtiqaResult<Unit> = RtiqaResult.Success(Unit)
    }

    @Test fun successfulSignupClearsPasswordAndWaitsForConfirmation() = runTest {
        val repo = FakeAuthRepository()
        val vm = RegisterViewModel(com.rtiqa.core.domain.usecase.RegisterUseCase(repo))
        vm.onAction(RegisterUiAction.NameChanged("Alex"))
        vm.onAction(RegisterUiAction.EmailChanged("alex@example.invalid"))
        vm.onAction(RegisterUiAction.PasswordChanged("Password-1234"))
        vm.onAction(RegisterUiAction.SubmitRegister)
        testDispatcher.scheduler.advanceUntilIdle()
        assertEquals(true, vm.currentState.awaitingConfirmation)
        assertEquals("", vm.currentState.password)
        assertEquals(null, repo.getCurrentUserId())
    }

    private class GoogleRepo : com.rtiqa.core.domain.repository.GoogleLoginContract {
        var available = true
        var requests = 0
        var logins = 0
        private val challenge = com.rtiqa.core.domain.repository.GoogleLoginChallenge(
            "ab".repeat(32), "1234-web.apps.googleusercontent.com", 1_800_000_000, 0)
        override suspend fun googleAvailable() = available
        override suspend fun googleChallenge() = RtiqaResult.Success(challenge).also { requests++ }
        override suspend fun loginWithGoogle(idToken: String, challenge: com.rtiqa.core.domain.repository.GoogleLoginChallenge):
            RtiqaResult<UserProfile> {
            logins++
            assertEquals(this.challenge, challenge)
            return RtiqaResult.Success(UserProfile("google-user", "Alex", "alex@gmail.com", null, 0, 0, false, false))
        }
    }

    @Test fun googleCancelDoesNotCreateSessionAndAllowsPasswordFallback() = runTest {
        val repo = FakeAuthRepository()
        val google = GoogleRepo()
        val vm = LoginViewModel(LoginUseCase(repo), googleLogin = google)
        vm.loadGoogleAvailability()
        vm.signInWithGoogle { null }
        assertEquals(1, google.requests)
        assertEquals(0, google.logins)
        assertEquals(false, vm.currentState.isLoading)
        assertEquals(null, vm.currentState.errorMessage)
        vm.onAction(LoginUiAction.EmailChanged("alex@rtiqa.com"))
        vm.onAction(LoginUiAction.PasswordChanged("password123"))
        vm.onAction(LoginUiAction.SubmitLogin)
        testDispatcher.scheduler.advanceUntilIdle()
        assertEquals("u1", repo.getCurrentUserId())
    }

    @Test fun googleExplicitSelectionSubmitsOnlyOneCredentialAndClearsPassword() = runTest {
        val google = GoogleRepo()
        val vm = LoginViewModel(LoginUseCase(FakeAuthRepository()), googleLogin = google)
        vm.onAction(LoginUiAction.PasswordChanged("old password"))
        vm.loadGoogleAvailability()
        vm.signInWithGoogle {
            vm.signInWithGoogle { error("Concurrent credential picker") }
            "test-google-token"
        }
        assertEquals(1, google.requests)
        assertEquals(1, google.logins)
        assertEquals("", vm.currentState.password)
        assertEquals(false, vm.currentState.isLoading)
    }

    @Test fun disabledGoogleNeverStartsPicker() = runTest {
        val google = GoogleRepo().apply { available = false }
        val vm = LoginViewModel(LoginUseCase(FakeAuthRepository()), googleLogin = google)
        vm.loadGoogleAvailability()
        vm.signInWithGoogle { error("Disabled provider") }
        assertEquals(0, google.requests)
        // The existing screen/ViewModel sees the server's newly available capability.
        google.available = true
        vm.loadGoogleAvailability()
        assertEquals(true, vm.currentState.googleEnabled)
        vm.signInWithGoogle { "test-google-token" }
        assertEquals(1, google.requests)
        assertEquals(1, google.logins)
    }

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun loginAction_updatesEmailAndPasswordState() {
        val repo = FakeAuthRepository()
        val viewModel = LoginViewModel(LoginUseCase(repo))

        viewModel.onAction(LoginUiAction.EmailChanged("alex@rtiqa.com"))
        viewModel.onAction(LoginUiAction.PasswordChanged("password123"))

        assertEquals("alex@rtiqa.com", viewModel.currentState.email)
        assertEquals("password123", viewModel.currentState.password)
    }

    @Test
    fun submitLogin_success_triggersUserSession() = runTest {
        val repo = FakeAuthRepository()
        val viewModel = LoginViewModel(LoginUseCase(repo))

        viewModel.onAction(LoginUiAction.EmailChanged("alex@rtiqa.com"))
        viewModel.onAction(LoginUiAction.PasswordChanged("password123"))
        viewModel.onAction(LoginUiAction.SubmitLogin)

        testDispatcher.scheduler.advanceUntilIdle()
        assertEquals("u1", repo.getCurrentUserId())
        assertEquals("", viewModel.currentState.password)
        assertEquals("alex@rtiqa.com", viewModel.currentState.email)
    }
}
