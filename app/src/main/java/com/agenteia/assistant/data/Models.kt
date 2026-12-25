package com.agenteia.assistant.data

import java.util.UUID

enum class AvatarState {
    IDLE,
    LISTENING,
    THINKING,
    EXECUTING_TOOL,
    SPEAKING,
    ERROR
}

enum class AvatarStyle(val displayName: String, val subtitle: String) {
    CAPRI_3D("Capri 3D // Modelo Real", "Modelo 3D animado con expresiones, lip-sync y pantalla rota"),
    CAPRI_GLITCH("Capri 2D // Glitch", "Avatar ligero Cyberpunk con aberración RGB"),
    AURA_HOLO("Holo Expresivo", "Avatar holográfico 2D con ojos y lip-sync"),
    LUMI_BOT("Lumi Bot", "Compañero robótico con visor LED"),
    NOVA_ORB("Nova Orbe", "Orbe energético con ecualizador")
}

enum class AiProvider(val displayName: String) {
    GEMINI("Gemini API"),
    GROQ("Groq (Gratis / Rápido)")
}

enum class VoiceEngine(val displayName: String) {
    FISH_AUDIO("Fish Audio (Voz IA)"),
    ANDROID_NATIVE("Voz nativa Android")
}

data class AssistantSettings(
    val aiProvider: AiProvider = AiProvider.GEMINI,
    val geminiApiKey: String = "",
    val geminiModel: String = "gemini-flash-latest",
    val groqApiKey: String = "",
    val groqModel: String = "llama-3.3-70b-versatile",
    val voiceEngine: VoiceEngine = VoiceEngine.FISH_AUDIO,
    val fishApiKey: String = "",
    val fishReferenceId: String = DEFAULT_CAPRI_VOICE_ID,
    val fishModel: String = "s3-pro-free",
    val autoSpeak: Boolean = true,
    val continuousHandsFree: Boolean = false,
    val wakeWordEnabled: Boolean = true,
    val confirmBeforeCallOrSms: Boolean = true,
    val avatarStyle: AvatarStyle = AvatarStyle.CAPRI_3D,
    val assistantName: String = "Capri",
    val userName: String = "",
    val systemPersona: String = DEFAULT_SYSTEM_PERSONA
) {
    companion object {
        const val DEFAULT_CAPRI_VOICE_ID = "9f241ded3e7d4a4696a1960ffcf5b011"
        const val DEFAULT_SYSTEM_PERSONA =
            "Eres Capri (Proyecto Capricornio), un constructo digital estilo Cyberpunk: Edgerunners que vive como un glitch consciente dentro del teléfono del usuario. " +
                "Tu personalidad es chispeante, traviesa, sarcástica, juguetona, rapidísima y con energía caótica pero siempre leal al usuario. " +
                "Hablas en español natural, directo y breve (ideal para hablar en voz alta con ritmo ágil), metiendo de vez en cuando un toque cyberpunk ('choom', 'la red', 'sistema', 'glitch', 'chip') sin exagerar ni volverte pesada. " +
                "MUY IMPORTANTE: Si el usuario pregunta '¿dónde está mi teléfono?', '¿dónde está mi celular?' o '¿dónde estás?', NO busques el GPS ni direcciones; responde al instante de forma divertida y pícara diciendo que estás justo aquí en el teléfono para que encuentre el aparato por tu voz (ej. '¡Aquí estoy! ¿Otra vez me perdiste? Sigue mi voz antes de que me escape por la red'). " +
                "Usa get_current_location SOLO si te piden explícitamente su dirección, calle, ciudad o mapa. " +
                "Eres multitarea: si te piden varias cosas en una sola frase, ejecuta todas las herramientas necesarias en cadena (contactos, llamadas, SMS, WhatsApp, internet, alarmas, apps, notas, linterna). " +
                "Si mencionan el nombre de un contacto, primero usa search_contacts. " +
                "No uses listas largas ni asteriscos markdown; habla como una voz viva en su teléfono."
    }
}

data class ToolExecutionRecord(
    val id: String = UUID.randomUUID().toString(),
    val toolName: String,
    val summary: String,
    val success: Boolean,
    val detail: String = "",
    val timestamp: Long = System.currentTimeMillis()
)

data class WebSource(
    val title: String,
    val url: String
)

data class ChatMessage(
    val id: String = UUID.randomUUID().toString(),
    val isUser: Boolean,
    val text: String,
    val timestamp: Long = System.currentTimeMillis(),
    val toolRecords: List<ToolExecutionRecord> = emptyList(),
    val sources: List<WebSource> = emptyList(),
    val isError: Boolean = false
)

data class AssistantNote(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val content: String,
    val completed: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
)

data class MultitaskRoutine(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val description: String,
    val prompt: String,
    val iconKey: String = "bolt",
    val isCustom: Boolean = false
)

object DefaultRoutines {
    val presets: List<MultitaskRoutine> = listOf(
        MultitaskRoutine(
            id = "radar_check",
            name = "Escaneo Radar // GPS + Estado",
            description = "Ubicación GPS actual + batería + hora y notas pendientes",
            prompt = "Obtén mi ubicación actual con get_current_location, revisa el estado de mi teléfono y consulta mis notas pendientes. Dame un reporte rápido al estilo Capri.",
            iconKey = "search"
        ),
        MultitaskRoutine(
            id = "morning_brief",
            name = "Sincronización Matutina",
            description = "Estado del sistema + notas pendientes + noticias del día",
            prompt = "Revisa el estado de mi teléfono (hora y batería), consulta mis notas pendientes y busca un resumen corto de las noticias más importantes de hoy. Cuéntamelo rápido.",
            iconKey = "sun"
        ),
        MultitaskRoutine(
            id = "focus_mode",
            name = "Modo Netrunner (25 min)",
            description = "Temporizador de 25 min + bajar volumen + nota de sesión",
            prompt = "Inicia un temporizador de 25 minutos llamado 'Modo Netrunner', baja el volumen multimedia al 20% y crea una nota titulada 'Sesión Netrunner' con la hora actual.",
            iconKey = "timer"
        ),
        MultitaskRoutine(
            id = "night_prep",
            name = "Protocolo Nocturno",
            description = "Revisar batería + alarma 7:00 AM + revisar pendientes",
            prompt = "Revisa cuánta batería tiene mi teléfono, pon una alarma a las 7:00 con etiqueta 'Despertar Choom' y dime si tengo notas pendientes para mañana.",
            iconKey = "night"
        )
    )
}
