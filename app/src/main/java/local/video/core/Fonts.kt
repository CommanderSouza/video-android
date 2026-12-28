package local.video.core

import java.nio.ByteBuffer

/** Looks into TrueType and OpenType files, as mpv wants a font by the name inside it. */
object Fonts {
    /** The family of the first font in the file, or null when it is none. */
    fun family(file: ByteArray): String? = try {
        val data = ByteBuffer.wrap(file)
        val start = if (data.getInt(0) == 0x74746366) data.getInt(12) else 0 // "ttcf", several fonts in one
        val tables = data.getShort(start + 4).toInt()
        val names = (0 until tables).map { start + 12 + it * 16 }.firstOrNull { data.getInt(it) == 0x6E616D65 }?.let { data.getInt(it + 8) }
        if (names == null) null else {
            val texts = names + data.getShort(names + 4)
            (0 until data.getShort(names + 2)).map { names + 6 + it * 12 }.filter { data.getShort(it + 6).toInt() == 1 }
                // Windows' own in English first, then whatever there is
                .sortedBy { if (data.getShort(it).toInt() == 3 && data.getShort(it + 4).toInt() == 0x409) 0 else if (data.getShort(it).toInt() == 3) 1 else 2 }
                .firstNotNullOfOrNull { at ->
                    val from = texts + (data.getShort(at + 10).toInt() and 0xFFFF)
                    val length = data.getShort(at + 8).toInt() and 0xFFFF
                    String(file, from, length, if (data.getShort(at).toInt() == 1) Charsets.ISO_8859_1 else Charsets.UTF_16BE).takeIf { it.isNotBlank() }
                }
        }
    } catch (_: IndexOutOfBoundsException) {
        null
    }
}
