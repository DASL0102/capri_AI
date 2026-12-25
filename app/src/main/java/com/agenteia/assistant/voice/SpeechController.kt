package com.agenteia.assistant.voice

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.agenteia.assistant.data.AssistantSettings
import com.agenteia.assistant.data.VoiceEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.UUID
import kotlin.coroutines.resume
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.sin

class SpeechController(
    private val context: Context
) : TextToSpeech.OnInitListener {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val fishAudioService = FishAudioTtsService(context)

    private var nativeTts: TextToSpeech? = TextToSpeech(context.applicationContext, this)
    private var nativeReady = false
    private var mediaPlayer: MediaPlayer? = null
    private var activeTempAudio: FishAudioTtsService.SynthesizedAudio? = null
    private var speakJob: Job? = null
    private var lipSyncJob: Job? = null

    private val _isSpeaking = MutableStateFlow(false)
    val isSpeaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()

    private val _speechEnergy = MutableStateFlow(0f)
    val speechEnergy: StateFlow<Float> = _speechEnergy.asStateFlow()

    // Active native utterance hooks
    private var nativeFullText: String = ""
    private var nativeOnStarted: (() -> Unit)? = null
    private var nativeOnProgress: ((String) -> Unit)? = null
    private var nativeOnDone: (() -> Unit)? = null
    private var nativeRangeReceived = false
    private var nativeFallbackRevealJob: Job? = null

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            nativeReady = true
            val tts = nativeTts ?: return
            val esLocale = Locale("es", "ES")
            val result = tts.setLanguage(esLocale)
            if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
                tts.setLanguage(Locale.getDefault())
            }
            tts.setSpeechRate(1.06f)
            tts.setPitch(1.04f)
            tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {
                    scope.launch {
                        _isSpeaking.value = true
                        startLipSyncAnimation()
                        nativeRangeReceived = false
                        nativeOnStarted?.invoke()
                        startNativeFallbackReveal()
                    }
                }

                override fun onRangeStart(utteranceId: String?, start: Int, end: Int, frame: Int) {
                    scope.launch {
                        nativeRangeReceived = true
                        nativeFallbackRevealJob?.cancel()
                        val full = nativeFullText
                        if (full.isNotEmpty()) {
                            val safeEnd = end.coerceIn(1, full.length)
                            nativeOnProgress?.invoke(full.substring(0, safeEnd))
                        }
                    }
                }

                override fun onDone(utteranceId: String?) {
                    scope.launch {
                        nativeFallbackRevealJob?.cancel()
                        if (nativeFullText.isNotEmpty()) {
                            nativeOnProgress?.invoke(nativeFullText)
                        }
                        finishNativeUtterance()
                    }
                }

                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    scope.launch { finishNativeUtterance() }
                }

                override fun onError(utteranceId: String?, errorCode: Int) {
                    scope.launch { finishNativeUtterance() }
                }
            })
        }
    }

    /**
     * Speaks [spokenText] while progressively revealing [displayText] synchronized with real audio playback.
     * - [onAudioStarted] fires only when the first audio actually begins playing.
     * - [onTextRevealed] fires continuously as words are spoken.
     * - Pipelining splits long Fish Audio replies by sentence so sentence 1 plays 2-3x faster while sentence 2 pre-generates.
     */
    fun speak(
        text: String,
        settings: AssistantSettings,
        displayText: String = text,
        allowCache: Boolean = false,
        onAudioStarted: () -> Unit = {},
        onTextRevealed: (String) -> Unit = {},
        onStatusNotice: (String) -> Unit = {},
        onCompleted: () -> Unit = {}
    ) {
        val cleanSpoken = text.trim()
        val fullDisplay = displayText.trim().ifEmpty { cleanSpoken }
        if (cleanSpoken.isEmpty()) {
            onAudioStarted()
            onTextRevealed(fullDisplay)
            onCompleted()
            return
        }

        stop()

        speakJob = scope.launch {
            val useFish = settings.voiceEngine == VoiceEngine.FISH_AUDIO && settings.fishApiKey.isNotBlank()
            if (useFish) {
                try {
                    speakFishPipelined(
                        spokenText = cleanSpoken,
                        displayText = fullDisplay,
                        settings = settings,
                        allowCache = allowCache,
                        onAudioStarted = onAudioStarted,
                        onTextRevealed = onTextRevealed
                    )
                    // Ensure final full text is shown at end
                    onTextRevealed(fullDisplay)
                    stopPlaybackStateOnly()
                    onCompleted()
                } catch (e: Exception) {
                    if (!isActive) return@launch
                    onStatusNotice(e.message ?: "No se pudo usar Fish Audio; usando voz nativa.")
                    speakNativeInternal(
                        text = cleanSpoken,
                        displayText = fullDisplay,
                        onAudioStarted = onAudioStarted,
                        onTextRevealed = onTextRevealed,
                        onCompleted = onCompleted
                    )
                }
            } else {
                speakNativeInternal(
                    text = cleanSpoken,
                    displayText = fullDisplay,
                    onAudioStarted = onAudioStarted,
                    onTextRevealed = onTextRevealed,
                    onCompleted = onCompleted
                )
            }
        }
    }

    private suspend fun speakFishPipelined(
        spokenText: String,
        displayText: String,
        settings: AssistantSettings,
        allowCache: Boolean,
        onAudioStarted: () -> Unit,
        onTextRevealed: (String) -> Unit
    ) {
        val chunks = if (allowCache || spokenText.length <= 95) {
            listOf(spokenText)
        } else {
            splitIntoSentences(spokenText)
        }

        // Map each chunk to its proportional range in displayText so words reveal seamlessly
        val totalSpokenChars = chunks.sumOf { it.length }.coerceAtLeast(1)
        val displayWords = displayText.split(Regex("\\s+")).filter { it.isNotEmpty() }
        val totalWords = displayWords.size.coerceAtLeast(1)

        var startedNotified = false
        var charsCompletedBefore = 0

        // Kick off synthesis of chunk 0 immediately
        var nextDeferred: Deferred<FishAudioTtsService.SynthesizedAudio>? = scope.async(Dispatchers.IO) {
            fishAudioService.synthesizeToMp3(
                apiKey = settings.fishApiKey,
                text = chunks[0],
                referenceId = settings.fishReferenceId,
                model = settings.fishModel,
                allowCache = allowCache && chunks.size == 1
            )
        }

        for (index in chunks.indices) {
            val currentAudio = nextDeferred!!.await()

            // Immediately prefetch next sentence in parallel while current sentence plays!
            nextDeferred = if (index + 1 < chunks.size) {
                val nextText = chunks[index + 1]
                scope.async(Dispatchers.IO) {
                    fishAudioService.synthesizeToMp3(
                        apiKey = settings.fishApiKey,
                        text = nextText,
                        referenceId = settings.fishReferenceId,
                        model = settings.fishModel,
                        allowCache = false
                    )
                }
            } else {
                null
            }

            val chunkStartFraction = charsCompletedBefore.toFloat() / totalSpokenChars.toFloat()
            val chunkEndFraction = (charsCompletedBefore + chunks[index].length).toFloat() / totalSpokenChars.toFloat()

            try {
                playAudioChunkWithSyncedReveal(
                    audio = currentAudio,
                    onFirstPlayStart = {
                        if (!startedNotified) {
                            startedNotified = true
                            onAudioStarted()
                        }
                    },
                    onFractionProgress = { localFrac ->
                        val globalFrac = (chunkStartFraction + (chunkEndFraction - chunkStartFraction) * localFrac)
                            .coerceIn(0f, 1f)
                        val count = ceil(totalWords * globalFrac).toInt().coerceIn(1, totalWords)
                        onTextRevealed(displayWords.take(count).joinToString(" "))
                    }
                )
            } finally {
                if (!currentAudio.isCachedPersistent) {
                    runCatching { currentAudio.file.delete() }
                }
            }

            charsCompletedBefore += chunks[index].length
        }
    }

    private suspend fun playAudioChunkWithSyncedReveal(
        audio: FishAudioTtsService.SynthesizedAudio,
        onFirstPlayStart: () -> Unit,
        onFractionProgress: (Float) -> Unit
    ) = withContext(Dispatchers.Main) {
        activeTempAudio = audio
        var progressJob: Job? = null

        try {
            suspendCancellableCoroutine<Unit> { cont ->
                val player = MediaPlayer()
                mediaPlayer = player
                try {
                    player.setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ASSISTANT)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    )
                    player.setDataSource(audio.file.absolutePath)
                    player.setOnCompletionListener {
                        progressJob?.cancel()
                        onFractionProgress(1f)
                        if (cont.isActive) cont.resume(Unit)
                    }
                    player.setOnErrorListener { _, _, _ ->
                        progressJob?.cancel()
                        if (cont.isActive) cont.resume(Unit)
                        true
                    }
                    player.prepare()
                    val durationMs = player.duration.coerceAtLeast(300)
                    player.start()
                    _isSpeaking.value = true
                    startLipSyncAnimation()
                    onFirstPlayStart()

                    // Synchronize text reveal directly with real MediaPlayer playback position
                    progressJob = scope.launch {
                        while (isActive && player.isPlaying) {
                            val pos = runCatching { player.currentPosition }.getOrDefault(0)
                            val frac = (pos.toFloat() / durationMs.toFloat()).coerceIn(0.05f, 1f)
                            onFractionProgress(frac)
                            delay(45L)
                        }
                    }

                    cont.invokeOnCancellation {
                        progressJob?.cancel()
                        releaseMediaPlayer()
                    }
                } catch (e: Exception) {
                    progressJob?.cancel()
                    releaseMediaPlayer()
                    if (cont.isActive) cont.resume(Unit)
                }
            }
        } finally {
            progressJob?.cancel()
            releaseMediaPlayer()
        }
    }

    private fun speakNativeInternal(
        text: String,
        displayText: String,
        onAudioStarted: () -> Unit,
        onTextRevealed: (String) -> Unit,
        onCompleted: () -> Unit
    ) {
        val tts = nativeTts
        if (!nativeReady || tts == null) {
            onAudioStarted()
            onTextRevealed(displayText)
            onCompleted()
            return
        }
        nativeFullText = displayText
        nativeOnStarted = onAudioStarted
        nativeOnProgress = onTextRevealed
        nativeOnDone = onCompleted

        val utteranceId = UUID.randomUUID().toString()
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
    }

    private fun startNativeFallbackReveal() {
        nativeFallbackRevealJob?.cancel()
        val full = nativeFullText
        val words = full.split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (words.isEmpty()) return

        nativeFallbackRevealJob = scope.launch {
            // Wait briefly to see if device TTS fires exact onRangeStart callbacks
            delay(260L)
            if (nativeRangeReceived) return@launch
            for (i in 1..words.size) {
                if (!isActive || nativeRangeReceived || !_isSpeaking.value) break
                nativeOnProgress?.invoke(words.take(i).joinToString(" "))
                delay(210L)
            }
        }
    }

    private fun finishNativeUtterance() {
        val cb = nativeOnDone
        nativeOnStarted = null
        nativeOnProgress = null
        nativeOnDone = null
        nativeFullText = ""
        nativeFallbackRevealJob?.cancel()
        stopPlaybackStateOnly()
        cb?.invoke()
    }

    private fun splitIntoSentences(text: String): List<String> {
        val rawParts = text.split(Regex("(?<=[.!?¡¿])\\s+"))
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        if (rawParts.size <= 1) return listOf(text)

        // Merge tiny fragments (< 28 chars) with neighbor so TTS cadence stays natural
        val merged = mutableListOf<String>()
        for (part in rawParts) {
            if (merged.isNotEmpty() && merged.last().length < 28) {
                merged[merged.lastIndex] = "${merged.last()} $part"
            } else {
                merged.add(part)
            }
        }
        return merged.take(4)
    }

    private fun startLipSyncAnimation() {
        lipSyncJob?.cancel()
        lipSyncJob = scope.launch {
            var phase = 0f
            while (isActive && _isSpeaking.value) {
                val primary = abs(sin(phase * 1.0f))
                val harmonic = abs(sin(phase * 2.35f + 0.7f))
                val pauseGate = if (sin(phase * 0.27f) > -0.72f) 1f else 0.18f
                val energy = ((0.22f + primary * 0.48f + harmonic * 0.30f) * pauseGate).coerceIn(0.08f, 1f)
                _speechEnergy.value = energy
                phase += 0.42f
                delay(45L)
            }
            _speechEnergy.value = 0f
        }
    }

    private fun stopPlaybackStateOnly() {
        lipSyncJob?.cancel()
        lipSyncJob = null
        _isSpeaking.value = false
        _speechEnergy.value = 0f
        releaseMediaPlayer()
    }

    fun stop() {
        speakJob?.cancel()
        speakJob = null
        nativeFallbackRevealJob?.cancel()
        nativeFallbackRevealJob = null
        nativeOnStarted = null
        nativeOnProgress = null
        nativeOnDone = null
        nativeFullText = ""
        nativeTts?.stop()
        stopPlaybackStateOnly()
    }

    private fun releaseMediaPlayer() {
        runCatching {
            mediaPlayer?.let { mp ->
                if (mp.isPlaying) mp.stop()
                mp.release()
            }
        }
        mediaPlayer = null
        activeTempAudio?.let { audio ->
            if (!audio.isCachedPersistent) {
                runCatching { audio.file.delete() }
            }
        }
        activeTempAudio = null
    }

    fun release() {
        stop()
        nativeTts?.shutdown()
        nativeTts = null
        scope.cancel()
    }
}
