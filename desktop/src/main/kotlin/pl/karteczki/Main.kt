package pl.karteczki

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Snackbar
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.*
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.kdroid.composetray.tray.impl.LinuxTrayInitializer
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterNotNull
import java.io.File
import java.io.IOException
import java.net.StandardProtocolFamily
import java.net.UnixDomainSocketAddress
import java.nio.channels.ServerSocketChannel
import java.nio.channels.SocketChannel
import java.time.Duration
import java.time.LocalDateTime
import java.util.UUID
import kotlin.concurrent.thread

/** Okno do pokazania; zmiana [note] otwiera notatkę, a [turn] podnosi okno, które już jest. */
private data class Shown(val turn: Int, val note: Opened? = null)

private val window = MutableStateFlow<Shown?>(null) // null = tylko ikona w zasobniku
private var turns = 0
private fun show(note: Opened? = null) { window.value = Shown(++turns, note) }

private fun xdg(name: String, fallback: String) =
    File(System.getenv(name)?.takeIf { it.startsWith("/") } ?: ((System.getenv("HOME") ?: System.getProperty("user.home")) + "/" + fallback), "karteczki")

/** Drugie uruchomienie tylko pokazuje okno pierwszego: dwa programy naraz psułyby synchronizację. */
private fun onlyInstance(dir: File, tray: Boolean): Boolean {
    val file = File(dir, "socket")
    val address = UnixDomainSocketAddress.of(file.path)
    try {
        SocketChannel.open(address).use { if (!tray) it.write(java.nio.ByteBuffer.wrap(byteArrayOf(1))) }
        return false
    } catch (_: IOException) {
        file.delete() // został po programie, który się nie zamknął
    }
    val server = ServerSocketChannel.open(StandardProtocolFamily.UNIX).bind(address)
    thread(isDaemon = true) {
        while (true) server.accept().use { if (it.read(java.nio.ByteBuffer.allocate(1)) > 0) show() }
    }
    return true
}

/** Przed pierwszym połączeniem: Java czyta te ustawienia raz. */
fun setUpNetwork() {
    System.setProperty("sun.net.http.retryPost", "false") // Java ponawia sama POST, co dałoby podwójną notatkę
    System.setProperty("http.keepAlive", "false") // a bez ponowienia POST ginie na połączeniu, które serwer już zamknął
    // Certyfikaty systemu (Fedora, openSUSE), razem z dodanymi przez użytkownika; bez nich Java zna tylko własną listę.
    if (System.getProperty("javax.net.ssl.trustStore") == null) {
        listOf("/etc/pki/java/cacerts", "/var/lib/ca-certificates/java-cacerts").firstOrNull { File(it).canRead() }
            ?.let { System.setProperty("javax.net.ssl.trustStore", it) }
    }
}

fun main(args: Array<String>) {
    setUpNetwork()
    val context = Context(xdg("XDG_DATA_HOME", ".local/share"), xdg("XDG_CACHE_HOME", ".cache"))
    val tray = "--tray" in args // start przy logowaniu, bez okna
    if (!onlyInstance(context.filesDir, tray)) return
    if (!tray) show()

    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val edited = MutableStateFlow(0)
    val repo = Repo(context, { edited.value++ })
    scope.launch { edited.collectLatest { if (it > 0) { delay(5000); repo.sync() } } }
    scope.launch { while (true) { repo.sync(); delay(60_000) } }
    scope.launch { repo.notes.filterNotNull().collectLatest { remind(context, it) } }

    application {
        val quit = {
            window.value = null
            scope.launch {
                delay(300) // zamykany edytor zapisuje notatkę
                repo.ids() // zapisy idą po kolei, więc ten czeka na poprzednie
                withTimeoutOrNull(5000) { if (repo.notes.value.orEmpty().any { it.dirty > 0 }) scope.launch { repo.sync() }.join() }
                exitApplication()
            }
            Unit
        }
        CompositionLocalProvider(LocalContext provides context) {
            LaunchedEffect(Unit) {
                tray(context, repo, scope, quit)
                awaitCancellation() // bez okna program ma działać dalej
            }
            val name = stringResource(R.string.app_name)
            val icon = painterResource(R.drawable.logo)
            val shown by window.collectAsState()
            val state = rememberWindowState(size = DpSize(1000.dp, 760.dp))
            if (shown != null) Window({ window.value = null }, state, title = name, icon = icon, onKeyEvent = {
                when {
                    it.type != KeyEventType.KeyDown -> false
                    it.key == Key.Escape -> goBack()
                    it.isCtrlPressed && it.key == Key.N -> { show(Opened(UUID.randomUUID().toString())); true }
                    else -> false
                }
            }) {
                LaunchedEffect(shown?.turn) {
                    state.isMinimized = false
                    window.toFront()
                    window.requestFocus()
                }
                AppTheme {
                    Box(Modifier.fillMaxSize()) {
                        Root(repo, shown?.note) { pl.karteczki.window.value = shown?.copy(note = null) }
                        val toast by context.toasts.collectAsState()
                        LaunchedEffect(toast) { if (toast != null) { delay(3000); context.toasts.value = null } }
                        toast?.let { Snackbar(Modifier.align(Alignment.BottomCenter).padding(16.dp)) { Text(context.getString(it)) } }
                    }
                }
            }
        }
    }
}

/** Z pominięciem Tray() z tej biblioteki: rysuje ona ikonę starszą wersją Compose i wywala program. */
private fun tray(context: Context, repo: Repo, scope: CoroutineScope, quit: () -> Unit) {
    fun text(id: Int) = context.getString(id)
    LinuxTrayInitializer.initialize("karteczki", icon(context).path, text(R.string.app_name), { show() }, {
        Item(text(R.string.tray_open)) { show() }
        Item(text(R.string.new_note)) { show(Opened(UUID.randomUUID().toString())) }
        Item(text(R.string.new_list)) { show(Opened(UUID.randomUUID().toString(), list = true)) }
        Item(text(R.string.sync)) { scope.launch { repo.sync() } }
        Divider()
        Item(text(R.string.tray_quit)) { quit() }
    })
}

/** Zasobnik i powiadomienia potrzebują ikony w pliku. */
private fun icon(context: Context) = File(context.cacheDir, "icon.png").also { f ->
    if (!f.exists()) resource("icon.png").use { f.writeBytes(it.readBytes()) }
}

private suspend fun remind(context: Context, notes: List<Note>) {
    while (true) {
        val now = LocalDateTime.now() // jedno dla obu linii, żeby termin nie wypadł między nimi
        for (n in dueReminders(context, notes, now)) thread(isDaemon = true) { notify(context, n) }
        val next = notes.mapNotNull { Reminder.parse(it.reminder)?.next(now) }.minOrNull() ?: return
        // Co minutę, bo uśpiony komputer zatrzymuje delay().
        while (LocalDateTime.now() < next) delay(Duration.between(LocalDateTime.now(), next).toMillis().coerceIn(1, 60_000))
    }
}

/** Czeka, aż powiadomienie zniknie; kliknięcie otwiera notatkę. */
private fun notify(context: Context, note: Note) {
    fun plain(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
    try {
        val p = ProcessBuilder(
            "notify-send", "-a", context.getString(R.string.app_name), "-i", icon(context).path, "-u", "critical", // zostaje do zamknięcia
            "-A", "default=" + context.getString(R.string.tray_open), "--", note.title.ifEmpty { deriveTitle(note.content) }, plain(note.plainText()),
        ).redirectError(ProcessBuilder.Redirect.DISCARD).start()
        if (p.inputStream.bufferedReader().readText().trim() == "default") show(Opened(note.id))
    } catch (_: IOException) { } // brak notify-send
}
