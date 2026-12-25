package com.agenteia.assistant.overlay

import android.Manifest
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.animation.AccelerateDecelerateInterpolator
import android.webkit.WebView
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.agenteia.assistant.MainActivity
import com.agenteia.assistant.R
import com.agenteia.assistant.ai.AgentOrchestrator
import com.agenteia.assistant.ai.GeminiClient
import com.agenteia.assistant.data.AvatarState
import com.agenteia.assistant.data.AvatarStyle
import com.agenteia.assistant.data.ChatMessage
import com.agenteia.assistant.data.SettingsStore
import com.agenteia.assistant.tools.PhoneToolExecutor
import com.agenteia.assistant.ui.components.Capri3DWebViewFactory
import com.agenteia.assistant.voice.SpeechController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.text.Normalizer
import kotlin.math.abs
import kotlin.random.Random

class CapriOverlayService : Service() {

    private lateinit var windowManager: WindowManager
    private lateinit var powerManager: PowerManager
    private lateinit var settingsStore: SettingsStore
    private lateinit var orchestrator: AgentOrchestrator
    private lateinit var speechController: SpeechController
    private lateinit var voskWakeEngine: VoskWakeWordEngine

    private val mainHandler = Handler(Looper.getMainLooper())
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var avatarContainer: View? = null
    private var glitchView: GlitchFloatingView? = null
    private var capri3DWebView: WebView? = null
    private var avatarParams: WindowManager.LayoutParams? = null
    private var currentAvatarState: AvatarState = AvatarState.IDLE

    private var screenBreakView: GlitchScreenBreakView? = null
    private var isScreenBreakAttached = false

    private var hudContainer: LinearLayout? = null
    private var hudStatusText: TextView? = null
    private var hudBodyText: TextView? = null
    private var hudWakeChip: TextView? = null
    private var hudRoamChip: TextView? = null
    private var hudParams: WindowManager.LayoutParams? = null
    private var isHudAttached = false

    private var roamEnabled = true
    private var isUserDragging = false
    private var roamAnimator: ValueAnimator? = null
    private var roamLoopJob: Job? = null

    private var speechRecognizer: SpeechRecognizer? = null
    private var recognizerSessionId: Long = 0L
    private var isActiveListening = false
    private var isProcessingTurn = false
    private var inAppMicPaused = false
    private var activeBusyRetried = false
    private var announcedReadyOnce = false
    private var hudAutoHideJob: Job? = null
    private val overlayHistory = mutableListOf<ChatMessage>()

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
        settingsStore = SettingsStore(this)
        val geminiClient = GeminiClient()
        val toolExecutor = PhoneToolExecutor(this, settingsStore, geminiClient)
        orchestrator = AgentOrchestrator(geminiClient, toolExecutor)
        speechController = SpeechController(this)
        voskWakeEngine = VoskWakeWordEngine(this, serviceScope)

        startForegroundSafely()
        createFloatingAvatar()
        createHudPanel()
        observeSpeechEnergy()

        _isRunning.value = true
        scheduleOfflineWakeWord(delayMs = 300L)
        startAutonomousBehaviorLoop()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_TRIGGER_LISTEN -> {
                requestActiveCommandListening()
            }
            ACTION_PAUSE_WAKE -> {
                inAppMicPaused = true
                mainHandler.removeCallbacks(startWakeRunnable)
                voskWakeEngine.stopListening()
            }
            ACTION_RESUME_WAKE -> {
                inAppMicPaused = false
                if (!isActiveListening && !isProcessingTurn && !speechController.isSpeaking.value) {
                    scheduleOfflineWakeWord(delayMs = 450L)
                }
            }
            ACTION_REFRESH_SETTINGS -> {
                val s = settingsStore.loadSettings()
                glitchView?.wakeStandbyActive = s.wakeWordEnabled
                refreshWakeChipLabel(s.wakeWordEnabled)
                if (s.wakeWordEnabled && !inAppMicPaused && !isActiveListening && !isProcessingTurn && !speechController.isSpeaking.value) {
                    scheduleOfflineWakeWord(300L)
                } else if (!s.wakeWordEnabled) {
                    mainHandler.removeCallbacks(startWakeRunnable)
                    voskWakeEngine.stopListening()
                }
            }
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun startForegroundSafely() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Capri // Glitch en pantalla",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Mantiene a Capri activa en tu pantalla escuchando 'Oye Capri' offline"
                setShowBadge(false)
            }
            manager.createNotificationChannel(channel)
        }

        val openAppIntent = PendingIntent.getActivity(
            this,
            1,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stopIntent = PendingIntent.getService(
            this,
            2,
            Intent(this, CapriOverlayService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val talkIntent = PendingIntent.getService(
            this,
            3,
            Intent(this, CapriOverlayService::class.java).setAction(ACTION_TRIGGER_LISTEN),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val notification: Notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("Capri // Glitch activa en pantalla")
            .setContentText("Di \"Oye Capri\" o toca el holograma flotante")
            .setOngoing(true)
            .setContentIntent(openAppIntent)
            .addAction(0, "Hablar", talkIntent)
            .addAction(0, "Apagar", stopIntent)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val hasMic = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
            if (hasMic) {
                startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            } else {
                startForeground(NOTIF_ID, notification)
            }
        } else {
            startForeground(NOTIF_ID, notification)
        }
    }

    private fun setFloatingAvatarState(state: AvatarState, energy: Float? = null) {
        currentAvatarState = state
        mainHandler.post {
            glitchView?.avatarState = state
            if (energy != null) glitchView?.audioEnergy = energy
            Capri3DWebViewFactory.pushState(capri3DWebView, state, energy ?: 0f)
        }
    }

    private fun setFloatingAudioEnergy(energy: Float) {
        mainHandler.post {
            glitchView?.audioEnergy = energy
            Capri3DWebViewFactory.pushState(capri3DWebView, currentAvatarState, energy)
        }
    }

    private fun triggerAvatarGlitch(withScreenBreak: Boolean = false) {
        mainHandler.post {
            glitchView?.triggerGlitchBurst(22)
            Capri3DWebViewFactory.triggerGlitch(capri3DWebView, if (withScreenBreak) 1.35f else 0.9f)
            if (withScreenBreak) {
                playScreenBreakGlitch()
            }
        }
    }

    private fun playScreenBreakGlitch() {
        val overlayType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val view = screenBreakView ?: GlitchScreenBreakView(this).also { screenBreakView = it }
        if (!isScreenBreakAttached) {
            val fullParams = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                overlayType,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            )
            runCatching {
                windowManager.addView(view, fullParams)
                isScreenBreakAttached = true
            }
        }

        val dm = resources.displayMetrics
        val ap = avatarParams
        val cxRatio = if (ap != null && dm.widthPixels > 0) {
            (ap.x + ap.width / 2f) / dm.widthPixels.toFloat()
        } else 0.78f
        val cyRatio = if (ap != null && dm.heightPixels > 0) {
            (ap.y + ap.height / 2f) / dm.heightPixels.toFloat()
        } else 0.28f

        view.playBreakEffect(cxRatio, cyRatio) {
            if (isScreenBreakAttached) {
                runCatching { windowManager.removeView(view) }
                isScreenBreakAttached = false
            }
        }
    }

    private fun createFloatingAvatar() {
        val settings = settingsStore.loadSettings()
        val use3D = settings.avatarStyle == AvatarStyle.CAPRI_3D
        val widthPx = if (use3D) dp(156) else dp(86)
        val heightPx = if (use3D) dp(268) else dp(86)

        val overlayType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val params = WindowManager.LayoutParams(
            widthPx,
            heightPx,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = resources.displayMetrics.widthPixels - widthPx - dp(8)
            y = dp(160)
        }

        val touchTarget: View
        val rootView: View

        if (use3D) {
            val frame = FrameLayout(this)
            val webView = Capri3DWebViewFactory.create(this, mode = "overlay")
            val dragOverlay = View(this).apply { setBackgroundColor(Color.TRANSPARENT) }
            frame.addView(
                webView,
                FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
            )
            frame.addView(
                dragOverlay,
                FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
            )
            capri3DWebView = webView
            glitchView = null
            rootView = frame
            touchTarget = dragOverlay
        } else {
            val view2D = GlitchFloatingView(this).apply {
                wakeStandbyActive = settings.wakeWordEnabled
            }
            glitchView = view2D
            capri3DWebView = null
            rootView = view2D
            touchTarget = view2D
        }

        var initialX = 0
        var initialY = 0
        var touchX = 0f
        var touchY = 0f
        var downTime = 0L
        var moved = false

        touchTarget.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    isUserDragging = true
                    stopRoamingAnimation()
                    Capri3DWebViewFactory.setAction(capri3DWebView, "FLOAT")
                    initialX = params.x
                    initialY = params.y
                    touchX = event.rawX
                    touchY = event.rawY
                    downTime = System.currentTimeMillis()
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - touchX).toInt()
                    val dy = (event.rawY - touchY).toInt()
                    if (abs(dx) > 10 || abs(dy) > 10) moved = true
                    params.x = initialX + dx
                    params.y = initialY + dy
                    runCatching { windowManager.updateViewLayout(rootView, params) }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    isUserDragging = false
                    val elapsed = System.currentTimeMillis() - downTime
                    if (!moved && event.action == MotionEvent.ACTION_UP) {
                        if (elapsed >= 500L) {
                            toggleHudVisibility()
                        } else {
                            onFloatingAvatarTapped()
                        }
                    } else if (moved) {
                        // If dropped near bottom of screen, sit down playfully right there!
                        val screenH = resources.displayMetrics.heightPixels
                        if (params.y > screenH * 0.55f) {
                            Capri3DWebViewFactory.setAction(capri3DWebView, "SIT")
                        }
                    }
                    true
                }
                else -> false
            }
        }

        avatarParams = params
        avatarContainer = rootView
        runCatching { windowManager.addView(rootView, params) }
        mainHandler.postDelayed({ triggerAvatarGlitch(withScreenBreak = true) }, 450L)
    }

    private fun createHudPanel() {
        val overlayType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val widthPx = (resources.displayMetrics.widthPixels * 0.90f).toInt()
        val params = WindowManager.LayoutParams(
            widthPx,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = dp(48)
        }

        val bg = GradientDrawable().apply {
            setColor(Color.parseColor("#EB090B15"))
            cornerRadius = dp(16).toFloat()
            setStroke(dp(2), Color.parseColor("#00F0FF"))
        }

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = bg
            setPadding(dp(14), dp(12), dp(14), dp(12))
        }

        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val titleTv = TextView(this).apply {
            text = "CAPRI // GLITCH_OS"
            setTextColor(Color.parseColor("#00F0FF"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            paint.isFakeBoldText = true
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        val openAppBtn = makeChipButton("App", "#FCEE0A") {
            val i = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(i)
            hideHud()
        }
        val closeBtn = makeChipButton("✕", "#FF1E56") { hideHud() }

        headerRow.addView(titleTv)
        headerRow.addView(openAppBtn)
        headerRow.addView(closeBtn)

        val statusTv = TextView(this).apply {
            text = "⚡ Iniciando oído offline..."
            setTextColor(Color.parseColor("#FF2A85"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setPadding(0, dp(4), 0, dp(4))
        }

        val bodyTv = TextView(this).apply {
            text = "Di \"Oye Capri\" en cualquier pantalla o toca el holograma."
            setTextColor(Color.parseColor("#F4F7FF"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            maxLines = 6
            setPadding(0, dp(2), 0, dp(8))
        }

        val actionRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
        }

        val initialWake = settingsStore.loadSettings().wakeWordEnabled
        val wakeBtn = makeChipButton(if (initialWake) "Oye Capri: ON" else "Oye Capri: OFF", "#00F0FF") {
            val s = settingsStore.loadSettings()
            val next = !s.wakeWordEnabled
            settingsStore.saveSettings(s.copy(wakeWordEnabled = next))
            glitchView?.wakeStandbyActive = next
            refreshWakeChipLabel(next)
            if (next) {
                updateHud("⚡ 'Oye Capri' activado (offline)", "Di 'Oye Capri' cuando quieras.")
                scheduleOfflineWakeWord(250L)
            } else {
                mainHandler.removeCallbacks(startWakeRunnable)
                voskWakeEngine.stopListening()
                updateHud("Escucha 'Oye Capri' apagada", "Toca el holograma cuando quieras hablar con Capri.")
            }
        }
        val roamBtn = makeChipButton("Libre: ON", "#FCEE0A") {
            roamEnabled = !roamEnabled
            hudRoamChip?.text = if (roamEnabled) "Libre: ON" else "Libre: OFF"
            if (!roamEnabled) {
                stopRoamingAnimation()
                Capri3DWebViewFactory.setAction(capri3DWebView, "FLOAT")
                updateHud("Capri fijada en su lugar", "Puedes arrastrarla a donde quieras.")
            } else {
                updateHud("⚡ Capri en modo libre", "Se moverá, sentará y saludará sola por tu pantalla.")
            }
        }
        val speakBtn = makeChipButton("🎤 Hablar", "#00FF9C") { requestActiveCommandListening() }
        val muteBtn = makeChipButton("⏹", "#FF1E56") {
            speechController.stop()
            mainHandler.removeCallbacksAndMessages(null)
            stopActiveRecognizer()
            voskWakeEngine.stopListening()
            setFloatingAvatarState(AvatarState.IDLE, 0f)
            updateHud("Silenciada", "Di 'Oye Capri' o toca el holograma cuando quieras.")
            scheduleOfflineWakeWord(800L)
        }
        actionRow.addView(wakeBtn)
        actionRow.addView(roamBtn)
        actionRow.addView(speakBtn)
        actionRow.addView(muteBtn)

        container.addView(headerRow)
        container.addView(statusTv)
        container.addView(bodyTv)
        container.addView(actionRow)

        hudParams = params
        hudContainer = container
        hudStatusText = statusTv
        hudBodyText = bodyTv
        hudWakeChip = wakeBtn
        hudRoamChip = roamBtn
    }

    private fun startAutonomousBehaviorLoop() {
        roamLoopJob?.cancel()
        roamLoopJob = serviceScope.launch {
            delay(3500L)
            while (true) {
                val waitMs = Random.nextLong(6500L, 12500L)
                delay(waitMs)
                if (!roamEnabled || isUserDragging || isActiveListening || isProcessingTurn ||
                    speechController.isSpeaking.value || !powerManager.isInteractive || capri3DWebView == null
                ) {
                    continue
                }

                when (Random.nextInt(100)) {
                    in 0..44 -> {
                        // Glide / walk smoothly across the phone screen to a new spot!
                        glideCapriToRandomSpot()
                    }
                    in 45..74 -> {
                        // Sit down playfully and swing feet!
                        glideNearEdgeAndSit()
                    }
                    in 75..89 -> {
                        // Wave enthusiastically at the user!
                        Capri3DWebViewFactory.setAction(capri3DWebView, "WAVE")
                        delay(3200L)
                        if (currentAvatarState == AvatarState.IDLE && !isUserDragging) {
                            Capri3DWebViewFactory.setAction(capri3DWebView, "FLOAT")
                        }
                    }
                    else -> {
                        Capri3DWebViewFactory.setAction(capri3DWebView, "FLOAT")
                    }
                }
            }
        }
    }

    private fun glideCapriToRandomSpot() {
        val params = avatarParams ?: return
        val root = avatarContainer ?: return
        val dm = resources.displayMetrics
        val maxX = (dm.widthPixels - params.width - dp(6)).coerceAtLeast(dp(6))
        val minY = dp(110)
        val maxY = (dm.heightPixels - params.height - dp(95)).coerceAtLeast(minY + 10)

        val targetX = Random.nextInt(dp(6), maxX + 1)
        val targetY = Random.nextInt(minY, maxY + 1)
        animateOverlayTo(root, params, targetX, targetY, endAction = if (Random.nextBoolean()) "SIT" else "FLOAT")
    }

    private fun glideNearEdgeAndSit() {
        val params = avatarParams ?: return
        val root = avatarContainer ?: return
        val dm = resources.displayMetrics
        val maxX = (dm.widthPixels - params.width - dp(6)).coerceAtLeast(dp(6))
        val sitY = (dm.heightPixels - params.height - dp(105)).coerceAtLeast(dp(140))
        val targetX = if (Random.nextBoolean()) dp(10) else maxX - dp(6)
        animateOverlayTo(root, params, targetX, sitY, endAction = "SIT")
    }

    private fun animateOverlayTo(
        root: View,
        params: WindowManager.LayoutParams,
        targetX: Int,
        targetY: Int,
        endAction: String
    ) {
        stopRoamingAnimation()
        val startX = params.x
        val startY = params.y
        val dx = targetX - startX
        val dy = targetY - startY
        val dist = kotlin.math.hypot(dx.toDouble(), dy.toDouble())
        if (dist < dp(24)) {
            Capri3DWebViewFactory.setAction(capri3DWebView, endAction)
            return
        }

        val walkAction = if (dx < 0) "WALK_LEFT" else "WALK_RIGHT"
        Capri3DWebViewFactory.setAction(capri3DWebView, walkAction)

        val durationMs = (dist * 3.8).toLong().coerceIn(1400L, 3400L)
        roamAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = durationMs
            interpolator = AccelerateDecelerateInterpolator()
            addUpdateListener { anim ->
                if (isUserDragging || isActiveListening || isProcessingTurn) {
                    cancel()
                    return@addUpdateListener
                }
                val f = anim.animatedValue as Float
                params.x = (startX + dx * f).toInt()
                params.y = (startY + dy * f).toInt()
                runCatching { windowManager.updateViewLayout(root, params) }
            }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    if (currentAvatarState == AvatarState.IDLE && !isUserDragging) {
                        Capri3DWebViewFactory.setAction(capri3DWebView, endAction)
                    }
                }
            })
            start()
        }
    }

    private fun stopRoamingAnimation() {
        roamAnimator?.cancel()
        roamAnimator = null
    }

    private fun refreshWakeChipLabel(enabled: Boolean) {
        mainHandler.post {
            hudWakeChip?.text = if (enabled) "Oye Capri: ON" else "Oye Capri: OFF"
        }
    }

    private fun makeChipButton(label: String, colorHex: String, onClick: () -> Unit): TextView {
        val bg = GradientDrawable().apply {
            setColor(Color.parseColor("#1A1F36"))
            cornerRadius = dp(10).toFloat()
            setStroke(dp(1), Color.parseColor(colorHex))
        }
        return TextView(this).apply {
            text = label
            setTextColor(Color.parseColor(colorHex))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            paint.isFakeBoldText = true
            background = bg
            setPadding(dp(9), dp(5), dp(9), dp(5))
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginStart = dp(6) }
            layoutParams = lp
            setOnClickListener { onClick() }
        }
    }

    private fun showHud() {
        hudAutoHideJob?.cancel()
        val view = hudContainer ?: return
        val params = hudParams ?: return
        if (!isHudAttached) {
            runCatching {
                windowManager.addView(view, params)
                isHudAttached = true
            }
        }
    }

    private fun hideHud() {
        hudAutoHideJob?.cancel()
        val view = hudContainer ?: return
        if (isHudAttached) {
            runCatching { windowManager.removeView(view) }
            isHudAttached = false
        }
    }

    private fun toggleHudVisibility() {
        if (isHudAttached) hideHud() else showHud()
    }

    private fun updateHud(status: String, body: String) {
        mainHandler.post {
            hudStatusText?.text = status
            hudBodyText?.text = body
        }
    }

    private fun scheduleHudAutoHide(delayMs: Long = 6000L) {
        hudAutoHideJob?.cancel()
        hudAutoHideJob = serviceScope.launch {
            delay(delayMs)
            if (!isProcessingTurn && !isActiveListening && !speechController.isSpeaking.value) {
                hideHud()
            }
        }
    }

    private fun observeSpeechEnergy() {
        serviceScope.launch {
            speechController.speechEnergy.collect { energy ->
                if (speechController.isSpeaking.value) {
                    setFloatingAvatarState(AvatarState.SPEAKING, energy)
                }
            }
        }
    }

    private fun onFloatingAvatarTapped() {
        triggerAvatarGlitch(withScreenBreak = true)
        when {
            speechController.isSpeaking.value -> {
                speechController.stop()
                setFloatingAvatarState(AvatarState.IDLE, 0f)
                requestActiveCommandListening()
            }
            isActiveListening -> {
                mainHandler.removeCallbacks(startActiveRunnable)
                stopActiveRecognizer()
                setFloatingAvatarState(AvatarState.IDLE, 0f)
                updateHud("En espera", "Di 'Oye Capri' o tócame para hablar.")
                scheduleOfflineWakeWord(600L)
            }
            !isProcessingTurn -> {
                requestActiveCommandListening()
            }
        }
    }

    private fun hasMicPermission(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun scheduleOfflineWakeWord(delayMs: Long) {
        mainHandler.removeCallbacks(startWakeRunnable)
        mainHandler.postDelayed(startWakeRunnable, delayMs)
    }

    private val startWakeRunnable = Runnable {
        val settings = settingsStore.loadSettings()
        glitchView?.wakeStandbyActive = settings.wakeWordEnabled
        if (!settings.wakeWordEnabled || inAppMicPaused) return@Runnable
        if (isProcessingTurn || isActiveListening || speechController.isSpeaking.value) return@Runnable
        if (!powerManager.isInteractive) {
            scheduleOfflineWakeWord(3500L)
            return@Runnable
        }
        if (!hasMicPermission()) return@Runnable

        voskWakeEngine.start(
            onStatus = { status ->
                if (!announcedReadyOnce) {
                    showHud()
                    updateHud("⚡ $status", "Preparando detección instantánea de 'Oye Capri'...")
                }
            },
            onWakeWordDetected = {
                mainHandler.post {
                    if (!isProcessingTurn && !isActiveListening) {
                        greetAndThenListenForCommand()
                    }
                }
            },
            onFailure = { err ->
                mainHandler.post {
                    showHud()
                    updateHud("⚠ Oído offline pausado", "$err — Toca mi holograma para hablar.")
                    scheduleHudAutoHide(5000L)
                }
            }
        )

        if (!announcedReadyOnce) {
            announcedReadyOnce = true
            mainHandler.postDelayed({
                if (!isActiveListening && !isProcessingTurn && !speechController.isSpeaking.value) {
                    showHud()
                    updateHud("⚡ CAPRI ACTIVA — DI 'OYE CAPRI'", "Oído offline listo. Prueba decir 'Oye Capri' ahora.")
                    scheduleHudAutoHide(3500L)
                }
            }, 1400L)
        }
    }

    private val startActiveRunnable = Runnable {
        startActiveSpeechRecognizer()
    }

    private fun requestActiveCommandListening(releaseDelayMs: Long = 220L) {
        if (!hasMicPermission()) {
            showHud()
            updateHud("Falta permiso de micrófono", "Abre Capri → Ajustes y concede el permiso de micrófono.")
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            showHud()
            updateHud("Sin reconocimiento de voz", "Activa el servicio de voz de Google en el teléfono.")
            return
        }

        mainHandler.removeCallbacks(startWakeRunnable)
        mainHandler.removeCallbacks(startActiveRunnable)
        stopRoamingAnimation()
        voskWakeEngine.stopListening()
        speechController.stop()
        stopActiveRecognizer()

        activeBusyRetried = false
        triggerAvatarGlitch(withScreenBreak = false)
        setFloatingAvatarState(AvatarState.LISTENING, 0f)
        showHud()
        updateHud("⚡ CAPRI ACTIVA — HABLA AHORA", "Te escucho...")

        mainHandler.postDelayed(startActiveRunnable, releaseDelayMs)
    }

    private fun greetAndThenListenForCommand() {
        val settings = settingsStore.loadSettings()
        val greeting = CapriLocalBehaviors.randomWakeGreeting(settings.userName)

        mainHandler.removeCallbacks(startWakeRunnable)
        mainHandler.removeCallbacks(startActiveRunnable)
        stopRoamingAnimation()
        voskWakeEngine.stopListening()
        stopActiveRecognizer()

        triggerAvatarGlitch(withScreenBreak = true)
        setFloatingAvatarState(AvatarState.THINKING, 0f)
        showHud()
        updateHud("⚡ CAPRI ACTIVÁNDOSE...", "")

        speechController.speak(
            text = greeting,
            displayText = greeting,
            settings = settings,
            allowCache = true,
            onAudioStarted = {
                setFloatingAvatarState(AvatarState.SPEAKING, 0.4f)
                updateHud("⚡ CAPRI EN LÍNEA", "")
            },
            onTextRevealed = { partial ->
                updateHud("⚡ CAPRI EN LÍNEA", partial)
            },
            onStatusNotice = {},
            onCompleted = {
                setFloatingAudioEnergy(0f)
                requestActiveCommandListening(releaseDelayMs = 200L)
            }
        )
    }

    private fun startActiveSpeechRecognizer() {
        voskWakeEngine.stopListening()
        stopActiveRecognizer()
        val sessionId = ++recognizerSessionId
        isActiveListening = true

        val sr = runCatching { SpeechRecognizer.createSpeechRecognizer(this) }.getOrNull()
        if (sr == null) {
            isActiveListening = false
            scheduleOfflineWakeWord(800L)
            return
        }
        speechRecognizer = sr

        sr.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) = Unit
            override fun onBeginningOfSpeech() = Unit
            override fun onBufferReceived(buffer: ByteArray?) = Unit

            override fun onEndOfSpeech() {
                if (sessionId != recognizerSessionId) return
                setFloatingAudioEnergy(0f)
            }

            override fun onRmsChanged(rmsdB: Float) {
                if (sessionId != recognizerSessionId) return
                setFloatingAudioEnergy(((rmsdB + 2f) / 12f).coerceIn(0f, 1f))
            }

            override fun onPartialResults(partialResults: Bundle?) {
                if (sessionId != recognizerSessionId) return
                val text = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()?.trim().orEmpty()
                if (text.isNotEmpty()) {
                    updateHud("⚡ ESCUCHANDO...", "\"$text\"")
                }
            }

            override fun onResults(results: Bundle?) {
                if (sessionId != recognizerSessionId) return
                val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()?.trim().orEmpty()
                stopActiveRecognizer()

                if (text.isNotBlank()) {
                    val cleaned = stripLeadingWakeWord(text)
                    executeCommand(cleaned.ifBlank { text })
                } else {
                    glitchView?.avatarState = AvatarState.IDLE
                    updateHud("No escuché ninguna orden", "Di 'Oye Capri' o toca el holograma.")
                    scheduleHudAutoHide(3500L)
                    scheduleOfflineWakeWord(600L)
                }
            }

            override fun onError(error: Int) {
                if (sessionId != recognizerSessionId) return
                stopActiveRecognizer()

                if ((error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY || error == SpeechRecognizer.ERROR_AUDIO) && !activeBusyRetried) {
                    activeBusyRetried = true
                    updateHud("⚡ REINTENTANDO MICRÓFONO...", "Un segundo...")
                    mainHandler.postDelayed(startActiveRunnable, 550L)
                    return
                }

                glitchView?.avatarState = AvatarState.IDLE
                val msg = when (error) {
                    SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT ->
                        "No te escuché a tiempo. Di 'Oye Capri' de nuevo."
                    SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
                        "Sin conexión de red para transcribir tu orden."
                    else -> "Micrófono ocupado ($error). Toca mi holograma."
                }
                if (error != SpeechRecognizer.ERROR_CLIENT) {
                    updateHud("⚠ $msg", "Vuelvo a esperar 'Oye Capri'.")
                    scheduleHudAutoHide(4000L)
                }
                scheduleOfflineWakeWord(700L)
            }

            override fun onEvent(eventType: Int, params: Bundle?) = Unit
        })

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "es-ES")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 1200L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 950L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 700L)
        }
        runCatching { sr.startListening(intent) }.onFailure {
            stopActiveRecognizer()
            scheduleOfflineWakeWord(1000L)
        }
    }

    private fun stopActiveRecognizer() {
        recognizerSessionId++
        isActiveListening = false
        glitchView?.audioEnergy = 0f
        val sr = speechRecognizer
        speechRecognizer = null
        if (sr != null) {
            runCatching {
                sr.setRecognitionListener(null)
                sr.cancel()
                sr.destroy()
            }
        }
    }

    private fun executeCommand(command: String) {
        if (isProcessingTurn) return
        isProcessingTurn = true
        mainHandler.removeCallbacks(startWakeRunnable)
        mainHandler.removeCallbacks(startActiveRunnable)
        stopRoamingAnimation()
        voskWakeEngine.stopListening()
        stopActiveRecognizer()
        speechController.stop()

        val settings = settingsStore.loadSettings()

        // Instant in-character "Find My Phone" fast-path (no GPS + 2 flash blinks + screen-break glitch!)
        if (CapriLocalBehaviors.isFindPhoneQuery(command)) {
            val reply = CapriLocalBehaviors.randomFindPhoneReply(settings.userName)
            triggerAvatarGlitch(withScreenBreak = true)
            showHud()
            updateHud("⚡ LOCALIZANDO...", "")
            serviceScope.launch {
                CapriLocalBehaviors.blinkFlashlightBeacon(this@CapriOverlayService)
            }
            isProcessingTurn = false
            speechController.speak(
                text = reply,
                displayText = reply,
                settings = settings,
                allowCache = true,
                onAudioStarted = {
                    setFloatingAvatarState(AvatarState.SPEAKING, 0.5f)
                    updateHud("⚡ ¡AQUÍ ESTOY!", "")
                },
                onTextRevealed = { partial ->
                    updateHud("⚡ ¡AQUÍ ESTOY!", partial)
                },
                onStatusNotice = {},
                onCompleted = {
                    setFloatingAvatarState(AvatarState.IDLE, 0f)
                    scheduleHudAutoHide(6000L)
                    scheduleOfflineWakeWord(450L)
                }
            )
            return
        }

        setFloatingAvatarState(AvatarState.THINKING, 0f)
        triggerAvatarGlitch(withScreenBreak = false)
        showHud()
        updateHud("⚡ PROCESANDO // \"$command\"", "")

        serviceScope.launch {
            try {
                val result = orchestrator.runTurn(
                    userMessage = command,
                    history = overlayHistory.toList(),
                    settings = settings,
                    onToolStarted = { label ->
                        setFloatingAvatarState(AvatarState.EXECUTING_TOOL, 0f)
                        triggerAvatarGlitch(withScreenBreak = true)
                        updateHud("⚡ $label", "")
                    },
                    onToolCompleted = { _ -> },
                    onModelAutoResolved = { resolved, _ ->
                        settingsStore.saveSettings(settings.copy(geminiModel = resolved))
                    }
                )

                overlayHistory.add(ChatMessage(isUser = true, text = command))
                overlayHistory.add(ChatMessage(isUser = false, text = result.replyText))
                while (overlayHistory.size > 12) overlayHistory.removeAt(0)

                val toolsBadge = if (result.toolRecords.isNotEmpty()) {
                    "✓ " + result.toolRecords.joinToString(" • ") { it.summary }
                } else {
                    "🔊 CAPRI HABLANDO"
                }

                if (settings.autoSpeak) {
                    updateHud("⚡ SINTETIZANDO VOZ...", "")
                    speechController.speak(
                        text = result.spokenText,
                        displayText = result.replyText,
                        settings = settings,
                        onAudioStarted = {
                            isProcessingTurn = false
                            setFloatingAvatarState(AvatarState.SPEAKING, 0.4f)
                            updateHud(toolsBadge, "")
                        },
                        onTextRevealed = { partial ->
                            updateHud(toolsBadge, partial)
                        },
                        onStatusNotice = { notice ->
                            updateHud("⚠ $notice", "")
                        },
                        onCompleted = {
                            isProcessingTurn = false
                            setFloatingAvatarState(AvatarState.IDLE, 0f)
                            updateHud(toolsBadge, result.replyText)
                            scheduleHudAutoHide(6000L)
                            scheduleOfflineWakeWord(450L)
                        }
                    )
                } else {
                    isProcessingTurn = false
                    updateHud(toolsBadge, result.replyText)
                    setFloatingAvatarState(AvatarState.IDLE, 0f)
                    scheduleHudAutoHide(6500L)
                    scheduleOfflineWakeWord(450L)
                }
            } catch (e: Exception) {
                isProcessingTurn = false
                setFloatingAvatarState(AvatarState.ERROR, 0f)
                triggerAvatarGlitch(withScreenBreak = false)
                updateHud("⚠ GLITCH DE CONEXIÓN", e.message ?: "Error al responder.")
                scheduleHudAutoHide(8000L)
                scheduleOfflineWakeWord(900L)
            }
        }
    }

    private fun stripLeadingWakeWord(raw: String): String {
        val norm = Normalizer.normalize(raw.lowercase(), Normalizer.Form.NFD)
            .replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
            .replace(Regex("[^a-z0-9 ]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        val prefixes = listOf("oye capri", "hey capri", "hola capri", "ok capri", "oye capricornio", "capri")
        for (p in prefixes) {
            if (norm.startsWith(p)) {
                return norm.removePrefix(p).trim()
            }
        }
        return raw.trim()
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    override fun onDestroy() {
        _isRunning.value = false
        roamLoopJob?.cancel()
        stopRoamingAnimation()
        mainHandler.removeCallbacksAndMessages(null)
        voskWakeEngine.release()
        stopActiveRecognizer()
        speechController.release()
        hideHud()
        if (isScreenBreakAttached) {
            screenBreakView?.let { v -> runCatching { windowManager.removeView(v) } }
            isScreenBreakAttached = false
        }
        screenBreakView = null
        avatarContainer?.let { v -> runCatching { windowManager.removeView(v) } }
        avatarContainer = null
        capri3DWebView?.destroy()
        capri3DWebView = null
        glitchView = null
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL_ID = "capri_overlay_channel"
        private const val NOTIF_ID = 42077

        const val ACTION_STOP = "com.agenteia.assistant.overlay.STOP"
        const val ACTION_TRIGGER_LISTEN = "com.agenteia.assistant.overlay.LISTEN"
        const val ACTION_REFRESH_SETTINGS = "com.agenteia.assistant.overlay.REFRESH"
        const val ACTION_PAUSE_WAKE = "com.agenteia.assistant.overlay.PAUSE_WAKE"
        const val ACTION_RESUME_WAKE = "com.agenteia.assistant.overlay.RESUME_WAKE"

        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

        fun start(context: Context) {
            val intent = Intent(context, CapriOverlayService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, CapriOverlayService::class.java))
        }

        fun notifySettingsChanged(context: Context) {
            if (!_isRunning.value) return
            val intent = Intent(context, CapriOverlayService::class.java)
                .setAction(ACTION_REFRESH_SETTINGS)
            context.startService(intent)
        }

        fun pauseWakeForInAppMic(context: Context, paused: Boolean) {
            if (!_isRunning.value) return
            val action = if (paused) ACTION_PAUSE_WAKE else ACTION_RESUME_WAKE
            val intent = Intent(context, CapriOverlayService::class.java).setAction(action)
            context.startService(intent)
        }
    }
}
