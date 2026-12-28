package local.video.android

import android.annotation.SuppressLint
import android.content.Context
import android.content.IntentSender
import android.database.ContentObserver
import android.media.MediaScannerConnection
import android.provider.MediaStore
import android.util.AtomicFile
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import local.escale.integration.EscaleProvider
import local.video.core.Going
import local.video.core.Place
import local.video.core.Playlist
import local.video.core.Seen
import local.video.core.Settings
import local.video.core.Video
import local.video.core.Watching
import java.io.File
import java.io.IOException

/** Everything the app knows, besides what plays. */
data class State(
    val loaded: Boolean = false, val access: Access = Access.None, val library: List<Video> = emptyList(), val seen: Map<String, Seen> = emptyMap(),
    val playlists: List<Playlist> = emptyList(), val places: List<Place> = emptyList(), val settings: Settings = Settings(),
) {
    /** Without the folders that the user does not want to see. */
    val videos: List<Video> by lazy { if (settings.hidden.isEmpty()) library else library.filter { it.folder !in settings.hidden } }
    val going: List<Going> by lazy { Watching.going(videos, seen.values.filter { it.video.folder !in settings.hidden }) }
}

/** What an attempt to change files came to. */
sealed interface Change {
    data object Done : Change

    /** Android wants to ask the user first; the change has to be tried again after a yes, unless Android [does] it itself. */
    data class Ask(val question: IntentSender, val does: Boolean) : Change
    data object Failed : Change
}

/** Keeps the library, what was watched, the lists and the settings, and writes them to files. */
@SuppressLint("StaticFieldLeak") // the application's own context
object Store {
    private val states = MutableStateFlow(State())
    val state: StateFlow<State> = states

    private val messages = MutableSharedFlow<Int>(extraBufferCapacity = 8, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /** Short messages for whoever looks at the app, as the number of a text. */
    val said: SharedFlow<Int> = messages

    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @OptIn(ExperimentalCoroutinesApi::class)
    private val writer = Dispatchers.IO.limitedParallelism(1)
    private lateinit var context: Context
    private val changed = MutableSharedFlow<Unit>(replay = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
    }

    /** Reads what is kept, once. */
    @Synchronized
    fun init(context: Context) {
        if (::context.isInitialized) return
        this.context = context.applicationContext
        scope.launch(writer) {
            val settings = read("settings", Settings.serializer()) ?: Settings()
            val seen = read("seen", ListSerializer(Seen.serializer())).orEmpty().associateBy { it.video.id }
            val playlists = read("playlists", ListSerializer(Playlist.serializer())).orEmpty()
            val places = read("places", ListSerializer(Place.serializer())).orEmpty()
            val access = Access.of(context)
            val library = if (access == Access.None) emptyList() else scan()
            states.value = State(true, access, library, Watching.moved(library, seen), playlists, places, settings)
            follow()
        }
    }

    @OptIn(FlowPreview::class)
    private fun follow() {
        fun <T> keep(name: String, serializer: KSerializer<T>, wait: Long, what: (State) -> T) =
            scope.launch(writer) { states.map(what).distinctUntilChanged().drop(1).debounce(wait).collect { write(name, serializer, it) } }
        keep("settings", Settings.serializer(), 200) { it.settings }
        keep("seen", ListSerializer(Seen.serializer()), 500) { state -> Watching.trimmed(state.seen).values.toList() }
        keep("playlists", ListSerializer(Playlist.serializer()), 100) { it.playlists }
        keep("places", ListSerializer(Place.serializer()), 100) { it.places }
        // Escale's widget asks again when the list changes, not with every second that is watched
        scope.launch {
            states.map { state -> state.settings.shareWithEscale to state.going.map { Triple(it.video.id, (it.part * 50).toInt(), it.next) } }.distinctUntilChanged().drop(1).debounce(1000)
                .collect { EscaleProvider.changed(context) }
        }
        context.contentResolver.registerContentObserver(Phone.videos, true, object : ContentObserver(null) {
            override fun onChange(selfChange: Boolean) {
                changed.tryEmit(Unit)
            }
        })
        // Android says several things about each new file
        scope.launch { changed.filter { states.value.access != Access.None }.debounce(800).collect { look() } }
    }

    private fun scan(): List<Video> = try {
        Phone.read(context)
    } catch (e: RuntimeException) { // the media store of some phones fails while a card comes or goes
        Log.w("Video", "The media store did not answer", e)
        states.value.library
    }

    private suspend fun look() = withContext(writer) {
        val library = scan()
        states.update { it.copy(library = library, seen = Watching.moved(library, it.seen)) }
    }

    /** Looks again at what the app may see, after the user was asked or came back from Android's settings. */
    fun refresh() {
        if (!states.value.loaded) return
        val access = Access.of(context)
        val before = states.value.access
        states.update { it.copy(access = access, library = if (access == Access.None) emptyList() else it.library) }
        if (access != Access.None && (access != before || access == Access.Some)) changed.tryEmit(Unit)
    }

    fun say(message: Int) {
        messages.tryEmit(message)
    }

    fun change(change: (Settings) -> Settings) = states.update { it.copy(settings = change(it.settings)) }

    // What was watched

    fun remember(seen: Seen) = states.update { it.copy(seen = it.seen + (seen.video.id to seen)) }

    fun finished(videos: List<Video>, finished: Boolean) = states.update { state ->
        val now = System.currentTimeMillis()
        val new = videos.associate { video ->
            val old = state.seen[video.id] ?: Seen(video)
            video.id to old.copy(video = video, finished = finished, position = if (finished) old.position else 0, duration = old.duration.takeIf { it > 0 } ?: video.duration, at = now)
        }
        state.copy(seen = state.seen + new)
    }

    /** As if it was never opened. */
    fun forget(ids: Collection<String>) = states.update { it.copy(seen = it.seen - ids.toSet()) }
    fun forgetAll() = states.update { it.copy(seen = emptyMap()) }

    // Lists

    fun newPlaylist(name: String, videos: List<Video> = emptyList()): Long {
        val id = System.currentTimeMillis()
        states.update { state -> state.copy(playlists = state.playlists + Playlist(id, name.trim(), videos)) }
        return id
    }

    fun changePlaylist(id: Long, change: (Playlist) -> Playlist) =
        states.update { state -> state.copy(playlists = state.playlists.map { if (it.id == id) change(it) else it }) }

    fun addTo(id: Long, videos: List<Video>) = changePlaylist(id) { list -> list.copy(videos = list.videos + videos.filter { video -> list.videos.none { it.id == video.id } }) }
    fun deletePlaylist(id: Long) = states.update { state -> state.copy(playlists = state.playlists.filter { it.id != id }) }

    // Places

    fun addPlace(place: Place) = states.update { state -> state.copy(places = state.places.filter { it.id != place.id && it.address != place.address } + place) }
    fun removePlace(place: Place) {
        states.update { state -> state.copy(places = state.places - place) }
        if (place.isDocument) runCatching {
            context.contentResolver.releasePersistableUriPermission(android.net.Uri.parse(place.address), android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    // Files

    /** Deletes files of the phone for good. */
    suspend fun delete(videos: List<Video>): Change = withContext(Dispatchers.IO) {
        if (!android.os.Environment.isExternalStorageManager()) {
            val known = videos.filter { it.media != 0L }
            if (known.isEmpty()) return@withContext Change.Failed
            return@withContext Change.Ask(MediaStore.createDeleteRequest(context.contentResolver, known.map(Phone::uri)).intentSender, does = true)
        }
        val gone = videos.filter { video ->
            val file = File(video.id)
            file.delete() || !file.exists()
        }
        MediaScannerConnection.scanFile(context, gone.map { it.id }.toTypedArray(), null, null)
        gone(gone)
        if (gone.size == videos.size) Change.Done else Change.Failed
    }

    /** Leaves deleted videos out at once, before the media store says so. */
    fun gone(videos: List<Video>) {
        val ids = videos.mapTo(mutableSetOf()) { it.id }
        states.update { state ->
            state.copy(library = state.library.filter { it.id !in ids }, playlists = state.playlists.map { list -> if (list.videos.any { it.id in ids }) list.copy(videos = list.videos.filter { it.id !in ids }) else list })
        }
    }

    /** Gives a file of the phone another name, and keeps its ending. */
    suspend fun rename(video: Video, name: String): Change = withContext(Dispatchers.IO) {
        val ending = video.name.substringAfterLast('.', "")
        val new = name.trim().replace('/', '-') + if (ending.isEmpty()) "" else ".$ending"
        val to = File(File(video.id).parentFile, new)
        if (new == video.name) return@withContext Change.Done
        if (name.isBlank() || to.exists()) return@withContext Change.Failed
        try {
            if (android.os.Environment.isExternalStorageManager()) {
                if (!File(video.id).renameTo(to)) return@withContext Change.Failed
                MediaScannerConnection.scanFile(context, arrayOf(video.id, to.path), null, null)
            } else {
                val values = android.content.ContentValues().apply { put(MediaStore.Video.Media.DISPLAY_NAME, new) }
                if (context.contentResolver.update(Phone.uri(video), values, null, null) == 0) return@withContext Change.Failed
            }
        } catch (e: SecurityException) {
            if (video.media == 0L) return@withContext Change.Failed
            return@withContext Change.Ask(MediaStore.createWriteRequest(context.contentResolver, listOf(Phone.uri(video))).intentSender, does = false)
        } catch (e: RuntimeException) {
            Log.w("Video", "Could not rename", e)
            return@withContext Change.Failed
        }
        val now = video.copy(id = to.path, name = new)
        states.update { state ->
            fun new(one: Video) = if (one.id == video.id) now else one
            val seen = state.seen[video.id]
            state.copy(
                library = state.library.map(::new), playlists = state.playlists.map { list -> list.copy(videos = list.videos.map(::new)) },
                seen = if (seen == null) state.seen else state.seen - video.id + (now.id to seen.copy(video = now)),
            )
        }
        Change.Done
    }

    private fun file(name: String) = AtomicFile(File(context.filesDir, "data/$name.json").apply { parentFile?.mkdirs() })

    private fun <T> read(name: String, serializer: KSerializer<T>): T? {
        val file = file(name)
        return try {
            if (file.baseFile.exists()) json.decodeFromString(serializer, file.readFully().decodeToString()) else null
        } catch (e: IOException) {
            Log.e("Video", "Could not read $name", e)
            null
        } catch (e: SerializationException) {
            // Kept aside, as the next change would write over it
            Log.e("Video", "$name is broken", e)
            runCatching { file.baseFile.copyTo(File(file.baseFile.path + ".broken"), overwrite = true) }
            null
        }
    }

    private fun <T> write(name: String, serializer: KSerializer<T>, value: T) {
        val file = file(name)
        try {
            val out = file.startWrite()
            try {
                out.write(json.encodeToString(serializer, value).toByteArray())
                file.finishWrite(out)
            } catch (e: IOException) {
                file.failWrite(out)
                throw e
            }
        } catch (e: IOException) {
            Log.e("Video", "Could not keep $name", e)
        }
    }
}
