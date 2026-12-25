package com.agenteia.assistant.overlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View
import com.agenteia.assistant.data.AvatarState
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

class GlitchFloatingView(context: Context) : View(context) {

    var avatarState: AvatarState = AvatarState.IDLE
        set(value) {
            field = value
            invalidate()
        }

    var audioEnergy: Float = 0f
    var wakeStandbyActive: Boolean = true

    private var glitchBurstFrames = 0
    private var frameTick = 0f
    private var isRunning = false

    private val corePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#0A0C16")
        style = Paint.Style.FILL
    }
    private val cyanPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#00F0FF")
        style = Paint.Style.STROKE
        strokeWidth = 4f
    }
    private val redPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FF1E56")
        style = Paint.Style.STROKE
        strokeWidth = 4f
    }
    private val yellowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FCEE0A")
        style = Paint.Style.STROKE
        strokeWidth = 4f
        strokeCap = Paint.Cap.ROUND
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val scanlinePaint = Paint().apply {
        color = Color.argb(42, 0, 240, 255)
        strokeWidth = 1.5f
    }

    private val frameRunnable = object : Runnable {
        override fun run() {
            if (!isRunning) return
            frameTick += 0.08f
            if (glitchBurstFrames > 0) glitchBurstFrames--
            // Periodic random micro-glitch so Capri always feels like a live Cyberpunk glitch
            if (glitchBurstFrames == 0 && Random.nextFloat() < 0.025f) {
                glitchBurstFrames = Random.nextInt(3, 8)
            }
            invalidate()
            postDelayed(this, 33L) // ~30 fps smooth & battery-friendly
        }
    }

    fun triggerGlitchBurst(frames: Int = 18) {
        glitchBurstFrames = frames
        invalidate()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        isRunning = true
        post(frameRunnable)
    }

    override fun onDetachedFromWindow() {
        isRunning = false
        removeCallbacks(frameRunnable)
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        val cx = w / 2f
        val cy = h / 2f
        val baseR = (minOf(w, h) * 0.34f)
        val energy = audioEnergy.coerceIn(0f, 1f)

        val glitchIntensity = when {
            glitchBurstFrames > 0 -> 1f
            avatarState == AvatarState.EXECUTING_TOOL || avatarState == AvatarState.THINKING -> 0.6f
            avatarState == AvatarState.SPEAKING -> 0.35f + energy * 0.5f
            avatarState == AvatarState.LISTENING -> 0.4f + energy * 0.4f
            else -> 0.14f
        }

        val jitterX = (Random.nextFloat() - 0.5f) * 10f * glitchIntensity
        val jitterY = (Random.nextFloat() - 0.5f) * 4f * glitchIntensity

        // Outer neon pulse aura
        val pulseR = baseR * (1.18f + 0.08f * sin(frameTick) + energy * 0.25f)
        val accentHex = when (avatarState) {
            AvatarState.LISTENING -> "#00FF9C"
            AvatarState.THINKING -> "#FF2A85"
            AvatarState.EXECUTING_TOOL -> "#FCEE0A"
            AvatarState.SPEAKING -> "#00F0FF"
            AvatarState.ERROR -> "#FF1E56"
            AvatarState.IDLE -> if (wakeStandbyActive) "#00F0FF" else "#8C9BB8"
        }
        fillPaint.color = Color.parseColor(accentHex)
        fillPaint.alpha = (38 + (energy * 60).toInt()).coerceIn(20, 110)
        canvas.drawCircle(cx, cy, pulseR, fillPaint)

        // Chromatic RGB glitch ghost rings (Red right, Cyan left)
        val split = 4.5f + glitchIntensity * 7.5f
        redPaint.alpha = (145 + (glitchIntensity * 90).toInt()).coerceIn(100, 240)
        cyanPaint.alpha = (155 + (glitchIntensity * 90).toInt()).coerceIn(100, 245)
        canvas.drawCircle(cx + split + jitterX * 0.5f, cy + jitterY, baseR, redPaint)
        canvas.drawCircle(cx - split - jitterX * 0.5f, cy - jitterY, baseR, cyanPaint)

        // Dark cyber head core
        canvas.drawCircle(cx + jitterX * 0.25f, cy, baseR * 0.96f, corePaint)

        // Clip-like scanlines inside core
        val step = 7f
        var sy = cy - baseR * 0.85f
        while (sy < cy + baseR * 0.85f) {
            val dx = kotlin.math.sqrt(
                (baseR * baseR * 0.82f - (sy - cy) * (sy - cy)).coerceAtLeast(0f)
            )
            if (dx > 2f) {
                canvas.drawLine(cx - dx, sy, cx + dx, sy, scanlinePaint)
            }
            sy += step
        }

        // Glitch slice artifacts when glitching
        if (glitchIntensity > 0.35f) {
            val sliceCount = if (glitchBurstFrames > 0) 4 else 2
            for (i in 0 until sliceCount) {
                val sliceY = cy + (Random.nextFloat() - 0.5f) * baseR * 1.8f
                val sliceW = baseR * (0.45f + Random.nextFloat() * 0.9f)
                val sliceX = cx - sliceW / 2f + (Random.nextFloat() - 0.5f) * 24f
                fillPaint.color = if (i % 2 == 0) Color.parseColor("#FF1E56") else Color.parseColor("#00F0FF")
                fillPaint.alpha = Random.nextInt(120, 220)
                canvas.drawRect(sliceX, sliceY, sliceX + sliceW, sliceY + 4.5f, fillPaint)
            }
        }

        // Mischievous Cyberpunk Eyes (left Cyan, right Magenta/Red)
        val blinkWave = abs(sin(frameTick * 0.14f))
        val isBlinking = blinkWave > 0.992f
        val eyeY = cy - baseR * 0.12f
        val eyeW = baseR * 0.30f
        val eyeH = if (isBlinking) 3f else baseR * 0.22f
        val eyeOffX = baseR * 0.34f

        // Left eye (Cyan)
        fillPaint.color = Color.parseColor("#00F0FF")
        fillPaint.alpha = 255
        canvas.drawRoundRect(
            RectF(cx - eyeOffX - eyeW / 2f + jitterX * 0.3f, eyeY - eyeH / 2f, cx - eyeOffX + eyeW / 2f + jitterX * 0.3f, eyeY + eyeH / 2f),
            6f, 6f, fillPaint
        )
        // Right eye (Magenta/Red)
        fillPaint.color = Color.parseColor("#FF1E56")
        canvas.drawRoundRect(
            RectF(cx + eyeOffX - eyeW / 2f - jitterX * 0.3f, eyeY - eyeH / 2f, cx + eyeOffX + eyeW / 2f - jitterX * 0.3f, eyeY + eyeH / 2f),
            6f, 6f, fillPaint
        )

        // Animated Mouth (Lip-sync when speaking, cyber smirk when idle)
        val mouthY = cy + baseR * 0.36f
        when (avatarState) {
            AvatarState.SPEAKING -> {
                val openH = (baseR * 0.10f + energy * baseR * 0.34f).coerceIn(5f, baseR * 0.42f)
                val mouthW = baseR * 0.46f
                fillPaint.color = Color.parseColor("#FF1E56")
                fillPaint.alpha = 180
                canvas.drawOval(
                    RectF(cx - mouthW / 2f + 2f, mouthY - openH / 2f, cx + mouthW / 2f + 2f, mouthY + openH / 2f),
                    fillPaint
                )
                yellowPaint.style = Paint.Style.STROKE
                canvas.drawOval(
                    RectF(cx - mouthW / 2f, mouthY - openH / 2f, cx + mouthW / 2f, mouthY + openH / 2f),
                    yellowPaint
                )
            }
            AvatarState.LISTENING -> {
                val r = 6f + energy * 14f
                fillPaint.color = Color.parseColor("#00FF9C")
                fillPaint.alpha = 230
                canvas.drawCircle(cx, mouthY, r, fillPaint)
            }
            AvatarState.THINKING, AvatarState.EXECUTING_TOOL -> {
                val angle = frameTick * 3.5f
                val orbR = baseR * 1.15f
                fillPaint.color = Color.parseColor("#FCEE0A")
                fillPaint.alpha = 240
                for (i in 0 until 3) {
                    val rad = angle + i * (2.0 * PI / 3.0)
                    canvas.drawCircle(
                        cx + (cos(rad) * orbR).toFloat(),
                        cy + (sin(rad) * orbR).toFloat(),
                        5f,
                        fillPaint
                    )
                }
                canvas.drawLine(cx - baseR * 0.24f, mouthY, cx + baseR * 0.24f, mouthY - 4f, yellowPaint)
            }
            else -> {
                val smirk = Path().apply {
                    moveTo(cx - baseR * 0.28f, mouthY + 2f)
                    quadTo(cx + 2f, mouthY + baseR * 0.20f, cx + baseR * 0.32f, mouthY - baseR * 0.10f)
                }
                canvas.drawPath(smirk, yellowPaint)
            }
        }
    }
}
