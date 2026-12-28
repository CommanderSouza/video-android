package local.video.android

import androidx.annotation.DrawableRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import local.video.core.Chapters
import local.video.core.Filters
import local.video.core.Fit
import local.video.core.Kind
import local.video.core.Repeat
import local.video.core.Times
import local.video.core.Track
import kotlin.math.roundToInt

/** A side panel on a wide screen, and a sheet from below on a tall one. */
@Composable
fun PanelSheet(panel: Panel, wide: Boolean, modifier: Modifier, content: @Composable ColumnScope.() -> Unit) {
    val round = MaterialTheme.shapes.extraLarge
    val none = CornerSize(0.dp)
    Surface(
        // Taps between its rows are not meant for the video
        (if (wide) modifier.fillMaxHeight().width(400.dp) else modifier.fillMaxWidth().heightIn(max = 520.dp)).clickable(remember { MutableInteractionSource() }, null) {},
        shape = if (wide) round.copy(topEnd = none, bottomEnd = none) else round.copy(bottomStart = none, bottomEnd = none), color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(Modifier.windowInsetsPadding(WindowInsets.safeDrawing.let { if (wide) it else WindowInsets(0) }).verticalScroll(rememberScrollState()).padding(vertical = 12.dp).then(if (wide) Modifier else Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only()))) {
            Text(stringResource(panel.title), Modifier.padding(horizontal = 28.dp, vertical = 8.dp), style = MaterialTheme.typography.titleLarge)
            content()
        }
    }
}

private fun WindowInsets.only() = object : WindowInsets {
    override fun getBottom(density: androidx.compose.ui.unit.Density) = this@only.getBottom(density)
    override fun getTop(density: androidx.compose.ui.unit.Density) = 0
    override fun getLeft(density: androidx.compose.ui.unit.Density, layoutDirection: androidx.compose.ui.unit.LayoutDirection) = this@only.getLeft(density, layoutDirection)
    override fun getRight(density: androidx.compose.ui.unit.Density, layoutDirection: androidx.compose.ui.unit.LayoutDirection) = this@only.getRight(density, layoutDirection)
}

private val Panel.title get() = when (this) {
    Panel.Subtitles -> R.string.subtitles
    Panel.Sound -> R.string.sound
    Panel.Queue -> R.string.queue
    Panel.Speed -> R.string.speed
    Panel.More -> R.string.more
    Panel.Chapters -> R.string.chapters_and_marks
    Panel.Picture -> R.string.picture
    Panel.Shape -> R.string.shape
    Panel.Sleep -> R.string.sleep
    Panel.About -> R.string.about_video
}

@Composable
fun PanelContent(panel: Panel, state: PlayerState, position: Long, all: State, controls: Controls, screen: Screen, onOpen: (Panel) -> Unit, onClose: () -> Unit) {
    val settings = all.settings
    when (panel) {
        Panel.Subtitles -> {
            val tracks = state.of(Kind.Subtitle)
            TrackList(tracks, state.subtitle, stringResource(R.string.off)) { controls.choose(Kind.Subtitle, it) }
            Section {
                row { Line(stringResource(R.string.add_subtitles), stringResource(R.string.add_subtitles_more), R.drawable.sym_file_open, onClick = { onClose(); screen.pickFile(false) }) }
                if (state.video?.isFile == true && all.access != Access.Files) row { FilesHint() }
            }
            Section(stringResource(R.string.timing)) { row { Delay(state.subtitleDelay, 100) { controls.delay(Kind.Subtitle, it) } } }
            if (tracks.size > 1) {
                Text(stringResource(R.string.second_subtitles), Modifier.padding(start = 28.dp, top = 14.dp), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.secondary)
                TrackList(tracks, state.second, stringResource(R.string.off)) { controls.choose(Kind.Subtitle, it, second = true) }
            }
            LetteringRows(settings.lettering) { new -> Store.change { it.copy(lettering = new) } }
        }

        Panel.Sound -> {
            TrackList(state.of(Kind.Sound), state.sound, stringResource(R.string.mute)) { controls.choose(Kind.Sound, it) }
            Section {
                row { SwitchLine(stringResource(R.string.level), stringResource(R.string.level_more), settings.level, R.drawable.sym_volume_up) { on -> Store.change { it.copy(level = on) } } }
                row { Line(stringResource(R.string.add_sound), null, R.drawable.sym_file_open, onClick = { onClose(); screen.pickFile(true) }) }
            }
            Section(stringResource(R.string.timing)) { row { Delay(state.soundDelay, 50) { controls.delay(Kind.Sound, it) } } }
        }

        Panel.Queue -> {
            Row(Modifier.padding(horizontal = 12.dp), Arrangement.spacedBy(8.dp)) {
                Chip(stringResource(R.string.shuffle), state.queue.shuffled, R.drawable.sym_shuffle) { controls.shuffle(!state.queue.shuffled) }
                RepeatChips(state.queue.repeat, controls)
            }
            val order = state.queue.order ?: state.queue.videos.indices.toList()
            Section {
                for (i in order) row {
                    val video = state.queue.videos[i]
                    val current = i == state.queue.index
                    Line(
                        Phone.title(video, settings.tidyNames), joined(video.duration.takeIf { it > 0 }?.let(Times::clock), if (all.seen[video.id]?.finished == true) stringResource(R.string.watched) else null),
                        if (current) R.drawable.sym_play_arrow_fill1 else NO_ICON, onClick = { controls.playAt(i) },
                    ) { if (!current) SymButton(R.drawable.sym_close, stringResource(R.string.take_out)) { controls.remove(i) } }
                }
            }
        }

        Panel.Speed -> {
            Section { row { Stepped(Times.speed(state.speed), state.speed.toFloat(), 0.25f..4f, { controls.speed((it * 20).roundToInt() / 20.0) }, { controls.speed(state.speed - 0.05) }, { controls.speed(state.speed + 0.05) }) } }
            Chips { for (speed in listOf(0.5, 0.75, 1.0, 1.25, 1.5, 1.75, 2.0, 2.5, 3.0)) Chip(Times.speed(speed), state.speed == speed) { controls.speed(speed) } }
            if (state.speed != settings.speed) Section { row { Line(stringResource(R.string.always_speed, Times.speed(state.speed)), stringResource(R.string.always_speed_now, Times.speed(settings.speed)), R.drawable.sym_bookmark, onClick = { Store.change { it.copy(speed = state.speed) } }) } }
        }

        Panel.Shape -> {
            Chips {
                for ((fit, text) in listOf(Fit.Whole to R.string.fit_whole, Fit.Fill to R.string.fit_fill, Fit.Stretch to R.string.fit_stretch))
                    Chip(stringResource(text), state.fit == fit && state.aspect.isEmpty()) { controls.fit(fit); Store.change { it.copy(fit = fit) } }
            }
            Text(stringResource(R.string.wrong_shape), Modifier.padding(start = 28.dp, top = 16.dp), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.secondary)
            Chips { for (aspect in listOf("16:9", "4:3", "18:9", "21:9", "2.35:1", "1:1")) Chip(aspect, state.aspect == aspect) { controls.aspect(if (state.aspect == aspect) "" else aspect) } }
            Section(stringResource(R.string.zoom)) {
                row {
                    val percent = (Math.pow(2.0, state.zoom.toDouble()) * 100).roundToInt()
                    Stepped("$percent %", state.zoom, -1f..3f, { controls.zoom(it, state.panX, state.panY) }, { controls.zoom(state.zoom - 0.05f, state.panX, state.panY) }, { controls.zoom(state.zoom + 0.05f, state.panX, state.panY) })
                }
                if (state.zoom != 0f || state.panX != 0f || state.panY != 0f) row { Line(stringResource(R.string.reset), null, R.drawable.sym_restart_alt, onClick = { controls.zoom(0f, 0f, 0f) }) }
            }
        }

        Panel.Chapters -> {
            val current = Chapters.current(state.chapters, position)
            if (state.chapters.isNotEmpty()) Section(stringResource(R.string.chapters)) {
                state.chapters.forEachIndexed { i, chapter ->
                    row {
                        Line(chapter.title.ifEmpty { stringResource(R.string.chapter_number, i + 1) }, null, if (i == current) R.drawable.sym_play_arrow_fill1 else NO_ICON, onClick = { controls.seek(chapter.time, exact = true) }) { Time(chapter.time) }
                    }
                }
            }
            Section(stringResource(R.string.marks)) {
                for (mark in state.marks) row {
                    Line(Times.clock(mark), null, R.drawable.sym_bookmark, onClick = { controls.seek(mark, exact = true) }) { SymButton(R.drawable.sym_delete, stringResource(R.string.delete)) { controls.unmark(mark) } }
                }
                row { Line(stringResource(R.string.mark_here), Times.clock(position), R.drawable.sym_bookmark_add, onClick = { controls.mark() }) }
            }
        }

        Panel.Picture -> PictureRows(state, settings, controls)

        Panel.Sleep -> {
            Chips {
                for (minutes in listOf(15, 30, 45, 60, 90)) Chip(stringResource(R.string.minutes, minutes), false) { controls.sleep(minutes); onClose() }
                Chip(stringResource(R.string.at_the_end), state.sleepAtEnd) { controls.sleep(null, !state.sleepAtEnd); onClose() }
            }
            val at = state.sleepAt
            if (at != null) Section {
                row {
                    val time = android.text.format.DateFormat.getTimeFormat(LocalContext.current).format(at)
                    Line(stringResource(R.string.sleeps_at, time), null, R.drawable.sym_bedtime) { SmallAct(stringResource(R.string.off)) { controls.sleep(null) } }
                }
            }
        }

        Panel.About -> {
            val video = state.video ?: return
            Section {
                row { Line(stringResource(R.string.file), video.name, R.drawable.sym_movie) }
                if (video.folder.isNotEmpty()) row { Line(stringResource(R.string.place), folderName(video), R.drawable.sym_folder) }
                if (state.width > 0) row { Line(stringResource(R.string.picture), joined("${state.width} × ${state.height}", state.of(Kind.Video).firstOrNull { it.selected }?.format, if (video.size > 0) size(video.size) else null), R.drawable.sym_aspect_ratio) }
                state.sound?.let { sound -> row { Line(stringResource(R.string.sound), joined(sound.codec.uppercase(), channels(sound), trackName(sound)), R.drawable.sym_graphic_eq) } }
                row { Line(stringResource(R.string.decoder), if (state.decoder.isEmpty()) stringResource(R.string.decoder_software) else stringResource(R.string.decoder_hardware, state.decoder), R.drawable.sym_memory) }
                row { SwitchLine(stringResource(R.string.statistics), stringResource(R.string.statistics_more), state.statistics, R.drawable.sym_info) { controls.statistics() } }
            }
        }

        Panel.More -> {
            Section {
                row { Line(stringResource(R.string.chapters_and_marks), chaptersLine(state), R.drawable.sym_toc, onClick = { onOpen(Panel.Chapters) }) }
                row { Line(stringResource(R.string.picture), stringResource(R.string.picture_more), R.drawable.sym_contrast, onClick = { onOpen(Panel.Picture) }) }
                row { Line(stringResource(R.string.sleep), sleepLine(state), R.drawable.sym_bedtime, onClick = { onOpen(Panel.Sleep) }) }
                row { Line(stringResource(R.string.about_video), null, R.drawable.sym_info, onClick = { onOpen(Panel.About) }) }
            }
            Section(stringResource(R.string.repeat)) {
                row { Row(Modifier.padding(12.dp), Arrangement.spacedBy(8.dp)) { RepeatChips(state.queue.repeat, controls) } }
                row {
                    val from = state.loopFrom
                    val to = state.loopTo
                    Line(
                        stringResource(R.string.loop_part),
                        when {
                            from == null -> stringResource(R.string.loop_start)
                            to == null -> stringResource(R.string.loop_end, Times.clock(from))
                            else -> stringResource(R.string.loop_clear, Times.clock(from), Times.clock(to))
                        },
                        R.drawable.sym_repeat, state.canSeek, onClick = { controls.loopHere() },
                    )
                }
            }
            if (state.hasPicture) Section(stringResource(R.string.frames)) {
                row {
                    Line(stringResource(R.string.frame_by_frame), Times.clock(position), R.drawable.sym_animated_images) {
                        SymButton(R.drawable.sym_chevron_left, stringResource(R.string.frame_back)) { controls.step(false) }
                        SymButton(R.drawable.sym_chevron_right, stringResource(R.string.frame_on)) { controls.step(true) }
                    }
                }
                row { Line(stringResource(R.string.screenshot), stringResource(R.string.screenshot_more), R.drawable.sym_photo_camera, onClick = { onClose(); controls.screenshot(false) }) }
                if (state.subtitle != null) row { Line(stringResource(R.string.screenshot_subtitles), null, R.drawable.sym_subtitles, onClick = { onClose(); controls.screenshot(true) }) }
            }
        }
    }
}

@Composable
private fun chaptersLine(state: PlayerState): String? = joined(
    if (state.chapters.size > 1) androidx.compose.ui.res.pluralStringResource(R.plurals.chapters_count, state.chapters.size, state.chapters.size) else null,
    if (state.marks.isNotEmpty()) androidx.compose.ui.res.pluralStringResource(R.plurals.marks_count, state.marks.size, state.marks.size) else null,
).ifEmpty { null }

@Composable
private fun sleepLine(state: PlayerState): String = when {
    state.sleepAtEnd -> stringResource(R.string.at_the_end)
    state.sleepAt != null -> stringResource(R.string.sleeps_at, android.text.format.DateFormat.getTimeFormat(LocalContext.current).format(state.sleepAt))
    else -> stringResource(R.string.off)
}

/** Brightness, contrast and so on, and what makes drawn films sharper. Also in the settings, where [state] is nobody's. */
@Composable
fun PictureRows(state: PlayerState?, settings: local.video.core.Settings, controls: Controls?) {
    val filters = settings.filters
    fun set(new: Filters) = if (controls != null) controls.filters(new) else Store.change { it.copy(filters = new) }
    Section(if (state == null) stringResource(R.string.picture) else null) {
        row { Level(stringResource(R.string.brightness), filters.brightness) { set(filters.copy(brightness = it)) } }
        row { Level(stringResource(R.string.contrast), filters.contrast) { set(filters.copy(contrast = it)) } }
        row { Level(stringResource(R.string.saturation), filters.saturation) { set(filters.copy(saturation = it)) } }
        row { Level(stringResource(R.string.gamma), filters.gamma) { set(filters.copy(gamma = it)) } }
        row { Level(stringResource(R.string.hue), filters.hue) { set(filters.copy(hue = it)) } }
        if (filters != Filters()) row { Line(stringResource(R.string.reset), null, R.drawable.sym_restart_alt, onClick = { set(Filters()) }) }
    }
    Section {
        row { SwitchLine(stringResource(R.string.deband), stringResource(R.string.deband_more), settings.deband, R.drawable.sym_wallpaper) { on -> Store.change { it.copy(deband = on) } } }
    }
    Text("Anime4K", Modifier.padding(start = 28.dp, top = 14.dp), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.secondary)
    Text(stringResource(R.string.anime4k_more), Modifier.padding(horizontal = 28.dp, vertical = 4.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Chips {
        for ((mode, text) in listOf("" to stringResource(R.string.off), "A" to "A", "B" to "B", "C" to "C", "AA" to "A+A", "BB" to "B+B", "CA" to "C+A")) Chip(text, settings.anime4k == mode) { Store.change { it.copy(anime4k = mode) } }
    }
    if (settings.anime4k.isNotEmpty()) Chips {
        for ((size, text) in listOf("S" to R.string.anime4k_fast, "M" to R.string.anime4k_middle, "L" to R.string.anime4k_fine)) Chip(stringResource(text), settings.anime4kSize == size) { Store.change { it.copy(anime4kSize = size) } }
    }
}

@Composable
private fun TrackList(tracks: List<Track>, selected: Track?, none: String, onSelect: (Track?) -> Unit) = Section {
    row { Line(none, null, if (selected == null) R.drawable.sym_check else NO_ICON, onClick = { onSelect(null) }) }
    for (track in tracks) row {
        val details = joined(
            track.format, if (track.kind == Kind.Sound) channels(track) else null, if (track.forced) stringResource(R.string.forced) else null, if (track.external.isNotEmpty()) stringResource(R.string.own_file) else null,
        )
        Line(trackName(track), details, if (selected?.id == track.id) R.drawable.sym_check else NO_ICON, onClick = { onSelect(track) })
    }
}

@Composable
private fun channels(track: Track): String? = when (track.channels) {
    0 -> null
    1 -> "Mono"
    2 -> "Stereo"
    6 -> "5.1"
    8 -> "7.1"
    else -> stringResource(R.string.channels, track.channels)
}

@Composable
private fun FilesHint() {
    val context = LocalContext.current
    Line(stringResource(R.string.files_hint), stringResource(R.string.files_hint_more), R.drawable.sym_folder, onClick = { askForFiles(context) })
}

@Composable
private fun Time(time: Long) = Text(Times.clock(time), Modifier.padding(end = 8.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

/** A delay in ms, a [step] at a time. */
@Composable
private fun Delay(delay: Long, step: Long, onChange: (Long) -> Unit) = Line(
    stringResource(if (delay == 0L) R.string.in_time else if (delay > 0) R.string.later else R.string.earlier, "%.2f".format(kotlin.math.abs(delay) / 1000.0)), null, R.drawable.sym_timer,
) {
    if (delay != 0L) SymButton(R.drawable.sym_restart_alt, stringResource(R.string.reset)) { onChange(0) }
    SymButton(R.drawable.sym_remove, stringResource(R.string.sooner)) { onChange(delay - step) }
    SymButton(R.drawable.sym_add, stringResource(R.string.delay_more)) { onChange(delay + step) }
}

/** A value with a slider, and buttons for a little less and more. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Stepped(text: String, value: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit, onLess: () -> Unit, onMore: () -> Unit) = Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
    SymButton(R.drawable.sym_remove, stringResource(R.string.less), onClick = onLess)
    Slider(value.coerceIn(range), onChange, Modifier.weight(1f), valueRange = range)
    SymButton(R.drawable.sym_add, stringResource(R.string.more_of_it), onClick = onMore)
    Text(text, Modifier.widthIn(min = 56.dp), style = MaterialTheme.typography.titleMedium, maxLines = 1)
}

/** A named value from -100 to 100. */
@Composable
private fun Level(name: String, value: Int, onChange: (Int) -> Unit) = Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 16.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
    Text(name, Modifier.width(104.dp), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    Slider(value.toFloat(), { onChange(it.roundToInt()) }, Modifier.weight(1f), valueRange = -100f..100f)
    Text("$value", Modifier.padding(start = 12.dp).width(36.dp), style = MaterialTheme.typography.bodyMedium)
}

@Composable
private fun RepeatChips(repeat: Repeat, controls: Controls) {
    Chip(stringResource(R.string.repeat_all), repeat == Repeat.All, R.drawable.sym_repeat) { controls.repeat(if (repeat == Repeat.All) Repeat.Off else Repeat.All) }
    Chip(stringResource(R.string.repeat_one), repeat == Repeat.One, R.drawable.sym_repeat_one) { controls.repeat(if (repeat == Repeat.One) Repeat.Off else Repeat.One) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Chips(content: @Composable () -> Unit) = FlowRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), Arrangement.spacedBy(8.dp)) { content() }

@Composable
fun Chip(text: String, selected: Boolean, @DrawableRes icon: Int? = null, onClick: () -> Unit) = FilterChip(
    selected, onClick, { Text(text, maxLines = 1) }, shape = MaterialTheme.shapes.small, leadingIcon = if (icon == null) null else ({ Sym(icon, null, Modifier.size(18.dp)) }),
)
