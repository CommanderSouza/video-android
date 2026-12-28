package local.video.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WatchingTest {
    private fun video(name: String, folder: String = "/m/Show", size: Long = 1000) = Video("$folder/$name", name, folder, size, 1_440_000)
    private val show = (1..11).map { video("Show.S01E%02d.mkv".format(it), size = 1000L + it) }
    private fun seen(video: Video, at: Long, position: Long = 0, finished: Boolean = false) = Seen(video, position, 1_440_000, finished, at)

    @Test fun finished() {
        assertTrue(Watching.isFinished(1_430_000, 1_440_000))
        assertTrue(Watching.isFinished(1_385_000, 1_440_000)) // the credits
        assertFalse(Watching.isFinished(560_000, 600_000))
        assertTrue(Watching.isFinished(575_000, 600_000))
        assertFalse(Watching.isFinished(5, 0))
    }

    @Test fun starts() {
        assertEquals(0, Watching.startAt(null))
        assertEquals(0, Watching.startAt(seen(show[0], 1, 3_000)))
        assertEquals(58_000, Watching.startAt(seen(show[0], 1, 60_000)))
        assertEquals(0, Watching.startAt(seen(show[0], 1, 1_430_000, finished = true)))
    }

    @Test fun `the next part follows the last one that was watched`() {
        val going = Watching.going(show, listOf(seen(show[0], 1, finished = true), seen(show[1], 2, finished = true)))
        assertEquals(listOf(show[2].id), going.map { it.video.id })
        assertTrue(going.single().next)
    }

    @Test fun `ten follows nine`() = assertEquals(listOf(show[9].id), Watching.going(show, listOf(seen(show[8], 1, finished = true))).map { it.video.id })

    @Test fun `a part left in the middle comes instead of the next one`() {
        val going = Watching.going(show, listOf(seen(show[0], 1, finished = true), seen(show[1], 2, 60_000)))
        assertEquals(listOf(show[1].id), going.map { it.video.id })
        assertFalse(going.single().next)
    }

    @Test fun `nothing follows the last one, or a clip of the camera`() {
        assertEquals(emptyList(), Watching.going(show, listOf(seen(show.last(), 1, finished = true))))
        val clips = listOf(video("VID_20261224_183000.mp4"), video("VID_20261224_183100.mp4"))
        assertEquals(emptyList(), Watching.going(clips, listOf(seen(clips[0], 1, finished = true))))
    }

    @Test fun `a deleted part still leads to the next`() = assertEquals(listOf(show[3].id), Watching.going(show.drop(3), listOf(seen(show[2], 1, finished = true))).map { it.video.id })

    @Test fun `deleted files are not offered, but streams are`() {
        val web = Video("https://x/film.mkv", "film.mkv")
        assertEquals(listOf(web.id), Watching.going(emptyList(), listOf(seen(show[0], 1, 60_000), seen(web, 2, 60_000))).map { it.video.id })
    }

    @Test fun `a moved file keeps its place`() {
        val old = seen(show[0], 1, 60_000)
        val now = show[0].copy(id = "/m/Other/new name.mkv", name = "new name.mkv", folder = "/m/Other")
        val moved = Watching.moved(listOf(now, show[1]), mapOf(old.video.id to old))
        assertEquals(setOf(now.id), moved.keys)
        assertEquals(60_000, moved.getValue(now.id).position)
        // Two that could be it: neither
        assertEquals(setOf(old.video.id), Watching.moved(listOf(now, now.copy(id = "/m/copy.mkv")), mapOf(old.video.id to old)).keys)
    }

    @Test fun trims() {
        val seen = show.mapIndexed { i, video -> seen(video, i.toLong()) }.associateBy { it.video.id }
        val marked = seen + (show[0].id to seen.getValue(show[0].id).copy(marks = listOf(5L)))
        assertEquals(setOf(show[0].id, show[9].id, show[10].id), Watching.trimmed(marked, 2).keys)
    }

    @Test fun queue() {
        val queue = Queue(show, 0)
        assertEquals(1, queue.next())
        assertNull(queue.previous())
        assertNull(queue.at(10).after())
        assertEquals(0, queue.at(10).copy(repeat = Repeat.All).after())
        assertEquals(4, queue.at(4).copy(repeat = Repeat.One).after())
        assertEquals(5, queue.at(4).copy(repeat = Repeat.One).next())
        assertNull(Queue(show.take(1)).copy(repeat = Repeat.All).next())
        assertEquals(0, Queue(show.take(1)).copy(repeat = Repeat.All).after())
    }

    @Test fun `shuffled, each plays once`() {
        var queue = Queue(show, 3).shuffle(true, kotlin.random.Random(1))
        val played = mutableListOf(queue.index)
        while (true) queue = queue.at(queue.next() ?: break).also { played += it.index }
        assertEquals(show.indices.toList(), played.sorted())
        assertEquals(3, played.first())
    }

    @Test fun `queue edits keep the current one`() {
        val extra = video("extra.mkv")
        val added = Queue(show.take(3), 1).playNext(extra)
        assertEquals(extra, added.videos[2])
        assertEquals(show[1], added.current)
        val shuffled = Queue(show, 3).shuffle(true, kotlin.random.Random(2)).playNext(extra)
        assertEquals(extra, shuffled.at(shuffled.next()!!).current)
        assertEquals((0..11).toList(), shuffled.order!!.sorted())
        assertEquals(show[1], Queue(show, 1).without(0).current)
        assertEquals(show[2], Queue(show, 1).without(1).current)
        assertEquals((0..9).toList(), Queue(show, 3).shuffle(true).without(5).order!!.sorted())
    }
}
