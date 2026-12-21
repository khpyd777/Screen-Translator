package com.screentranslator.app

import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Online MyMemory adapter with ML Kit offline fallback. */
class TranslatorEngine(private val onlineMode: Boolean) {
    private var english: Translator? = null
    private var japanese: Translator? = null

    suspend fun translate(text: String, japaneseSource: Boolean): String {
        if (text.isBlank()) return text
        if (onlineMode) {
            val online = try { onlineTranslate(text, japaneseSource) } catch (_: Exception) { null }
            if (!online.isNullOrBlank()) return online
        }
        return try {
            translator(japaneseSource).let { translator ->
                suspendCancellableCoroutine { cont ->
                    translator.translate(text)
                        .addOnSuccessListener { if (cont.isActive) cont.resume(it) }
                        .addOnFailureListener { if (cont.isActive) cont.resume(text) }
                }
            }
        } catch (_: Exception) { text }
    }

    private suspend fun onlineTranslate(text: String, japaneseSource: Boolean): String = withContext(Dispatchers.IO) {
        val source = if (japaneseSource) "ja" else "en"
        val encoded = URLEncoder.encode(text, "UTF-8")
        val connection = (URL("https://api.mymemory.translated.net/get?q=$encoded&langpair=$source|zh-CN").openConnection() as HttpURLConnection)
        connection.connectTimeout = 8000
        connection.readTimeout = 10000
        connection.requestMethod = "GET"
        try {
            val body = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            JSONObject(body).optJSONObject("responseData")?.optString("translatedText")
                ?.takeIf { it.isNotBlank() && !it.equals("null", true) } ?: throw IllegalStateException("Empty translation")
        } finally { connection.disconnect() }
    }

    private suspend fun translator(japaneseSource: Boolean): Translator {
        val existing = if (japaneseSource) japanese else english
        if (existing != null) return existing
        val options = TranslatorOptions.Builder()
            .setSourceLanguage(if (japaneseSource) TranslateLanguage.JAPANESE else TranslateLanguage.ENGLISH)
            .setTargetLanguage(TranslateLanguage.CHINESE)
            .build()
        val created = Translation.getClient(options)
        suspendCancellableCoroutine<Unit> { cont ->
            created.downloadModelIfNeeded()
                .addOnSuccessListener { if (cont.isActive) cont.resume(Unit) }
                .addOnFailureListener { if (cont.isActive) cont.resumeWithException(it) }
        }
        if (japaneseSource) japanese = created else english = created
        return created
    }

    fun close() { english?.close(); japanese?.close(); english = null; japanese = null }
}
