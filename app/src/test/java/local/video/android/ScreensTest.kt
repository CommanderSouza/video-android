package local.video.android

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import local.escale.theme.EscaleTheme
import local.video.core.Chapter
import local.video.core.Fit
import local.video.core.Kind
import local.video.core.Place
import local.video.core.Playlist
import local.video.core.Queue
import local.video.core.Seen
import local.video.core.Settings
import local.video.core.Track
import local.video.core.Video
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.lang.reflect.Proxy

/**
 * The screens with made-up videos, drawn on the JVM in light and dark and with Escale's square and round corners.
 * `gradle :app:recordRoborazziDebug` redraws src/test/screenshots.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w400dp-h800dp-xhdpi")
class ScreensTest(private val dark: Boolean, private val corner: Int) {
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val name = (if (dark) "dark" else "light") + "_r$corner"
    private val now = System.currentTimeMillis()

    @Before
    fun setUp() {
        if (dark) RuntimeEnvironment.setQualifiers("+night")
        SampleTheme.use(context, corner)
        Store.init(context)
        @Suppress("UNCHECKED_CAST")
        val pictures = Thumbs::class.java.getDeclaredField("memory").apply { isAccessible = true }.get(Thumbs) as LruCache<String, Bitmap>
        for ((i, video) in library.withIndex()) if (i != 3) {
            pictures.put("${video.id}|${video.modified}|${video.size}", scene(i))
            state.seen[video.id]?.takeIf { it.started && !it.finished }?.let { Thumbs.remember(context, video, it.position, scene(i)) }
        }
    }

    private fun shoot(file: String, prepare: Nav.() -> Unit = {}, content: @Composable () -> Unit) = captureRoboImage("src/test/screenshots/${file}_$name.png") {
        EscaleTheme {
            val scope = rememberCoroutineScope()
            val nav = remember { Nav(scope, SnackbarHostState()).apply(prepare) }
            CompositionLocalProvider(LocalNav provides nav) { content() }
        }
    }

    /** The player is always dark, so one of the two is enough. */
    private fun player(file: String, wide: Boolean = true, player: PlayerState = playing, panel: Panel? = null, hint: Hint? = null, locked: Boolean = false, position: Long = 754_000, all: State = state) {
        if (!dark) return
        RuntimeEnvironment.setQualifiers(if (wide) "+w800dp-h400dp-land" else "+w400dp-h800dp-port")
        shoot(file) {
            Box(Modifier.fillMaxSize().background(Color.Black), Alignment.Center) {
                Image(remember { scene(0).asImageBitmap() }, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                if (panel == null) PlayerOverlay(player, position, all.settings, hint == null, locked, wide, hint, if (hint is Hint.Seek) scene(0) else null, controls, screen, {}, {}, {}, { _, _ -> })
                else PanelSheet(panel, wide, Modifier.align(if (wide) Alignment.CenterEnd else Alignment.BottomCenter)) { PanelContent(panel, player, position, all, controls, screen, {}, {}) }
            }
        }
    }

    private val controls = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(Controls::class.java)) { _, _, _ -> null } as Controls
    private val screen = object : Screen {
        override var light: Float? = 0.5f
        override var volume = 60
        override val loudest = 130
        override fun turn() = Unit
        override fun shrink() = Unit
        override fun listen() = Unit
        override fun leave() = Unit
        override fun bars(shown: Boolean) = Unit
        override fun pickFile(sound: Boolean) = Unit
    }

    private val root = "/storage/emulated/0"
    private fun video(folder: String, name: String, minutes: Int, megabytes: Int, days: Int, width: Int = 1920, height: Int = 1080) =
        Video("$root/$folder/$name", name, "$root/$folder", megabytes * 1_000_000L, minutes * 60_000L, width, height, now - days * 86_400_000L, media = 0)

    private val library = listOf(
        video("Movies/Harbour Lights", "Harbour.Lights.S01E03.1080p.WEB.x264.mkv", 42, 1240, 40), video("Movies/Harbour Lights", "Harbour.Lights.S01E04.1080p.WEB.x264.mkv", 44, 1310, 40),
        video("Movies/Harbour Lights", "Harbour.Lights.S01E05.1080p.WEB.x264.mkv", 41, 1190, 40), video("Movies", "The Quiet Orchard (2024).mkv", 118, 4200, 90, 3840, 2160),
        video("DCIM/Camera", "VID_20261224_201455.mp4", 2, 310, 3), video("DCIM/Camera", "VID_20261225_101210.mp4", 1, 140, 2), video("Download", "Bread for beginners.webm", 18, 160, 1, 1280, 720),
        video("Download", "A very long name of a lecture about the history of bridges and other crossings, part one.mp4", 95, 890, 30, 1280, 720),
    )
    private val state = State(
        true, Access.Videos, library,
        listOf(
            Seen(library[0], 2_400_000, 2_520_000, true, now - 90_000_000), Seen(library[3], 3_120_000, 7_080_000, false, now - 3_600_000),
            Seen(library[7], 1_020_000, 5_700_000, false, now - 200_000_000), Seen(library[4], 100_000, 120_000, true, now - 100_000_000),
        ).associateBy { it.video.id },
        listOf(Playlist(1, "For the train", listOf(library[1], library[6], library[7])), Playlist(2, "Christmas", library.subList(4, 6))),
        listOf(Place(1, "Films on the NAS", "content://local.escale/tree/films"), Place(2, "Nextcloud", "https://cloud.example.org/remote.php/dav/files/ana", "ana", "x")), Settings(shareWithEscale = true),
    )
    private val playing = PlayerState(
        Queue(library.subList(0, 3), 1), "Harbour Lights S01E04", loaded = true, paused = false, duration = 2_640_000, cached = 1_100_000,
        tracks = listOf(
            Track(1, Kind.Video, codec = "h264", selected = true), Track(1, Kind.Sound, "Stereo", "eng", "aac", 2, selected = true), Track(2, Kind.Sound, "", "por", "ac3", 6),
            Track(1, Kind.Subtitle, "", "eng", "subrip"), Track(2, Kind.Subtitle, "", "pt-BR", "subrip", selected = true), Track(3, Kind.Subtitle, "Signs", "eng", "ass", forced = true),
        ),
        chapters = listOf(Chapter("Opening", 0), Chapter("The pier", 90_000), Chapter("Low tide", 1_400_000), Chapter("Credits", 2_520_000)), width = 1920, height = 1080, marks = listOf(610_000, 1_800_000), decoder = "mediacodec",
    )

    @Test fun home() = shoot("home") { MainScreen(state) }
    @Test fun noAccess() = shoot("home_no_access") { MainScreen(State(true)) }
    @Test fun folders() = shoot("folders", { part = Part.Folders }) { MainScreen(state) }
    @Test fun playlists() = shoot("playlists", { part = Part.Playlists }) { MainScreen(state) }
    @Test fun places() = shoot("places", { part = Part.Places }) { MainScreen(state) }
    @Test fun noPlaces() = shoot("places_none", { part = Part.Places }) { MainScreen(state.copy(places = emptyList())) }
    @Test fun search() = shoot("search", { query = "harbour" }) { MainScreen(state) }
    @Test fun folder() = shoot("folder", { stack += Screens.Folder("$root/Movies/Harbour Lights") }) { FolderScreen(state, "$root/Movies/Harbour Lights") }
    @Test fun pictures() = shoot("all_pictures", { stack += Screens.All }) { AllScreen(state.copy(settings = state.settings.copy(grid = true))) }
    @Test fun picked() = shoot("all_picked", { stack += Screens.All; picked += library.take(2) }) { AllScreen(state) }
    @Test fun playlist() = shoot("playlist", { stack += Screens.Playlist(1) }) { PlaylistScreen(state, 1) }
    @Test fun place() = Screens.Place(state.places[1], "https://cloud.example.org/x/", "Nextcloud").let { here ->
        shoot("place", { stack += here }) {
            ListPage(state, here.name) {
                PlaceList(state, here, Listing(listOf("Series" to "https://cloud.example.org/x/s/", "Holidays" to "https://cloud.example.org/x/h/"), listOf(Video("https://cloud.example.org/x/Lake.mp4", "Lake.mp4", "https://cloud.example.org/x/", 88_000_000))), 0, {}, { _, _ -> })
            }
        }
    }
    @Test fun placeFailed() = Screens.Place(state.places[1], "https://cloud.example.org/x/", "Nextcloud").let { here -> shoot("place_failed", { stack += here }) { ListPage(state, here.name) { PlaceList(state, here, null, R.string.not_reached, {}, { _, _ -> }) } } }
    @Test fun settings() = shoot("settings") { SettingsScreen(state) }
    @Test fun mpv() = shoot("mpv") { MpvScreen() }

    @Test fun player() = player("player")
    @Test fun playerTall() = player("player_tall", wide = false)
    @Test fun opening() = player("player_skip", position = 20_000, player = playing.copy(resumed = 20_000, paused = true, sleepAtEnd = true, loopFrom = 5_000, fit = Fit.Fill, speed = 1.5))
    @Test fun locked() = player("player_locked", locked = true)
    @Test fun failed() = player("player_failed", player = playing.copy(loaded = false, failure = "loading failed"))
    @Test fun failedTall() = player("player_failed_tall", wide = false, player = playing.copy(loaded = false, failure = "loading failed"))
    @Test fun live() = player("player_live", player = playing.copy(queue = Queue(listOf(Video("https://example.org/live.m3u8", "live"))), title = "Example TV", duration = 0, canSeek = false, chapters = emptyList(), marks = emptyList())) // a ring that turns would never let the picture be taken
    @Test fun seeking() = player("hint_seek", hint = Hint.Seek(754_000, 1_210_000))
    @Test fun volume() = player("hint_volume", hint = Hint.Volume(65), wide = false)

    @Test fun subtitles() = player("panel_subtitles", panel = Panel.Subtitles)
    @Test fun subtitlesTall() = player("panel_subtitles_tall", panel = Panel.Subtitles, wide = false)
    @Test fun sound() = player("panel_sound", panel = Panel.Sound)
    @Test fun queue() = player("panel_queue", panel = Panel.Queue)
    @Test fun speed() = player("panel_speed", panel = Panel.Speed)
    @Test fun more() = player("panel_more", panel = Panel.More, wide = false)
    @Test fun chapters() = player("panel_chapters", panel = Panel.Chapters)
    @Test fun picture() = player("panel_picture", panel = Panel.Picture)
    @Test fun shape() = player("panel_shape", panel = Panel.Shape)
    @Test fun sleep() = player("panel_sleep", panel = Panel.Sleep, wide = false)

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "dark={0} corner={1}")
        fun cases() = listOf(arrayOf<Any>(false, 0), arrayOf<Any>(false, 24), arrayOf<Any>(true, 0), arrayOf<Any>(true, 24))

        private val skies = listOf(0xFF24324F to 0xFFE79A6B, 0xFF1C2B45 to 0xFF88A9C9, 0xFF3A2747 to 0xFFD98BA0, 0, 0xFF2F6DA8 to 0xFFCBE3F2, 0xFF6B4A2B to 0xFFF0D9A8, 0xFF50302A to 0xFFE2B77E, 0xFF253B36 to 0xFFA8C9A0)

        /** Hills before a sky, as a frame of a film. */
        private fun scene(i: Int): Bitmap {
            val (above, below) = skies[i] as? Pair<*, *> ?: (0xFF24324F to 0xFFE79A6B)
            val picture = Bitmap.createBitmap(960, 540, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(picture)
            canvas.drawPaint(Paint().apply { shader = LinearGradient(0f, 0f, 0f, 400f, (above as Long).toInt(), (below as Long).toInt(), Shader.TileMode.CLAMP) })
            val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            paint.color = 0xCCFFF3D6.toInt()
            canvas.drawCircle(660f - i * 40, 230f, 46f, paint)
            paint.color = 0xFF2A2F3A.toInt()
            canvas.drawCircle(260f, 760f, 400f, paint)
            paint.color = 0xFF171B24.toInt()
            canvas.drawCircle(820f, 860f, 460f, paint)
            return picture
        }
    }
}
