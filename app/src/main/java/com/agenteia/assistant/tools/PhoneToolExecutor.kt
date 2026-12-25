package com.agenteia.assistant.tools

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationManager
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.provider.ContactsContract
import android.provider.MediaStore
import android.provider.Settings
import android.telephony.SmsManager
import android.view.KeyEvent
import androidx.core.content.ContextCompat
import com.agenteia.assistant.ai.GeminiClient
import com.agenteia.assistant.data.AiProvider
import com.agenteia.assistant.data.AssistantNote
import com.agenteia.assistant.data.AssistantSettings
import com.agenteia.assistant.data.SettingsStore
import com.agenteia.assistant.data.WebSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.Normalizer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class ToolExecutionOutcome(
    val toolName: String,
    val summary: String,
    val success: Boolean,
    val resultJson: JSONObject,
    val sources: List<WebSource> = emptyList(),
    val notesChanged: Boolean = false
)

class PhoneToolExecutor(
    private val context: Context,
    private val settingsStore: SettingsStore,
    private val geminiClient: GeminiClient
) {

    fun friendlyLabelForTool(name: String, args: JSONObject): String = when (name) {
        "search_contacts" -> "Buscando contacto '${args.optString("query")}'..."
        "make_phone_call" -> "Preparando llamada a ${args.optString("contact_or_number")}..."
        "send_sms" -> "Preparando SMS para ${args.optString("contact_or_number")}..."
        "send_whatsapp" -> "Abriendo WhatsApp para ${args.optString("contact_or_number")}..."
        "search_web" -> "Escaneando la red: ${args.optString("query")}..."
        "open_url" -> "Abriendo enlace web..."
        "set_alarm" -> "Configurando alarma..."
        "set_timer" -> "Iniciando temporizador..."
        "open_app" -> "Abriendo app '${args.optString("app_name")}'..."
        "list_installed_apps" -> "Leyendo apps instaladas..."
        "set_screen_brightness" -> "Ajustando brillo de pantalla..."
        "toggle_bluetooth" -> if (args.optBoolean("enabled", true)) "Activando Bluetooth..." else "Desactivando Bluetooth..."
        "open_wifi_panel" -> "Abriendo panel de Wi-Fi / Red..."
        "set_ringer_mode" -> "Cambiando modo de sonido..."
        "control_media_playback" -> "Controlando reproducción de música..."
        "play_music_search" -> "Buscando música '${args.optString("query")}'..."
        "open_camera" -> "Abriendo cámara..."
        "open_navigation" -> "Iniciando ruta hacia '${args.optString("destination")}'..."
        "open_system_settings" -> "Abriendo ajustes del sistema..."
        "create_note" -> "Guardando nota '${args.optString("title")}'..."
        "list_notes" -> "Consultando tus notas..."
        "toggle_note_done" -> "Actualizando estado de nota..."
        "create_calendar_event" -> "Preparando evento en calendario..."
        "toggle_flashlight" -> if (args.optBoolean("enabled", true)) "Encendiendo linterna..." else "Apagando linterna..."
        "get_device_status" -> "Escaneando sistema del teléfono..."
        "get_current_location" -> "Rastreando señal GPS..."
        "adjust_volume" -> "Ajustando volumen..."
        else -> "Ejecutando $name..."
    }

    suspend fun execute(
        toolName: String,
        args: JSONObject,
        settings: AssistantSettings
    ): ToolExecutionOutcome {
        return try {
            when (toolName) {
                "search_contacts" -> searchContacts(args.optString("query", ""))
                "make_phone_call" -> makePhoneCall(
                    contactOrNumber = args.optString("contact_or_number", ""),
                    settings = settings
                )
                "send_sms" -> sendSms(
                    contactOrNumber = args.optString("contact_or_number", ""),
                    message = args.optString("message", ""),
                    settings = settings
                )
                "send_whatsapp" -> sendWhatsApp(
                    contactOrNumber = args.optString("contact_or_number", ""),
                    message = args.optString("message", "")
                )
                "search_web" -> searchWeb(
                    query = args.optString("query", ""),
                    settings = settings
                )
                "open_url" -> openUrl(args.optString("url", ""))
                "set_alarm" -> setAlarm(
                    hour = args.optInt("hour", 8),
                    minute = args.optInt("minute", 0),
                    label = args.optString("label", "Alarma de Capri")
                )
                "set_timer" -> setTimer(
                    seconds = args.optInt("seconds", 60),
                    label = args.optString("label", "Temporizador")
                )
                "open_app" -> openApp(args.optString("app_name", ""))
                "list_installed_apps" -> listInstalledApps(args.optString("filter", ""))
                "set_screen_brightness" -> setScreenBrightness(
                    percent = if (args.has("percent") && !args.isNull("percent")) args.optInt("percent") else null,
                    direction = args.optString("direction", ""),
                    autoMode = args.optBoolean("auto", false)
                )
                "toggle_bluetooth" -> toggleBluetooth(args.optBoolean("enabled", true))
                "open_wifi_panel" -> openWifiPanel()
                "set_ringer_mode" -> setRingerMode(args.optString("mode", "normal"))
                "control_media_playback" -> controlMediaPlayback(args.optString("action", "play_pause"))
                "play_music_search" -> playMusicSearch(args.optString("query", ""))
                "open_camera" -> openCamera(args.optString("mode", "photo"))
                "open_navigation" -> openNavigation(args.optString("destination", ""))
                "open_system_settings" -> openSystemSettings(args.optString("section", "general"))
                "create_note" -> createNote(
                    title = args.optString("title", "Nota"),
                    content = args.optString("content", "")
                )
                "list_notes" -> listNotes()
                "toggle_note_done" -> toggleNoteDone(args.optString("title_or_id", ""))
                "create_calendar_event" -> createCalendarEvent(
                    title = args.optString("title", "Evento"),
                    description = args.optString("description", ""),
                    minutesFromNow = args.optInt("minutes_from_now", 60),
                    durationMinutes = args.optInt("duration_minutes", 60)
                )
                "toggle_flashlight" -> toggleFlashlight(args.optBoolean("enabled", true))
                "get_device_status" -> getDeviceStatus()
                "get_current_location" -> getCurrentLocation()
                "adjust_volume" -> adjustVolume(
                    percent = if (args.has("percent") && !args.isNull("percent")) args.optInt("percent") else null,
                    direction = args.optString("direction", "")
                )
                else -> ToolExecutionOutcome(
                    toolName = toolName,
                    summary = "Herramienta desconocida: $toolName",
                    success = false,
                    resultJson = JSONObject().put("ok", false).put("error", "Herramienta no soportada: $toolName")
                )
            }
        } catch (e: Exception) {
            ToolExecutionOutcome(
                toolName = toolName,
                summary = "Error en $toolName: ${e.message}",
                success = false,
                resultJson = JSONObject()
                    .put("ok", false)
                    .put("error", e.message ?: "Error desconocido ejecutando $toolName")
            )
        }
    }

    private suspend fun setScreenBrightness(
        percent: Int?,
        direction: String,
        autoMode: Boolean
    ): ToolExecutionOutcome = withContext(Dispatchers.Main) {
        if (!Settings.System.canWrite(context)) {
            val intent = Intent(
                Settings.ACTION_MANAGE_WRITE_SETTINGS,
                Uri.parse("package:${context.packageName}")
            ).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
            runCatching { context.startActivity(intent) }
            return@withContext ToolExecutionOutcome(
                toolName = "set_screen_brightness",
                summary = "Permiso de brillo solicitado",
                success = false,
                resultJson = JSONObject()
                    .put("ok", false)
                    .put("error", "Abrí el permiso 'Modificar ajustes del sistema'. Actívalo para que Capri controle el brillo.")
            )
        }

        val cr = context.contentResolver
        if (autoMode) {
            Settings.System.putInt(
                cr,
                Settings.System.SCREEN_BRIGHTNESS_MODE,
                Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC
            )
            return@withContext ToolExecutionOutcome(
                toolName = "set_screen_brightness",
                summary = "Brillo automático activado",
                success = true,
                resultJson = JSONObject().put("ok", true).put("mode", "automatic")
            )
        }

        Settings.System.putInt(
            cr,
            Settings.System.SCREEN_BRIGHTNESS_MODE,
            Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL
        )

        val currentRaw = runCatching {
            Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS)
        }.getOrDefault(128).coerceIn(0, 255)
        val currentPct = ((currentRaw / 255f) * 100f).toInt()

        val targetPct = when {
            percent != null -> percent.coerceIn(5, 100)
            direction.equals("up", true) -> (currentPct + 25).coerceAtMost(100)
            direction.equals("down", true) -> (currentPct - 25).coerceAtLeast(8)
            direction.equals("max", true) -> 100
            direction.equals("min", true) -> 8
            else -> currentPct
        }

        val targetRaw = ((targetPct / 100f) * 255f).toInt().coerceIn(10, 255)
        Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS, targetRaw)

        ToolExecutionOutcome(
            toolName = "set_screen_brightness",
            summary = "Brillo ajustado al $targetPct%",
            success = true,
            resultJson = JSONObject()
                .put("ok", true)
                .put("brightness_percent", targetPct)
        )
    }

    @SuppressLint("MissingPermission")
    private suspend fun toggleBluetooth(enabled: Boolean): ToolExecutionOutcome = withContext(Dispatchers.Main) {
        val btManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val adapter: BluetoothAdapter? = btManager?.adapter
        if (adapter == null) {
            return@withContext ToolExecutionOutcome(
                toolName = "toggle_bluetooth",
                summary = "Este dispositivo no tiene Bluetooth",
                success = false,
                resultJson = JSONObject().put("ok", false).put("error", "Hardware Bluetooth no disponible.")
            )
        }

        val hasBtPerm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            hasPermission(Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            true
        }

        if (hasBtPerm && adapter.isEnabled == enabled) {
            val stateText = if (enabled) "Bluetooth ya estaba encendido" else "Bluetooth ya estaba apagado"
            return@withContext ToolExecutionOutcome(
                toolName = "toggle_bluetooth",
                summary = stateText,
                success = true,
                resultJson = JSONObject().put("ok", true).put("enabled", enabled).put("already_in_state", true)
            )
        }

        // On Android 12 and below, try direct toggle if permitted
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU && hasBtPerm) {
            @Suppress("DEPRECATION")
            val ok = if (enabled) adapter.enable() else adapter.disable()
            if (ok) {
                return@withContext ToolExecutionOutcome(
                    toolName = "toggle_bluetooth",
                    summary = if (enabled) "Bluetooth activado" else "Bluetooth desactivado",
                    success = true,
                    resultJson = JSONObject().put("ok", true).put("enabled", enabled).put("mode", "direct")
                )
            }
        }

        // On Android 13+, Android restricts silent Bluetooth toggle for third-party apps:
        // Use official 1-tap enable dialog for ON, or open Bluetooth settings directly for OFF.
        val intent = if (enabled && hasBtPerm) {
            Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
        } else {
            Intent(Settings.ACTION_BLUETOOTH_SETTINGS).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
        }
        context.startActivity(intent)

        val summary = if (enabled) "Solicitud de Bluetooth abierta" else "Ajustes de Bluetooth abiertos"
        ToolExecutionOutcome(
            toolName = "toggle_bluetooth",
            summary = summary,
            success = true,
            resultJson = JSONObject()
                .put("ok", true)
                .put("requested_enabled", enabled)
                .put("mode", "system_prompt")
                .put("note", if (enabled) "Se mostró el aviso rápido para activar Bluetooth." else "Se abrieron los ajustes de Bluetooth para apagarlo en un toque.")
        )
    }

    private suspend fun openWifiPanel(): ToolExecutionOutcome = withContext(Dispatchers.Main) {
        val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
        } else {
            Intent(Settings.ACTION_WIFI_SETTINGS).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
        }
        context.startActivity(intent)
        ToolExecutionOutcome(
            toolName = "open_wifi_panel",
            summary = "Panel de Wi-Fi y Red abierto",
            success = true,
            resultJson = JSONObject().put("ok", true)
        )
    }

    private suspend fun setRingerMode(mode: String): ToolExecutionOutcome = withContext(Dispatchers.Main) {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        val normalized = mode.trim().lowercase(Locale.getDefault())
        when (normalized) {
            "silent", "silencio", "mute" -> {
                if (nm.isNotificationPolicyAccessGranted) {
                    am.ringerMode = AudioManager.RINGER_MODE_SILENT
                    ToolExecutionOutcome(
                        toolName = "set_ringer_mode",
                        summary = "Teléfono en modo silencio",
                        success = true,
                        resultJson = JSONObject().put("ok", true).put("mode", "silent")
                    )
                } else {
                    am.ringerMode = AudioManager.RINGER_MODE_VIBRATE
                    ToolExecutionOutcome(
                        toolName = "set_ringer_mode",
                        summary = "Modo vibración activado (silencio total requiere permiso No Molestar)",
                        success = true,
                        resultJson = JSONObject().put("ok", true).put("mode", "vibrate")
                    )
                }
            }
            "vibrate", "vibrar", "vibracion" -> {
                am.ringerMode = AudioManager.RINGER_MODE_VIBRATE
                ToolExecutionOutcome(
                    toolName = "set_ringer_mode",
                    summary = "Teléfono en modo vibración",
                    success = true,
                    resultJson = JSONObject().put("ok", true).put("mode", "vibrate")
                )
            }
            else -> {
                am.ringerMode = AudioManager.RINGER_MODE_NORMAL
                ToolExecutionOutcome(
                    toolName = "set_ringer_mode",
                    summary = "Sonido normal activado",
                    success = true,
                    resultJson = JSONObject().put("ok", true).put("mode", "normal")
                )
            }
        }
    }

    private suspend fun controlMediaPlayback(action: String): ToolExecutionOutcome = withContext(Dispatchers.Main) {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val keyCode = when (action.trim().lowercase(Locale.getDefault())) {
            "play", "reproducir" -> KeyEvent.KEYCODE_MEDIA_PLAY
            "pause", "pausar", "stop", "detener" -> KeyEvent.KEYCODE_MEDIA_PAUSE
            "next", "siguiente" -> KeyEvent.KEYCODE_MEDIA_NEXT
            "previous", "prev", "anterior" -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
            else -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
        }

        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))

        val label = when (keyCode) {
            KeyEvent.KEYCODE_MEDIA_PLAY -> "Reproducción reanudada"
            KeyEvent.KEYCODE_MEDIA_PAUSE -> "Música pausada"
            KeyEvent.KEYCODE_MEDIA_NEXT -> "Siguiente pista"
            KeyEvent.KEYCODE_MEDIA_PREVIOUS -> "Pista anterior"
            else -> "Play / Pausa enviado"
        }

        ToolExecutionOutcome(
            toolName = "control_media_playback",
            summary = label,
            success = true,
            resultJson = JSONObject().put("ok", true).put("action", action)
        )
    }

    private suspend fun playMusicSearch(query: String): ToolExecutionOutcome = withContext(Dispatchers.Main) {
        val clean = query.trim()
        val intent = Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH).apply {
            putExtra(MediaStore.EXTRA_MEDIA_FOCUS, "vnd.android.cursor.item/*")
            putExtra(android.app.SearchManager.QUERY, clean)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val launched = runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)

        if (!launched) {
            val encoded = URLEncoder.encode(clean, "UTF-8")
            val yt = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/results?search_query=$encoded")).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(yt)
        }

        ToolExecutionOutcome(
            toolName = "play_music_search",
            summary = "Buscando música: $clean",
            success = true,
            resultJson = JSONObject().put("ok", true).put("query", clean)
        )
    }

    private suspend fun openCamera(mode: String): ToolExecutionOutcome = withContext(Dispatchers.Main) {
        val action = if (mode.equals("video", true)) {
            MediaStore.INTENT_ACTION_VIDEO_CAMERA
        } else {
            MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA
        }
        val intent = Intent(action).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
        context.startActivity(intent)
        ToolExecutionOutcome(
            toolName = "open_camera",
            summary = if (mode.equals("video", true)) "Cámara de video abierta" else "Cámara abierta",
            success = true,
            resultJson = JSONObject().put("ok", true).put("mode", mode)
        )
    }

    private suspend fun openNavigation(destination: String): ToolExecutionOutcome = withContext(Dispatchers.Main) {
        val encoded = URLEncoder.encode(destination.trim(), "UTF-8")
        val uri = Uri.parse("google.navigation:q=$encoded")
        val mapsIntent = Intent(Intent.ACTION_VIEW, uri).apply {
            setPackage("com.google.android.apps.maps")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val ok = runCatching {
            context.startActivity(mapsIntent)
            true
        }.getOrDefault(false)

        if (!ok) {
            val webFallback = Intent(
                Intent.ACTION_VIEW,
                Uri.parse("https://www.google.com/maps/dir/?api=1&destination=$encoded")
            ).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
            context.startActivity(webFallback)
        }

        ToolExecutionOutcome(
            toolName = "open_navigation",
            summary = "Navegación iniciada a $destination",
            success = true,
            resultJson = JSONObject().put("ok", true).put("destination", destination)
        )
    }

    private suspend fun openSystemSettings(section: String): ToolExecutionOutcome = withContext(Dispatchers.Main) {
        val action = when (section.trim().lowercase(Locale.getDefault())) {
            "wifi", "wi-fi", "internet" -> Settings.ACTION_WIFI_SETTINGS
            "bluetooth" -> Settings.ACTION_BLUETOOTH_SETTINGS
            "display", "pantalla", "brillo" -> Settings.ACTION_DISPLAY_SETTINGS
            "sound", "sonido", "volumen" -> Settings.ACTION_SOUND_SETTINGS
            "battery", "bateria" -> Intent.ACTION_POWER_USAGE_SUMMARY
            "apps", "aplicaciones" -> Settings.ACTION_APPLICATION_SETTINGS
            "location", "ubicacion", "gps" -> Settings.ACTION_LOCATION_SOURCE_SETTINGS
            "airplane", "avion" -> Settings.ACTION_AIRPLANE_MODE_SETTINGS
            "hotspot", "datos" -> Settings.ACTION_WIRELESS_SETTINGS
            else -> Settings.ACTION_SETTINGS
        }
        val intent = Intent(action).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
        context.startActivity(intent)
        ToolExecutionOutcome(
            toolName = "open_system_settings",
            summary = "Ajustes abiertos ($section)",
            success = true,
            resultJson = JSONObject().put("ok", true).put("section", section)
        )
    }

    private suspend fun listInstalledApps(filter: String): ToolExecutionOutcome = withContext(Dispatchers.IO) {
        val pm = context.packageManager
        val mainIntent = Intent(Intent.ACTION_MAIN, null).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = pm.queryIntentActivities(mainIntent, 0)
        val needle = normalizeText(filter)

        val names = apps.map { it.loadLabel(pm).toString().trim() }
            .distinct()
            .filter { needle.isEmpty() || normalizeText(it).contains(needle) }
            .sorted()

        val arr = JSONArray()
        names.take(40).forEach { arr.put(it) }

        ToolExecutionOutcome(
            toolName = "list_installed_apps",
            summary = "${names.size} app(s) encontradas",
            success = true,
            resultJson = JSONObject()
                .put("ok", true)
                .put("total", names.size)
                .put("apps", arr)
        )
    }

    private suspend fun searchContacts(query: String): ToolExecutionOutcome = withContext(Dispatchers.IO) {
        if (!hasPermission(Manifest.permission.READ_CONTACTS)) {
            return@withContext ToolExecutionOutcome(
                toolName = "search_contacts",
                summary = "Falta permiso de Contactos",
                success = false,
                resultJson = JSONObject()
                    .put("ok", false)
                    .put("error", "No tengo permiso READ_CONTACTS. Pídele al usuario que active el permiso de Contactos en Ajustes.")
            )
        }

        val matches = findContacts(query)
        val arr = JSONArray()
        matches.take(8).forEach { (name, number) ->
            arr.put(JSONObject().put("name", name).put("phone", number))
        }

        ToolExecutionOutcome(
            toolName = "search_contacts",
            summary = if (matches.isEmpty()) "Sin contactos para '$query'" else "${matches.size} contacto(s) encontrado(s)",
            success = true,
            resultJson = JSONObject()
                .put("ok", true)
                .put("query", query)
                .put("contacts", arr)
        )
    }

    private suspend fun makePhoneCall(
        contactOrNumber: String,
        settings: AssistantSettings
    ): ToolExecutionOutcome = withContext(Dispatchers.Main) {
        val resolved = resolveNumber(contactOrNumber)
            ?: return@withContext ToolExecutionOutcome(
                toolName = "make_phone_call",
                summary = "No se encontró el número de '$contactOrNumber'",
                success = false,
                resultJson = JSONObject()
                    .put("ok", false)
                    .put("error", "No se encontró ningún contacto o número válido para '$contactOrNumber'.")
            )

        val (displayName, phoneNumber) = resolved
        val cleanPhone = phoneNumber.replace(Regex("[^+0-9*#]"), "")
        val canCallDirectly = !settings.confirmBeforeCallOrSms && hasPermission(Manifest.permission.CALL_PHONE)

        val intent = Intent(
            if (canCallDirectly) Intent.ACTION_CALL else Intent.ACTION_DIAL,
            Uri.parse("tel:${Uri.encode(cleanPhone)}")
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

        context.startActivity(intent)

        val modeText = if (canCallDirectly) "Llamando a" else "Marcador abierto para"
        ToolExecutionOutcome(
            toolName = "make_phone_call",
            summary = "$modeText $displayName ($cleanPhone)",
            success = true,
            resultJson = JSONObject()
                .put("ok", true)
                .put("mode", if (canCallDirectly) "direct_call" else "dialer_confirmation")
                .put("recipient", displayName)
                .put("phone", cleanPhone)
        )
    }

    private suspend fun sendSms(
        contactOrNumber: String,
        message: String,
        settings: AssistantSettings
    ): ToolExecutionOutcome = withContext(Dispatchers.Main) {
        val resolved = resolveNumber(contactOrNumber)
            ?: return@withContext ToolExecutionOutcome(
                toolName = "send_sms",
                summary = "No se encontró el número de '$contactOrNumber'",
                success = false,
                resultJson = JSONObject()
                    .put("ok", false)
                    .put("error", "No se encontró contacto o número para '$contactOrNumber'.")
            )

        val (displayName, phoneNumber) = resolved
        val cleanPhone = phoneNumber.replace(Regex("[^+0-9]"), "")
        val canSendDirectly = !settings.confirmBeforeCallOrSms && hasPermission(Manifest.permission.SEND_SMS)

        if (canSendDirectly) {
            val smsManager = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                context.getSystemService(SmsManager::class.java)
            } else {
                @Suppress("DEPRECATION")
                SmsManager.getDefault()
            }
            val parts = smsManager.divideMessage(message)
            if (parts.size > 1) {
                smsManager.sendMultipartTextMessage(cleanPhone, null, parts, null, null)
            } else {
                smsManager.sendTextMessage(cleanPhone, null, message, null, null)
            }
            ToolExecutionOutcome(
                toolName = "send_sms",
                summary = "SMS enviado a $displayName",
                success = true,
                resultJson = JSONObject()
                    .put("ok", true)
                    .put("mode", "sent_directly")
                    .put("recipient", displayName)
                    .put("phone", cleanPhone)
                    .put("message", message)
            )
        } else {
            val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:${Uri.encode(cleanPhone)}")).apply {
                putExtra("sms_body", message)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            ToolExecutionOutcome(
                toolName = "send_sms",
                summary = "SMS preparado para $displayName",
                success = true,
                resultJson = JSONObject()
                    .put("ok", true)
                    .put("mode", "composer_opened")
                    .put("recipient", displayName)
                    .put("phone", cleanPhone)
                    .put("message", message)
            )
        }
    }

    private suspend fun sendWhatsApp(
        contactOrNumber: String,
        message: String
    ): ToolExecutionOutcome = withContext(Dispatchers.Main) {
        val resolved = resolveNumber(contactOrNumber)
            ?: return@withContext ToolExecutionOutcome(
                toolName = "send_whatsapp",
                summary = "No se encontró el número de '$contactOrNumber'",
                success = false,
                resultJson = JSONObject()
                    .put("ok", false)
                    .put("error", "No se encontró contacto o número para '$contactOrNumber'.")
            )

        val (displayName, phoneNumber) = resolved
        val digitsOnly = phoneNumber.replace(Regex("[^0-9]"), "")
        val encodedMsg = URLEncoder.encode(message, "UTF-8")
        val uri = Uri.parse("https://wa.me/$digitsOnly?text=$encodedMsg")

        val intent = Intent(Intent.ACTION_VIEW, uri).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)

        ToolExecutionOutcome(
            toolName = "send_whatsapp",
            summary = "WhatsApp abierto para $displayName",
            success = true,
            resultJson = JSONObject()
                .put("ok", true)
                .put("recipient", displayName)
                .put("phone", digitsOnly)
                .put("message", message)
        )
    }

    private suspend fun searchWeb(
        query: String,
        settings: AssistantSettings
    ): ToolExecutionOutcome {
        if (settings.aiProvider == AiProvider.GEMINI && settings.geminiApiKey.isNotBlank()) {
            val result = geminiClient.searchWebGrounded(
                apiKey = settings.geminiApiKey,
                model = settings.geminiModel,
                query = query
            )
            val sourcesArray = JSONArray()
            result.sources.take(5).forEach { src ->
                sourcesArray.put(JSONObject().put("title", src.title).put("url", src.url))
            }
            return ToolExecutionOutcome(
                toolName = "search_web",
                summary = "Red escaneada: $query (${result.sources.size} fuentes)",
                success = true,
                resultJson = JSONObject()
                    .put("ok", true)
                    .put("query", query)
                    .put("answer", result.answer)
                    .put("sources", sourcesArray),
                sources = result.sources
            )
        }

        return withContext(Dispatchers.IO) {
            val encoded = URLEncoder.encode(query, "UTF-8")
            val ddgUrl = "https://api.duckduckgo.com/?q=$encoded&format=json&no_html=1&skip_disambig=1"
            val summary = runCatching {
                val conn = (URL(ddgUrl).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 10_000
                    readTimeout = 10_000
                    setRequestProperty("User-Agent", "CapriAssistant/1.0")
                }
                val text = BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { it.readText() }
                conn.disconnect()
                val json = JSONObject(text)
                val abs = json.optString("AbstractText", "")
                val ans = json.optString("Answer", "")
                val related = json.optJSONArray("RelatedTopics")
                val snippets = mutableListOf<String>()
                if (ans.isNotBlank()) snippets.add(ans)
                if (abs.isNotBlank()) snippets.add(abs)
                if (related != null) {
                    for (i in 0 until minOf(3, related.length())) {
                        val t = related.optJSONObject(i)?.optString("Text", "").orEmpty()
                        if (t.isNotBlank()) snippets.add(t)
                    }
                }
                snippets.joinToString("\n")
            }.getOrDefault("")

            val googleSearchLink = "https://www.google.com/search?q=$encoded"
            val sources = listOf(WebSource(title = "Google: $query", url = googleSearchLink))
            ToolExecutionOutcome(
                toolName = "search_web",
                summary = "Búsqueda web: $query",
                success = true,
                resultJson = JSONObject()
                    .put("ok", true)
                    .put("query", query)
                    .put(
                        "answer",
                        summary.ifBlank {
                            "No hubo resumen instantáneo directo; puedes abrir el enlace de Google o responder con tu conocimiento aclarando la fecha."
                        }
                    )
                    .put("search_url", googleSearchLink),
                sources = sources
            )
        }
    }

    private suspend fun openUrl(url: String): ToolExecutionOutcome = withContext(Dispatchers.Main) {
        val normalized = if (url.startsWith("http://") || url.startsWith("https://")) url else "https://$url"
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(normalized)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        ToolExecutionOutcome(
            toolName = "open_url",
            summary = "Abierto: $normalized",
            success = true,
            resultJson = JSONObject().put("ok", true).put("url", normalized)
        )
    }

    private suspend fun setAlarm(hour: Int, minute: Int, label: String): ToolExecutionOutcome =
        withContext(Dispatchers.Main) {
            val safeHour = hour.coerceIn(0, 23)
            val safeMinute = minute.coerceIn(0, 59)
            val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
                putExtra(AlarmClock.EXTRA_HOUR, safeHour)
                putExtra(AlarmClock.EXTRA_MINUTES, safeMinute)
                putExtra(AlarmClock.EXTRA_MESSAGE, label)
                putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            val formatted = String.format(Locale.getDefault(), "%02d:%02d", safeHour, safeMinute)
            ToolExecutionOutcome(
                toolName = "set_alarm",
                summary = "Alarma $formatted ($label)",
                success = true,
                resultJson = JSONObject()
                    .put("ok", true)
                    .put("time", formatted)
                    .put("label", label)
            )
        }

    private suspend fun setTimer(seconds: Int, label: String): ToolExecutionOutcome =
        withContext(Dispatchers.Main) {
            val safeSeconds = seconds.coerceAtLeast(1)
            val intent = Intent(AlarmClock.ACTION_SET_TIMER).apply {
                putExtra(AlarmClock.EXTRA_LENGTH, safeSeconds)
                putExtra(AlarmClock.EXTRA_MESSAGE, label)
                putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            ToolExecutionOutcome(
                toolName = "set_timer",
                summary = "Temporizador ${safeSeconds}s ($label)",
                success = true,
                resultJson = JSONObject()
                    .put("ok", true)
                    .put("seconds", safeSeconds)
                    .put("label", label)
            )
        }

    private suspend fun openApp(appName: String): ToolExecutionOutcome = withContext(Dispatchers.Main) {
        val pm = context.packageManager
        val mainIntent = Intent(Intent.ACTION_MAIN, null).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = pm.queryIntentActivities(mainIntent, 0)
        val needle = normalizeText(appName)

        // Smart bilingual alias expansion (e.g. "galeria" -> gallery/fotos, "navegador" -> chrome)
        val aliases = APP_ALIASES.entries.firstOrNull { (key, list) ->
            needle == key || needle.contains(key) || list.any { needle == it }
        }?.value ?: listOf(needle)
        val searchTerms = (listOf(needle) + aliases).distinct().filter { it.isNotBlank() }

        val match = apps.firstOrNull { info ->
            val label = normalizeText(info.loadLabel(pm).toString())
            searchTerms.any { label == it }
        } ?: apps.firstOrNull { info ->
            val label = normalizeText(info.loadLabel(pm).toString())
            val pkg = info.activityInfo.packageName.lowercase(Locale.getDefault())
            searchTerms.any { term -> label.contains(term) || pkg.contains(term) }
        }

        if (match == null) {
            return@withContext ToolExecutionOutcome(
                toolName = "open_app",
                summary = "No se encontró la app '$appName'",
                success = false,
                resultJson = JSONObject()
                    .put("ok", false)
                    .put("error", "No se encontró ninguna app instalada llamada '$appName'. Usa list_installed_apps para ver los nombres exactos.")
            )
        }

        val launchIntent = pm.getLaunchIntentForPackage(match.activityInfo.packageName)?.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val matchedLabel = match.loadLabel(pm).toString()
        if (launchIntent != null) {
            context.startActivity(launchIntent)
            ToolExecutionOutcome(
                toolName = "open_app",
                summary = "App abierta: $matchedLabel",
                success = true,
                resultJson = JSONObject()
                    .put("ok", true)
                    .put("app_name", matchedLabel)
                    .put("package", match.activityInfo.packageName)
            )
        } else {
            ToolExecutionOutcome(
                toolName = "open_app",
                summary = "No se pudo iniciar $matchedLabel",
                success = false,
                resultJson = JSONObject().put("ok", false).put("error", "Intent de inicio no disponible.")
            )
        }
    }

    private suspend fun createNote(title: String, content: String): ToolExecutionOutcome =
        withContext(Dispatchers.IO) {
            val current = settingsStore.loadNotes().toMutableList()
            val note = AssistantNote(title = title.ifBlank { "Nota rápida" }, content = content)
            current.add(0, note)
            settingsStore.saveNotes(current)
            ToolExecutionOutcome(
                toolName = "create_note",
                summary = "Nota guardada: ${note.title}",
                success = true,
                resultJson = JSONObject()
                    .put("ok", true)
                    .put("id", note.id)
                    .put("title", note.title)
                    .put("content", note.content),
                notesChanged = true
            )
        }

    private suspend fun listNotes(): ToolExecutionOutcome = withContext(Dispatchers.IO) {
        val notes = settingsStore.loadNotes()
        val arr = JSONArray()
        notes.take(20).forEach { n ->
            arr.put(
                JSONObject()
                    .put("id", n.id)
                    .put("title", n.title)
                    .put("content", n.content)
                    .put("completed", n.completed)
            )
        }
        ToolExecutionOutcome(
            toolName = "list_notes",
            summary = "${notes.size} nota(s) encontrada(s)",
            success = true,
            resultJson = JSONObject().put("ok", true).put("count", notes.size).put("notes", arr)
        )
    }

    private suspend fun toggleNoteDone(titleOrId: String): ToolExecutionOutcome = withContext(Dispatchers.IO) {
        val notes = settingsStore.loadNotes().toMutableList()
        val needle = normalizeText(titleOrId)
        val idx = notes.indexOfFirst {
            it.id == titleOrId || normalizeText(it.title).contains(needle)
        }
        if (idx < 0) {
            return@withContext ToolExecutionOutcome(
                toolName = "toggle_note_done",
                summary = "Nota no encontrada: $titleOrId",
                success = false,
                resultJson = JSONObject().put("ok", false).put("error", "No se encontró la nota '$titleOrId'.")
            )
        }
        val updated = notes[idx].copy(completed = !notes[idx].completed)
        notes[idx] = updated
        settingsStore.saveNotes(notes)
        ToolExecutionOutcome(
            toolName = "toggle_note_done",
            summary = if (updated.completed) "Completada: ${updated.title}" else "Reabierta: ${updated.title}",
            success = true,
            resultJson = JSONObject()
                .put("ok", true)
                .put("title", updated.title)
                .put("completed", updated.completed),
            notesChanged = true
        )
    }

    private suspend fun createCalendarEvent(
        title: String,
        description: String,
        minutesFromNow: Int,
        durationMinutes: Int
    ): ToolExecutionOutcome = withContext(Dispatchers.Main) {
        val startMs = System.currentTimeMillis() + minutesFromNow.coerceAtLeast(0) * 60_000L
        val endMs = startMs + durationMinutes.coerceAtLeast(15) * 60_000L
        val intent = Intent(Intent.ACTION_INSERT).apply {
            data = CalendarContract.Events.CONTENT_URI
            putExtra(CalendarContract.Events.TITLE, title)
            putExtra(CalendarContract.Events.DESCRIPTION, description)
            putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, startMs)
            putExtra(CalendarContract.EXTRA_EVENT_END_TIME, endMs)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        ToolExecutionOutcome(
            toolName = "create_calendar_event",
            summary = "Evento preparado: $title",
            success = true,
            resultJson = JSONObject().put("ok", true).put("title", title)
        )
    }

    private suspend fun toggleFlashlight(enabled: Boolean): ToolExecutionOutcome = withContext(Dispatchers.Main) {
        val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        val cameraId = cameraManager.cameraIdList.firstOrNull { id ->
            val chars = cameraManager.getCameraCharacteristics(id)
            chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        } ?: return@withContext ToolExecutionOutcome(
            toolName = "toggle_flashlight",
            summary = "Este dispositivo no tiene linterna disponible",
            success = false,
            resultJson = JSONObject().put("ok", false).put("error", "No se encontró flash/linterna.")
        )

        cameraManager.setTorchMode(cameraId, enabled)
        ToolExecutionOutcome(
            toolName = "toggle_flashlight",
            summary = if (enabled) "Linterna encendida" else "Linterna apagada",
            success = true,
            resultJson = JSONObject().put("ok", true).put("enabled", enabled)
        )
    }

    @Suppress("DEPRECATION")
    private suspend fun getCurrentLocation(): ToolExecutionOutcome = withContext(Dispatchers.IO) {
        val hasFine = hasPermission(Manifest.permission.ACCESS_FINE_LOCATION)
        val hasCoarse = hasPermission(Manifest.permission.ACCESS_COARSE_LOCATION)
        if (!hasFine && !hasCoarse) {
            return@withContext ToolExecutionOutcome(
                toolName = "get_current_location",
                summary = "Falta permiso de Ubicación",
                success = false,
                resultJson = JSONObject()
                    .put("ok", false)
                    .put("error", "No tengo permiso de ubicación (GPS). Pídele al usuario que active Ubicación en Ajustes.")
            )
        }

        val lm = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        val providers = listOf(
            LocationManager.GPS_PROVIDER,
            LocationManager.NETWORK_PROVIDER,
            LocationManager.PASSIVE_PROVIDER
        )

        var bestLocation: Location? = null
        for (provider in providers) {
            runCatching {
                val loc = lm.getLastKnownLocation(provider)
                if (loc != null && (bestLocation == null || loc.time > bestLocation!!.time)) {
                    bestLocation = loc
                }
            }
        }

        val loc = bestLocation
            ?: return@withContext ToolExecutionOutcome(
                toolName = "get_current_location",
                summary = "GPS sin señal reciente",
                success = false,
                resultJson = JSONObject()
                    .put("ok", false)
                    .put("error", "No hay una señal GPS reciente disponible. Asegúrate de tener el GPS activado.")
            )

        val lat = loc.latitude
        val lon = loc.longitude
        var addressSummary = ""
        var city = ""
        var country = ""

        runCatching {
            val geocoder = Geocoder(context, Locale("es", "ES"))
            val addresses = geocoder.getFromLocation(lat, lon, 1)
            val addr = addresses?.firstOrNull()
            if (addr != null) {
                addressSummary = addr.getAddressLine(0).orEmpty()
                city = addr.locality ?: addr.subAdminArea ?: addr.adminArea ?: ""
                country = addr.countryName ?: ""
            }
        }

        val mapsUrl = "https://maps.google.com/?q=$lat,$lon"
        val shortLabel = when {
            addressSummary.isNotBlank() -> addressSummary
            city.isNotBlank() -> "$city, $country"
            else -> String.format(Locale.US, "%.4f, %.4f", lat, lon)
        }

        ToolExecutionOutcome(
            toolName = "get_current_location",
            summary = "Ubicación: $shortLabel",
            success = true,
            resultJson = JSONObject()
                .put("ok", true)
                .put("latitude", lat)
                .put("longitude", lon)
                .put("address", addressSummary)
                .put("city", city)
                .put("country", country)
                .put("maps_url", mapsUrl),
            sources = listOf(WebSource(title = "Ver en Google Maps", url = mapsUrl))
        )
    }

    private suspend fun getDeviceStatus(): ToolExecutionOutcome = withContext(Dispatchers.IO) {
        val batteryIntent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = batteryIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = batteryIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val batteryPct = if (level >= 0 && scale > 0) (level * 100) / scale else -1
        val status = batteryIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL

        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val caps = cm.getNetworkCapabilities(cm.activeNetwork)
        val network = when {
            caps == null -> "Sin conexión"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Datos móviles"
            else -> "Conectado"
        }

        val brightnessRaw = runCatching {
            Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS)
        }.getOrDefault(-1)
        val brightnessPct = if (brightnessRaw >= 0) ((brightnessRaw / 255f) * 100f).toInt() else -1

        val nowStr = SimpleDateFormat("EEEE d 'de' MMMM yyyy, HH:mm", Locale("es", "ES")).format(Date())

        ToolExecutionOutcome(
            toolName = "get_device_status",
            summary = "Batería $batteryPct% • $network",
            success = true,
            resultJson = JSONObject()
                .put("ok", true)
                .put("date_time", nowStr)
                .put("battery_percent", batteryPct)
                .put("is_charging", isCharging)
                .put("network", network)
                .put("brightness_percent", brightnessPct)
        )
    }

    private suspend fun adjustVolume(percent: Int?, direction: String): ToolExecutionOutcome =
        withContext(Dispatchers.Main) {
            val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            val currentVol = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)

            val target = when {
                percent != null -> ((percent.coerceIn(0, 100) / 100f) * maxVol).toInt()
                direction.equals("up", true) -> (currentVol + (maxVol / 5).coerceAtLeast(1)).coerceAtMost(maxVol)
                direction.equals("down", true) -> (currentVol - (maxVol / 5).coerceAtLeast(1)).coerceAtLeast(0)
                direction.equals("mute", true) -> 0
                else -> currentVol
            }

            audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, target, AudioManager.FLAG_SHOW_UI)
            val finalPct = if (maxVol > 0) (target * 100) / maxVol else 0
            ToolExecutionOutcome(
                toolName = "adjust_volume",
                summary = "Volumen multimedia al $finalPct%",
                success = true,
                resultJson = JSONObject().put("ok", true).put("volume_percent", finalPct)
            )
        }

    private fun resolveNumber(contactOrNumber: String): Pair<String, String>? {
        val trimmed = contactOrNumber.trim()
        if (trimmed.isEmpty()) return null

        val digitCount = trimmed.count { it.isDigit() }
        val looksLikeNumber = digitCount >= 3 && trimmed.all { it.isDigit() || it in "+- ()*#" }
        if (looksLikeNumber) {
            return trimmed to trimmed
        }

        if (hasPermission(Manifest.permission.READ_CONTACTS)) {
            val matches = findContacts(trimmed)
            if (matches.isNotEmpty()) {
                return matches.first()
            }
        }
        return null
    }

    private fun findContacts(query: String): List<Pair<String, String>> {
        val results = mutableListOf<Pair<String, String>>()
        val needle = query.trim()
        val projection = arrayOf(
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Phone.NUMBER
        )
        val selection = "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} LIKE ?"
        val selectionArgs = arrayOf("%$needle%")

        context.contentResolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            projection,
            selection,
            selectionArgs,
            "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} ASC"
        )?.use { cursor ->
            val nameIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
            val numIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
            val seen = mutableSetOf<String>()
            while (cursor.moveToNext()) {
                val name = cursor.getString(nameIdx) ?: continue
                val num = cursor.getString(numIdx) ?: continue
                val key = "$name|${num.replace(Regex("\\s+"), "")}"
                if (seen.add(key)) {
                    results.add(name to num)
                }
            }
        }
        return results
    }

    private fun hasPermission(permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    private fun normalizeText(raw: String): String =
        Normalizer.normalize(raw.lowercase(Locale.getDefault()), Normalizer.Form.NFD)
            .replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
            .trim()

    fun toolDeclarationsJson(): JSONArray = JSONArray().apply {
        put(
            declareTool(
                name = "set_screen_brightness",
                description = "Aumenta, disminuye o ajusta el brillo de la pantalla del teléfono, o activa brillo automático.",
                properties = JSONObject()
                    .put("percent", prop("INTEGER", "Porcentaje exacto de brillo del 5 al 100 (opcional)."))
                    .put("direction", prop("STRING", "Si no hay porcentaje: 'up' (subir), 'down' (bajar), 'max' (máximo) o 'min' (mínimo)."))
                    .put("auto", prop("BOOLEAN", "true para activar el brillo automático adaptativo.")),
                required = emptyList()
            )
        )
        put(
            declareTool(
                name = "toggle_bluetooth",
                description = "Activa o desactiva el Bluetooth del teléfono (o abre el control rápido de Bluetooth).",
                properties = JSONObject().put(
                    "enabled",
                    prop("BOOLEAN", "true para encender Bluetooth, false para apagarlo.")
                ),
                required = listOf("enabled")
            )
        )
        put(
            declareTool(
                name = "open_wifi_panel",
                description = "Abre el panel rápido de Wi-Fi y datos móviles para conectar, encender o apagar el Wi-Fi.",
                properties = JSONObject(),
                required = emptyList()
            )
        )
        put(
            declareTool(
                name = "open_app",
                description = "Abre cualquier aplicación instalada en el teléfono (ej. YouTube, Spotify, TikTok, Instagram, WhatsApp, Cámara, Galería, Chrome, Maps, Ajustes).",
                properties = JSONObject().put(
                    "app_name",
                    prop("STRING", "Nombre de la aplicación a abrir.")
                ),
                required = listOf("app_name")
            )
        )
        put(
            declareTool(
                name = "list_installed_apps",
                description = "Lista las aplicaciones instaladas en el teléfono, opcionalmente filtradas por palabra.",
                properties = JSONObject().put(
                    "filter",
                    prop("STRING", "Texto opcional para filtrar por nombre de app.")
                ),
                required = emptyList()
            )
        )
        put(
            declareTool(
                name = "set_ringer_mode",
                description = "Cambia el perfil de sonido del timbre del teléfono: silencio, vibración o normal.",
                properties = JSONObject().put(
                    "mode",
                    prop("STRING", "Uno de: 'silent', 'vibrate' o 'normal'.")
                ),
                required = listOf("mode")
            )
        )
        put(
            declareTool(
                name = "control_media_playback",
                description = "Controla la música o video que está sonando: reproducir, pausar, siguiente canción o canción anterior.",
                properties = JSONObject().put(
                    "action",
                    prop("STRING", "Uno de: 'play_pause', 'play', 'pause', 'next' o 'previous'.")
                ),
                required = listOf("action")
            )
        )
        put(
            declareTool(
                name = "play_music_search",
                description = "Busca y reproduce una canción, artista o género musical en la app de música o YouTube.",
                properties = JSONObject().put(
                    "query",
                    prop("STRING", "Nombre de la canción, artista o género.")
                ),
                required = listOf("query")
            )
        )
        put(
            declareTool(
                name = "open_camera",
                description = "Abre la cámara del teléfono directamente en modo foto o video.",
                properties = JSONObject().put(
                    "mode",
                    prop("STRING", "'photo' para foto o 'video' para grabar video.")
                ),
                required = emptyList()
            )
        )
        put(
            declareTool(
                name = "open_navigation",
                description = "Inicia navegación GPS paso a paso en Google Maps hacia un destino.",
                properties = JSONObject().put(
                    "destination",
                    prop("STRING", "Dirección o nombre del lugar de destino.")
                ),
                required = listOf("destination")
            )
        )
        put(
            declareTool(
                name = "open_system_settings",
                description = "Abre una sección específica de los ajustes del teléfono (wifi, bluetooth, pantalla, sonido, bateria, apps, ubicacion, avion, hotspot, general).",
                properties = JSONObject().put(
                    "section",
                    prop("STRING", "Sección de ajustes a abrir.")
                ),
                required = listOf("section")
            )
        )
        put(
            declareTool(
                name = "search_contacts",
                description = "Busca contactos por nombre en la agenda del teléfono para obtener su número.",
                properties = JSONObject().put(
                    "query",
                    prop("STRING", "Nombre o parte del nombre del contacto a buscar.")
                ),
                required = listOf("query")
            )
        )
        put(
            declareTool(
                name = "make_phone_call",
                description = "Realiza una llamada telefónica o abre el marcador con el contacto o número indicado.",
                properties = JSONObject().put(
                    "contact_or_number",
                    prop("STRING", "Nombre del contacto o número telefónico.")
                ),
                required = listOf("contact_or_number")
            )
        )
        put(
            declareTool(
                name = "send_sms",
                description = "Envía o prepara un mensaje de texto SMS a un contacto o número.",
                properties = JSONObject()
                    .put("contact_or_number", prop("STRING", "Nombre del contacto o número telefónico."))
                    .put("message", prop("STRING", "Texto del mensaje SMS.")),
                required = listOf("contact_or_number", "message")
            )
        )
        put(
            declareTool(
                name = "send_whatsapp",
                description = "Abre WhatsApp con un mensaje listo para enviar a un contacto o número.",
                properties = JSONObject()
                    .put("contact_or_number", prop("STRING", "Nombre del contacto o número telefónico."))
                    .put("message", prop("STRING", "Texto del mensaje de WhatsApp.")),
                required = listOf("contact_or_number", "message")
            )
        )
        put(
            declareTool(
                name = "search_web",
                description = "Busca información actualizada en internet en tiempo real (noticias, clima, horarios, precios, respuestas).",
                properties = JSONObject().put(
                    "query",
                    prop("STRING", "Consulta clara para buscar en Google.")
                ),
                required = listOf("query")
            )
        )
        put(
            declareTool(
                name = "open_url",
                description = "Abre una dirección web en el navegador del teléfono.",
                properties = JSONObject().put(
                    "url",
                    prop("STRING", "URL completa comenzando con https://")
                ),
                required = listOf("url")
            )
        )
        put(
            declareTool(
                name = "set_alarm",
                description = "Crea una alarma en el reloj del teléfono.",
                properties = JSONObject()
                    .put("hour", prop("INTEGER", "Hora en formato 24h (0 a 23)."))
                    .put("minute", prop("INTEGER", "Minutos (0 a 59)."))
                    .put("label", prop("STRING", "Etiqueta o motivo de la alarma.")),
                required = listOf("hour", "minute")
            )
        )
        put(
            declareTool(
                name = "set_timer",
                description = "Inicia un temporizador de cuenta regresiva en el teléfono.",
                properties = JSONObject()
                    .put("seconds", prop("INTEGER", "Duración del temporizador en segundos."))
                    .put("label", prop("STRING", "Etiqueta del temporizador.")),
                required = listOf("seconds")
            )
        )
        put(
            declareTool(
                name = "create_note",
                description = "Guarda una nota o tarea persistente dentro del asistente.",
                properties = JSONObject()
                    .put("title", prop("STRING", "Título breve de la nota o tarea."))
                    .put("content", prop("STRING", "Contenido detallado de la nota.")),
                required = listOf("title", "content")
            )
        )
        put(
            declareTool(
                name = "list_notes",
                description = "Lista las notas y tareas guardadas del usuario.",
                properties = JSONObject(),
                required = emptyList()
            )
        )
        put(
            declareTool(
                name = "toggle_note_done",
                description = "Marca o desmarca una nota/tarea como completada.",
                properties = JSONObject().put(
                    "title_or_id",
                    prop("STRING", "Título parcial o ID de la nota.")
                ),
                required = listOf("title_or_id")
            )
        )
        put(
            declareTool(
                name = "create_calendar_event",
                description = "Abre el calendario para crear un evento con título, descripción y duración.",
                properties = JSONObject()
                    .put("title", prop("STRING", "Título del evento."))
                    .put("description", prop("STRING", "Descripción del evento."))
                    .put("minutes_from_now", prop("INTEGER", "En cuántos minutos comienza el evento desde ahora."))
                    .put("duration_minutes", prop("INTEGER", "Duración del evento en minutos.")),
                required = listOf("title")
            )
        )
        put(
            declareTool(
                name = "toggle_flashlight",
                description = "Enciende o apaga la linterna (flash) del teléfono.",
                properties = JSONObject().put(
                    "enabled",
                    prop("BOOLEAN", "true para encender la linterna, false para apagarla.")
                ),
                required = listOf("enabled")
            )
        )
        put(
            declareTool(
                name = "get_device_status",
                description = "Obtiene la hora actual, fecha, porcentaje de batería, brillo actual, estado de carga y red del teléfono.",
                properties = JSONObject(),
                required = emptyList()
            )
        )
        put(
            declareTool(
                name = "get_current_location",
                description = "Obtiene la dirección o ciudad actual por GPS. Úsala SOLO si el usuario pregunta explícitamente su dirección, calle, ciudad o mapa. NO la uses cuando pregunte '¿dónde está mi teléfono?' o '¿dónde estás?'.",
                properties = JSONObject(),
                required = emptyList()
            )
        )
        put(
            declareTool(
                name = "adjust_volume",
                description = "Ajusta el volumen multimedia del teléfono.",
                properties = JSONObject()
                    .put("percent", prop("INTEGER", "Nivel deseado del 0 al 100."))
                    .put("direction", prop("STRING", "Opcional si no se da porcentaje: 'up', 'down' o 'mute'.")),
                required = emptyList()
            )
        )
    }

    private fun declareTool(
        name: String,
        description: String,
        properties: JSONObject,
        required: List<String>
    ): JSONObject = JSONObject()
        .put("name", name)
        .put("description", description)
        .put(
            "parameters",
            JSONObject()
                .put("type", "OBJECT")
                .put("properties", properties)
                .apply {
                    if (required.isNotEmpty()) {
                        put("required", JSONArray(required))
                    }
                }
        )

    private fun prop(type: String, description: String): JSONObject =
        JSONObject().put("type", type).put("description", description)

    companion object {
        private val APP_ALIASES: Map<String, List<String>> = mapOf(
            "camara" to listOf("camara", "camera"),
            "galeria" to listOf("galeria", "gallery", "fotos", "photos"),
            "ajustes" to listOf("ajustes", "configuracion", "settings"),
            "navegador" to listOf("chrome", "navegador", "browser", "firefox", "brave", "opera"),
            "correo" to listOf("gmail", "correo", "mail", "outlook"),
            "reloj" to listOf("reloj", "clock", "alarmas"),
            "calculadora" to listOf("calculadora", "calculator"),
            "calendario" to listOf("calendario", "calendar"),
            "archivos" to listOf("archivos", "files", "gestor"),
            "tienda" to listOf("play store", "google play"),
            "musica" to listOf("spotify", "youtube music", "musica", "music"),
            "mapas" to listOf("maps", "google maps", "mapas", "waze"),
            "mensajes" to listOf("mensajes", "messages", "sms"),
            "telefono" to listOf("telefono", "phone", "llamadas")
        )
    }
}
