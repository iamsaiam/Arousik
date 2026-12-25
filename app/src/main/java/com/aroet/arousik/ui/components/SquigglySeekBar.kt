package com.aroet.arousik.ui.components

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.sin

/**
 * An ultra-thin, elegant, animated wavy seek bar inspired by Android 13/14 Pixel media controls.
 */
@Composable
fun SquigglySeekBar(
    value: Float,
    onValueChange: (Float) -> Unit,
    isPlaying: Boolean,
    modifier: Modifier = Modifier,
    onValueChangeFinished: (() -> Unit)? = null,
    activeTrackColor: Color = MaterialTheme.colorScheme.primary,
    inactiveTrackColor: Color = MaterialTheme.colorScheme.surfaceVariant,
    thumbColor: Color = MaterialTheme.colorScheme.primary,
    trackHeight: Dp = 2.5.dp,
    waveAmplitude: Dp = 3.dp,
    wavelength: Dp = 38.dp
) {
    var isDragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(value) }
    val currentOnValueChange by rememberUpdatedState(onValueChange)
    val currentOnValueChangeFinished by rememberUpdatedState(onValueChangeFinished)

    LaunchedEffect(value, isDragging) {
        if (!isDragging) {
            dragFraction = value
        }
    }

    val infiniteTransition = rememberInfiniteTransition(label = "snake_wave_phase")
    val wavePhase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2400, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "phase"
    )

    val currentAmplitudePx by animateFloatAsState(
        targetValue = if (isPlaying) waveAmplitude.value else 0f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioLowBouncy,
            stiffness = Spring.StiffnessLow
        ),
        label = "amplitude"
    )

    val thumbRadiusPx by animateFloatAsState(
        targetValue = if (isDragging) 8.dp.value else 5.dp.value,
        animationSpec = tween(durationMillis = 150),
        label = "thumb_radius"
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(28.dp)
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { offset ->
                        val newFraction = (offset.x / size.width.toFloat()).coerceIn(0f, 1f)
                        dragFraction = newFraction
                        currentOnValueChange(newFraction)
                        currentOnValueChangeFinished?.invoke()
                    }
                )
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        isDragging = true
                        val newFraction = (offset.x / size.width.toFloat()).coerceIn(0f, 1f)
                        dragFraction = newFraction
                        currentOnValueChange(newFraction)
                    },
                    onDragEnd = {
                        isDragging = false
                        currentOnValueChangeFinished?.invoke()
                    },
                    onDragCancel = {
                        isDragging = false
                    },
                    onHorizontalDrag = { change, _ ->
                        change.consume()
                        val newFraction = (change.position.x / size.width.toFloat()).coerceIn(0f, 1f)
                        dragFraction = newFraction
                        currentOnValueChange(newFraction)
                    }
                )
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val width = size.width
            val height = size.height
            val centerY = height / 2f

            val currentProgress = dragFraction.coerceIn(0f, 1f)
            val activeWidth = width * currentProgress

            val trackHeightPx = trackHeight.toPx()
            val wavelengthPx = wavelength.toPx()
            val ampPx = currentAmplitudePx.dp.toPx()

            if (activeWidth < width) {
                drawLine(
                    color = inactiveTrackColor,
                    start = Offset(activeWidth, centerY),
                    end = Offset(width, centerY),
                    strokeWidth = trackHeightPx,
                    cap = StrokeCap.Round
                )
            }

            if (activeWidth > 0f) {
                val path = Path()
                path.moveTo(0f, centerY)

                val stepPx = 2.5f
                var x = 0f
                var lastWaveY = centerY

                while (x <= activeWidth) {
                    val angle = (x / wavelengthPx) * (2 * PI) + wavePhase
                    val waveY = centerY + (sin(angle) * ampPx).toFloat()
                    path.lineTo(x, waveY)
                    lastWaveY = waveY
                    x += stepPx
                }

                drawPath(
                    path = path,
                    color = activeTrackColor,
                    style = Stroke(
                        width = trackHeightPx,
                        cap = StrokeCap.Round
                    )
                )

                val thumbX = activeWidth
                val thumbY = lastWaveY

                if (isDragging || isPlaying) {
                    drawCircle(
                        color = thumbColor.copy(alpha = if (isDragging) 0.3f else 0.18f),
                        radius = (thumbRadiusPx + 4.dp.value).dp.toPx(),
                        center = Offset(thumbX, thumbY)
                    )
                }

                drawCircle(
                    color = thumbColor,
                    radius = thumbRadiusPx.dp.toPx(),
                    center = Offset(thumbX, thumbY)
                )
            }
        }
    }
}
