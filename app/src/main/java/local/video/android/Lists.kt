package local.video.android

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.ManagedActivityResultLauncher
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import kotlinx.coroutines.launch
import local.video.core.Dav
import local.video.core.Folder
import local.video.core.Library
import local.video.core.Order
import local.video.core.Place
import local.video.core.Playlist
import local.video.core.Times
import local.video.core.Video
import java.io.File
import java.io.IOException

/** A screen with a list under a bar, which turns into the bar of what is picked. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ListPage(state: State, title: String, actions: @Composable () -> Unit = {}, content: @Composable () -> Unit) {
    val nav = LocalNav.current
    Scaffold(
        containerColor = ScreenColor,
        topBar = {
            if (nav.picked.isNotEmpty()) PickedBar(state)
            else TopAppBar(
                { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) }, colors = barColors(), navigationIcon = { SymButton(R.drawable.sym_arrow_back, stringResource(R.string.back), onClick = nav::back) }, actions = { actions() },
            )
        },
        snackbarHost = { SnackbarHost(nav.snack) },
    ) { padding -> Box(Modifier.padding(padding).fillMaxSize()) { content() } }
}

/** The bar over a list while videos in it are picked. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PickedBar(state: State) {
    val nav = LocalNav.current
    val context = LocalContext.current
    var adding by remember { mutableStateOf(false) }
    var open by remember { mutableStateOf(false) }
    val delete = rememberDelete { nav.picked.clear() }
    val videos = nav.picked.toList()
    TopAppBar(
        { Text(pluralStringResource(R.plurals.picked, videos.size, videos.size), maxLines = 1) },
        colors = androidx.compose.material3.TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
        navigationIcon = { SymButton(R.drawable.sym_close, stringResource(R.string.cancel)) { nav.picked.clear() } },
        actions = {
            SymButton(R.drawable.sym_play_arrow_fill1, stringResource(R.string.play)) { nav.picked.clear(); PlayerActivity.play(context, videos) }
            SymButton(R.drawable.sym_playlist_add, stringResource(R.string.add_to_list)) { adding = true }
            if (videos.all { it.isFile }) SymButton(R.drawable.sym_delete, stringResource(R.string.delete)) { delete(videos) }
            Box {
                SymButton(R.drawable.sym_more_vert, stringResource(R.string.more)) { open = true }
                DropdownMenu(open, { open = false }, shape = MaterialTheme.shapes.medium) {
                    val all = videos.all { state.seen[it.id]?.finished == true }
                    DropdownMenuItem({ Text(stringResource(if (all) R.string.mark_unwatched else R.string.mark_watched)) }, { open = false; Store.finished(videos, !all); nav.picked.clear() }, leadingIcon = { Sym(R.drawable.sym_done_all) })
                    if (videos.all { it.isFile }) DropdownMenuItem({ Text(stringResource(R.string.share)) }, { open = false; share(context, videos) }, leadingIcon = { Sym(R.drawable.sym_share) })
                }
            }
        },
    )
    if (adding) AddToList(state, videos) { adding = false; nav.picked.clear() }
}

@Composable
fun VideoMenu(state: State, video: Video, open: Boolean, onClose: () -> Unit) {
    val context = LocalContext.current
    val nav = LocalNav.current
    var adding by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    var about by remember { mutableStateOf(false) }
    val delete = rememberDelete {}
    val seen = state.seen[video.id]
    @Composable
    fun item(icon: Int, text: Int, onClick: () -> Unit) = DropdownMenuItem({ Text(stringResource(text)) }, { onClose(); onClick() }, leadingIcon = { Sym(icon) })
    DropdownMenu(open, onClose, shape = MaterialTheme.shapes.medium) {
        if (seen != null && seen.started && !seen.finished) item(R.drawable.sym_replay, R.string.play_from_start) { playSeries(context, state, video, 0) }
        if (Player.isOpen) item(R.drawable.sym_queue_play_next, R.string.play_next) { Player.playNext(video) }
        item(R.drawable.sym_playlist_add, R.string.add_to_list) { adding = true }
        item(R.drawable.sym_done_all, if (seen?.finished == true) R.string.mark_unwatched else R.string.mark_watched) { Store.finished(listOf(video), seen?.finished != true) }
        if (seen != null) item(R.drawable.sym_history, R.string.forget) { Store.forget(listOf(video.id)) }
        if (video.isFile) {
            item(R.drawable.sym_share, R.string.share) { share(context, listOf(video)) }
            item(R.drawable.sym_drive_file_rename_outline, R.string.rename) { renaming = true }
            if (nav.stack.lastOrNull() !is Screens.Folder) item(R.drawable.sym_folder_open, R.string.show_folder) { nav.go(Screens.Folder(video.folder)) }
        }
        item(R.drawable.sym_info, R.string.about_video) { about = true }
        if (video.isFile) item(R.drawable.sym_delete, R.string.delete) { delete(listOf(video)) }
    }
    if (adding) AddToList(state, listOf(video)) { adding = false }
    if (renaming) RenameDialog(video) { renaming = false }
    if (about) AboutDialog(state, video) { about = false }
}

@Composable
fun FolderMenu(state: State, folder: Folder, open: Boolean, onClose: () -> Unit) {
    val context = LocalContext.current
    DropdownMenu(open, onClose, shape = MaterialTheme.shapes.medium) {
        DropdownMenuItem({ Text(stringResource(R.string.play_all)) }, { onClose(); PlayerActivity.play(context, Library.sorted(folder.videos, state.settings.order)) }, leadingIcon = { Sym(R.drawable.sym_play_arrow_fill1) })
        val all = folder.videos.all { state.seen[it.id]?.finished == true }
        DropdownMenuItem({ Text(stringResource(if (all) R.string.mark_unwatched else R.string.mark_watched)) }, { onClose(); Store.finished(folder.videos, !all) }, leadingIcon = { Sym(R.drawable.sym_done_all) })
        DropdownMenuItem({ Text(stringResource(R.string.hide_folder)) }, { onClose(); Store.change { it.copy(hidden = it.hidden + folder.path) }; Store.say(R.string.folder_hidden) }, leadingIcon = { Sym(R.drawable.sym_visibility_off) })
    }
}

/** Deletes after a question: the app's own, or Android's when it insists on asking. */
@Composable
private fun rememberDelete(onDone: () -> Unit): (List<Video>) -> Unit {
    val scope = rememberCoroutineScope()
    var wanted by remember { mutableStateOf<List<Video>>(emptyList()) }
    var asking by remember { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { answer ->
        if (answer.resultCode == android.app.Activity.RESULT_OK) {
            Store.gone(wanted)
            onDone()
        }
    }
    fun go() {
        scope.launch {
            when (val change = Store.delete(wanted)) {
                Change.Done -> onDone()
                Change.Failed -> Store.say(R.string.delete_failed)
                is Change.Ask -> ask.launch(IntentSenderRequest.Builder(change.question).build())
            }
        }
    }
    if (asking) Confirm(
        pluralStringResource(R.plurals.delete_title, wanted.size, wanted.size), if (wanted.size == 1) stringResource(R.string.delete_one, wanted.single().name) else stringResource(R.string.delete_many), stringResource(R.string.delete), { asking = false }, ::go,
    )
    return { videos ->
        wanted = videos
        if (android.os.Environment.isExternalStorageManager()) asking = true else go()
    }
}

private fun share(context: Context, videos: List<Video>) {
    val addresses = ArrayList(videos.map { if (it.media != 0L) Phone.uri(it) else FileProvider.getUriForFile(context, "${context.packageName}.files", File(it.id)) })
    val intent = if (addresses.size == 1) Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, addresses.single()) else Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, addresses)
    intent.setType("video/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION).clipData = ClipData.newRawUri(null, addresses.first()).apply { addresses.drop(1).forEach { addItem(ClipData.Item(it)) } }
    context.startActivity(Intent.createChooser(intent, null))
}

@Composable
private fun RenameDialog(video: Video, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf(video.name.substringBeforeLast('.')) }
    var wrong by remember { mutableStateOf(false) }
    lateinit var ask: ManagedActivityResultLauncher<IntentSenderRequest, androidx.activity.result.ActivityResult>
    fun go(again: Boolean) {
        scope.launch {
            when (val change = Store.rename(video, name)) {
                Change.Done -> onDismiss()
                Change.Failed -> wrong = true
                is Change.Ask -> if (again) wrong = true else ask.launch(IntentSenderRequest.Builder(change.question).build())
            }
        }
    }
    ask = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { if (it.resultCode == android.app.Activity.RESULT_OK) go(again = true) }
    AlertDialog(
        onDismiss, title = { Text(stringResource(R.string.rename)) },
        text = { Entry(name, { name = it; wrong = false }, stringResource(R.string.name), action = ImeAction.Done, error = if (wrong) stringResource(R.string.rename_failed) else null, onDone = { go(false) }) },
        confirmButton = { TextButton({ go(false) }, enabled = name.isNotBlank()) { Text(stringResource(R.string.rename)) } }, dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun AboutDialog(state: State, video: Video, onDismiss: () -> Unit) = AlertDialog(
    onDismiss, title = { Text(Phone.title(video, state.settings.tidyNames)) }, confirmButton = { TextButton(onDismiss) { Text(stringResource(R.string.close)) } },
    text = {
        Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp)) {
            val seen = state.seen[video.id]
            Fact(R.string.file, video.name)
            if (video.folder.isNotEmpty()) Fact(R.string.place, folderName(video))
            if (video.duration > 0) Fact(R.string.length, Times.clock(video.duration))
            if (video.width > 0) Fact(R.string.picture, joined("${video.width} × ${video.height}", Times.resolution(video.width, video.height)))
            if (video.size > 0) Fact(R.string.size, size(video.size))
            if (video.added > 0) Fact(R.string.added, day(video.added))
            if (seen != null) Fact(R.string.watched_title, joined(if (seen.finished) stringResource(R.string.to_the_end) else Times.clock(seen.position), ago(seen.at)))
        }
    },
)

@Composable
private fun Fact(name: Int, value: String) = Column {
    Text(stringResource(name), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Text(value, style = MaterialTheme.typography.bodyMedium)
}

/** What a list holds, how it is sorted, and whether as rows or pictures. */
@Composable
fun OrderRow(count: String, order: Order, grid: Boolean?, onGrid: () -> Unit = {}, onOrder: (Order) -> Unit) = Row(Modifier.fillMaxWidth().padding(start = 28.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
    var open by remember { mutableStateOf(false) }
    Text(count, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.secondary)
    Box {
        TextButton({ open = true }) {
            Text(stringResource(order.text))
            Sym(R.drawable.sym_expand_more)
        }
        DropdownMenu(open, { open = false }, shape = MaterialTheme.shapes.medium) {
            for (one in Order.entries) DropdownMenuItem({ Text(stringResource(one.text)) }, { open = false; onOrder(one) }, leadingIcon = { if (one == order) Sym(R.drawable.sym_check) })
        }
    }
    if (grid != null) SymButton(if (grid) R.drawable.sym_view_list else R.drawable.sym_grid_view, stringResource(if (grid) R.string.as_rows else R.string.as_pictures), onClick = onGrid)
}

private val Order.text get() = when (this) {
    Order.Name -> R.string.by_name
    Order.Newest -> R.string.by_date
    Order.Longest -> R.string.by_length
    Order.Largest -> R.string.by_size
}

@Composable
private fun Videos(state: State, videos: List<Video>) {
    val context = LocalContext.current
    val sorted = remember(videos, state.settings.order) { Library.sorted(videos, state.settings.order) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 4.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        item {
            OrderRow(pluralStringResource(R.plurals.videos, sorted.size, sorted.size), state.settings.order, state.settings.grid, { Store.change { it.copy(grid = !it.grid) } }) { order -> Store.change { it.copy(order = order) } }
        }
        videos(state, sorted, "video") { PlayerActivity.play(context, sorted, it) }
    }
}

@Composable
fun FolderScreen(state: State, path: String) {
    val nav = LocalNav.current
    val videos = remember(state.library, path) { state.library.filter { it.folder == path } }
    val folder = Folder(path, videos)
    // Its last video was deleted or moved
    LaunchedEffect(videos.isEmpty()) { if (videos.isEmpty()) nav.back() }
    var menu by remember { mutableStateOf(false) }
    ListPage(state, if (path == "/storage/emulated/0") stringResource(R.string.phone) else folder.name, {
        Box {
            SymButton(R.drawable.sym_more_vert, stringResource(R.string.more)) { menu = true }
            FolderMenu(state, folder, menu) { menu = false }
        }
    }) { Videos(state, videos) }
}

@Composable
fun AllScreen(state: State) = ListPage(state, stringResource(R.string.all_videos)) { Videos(state, state.videos) }

@Composable
fun PlaylistsPart(state: State) {
    val nav = LocalNav.current
    var naming by remember { mutableStateOf(false) }
    if (state.playlists.isEmpty()) Empty(R.drawable.sym_playlist_play, stringResource(R.string.no_lists)) { Act(stringResource(R.string.new_list), R.drawable.sym_add, main = true) { naming = true } }
    else Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
        Section {
            for (list in state.playlists) row {
                Line(
                    list.name, joined(pluralStringResource(R.plurals.videos, list.videos.size, list.videos.size), list.videos.sumOf { it.duration }.takeIf { it > 0 }?.let(Times::clock)), R.drawable.sym_playlist_play, onClick = { nav.go(Screens.Playlist(list.id)) },
                ) { Sym(R.drawable.sym_chevron_right) }
            }
            row { Line(stringResource(R.string.new_list), null, R.drawable.sym_add, onClick = { naming = true }) }
        }
    }
    if (naming) NameDialog(stringResource(R.string.new_list), "", { naming = false }) { Store.newPlaylist(it) }
}

@Composable
fun PlaylistScreen(state: State, id: Long) {
    val nav = LocalNav.current
    val context = LocalContext.current
    val list = state.playlists.firstOrNull { it.id == id } ?: return LaunchedEffect(Unit) { nav.back() }
    var menu by remember { mutableStateOf(false) }
    var naming by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    ListPage(state, list.name, {
        if (list.videos.isNotEmpty()) SymButton(R.drawable.sym_play_arrow_fill1, stringResource(R.string.play_all)) { PlayerActivity.play(context, list.videos) }
        Box {
            SymButton(R.drawable.sym_more_vert, stringResource(R.string.more)) { menu = true }
            DropdownMenu(menu, { menu = false }, shape = MaterialTheme.shapes.medium) {
                DropdownMenuItem({ Text(stringResource(R.string.rename)) }, { menu = false; naming = true }, leadingIcon = { Sym(R.drawable.sym_drive_file_rename_outline) })
                DropdownMenuItem({ Text(stringResource(R.string.delete_list)) }, { menu = false; deleting = true }, leadingIcon = { Sym(R.drawable.sym_delete) })
            }
        }
    }) {
        if (list.videos.isEmpty()) Empty(R.drawable.sym_playlist_add, stringResource(R.string.empty_list))
        else LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 4.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            videos(state, list.videos, "list", end = { i, video -> ListItemMenu(list, i, video) }) { PlayerActivity.play(context, list.videos, it) }
        }
    }
    if (naming) NameDialog(stringResource(R.string.rename), list.name, { naming = false }) { name -> Store.changePlaylist(id) { it.copy(name = name) } }
    if (deleting) Confirm(stringResource(R.string.delete_list), stringResource(R.string.delete_list_more, list.name), stringResource(R.string.delete), { deleting = false }) { Store.deletePlaylist(id) }
}

@Composable
private fun ListItemMenu(list: Playlist, index: Int, video: Video) = Box {
    var open by remember { mutableStateOf(false) }
    fun move(to: Int) = Store.changePlaylist(list.id) { it.copy(videos = it.videos.toMutableList().apply { if (index < size && to in indices) add(to, removeAt(index)) }) }
    SymButton(R.drawable.sym_more_vert, stringResource(R.string.more)) { open = true }
    DropdownMenu(open, { open = false }, shape = MaterialTheme.shapes.medium) {
        if (index > 0) DropdownMenuItem({ Text(stringResource(R.string.move_up)) }, { open = false; move(index - 1) }, leadingIcon = { Sym(R.drawable.sym_arrow_upward) })
        if (index < list.videos.lastIndex) DropdownMenuItem({ Text(stringResource(R.string.move_down)) }, { open = false; move(index + 1) }, leadingIcon = { Sym(R.drawable.sym_swap_vert) })
        DropdownMenuItem({ Text(stringResource(R.string.take_out)) }, { open = false; Store.changePlaylist(list.id) { it.copy(videos = it.videos - video) } }, leadingIcon = { Sym(R.drawable.sym_remove) })
    }
}

@Composable
private fun NameDialog(title: String, start: String, onDismiss: () -> Unit, onName: (String) -> Unit) {
    var name by remember { mutableStateOf(start) }
    fun done() {
        if (name.isBlank()) return
        onDismiss()
        onName(name.trim())
    }
    AlertDialog(
        onDismiss, title = { Text(title) }, text = { Entry(name, { name = it }, stringResource(R.string.name), action = ImeAction.Done, onDone = ::done) },
        confirmButton = { TextButton(::done, enabled = name.isNotBlank()) { Text(stringResource(R.string.save)) } }, dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun AddToList(state: State, videos: List<Video>, onDismiss: () -> Unit) {
    var naming by remember { mutableStateOf(state.playlists.isEmpty()) }
    if (naming) return NameDialog(stringResource(R.string.new_list), "", onDismiss) { Store.newPlaylist(it, videos); Store.say(R.string.added_to_list) }
    AlertDialog(
        onDismiss, title = { Text(stringResource(R.string.add_to_list)) }, confirmButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } },
        text = {
            Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                for (list in state.playlists) Line(list.name, pluralStringResource(R.plurals.videos, list.videos.size, list.videos.size), R.drawable.sym_playlist_play, onClick = { Store.addTo(list.id, videos); Store.say(R.string.added_to_list); onDismiss() })
                Line(stringResource(R.string.new_list), null, R.drawable.sym_add, onClick = { naming = true })
            }
        },
    )
}

// Places

@Composable
fun PlacesPart(state: State) {
    val nav = LocalNav.current
    val context = LocalContext.current
    var server by remember { mutableStateOf<Place?>(null) }
    var link by remember { mutableStateOf(false) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        val document = android.provider.DocumentsContract.buildDocumentUriUsingTree(uri, android.provider.DocumentsContract.getTreeDocumentId(uri))
        Store.addPlace(Place(System.currentTimeMillis(), Phone.name(context, document) ?: Uri.decode(uri.lastPathSegment.orEmpty()).substringAfterLast(':'), uri.toString()))
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
        if (state.places.isEmpty()) Text(stringResource(R.string.places_more), Modifier.padding(horizontal = 28.dp, vertical = 16.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        else Section {
            for (place in state.places) row {
                Line(place.name, if (place.isDocument) null else folderName(Video("", "", place.address)), if (place.isDocument) R.drawable.sym_folder else R.drawable.sym_cloud, onClick = { nav.go(Screens.Place(place, place.address, place.name)) }) {
                    PlaceMenu(place) { server = place }
                }
            }
        }
        Section(stringResource(R.string.add_place)) {
            row { Line(stringResource(R.string.pick_folder), stringResource(R.string.pick_folder_more), R.drawable.sym_folder_open, onClick = { runCatching { pick.launch(null) }.onFailure { Store.say(R.string.no_picker) } }) }
            row { Line(stringResource(R.string.dav), stringResource(R.string.dav_more), R.drawable.sym_cloud, onClick = { server = Place(0, "", "") }) }
            row { Line(stringResource(R.string.open_link), stringResource(R.string.open_link_more), R.drawable.sym_link, onClick = { link = true }) }
        }
    }
    server?.let { ServerDialog(it) { server = null } }
    if (link) LinkDialog { link = false }
}

@Composable
private fun PlaceMenu(place: Place, onEdit: () -> Unit) = Box {
    var open by remember { mutableStateOf(false) }
    SymButton(R.drawable.sym_more_vert, stringResource(R.string.more)) { open = true }
    DropdownMenu(open, { open = false }, shape = MaterialTheme.shapes.medium) {
        if (!place.isDocument) DropdownMenuItem({ Text(stringResource(R.string.change)) }, { open = false; onEdit() }, leadingIcon = { Sym(R.drawable.sym_edit) })
        DropdownMenuItem({ Text(stringResource(R.string.remove_place)) }, { open = false; Store.removePlace(place) }, leadingIcon = { Sym(R.drawable.sym_delete) })
    }
}

/** Adds a WebDAV server, once it has answered. */
@Composable
private fun ServerDialog(place: Place, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var address by remember { mutableStateOf(place.address) }
    var name by remember { mutableStateOf(place.name) }
    var user by remember { mutableStateOf(place.user) }
    var password by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var wrong by remember { mutableIntStateOf(0) }
    fun save() {
        val whole = Dav.address(address) ?: return Unit.also { wrong = R.string.wrong_address }
        busy = true
        wrong = 0
        scope.launch {
            val kept = if (password.isEmpty() && user.trim() == place.user && whole == place.address) place.password else if (user.isBlank()) "" else Secrets.encrypt(password)
            val new = Place(place.id.takeIf { it != 0L } ?: System.currentTimeMillis(), name.trim().ifEmpty { Uri.parse(whole).host.orEmpty() }, whole, user.trim(), kept)
            try {
                Places.list(context, new)
                Store.addPlace(new)
                onDismiss()
            } catch (e: IOException) {
                wrong = reason(e)
            }
            busy = false
        }
    }
    AlertDialog(
        onDismiss, title = { Text(stringResource(R.string.dav)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                Entry(address, { address = it; wrong = 0 }, stringResource(R.string.address), support = stringResource(R.string.dav_example), error = if (wrong != 0) stringResource(wrong) else null)
                // A password goes readable through the network then
                if (Dav.address(address)?.startsWith("http://") == true) Banner(stringResource(R.string.not_encrypted), R.drawable.sym_warning)
                Entry(user, { user = it }, stringResource(R.string.user))
                Entry(password, { password = it }, stringResource(R.string.password), secret = true, support = if (place.password.isNotEmpty()) stringResource(R.string.password_kept) else null)
                Entry(name, { name = it }, stringResource(R.string.name_if_wanted), action = ImeAction.Done, onDone = ::save)
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        },
        confirmButton = { TextButton(::save, enabled = address.isNotBlank() && !busy) { Text(stringResource(R.string.connect)) } }, dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

private fun reason(e: IOException): Int = when {
    e is HttpException && e.status in setOf(401, 403) -> R.string.wrong_login
    e is HttpException && e.status == 404 -> R.string.nothing_there
    e is HttpException && e.status in 300..399 -> R.string.moved_there
    e is javax.net.ssl.SSLException -> R.string.no_certificate
    e is java.net.UnknownHostException || e is java.net.ConnectException || e is java.net.SocketTimeoutException -> R.string.not_reached
    e is HttpException -> R.string.server_error
    else -> R.string.not_dav
}

@Composable
fun LinkDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var address by remember { mutableStateOf("") }
    val whole = address.trim().let { if (it.isEmpty() || "://" in it) it else "https://$it" }
    val fine = runCatching { java.net.URI(whole.replace(" ", "%20")) }.getOrNull()?.let { !it.host.isNullOrEmpty() && it.scheme !in setOf("file", "content") } == true
    fun play() {
        if (!fine) return
        scope.launch {
            val link = whole.replace(" ", "%20")
            val videos = Places.playlist(context, Store.state.value.places, link) ?: listOf(Video(link, Uri.decode(link.substringBefore('?').trimEnd('/').substringAfterLast('/')).ifEmpty { link }))
            PlayerActivity.play(context, videos)
            onDismiss()
        }
    }
    AlertDialog(
        onDismiss, title = { Text(stringResource(R.string.open_link)) }, text = { Entry(address, { address = it }, stringResource(R.string.address), support = stringResource(R.string.link_example), action = ImeAction.Done, onDone = ::play) },
        confirmButton = { TextButton(::play, enabled = fine) { Text(stringResource(R.string.play)) } }, dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
fun PlaceScreen(state: State, screen: Screens.Place) {
    val nav = LocalNav.current
    val context = LocalContext.current
    var listing by remember(screen) { mutableStateOf<Listing?>(null) }
    var wrong by remember(screen) { mutableIntStateOf(0) }
    var again by remember(screen) { mutableIntStateOf(0) }
    LaunchedEffect(screen, again) {
        wrong = 0
        try {
            listing = Places.list(context, screen.place, screen.address)
        } catch (e: IOException) {
            wrong = if (screen.place.isDocument) R.string.folder_failed else reason(e)
        }
    }
    ListPage(state, screen.name, { SymButton(R.drawable.sym_refresh, stringResource(R.string.refresh)) { again++ } }) { PlaceList(state, screen, listing, wrong, { again++ }) { videos, i -> PlayerActivity.play(context, videos, i) } }
}

@Composable
fun PlaceList(state: State, screen: Screens.Place, listing: Listing?, wrong: Int, onAgain: () -> Unit, onPlay: (List<Video>, Int) -> Unit) {
    val nav = LocalNav.current
    if (wrong != 0) return Empty(R.drawable.sym_error, stringResource(wrong)) { Act(stringResource(R.string.try_again), R.drawable.sym_refresh, main = true, onClick = onAgain) }
    if (listing == null) return LinearProgressIndicator(Modifier.fillMaxWidth())
    if (listing.folders.isEmpty() && listing.videos.isEmpty()) return Empty(R.drawable.sym_folder_open, stringResource(R.string.empty_folder))
    val videos = remember(listing, state.settings.order) { if (state.settings.order == Order.Longest) listing.videos else Library.sorted(listing.videos, state.settings.order) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 4.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        itemsIndexed(listing.folders, key = { _, folder -> folder.second }) { i, (name, address) ->
            androidx.compose.material3.Surface(Modifier.fillMaxWidth().padding(horizontal = 12.dp), shape = groupShape(i, listing.folders.size), color = MaterialTheme.colorScheme.surfaceBright) {
                Line(name, null, R.drawable.sym_folder, onClick = { nav.go(Screens.Place(screen.place, address, name)) }) { Sym(R.drawable.sym_chevron_right) }
            }
        }
        if (videos.isNotEmpty()) item { OrderRow(pluralStringResource(R.plurals.videos, videos.size, videos.size), state.settings.order, state.settings.grid, { Store.change { it.copy(grid = !it.grid) } }) { order -> Store.change { it.copy(order = order) } } }
        videos(state, videos, "place") { onPlay(videos, it) }
    }
}
