package local.video.core

import kotlinx.serialization.Serializable

/** A sound or subtitle track that was chosen: its number in the file, or its language and title for the next episode. */
@Serializable
data class Choice(val id: Int = 0, val language: String = "", val title: String = "", val external: String = "", val off: Boolean = false)

/** How far a video was watched, and how it was set up. */
@Serializable
data class Seen(
    val video: Video, val position: Long = 0, val duration: Long = 0, val finished: Boolean = false, val at: Long = 0,
    val sound: Choice? = null, val subtitle: Choice? = null, val second: Choice? = null, val files: List<String> = emptyList(),
    val soundDelay: Long = 0, val subtitleDelay: Long = 0, val marks: List<Long> = emptyList(),
) {
    val part: Float get() = if (finished) 1f else if (duration <= 0) 0f else (position.toFloat() / duration).coerceIn(0f, 1f)

    /** Nothing but its position: left on purpose, or never started. */
    val started: Boolean get() = position >= Watching.MIN_START
}

/** A video to go on with: one that was left in the middle, or the [next] of a series. */
data class Going(val video: Video, val position: Long, val duration: Long, val at: Long, val next: Boolean) {
    val part: Float get() = if (duration <= 0) 0f else (position.toFloat() / duration).coerceIn(0f, 1f)
}

object Watching {
    /** What was watched for less than this counts as a look inside. */
    const val MIN_START = 5_000L

    /** How far back a video starts again, to find the way in. */
    private const val STEP_BACK = 2_000L

    /** A video is done at [percent] of it, or with the credits: the last [CREDITS] of anything over 20 minutes. */
    fun isFinished(position: Long, duration: Long, percent: Int = 95): Boolean {
        if (duration <= 0) return false
        if (position >= duration * percent / 100) return true
        return duration > 20 * 60_000 && duration - position < CREDITS
    }

    private const val CREDITS = 60_000L

    /** Where a video starts: at its beginning, unless it was left in the middle. */
    fun startAt(seen: Seen?): Long = if (seen == null || seen.finished || !seen.started) 0 else (seen.position - STEP_BACK).coerceAtLeast(0)

    /**
     * What to go on with, the latest first: videos left in the middle, and for each series whose last watched part is done, the
     * part after it. Only videos that are still there count, or that can be asked for again: on the web, or in a folder that
     * was picked. What another app lent once is gone.
     */
    fun going(library: List<Video>, seen: Collection<Seen>): List<Going> {
        val here = library.associateBy { it.id }
        val known = seen.associateBy { it.video.id }
        val folders = library.groupBy { it.folder }
        val unfinished = seen.filter { !it.finished && it.started && (it.video.id in here || it.video.isWeb || it.video.isDocument && it.video.folder.isNotEmpty()) }
            .map { Going(here[it.video.id] ?: it.video, it.position, it.duration, it.at, next = false) }
        val next = seen.filter { it.finished && it.video.isFile }.mapNotNull { done ->
            val inside = folders[done.video.folder] ?: return@mapNotNull null
            val parts = Library.sorted(inside.filter { Names.sameSeries(it.name, done.video.name) }, Order.Name)
            // Only from the last part that was watched
            if (parts.any { part -> known[part.id]?.let { it.at > done.at && (it.finished || it.started) } == true }) return@mapNotNull null
            // The file may be gone already; what follows it by name is still the next one
            val after = parts.firstOrNull { NaturalOrder.compare(it.name, done.video.name) > 0 } ?: return@mapNotNull null
            if (known[after.id]?.let { it.finished || it.started } == true) null else Going(after, 0, after.duration, done.at, next = true)
        }.distinctBy { it.video.id }
        return (unfinished + next).sortedByDescending { it.at }
    }

    /** Whether to call a video new: it came in the last [days], and was not watched. */
    fun isNew(video: Video, seen: Seen?, now: Long, days: Int = 7): Boolean = seen == null && now - video.added < days * 86_400_000L

    /**
     * What was watched, by the videos that are there now. A file that was moved or renamed keeps its place: it is the only new
     * one with the same size and, where known, length.
     */
    fun moved(library: List<Video>, seen: Map<String, Seen>): Map<String, Seen> {
        val here = library.associateBy { it.id }
        val lost = seen.values.filter { it.video.isFile && it.video.id !in here && it.video.size > 0 }
        if (lost.isEmpty()) return seen
        val fresh = library.filter { it.id !in seen && it.size > 0 }.groupBy { it.size }
        val result = seen.toMutableMap()
        for ((size, old) in lost.groupBy { it.video.size }) {
            val one = old.singleOrNull() ?: continue
            val other = fresh[size]?.singleOrNull() ?: continue
            if (one.video.duration > 0 && other.duration > 0 && one.video.duration != other.duration) continue
            result.remove(one.video.id)
            result[other.id] = one.copy(video = other)
        }
        return result
    }

    /** Keeps the [limit] latest, and everything with marks. */
    fun trimmed(seen: Map<String, Seen>, limit: Int = 2000): Map<String, Seen> {
        if (seen.size <= limit) return seen
        val keep = seen.values.sortedByDescending { it.at }.take(limit).mapTo(mutableSetOf()) { it.video.id }
        return seen.filter { (id, one) -> id in keep || one.marks.isNotEmpty() }
    }
}
