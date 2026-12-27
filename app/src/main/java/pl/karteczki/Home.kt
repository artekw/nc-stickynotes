package pl.karteczki

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridScope
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.edit
import androidx.core.net.toUri
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.time.LocalDateTime
import java.util.UUID

@Composable
fun Root(repo: Repo, shared: Opened?, onSharedOpened: () -> Unit) {
    var openId by rememberSaveable { mutableStateOf<String?>(null) }
    var newList by rememberSaveable { mutableStateOf(false) }
    var newLabel by rememberSaveable { mutableStateOf("") } // nowa notatka dziedziczy etykietę widoku
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    LaunchedEffect(shared) {
        if (shared != null) {
            newLabel = shared.label
            newList = shared.list
            openId = shared.id
            onSharedOpened()
        }
    }
    LifecycleStartEffect(Unit) {
        val job = scope.launch { repo.sync() }
        onStopOrDispose { job.cancel() }
    }

    val id = openId
    if (id == null) {
        Home(repo, snackbar) { id, label ->
            newLabel = label
            newList = false
            openId = id
        }
    } else {
        BackHandler { openId = null }
        key(id) {
            Editor(repo, id, newLabel, newList) { message, undo ->
                openId = null
                if (message != null && undo != null) scope.launch {
                    snackbar.currentSnackbarData?.dismiss()
                    if (snackbar.showSnackbar(message, "Cofnij", duration = SnackbarDuration.Short)
                        == SnackbarResult.ActionPerformed
                    ) repo.save(undo)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Home(repo: Repo, snackbar: SnackbarHostState, open: (id: String, label: String) -> Unit) {
    val all by repo.notes.collectAsStateWithLifecycle()
    val account by repo.account.collectAsStateWithLifecycle()
    val error by repo.error.collectAsStateWithLifecycle()
    val syncing by repo.syncing.collectAsStateWithLifecycle()
    val drawer = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val prefs = LocalContext.current.let { remember { it.getSharedPreferences("ui", Context.MODE_PRIVATE) } }
    var grid by remember { mutableStateOf(prefs.getBoolean("grid", true)) }
    var archive by rememberSaveable { mutableStateOf(false) }
    var label by rememberSaveable { mutableStateOf<String?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    var settings by rememberSaveable { mutableStateOf(false) } // przetrwa odtworzenie okna po zmianie motywu
    var importDialog by rememberSaveable { mutableStateOf(false) }
    var accountDialog by rememberSaveable { mutableStateOf(false) }

    fun show(inArchive: Boolean, ofLabel: String?) {
        archive = inArchive
        label = ofLabel
        scope.launch { drawer.close() }
    }

    BackHandler(archive || label != null || query.isNotEmpty()) {
        query = ""
        archive = false
        label = null
    }
    BackHandler(drawer.isOpen) { scope.launch { drawer.close() } }

    ModalNavigationDrawer(drawerState = drawer, drawerContent = {
        ModalDrawerSheet {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(12.dp)) {
                Row(Modifier.padding(16.dp, 20.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    Image(painterResource(R.drawable.logo), null, Modifier.size(44.dp))
                    Text("Karteczki", style = MaterialTheme.typography.displaySmall)
                }
                DrawerItem("Notatki", R.drawable.ic_notebook_pen, !archive && label == null) { show(false, null) }
                DrawerItem("Archiwum", R.drawable.ic_archive, archive) { show(true, null) }
                val labels = all.orEmpty().map { it.label }.filter { it.isNotEmpty() }.distinct().sorted()
                if (labels.isNotEmpty()) SectionTitle("Etykiety", null, Modifier.padding(16.dp, 20.dp, 0.dp, 8.dp))
                for (l in labels) DrawerItem(l, R.drawable.ic_hash, label == l, labelColor(l)) { show(false, l) }
                HorizontalDivider(Modifier.padding(16.dp, 12.dp), color = MaterialTheme.colorScheme.outlineVariant)
                DrawerItem(account?.let { "${it.user}\n${it.server.removePrefix("https://")}" } ?: "Połącz z Nextcloud", R.drawable.ic_cloud, false) {
                    accountDialog = true
                    scope.launch { drawer.close() }
                }
                DrawerItem("Importuj z Joplin", R.drawable.ic_import, false) {
                    importDialog = true
                    scope.launch { drawer.close() }
                }
                DrawerItem("Ustawienia", R.drawable.ic_settings, false) {
                    settings = true
                    scope.launch { drawer.close() }
                }
            }
        }
    }) {
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
            val visible = all.orEmpty().filter { n ->
                (label == null || n.label == label) &&
                    // jak w Keep: szukanie obejmuje też archiwum
                    (if (query.isBlank()) n.archived == archive
                    else listOf(n.title, n.content, n.label).any { it.contains(query.trim(), ignoreCase = true) })
            }
            PullToRefreshBox(syncing, {
                if (account == null) accountDialog = true else scope.launch { repo.sync() }
            }, Modifier.fillMaxSize()) {
                Grid(repo, visible, grid, { open(it, "") }) {
                    Header(label ?: if (archive) "Archiwum" else "Notatki", grid, { scope.launch { drawer.open() } }) {
                        grid = !grid
                        prefs.edit { putBoolean("grid", grid) }
                    }
                    if (error != null) Surface(
                        { accountDialog = true }, Modifier.fillMaxWidth().padding(vertical = 8.dp), shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.errorContainer,
                    ) { Text(error!!, Modifier.padding(14.dp), MaterialTheme.colorScheme.onErrorContainer, style = MaterialTheme.typography.bodyMedium) }
                }
                if (all != null && visible.isEmpty()) {
                    Text(
                        if (query.isBlank()) "Brak notatek" else "Nic nie znaleziono",
                        Modifier.align(Alignment.Center), color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Column(Modifier.align(Alignment.BottomCenter)) {
                SnackbarHost(snackbar)
                BottomBar(query, { query = it }) { open(UUID.randomUUID().toString(), label.orEmpty()) }
            }
        }
    }
    if (accountDialog) AccountDialog(repo, account) { accountDialog = false }
    if (settings) SettingsSheet { settings = false }
    ImportDialog(repo, importDialog) { importDialog = false }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsSheet(close: () -> Unit) {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val prefs = remember { context.getSharedPreferences("ui", Context.MODE_PRIVATE) }
    val version = remember { context.packageManager.getPackageInfo(context.packageName, 0).versionName }
    ModalBottomSheet(close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 28.dp)) {
            Text("Ustawienia", style = MaterialTheme.typography.headlineSmall)
            SectionTitle("Motyw", null, Modifier.padding(top = 20.dp, bottom = 4.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for ((id, name) in THEMES) FilterChip(prefs.getString("theme", "") == id, {
                    prefs.edit { putString("theme", id) }
                    activity?.recreate()
                }, { Text(name) }, shape = CircleShape)
            }
            SectionTitle("O aplikacji", null, Modifier.padding(top = 20.dp, bottom = 8.dp))
            Text("Karteczki, wersja $version")
        }
    }
}

@Composable
private fun ImportDialog(repo: Repo, asked: Boolean, close: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val state by repo.importing.collectAsStateWithLifecycle()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) repo.startImport(File(context.cacheDir, "joplin")) {
            context.contentResolver.openInputStream(uri) ?: throw IOException("Nie można otworzyć pliku")
        }
    }
    val s = state
    fun dismiss() {
        if (s?.running == true) return
        repo.importing.value = null
        close()
    }
    if (s != null) AlertDialog(
        ::dismiss, { if (!s.running) TextButton(::dismiss) { Text("OK") } }, title = { Text("Import z Joplin") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(s.text)
                if (s.running) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        },
    ) else if (asked) AlertDialog(
        ::dismiss, { TextButton({ close(); picker.launch(arrayOf("*/*")) }) { Text("Wybierz plik") } }, // .jex nie ma własnego typu MIME
        title = { Text("Import z Joplin") }, dismissButton = { TextButton(::dismiss) { Text("Anuluj") } },
        text = {
            Text("W Joplinie wyeksportuj notatki do pliku JEX:\n\n• telefon: Konfiguracja → Import i eksport\n• komputer: Plik → Eksportuj wszystko → JEX\n\n" +
                "Notatniki staną się etykietami, a tagi dopiszą się na końcu notatek. W Joplinie nic się nie zmieni.")
        },
    )
}

@Composable
private fun DrawerItem(text: String, icon: Int, selected: Boolean, tint: Color = MaterialTheme.colorScheme.onSurfaceVariant, click: () -> Unit) =
    NavigationDrawerItem({ Text(text) }, selected, click, icon = { Glyph(icon, null, tint, 20.dp) }, shape = RoundedCornerShape(14.dp))

@Composable
private fun Header(title: String, grid: Boolean, menu: () -> Unit, toggle: () -> Unit) {
    Row(Modifier.fillMaxWidth().statusBarsPadding().padding(top = 16.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f, fill = false).semantics { heading() }, MaterialTheme.colorScheme.onBackground,
                style = MaterialTheme.typography.displaySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            IconButton(menu) {
                Box(Modifier.size(28.dp).background(MaterialTheme.colorScheme.surfaceVariant, CircleShape), Alignment.Center) {
                    Glyph(R.drawable.ic_chevron_down, "Menu", size = 18.dp)
                }
            }
        }
        IconButton(toggle) { Glyph(if (grid) R.drawable.ic_layout_grid else R.drawable.ic_rows_3, if (grid) "Pokaż jako listę" else "Pokaż jako siatkę") }
    }
}

@Composable
private fun BottomBar(query: String, search: (String) -> Unit, add: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(scheme.background.copy(alpha = 0f), scheme.background)))
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
            .padding(16.dp, 12.dp),
        Arrangement.spacedBy(12.dp),
    ) {
        Surface(Modifier.weight(1f).height(56.dp), CircleShape, scheme.surface, shadowElevation = 6.dp) {
            Row(Modifier.padding(start = 18.dp, end = 4.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                Glyph(R.drawable.ic_search, null, size = 20.dp)
                BasicTextField(
                    query, search, Modifier.weight(1f).semantics { contentDescription = "Szukaj" }, singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = scheme.onSurface), cursorBrush = SolidColor(scheme.primary),
                    decorationBox = { inner ->
                        if (query.isEmpty()) Text("Szukaj w notatkach", color = scheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
                        inner()
                    },
                )
                if (query.isNotEmpty()) IconButton({ search("") }) { Glyph(R.drawable.ic_x, "Wyczyść", size = 20.dp) }
            }
        }
        Surface(add, Modifier.size(56.dp), shape = CircleShape, color = scheme.inverseSurface, shadowElevation = 6.dp) {
            Box(contentAlignment = Alignment.Center) { Glyph(R.drawable.ic_pencil_line, "Nowa notatka", scheme.inverseOnSurface) }
        }
    }
}

@Composable
private fun SectionTitle(title: String, count: Int?, modifier: Modifier = Modifier, icon: Int? = null) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Row(modifier, Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        if (icon != null) Glyph(icon, null, muted, 16.dp)
        Text(title.uppercase(), color = muted, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp)
        if (count != null) Text("$count", color = muted, style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun Grid(repo: Repo, notes: List<Note>, grid: Boolean, open: (String) -> Unit, header: @Composable () -> Unit) {
    val (pinned, others) = notes.partition { it.favorite }
    LazyVerticalStaggeredGrid(
        if (grid) StaggeredGridCells.Adaptive(150.dp) else StaggeredGridCells.Fixed(1), Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, 130.dp),
        verticalItemSpacing = 12.dp, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item("header", span = StaggeredGridItemSpan.FullLine) { Column { header() } }
        section(repo, "Przypięte".takeIf { pinned.isNotEmpty() }, pinned, R.drawable.ic_pin, open)
        section(repo, "Pozostałe".takeIf { pinned.isNotEmpty() && others.isNotEmpty() }, others, null, open)
    }
}

private fun LazyStaggeredGridScope.section(repo: Repo, title: String?, notes: List<Note>, icon: Int?, open: (String) -> Unit) {
    if (title != null) item(title, span = StaggeredGridItemSpan.FullLine) {
        SectionTitle(title, notes.size, Modifier.padding(12.dp, 8.dp, 0.dp, 0.dp), icon)
    }
    items(notes, { it.id }) { Card(repo, it, open) }
}

@Composable
private fun Card(repo: Repo, note: Note, open: (String) -> Unit) {
    val t = tones(note.color)
    Surface({ open(note.id) }, Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp), border = BorderStroke(1.dp, t.border), shadowElevation = 1.dp) {
        val cover = remember(note.content) { images(note.content).firstOrNull() }
        Column(Modifier.noteBackground(t, 48.dp)) {
            if (cover != null) Picture(repo, note.remoteId, cover, 800, Modifier.fillMaxWidth().height(140.dp), t)
            Column(Modifier.padding(14.dp), Arrangement.spacedBy(6.dp)) {
                val title = remember(note) { note.cardTitle() }
                if (title.isNotEmpty()) {
                    Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                CardBody(note.content, t)
                if (note.label.isNotEmpty()) LabelChip(note.label, t, Modifier.padding(top = 4.dp))
                if (note.reminder.isNotEmpty()) ReminderChip(note.reminder, t)
                val info = listOfNotNull("Archiwum".takeIf { note.archived }, "Tylko odczyt".takeIf { note.readonly })
                if (info.isNotEmpty()) Text(info.joinToString(" · "), style = MaterialTheme.typography.labelMedium, color = t.muted)
            }
        }
    }
}

private val BULLET = Regex("""^(\s*)[-*+]\s+(.*)$""")

@Composable
private fun CardBody(content: String, t: Tones) {
    val style = MaterialTheme.typography.bodyMedium
    val accent = MaterialTheme.colorScheme.primary
    val lines = remember(content) { toLines(content.replace(IMAGE, "")).filter { it.text.isNotBlank() } }
    val done = lines.count { it.checked == true }

    @Composable
    fun line(text: String, maxLines: Int, color: Color = t.text) =
        Text(remember(text, accent, t.muted) { markdown(text.take(500), false, accent, t.muted) }, color = color, style = style,
            maxLines = maxLines, overflow = TextOverflow.Ellipsis)

    @Composable
    fun marked(indent: Int, mark: @Composable () -> Unit, body: @Composable () -> Unit) =
        Row(Modifier.padding(start = (indent.coerceAtMost(6) * 6).dp), Arrangement.spacedBy(9.dp), Alignment.CenterVertically) { mark(); body() }

    for (l in lines.filter { it.checked != true }.take(7)) {
        val bullet = BULLET.find(l.text)
        when {
            l.checked != null -> marked(l.prefix.takeWhile { it == ' ' }.length, { CheckMark(false, t.muted, 15.dp) }) { line(l.text, 1) }
            bullet != null -> marked(bullet.groupValues[1].length, { Box(Modifier.padding(horizontal = 5.dp).size(5.dp).background(t.text, CircleShape)) }) {
                line(bullet.groupValues[2], 1)
            }
            l.text.startsWith(">") -> Row(Modifier.height(IntrinsicSize.Min), Arrangement.spacedBy(10.dp)) {
                Box(Modifier.width(2.dp).fillMaxHeight().background(accent))
                line(l.text.trimStart('>', ' '), 4, t.muted)
            }
            else -> line(l.text, 5)
        }
    }
    if (done > 0) marked(0, { Glyph(R.drawable.ic_circle_check, null, t.muted, 15.dp) }) { Text("Zrobione: $done", color = t.muted, style = style) }
}

@Composable
fun LabelChip(label: String, t: Tones, modifier: Modifier = Modifier, extra: @Composable () -> Unit = {}) =
    Chip(R.drawable.ic_hash, labelColor(label), label, t, modifier, extra)

/** Wyszarzony, gdy jednorazowe przypomnienie już minęło. */
@Composable
fun ReminderChip(reminder: String, t: Tones, modifier: Modifier = Modifier, extra: @Composable () -> Unit = {}) {
    val r = Reminder.parse(reminder) ?: return
    val active = r.next(LocalDateTime.now()) != null
    Chip(if (r.repeat.isEmpty()) R.drawable.ic_bell else R.drawable.ic_repeat, if (active) t.text else t.muted, r.text(LocalContext.current), t, modifier, extra, active)
}

/** Zdjęcie z telefonu, cache albo serwera; ikona, gdy się nie wczyta. */
@Composable
fun Picture(repo: Repo, remoteId: Long?, path: String, max: Int, modifier: Modifier, t: Tones, scale: ContentScale = ContentScale.Crop) {
    val bitmap by produceState<Result<Bitmap?>?>(null, path, remoteId) {
        value = Result.success(withContext(Dispatchers.IO) { repo.loadImage(remoteId, path, max) })
    }
    Box(modifier.background(t.chip), Alignment.Center) {
        val b = bitmap?.getOrNull()
        if (b != null) Image(remember(b) { b.asImageBitmap() }, "Zdjęcie", Modifier.fillMaxSize(), contentScale = scale)
        else if (bitmap != null) Glyph(R.drawable.ic_image_off, "Nie udało się wczytać zdjęcia", t.muted)
    }
}

@Composable
private fun Chip(icon: Int, tint: Color, text: String, t: Tones, modifier: Modifier, extra: @Composable () -> Unit, active: Boolean = true) {
    Surface(modifier, CircleShape, t.chip, t.text, border = BorderStroke(1.dp, t.border)) {
        Row(Modifier.padding(horizontal = 9.dp, vertical = 4.dp), Arrangement.spacedBy(5.dp), Alignment.CenterVertically) {
            Glyph(icon, null, tint, 13.dp)
            Text(text, Modifier.weight(1f, fill = false), if (active) t.text else t.muted, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            extra()
        }
    }
}

@Composable
private fun AccountDialog(repo: Repo, account: Account?, close: () -> Unit) {
    val context = LocalContext.current
    val waiting by repo.loggingIn.collectAsStateWithLifecycle()
    val error by repo.error.collectAsStateWithLifecycle()
    var server by rememberSaveable { mutableStateOf(account?.server.orEmpty()) }
    val url = normalizeServer(server)
    AlertDialog(
        onDismissRequest = close,
        title = { Text("Nextcloud") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (account != null) Text("Połączono jako ${account.user}. Po wylogowaniu zsynchronizowane notatki znikną z telefonu i zostaną w Nextcloud.")
                OutlinedTextField(
                    server, { server = it }, label = { Text("Adres serwera") }, placeholder = { Text("cloud.example.com") },
                    singleLine = true, enabled = !waiting && account == null, isError = server.isNotBlank() && url == null,
                    supportingText = { Text(if (server.isNotBlank() && url == null) "Podaj poprawny adres https://" else "Wymaga aplikacji Notes w Nextcloud") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                )
                if (waiting) {
                    Text("Potwierdź dostęp w przeglądarce i wróć tutaj.")
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
                if (error != null) Text(error!!, color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            val login = { repo.login(url!!) { context.startActivity(Intent(Intent.ACTION_VIEW, it.toUri())) } }
            if (waiting) TextButton(repo::cancelLogin) { Text("Anuluj") }
            else Button(login, enabled = url != null) { Text(if (account == null) "Zaloguj" else "Zaloguj ponownie") }
        },
        dismissButton = {
            if (account != null && !waiting) TextButton({ repo.logout(); close() }) { Text("Wyloguj") }
            else TextButton(close) { Text("Zamknij") }
        },
    )
}
