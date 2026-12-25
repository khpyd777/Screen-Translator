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
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Online-only translator. English and Japanese are sent to Simplified Chinese.
 * Google Translate's lightweight endpoint is tried first, with MyMemory as a fallback.
 */
class TranslatorEngine {
    private companion object {
        const val MAX_PARALLEL_REQUESTS = 8
        const val REQUEST_TIMEOUT_MS = 7_500L
    }

    private val closed = AtomicBoolean(false)
    private val requestLimiter = AdaptiveRequestLimiter()
    private val httpClient = OkHttpClient.Builder()
        .connectionPool(ConnectionPool(8, 5, TimeUnit.MINUTES))
        .connectTimeout(1_500, TimeUnit.MILLISECONDS)
        .readTimeout(1_800, TimeUnit.MILLISECONDS)
        .callTimeout(3_300, TimeUnit.MILLISECONDS)
        .retryOnConnectionFailure(true)
        .build()
    // Shares the same dispatcher and connection pool, but preserves MyMemory's
    // original 1.2s connect timeout (Google keeps its original 1.5s timeout).
    private val myMemoryHttpClient = httpClient.newBuilder()
        .connectTimeout(1_200, TimeUnit.MILLISECONDS)
        .callTimeout(3_000, TimeUnit.MILLISECONDS)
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

        // Short sentences remain a single request. Long paragraphs use a continuous
        // worker queue with a shared adaptive cap across all active translations.
        val translatedChunks = coroutineScope {
            val output = arrayOfNulls<String>(chunks.size)
            val workChannel = Channel<Int>(Channel.UNLIMITED)
            chunks.indices.forEach { workChannel.trySend(it) }
            workChannel.close()

            // Workers continuously take the next chunk as soon as a request completes.
            // A slow chunk therefore cannot block the next wave of long-text requests.
            val workers = List(minOf(chunks.size, MAX_PARALLEL_REQUESTS)) {
                launch(Dispatchers.IO) {
                    for (index in workChannel) {
                        if (closed.get()) throw CancellationException("在线翻译服务已关闭")
                        val chunk = chunks[index]
                        val leadingWhitespace = chunk.takeWhile { it.isWhitespace() }
                        val trailingWhitespace = chunk.takeLastWhile { it.isWhitespace() }
                        val requestText = chunk.trim()
                        if (requestText.isBlank()) {
                            output[index] = leadingWhitespace + trailingWhitespace
                            continue
                        }

                        val (translated, requestDurationMs) = requestLimiter.withPermit {
                            val startedAt = SystemClock.elapsedRealtime()
                            val value = withTimeoutOrNull(REQUEST_TIMEOUT_MS) {
                                try {
                                    onlineTranslate(requestText, if (japaneseSource) "ja" else "en")
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (error: Exception) {
                                    Log.w("ScreenTranslator", "Online translation request failed", error)
                                    null
                                }
                            }?.trim().orEmpty()
                            value to (SystemClock.elapsedRealtime() - startedAt)
                        }
                        val valid = translated.isNotBlank() &&
                            !translated.equals(requestText, ignoreCase = true)
                        requestLimiter.recordResult(
                            success = valid,
                            elapsedMs = requestDurationMs
                        )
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
            "Translation completed: chars=${sourceText.length}, chunks=${chunks.size}, " +
                "elapsedMs=${SystemClock.elapsedRealtime() - startedAt}"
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

    /** Execute GET requests through one client so keep-alive connections can be reused. */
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
                Log.w("ScreenTranslator", "Online endpoint returned HTTP ${response.code}")
                null
            } else {
                response.body?.string()
            }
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
            "Mozilla/5.0 (Linux; Android) ScreenTranslator/3.1.26"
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
        val pair = URLEncoder.encode("$source|zh-CN", "UTF-8")
        val url = "https://api.mymemory.translated.net/get?q=$encoded&langpair=$pair"
        val body = executeGet(
            url,
            "ScreenTranslator/3.1.26 Android",
            myMemoryHttpClient
        ) ?: return null
        val response = JSONObject(body)
        val responseStatus = response.optInt("responseStatus", 0)
        val responseData = response.optJSONObject("responseData")
        val raw = responseData?.optString("translatedText")
            ?.takeIf { it.isNotBlank() && !it.equals("null", true) }

        if (responseStatus != 200 || raw == null || response.optBoolean("quotaFinished", false)) {
            val detail = response.optString("responseDetails", "no translation returned")
            Log.w("ScreenTranslator", "MyMemory fallback rejected response ($responseStatus): $detail")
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

    fun close() {
        closed.set(true)
        httpClient.dispatcher.cancelAll()
        httpClient.connectionPool.evictAll()
    }
}


/**
 * Cancellable, dynamically sized request gate. Reducing its target never forcibly
 * interrupts requests already in flight.
 */
internal class AdaptiveRequestLimiter {
    private class Waiter {
        val ready = kotlinx.coroutines.CompletableDeferred<Unit>()
        var granted = false
    }

    private val mutex = kotlinx.coroutines.sync.Mutex()
    private val waiters = java.util.ArrayDeque<Waiter>()
    private val policy = TranslationConcurrencyPolicy()
    private var inFlight = 0

    suspend fun <T> withPermit(block: suspend () -> T): T {
        acquire()
        try {
            return block()
        } finally {
            release()
        }
    }

    suspend fun recordResult(success: Boolean, elapsedMs: Long) {
        val ready = mutex.withLock {
            policy.recordResult(success, elapsedMs)
            grantAvailableLocked()
        }
        ready.forEach { it.ready.complete(Unit) }
    }

    private suspend fun acquire() {
        val waiter = mutex.withLock {
            if (inFlight < policy.currentLimit()) {
                inFlight += 1
                null
            } else {
                Waiter().also(waiters::addLast)
            }
        } ?: return

        try {
            waiter.ready.await()
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            val ready = mutex.withLock {
                if (waiters.remove(waiter)) {
                    emptyList()
                } else if (waiter.granted) {
                    waiter.granted = false
                    inFlight = (inFlight - 1).coerceAtLeast(0)
                    grantAvailableLocked()
                } else {
                    emptyList()
                }
            }
            ready.forEach { it.ready.complete(Unit) }
            throw cancelled
        }
    }

    private suspend fun release() {
        val ready = mutex.withLock {
            inFlight = (inFlight - 1).coerceAtLeast(0)
            grantAvailableLocked()
        }
        ready.forEach { it.ready.complete(Unit) }
    }

    /** Must be called while holding mutex. */
    private fun grantAvailableLocked(): List<Waiter> {
        val ready = mutableListOf<Waiter>()
        while (inFlight < policy.currentLimit() && waiters.isNotEmpty()) {
            val waiter = waiters.removeFirst()
            waiter.granted = true
            inFlight += 1
            ready += waiter
        }
        return ready
    }
}

/** Conservative AIMD-style policy: start at 6, adapt between 4 and 8. */
internal class TranslationConcurrencyPolicy(
    private val minimum: Int = 4,
    private val maximum: Int = 8,
    initial: Int = 6
) {
    private var limit = initial
    private var consecutiveFastSuccesses = 0

    init {
        require(minimum > 0 && maximum >= minimum && initial in minimum..maximum)
    }

    @Synchronized
    fun currentLimit(): Int = limit

    @Synchronized
    fun recordResult(success: Boolean, elapsedMs: Long): Int {
        if (!success || elapsedMs >= 2_500L) {
            consecutiveFastSuccesses = 0
            limit = (limit - 1).coerceAtLeast(minimum)
        } else if (elapsedMs <= 900L) {
            consecutiveFastSuccesses += 1
            if (consecutiveFastSuccesses >= 3) {
                limit = (limit + 1).coerceAtMost(maximum)
                consecutiveFastSuccesses = 0
            }
        } else {
            consecutiveFastSuccesses = 0
        }
        return limit
    }
}
