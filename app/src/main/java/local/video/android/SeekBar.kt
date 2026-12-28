package local.video.android

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import local.escale.theme.EscaleTheme
import local.video.core.Times

/**
 * The bar under the video: a gap at every chapter, what is loaded already, marks, and the part that loops. While a finger moves
 * on it, [onMove] gets the position under it, and [onDone] the last one.
 */
@Composable
fun SeekBar(state: PlayerState, position: Long, onMove: (Long) -> Unit, onDone: (Long) -> Unit, modifier: Modifier = Modifier) {
    val duration = state.duration
    val colors = MaterialTheme.colorScheme
    val move by rememberUpdatedState(onMove)
    val done by rememberUpdatedState(onDone)
    val label = stringResource(R.string.position)
    val corner = EscaleTheme.scaled(4.dp)
    val enabled = duration > 0 && state.canSeek
    Canvas(
        modifier.fillMaxWidth().height(40.dp).semantics {
            contentDescription = label
            stateDescription = Times.clock(position)
            progressBarRangeInfo = ProgressBarRangeInfo(position.toFloat(), 0f..duration.toFloat().coerceAtLeast(1f))
            if (enabled) setProgress { done(it.toLong()); true }
        }.pointerInput(enabled, duration) {
            if (!enabled) return@pointerInput
            awaitEachGesture {
                val down = awaitFirstDown()
                fun at(x: Float) = (x / size.width).coerceIn(0f, 1f).toDouble().times(duration).toLong()
                down.consume()
                var last = at(down.position.x)
                move(last)
                while (true) {
                    val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                    change.consume()
                    if (!change.pressed) break
                    at(change.position.x).let { if (it != last) { last = it; move(it) } }
                }
                done(last)
            }
        }
    ) {
        fun x(time: Long) = if (duration <= 0) 0f else size.width * (time.toFloat() / duration).coerceIn(0f, 1f)
        val gap = 2.dp.toPx()
        val starts = (listOf(0L) + state.chapters.map { it.time }.filter { it in 1 until duration }).distinct().sorted()
        // Hundreds of chapters would leave nothing but gaps
        val parts = if (starts.size * gap * 3 > size.width) listOf(0L) else starts
        val radius = CornerRadius(corner.toPx())
        parts.forEachIndexed { i, start ->
            val left = x(start) + if (i > 0) gap / 2 else 0f
            val right = if (i == parts.lastIndex) size.width else x(parts[i + 1]) - gap / 2
            line(left, right, Color.White.copy(alpha = 0.3f), radius)
            line(left, minOf(right, x(state.cached)), Color.White.copy(alpha = 0.35f), radius)
            line(left, minOf(right, x(position)), colors.primary, radius)
        }
        val from = state.loopFrom
        if (from != null) line(x(from), state.loopTo?.let(::x) ?: (x(from) + gap), colors.tertiary.copy(alpha = 0.8f), radius)
        for (mark in state.marks) drawRect(colors.tertiary, Offset(x(mark) - gap / 2, center.y - 8.dp.toPx()), Size(gap, 16.dp.toPx()))
        if (enabled) {
            val thumb = Size(4.dp.toPx(), 22.dp.toPx())
            drawRoundRect(colors.primary, Offset((x(position) - thumb.width / 2).coerceIn(0f, size.width - thumb.width), center.y - thumb.height / 2), thumb, CornerRadius(minOf(corner.toPx(), 2.dp.toPx())))
        }
    }
}

private fun DrawScope.line(left: Float, right: Float, color: Color, radius: CornerRadius) {
    val height = 6.dp.toPx()
    if (right > left) drawRoundRect(color, Offset(left, center.y - height / 2), Size(right - left, height), radius)
}
