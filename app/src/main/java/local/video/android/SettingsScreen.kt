package local.video.android

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import local.video.core.Captions
import local.video.core.Fonts
import local.video.core.Leaving
import local.video.core.Lettering
import local.video.core.Settings
import local.video.core.Times
import local.video.core.Turning
import local.video.core.languages
import java.io.File
import java.io.IOException

@Composable
fun SettingsScreen(state: State) {
    val nav = LocalNav.current
    val context = LocalContext.current
    val settings = state.settings
    var forgetting by remember { mutableStateOf(false) }
    fun set(change: (Settings) -> Settings) = Store.change(change)
    Page(stringResource(R.string.settings)) {
        Section(stringResource(R.string.playing_title)) {
            row { SwitchLine(stringResource(R.string.resume), stringResource(R.string.resume_more), settings.resume, R.drawable.sym_history) { on -> set { it.copy(resume = on) } } }
            row { SwitchLine(stringResource(R.string.autoplay), stringResource(R.string.autoplay_more), settings.autoplay, R.drawable.sym_playlist_play) { on -> set { it.copy(autoplay = on) } } }
            row { SwitchLine(stringResource(R.string.close_at_end), null, settings.closeAtEnd, R.drawable.sym_close) { on -> set { it.copy(closeAtEnd = on) } } }
            row {
                Pick(stringResource(R.string.leaving), R.drawable.sym_picture_in_picture_alt, settings.leaving, listOf(Leaving.Window to R.string.leaving_window, Leaving.Sound to R.string.leaving_sound, Leaving.Pause to R.string.leaving_pause)) { new -> set { it.copy(leaving = new) } }
            }
            row {
                Pick(stringResource(R.string.turning), R.drawable.sym_screen_rotation, settings.turning, listOf(Turning.Video to R.string.turning_video, Turning.Sensor to R.string.turning_sensor, Turning.Phone to R.string.turning_phone)) { new -> set { it.copy(turning = new) } }
            }
            row { PickText(stringResource(R.string.usual_speed), R.drawable.sym_speed, settings.speed, listOf(0.75, 1.0, 1.25, 1.5, 1.75, 2.0), { Times.speed(it) }) { new -> set { it.copy(speed = new) } } }
            row { SwitchLine(stringResource(R.string.skip_button), stringResource(R.string.skip_button_more), settings.skipButton, R.drawable.sym_skip_next_fill1) { on -> set { it.copy(skipButton = on) } } }
            row { SwitchLine(stringResource(R.string.exact_seek), stringResource(R.string.exact_seek_more), settings.exactSeek, R.drawable.sym_straighten) { on -> set { it.copy(exactSeek = on) } } }
        }
        Section(stringResource(R.string.gestures)) {
            row { PickText(stringResource(R.string.jump), R.drawable.sym_touch_app, settings.jump, listOf(5, 10, 15, 20, 30, 60), { stringResource(R.string.seconds, it) }) { new -> set { it.copy(jump = new) } } }
            row { PickText(stringResource(R.string.hold), R.drawable.sym_touch_long, settings.holdSpeed, listOf(0.0, 1.5, 2.0, 2.5, 3.0), { if (it == 0.0) stringResource(R.string.off) else Times.speed(it) }) { new -> set { it.copy(holdSpeed = new) } } }
            row { SwitchLine(stringResource(R.string.swipe_seek), stringResource(R.string.swipe_seek_more), settings.swipeSeek, R.drawable.sym_swipe) { on -> set { it.copy(swipeSeek = on) } } }
            row { SwitchLine(stringResource(R.string.swipe_light), stringResource(if (settings.swapSides) R.string.right_side else R.string.left_side), settings.swipeLight, R.drawable.sym_brightness_6) { on -> set { it.copy(swipeLight = on) } } }
            row { SwitchLine(stringResource(R.string.swipe_volume), stringResource(if (settings.swapSides) R.string.left_side else R.string.right_side), settings.swipeVolume, R.drawable.sym_volume_up) { on -> set { it.copy(swipeVolume = on) } } }
            row { SwitchLine(stringResource(R.string.swap_sides), null, settings.swapSides, R.drawable.sym_swap_horiz) { on -> set { it.copy(swapSides = on) } } }
            row { SwitchLine(stringResource(R.string.pinch), null, settings.pinch, R.drawable.sym_zoom_in) { on -> set { it.copy(pinch = on) } } }
            row { SwitchLine(stringResource(R.string.previews), stringResource(R.string.previews_more), settings.previews, R.drawable.sym_animated_images) { on -> set { it.copy(previews = on) } } }
        }
        Section(stringResource(R.string.subtitles)) {
            row {
                Pick(stringResource(R.string.captions), R.drawable.sym_subtitles, settings.captions, listOf(Captions.Foreign to R.string.captions_foreign, Captions.Always to R.string.captions_always, Captions.Never to R.string.captions_never)) { new -> set { it.copy(captions = new) } }
            }
            row { Languages(stringResource(R.string.subtitle_languages), stringResource(R.string.subtitle_languages_none), settings.subtitleLanguages) { new -> set { it.copy(subtitleLanguages = new) } } }
        }
        LetteringRows(settings.lettering) { new -> set { it.copy(lettering = new) } }
        Section(stringResource(R.string.sound)) {
            row { Languages(stringResource(R.string.sound_languages), stringResource(R.string.sound_languages_none), settings.soundLanguages) { new -> set { it.copy(soundLanguages = new) } } }
            row { SwitchLine(stringResource(R.string.level), stringResource(R.string.level_more), settings.level, R.drawable.sym_graphic_eq) { on -> set { it.copy(level = on) } } }
            row { PickText(stringResource(R.string.boost), R.drawable.sym_volume_up, settings.boost, listOf(0, 30, 50, 100), { if (it == 0) stringResource(R.string.off) else stringResource(R.string.up_to, 100 + it) }) { new -> set { it.copy(boost = new) } } }
        }
        PictureRows(null, settings, null)
        Section {
            row { SwitchLine(stringResource(R.string.hardware), stringResource(R.string.hardware_more), settings.hardware, R.drawable.sym_memory) { on -> set { it.copy(hardware = on) } } }
            row { SwitchLine(stringResource(R.string.smooth), stringResource(R.string.smooth_more), settings.smooth, R.drawable.sym_animated_images) { on -> set { it.copy(smooth = on) } } }
            row { SwitchLine(stringResource(R.string.new_renderer), stringResource(R.string.next_start), settings.newRenderer, R.drawable.sym_auto_awesome) { on -> set { it.copy(newRenderer = on) } } }
            row { SwitchLine("Vulkan", stringResource(R.string.vulkan_more), settings.vulkan, R.drawable.sym_auto_awesome, settings.newRenderer) { on -> set { it.copy(vulkan = on) } } }
        }
        Section(stringResource(R.string.library)) {
            row { SwitchLine(stringResource(R.string.tidy_names), stringResource(R.string.tidy_names_more), settings.tidyNames, R.drawable.sym_text_fields) { on -> set { it.copy(tidyNames = on) } } }
            row { Line(stringResource(R.string.hidden_folders), if (settings.hidden.isEmpty()) stringResource(R.string.none) else pluralStringResource(R.plurals.folders_count, settings.hidden.size, settings.hidden.size), R.drawable.sym_visibility_off, onClick = { nav.go(Screens.Hidden) }) }
            row {
                Line(
                    stringResource(R.string.access),
                    stringResource(
                        when (state.access) {
                            Access.None -> R.string.access_none
                            Access.Some -> R.string.access_some
                            Access.Videos -> R.string.access_videos
                            Access.Files -> R.string.access_files
                        }
                    ),
                    R.drawable.sym_folder_open, onClick = { askForFiles(context) },
                )
            }
            row { Line(stringResource(R.string.forget_all), stringResource(R.string.forget_all_more), R.drawable.sym_delete, state.seen.isNotEmpty(), onClick = { forgetting = true }) }
        }
        Section("Escale") {
            row { SwitchLine(stringResource(R.string.share_with_escale), stringResource(R.string.share_with_escale_more), settings.shareWithEscale, R.drawable.sym_home) { on -> set { it.copy(shareWithEscale = on) } } }
        }
        Section(stringResource(R.string.advanced)) { row { Line("mpv", stringResource(R.string.mpv_more), R.drawable.sym_code, onClick = { nav.go(Screens.Mpv) }) } }
        val version = remember { context.packageManager.getPackageInfo(context.packageName, 0).versionName }
        Text("Video $version", Modifier.padding(24.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (forgetting) Confirm(stringResource(R.string.forget_all), stringResource(R.string.forget_all_sure), stringResource(R.string.delete), { forgetting = false }, Store::forgetAll)
}

@Composable
fun <T> PickText(title: String, @DrawableRes icon: Int, value: T, choices: List<T>, name: @Composable (T) -> String, onPick: (T) -> Unit) = Box {
    var open by remember { mutableStateOf(false) }
    Line(title, name(value), icon, onClick = { open = true })
    DropdownMenu(open, { open = false }, shape = MaterialTheme.shapes.medium) {
        for (choice in choices) DropdownMenuItem({ Text(name(choice)) }, { open = false; onPick(choice) }, leadingIcon = { if (choice == value) Sym(R.drawable.sym_check) })
    }
}

@Composable
private fun <T> Pick(title: String, @DrawableRes icon: Int, value: T, choices: List<Pair<T, Int>>, onPick: (T) -> Unit) =
    PickText(title, icon, value, choices.map { it.first }, { choice -> stringResource(choices.first { it.first == choice }.second) }, onPick)

@Composable
private fun Languages(title: String, none: String, value: String, onChange: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val reader = androidx.compose.ui.platform.LocalConfiguration.current.locales[0]
    val names = value.split(',').filter { it.isNotEmpty() }.joinToString(", ") { local.video.core.Tracks.languageName(it, reader) }
    Line(title, names.ifEmpty { none }, R.drawable.sym_language, onClick = { open = true })
    if (open) {
        var text by remember { mutableStateOf(value.replace(",", ", ")) }
        fun done() {
            open = false
            onChange(languages(text))
        }
        AlertDialog(
            { open = false }, title = { Text(title) }, text = { Entry(text, { text = it }, stringResource(R.string.languages), support = stringResource(R.string.languages_example), action = ImeAction.Done, onDone = ::done) },
            confirmButton = { TextButton(::done) { Text(stringResource(R.string.save)) } }, dismissButton = { TextButton({ open = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

/** The fonts that were added, by the names inside them. */
private fun ownFonts(folder: File): List<String> = folder.listFiles().orEmpty().mapNotNull { file -> runCatching { Fonts.family(file.readBytes()) }.getOrNull() }.distinct().sorted()

/** How subtitles look, with a line to try it on. */
@Composable
fun LetteringRows(lettering: Lettering, onChange: (Lettering) -> Unit) {
    val context = LocalContext.current
    val fonts = remember { ownFonts(File(context.filesDir, "fonts")) }
    Section(stringResource(R.string.look)) {
        row {
            Box(Modifier.fillMaxWidth().height(96.dp).background(Color(0xFF30343A)), Alignment.Center) {
                val color = Color(lettering.color.toInt())
                Text(
                    stringResource(R.string.sample), Modifier.padding(8.dp).background(if (lettering.box) Color.Black.copy(alpha = 0.7f) else Color.Transparent).padding(horizontal = 8.dp), color = color, fontSize = (lettering.size * 0.36f).sp,
                    fontWeight = if (lettering.bold) FontWeight.Bold else FontWeight.Normal, textAlign = TextAlign.Center, maxLines = 2,
                    fontFamily = when (lettering.font) {
                        "serif" -> FontFamily.Serif
                        "monospace" -> FontFamily.Monospace
                        else -> FontFamily.SansSerif
                    },
                    style = MaterialTheme.typography.bodyLarge.copy(shadow = if (lettering.outline > 0 && !lettering.box) Shadow(Color(lettering.outlineColor.toInt()), blurRadius = lettering.outline * 2f) else null, lineHeight = (lettering.size * 0.45f).sp),
                )
            }
        }
        row {
            PickText(stringResource(R.string.font), R.drawable.sym_text_fields, lettering.font, listOf("", "serif", "monospace") + fonts, {
                when (it) {
                    "" -> stringResource(R.string.font_plain)
                    "serif" -> stringResource(R.string.font_serif)
                    "monospace" -> stringResource(R.string.font_mono)
                    else -> it
                }
            }) { onChange(lettering.copy(font = it)) }
        }
        row { Number(stringResource(R.string.size), R.drawable.sym_format_size, lettering.size, 5, 20..120) { onChange(lettering.copy(size = it)) } }
        row { Number(stringResource(R.string.outline), R.drawable.sym_ink_highlighter, lettering.outline, 1, 0..10) { onChange(lettering.copy(outline = it)) } }
        row { Number(stringResource(R.string.height), R.drawable.sym_vertical_align_center, lettering.height, 5, 0..150) { onChange(lettering.copy(height = it)) } }
        row {
            Line(stringResource(R.string.color), null, R.drawable.sym_palette) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for ((color, name) in listOf(0xFFFFFFFF to R.string.white, 0xFFFFE45C to R.string.yellow, 0xFF7FE7F2 to R.string.cyan, 0xFFB8B8B8 to R.string.gray)) {
                        val text = stringResource(name)
                        Box(
                            Modifier.size(32.dp).clip(MaterialTheme.shapes.small).background(Color(color.toInt())).border(if (lettering.color == color) 3.dp else 1.dp, if (lettering.color == color) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline, MaterialTheme.shapes.small)
                                .clickable { onChange(lettering.copy(color = color)) }.semantics { contentDescription = text; selected = lettering.color == color },
                        )
                    }
                }
            }
        }
        row { SwitchLine(stringResource(R.string.bold), null, lettering.bold, R.drawable.sym_format_bold) { onChange(lettering.copy(bold = it)) } }
        row { SwitchLine(stringResource(R.string.box), null, lettering.box, R.drawable.sym_subtitles) { onChange(lettering.copy(box = it)) } }
        row { SwitchLine(stringResource(R.string.always_look), stringResource(R.string.always_look_more), lettering.always, R.drawable.sym_edit) { onChange(lettering.copy(always = it)) } }
        if (lettering != Lettering()) row { Line(stringResource(R.string.reset), null, R.drawable.sym_restart_alt, onClick = { onChange(Lettering()) }) }
    }
}

@Composable
private fun Number(title: String, @DrawableRes icon: Int, value: Int, step: Int, range: IntRange, onChange: (Int) -> Unit) = Line(title, null, icon) {
    SymButton(R.drawable.sym_remove, stringResource(R.string.less), value > range.first) { onChange((value - step).coerceIn(range)) }
    Text("$value", Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.titleMedium)
    SymButton(R.drawable.sym_add, stringResource(R.string.more_of_it), value < range.last) { onChange((value + step).coerceIn(range)) }
}

@Composable
fun HiddenScreen(state: State) = Page(stringResource(R.string.hidden_folders)) {
    if (state.settings.hidden.isEmpty()) Empty(R.drawable.sym_visibility, stringResource(R.string.no_hidden))
    else Section {
        for (folder in state.settings.hidden.sorted()) row {
            Line(folder.substringAfterLast('/'), folder, R.drawable.sym_folder) { SmallAct(stringResource(R.string.show)) { Store.change { it.copy(hidden = it.hidden - folder) } } }
        }
    }
}

/** mpv's own files: its settings, its keys, scripts and fonts. */
@Composable
fun MpvScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var changes by remember { mutableIntStateOf(0) }
    var editing by remember { mutableStateOf<String?>(null) }
    val scripts = remember(changes) { File(context.filesDir, "scripts").listFiles().orEmpty().sortedBy { it.name } }
    val fonts = remember(changes) { File(context.filesDir, "fonts").listFiles().orEmpty().sortedBy { it.name } }
    var wanted by remember { mutableStateOf("scripts") }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val name = (Phone.name(context, uri) ?: "").replace('/', '-').trimStart('.')
            val fine = if (wanted == "scripts") name.endsWith(".lua", true) else name.substringAfterLast('.').lowercase() in setOf("ttf", "otf", "ttc")
            val done = fine && withContext(Dispatchers.IO) {
                try {
                    val to = File(context.filesDir, "$wanted/$name").apply { parentFile?.mkdirs() }
                    context.contentResolver.openInputStream(uri)?.use { from -> to.outputStream().use(from::copyTo) } != null
                } catch (_: IOException) {
                    false
                }
            }
            if (done) changes++ else Store.say(if (wanted == "scripts") R.string.no_script else R.string.no_font)
        }
    }
    Page("mpv") {
        Banner(stringResource(R.string.mpv_note), R.drawable.sym_info, Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
        Section(stringResource(R.string.settings)) {
            row { Line("mpv.conf", lines(File(context.filesDir, "mpv.conf"), changes), R.drawable.sym_tune, onClick = { editing = "mpv.conf" }) }
            row { Line("input.conf", lines(File(context.filesDir, "input.conf"), changes), R.drawable.sym_key, onClick = { editing = "input.conf" }) }
        }
        Section(stringResource(R.string.scripts)) {
            for (file in scripts) row { Line(file.name, null, R.drawable.sym_code) { SymButton(R.drawable.sym_delete, stringResource(R.string.delete)) { file.deleteRecursively(); changes++ } } }
            row { Line(stringResource(R.string.add_script), stringResource(R.string.add_script_more), R.drawable.sym_add, onClick = { wanted = "scripts"; pick.launch(arrayOf("*/*")) }) }
        }
        Section(stringResource(R.string.fonts)) {
            for (file in fonts) row { Line(file.name, null, R.drawable.sym_text_fields) { SymButton(R.drawable.sym_delete, stringResource(R.string.delete)) { file.delete(); changes++ } } }
            row { Line(stringResource(R.string.add_font), stringResource(R.string.add_font_more), R.drawable.sym_add, onClick = { wanted = "fonts"; pick.launch(arrayOf("*/*")) }) }
        }
    }
    editing?.let { name -> EditDialog(File(context.filesDir, name)) { editing = null; changes++ } }
}

@Composable
private fun lines(file: File, changes: Int): String {
    val count = remember(changes) { runCatching { file.readLines().count { it.isNotBlank() && !it.trim().startsWith("#") } }.getOrDefault(0) }
    return if (count == 0) stringResource(R.string.empty) else pluralStringResource(R.plurals.lines, count, count)
}

@Composable
private fun EditDialog(file: File, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf(runCatching { file.readText() }.getOrDefault("")) }
    AlertDialog(
        onDismiss, title = { Text(file.name) },
        text = { OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth().heightIn(min = 200.dp, max = 400.dp), textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace)) },
        confirmButton = {
            TextButton({
                val kept = runCatching { if (text.isBlank()) file.delete() else file.writeText(text.trimEnd() + "\n") }
                if (kept.isFailure) Store.say(R.string.not_kept)
                onDismiss()
            }) { Text(stringResource(R.string.save)) }
        },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
