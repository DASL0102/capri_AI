package com.agenteia.assistant.ai

import com.agenteia.assistant.data.AiProvider
import com.agenteia.assistant.data.AssistantSettings
import com.agenteia.assistant.data.ChatMessage
import com.agenteia.assistant.data.ToolExecutionRecord
import com.agenteia.assistant.data.WebSource
import com.agenteia.assistant.tools.PhoneToolExecutor
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class AgentRunResult(
    val replyText: String,
    val spokenText: String,
    val toolRecords: List<ToolExecutionRecord>,
    val sources: List<WebSource>,
    val notesChanged: Boolean
)

class AgentOrchestrator(
    private val geminiClient: GeminiClient,
    private val toolExecutor: PhoneToolExecutor,
    private val groqClient: GroqClient = GroqClient()
) {

    suspend fun runTurn(
        userMessage: String,
        history: List<ChatMessage>,
        settings: AssistantSettings,
        onToolStarted: (String) -> Unit,
        onToolCompleted: (ToolExecutionRecord) -> Unit,
        onModelAutoResolved: (String, List<String>) -> Unit = { _, _ -> }
    ): AgentRunResult {
        return when (settings.aiProvider) {
            AiProvider.GROQ -> runGroqTurn(userMessage, history, settings, onToolStarted, onToolCompleted)
            AiProvider.GEMINI -> runGeminiTurn(userMessage, history, settings, onToolStarted, onToolCompleted, onModelAutoResolved)
        }
    }

    private suspend fun runGeminiTurn(
        userMessage: String,
        history: List<ChatMessage>,
        settings: AssistantSettings,
        onToolStarted: (String) -> Unit,
        onToolCompleted: (ToolExecutionRecord) -> Unit,
        onModelAutoResolved: (String, List<String>) -> Unit
    ): AgentRunResult {
        if (settings.geminiApiKey.isBlank()) {
            throw IllegalStateException(
                "Configura tu API Key de Gemini en Ajustes (o cambia al proveedor Groq gratis)."
            )
        }

        var activeSettings = settings
        val contents = buildGeminiContents(history, userMessage)
        val declarations = toolExecutor.toolDeclarationsJson()
        val systemPrompt = buildSystemPrompt(activeSettings)

        val records = mutableListOf<ToolExecutionRecord>()
        val collectedSources = mutableListOf<WebSource>()
        var notesChanged = false
        var finalText = ""
        var triedAutoResolve = false

        for (step in 0 until MAX_AGENT_STEPS) {
            val turn = try {
                geminiClient.generateWithTools(
                    apiKey = activeSettings.geminiApiKey,
                    model = activeSettings.geminiModel,
                    systemInstruction = systemPrompt,
                    contents = contents,
                    toolDeclarations = declarations
                )
            } catch (recoverable: Exception) {
                val isModelOrQuotaError = recoverable is GeminiClient.ModelNotFoundException ||
                    recoverable is GeminiClient.QuotaExceededException
                if (!isModelOrQuotaError || triedAutoResolve) throw recoverable
                triedAutoResolve = true

                onToolStarted("Saltando glitch... buscando modelo con cuota...")
                val available = geminiClient.listAvailableModels(activeSettings.geminiApiKey)
                val fallbacks = available.filter { it != activeSettings.geminiModel }.take(5)
                var succeededTurn: GeminiTurnResult? = null
                var lastErr: Exception = recoverable

                for (candidate in fallbacks) {
                    onToolStarted("Probando $candidate...")
                    try {
                        val attempt = geminiClient.generateWithTools(
                            apiKey = activeSettings.geminiApiKey,
                            model = candidate,
                            systemInstruction = systemPrompt,
                            contents = contents,
                            toolDeclarations = declarations
                        )
                        activeSettings = activeSettings.copy(geminiModel = candidate)
                        onModelAutoResolved(candidate, available)
                        succeededTurn = attempt
                        break
                    } catch (e: Exception) {
                        lastErr = e
                        if (e !is GeminiClient.ModelNotFoundException && e !is GeminiClient.QuotaExceededException) {
                            throw e
                        }
                    }
                }
                succeededTurn ?: throw lastErr
            }

            if (turn.functionCalls.isEmpty()) {
                finalText = turn.text.ifBlank {
                    if (records.isNotEmpty()) {
                        "Listo, choom. Completé: " + records.joinToString(", ") { it.summary }
                    } else {
                        "Hecho."
                    }
                }
                break
            }

            turn.rawModelContent?.let { contents.put(it) }

            val responseParts = JSONArray()
            for (call in turn.functionCalls) {
                onToolStarted(toolExecutor.friendlyLabelForTool(call.name, call.args))
                val outcome = toolExecutor.execute(call.name, call.args, activeSettings)
                if (outcome.notesChanged) notesChanged = true
                if (outcome.sources.isNotEmpty()) collectedSources.addAll(outcome.sources)

                val record = ToolExecutionRecord(
                    toolName = outcome.toolName,
                    summary = outcome.summary,
                    success = outcome.success,
                    detail = outcome.resultJson.toString()
                )
                records.add(record)
                onToolCompleted(record)

                responseParts.put(
                    JSONObject().put(
                        "functionResponse",
                        JSONObject()
                            .put("name", call.name)
                            .put("response", outcome.resultJson)
                    )
                )
            }

            contents.put(
                JSONObject()
                    .put("role", "user")
                    .put("parts", responseParts)
            )

            if (step == MAX_AGENT_STEPS - 1 && finalText.isBlank()) {
                finalText = "Listo: " + records.joinToString("; ") { it.summary }
            }
        }

        return AgentRunResult(
            replyText = finalText,
            spokenText = sanitizeForSpeech(finalText),
            toolRecords = records,
            sources = collectedSources.distinctBy { it.url },
            notesChanged = notesChanged
        )
    }

    private suspend fun runGroqTurn(
        userMessage: String,
        history: List<ChatMessage>,
        settings: AssistantSettings,
        onToolStarted: (String) -> Unit,
        onToolCompleted: (ToolExecutionRecord) -> Unit
    ): AgentRunResult {
        if (settings.groqApiKey.isBlank()) {
            throw IllegalStateException(
                "Configura tu API Key gratuita de Groq en Ajustes (console.groq.com)."
            )
        }

        val systemPrompt = buildSystemPrompt(settings)
        val messages = JSONArray().apply {
            put(JSONObject().put("role", "system").put("content", systemPrompt))
            history.filter { !it.isError }.takeLast(10).forEach { msg ->
                put(
                    JSONObject()
                        .put("role", if (msg.isUser) "user" else "assistant")
                        .put("content", msg.text)
                )
            }
            put(JSONObject().put("role", "user").put("content", userMessage))
        }

        val openAiTools = groqClient.convertGeminiToolsToOpenAi(toolExecutor.toolDeclarationsJson())
        val records = mutableListOf<ToolExecutionRecord>()
        val collectedSources = mutableListOf<WebSource>()
        var notesChanged = false
        var finalText = ""

        for (step in 0 until MAX_AGENT_STEPS) {
            val turn = groqClient.chatWithTools(
                apiKey = settings.groqApiKey,
                model = settings.groqModel,
                messages = messages,
                openAiTools = openAiTools
            )

            if (turn.toolCalls.isEmpty()) {
                finalText = turn.text.ifBlank {
                    if (records.isNotEmpty()) {
                        "Listo, choom. Completé: " + records.joinToString(", ") { it.summary }
                    } else {
                        "Hecho."
                    }
                }
                break
            }

            messages.put(turn.rawAssistantMessage)

            for (call in turn.toolCalls) {
                onToolStarted(toolExecutor.friendlyLabelForTool(call.name, call.args))
                val outcome = toolExecutor.execute(call.name, call.args, settings)
                if (outcome.notesChanged) notesChanged = true
                if (outcome.sources.isNotEmpty()) collectedSources.addAll(outcome.sources)

                val record = ToolExecutionRecord(
                    toolName = outcome.toolName,
                    summary = outcome.summary,
                    success = outcome.success,
                    detail = outcome.resultJson.toString()
                )
                records.add(record)
                onToolCompleted(record)

                messages.put(
                    JSONObject()
                        .put("role", "tool")
                        .put("tool_call_id", call.id)
                        .put("name", call.name)
                        .put("content", outcome.resultJson.toString())
                )
            }

            if (step == MAX_AGENT_STEPS - 1 && finalText.isBlank()) {
                finalText = "Listo: " + records.joinToString("; ") { it.summary }
            }
        }

        return AgentRunResult(
            replyText = finalText,
            spokenText = sanitizeForSpeech(finalText),
            toolRecords = records,
            sources = collectedSources.distinctBy { it.url },
            notesChanged = notesChanged
        )
    }

    private fun buildSystemPrompt(settings: AssistantSettings): String {
        val nowFormatted = SimpleDateFormat("EEEE d 'de' MMMM yyyy, HH:mm", Locale("es", "ES")).format(Date())
        return buildString {
            append(settings.systemPersona)
            append("\n\nTu nombre es ${settings.assistantName}.")
            if (settings.userName.isNotBlank()) {
                append("\nEl usuario quiere que lo llames '${settings.userName}'. Dirígete a él/ella usando '${settings.userName}' de forma natural y con tu personalidad.")
            }
            append("\nFecha y hora actual del teléfono: $nowFormatted.")
            append("\nResponde en 1 o 2 frases cortas, ágiles y directas (salvo que te pidan un resumen largo) para que tu voz suene rapidísimo y sin retrasos.")
        }
    }

    private fun buildGeminiContents(history: List<ChatMessage>, newUserMessage: String): JSONArray {
        val contents = JSONArray()
        history.filter { !it.isError }.takeLast(10).forEach { msg ->
            contents.put(
                JSONObject()
                    .put("role", if (msg.isUser) "user" else "model")
                    .put("parts", JSONArray().put(JSONObject().put("text", msg.text)))
            )
        }
        contents.put(
            JSONObject()
                .put("role", "user")
                .put("parts", JSONArray().put(JSONObject().put("text", newUserMessage)))
        )
        return contents
    }

    fun sanitizeForSpeech(text: String): String {
        return text
            .replace(Regex("https?://\\S+"), "")
            .replace(Regex("[*_`#>~]"), "")
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(900)
    }

    companion object {
        private const val MAX_AGENT_STEPS = 6
    }
}
