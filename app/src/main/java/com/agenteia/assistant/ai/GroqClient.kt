package com.agenteia.assistant.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

data class OpenAiToolCall(
    val id: String,
    val name: String,
    val args: JSONObject
)

data class OpenAiTurnResult(
    val text: String,
    val toolCalls: List<OpenAiToolCall>,
    val rawAssistantMessage: JSONObject
)

class GroqClient {

    suspend fun chatWithTools(
        apiKey: String,
        model: String,
        messages: JSONArray,
        openAiTools: JSONArray
    ): OpenAiTurnResult = withContext(Dispatchers.IO) {
        val cleanModel = model.trim().ifEmpty { "llama-3.3-70b-versatile" }
        val payload = JSONObject().apply {
            put("model", cleanModel)
            put("messages", messages)
            put("temperature", 0.7)
            put("max_tokens", 1024)
            if (openAiTools.length() > 0) {
                put("tools", openAiTools)
                put("tool_choice", "auto")
            }
        }

        val url = URL(ENDPOINT)
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 20_000
            readTimeout = 45_000
            setRequestProperty("Authorization", "Bearer ${apiKey.trim()}")
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
        }

        OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { it.write(payload.toString()) }

        val code = conn.responseCode
        val body = readStream(if (code in 200..299) conn.inputStream else conn.errorStream)
        conn.disconnect()

        if (code !in 200..299) {
            val errMsg = runCatching {
                JSONObject(body).optJSONObject("error")?.optString("message")
            }.getOrNull()
            throw IllegalStateException("Error Groq ($code): ${errMsg ?: body.take(220)}")
        }

        val root = JSONObject(body)
        val choices = root.optJSONArray("choices")
            ?: throw IllegalStateException("Groq no devolvió respuesta.")
        if (choices.length() == 0) {
            throw IllegalStateException("Groq devolvió una respuesta vacía.")
        }

        val messageObj = choices.getJSONObject(0).getJSONObject("message")
        val content = if (messageObj.isNull("content")) "" else messageObj.optString("content", "")
        val calls = mutableListOf<OpenAiToolCall>()
        val rawCalls = messageObj.optJSONArray("tool_calls")
        if (rawCalls != null) {
            for (i in 0 until rawCalls.length()) {
                val c = rawCalls.getJSONObject(i)
                val id = c.optString("id", "call_$i")
                val fn = c.optJSONObject("function") ?: continue
                val name = fn.optString("name", "")
                val argStr = fn.optString("arguments", "{}")
                val argsObj = runCatching { JSONObject(argStr) }.getOrDefault(JSONObject())
                if (name.isNotBlank()) {
                    calls.add(OpenAiToolCall(id = id, name = name, args = argsObj))
                }
            }
        }

        OpenAiTurnResult(
            text = content.trim(),
            toolCalls = calls,
            rawAssistantMessage = messageObj
        )
    }

    fun convertGeminiToolsToOpenAi(geminiDeclarations: JSONArray): JSONArray {
        val out = JSONArray()
        for (i in 0 until geminiDeclarations.length()) {
            val decl = geminiDeclarations.getJSONObject(i)
            val params = decl.optJSONObject("parameters") ?: JSONObject()
            val normalizedParams = normalizeSchemaTypes(params)
            val fnObj = JSONObject()
                .put("name", decl.getString("name"))
                .put("description", decl.optString("description", ""))
                .put("parameters", normalizedParams)
            out.put(
                JSONObject()
                    .put("type", "function")
                    .put("function", fnObj)
            )
        }
        return out
    }

    private fun normalizeSchemaTypes(obj: JSONObject): JSONObject {
        val copy = JSONObject()
        val keys = obj.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val v = obj.get(k)
            when {
                k == "type" && v is String -> copy.put(k, v.lowercase())
                v is JSONObject -> copy.put(k, normalizeSchemaTypes(v))
                else -> copy.put(k, v)
            }
        }
        return copy
    }

    private fun readStream(stream: java.io.InputStream?): String {
        if (stream == null) return ""
        return BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { it.readText() }
    }

    companion object {
        private const val ENDPOINT = "https://api.groq.com/openai/v1/chat/completions"
    }
}
