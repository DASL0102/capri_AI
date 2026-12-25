package com.agenteia.assistant.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

class SettingsStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun loadSettings(): AssistantSettings {
        val providerName = prefs.getString(KEY_AI_PROVIDER, AiProvider.GEMINI.name)
        val voiceEngineName = prefs.getString(KEY_VOICE_ENGINE, VoiceEngine.FISH_AUDIO.name)
        val avatarStyleName = prefs.getString(KEY_AVATAR_STYLE, AvatarStyle.CAPRI_3D.name)

        // Migrate legacy "Aura" default smoothly to "Capri"
        val savedName = prefs.getString(KEY_ASSISTANT_NAME, "Capri") ?: "Capri"
        val migratedName = if (savedName == "Aura") "Capri" else savedName

        val savedPersona = prefs.getString(KEY_SYSTEM_PERSONA, AssistantSettings.DEFAULT_SYSTEM_PERSONA)
            ?: AssistantSettings.DEFAULT_SYSTEM_PERSONA
        val migratedPersona = if (savedPersona.startsWith("Eres Aura,") ||
            savedPersona.contains("usa la herramienta get_current_location para leer la ubicación real")
        ) {
            AssistantSettings.DEFAULT_SYSTEM_PERSONA
        } else {
            savedPersona
        }

        val savedAvatar = runCatching { AvatarStyle.valueOf(avatarStyleName ?: "") }
            .getOrDefault(AvatarStyle.CAPRI_3D)
        val migratedAvatar = if (!prefs.getBoolean(KEY_CAPRI_3D_MIGRATED, false)) {
            prefs.edit()
                .putBoolean(KEY_CAPRI_3D_MIGRATED, true)
                .putBoolean(KEY_CAPRI_MIGRATED, true)
                .putString(KEY_ASSISTANT_NAME, "Capri")
                .putString(KEY_AVATAR_STYLE, AvatarStyle.CAPRI_3D.name)
                .putString(KEY_SYSTEM_PERSONA, AssistantSettings.DEFAULT_SYSTEM_PERSONA)
                .apply()
            AvatarStyle.CAPRI_3D
        } else {
            savedAvatar
        }

        return AssistantSettings(
            aiProvider = runCatching { AiProvider.valueOf(providerName ?: "") }
                .getOrDefault(AiProvider.GEMINI),
            geminiApiKey = prefs.getString(KEY_GEMINI_API_KEY, "") ?: "",
            geminiModel = prefs.getString(KEY_GEMINI_MODEL, "gemini-flash-latest") ?: "gemini-flash-latest",
            groqApiKey = prefs.getString(KEY_GROQ_API_KEY, "") ?: "",
            groqModel = prefs.getString(KEY_GROQ_MODEL, "llama-3.3-70b-versatile") ?: "llama-3.3-70b-versatile",
            voiceEngine = runCatching { VoiceEngine.valueOf(voiceEngineName ?: "") }
                .getOrDefault(VoiceEngine.FISH_AUDIO),
            fishApiKey = prefs.getString(KEY_FISH_API_KEY, "") ?: "",
            fishReferenceId = (prefs.getString(KEY_FISH_REFERENCE_ID, "") ?: "")
                .ifBlank { AssistantSettings.DEFAULT_CAPRI_VOICE_ID },
            fishModel = prefs.getString(KEY_FISH_MODEL, "s3-pro-free") ?: "s3-pro-free",
            autoSpeak = prefs.getBoolean(KEY_AUTO_SPEAK, true),
            continuousHandsFree = prefs.getBoolean(KEY_HANDS_FREE, false),
            wakeWordEnabled = prefs.getBoolean(KEY_WAKE_WORD_ENABLED, true),
            confirmBeforeCallOrSms = prefs.getBoolean(KEY_CONFIRM_CALL_SMS, true),
            avatarStyle = migratedAvatar,
            assistantName = migratedName,
            userName = prefs.getString(KEY_USER_NAME, "") ?: "",
            systemPersona = migratedPersona
        )
    }

    fun saveSettings(settings: AssistantSettings) {
        prefs.edit()
            .putBoolean(KEY_CAPRI_MIGRATED, true)
            .putString(KEY_AI_PROVIDER, settings.aiProvider.name)
            .putString(KEY_GEMINI_API_KEY, settings.geminiApiKey.trim())
            .putString(KEY_GEMINI_MODEL, settings.geminiModel.trim().ifEmpty { "gemini-flash-latest" })
            .putString(KEY_GROQ_API_KEY, settings.groqApiKey.trim())
            .putString(KEY_GROQ_MODEL, settings.groqModel.trim().ifEmpty { "llama-3.3-70b-versatile" })
            .putString(KEY_VOICE_ENGINE, settings.voiceEngine.name)
            .putString(KEY_FISH_API_KEY, settings.fishApiKey.trim())
            .putString(KEY_FISH_REFERENCE_ID, settings.fishReferenceId.trim())
            .putString(KEY_FISH_MODEL, settings.fishModel.trim().ifEmpty { "s3-pro-free" })
            .putBoolean(KEY_AUTO_SPEAK, settings.autoSpeak)
            .putBoolean(KEY_HANDS_FREE, settings.continuousHandsFree)
            .putBoolean(KEY_WAKE_WORD_ENABLED, settings.wakeWordEnabled)
            .putBoolean(KEY_CONFIRM_CALL_SMS, settings.confirmBeforeCallOrSms)
            .putString(KEY_AVATAR_STYLE, settings.avatarStyle.name)
            .putString(KEY_ASSISTANT_NAME, settings.assistantName.trim().ifEmpty { "Capri" })
            .putString(KEY_USER_NAME, settings.userName.trim())
            .putString(KEY_SYSTEM_PERSONA, settings.systemPersona.trim())
            .apply()
    }

    fun loadNotes(): List<AssistantNote> {
        val raw = prefs.getString(KEY_NOTES, "[]") ?: "[]"
        return runCatching {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val obj = array.getJSONObject(i)
                    add(
                        AssistantNote(
                            id = obj.optString("id"),
                            title = obj.optString("title"),
                            content = obj.optString("content"),
                            completed = obj.optBoolean("completed", false),
                            createdAt = obj.optLong("createdAt", System.currentTimeMillis())
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun saveNotes(notes: List<AssistantNote>) {
        val array = JSONArray()
        notes.forEach { note ->
            array.put(
                JSONObject()
                    .put("id", note.id)
                    .put("title", note.title)
                    .put("content", note.content)
                    .put("completed", note.completed)
                    .put("createdAt", note.createdAt)
            )
        }
        prefs.edit().putString(KEY_NOTES, array.toString()).apply()
    }

    fun loadCustomRoutines(): List<MultitaskRoutine> {
        val raw = prefs.getString(KEY_CUSTOM_ROUTINES, "[]") ?: "[]"
        return runCatching {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val obj = array.getJSONObject(i)
                    add(
                        MultitaskRoutine(
                            id = obj.optString("id"),
                            name = obj.optString("name"),
                            description = obj.optString("description"),
                            prompt = obj.optString("prompt"),
                            iconKey = obj.optString("iconKey", "bolt"),
                            isCustom = true
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun saveCustomRoutines(routines: List<MultitaskRoutine>) {
        val array = JSONArray()
        routines.filter { it.isCustom }.forEach { r ->
            array.put(
                JSONObject()
                    .put("id", r.id)
                    .put("name", r.name)
                    .put("description", r.description)
                    .put("prompt", r.prompt)
                    .put("iconKey", r.iconKey)
            )
        }
        prefs.edit().putString(KEY_CUSTOM_ROUTINES, array.toString()).apply()
    }

    companion object {
        private const val PREFS_NAME = "aura_assistant_prefs"
        private const val KEY_CAPRI_MIGRATED = "capri_v2_migrated"
        private const val KEY_CAPRI_3D_MIGRATED = "capri_v3_3d_migrated"
        private const val KEY_AI_PROVIDER = "ai_provider"
        private const val KEY_GEMINI_API_KEY = "gemini_api_key"
        private const val KEY_GEMINI_MODEL = "gemini_model"
        private const val KEY_GROQ_API_KEY = "groq_api_key"
        private const val KEY_GROQ_MODEL = "groq_model"
        private const val KEY_VOICE_ENGINE = "voice_engine"
        private const val KEY_FISH_API_KEY = "fish_api_key"
        private const val KEY_FISH_REFERENCE_ID = "fish_reference_id"
        private const val KEY_FISH_MODEL = "fish_model"
        private const val KEY_AUTO_SPEAK = "auto_speak"
        private const val KEY_HANDS_FREE = "continuous_hands_free"
        private const val KEY_WAKE_WORD_ENABLED = "wake_word_enabled"
        private const val KEY_CONFIRM_CALL_SMS = "confirm_before_call_sms"
        private const val KEY_AVATAR_STYLE = "avatar_style"
        private const val KEY_ASSISTANT_NAME = "assistant_name"
        private const val KEY_USER_NAME = "user_name"
        private const val KEY_SYSTEM_PERSONA = "system_persona"
        private const val KEY_NOTES = "notes_json"
        private const val KEY_CUSTOM_ROUTINES = "custom_routines_json"
    }
}
