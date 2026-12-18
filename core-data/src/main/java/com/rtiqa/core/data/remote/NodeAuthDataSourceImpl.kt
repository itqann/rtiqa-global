package com.rtiqa.core.data.remote

import com.rtiqa.core.domain.repository.AuthRemoteDataSource
import com.rtiqa.core.domain.repository.AuthRepositoryContract
import com.rtiqa.core.domain.repository.RemoteAuthUser
import com.rtiqa.core.domain.result.RtiqaResult
import com.rtiqa.core.domain.result.map

/** Existing callers use the same grant validation, rotation and account cleanup as the UI. */
class NodeAuthDataSourceImpl(
    private val accounts: AuthRepositoryContract
) : AuthRemoteDataSource {
    override suspend fun login(email: String, pass: String) =
        accounts.login(email, pass).map { RemoteAuthUser(it.id, it.email, it.name) }

    override suspend fun register(name: String, email: String, pass: String): RtiqaResult<RemoteAuthUser?> =
        accounts.register(name, email, pass).map { null }

    override suspend fun resetPassword(email: String) = accounts.resetPassword(email)
    override suspend fun logout() = accounts.logout()
    override suspend fun getCurrentUserId() = accounts.getCurrentUserId()
}
