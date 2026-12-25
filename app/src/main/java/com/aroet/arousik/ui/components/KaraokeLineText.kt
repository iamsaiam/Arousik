package com.aroet.arousik.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.text.BasicText
import com.aroet.arousik.data.LyricLine
import com.aroet.arousik.data.LyricsText
import kotlin.math.max
import kotlin.math.min

@Composable
fun KaraokeLineText(
    line: LyricLine,
    positionMs: Long,
    userOffsetMs: Long,
    fontSize: TextUnit,
    lineHeight: TextUnit,
    fontWeight: FontWeight,
    inactiveColor: Color,
    activeColor: Color,
    activeLine: Boolean,
    modifier: Modifier = Modifier,
    maxLines: Int = Int.MAX_VALUE,
    nextLineStartMs: Long? = null,
    onSeek: ((Long) -> Unit)? = null
) {
    val latestSeek = rememberUpdatedState(onSeek)
    val latestOffset = rememberUpdatedState(userOffsetMs)
    if (line.words.isEmpty()) {
        BasicText(
            text = line.text,
            modifier = modifier
                .semantics { contentDescription = line.text }
                .clickable(enabled = onSeek != null && line.timeMs >= 0L) {
                    latestSeek.value?.invoke(LyricsText.playbackPosition(line.timeMs, latestOffset.value))
                },
            style = TextStyle(
                color = if (activeLine) activeColor else inactiveColor,
                fontSize = fontSize,
                lineHeight = lineHeight,
                fontWeight = fontWeight
            ),
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis
        )
        return
    }

    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val textStyle = TextStyle(fontSize = fontSize, lineHeight = lineHeight, fontWeight = fontWeight)
    BoxWithConstraints(
        modifier = modifier
            .semantics { contentDescription = line.text }
            .pointerInput(line.stableId, line.words) {
                detectTapGestures { point ->
                    val layout = measurer.measure(
                        text = line.text,
                        style = textStyle,
                        constraints = Constraints(maxWidth = size.width, maxHeight = size.height),
                        maxLines = maxLines,
                        overflow = TextOverflow.Ellipsis
                    )
                    val textOffset = layout.getOffsetForPosition(point).coerceIn(0, line.text.length.coerceAtLeast(1) - 1)
                    val word = line.words.firstOrNull { candidate ->
                        val range = wordRange(line, candidate)
                        range.first >= 0 && textOffset in range.first until range.second
                    }
                    val target = word?.startMs ?: line.timeMs
                    if (target >= 0L) latestSeek.value?.invoke(LyricsText.playbackPosition(target, latestOffset.value))
                }
            }
    ) {
        val maxWidthPx = with(density) { maxWidth.roundToPx() }.coerceAtLeast(1)
        val layout = remember(line.text, textStyle, maxWidthPx, maxLines) {
            measurer.measure(
                text = line.text,
                style = textStyle,
                constraints = Constraints(maxWidth = maxWidthPx),
                maxLines = maxLines,
                overflow = TextOverflow.Ellipsis
            )
        }
        Canvas(
            modifier = Modifier.fillMaxWidth().height(with(density) { layout.size.height.toDp() })
        ) {
            drawText(layout, topLeft = Offset.Zero, color = inactiveColor)
            line.words.forEachIndexed { index, word ->
                val progress = LyricsText.wordProgress(line, index, positionMs, userOffsetMs, nextLineStartMs)
                if (progress <= 0f) return@forEachIndexed
                val (start, endExclusive) = wordRange(line, word)
                if (start < 0 || endExclusive <= start) return@forEachIndexed
                val boxes = (start until min(endExclusive, line.text.length)).mapNotNull { charIndex ->
                    val box = layout.getBoundingBox(charIndex)
                    if (box.width <= 0f || box.height <= 0f) null else box
                }
                if (boxes.isEmpty()) return@forEachIndexed
                val left = boxes.minOf { it.left }
                val right = boxes.maxOf { it.right }
                val top = boxes.minOf { it.top }
                val bottom = boxes.maxOf { it.bottom }
                val width = max(0f, right - left)
                val direction = layout.getBidiRunDirection(start)
                val fill = width * progress
                val clipLeft = if (direction == androidx.compose.ui.text.style.ResolvedTextDirection.Rtl) right - fill else left
                clipRect(
                    left = clipLeft,
                    top = top,
                    right = if (direction == androidx.compose.ui.text.style.ResolvedTextDirection.Rtl) right else clipLeft + fill,
                    bottom = bottom
                ) {
                    drawText(layout, topLeft = Offset.Zero, color = activeColor)
                }
            }
        }
    }
}

private fun wordRange(line: LyricLine, word: com.aroet.arousik.data.LyricWord): Pair<Int, Int> {
    if (word.startOffset >= 0 && word.endOffset > word.startOffset && word.endOffset <= line.text.length) {
        return word.startOffset to word.endOffset
    }
    val start = line.text.indexOf(word.text).takeIf { it >= 0 } ?: return -1 to -1
    return start to start + word.text.length
}

