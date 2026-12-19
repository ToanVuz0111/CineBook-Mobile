package com.cinebook.mobile.data.remote

import com.cinebook.mobile.data.model.ApiErrorDto
import com.cinebook.mobile.data.model.CsrfDto
import com.squareup.moshi.JsonDataException
import com.squareup.moshi.JsonEncodingException
import com.squareup.moshi.Moshi
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.RequestBody
import okio.BufferedSink
import retrofit2.Call
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import java.io.EOFException
import java.io.IOException
import java.net.SocketTimeoutException

class NetworkFailure(val error: NetworkError) : Exception("CineBook request failed")

class ApiClient(baseUrl: String?, moshi: Moshi) {
    internal val cookies = SessionCookieJar(baseUrl?.toHttpUrl())
    internal var csrf: CsrfDto? = null
    private val errors = moshi.adapter(ApiErrorDto::class.java)
    private val http = OkHttpClient.Builder()
        .cookieJar(cookies)
        .retryOnConnectionFailure(false)
        .followRedirects(false)
        .followSslRedirects(false)
        .addInterceptor { chain ->
            val request = chain.request()
            if (!cookies.accepts(request.url)) throw NetworkFailure(NetworkError.InvalidResponse)
            val body = request.body
            if (request.method in setOf("GET", "HEAD")) return@addInterceptor chain.proceed(request)
            val token = csrf ?: throw NetworkFailure(NetworkError.InvalidResponse)
            // One-shot also suppresses follow-ups such as 503 with Retry-After: 0.
            val once = object : RequestBody() {
                override fun contentType() = body?.contentType()
                override fun contentLength() = body?.contentLength() ?: 0L
                override fun isOneShot() = true
                override fun writeTo(sink: BufferedSink) { body?.writeTo(sink) }
            }
            chain.proceed(request.newBuilder().header(token.headerName, token.token)
                .method(request.method, once).build())
        }.build()
    private val retrofit = baseUrl?.let {
        Retrofit.Builder().baseUrl(it).client(http)
            .addConverterFactory(MoshiConverterFactory.create(moshi)).build()
    }

    fun <S> service(type: Class<S>): S =
        (retrofit ?: throw NetworkFailure(NetworkError.Unconfigured)).create(type)

    internal fun <T> execute(call: Call<T>): Response<T> {
        val response = try {
            call.execute()
        } catch (e: JsonDataException) {
            throw NetworkFailure(NetworkError.InvalidResponse)
        } catch (e: JsonEncodingException) {
            throw NetworkFailure(NetworkError.InvalidResponse)
        } catch (e: EOFException) {
            throw NetworkFailure(NetworkError.InvalidResponse)
        } catch (e: SocketTimeoutException) {
            throw NetworkFailure(NetworkError.Timeout)
        } catch (e: IOException) {
            throw NetworkFailure(NetworkError.Connection)
        }
        if (!response.isSuccessful) {
            val decoded = response.errorBody()?.use {
                try { errors.fromJson(it.source()) }
                catch (e: IOException) { null }
                catch (e: JsonDataException) { null }
            }
            // Keep machine-readable codes but never forward server diagnostics to a screen.
            val safe = decoded?.takeIf { it.code.matches(Regex("[A-Z][A-Z0-9_]{0,63}")) }
                ?.copy(message = "Request failed", fieldErrors = decoded.fieldErrors
                    ?.filterKeys { it.matches(Regex("[a-zA-Z][a-zA-Z0-9]{0,39}")) }
                    ?.mapValues { "Invalid value" })
            throw NetworkFailure(NetworkError.Http(response.code(), safe))
        }
        return response
    }

    internal fun <T> body(call: Call<T>): T =
        execute(call).body() ?: throw NetworkFailure(NetworkError.InvalidResponse)
}
