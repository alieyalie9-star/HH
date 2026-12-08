package com.dualnet.downloader.ui.util

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object Formats {

    private val persianDigits = charArrayOf('۰', '۱', '۲', '۳', '۴', '۵', '۶', '۷', '۸', '۹')

    fun toPersian(input: String): String = buildString(input.length) {
        for (character in input) {
            when {
                character in '0'..'9' -> append(persianDigits[character - '0'])
                character == '.' -> append('٫')
                else -> append(character)
            }
        }
    }

    fun number(value: Long): String = toPersian(value.toString())

    fun bytes(value: Long): String {
        if (value < 0L) return "نامشخص"
        if (value < 1024L) return "${number(value)} بایت"
        val units = arrayOf("کیلوبایت", "مگابایت", "گیگابایت", "ترابایت")
        var size = value.toDouble() / 1024.0
        var index = 0
        while (size >= 1024.0 && index < units.lastIndex) {
            size /= 1024.0
            index++
        }
        val formatted = if (size >= 100) {
            String.format(Locale.US, "%.0f", size)
        } else {
            String.format(Locale.US, "%.1f", size)
        }
        return "${toPersian(formatted)} ${units[index]}"
    }

    fun speed(bytesPerSecond: Double): String {
        if (bytesPerSecond <= 0.5) return "۰ B/ث"
        return "${bytes(bytesPerSecond.toLong())}/ث"
    }

    fun percent(fraction: Float): String {
        val clamped = fraction.coerceIn(0f, 1f) * 100f
        return toPersian(String.format(Locale.US, "%.0f", clamped)) + "٪"
    }

    fun eta(seconds: Long?): String {
        if (seconds == null || seconds <= 0L) return "—"
        if (seconds < 60L) return "${number(seconds)} ثانیه"
        val minutes = seconds / 60L
        if (minutes < 60L) {
            val rest = seconds % 60L
            return if (rest == 0L) "${number(minutes)} دقیقه" else "${number(minutes)}:${pad(rest)} دقیقه"
        }
        val hours = minutes / 60L
        val restMinutes = minutes % 60L
        if (hours < 24L) return "${number(hours)}:${pad(restMinutes)} ساعت"
        val days = hours / 24L
        return "${number(days)} روز و ${number(hours % 24L)} ساعت"
    }

    fun duration(seconds: Long): String {
        val safe = seconds.coerceAtLeast(0L)
        val h = safe / 3600L
        val m = (safe % 3600L) / 60L
        val s = safe % 60L
        return toPersian(
            if (h > 0L) String.format(Locale.US, "%d:%02d:%02d", h, m, s)
            else String.format(Locale.US, "%02d:%02d", m, s),
        )
    }

    fun dateTime(millis: Long): String {
        val formatter = SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.US)
        return toPersian(formatter.format(Date(millis)))
    }

    private fun pad(value: Long): String = String.format(Locale.US, "%02d", value)
}
