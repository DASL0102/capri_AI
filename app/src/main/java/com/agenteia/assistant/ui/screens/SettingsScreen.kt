package com.agenteia.assistant.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.agenteia.assistant.data.AiProvider
import com.agenteia.assistant.data.AssistantSettings
import com.agenteia.assistant.data.AvatarStyle
import com.agenteia.assistant.data.VoiceEngine
import com.agenteia.assistant.ui.theme.AccentAmber
import com.agenteia.assistant.ui.theme.AccentCyan
import com.agenteia.assistant.ui.theme.AccentEmerald
import com.agenteia.assistant.ui.theme.AccentViolet
import com.agenteia.assistant.ui.theme.BgCard
import com.agenteia.assistant.ui.theme.BgDeep
import com.agenteia.assistant.ui.theme.DividerSubtle
import com.agenteia.assistant.ui.theme.TextPrimary
import com.agenteia.assistant.ui.theme.TextSecondary

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    settings: AssistantSettings,
    availableModels: List<String>,
    isOverlayRunning: Boolean,
    onToggleOverlay: () -> Unit,
    onUpdateSettings: (AssistantSettings) -> Unit,
    onFetchModels: (String) -> Unit,
    onTestVoice: (AssistantSettings) -> Unit,
    onRequestPermissions: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var draft by remember(settings) { mutableStateOf(settings) }
    var showGeminiKey by remember { mutableStateOf(false) }
    var showGroqKey by remember { mutableStateOf(false) }
    var showFishKey by remember { mutableStateOf(false) }

    fun save(updated: AssistantSettings) {
        draft = updated
        onUpdateSettings(updated)
    }

    fun openWeb(url: String) {
        runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        }
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(BgDeep),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Text(
                text = "Ajustes del Asistente",
                color = TextPrimary,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold
            )
        }

        // Info note about Google AI Pro vs Gemini API Key
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xFF16243E))
                    .border(1.dp, AccentCyan.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
                    .padding(12.dp),
                verticalAlignment = Alignment.Top
            ) {
                Icon(
                    imageVector = Icons.Default.Info,
                    contentDescription = null,
                    tint = AccentCyan,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Sobre tu cuenta Google / Plan Pro",
                        color = TextPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "Google no permite usar la suscripción de consumo Google AI Pro por OAuth en apps propias. Esta app usa tu API Key de Google AI Studio (inicia sesión con tu misma cuenta de Google y obtén una clave gratuita).",
                        color = TextSecondary,
                        fontSize = 12.sp,
                        lineHeight = 16.sp
                    )
                }
            }
        }

        // 0. Floating Glitch Overlay & "Oye Capri" Wake Word
        item {
            SettingsCard(title = "0. Capri en Pantalla de Inicio (Glitch + 'Oye Capri')") {
                val overlayAllowed = Settings.canDrawOverlays(context)
                Text(
                    text = "Muestra a Capri flotando como un glitch sobre tu pantalla de inicio y otras apps. Di \"Oye Capri\" seguido de tu orden (ej. \"Oye Capri dónde estoy\" o \"Oye Capri llama a Mamá\") o toca el holograma.",
                    color = TextSecondary,
                    fontSize = 12.sp,
                    lineHeight = 16.sp
                )
                Spacer(modifier = Modifier.height(8.dp))

                ToggleRow(
                    title = "Escuchar palabra clave \"Oye Capri\"",
                    subtitle = "Activa el micrófono en espera mientras Capri flota en pantalla",
                    checked = draft.wakeWordEnabled,
                    onCheckedChange = { save(draft.copy(wakeWordEnabled = it)) }
                )

                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Permiso 'Mostrar sobre otras apps'", color = TextPrimary, fontSize = 13.sp)
                    Text(
                        text = if (overlayAllowed) "Activo" else "Pendiente",
                        color = if (overlayAllowed) AccentEmerald else AccentAmber,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))
                Button(
                    onClick = onToggleOverlay,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isOverlayRunning) Color(0xFFFF1E56) else AccentCyan
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = if (isOverlayRunning) "Desactivar Capri en pantalla" else "Activar Capri flotante en pantalla",
                        color = if (isOverlayRunning) Color.White else Color(0xFF040912),
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        // 1. AI Provider Section (Gemini + Groq Free Fallback)
        item {
            SettingsCard(title = "1. Cerebro IA (Gemini API / Groq Gratis)") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AiProvider.entries.forEach { provider ->
                        FilterChip(
                            selected = draft.aiProvider == provider,
                            onClick = { save(draft.copy(aiProvider = provider)) },
                            label = { Text(provider.displayName, fontSize = 12.sp) }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                if (draft.aiProvider == AiProvider.GEMINI) {
                    OutlinedTextField(
                        value = draft.geminiApiKey,
                        onValueChange = { save(draft.copy(geminiApiKey = it)) },
                        label = { Text("Gemini API Key (Google AI Studio)") },
                        singleLine = true,
                        visualTransformation = if (showGeminiKey) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(onClick = { showGeminiKey = !showGeminiKey }) {
                                Icon(
                                    imageVector = if (showGeminiKey) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                    contentDescription = "Mostrar clave"
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )

                    Spacer(modifier = Modifier.height(8.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { openWeb("https://aistudio.google.com/apikey") },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Crear API Key", fontSize = 12.sp)
                        }
                        Button(
                            onClick = { onFetchModels(draft.geminiApiKey) },
                            colors = ButtonDefaults.buttonColors(containerColor = AccentCyan),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.Key, contentDescription = null, tint = Color(0xFF06131F), modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Verificar", color = Color(0xFF06131F), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    OutlinedTextField(
                        value = draft.geminiModel,
                        onValueChange = { save(draft.copy(geminiModel = it)) },
                        label = { Text("Modelo Gemini") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Spacer(modifier = Modifier.height(6.dp))

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        availableModels.take(12).forEach { modelId ->
                            FilterChip(
                                selected = draft.geminiModel == modelId,
                                onClick = { save(draft.copy(geminiModel = modelId)) },
                                label = { Text(modelId, fontSize = 11.sp) }
                            )
                        }
                    }
                } else {
                    Text(
                        text = "Si Gemini te marca límite 429 en tu cuenta, Groq ofrece capa gratuita muy generosa y rapidísima con Llama 3.3 70B y soporte completo para todas las tareas de Capri.",
                        color = TextSecondary,
                        fontSize = 12.sp,
                        lineHeight = 16.sp
                    )
                    Spacer(modifier = Modifier.height(8.dp))

                    OutlinedTextField(
                        value = draft.groqApiKey,
                        onValueChange = { save(draft.copy(groqApiKey = it)) },
                        label = { Text("Groq API Key (gratis en console.groq.com)") },
                        singleLine = true,
                        visualTransformation = if (showGroqKey) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(onClick = { showGroqKey = !showGroqKey }) {
                                Icon(
                                    imageVector = if (showGroqKey) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                    contentDescription = "Mostrar clave Groq"
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )

                    Spacer(modifier = Modifier.height(8.dp))

                    OutlinedButton(
                        onClick = { openWeb("https://console.groq.com/keys") },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Crear API Key gratuita en Groq", fontSize = 12.sp)
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    OutlinedTextField(
                        value = draft.groqModel,
                        onValueChange = { save(draft.copy(groqModel = it)) },
                        label = { Text("Modelo Groq") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Spacer(modifier = Modifier.height(6.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("llama-3.3-70b-versatile", "llama-3.1-8b-instant", "qwen/qwen3-32b").forEach { gm ->
                            FilterChip(
                                selected = draft.groqModel == gm,
                                onClick = { save(draft.copy(groqModel = gm)) },
                                label = { Text(gm, fontSize = 11.sp) }
                            )
                        }
                    }
                }
            }
        }

        // 2. Fish Audio & Voice Section
        item {
            SettingsCard(title = "2. Voz del Avatar (Fish Audio + Nativa)") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    VoiceEngine.entries.forEach { engine ->
                        FilterChip(
                            selected = draft.voiceEngine == engine,
                            onClick = { save(draft.copy(voiceEngine = engine)) },
                            label = { Text(engine.displayName, fontSize = 12.sp) }
                        )
                    }
                }

                if (draft.voiceEngine == VoiceEngine.FISH_AUDIO) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = "Fish Audio genera voces ultra realistas (incluso voces clonadas o de anime/personajes). Si no hay saldo o clave, se usará la voz nativa de Android automáticamente.",
                        color = TextSecondary,
                        fontSize = 12.sp,
                        lineHeight = 16.sp
                    )
                    Spacer(modifier = Modifier.height(8.dp))

                    OutlinedTextField(
                        value = draft.fishApiKey,
                        onValueChange = { save(draft.copy(fishApiKey = it)) },
                        label = { Text("Fish Audio API Key") },
                        singleLine = true,
                        visualTransformation = if (showFishKey) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(onClick = { showFishKey = !showFishKey }) {
                                Icon(
                                    imageVector = if (showFishKey) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                    contentDescription = "Mostrar clave Fish Audio"
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )

                    Spacer(modifier = Modifier.height(8.dp))

                    OutlinedTextField(
                        value = draft.fishReferenceId,
                        onValueChange = { save(draft.copy(fishReferenceId = it)) },
                        label = { Text("Reference ID de voz (32 caracteres, opcional)") },
                        placeholder = { Text("Copia el ID desde fish.audio/m/...") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Spacer(modifier = Modifier.height(8.dp))

                    OutlinedTextField(
                        value = draft.fishModel,
                        onValueChange = { save(draft.copy(fishModel = it)) },
                        label = { Text("Modelo Fish Audio (ej. s3-pro, s3-pro-free, s2.1-pro)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Spacer(modifier = Modifier.height(6.dp))

                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("s3-pro", "s3-pro-free", "s2.1-pro").forEach { fm ->
                            FilterChip(
                                selected = draft.fishModel == fm,
                                onClick = { save(draft.copy(fishModel = fm)) },
                                label = { Text(fm, fontSize = 11.sp) }
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(6.dp))
                    OutlinedButton(
                        onClick = { openWeb("https://fish.audio/") },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Abrir Fish.audio (API Key y voces)", fontSize = 12.sp)
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                ToggleRow(
                    title = "Hablar respuestas automáticamente",
                    subtitle = "El avatar leerá y animará su boca al responder",
                    checked = draft.autoSpeak,
                    onCheckedChange = { save(draft.copy(autoSpeak = it)) }
                )

                ToggleRow(
                    title = "Modo manos libres continuo",
                    subtitle = "Al terminar de hablar, vuelve a escuchar automáticamente",
                    checked = draft.continuousHandsFree,
                    onCheckedChange = { save(draft.copy(continuousHandsFree = it)) }
                )

                Spacer(modifier = Modifier.height(8.dp))
                Button(
                    onClick = { onTestVoice(draft) },
                    colors = ButtonDefaults.buttonColors(containerColor = AccentViolet),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Probar voz ahora", color = Color.White, fontWeight = FontWeight.SemiBold)
                }
            }
        }

        // 3. Avatar & Persona Section
        item {
            SettingsCard(title = "3. Avatar y Personalidad") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    AvatarStyle.entries.forEach { style ->
                        val selected = draft.avatarStyle == style
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (selected) Color(0xFF1D2E54) else Color(0xFF11182A))
                                .border(
                                    width = 1.dp,
                                    color = if (selected) AccentCyan else DividerSubtle,
                                    shape = RoundedCornerShape(12.dp)
                                )
                                .clickable { save(draft.copy(avatarStyle = style)) }
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(style.displayName, color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                Text(style.subtitle, color = TextSecondary, fontSize = 12.sp)
                            }
                            if (selected) {
                                Icon(Icons.Default.CheckCircle, contentDescription = null, tint = AccentCyan)
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                OutlinedTextField(
                    value = draft.userName,
                    onValueChange = { save(draft.copy(userName = it)) },
                    label = { Text("¿Cómo quieres que Capri te llame?") },
                    placeholder = { Text("Ej: Dazai, Alex, Jefe, Choom...") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(modifier = Modifier.height(8.dp))

                OutlinedTextField(
                    value = draft.assistantName,
                    onValueChange = { save(draft.copy(assistantName = it)) },
                    label = { Text("Nombre del asistente") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(modifier = Modifier.height(8.dp))

                OutlinedTextField(
                    value = draft.systemPersona,
                    onValueChange = { save(draft.copy(systemPersona = it)) },
                    label = { Text("Personalidad e instrucciones del sistema") },
                    minLines = 3,
                    maxLines = 5,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        // 4. Permissions & Safety
        item {
            SettingsCard(title = "4. Permisos del Teléfono y Seguridad") {
                val perms = buildList {
                    add("Micrófono (hablar y 'Oye Capri')" to Manifest.permission.RECORD_AUDIO)
                    add("Ubicación GPS (dirección o mapa)" to Manifest.permission.ACCESS_FINE_LOCATION)
                    add("Contactos (buscar nombres para llamar/escribir)" to Manifest.permission.READ_CONTACTS)
                    add("Llamadas telefónicas" to Manifest.permission.CALL_PHONE)
                    add("Mensajes SMS" to Manifest.permission.SEND_SMS)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        add("Bluetooth (activar y conectar)" to Manifest.permission.BLUETOOTH_CONNECT)
                    }
                }

                perms.forEach { (label, perm) ->
                    val granted = ContextCompat.checkSelfPermission(context, perm) == PackageManager.PERMISSION_GRANTED
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(label, color = TextPrimary, fontSize = 13.sp, modifier = Modifier.weight(1f))
                        Text(
                            text = if (granted) "Activo" else "Pendiente",
                            color = if (granted) AccentEmerald else AccentAmber,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                val canWriteBrightness = Settings.System.canWrite(context)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Brillo de pantalla (Modificar ajustes)", color = TextPrimary, fontSize = 13.sp, modifier = Modifier.weight(1f))
                    Text(
                        text = if (canWriteBrightness) "Activo" else "Pendiente",
                        color = if (canWriteBrightness) AccentEmerald else AccentAmber,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))

                Button(
                    onClick = onRequestPermissions,
                    colors = ButtonDefaults.buttonColors(containerColor = AccentEmerald),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.Security, contentDescription = null, tint = Color(0xFF042014), modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Conceder permisos del teléfono", color = Color(0xFF042014), fontWeight = FontWeight.SemiBold)
                }

                if (!canWriteBrightness) {
                    Spacer(modifier = Modifier.height(6.dp))
                    OutlinedButton(
                        onClick = {
                            runCatching {
                                context.startActivity(
                                    Intent(
                                        Settings.ACTION_MANAGE_WRITE_SETTINGS,
                                        Uri.parse("package:${context.packageName}")
                                    )
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Permitir control de brillo", fontSize = 12.sp)
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                ToggleRow(
                    title = "Confirmar antes de llamar o enviar SMS",
                    subtitle = "Activado: abre marcador/SMS prellenado. Desactivado: ejecuta directo (requiere permisos).",
                    checked = draft.confirmBeforeCallOrSms,
                    onCheckedChange = { save(draft.copy(confirmBeforeCallOrSms = it)) }
                )
            }
        }
    }
}

@Composable
private fun SettingsCard(
    title: String,
    content: @Composable () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(BgCard)
            .border(1.dp, DividerSubtle, RoundedCornerShape(16.dp))
            .padding(14.dp)
    ) {
        Text(
            text = title,
            color = AccentCyan,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold
        )
        Spacer(modifier = Modifier.height(10.dp))
        content()
    }
}

@Composable
private fun ToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            Text(text = subtitle, color = TextSecondary, fontSize = 11.sp, lineHeight = 15.sp)
        }
        Spacer(modifier = Modifier.width(8.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
