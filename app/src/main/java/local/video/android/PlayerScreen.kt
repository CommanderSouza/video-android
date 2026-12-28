package local.video.android

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.withContext
import local.video.core.Chapters
import local.video.core.Fit
import local.video.core.Kind
import local.video.core.Settings
import local.video.core.Times

/** What opens beside or below the video. */
enum class Panel { Subtitles, Sound, Queue, Speed, More, Chapters, Picture, Shape, Sleep, About }

/** Everything over the video. */
@Composable
fun PlayerScreen(state: PlayerState, positions: StateFlow<Long>, all: State, controls: Controls, screen: Screen) {
    val snack = remember { SnackbarHostState() }
    val resources = LocalResources.current
    LaunchedEffect(Unit) { Store.said.collect { snack.showSnackbar(resources.getString(it)) } }
    var shown by remember { mutableStateOf(true) }
    var locked by remember { mutableStateOf(false) }
    var panel by remember { mutableStateOf<Panel?>(null) }
    var touched by remember { mutableIntStateOf(0) }
    var sweep by remember { mutableStateOf<Long?>(null) }
    var hint by remember { mutableStateOf<Hint?>(null) }
    val position by positions.collectAsStateWithLifecycle()
    // They go by themselves, but not while someone is busy with them
    LaunchedEffect(shown, state.playing, touched, panel, sweep, locked) {
        if (shown && panel == null && sweep == null && (state.playing || locked)) {
            delay(if (locked) 2_000 else 4_000)
            shown = false
        }
    }
    LaunchedEffect(shown, locked) { screen.bars(shown && !locked) }
    BackHandler(locked) { shown = true }
    BackHandler(panel != null) { panel = null }

    val now by rememberUpdatedState(state)
    val settings by rememberUpdatedState(all.settings)
    val touch = remember(controls, screen) {
        object : Touch {
            override fun tap() {
                if (panel != null) panel = null else shown = !shown
            }

            override fun toggle() = controls.toggle()
            override fun jump(by: Long) = controls.jump(by)
            override fun hint(new: Hint?) {
                hint = new
            }

            override fun sweep(to: Long, done: Boolean) {
                sweep = if (done) null else to
                if (done) controls.seek(to, exact = true)
            }

            override fun hurry(speed: Double?) = controls.hurry(speed)
            override fun zoom(zoom: Float, panX: Float, panY: Float) = controls.zoom(zoom, panX, panY)
            override var light by screen::light
            override var volume by screen::volume
            override val loudest get() = screen.loudest
            override val position get() = positions.value
            override val duration get() = now.duration
            override val canSeek get() = now.canSeek && now.loaded
            override val playing get() = now.playing
            override val zoomed get() = Triple(now.zoom, now.panX, now.panY)
        }
    }
    val preview = rememberPreview(state, settings, sweep, controls)

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth > maxHeight
        Box(Modifier.fillMaxSize().gestures(all.settings, !locked && state.failure == null, touch))
        PlayerOverlay(
            state, sweep ?: position, all.settings, shown, locked, wide, hint, preview.takeIf { sweep != null }, controls, screen,
            onTouch = { touched++ }, onLock = { locked = it; shown = true }, onPanel = { panel = it }, onSweep = { to, done -> touch.sweep(to, done) },
        )
        val open = panel
        if (open != null) {
            // A tap beside it closes it
            Box(Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() }, null) { panel = null })
            PanelSheet(open, wide, Modifier.align(if (wide) Alignment.CenterEnd else Alignment.BottomCenter)) {
                PanelContent(open, state, position, all, controls, screen, onOpen = { panel = it }, onClose = { panel = null })
            }
        }
        SnackbarHost(snack, Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.safeDrawing).padding(bottom = 96.dp).widthIn(max = 480.dp))
    }
}

/** The picture at the place where a finger is, from a second look into the file. A stream shows it by going there instead. */
@Composable
private fun rememberPreview(state: PlayerState, settings: Settings, sweep: Long?, controls: Controls): Bitmap? {
    val context = LocalContext.current
    var picture by remember(state.video?.id) { mutableStateOf<Bitmap?>(null) }
    val wanted by rememberUpdatedState(sweep)
    val path = state.video?.takeIf { it.isFile && settings.previews && state.hasPicture }?.id
    LaunchedEffect(path, state.loaded) {
        if (!state.loaded) return@LaunchedEffect
        snapshotFlow { wanted }.filterNotNull().conflate().collect { to ->
            if (path != null) picture = withContext(Dispatchers.IO) { Thumbs.frame(context, path, to, 320, hardware = false) }
            else {
                controls.seek(to)
                delay(250) // a server needs its time
            }
        }
    }
    return picture
}

/** The controls themselves, without anything that remembers. */
@Composable
fun PlayerOverlay(
    state: PlayerState, position: Long, settings: Settings, shown: Boolean, locked: Boolean, wide: Boolean, hint: Hint?, preview: Bitmap?, controls: Controls, screen: Screen,
    onTouch: () -> Unit, onLock: (Boolean) -> Unit, onPanel: (Panel) -> Unit, onSweep: (Long, Boolean) -> Unit,
) = Box(Modifier.fillMaxSize()) {
    val inside = Modifier.windowInsetsPadding(WindowInsets.safeDrawing)
    if (state.waiting && state.failure == null) CircularProgressIndicator(Modifier.align(Alignment.Center).size(72.dp), Color.White, 4.dp)

    AnimatedVisibility(shown && !locked, enter = fadeIn(), exit = fadeOut()) {
        Box(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxWidth().height(140.dp).background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.7f), Color.Transparent))))
            Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(200.dp).background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.8f)))))
            Box(Modifier.fillMaxSize().then(inside).padding(horizontal = 8.dp)) {
                TopRow(state, position, Modifier.align(Alignment.TopCenter), screen, onPanel)
                if (state.failure == null) MiddleRow(state, settings, Modifier.align(Alignment.Center), controls, onTouch)
                if (state.failure == null) BottomRows(state, position, settings, wide, preview, Modifier.align(Alignment.BottomCenter), controls, screen, onTouch, onLock, onPanel, onSweep)
            }
        }
    }
    AnimatedVisibility(shown && locked, Modifier.align(Alignment.CenterStart).then(inside).padding(24.dp).background(Color.Black.copy(alpha = 0.5f), MaterialTheme.shapes.medium), enter = fadeIn(), exit = fadeOut()) {
        OverButton(R.drawable.sym_lock_open, stringResource(R.string.unlock), size = 56.dp) { onLock(false) }
    }
    // Offers that come and go by themselves
    val skip = if (settings.skipButton && state.loaded && !locked) Chapters.skip(state.chapters, position, state.duration) else null
    val offers = @Composable {
        state.resumed?.let { at ->
            LaunchedEffect(at) {
                delay(6_000)
                controls.seenResume()
            }
            Offer(stringResource(R.string.went_on_at, Times.clock(at)), stringResource(R.string.from_start), R.drawable.sym_replay) { controls.seek(0) }
        }
        if (skip != null) Offer(null, stringResource(R.string.skip, state.chapters[Chapters.current(state.chapters, position)].title), R.drawable.sym_skip_next_fill1) {
            if (skip >= state.duration && state.queue.next() != null) controls.next() else controls.seek(skip, exact = true)
        }
    }
    val corner = Modifier.align(Alignment.BottomEnd).then(inside).padding(end = 16.dp, bottom = if (shown && !locked) 104.dp else 32.dp)
    if (wide) Row(corner, Arrangement.spacedBy(8.dp)) { offers() } else Column(corner, Arrangement.spacedBy(8.dp), Alignment.End) { offers() }
    if (hint != null) HintCard(hint, Modifier.align(Alignment.TopCenter).then(inside).padding(top = 72.dp), if (hint is Hint.Seek) preview else null)
    if (state.failure != null) Failed(state, Modifier.align(Alignment.Center).then(inside).padding(24.dp), controls, screen)
}

@Composable
private fun TopRow(state: PlayerState, position: Long, modifier: Modifier, screen: Screen, onPanel: (Panel) -> Unit) = Row(modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
    OverButton(R.drawable.sym_arrow_back, stringResource(R.string.back)) { screen.leave() }
    Column(Modifier.weight(1f).padding(horizontal = 8.dp)) {
        Text(state.title, color = Color.White, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        val chapter = state.chapters.getOrNull(Chapters.current(state.chapters, position))?.title
        val place = if (state.queue.videos.size > 1) stringResource(R.string.place_of, state.queue.index + 1, state.queue.videos.size) else null
        val line = joined(place, chapter)
        if (line.isNotEmpty()) Text(line, color = Color.White.copy(alpha = 0.75f), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    if (state.queue.videos.size > 1) OverButton(R.drawable.sym_playlist_play, stringResource(R.string.queue)) { onPanel(Panel.Queue) }
    if (state.failure == null) {
        OverButton(R.drawable.sym_graphic_eq, stringResource(R.string.sound)) { onPanel(Panel.Sound) }
        OverButton(if (state.subtitle == null && state.second == null) R.drawable.sym_subtitles_off else R.drawable.sym_subtitles, stringResource(R.string.subtitles)) { onPanel(Panel.Subtitles) }
        OverButton(R.drawable.sym_more_vert, stringResource(R.string.more)) { onPanel(Panel.More) }
    }
}

@Composable
private fun MiddleRow(state: PlayerState, settings: Settings, modifier: Modifier, controls: Controls, onTouch: () -> Unit) = Row(modifier, Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
    val several = state.queue.videos.size > 1
    if (several) OverButton(R.drawable.sym_skip_previous_fill1, stringResource(R.string.previous), size = 56.dp) { onTouch(); controls.previous() }
    if (state.canSeek) OverButton(R.drawable.sym_fast_rewind, stringResource(R.string.back_seconds, settings.jump), size = 56.dp) { onTouch(); controls.jump(-settings.jump * 1000L) }
    // The ring for loading takes its place
    if (state.waiting && !state.paused) Spacer(Modifier.size(80.dp))
    else Surface(controls::toggle.let { toggle -> { onTouch(); toggle() } }, Modifier.size(80.dp), shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary) {
        Box(contentAlignment = Alignment.Center) {
            val (icon, text) = when {
                state.ended -> R.drawable.sym_replay to R.string.from_start
                state.paused -> R.drawable.sym_play_arrow_fill1 to R.string.play
                else -> R.drawable.sym_pause_fill1 to R.string.pause
            }
            Icon(painterResource(icon), stringResource(text), Modifier.size(44.dp))
        }
    }
    if (state.canSeek) OverButton(R.drawable.sym_fast_forward, stringResource(R.string.on_seconds, settings.jump), size = 56.dp) { onTouch(); controls.jump(settings.jump * 1000L) }
    if (several) OverButton(R.drawable.sym_skip_next_fill1, stringResource(R.string.next), size = 56.dp, enabled = state.queue.next() != null) { onTouch(); controls.next() }
}

@Composable
private fun BottomRows(
    state: PlayerState, position: Long, settings: Settings, wide: Boolean, preview: Bitmap?, modifier: Modifier, controls: Controls, screen: Screen, onTouch: () -> Unit, onLock: (Boolean) -> Unit, onPanel: (Panel) -> Unit, onSweep: (Long, Boolean) -> Unit,
) = Column(modifier.fillMaxWidth()) {
    var dragging by remember { mutableStateOf(false) }
    var left by remember { mutableStateOf(false) }
    if (dragging) BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
        val part = if (state.duration > 0) position.toFloat() / state.duration else 0f
        val card = 176.dp
        Column(
            Modifier.offset(x = (maxWidth * part - card / 2).coerceIn(0.dp, maxWidth - card)).width(card).padding(bottom = 4.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (preview != null) Image(preview.asImageBitmap(), null, Modifier.fillMaxWidth().heightIn(max = 120.dp).clip(MaterialTheme.shapes.small), contentScale = ContentScale.Fit)
            state.chapters.getOrNull(Chapters.current(state.chapters, position))?.title?.takeIf { it.isNotEmpty() }?.let { Text(it, color = Color.White, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            Text(Times.clock(position), color = Color.White, style = MaterialTheme.typography.titleMedium)
        }
    }
    val hours = state.duration >= 3_600_000
    Row(Modifier.padding(horizontal = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        val style = MaterialTheme.typography.labelLarge
        Text(Times.clock(position, hours), color = Color.White, style = style)
        SeekBar(state, position, { dragging = true; onSweep(it, false) }, { dragging = false; onTouch(); onSweep(it, true) }, Modifier.weight(1f))
        if (state.duration > 0) Text(
            if (left) "-" + Times.clock((state.duration - position).coerceAtLeast(0), hours) else Times.clock(state.duration, hours),
            Modifier.clickable { left = !left; onTouch() }, color = Color.White, style = style,
        ) else Text(stringResource(R.string.live), color = Color.White, style = style)
    }
    Row(Modifier.fillMaxWidth().padding(bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        OverButton(R.drawable.sym_lock, stringResource(R.string.lock)) { onLock(true) }
        OverButton(R.drawable.sym_screen_rotation, stringResource(R.string.turn)) { onTouch(); screen.turn() }
        Box(Modifier.heightIn(min = 48.dp).widthIn(min = 48.dp).clip(MaterialTheme.shapes.small).clickable { onPanel(Panel.Speed) }, Alignment.Center) {
            Text(Times.speed(state.speed), color = if (state.speed == 1.0) Color.White else MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleMedium)
        }
        Spacer(Modifier.weight(1f))
        if (state.sleepAt != null || state.sleepAtEnd) OverButton(R.drawable.sym_bedtime, stringResource(R.string.sleep), tint = MaterialTheme.colorScheme.primary) { onPanel(Panel.Sleep) }
        if (state.loopFrom != null) OverButton(R.drawable.sym_repeat, stringResource(R.string.loop_part), tint = MaterialTheme.colorScheme.tertiary) { onTouch(); controls.loopHere() }
        if (wide && state.chapters.size > 1) OverButton(R.drawable.sym_toc, stringResource(R.string.chapters)) { onPanel(Panel.Chapters) }
        OverButton(R.drawable.sym_headphones, stringResource(R.string.listen)) { screen.listen() }
        OverButton(R.drawable.sym_picture_in_picture_alt, stringResource(R.string.small_window)) { screen.shrink() }
        OverButton(R.drawable.sym_aspect_ratio, stringResource(R.string.shape), tint = if (state.fit == Fit.Whole && state.aspect.isEmpty() && state.zoom == 0f) Color.White else MaterialTheme.colorScheme.primary) { onPanel(Panel.Shape) }
    }
}

/** An icon on the video itself. */
@Composable
fun OverButton(@DrawableRes icon: Int, text: String, size: Dp = 48.dp, tint: Color = Color.White, enabled: Boolean = true, onClick: () -> Unit) =
    Box(Modifier.size(size).clip(MaterialTheme.shapes.medium).clickable(enabled, onClick = onClick), Alignment.Center) {
        Icon(painterResource(icon), text, Modifier.size(if (size > 48.dp) 32.dp else 24.dp), if (enabled) tint else tint.copy(alpha = 0.38f))
    }

@Composable
private fun Offer(text: String?, action: String, @DrawableRes icon: Int, onClick: () -> Unit) =
    Surface(onClick, shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.92f), contentColor = MaterialTheme.colorScheme.onSurface) {
        Row(Modifier.heightIn(min = 48.dp).widthIn(max = 360.dp).padding(horizontal = 16.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            if (text != null) Text(text, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(action, Modifier.weight(1f, fill = false), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Sym(icon, null, Modifier.size(20.dp), MaterialTheme.colorScheme.primary)
        }
    }

@Composable
private fun HintCard(hint: Hint, modifier: Modifier, preview: Bitmap?) =
    Surface(modifier.semantics { liveRegion = LiveRegionMode.Polite }, shape = MaterialTheme.shapes.medium, color = Color.Black.copy(alpha = 0.6f), contentColor = Color.White) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
            if (preview != null) Image(preview.asImageBitmap(), null, Modifier.width(200.dp).heightIn(max = 160.dp).clip(MaterialTheme.shapes.small), contentScale = ContentScale.Fit)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                val (icon, text) = when (hint) {
                    is Hint.Light -> R.drawable.sym_brightness_6 to "${(hint.part * 100).toInt()} %"
                    is Hint.Volume -> (if (hint.percent == 0) R.drawable.sym_volume_off else R.drawable.sym_volume_up) to "${hint.percent} %"
                    is Hint.Seek -> null to "${Times.clock(hint.to)}  (${Times.jump(hint.to - hint.from)})"
                    is Hint.Jump -> (if (hint.by < 0) R.drawable.sym_fast_rewind else R.drawable.sym_fast_forward) to Times.jump(hint.by)
                    is Hint.Speed -> R.drawable.sym_speed to Times.speed(hint.speed)
                    is Hint.Zoom -> R.drawable.sym_zoom_in to "${hint.percent} %"
                }
                if (icon != null) Sym(icon)
                Text(text, style = MaterialTheme.typography.titleMedium)
                val part = when (hint) {
                    is Hint.Light -> hint.part
                    is Hint.Volume -> hint.percent / 100f
                    else -> null
                }
                if (part != null) Box(Modifier.width(120.dp).height(6.dp).clip(MaterialTheme.shapes.extraSmall).background(Color.White.copy(alpha = 0.3f))) {
                    Box(Modifier.fillMaxWidth(part.coerceAtMost(1f)).fillMaxHeight().background(if (part > 1f) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary))
                }
            }
        }
    }

@Composable
private fun Failed(state: PlayerState, modifier: Modifier, controls: Controls, screen: Screen) =
    Surface(modifier.widthIn(max = 420.dp), shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column(Modifier.padding(24.dp), Arrangement.spacedBy(16.dp), Alignment.CenterHorizontally) {
            Sym(R.drawable.sym_error, null, Modifier.size(48.dp), MaterialTheme.colorScheme.error)
            Text(stringResource(if (state.video?.isWeb == true) R.string.failed_web else R.string.failed_file), style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
            if (!state.failure.isNullOrEmpty()) Text(state.failure, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Act(stringResource(R.string.try_again), R.drawable.sym_refresh, Modifier.weight(1f), main = true) { controls.play() }
                if (state.queue.next() != null) Act(stringResource(R.string.next), R.drawable.sym_skip_next_fill1, Modifier.weight(1f)) { controls.next() }
                else Act(stringResource(R.string.close), R.drawable.sym_close, Modifier.weight(1f)) { screen.leave() }
            }
        }
    }

/** A name for a track: its title and language, and its number when it has neither. */
@Composable
fun trackName(track: local.video.core.Track): String {
    val language = local.video.core.Tracks.languageName(track.language, androidx.compose.ui.platform.LocalConfiguration.current.locales[0])
    return joined(language, track.title.takeIf { !it.equals(language, ignoreCase = true) }).ifEmpty { stringResource(if (track.kind == Kind.Sound) R.string.sound_number else R.string.subtitle_number, track.id) }
}
