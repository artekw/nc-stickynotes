package pl.karteczki

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridScope
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import java.util.UUID

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val context = LocalContext.current
    val scheme = when {
        android.os.Build.VERSION.SDK_INT >= 31 -> if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> darkColorScheme()
        else -> lightColorScheme()
    }
    MaterialTheme(scheme, content = content)
}

class NoteColor(val id: String, val name: String, private val light: Long, private val dark: Long) {
    @Composable
    fun color() = if (id.isEmpty()) MaterialTheme.colorScheme.surface else Color(if (isSystemInDarkTheme()) dark else light)
}

val COLORS = listOf(
    NoteColor("", "Bez koloru", 0, 0),
    NoteColor("red", "Czerwony", 0xFFFAAFA8, 0xFF77172E),
    NoteColor("orange", "Pomarańczowy", 0xFFF39F76, 0xFF692B17),
    NoteColor("yellow", "Żółty", 0xFFFFF8B8, 0xFF7C4A03),
    NoteColor("green", "Zielony", 0xFFE2F6D3, 0xFF264D3B),
    NoteColor("teal", "Morski", 0xFFB4DDD3, 0xFF0C625D),
    NoteColor("blue", "Niebieski", 0xFFD4E4ED, 0xFF256377),
    NoteColor("purple", "Fioletowy", 0xFFD3BFDB, 0xFF472E5B),
    NoteColor("pink", "Różowy", 0xFFF6E2DD, 0xFF6C394F),
)

@Composable
fun noteColor(id: String) = (COLORS.find { it.id == id } ?: COLORS[0]).color()

@Composable
fun Root(repo: Repo, shared: String?, onSharedOpened: () -> Unit) {
    var openId by rememberSaveable { mutableStateOf<String?>(null) }
    var newLabel by rememberSaveable { mutableStateOf("") } // nowa notatka dziedziczy etykietę widoku
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    LaunchedEffect(shared) {
        if (shared != null) {
            openId = shared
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
            openId = id
        }
    } else {
        BackHandler { openId = null }
        key(id) {
            Editor(repo, id, newLabel) { message, undo ->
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
    var archive by rememberSaveable { mutableStateOf(false) }
    var label by rememberSaveable { mutableStateOf<String?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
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
                Text("Karteczki", Modifier.padding(16.dp), style = MaterialTheme.typography.titleLarge)
                NavigationDrawerItem({ Text("Notatki") }, !archive && label == null, { show(false, null) })
                NavigationDrawerItem({ Text("Archiwum") }, archive, { show(true, null) })
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                for (l in all.orEmpty().map { it.label }.filter { it.isNotEmpty() }.distinct().sorted()) {
                    NavigationDrawerItem({ Text(l) }, label == l, { show(false, l) })
                }
                NavigationDrawerItem(
                    { Text(account?.let { "${it.user}\n${it.server.removePrefix("https://")}" } ?: "Połącz z Nextcloud") },
                    false,
                    { accountDialog = true; scope.launch { drawer.close() } },
                )
            }
        }
    }) {
        Scaffold(
            snackbarHost = { SnackbarHost(snackbar) },
            floatingActionButton = {
                FloatingActionButton({
                    open(UUID.randomUUID().toString(), label.orEmpty())
                }) { Icon(Icons.Default.Add, "Nowa notatka") }
            },
            topBar = {
                TextField(
                    query, { query = it },
                    Modifier.fillMaxWidth().statusBarsPadding().padding(12.dp, 8.dp),
                    placeholder = { Text(if (archive) "Szukaj w notatkach (Archiwum)" else label?.let { "Szukaj ($it)" } ?: "Szukaj w notatkach", maxLines = 1) },
                    leadingIcon = { IconButton({ scope.launch { drawer.open() } }) { Icon(Icons.Default.Menu, "Menu") } },
                    trailingIcon = if (query.isEmpty()) null else {
                        { IconButton({ query = "" }) { Icon(Icons.Default.Close, "Wyczyść") } }
                    },
                    singleLine = true,
                    shape = CircleShape,
                    colors = TextFieldDefaults.colors(
                        focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
                    ),
                )
            },
        ) { padding ->
            Column(Modifier.padding(padding)) {
                if (error != null) {
                    TextButton({ accountDialog = true }, Modifier.fillMaxWidth()) {
                        Text(error!!, color = MaterialTheme.colorScheme.error)
                    }
                }
                val visible = all.orEmpty().filter { n ->
                    (label == null || n.label == label) &&
                        // jak w Keep: szukanie obejmuje też archiwum
                        (if (query.isBlank()) n.archived == archive
                        else listOf(n.title, n.content, n.label).any { it.contains(query.trim(), ignoreCase = true) })
                }
                PullToRefreshBox(syncing, {
                    if (account == null) accountDialog = true else scope.launch { repo.sync() }
                }, Modifier.fillMaxSize()) {
                    Grid(visible) { open(it, "") }
                    if (all != null && visible.isEmpty()) {
                        Text(
                            if (query.isBlank()) "Brak notatek" else "Nic nie znaleziono",
                            Modifier.align(Alignment.Center), color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
    if (accountDialog) AccountDialog(repo, account) { accountDialog = false }
}

@Composable
private fun Grid(notes: List<Note>, open: (String) -> Unit) {
    val (pinned, others) = notes.partition { it.favorite }
    LazyVerticalStaggeredGrid(
        StaggeredGridCells.Adaptive(160.dp), Modifier.fillMaxSize(),
        contentPadding = PaddingValues(12.dp, 4.dp, 12.dp, 88.dp),
        verticalItemSpacing = 8.dp, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        section("Przypięte".takeIf { pinned.isNotEmpty() }, pinned, open)
        section("Pozostałe".takeIf { pinned.isNotEmpty() && others.isNotEmpty() }, others, open)
    }
}

private fun LazyStaggeredGridScope.section(title: String?, notes: List<Note>, open: (String) -> Unit) {
    if (title != null) item(title, span = StaggeredGridItemSpan.FullLine) {
        Text(title, Modifier.padding(8.dp, 8.dp, 0.dp, 0.dp), style = MaterialTheme.typography.labelMedium)
    }
    items(notes, { it.id }) { Card(it, open) }
}

@Composable
private fun Card(note: Note, open: (String) -> Unit) {
    OutlinedCard(
        { open(note.id) }, Modifier.fillMaxWidth(),
        colors = CardDefaults.outlinedCardColors(noteColor(note.color), MaterialTheme.colorScheme.onSurface),
        border = BorderStroke(1.dp, if (note.color.isEmpty()) MaterialTheme.colorScheme.outlineVariant else Color.Transparent),
    ) {
        Column(Modifier.padding(14.dp), Arrangement.spacedBy(6.dp)) {
            if (note.title.isNotEmpty()) {
                Text(note.title, style = MaterialTheme.typography.titleMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
            val accent = MaterialTheme.colorScheme.primary
            val dim = MaterialTheme.colorScheme.onSurfaceVariant
            val body = remember(note.content, accent, dim) { markdown(note.content.trim().take(800), false, accent, dim) }
            if (body.isNotEmpty()) {
                Text(body, style = MaterialTheme.typography.bodyMedium, maxLines = 12, overflow = TextOverflow.Ellipsis)
            }
            val info = listOfNotNull(note.label.ifEmpty { null }, "Archiwum".takeIf { note.archived }, "tylko odczyt".takeIf { note.readonly })
            if (info.isNotEmpty()) Text(info.joinToString(" · "), style = MaterialTheme.typography.labelSmall, color = dim)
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
