package com.aroet.arousik.ui.components

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

@Composable
fun AudioSpectrumVisualizer(
    isPlaying: Boolean,
    modifier: Modifier = Modifier,
    barCount: Int = 5,
    barWidth: Dp = 3.dp,
    barSpacing: Dp = 3.dp,
    activeColor: Color = MaterialTheme.colorScheme.primary
) {
    val infiniteTransition = rememberInfiniteTransition(label = "audio_spectrum")

    val scales = List(barCount) { index ->
        infiniteTransition.animateFloat(
            initialValue = 0.2f,
            targetValue = 1.0f,
            animationSpec = infiniteRepeatable(
                animation = tween(
                    durationMillis = 350 + (index * 90) % 300,
                    easing = FastOutSlowInEasing
                ),
                repeatMode = RepeatMode.Reverse
            ),
            label = "bar_$index"
        ).value
    }

    Canvas(modifier = modifier) {
        val widthPx = barWidth.toPx()
        val spacingPx = barSpacing.toPx()
        val maxHeight = size.height

        val totalWidth = (barCount * widthPx) + ((barCount - 1) * spacingPx)
        val startX = (size.width - totalWidth) / 2f

        repeat(barCount) { index ->
            val scale = if (isPlaying) scales[index] else 0.15f
            val barHeight = (maxHeight * scale).coerceAtLeast(4.dp.toPx())
            val x = startX + index * (widthPx + spacingPx)
            val y = maxHeight - barHeight

            drawRoundRect(
                color = activeColor,
                topLeft = Offset(x, y),
                size = Size(widthPx, barHeight),
                cornerRadius = CornerRadius(widthPx / 2f, widthPx / 2f)
            )
        }
    }
}
