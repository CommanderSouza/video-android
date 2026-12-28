package local.video.android

import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Rect
import android.graphics.drawable.Icon
import android.media.AudioManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings.System
import android.util.Rational
import android.view.KeyEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import local.escale.theme.EscaleTheme
import local.video.core.Leaving
import local.video.core.Library
import local.video.core.Names
import local.video.core.Order
import local.video.core.Turning
import local.video.core.Video
import java.io.File
import kotlin.math.roundToInt

/** What the player's screen can change about the phone. */
interface Screen {
    /** From 0 to 1, or null while the phone decides. */
    var light: Float?

    /** In percent of what the phone can do; more than 100 has mpv make it louder. */
    var volume: Int
    val loudest: Int
    fun turn()
    fun shrink()

    /** Goes on with the sound alone. */
    fun listen()
    fun leave()
    fun bars(shown: Boolean)
    fun pickFile(sound: Boolean)
}

/** Shows what [Player] plays. */
class PlayerActivity : ComponentActivity(), Screen {
    private var small by mutableStateOf(false)
    private var listening = false
    private var opened = false
    private var turned: Boolean? = null
    private lateinit var view: SurfaceView

    /** Whether another app waits for how far the video got. */
    private var answers = false

    private val pick = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) Player.addFile(if (pickSound) local.video.core.Kind.Sound else local.video.core.Kind.Subtitle, uri.toString(), Phone.name(this, uri) ?: uri.lastPathSegment.orEmpty())
    }
    private var pickSound = false

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(SystemBarStyle.dark(0), SystemBarStyle.dark(0))
        super.onCreate(savedInstanceState)
        Store.init(this)
        view = SurfaceView(this).apply {
            holder.addCallback(object : SurfaceHolder.Callback {
                override fun surfaceCreated(holder: SurfaceHolder) = Player.attach(holder.surface)
                override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) = Player.size(width, height)
                override fun surfaceDestroyed(holder: SurfaceHolder) = Player.detach()
            })
            // Android closes the picture-in-picture window into the place where the video is
            addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> window() }
        }
        Player.onEnd = ::end
        setContent {
            // The player is dark whatever the phone is, with the colours of the theme
            val night = Configuration(LocalConfiguration.current).apply { uiMode = uiMode and Configuration.UI_MODE_NIGHT_MASK.inv() or Configuration.UI_MODE_NIGHT_YES }
            CompositionLocalProvider(LocalConfiguration provides night) { EscaleTheme {
                val state by Player.state.collectAsStateWithLifecycle()
                val all by Store.state.collectAsStateWithLifecycle()
                Box(Modifier.fillMaxSize().background(Color.Black)) {
                    AndroidView({ view }, Modifier.fillMaxSize())
                    if (!small) PlayerScreen(state, Player.position, all, Player, this@PlayerActivity)
                }
            } }
        }
        if (savedInstanceState == null || !Player.isOpen) read(intent)
        follow()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        read(intent)
    }

    private fun follow() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    Player.state.map { it.video != null }.distinctUntilChanged().collect { open ->
                        // Closed from its notification or by a headset
                        if (!open && opened) finishAndRemoveTask()
                        if (open) opened = true
                    }
                }
                launch { Player.state.map { it.playing || it.waiting }.distinctUntilChanged().collect { awake(it) } }
                launch { Player.state.map { Triple(it.width, it.height, it.playing to (it.queue.next() != null)) }.distinctUntilChanged().collect { orient(); window() } }
                launch { Store.state.map { it.settings.leaving to it.settings.turning }.distinctUntilChanged().collect { orient(); window() } }
            }
        }
    }

    /** The app that sent a video may still be waited for: the store has to be read before the list of the folder is known. */
    private fun read(intent: Intent) {
        listening = false
        if (intent.action == BACK) {
            if (!Player.isOpen) finish()
            return
        }
        answers = callingActivity != null
        val uri = when (intent.action) {
            Intent.ACTION_SEND -> intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java) ?: intent.getStringExtra(Intent.EXTRA_TEXT)?.let { Regex("[a-zA-Z][a-zA-Z0-9+.-]*://\\S+").find(it)?.value }?.let(Uri::parse)
            else -> intent.data
        }
        if (uri == null) {
            if (!Player.isOpen) finish()
            return
        }
        lifecycleScope.launch {
            val (videos, index) = withContext(Dispatchers.IO) { videos(uri) }
            val start = intent.getIntExtra("position", -1).takeIf { it >= 0 }?.toLong()
            Player.open(this@PlayerActivity, videos, index, start, extras(intent))
            // The surface may have come before there was anything to draw
            if (!Player.drawing && view.holder.surface.isValid) {
                Player.attach(view.holder.surface)
                Player.size(view.width, view.height)
            }
        }
    }

    /** The video behind [uri], and the others of its series from the same folder. */
    private suspend fun videos(uri: Uri): Pair<List<Video>, Int> {
        val path = if (uri.scheme == "file") uri.path else if (uri.scheme == "content") real(uri) else null
        val video = Phone.find(this, uri) ?: path?.let(Phone::file)
            ?: Video(uri.toString(), if (uri.scheme == "content") Phone.name(this, uri) ?: "Video" else Uri.decode(uri.toString().substringBefore('?').trimEnd('/').substringAfterLast('/')).ifEmpty { uri.host ?: "Video" })
        Places.playlist(this, Store.state.value.places, video.id)?.let { return it to 0 }
        if (!video.isFile) return listOf(video) to 0
        val here = Store.state.value.library.filter { it.folder == video.folder && Names.sameSeries(it.name, video.name) && it.id != video.id }
        val series = Library.sorted(here + video, Order.Name)
        return series to series.indexOfFirst { it.id == video.id }
    }

    /** The file behind another app's address, where it is one that can be read directly. */
    private fun real(uri: Uri): String? = runCatching {
        contentResolver.openFileDescriptor(uri, "r")?.use { file -> File("/proc/self/fd/${file.fd}").canonicalPath.takeIf { it.startsWith("/storage/") && File(it).canRead() } }
    }.getOrNull()

    /** What other apps send along, as they do for mpv and MX Player. */
    private fun extras(intent: Intent): Player.Extras {
        val headers = intent.getStringArrayExtra("headers").orEmpty().toList().chunked(2).filter { it.size == 2 && it.none { part -> '\n' in part || '\r' in part } }.map { (name, value) -> "$name: $value" }
        val subtitles = (intent.getParcelableArrayExtra("subs", Uri::class.java) ?: emptyArray()).map { it.toString() }
        val names = intent.getStringArrayExtra("subs.name").orEmpty()
        return Player.Extras(intent.getStringExtra("title").orEmpty(), headers, subtitles.mapIndexed { i, address -> (names.getOrNull(i) ?: Uri.decode(address.substringAfterLast('/'))) to address })
    }

    override fun onStart() {
        super.onStart()
        listening = false
        PlaybackService.stop()
        bars(false)
        if (!Player.isOpen && intent.action == BACK) finish()
    }

    override fun onStop() {
        super.onStop()
        if (isFinishing) return
        Player.keep(leaving = true)
        val state = Player.state.value
        if (listening || state.playing && Store.state.value.settings.leaving == Leaving.Sound) {
            if (!PlaybackService.start(applicationContext)) Player.pause()
        } else Player.pause()
    }

    override fun onDestroy() {
        if (Player.onEnd == ::end) Player.onEnd = {}
        if (isFinishing && !listening) Player.close()
        super.onDestroy()
    }

    override fun finish() {
        val state = Player.state.value
        if (answers && state.duration > 0) setResult(
            RESULT_OK,
            Intent("is.xyz.mpv.MPVActivity.result").setData(intent.data).putExtra("position", Player.position.value.toInt()).putExtra("duration", state.duration.toInt())
                .putExtra("end_by", if (state.ended) "playback_completion" else "user"),
        )
        // The picture for the list of unfinished videos has to be taken while it is still there
        Player.keep(leaving = true)
        super.finish()
    }

    private fun end() {
        if (Store.state.value.settings.closeAtEnd && !listening) finish()
        else if (listening) Player.close()
    }

    // The window

    private fun awake(on: Boolean) = window.run { if (on) addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) else clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }

    override fun bars(shown: Boolean) {
        WindowCompat.getInsetsController(window, window.decorView).run {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            if (shown) show(WindowInsetsCompat.Type.systemBars()) else hide(WindowInsetsCompat.Type.systemBars())
        }
    }

    private fun orient() {
        val state = Player.state.value
        val wide = if (state.width == 0 || state.width == state.height) null else state.width > state.height
        requestedOrientation = when (Store.state.value.settings.turning) {
            Turning.Sensor -> if (turned == null) ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR else side(turned!!)
            Turning.Phone -> if (turned == null) ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED else side(turned!!)
            Turning.Video -> (turned ?: wide)?.let(::side) ?: return
        }
    }

    private fun side(wide: Boolean) = if (wide) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT

    override fun turn() {
        turned = resources.configuration.orientation != Configuration.ORIENTATION_LANDSCAPE
        orient()
    }

    override var light: Float?
        get() = window.attributes.screenBrightness.takeIf { it >= 0 } ?: runCatching { System.getInt(contentResolver, System.SCREEN_BRIGHTNESS) / 255f }.getOrNull()
        set(value) {
            window.attributes = window.attributes.apply { screenBrightness = value?.coerceIn(0.01f, 1f) ?: WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE }
        }

    private val audio by lazy { getSystemService(AudioManager::class.java) }
    private val steps by lazy { audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC) }

    override val loudest: Int get() = 100 + Store.state.value.settings.boost
    override var volume: Int
        get() {
            val phone = (audio.getStreamVolume(AudioManager.STREAM_MUSIC) * 100f / steps).roundToInt()
            return if (phone >= 100) maxOf(100, Player.loudness) else phone
        }
        set(value) {
            val step = (value.coerceIn(0, 100) * steps / 100f).roundToInt()
            // Flag 0: the player shows it itself
            if (step != audio.getStreamVolume(AudioManager.STREAM_MUSIC)) runCatching { audio.setStreamVolume(AudioManager.STREAM_MUSIC, step, 0) }
            Player.loudness = maxOf(100, value)
        }

    override fun listen() {
        listening = true
        Store.say(R.string.sound_goes_on)
        // The library lies below in a task of its own
        if (!moveTaskToBack(true)) finish()
    }

    override fun leave() = finish()

    override fun pickFile(sound: Boolean) {
        pickSound = sound
        // Hardly any app knows the types of subtitles
        pick.launch(if (sound) arrayOf("audio/*", "video/*") else arrayOf("*/*"))
    }

    // The small window

    private val buttons = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.getIntExtra("what", 0)) {
                1 -> Player.jump(-Store.state.value.settings.jump * 1000L)
                2 -> Player.toggle()
                3 -> if (Player.state.value.queue.next() != null) Player.next() else Player.jump(Store.state.value.settings.jump * 1000L)
            }
        }
    }

    private fun window(): PictureInPictureParams {
        val state = Player.state.value
        fun button(what: Int, icon: Int, text: Int) = RemoteAction(
            Icon.createWithResource(this, icon), getString(text), getString(text),
            PendingIntent.getBroadcast(this, what, Intent(BUTTON).setPackage(packageName).putExtra("what", what), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT),
        )
        val more = state.queue.next() != null
        val params = PictureInPictureParams.Builder().setActions(
            listOf(
                button(1, R.drawable.sym_fast_rewind, R.string.back_a_little), if (state.playing) button(2, R.drawable.sym_pause_fill1, R.string.pause) else button(2, R.drawable.sym_play_arrow_fill1, R.string.play),
                if (more) button(3, R.drawable.sym_skip_next_fill1, R.string.next) else button(3, R.drawable.sym_fast_forward, R.string.on_a_little),
            )
        ).setAutoEnterEnabled(state.playing && Store.state.value.settings.leaving == Leaving.Window && !listening && !isFinishing).setSeamlessResizeEnabled(true)
        if (state.width > 0 && state.height > 0) {
            // Android takes nothing wider or taller than this
            val shape = Rational(state.width, state.height).let { if (it.toFloat() > 2.39f) Rational(239, 100) else if (it.toFloat() < 0.4185f) Rational(100, 239) else it }
            params.setAspectRatio(shape)
            if (view.width > 0) {
                val scale = minOf(view.width.toFloat() / state.width, view.height.toFloat() / state.height)
                val place = Rect().also(view::getGlobalVisibleRect)
                val width = (state.width * scale / 2).toInt()
                val height = (state.height * scale / 2).toInt()
                params.setSourceRectHint(Rect(place.centerX() - width, place.centerY() - height, place.centerX() + width, place.centerY() + height))
            }
        }
        return params.build().also { runCatching { setPictureInPictureParams(it) } } // not every device has such windows
    }

    override fun shrink() {
        runCatching { enterPictureInPictureMode(window()) }.onFailure { Store.say(R.string.no_window) }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        small = isInPictureInPictureMode
        if (small) registerReceiver(buttons, IntentFilter(BUTTON), RECEIVER_NOT_EXPORTED)
        else {
            runCatching { unregisterReceiver(buttons) }
            // The cross on the window stops the activity; its other button brings it back
            if (lifecycle.currentState == Lifecycle.State.CREATED) finishAndRemoveTask()
        }
    }

    // Keyboards and remote controls

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val jump = Store.state.value.settings.jump * 1000L
        when (keyCode) {
            KeyEvent.KEYCODE_SPACE, KeyEvent.KEYCODE_K, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_HEADSETHOOK, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> if (event.repeatCount == 0) Player.toggle()
            KeyEvent.KEYCODE_MEDIA_PLAY -> Player.play()
            KeyEvent.KEYCODE_MEDIA_PAUSE, KeyEvent.KEYCODE_MEDIA_STOP -> Player.pause()
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_J, KeyEvent.KEYCODE_MEDIA_REWIND -> Player.jump(-jump)
            KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_L, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> Player.jump(jump)
            KeyEvent.KEYCODE_DPAD_UP -> volume = (volume + 5).coerceAtMost(loudest)
            KeyEvent.KEYCODE_DPAD_DOWN -> volume = (volume - 5).coerceAtLeast(0)
            KeyEvent.KEYCODE_COMMA -> Player.step(false)
            KeyEvent.KEYCODE_PERIOD -> Player.step(true)
            KeyEvent.KEYCODE_N, KeyEvent.KEYCODE_MEDIA_NEXT -> Player.next()
            KeyEvent.KEYCODE_P, KeyEvent.KEYCODE_MEDIA_PREVIOUS -> Player.previous()
            KeyEvent.KEYCODE_ESCAPE -> finish()
            else -> {
                // The rest is for mpv: its own keys, and those that scripts and input.conf set
                val key = event.unicodeChar.takeIf { it > 32 && it and android.view.KeyCharacterMap.COMBINING_ACCENT == 0 } ?: return super.onKeyDown(keyCode, event)
                Player.key(if (key == '#'.code) "SHARP" else key.toChar().toString())
            }
        }
        return true
    }

    companion object {
        /** Shows what plays already. */
        const val BACK = "local.video.action.BACK"
        private const val BUTTON = "local.video.action.BUTTON"

        /** Plays [videos] from the one at [index]; [start] in ms, or null for where it was left. */
        fun play(context: Context, videos: List<Video>, index: Int = 0, start: Long? = null) {
            Player.open(context, videos, index, start)
            context.startActivity(Intent(context, PlayerActivity::class.java).setAction(BACK).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
}
