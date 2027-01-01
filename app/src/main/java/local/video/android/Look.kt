package local.video.android

import android.text.format.DateUtils
import android.text.format.Formatter
import androidx.annotation.DrawableRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.ToggleButtonShapes
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@Composable
fun Sym(@DrawableRes id: Int, description: String? = null, modifier: Modifier = Modifier, tint: Color = LocalContentColor.current) =
    Icon(painterResource(id), description, modifier.size(24.dp), tint)

@Composable
fun SymButton(@DrawableRes id: Int, description: String, enabled: Boolean = true, onClick: () -> Unit) = IconButton(onClick, enabled = enabled) { Sym(id, description) }

/** Escale's screens: surfaceContainer, with a top bar of the same colour that darkens when scrolled. */
val ScreenColor: Color @Composable get() = MaterialTheme.colorScheme.surfaceContainer

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun barColors() = TopAppBarDefaults.topAppBarColors(containerColor = ScreenColor, scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Page(title: String, actions: @Composable () -> Unit = {}, onBack: (() -> Unit)? = LocalNav.current::back, content: @Composable ColumnScope.() -> Unit) {
    val nav = LocalNav.current
    Scaffold(
        containerColor = ScreenColor,
        topBar = { TopAppBar({ Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) }, colors = barColors(), navigationIcon = { if (onBack != null) SymButton(R.drawable.sym_arrow_back, stringResource(R.string.back), onClick = onBack) }, actions = { actions() }) },
        snackbarHost = { SnackbarHost(nav.snack) },
    ) { padding -> Column(Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 16.dp), content = content) }
}

/** The shape of row [index] of [count] in a list drawn as one Escale group. */
@Composable
fun groupShape(index: Int, count: Int): Shape {
    val outer = MaterialTheme.shapes.medium
    val inner = MaterialTheme.shapes.extraSmall
    return RoundedCornerShape(
        topStart = if (index == 0) outer.topStart else inner.topStart, topEnd = if (index == 0) outer.topEnd else inner.topEnd,
        bottomStart = if (index == count - 1) outer.bottomStart else inner.bottomStart, bottomEnd = if (index == count - 1) outer.bottomEnd else inner.bottomEnd,
    )
}

/** Collects the rows of a [Section], so that each knows its corners. */
class Rows {
    internal val all = mutableListOf<@Composable () -> Unit>()
    fun row(content: @Composable () -> Unit) {
        all += content
    }
}

/** Escale's preference group: a secondary title, and rows on surfaceBright, 2 dp apart. */
@Composable
fun Section(title: String? = null, rows: Rows.() -> Unit) = Column(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
    val all = Rows().apply(rows).all
    if (all.isEmpty()) return@Column
    if (title != null) Text(title, Modifier.padding(start = 16.dp, top = 8.dp, bottom = 6.dp), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.secondary)
    all.forEachIndexed { i, row -> Surface(Modifier.fillMaxWidth(), shape = groupShape(i, all.size), color = MaterialTheme.colorScheme.surfaceBright) { row() } }
}

/** A row: an icon, a title with a detail under it, and controls at the end. */
@Composable
fun Line(
    title: String, detail: String? = null, @DrawableRes icon: Int? = null, enabled: Boolean = true, wrong: Boolean = false, start: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null, end: @Composable RowScope.() -> Unit = {},
) = Row(
    // Without an action it must not take touches either, or a row around it never gets them
    Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(enabled) { onClick() } else Modifier).heightIn(min = 56.dp).padding(start = 16.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    if (icon == NO_ICON) Spacer(Modifier.size(24.dp)) else if (icon != null) Sym(icon, tint = MaterialTheme.colorScheme.primary)
    start?.invoke()
    Column(Modifier.weight(1f).padding(start = if (icon != null || start != null) 16.dp else 4.dp, end = 8.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        if (!detail.isNullOrEmpty()) Text(detail, style = MaterialTheme.typography.bodyMedium, color = if (wrong) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
    }
    end()
}

/** Keeps the place of an icon, in lists where only the chosen row has one. */
const val NO_ICON = 0

@Composable
fun SwitchLine(title: String, detail: String?, on: Boolean, @DrawableRes icon: Int? = null, enabled: Boolean = true, onChange: (Boolean) -> Unit) =
    Line(title, detail, icon, enabled, onClick = { onChange(!on) }) { Switch(on, onChange, enabled = enabled) }

/** Escale's connected button group: `large` outer corners and `small` inner ones, so it follows the roundness. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun Choices(labels: List<String>, selected: Int, modifier: Modifier = Modifier, onSelect: (Int) -> Unit) {
    val outer: CornerBasedShape = MaterialTheme.shapes.large
    val inner: CornerBasedShape = MaterialTheme.shapes.small
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) {
        labels.forEachIndexed { i, label ->
            val start = if (i == 0) outer else inner
            val end = if (i == labels.lastIndex) outer else inner
            val shape = RoundedCornerShape(start.topStart, end.topEnd, end.bottomEnd, start.bottomStart)
            ToggleButton(
                i == selected, { onSelect(i) }, Modifier.weight(1f).height(40.dp), shapes = ToggleButtonShapes(shape, shape, shape), contentPadding = PaddingValues(horizontal = 8.dp),
                colors = ToggleButtonDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceBright),
            ) { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
    }
}

/** A button of a screen, with Escale's corners. */
@Composable
fun Act(text: String, @DrawableRes icon: Int?, modifier: Modifier = Modifier, main: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    val size = modifier.defaultMinSize(minHeight = 48.dp)
    val shape = MaterialTheme.shapes.medium
    val content: @Composable RowScope.() -> Unit = {
        if (icon != null) {
            Sym(icon, null, Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(text, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    if (main) Button(onClick, size, enabled, shape, content = content) else FilledTonalButton(onClick, size, enabled, shape, content = content)
}

/** The button at the end of a row. */
@Composable
fun SmallAct(text: String, enabled: Boolean = true, onClick: () -> Unit) =
    FilledTonalButton(onClick, Modifier.height(36.dp), enabled, MaterialTheme.shapes.small, contentPadding = PaddingValues(horizontal = 14.dp)) { Text(text, maxLines = 1) }

/** An empty screen, as Escale's: an icon, a line, and a button for the next step. */
@Composable
fun Empty(@DrawableRes icon: Int, text: String, modifier: Modifier = Modifier, action: @Composable () -> Unit = {}) =
    Column(modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 48.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        val color = MaterialTheme.colorScheme.onSurfaceVariant
        Sym(icon, null, Modifier.padding(bottom = 24.dp).size(64.dp), color)
        Text(text, Modifier.padding(bottom = 24.dp), style = MaterialTheme.typography.bodyMedium, color = color, textAlign = TextAlign.Center)
        action()
    }

/** Something the user should know, in one line, with what to do about it behind a tap. */
@Composable
fun Banner(text: String, @DrawableRes icon: Int, modifier: Modifier = Modifier, bad: Boolean = false, onClick: (() -> Unit)? = null) {
    val colors = MaterialTheme.colorScheme
    Surface(modifier.fillMaxWidth(), MaterialTheme.shapes.medium, if (bad) colors.errorContainer else colors.secondaryContainer) {
        Row(Modifier.then(if (onClick != null) Modifier.clickable { onClick() } else Modifier).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Sym(icon)
            Text(text, Modifier.padding(start = 12.dp), style = MaterialTheme.typography.bodyMedium)
        }
    }
}

/** A text field; a [secret] one can be shown and never teaches the keyboard its words. */
@Composable
fun Entry(
    value: String, onChange: (String) -> Unit, label: String, modifier: Modifier = Modifier, secret: Boolean = false, mono: Boolean = false, action: ImeAction = ImeAction.Next,
    enabled: Boolean = true, error: String? = null, support: String? = null, onDone: () -> Unit = {},
) {
    var shown by remember { mutableStateOf(false) }
    OutlinedTextField(
        value, onChange, modifier.fillMaxWidth(), enabled = enabled, label = { Text(label) }, isError = error != null, supportingText = (error ?: support)?.let { { Text(it) } }, singleLine = true,
        textStyle = if (mono || secret) MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace) else MaterialTheme.typography.bodyLarge,
        visualTransformation = if (secret && !shown) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(keyboardType = if (secret) KeyboardType.Password else KeyboardType.Uri, imeAction = action, autoCorrectEnabled = false),
        keyboardActions = KeyboardActions(onDone = { onDone() }),
        trailingIcon = if (!secret) null else ({ SymButton(if (shown) R.drawable.sym_visibility_off else R.drawable.sym_visibility, stringResource(if (shown) R.string.hide else R.string.show)) { shown = !shown } }),
    )
}

@Composable
fun Confirm(title: String, text: String, action: String, onDismiss: () -> Unit, onConfirm: () -> Unit) = AlertDialog(
    onDismiss,
    confirmButton = { TextButton({ onDismiss(); onConfirm() }) { Text(action) } },
    dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } },
    title = { Text(title) }, text = { Text(text) },
)

@Composable
fun size(bytes: Long): String = Formatter.formatShortFileSize(LocalContext.current, bytes)

@Composable
fun day(at: Long): String = DateUtils.formatDateTime(LocalContext.current, at, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH)

fun ago(at: Long): String = DateUtils.getRelativeTimeSpanString(at, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString()

/** What there is of [parts], in one line. */
fun joined(vararg parts: String?): String = parts.filterNot { it.isNullOrEmpty() }.joinToString(" · ")
