package local.video.android

import local.video.core.Chapter
import local.video.core.Filters
import local.video.core.Fit
import local.video.core.Kind
import local.video.core.Queue
import local.video.core.Repeat
import local.video.core.Track

/** What the player shows. Times are in ms. */
data class PlayerState(
    val queue: Queue = Queue(), val title: String = "", val loaded: Boolean = false, val paused: Boolean = true, val waiting: Boolean = false, val ended: Boolean = false,
    /** Why the video does not play, as mpv says it. */
    val failure: String? = null,
    val duration: Long = 0, val cached: Long = 0, val canSeek: Boolean = true, val speed: Double = 1.0, val tracks: List<Track> = emptyList(), val chapters: List<Chapter> = emptyList(),
    /** As the picture is shown, after turning and stretching. */
    val width: Int = 0, val height: Int = 0,
    val fit: Fit = Fit.Whole, val aspect: String = "", val zoom: Float = 0f, val panX: Float = 0f, val panY: Float = 0f,
    val loopFrom: Long? = null, val loopTo: Long? = null, val marks: List<Long> = emptyList(),
    val soundDelay: Long = 0, val subtitleDelay: Long = 0,
    /** Where it went on, until the user has seen it. */
    val resumed: Long? = null,
    /** When it stops by itself, by the clock; [sleepAtEnd] waits for the end of the video. */
    val sleepAt: Long? = null, val sleepAtEnd: Boolean = false,
    /** What decodes the picture, empty for the processor. */
    val decoder: String = "", val statistics: Boolean = false,
) {
    val playing get() = !paused && !ended && loaded
    val video get() = queue.current
    fun of(kind: Kind) = tracks.filter { it.kind == kind }
    val second get() = tracks.firstOrNull { it.kind == Kind.Subtitle && it.selected && it.place == 1 }
    val subtitle get() = tracks.firstOrNull { it.kind == Kind.Subtitle && it.selected && it.place == 0 }
    val sound get() = tracks.firstOrNull { it.kind == Kind.Sound && it.selected }

    /** False for music, and for a cover picture in it. */
    val hasPicture get() = tracks.any { it.kind == Kind.Video && !it.picture }
}

/** What the player's screen can ask for. */
interface Controls {
    fun toggle()
    fun pause()
    fun play()

    /** Goes to [position]; [exact] takes longer than the next key frame. */
    fun seek(position: Long, exact: Boolean = false)
    fun jump(by: Long)
    fun step(forward: Boolean)
    fun next()
    fun previous()
    fun playAt(index: Int)
    fun remove(index: Int)
    fun speed(speed: Double)

    /** For as long as a finger rests on the screen; null goes back. */
    fun hurry(speed: Double?)
    fun choose(kind: Kind, track: Track?, second: Boolean = false)
    fun addFile(kind: Kind, address: String, name: String)
    fun delay(kind: Kind, ms: Long)
    fun fit(fit: Fit)
    fun aspect(aspect: String)
    fun zoom(zoom: Float, panX: Float, panY: Float)
    fun loopHere()
    fun mark()
    fun unmark(position: Long)
    fun repeat(repeat: Repeat)
    fun shuffle(on: Boolean)
    fun sleep(minutes: Int?, atEnd: Boolean = false)
    fun filters(filters: Filters)
    fun screenshot(withSubtitles: Boolean)
    fun statistics()
    fun seenResume()
}
