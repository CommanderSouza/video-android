package local.video.android

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import local.escale.theme.EscaleTheme
import local.video.core.Library
import local.video.core.Names
import local.video.core.Order
import local.video.core.Place
import local.video.core.Video

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        Store.init(this)
        if (savedInstanceState == null) read(intent)
        setContent { EscaleTheme { Root() } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        read(intent)
    }

    /** Escale opens a video, or a folder, by what [ShareWithEscale] called it. */
    private fun read(intent: Intent) {
        if (intent.action != OPEN) return
        val id = intent.getStringExtra("id") ?: return
        lifecycleScope.launch {
            val state = Store.state.first { it.loaded }
            val video = state.library.firstOrNull { it.id == id } ?: state.seen[id]?.video ?: return@launch Store.say(R.string.gone)
            playSeries(this@MainActivity, state, video)
        }
    }

    override fun onStart() {
        super.onStart()
        Store.refresh()
    }

    companion object {
        /** Plays the video of the extra `id`, from where it was left. */
        const val OPEN = "local.video.action.OPEN"
    }
}

/** Plays [video], and the rest of its series after it. */
fun playSeries(context: Context, state: State, video: Video, start: Long? = null) {
    val series = Library.sorted(state.library.filter { it.folder == video.folder && Names.sameSeries(it.name, video.name) && it.id != video.id } + video, Order.Name)
    PlayerActivity.play(context, if (video.isFile) series else listOf(video), if (video.isFile) series.indexOfFirst { it.id == video.id } else 0, start)
}

sealed interface Screens {
    data class Folder(val path: String) : Screens
    data class Playlist(val id: Long) : Screens
    data class Place(val place: local.video.core.Place, val address: String, val name: String) : Screens
    data object All : Screens
    data object Settings : Screens
    data object Hidden : Screens
    data object Mpv : Screens
}

/** The four parts of the main screen. */
enum class Part { Home, Folders, Playlists, Places }

/** Where the screens go, and how they tell what happened. */
class Nav(private val scope: CoroutineScope, val snack: SnackbarHostState) {
    val stack: SnapshotStateList<Screens> = mutableStateListOf()
    var part by mutableStateOf(Part.Home)
    var query by mutableStateOf("")

    /** What was picked with a long press, over the list it is in. */
    val picked: SnapshotStateList<Video> = mutableStateListOf()

    fun go(screen: Screens) {
        picked.clear()
        if (stack.lastOrNull() != screen) stack += screen
    }

    fun back() {
        if (picked.isNotEmpty()) picked.clear() else stack.removeLastOrNull()
    }

    fun pick(video: Video) {
        if (!picked.removeAll { it.id == video.id }) picked += video
    }

    fun say(text: String) {
        scope.launch {
            snack.currentSnackbarData?.dismiss()
            snack.showSnackbar(text)
        }
    }
}

val LocalNav = staticCompositionLocalOf<Nav> { error("No navigation") }

@Composable
private fun Root() {
    val state by Store.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val nav = remember { Nav(scope, SnackbarHostState()) }
    val resources = LocalResources.current
    LaunchedEffect(Unit) { Store.said.collect { nav.say(resources.getString(it)) } }
    Surface(Modifier.fillMaxSize(), color = ScreenColor) {
        CompositionLocalProvider(LocalNav provides nav) {
            if (!state.loaded) return@CompositionLocalProvider
            // The list stays underneath, where it was scrolled to
            MainScreen(state)
            val top = nav.stack.lastOrNull()
            if (top != null) Surface(Modifier.fillMaxSize(), color = ScreenColor) {
                Box {
                    when (top) {
                        is Screens.Folder -> FolderScreen(state, top.path)
                        is Screens.Playlist -> PlaylistScreen(state, top.id)
                        is Screens.Place -> PlaceScreen(state, top)
                        Screens.All -> AllScreen(state)
                        Screens.Settings -> SettingsScreen(state)
                        Screens.Hidden -> HiddenScreen(state)
                        Screens.Mpv -> MpvScreen()
                    }
                }
            }
            BackHandler(nav.stack.isNotEmpty() || nav.picked.isNotEmpty()) { nav.back() }
        }
    }
}

val mediaPermissions = arrayOf(Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED, Manifest.permission.POST_NOTIFICATIONS)

/** Android's page on which the app gets access to all files. */
fun askForFiles(context: Context) {
    val own = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.fromParts("package", context.packageName, null))
    // Some phones have only the list of all apps
    runCatching { context.startActivity(own.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        .onFailure { runCatching { context.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
}

/** A name to show for where a video is. */
fun folderName(video: Video): String = when {
    video.isFile -> video.folder.removePrefix("/storage/emulated/0/").ifEmpty { "/" }
    video.isDocument -> Uri.decode(video.folder).substringAfterLast(':').substringAfterLast('/')
    else -> Uri.decode(video.folder).removePrefix("https://").removePrefix("http://").trimEnd('/')
}
