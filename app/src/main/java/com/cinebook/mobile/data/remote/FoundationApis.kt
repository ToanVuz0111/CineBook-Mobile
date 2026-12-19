package com.cinebook.mobile.data.remote

import com.cinebook.mobile.data.model.CsrfDto
import com.cinebook.mobile.data.model.IdentityDto
import retrofit2.Call
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST

class LoginRequest(val username: String, val password: String)
class RegisterRequest(val username: String, val password: String, val fullName: String, val email: String?)
data class RegistrationDto(val userId: Int, val username: String, val fullName: String, val roles: List<String>)
data class HealthDto(val application: String, val status: String)

interface HealthApi {
    @GET("health") fun health(): Call<HealthDto>
}

internal interface AuthApi {
    @GET("auth/csrf") fun csrf(): Call<CsrfDto>
    @POST("auth/register") fun register(@Body request: RegisterRequest): Call<RegistrationDto>
    @POST("auth/login") fun login(@Body request: LoginRequest): Call<IdentityDto>
    @GET("auth/me") fun me(): Call<IdentityDto>
    @POST("auth/logout") fun logout(): Call<Void>
}
