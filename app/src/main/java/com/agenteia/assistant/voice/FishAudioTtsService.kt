package com.agenteia.assistant.voice

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedReader
import java.io.File
import java.io.FileOutputStream
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

class FishAudioTtsService(private val context: Context) {

    data class SynthesizedAudio(
        val file: File,
        val isCachedPersistent: Boolean
    )

    suspend fun synthesizeToMp3(
        apiKey: String,
        text: String,
        referenceId: String,
        model: String,
        allowCache: Boolean = false
    ): SynthesizedAudio = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
            .removePrefix("Bearer ")
            .removePrefix("bearer ")
            .trim()
            .trim('"', '\'')
        require(cleanKey.isNotEmpty()) { "API Key de Fish Audio vacía." }

        val normalizedRefId = extractReferenceId(referenceId)
        val requestedModel = model.trim().ifEmpty { "s3-pro-free" }

        // Instant zero-latency disk cache for repeated greetings / find-my-phone lines
        val cacheFile = if (allowCache) buildCacheFile(text, normalizedRefId, requestedModel) else null
        if (cacheFile != null && cacheFile.exists() && cacheFile.length() > 512L) {
            return@withContext SynthesizedAudio(file = cacheFile, isCachedPersistent = true)
        }

        val targetFile = cacheFile ?: File(context.cacheDir, "fish_tts_${System.nanoTime()}.mp3")

        val generated = try {
            callTtsEndpoint(
                cleanKey = cleanKey,
                text = text,
                normalizedRefId = normalizedRefId,
                modelHeader = requestedModel,
                latencyMode = "low",
                outFile = targetFile
            )
        } catch (e: PaymentRequiredException) {
            if (!requestedModel.endsWith("-free")) {
                callTtsEndpoint(
                    cleanKey = cleanKey,
                    text = text,
                    normalizedRefId = normalizedRefId,
                    modelHeader = "s3-pro-free",
                    latencyMode = "low",
                    outFile = targetFile
                )
            } else {
                throw e
            }
        } catch (e: BadRequestException) {
            // Fallback in case a specific model rejects latency="low" -> try "balanced"
            callTtsEndpoint(
                cleanKey = cleanKey,
                text = text,
                normalizedRefId = normalizedRefId,
                modelHeader = requestedModel,
                latencyMode = "balanced",
                outFile = targetFile
            )
        }

        SynthesizedAudio(file = generated, isCachedPersistent = cacheFile != null)
    }

    private fun callTtsEndpoint(
        cleanKey: String,
        text: String,
        normalizedRefId: String,
        modelHeader: String,
        latencyMode: String,
        outFile: File
    ): File {
        val payload = JSONObject().apply {
            put("text", text)
            put("format", "mp3")
            put("mp3_bitrate", 64)
            put("latency", latencyMode)
            put("chunk_length", 120)
            if (normalizedRefId.isNotBlank()) {
                put("reference_id", normalizedRefId)
            }
        }

        val url = URL(TTS_ENDPOINT)
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 10_000
            readTimeout = 35_000
            setRequestProperty("Authorization", "Bearer $cleanKey")
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            setRequestProperty("Connection", "keep-alive")
            setRequestProperty("model", modelHeader)
        }

        OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
            writer.write(payload.toString())
        }

        val code = conn.responseCode
        if (code !in 200..299) {
            val errBody = conn.errorStream?.let { stream ->
                BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { it.readText() }
            } ?: ""
            conn.disconnect()
            if (code == 402) {
                throw PaymentRequiredException(
                    "Fish Audio: saldo insuficiente para '$modelHeader' (402). Usa el modelo 's3-pro-free'."
                )
            }
            if (code == 400) {
                throw BadRequestException("Fish Audio: parámetros o reference_id inválido (400). ${errBody.take(100)}")
            }
            val friendly = when (code) {
                401 -> "Fish Audio: API Key inválida (401). Crea una clave nueva en Desarrollador → Claves API. ${errBody.take(90)}"
                403 -> "Fish Audio: la API Key no tiene permiso de TTS (403)."
                else -> "Fish Audio error $code: ${errBody.take(150)}"
            }
            throw IllegalStateException(friendly)
        }

        val tempDownload = File(outFile.parentFile, "${outFile.name}.tmp")
        BufferedInputStream(conn.inputStream).use { input ->
            FileOutputStream(tempDownload).use { output ->
                input.copyTo(output)
            }
        }
        conn.disconnect()

        if (!tempDownload.exists() || tempDownload.length() == 0L) {
            tempDownload.delete()
            throw IllegalStateException("Fish Audio devolvió un audio vacío.")
        }

        if (outFile.exists()) outFile.delete()
        tempDownload.renameTo(outFile)
        return outFile
    }

    private fun buildCacheFile(text: String, refId: String, model: String): File {
        val dir = File(context.cacheDir, "capri_voice_cache").apply { mkdirs() }
        val hash = sha1("$model|$refId|$text").take(20)
        return File(dir, "v_$hash.mp3")
    }

    private fun sha1(input: String): String {
        val bytes = MessageDigest.getInstance("SHA-1").digest(input.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }

    private fun extractReferenceId(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        val hexMatch = Regex("[0-9a-fA-F]{32}").find(trimmed)
        return hexMatch?.value ?: trimmed
    }

    private class PaymentRequiredException(message: String) : IllegalStateException(message)
    private class BadRequestException(message: String) : IllegalStateException(message)

    companion object {
        private const val TTS_ENDPOINT = "https://api.fish.audio/v1/tts"
    }
}
