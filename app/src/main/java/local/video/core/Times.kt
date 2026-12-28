package local.video.core

import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/** Times and numbers as the player shows them. */
object Times {
    /** "1:02:03", or "2:03" below an hour; [hours] keeps the longer form, so two times next to each other match. */
    fun clock(ms: Long, hours: Boolean = false): String {
        val all = abs(ms) / 1000
        val sign = if (ms <= -1000) "-" else ""
        return if (all >= 3600 || hours) String.format(Locale.ROOT, "%s%d:%02d:%02d", sign, all / 3600, all / 60 % 60, all % 60)
        else String.format(Locale.ROOT, "%s%d:%02d", sign, all / 60, all % 60)
    }

    /** "1:02:03.456", for stepping through frames. */
    fun exact(ms: Long): String = clock(ms) + String.format(Locale.ROOT, ".%03d", abs(ms) % 1000)

    /** "+0:10" or "-0:10". */
    fun jump(ms: Long): String = (if (ms < 0) "-" else "+") + clock(abs(ms))

    /** Reads "1:02:03", "2:03" or "75", or null. */
    fun parse(text: String): Long? {
        val parts = text.trim().split(':')
        if (parts.size !in 1..3 || parts.any { part -> part.isEmpty() || part.any { !it.isDigit() } || part.length > 5 }) return null
        if (parts.drop(1).any { it.toInt() > 59 }) return null
        return parts.fold(0L) { sum, part -> sum * 60 + part.toLong() } * 1000
    }

    /** "1×", "1.25×". */
    fun speed(speed: Double): String {
        val hundredths = (speed * 100).roundToInt()
        return (if (hundredths % 100 == 0) "${hundredths / 100}" else String.format(Locale.ROOT, "%.2f", hundredths / 100.0).trimEnd('0')) + "×"
    }

    /** "1080p" and the like, by the shorter side of the usual frames. */
    fun resolution(width: Int, height: Int): String {
        if (width <= 0 || height <= 0) return ""
        val long = maxOf(width, height)
        val short = minOf(width, height)
        // A wide film is 1920 across, but less than 1080 high
        val lines = maxOf(short, (long * 9 / 16.0).roundToInt())
        return when {
            lines >= 4000 -> "8K"
            lines >= 2000 -> "4K"
            lines >= 1400 -> "1440p"
            lines >= 1000 -> "1080p"
            lines >= 700 -> "720p"
            lines >= 560 -> "576p"
            lines >= 460 -> "480p"
            lines >= 340 -> "360p"
            else -> "${lines}p"
        }
    }
}
