package local.video.core

/** What file names say about a video. */
object Names {
    val extensions = setOf(
        "3g2", "3gp", "asf", "avi", "divx", "dv", "f4v", "flv", "m2t", "m2ts", "m2v", "m4v", "mkv", "mov", "mp4", "mpe", "mpeg", "mpg",
        "mts", "mxf", "ogm", "ogv", "rm", "rmvb", "ts", "vob", "webm", "wmv", "wtv",
    )

    fun isVideo(name: String) = name.substringAfterLast('.', "").lowercase() in extensions

    private val year = Regex("(?<=\\s|\\()(19|20)\\d\\d(?=\\s|\\)|$)")
    private val episode = Regex("(?i)\\b(s(\\d{1,2})[ ._-]?e(\\d{1,3})(-?e?\\d{1,3})?|(\\d{1,2})x(\\d{2,3}))\\b")

    /** Words that only releases put behind a title. */
    private val technical = Regex(
        "(?i)\\b(\\d{3,4}[pi]|4k|uhd|hdr|hdr10|bluray|blu-ray|bdrip|brrip|web|web-dl|webdl|webrip|hdtv|dvdrip|remux|x26[45]|h ?26[45]|hevc|avc|xvid|divx|av1|" +
            "10bit|aac|ac3|e?ac3|dts|ddp?5|dual|dublado|legendado|proper|repack|extended|unrated|multi|amzn|nf|dsnp|hmax)\\b"
    )
    private val brackets = Regex("\\[[^\\]]*]")

    /** The name without its ending. */
    fun plain(name: String): String = if (isVideo(name)) name.substringBeforeLast('.') else name

    /**
     * A title to show for a file: "Some.Show.S01E02.1080p.WEB.x264-GRP.mkv" is "Some Show S01E02". A name that does not look
     * like a release stays as it is.
     */
    fun title(name: String): String {
        val plain = plain(name)
        if (camera.containsMatchIn(plain)) return plain
        val spaced = (if (' ' in plain) plain else plain.replace('.', ' ').replace('_', ' ')).replace(Regex("\\s+"), " ").trim()
        // Dates, versions and the camera's names ("VID_20261224_1830") are no releases
        val told = episode.find(spaced)?.range?.last ?: year.findAll(spaced).lastOrNull { it.range.first > 0 }?.range?.last
        val rest = if (told != null) technical.find(spaced, told + 1) else null
        val cut = when {
            told == null -> return if (technical.find(spaced) != null) technical.find(spaced)!!.let { clean(spaced.substring(0, it.range.first)) }.ifEmpty { plain } else plain.replace('_', ' ').let { if (brackets.containsMatchIn(it)) clean(it).ifEmpty { plain } else it }
            rest != null -> spaced.substring(0, rest.range.first)
            else -> spaced
        }
        return clean(cut).ifEmpty { plain }
    }

    private fun clean(text: String): String {
        var result = text.replace(brackets, " ").replace(Regex("\\s+"), " ").trim(' ', '-', '.', '_', ',', '[')
        // What a cut left open
        if (result.count { it == '(' } > result.count { it == ')' }) result = if (result.endsWith('(')) result.dropLast(1).trim() else "$result)"
        return result.trim(' ', '-')
    }

    /** "S1 E2" where the name tells it. */
    fun episode(name: String): Pair<Int, Int>? {
        val found = episode.find(plain(name).replace('_', ' ')) ?: return null
        val groups = found.groupValues
        val season = groups[2].ifEmpty { groups[5] }
        val number = groups[3].ifEmpty { groups[6] }
        return season.toInt() to number.toInt()
    }

    /** What the names of one series share: everything but the numbers. */
    private fun pattern(name: String): String {
        val plain = plain(name)
        val mark = episode.find(plain)
        // The title of the episode follows its number
        val text = if (mark != null && mark.range.first > 0) plain.substring(0, mark.range.first) else plain
        return Library.plain(text.replace(Regex("\\d+"), "#")).ifEmpty { "#" }
    }

    /** Whether two files look like parts of one series, so that one follows the other. */
    fun sameSeries(a: String, b: String): Boolean {
        if (episode(a) != null && episode(b) != null) return pattern(a) == pattern(b)
        // The camera counts too, but nobody watches its clips one after the other
        if (camera.containsMatchIn(a) || camera.containsMatchIn(b)) return false
        val one = pattern(a)
        return one == pattern(b) && plain(a).any { it.isDigit() }
    }

    private val camera = Regex("(?i)^(vid|pxl|img|mov|dsc|dji|gx|gh|screen[ _-]?rec\\w*|screenrecording|signal|whatsapp|video)[ _-]?\\d|^\\d{8}[_-]\\d{6}|-wa\\d{4}")
}
