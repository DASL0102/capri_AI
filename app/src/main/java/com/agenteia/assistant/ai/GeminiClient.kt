package com.agenteia.assistant.ai

import com.agenteia.assistant.data.WebSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

data class GeminiFunctionCall(
    val name: String,
    val args: JSONObject
)

data class GeminiTurnResult(
    val text: String,
    val functionCalls: List<GeminiFunctionCall>,
    val rawModelContent: JSONObject?
)

data class GroundedSearchResult(
    val answer: String,
    val sources: List<WebSource>
)

class GeminiClient {

    suspend fun generateWithTools(
        apiKey: String,
        model: String,
        systemInstruction: String,
        contents: JSONArray,
        toolDeclarations: JSONArray
    ): GeminiTurnResult = withContext(Dispatchers.IO) {
        val cleanModel = model.removePrefix("models/").trim().ifEmpty { "gemini-flash-latest" }
        val endpoint = "$BASE_URL/models/$cleanModel:generateContent"

        val payload = JSONObject().apply {
            if (systemInstruction.isNotBlank()) {
                put(
                    "system_instruction",
                    JSONObject().put(
                        "parts",
                        JSONArray().put(JSONObject().put("text", systemInstruction))
                    )
                )
            }
            put("contents", contents)
            if (toolDeclarations.length() > 0) {
                put(
                    "tools",
                    JSONArray().put(
                        JSONObject().put("function_declarations", toolDeclarations)
                    )
                )
            }
            put(
                "generationConfig",
                JSONObject()
                    .put("temperature", 0.65)
                    .put("maxOutputTokens", 480)
            )
        }

        val responseJson = postJson(endpoint, apiKey, payload)
        parseGenerateResponse(responseJson)
    }

    suspend fun searchWebGrounded(
        apiKey: String,
        model: String,
        query: String
    ): GroundedSearchResult = withContext(Dispatchers.IO) {
        val cleanModel = model.removePrefix("models/").trim().ifEmpty { "gemini-flash-latest" }
        val endpoint = "$BASE_URL/models/$cleanModel:generateContent"

        val payload = JSONObject().apply {
            put(
                "system_instruction",
                JSONObject().put(
                    "parts",
                    JSONArray().put(
                        JSONObject().put(
                            "text",
                            "Busca información actualizada y precisa en internet y responde en español con los datos concretos más importantes en un resumen claro y breve."
                        )
                    )
                )
            )
            put(
                "contents",
                JSONArray().put(
                    JSONObject()
                        .put("role", "user")
                        .put(
                            "parts",
                            JSONArray().put(JSONObject().put("text", query))
                        )
                )
            )
            put(
                "tools",
                JSONArray().put(
                    JSONObject().put("google_search", JSONObject())
                )
            )
        }

        val responseJson = postJson(endpoint, apiKey, payload)
        val candidates = responseJson.optJSONArray("candidates")
            ?: throw IllegalStateException("Sin resultados de búsqueda de Gemini.")
        if (candidates.length() == 0) {
            throw IllegalStateException("Gemini no devolvió resultados para la búsqueda.")
        }

        val candidate = candidates.getJSONObject(0)
        val content = candidate.optJSONObject("content")
        val textBuilder = StringBuilder()
        val parts = content?.optJSONArray("parts")
        if (parts != null) {
            for (i in 0 until parts.length()) {
                val partText = parts.getJSONObject(i).optString("text", "")
                if (partText.isNotBlank()) {
                    if (textBuilder.isNotEmpty()) textBuilder.append("\n")
                    textBuilder.append(partText)
                }
            }
        }

        val sources = mutableListOf<WebSource>()
        val grounding = candidate.optJSONObject("groundingMetadata")
        val chunks = grounding?.optJSONArray("groundingChunks")
        if (chunks != null) {
            val seen = mutableSetOf<String>()
            for (i in 0 until chunks.length()) {
                val web = chunks.optJSONObject(i)?.optJSONObject("web") ?: continue
                val uri = web.optString("uri", "").trim()
                val title = web.optString("title", uri).trim().ifEmpty { uri }
                if (uri.isNotEmpty() && seen.add(uri)) {
                    sources.add(WebSource(title = title, url = uri))
                }
            }
        }

        GroundedSearchResult(
            answer = textBuilder.toString().ifBlank { "No se encontró texto en la búsqueda." },
            sources = sources
        )
    }

    suspend fun listAvailableModels(apiKey: String): List<String> = withContext(Dispatchers.IO) {
        val url = URL("$BASE_URL/models?pageSize=100")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 15_000
            readTimeout = 20_000
            setRequestProperty("x-goog-api-key", apiKey.trim())
            setRequestProperty("Accept", "application/json")
        }

        val code = conn.responseCode
        val body = readStream(if (code in 200..299) conn.inputStream else conn.errorStream)
        conn.disconnect()

        if (code == 404) {
            throw ModelNotFoundException(extractApiError(code, body))
        }
        if (code !in 200..299) {
            throw IllegalStateException(extractApiError(code, body))
        }

        val json = JSONObject(body)
        val models = json.optJSONArray("models") ?: return@withContext emptyList()
        val excludedTokens = listOf(
            "embedding", "aqa", "imagen", "veo", "lyria",
            "tts", "transcribe", "live", "native-audio",
            "image-generation", "image-preview", "robotics",
            "computer-use", "decision", "gemma"
        )

        val candidates = buildList {
            for (i in 0 until models.length()) {
                val m = models.getJSONObject(i)
                val name = m.optString("name", "").removePrefix("models/")
                val lower = name.lowercase()
                val methods = m.optJSONArray("supportedGenerationMethods")
                var supportsGenerate = false
                if (methods != null) {
                    for (j in 0 until methods.length()) {
                        if (methods.optString(j) == "generateContent") {
                            supportsGenerate = true
                            break
                        }
                    }
                }
                val isExcluded = excludedTokens.any { lower.contains(it) }
                if (supportsGenerate && lower.contains("gemini") && !isExcluded) {
                    add(name)
                }
            }
        }

        candidates.sortedWith(
            compareByDescending<String> { scoreModelForAssistant(it) }
                .thenByDescending { it }
        )
    }

    private fun scoreModelForAssistant(modelName: String): Int {
        val m = modelName.lowercase()
        var score = 0
        // Prioritize free-tier friendly Flash-Lite and stable Flash models first
        if (m.contains("flash-lite") && !m.contains("preview") && !m.contains("exp")) score += 130
        if (m == "gemini-flash-lite-latest") score += 135
        if (m == "gemini-flash-latest") score += 120
        if (m.contains("flash") && !m.contains("lite") && !m.contains("preview") && !m.contains("exp")) score += 110
        if (m.contains("flash-lite")) score += 80
        if (m.contains("flash")) score += 60
        if (m.contains("hydrogen") || m.contains("helium")) score += 50
        if (m.contains("pro") && !m.contains("exp")) score += 35
        if (m.contains("neon") || m.contains("carbon")) score += 30
        when {
            m.contains("2.5") -> score += 20
            m.contains("3") -> score += 18
            m.contains("2.0") -> score += 12
            m.contains("4") -> score += 10
        }
        // Penalize preview / experimental / dated snapshots (often limit: 0 on free tier)
        if (m.contains("preview") || m.contains("exp")) score -= 25
        if (Regex("-\\d{3}$|-\\d{2}-\\d{2}$").containsMatchIn(m)) score -= 8
        return score
    }

    suspend fun pingModel(apiKey: String, model: String) = withContext(Dispatchers.IO) {
        val cleanModel = model.removePrefix("models/").trim()
        val endpoint = "$BASE_URL/models/$cleanModel:generateContent"
        val payload = JSONObject()
            .put(
                "contents",
                JSONArray().put(
                    JSONObject()
                        .put("role", "user")
                        .put("parts", JSONArray().put(JSONObject().put("text", "di ok")))
                )
            )
            .put("generationConfig", JSONObject().put("maxOutputTokens", 8))
        postJson(endpoint, apiKey, payload)
    }

    class ModelNotFoundException(message: String) : IllegalStateException(message)
    class QuotaExceededException(message: String) : IllegalStateException(message)

    private fun parseGenerateResponse(responseJson: JSONObject): GeminiTurnResult {
        val candidates = responseJson.optJSONArray("candidates")
            ?: throw IllegalStateException("Gemini no devolvió candidatos en la respuesta.")
        if (candidates.length() == 0) {
            val blockReason = responseJson.optJSONObject("promptFeedback")?.optString("blockReason")
            throw IllegalStateException(
                if (!blockReason.isNullOrBlank()) "Solicitud bloqueada: $blockReason"
                else "Gemini devolvió una respuesta vacía."
            )
        }

        val candidate = candidates.getJSONObject(0)
        val content = candidate.optJSONObject("content")
        val parts = content?.optJSONArray("parts")

        val textParts = mutableListOf<String>()
        val calls = mutableListOf<GeminiFunctionCall>()

        if (parts != null) {
            for (i in 0 until parts.length()) {
                val part = parts.getJSONObject(i)
                val text = part.optString("text", "")
                if (text.isNotBlank() && !part.optBoolean("thought", false)) {
                    textParts.add(text)
                }
                val fnCall = part.optJSONObject("functionCall")
                if (fnCall != null) {
                    val name = fnCall.optString("name", "")
                    val args = fnCall.optJSONObject("args") ?: JSONObject()
                    if (name.isNotBlank()) {
                        calls.add(GeminiFunctionCall(name = name, args = args))
                    }
                }
            }
        }

        return GeminiTurnResult(
            text = textParts.joinToString("\n").trim(),
            functionCalls = calls,
            rawModelContent = content
        )
    }

    private fun postJson(endpoint: String, apiKey: String, payload: JSONObject): JSONObject {
        val url = URL(endpoint)
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 20_000
            readTimeout = 45_000
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            setRequestProperty("x-goog-api-key", apiKey.trim())
        }

        OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
            writer.write(payload.toString())
        }

        val code = conn.responseCode
        val body = readStream(if (code in 200..299) conn.inputStream else conn.errorStream)
        conn.disconnect()

        if (code == 404) {
            throw ModelNotFoundException(extractApiError(code, body))
        }
        if (code == 429) {
            throw QuotaExceededException(extractApiError(code, body))
        }
        if (code !in 200..299) {
            throw IllegalStateException(extractApiError(code, body))
        }

        return JSONObject(body)
    }

    private fun extractApiError(code: Int, body: String): String {
        val msg = runCatching {
            JSONObject(body).optJSONObject("error")?.optString("message")
        }.getOrNull()
        return when (code) {
            400 -> "Petición inválida a Gemini (400): ${msg ?: body.take(200)}"
            401, 403 -> "API Key de Gemini inválida o sin permisos ($code). Revisa tu clave en Ajustes."
            404 -> "Modelo no encontrado (404): ${msg ?: "pulsa Verificar en Ajustes para cargar modelos activos."}"
            429 -> "Cuota agotada / límite 0 en este modelo (429): ${msg?.take(220) ?: "espera unos segundos o cambia a otro modelo en Ajustes."}"
            else -> "Error Gemini ($code): ${msg ?: body.take(200)}"
        }
    }

    private fun readStream(stream: java.io.InputStream?): String {
        if (stream == null) return ""
        return BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { it.readText() }
    }

    companion object {
        private const val BASE_URL = "https://generativelanguage.googleapis.com/v1beta"
    }
}
