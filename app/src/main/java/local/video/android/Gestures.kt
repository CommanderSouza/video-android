package local.video.android

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroidSize
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventTimeoutCancellationException
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import local.video.core.Settings
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.roundToInt

/** What a finger on the video shows while it moves. */
sealed interface Hint {
    data class Light(val part: Float) : Hint
    data class Volume(val percent: Int) : Hint
    data class Seek(val from: Long, val to: Long) : Hint

    /** Jumps by double taps, added up. */
    data class Jump(val by: Long) : Hint
    data class Speed(val speed: Double) : Hint
    data class Zoom(val percent: Int) : Hint
}

/** What the gestures work on. */
interface Touch {
    fun tap()
    fun toggle()
    fun jump(by: Long)
    fun hint(hint: Hint?)

    /** A swipe through the time, and its end. */
    fun sweep(to: Long, done: Boolean)
    fun hurry(speed: Double?)
    fun zoom(zoom: Float, panX: Float, panY: Float)
    var light: Float?
    var volume: Int
    val loudest: Int
    val position: Long
    val duration: Long
    val canSeek: Boolean
    val playing: Boolean
    val zoomed: Triple<Float, Float, Float>
}

private enum class Mode { Open, Nothing, Seek, Light, Volume, Hold, Pinch }

/**
 * A tap shows the controls, a double tap jumps at the sides and pauses in the middle. Swipes seek, and change light and volume.
 * A finger that rests makes it faster, two fingers zoom.
 */
@Composable
fun Modifier.gestures(settings: Settings, enabled: Boolean, touch: Touch): Modifier {
    val target by rememberUpdatedState(touch)
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val taps = remember { Taps() }
    return pointerInput(settings, enabled) {
        val slop = viewConfiguration.touchSlop
        val edge = 28.dp.toPx() // where Android's own gestures begin
        awaitEachGesture {
            val down = awaitFirstDown()
            val start = down.position
            val began = down.uptimeMillis
            val inside = start.y > edge && start.y < size.height - edge
            var mode = Mode.Open
            var moved = Offset.Zero
            var spread = 0f
            var from = 0L
            var to = 0L
            var light = 0f
            var volume = 0
            var speed = settings.holdSpeed
            var steps = 0
            var zoom = target.zoomed
            var now = began

            while (true) {
                val event = if (mode == Mode.Open) {
                    val left = viewConfiguration.longPressTimeoutMillis - (now - began)
                    try {
                        withTimeout(left.coerceAtLeast(1)) { awaitPointerEvent() }
                    } catch (_: PointerEventTimeoutCancellationException) {
                        if (enabled && settings.holdSpeed > 0 && target.playing) {
                            mode = Mode.Hold
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            target.hurry(speed)
                            target.hint(Hint.Speed(speed))
                        } else mode = Mode.Nothing
                        continue
                    }
                } else awaitPointerEvent()
                val pressed = event.changes.filter { it.pressed }
                now = event.changes.maxOf { it.uptimeMillis }
                if (pressed.isEmpty()) break
                if (pressed.size > 1) {
                    if (mode == Mode.Open && enabled && settings.pinch) mode = Mode.Pinch
                    if (mode == Mode.Pinch) {
                        spread += abs(1 - event.calculateZoom()) * event.calculateCentroidSize()
                        moved += event.calculatePan()
                        if (spread > slop || moved.getDistance() > slop) {
                            // mpv counts zoom in powers of two, and moves the picture in parts of its size
                            val by = event.calculateZoom().takeIf { it > 0 } ?: 1f
                            val pan = event.calculatePan()
                            val factor = Math.pow(2.0, zoom.first.toDouble()).toFloat()
                            zoom = Triple((zoom.first + ln(by) / ln(2f)).coerceIn(-1f, 3f), (zoom.second + pan.x / size.width / factor).coerceIn(-1f, 1f), (zoom.third + pan.y / size.height / factor).coerceIn(-1f, 1f))
                            // Close to its own size, it snaps there
                            val shown = if (abs(zoom.first) < 0.06f) Triple(0f, 0f, 0f) else zoom
                            target.zoom(shown.first, shown.second, shown.third)
                            target.hint(Hint.Zoom((Math.pow(2.0, shown.first.toDouble()) * 100).roundToInt()))
                        }
                    }
                    event.changes.forEach { it.consume() }
                    continue
                }
                val change = pressed.first()
                val by = change.position - start
                if (mode == Mode.Open && by.getDistance() > slop) {
                    val right = start.x > size.width / 2
                    mode = when {
                        !enabled || !inside -> Mode.Nothing
                        abs(by.x) > abs(by.y) -> if (settings.swipeSeek && target.canSeek && target.duration > 0) Mode.Seek else Mode.Nothing
                        right != settings.swapSides -> if (settings.swipeVolume) Mode.Volume else Mode.Nothing
                        else -> if (settings.swipeLight) Mode.Light else Mode.Nothing
                    }
                    from = target.position
                    light = target.light ?: 0.5f
                    volume = target.volume
                }
                when (mode) {
                    Mode.Seek -> {
                        // The whole width is a tenth of the video, from one to five minutes
                        val width = (target.duration / 10).coerceIn(60_000, 300_000)
                        to = (from + (by.x / size.width * width).toLong()).coerceIn(0, target.duration)
                        target.sweep(to, done = false)
                        target.hint(Hint.Seek(from, to))
                    }
                    Mode.Light -> (light - by.y / (size.height * 0.7f)).coerceIn(0f, 1f).let {
                        target.light = it
                        target.hint(Hint.Light(it))
                    }
                    Mode.Volume -> (volume - by.y / (size.height * 0.7f) * 100).roundToInt().coerceIn(0, target.loudest).let {
                        target.volume = it
                        target.hint(Hint.Volume(it))
                    }
                    Mode.Hold -> {
                        val step = (by.x / 48.dp.toPx()).toInt()
                        if (step != steps) {
                            steps = step
                            speed = (settings.holdSpeed + step * 0.25).coerceIn(0.25, 4.0)
                            target.hurry(speed)
                            target.hint(Hint.Speed(speed))
                        }
                    }
                    else -> Unit
                }
                if (mode != Mode.Open) event.changes.forEach { it.consume() }
            }
            when (mode) {
                Mode.Open -> {
                    val side = if (start.x < size.width * 0.35f) -1 else if (start.x > size.width * 0.65f) 1 else 0
                    taps.tap(now, side, enabled, settings.jump * 1000L, { block -> scope.launch { block() } }, target)
                }
                Mode.Hold -> target.hurry(null)
                Mode.Seek -> target.sweep(to, done = true)
                else -> Unit
            }
            if (mode != Mode.Open) target.hint(null)
        }
    }
}

/** Tells single taps from double ones, and adds up those that follow. */
private class Taps {
    private var last = 0L
    private var side = 0
    private var sum = 0L
    private var waiting: Job? = null

    fun tap(now: Long, at: Int, enabled: Boolean, jump: Long, launch: (suspend kotlinx.coroutines.CoroutineScope.() -> Unit) -> Job, touch: Touch) {
        val again = at == side && now - last < if (sum != 0L) 800 else 300
        waiting?.cancel()
        last = now
        side = at
        if (!again) {
            sum = 0
            waiting = launch {
                delay(300)
                touch.tap()
            }
            return
        }
        if (at == 0) {
            last = 0
            if (enabled) touch.toggle()
        } else if (enabled && touch.canSeek) {
            sum += at * jump
            touch.jump(at * jump)
            touch.hint(Hint.Jump(sum))
            waiting = launch {
                delay(800)
                sum = 0
                touch.hint(null)
            }
        }
    }
}
