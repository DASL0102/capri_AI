package com.agenteia.assistant.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.agenteia.assistant.ai.AgentOrchestrator
import com.agenteia.assistant.ai.GeminiClient
import com.agenteia.assistant.data.AiProvider
import com.agenteia.assistant.data.AssistantNote
import com.agenteia.assistant.data.AssistantSettings
import com.agenteia.assistant.data.AvatarState
import com.agenteia.assistant.data.ChatMessage
import com.agenteia.assistant.data.DefaultRoutines
import com.agenteia.assistant.data.MultitaskRoutine
import com.agenteia.assistant.data.SettingsStore
import com.agenteia.assistant.overlay.CapriLocalBehaviors
import com.agenteia.assistant.overlay.CapriOverlayService
import com.agenteia.assistant.tools.PhoneToolExecutor
import com.agenteia.assistant.voice.SpeechController
import com.agenteia.assistant.voice.VoiceInputManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

data class AssistantUiState(
    val settings: AssistantSettings = AssistantSettings(),
    val messages: List<ChatMessage> = emptyList(),
    val notes: List<AssistantNote> = emptyList(),
    val routines: List<MultitaskRoutine> = DefaultRoutines.presets,
    val avatarState: AvatarState = AvatarState.IDLE,
    val audioEnergy: Float = 0f,
    val statusBanner: String = "",
    val partialVoiceText: String = "",
    val isBusy: Boolean = false,
    val availableModels: List<String> = listOf(
        "gemini-flash-latest",
        "gemini-2.5-flash",
        "gemini-3.5-flash",
        "gemini-4-hydrogen"
    ),
    val snackbarMessage: String? = null
)

class AssistantViewModel(application: Application) : AndroidViewModel(application) {

    private val settingsStore = SettingsStore(application)
    private val geminiClient = GeminiClient()
    private val toolExecutor = PhoneToolExecutor(application, settingsStore, geminiClient)
    private val orchestrator = AgentOrchestrator(geminiClient, toolExecutor)
    private val speechController = SpeechController(application)
    private val voiceInputManager = VoiceInputManager(application)

    private val _uiState = MutableStateFlow(AssistantUiState())
    val uiState: StateFlow<AssistantUiState> = _uiState.asStateFlow()

    // Keeps full text if user interrupts speech mid-reveal so message completes cleanly
    private var activeRevealingMessageId: String? = null
    private var activeRevealingFullMessage: ChatMessage? = null

    init {
        val loadedSettings = settingsStore.loadSettings()
        val loadedNotes = settingsStore.loadNotes()
        val customRoutines = settingsStore.loadCustomRoutines()

        val needsKey = when (loadedSettings.aiProvider) {
            AiProvider.GEMINI -> loadedSettings.geminiApiKey.isBlank()
            AiProvider.GROQ -> loadedSettings.groqApiKey.isBlank()
        }
        val caller = loadedSettings.userName.ifBlank { "choom" }
        val welcome = ChatMessage(
            isUser = false,
            text = "⚡ ¡Hey, $caller! Soy ${loadedSettings.assistantName}, tu glitch favorito viviendo directo en tu teléfono. " +
                "Puedo llamar, mandar WhatsApp o SMS, buscar en la red, abrir apps, decirte aquí estoy si pierdes el teléfono y ejecutar varias tareas con solo escuchar \"Oye Capri\" desde tu pantalla de inicio.\n\n" +
                if (needsKey) {
                    "Conéctame en Ajustes con tu API Key de Gemini o Groq gratis (y tu voz de Fish Audio si quieres) y activa el botón 'Capri en Pantalla'."
                } else {
                    "Activa 'Capri en Pantalla' arriba para verme flotando como glitch en tu inicio, o tócame para hablar ahora."
                }
        )

        _uiState.value = AssistantUiState(
            settings = loadedSettings,
            messages = listOf(welcome),
            notes = loadedNotes,
            routines = DefaultRoutines.presets + customRoutines
        )

        observeVoiceFlows()
    }

    private fun observeVoiceFlows() {
        viewModelScope.launch {
            combine(
                speechController.isSpeaking,
                speechController.speechEnergy,
                voiceInputManager.isListening,
                voiceInputManager.rmsLevel,
                voiceInputManager.partialTranscript
            ) { speaking, speakEnergy, listening, micRms, partial ->
                VoiceSnapshot(speaking, speakEnergy, listening, micRms, partial)
            }.collect { snap ->
                val cur = _uiState.value
                val nextAvatarState = when {
                    snap.listening -> AvatarState.LISTENING
                    cur.isBusy && cur.avatarState == AvatarState.EXECUTING_TOOL -> AvatarState.EXECUTING_TOOL
                    cur.isBusy -> AvatarState.THINKING
                    snap.speaking -> AvatarState.SPEAKING
                    else -> AvatarState.IDLE
                }
                val nextEnergy = when {
                    snap.listening -> snap.micRms
                    snap.speaking -> snap.speakEnergy
                    else -> 0f
                }
                _uiState.value = cur.copy(
                    avatarState = nextAvatarState,
                    audioEnergy = nextEnergy,
                    partialVoiceText = snap.partial,
                    statusBanner = when {
                        snap.listening && snap.partial.isNotBlank() -> "\"${snap.partial}\""
                        snap.listening -> "Escuchando..."
                        cur.isBusy -> cur.statusBanner
                        snap.speaking -> "${cur.settings.assistantName} hablando..."
                        else -> ""
                    }
                )
            }
        }
    }

    fun sendUserMessage(rawText: String) {
        val text = rawText.trim()
        if (text.isEmpty() || _uiState.value.isBusy) return

        speechController.stop()
        voiceInputManager.stopListening()

        val userMsg = ChatMessage(isUser = true, text = text)
        val historySnapshot = _uiState.value.messages
        val currentSettings = _uiState.value.settings

        // Instant in-character "Find My Phone" reply without GPS
        if (CapriLocalBehaviors.isFindPhoneQuery(text)) {
            val reply = CapriLocalBehaviors.randomFindPhoneReply(currentSettings.userName)
            val fullMsg = ChatMessage(isUser = false, text = reply)
            viewModelScope.launch {
                CapriLocalBehaviors.blinkFlashlightBeacon(getApplication())
            }
            if (currentSettings.autoSpeak) {
                _uiState.value = _uiState.value.copy(
                    messages = historySnapshot + userMsg,
                    isBusy = true,
                    avatarState = AvatarState.THINKING,
                    statusBanner = "⚡ Preparando voz..."
                )
                speakAndRevealInChat(
                    fullMessage = fullMsg,
                    spokenText = reply,
                    settings = currentSettings,
                    allowCache = true
                )
            } else {
                _uiState.value = _uiState.value.copy(
                    messages = historySnapshot + userMsg + fullMsg,
                    isBusy = false,
                    avatarState = AvatarState.IDLE,
                    statusBanner = ""
                )
            }
            return
        }

        _uiState.value = _uiState.value.copy(
            messages = historySnapshot + userMsg,
            isBusy = true,
            avatarState = AvatarState.THINKING,
            statusBanner = "Pensando..."
        )

        viewModelScope.launch {
            try {
                val settings = _uiState.value.settings
                val result = orchestrator.runTurn(
                    userMessage = text,
                    history = historySnapshot,
                    settings = settings,
                    onToolStarted = { label ->
                        _uiState.value = _uiState.value.copy(
                            avatarState = AvatarState.EXECUTING_TOOL,
                            statusBanner = label
                        )
                    },
                    onToolCompleted = { _ -> },
                    onModelAutoResolved = { resolvedModel, models ->
                        val updatedSettings = _uiState.value.settings.copy(geminiModel = resolvedModel)
                        settingsStore.saveSettings(updatedSettings)
                        _uiState.value = _uiState.value.copy(
                            settings = updatedSettings,
                            availableModels = models
                        )
                        postNotice("Modelo actualizado automáticamente a: $resolvedModel")
                    }
                )

                val assistantMsg = ChatMessage(
                    isUser = false,
                    text = result.replyText,
                    toolRecords = result.toolRecords,
                    sources = result.sources
                )

                val updatedNotes = if (result.notesChanged) settingsStore.loadNotes() else _uiState.value.notes

                if (settings.autoSpeak) {
                    // Do NOT show the text until voice actually starts playing!
                    _uiState.value = _uiState.value.copy(
                        notes = updatedNotes,
                        isBusy = true,
                        avatarState = AvatarState.THINKING,
                        statusBanner = "⚡ Sintetizando voz..."
                    )
                    speakAndRevealInChat(
                        fullMessage = assistantMsg,
                        spokenText = result.spokenText,
                        settings = settings,
                        allowCache = false
                    )
                } else {
                    _uiState.value = _uiState.value.copy(
                        messages = _uiState.value.messages + assistantMsg,
                        notes = updatedNotes,
                        isBusy = false,
                        avatarState = AvatarState.IDLE,
                        statusBanner = ""
                    )
                }
            } catch (e: Exception) {
                val errText = e.message ?: "Ocurrió un error procesando tu solicitud."
                val errMsg = ChatMessage(isUser = false, text = errText, isError = true)
                _uiState.value = _uiState.value.copy(
                    messages = _uiState.value.messages + errMsg,
                    isBusy = false,
                    avatarState = AvatarState.ERROR,
                    statusBanner = "Error"
                )
            }
        }
    }

    private fun speakAndRevealInChat(
        fullMessage: ChatMessage,
        spokenText: String,
        settings: AssistantSettings,
        allowCache: Boolean
    ) {
        activeRevealingMessageId = fullMessage.id
        activeRevealingFullMessage = fullMessage
        var bubbleInserted = false

        speechController.speak(
            text = spokenText,
            displayText = fullMessage.text,
            settings = settings,
            allowCache = allowCache,
            onAudioStarted = {
                bubbleInserted = true
                val initialBubble = fullMessage.copy(text = "")
                _uiState.value = _uiState.value.copy(
                    messages = _uiState.value.messages + initialBubble,
                    isBusy = false,
                    avatarState = AvatarState.SPEAKING,
                    statusBanner = "${settings.assistantName} hablando..."
                )
            },
            onTextRevealed = { partial ->
                if (!bubbleInserted) {
                    bubbleInserted = true
                    _uiState.value = _uiState.value.copy(
                        messages = _uiState.value.messages + fullMessage.copy(text = partial),
                        isBusy = false
                    )
                } else {
                    _uiState.value = _uiState.value.copy(
                        messages = _uiState.value.messages.map { m ->
                            if (m.id == fullMessage.id) m.copy(text = partial) else m
                        }
                    )
                }
            },
            onStatusNotice = { notice -> postNotice(notice) },
            onCompleted = {
                finalizeRevealingBubble(fullMessage)
                if (_uiState.value.settings.continuousHandsFree) {
                    startVoiceInput()
                }
            }
        )
    }

    private fun finalizeRevealingBubble(fullMessage: ChatMessage) {
        activeRevealingMessageId = null
        activeRevealingFullMessage = null
        val exists = _uiState.value.messages.any { it.id == fullMessage.id }
        val updatedMessages = if (exists) {
            _uiState.value.messages.map { m -> if (m.id == fullMessage.id) fullMessage else m }
        } else {
            _uiState.value.messages + fullMessage
        }
        _uiState.value = _uiState.value.copy(
            messages = updatedMessages,
            isBusy = false,
            avatarState = AvatarState.IDLE,
            statusBanner = ""
        )
    }

    fun onAvatarTapped() {
        when {
            speechController.isSpeaking.value -> {
                speechController.stop()
                activeRevealingFullMessage?.let { finalizeRevealingBubble(it) }
            }
            voiceInputManager.isListening.value -> voiceInputManager.stopListening()
            !_uiState.value.isBusy -> startVoiceInput()
        }
    }

    fun startVoiceInput() {
        speechController.stop()
        CapriOverlayService.pauseWakeForInAppMic(getApplication(), true)
        voiceInputManager.startListening(
            onResult = { spokenText ->
                CapriOverlayService.pauseWakeForInAppMic(getApplication(), false)
                sendUserMessage(spokenText)
            },
            onError = { err ->
                CapriOverlayService.pauseWakeForInAppMic(getApplication(), false)
                postNotice(err)
            }
        )
    }

    fun stopVoiceAndSpeech() {
        speechController.stop()
        voiceInputManager.stopListening()
        activeRevealingFullMessage?.let { finalizeRevealingBubble(it) }
        CapriOverlayService.pauseWakeForInAppMic(getApplication(), false)
    }

    fun speakMessage(text: String) {
        val clean = orchestrator.sanitizeForSpeech(text)
        speechController.speak(
            text = clean,
            settings = _uiState.value.settings,
            onStatusNotice = { notice -> postNotice(notice) }
        )
    }

    fun testVoice(settingsToTest: AssistantSettings) {
        val caller = settingsToTest.userName.ifBlank { "choom" }
        val sample = "Ey $caller, soy ${settingsToTest.assistantName}. Ya estoy metida en tu teléfono como un glitch listo para causar un poco de caos útil."
        speechController.speak(
            text = sample,
            settings = settingsToTest,
            onStatusNotice = { notice -> postNotice(notice) }
        )
    }

    fun updateSettings(newSettings: AssistantSettings) {
        settingsStore.saveSettings(newSettings)
        _uiState.value = _uiState.value.copy(settings = newSettings)
        CapriOverlayService.notifySettingsChanged(getApplication())
    }

    fun fetchAvailableGeminiModels(apiKey: String) {
        if (apiKey.isBlank()) {
            postNotice("Primero ingresa tu API Key de Gemini.")
            return
        }
        viewModelScope.launch {
            try {
                postNotice("Verificando modelos y cuota disponible...")
                val models = geminiClient.listAvailableModels(apiKey)
                if (models.isEmpty()) {
                    postNotice("Clave válida, pero no se encontraron modelos de chat disponibles.")
                    return@launch
                }

                // Probe top candidates to find one with real active quota (> 0)
                val candidatesToTest = buildList {
                    val cur = _uiState.value.settings.geminiModel
                    if (models.contains(cur)) add(cur)
                    models.forEach { if (!contains(it)) add(it) }
                }.take(6)

                var workingModel: String? = null
                var lastErrorMsg: String? = null
                for (candidate in candidatesToTest) {
                    try {
                        geminiClient.pingModel(apiKey, candidate)
                        workingModel = candidate
                        break
                    } catch (e: Exception) {
                        lastErrorMsg = e.message
                    }
                }

                val selectedModel = workingModel ?: models.first()
                val updatedSettings = _uiState.value.settings.copy(
                    geminiApiKey = apiKey.trim(),
                    geminiModel = selectedModel
                )
                settingsStore.saveSettings(updatedSettings)
                _uiState.value = _uiState.value.copy(
                    settings = updatedSettings,
                    availableModels = models
                )

                if (workingModel != null) {
                    postNotice("Listo y funcionando con cuota activa: $workingModel")
                } else {
                    postNotice("Clave válida (${models.size} modelos), pero todos devolvieron cuota 429: ${lastErrorMsg?.take(120) ?: ""}")
                }
            } catch (e: Exception) {
                postNotice(e.message ?: "Error al validar API Key.")
            }
        }
    }

    fun runRoutine(routine: MultitaskRoutine) {
        sendUserMessage(routine.prompt)
    }

    fun addCustomRoutine(name: String, description: String, prompt: String) {
        if (name.isBlank() || prompt.isBlank()) return
        val newRoutine = MultitaskRoutine(
            name = name.trim(),
            description = description.trim().ifEmpty { prompt.trim().take(70) },
            prompt = prompt.trim(),
            iconKey = "bolt",
            isCustom = true
        )
        val updated = _uiState.value.routines + newRoutine
        settingsStore.saveCustomRoutines(updated)
        _uiState.value = _uiState.value.copy(routines = updated)
        postNotice("Rutina '${newRoutine.name}' guardada.")
    }

    fun deleteCustomRoutine(id: String) {
        val updated = _uiState.value.routines.filterNot { it.id == id && it.isCustom }
        settingsStore.saveCustomRoutines(updated)
        _uiState.value = _uiState.value.copy(routines = updated)
    }

    fun addNoteManually(title: String, content: String) {
        if (title.isBlank() && content.isBlank()) return
        val note = AssistantNote(
            title = title.trim().ifEmpty { "Nota rápida" },
            content = content.trim()
        )
        val updated = listOf(note) + _uiState.value.notes
        settingsStore.saveNotes(updated)
        _uiState.value = _uiState.value.copy(notes = updated)
    }

    fun toggleNoteCompleted(id: String) {
        val updated = _uiState.value.notes.map {
            if (it.id == id) it.copy(completed = !it.completed) else it
        }
        settingsStore.saveNotes(updated)
        _uiState.value = _uiState.value.copy(notes = updated)
    }

    fun deleteNote(id: String) {
        val updated = _uiState.value.notes.filterNot { it.id == id }
        settingsStore.saveNotes(updated)
        _uiState.value = _uiState.value.copy(notes = updated)
    }

    fun clearChat() {
        speechController.stop()
        val name = _uiState.value.settings.assistantName
        _uiState.value = _uiState.value.copy(
            messages = listOf(
                ChatMessage(
                    isUser = false,
                    text = "Conversación reiniciada. Soy $name, ¿en qué te ayudo ahora?"
                )
            )
        )
    }

    fun postNotice(message: String) {
        _uiState.value = _uiState.value.copy(snackbarMessage = message)
    }

    fun consumeNotice() {
        _uiState.value = _uiState.value.copy(snackbarMessage = null)
    }

    override fun onCleared() {
        super.onCleared()
        speechController.release()
        voiceInputManager.release()
    }

    private data class VoiceSnapshot(
        val speaking: Boolean,
        val speakEnergy: Float,
        val listening: Boolean,
        val micRms: Float,
        val partial: String
    )
}
