package com.agenteia.assistant

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.core.content.ContextCompat
import com.agenteia.assistant.overlay.CapriOverlayService
import com.agenteia.assistant.ui.AssistantViewModel
import com.agenteia.assistant.ui.screens.ChatScreen
import com.agenteia.assistant.ui.screens.MultitaskScreen
import com.agenteia.assistant.ui.screens.NotesScreen
import com.agenteia.assistant.ui.screens.SettingsScreen
import com.agenteia.assistant.ui.theme.AccentCyan
import com.agenteia.assistant.ui.theme.AuraAssistantTheme
import com.agenteia.assistant.ui.theme.BgDeep
import com.agenteia.assistant.ui.theme.BgSurface
import com.agenteia.assistant.ui.theme.TextSecondary

class MainActivity : ComponentActivity() {

    private val viewModel: AssistantViewModel by viewModels()
    private var pendingStartOverlayAfterPerms = false

    private val requestPermissionsLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val micGranted = results[Manifest.permission.RECORD_AUDIO] == true
        if (pendingStartOverlayAfterPerms) {
            pendingStartOverlayAfterPerms = false
            if (Settings.canDrawOverlays(this)) {
                CapriOverlayService.start(this)
                viewModel.postNotice("⚡ Capri ya está activa en tu pantalla. Di 'Oye Capri'!")
                return@registerForActivityResult
            }
        }
        if (micGranted) {
            viewModel.postNotice("Permisos activados. Ya puedes hablar con Capri.")
        } else {
            viewModel.postNotice("Permisos actualizados.")
        }
    }

    private val requestMicForVoiceLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            viewModel.onAvatarTapped()
        } else {
            viewModel.postNotice("Necesito permiso de micrófono para escucharte.")
        }
    }

    private val overlayPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        if (Settings.canDrawOverlays(this)) {
            startOverlayWithMicCheck()
        } else {
            viewModel.postNotice("Activa 'Mostrar sobre otras apps' para que Capri flote en tu pantalla.")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setContent {
            AuraAssistantTheme {
                AssistantRootScreen(
                    viewModel = viewModel,
                    onRequestAllPermissions = { requestPhonePermissions() },
                    onTapVoice = { handleVoiceTap() },
                    onToggleOverlay = { handleToggleOverlay() }
                )
            }
        }
    }

    override fun onStart() {
        super.onStart()
        isInForeground = true
    }

    override fun onStop() {
        super.onStop()
        isInForeground = false
        CapriOverlayService.pauseWakeForInAppMic(this, false)
    }

    private fun handleToggleOverlay() {
        if (CapriOverlayService.isRunning.value) {
            CapriOverlayService.stop(this)
            viewModel.postNotice("Capri flotante desactivada.")
            return
        }

        if (!Settings.canDrawOverlays(this)) {
            viewModel.postNotice("Concede 'Mostrar sobre otras apps' para Capri y vuelve atrás.")
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:$packageName")
            )
            overlayPermissionLauncher.launch(intent)
            return
        }

        startOverlayWithMicCheck()
    }

    private fun startOverlayWithMicCheck() {
        val micOk = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        if (!micOk) {
            pendingStartOverlayAfterPerms = true
            requestPhonePermissions()
            return
        }
        CapriOverlayService.start(this)
        viewModel.postNotice("⚡ Capri activa en pantalla! Vuelve al inicio y di 'Oye Capri'.")
    }

    private fun handleVoiceTap() {
        val micOk = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

        if (micOk) {
            viewModel.onAvatarTapped()
        } else {
            requestMicForVoiceLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    private fun requestPhonePermissions() {
        val perms = mutableListOf(
            Manifest.permission.RECORD_AUDIO,
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION,
            Manifest.permission.READ_CONTACTS,
            Manifest.permission.CALL_PHONE,
            Manifest.permission.SEND_SMS
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            perms.add(Manifest.permission.BLUETOOTH_CONNECT)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            perms.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        requestPermissionsLauncher.launch(perms.toTypedArray())
    }

    companion object {
        @Volatile
        var isInForeground: Boolean = false
    }
}

private data class NavTab(val label: String, val icon: ImageVector)

private val NAV_TABS = listOf(
    NavTab("Capri", Icons.Default.AutoAwesome),
    NavTab("Multitarea", Icons.Default.Bolt),
    NavTab("Notas", Icons.Default.Checklist),
    NavTab("Ajustes", Icons.Default.Settings)
)

@Composable
private fun AssistantRootScreen(
    viewModel: AssistantViewModel,
    onRequestAllPermissions: () -> Unit,
    onTapVoice: () -> Unit,
    onToggleOverlay: () -> Unit
) {
    val uiState by viewModel.uiState.collectAsState()
    val isOverlayRunning by CapriOverlayService.isRunning.collectAsState()
    var selectedTab by remember { mutableIntStateOf(0) }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(uiState.snackbarMessage) {
        val msg = uiState.snackbarMessage
        if (msg != null) {
            snackbarHostState.showSnackbar(msg)
            viewModel.consumeNotice()
        }
    }

    Scaffold(
        containerColor = BgDeep,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            NavigationBar(containerColor = BgSurface) {
                NAV_TABS.forEachIndexed { index, tab ->
                    NavigationBarItem(
                        selected = selectedTab == index,
                        onClick = { selectedTab = index },
                        icon = { Icon(imageVector = tab.icon, contentDescription = tab.label) },
                        label = { Text(tab.label) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = AccentCyan,
                            selectedTextColor = AccentCyan,
                            unselectedIconColor = TextSecondary,
                            unselectedTextColor = TextSecondary
                        )
                    )
                }
            }
        }
    ) { innerPadding ->
        val mod = Modifier
            .fillMaxSize()
            .padding(innerPadding)

        when (selectedTab) {
            0 -> ChatScreen(
                uiState = uiState,
                isOverlayRunning = isOverlayRunning,
                onToggleOverlay = onToggleOverlay,
                onSendMessage = { viewModel.sendUserMessage(it) },
                onTapAvatarOrMic = onTapVoice,
                onStopAudio = { viewModel.stopVoiceAndSpeech() },
                onSpeakMessage = { viewModel.speakMessage(it) },
                onClearChat = { viewModel.clearChat() },
                modifier = mod
            )
            1 -> MultitaskScreen(
                routines = uiState.routines,
                onRunRoutine = { routine ->
                    selectedTab = 0
                    viewModel.runRoutine(routine)
                },
                onRunQuickPrompt = { prompt ->
                    selectedTab = 0
                    viewModel.sendUserMessage(prompt)
                },
                onAddRoutine = { n, d, p -> viewModel.addCustomRoutine(n, d, p) },
                onDeleteRoutine = { viewModel.deleteCustomRoutine(it) },
                modifier = mod
            )
            2 -> NotesScreen(
                notes = uiState.notes,
                onAddNote = { t, c -> viewModel.addNoteManually(t, c) },
                onToggleNote = { viewModel.toggleNoteCompleted(it) },
                onDeleteNote = { viewModel.deleteNote(it) },
                modifier = mod
            )
            3 -> SettingsScreen(
                settings = uiState.settings,
                availableModels = uiState.availableModels,
                isOverlayRunning = isOverlayRunning,
                onToggleOverlay = onToggleOverlay,
                onUpdateSettings = { viewModel.updateSettings(it) },
                onFetchModels = { viewModel.fetchAvailableGeminiModels(it) },
                onTestVoice = { viewModel.testVoice(it) },
                onRequestPermissions = onRequestAllPermissions,
                modifier = mod
            )
        }
    }
}
