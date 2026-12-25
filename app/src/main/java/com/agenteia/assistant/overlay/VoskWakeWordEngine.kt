package com.agenteia.assistant.overlay

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.android.RecognitionListener
import org.vosk.android.SpeechService
import java.io.File
import java.io.FileOutputStream

/**
 * 100% Offline on-device wake-word detector for "Oye Capri" powered by Vosk.
 * - Zero Google SpeechRecognizer popups, zero beeps, zero network calls during standby.
 * - Detects "Oye Capri" in ~150ms right on the phone CPU using a small constrained grammar.
 */
class VoskWakeWordEngine(
    private val context: Context,
    private val scope: CoroutineScope
) {

    private var model: Model? = null
    private var speechService: SpeechService? = null
    private var recognizer: Recognizer? = null

    @Volatile
    private var isInitializing = false

    @Volatile
    private var isListening = false

    @Volatile
    private var triggeredThisSession = false

    fun start(
        onStatus: (String) -> Unit,
        onWakeWordDetected: () -> Unit,
        onFailure: (String) -> Unit
    ) {
        if (isListening || isInitializing) return

        val existingModel = model
        if (existingModel != null) {
            beginSpotting(existingModel, onWakeWordDetected, onFailure)
            return
        }

        isInitializing = true
        onStatus("Cargando oído offline de Capri...")
        scope.launch(Dispatchers.IO) {
            try {
                val modelDir = ensureModelUnpacked()
                val loaded = Model(modelDir.absolutePath)
                model = loaded
                withContext(Dispatchers.Main) {
                    isInitializing = false
                    beginSpotting(loaded, onWakeWordDetected, onFailure)
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    isInitializing = false
                    onFailure("No se pudo cargar el oído offline: ${e.message}")
                }
            }
        }
    }

    private fun beginSpotting(
        voskModel: Model,
        onWakeWordDetected: () -> Unit,
        onFailure: (String) -> Unit
    ) {
        stopListening()
        triggeredThisSession = false

        try {
            val rec = Recognizer(voskModel, SAMPLE_RATE, WAKE_GRAMMAR_JSON)
            val service = SpeechService(rec, SAMPLE_RATE)
            recognizer = rec
            speechService = service
            isListening = true

            service.startListening(object : RecognitionListener {
                override fun onPartialResult(hypothesis: String?) {
                    checkHypothesis(hypothesis, "partial", onWakeWordDetected)
                }

                override fun onResult(hypothesis: String?) {
                    checkHypothesis(hypothesis, "text", onWakeWordDetected)
                }

                override fun onFinalResult(hypothesis: String?) {
                    checkHypothesis(hypothesis, "text", onWakeWordDetected)
                }

                override fun onError(exception: Exception?) {
                    isListening = false
                    onFailure(exception?.message ?: "Error en oído offline.")
                }

                override fun onTimeout() {
                    // Restart seamlessly if SpeechService ever times out
                    if (isListening) {
                        stopListening()
                        beginSpotting(voskModel, onWakeWordDetected, onFailure)
                    }
                }
            })
        } catch (e: Exception) {
            stopListening()
            onFailure("Error iniciando micrófono offline: ${e.message}")
        }
    }

    private fun checkHypothesis(
        rawJson: String?,
        field: String,
        onWakeWordDetected: () -> Unit
    ) {
        if (triggeredThisSession || rawJson.isNullOrBlank()) return
        val text = runCatching { JSONObject(rawJson).optString(field, "") }
            .getOrDefault("")
            .lowercase()
            .trim()
        if (text.isEmpty()) return

        val matched = WAKE_PHRASES.any { phrase -> text.contains(phrase) }
        if (matched) {
            triggeredThisSession = true
            stopListening()
            onWakeWordDetected()
        }
    }

    fun stopListening() {
        isListening = false
        val svc = speechService
        speechService = null
        if (svc != null) {
            runCatching {
                svc.stop()
                svc.shutdown()
            }
        }
        val rec = recognizer
        recognizer = null
        if (rec != null) {
            runCatching { rec.close() }
        }
    }

    fun release() {
        stopListening()
        val m = model
        model = null
        if (m != null) {
            runCatching { m.close() }
        }
    }

    private fun ensureModelUnpacked(): File {
        val targetDir = File(context.filesDir, "vosk-model-es")
        val marker = File(targetDir, ".ready_v1")
        if (marker.exists() && File(targetDir, "am/final.mdl").exists()) {
            return targetDir
        }

        if (targetDir.exists()) targetDir.deleteRecursively()
        targetDir.mkdirs()
        copyAssetFolder(MODEL_ASSET_ROOT, targetDir)
        marker.writeText("ok")
        return targetDir
    }

    private fun copyAssetFolder(assetPath: String, outDir: File) {
        val assetManager = context.assets
        val entries = assetManager.list(assetPath) ?: return
        if (entries.isEmpty()) {
            // It's a file
            assetManager.open(assetPath).use { input ->
                FileOutputStream(outDir).use { output ->
                    input.copyTo(output)
                }
            }
        } else {
            outDir.mkdirs()
            for (entry in entries) {
                val childAsset = "$assetPath/$entry"
                val childEntries = assetManager.list(childAsset)
                val childOut = File(outDir, entry)
                if (childEntries != null && childEntries.isNotEmpty()) {
                    copyAssetFolder(childAsset, childOut)
                } else {
                    assetManager.open(childAsset).use { input ->
                        FileOutputStream(childOut).use { output ->
                            input.copyTo(output)
                        }
                    }
                }
            }
        }
    }

    companion object {
        private const val SAMPLE_RATE = 16000.0f
        private const val MODEL_ASSET_ROOT = "model-es"

        private val WAKE_PHRASES = listOf(
            "oye capri",
            "hey capri",
            "hola capri",
            "ok capri",
            "oye capricornio"
        )

        private const val WAKE_GRAMMAR_JSON =
            """["oye capri", "hey capri", "hola capri", "ok capri", "oye capricornio", "[unk]"]"""
    }
}
