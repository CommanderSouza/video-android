package local.video.core

import java.util.Locale

enum class Kind { Video, Sound, Subtitle }

/** A track of the file that plays, as mpv lists it. */
data class Track(
    val id: Int, val kind: Kind, val title: String = "", val language: String = "", val codec: String = "", val channels: Int = 0,
    val default: Boolean = false, val forced: Boolean = false, val external: String = "", val selected: Boolean = false,
    /** 0 for the main one, 1 for the second subtitles. */
    val place: Int = 0, val picture: Boolean = false,
) {
    /** The name people know the [codec] by. */
    val format: String get() = when (codec) {
        "subrip" -> "SRT"
        "webvtt" -> "VTT"
        "mov_text" -> "MP4"
        "hdmv_pgs_subtitle" -> "PGS"
        "dvd_subtitle" -> "VobSub"
        "dvb_subtitle" -> "DVB"
        else -> codec.uppercase()
    }

    fun choice() = Choice(id, language, title, external)
}

data class Chapter(val title: String, val time: Long)

object Tracks {
    /** The track that [choice] meant in this very file. */
    fun same(tracks: List<Track>, kind: Kind, choice: Choice): Track? {
        val some = tracks.filter { it.kind == kind }
        if (choice.external.isNotEmpty()) return some.firstOrNull { it.external == choice.external }
        return some.firstOrNull { it.id == choice.id && it.external.isEmpty() && language(it.language) == language(choice.language) }
    }

    /** The track of the next episode that is like [choice]: in the same language, and if there are several, with the same title. */
    fun like(tracks: List<Track>, kind: Kind, choice: Choice): Track? {
        val some = tracks.filter { it.kind == kind && language(it.language) == language(choice.language) }
        if (some.isEmpty() || choice.language.isEmpty() && some.size > 1 && some.none { it.title == choice.title }) return null
        return some.firstOrNull { it.title.equals(choice.title, ignoreCase = true) }
            // "Signs" are not the dialogue
            ?: some.firstOrNull { isSigns(it) == isSigns(choice.title) } ?: some.first()
    }

    private fun isSigns(track: Track) = track.forced || isSigns(track.title)
    private fun isSigns(title: String) = Regex("(?i)\\b(sign|song|forced|forçad)").containsMatchIn(title)

    /** A language in one form, without its country. */
    private fun language(code: String): String {
        val main = code.lowercase().substringBefore('-').substringBefore('_')
        return (terminology[main] ?: main).let { short[it] ?: it }
    }

    /** The two letters of each language for its three. */
    private val short: Map<String, String> by lazy { Locale.getISOLanguages().associateBy { runCatching { Locale.forLanguageTag(it).isO3Language }.getOrDefault("") } }

    /** Files also use these older codes. */
    private val terminology = mapOf(
        "alb" to "sqi", "arm" to "hye", "baq" to "eus", "bur" to "mya", "chi" to "zho", "cze" to "ces", "dut" to "nld", "fre" to "fra", "geo" to "kat", "ger" to "deu",
        "gre" to "ell", "ice" to "isl", "mac" to "mkd", "mao" to "mri", "may" to "msa", "per" to "fas", "rum" to "ron", "slo" to "slk", "tib" to "bod", "wel" to "cym",
        "pob" to "por", "ptbr" to "por",
    )

    /** "Portuguese (Brazil)" for "pt-BR", in the reader's own language; the code itself when it names none. */
    fun languageName(code: String, reader: Locale): String {
        if (code.isEmpty() || code == "und") return ""
        val tag = when (code.lowercase()) {
            "pob", "ptbr", "pb" -> "pt-BR"
            else -> code.replace('_', '-').split('-').let { parts -> (listOf(language(parts[0])) + parts.drop(1)).joinToString("-") }
        }
        val name = Locale.forLanguageTag(tag).getDisplayName(reader)
        return if (name.isEmpty() || name.equals(tag, ignoreCase = true)) code else name.replaceFirstChar { it.uppercase(reader) }
    }
}

object Chapters {
    private val skippable = Regex(
        "(?i)^\\W*(intro|introduction|opening|opening credits|op|ed|ending|end credits|closing|closing credits|credits|outro|recap|previously|preview|next episode|abertura|encerramento|créditos|recapitulação)\\s*\\d*\\W*$"
    )

    fun current(chapters: List<Chapter>, position: Long): Int = chapters.indexOfLast { it.time <= position }

    /** Where a skip leads from [position], when it is in an opening, a recap or the credits; [duration] when nothing follows. */
    fun skip(chapters: List<Chapter>, position: Long, duration: Long): Long? {
        val i = current(chapters, position)
        if (i < 0 || !skippable.matches(chapters[i].title)) return null
        val end = chapters.getOrNull(i + 1)?.time ?: duration
        // A whole film is no opening, whatever its chapter says
        return end.takeIf { it > position && it - chapters[i].time in 1..6 * 60_000L }
    }
}
