package pl.karteczki

import android.Manifest
import android.app.DatePickerDialog
import android.app.NotificationManager
import android.app.TimePickerDialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.text.format.DateFormat
import android.text.format.DateUtils
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.selection.triStateToggleable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.coerceIn
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.zIndex
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleStartEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

fun toLines(content: String) = content.split("\n").map(Line::parse)
fun List<Line>.toContent() = joinToString("\n") { it.raw }

/** Zwykły tekst na listę zadań i z powrotem; nagłówki i puste linie zostają. */
fun toggleChecklist(content: String): String {
    val lines = toLines(content)
    if (lines.any { it.checked != null }) return lines.joinToString("\n") { it.text }
    if (content.isBlank()) return "- [ ] "
    return lines.joinToString("\n") {
        if (it.text.isBlank() || it.text.startsWith("#")) it.text
        else it.copy(text = it.text.replace(Regex("""^\s*[-*+]\s+"""), ""), checked = false).raw
    }
}

/** [close] dostaje komunikat i stan notatki do przywrócenia przez "Cofnij". */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Editor(repo: Repo, id: String, newLabel: String, newList: Boolean, close: (Int?, Note?) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf<Note?>(null) }
    var saved by remember { mutableStateOf<Note?>(null) }
    var tail by remember { mutableStateOf("") } // końcowy blok zdjęć, pokazywany jako pasek zamiast tekstu
    var loaded by remember { mutableStateOf(false) }
    var lines by remember { mutableStateOf<List<Line>?>(null) } // != null: notatka z listą zadań
    var focusKey by remember { mutableStateOf<Long?>(null) }
    var active by remember { mutableStateOf<FieldState?>(null) } // pole z kursorem; na nim działa pasek formatowania
    val undo = remember { mutableStateListOf<Note>() }
    val redo = remember { mutableStateListOf<Note>() }
    var lastEdit by remember { mutableLongStateOf(0L) }
    var focusAtEnd by remember { mutableStateOf(false) } // kursor na końcu nowej linii zamiast na początku
    var menu by remember { mutableStateOf(false) }
    var colorSheet by remember { mutableStateOf(false) }
    var reminderSheet by remember { mutableStateOf(false) }
    var viewed by remember { mutableStateOf<String?>(null) }
    var labelDialog by remember { mutableStateOf(false) }
    val list = rememberLazyListState()
    var dragged by remember { mutableStateOf<Long?>(null) }
    var dragTop by remember { mutableFloatStateOf(0f) } // gdzie na liście ma być przeciągana pozycja
    val snackbar = remember { SnackbarHostState() }

    fun flush() {
        val n = state?.let { it.copy(content = it.content + tail) } ?: return
        if (n != saved) repo.save(n)
        saved = n
    }

    // Edytor trzyma notatkę tylko, gdy jest widoczny; po powrocie do aplikacji wczytuje świeżą wersję.
    LifecycleStartEffect(id) {
        val job = scope.launch {
            val n = repo.open(id) ?: Note(id = id, label = newLabel, content = if (newList) "- [ ] " else "")
            val (body, images) = splitImages(n.content)
            if (state?.content != body) {
                lines = toLines(body).takeIf { l -> l.any { it.checked != null } }
                if (body == "- [ ] ") focusKey = lines?.first()?.key
            }
            state = n.copy(content = body)
            tail = images
            saved = n
            loaded = true
        }
        onStopOrDispose {
            job.cancel()
            loaded = false
            flush()
            repo.close(id)
        }
    }
    LaunchedEffect(state, tail) {
        delay(500)
        flush()
    }

    fun attach(uris: List<Uri>) {
        if (uris.isNotEmpty()) scope.launch {
            val paths = withContext(Dispatchers.IO) { importAll(repo, uris) }
            snapshotFlow { loaded }.first { it } // po powrocie z aparatu notatka dopiero się wczytuje
            tail = paths.fold(tail, ::addImage)
            state = state?.copy(modified = now())
            if (paths.size < uris.size) Toast.makeText(context, R.string.photo_unreadable, Toast.LENGTH_LONG).show()
        }
    }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(20), ::attach)
    var photo by rememberSaveable { mutableStateOf<Uri?>(null) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok -> if (ok) attach(listOfNotNull(photo)) }

    var voice by rememberSaveable { mutableStateOf(false) }
    val microphone = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) voice = true else Toast.makeText(context, R.string.voice_no_permission, Toast.LENGTH_LONG).show()
    }

    val density = LocalDensity.current
    val note = state ?: return
    fun takePhoto() {
        val file = File(context.cacheDir, "camera").apply { mkdirs() }.resolve("photo.jpg")
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        photo = uri
        try {
            camera.launch(uri)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(context, R.string.no_camera, Toast.LENGTH_LONG).show()
        }
    }
    /** Szybkie pisanie to jeden krok cofania. */
    fun checkpoint(force: Boolean = false) {
        val time = SystemClock.uptimeMillis()
        if (force || undo.isEmpty() || time - lastEdit > 1000) {
            undo += note
            if (undo.size > 100) undo.removeAt(0)
        }
        lastEdit = time
        redo.clear()
    }
    fun setContent(content: String, force: Boolean = false) {
        if (content != note.content) checkpoint(force)
        state = note.copy(content = content.take(MAX_CONTENT), modified = now())
    }
    fun setLines(new: List<Line>) {
        lines = new
        setContent(new.toContent())
    }
    /** Przestawianie na ekranie: bez tego lista przewinęłaby się za pierwszą widoczną pozycją. */
    fun rearrange(new: List<Line>) {
        list.requestScrollToItem(list.firstVisibleItemIndex, list.firstVisibleItemScrollOffset)
        lines = new
    }
    /** Przestawia pozycję, gdy minie połowę sąsiada. Treść notatki zmienia się dopiero po puszczeniu. */
    fun drag() {
        val key = dragged ?: return
        val all = lines ?: return
        val shown = list.layoutInfo.visibleItemsInfo
        val top = shown.find { it.key == key }?.offset ?: return
        val tree = all.tree(key).mapTo(HashSet<Any>()) { it.key }
        val bottom = dragTop + shown.filter { it.key in tree }.sumOf { it.size }
        val others = shown.filter { it.key is Long && it.key !in tree }
        val passed = if (dragTop > top) others.filter { it.offset > top && it.offset + it.size / 2 < bottom }.asReversed()
        else others.filter { it.offset < top && it.offset + it.size / 2 > dragTop }
        passed.firstNotNullOfOrNull { move(all, key, it.key as Long, dragTop > top) }?.let(::rearrange)
    }
    LaunchedEffect(dragged) {
        val edge = with(density) { 56.dp.toPx() }
        while (dragged != null) {
            withFrameNanos {}
            val info = list.layoutInfo
            val size = info.visibleItemsInfo.find { it.key == dragged }?.size ?: 0
            val over = when {
                dragTop < info.viewportStartOffset + edge -> dragTop - info.viewportStartOffset - edge
                dragTop + size > info.viewportEndOffset - edge -> dragTop + size - info.viewportEndOffset + edge
                else -> 0f
            }
            if (over != 0f) list.scrollBy(over.coerceIn(-edge, edge) / 5)
            drag()
        }
    }
    fun removeChecked(old: List<Line>) {
        val before = note
        val left = removeDone(old)
        setContent(left.toContent(), true)
        lines = left.takeIf { l -> l.any { it.checked != null } }
        scope.launch {
            if (snackbar.showSnackbar(context.getString(R.string.deleted_count, old.size - left.size), context.getString(R.string.undo), duration = SnackbarDuration.Short) == SnackbarResult.ActionPerformed) {
                undo += state!!
                redo.clear()
                lines = old
                state = state!!.copy(content = before.content, modified = now())
            }
        }
    }
    /** Linie zachowują klucze według pozycji, żeby kursor nie uciekał z listy. */
    fun relines(content: String) = toLines(content).mapIndexed { i, l -> l.copy(key = lines?.getOrNull(i)?.key ?: l.key) }
        .takeIf { l -> l.any { it.checked != null } }
    fun travel(from: MutableList<Note>, to: MutableList<Note>) {
        val n = from.removeLastOrNull() ?: return
        to += note
        lines = relines(n.content)
        state = note.copy(title = n.title, content = n.content, modified = now())
        lastEdit = 0
    }
    fun toggleCheckbox(field: FieldState) {
        val row = lines?.find { it.key == field.key }
        if (row != null) {
            val new = lines!!.map { if (it.key == row.key) (if (it.checked == null) Line.parse(toCheckboxes(TextFieldValue(it.text)).text) else it.copy(checked = null)).copy(key = it.key) else it }
            setContent(new.toContent(), true)
            lines = new.takeIf { l -> l.any { it.checked != null } }
        } else {
            val v = toCheckboxes(field.value)
            setContent(v.text, true)
            lines = toLines(v.text)
            focusAtEnd = true
            focusKey = lines!!.getOrNull(v.text.take(v.selection.max).count { it == '\n' })?.key
        }
    }
    fun leave(@StringRes message: Int, action: (Note) -> Unit) {
        val before = note.copy(content = note.content + tail)
        action(before)
        saved = before // bez tego flush() przy zamykaniu cofnąłby akcję
        close(message, before)
    }

    val t = tones(note.color)
    Scaffold(
        Modifier.noteBackground(t),
        containerColor = Color.Transparent,
        topBar = {
            TopAppBar(
                title = {},
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent, scrolledContainerColor = Color.Transparent),
                navigationIcon = { IconButton({ close(null, null) }) { Glyph(R.drawable.ic_arrow_left, stringResource(R.string.back)) } },
                actions = {
                    if (!note.readonly) IconButton({ colorSheet = true }) { Glyph(R.drawable.ic_palette, stringResource(R.string.color_and_background)) }
                    if (!note.readonly) IconButton({ reminderSheet = true }) {
                        Glyph(R.drawable.ic_bell, stringResource(R.string.reminder), if (note.reminder.isEmpty()) t.text else MaterialTheme.colorScheme.primary)
                    }
                    if (!note.readonly) PictureMenu({ takePhoto() }, { gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) {
                        IconButton(it) { Glyph(R.drawable.ic_image, stringResource(R.string.add_photo)) }
                    }
                    if (!note.readonly) IconButton({
                        if (Build.VERSION.SDK_INT < 31) Toast.makeText(context, R.string.voice_old_android, Toast.LENGTH_LONG).show()
                        else microphone.launch(Manifest.permission.RECORD_AUDIO)
                    }) { Glyph(R.drawable.ic_mic, stringResource(R.string.voice_note)) }
                    if (!note.readonly) IconButton({
                        val content = toggleChecklist(note.content)
                        lines = toLines(content).takeIf { l -> l.any { it.checked != null } }
                        focusKey = lines?.firstOrNull { it.checked != null }?.key
                        setContent(content, true)
                    }) { Glyph(R.drawable.ic_list_checks, stringResource(R.string.checklist)) }
                    IconButton({ menu = true }) { Glyph(R.drawable.ic_ellipsis, stringResource(R.string.more)) }
                    DropdownMenu(menu, { menu = false }) {
                        DropdownMenuItem({ Text(stringResource(if (note.favorite) R.string.unpin else R.string.pin)) }, { menu = false; state = note.copy(favorite = !note.favorite) })
                        if (!note.readonly) {
                            DropdownMenuItem({ Text(stringResource(if (note.archived) R.string.restore else R.string.archive_action)) }, {
                                menu = false
                                leave(if (note.archived) R.string.restored_done else R.string.archived_done) { repo.save(it.copy(archived = !it.archived)) }
                            })
                            DropdownMenuItem({ Text(stringResource(R.string.delete)) }, {
                                menu = false
                                leave(R.string.deleted_done) { repo.delete(it.id) }
                            })
                        }
                        val all = lines
                        if (!note.readonly && all != null && removeDone(all).size < all.size) DropdownMenuItem({ Text(stringResource(R.string.delete_checked)) }, { menu = false; removeChecked(all) })
                        DropdownMenuItem({ Text(stringResource(R.string.share)) }, {
                            menu = false
                            val send = Intent(Intent.ACTION_SEND).setType("text/plain")
                                .putExtra(Intent.EXTRA_SUBJECT, note.title)
                                .putExtra(Intent.EXTRA_TEXT, note.content.take(100_000)) // limit Bindera
                            context.startActivity(Intent.createChooser(send, null))
                        })
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            val field = active
            if (field != null && !note.readonly) FormatBar(
                field, lines?.find { it.key == field.key }, t, undo.isNotEmpty(), redo.isNotEmpty(),
                format = { checkpoint(true); field.update(it(field.value)) },
                checkbox = { toggleCheckbox(field) },
                indentRow = { more -> setLines(lines!!.map { if (it.key == field.key) it.copy(prefix = indent(it.prefix, more)) else it }) },
                undo = { travel(undo, redo) }, redo = { travel(redo, undo) },
            )
        },
    ) { padding ->
        val style = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface)
        val title: @Composable () -> Unit = {
            Column(Modifier.padding(bottom = 16.dp), Arrangement.spacedBy(10.dp)) {
                Field(note.title, { checkpoint(); state = note.copy(title = it.replace("\n", " ").take(200), modified = now()) }, stringResource(R.string.title),
                    MaterialTheme.typography.headlineSmall.copy(color = t.text), Modifier.fillMaxWidth(), note.readonly)
                val words = remember(note.content) { WORD.findAll(note.content).count() }
                Text(stringResource(R.string.edited_words, day(note.modified), words), color = t.muted, style = MaterialTheme.typography.bodyMedium)
                if (note.reminder.isNotEmpty()) ReminderChip(note.reminder, t, Modifier.clip(CircleShape).clickable(!note.readonly) { reminderSheet = true }) {
                    if (!note.readonly) IconButton({ state = note.copy(reminder = "") }, Modifier.size(32.dp)) { Glyph(R.drawable.ic_x, stringResource(R.string.delete_reminder), t.muted, 14.dp) }
                }
                if (!note.readonly) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                        for (l in note.labels) LabelChip(l, t, Modifier.clip(CircleShape).clickable(onClickLabel = stringResource(R.string.change_labels)) { labelDialog = true }) {
                            IconButton({ state = note.withLabels(note.labels - l) }, Modifier.size(32.dp)) { Glyph(R.drawable.ic_x, stringResource(R.string.delete_label, l), t.muted, 14.dp) }
                        }
                        Row(
                            Modifier.clip(CircleShape).clickable { labelDialog = true }.padding(vertical = 10.dp).padding(end = 12.dp),
                            Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
                        ) {
                            Glyph(R.drawable.ic_plus, null, t.muted, 16.dp)
                            Text(stringResource(R.string.add_label), color = t.muted, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
                val pictures = remember(note.content, tail) { images(note.content + tail) }
                if (pictures.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                    for (path in pictures) key(path) {
                        Box(Modifier.size(104.dp).clip(RoundedCornerShape(14.dp)).clickable { viewed = path }) {
                            Picture(repo, note.remoteId, path, 400, Modifier.fillMaxSize(), t)
                            if (!note.readonly) IconButton({
                                val body = removeImage(note.content, path)
                                if (lines != null && body != note.content) lines = toLines(body)
                                tail = removeImage(tail, path).takeIf { IMAGE.containsMatchIn(it) }.orEmpty()
                                state = note.copy(content = body, modified = now())
                            }, Modifier.align(Alignment.TopEnd).size(40.dp)) {
                                Box(Modifier.size(24.dp).background(t.bg, CircleShape), Alignment.Center) { Glyph(R.drawable.ic_x, stringResource(R.string.delete_photo), t.text, 14.dp) }
                            }
                        }
                    }
                }
            }
        }
        val rows = lines
        if (rows == null) {
            Column(Modifier.padding(padding).consumeWindowInsets(padding).imePadding().fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp, 8.dp)) {
                title()
                Field(note.content, { setContent(it) }, stringResource(R.string.note), style, Modifier.fillMaxWidth(), note.readonly, { active = it(active) })
            }
        } else {
            val tree = remember(rows, dragged) { dragged?.let { k -> rows.tree(k).mapTo(HashSet()) { it.key } }.orEmpty() }
            val drop by rememberUpdatedState { if (dragged != null) { dragged = null; setContent(lines.orEmpty().toContent(), true) } }
            LazyColumn(Modifier.padding(padding).consumeWindowInsets(padding).imePadding().fillMaxSize().padding(horizontal = 8.dp), list) {
                item { Box(Modifier.padding(8.dp, 8.dp, 8.dp, 0.dp)) { title() } }
                items(arrange(rows), { it.key }) { line ->
                    val lifted = line.key in tree
                    val handle = if (note.readonly) null else Modifier.pointerInput(line.key) {
                        detectDragGestures(
                            onDragStart = {
                                dragTop = list.layoutInfo.visibleItemsInfo.find { it.key == line.key }?.offset?.toFloat() ?: 0f
                                dragged = line.key
                            },
                            onDragEnd = { drop() }, onDragCancel = { drop() },
                        ) { change, amount ->
                            change.consume()
                            dragTop += amount.y
                            drag()
                        }
                    }.semantics {
                        customActions = listOf(true, false).map { down ->
                            CustomAccessibilityAction(context.getString(if (down) R.string.move_down else R.string.move_up)) { step(rows, line.key, down)?.let { rearrange(it); setContent(it.toContent(), true) } != null }
                        }
                    }
                    val place = if (!lifted) Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null) else Modifier.zIndex(1f).graphicsLayer {
                        val top = list.layoutInfo.visibleItemsInfo.find { it.key == dragged }?.offset
                        translationY = if (top == null) 0f else dragTop - top
                    }.shadow(4.dp, RoundedCornerShape(10.dp)).background(t.chip)
                    LineRow(place, handle, line, style, t, note.readonly, line.key == focusKey, focusAtEnd, { focusKey = null; focusAtEnd = false }, { active = it(active) }, remove = {
                        val left = rows - line
                        if (left.none { it.checked != null }) lines = null
                        if (lines != null) setLines(left) else setContent(left.toContent())
                    }) { new ->
                        // Enter dzieli pozycję; nowe linie dziedziczą rodzaj i wcięcie.
                        val parts = new.text.split("\n")
                        val replacement = parts.mapIndexed { i, t ->
                            if (i == 0) new.copy(text = t)
                            else Line(t, new.checked?.let { false }, new.prefix).also {
                                focusKey = it.key
                                focusAtEnd = t.isNotBlank() && blockOf(t) == t.trim() // sam znacznik kolejnego punktu
                            }
                        }
                        val changed = rows.flatMap { if (it.key == line.key) replacement else listOf(it) }
                        if (new.checked != line.checked) rearrange(changed)
                        setLines(changed)
                    }
                }
                if (!note.readonly) item {
                    TextButton({
                        val new = Line("", false)
                        focusKey = new.key
                        setLines(addItem(rows, new))
                    }) {
                        Glyph(R.drawable.ic_plus, null, t.muted, 18.dp)
                        Text(stringResource(R.string.list_item), Modifier.padding(start = 12.dp), t.muted, style = style)
                    }
                }
            }
        }
    }
    if (colorSheet) ColorSheet(note.color, { colorSheet = false }) { state = note.copy(color = it) }
    if (reminderSheet) ReminderSheet(note.reminder, { reminderSheet = false }) { state = note.copy(reminder = it) }
    viewed?.let { Viewer(repo, note.remoteId, it, t) { viewed = null } }
    if (voice && Build.VERSION.SDK_INT >= 31) VoiceDialog({ voice = false }) { text ->
        snapshotFlow { loaded }.first { it } // po powrocie do aplikacji notatka dopiero się wczytuje
        val before = state!!
        undo += before
        redo.clear()
        lastEdit = 0
        val spoken = spokenList(text)
        val content = appendText(before.content, spoken?.content ?: text.replace("\n", " ")).take(MAX_CONTENT)
        lines = relines(content)
        state = before.copy(title = before.title.ifBlank { spoken?.title.orEmpty() }, content = content, modified = now())
    }
    if (labelDialog) LabelDialog(repo, listOf(note), { labelDialog = false }) { change -> state = change(note) }
}

@Composable
private fun LineRow(
    modifier: Modifier, handle: Modifier?, line: Line, style: TextStyle, t: Tones, readonly: Boolean, focus: Boolean, atEnd: Boolean, focused: () -> Unit,
    onActive: ((FieldState?) -> FieldState?) -> Unit, remove: () -> Unit, change: (Line) -> Unit,
) {
    val requester = remember { FocusRequester() }
    val onFocused by rememberUpdatedState(focused)
    LaunchedEffect(focus) {
        if (focus) {
            requester.requestFocus()
            onFocused()
        }
    }
    val drag = stringResource(R.string.drag_item, line.text)
    val indent = line.prefix.takeWhile { it == ' ' || it == '\t' }.length.coerceAtMost(12)
    Row(modifier.fillMaxWidth().padding(start = if (line.checked == null) 8.dp else (indent * 8).dp)) {
        if (line.checked != null) {
            if (handle != null) Box(Modifier.size(28.dp, 44.dp).then(handle).semantics { contentDescription = drag }, Alignment.Center) {
                Glyph(R.drawable.ic_grip_vertical, null, t.muted, 16.dp)
            }
            Box(
                Modifier.size(44.dp).toggleable(line.checked, !readonly, Role.Checkbox) { change(line.copy(checked = it)) }
                    .semantics { contentDescription = line.text },
                Alignment.Center,
            ) { CheckMark(line.checked, t.muted, 22.dp) }
        }
        val done = line.checked == true
        Field(line.text, { change(line.copy(text = it)) }, "",
            if (done) style.copy(t.muted, textDecoration = TextDecoration.LineThrough) else style,
            Modifier.weight(1f).then(if (line.checked == null) Modifier.padding(vertical = 4.dp) else Modifier.padding(top = 10.dp, bottom = 6.dp)).focusRequester(requester), readonly, onActive, line.key, focus && atEnd)
        if (line.checked != null && !readonly) IconButton(remove) { Glyph(R.drawable.ic_x, stringResource(R.string.delete_item), t.muted, 16.dp) }
    }
}

/** Tekst z zaznaczeniem, dostępny dla paska formatowania; [key] to linia listy albo null. */
class FieldState(val key: Long?, text: String, atEnd: Boolean) {
    var value by mutableStateOf(TextFieldValue(text, TextRange(if (atEnd) text.length else 0)))
    var change: (String) -> Unit = {}
    fun update(v: TextFieldValue) {
        val old = value.text
        value = v
        if (v.text != old) change(v.text)
    }
}

/**
 * Pole bez ramki; Markdown jest sformatowany na żywo, znaczniki widać tylko w linii z kursorem.
 * [onActive] zgłasza zdobycie i utratę kursora jako zmianę aktywnego pola.
 */
@Composable
private fun Field(
    value: String, change: (String) -> Unit, hint: String, style: TextStyle, modifier: Modifier = Modifier, readonly: Boolean = false,
    onActive: ((FieldState?) -> FieldState?) -> Unit = {}, key: Long? = null, atEnd: Boolean = false,
) {
    val field = remember { FieldState(key, value, atEnd) }
    field.change = change
    // Tekst zmieniony z zewnątrz (cofnięcie, podział linii): zachowaj kursor, o ile się mieści.
    if (field.value.text != value) field.value = TextFieldValue(value, field.value.selection.coerceIn(0, value.length))
    DisposableEffect(field) { onDispose { onActive { if (it === field) null else it } } }
    val accent = MaterialTheme.colorScheme.primary
    val dim = MaterialTheme.colorScheme.outline
    var focused by remember { mutableStateOf(false) }
    val active = field.value.selection.takeIf { focused && !readonly }
    val highlight = remember(accent, dim, active) {
        VisualTransformation {
            // ponytail: regexy na całym tekście przy każdym znaku, więc długie notatki bez formatowania
            if (it.length > 20_000) TransformedText(it, OffsetMapping.Identity) else preview(it.text, active, accent, dim)
        }
    }
    BasicTextField(
        field.value, { field.update(continueList(field.value, it)) },
        modifier.onFocusChanged { f -> focused = f.isFocused; onActive { if (f.isFocused) field else if (it === field) null else it } }
            .semantics { if (hint.isNotEmpty()) contentDescription = hint }, readOnly = readonly, textStyle = style,
        cursorBrush = SolidColor(accent), visualTransformation = highlight,
        keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences),
        decorationBox = { inner ->
            Box {
                if (value.isEmpty()) Text(hint, style = style, color = dim)
                inner()
            }
        },
    )
}

@Composable
private fun FormatBar(
    field: FieldState, row: Line?, t: Tones, canUndo: Boolean, canRedo: Boolean, format: ((TextFieldValue) -> TextFieldValue) -> Unit,
    checkbox: () -> Unit, indentRow: (Boolean) -> Unit, undo: () -> Unit, redo: () -> Unit,
) {
    val context = LocalContext.current
    val isTask = row?.checked != null
    val block = if (isTask) "" else blockOf(currentLine(field.value))

    @Composable
    fun tool(icon: Int, name: String, on: Boolean = false, enabled: Boolean = true, click: () -> Unit) {
        val tint = if (on) MaterialTheme.colorScheme.primary else t.text
        Box(
            Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).background(if (on) t.border else Color.Transparent)
                .clickable(enabled, onClickLabel = name, role = Role.Button, onClick = click),
            Alignment.Center,
        ) { Glyph(icon, name, if (enabled) tint else tint.copy(alpha = 0.35f), 20.dp) }
    }

    Column(Modifier.background(t.chip).windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars))) {
        HorizontalDivider(color = t.border)
        Row(Modifier.padding(horizontal = 6.dp, vertical = 4.dp)) {
            Row(Modifier.weight(1f).horizontalScroll(rememberScrollState())) {
                val link = linkIn(currentLine(field.value))
                if (link != null) tool(R.drawable.ic_external_link, stringResource(R.string.open_link)) {
                    try {
                        context.startActivity(Intent(Intent.ACTION_VIEW, link.toUri()))
                    } catch (_: ActivityNotFoundException) {
                        Toast.makeText(context, R.string.no_browser, Toast.LENGTH_LONG).show()
                    }
                }
                tool(R.drawable.ic_square_check, stringResource(R.string.checkbox), isTask, click = checkbox)
                tool(R.drawable.ic_list, stringResource(R.string.bullet), block == "-", !isTask) { format { toggleBlock(it, "-") } }
                tool(R.drawable.ic_bold, stringResource(R.string.bold)) { format { toggleInline(it, "**") } }
                tool(R.drawable.ic_italic, stringResource(R.string.italic)) { format { toggleInline(it, "*") } }
                tool(R.drawable.ic_heading, stringResource(R.string.heading), block.startsWith("#"), !isTask) { format { toggleBlock(it, "#") } }
                tool(R.drawable.ic_strikethrough, stringResource(R.string.strikethrough)) { format { toggleInline(it, "~~") } }
                tool(R.drawable.ic_link, stringResource(R.string.link)) { format(::insertLink) }
                tool(R.drawable.ic_text_quote, stringResource(R.string.quote), block == ">", !isTask) { format { toggleBlock(it, ">") } }
                tool(R.drawable.ic_code, stringResource(R.string.code)) { format { toggleInline(it, "`") } }
                tool(R.drawable.ic_indent_decrease, stringResource(R.string.indent_less)) { if (isTask) indentRow(false) else format { indent(it, false) } }
                tool(R.drawable.ic_indent_increase, stringResource(R.string.indent_more)) { if (isTask) indentRow(true) else format { indent(it, true) } }
            }
            tool(R.drawable.ic_undo_2, stringResource(R.string.undo_change), enabled = canUndo, click = undo)
            tool(R.drawable.ic_redo_2, stringResource(R.string.redo_change), enabled = canRedo, click = redo)
        }
    }
}

@Composable
private fun PictureMenu(camera: () -> Unit, gallery: () -> Unit, button: @Composable (() -> Unit) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        button { open = true }
        DropdownMenu(open, { open = false }) {
            DropdownMenuItem({ Text(stringResource(R.string.take_photo)) }, { open = false; camera() }, leadingIcon = { Glyph(R.drawable.ic_camera, null, size = 20.dp) })
            DropdownMenuItem({ Text(stringResource(R.string.from_gallery)) }, { open = false; gallery() }, leadingIcon = { Glyph(R.drawable.ic_image, null, size = 20.dp) })
        }
    }
}

/** Pełny ekran: szczypanie powiększa, dotknięcie zamyka. */
@Composable
private fun Viewer(repo: Repo, remoteId: Long?, path: String, t: Tones, close: () -> Unit) {
    var zoom by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    val transform = rememberTransformableState { z, p, _ ->
        zoom = (zoom * z).coerceIn(1f, 6f)
        pan = if (zoom == 1f) Offset.Zero else pan + p
    }
    Dialog(close, DialogProperties(usePlatformDefaultWidth = false)) {
        Picture(repo, remoteId, path, 2048, Modifier.fillMaxSize().clickable(onClickLabel = stringResource(R.string.close), onClick = close).transformable(transform)
            .graphicsLayer(scaleX = zoom, scaleY = zoom, translationX = pan.x, translationY = pan.y), Tones(Color.Black, Color.White, 0), ContentScale.Fit)
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun ReminderSheet(current: String, close: () -> Unit, pick: (String) -> Unit) {
    val context = LocalContext.current
    val old = Reminder.parse(current)
    var repeat by remember { mutableStateOf(old?.repeat.orEmpty()) }
    val manager = remember { context.getSystemService(NotificationManager::class.java) }
    var allowed by remember { mutableStateOf(manager.areNotificationsEnabled()) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed = manager.areNotificationsEnabled() }
    LaunchedEffect(Unit) { if (!allowed && Build.VERSION.SDK_INT >= 33) permission.launch(Manifest.permission.POST_NOTIFICATIONS) }

    fun set(at: LocalDateTime) {
        val r = Reminder(at, repeat)
        if (r.next(LocalDateTime.now()) == null) {
            Toast.makeText(context, R.string.reminder_past, Toast.LENGTH_LONG).show()
            return
        }
        pick(r.toString())
        close()
    }

    ModalBottomSheet(close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 20.dp), Arrangement.spacedBy(4.dp)) {
            Text(stringResource(R.string.reminder), style = MaterialTheme.typography.headlineSmall)
            if (!allowed) {
                Text(stringResource(R.string.notifications_off), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                TextButton({
                    context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
                }) { Text(stringResource(R.string.notification_settings)) }
            }
            FlowRow(Modifier.padding(vertical = 8.dp), Arrangement.spacedBy(8.dp)) {
                for ((id, name) in REPEATS) FilterChip(repeat == id, { repeat = id }, { Text(stringResource(name)) }, shape = CircleShape)
            }
            val now = LocalDateTime.now()
            val today = now.toLocalDate()

            @Composable
            fun option(name: String, at: LocalDateTime) = ReminderRow(R.drawable.ic_bell, name, Reminder(at).text(context)) { set(at) }

            if (old != null) option(stringResource(R.string.reminder_keep), old.at)
            if (now.hour < 18) option(stringResource(R.string.reminder_evening), today.atTime(18, 0)) else if (now.hour < 21) option(stringResource(R.string.reminder_later), today.atTime(now.hour + 2, 0))
            option(stringResource(R.string.reminder_tomorrow), today.plusDays(1).atTime(9, 0))
            option(stringResource(R.string.reminder_week), today.plusWeeks(1).atTime(9, 0))
            ReminderRow(R.drawable.ic_plus, stringResource(R.string.reminder_pick), "") {
                val start = old?.at?.takeIf { it > now } ?: now.plusHours(1)
                DatePickerDialog(context, { _, y, m, d ->
                    TimePickerDialog(context, { _, h, min -> set(LocalDateTime.of(y, m + 1, d, h, min)) }, start.hour, start.minute, DateFormat.is24HourFormat(context)).show()
                }, start.year, start.monthValue - 1, start.dayOfMonth).show()
            }
            if (current.isNotEmpty()) ReminderRow(R.drawable.ic_x, stringResource(R.string.delete_reminder), "") { pick(""); close() }
        }
    }
}

@Composable
private fun ReminderRow(icon: Int, name: String, detail: String, click: () -> Unit) =
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = click).padding(vertical = 14.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        Glyph(icon, null, size = 20.dp)
        Text(name, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Text(detail, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
    }

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun ColorSheet(selected: String, close: () -> Unit, pick: (String) -> Unit) {
    ModalBottomSheet(close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        for ((title, options, side) in listOf(Triple(stringResource(R.string.color), COLORS, 48.dp), Triple(stringResource(R.string.pattern), PATTERNS, 72.dp))) {
            Text(title, Modifier.padding(20.dp, 0.dp), style = MaterialTheme.typography.titleMedium)
            FlowRow(Modifier.padding(20.dp, 12.dp), Arrangement.spacedBy(12.dp), Arrangement.spacedBy(12.dp)) {
                for (c in options) {
                    val on = c.id == selected
                    val t = tones(c.id)
                    val shape = RoundedCornerShape(16.dp)
                    val name = stringResource(c.name)
                    Box(
                        Modifier.size(side).clip(shape).noteBackground(t, 36.dp)
                            .border(if (on) 3.dp else 1.dp, if (on) MaterialTheme.colorScheme.primary else t.border, shape)
                            .selectable(on, role = Role.RadioButton) { pick(c.id) }.semantics { contentDescription = name },
                        Alignment.Center,
                    ) { if (on) Glyph(R.drawable.ic_check, null, MaterialTheme.colorScheme.primary, 20.dp) }
                }
            }
        }
    }
}

private val WORD = Regex("""[\p{L}\p{N}]+""")

@Composable
private fun day(seconds: Long): String {
    val date = Instant.ofEpochSecond(seconds).atZone(ZoneId.systemDefault()).toLocalDate()
    return if (date == LocalDate.now()) stringResource(R.string.today) else DateUtils.formatDateTime(LocalContext.current, seconds * 1000, DateUtils.FORMAT_SHOW_DATE)
}

/** Etykiety jednej lub wielu notatek; [apply] dostaje zmianę, która nie rusza etykiet nietkniętych w oknie. */
@Composable
fun LabelDialog(repo: Repo, notes: List<Note>, close: () -> Unit, apply: ((Note) -> Note) -> Unit) {
    var text by remember { mutableStateOf("") }
    var changes by remember { mutableStateOf(emptyMap<String, Boolean>()) } // w kolejności stuknięć: pierwsza może zostać folderem
    var known by remember { mutableStateOf((repo.notes.value.orEmpty() + notes).labels()) }

    fun add() {
        val typed = cleanLabel(text)
        text = ""
        if (typed.isEmpty()) return
        val name = known.find { it.equals(typed, ignoreCase = true) } ?: typed.also { known = listOf(it) + known }
        changes = changes - name + (name to true)
    }
    fun changed(n: Note) = n.withLabels(n.labels.filter { changes[it] != false } + changes.filterValues { it }.keys)

    AlertDialog(
        onDismissRequest = close,
        title = { Text(stringResource(R.string.labels)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(stringResource(R.string.new_label)) },
                    trailingIcon = { if (text.isNotBlank()) IconButton(::add) { Glyph(R.drawable.ic_plus, stringResource(R.string.add)) } },
                    keyboardActions = KeyboardActions { add() })
                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                    for (l in known) key(l) {
                        val on = changes[l] ?: notes.all { l in it.labels }
                        val mixed = l !in changes && !on && notes.any { l in it.labels }
                        val state = if (on) ToggleableState.On else if (mixed) ToggleableState.Indeterminate else ToggleableState.Off
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).triStateToggleable(state, role = Role.Checkbox) { changes = changes - l + (l to !on) }.padding(vertical = 10.dp),
                            Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
                        ) {
                            TriStateCheckbox(state, null)
                            Text(l, style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
                val folder = notes.singleOrNull()?.let { changed(it).label }
                Text(
                    if (folder.isNullOrEmpty()) stringResource(R.string.first_label_hint) else stringResource(R.string.folder_in_nextcloud, folder),
                    color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall,
                )
            }
        },
        confirmButton = { TextButton({ add(); if (changes.isNotEmpty()) apply(::changed); close() }) { Text(stringResource(R.string.save)) } },
        dismissButton = { TextButton(close) { Text(stringResource(R.string.cancel)) } },
    )
}
