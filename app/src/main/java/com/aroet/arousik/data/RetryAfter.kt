package com.aroet.arousik.data

import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

internal fun parseRetryAfterUntil(value: String?, nowMs: Long = System.currentTimeMillis()): Long {
    val deltaSeconds = value?.trim()?.toLongOrNull()
    if (deltaSeconds != null) {
        val delay = deltaSeconds.coerceAtLeast(1L).coerceAtMost(Long.MAX_VALUE / 1000L) * 1000L
        return if (Long.MAX_VALUE - nowMs < delay) Long.MAX_VALUE else nowMs + delay
    }
    val header = value?.trim()?.takeIf { it.isNotEmpty() } ?: return nowMs + 60_000L
    val dateMs = runCatching {
        SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss zzz", Locale.US).apply {
            isLenient = false
            timeZone = TimeZone.getTimeZone("GMT")
        }.parse(header)?.time
    }.getOrNull()
    return dateMs?.takeIf { it > nowMs } ?: nowMs + 60_000L
}
