package com.screentranslator.app

import android.os.Build
import android.os.SystemClock
import android.text.Html
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Online-only translator. English and Japanese are sent to Simplified Chinese.
 * Google Translate's lightweight endpoint is tried first, with MyMemory as a fallback.
 */
class TranslatorEngine {
    private companion object {
        const val MAX_PARALLEL_REQUESTS = 6
        const val REQUEST_TIMEOUT_MS = 7_500L
    }

    private val closed = AtomicBoolean(false)
    // Keep the proven fixed six-request cap; only reuse network connections to reduce
    // repeated DNS/TCP/TLS setup when translating many short paragraphs in one screen.
    private val requestSlots = Semaphore(MAX_PARALLEL_REQUESTS)
    private val httpClient = OkHttpClient.Builder()
        .connectionPool(ConnectionPool(8, 5, TimeUnit.MINUTES))
        .connectTimeout(1_500, TimeUnit.MILLISECONDS)
        .readTimeout(1_800, TimeUnit.MILLISECONDS)
        .callTimeout(REQUEST_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .retryOnConnectionFailure(true)
        .build()
    // Keep Google's first attempt bounded to about two seconds; a slow Google
    // response then falls through quickly to the already configured MyMemory client.
    private val googleHttpClient = httpClient.newBuilder()
        .callTimeout(2_000, TimeUnit.MILLISECONDS)
        .build()
    // Shares the same dispatcher and connection pool while keeping MyMemory's
    // original shorter connection timeout and the existing overall request budget.
    private val myMemoryHttpClient = httpClient.newBuilder()
        .connectTimeout(1_200, TimeUnit.MILLISECONDS)
        .build()

    @Volatile
    var onStatus: ((String) -> Unit)? = null

    suspend fun translate(text: String, japaneseSource: Boolean): String {
        if (closed.get()) throw CancellationException("在线翻译服务已关闭")
        val sourceText = text.trim()
        if (sourceText.isBlank()) return ""
        val startedAt = SystemClock.elapsedRealtime()

        val chunks = TranslationTextUtils.splitForTranslation(
            sourceText,
            maxChars = 400,
            japanese = japaneseSource
        )

        // Workers continuously take the next chunk. A fixed six-request gate preserves
        // the stable provider load and connect/read timeout behavior of v3.1.25.
        val translatedChunks = coroutineScope {
            val output = arrayOfNulls<String>(chunks.size)
            val workChannel = Channel<Int>(Channel.UNLIMITED)
            chunks.indices.forEach { workChannel.trySend(it) }
            workChannel.close()

            val workers = List(minOf(chunks.size, MAX_PARALLEL_REQUESTS)) {
                launch(Dispatchers.IO) {
                    for (index in workChannel) {
                        if (closed.get()) {
                            throw CancellationException("在线翻译服务已关闭")
                        }

                        val chunk = chunks[index]
                        val leadingWhitespace = chunk.takeWhile { it.isWhitespace() }
                        val trailingWhitespace = chunk.takeLastWhile { it.isWhitespace() }
                        val requestText = chunk.trim()
                        if (requestText.isBlank()) {
                            output[index] = leadingWhitespace + trailingWhitespace
                            continue
                        }

                        val translated = requestSlots.withPermit {
                            withTimeoutOrNull(REQUEST_TIMEOUT_MS) {
                                try {
                                    onlineTranslate(
                                        requestText,
                                        if (japaneseSource) "ja" else "en"
                                    )
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (error: Exception) {
                                    Log.w("ScreenTranslator", "Online translation request failed", error)
                                    null
                                }
                            }?.trim().orEmpty()
                        }

                        val valid = translated.isNotBlank() &&
                            !translated.equals(requestText, ignoreCase = true)
                        output[index] = if (valid) {
                            leadingWhitespace + translated + trailingWhitespace
                        } else {
                            null
                        }
                    }
                }
            }
            workers.joinAll()

            if (output.any { it == null }) {
                onStatus?.invoke("在线翻译暂未完整返回，请检查网络")
                null
            } else {
                output.map { it.orEmpty() }
            }
        } ?: return ""

        val result = translatedChunks.joinToString("")
        Log.i(
            "ScreenTranslator",
            "Translation completed: chars=" + sourceText.length +
                ", chunks=" + chunks.size +
                ", elapsedMs=" + (SystemClock.elapsedRealtime() - startedAt)
        )
        return result
    }

    private suspend fun onlineTranslate(text: String, source: String): String? =
        withContext(Dispatchers.IO) {
            val google = try {
                googleQuickTranslate(text, source)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Log.w("ScreenTranslator", "Google online endpoint failed", error)
                null
            }
            if (!google.isNullOrBlank() && !google.equals(text, ignoreCase = true)) {
                return@withContext google
            }

            try {
                myMemoryTranslate(text, source)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Log.w("ScreenTranslator", "MyMemory fallback failed", error)
                null
            }
        }

    /** Public lightweight Google endpoint; requests are pre-chunked to 400 characters. */
    private fun googleQuickTranslate(text: String, source: String): String? {
        if (text.length > 400) return null
        val encoded = URLEncoder.encode(text, "UTF-8")
        val url =
            "https://translate.googleapis.com/translate_a/single?client=gtx&sl=$source&tl=zh-CN&dt=t&q=$encoded"
        val body = executeGet(
            url,
            "Mozilla/5.0 (Linux; Android) ScreenTranslator/3.1.32",
            googleHttpClient
        ) ?: return null
        val segments = JSONArray(body).optJSONArray(0) ?: return null
        val translated = buildString {
            for (index in 0 until segments.length()) {
                val segment = segments.optJSONArray(index) ?: continue
                val part = segment.optString(0)
                if (part != "null") append(part)
            }
        }.trim()
        return translated.takeIf { it.isNotBlank() && !it.equals(text, ignoreCase = true) }
    }

    private fun myMemoryTranslate(text: String, source: String): String? {
        if (text.length > 400) return null
        val encoded = URLEncoder.encode(text, "UTF-8")
        val pair = URLEncoder.encode(source + "|zh-CN", "UTF-8")
        val url = "https://api.mymemory.translated.net/get?q=$encoded&langpair=$pair"
        val body = executeGet(
            url,
            "ScreenTranslator/3.1.32 Android",
            myMemoryHttpClient
        ) ?: return null
        val response = JSONObject(body)
        val responseStatus = response.optInt("responseStatus", 0)
        val responseData = response.optJSONObject("responseData")
        val raw = responseData?.optString("translatedText")
            ?.takeIf { it.isNotBlank() && !it.equals("null", true) }

        if (responseStatus != 200 || raw == null || response.optBoolean("quotaFinished", false)) {
            val detail = response.optString("responseDetails", "no translation returned")
            Log.w("ScreenTranslator", "MyMemory fallback rejected response (" + responseStatus + "): " + detail)
            return null
        }
        val decoded = if (Build.VERSION.SDK_INT >= 24) {
            Html.fromHtml(raw, Html.FROM_HTML_MODE_LEGACY).toString()
        } else {
            @Suppress("DEPRECATION")
            Html.fromHtml(raw).toString()
        }
        return decoded.replace("\r", "").trim()
            .takeIf { it.isNotBlank() && !it.equals(text, true) }
    }

    /** Execute a fully consumed GET through the shared pool for connection reuse. */
    private fun executeGet(
        url: String,
        userAgent: String,
        client: OkHttpClient = httpClient
    ): String? {
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .header("User-Agent", userAgent)
            .get()
            .build()

        return client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                Log.w("ScreenTranslator", "Online endpoint returned HTTP " + response.code)
                null
            } else {
                response.body?.string()
            }
        }
    }

    fun close() {
        closed.set(true)
        httpClient.dispatcher.cancelAll()
        httpClient.connectionPool.evictAll()
    }
}
