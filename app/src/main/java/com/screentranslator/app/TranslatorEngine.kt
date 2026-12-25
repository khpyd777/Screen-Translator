package com.screentranslator.app

import android.os.Build
import android.os.SystemClock
import android.text.Html
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.atomic.AtomicBoolean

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
    private val requestSlots = Semaphore(MAX_PARALLEL_REQUESTS)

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

        // Short sentences remain a single request. Long paragraphs are translated in
        // ordered waves; requests within each wave run concurrently, with a global cap.
        val translatedChunks = coroutineScope {
            val output = mutableListOf<String>()
            for (batch in chunks.chunked(MAX_PARALLEL_REQUESTS)) {
                if (closed.get()) throw CancellationException("在线翻译服务已关闭")
                val results = batch.map { chunk ->
                    async {
                        val leadingWhitespace = chunk.takeWhile { it.isWhitespace() }
                        val trailingWhitespace = chunk.takeLastWhile { it.isWhitespace() }
                        val requestText = chunk.trim()
                        if (requestText.isBlank()) {
                            leadingWhitespace + trailingWhitespace
                        } else {
                            val translated = requestSlots.withPermit {
                                withTimeoutOrNull(REQUEST_TIMEOUT_MS) {
                                    try {
                                        onlineTranslate(requestText, if (japaneseSource) "ja" else "en")
                                    } catch (cancelled: CancellationException) {
                                        throw cancelled
                                    } catch (error: Exception) {
                                        Log.w("ScreenTranslator", "Online translation request failed", error)
                                        null
                                    }
                                }?.trim().orEmpty()
                            }
                            if (translated.isBlank() || translated.equals(requestText, ignoreCase = true)) {
                                null
                            } else {
                                leadingWhitespace + translated + trailingWhitespace
                            }
                        }
                    }
                }.awaitAll()

                if (results.any { it == null }) {
                    onStatus?.invoke("在线翻译暂未完整返回，请检查网络")
                    return@coroutineScope null
                }
                output.addAll(results.filterNotNull())
            }
            output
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

    /** Public lightweight Google endpoint; requests are pre-chunked to 400 characters. */
    private fun googleQuickTranslate(text: String, source: String): String? {
        if (text.length > 400) return null
        val encoded = URLEncoder.encode(text, "UTF-8")
        val url = URL(
            "https://translate.googleapis.com/translate_a/single?client=gtx&sl=$source&tl=zh-CN&dt=t&q=$encoded"
        )
        val connection = (url.openConnection() as HttpURLConnection).apply {
            connectTimeout = 1_500
            readTimeout = 1_800
            requestMethod = "GET"
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android) ScreenTranslator/1.9")
        }
        try {
            if (connection.responseCode !in 200..299) return null
            val body = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val segments = JSONArray(body).optJSONArray(0) ?: return null
            val translated = buildString {
                for (index in 0 until segments.length()) {
                    val segment = segments.optJSONArray(index) ?: continue
                    val part = segment.optString(0)
                    if (part != "null") append(part)
                }
            }.trim()
            return translated.takeIf { it.isNotBlank() && !it.equals(text, ignoreCase = true) }
        } finally {
            connection.disconnect()
        }
    }

    private fun myMemoryTranslate(text: String, source: String): String? {
        if (text.length > 400) return null
        val encoded = URLEncoder.encode(text, "UTF-8")
        val pair = URLEncoder.encode("$source|zh-CN", "UTF-8")
        val url = URL("https://api.mymemory.translated.net/get?q=$encoded&langpair=$pair")
        val connection = (url.openConnection() as HttpURLConnection).apply {
            connectTimeout = 1_200
            readTimeout = 1_800
            requestMethod = "GET"
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "ScreenTranslator/1.9 Android")
        }
        try {
            if (connection.responseCode !in 200..299) return null
            val body = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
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
        } finally {
            connection.disconnect()
        }
    }

    fun close() {
        closed.set(true)
    }
}
