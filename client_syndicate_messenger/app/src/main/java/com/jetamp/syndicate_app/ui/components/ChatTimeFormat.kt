package com.jetamp.syndicate_app.ui.components

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Utility functions for date formatting in chat components.
 */
fun formatTimestamp(timestampStr: String): String {
    if (timestampStr.isBlank()) return ""
    return runCatching {
        val parser = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        val date = parser.parse(timestampStr) ?: Date()
        val formatter = SimpleDateFormat("HH:mm", Locale.getDefault())
        formatter.format(date)
    }.getOrElse {
        if (timestampStr.length >= 16 && timestampStr.contains("T")) {
            timestampStr.substringAfter("T").take(5)
        } else if (timestampStr.length >= 5) {
            timestampStr.takeLast(5)
        } else {
            timestampStr
        }
    }
}

fun getFormattedDateHeader(timestampStr: String): String {
    if (timestampStr.isBlank()) return "HARI INI"
    return runCatching {
        val datePart = timestampStr.take(10)
        val todayPart = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        val yesterdayPart = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(System.currentTimeMillis() - 86400000L))

        when (datePart) {
            todayPart -> "HARI INI"
            yesterdayPart -> "KEMARIN"
            else -> {
                val d = SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(datePart) ?: Date()
                SimpleDateFormat("d MMMM yyyy", Locale.forLanguageTag("id-ID")).format(d)
            }
        }
    }.getOrDefault("HARI INI")
}
