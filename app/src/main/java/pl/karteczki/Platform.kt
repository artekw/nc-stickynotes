package pl.karteczki

import android.Manifest
import android.app.DatePickerDialog
import android.app.NotificationManager
import android.app.TimePickerDialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.SharedPreferences
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.os.Build
import android.provider.Settings
import android.text.format.DateFormat
import android.text.format.DateUtils
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.core.content.edit
import androidx.core.database.sqlite.transaction
import androidx.core.net.toUri
import androidx.core.text.HtmlCompat
import androidx.lifecycle.compose.LifecycleStartEffect
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

// Wszystko, co wspólny kod bierze z Androida. Te same nazwy dla Linuksa są w desktop/src/main/kotlin/pl/karteczki.

const val PLATFORM = "Android"
const val DESKTOP = false
val CARD_WIDTH = 150.dp

typealias Context = android.content.Context
typealias Uri = android.net.Uri
typealias Bitmap = android.graphics.Bitmap
typealias LruCache<K, V> = android.util.LruCache<K, V>
typealias Cursor = android.database.Cursor
typealias SQLiteDatabase = android.database.sqlite.SQLiteDatabase
typealias SQLiteOpenHelper = android.database.sqlite.SQLiteOpenHelper
typealias ImageSource = ImageDecoder.Source
typealias BadImage = ImageDecoder.DecodeException

fun Context.prefs(name: String): SharedPreferences = getSharedPreferences(name, android.content.Context.MODE_PRIVATE)
inline fun SharedPreferences.edit(commit: Boolean = false, action: SharedPreferences.Editor.() -> Unit) = edit(commit = commit, action = action)
inline fun <T> SQLiteDatabase.transaction(body: SQLiteDatabase.() -> T): T = transaction(exclusive = true, body = body)
val Context.versionName get() = packageManager.getPackageInfo(packageName, 0).versionName.orEmpty()

@Composable @ReadOnlyComposable
fun stringResource(@StringRes id: Int, vararg args: Any) = androidx.compose.ui.res.stringResource(id, *args)
@Composable
fun painterResource(@DrawableRes id: Int) = androidx.compose.ui.res.painterResource(id)
val LocalContext get() = androidx.compose.ui.platform.LocalContext

@OptIn(ExperimentalTextApi::class)
fun font(res: Int, weight: Int, style: FontStyle = FontStyle.Normal) =
    Font(res, FontWeight(weight), style, variationSettings = FontVariation.Settings(FontVariation.weight(weight)))

@Composable @ReadOnlyComposable
fun isDark() = isSystemInDarkTheme()

@Composable
fun themeChanger(): () -> Unit = LocalActivity.current.let { { it?.recreate() } }

/** Motyw z ustawień podmieniamy w konfiguracji okna, więc obejmuje też paski systemowe i wybór daty. */
abstract class ThemedActivity : ComponentActivity() {
    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        val night = when (base.getSharedPreferences("ui", Context.MODE_PRIVATE).getString("theme", "")) {
            "light" -> Configuration.UI_MODE_NIGHT_NO
            "dark" -> Configuration.UI_MODE_NIGHT_YES
            else -> return
        }
        applyOverrideConfiguration(Configuration().apply {
            fontScale = 0f // 0 = bez zmiany; inaczej zniknąłby rozmiar czcionki z ustawień telefonu
            uiMode = night
        })
    }
}

/** Działa, gdy okno jest widoczne; [effect] zwraca sprzątanie. */
@Composable
fun WhileActive(key: Any?, effect: () -> () -> Unit) = LifecycleStartEffect(key) {
    val stop = effect()
    onStopOrDispose { stop() }
}

@Composable
fun BackHandler(enabled: Boolean = true, back: () -> Unit) = androidx.activity.compose.BackHandler(enabled, back)

fun Modifier.secondaryClick(@Suppress("UNUSED_PARAMETER") action: () -> Unit) = this

fun Context.toast(@StringRes text: Int) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()

fun Context.openUrl(url: String) = try {
    startActivity(Intent(Intent.ACTION_VIEW, url.toUri()))
} catch (_: ActivityNotFoundException) {
    toast(R.string.no_browser)
}

fun Context.share(title: String, text: String) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain")
        .putExtra(Intent.EXTRA_SUBJECT, title)
        .putExtra(Intent.EXTRA_TEXT, text.take(100_000)) // limit Bindera
    startActivity(Intent.createChooser(send, null))
}

fun decodeUri(s: String): String = android.net.Uri.decode(s)
fun htmlToText(html: String) = HtmlCompat.fromHtml(html, HtmlCompat.FROM_HTML_MODE_LEGACY).toString()

private fun millis(at: LocalDateTime) = at.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
fun formatDay(context: Context, date: LocalDate): String = DateUtils.formatDateTime(context, millis(date.atTime(12, 0)), DateUtils.FORMAT_SHOW_DATE)
fun formatTime(context: Context, at: LocalDateTime): String = DateUtils.formatDateTime(
    context, millis(at), DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_ALL,
)

// --- zdjęcia ---

fun imageSource(file: File): ImageSource = ImageDecoder.createSource(file)

fun Context.imageSource(uri: Uri): ImageSource {
    if (uri.scheme != "content") throw IOException("Niedozwolony adres") // file:// mógłby wskazać nasze prywatne pliki
    return ImageDecoder.createSource(contentResolver, uri)
}

fun decodeImage(source: ImageSource, max: Int): Bitmap = ImageDecoder.decodeBitmap(source) { d, info, _ ->
    d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
    val side = maxOf(info.size.width, info.size.height)
    if (side > max) d.setTargetSize((info.size.width * max / side).coerceAtLeast(1), (info.size.height * max / side).coerceAtLeast(1))
}

fun saveJpeg(source: Bitmap, file: File) {
    val flat = android.graphics.Bitmap.createBitmap(source.width, source.height, android.graphics.Bitmap.Config.ARGB_8888)
    Canvas(flat).apply { drawColor(Color.WHITE) }.drawBitmap(source, 0f, 0f, null)
    file.outputStream().use { flat.compress(android.graphics.Bitmap.CompressFormat.JPEG, 85, it) }
}

fun Bitmap.toImage() = asImageBitmap()

/** [camera] == null: tylko wybór pliku, bez menu. */
class PicturePicker(val camera: (() -> Unit)?, val gallery: () -> Unit)

@Composable
fun rememberPicturePicker(attach: (List<Uri>) -> Unit): PicturePicker {
    val context = LocalContext.current
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(20), attach)
    var photo by rememberSaveable { mutableStateOf<Uri?>(null) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok -> if (ok) attach(listOfNotNull(photo)) }
    return PicturePicker({
        val file = File(context.cacheDir, "camera").apply { mkdirs() }.resolve("photo.jpg")
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        photo = uri
        try {
            camera.launch(uri)
        } catch (_: ActivityNotFoundException) {
            context.toast(R.string.no_camera)
        }
    }, { gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) })
}

@Composable
fun rememberFilePicker(picked: (open: () -> InputStream) -> Unit): () -> Unit {
    val context = LocalContext.current.applicationContext
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) picked { context.contentResolver.openInputStream(uri) ?: throw IOException(context.getString(R.string.cannot_open_file)) }
    }
    return { picker.launch(arrayOf("*/*")) } // .jex nie ma własnego typu MIME
}

// --- dyktowanie ---

/** null = na tym urządzeniu nie ma dyktowania. */
@Composable
fun rememberVoice(start: () -> Unit): (() -> Unit)? {
    val context = LocalContext.current
    val microphone = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) start() else context.toast(R.string.voice_no_permission)
    }
    return {
        if (Build.VERSION.SDK_INT < 31) context.toast(R.string.voice_old_android)
        else microphone.launch(Manifest.permission.RECORD_AUDIO)
    }
}

@Composable
fun VoiceInput(close: () -> Unit, insert: suspend (String) -> Unit) {
    if (Build.VERSION.SDK_INT >= 31) VoiceDialog(close, insert)
}

// --- przypomnienia ---

/** Prosi o zgodę na powiadomienia, a bez niej ostrzega. */
@Composable
fun NotificationWarning() {
    val context = LocalContext.current
    val manager = remember { context.getSystemService(NotificationManager::class.java) }
    var allowed by remember { mutableStateOf(manager.areNotificationsEnabled()) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed = manager.areNotificationsEnabled() }
    LaunchedEffect(Unit) { if (!allowed && Build.VERSION.SDK_INT >= 33) permission.launch(Manifest.permission.POST_NOTIFICATIONS) }
    if (!allowed) {
        Text(stringResource(R.string.notifications_off), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
        TextButton({
            context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
        }) { Text(stringResource(R.string.notification_settings)) }
    }
}

@Composable
fun rememberTimePicker(pick: (LocalDateTime) -> Unit): (start: LocalDateTime) -> Unit {
    val context = LocalContext.current
    return { start ->
        DatePickerDialog(context, { _, y, m, d ->
            TimePickerDialog(context, { _, h, min -> pick(LocalDateTime.of(y, m + 1, d, h, min)) }, start.hour, start.minute, DateFormat.is24HourFormat(context)).show()
        }, start.year, start.monthValue - 1, start.dayOfMonth).show()
    }
}
