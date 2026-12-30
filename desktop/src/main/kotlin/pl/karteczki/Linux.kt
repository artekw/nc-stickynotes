package pl.karteczki

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.PointerMatcher
import androidx.compose.foundation.onClick
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.loadXmlImageVector
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Font
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.github.kdroidfilter.nucleus.darkmodedetector.isSystemInDarkMode
import kotlinx.coroutines.flow.MutableStateFlow
import org.jetbrains.skia.Color
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.jetbrains.skia.Rect
import org.jetbrains.skia.SamplingMode
import org.jetbrains.skia.Surface
import org.json.JSONObject
import org.w3c.dom.Element
import org.xml.sax.InputSource
import java.awt.Desktop
import java.awt.FileDialog
import java.awt.Frame
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.URI
import java.net.URISyntaxException
import java.net.URLDecoder
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.nio.file.attribute.PosixFilePermissions
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeFormatterBuilder
import java.time.format.FormatStyle
import java.util.Locale
import javax.swing.text.MutableAttributeSet
import javax.swing.text.html.HTML
import javax.swing.text.html.HTMLEditorKit
import javax.swing.text.html.parser.ParserDelegator
import javax.xml.parsers.DocumentBuilderFactory

// Odpowiedniki app/src/main/java/pl/karteczki/Platform.kt na komputerze: te same nazwy, inna treść. Osobne dla Windows są w Windows.kt.

val WINDOWS = System.getProperty("os.name").startsWith("Windows")
val PLATFORM = if (WINDOWS) "Windows" else "Linux"
const val DESKTOP = true
val CARD_WIDTH = 220.dp

class Context(val filesDir: File, val cacheDir: File) {
    private val prefs = HashMap<String, Prefs>()
    val toasts = MutableStateFlow<Int?>(null)
    val versionName: String = System.getProperty("jpackage.app-version") ?: "dev"

    init {
        for (dir in listOf(filesDir, cacheDir)) {
            dir.mkdirs()
            if (!WINDOWS) Files.setPosixFilePermissions( // w Windows AppData i tak widzi tylko właściciel
                dir.toPath(), PosixFilePermissions.fromString("rwx------"),
            )
        }
    }

    @Synchronized fun prefs(name: String) = prefs.getOrPut(name) { Prefs(File(filesDir, "$name.json")) }
    fun getString(id: Int, vararg args: Any?): String = strings.getValue(R.names[id]).let { if (args.isEmpty()) it else it.format(*args) }
    fun toast(text: Int) { toasts.value = text }
    /** [url] pochodzi z notatki albo z serwera, więc tylko adresy WWW. */
    fun openUrl(url: String) {
        if (!url.startsWith("https://") && !url.startsWith("http://")) return
        try {
            if (WINDOWS) Desktop.getDesktop().browse(URI(url))
            else ProcessBuilder("xdg-open", url).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start()
        } catch (_: IOException) {
            toast(R.string.no_browser)
        } catch (_: URISyntaxException) { } // zepsuty link w notatce
    }

    fun share(title: String, text: String) {
        Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(listOf(title, text).filter { it.isNotEmpty() }.joinToString("\n\n")), null)
        toast(R.string.copied)
    }

    fun imageSource(uri: Uri): ImageSource = uri.file

    private val strings by lazy {
        val all = HashMap<String, String>()
        val dirs = if (Locale.getDefault().language == "pl") listOf("values", "values-pl") else listOf("values")
        for (path in dirs + dirs.map { "linux/$it" }) resource("$path/strings.xml").use {
            val nodes = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(it).getElementsByTagName("string")
            for (i in 0 until nodes.length) (nodes.item(i) as Element).let { e -> all["string/" + e.getAttribute("name")] = unescape(e.textContent) }
        }
        all
    }

    private fun unescape(s: String) = s.trim().removeSurrounding("\"").replace("\\n", "\n").replace("\\'", "'").replace("\\\"", "\"")
}

fun resource(path: String): InputStream = Context::class.java.getResourceAsStream("/$path") ?: throw IOException(path)

val LocalContext = staticCompositionLocalOf<Context> { error("brak Context") }

/** Ustawienia w pliku JSON tylko dla właściciela: jest tam też hasło aplikacji. Odczyt w Compose sam odświeża ekran. */
class Prefs(private val file: File) {
    private val values = mutableStateMapOf<String, Any>()

    init {
        if (file.exists()) try {
            JSONObject(file.readText()).let { o -> for (k in o.keySet()) values[k] = o[k] }
        } catch (_: org.json.JSONException) { } // uszkodzony plik = ustawienia domyślne
    }

    fun getString(key: String, default: String?) = values[key] as? String ?: default
    fun getBoolean(key: String, default: Boolean) = values[key] as? Boolean ?: default
    fun getLong(key: String, default: Long) = (values[key] as? Number)?.toLong() ?: default

    @Synchronized fun edit(@Suppress("UNUSED_PARAMETER") commit: Boolean = false, action: Prefs.() -> Unit) {
        action()
        val temp = Files.createTempFile(file.parentFile.toPath(), file.name, null) // createTempFile daje prawa 600
        Files.writeString(temp, JSONObject(values.toMap()).toString())
        Files.move(temp, file.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
    }

    private fun put(key: String, value: Any) = apply { values[key] = value }
    fun putString(key: String, value: String) = put(key, value)
    fun putBoolean(key: String, value: Boolean) = put(key, value)
    fun putLong(key: String, value: Long) = put(key, value)
    fun remove(key: String) { values.remove(key) }
    fun clear() = values.clear()
}

open class LruCache<K : Any, V : Any>(private val max: Int) {
    private val all = LinkedHashMap<K, V>(16, 0.75f, true)
    private var size = 0
    protected open fun sizeOf(key: K, value: V) = 1
    @Synchronized operator fun get(key: K): V? = all[key]
    @Synchronized fun put(key: K, value: V) {
        all.put(key, value)?.let { size -= sizeOf(key, it) }
        size += sizeOf(key, value)
        while (size > max) all.entries.iterator().let { i -> i.next().also { i.remove() } }.let { size -= sizeOf(it.key, it.value) }
    }
    @Synchronized fun evictAll() { all.clear(); size = 0 }
}

// --- zasoby i motyw ---

@Composable
fun stringResource(id: Int, vararg args: Any) = LocalContext.current.getString(id, *args)

@Composable
fun painterResource(id: Int): Painter {
    val path = R.names[id]
    if (path == "drawable/logo") return remember { BitmapPainter(Image.makeFromEncoded(resource("drawable-nodpi/logo.webp").readBytes()).toComposeImageBitmap()) }
    val density = LocalDensity.current
    return rememberVectorPainter(remember(id, density) { resource("$path.xml").use { loadXmlImageVector(InputSource(it), density) } })
}

fun font(res: Int, weight: Int, style: FontStyle = FontStyle.Normal) =
    Font(R.names[res] + ".ttf", FontWeight(weight), style, FontVariation.Settings(FontVariation.weight(weight)))

@Composable
fun isDark() = when (LocalContext.current.prefs("ui").getString("theme", "")) {
    "light" -> false
    "dark" -> true
    else -> isSystemInDarkMode()
}

/** Nic do zrobienia: [isDark] czyta ustawienie na bieżąco. */
@Composable
fun themeChanger(): () -> Unit = {}

// --- okno ---

/** Tylko z aktywnym oknem: notatka zostawiona otwarta w tle ma dostawać zmiany z telefonu, a nie robić konflikty. */
@Composable
fun WhileActive(key: Any?, effect: () -> () -> Unit) = LifecycleResumeEffect(key) {
    val stop = effect()
    onPauseOrDispose { stop() }
}

private val backs = mutableListOf<() -> Unit>()

/** Klawisz Esc w głównym oknie. */
fun goBack(): Boolean = backs.lastOrNull()?.let { it(); true } ?: false

@Composable
fun BackHandler(enabled: Boolean = true, back: () -> Unit) {
    val current by rememberUpdatedState(back)
    if (enabled) DisposableEffect(Unit) {
        val action = { current() }
        backs += action
        onDispose { backs -= action }
    }
}

@OptIn(ExperimentalFoundationApi::class)
fun Modifier.secondaryClick(action: () -> Unit) = onClick(matcher = PointerMatcher.mouse(PointerButton.Secondary), onClick = action)

// --- teksty ---

fun decodeUri(s: String): String = try { URLDecoder.decode(s.replace("+", "%2B"), Charsets.UTF_8) } catch (_: IllegalArgumentException) { s }

fun htmlToText(html: String): String {
    val out = StringBuilder()
    var gap = 0
    ParserDelegator().parse(html.reader(), object : HTMLEditorKit.ParserCallback() {
        fun tag(t: HTML.Tag) { if (t.breaksFlow()) gap = maxOf(gap, if (t == HTML.Tag.P || t.toString().matches(Regex("h\\d"))) 2 else 1) }
        override fun handleStartTag(t: HTML.Tag, a: MutableAttributeSet, pos: Int) = tag(t)
        override fun handleEndTag(t: HTML.Tag, pos: Int) = tag(t)
        override fun handleSimpleTag(t: HTML.Tag, a: MutableAttributeSet, pos: Int) = tag(t)
        override fun handleText(data: CharArray, pos: Int) {
            if (out.isNotEmpty()) repeat(gap) { out.append('\n') }
            gap = 0
            out.append(data)
        }
    }, true)
    return out.toString()
}

fun formatDay(@Suppress("UNUSED_PARAMETER") context: Context, date: LocalDate): String =
    DateTimeFormatter.ofLocalizedPattern(if (date.year == LocalDate.now().year) "MMMMd" else "yMMMMd").format(date)
fun formatTime(@Suppress("UNUSED_PARAMETER") context: Context, at: LocalDateTime): String =
    DateTimeFormatter.ofLocalizedPattern(if (at.year == LocalDate.now().year) "MMMEd" else "yMMMEd").format(at) + ", " + DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).format(at)

// --- pliki i zdjęcia ---

class Uri(val file: File)
typealias ImageSource = File
typealias Bitmap = ImageBitmap
class BadImage(cause: Exception) : IOException(cause)

val Bitmap.byteCount get() = width * height * 4
fun Bitmap.toImage() = this
fun imageSource(file: File): ImageSource = file

private fun readImage(source: ImageSource, max: Int, background: Int): Surface {
    val image = try { Image.makeFromEncoded(source.readBytes()) } catch (e: IllegalArgumentException) { throw BadImage(e) }
    val scale = minOf(1f, max / maxOf(image.width, image.height).toFloat())
    val w = (image.width * scale).toInt().coerceAtLeast(1)
    val h = (image.height * scale).toInt().coerceAtLeast(1)
    return Surface.makeRasterN32Premul(w, h).apply {
        canvas.clear(background)
        canvas.drawImageRect(image, Rect.makeWH(image.width.toFloat(), image.height.toFloat()), Rect.makeWH(w.toFloat(), h.toFloat()), SamplingMode.MITCHELL, null, true)
    }
}

fun decodeImage(source: ImageSource, max: Int): Bitmap = readImage(source, max, Color.TRANSPARENT).makeImageSnapshot().toComposeImageBitmap()

fun saveJpeg(source: Bitmap, file: File) {
    val image = Image.makeFromBitmap(source.asSkiaBitmap())
    val flat = Surface.makeRasterN32Premul(image.width, image.height)
    flat.canvas.clear(Color.WHITE)
    flat.canvas.drawImage(image, 0f, 0f)
    file.writeBytes(flat.makeImageSnapshot().encodeToData(EncodedImageFormat.JPEG, 85)!!.bytes)
}

class PicturePicker(val camera: (() -> Unit)?, val gallery: () -> Unit)

private fun chooseFiles(title: String, multiple: Boolean, vararg extensions: String): List<File> = FileDialog(Frame.getFrames().firstOrNull { it.isShowing }, title).run {
    isMultipleMode = multiple
    if (WINDOWS) file = extensions.joinToString(";") { "*.$it" } // Windows pomija filtr z następnej linii
    setFilenameFilter { _, name -> name.substringAfterLast('.').lowercase() in extensions }
    isVisible = true // czeka na wybór
    files.toList()
}

@Composable
fun rememberPicturePicker(attach: (List<Uri>) -> Unit): PicturePicker {
    val title = stringResource(R.string.add_photo)
    return PicturePicker(null) { attach(chooseFiles(title, true, "jpg", "jpeg", "png", "webp", "gif", "bmp").map(::Uri)) }
}

@Composable
fun rememberFilePicker(picked: (open: () -> InputStream) -> Unit): () -> Unit {
    val title = stringResource(R.string.choose_file)
    return { chooseFiles(title, false, "jex").firstOrNull()?.let { f -> picked { f.inputStream() } } }
}

// --- dyktowanie: tylko na Androidzie ---

@Composable
fun rememberVoice(@Suppress("UNUSED_PARAMETER") start: () -> Unit): (() -> Unit)? = null

@Composable
fun VoiceInput(@Suppress("UNUSED_PARAMETER") close: () -> Unit, @Suppress("UNUSED_PARAMETER") insert: suspend (String) -> Unit) {}

// --- przypomnienia ---

@Composable
fun NotificationWarning() =
    Text(stringResource(R.string.reminder_running), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun rememberTimePicker(pick: (LocalDateTime) -> Unit): (start: LocalDateTime) -> Unit {
    var start by remember { mutableStateOf<LocalDateTime?>(null) }
    var day by remember { mutableStateOf<LocalDate?>(null) }
    val from = start
    fun close() { start = null; day = null }
    val cancel = @Composable { TextButton(::close) { Text(stringResource(R.string.cancel)) } }
    if (from != null && day == null) {
        val state = rememberDatePickerState(from.toLocalDate().atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli())
        DatePickerDialog(::close, {
            TextButton({ day = Instant.ofEpochMilli(state.selectedDateMillis!!).atZone(ZoneOffset.UTC).toLocalDate() }, enabled = state.selectedDateMillis != null) {
                Text(stringResource(R.string.ok))
            }
        }, dismissButton = cancel) { DatePicker(state) }
    } else if (from != null) {
        val state = rememberTimePickerState(from.hour, from.minute, is24Hour = "a" !in DateTimeFormatterBuilder.getLocalizedDateTimePattern(null, FormatStyle.SHORT, java.time.chrono.IsoChronology.INSTANCE, Locale.getDefault()))
        AlertDialog(::close, { TextButton({ val at = day!!.atTime(state.hour, state.minute); close(); pick(at) }) { Text(stringResource(R.string.ok)) } },
            dismissButton = cancel, text = {
            val scheme = MaterialTheme.colorScheme
            MaterialTheme(scheme.copy(primaryContainer = scheme.secondaryContainer, onPrimaryContainer = scheme.onSecondaryContainer)) { TimeInput(state) }
        })
    }
    return { start = it }
}
