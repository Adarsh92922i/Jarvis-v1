package com.example.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.ui.theme.BorderCyan
import com.example.ui.theme.CyanGlow
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.SurfaceNavy

@Composable
fun JarvisAtmosphericBackground(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val transition = rememberInfiniteTransition(label = "sapphire_wave_aura")
    val drift by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 8000, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "aura_drift"
    )

    val topRibbon = remember { Path() }
    val bottomRibbonA = remember { Path() }
    val bottomRibbonB = remember { Path() }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(ObsidianBlack)
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height

            // Soft deep sapphire aura behind top-center Orb zone
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        ElectricBlue.copy(alpha = 0.14f + 0.04f * drift),
                        CyanGlow.copy(alpha = 0.04f),
                        Color.Transparent
                    ),
                    center = Offset(w * 0.5f, h * 0.25f),
                    radius = maxOf(w, h) * 0.45f
                ),
                radius = maxOf(w, h) * 0.45f,
                center = Offset(w * 0.5f, h * 0.25f)
            )

            // Sweeping horizontal plasma silk curve behind Hero Orb
            topRibbon.reset()
            topRibbon.moveTo(-w * 0.05f, h * (0.20f + 0.02f * drift))
            topRibbon.cubicTo(
                w * 0.28f, h * 0.34f,
                w * 0.72f, h * 0.14f,
                w * 1.05f, h * (0.27f - 0.02f * drift)
            )
            drawPath(
                path = topRibbon,
                brush = Brush.horizontalGradient(
                    listOf(
                        Color.Transparent,
                        ElectricBlue.copy(alpha = 0.14f),
                        CyanGlow.copy(alpha = 0.12f),
                        Color.Transparent
                    )
                ),
                style = Stroke(width = w * 0.16f, cap = StrokeCap.Round)
            )

            // Subtle glowing bottom sapphire nebula waves behind the mic & nav bar
            bottomRibbonA.reset()
            bottomRibbonA.moveTo(-w * 0.06f, h * (0.76f + 0.015f * drift))
            bottomRibbonA.cubicTo(
                w * 0.32f, h * 0.68f,
                w * 0.66f, h * 0.90f,
                w * 1.06f, h * (0.78f - 0.015f * drift)
            )
            drawPath(
                path = bottomRibbonA,
                brush = Brush.horizontalGradient(
                    listOf(
                        Color.Transparent,
                        ElectricBlue.copy(alpha = 0.16f),
                        CyanGlow.copy(alpha = 0.20f),
                        Color.Transparent
                    )
                ),
                style = Stroke(width = w * 0.12f, cap = StrokeCap.Round)
            )

            bottomRibbonB.reset()
            bottomRibbonB.moveTo(-w * 0.04f, h * 0.87f)
            bottomRibbonB.cubicTo(
                w * 0.35f, h * 0.94f,
                w * 0.74f, h * 0.78f,
                w * 1.05f, h * 0.72f
            )
            drawPath(
                path = bottomRibbonB,
                brush = Brush.horizontalGradient(
                    listOf(
                        Color.Transparent,
                        ElectricBlue.copy(alpha = 0.24f),
                        CyanGlow.copy(alpha = 0.42f),
                        ElectricBlue.copy(alpha = 0.22f),
                        Color.Transparent
                    )
                ),
                style = Stroke(width = 3.5.dp.toPx(), cap = StrokeCap.Round)
            )
        }
        content()
    }
}

@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 24.dp,
    borderColor: Color = BorderCyan,
    backgroundColor: Color = Color(0xCC060D1C),
    contentPadding: PaddingValues = PaddingValues(18.dp),
    content: @Composable () -> Unit
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(cornerRadius),
        color = backgroundColor,
        border = BorderStroke(
            width = 1.dp,
            brush = Brush.linearGradient(
                colors = listOf(
                    borderColor.copy(alpha = 0.62f),
                    ElectricBlue.copy(alpha = 0.24f),
                    CyanGlow.copy(alpha = 0.26f)
                )
            )
        ),
        tonalElevation = 6.dp
    ) {
        Box(modifier = Modifier.padding(contentPadding)) {
            content()
        }
    }
}

@Composable
fun TelemetryBadge(
    label: String,
    dotColor: Color = CyanGlow,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(50),
        color = SurfaceNavy.copy(alpha = 0.72f),
        border = BorderStroke(0.75.dp, dotColor.copy(alpha = 0.38f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .background(dotColor, CircleShape)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = dotColor
            )
        }
    }
}
