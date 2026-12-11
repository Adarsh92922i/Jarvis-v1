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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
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
import com.example.ui.theme.WarningAmber
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private val SapphireHotEdge = Color(0xFFB5EAFF)
private val DeepSapphireGlow = Color(0xFF0A4BFF)

/**
 * Pure hollow glowing electric-sapphire plasma ring orb matching the futuristic dark AI look.
 * Transparent obsidian center encircled by organic intertwining plasma filaments & soft energy flares.
 */
@Composable
fun JarvisOrb(
    orbState: OrbState,
    audioLevel: Float,
    speakingEnergy: Float,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    orbSize: Dp = 184.dp
) {
    val infiniteTransition = rememberInfiniteTransition(label = "jarvis_sapphire_orb")

    val slowRotation by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 16000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "slow_rotation"
    )

    val counterRotation by infiniteTransition.animateFloat(
        initialValue = 360f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 11000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "counter_rotation"
    )

    val breathPhase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "breath_phase"
    )

    val reactiveLevel by animateFloatAsState(
        targetValue = when (orbState) {
            OrbState.LISTENING -> audioLevel.coerceIn(0.28f, 1f)
            OrbState.SPEAKING -> speakingEnergy.coerceIn(0.32f, 1f)
            OrbState.THINKING -> 0.65f + 0.25f * breathPhase
            OrbState.ERROR -> 0.50f * breathPhase
            OrbState.IDLE -> 0.22f + 0.14f * breathPhase
        },
        animationSpec = spring(stiffness = 280f, dampingRatio = 0.72f),
        label = "reactive_level"
    )

    val primaryColor by animateColorAsState(
        targetValue = when (orbState) {
            OrbState.IDLE -> CyanGlow
            OrbState.LISTENING -> Color(0xFF5CE1FF)
            OrbState.THINKING -> Color(0xFF3CA1FF)
            OrbState.SPEAKING -> Color(0xFF66E3FF)
            OrbState.ERROR -> AlertCrimson
        },
        animationSpec = tween(320),
        label = "orb_primary_color"
    )

    val secondaryColor by animateColorAsState(
        targetValue = when (orbState) {
            OrbState.ERROR -> WarningAmber
            else -> ElectricBlue
        },
        animationSpec = tween(320),
        label = "orb_secondary_color"
    )

    val interactionSource = remember { MutableInteractionSource() }
    val sphereClipPath = remember { Path() }
    val filamentPath = remember { Path() }
    val flareLeftPath = remember { Path() }
    val flareRightPath = remember { Path() }

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(orbSize)
            .clip(CircleShape)
            .semantics { contentDescription = "JARVIS Plasma Orb - ${orbState.label}" }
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
            val shellRadius = minDim * 0.365f

            // 1. Wide external atmospheric sapphire glow
            val outerGlowRadius = minDim * (0.49f + 0.03f * reactiveLevel)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        secondaryColor.copy(alpha = 0.04f),
                        secondaryColor.copy(alpha = 0.22f + 0.10f * reactiveLevel),
                        primaryColor.copy(alpha = 0.12f),
                        Color.Transparent
                    ),
                    center = Offset(cx, cy),
                    radius = outerGlowRadius
                ),
                radius = outerGlowRadius,
                center = Offset(cx, cy)
            )

            // 2. Subtle horizontal sweeping energy flares flanking the orb
            flareLeftPath.reset()
            flareLeftPath.moveTo(cx - shellRadius * 0.92f, cy - shellRadius * 0.18f)
            flareLeftPath.quadraticTo(
                cx - shellRadius * 1.24f, cy - shellRadius * 0.05f,
                cx - shellRadius * 1.38f, cy + shellRadius * 0.20f
            )
            drawPath(
                path = flareLeftPath,
                brush = Brush.horizontalGradient(
                    listOf(Color.Transparent, secondaryColor.copy(alpha = 0.32f), primaryColor.copy(alpha = 0.50f))
                ),
                style = Stroke(width = minDim * 0.022f, cap = StrokeCap.Round)
            )

            flareRightPath.reset()
            flareRightPath.moveTo(cx + shellRadius * 0.92f, cy + shellRadius * 0.14f)
            flareRightPath.quadraticTo(
                cx + shellRadius * 1.24f, cy - shellRadius * 0.02f,
                cx + shellRadius * 1.38f, cy - shellRadius * 0.22f
            )
            drawPath(
                path = flareRightPath,
                brush = Brush.horizontalGradient(
                    listOf(primaryColor.copy(alpha = 0.50f), secondaryColor.copy(alpha = 0.32f), Color.Transparent)
                ),
                style = Stroke(width = minDim * 0.022f, cap = StrokeCap.Round)
            )

            // 3. Soft translucent hollow interior (dark transparent center with bright blue edge falloff)
            drawCircle(
                brush = Brush.radialGradient(
                    colorStops = arrayOf(
                        0.0f to Color.Transparent,
                        0.62f to Color.Transparent,
                        0.84f to secondaryColor.copy(alpha = 0.18f + 0.08f * reactiveLevel),
                        0.96f to primaryColor.copy(alpha = 0.42f + 0.12f * reactiveLevel),
                        1.0f to SapphireHotEdge.copy(alpha = 0.72f)
                    ),
                    center = Offset(cx, cy),
                    radius = shellRadius
                ),
                radius = shellRadius,
                center = Offset(cx, cy)
            )

            // 4. Intertwining silky plasma wave filaments strictly clipped inside the hollow sphere
            sphereClipPath.reset()
            sphereClipPath.addOval(
                androidx.compose.ui.geometry.Rect(
                    left = cx - shellRadius,
                    top = cy - shellRadius,
                    right = cx + shellRadius,
                    bottom = cy + shellRadius
                )
            )

            clipPath(sphereClipPath) {
                val baseSpeed = if (orbState == OrbState.THINKING) slowRotation * 1.8f else slowRotation
                val filamentCount = 5
                for (layer in 0 until filamentCount) {
                    val rot = if (layer % 2 == 0) baseSpeed + layer * 38f else counterRotation + layer * 44f
                    val phaseOffset = layer * 1.35 + (slowRotation * PI / 180.0) * (1.2 + layer * 0.35)
                    val waveRadiusOffset = shellRadius * (0.58f + 0.12f * sin(phaseOffset).toFloat())
                    val amplitude = shellRadius * (0.12f + 0.16f * reactiveLevel + (layer % 2) * 0.06f)

                    rotate(degrees = rot, pivot = Offset(cx, cy)) {
                        filamentPath.reset()
                        val steps = 36
                        for (i in 0..steps) {
                            val t = i.toDouble() / steps
                            val angle = t * 2.0 * PI
                            val wave = sin(angle * (2 + (layer % 2)) + phaseOffset) * amplitude
                            val r = (waveRadiusOffset + wave.toFloat()).coerceIn(shellRadius * 0.35f, shellRadius * 1.02f)
                            val px = cx + (r * cos(angle)).toFloat()
                            val py = cy + (r * sin(angle) * 0.68).toFloat()
                            if (i == 0) filamentPath.moveTo(px, py) else filamentPath.lineTo(px, py)
                        }
                        filamentPath.close()

                        // Wide soft plasma glow stroke
                        drawPath(
                            path = filamentPath,
                            color = secondaryColor.copy(alpha = 0.24f + 0.10f * reactiveLevel),
                            style = Stroke(width = minDim * 0.036f, cap = StrokeCap.Round)
                        )
                        // Sharp glowing filament thread
                        drawPath(
                            path = filamentPath,
                            brush = Brush.linearGradient(
                                listOf(
                                    primaryColor.copy(alpha = 0.72f),
                                    SapphireHotEdge.copy(alpha = if (layer == 0) 0.85f else 0.45f),
                                    secondaryColor.copy(alpha = 0.60f)
                                )
                            ),
                            style = Stroke(width = minDim * (if (layer == 0) 0.011f else 0.007f), cap = StrokeCap.Round)
                        )
                    }
                }
            }

            // 5. Outer radiant sapphire halo ring (blurred bloom layers + crisp bright core ring)
            drawCircle(
                color = DeepSapphireGlow.copy(alpha = 0.38f + 0.14f * reactiveLevel),
                radius = shellRadius,
                center = Offset(cx, cy),
                style = Stroke(width = minDim * 0.042f)
            )
            drawCircle(
                brush = Brush.sweepGradient(
                    listOf(
                        primaryColor.copy(alpha = 0.92f),
                        SapphireHotEdge.copy(alpha = 0.95f),
                        secondaryColor.copy(alpha = 0.85f),
                        primaryColor.copy(alpha = 0.90f),
                        SapphireHotEdge.copy(alpha = 0.95f),
                        primaryColor.copy(alpha = 0.92f)
                    )
                ),
                radius = shellRadius,
                center = Offset(cx, cy),
                style = Stroke(width = minDim * 0.014f)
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
            animation = tween(1300, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "waveform_phase"
    )

    val activeAmp = when (orbState) {
        OrbState.LISTENING -> audioLevel.coerceIn(0.22f, 1f)
        OrbState.SPEAKING -> speakingEnergy.coerceIn(0.26f, 1f)
        OrbState.THINKING -> 0.44f
        OrbState.ERROR -> 0.35f
        OrbState.IDLE -> 0.12f
    }

    val barBrush = remember(orbState) {
        when (orbState) {
            OrbState.ERROR -> Brush.horizontalGradient(listOf(AlertCrimson, WarningAmber))
            else -> Brush.horizontalGradient(listOf(ElectricBlue, CyanGlow, SapphireHotEdge, CyanGlow, ElectricBlue))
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
