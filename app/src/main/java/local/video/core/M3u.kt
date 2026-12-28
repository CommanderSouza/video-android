package local.video.core

import java.net.URI

/** Lists of videos in a file or on the web, as "m3u" files hold them. */
object M3u {
    data class Entry(val title: String, val address: String)

    /** Whether [text] is one stream cut in pieces, which mpv plays as a whole, and no list of videos. */
    fun isStream(text: String) = text.lineSequence().any { it.startsWith("#EXT-X-") }

    /** The entries, with addresses that are relative to [base] made whole. */
    fun parse(text: String, base: String): List<Entry> {
        var title = ""
        val entries = mutableListOf<Entry>()
        for (raw in text.removePrefix("\uFEFF").lineSequence()) {
            val line = raw.trim()
            when {
                line.startsWith("#EXTINF:") -> title = line.substringAfter(',', "").trim()
                line.isEmpty() || line.startsWith("#") -> Unit
                else -> {
                    val address = whole(line, base)
                    entries += Entry(title.ifEmpty { address.substringBefore('?').trimEnd('/').substringAfterLast('/') }, address)
                    title = ""
                }
            }
        }
        return entries
    }

    private fun whole(line: String, base: String): String = when {
        Regex("^[a-zA-Z][a-zA-Z0-9+.-]*://.*").matches(line) || line.startsWith("/") && base.startsWith("/") -> line
        base.startsWith("/") -> base.substringBeforeLast('/') + "/" + line
        else -> runCatching { URI(base).resolve(line.replace(" ", "%20")).toString() }.getOrDefault(line)
    }
}
