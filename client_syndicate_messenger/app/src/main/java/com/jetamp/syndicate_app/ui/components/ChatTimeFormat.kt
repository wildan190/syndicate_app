package com.jetamp.syndicate_app.ui.components

import java.text.SimpleDateFormat
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Date
import java.util.Locale

/**
 * Utilitas format tanggal/jam ruang chat yang ZONA-WAKTU-SADAR.
 *
 * Server menyimpan dan mengirim `inserted_at` dalam UTC (ISO-8601 dengan akhiran
 * "Z"). Semua perbandingan hari (HARI INI / KEMARIN / tanggal) harus dilakukan
 * pada zona lokal perangkat; memakai bagian tanggal mentah string UTC membuat
 * pesan yang dibuat menjelang malam (mis. > 17:00 di UTC+7) salah terbaca
 * sebagai "KEMARIN" padahal dikirim hari ini.
 */

/** Parse string ISO-8601 server/lokal menjadi epoch millis (null bila gagal). */
internal fun parseIsoMillis(timestamp: String): Long? {
    val s = timestamp.trim()
    if (s.isEmpty()) return null
    return runCatching {
        when {
            s.endsWith("Z") -> Instant.parse(s).toEpochMilli()
            // "2026-12-25T19:01:05.123456+07:00"
            s.length > 19 && (s.get(19) == '+' || s.get(19) == '-' || s.get(19) == '.') ->
                OffsetDateTime.parse(s.take(26)).toInstant().toEpochMilli()
            // Tanpa zona: anggap UTC (format server & timestamp optimistik lokal
            // yang memang sengaja ditulis dalam UTC).
            else ->
                LocalDateTime.parse(s.take(19)).toInstant(ZoneOffset.UTC).toEpochMilli()
        }
    }.getOrNull()
}

/** Jam pesan "HH:mm" dalam zona lokal perangkat. */
fun formatTimestamp(timestampStr: String): String {
    if (timestampStr.isBlank()) return ""
    val millis = parseIsoMillis(timestampStr)
    if (millis != null) {
        return SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(millis))
    }
    return if (timestampStr.length >= 16 && timestampStr.contains("T")) {
        timestampStr.substringAfter("T").take(5)
    } else {
        timestampStr
    }
}

/** Header tanggal ruang chat, dihitung terhadap hari-lokal perangkat. */
fun getFormattedDateHeader(timestampStr: String): String {
    if (timestampStr.isBlank()) return "HARI INI"
    val millis = parseIsoMillis(timestampStr) ?: return "HARI INI"
    val zone = ZoneOffset.systemDefault()
    val localDate = Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()

    val today = LocalDate.now(zone)
    val yesterday = today.minusDays(1)

    return when (localDate) {
        today -> "HARI INI"
        yesterday -> "KEMARIN"
        else -> DateTimeFormatter
            .ofPattern("d MMMM yyyy", Locale.forLanguageTag("id-ID"))
            .format(localDate)
    }
}

/**
 * Timestamp ISO-8601 UTC untuk pesan optimistik lokal (pending/voice draft),
 * konsisten dengan format server sehingga jam & header tanggalnya akurat.
 */
fun nowUtcIso(): String =
    DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss'Z'")
        .withZone(ZoneOffset.UTC)
        .format(Instant.now())
