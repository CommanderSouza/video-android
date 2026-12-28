package local.video.core

/** Subtitle files that lie beside a video. */
object Subtitles {
    val extensions = setOf("srt", "ass", "ssa", "vtt", "sub", "sup", "idx", "lrc", "smi", "txt")

    fun isSubtitle(name: String) = name.substringAfterLast('.', "").lowercase() in extensions - "txt" - "lrc"

    /** Those of [names] that belong to [video], best first: "Film.srt", then "Film.pt-BR.srt" and the like. */
    fun of(video: String, names: Collection<String>): List<String> {
        val stem = video.substringBeforeLast('.').lowercase()
        val episode = Names.episode(video)
        val subtitles = names.filter(::isSubtitle)
        // An idx only says where in its sub something is
        val pairs = subtitles.filter { it.endsWith(".idx", true) }.mapTo(mutableSetOf()) { it.substringBeforeLast('.').lowercase() }
        return subtitles.filterNot { it.endsWith(".sub", true) && it.substringBeforeLast('.').lowercase() in pairs }.mapNotNull { name ->
            val own = name.substringBeforeLast('.').lowercase()
            when {
                own == stem -> name to 0
                own.startsWith(stem) && !own[stem.length].isLetterOrDigit() -> name to 1
                episode != null && Names.episode(name) == episode && Names.sameSeries(video, name.substringBeforeLast('.')) -> name to 2
                else -> null
            }
        }.sortedWith(compareBy<Pair<String, Int>> { it.second }.thenBy(NaturalOrder) { it.first }).map { it.first }
    }

    /** What stands between the video's name and the ending, such as "pt-BR"; empty where there is nothing. */
    fun label(video: String, name: String): String {
        val stem = video.substringBeforeLast('.')
        val own = name.substringBeforeLast('.')
        return if (own.length > stem.length && own.startsWith(stem, ignoreCase = true)) own.substring(stem.length).trim('.', ' ', '-', '_') else ""
    }

    private val code = Regex("[a-zA-Z]{2,3}([-_][a-zA-Z]{2,4})?")

    /** The language in a [label], if it starts or ends with one. */
    fun language(label: String): String = label.split('.', ' ').let { listOf(it.first(), it.last()) }.firstOrNull { code.matches(it) && it.lowercase() !in notLanguages }.orEmpty()

    private val notLanguages = setOf("sdh", "cc", "hi", "ass", "srt", "sub", "eng1", "web", "dub", "new", "fix", "end", "the", "por2")
}
