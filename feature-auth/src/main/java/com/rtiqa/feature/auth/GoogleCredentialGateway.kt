package com.rtiqa.feature.auth

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.rtiqa.core.domain.repository.GoogleLoginChallenge
import java.security.MessageDigest

private tailrec fun activity(context: Context): Activity? = when (context) {
    is Activity -> context
    is ContextWrapper -> if (context.baseContext !== context) activity(context.baseContext) else null
    else -> null
}

/** Explicit account picker, no automatic sign-in, no access token or extra Google scopes. */
internal suspend fun requestGoogleIdToken(context: Context, challenge: GoogleLoginChallenge): String? {
    val host = checkNotNull(activity(context)) { "No active sign-in screen" }
    check(!host.isFinishing && !host.isDestroyed)
    val hashedNonce = MessageDigest.getInstance("SHA-256")
        .digest(challenge.nonce.toByteArray(Charsets.US_ASCII))
        .joinToString("") { "%02x".format(it.toInt() and 255) }
    val option = GetSignInWithGoogleOption.Builder(challenge.webClientId)
        .setNonce(hashedNonce).build()
    val request = GetCredentialRequest.Builder().addCredentialOption(option).build()
    val credential = try {
        CredentialManager.create(host).getCredential(context = host, request = request).credential
    } catch (_: GetCredentialCancellationException) { return null }
    check(credential is CustomCredential &&
        credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL)
    return GoogleIdTokenCredential.createFrom(credential.data).idToken
}
