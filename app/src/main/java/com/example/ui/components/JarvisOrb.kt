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

private val HoloMint = Color(0xFF00FFA3)
private val HoloMagenta = Color(0xFFFF4DCA)

/**
 * Transparent, multi-spectral holographic digital AI orb.
 * Replaces solid sphere fills with translucent glass shells, counter-rotating 3D orbital rings,
 * digital HUD ticks, harmonic energy waves, and a hollow crystalline 4-point AI core.
 */
@Composable
fun JarvisOrb(
    orbState: OrbState,
    audioLevel: Float,
    speakingEnergy: Float,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    orbSize: Dp = 188.dp
) {
    val infiniteTransition = rememberInfiniteTransition(label = "jarvis_digital_orb")

    val slowRotation by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 14000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "slow_rotation"
    )

    val fastRotation by infiniteTransition.animateFloat(
        initialValue = 360f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 5200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "fast_rotation"
    )

    val breathPhase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "breath_phase"
    )

    val reactiveLevel by animateFloatAsState(
        targetValue = when (orbState) {
            OrbState.LISTENING -> audioLevel.coerceIn(0.2f, 1f)
            OrbState.SPEAKING -> speakingEnergy.coerceIn(0.25f, 1f)
            OrbState.THINKING -> 0.58f + 0.25f * breathPhase
            OrbState.ERROR -> 0.45f * breathPhase
            OrbState.IDLE -> 0.16f + 0.14f * breathPhase
        },
        animationSpec = spring(stiffness = 280f, dampingRatio = 0.72f),
        label = "reactive_level"
    )

    val primaryColor by animateColorAsState(
        targetValue = when (orbState) {
            OrbState.IDLE -> CyanGlow
            OrbState.LISTENING -> Color(0xFF00F5FF)
            OrbState.THINKING -> ElectricBlue
            OrbState.SPEAKING -> HoloMint
            OrbState.ERROR -> AlertCrimson
        },
        animationSpec = tween(320),
        label = "orb_primary_color"
    )

    val secondaryColor by animateColorAsState(
        targetValue = when (orbState) {
            OrbState.IDLE -> VioletAura
            OrbState.LISTENING -> HoloMagenta
            OrbState.THINKING -> VioletAura
            OrbState.SPEAKING -> CyanGlow
            OrbState.ERROR -> WarningAmber
        },
        animationSpec = tween(320),
        label = "orb_secondary_color"
    )

    val tertiaryColor by animateColorAsState(
        targetValue = when (orbState) {
            OrbState.IDLE -> ElectricBlue
            OrbState.LISTENING -> HoloMint
            OrbState.THINKING -> HoloMagenta
            OrbState.SPEAKING -> VioletAura
            OrbState.ERROR -> VioletAura
        },
        animationSpec = tween(320),
        label = "orb_tertiary_color"
    )

    val interactionSource = remember { MutableInteractionSource() }
    val spectrumBrush = remember(primaryColor, secondaryColor, tertiaryColor) {
        Brush.sweepGradient(
            listOf(
                primaryColor,
                tertiaryColor,
                secondaryColor,
                HoloMagenta.copy(alpha = 0.85f),
                primaryColor
            )
        )
    }
    val innerRibbonBrush = remember(primaryColor, secondaryColor) {
        Brush.linearGradient(
            listOf(
                primaryColor.copy(alpha = 0.85f),
                tertiaryColor.copy(alpha = 0.7f),
                secondaryColor.copy(alpha = 0.85f)
            )
        )
    }
    val wavePathA = remember { Path() }
    val wavePathB = remember { Path() }
    val starPath = remember { Path() }

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(orbSize)
            .clip(CircleShape)
            .semantics { contentDescription = "JARVIS Digital Orb - ${orbState.label}" }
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
            val shellRadius = minDim * 0.38f

            // 1. Soft translucent exterior halo (no opaque core)
            val auraRadius = minDim * (0.48f + 0.03f * reactiveLevel)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        primaryColor.copy(alpha = 0.14f + 0.10f * reactiveLevel),
                        secondaryColor.copy(alpha = 0.08f),
                        Color.Transparent
                    ),
                    center = Offset(cx, cy),
                    radius = auraRadius
                ),
                radius = auraRadius,
                center = Offset(cx, cy)
            )

            // 2. Transparent crystal glass shell interior (lets background shine right through)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color.Transparent,
                        tertiaryColor.copy(alpha = 0.05f),
                        primaryColor.copy(alpha = 0.16f + 0.08f * reactiveLevel),
                        secondaryColor.copy(alpha = 0.24f)
                    ),
                    center = Offset(cx, cy),
                    radius = shellRadius
                ),
                radius = shellRadius,
                center = Offset(cx, cy)
            )

            // Specular glass highlight arc on top-left rim
            drawArc(
                brush = Brush.linearGradient(
                    colors = listOf(
                        Color.White.copy(alpha = 0.55f),
                        primaryColor.copy(alpha = 0.22f),
                        Color.Transparent
                    ),
                    start = Offset(cx - shellRadius, cy - shellRadius),
                    end = Offset(cx + shellRadius * 0.2f, cy)
                ),
                startAngle = 200f,
                sweepAngle = 82f,
                useCenter = false,
                topLeft = Offset(cx - shellRadius * 0.92f, cy - shellRadius * 0.92f),
                size = Size(shellRadius * 1.84f, shellRadius * 1.84f),
                style = Stroke(width = minDim * 0.012f, cap = StrokeCap.Round)
            )

            // 3. Multi-color iridescent outer rim
            drawCircle(
                brush = spectrumBrush,
                radius = shellRadius,
                center = Offset(cx, cy),
                style = Stroke(width = minDim * 0.014f)
            )

            // 4. Outer segmented digital HUD ring (counter-rotating)
            val hudRadius = shellRadius * 1.15f
            val hudTopLeft = Offset(cx - hudRadius, cy - hudRadius)
            val hudSize = Size(hudRadius * 2f, hudRadius * 2f)
            val hudAngle = if (orbState == OrbState.THINKING) fastRotation * 1.6f else slowRotation
            rotate(degrees = hudAngle, pivot = Offset(cx, cy)) {
                val ticks = 24
                for (i in 0 until ticks) {
                    val major = i % 4 == 0
                    val sweep = if (major) 9f else 2.5f
                    drawArc(
                        color = if (major) primaryColor.copy(alpha = 0.75f) else secondaryColor.copy(alpha = 0.35f),
                        startAngle = i * (360f / ticks),
                        sweepAngle = sweep,
                        useCenter = false,
                        topLeft = hudTopLeft,
                        size = hudSize,
                        style = Stroke(
                            width = minDim * (if (major) 0.014f else 0.007f),
                            cap = StrokeCap.Round
                        )
                    )
                }
            }

            // 5. Tilted 3D holographic orbital gyro rings inside & around the transparent orb
            val ringW = shellRadius * 1.88f
            val ringH = shellRadius * (0.68f + 0.14f * breathPhase)
            val ringTopLeft = Offset(cx - ringW / 2f, cy - ringH / 2f)
            val ringSize = Size(ringW, ringH)

            val tiltA = 28f + slowRotation * 0.25f
            rotate(degrees = tiltA, pivot = Offset(cx, cy)) {
                drawOval(
                    brush = Brush.horizontalGradient(
                        listOf(
                            primaryColor.copy(alpha = 0.85f),
                            tertiaryColor.copy(alpha = 0.25f),
                            secondaryColor.copy(alpha = 0.85f)
                        )
                    ),
                    topLeft = ringTopLeft,
                    size = ringSize,
                    style = Stroke(width = minDim * 0.011f)
                )
            }

            val tiltB = -34f - fastRotation * 0.2f
            rotate(degrees = tiltB, pivot = Offset(cx, cy)) {
                drawOval(
                    brush = Brush.horizontalGradient(
                        listOf(
                            HoloMagenta.copy(alpha = 0.72f),
                            primaryColor.copy(alpha = 0.22f),
                            HoloMint.copy(alpha = 0.72f)
                        )
                    ),
                    topLeft = Offset(cx - shellRadius * 0.90f, cy - shellRadius * 0.34f),
                    size = Size(shellRadius * 1.80f, shellRadius * 0.68f),
                    style = Stroke(width = minDim * 0.009f)
                )
            }

            // 6. Dual digital audio-reactive sine ribbons flowing inside the transparent sphere
            val waveSpan = shellRadius * 1.48f
            val startX = cx - waveSpan / 2f
            val phaseRad = (slowRotation * PI / 180.0) * 4.0
            val ampA = shellRadius * (0.14f + 0.24f * reactiveLevel)
            val ampB = shellRadius * (0.10f + 0.18f * reactiveLevel)
            val steps = 36

            wavePathA.reset()
            wavePathB.reset()
            for (i in 0..steps) {
                val t = i.toDouble() / steps
                val envelope = sin(t * PI) // taper cleanly to 0 at edges of sphere
                val x = startX + (waveSpan * t).toFloat()
                val yA = cy + (sin(t * PI * 3.0 + phaseRad) * ampA * envelope).toFloat()
                val yB = cy + (cos(t * PI * 2.5 - phaseRad * 1.2) * ampB * envelope).toFloat()
                if (i == 0) {
                    wavePathA.moveTo(x, yA)
                    wavePathB.moveTo(x, yB)
                } else {
                    wavePathA.lineTo(x, yA)
                    wavePathB.lineTo(x, yB)
                }
            }
            drawPath(
                path = wavePathA,
                brush = innerRibbonBrush,
                style = Stroke(width = minDim * 0.014f, cap = StrokeCap.Round)
            )
            drawPath(
                path = wavePathB,
                brush = Brush.linearGradient(
                    listOf(HoloMagenta.copy(alpha = 0.65f), primaryColor.copy(alpha = 0.75f))
                ),
                style = Stroke(width = minDim * 0.009f, cap = StrokeCap.Round)
            )

            // 7. Floating holographic orbital data nodes
            for (i in 0 until 4) {
                val orbitAngle = ((slowRotation * 1.3f + i * 90f) * PI / 180.0)
                val orbitR = shellRadius * (0.72f + 0.08f * (i % 2))
                val nx = cx + (orbitR * cos(orbitAngle)).toFloat()
                val ny = cy + (orbitR * sin(orbitAngle)).toFloat()
                val nodeColor = when (i) {
                    0 -> primaryColor
                    1 -> HoloMagenta
                    2 -> HoloMint
                    else -> secondaryColor
                }
                drawCircle(
                    color = nodeColor.copy(alpha = 0.9f),
                    radius = minDim * 0.015f,
                    center = Offset(nx, ny)
                )
                drawCircle(
                    color = nodeColor.copy(alpha = 0.25f),
                    radius = minDim * 0.036f,
                    center = Offset(nx, ny)
                )
            }

            // 8. Hollow translucent crystalline 4-point AI star aperture at center (no solid ball)
            val starOuter = shellRadius * (0.28f + 0.06f * reactiveLevel)
            val starInner = starOuter * 0.34f
            starPath.reset()
            for (p in 0 until 8) {
                val r = if (p % 2 == 0) starOuter else starInner
                val ang = (p * 45.0 - 90.0) * PI / 180.0
                val px = cx + (r * cos(ang)).toFloat()
                val py = cy + (r * sin(ang)).toFloat()
                if (p == 0) starPath.moveTo(px, py) else starPath.lineTo(px, py)
            }
            starPath.close()

            rotate(degrees = if (orbState == OrbState.THINKING) fastRotation * 0.5f else 0f, pivot = Offset(cx, cy)) {
                drawPath(
                    path = starPath,
                    color = primaryColor.copy(alpha = 0.20f)
                )
                drawPath(
                    path = starPath,
                    brush = Brush.linearGradient(
                        listOf(Color.White.copy(alpha = 0.9f), primaryColor, secondaryColor)
                    ),
                    style = Stroke(width = minDim * 0.012f, cap = StrokeCap.Round)
                )
            }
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
            animation = tween(1300, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "waveform_phase"
    )

    val activeAmp = when (orbState) {
        OrbState.LISTENING -> audioLevel.coerceIn(0.20f, 1f)
        OrbState.SPEAKING -> speakingEnergy.coerceIn(0.24f, 1f)
        OrbState.THINKING -> 0.42f
        OrbState.ERROR -> 0.35f
        OrbState.IDLE -> 0.10f
    }

    val barBrush = remember(orbState) {
        when (orbState) {
            OrbState.ERROR -> Brush.horizontalGradient(listOf(AlertCrimson, WarningAmber))
            else -> Brush.horizontalGradient(listOf(CyanGlow, ElectricBlue, VioletAura, HoloMagenta))
        }
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(26.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val barCount = 28
            val spacing = size.width / (barCount + 1)
            val barWidth = (spacing * 0.42f).coerceAtLeast(3f)
            val maxBarHeight = size.height * 0.86f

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
