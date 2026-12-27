package pl.karteczki

import android.content.Intent
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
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
import androidx.lifecycle.compose.LifecycleStartEffect
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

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
    var lines by remember { mutableStateOf<List<Line>?>(null) } // != null: notatka z listą zadań
    var focusKey by remember { mutableStateOf<Long?>(null) }
    var menu by remember { mutableStateOf(false) }
    var labelDialog by remember { mutableStateOf(false) }

    fun flush() {
        val n = state ?: return
        if (n != saved) repo.save(n)
        saved = n
    }

    // Edytor trzyma notatkę tylko, gdy jest widoczny; po powrocie do aplikacji wczytuje świeżą wersję.
    LifecycleStartEffect(id) {
        val job = scope.launch {
            val n = repo.open(id) ?: Note(id = id, label = newLabel)
            if (state?.content != n.content) lines = toLines(n.content).takeIf { l -> l.any { it.checked != null } }
            state = n
            saved = n
        }
        onStopOrDispose {
            job.cancel()
            flush()
            repo.close(id)
        }
    }
    LaunchedEffect(state) {
        delay(500)
        flush()
    }

    val note = state ?: return
    fun setContent(content: String) {
        state = note.copy(content = content.take(MAX_CONTENT), modified = now())
    }
    fun setLines(new: List<Line>) {
        lines = new
        setContent(new.toContent())
    }
    fun leave(message: String, action: (Note) -> Unit) {
        val before = note
        action(before)
        saved = state // bez tego flush() przy zamykaniu cofnąłby akcję
        close(message, before)
    }

    val background = noteColor(note.color)
    Scaffold(
        containerColor = background,
        topBar = {
            TopAppBar(
                title = {},
                colors = TopAppBarDefaults.topAppBarColors(containerColor = background, scrolledContainerColor = background),
                navigationIcon = { IconButton({ close(null, null) }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Wstecz") } },
                actions = {
                    IconToggleButton(note.favorite, { state = note.copy(favorite = it) }) {
                        Icon(Icons.Default.Star, if (note.favorite) "Odepnij" else "Przypnij",
                            tint = if (note.favorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline)
                    }
                    if (!note.readonly) IconButton({
                        val content = toggleChecklist(note.content)
                        lines = toLines(content).takeIf { l -> l.any { it.checked != null } }
                        focusKey = lines?.firstOrNull { it.checked != null }?.key
                        setContent(content)
                    }) { Icon(Icons.AutoMirrored.Filled.List, "Lista zadań") }
                    IconButton({ menu = true }) { Icon(Icons.Default.MoreVert, "Więcej") }
                    DropdownMenu(menu, { menu = false }) {
                        if (!note.readonly) {
                            DropdownMenuItem({ Text("Etykieta") }, { menu = false; labelDialog = true })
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
        bottomBar = {
            if (!note.readonly) Colors(note.color, Modifier.navigationBarsPadding().imePadding()) { state = note.copy(color = it) }
        },
    ) { padding ->
        val style = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface)
        val title: @Composable () -> Unit = {
            Field(note.title, { state = note.copy(title = it.replace("\n", " ").take(200), modified = now()) }, "Tytuł",
                MaterialTheme.typography.titleLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                Modifier.fillMaxWidth().padding(bottom = 12.dp), note.readonly)
        }
        val rows = lines
        if (rows == null) {
            Column(Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
                title()
                Field(note.content, ::setContent, "Notatka", style, Modifier.fillMaxWidth(), note.readonly)
            }
        } else {
            LazyColumn(Modifier.padding(padding).fillMaxSize().padding(horizontal = 8.dp)) {
                item { Box(Modifier.padding(8.dp, 16.dp, 8.dp, 0.dp)) { title() } }
                items(rows, { it.key }) { line ->
                    LineRow(line, style, note.readonly, line.key == focusKey, { focusKey = null }, remove = {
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
                    }) { Text("+ Element listy") }
                }
            }
        }
    }
    if (labelDialog) LabelDialog(repo, note.label, { labelDialog = false }) { state = note.copy(label = it) }
}

@Composable
private fun LineRow(
    line: Line, style: TextStyle, readonly: Boolean, focus: Boolean, focused: () -> Unit, remove: () -> Unit, change: (Line) -> Unit,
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
            Checkbox(line.checked, { change(line.copy(checked = it)) }, Modifier.semantics { contentDescription = line.text }, enabled = !readonly)
        }
        val done = line.checked == true
        Field(line.text, { change(line.copy(text = it)) }, "",
            if (done) style.copy(MaterialTheme.colorScheme.onSurfaceVariant, textDecoration = TextDecoration.LineThrough) else style,
            Modifier.weight(1f).padding(vertical = if (line.checked == null) 4.dp else 12.dp).focusRequester(requester), readonly)
        if (line.checked != null && !readonly) IconButton(remove) { Icon(Icons.Default.Close, "Usuń element") }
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
private fun Colors(selected: String, modifier: Modifier, pick: (String) -> Unit) {
    Row(modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp)) {
        for (c in COLORS) {
            val on = c.id == selected
            Box(
                Modifier.size(48.dp).selectable(on, role = Role.RadioButton) { pick(c.id) }
                    .semantics { contentDescription = c.name }.padding(8.dp).clip(CircleShape).background(c.color())
                    .border(if (on) 3.dp else 1.dp, if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline, CircleShape)
            )
        }
    }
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
