package local.video.core

import kotlinx.serialization.Serializable

/**
 * Something to play. [id] is what everything else knows it by: a path on the phone, the address of a document from Android's
 * file picker, or a web address. Times are in ms, and what is not known is 0.
 */
@Serializable
data class Video(
    val id: String, val name: String, val folder: String = "", val size: Long = 0, val duration: Long = 0,
    val width: Int = 0, val height: Int = 0, val added: Long = 0, val modified: Long = 0,
    /** Its number in Android's media store, 0 for what is not in it. */
    val media: Long = 0,
) {
    val isFile get() = id.startsWith("/")
    val isDocument get() = id.startsWith("content:")
    val isWeb get() = !isFile && !isDocument
}

/** A folder and the videos right inside it. */
data class Folder(val path: String, val videos: List<Video>) {
    val name: String get() = path.trimEnd('/').substringAfterLast('/').ifEmpty { "/" }
    val size: Long get() = videos.sumOf { it.size }
    val newest: Long get() = videos.maxOfOrNull { it.added } ?: 0
}

@Serializable
enum class Order { Name, Newest, Longest, Largest }

object Library {
    fun folders(videos: List<Video>, order: Order = Order.Name): List<Folder> {
        val folders = videos.groupBy { it.folder }.map { (path, inside) -> Folder(path, inside) }
        val byName = compareBy(NaturalOrder) { folder: Folder -> folder.name }.thenBy { it.path }
        return folders.sortedWith(
            when (order) {
                Order.Name -> byName
                Order.Newest -> compareByDescending<Folder> { it.newest }.then(byName)
                Order.Longest -> compareByDescending<Folder> { folder -> folder.videos.sumOf { it.duration } }.then(byName)
                Order.Largest -> compareByDescending<Folder> { it.size }.then(byName)
            }
        )
    }

    fun sorted(videos: List<Video>, order: Order): List<Video> {
        val byName = compareBy(NaturalOrder) { video: Video -> video.name }.thenBy { it.id }
        return videos.sortedWith(
            when (order) {
                Order.Name -> byName
                Order.Newest -> compareByDescending<Video> { it.added }.then(byName)
                Order.Longest -> compareByDescending<Video> { it.duration }.then(byName)
                Order.Largest -> compareByDescending<Video> { it.size }.then(byName)
            }
        )
    }

    /** Videos that hold every word in their name or folder; a match in the name comes first. */
    fun search(videos: List<Video>, query: String): List<Video> {
        val words = plain(query).split(' ').filter { it.isNotEmpty() }
        if (words.isEmpty()) return emptyList()
        return videos.mapNotNull { video ->
            val name = plain(video.name.substringBeforeLast('.'))
            val folder = plain(video.folder.substringAfterLast('/'))
            when {
                words.all { it in name } -> video to 0
                words.all { it in name || it in folder } -> video to 1
                else -> null
            }
        }.sortedWith(compareBy<Pair<Video, Int>> { it.second }.thenBy(NaturalOrder) { it.first.name }).map { it.first }
    }

    /** Lower case, without accents, and with a space for everything that is no letter or digit. */
    fun plain(text: String): String = java.text.Normalizer.normalize(text, java.text.Normalizer.Form.NFD)
        .replace(marks, "").lowercase().replace(others, " ").trim()

    private val marks = Regex("\\p{M}+")
    private val others = Regex("[^\\p{L}\\p{N}]+")
}

/** Sorts "Episode 2" before "Episode 10", whatever the case. */
object NaturalOrder : Comparator<String> {
    override fun compare(a: String, b: String): Int {
        var i = 0
        var j = 0
        while (i < a.length && j < b.length) {
            if (a[i].isAsciiDigit() && b[j].isAsciiDigit()) {
                val x = a.digitsAt(i)
                val y = b.digitsAt(j)
                val one = x.trimStart('0')
                val other = y.trimStart('0')
                val order = compareValuesBy(one, other, { it.length }, { it })
                if (order != 0) return order
                i += x.length
                j += y.length
            } else {
                val order = a[i].lowercaseChar().compareTo(b[j].lowercaseChar())
                if (order != 0) return order
                i++
                j++
            }
        }
        return (a.length - i).compareTo(b.length - j)
    }

    private fun Char.isAsciiDigit() = this in '0'..'9'
    private fun String.digitsAt(start: Int) = substring(start).takeWhile { it.isAsciiDigit() }
}
