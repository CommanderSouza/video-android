package local.video.android

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import local.video.core.Folder
import local.video.core.Going
import local.video.core.Library
import local.video.core.Seen
import local.video.core.Times
import local.video.core.Video
import local.video.core.Watching

@Composable
fun MainScreen(state: State) {
    val nav = LocalNav.current
    var link by remember { mutableStateOf(false) }
    BackHandler(nav.stack.isEmpty() && nav.picked.isEmpty() && (nav.query.isNotEmpty() || nav.part != Part.Home)) { if (nav.query.isNotEmpty()) nav.query = "" else nav.part = Part.Home }
    val holder = rememberSaveableStateHolder()
    Scaffold(
        containerColor = ScreenColor,
        topBar = {
            if (nav.picked.isNotEmpty() && nav.stack.isEmpty()) PickedBar(state)
            else SearchBar(nav.query, { nav.query = it }, onLink = { link = true })
        },
        bottomBar = { if (nav.picked.isEmpty()) Parts(nav) },
        snackbarHost = { SnackbarHost(nav.snack) },
    ) { padding ->
        Box(Modifier.padding(padding)) {
            if (nav.query.isNotBlank()) SearchResults(state, nav.query)
            else holder.SaveableStateProvider(nav.part) {
                when (nav.part) {
                    Part.Home -> HomePart(state)
                    Part.Folders -> FoldersPart(state)
                    Part.Playlists -> PlaylistsPart(state)
                    Part.Places -> PlacesPart(state)
                }
            }
        }
    }
    if (link) LinkDialog { link = false }
}

@Composable
private fun Parts(nav: Nav) = NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh) {
    for ((part, icon, text) in listOf(
        Triple(Part.Home, R.drawable.sym_home, R.string.home), Triple(Part.Folders, R.drawable.sym_folder, R.string.folders),
        Triple(Part.Playlists, R.drawable.sym_playlist_play, R.string.lists), Triple(Part.Places, R.drawable.sym_lan, R.string.places),
    )) NavigationBarItem(nav.part == part && nav.query.isBlank(), { nav.query = ""; nav.part = part }, { Sym(icon) }, label = { Text(stringResource(text), maxLines = 1) })
}

@Composable
private fun SearchBar(query: String, onQuery: (String) -> Unit, onLink: () -> Unit) {
    val nav = LocalNav.current
    val focus = LocalFocusManager.current
    var open by remember { mutableStateOf(false) }
    Surface(Modifier.statusBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp).fillMaxWidth().height(48.dp), shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Sym(R.drawable.sym_search, null, Modifier.padding(horizontal = 12.dp).size(24.dp), MaterialTheme.colorScheme.onSurfaceVariant)
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                val style = MaterialTheme.typography.bodyLarge
                if (query.isEmpty()) Text(stringResource(R.string.search_videos), style = style, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                BasicTextField(
                    query, onQuery, Modifier.fillMaxWidth(), singleLine = true, textStyle = style.copy(color = MaterialTheme.colorScheme.onSurface), cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
                )
            }
            if (query.isNotEmpty()) SymButton(R.drawable.sym_close, stringResource(R.string.clear)) { onQuery("") }
            Box(Modifier.padding(end = 4.dp)) {
                SymButton(R.drawable.sym_more_vert, stringResource(R.string.more)) { open = true }
                DropdownMenu(open, { open = false }, shape = MaterialTheme.shapes.medium) {
                    DropdownMenuItem({ Text(stringResource(R.string.open_link)) }, { open = false; onLink() }, leadingIcon = { Sym(R.drawable.sym_link) })
                    DropdownMenuItem({ Text(stringResource(R.string.settings)) }, { open = false; nav.go(Screens.Settings) }, leadingIcon = { Sym(R.drawable.sym_settings) })
                }
            }
        }
    }
}

/** Asks for the videos, or says that there are none. False when there is something to show. */
@Composable
private fun Nothing(state: State): Boolean {
    val context = LocalContext.current
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { given ->
        Store.refresh()
        // Refused twice, Android does not ask any more
        val activity = context as? android.app.Activity
        if (given.none { it.value } && activity?.shouldShowRequestPermissionRationale(mediaPermissions[0]) == false) runCatching {
            context.startActivity(android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.fromParts("package", context.packageName, null)))
        }
    }
    if (state.access == Access.None) {
        Empty(R.drawable.sym_video_library, stringResource(R.string.no_access)) { Act(stringResource(R.string.allow), R.drawable.sym_check, main = true) { ask.launch(mediaPermissions) } }
        return true
    }
    if (state.videos.isEmpty()) {
        Empty(R.drawable.sym_movie, stringResource(if (state.access == Access.Some) R.string.no_videos_some else R.string.no_videos)) { if (state.access == Access.Some) Act(stringResource(R.string.pick_more), R.drawable.sym_add) { ask.launch(mediaPermissions) } }
        return true
    }
    return false
}

@Composable
fun HomePart(state: State) {
    val nav = LocalNav.current
    val context = LocalContext.current
    val now = remember(state.library) { System.currentTimeMillis() }
    val new = remember(state.videos, state.seen) { state.videos.filter { Watching.isNew(it, state.seen[it.id], now) }.sortedByDescending { it.added }.take(12) }
    val recent = remember(state.seen, state.going) {
        val shown = state.going.mapTo(mutableSetOf()) { it.video.id }
        val here = state.library.mapTo(mutableSetOf()) { it.id }
        state.seen.values.filter { it.video.id !in shown && (it.video.id in here || !it.video.isFile && it.video.folder.isNotEmpty() || it.video.isWeb) && it.video.folder !in state.settings.hidden }.sortedByDescending { it.at }.take(10)
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 4.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        if (state.going.isNotEmpty()) {
            item { Title(stringResource(R.string.go_on)) }
            item {
                LazyRow(contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(state.going.take(20), key = { it.video.id }) { going -> GoingCard(state, going) { playSeries(context, state, going.video) } }
                }
            }
        }
        if (state.videos.isEmpty()) item { Nothing(state) }
        if (state.access == Access.Some) item { SomeBanner() }
        if (new.isNotEmpty()) {
            item { Title(stringResource(R.string.new_ones)) }
            videos(state, new, "new")
        }
        if (recent.isNotEmpty()) {
            item { Title(stringResource(R.string.watched_lately)) }
            videos(state, recent.map { it.video }, "recent")
        }
        if (state.videos.isNotEmpty()) item {
            Section { row { Line(stringResource(R.string.all_videos), pluralStringResource(R.plurals.videos, state.videos.size, state.videos.size), R.drawable.sym_video_library, onClick = { nav.go(Screens.All) }) { Sym(R.drawable.sym_chevron_right) } } }
        }
    }
}

@Composable
private fun SomeBanner() {
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { Store.refresh() }
    Banner(stringResource(R.string.some_access), R.drawable.sym_info, Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) { ask.launch(mediaPermissions) }
}

@Composable
fun Title(text: String) = Text(text, Modifier.padding(start = 28.dp, end = 16.dp, top = 16.dp, bottom = 6.dp), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.secondary)

@Composable
private fun GoingCard(state: State, going: Going, onClick: () -> Unit) {
    val video = going.video
    var menu by remember { mutableStateOf(false) }
    Surface(Modifier.width(216.dp), shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceBright) {
        Column(Modifier.combinedClickable(onLongClick = { menu = true }, onClick = onClick)) {
            Box(Modifier.fillMaxWidth().aspectRatio(16 / 9f)) {
                Thumb(video, state.seen[video.id].takeIf { !going.next }, Modifier.fillMaxSize())
                if (going.next) Badge(stringResource(R.string.next_part), Modifier.align(Alignment.TopStart).padding(6.dp))
                if (!going.next) Progress(going.part, Modifier.align(Alignment.BottomStart))
            }
            Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                Text(Phone.title(video, state.settings.tidyNames), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    if (going.next) if (going.duration > 0) Times.clock(going.duration) else folderName(video) else stringResource(R.string.left_over, Times.clock((going.duration - going.position).coerceAtLeast(0))),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            VideoMenu(state, video, menu, onClose = { menu = false })
        }
    }
}

@Composable
private fun Badge(text: String, modifier: Modifier) = Surface(modifier, shape = MaterialTheme.shapes.extraSmall, color = MaterialTheme.colorScheme.primary) { Text(text, Modifier.padding(horizontal = 6.dp, vertical = 2.dp), style = MaterialTheme.typography.labelSmall) }

/** A video's picture, or a symbol until there is one. */
@Composable
fun Thumb(video: Video, seen: Seen?, modifier: Modifier) {
    val context = LocalContext.current
    val picture by produceState<Bitmap?>(Thumbs.cached(video, seen), video.id, video.modified, seen?.position?.div(1000)) { value = Thumbs.load(context, video, seen) ?: value }
    Box(modifier.background(MaterialTheme.colorScheme.surfaceContainerHighest), Alignment.Center) {
        val shown = picture
        if (shown == null) Sym(R.drawable.sym_movie, null, Modifier.size(32.dp), MaterialTheme.colorScheme.onSurfaceVariant)
        else Image(shown.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    }
}

/** How much of it was watched, along the bottom of its picture. */
@Composable
private fun Progress(part: Float, modifier: Modifier) = Box(modifier.fillMaxWidth().height(4.dp).background(Color.Black.copy(alpha = 0.5f))) { Box(Modifier.fillMaxWidth(part).fillMaxHeight().background(MaterialTheme.colorScheme.primary)) }

/** Videos as one group of rows, or in twos. */
fun LazyListScope.videos(state: State, videos: List<Video>, key: String, end: (@Composable RowScope.(Int, Video) -> Unit)? = null, onClick: ((Int) -> Unit)? = null) {
    if (state.settings.grid && end == null) {
        items(videos.chunked(2), key = { row -> "$key-${row.first().id}" }, contentType = { "grid" }) { row ->
            Row(Modifier.padding(horizontal = 12.dp, vertical = 3.dp), Arrangement.spacedBy(8.dp)) {
                for (video in row) VideoCard(state, video, Modifier.weight(1f)) { onClick?.invoke(videos.indexOf(video)) }
                if (row.size == 1) Box(Modifier.weight(1f))
            }
        }
        return
    }
    itemsIndexed(videos, key = { i, video -> if (end == null) "$key-${video.id}" else "$key-$i-${video.id}" }, contentType = { _, _ -> "video" }) { i, video ->
        VideoRow(state, video, i, videos.size, end?.let { { it(i, video) } }, onClick?.let { { it(i) } })
    }
}

@Composable
private fun rememberOpen(state: State, video: Video, onClick: (() -> Unit)?): () -> Unit {
    val nav = LocalNav.current
    val context = LocalContext.current
    return { if (nav.picked.isNotEmpty()) nav.pick(video) else if (onClick != null) onClick() else playSeries(context, state, video) }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun VideoRow(state: State, video: Video, index: Int, count: Int, end: (@Composable RowScope.() -> Unit)?, onClick: (() -> Unit)?) {
    val nav = LocalNav.current
    val picked = nav.picked.any { it.id == video.id }
    val seen = state.seen[video.id]
    Surface(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp).semantics { selected = picked }, shape = groupShape(index, count),
        color = if (picked) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceBright,
    ) {
        Row(
            Modifier.combinedClickable(onLongClick = { nav.pick(video) }, onClick = rememberOpen(state, video, onClick)).heightIn(min = 80.dp).padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.width(112.dp).aspectRatio(16 / 9f).clip(MaterialTheme.shapes.small)) {
                Thumb(video, seen, Modifier.fillMaxSize())
                if (seen != null && !seen.finished && seen.started) Progress(seen.part, Modifier.align(Alignment.BottomStart))
                if (picked) Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)), Alignment.Center) { Sym(R.drawable.sym_check, null, tint = MaterialTheme.colorScheme.onPrimary) }
            }
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(Phone.title(video, state.settings.tidyNames), style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(videoLine(video, seen), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (end != null) end() else VideoMore(state, video)
        }
    }
}

@Composable
private fun videoLine(video: Video, seen: Seen?): String = joined(
    if (seen?.finished == true) stringResource(R.string.watched) else null, video.duration.takeIf { it > 0 }?.let(Times::clock), Times.resolution(video.width, video.height), if (video.size > 0 && seen?.finished != true) size(video.size) else null,
)

@Composable
private fun VideoCard(state: State, video: Video, modifier: Modifier, onClick: () -> Unit) {
    val nav = LocalNav.current
    val picked = nav.picked.any { it.id == video.id }
    val seen = state.seen[video.id]
    Surface(modifier.semantics { selected = picked }, shape = MaterialTheme.shapes.medium, color = if (picked) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceBright) {
        Column(Modifier.combinedClickable(onLongClick = { nav.pick(video) }, onClick = rememberOpen(state, video, onClick))) {
            Box(Modifier.fillMaxWidth().aspectRatio(16 / 9f)) {
                Thumb(video, seen, Modifier.fillMaxSize())
                if (video.duration > 0) Surface(Modifier.align(Alignment.BottomEnd).padding(6.dp), shape = MaterialTheme.shapes.extraSmall, color = Color.Black.copy(alpha = 0.6f), contentColor = Color.White) {
                    Text(Times.clock(video.duration), Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.labelSmall)
                }
                if (seen != null && !seen.finished && seen.started) Progress(seen.part, Modifier.align(Alignment.BottomStart))
                if (picked) Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)), Alignment.Center) { Sym(R.drawable.sym_check, null, tint = MaterialTheme.colorScheme.onPrimary) }
            }
            Row(Modifier.padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(Phone.title(video, state.settings.tidyNames), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis)
                VideoMore(state, video)
            }
        }
    }
}

@Composable
private fun VideoMore(state: State, video: Video) = Box {
    var menu by remember { mutableStateOf(false) }
    SymButton(R.drawable.sym_more_vert, stringResource(R.string.more)) { menu = true }
    VideoMenu(state, video, menu, onClose = { menu = false })
}

@Composable
fun FoldersPart(state: State) {
    if (Nothing(state)) return
    val folders = remember(state.videos, state.settings.folderOrder) { Library.folders(state.videos, state.settings.folderOrder) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 4.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        item { OrderRow(pluralStringResource(R.plurals.folders_count, folders.size, folders.size), state.settings.folderOrder, null) { order -> Store.change { it.copy(folderOrder = order) } } }
        itemsIndexed(folders, key = { _, folder -> folder.path }) { i, folder -> FolderRow(state, folder, i, folders.size) }
    }
}

@Composable
private fun FolderRow(state: State, folder: Folder, index: Int, count: Int) {
    val nav = LocalNav.current
    var menu by remember { mutableStateOf(false) }
    Surface(Modifier.fillMaxWidth().padding(horizontal = 12.dp), shape = groupShape(index, count), color = MaterialTheme.colorScheme.surfaceBright) {
        Row(
            Modifier.combinedClickable(onLongClick = { menu = true }) { nav.go(Screens.Folder(folder.path)) }.heightIn(min = 72.dp).padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            val cover = remember(folder) { folder.videos.maxBy { it.added } }
            Thumb(cover, null, Modifier.size(56.dp).clip(MaterialTheme.shapes.small))
            Column(Modifier.weight(1f).padding(horizontal = 16.dp)) {
                Text(if (folder.path == "/storage/emulated/0") stringResource(R.string.phone) else folder.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val left = folder.videos.count { state.seen[it.id]?.finished != true }
                Text(
                    joined(pluralStringResource(R.plurals.videos, folder.videos.size, folder.videos.size), if (left in 1 until folder.videos.size) pluralStringResource(R.plurals.not_watched, left, left) else null, size(folder.size)),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            Box {
                SymButton(R.drawable.sym_more_vert, stringResource(R.string.more)) { menu = true }
                FolderMenu(state, folder, menu) { menu = false }
            }
        }
    }
}

@Composable
private fun SearchResults(state: State, query: String) {
    val nav = LocalNav.current
    val found = remember(state.videos, query) { Library.search(state.videos, query) }
    val folders = remember(state.videos, query) { Library.folders(state.videos).filter { Library.plain(query) in Library.plain(it.name) } }
    val lists = remember(state.playlists, query) { state.playlists.filter { Library.plain(query) in Library.plain(it.name) } }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 4.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        if (found.isEmpty() && folders.isEmpty() && lists.isEmpty()) item { Empty(R.drawable.sym_search, stringResource(R.string.nothing_found)) }
        itemsIndexed(folders.take(5), key = { _, folder -> folder.path }) { i, folder -> FolderRow(state, folder, i, minOf(5, folders.size)) }
        if (lists.isNotEmpty()) item {
            Section { for (list in lists) row { Line(list.name, pluralStringResource(R.plurals.videos, list.videos.size, list.videos.size), R.drawable.sym_playlist_play, onClick = { nav.go(Screens.Playlist(list.id)) }) } }
        }
        if (found.isNotEmpty() && (folders.isNotEmpty() || lists.isNotEmpty())) item { Title(stringResource(R.string.videos_title)) }
        videos(state, found, "found")
    }
}
