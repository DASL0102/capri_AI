package com.agenteia.assistant.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FlashlightOn
import androidx.compose.material.icons.filled.NightsStay
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Sms
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.agenteia.assistant.data.MultitaskRoutine
import com.agenteia.assistant.ui.theme.AccentAmber
import com.agenteia.assistant.ui.theme.AccentCyan
import com.agenteia.assistant.ui.theme.AccentEmerald
import com.agenteia.assistant.ui.theme.AccentRose
import com.agenteia.assistant.ui.theme.AccentViolet
import com.agenteia.assistant.ui.theme.BgCard
import com.agenteia.assistant.ui.theme.BgDeep
import com.agenteia.assistant.ui.theme.DividerSubtle
import com.agenteia.assistant.ui.theme.TextPrimary
import com.agenteia.assistant.ui.theme.TextSecondary

@Composable
fun MultitaskScreen(
    routines: List<MultitaskRoutine>,
    onRunRoutine: (MultitaskRoutine) -> Unit,
    onRunQuickPrompt: (String) -> Unit,
    onAddRoutine: (name: String, desc: String, prompt: String) -> Unit,
    onDeleteRoutine: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var showCreateDialog by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(BgDeep),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Centro Multitarea",
                        color = TextPrimary,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Ejecuta cadenas de acciones con un solo toque",
                        color = TextSecondary,
                        fontSize = 13.sp
                    )
                }
                Button(
                    onClick = { showCreateDialog = true },
                    colors = ButtonDefaults.buttonColors(containerColor = AccentCyan),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, tint = Color(0xFF06131F), modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Nueva", color = Color(0xFF06131F), fontWeight = FontWeight.SemiBold)
                }
            }
        }

        // Quick Action Grid (2x2)
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Acciones rápidas del teléfono",
                    color = AccentCyan,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    QuickActionTile(
                        title = "Brillo 100%",
                        subtitle = "Pantalla al máximo",
                        icon = Icons.Default.WbSunny,
                        accent = AccentAmber,
                        onClick = { onRunQuickPrompt("Pon el brillo de la pantalla al 100%") },
                        modifier = Modifier.weight(1f)
                    )
                    QuickActionTile(
                        title = "Modo Ahorro",
                        subtitle = "Brillo 18% + vibrar",
                        icon = Icons.Default.NightsStay,
                        accent = AccentCyan,
                        onClick = { onRunQuickPrompt("Baja el brillo al 18%, pon el teléfono en modo vibración y dime cuánta batería queda") },
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    QuickActionTile(
                        title = "Bluetooth ON",
                        subtitle = "Activar conexión",
                        icon = Icons.Default.Bolt,
                        accent = AccentEmerald,
                        onClick = { onRunQuickPrompt("Activa el Bluetooth del teléfono") },
                        modifier = Modifier.weight(1f)
                    )
                    QuickActionTile(
                        title = "Linterna ON",
                        subtitle = "Encender flash",
                        icon = Icons.Default.FlashlightOn,
                        accent = AccentViolet,
                        onClick = { onRunQuickPrompt("Enciende la linterna del teléfono") },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        item {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Rutinas multitarea encadenadas",
                color = AccentViolet,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold
            )
        }

        items(routines, key = { it.id }) { routine ->
            RoutineCard(
                routine = routine,
                onRun = { onRunRoutine(routine) },
                onDelete = if (routine.isCustom) {
                    { onDeleteRoutine(routine.id) }
                } else null
            )
        }
    }

    if (showCreateDialog) {
        CreateRoutineDialog(
            onDismiss = { showCreateDialog = false },
            onSave = { name, desc, prompt ->
                onAddRoutine(name, desc, prompt)
                showCreateDialog = false
            }
        )
    }
}

@Composable
private fun QuickActionTile(
    title: String,
    subtitle: String,
    icon: ImageVector,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(BgCard)
            .border(1.dp, DividerSubtle, RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(14.dp)
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = accent, modifier = Modifier.size(24.dp))
        Spacer(modifier = Modifier.height(8.dp))
        Text(text = title, color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        Text(text = subtitle, color = TextSecondary, fontSize = 11.sp)
    }
}

@Composable
private fun RoutineCard(
    routine: MultitaskRoutine,
    onRun: () -> Unit,
    onDelete: (() -> Unit)?
) {
    val icon = when (routine.iconKey) {
        "sun" -> Icons.Default.WbSunny
        "timer" -> Icons.Default.Timer
        "search" -> Icons.Default.Search
        "night" -> Icons.Default.NightsStay
        else -> Icons.Default.Bolt
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(BgCard)
            .border(1.dp, DividerSubtle, RoundedCornerShape(16.dp))
            .clickable(onClick = onRun)
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = AccentCyan,
            modifier = Modifier.size(28.dp)
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(text = routine.name, color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Spacer(modifier = Modifier.height(2.dp))
            Text(text = routine.description, color = TextSecondary, fontSize = 12.sp, lineHeight = 16.sp)
        }
        if (onDelete != null) {
            IconButton(onClick = onDelete) {
                Icon(Icons.Default.Delete, contentDescription = "Eliminar", tint = AccentRose)
            }
        }
        IconButton(onClick = onRun) {
            Icon(Icons.Default.PlayArrow, contentDescription = "Ejecutar", tint = AccentEmerald)
        }
    }
}

@Composable
private fun CreateRoutineDialog(
    onDismiss: () -> Unit,
    onSave: (String, String, String) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var desc by remember { mutableStateOf("") }
    var prompt by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Nueva rutina multitarea") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Nombre (ej. Salir de casa)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = desc,
                    onValueChange = { desc = it },
                    label = { Text("Descripción corta") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = prompt,
                    onValueChange = { prompt = it },
                    label = { Text("Instrucciones para Aura") },
                    placeholder = { Text("Ej: Busca el clima de hoy, manda un WhatsApp a Mamá diciendo que ya salí y abre Google Maps") },
                    minLines = 3,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(name, desc, prompt) },
                enabled = name.isNotBlank() && prompt.isNotBlank()
            ) {
                Text("Guardar")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancelar") }
        }
    )
}
