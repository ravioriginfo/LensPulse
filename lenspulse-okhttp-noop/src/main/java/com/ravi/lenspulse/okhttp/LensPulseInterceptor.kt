@file:Suppress("UNUSED_PARAMETER", "unused")

package com.ravi.lenspulse.okhttp

import okhttp3.Interceptor
import okhttp3.Response

/** No-op twin of the real interceptor: passes every call straight through. */
class LensPulseInterceptor @JvmOverloads constructor(
    maxBodyBytes: Long = 250_000,
    redactHeaders: Set<String> = DEFAULT_REDACT,
) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response = chain.proceed(chain.request())

    companion object {
        val DEFAULT_REDACT = setOf("Authorization", "Cookie", "Set-Cookie", "Proxy-Authorization", "X-Api-Key")
    }
}
