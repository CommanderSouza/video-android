package local.video.core

import kotlinx.serialization.Serializable
import kotlin.random.Random

@Serializable
enum class Repeat { Off, All, One }

/** What plays now and after it. Shuffled, [order] holds the numbers of the [videos] in the order they play. */
data class Queue(val videos: List<Video> = emptyList(), val index: Int = 0, val repeat: Repeat = Repeat.Off, val order: List<Int>? = null) {
    val current: Video? get() = videos.getOrNull(index)
    val shuffled get() = order != null

    private fun turn(by: Int, wrap: Boolean): Int? {
        if (videos.isEmpty()) return null
        val order = order ?: videos.indices.toList()
        val at = order.indexOf(index) + by
        return order.getOrNull(if (wrap) at.mod(order.size) else at)
    }

    /** The next one, for a tap on "next". */
    fun next(): Int? = turn(1, repeat == Repeat.All && videos.size > 1)
    fun previous(): Int? = turn(-1, repeat == Repeat.All && videos.size > 1)

    /** What follows by itself at the end of the current one. */
    fun after(): Int? = if (repeat == Repeat.One) index else turn(1, repeat == Repeat.All)

    fun at(index: Int) = copy(index = index)

    /** The current one stays, and everything else gets a new order behind it. */
    fun shuffle(on: Boolean, random: Random = Random.Default) =
        copy(order = if (on) listOf(index) + (videos.indices - index).shuffled(random) else null)

    fun playNext(video: Video): Queue {
        if (videos.isEmpty()) return Queue(listOf(video))
        val at = index + 1
        val moved = order?.map { if (it >= at) it + 1 else it }
        return copy(videos = videos.toMutableList().apply { add(at, video) }, order = moved?.toMutableList()?.apply { add(indexOf(index) + 1, at) })
    }

    fun without(gone: Int): Queue {
        if (gone !in videos.indices || videos.size == 1) return this
        val left = videos.filterIndexed { i, _ -> i != gone }
        val now = if (gone < index) index - 1 else index.coerceAtMost(left.lastIndex)
        return copy(videos = left, index = now, order = order?.filter { it != gone }?.map { if (it > gone) it - 1 else it })
    }
}
