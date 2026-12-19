package com.cinebook.mobile.data.repository

import com.cinebook.mobile.data.remote.LoginRequest
import com.cinebook.mobile.data.remote.RegisterRequest
import com.cinebook.mobile.data.remote.SessionManager

class AuthRepository(private val session: SessionManager) {
    val identity = session.identity
    suspend fun register(request: RegisterRequest) = session.register(request)
    suspend fun login(request: LoginRequest) = session.login(request)
    suspend fun me() = session.me()
    suspend fun logout() = session.logout()
}
