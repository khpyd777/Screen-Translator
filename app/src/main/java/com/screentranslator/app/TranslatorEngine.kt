package com.screentranslator.app

import android.text.Html
import android.os.Build
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Online translation with a synchronized, reusable on-device ML Kit fallback. */
class TranslatorEngine(private val onlineMode: Boolean) {
    private var english: Translator? = null
    private var japanese: Translator? = null
    private val modelMutex = Mutex()

    suspend fun translate(text: String, japaneseSource: Boolean): String {
        if (text.isBlank()) return text
        if (onlineMode) {
            val online = try { onlineTranslate(text, japaneseSource) } catch (_: Exception) { null }
            if (!online.isNullOrBlank() && !online.equals(text, ignoreCase = true)) return online
        }
        return try {
            val client = translator(japaneseSource)
            suspendCancellableCoroutine { continuation ->
                client.translate(text)
                    .addOnSuccessListener { result ->
                        if (continuation.isActive) continuation.resume(result)
                    }
                    .addOnFailureListener { error ->
                        if (continuation.isActive) continuation.resumeWithException(error)
                    }
            }
        } catch (_: Exception) {
            text
        }
    }

    private suspend fun onlineTranslate(text: String, japaneseSource: Boolean): String = withContext(Dispatchers.IO) {
        // Public MyMemory requests are kept short; long paragraphs fall back to the local model.
        require(text.length <= 450) { "Text exceeds online endpoint limit" }
        val source = if (japaneseSource) "ja" else "en"
        val encoded = URLEncoder.encode(text, "UTF-8")
        val pair = URLEncoder.encode("$source|zh-CN", "UTF-8")
        val url = URL("https://api.mymemory.translated.net/get?q=$encoded&langpair=$pair")
        val connection = (url.openConnection() as HttpURLConnection).apply {
            connectTimeout = 4500
            readTimeout = 5500
            requestMethod = "GET"
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "ScreenTranslator/1.2 Android")
        }
        try {
            val responseCode = connection.responseCode
            val stream = if (responseCode in 200..299) connection.inputStream else connection.errorStream
            val body = stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val raw = JSONObject(body).optJSONObject("responseData")?.optString("translatedText")
                ?.takeIf { it.isNotBlank() && !it.equals("null", true) }
                ?: throw IllegalStateException("Empty online translation")
            val decoded = if (Build.VERSION.SDK_INT >= 24) {
                Html.fromHtml(raw, Html.FROM_HTML_MODE_LEGACY).toString()
            } else {
                @Suppress("DEPRECATION")
                Html.fromHtml(raw).toString()
            }
            decoded.replace("\r", "").trim().ifBlank { throw IllegalStateException("Empty decoded translation") }
        } finally {
            connection.disconnect()
        }
    }

    private suspend fun translator(japaneseSource: Boolean): Translator {
        val current = if (japaneseSource) japanese else english
        if (current != null) return current

        return modelMutex.withLock {
            val existing = if (japaneseSource) japanese else english
            if (existing != null) return@withLock existing

            val options = TranslatorOptions.Builder()
                .setSourceLanguage(if (japaneseSource) TranslateLanguage.JAPANESE else TranslateLanguage.ENGLISH)
                .setTargetLanguage(TranslateLanguage.CHINESE)
                .build()
            val created = Translation.getClient(options)
            try {
                suspendCancellableCoroutine<Unit> { continuation ->
                    created.downloadModelIfNeeded()
                        .addOnSuccessListener {
                            if (continuation.isActive) continuation.resume(Unit)
                        }
                        .addOnFailureListener { error ->
                            if (continuation.isActive) continuation.resumeWithException(error)
                        }
                }
            } catch (error: Exception) {
                created.close()
                throw error
            }
            if (japaneseSource) japanese = created else english = created
            created
        }
    }

    fun close() {
        english?.close()
        japanese?.close()
        english = null
        japanese = null
    }
}
