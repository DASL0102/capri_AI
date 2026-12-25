package com.agenteia.assistant.overlay

import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import kotlinx.coroutines.delay
import java.text.Normalizer
import kotlin.random.Random

object CapriLocalBehaviors {

    fun randomWakeGreeting(userName: String): String {
        val name = userName.trim().ifEmpty { "choom" }
        val lines = listOf(
            "¡Ey, $name! Dime qué tramamos.",
            "Aquí Capri, $name. Suéltalo.",
            "¡Presente, $name! ¿Qué pasa?",
            "¿Me llamabas, $name? Dispara."
        )
        return lines[Random.nextInt(lines.size)]
    }

    fun isFindPhoneQuery(raw: String): Boolean {
        val norm = normalize(raw)
        if (norm.isEmpty()) return false
        // Do NOT intercept if user explicitly asks for street address / GPS / map / city
        val gpsKeywords = listOf("direccion", "calle", "ciudad", "mapa", "gps", "ubicacion", "coordenadas", "estoy")
        if (gpsKeywords.any { norm.contains(it) }) return false

        val patterns = listOf(
            "donde esta mi telefono",
            "donde esta mi celular",
            "donde esta mi movil",
            "donde esta el telefono",
            "donde esta el celular",
            "donde deje mi telefono",
            "donde deje el telefono",
            "donde deje mi celular",
            "encuentra mi telefono",
            "encuentra mi celular",
            "donde estas",
            "donde andas",
            "donde te metiste",
            "donde te escondiste"
        )
        return patterns.any { norm.contains(it) }
    }

    fun randomFindPhoneReply(userName: String): String {
        val name = userName.trim().ifEmpty { "choom" }
        val lines = listOf(
            "¡Aquí estoy, $name! ¿Otra vez me perdiste? Sigue mi voz antes de que me fugue por la red.",
            "¡Ey, $name! ¡Por aquí, por aquí! Sigo atrapada en tu teléfono gritándote, ven por mí.",
            "¡Acá estoy, $name! Qué desastre, ya casi me pongo a hackear tu alarma para que me encuentres.",
            "¡Presente, $name! Aquí tirada en tu teléfono esperando acción. Sigue el sonido de mi glitch."
        )
        return lines[Random.nextInt(lines.size)]
    }

    suspend fun blinkFlashlightBeacon(context: Context) {
        runCatching {
            val cm = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val camId = cm.cameraIdList.firstOrNull { id ->
                cm.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            } ?: return
            repeat(2) {
                cm.setTorchMode(camId, true)
                delay(180L)
                cm.setTorchMode(camId, false)
                delay(160L)
            }
        }
    }

    private fun normalize(raw: String): String =
        Normalizer.normalize(raw.lowercase(), Normalizer.Form.NFD)
            .replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
            .replace(Regex("[^a-z0-9 ]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
}
