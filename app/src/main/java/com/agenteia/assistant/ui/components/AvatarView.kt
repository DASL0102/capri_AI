package com.agenteia.assistant.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.viewinterop.AndroidView
import android.webkit.WebView
import kotlin.random.Random
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.agenteia.assistant.data.AvatarState
import com.agenteia.assistant.data.AvatarStyle
import com.agenteia.assistant.ui.theme.AccentAmber
import com.agenteia.assistant.ui.theme.AccentCyan
import com.agenteia.assistant.ui.theme.AccentEmerald
import com.agenteia.assistant.ui.theme.AccentRose
import com.agenteia.assistant.ui.theme.AccentViolet
import com.agenteia.assistant.ui.theme.BgCard
import com.agenteia.assistant.ui.theme.TextPrimary
import com.agenteia.assistant.ui.theme.TextSecondary
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun InteractiveAvatarPanel(
    assistantName: String,
    style: AvatarStyle,
    state: AvatarState,
    audioEnergy: Float,
    statusSubtitle: String,
    compact: Boolean = false,
    onTapAvatar: () -> Unit,
    modifier: Modifier = Modifier
) {
    val avatarSize: Dp = if (compact) 112.dp else 172.dp

    val infinite = rememberInfiniteTransition(label = "avatar_loop")
    val breath by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(2600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "breath"
    )
    val orbitAngle by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(3200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "orbit"
    )

    // Natural eye blinking + periodic Cyberpunk glitch pulse
    var blinkAmount by remember { mutableFloatStateOf(0f) }
    var glitchSeed by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(3100L)
            blinkAmount = 1f
            delay(130L)
            blinkAmount = 0f
            delay(140L)
        }
    }
    LaunchedEffect(style, state) {
        if (style == AvatarStyle.CAPRI_GLITCH) {
            while (true) {
                glitchSeed++
                delay(if (state == AvatarState.IDLE) 180L else 65L)
            }
        }
    }

    val smoothEnergy by animateFloatAsState(
        targetValue = audioEnergy.coerceIn(0f, 1f),
        animationSpec = tween(75),
        label = "energy"
    )
    val smoothBlink by animateFloatAsState(
        targetValue = blinkAmount,
        animationSpec = tween(90),
        label = "blink"
    )

    val accentColor = when (state) {
        AvatarState.IDLE -> AccentCyan
        AvatarState.LISTENING -> AccentEmerald
        AvatarState.THINKING -> AccentViolet
        AvatarState.EXECUTING_TOOL -> AccentAmber
        AvatarState.SPEAKING -> AccentCyan
        AvatarState.ERROR -> AccentRose
    }

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        if (style == AvatarStyle.CAPRI_3D) {
            val height3D: Dp = if (compact) 150.dp else 258.dp
            val width3D: Dp = if (compact) 115.dp else 196.dp
            var webViewRef by remember { mutableStateOf<WebView?>(null) }

            LaunchedEffect(state, smoothEnergy, webViewRef) {
                Capri3DWebViewFactory.pushState(webViewRef, state, smoothEnergy)
            }

            DisposableEffect(Unit) {
                onDispose {
                    webViewRef?.destroy()
                    webViewRef = null
                }
            }

            Box(
                modifier = Modifier
                    .width(width3D)
                    .height(height3D),
                contentAlignment = Alignment.Center
            ) {
                AndroidView(
                    factory = { ctx ->
                        Capri3DWebViewFactory.create(ctx, mode = "app").also { webViewRef = it }
                    },
                    modifier = Modifier.fillMaxSize()
                )
            }
        } else {
            Box(
                modifier = Modifier
                    .size(avatarSize)
                    .clip(CircleShape)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onTapAvatar
                    ),
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val center = Offset(size.width / 2f, size.height / 2f)
                    val baseRadius = size.minDimension * 0.34f

                    drawAuraRings(
                        center = center,
                        baseRadius = baseRadius,
                        accent = accentColor,
                        state = state,
                        breath = breath,
                        energy = smoothEnergy,
                        orbitAngle = orbitAngle
                    )

                    when (style) {
                        AvatarStyle.CAPRI_3D, AvatarStyle.CAPRI_GLITCH -> drawCapriGlitch(
                            center = center,
                            radius = baseRadius,
                            accent = accentColor,
                            state = state,
                            breath = breath,
                            energy = smoothEnergy,
                            blink = smoothBlink,
                            orbitAngle = orbitAngle,
                            glitchSeed = glitchSeed
                        )
                        AvatarStyle.AURA_HOLO -> drawAuraHumanoid(
                            center = center,
                            radius = baseRadius,
                            accent = accentColor,
                            state = state,
                            breath = breath,
                            energy = smoothEnergy,
                            blink = smoothBlink,
                            orbitAngle = orbitAngle
                        )
                        AvatarStyle.LUMI_BOT -> drawLumiBot(
                            center = center,
                            radius = baseRadius,
                            accent = accentColor,
                            state = state,
                            breath = breath,
                            energy = smoothEnergy,
                            blink = smoothBlink,
                            orbitAngle = orbitAngle
                        )
                        AvatarStyle.NOVA_ORB -> drawNovaOrb(
                            center = center,
                            radius = baseRadius,
                            accent = accentColor,
                            state = state,
                            breath = breath,
                            energy = smoothEnergy,
                            orbitAngle = orbitAngle
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .background(BgCard.copy(alpha = 0.92f))
                .clickable(onClick = onTapAvatar)
                .padding(horizontal = 14.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(accentColor)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = if (statusSubtitle.isNotBlank()) statusSubtitle else defaultStatusLabel(assistantName, state),
                color = if (state == AvatarState.IDLE) TextSecondary else TextPrimary,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

private fun defaultStatusLabel(name: String, state: AvatarState): String = when (state) {
    AvatarState.IDLE -> "$name // GLITCH ONLINE • Toca para hablar"
    AvatarState.LISTENING -> "⚡ Escuchando tu voz, choom..."
    AvatarState.THINKING -> "$name hackeando respuesta..."
    AvatarState.EXECUTING_TOOL -> "⚡ Ejecutando tarea en el teléfono..."
    AvatarState.SPEAKING -> "$name hablando • Toca para interrumpir"
    AvatarState.ERROR -> "⚠ Glitch de conexión • Revisa Ajustes"
}

private fun DrawScope.drawCapriGlitch(
    center: Offset,
    radius: Float,
    accent: Color,
    state: AvatarState,
    breath: Float,
    energy: Float,
    blink: Float,
    orbitAngle: Float,
    glitchSeed: Int
) {
    val rng = Random(glitchSeed)
    val glitchBoost = when (state) {
        AvatarState.SPEAKING -> 0.45f + energy * 0.55f
        AvatarState.LISTENING -> 0.35f + energy * 0.5f
        AvatarState.THINKING, AvatarState.EXECUTING_TOOL -> 0.7f
        AvatarState.ERROR -> 1f
        AvatarState.IDLE -> if (rng.nextFloat() < 0.25f) 0.55f else 0.14f
    }

    val jitterX = (rng.nextFloat() - 0.5f) * 14f * glitchBoost
    val jitterY = (rng.nextFloat() - 0.5f) * 5f * glitchBoost
    val floatY = (breath - 0.5f) * 5f
    val headCenter = Offset(center.x + jitterX * 0.3f, center.y + floatY)

    // Chromatic aberration RGB ghost halos (Blackwall Crimson + Neon Cyan)
    val split = 5f + glitchBoost * 9f
    drawCircle(
        color = AccentRose.copy(alpha = 0.65f + glitchBoost * 0.25f),
        radius = radius * 1.03f,
        center = Offset(headCenter.x + split, headCenter.y + jitterY),
        style = Stroke(width = 4.2f)
    )
    drawCircle(
        color = AccentCyan.copy(alpha = 0.70f + glitchBoost * 0.25f),
        radius = radius * 1.03f,
        center = Offset(headCenter.x - split, headCenter.y - jitterY),
        style = Stroke(width = 4.2f)
    )

    // Pitch dark hologram head
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(Color(0xFF15192E), Color(0xFF070810)),
            center = headCenter,
            radius = radius
        ),
        radius = radius,
        center = headCenter
    )

    // CRT Scanlines across hologram
    var sy = headCenter.y - radius * 0.85f
    while (sy < headCenter.y + radius * 0.85f) {
        val dy = sy - headCenter.y
        val halfW = kotlin.math.sqrt((radius * radius * 0.86f - dy * dy).coerceAtLeast(0f))
        if (halfW > 4f) {
            drawLine(
                color = AccentCyan.copy(alpha = 0.13f),
                start = Offset(headCenter.x - halfW, sy),
                end = Offset(headCenter.x + halfW, sy),
                strokeWidth = 1.5f
            )
        }
        sy += 8f
    }

    // Random Cyberpunk Glitch Slices
    val sliceCount = if (glitchBoost > 0.4f) 5 else 2
    for (i in 0 until sliceCount) {
        val sliceY = headCenter.y + (rng.nextFloat() - 0.5f) * radius * 1.9f
        val sliceW = radius * (0.4f + rng.nextFloat() * 1.1f)
        val sliceX = headCenter.x - sliceW / 2f + (rng.nextFloat() - 0.5f) * 32f
        val sliceColor = when (i % 3) {
            0 -> AccentRose
            1 -> AccentCyan
            else -> AccentAmber
        }
        drawRect(
            color = sliceColor.copy(alpha = 0.35f + rng.nextFloat() * 0.45f),
            topLeft = Offset(sliceX, sliceY),
            size = Size(sliceW, 3.5f + rng.nextFloat() * 3f)
        )
    }

    // Asymmetric Neon Cyberpunk Eyes (Left Cyan, Right Blackwall Crimson)
    val eyeOffsetX = radius * 0.34f
    val eyeY = headCenter.y - radius * 0.12f
    val eyeW = radius * 0.28f
    val eyeH = (radius * 0.22f) * (1f - blink * 0.88f)
    val gazeX = when (state) {
        AvatarState.THINKING, AvatarState.EXECUTING_TOOL -> sin(orbitAngle * PI / 180.0).toFloat() * radius * 0.10f
        else -> 0f
    }

    // Left eye (Cyan) + angled mischievous brow
    drawRoundRect(
        color = AccentCyan,
        topLeft = Offset(headCenter.x - eyeOffsetX - eyeW / 2f + gazeX + jitterX * 0.2f, eyeY - eyeH / 2f),
        size = Size(eyeW, eyeH.coerceAtLeast(3f)),
        cornerRadius = CornerRadius(6f, 6f)
    )
    drawLine(
        color = AccentCyan,
        start = Offset(headCenter.x - eyeOffsetX - eyeW * 0.55f, eyeY - radius * 0.24f),
        end = Offset(headCenter.x - eyeOffsetX + eyeW * 0.55f, eyeY - radius * 0.16f),
        strokeWidth = 3.2f,
        cap = StrokeCap.Round
    )

    // Right eye (Magenta/Crimson) + angled mischievous brow
    drawRoundRect(
        color = AccentRose,
        topLeft = Offset(headCenter.x + eyeOffsetX - eyeW / 2f + gazeX - jitterX * 0.2f, eyeY - eyeH / 2f),
        size = Size(eyeW, eyeH.coerceAtLeast(3f)),
        cornerRadius = CornerRadius(6f, 6f)
    )
    drawLine(
        color = AccentRose,
        start = Offset(headCenter.x + eyeOffsetX - eyeW * 0.55f, eyeY - radius * 0.16f),
        end = Offset(headCenter.x + eyeOffsetX + eyeW * 0.55f, eyeY - radius * 0.24f),
        strokeWidth = 3.2f,
        cap = StrokeCap.Round
    )

    // Animated Lip-Sync / Cyber Smirk Mouth
    val mouthY = headCenter.y + radius * 0.36f
    when (state) {
        AvatarState.SPEAKING -> {
            val openH = (radius * 0.10f + energy * radius * 0.30f).coerceIn(radius * 0.08f, radius * 0.38f)
            val mouthW = radius * (0.38f + (1f - energy * 0.2f) * 0.10f)
            // Chromatic red shadow
            drawOval(
                color = AccentRose.copy(alpha = 0.55f),
                topLeft = Offset(headCenter.x - mouthW / 2f + 3f, mouthY - openH / 2f),
                size = Size(mouthW, openH)
            )
            // Dark interior + Cyber Yellow outline
            drawOval(
                color = Color(0xFF070810),
                topLeft = Offset(headCenter.x - mouthW / 2f, mouthY - openH / 2f),
                size = Size(mouthW, openH)
            )
            drawOval(
                color = AccentAmber,
                topLeft = Offset(headCenter.x - mouthW / 2f, mouthY - openH / 2f),
                size = Size(mouthW, openH),
                style = Stroke(width = 3.4f)
            )
        }
        AvatarState.LISTENING -> {
            val pulseR = radius * (0.11f + energy * 0.16f)
            drawCircle(
                color = AccentEmerald.copy(alpha = 0.85f),
                radius = pulseR,
                center = Offset(headCenter.x, mouthY),
                style = Stroke(width = 3.5f)
            )
        }
        AvatarState.THINKING, AvatarState.EXECUTING_TOOL -> {
            val zig = Path().apply {
                moveTo(headCenter.x - radius * 0.24f, mouthY)
                lineTo(headCenter.x - radius * 0.08f, mouthY - 6f)
                lineTo(headCenter.x + radius * 0.08f, mouthY + 6f)
                lineTo(headCenter.x + radius * 0.24f, mouthY - 2f)
            }
            drawPath(zig, color = AccentAmber, style = Stroke(width = 3.5f, cap = StrokeCap.Round))
        }
        else -> {
            val smirk = Path().apply {
                moveTo(headCenter.x - radius * 0.28f, mouthY + 2f)
                quadraticTo(
                    headCenter.x + 2f,
                    mouthY + radius * 0.20f,
                    headCenter.x + radius * 0.30f,
                    mouthY - radius * 0.10f
                )
            }
            drawPath(
                path = smirk,
                color = AccentAmber,
                style = Stroke(width = 4f, cap = StrokeCap.Round)
            )
        }
    }
}

private fun DrawScope.drawAuraRings(
    center: Offset,
    baseRadius: Float,
    accent: Color,
    state: AvatarState,
    breath: Float,
    energy: Float,
    orbitAngle: Float
) {
    val activeBoost = when (state) {
        AvatarState.SPEAKING, AvatarState.LISTENING -> energy * baseRadius * 0.42f
        AvatarState.THINKING, AvatarState.EXECUTING_TOOL -> breath * baseRadius * 0.22f
        else -> breath * baseRadius * 0.12f
    }

    // Soft outer glow
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(
                accent.copy(alpha = 0.34f + energy * 0.22f),
                accent.copy(alpha = 0.08f),
                Color.Transparent
            ),
            center = center,
            radius = baseRadius * 1.65f + activeBoost
        ),
        radius = baseRadius * 1.65f + activeBoost,
        center = center
    )

    // Voice / listening ripple rings
    if (state == AvatarState.SPEAKING || state == AvatarState.LISTENING) {
        drawCircle(
            color = accent.copy(alpha = 0.45f * (0.4f + energy)),
            radius = baseRadius * 1.16f + energy * baseRadius * 0.30f,
            center = center,
            style = Stroke(width = 2.6f)
        )
        drawCircle(
            color = AccentViolet.copy(alpha = 0.32f * (0.3f + energy)),
            radius = baseRadius * 1.32f + energy * baseRadius * 0.42f,
            center = center,
            style = Stroke(width = 1.8f)
        )
    }

    // Orbiting sparks while thinking or executing tools
    if (state == AvatarState.THINKING || state == AvatarState.EXECUTING_TOOL) {
        val orbitR = baseRadius * 1.28f
        for (i in 0 until 3) {
            val rad = ((orbitAngle + i * 120f) * PI / 180.0)
            val px = center.x + (cos(rad) * orbitR).toFloat()
            val py = center.y + (sin(rad) * orbitR).toFloat()
            drawCircle(
                color = if (i % 2 == 0) accent else AccentViolet,
                radius = 5.5f,
                center = Offset(px, py)
            )
        }
    }
}

private fun DrawScope.drawAuraHumanoid(
    center: Offset,
    radius: Float,
    accent: Color,
    state: AvatarState,
    breath: Float,
    energy: Float,
    blink: Float,
    orbitAngle: Float
) {
    val floatY = (breath - 0.5f) * 5f
    val headCenter = Offset(center.x, center.y + floatY)

    // Holographic head silhouette
    drawCircle(
        brush = Brush.linearGradient(
            colors = listOf(Color(0xFF1A2849), Color(0xFF111A31)),
            start = Offset(headCenter.x - radius, headCenter.y - radius),
            end = Offset(headCenter.x + radius, headCenter.y + radius)
        ),
        radius = radius,
        center = headCenter
    )
    drawCircle(
        brush = Brush.sweepGradient(
            colors = listOf(accent, AccentViolet, accent),
            center = headCenter
        ),
        radius = radius,
        center = headCenter,
        style = Stroke(width = 3.5f)
    )

    // Subtle futuristic hair/crown arc
    val crownPath = Path().apply {
        moveTo(headCenter.x - radius * 0.72f, headCenter.y - radius * 0.42f)
        quadraticTo(
            headCenter.x,
            headCenter.y - radius * 1.02f,
            headCenter.x + radius * 0.72f,
            headCenter.y - radius * 0.42f
        )
    }
    drawPath(
        path = crownPath,
        color = accent.copy(alpha = 0.45f),
        style = Stroke(width = 4f, cap = StrokeCap.Round)
    )

    // Eyes
    val eyeOffsetX = radius * 0.34f
    val eyeY = headCenter.y - radius * 0.10f
    val eyeWidth = radius * 0.22f
    val eyeHeight = (radius * 0.27f) * (1f - blink * 0.88f)
    val gazeX = when (state) {
        AvatarState.THINKING, AvatarState.EXECUTING_TOOL -> sin(orbitAngle * PI / 180.0).toFloat() * radius * 0.08f
        else -> 0f
    }

    listOf(-eyeOffsetX, eyeOffsetX).forEach { dx ->
        val ex = headCenter.x + dx
        // Soft eye glow
        drawCircle(
            color = accent.copy(alpha = 0.25f),
            radius = eyeWidth * 0.95f,
            center = Offset(ex, eyeY)
        )
        // Iris / Eye
        drawOval(
            color = accent,
            topLeft = Offset(ex - eyeWidth / 2f + gazeX, eyeY - eyeHeight / 2f),
            size = Size(eyeWidth, eyeHeight.coerceAtLeast(3f))
        )
        if (blink < 0.5f) {
            // Glossy catchlight
            drawCircle(
                color = Color.White.copy(alpha = 0.92f),
                radius = eyeWidth * 0.22f,
                center = Offset(ex - eyeWidth * 0.14f + gazeX, eyeY - eyeHeight * 0.18f)
            )
        }
    }

    // Soft blush glow
    drawCircle(
        color = AccentViolet.copy(alpha = 0.22f),
        radius = radius * 0.16f,
        center = Offset(headCenter.x - radius * 0.48f, headCenter.y + radius * 0.14f)
    )
    drawCircle(
        color = AccentViolet.copy(alpha = 0.22f),
        radius = radius * 0.16f,
        center = Offset(headCenter.x + radius * 0.48f, headCenter.y + radius * 0.14f)
    )

    // Animated Lip-Sync Mouth
    val mouthY = headCenter.y + radius * 0.36f
    when (state) {
        AvatarState.SPEAKING -> {
            val openH = (radius * 0.08f + energy * radius * 0.26f).coerceIn(radius * 0.07f, radius * 0.34f)
            val mouthW = radius * (0.34f + (1f - energy * 0.25f) * 0.12f)
            drawOval(
                color = Color(0xFF0A1224),
                topLeft = Offset(headCenter.x - mouthW / 2f, mouthY - openH / 2f),
                size = Size(mouthW, openH)
            )
            drawOval(
                color = accent,
                topLeft = Offset(headCenter.x - mouthW / 2f, mouthY - openH / 2f),
                size = Size(mouthW, openH),
                style = Stroke(width = 3f)
            )
            // Inner voice glow inside mouth
            drawOval(
                color = accent.copy(alpha = 0.35f + energy * 0.4f),
                topLeft = Offset(headCenter.x - mouthW * 0.32f, mouthY - openH * 0.22f),
                size = Size(mouthW * 0.64f, openH * 0.44f)
            )
        }
        AvatarState.LISTENING -> {
            val w = radius * 0.22f + energy * radius * 0.16f
            drawCircle(
                color = accent.copy(alpha = 0.85f),
                radius = (w * 0.32f).coerceAtLeast(4f),
                center = Offset(headCenter.x, mouthY),
                style = Stroke(width = 3f)
            )
        }
        AvatarState.THINKING, AvatarState.EXECUTING_TOOL -> {
            drawLine(
                color = accent.copy(alpha = 0.9f),
                start = Offset(headCenter.x - radius * 0.18f, mouthY),
                end = Offset(headCenter.x + radius * 0.18f, mouthY - radius * 0.04f),
                strokeWidth = 3.6f,
                cap = StrokeCap.Round
            )
        }
        else -> {
            val smile = Path().apply {
                moveTo(headCenter.x - radius * 0.24f, mouthY - radius * 0.03f)
                quadraticTo(
                    headCenter.x,
                    mouthY + radius * 0.15f,
                    headCenter.x + radius * 0.24f,
                    mouthY - radius * 0.03f
                )
            }
            drawPath(
                path = smile,
                color = accent,
                style = Stroke(width = 3.8f, cap = StrokeCap.Round)
            )
        }
    }
}

private fun DrawScope.drawLumiBot(
    center: Offset,
    radius: Float,
    accent: Color,
    state: AvatarState,
    breath: Float,
    energy: Float,
    blink: Float,
    orbitAngle: Float
) {
    val floatY = (breath - 0.5f) * 6f
    val c = Offset(center.x, center.y + floatY)

    // Antenna
    drawLine(
        color = accent,
        start = Offset(c.x, c.y - radius * 0.88f),
        end = Offset(c.x, c.y - radius * 1.15f),
        strokeWidth = 4f,
        cap = StrokeCap.Round
    )
    drawCircle(
        color = if (state == AvatarState.SPEAKING || state == AvatarState.LISTENING) AccentEmerald else accent,
        radius = 7f + energy * 4f,
        center = Offset(c.x, c.y - radius * 1.18f)
    )

    // Rounded bot head
    val w = radius * 1.92f
    val h = radius * 1.66f
    drawRoundRect(
        brush = Brush.verticalGradient(listOf(Color(0xFF1F2E54), Color(0xFF131D36))),
        topLeft = Offset(c.x - w / 2f, c.y - h / 2f),
        size = Size(w, h),
        cornerRadius = CornerRadius(radius * 0.52f, radius * 0.52f)
    )
    drawRoundRect(
        color = accent,
        topLeft = Offset(c.x - w / 2f, c.y - h / 2f),
        size = Size(w, h),
        cornerRadius = CornerRadius(radius * 0.52f, radius * 0.52f),
        style = Stroke(width = 3.5f)
    )

    // Dark LED visor screen
    val vw = w * 0.78f
    val vh = h * 0.64f
    drawRoundRect(
        color = Color(0xFF070C18),
        topLeft = Offset(c.x - vw / 2f, c.y - vh / 2f),
        size = Size(vw, vh),
        cornerRadius = CornerRadius(radius * 0.30f, radius * 0.30f)
    )

    // LED Eyes
    val eyeX = vw * 0.24f
    val eyeY = c.y - vh * 0.10f
    val eyeH = (vh * 0.24f) * (1f - blink * 0.85f)
    val shiftX = if (state == AvatarState.THINKING) sin(orbitAngle * PI / 180.0).toFloat() * 7f else 0f

    listOf(-eyeX, eyeX).forEach { dx ->
        drawRoundRect(
            color = accent,
            topLeft = Offset(c.x + dx - vw * 0.09f + shiftX, eyeY - eyeH / 2f),
            size = Size(vw * 0.18f, eyeH.coerceAtLeast(3.5f)),
            cornerRadius = CornerRadius(8f, 8f)
        )
    }

    // LED Equalizer Mouth
    val barCount = 5
    val barSpacing = vw * 0.10f
    val startX = c.x - ((barCount - 1) * barSpacing) / 2f
    val mouthBaseY = c.y + vh * 0.24f
    for (i in 0 until barCount) {
        val centerWeight = 1f - kotlin.math.abs(i - 2) * 0.24f
        val barH = when (state) {
            AvatarState.SPEAKING, AvatarState.LISTENING -> {
                val wave = (sin(orbitAngle * 0.08 + i * 1.1) * 0.5 + 0.5).toFloat()
                (6f + (energy * 26f * centerWeight * (0.55f + wave * 0.45f)))
            }
            AvatarState.THINKING, AvatarState.EXECUTING_TOOL -> {
                val wave = (sin(orbitAngle * 0.06 + i * 0.9) * 0.5 + 0.5).toFloat()
                5f + wave * 12f
            }
            else -> 5f + centerWeight * 3f
        }
        drawLine(
            color = accent,
            start = Offset(startX + i * barSpacing, mouthBaseY - barH / 2f),
            end = Offset(startX + i * barSpacing, mouthBaseY + barH / 2f),
            strokeWidth = 5f,
            cap = StrokeCap.Round
        )
    }
}

private fun DrawScope.drawNovaOrb(
    center: Offset,
    radius: Float,
    accent: Color,
    state: AvatarState,
    breath: Float,
    energy: Float,
    orbitAngle: Float
) {
    val pulse = radius * (0.86f + breath * 0.07f + energy * 0.18f)

    // Core sphere
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.95f),
                accent,
                AccentViolet.copy(alpha = 0.85f),
                Color(0xFF0E162B)
            ),
            center = Offset(center.x - pulse * 0.22f, center.y - pulse * 0.22f),
            radius = pulse * 1.1f
        ),
        radius = pulse,
        center = center
    )

    // Equalizer spokes around orb
    val spokeCount = 24
    for (i in 0 until spokeCount) {
        val angleDeg = i * (360f / spokeCount) + orbitAngle * 0.5f
        val rad = angleDeg * PI / 180.0
        val modulation = (sin(rad * 3.0 + orbitAngle * 0.05) * 0.5 + 0.5).toFloat()
        val extra = when (state) {
            AvatarState.SPEAKING, AvatarState.LISTENING -> 6f + energy * 24f * (0.4f + modulation * 0.6f)
            AvatarState.THINKING, AvatarState.EXECUTING_TOOL -> 5f + modulation * 12f
            else -> 3f + breath * 4f
        }
        val r1 = pulse + 4f
        val r2 = pulse + 4f + extra
        drawLine(
            color = if (i % 2 == 0) accent.copy(alpha = 0.85f) else AccentViolet.copy(alpha = 0.75f),
            start = Offset(center.x + (cos(rad) * r1).toFloat(), center.y + (sin(rad) * r1).toFloat()),
            end = Offset(center.x + (cos(rad) * r2).toFloat(), center.y + (sin(rad) * r2).toFloat()),
            strokeWidth = 3f,
            cap = StrokeCap.Round
        )
    }
}
