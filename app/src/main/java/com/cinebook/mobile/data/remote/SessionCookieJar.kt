package com.cinebook.mobile.data.remote

import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl

internal class SessionCookieJar(private val origin: HttpUrl?) : CookieJar {
    private val cookies = mutableListOf<Cookie>()

    fun accepts(url: HttpUrl) = origin != null && url.scheme == origin.scheme &&
        url.host == origin.host && url.port == origin.port

    @Synchronized override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        if (!accepts(url)) return
        for (cookie in cookies) {
            this.cookies.removeAll { it.name == cookie.name && it.domain == cookie.domain && it.path == cookie.path }
            if (cookie.expiresAt > System.currentTimeMillis()) this.cookies.add(cookie)
        }
    }

    @Synchronized override fun loadForRequest(url: HttpUrl): List<Cookie> {
        if (!accepts(url)) return emptyList()
        cookies.removeAll { it.expiresAt <= System.currentTimeMillis() }
        return cookies.filter { it.matches(url) }.sortedByDescending { it.path.length }
    }

    @Synchronized fun clear() = cookies.clear()
}
