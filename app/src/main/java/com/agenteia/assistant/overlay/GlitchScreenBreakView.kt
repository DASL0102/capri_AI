package com.agenteia.assistant.overlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.view.View
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/**
 * Full-screen non-touchable Cyberpunk "Screen-Break Glitch" FX layer.
 * Flashes cracked neon glass spiderweb fractures, horizontal RGB tear bars, and Blackwall
 * static edges across the phone screen whenever Capri wakes up or executes a phone action.
 */
class GlitchScreenBreakView(context: Context) : View(context) {

    private var originXRatio = 0.78f
    private var originYRatio = 0.28f
    private var progress = 1f // 0..1 (1 = finished)
    private var isAnimating = false
    private var onFinishedCallback: (() -> Unit)? = null

    private val crackCyan = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#00F0FF")
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val crackRed = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FF1E56")
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val crackWhite = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val barPaint = Paint().apply {
        style = Paint.Style.FILL
    }

    private data class CrackBranch(val angle: Float, val segments: List<Pair<Float, Float>>)
    private var branches: List<CrackBranch> = emptyList()

    private val tickRunnable = object : Runnable {
        override fun run() {
            if (!isAnimating) return
            progress += 0.055f
            if (progress >= 1f) {
                isAnimating = false
                progress = 1f
                invalidate()
                val cb = onFinishedCallback
                onFinishedCallback = null
                cb?.invoke()
                return
            }
            invalidate()
            postDelayed(this, 28L)
        }
    }

    fun playBreakEffect(
        epicenterXRatio: Float,
        epicenterYRatio: Float,
        onFinished: () -> Unit
    ) {
        originXRatio = epicenterXRatio.coerceIn(0.1f, 0.9f)
        originYRatio = epicenterYRatio.coerceIn(0.1f, 0.9f)
        onFinishedCallback = onFinished
        progress = 0f
        generateCrackGeometry()
        isAnimating = true
        removeCallbacks(tickRunnable)
        post(tickRunnable)
    }

    private fun generateCrackGeometry() {
        val count = 11
        branches = List(count) { i ->
            val baseAngle = (i.toFloat() / count) * (2f * PI.toFloat()) + (Random.nextFloat() - 0.5f) * 0.28f
            val segs = List(5) { s ->
                val distFrac = 0.08f + s * (0.12f + Random.nextFloat() * 0.06f)
                val jitter = (Random.nextFloat() - 0.5f) * 0.35f
                distFrac to (baseAngle + jitter)
            }
            CrackBranch(baseAngle, segs)
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (!isAnimating || progress >= 1f) return

        val w = width.toFloat()
        val h = height.toFloat()
        val maxDiag = kotlin.math.hypot(w.toDouble(), h.toDouble()).toFloat()
        val cx = w * originXRatio
        val cy = h * originYRatio

        // Fast impact rise, smooth fade out
        val fade = if (progress < 0.25f) (progress / 0.25f) else (1f - (progress - 0.25f) / 0.75f).coerceIn(0f, 1f)
        val alphaInt = (fade * 235).toInt().coerceIn(0, 255)
        val reach = (progress * 1.9f).coerceIn(0.15f, 1f)

        // Subtle Cyberpunk edge vignette flash
        barPaint.color = Color.argb((fade * 48).toInt(), 255, 30, 86)
        canvas.drawRect(0f, 0f, w, 14f, barPaint)
        canvas.drawRect(0f, h - 14f, w, h, barPaint)

        // Horizontal RGB screen-tear glitch strips
        val stripCount = 9
        for (i in 0 until stripCount) {
            val y = Random.nextFloat() * h
            val sh = 4f + Random.nextFloat() * 18f
            val sw = w * (0.25f + Random.nextFloat() * 0.75f)
            val sx = (Random.nextFloat() - 0.15f) * w * 0.35f
            barPaint.color = when (i % 3) {
                0 -> Color.argb((alphaInt * 0.65f).toInt(), 0, 240, 255)
                1 -> Color.argb((alphaInt * 0.70f).toInt(), 255, 30, 86)
                else -> Color.argb((alphaInt * 0.55f).toInt(), 252, 238, 10)
            }
            canvas.drawRect(sx, y, sx + sw, y + sh, barPaint)
        }

        // Cracked screen glass spiderweb radiating from Capri's position!
        crackCyan.alpha = alphaInt
        crackRed.alpha = (alphaInt * 0.85f).toInt()
        crackWhite.alpha = (alphaInt * 0.75f).toInt()
        crackCyan.strokeWidth = 3.5f
        crackRed.strokeWidth = 3.0f
        crackWhite.strokeWidth = 1.6f

        for (branch in branches) {
            val pathMain = Path().apply { moveTo(cx, cy) }
            val pathRed = Path().apply { moveTo(cx + 6f, cy + 2f) }
            val pathCyan = Path().apply { moveTo(cx - 6f, cy - 2f) }

            for ((distFrac, ang) in branch.segments) {
                val r = distFrac * maxDiag * reach
                val px = cx + cos(ang) * r
                val py = cy + sin(ang) * r
                pathMain.lineTo(px, py)
                pathRed.lineTo(px + 6f, py + 2f)
                pathCyan.lineTo(px - 6f, py - 2f)
            }
            canvas.drawPath(pathRed, crackRed)
            canvas.drawPath(pathCyan, crackCyan)
            canvas.drawPath(pathMain, crackWhite)
        }

        // Concentric shatter impact ring around epicenter
        val ringR = maxDiag * 0.08f * reach
        canvas.drawCircle(cx, cy, ringR, crackCyan)
        canvas.drawCircle(cx + 4f, cy, ringR * 0.65f, crackRed)
    }

    override fun onDetachedFromWindow() {
        isAnimating = false
        removeCallbacks(tickRunnable)
        super.onDetachedFromWindow()
    }
}
