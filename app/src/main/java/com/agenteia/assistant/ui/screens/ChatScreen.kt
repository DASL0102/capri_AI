package com.agenteia.assistant.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.agenteia.assistant.data.AvatarState
import com.agenteia.assistant.data.ChatMessage
import com.agenteia.assistant.ui.AssistantUiState
import com.agenteia.assistant.ui.components.InteractiveAvatarPanel
import com.agenteia.assistant.ui.theme.AccentCyan
import com.agenteia.assistant.ui.theme.AccentEmerald
import com.agenteia.assistant.ui.theme.AccentRose
import com.agenteia.assistant.ui.theme.AccentViolet
import com.agenteia.assistant.ui.theme.BgCard
import com.agenteia.assistant.ui.theme.BgDeep
import com.agenteia.assistant.ui.theme.BgSurface
import com.agenteia.assistant.ui.theme.DividerSubtle
import com.agenteia.assistant.ui.theme.TextPrimary
import com.agenteia.assistant.ui.theme.TextSecondary

private data class QuickPromptChip(val label: String, val prompt: String, val autoSend: Boolean = false)

private val QUICK_CHIPS = listOf(
    QuickPromptChip("¿Dónde estás?", "¿Dónde está mi teléfono?", autoSend = true),
    QuickPromptChip("Brillo +", "Sube el brillo de la pantalla", autoSend = true),
    QuickPromptChip("Brillo -", "Baja el brillo de la pantalla", autoSend = true),
    QuickPromptChip("Bluetooth", "Activa el Bluetooth", autoSend = true),
    QuickPromptChip("Abrir app", "Abre "),
    QuickPromptChip("Siguiente ♫", "Pon la siguiente canción", autoSend = true),
    QuickPromptChip("Llamar", "Llama a "),
    QuickPromptChip("WhatsApp", "Manda un WhatsApp a  diciendo "),
    QuickPromptChip("Linterna", "Enciende la linterna", autoSend = true)
)

@Composable
fun ChatScreen(
    uiState: AssistantUiState,
    isOverlayRunning: Boolean,
    onToggleOverlay: () -> Unit,
    onSendMessage: (String) -> Unit,
    onTapAvatarOrMic: () -> Unit,
    onStopAudio: () -> Unit,
    onSpeakMessage: (String) -> Unit,
    onClearChat: () -> Unit,
    modifier: Modifier = Modifier
) {
    var inputText by remember { mutableStateOf("") }
    var compactAvatar by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val context = LocalContext.current

    LaunchedEffect(uiState.messages.size) {
        if (uiState.messages.isNotEmpty()) {
            listState.animateScrollToItem(uiState.messages.lastIndex)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(BgDeep)
    ) {
        // Top Avatar Header
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        listOf(Color(0xFF101930), BgDeep)
                    )
                )
                .padding(top = 8.dp, bottom = 6.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = { compactAvatar = !compactAvatar }) {
                    Icon(
                        imageVector = if (compactAvatar) Icons.Default.ExpandMore else Icons.Default.ExpandLess,
                        contentDescription = "Cambiar tamaño del avatar",
                        tint = TextSecondary
                    )
                }

                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(if (isOverlayRunning) Color(0xFF062A24) else Color(0xFF211022))
                        .border(
                            width = 1.dp,
                            color = if (isOverlayRunning) AccentEmerald else AccentViolet,
                            shape = RoundedCornerShape(50)
                        )
                        .clickable(onClick = onToggleOverlay)
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(if (isOverlayRunning) AccentEmerald else AccentViolet)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (isOverlayRunning) "CAPRI EN PANTALLA: ON" else "ACTIVAR EN PANTALLA",
                        color = if (isOverlayRunning) AccentEmerald else TextPrimary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                IconButton(onClick = onClearChat) {
                    Icon(
                        imageVector = Icons.Default.DeleteSweep,
                        contentDescription = "Limpiar chat",
                        tint = TextSecondary
                    )
                }
            }

            InteractiveAvatarPanel(
                assistantName = uiState.settings.assistantName,
                style = uiState.settings.avatarStyle,
                state = uiState.avatarState,
                audioEnergy = uiState.audioEnergy,
                statusSubtitle = uiState.statusBanner,
                compact = compactAvatar,
                onTapAvatar = onTapAvatarOrMic,
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(top = 38.dp)
            )
        }

        // Quick action chips
        LazyRow(
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(QUICK_CHIPS) { chip ->
                AssistChip(
                    onClick = {
                        if (chip.autoSend) {
                            onSendMessage(chip.prompt)
                        } else {
                            inputText = chip.prompt
                        }
                    },
                    label = { Text(chip.label, fontSize = 12.sp, color = TextPrimary) },
                    colors = AssistChipDefaults.assistChipColors(
                        containerColor = BgCard
                    ),
                    border = AssistChipDefaults.assistChipBorder(
                        enabled = true,
                        borderColor = DividerSubtle
                    )
                )
            }
        }

        // Conversation list
        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(uiState.messages, key = { it.id }) { message ->
                ChatBubble(
                    message = message,
                    onSpeak = { onSpeakMessage(message.text) },
                    onOpenUrl = { url ->
                        runCatching {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                        }
                    }
                )
            }
        }

        // Bottom input & voice controls
        Surface(
            color = BgSurface,
            tonalElevation = 4.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = inputText,
                    onValueChange = { inputText = it },
                    placeholder = {
                        Text(
                            text = "Escribe o pide varias tareas...",
                            color = TextSecondary,
                            fontSize = 14.sp
                        )
                    },
                    modifier = Modifier.weight(1f),
                    maxLines = 3,
                    shape = RoundedCornerShape(24.dp),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(
                        onSend = {
                            if (inputText.isNotBlank()) {
                                onSendMessage(inputText)
                                inputText = ""
                            }
                        }
                    ),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = AccentCyan,
                        unfocusedBorderColor = DividerSubtle,
                        focusedContainerColor = BgCard,
                        unfocusedContainerColor = BgCard,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary
                    )
                )

                Spacer(modifier = Modifier.width(8.dp))

                if (inputText.isNotBlank()) {
                    IconButton(
                        onClick = {
                            onSendMessage(inputText)
                            inputText = ""
                        },
                        enabled = !uiState.isBusy,
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(AccentCyan)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Send,
                            contentDescription = "Enviar",
                            tint = Color(0xFF06131F)
                        )
                    }
                } else {
                    val isActiveAudio = uiState.avatarState == AvatarState.LISTENING ||
                        uiState.avatarState == AvatarState.SPEAKING
                    IconButton(
                        onClick = {
                            if (isActiveAudio) onStopAudio() else onTapAvatarOrMic()
                        },
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(
                                if (isActiveAudio) AccentRose else AccentViolet
                            )
                    ) {
                        Icon(
                            imageVector = if (isActiveAudio) Icons.Default.Stop else Icons.Default.Mic,
                            contentDescription = if (isActiveAudio) "Detener" else "Hablar",
                            tint = Color.White
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ChatBubble(
    message: ChatMessage,
    onSpeak: () -> Unit,
    onOpenUrl: (String) -> Unit
) {
    val alignment = if (message.isUser) Alignment.End else Alignment.Start
    val bubbleBg = when {
        message.isUser -> Brush.linearGradient(listOf(Color(0xFF0284C7), Color(0xFF4F46E5)))
        message.isError -> Brush.linearGradient(listOf(Color(0xFF4C1D28), Color(0xFF3A1520)))
        else -> Brush.linearGradient(listOf(BgCard, Color(0xFF151E33)))
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = alignment
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 316.dp)
                .clip(
                    RoundedCornerShape(
                        topStart = 18.dp,
                        topEnd = 18.dp,
                        bottomStart = if (message.isUser) 18.dp else 4.dp,
                        bottomEnd = if (message.isUser) 4.dp else 18.dp
                    )
                )
                .background(bubbleBg)
                .border(
                    width = 1.dp,
                    color = if (message.isError) AccentRose.copy(alpha = 0.5f) else DividerSubtle.copy(alpha = 0.6f),
                    shape = RoundedCornerShape(
                        topStart = 18.dp,
                        topEnd = 18.dp,
                        bottomStart = if (message.isUser) 18.dp else 4.dp,
                        bottomEnd = if (message.isUser) 4.dp else 18.dp
                    )
                )
                .padding(horizontal = 14.dp, vertical = 10.dp)
        ) {
            // Executed tools badges
            if (message.toolRecords.isNotEmpty()) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.padding(bottom = 8.dp)
                ) {
                    message.toolRecords.forEach { rec ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(Color(0xFF0E1526))
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Icon(
                                imageVector = if (rec.success) Icons.Default.CheckCircle else Icons.Default.ErrorOutline,
                                contentDescription = null,
                                tint = if (rec.success) AccentEmerald else AccentRose,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = rec.summary,
                                color = TextSecondary,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            Text(
                text = message.text,
                color = TextPrimary,
                fontSize = 14.sp,
                lineHeight = 20.sp
            )

            // Grounded Web Sources
            if (message.sources.isNotEmpty()) {
                Spacer(modifier = Modifier.height(8.dp))
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    message.sources.take(4).forEach { src ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(Color(0xFF0E172A))
                                .clickable { onOpenUrl(src.url) }
                                .padding(horizontal = 8.dp, vertical = 5.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Public,
                                contentDescription = null,
                                tint = AccentCyan,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = src.title,
                                color = AccentCyan,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            if (!message.isUser && !message.isError) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    horizontalArrangement = Arrangement.End
                ) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .clickable(onClick = onSpeak)
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.VolumeUp,
                            contentDescription = "Escuchar respuesta",
                            tint = AccentCyan,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "Escuchar",
                            color = AccentCyan,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }
        }
    }
}
