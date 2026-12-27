package pl.karteczki

import android.Manifest
import android.app.DatePickerDialog
import android.app.NotificationManager
import android.app.TimePickerDialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.text.format.DateFormat
import android.text.format.DateUtils
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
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
fun Editor(repo: Repo, id: String, newLabel: String, close: (String?, Note?) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf<Note?>(null) }
    var saved by remember { mutableStateOf<Note?>(null) }
    var tail by remember { mutableStateOf("") } // końcowy blok zdjęć, pokazywany jako pasek zamiast tekstu
    var loaded by remember { mutableStateOf(false) }
    var lines by remember { mutableStateOf<List<Line>?>(null) } // != null: notatka z listą zadań
    var focusKey by remember { mutableStateOf<Long?>(null) }
    var menu by remember { mutableStateOf(false) }
    var colorSheet by remember { mutableStateOf(false) }
    var reminderSheet by remember { mutableStateOf(false) }
    var viewed by remember { mutableStateOf<String?>(null) }
    var labelDialog by remember { mutableStateOf(false) }

    fun flush() {
        val n = state?.let { it.copy(content = it.content + tail) } ?: return
        if (n != saved) repo.save(n)
        saved = n
    }

    // Edytor trzyma notatkę tylko, gdy jest widoczny; po powrocie do aplikacji wczytuje świeżą wersję.
    LifecycleStartEffect(id) {
        val job = scope.launch {
            val n = repo.open(id) ?: Note(id = id, label = newLabel)
            val (body, images) = splitImages(n.content)
            if (state?.content != body) lines = toLines(body).takeIf { l -> l.any { it.checked != null } }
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
            if (paths.size < uris.size) Toast.makeText(context, "Nie udało się odczytać zdjęcia", Toast.LENGTH_LONG).show()
        }
    }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(20), ::attach)
    var photo by rememberSaveable { mutableStateOf<Uri?>(null) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok -> if (ok) attach(listOfNotNull(photo)) }

    val note = state ?: return
    fun takePhoto() {
        val file = File(context.cacheDir, "camera").apply { mkdirs() }.resolve("photo.jpg")
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        photo = uri
        try {
            camera.launch(uri)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(context, "Brak aplikacji aparatu", Toast.LENGTH_LONG).show()
        }
    }
    fun setContent(content: String) {
        state = note.copy(content = content.take(MAX_CONTENT), modified = now())
    }
    fun setLines(new: List<Line>) {
        lines = new
        setContent(new.toContent())
    }
    fun leave(message: String, action: (Note) -> Unit) {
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
                navigationIcon = { IconButton({ close(null, null) }) { Glyph(R.drawable.ic_arrow_left, "Wstecz") } },
                actions = {
                    if (!note.readonly) IconButton({ colorSheet = true }) { Glyph(R.drawable.ic_palette, "Kolor i tło") }
                    if (!note.readonly) IconButton({ reminderSheet = true }) {
                        Glyph(R.drawable.ic_bell, "Przypomnienie", if (note.reminder.isEmpty()) t.text else MaterialTheme.colorScheme.primary)
                    }
                    if (!note.readonly) PictureMenu({ takePhoto() }, { gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) {
                        IconButton(it) { Glyph(R.drawable.ic_image, "Dodaj zdjęcie") }
                    }
                    if (!note.readonly) IconButton({
                        val content = toggleChecklist(note.content)
                        lines = toLines(content).takeIf { l -> l.any { it.checked != null } }
                        focusKey = lines?.firstOrNull { it.checked != null }?.key
                        setContent(content)
                    }) { Glyph(R.drawable.ic_list_checks, "Lista zadań") }
                    IconButton({ menu = true }) { Glyph(R.drawable.ic_ellipsis, "Więcej") }
                    DropdownMenu(menu, { menu = false }) {
                        DropdownMenuItem({ Text(if (note.favorite) "Odepnij" else "Przypnij") }, { menu = false; state = note.copy(favorite = !note.favorite) })
                        if (!note.readonly) {
                            DropdownMenuItem({ Text(if (note.archived) "Przywróć z archiwum" else "Archiwizuj") }, {
                                menu = false
                                leave(if (note.archived) "Przywrócono" else "Zarchiwizowano") { repo.save(it.copy(archived = !it.archived)) }
                            })
                            DropdownMenuItem({ Text("Usuń") }, {
                                menu = false
                                leave("Usunięto") { repo.delete(it.id) }
                            })
                        }
                        DropdownMenuItem({ Text("Udostępnij") }, {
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
    ) { padding ->
        val style = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface)
        val title: @Composable () -> Unit = {
            Column(Modifier.padding(bottom = 16.dp), Arrangement.spacedBy(10.dp)) {
                Field(note.title, { state = note.copy(title = it.replace("\n", " ").take(200), modified = now()) }, "Tytuł",
                    MaterialTheme.typography.headlineSmall.copy(color = t.text), Modifier.fillMaxWidth(), note.readonly)
                val words = remember(note.content) { WORD.findAll(note.content).count() }
                Text("Edytowano ${day(note.modified)}  ·  Słowa: $words", color = t.muted, style = MaterialTheme.typography.bodyMedium)
                if (note.reminder.isNotEmpty()) ReminderChip(note.reminder, t, Modifier.clip(CircleShape).clickable(!note.readonly) { reminderSheet = true }) {
                    if (!note.readonly) IconButton({ state = note.copy(reminder = "") }, Modifier.size(32.dp)) { Glyph(R.drawable.ic_x, "Usuń przypomnienie", t.muted, 14.dp) }
                }
                if (!note.readonly) {
                    if (note.label.isEmpty()) Row(
                        Modifier.clip(CircleShape).clickable { labelDialog = true }.padding(vertical = 10.dp).padding(end = 12.dp),
                        Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
                    ) {
                        Glyph(R.drawable.ic_plus, null, t.muted, 16.dp)
                        Text("Dodaj etykietę", color = t.muted, style = MaterialTheme.typography.bodyMedium)
                    } else LabelChip(note.label, t, Modifier.clip(CircleShape).clickable(onClickLabel = "Zmień etykietę") { labelDialog = true }) {
                        IconButton({ state = note.copy(label = "") }, Modifier.size(32.dp)) { Glyph(R.drawable.ic_x, "Usuń etykietę", t.muted, 14.dp) }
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
                                Box(Modifier.size(24.dp).background(t.bg, CircleShape), Alignment.Center) { Glyph(R.drawable.ic_x, "Usuń zdjęcie", t.text, 14.dp) }
                            }
                        }
                    }
                }
            }
        }
        val rows = lines
        if (rows == null) {
            Column(Modifier.padding(padding).imePadding().fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp, 8.dp)) {
                title()
                Field(note.content, ::setContent, "Notatka", style, Modifier.fillMaxWidth(), note.readonly)
            }
        } else {
            LazyColumn(Modifier.padding(padding).imePadding().fillMaxSize().padding(horizontal = 8.dp)) {
                item { Box(Modifier.padding(8.dp, 8.dp, 8.dp, 0.dp)) { title() } }
                items(rows, { it.key }) { line ->
                    LineRow(line, style, t, note.readonly, line.key == focusKey, { focusKey = null }, remove = {
                        val left = rows - line
                        if (left.none { it.checked != null }) lines = null
                        if (lines != null) setLines(left) else setContent(left.toContent())
                    }) { new ->
                        // Enter dzieli pozycję; nowe linie dziedziczą rodzaj i wcięcie.
                        val parts = new.text.split("\n")
                        val replacement = parts.mapIndexed { i, t ->
                            if (i == 0) new.copy(text = t)
                            else Line(t, new.checked?.let { false }, new.prefix).also { focusKey = it.key }
                        }
                        setLines(rows.flatMap { if (it.key == line.key) replacement else listOf(it) })
                    }
                }
                if (!note.readonly) item {
                    TextButton({
                        val last = rows.lastOrNull { it.checked != null }
                        val new = Line("", false, last?.prefix ?: "- ")
                        focusKey = new.key
                        val at = rows.indexOf(last) + 1
                        setLines(rows.take(at) + new + rows.drop(at))
                    }) {
                        Glyph(R.drawable.ic_plus, null, t.muted, 18.dp)
                        Text("Element listy", Modifier.padding(start = 12.dp), t.muted, style = style)
                    }
                }
            }
        }
    }
    if (colorSheet) ColorSheet(note.color, { colorSheet = false }) { state = note.copy(color = it) }
    if (reminderSheet) ReminderSheet(note.reminder, { reminderSheet = false }) { state = note.copy(reminder = it) }
    viewed?.let { Viewer(repo, note.remoteId, it, t) { viewed = null } }
    if (labelDialog) LabelDialog(repo, note.label, { labelDialog = false }) { state = note.copy(label = it) }
}

@Composable
private fun LineRow(
    line: Line, style: TextStyle, t: Tones, readonly: Boolean, focus: Boolean, focused: () -> Unit, remove: () -> Unit, change: (Line) -> Unit,
) {
    val requester = remember { FocusRequester() }
    val onFocused by rememberUpdatedState(focused)
    LaunchedEffect(focus) {
        if (focus) {
            requester.requestFocus()
            onFocused()
        }
    }
    val indent = line.prefix.takeWhile { it == ' ' || it == '\t' }.length.coerceAtMost(12)
    Row(Modifier.fillMaxWidth().padding(start = if (line.checked == null) 8.dp else (indent * 8).dp)) {
        if (line.checked != null) {
            Box(
                Modifier.size(44.dp).toggleable(line.checked, !readonly, Role.Checkbox) { change(line.copy(checked = it)) }
                    .semantics { contentDescription = line.text },
                Alignment.Center,
            ) { CheckMark(line.checked, t.muted, 22.dp) }
        }
        val done = line.checked == true
        Field(line.text, { change(line.copy(text = it)) }, "",
            if (done) style.copy(t.muted, textDecoration = TextDecoration.LineThrough) else style,
            Modifier.weight(1f).then(if (line.checked == null) Modifier.padding(vertical = 4.dp) else Modifier.padding(top = 10.dp, bottom = 6.dp)).focusRequester(requester), readonly)
        if (line.checked != null && !readonly) IconButton(remove) { Glyph(R.drawable.ic_x, "Usuń element", t.muted, 16.dp) }
    }
}

/** Pole bez ramki; Markdown jest podświetlany na żywo, a znaczniki pozostają widoczne. */
@Composable
private fun Field(
    value: String, change: (String) -> Unit, hint: String, style: TextStyle, modifier: Modifier = Modifier, readonly: Boolean = false,
) {
    val accent = MaterialTheme.colorScheme.primary
    val dim = MaterialTheme.colorScheme.outline
    val highlight = remember(accent, dim) {
        VisualTransformation {
            // ponytail: regexy na całym tekście przy każdym znaku, więc długie notatki bez podświetlania
            TransformedText(if (it.length > 20_000) it else markdown(it.text, true, accent, dim), OffsetMapping.Identity)
        }
    }
    BasicTextField(
        value, change, modifier.semantics { if (hint.isNotEmpty()) contentDescription = hint }, readOnly = readonly, textStyle = style,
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
private fun PictureMenu(camera: () -> Unit, gallery: () -> Unit, button: @Composable (() -> Unit) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        button { open = true }
        DropdownMenu(open, { open = false }) {
            DropdownMenuItem({ Text("Zrób zdjęcie") }, { open = false; camera() }, leadingIcon = { Glyph(R.drawable.ic_camera, null, size = 20.dp) })
            DropdownMenuItem({ Text("Wybierz z galerii") }, { open = false; gallery() }, leadingIcon = { Glyph(R.drawable.ic_image, null, size = 20.dp) })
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
        Picture(repo, remoteId, path, 2048, Modifier.fillMaxSize().clickable(onClickLabel = "Zamknij", onClick = close).transformable(transform)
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
            Toast.makeText(context, "Ten termin już minął", Toast.LENGTH_LONG).show()
            return
        }
        pick(r.toString())
        close()
    }

    ModalBottomSheet(close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 20.dp), Arrangement.spacedBy(4.dp)) {
            Text("Przypomnienie", style = MaterialTheme.typography.headlineSmall)
            if (!allowed) {
                Text("Powiadomienia są wyłączone, więc przypomnienie się nie pokaże.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                TextButton({
                    context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
                }) { Text("Otwórz ustawienia powiadomień") }
            }
            FlowRow(Modifier.padding(vertical = 8.dp), Arrangement.spacedBy(8.dp)) {
                for ((id, name) in REPEATS) FilterChip(repeat == id, { repeat = id }, { Text(name) }, shape = CircleShape)
            }
            val now = LocalDateTime.now()
            val today = now.toLocalDate()

            @Composable
            fun option(name: String, at: LocalDateTime) = ReminderRow(R.drawable.ic_bell, name, Reminder(at).text(context)) { set(at) }

            if (old != null) option("Zostaw termin", old.at)
            if (now.hour < 18) option("Dziś wieczorem", today.atTime(18, 0)) else if (now.hour < 21) option("Później dziś", today.atTime(now.hour + 2, 0))
            option("Jutro rano", today.plusDays(1).atTime(9, 0))
            option("Za tydzień", today.plusWeeks(1).atTime(9, 0))
            ReminderRow(R.drawable.ic_plus, "Wybierz datę i godzinę", "") {
                val start = old?.at?.takeIf { it > now } ?: now.plusHours(1)
                DatePickerDialog(context, { _, y, m, d ->
                    TimePickerDialog(context, { _, h, min -> set(LocalDateTime.of(y, m + 1, d, h, min)) }, start.hour, start.minute, DateFormat.is24HourFormat(context)).show()
                }, start.year, start.monthValue - 1, start.dayOfMonth).show()
            }
            if (current.isNotEmpty()) ReminderRow(R.drawable.ic_x, "Usuń przypomnienie", "") { pick(""); close() }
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
        for ((title, options, side) in listOf(Triple("Kolor", COLORS, 48.dp), Triple("Wzór", PATTERNS, 72.dp))) {
            Text(title, Modifier.padding(20.dp, 0.dp), style = MaterialTheme.typography.titleMedium)
            FlowRow(Modifier.padding(20.dp, 12.dp), Arrangement.spacedBy(12.dp), Arrangement.spacedBy(12.dp)) {
                for (c in options) {
                    val on = c.id == selected
                    val t = tones(c.id)
                    val shape = RoundedCornerShape(16.dp)
                    Box(
                        Modifier.size(side).clip(shape).noteBackground(t, 36.dp)
                            .border(if (on) 3.dp else 1.dp, if (on) MaterialTheme.colorScheme.primary else t.border, shape)
                            .selectable(on, role = Role.RadioButton) { pick(c.id) }.semantics { contentDescription = c.name },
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
    return if (date == LocalDate.now()) "dziś" else DateUtils.formatDateTime(LocalContext.current, seconds * 1000, DateUtils.FORMAT_SHOW_DATE)
}

@Composable
private fun LabelDialog(repo: Repo, current: String, close: () -> Unit, pick: (String) -> Unit) {
    var text by remember { mutableStateOf(current) }
    val known = remember { repo.notes.value.orEmpty().map { it.label }.filter { it.isNotEmpty() }.distinct().sorted() }
    AlertDialog(
        onDismissRequest = close,
        title = { Text("Etykieta") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(text, { text = it }, singleLine = true, label = { Text("Nazwa") },
                    supportingText = { Text("Etykieta to folder w Nextcloud. Pusta = bez etykiety.") })
                Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                    for (l in known) FilterChip(l == text, { text = l }, { Text(l) })
                }
            }
        },
        confirmButton = { TextButton({ pick(text.trim().trim('/')); close() }) { Text("Zapisz") } },
        dismissButton = { TextButton(close) { Text("Anuluj") } },
    )
}
