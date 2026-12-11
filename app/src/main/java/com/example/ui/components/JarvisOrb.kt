package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.data.model.OrbState
import com.example.ui.theme.AlertCrimson
import com.example.ui.theme.CyanGlow
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.VioletAura
import com.example.ui.theme.WarningAmber
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun JarvisOrb(
    orbState: OrbState,
    audioLevel: Float,
    speakingEnergy: Float,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    orbSize: Dp = 188.dp
) {
    val infiniteTransition = rememberInfiniteTransition(label = "jarvis_orb_transition")

    val slowRotation by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 16000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "slow_rotation"
    )

    val fastRotation by infiniteTransition.animateFloat(
        initialValue = 360f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 4200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "fast_rotation"
    )

    val breathPhase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "breath_phase"
    )

    val reactiveLevel by animateFloatAsState(
        targetValue = when (orbState) {
            OrbState.LISTENING -> audioLevel.coerceIn(0.15f, 1f)
            OrbState.SPEAKING -> speakingEnergy.coerceIn(0.2f, 1f)
            OrbState.THINKING -> 0.55f + 0.25f * breathPhase
            OrbState.ERROR -> 0.65f * breathPhase
            OrbState.IDLE -> 0.15f + 0.15f * breathPhase
        },
        animationSpec = spring(stiffness = 280f, dampingRatio = 0.7f),
        label = "reactive_level"
    )

    val primaryColor by animateColorAsState(
        targetValue = when (orbState) {
            OrbState.IDLE -> CyanGlow
            OrbState.LISTENING -> Color(0xFF00F5FF)
            OrbState.THINKING -> ElectricBlue
            OrbState.SPEAKING -> CyanGlow
            OrbState.ERROR -> AlertCrimson
        },
        animationSpec = tween(300),
        label = "orb_primary_color"
    )

    val secondaryColor by animateColorAsState(
        targetValue = when (orbState) {
            OrbState.IDLE -> ElectricBlue
            OrbState.LISTENING -> ElectricBlue
            OrbState.THINKING -> VioletAura
            OrbState.SPEAKING -> VioletAura
            OrbState.ERROR -> WarningAmber
        },
        animationSpec = tween(300),
        label = "orb_secondary_color"
    )

    val interactionSource = remember { MutableInteractionSource() }
    val sweepBrush = remember(primaryColor, secondaryColor) {
        Brush.sweepGradient(listOf(primaryColor, secondaryColor, primaryColor))
    }
    val waveBrush = remember(primaryColor, secondaryColor) {
        Brush.linearGradient(listOf(primaryColor, secondaryColor))
    }
    val wavePath = remember { Path() }

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(orbSize)
            .clip(CircleShape)
            .semantics { contentDescription = "JARVIS Orb - ${orbState.label}" }
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(bounded = false, color = primaryColor),
                onClick = onClick
            )
            .testTag("jarvis_core_orb")
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val cx = w / 2f
            val cy = h / 2f
            val minDim = minOf(w, h)
            val baseRadius = minDim * 0.34f

            // 1. Outer atmospheric aura
            val auraRadius = minDim * (0.44f + 0.05f * reactiveLevel)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        primaryColor.copy(alpha = 0.32f + 0.18f * reactiveLevel),
                        secondaryColor.copy(alpha = 0.14f),
                        Color.Transparent
                    ),
                    center = Offset(cx, cy),
                    radius = auraRadius
                ),
                radius = auraRadius,
                center = Offset(cx, cy)
            )

            // 2. Listening sonar rings or Speaking harmonic wave
            if (orbState == OrbState.LISTENING || orbState == OrbState.SPEAKING) {
                val ringRadius = baseRadius * (1.12f + 0.24f * reactiveLevel)
                drawCircle(
                    color = primaryColor.copy(alpha = 0.45f * (1f - reactiveLevel * 0.3f)),
                    radius = ringRadius,
                    center = Offset(cx, cy),
                    style = Stroke(width = minDim * 0.012f)
                )
            }

            // 3. Rotating outer segmented holographic arc ring
            val outerRingRadius = baseRadius * 1.18f
            val outerTopLeft = Offset(cx - outerRingRadius, cy - outerRingRadius)
            val outerSize = Size(outerRingRadius * 2f, outerRingRadius * 2f)
            val outerAngle = if (orbState == OrbState.THINKING) fastRotation * 1.8f else slowRotation

            rotate(degrees = outerAngle, pivot = Offset(cx, cy)) {
                val segments = if (orbState == OrbState.ERROR) 6 else 4
                val sweep = if (orbState == OrbState.ERROR) 34f else 62f
                val step = 360f / segments
                for (i in 0 until segments) {
                    drawArc(
                        brush = sweepBrush,
                        startAngle = i * step,
                        sweepAngle = sweep,
                        useCenter = false,
                        topLeft = outerTopLeft,
                        size = outerSize,
                        style = Stroke(width = minDim * 0.016f, cap = StrokeCap.Round)
                    )
                }
            }

            // 4. Counter-rotating inner telemetry ring
            val innerRingRadius = baseRadius * 0.96f
            val innerTopLeft = Offset(cx - innerRingRadius, cy - innerRingRadius)
            val innerSize = Size(innerRingRadius * 2f, innerRingRadius * 2f)
            val innerAngle = if (orbState == OrbState.THINKING) -fastRotation * 2.4f else -slowRotation * 1.4f

            rotate(degrees = innerAngle, pivot = Offset(cx, cy)) {
                for (i in 0 until 12) {
                    val isAccent = i % 3 == 0
                    drawArc(
                        color = if (isAccent) primaryColor.copy(alpha = 0.85f) else secondaryColor.copy(alpha = 0.35f),
                        startAngle = i * 30f,
                        sweepAngle = if (isAccent) 18f else 10f,
                        useCenter = false,
                        topLeft = innerTopLeft,
                        size = innerSize,
                        style = Stroke(width = minDim * (if (isAccent) 0.018f else 0.008f), cap = StrokeCap.Round)
                    )
                }
            }

            // 5. Sound-reactive harmonic wave contour around the core when Speaking or Listening
            if (orbState == OrbState.SPEAKING || orbState == OrbState.LISTENING) {
                val points = 48
                wavePath.reset()
                val amp = baseRadius * 0.14f * reactiveLevel
                val phaseOffset = (slowRotation * PI / 180.0) * 3.0
                for (i in 0..points) {
                    val angle = (i.toDouble() / points) * 2.0 * PI
                    val wave = sin(angle * 6.0 + phaseOffset) * cos(angle * 3.0 - phaseOffset)
                    val r = baseRadius * 0.78f + (amp * wave).toFloat()
                    val px = cx + (r * cos(angle)).toFloat()
                    val py = cy + (r * sin(angle)).toFloat()
                    if (i == 0) wavePath.moveTo(px, py) else wavePath.lineTo(px, py)
                }
                wavePath.close()
                drawPath(
                    path = wavePath,
                    brush = waveBrush,
                    style = Stroke(width = minDim * 0.015f)
                )
            }

            // 6. Luminous Core Sphere
            val coreRadius = baseRadius * (0.64f + 0.08f * reactiveLevel)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color.White.copy(alpha = 0.92f),
                        primaryColor.copy(alpha = 0.95f),
                        secondaryColor.copy(alpha = 0.72f),
                        primaryColor.copy(alpha = 0.18f)
                    ),
                    center = Offset(cx - coreRadius * 0.16f, cy - coreRadius * 0.16f),
                    radius = coreRadius * 1.15f
                ),
                radius = coreRadius,
                center = Offset(cx, cy)
            )

            // 7. Arc-reactor core pupil highlight
            drawCircle(
                color = Color.White.copy(alpha = 0.55f + 0.25f * breathPhase),
                radius = coreRadius * 0.24f,
                center = Offset(cx, cy),
                style = Stroke(width = minDim * 0.01f)
            )
        }
    }
}

@Composable
fun VoiceWaveformStrip(
    orbState: OrbState,
    audioLevel: Float,
    speakingEnergy: Float,
    modifier: Modifier = Modifier
) {
    val infiniteTransition = rememberInfiniteTransition(label = "waveform_strip")
    val phase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(1400, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "waveform_phase"
    )

    val activeAmp = when (orbState) {
        OrbState.LISTENING -> audioLevel.coerceIn(0.18f, 1f)
        OrbState.SPEAKING -> speakingEnergy.coerceIn(0.22f, 1f)
        OrbState.THINKING -> 0.35f
        OrbState.ERROR -> 0.4f
        OrbState.IDLE -> 0.08f
    }

    val barColor = when (orbState) {
        OrbState.ERROR -> AlertCrimson
        OrbState.THINKING -> VioletAura
        else -> CyanGlow
    }
    val barBrush = remember(barColor) {
        Brush.verticalGradient(listOf(barColor, ElectricBlue))
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(28.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val barCount = 26
            val spacing = size.width / (barCount + 1)
            val barWidth = (spacing * 0.45f).coerceAtLeast(3f)
            val maxBarHeight = size.height * 0.88f

            for (i in 0 until barCount) {
                val centerWeight = 1f - (kotlin.math.abs(i - barCount / 2f) / (barCount / 2f)) * 0.65f
                val oscillation = (sin(phase + i * 0.55f) * 0.5f + 0.5f)
                val barHeight = (maxBarHeight * activeAmp * centerWeight * (0.35f + 0.65f * oscillation))
                    .coerceAtLeast(size.height * 0.12f)
                val x = spacing * (i + 1)
                val top = (size.height - barHeight) / 2f
                drawLine(
                    brush = barBrush,
                    start = Offset(x, top),
                    end = Offset(x, top + barHeight),
                    strokeWidth = barWidth,
                    cap = StrokeCap.Round
                )
            }
        }
    }
}
