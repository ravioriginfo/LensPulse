package com.ravi.lenspulse.okhttp

import com.ravi.lenspulse.LensPulse
import java.io.IOException
import java.nio.charset.Charset
import java.util.concurrent.TimeUnit
import okhttp3.Headers
import okhttp3.Interceptor
import okhttp3.MediaType
import okhttp3.Response
import okio.Buffer

/**
 * Records every call into the LensPulse timeline.
 *
 * ```
 * OkHttpClient.Builder().addInterceptor(LensPulseInterceptor()).build()
 * ```
 * Sensitive headers are redacted; text bodies are kept up to [maxBodyBytes]. Costs nothing
 * when LensPulse is disabled.
 */
class LensPulseInterceptor @JvmOverloads constructor(
    private val maxBodyBytes: Long = 250_000,
    redactHeaders: Set<String> = DEFAULT_REDACT,
) : Interceptor {
    private val redact = redactHeaders.map { it.lowercase() }.toSet()

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (!LensPulse.isEnabled()) return chain.proceed(request)

        val start = System.nanoTime()
        val reqBody = request.body
        val reqText = runCatching {
            if (reqBody != null && !reqBody.isDuplex() && !reqBody.isOneShot() && isText(reqBody.contentType())) {
                val buf = Buffer()
                reqBody.writeTo(buf)
                buf.readString(minOf(buf.size, maxBodyBytes), charset(reqBody.contentType()))
            } else null
        }.getOrNull()
        val reqBytes = runCatching { reqBody?.contentLength() ?: 0L }.getOrDefault(-1L)

        val response = try {
            chain.proceed(request)
        } catch (e: IOException) {
            LensPulse.recordNetwork(
                method = request.method,
                url = request.url.toString(),
                code = -1,
                durationMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start),
                requestBytes = reqBytes,
                requestHeaders = headers(request.headers),
                requestBody = reqText,
                error = e.javaClass.simpleName + (e.message?.let { ": $it" } ?: ""),
            )
            throw e
        }
        val tookMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start)

        val body = response.body
        val type = body?.contentType()
        var respText: String? = null
        var respBytes = body?.contentLength() ?: -1L
        if (body != null && isText(type) && !isStreaming(response)) {
            runCatching {
                val peeked = response.peekBody(maxBodyBytes)
                val bytes = peeked.bytes()
                if (respBytes < 0) respBytes = bytes.size.toLong()
                respText = String(bytes, charset(type))
            }
        }
        LensPulse.recordNetwork(
            method = request.method,
            url = request.url.toString(),
            code = response.code,
            durationMs = tookMs,
            requestBytes = reqBytes,
            responseBytes = respBytes,
            requestHeaders = headers(request.headers),
            responseHeaders = headers(response.headers),
            requestBody = reqText,
            responseBody = respText,
            contentType = type?.toString(),
        )
        return response
    }

    private fun headers(h: Headers): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        for (i in 0 until h.size) {
            val name = h.name(i)
            out[name] = if (name.lowercase() in redact) "██ redacted" else h.value(i)
        }
        return out
    }

    private fun isStreaming(r: Response) =
        r.header("Content-Type")?.contains("event-stream") == true

    private fun isText(t: MediaType?): Boolean {
        if (t == null) return false
        val s = t.subtype.lowercase()
        return t.type == "text" || s.contains("json") || s.contains("xml") || s.contains("x-www-form-urlencoded") ||
            s.contains("graphql") || s.contains("javascript")
    }

    private fun charset(t: MediaType?): Charset = t?.charset(Charsets.UTF_8) ?: Charsets.UTF_8

    companion object {
        val DEFAULT_REDACT = setOf("Authorization", "Cookie", "Set-Cookie", "Proxy-Authorization", "X-Api-Key")
    }
}
