package com.aroet.arousik.data

import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.ByteArrayInputStream
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory

object TtmlParser {
    private const val MAX_CHARS = 1_000_000

    fun parse(raw: String, source: String = "Local TTML"): LyricsDocument? {
        if (raw.isBlank() || raw.length > MAX_CHARS) return null
        return try {
            val factory = DocumentBuilderFactory.newInstance().apply {
                isNamespaceAware = true
                isXIncludeAware = false
                isExpandEntityReferences = false
                setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
                setFeature("http://xml.org/sax/features/external-general-entities", false)
                setFeature("http://xml.org/sax/features/external-parameter-entities", false)
                setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false)
            }
            val document = factory.newDocumentBuilder().parse(ByteArrayInputStream(raw.toByteArray(Charsets.UTF_8)))
            val root = document.documentElement ?: return null
            val timeBase = root.attr("timeBase")?.lowercase() ?: "media"
            if (timeBase != "media") return null
            val frameRateValue = root.attr("frameRate")
            val nominalFrameRate = if (frameRateValue == null) 30.0 else
                frameRateValue.toDoubleOrNull()?.takeIf { it > 0 && it.isFinite() } ?: return null
            val multiplierValue = root.attr("frameRateMultiplier")
            val multiplier = if (multiplierValue == null) 1.0 else {
                val values = multiplierValue.trim().split(Regex("\\s+"))
                if (values.size != 2) return null
                val numerator = values[0].toDoubleOrNull() ?: return null
                val denominator = values[1].toDoubleOrNull()?.takeIf { it != 0.0 } ?: return null
                (numerator / denominator).takeIf { it > 0.0 && it.isFinite() } ?: return null
            }
            val frameRate = nominalFrameRate * multiplier
            if (!frameRate.isFinite() || frameRate <= 0.0) return null
            val subFrameValue = root.attr("subFrameRate")
            val subFrameRate = if (subFrameValue == null) 1.0 else
                subFrameValue.toDoubleOrNull()?.takeIf { it > 0 && it.isFinite() } ?: return null
            val tickValue = root.attr("tickRate")
            val tickRate = if (tickValue == null) frameRate * subFrameRate else
                tickValue.toDoubleOrNull()?.takeIf { it > 0 && it.isFinite() } ?: return null
            val paragraphs = root.getElementsByTagNameNS("*", "p")
            val lines = mutableListOf<LyricLine>()
            val plain = mutableListOf<String>()
            val diagnostics = mutableListOf<String>()
            for (index in 0 until paragraphs.length) {
                val paragraph = paragraphs.item(index) as? Element ?: continue
                val text = normalizeParagraphText(paragraph.textContent.orEmpty(), paragraph.spacePreserve())
                if (text.isBlank()) continue
                val parentStart = ancestorStart(paragraph, frameRate, tickRate, subFrameRate)
                val beginValue = paragraph.attr("begin")?.let { parseTime(it, frameRate, tickRate, subFrameRate) }
                val start = beginValue?.let { parentStart + it }
                val end = paragraph.attr("end")?.let { parseTime(it, frameRate, tickRate, subFrameRate)?.plus(parentStart) }
                    ?: paragraph.attr("dur")?.let { parseTime(it, frameRate, tickRate, subFrameRate)?.let { d -> (start ?: parentStart) + d } }
                val timedSegments = mutableListOf<TimedSegment>()
                collectTimedSpans(paragraph, parentStart, end, frameRate, tickRate, subFrameRate, timedSegments)
                var textSearchFrom = 0
                val wordSegments = timedSegments.mapNotNull { segment ->
                    val startMs = segment.startMs ?: return@mapNotNull null
                    val rangeStart = text.indexOf(segment.text, textSearchFrom).takeIf { it >= 0 }
                        ?: text.indexOf(segment.text).takeIf { it >= 0 } ?: return@mapNotNull null
                    val rangeEnd = rangeStart + segment.text.length
                    textSearchFrom = rangeEnd
                    LyricWord(
                        text = segment.text,
                        startMs = startMs,
                        endMs = segment.endMs,
                        hasExplicitEnd = segment.hasExplicitEnd,
                        startOffset = rangeStart,
                        endOffset = rangeEnd
                    )
                }.distinctBy { listOf(it.startOffset, it.endOffset, it.startMs) }
                val lineStart = start ?: wordSegments.minOfOrNull { it.startMs }
                if (lineStart == null) {
                    plain.add(text)
                } else {
                    if ((paragraph.attr("begin") != null && beginValue == null) || paragraph.attr("end")?.let { parseTime(it, frameRate, tickRate, subFrameRate) == null } == true) {
                        diagnostics.add("Unsupported paragraph timing at index " + index + ".")
                    }
                    lines.add(
                        LyricLine(
                            timeMs = lineStart,
                            text = text,
                            endTimeMs = end,
                            words = wordSegments,
                            stableId = "ttml-" + index + "-" + lineStart
                        )
                    )
                }
            }
            if (lines.isEmpty() && plain.isEmpty()) return null
            val sorted = lines.withIndex().sortedWith(compareBy<IndexedValue<LyricLine>> { it.value.timeMs }.thenBy { it.index }).map { it.value }
            LyricsDocument(
                lines = if (sorted.isNotEmpty()) sorted else plain.mapIndexed { i, text -> LyricLine(-1L, text, stableId = "ttml-plain-" + i) },
                isSynced = sorted.isNotEmpty(),
                source = source,
                format = "ttml",
                plainText = plain.joinToString("\n"),
                diagnostics = diagnostics
            )
        } catch (_: Exception) {
            null
        }
    }

    private data class TimedSegment(
        val text: String,
        val startMs: Long?,
        val endMs: Long?,
        val hasExplicitEnd: Boolean
    )

    private fun collectTimedSpans(
        node: Node,
        parentStart: Long,
        parentEnd: Long?,
        frameRate: Double,
        tickRate: Double,
        subFrameRate: Double,
        output: MutableList<TimedSegment>
    ) {
        val element = node as? Element
        if (element == null) {
            return
        }
        val localName = element.localName ?: element.nodeName.substringAfter(':')
        val begin = element.attr("begin")?.let { parseTime(it, frameRate, tickRate, subFrameRate) }
        val start = begin?.plus(parentStart) ?: parentStart
        val explicitEnd = element.attr("end")?.let { parseTime(it, frameRate, tickRate, subFrameRate)?.plus(parentStart) }
        val durationEnd = element.attr("dur")?.let { parseTime(it, frameRate, tickRate, subFrameRate)?.plus(start) }
        val end = explicitEnd ?: durationEnd ?: parentEnd
        val hasExplicitEnd = explicitEnd != null || durationEnd != null
        val hasOwnTiming = element.hasAttributeLocal("begin") || element.hasAttributeLocal("end") || element.hasAttributeLocal("dur")
        val children = element.childNodes
        val hasTimedDescendant = (0 until children.length).any { childIndex ->
            val child = children.item(childIndex) as? Element
            child != null && child.containsTimedElement()
        }
        if (localName == "span" && hasOwnTiming && !hasTimedDescendant) {
            val segmentText = normalizeTimedSegment(element.textContent.orEmpty(), element.spacePreserve())
            if (segmentText.isNotEmpty()) output.add(TimedSegment(segmentText, start, end, hasExplicitEnd))
            return
        }
        for (index in 0 until children.length) {
            val child = children.item(index)
            if (child is Element) collectTimedSpans(child, start, end, frameRate, tickRate, subFrameRate, output)
        }
    }

    private fun Element.containsTimedElement(): Boolean {
        if (hasAttributeLocal("begin") || hasAttributeLocal("end") || hasAttributeLocal("dur")) return true
        val children = childNodes
        for (index in 0 until children.length) {
            val child = children.item(index) as? Element ?: continue
            if (child.containsTimedElement()) return true
        }
        return false
    }

    private fun ancestorStart(element: Element, frameRate: Double, tickRate: Double, subFrameRate: Double): Long {
        val ancestors = mutableListOf<Element>()
        var current = element.parentNode
        while (current is Element) {
            ancestors.add(current)
            current = current.parentNode
        }
        var time = 0L
        for (ancestor in ancestors.asReversed()) {
            time += ancestor.attr("begin")?.let { parseTime(it, frameRate, tickRate, subFrameRate) } ?: 0L
        }
        return time
    }

    private fun parseTime(expression: String, frameRate: Double, tickRate: Double, subFrameRate: Double): Long? {
        val value = expression.trim()
        val clock = Regex("^(?:(\\d+):)?(\\d{1,2}):(\\d{2})(?:\\.(\\d+))?$").matchEntire(value)
        if (clock != null) {
            val hours = clock.groupValues[1].toLongOrNull() ?: 0L
            val minutes = clock.groupValues[2].toLongOrNull() ?: return null
            val seconds = clock.groupValues[3].toLongOrNull() ?: return null
            if (minutes >= 60 || seconds >= 60) return null
            val fraction = clock.groupValues[4].takeIf { it.isNotEmpty() }?.let { ("0." + it).toDouble() } ?: 0.0
            return ((hours * 3600 + minutes * 60 + seconds + fraction) * 1000).toLong()
        }
        val frame = Regex("^(\\d+):(\\d{2}):(\\d{2}):(\\d+)(?:\\.(\\d+))?$").matchEntire(value)
        if (frame != null) {
            val h = frame.groupValues[1].toLongOrNull() ?: return null
            val m = frame.groupValues[2].toLongOrNull() ?: return null
            val s = frame.groupValues[3].toLongOrNull() ?: return null
            val f = frame.groupValues[4].toLongOrNull() ?: return null
            val sub = frame.groupValues[5].toDoubleOrNull() ?: 0.0
            if (m >= 60 || s >= 60) return null
            if (sub >= subFrameRate) return null
            return (((h * 3600 + m * 60 + s) + (f + sub / subFrameRate) / frameRate) * 1000).toLong()
        }
        val offset = Regex("^(-?\\d+(?:\\.\\d+)?)(ms|s|m|h|f|t)$", RegexOption.IGNORE_CASE).matchEntire(value) ?: return null
        val amount = offset.groupValues[1].toDoubleOrNull() ?: return null
        val scale = when (offset.groupValues[2].lowercase()) {
            "ms" -> 1.0
            "s" -> 1000.0
            "m" -> 60_000.0
            "h" -> 3_600_000.0
            "f" -> 1000.0 / frameRate
            "t" -> 1000.0 / tickRate
            else -> return null
        }
        return (amount * scale).toLong().takeIf { it >= 0L }
    }

    private fun normalizeParagraphText(text: String, preserve: Boolean): String =
        if (preserve) text else text.replace(Regex("\\s+"), " ").trim()

    private fun normalizeTimedSegment(text: String, preserve: Boolean): String =
        // Keep one collapsed boundary space: it separates adjacent timed spans in the paragraph.
        if (preserve) text else text.replace(Regex("\\s+"), " ")

    private fun Element.attr(local: String): String? {
        for (i in 0 until attributes.length) {
            val attr = attributes.item(i)
            val name = attr.localName ?: attr.nodeName.substringAfter(':')
            if (name == local) return attr.nodeValue
        }
        return null
    }

    private fun Element.hasAttributeLocal(local: String): Boolean = attr(local) != null

    private fun Element.spacePreserve(): Boolean {
        var current: Node? = this
        while (current is Element) {
            val value = current.getAttributeNS(XMLConstants.XML_NS_URI, "space")
            if (value == "preserve") return true
            if (value == "default") return false
            current = current.parentNode
        }
        return false
    }
}

