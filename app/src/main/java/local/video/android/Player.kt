package local.video.android

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Surface
import `is`.xyz.mpv.MPVLib
import `is`.xyz.mpv.MPVNode
import `is`.xyz.mpv.Utils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import local.video.core.Captions
import local.video.core.Chapter
import local.video.core.Choice
import local.video.core.Filters
import local.video.core.Fit
import local.video.core.Kind
import local.video.core.Mpv
import local.video.core.Queue
import local.video.core.Repeat
import local.video.core.Seen
import local.video.core.Settings
import local.video.core.Subtitles
import local.video.core.Track
import local.video.core.Tracks
import local.video.core.Video
import local.video.core.Watching
import local.video.core.languages
import java.io.File
import java.io.IOException
import java.util.Locale
import kotlin.math.abs

/**
 * The one player. It runs mpv for as long as something is open, with or without a screen, so the sound can go on when the
 * player is left. Everything here happens on the main thread; what mpv says is brought there in its order.
 */
@SuppressLint("StaticFieldLeak") // the application's own context
object Player : Controls {
    private val states = MutableStateFlow(PlayerState())
    val state: StateFlow<PlayerState> = states
    private val positions = MutableStateFlow(0L)

    /** Where the video is, about once a second and after every jump. */
    val position: StateFlow<Long> = positions

    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var context: Context
    private var alive = false
    private var output = "gpu"

    /** Counts what was opened, so that what comes late for an earlier video is dropped. */
    private var turn = 0
    private var loading: Job? = null

    /** The numbers mpv gave to what was asked for last, and to what it opened last: only the same one counts. */
    private var expected: Long? = null
    private var started: Long? = null
    private var ticking: Job? = null
    private var sleeping: Job? = null
    private var applying: Job? = null

    /** What the video before had chosen, for the next one of the queue. */
    private var before: Pair<Choice?, Choice?>? = null

    /** Files for the first video that another app sent along. */
    private var extras = Extras()

    /** Sent by the app that opened the video. */
    data class Extras(val title: String = "", val headers: List<String> = emptyList(), val subtitles: List<Pair<String, String>> = emptyList())

    private val settings: Settings get() = Store.state.value.settings

    /** Called once by the player's own screen when something ends that nothing follows. */
    var onEnd: () -> Unit = {}

    val isOpen get() = alive && states.value.video != null

    // Opening and closing

    fun open(context: Context, videos: List<Video>, index: Int = 0, start: Long? = null, extras: Extras = Extras()) {
        if (videos.isEmpty()) return
        val fresh = !alive
        create(context)
        keep()
        before = null
        this.extras = extras
        val queue = Queue(videos, index.coerceIn(videos.indices), settings.repeat)
        states.update { PlayerState(queue, fit = it.fit, aspect = it.aspect, speed = if (fresh) settings.speed else it.speed, sleepAt = it.sleepAt, sleepAtEnd = it.sleepAtEnd) }
        if (fresh) fit(settings.fit)
        load(start)
    }

    private fun create(context: Context) {
        if (alive) return
        this.context = context.applicationContext
        MPVLib.create(this.context)
        alive = true
        Utils.copyAssets(this.context) // certificates and the fonts of Android
        // First, so that the user's own mpv.conf can change them; it is read by init()
        MPVLib.setOptionString("config", "yes")
        MPVLib.setOptionString("config-dir", this.context.filesDir.path)
        for (cache in listOf("gpu-shader-cache-dir", "icc-cache-dir")) MPVLib.setOptionString(cache, this.context.cacheDir.path)
        for ((name, value) in options(settings)) MPVLib.setOptionString(name, value)
        MPVLib.init()
        // What this app relies on, whatever mpv.conf says
        for ((name, value) in mapOf("force-window" to "no", "idle" to "yes", "keep-open" to "yes", "keep-open-pause" to "no", "save-position-on-quit" to "no", "osd-bar" to "no", "osd-on-seek" to "no"))
            MPVLib.setPropertyString(name, value)
        MPVLib.addObserver(Listener)
        for ((name, format) in observed) MPVLib.observeProperty(name, format)
        Session.start(this.context)
        var old = settings
        applying = scope.launch {
            Store.state.map { it.settings }.distinctUntilChanged().collect { new ->
                apply(old, new)
                old = new
            }
        }
    }

    /** The options mpv starts with, after those of mpv-android and mpvEx. */
    private fun options(settings: Settings): Map<String, String> = buildMap {
        output = if (settings.newRenderer) "gpu-next" else "gpu"
        put("profile", "fast")
        put("vo", output)
        if (settings.vulkan) put("gpu-context", "androidvk") else {
            put("gpu-context", "android")
            put("opengl-es", "yes")
        }
        put("hwdec", if (settings.hardware) "mediacodec,mediacodec-copy" else "no")
        put("hwdec-codecs", "h264,hevc,mpeg4,mpeg2video,vp8,vp9,av1")
        put("ao", "audiotrack,opensles")
        put("audio-set-media-role", "yes")
        put("tls-verify", "yes")
        put("tls-ca-file", File(context.filesDir, "cacert.pem").path)
        put("input-default-bindings", "yes")
        put("demuxer-max-bytes", "${64 shl 20}")
        put("demuxer-max-back-bytes", "${64 shl 20}")
        put("volume-max", "${100 + settings.boost}")
        put("sub-auto", "fuzzy")
        put("sub-file-paths", "Subs:subs:Subtitles:subtitles:Sub:sub:Legendas:legendas")
        put("sub-fonts-dir", File(context.filesDir, "fonts").apply { mkdirs() }.path)
        if (settings.smooth) {
            put("video-sync", "display-resample")
            put("interpolation", "yes")
        }
        put("display-fps-override", String.format(Locale.ROOT, "%.3f", context.getSystemService(android.hardware.display.DisplayManager::class.java).getDisplay(android.view.Display.DEFAULT_DISPLAY).mode.refreshRate))
        putAll(live(settings))
    }

    /** The options that also change while something plays. */
    private fun live(settings: Settings): Map<String, String> = buildMap {
        val phone = context.resources.configuration.locales.let { list -> (0 until list.size()).joinToString(",") { list[it].toLanguageTag() } }
        put("alang", languages(settings.soundLanguages))
        put("slang", languages(settings.subtitleLanguages).ifEmpty { phone })
        put("subs-with-matching-audio", if (settings.captions == Captions.Always) "yes" else "no")
        put("af", if (settings.level) "dynaudnorm=g=5:f=250:r=0.9:p=0.5" else "")
        put("deband", if (settings.deband) "yes" else "no")
        put("glsl-shaders", shaders(settings).joinToString(":"))
        with(settings.lettering) {
            put("sub-font", font.ifEmpty { "sans-serif" })
            put("sub-font-size", "$size")
            put("sub-bold", if (bold) "yes" else "no")
            put("sub-color", Mpv.color(color))
            put("sub-border-size", "$outline")
            put("sub-border-color", Mpv.color(outlineColor))
            put("sub-border-style", if (box) "background-box" else "outline-and-shadow")
            put("sub-back-color", if (box) "#B0000000" else "#00000000")
            put("sub-pos", "$height")
            // "scale" changes what a file's own style leaves open, "force" all of it
            put("sub-ass-override", if (always) "force" else "scale")
        }
        with(settings.filters) {
            put("brightness", "$brightness")
            put("contrast", "$contrast")
            put("saturation", "$saturation")
            put("gamma", "$gamma")
            put("hue", "$hue")
        }
    }

    private fun shaders(settings: Settings): List<String> = Mpv.anime4k(settings.anime4k, settings.anime4kSize).map { name ->
        val file = File(context.filesDir, "shaders/$name")
        if (!file.exists()) {
            file.parentFile?.mkdirs()
            context.assets.open("shaders/$name").use { from -> file.outputStream().use(from::copyTo) }
        }
        file.path
    }

    /** Takes over what was changed in the settings; the few that need a new start wait for one. */
    private fun apply(old: Settings, new: Settings) {
        if (!alive) return
        val was = live(old)
        for ((name, value) in live(new)) if (was[name] != value) MPVLib.setPropertyString(name, value)
        if (old.hardware != new.hardware) MPVLib.setPropertyString("hwdec", if (new.hardware) "mediacodec,mediacodec-copy" else "no")
        if (old.boost != new.boost) MPVLib.setPropertyString("volume-max", "${100 + new.boost}")
        if (old.repeat != new.repeat) states.update { it.copy(queue = it.queue.copy(repeat = new.repeat)) }
    }

    private fun load(start: Long? = null) {
        val state = states.value
        val video = state.video ?: return
        val mine = ++turn
        loading?.cancel()
        val all = Store.state.value
        val seen = all.seen[video.id]
        val at = start ?: if (settings.resume) Watching.startAt(seen) else 0
        val title = extras.title.ifEmpty { Phone.title(video, settings.tidyNames) }
        positions.value = at
        states.update {
            PlayerState(
                it.queue, title, paused = false, waiting = true, duration = seen?.duration ?: video.duration, speed = it.speed, fit = it.fit, aspect = it.aspect, sleepAt = it.sleepAt, sleepAtEnd = it.sleepAtEnd,
                marks = seen?.marks.orEmpty(), soundDelay = seen?.soundDelay ?: 0, subtitleDelay = seen?.subtitleDelay ?: 0, resumed = at.takeIf { at > 0 && start == null }, statistics = it.statistics,
            )
        }
        if (state.zoom != 0f || state.panX != 0f || state.panY != 0f) show(0f, 0f, 0f)
        MPVLib.setPropertyString("ab-loop-a", "no")
        MPVLib.setPropertyString("ab-loop-b", "no")
        val may = focus()
        val headers = extras.headers
        loading = scope.launch {
            val source = try {
                withContext(Dispatchers.IO) { source(video) }
            } catch (e: IOException) {
                if (mine == turn) states.update { it.copy(waiting = false, failure = e.message.orEmpty()) }
                return@launch
            }
            if (mine != turn || !alive) return@launch
            val login = withContext(Dispatchers.IO) { Places.login(all.places, video.id) }
            // All of these are named each time, or the last video's would stay
            val options = mutableMapOf(
                "start" to Mpv.seconds(at), "force-media-title" to title, "aid" to id(seen?.sound), "sid" to if (settings.captions == Captions.Never && seen?.subtitle == null) "no" else id(seen?.subtitle),
                "secondary-sid" to if (seen?.second == null) "no" else id(seen.second), "vid" to "auto",
                "audio-delay" to Mpv.seconds(seen?.soundDelay ?: 0), "sub-delay" to Mpv.seconds(seen?.subtitleDelay ?: 0),
                "http-header-fields" to Mpv.list(headers + listOfNotNull(login?.let { "Authorization: $it" })),
            )
            // FFmpeg would take the password along to wherever a server sends it
            if (login != null) options["stream-lavf-o"] = "max_redirects=0"
            MPVLib.setPropertyDouble("speed", states.value.speed)
            MPVLib.setPropertyBoolean("pause", !may)
            expected = MPVLib.commandNode("loadfile", source, "replace", "-1", Mpv.options(options))?.get("playlist_entry_id")?.asInt()
        }
    }

    private fun id(choice: Choice?) = when {
        choice == null || choice.external.isNotEmpty() || choice.id == 0 && !choice.off -> "auto"
        choice.off -> "no"
        else -> "${choice.id}"
    }

    /** What mpv opens: documents only as an open file, which it closes itself. */
    private fun source(video: Video): String {
        if (!video.isDocument) return video.id
        val file = try {
            context.contentResolver.openFileDescriptor(Uri.parse(video.id), "r")
        } catch (e: RuntimeException) { // no longer allowed, or the app behind it failed
            throw IOException(e.message, e)
        } ?: throw IOException()
        return "fdclose://${file.detachFd()}"
    }

    /** Stops for good and gives everything back. */
    fun close() {
        if (!alive) return
        keep()
        turn++
        loading?.cancel()
        ticking?.cancel()
        applying?.cancel()
        sleep(null)
        unfocus()
        detach()
        picture = 0
        Session.stop()
        alive = false
        MPVLib.removeObserver(Listener)
        MPVLib.destroy()
        main.removeCallbacksAndMessages(null)
        states.value = PlayerState()
        positions.value = 0
    }

    // The screen

    private var surface: Surface? = null
    private var picture = 0

    /** Whether there is a screen to draw on. */
    val drawing get() = surface != null

    fun attach(new: Surface) {
        if (!alive) return
        if (surface != null) detach()
        surface = new
        MPVLib.attachSurface(new)
        // This has mpv draw subtitles and pictures for sound as well
        MPVLib.setPropertyString("force-window", "yes")
        MPVLib.setPropertyString("vo", output)
        if (picture > 0) MPVLib.setPropertyInt("vid", picture)
        picture = 0
    }

    fun size(width: Int, height: Int) {
        if (alive) MPVLib.setPropertyString("android-surface-size", "${width}x$height")
    }

    /** The surface is gone when this returns, so mpv has to let go of it before. */
    fun detach() {
        if (surface == null) return
        surface = null
        if (!alive) return
        // Nothing to decode for nobody
        if (states.value.loaded) {
            picture = MPVLib.getPropertyInt("vid") ?: 0
            if (picture > 0) MPVLib.setPropertyString("vid", "no")
        }
        MPVLib.setPropertyString("vo", "null")
        MPVLib.setPropertyString("force-window", "no")
        MPVLib.detachSurface()
    }

    /** The picture on the screen, or null. */
    fun frame(size: Int): Bitmap? = if (!alive || surface == null || !states.value.loaded || !states.value.hasPicture) null else runCatching { MPVLib.grabThumbnail(size) }.getOrNull()

    /** Writes down how far it got; [leaving] also keeps the picture for the list of unfinished videos. */
    fun keep(leaving: Boolean = false) {
        val state = states.value
        val video = state.video ?: return
        if (!alive || !state.loaded || state.duration <= 0) return // a live stream has no place to go back to
        val position = (MPVLib.getPropertyDouble("time-pos")?.times(1000))?.toLong() ?: positions.value
        val old = Store.state.value.seen[video.id]
        val finished = state.ended || Watching.isFinished(position, state.duration, settings.finishedAt)
        // A short look into something that was seen before changes nothing
        if (position < Watching.MIN_START && !finished && old != null && positions.value < Watching.MIN_START && old.marks == state.marks && old.finished) return
        Store.remember(
            Seen(
                video.copy(duration = state.duration, width = video.width.takeIf { it > 0 } ?: state.width, height = video.height.takeIf { it > 0 } ?: state.height),
                position, state.duration, finished, System.currentTimeMillis(), chosen.first ?: old?.sound, chosen.second ?: old?.subtitle, state.second?.choice(), files.toList(),
                state.soundDelay, state.subtitleDelay, state.marks,
            )
        )
        if (leaving && !finished && !video.isFile && position >= Watching.MIN_START) frame(480)?.let { frame -> scope.launch(Dispatchers.IO) { Thumbs.remember(context, video, position, frame) } }
    }

    // What mpv says

    private val observed = mapOf(
        "time-pos" to MPVLib.MpvFormat.MPV_FORMAT_INT64, "duration" to MPVLib.MpvFormat.MPV_FORMAT_DOUBLE, "pause" to MPVLib.MpvFormat.MPV_FORMAT_FLAG,
        "paused-for-cache" to MPVLib.MpvFormat.MPV_FORMAT_FLAG, "seeking" to MPVLib.MpvFormat.MPV_FORMAT_FLAG, "eof-reached" to MPVLib.MpvFormat.MPV_FORMAT_FLAG,
        "seekable" to MPVLib.MpvFormat.MPV_FORMAT_FLAG, "demuxer-cache-time" to MPVLib.MpvFormat.MPV_FORMAT_INT64, "speed" to MPVLib.MpvFormat.MPV_FORMAT_DOUBLE,
        "track-list" to MPVLib.MpvFormat.MPV_FORMAT_NONE, "chapter-list" to MPVLib.MpvFormat.MPV_FORMAT_NONE, "video-out-params" to MPVLib.MpvFormat.MPV_FORMAT_NONE,
        "hwdec-current" to MPVLib.MpvFormat.MPV_FORMAT_STRING,
    )

    private object Listener : MPVLib.EventObserver {
        private fun later(what: () -> Unit) {
            main.post { if (alive) what() }
        }

        override fun eventProperty(property: String) = later { lost(property) }
        override fun eventProperty(property: String, value: Long) = later { number(property, value * 1000) }
        override fun eventProperty(property: String, value: Boolean) = later { flag(property, value) }
        override fun eventProperty(property: String, value: String) = later { if (property == "hwdec-current") states.update { it.copy(decoder = value.takeIf { name -> name != "no" }.orEmpty()) } }
        override fun eventProperty(property: String, value: Double) = later { if (property == "speed") states.update { if (hurrying) it else it.copy(speed = value) } else number(property, (value * 1000).toLong()) }
        override fun eventProperty(property: String, value: MPVNode) = Unit
        override fun event(eventId: Int, data: MPVNode) {
            when (eventId) {
                MPVLib.MpvEvent.MPV_EVENT_START_FILE -> data["playlist_entry_id"]?.asInt().let { id -> later { started = id } }
                MPVLib.MpvEvent.MPV_EVENT_FILE_LOADED -> later { if (expected == null || started == null || started == expected) loaded() }
                MPVLib.MpvEvent.MPV_EVENT_PLAYBACK_RESTART -> later { MPVLib.getPropertyDouble("time-pos")?.let { positions.value = (it * 1000).toLong() } }
                MPVLib.MpvEvent.MPV_EVENT_END_FILE -> if (data["reason"]?.asString() == "error") {
                    val why = data["file_error"]?.asString().orEmpty()
                    val id = data["playlist_entry_id"]?.asInt()
                    later { if (expected == null || id == null || id == expected) failed(why) }
                }
            }
        }
    }

    /** A property without a value, or one that has to be read whole. */
    private fun lost(property: String) {
        when (property) {
            "track-list" -> if (states.value.loaded) states.update { it.copy(tracks = tracks()) }
            "chapter-list" -> states.update { it.copy(chapters = chapters()) }
            "video-out-params" -> sizes()
            "hwdec-current" -> states.update { it.copy(decoder = "") }
        }
    }

    private fun sizes() {
        // Read as shown, so a film that lies on its side counts as upright
        val width = MPVLib.getPropertyInt("video-out-params/dw") ?: return
        val height = MPVLib.getPropertyInt("video-out-params/dh") ?: return
        val turned = (MPVLib.getPropertyInt("video-out-params/rotate") ?: 0) % 180 != 0
        states.update { if (turned) it.copy(width = height, height = width) else it.copy(width = width, height = height) }
    }

    private fun number(property: String, value: Long) {
        when (property) {
            "time-pos" -> if (states.value.loaded) positions.value = value
            "duration" -> states.update { it.copy(duration = value) }
            "demuxer-cache-time" -> states.update { it.copy(cached = value) }
        }
    }

    private fun flag(property: String, value: Boolean) {
        when (property) {
            "pause" -> {
                states.update { it.copy(paused = value) }
                if (value) keep()
                tick()
                Session.update()
            }
            "paused-for-cache" -> states.update { it.copy(waiting = value) }
            "seekable" -> states.update { it.copy(canSeek = value) }
            "eof-reached" -> if (states.value.loaded) {
                states.update { it.copy(ended = value) }
                if (value) ended() else Session.update()
            }
        }
    }

    private fun loaded() {
        states.update { it.copy(loaded = true, waiting = false, failure = null, ended = false, tracks = tracks(), chapters = chapters(), paused = MPVLib.getPropertyBoolean("pause") ?: false) }
        chosen = null to null
        files.clear()
        val state = states.value
        val video = state.video ?: return
        val seen = Store.state.value.seen[video.id]
        chosen = seen?.sound to seen?.subtitle
        // The next episode in the languages of the one before
        before?.let { (sound, subtitle) ->
            if (seen?.sound == null && sound != null) Tracks.like(state.tracks, Kind.Sound, sound)?.let { choose(Kind.Sound, it) }
            if (seen?.subtitle == null && subtitle != null) if (subtitle.off) choose(Kind.Subtitle, null) else Tracks.like(state.tracks, Kind.Subtitle, subtitle)?.let { choose(Kind.Subtitle, it) }
        }
        // A file that mpv found by itself has no number to ask for beforehand
        seen?.subtitle?.takeIf { it.external.isNotEmpty() }?.let { Tracks.same(state.tracks, Kind.Subtitle, it) }?.let { select(Kind.Subtitle, it) }
        tick()
        Session.update()
        beside(video, seen)
    }

    /** Adds the subtitles that lie beside a video on a server, those sent along, and what was added by hand before. */
    private fun beside(video: Video, seen: Seen?) {
        val mine = turn
        val sent = extras.subtitles
        extras = Extras()
        val places = Store.state.value.places
        scope.launch {
            val own = Places.subtitles(context, places, video).toList().map { (name, address) -> name to address }
            val again = seen?.files.orEmpty().map { it.substringBefore('\n') to it.substringAfter('\n') }
            // Those chosen by hand or by another app come first, and one of them shows
            for ((i, file) in (sent + again + own).withIndex()) {
                val (name, address) = file
                val path = if (address.startsWith("/")) address.takeIf { File(it).canRead() } else Places.fetch(context, places, name, address)?.path
                if (path == null || mine != turn || !alive) continue
                val label = Subtitles.label(video.name, name).ifEmpty { name }
                val wanted = seen?.subtitle?.external == path || i == 0 && sent.isNotEmpty()
                // "auto" leaves the choice as it is; without any subtitles yet, those beside the video are what is meant
                val first = seen?.subtitle == null && sent.isEmpty() && states.value.of(Kind.Subtitle).isEmpty() && settings.captions != Captions.Never
                MPVLib.command("sub-add", path, if (wanted || first) "select" else "auto", label, Subtitles.language(label))
                if (i < sent.size + again.size) files += "$name\n$address"
            }
        }
    }

    private fun failed(why: String) {
        Log.w("Video", "mpv: $why")
        loading?.cancel()
        states.update { it.copy(loaded = false, waiting = false, failure = why) }
        Session.update()
    }

    private fun ended() {
        keep()
        val state = states.value
        if (state.sleepAtEnd) {
            sleep(null)
            pause()
            return onEnd()
        }
        val next = if (settings.autoplay || state.queue.repeat != Repeat.Off) state.queue.after() else null
        if (next == state.queue.index) {
            seek(0)
            play()
        } else if (next != null) turnTo(next)
        else {
            Session.update()
            onEnd()
        }
    }

    private fun MPVNode?.text() = this?.asString().orEmpty()
    private fun MPVNode?.yes() = this?.asBoolean() == true
    private fun MPVNode?.whole() = this?.asInt()?.toInt() ?: 0

    private fun tracks(): List<Track> = MPVLib.getPropertyNode("track-list")?.asArray().orEmpty().mapNotNull { node ->
        val kind = when (node["type"].text()) {
            "video" -> Kind.Video
            "audio" -> Kind.Sound
            "sub" -> Kind.Subtitle
            else -> return@mapNotNull null
        }
        Track(
            node["id"].whole(), kind, node["title"].text(), node["lang"].text(), node["codec"].text(), node["demux-channel-count"].whole(), node["default"].yes(), node["forced"].yes(),
            node["external-filename"].text(), node["selected"].yes(), node["main-selection"].whole(), node["image"].yes() || node["albumart"].yes(),
        )
    }

    private fun chapters(): List<Chapter> = MPVLib.getPropertyNode("chapter-list")?.asArray().orEmpty().map { node ->
        val time = node["time"]
        Chapter(node["title"].text(), ((time?.asDouble() ?: time?.asInt()?.toDouble() ?: 0.0) * 1000).toLong())
    }

    private fun tick() {
        ticking?.cancel()
        if (states.value.playing) ticking = scope.launch {
            while (isActive) {
                delay(10_000)
                keep()
            }
        }
    }

    // What the user asks for

    override fun toggle() = if (states.value.ended) replay() else if (states.value.paused) play() else pause()

    private fun replay() {
        seek(0)
        play()
    }

    override fun play() {
        if (!alive) return
        if (states.value.failure != null) return load(positions.value)
        if (!focus()) return
        MPVLib.setPropertyBoolean("pause", false)
    }

    override fun pause() {
        resumeAfterCall = false
        halt()
    }

    private fun halt() {
        if (alive) MPVLib.setPropertyBoolean("pause", true)
    }

    override fun seek(position: Long, exact: Boolean) {
        val state = states.value
        if (!alive || !state.loaded || !state.canSeek) return
        val to = position.coerceAtLeast(0).let { if (state.duration > 0) it.coerceAtMost(state.duration) else it }
        positions.value = to
        MPVLib.command("seek", Mpv.seconds(to), if (exact || settings.exactSeek) "absolute+exact" else "absolute+keyframes")
        seenResume()
        Session.update()
    }

    override fun jump(by: Long) = seek(positions.value + by, exact = abs(by) <= 60_000)

    override fun step(forward: Boolean) {
        if (!alive || !states.value.loaded) return
        MPVLib.command("no-osd", if (forward) "frame-step" else "frame-back-step")
    }

    /** In ms, as exact as mpv knows it; for frames and marks. */
    fun exactly(): Long = if (alive) MPVLib.getPropertyDouble("time-pos")?.let { (it * 1000).toLong() } ?: positions.value else positions.value

    private fun turnTo(index: Int) {
        keep()
        states.value.let { state -> if (state.loaded) before = state.sound?.choice() to (state.subtitle?.choice() ?: Choice(off = true).takeIf { state.of(Kind.Subtitle).isNotEmpty() }) }
        states.update { it.copy(queue = it.queue.at(index)) }
        load()
    }

    override fun next() {
        states.value.queue.next()?.let(::turnTo)
    }

    /** First back to the beginning, then to the one before. */
    override fun previous() {
        val before = states.value.queue.previous()
        if (positions.value > 5_000 || before == null) seek(0) else turnTo(before)
    }

    override fun playAt(index: Int) {
        if (index != states.value.queue.index) turnTo(index)
    }

    override fun remove(index: Int) {
        val queue = states.value.queue
        if (index != queue.index) states.update { it.copy(queue = queue.without(index)) }
    }

    fun playNext(video: Video) = states.update { it.copy(queue = it.queue.playNext(video)) }

    override fun speed(speed: Double) {
        if (alive) MPVLib.setPropertyDouble("speed", speed.coerceIn(0.1, 6.0))
        Session.update()
    }

    private var hurrying = false

    override fun hurry(speed: Double?) {
        if (!alive) return
        hurrying = speed != null
        MPVLib.setPropertyDouble("speed", speed ?: states.value.speed)
    }

    private var chosen: Pair<Choice?, Choice?> = null to null
    private val files = mutableListOf<String>()

    private fun select(kind: Kind, track: Track?, second: Boolean = false) {
        val name = when {
            kind == Kind.Sound -> "aid"
            kind == Kind.Video -> "vid"
            second -> "secondary-sid"
            else -> "sid"
        }
        if (track == null) MPVLib.setPropertyString(name, "no") else MPVLib.setPropertyInt(name, track.id)
    }

    override fun choose(kind: Kind, track: Track?, second: Boolean) {
        if (!alive) return
        val state = states.value
        // One track cannot be both: the other place lets go of it first
        if (kind == Kind.Subtitle && track != null) {
            if (second && state.subtitle?.id == track.id) select(kind, null)
            if (!second && state.second?.id == track.id) select(kind, null, second = true)
        }
        select(kind, track, second)
        val choice = track?.choice() ?: Choice(off = true)
        if (kind == Kind.Sound) chosen = chosen.copy(first = choice)
        if (kind == Kind.Subtitle && !second) chosen = chosen.copy(second = choice)
    }

    override fun addFile(kind: Kind, address: String, name: String) {
        val mine = turn
        scope.launch {
            // Sound can be as long as the film, so it plays from where it is
            val path = when {
                address.startsWith("/") -> address
                kind == Kind.Sound && address.startsWith("content:") -> runCatching { withContext(Dispatchers.IO) { source(Video(address, name)) } }.getOrNull()
                kind == Kind.Sound -> address
                else -> Places.fetch(context, Store.state.value.places, name, address)?.path
            }
            if (path == null) return@launch Store.say(R.string.file_failed)
            if (mine != turn || !alive) return@launch
            MPVLib.command(if (kind == Kind.Sound) "audio-add" else "sub-add", path, "select", name)
            if (kind == Kind.Subtitle) {
                files += "$name\n$path"
                chosen = chosen.copy(second = Choice(external = path))
            }
        }
    }

    override fun delay(kind: Kind, ms: Long) {
        if (!alive) return
        MPVLib.setPropertyDouble(if (kind == Kind.Sound) "audio-delay" else "sub-delay", ms / 1000.0)
        states.update { if (kind == Kind.Sound) it.copy(soundDelay = ms) else it.copy(subtitleDelay = ms) }
    }

    override fun fit(fit: Fit) {
        if (!alive) return
        states.update { it.copy(fit = fit, aspect = "") }
        MPVLib.setPropertyString("video-aspect-override", "no")
        MPVLib.setPropertyDouble("panscan", if (fit == Fit.Fill) 1.0 else 0.0)
        MPVLib.setPropertyBoolean("keepaspect", fit != Fit.Stretch)
    }

    override fun aspect(aspect: String) {
        if (!alive) return
        MPVLib.setPropertyBoolean("keepaspect", true)
        MPVLib.setPropertyDouble("panscan", 0.0)
        MPVLib.setPropertyString("video-aspect-override", aspect.ifEmpty { "no" })
        states.update { it.copy(fit = Fit.Whole, aspect = aspect) }
    }

    override fun zoom(zoom: Float, panX: Float, panY: Float) = show(zoom.coerceIn(-1f, 3f), panX.coerceIn(-1f, 1f), panY.coerceIn(-1f, 1f))

    private fun show(zoom: Float, panX: Float, panY: Float) {
        if (!alive) return
        MPVLib.setPropertyDouble("video-zoom", zoom.toDouble())
        MPVLib.setPropertyDouble("video-pan-x", panX.toDouble())
        MPVLib.setPropertyDouble("video-pan-y", panY.toDouble())
        states.update { it.copy(zoom = zoom, panX = panX, panY = panY) }
    }

    /** The first tap sets where a loop starts, the second where it ends, the third takes it away. */
    override fun loopHere() {
        if (!alive) return
        val state = states.value
        val here = exactly()
        when {
            state.loopFrom == null || state.loopTo == null && here <= state.loopFrom -> {
                MPVLib.setPropertyDouble("ab-loop-a", here / 1000.0)
                states.update { it.copy(loopFrom = here, loopTo = null) }
            }
            state.loopTo == null -> {
                MPVLib.setPropertyDouble("ab-loop-b", here / 1000.0)
                states.update { it.copy(loopTo = here) }
            }
            else -> {
                MPVLib.setPropertyString("ab-loop-a", "no")
                MPVLib.setPropertyString("ab-loop-b", "no")
                states.update { it.copy(loopFrom = null, loopTo = null) }
            }
        }
    }

    override fun mark() {
        val here = exactly()
        states.update { state -> if (state.marks.any { abs(it - here) < 1000 }) state else state.copy(marks = (state.marks + here).sorted()) }
        keep()
    }

    override fun unmark(position: Long) {
        states.update { it.copy(marks = it.marks - position) }
        keep()
    }

    override fun repeat(repeat: Repeat) = Store.change { it.copy(repeat = repeat) }.also { states.update { it.copy(queue = it.queue.copy(repeat = repeat)) } }
    override fun shuffle(on: Boolean) = states.update { it.copy(queue = it.queue.shuffle(on)) }

    override fun sleep(minutes: Int?, atEnd: Boolean) {
        sleeping?.cancel()
        val at = minutes?.let { System.currentTimeMillis() + it * 60_000L }
        states.update { it.copy(sleepAt = at, sleepAtEnd = atEnd) }
        if (at != null) sleeping = scope.launch {
            delay(minutes * 60_000L)
            pause()
            states.update { it.copy(sleepAt = null) }
        }
    }

    /** At once; the settings keep them. */
    override fun filters(filters: Filters) = Store.change { it.copy(filters = filters) }

    override fun screenshot(withSubtitles: Boolean) {
        if (!alive || !states.value.loaded) return
        val title = states.value.title.replace(Regex("[/\\\\:*?\"<>|]"), " ").take(80).trim()
        val name = "$title ${local.video.core.Times.exact(exactly()).replace(':', '.')}"
        scope.launch(Dispatchers.IO) {
            val file = File(context.cacheDir, "frames/shot.png").apply { parentFile?.mkdirs() }
            file.delete()
            if (alive) MPVLib.command("screenshot-to-file", file.path, if (withSubtitles) "subtitles" else "video")
            Store.say(if (file.length() > 0 && Pictures.keep(context, file, name)) R.string.screenshot_kept else R.string.screenshot_failed)
            file.delete()
        }
    }

    override fun statistics() {
        if (!alive) return
        MPVLib.command("script-binding", "stats/display-stats-toggle")
        states.update { it.copy(statistics = !it.statistics) }
    }

    override fun seenResume() = states.update { if (it.resumed == null) it else it.copy(resumed = null) }

    // mpv's own loudness, on top of the phone's volume

    var loudness: Int
        get() = if (alive) MPVLib.getPropertyInt("volume") ?: 100 else 100
        set(value) {
            if (alive) MPVLib.setPropertyInt("volume", value.coerceIn(0, 100 + settings.boost))
        }

    /** A key of a keyboard, for mpv's own bindings and those of scripts. */
    fun key(name: String) {
        if (alive) MPVLib.command("keypress", name)
    }

    // Other sounds on the phone

    private var focused = false
    private var resumeAfterCall = false

    private val request by lazy {
        AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build())
            .setOnAudioFocusChangeListener({ change ->
                when (change) {
                    AudioManager.AUDIOFOCUS_LOSS -> {
                        focused = false
                        pause()
                    }
                    AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                        val was = states.value.playing
                        halt()
                        resumeAfterCall = was
                    }
                    AudioManager.AUDIOFOCUS_GAIN -> if (resumeAfterCall) {
                        resumeAfterCall = false
                        play()
                    }
                }
            }, main).build()
    }

    private val unplugged = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = pause()
    }

    /** False while something more important sounds, such as a call. */
    private fun focus(): Boolean {
        if (focused) return true
        focused = context.getSystemService(AudioManager::class.java).requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        if (!focused) return false
        runCatching { context.unregisterReceiver(unplugged) } // still there when another app took the focus
        context.registerReceiver(unplugged, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY), Context.RECEIVER_NOT_EXPORTED)
        return true
    }

    private fun unfocus() {
        resumeAfterCall = false
        context.getSystemService(AudioManager::class.java).abandonAudioFocusRequest(request)
        runCatching { context.unregisterReceiver(unplugged) } // it may be gone with the focus
        focused = false
    }
}
