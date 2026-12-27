package pl.karteczki

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.annotation.DrawableRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.edit
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.lazy.items
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.color.ColorProvider
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.semantics.contentDescription
import androidx.glance.semantics.semantics
import androidx.glance.text.FontFamily
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextDecoration
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import java.time.LocalDateTime

/** Co pokazuje dany widżet: "" (wszystkie), "pinned", "label:Dom" albo "note:<id>". */
object WidgetPrefs {
    private fun prefs(context: Context) = context.getSharedPreferences("widgets", Context.MODE_PRIVATE)
    fun get(context: Context, id: Int) = prefs(context).getString("$id", "")!!
    fun set(context: Context, id: Int, value: String) = prefs(context).edit { putString("$id", value) }
    fun remove(context: Context, ids: IntArray) = prefs(context).edit { ids.forEach { remove("$it") } }
}

suspend fun updateWidgets(context: Context) {
    NotesWidget().updateAll(context)
    NoteWidget().updateAll(context)
}

/** Karty notatek z przyciskami nowej notatki i nowej listy. */
class NotesWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val widget = GlanceAppWidgetManager(context).getAppWidgetId(id)
        provideContent {
            val notes by context.repo.notes.collectAsState()
            NotesContent(notes, WidgetPrefs.get(context, widget))
        }
    }
}

/** Jedna notatka; pozycje listy można odhaczać wprost na ekranie głównym. */
class NoteWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val widget = GlanceAppWidgetManager(context).getAppWidgetId(id)
        provideContent {
            val notes by context.repo.notes.collectAsState()
            val noteId = WidgetPrefs.get(context, widget).removePrefix("note:")
            NoteContent(notes?.find { it.id == noteId }, notes != null, widget)
        }
    }
}

abstract class Receiver : GlanceAppWidgetReceiver() {
    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        super.onDeleted(context, appWidgetIds)
        WidgetPrefs.remove(context, appWidgetIds)
    }
}

class NotesWidgetReceiver : Receiver() {
    override val glanceAppWidget = NotesWidget()
}

class NoteWidgetReceiver : Receiver() {
    override val glanceAppWidget = NoteWidget()
}

class ToggleItem : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        context.repo.toggleItem(parameters[NOTE] ?: return, parameters[INDEX] ?: return, parameters[RAW] ?: return)
        updateWidgets(context)
    }

    companion object {
        val NOTE = ActionParameters.Key<String>("note")
        val INDEX = ActionParameters.Key<Int>("index")
        val RAW = ActionParameters.Key<String>("raw")
    }
}

// --- wygląd ---

private fun day(pick: Tones.() -> Color, id: String): ColorProvider =
    ColorProvider(day = noteTones(id, false).pick(), night = noteTones(id, true).pick())

private val PAGE = ColorProvider(day = Light.background, night = Dark.background)
private val INK = ColorProvider(day = Light.onSurface, night = Dark.onSurface)
private val MUTED = ColorProvider(day = Light.onSurfaceVariant, night = Dark.onSurfaceVariant)
private val ACCENT = ColorProvider(day = Light.primary, night = Dark.primary)
private val BUTTON = ColorProvider(day = Light.inverseSurface, night = Dark.inverseSurface)
private val ON_BUTTON = ColorProvider(day = Light.inverseOnSurface, night = Dark.inverseOnSurface)

private fun style(color: ColorProvider, size: TextUnit = 14.sp, weight: FontWeight = FontWeight.Normal) = TextStyle(color, size, weight)

@Composable
private fun Icon(@DrawableRes res: Int, tint: ColorProvider, size: Dp, description: String? = null, modifier: GlanceModifier = GlanceModifier) =
    Image(ImageProvider(res), description, modifier.size(size), colorFilter = ColorFilter.tint(tint))

/** Dane w adresie, żeby systemowe PendingIntent dla różnych notatek się nie zlały. */
private fun openIntent(context: Context, action: String, id: String = "", label: String = "") =
    Intent(context, MainActivity::class.java).setAction(action).setData(Uri.fromParts("karteczki", "$action/$id/$label", null))
        .putExtra(MainActivity.OPEN, id).putExtra(MainActivity.LABEL, label)

@Composable
fun NotesContent(all: List<Note>?, filter: String) {
    val context = LocalContext.current
    val label = filter.removePrefix("label:").takeIf { it != filter }
    val notes = all.orEmpty().filter {
        !it.archived && when {
            label != null -> label in it.labels
            filter == "pinned" -> it.favorite
            else -> true
        }
    }.sortedByDescending { it.favorite }.take(30) // sortowanie stabilne; limit rozmiaru RemoteViews
    // ponytail: cornerRadius działa od Androida 12, na 9–11 rogi są proste
    Column(GlanceModifier.fillMaxSize().appWidgetBackground().cornerRadius(24.dp).background(PAGE).padding(12.dp, 10.dp, 12.dp, 0.dp)) {
        Row(GlanceModifier.fillMaxWidth().padding(start = 4.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                label ?: context.getString(if (filter == "pinned") R.string.pinned else R.string.notes),
                GlanceModifier.defaultWeight().clickable(actionStartActivity(openIntent(context, Intent.ACTION_MAIN))),
                TextStyle(INK, 22.sp, FontWeight.Bold, fontFamily = FontFamily.Serif), maxLines = 1,
            )
            Box(GlanceModifier.size(40.dp).clickable(actionStartActivity(openIntent(context, MainActivity.NEW_LIST, label = label.orEmpty()))), Alignment.Center) {
                Icon(R.drawable.ic_list_checks, INK, 20.dp, context.getString(R.string.new_list))
            }
            Spacer(GlanceModifier.width(6.dp))
            Box(GlanceModifier.size(40.dp).cornerRadius(20.dp).background(BUTTON)
                .clickable(actionStartActivity(openIntent(context, MainActivity.NEW, label = label.orEmpty()))), Alignment.Center) {
                Icon(R.drawable.ic_pencil_line, ON_BUTTON, 20.dp, context.getString(R.string.new_note))
            }
        }
        if (notes.isEmpty()) Box(GlanceModifier.fillMaxSize(), Alignment.Center) {
            if (all != null) Text(context.getString(R.string.no_notes), style = style(MUTED))
        } else {
            val columns = if (LocalSize.current.width >= 280.dp) 2 else 1
            // Wiersze zamiast LazyVerticalGrid, bo GridView ucina karty wyższe od sąsiednich.
            LazyColumn(GlanceModifier.fillMaxSize()) {
                items(notes.chunked(columns), { it[0].id.hashCode().toLong() }) { row ->
                    Row(GlanceModifier.fillMaxWidth()) {
                        for (note in row) Box(GlanceModifier.defaultWeight().padding(3.dp, 0.dp, 3.dp, 8.dp)) {
                            WidgetCard(note, openIntent(context, MainActivity.OPEN, note.id))
                        }
                        if (row.size < columns) Spacer(GlanceModifier.defaultWeight())
                    }
                }
            }
        }
    }
}

// Kolumna w Glance mieści najwyżej 10 elementów: tytuł + 6 linii + licznik + etykieta + przypomnienie.
@Composable
private fun WidgetCard(note: Note, open: Intent) {
    val muted = day({ muted }, note.color)
    val lines = widgetLines(note)
    val done = lines.count { it.checked == true }
    Column(GlanceModifier.fillMaxWidth().cornerRadius(16.dp).background(day({ bg }, note.color)).padding(12.dp, 10.dp).clickable(actionStartActivity(open))) {
        val title = note.cardTitle()
        if (title.isNotEmpty()) Text(title, style = style(INK, weight = FontWeight.Bold), maxLines = 2)
        for (l in lines.filter { it.checked != true }.take(6)) Row(GlanceModifier.padding(top = 3.dp), verticalAlignment = Alignment.CenterVertically) {
            if (l.checked != null) {
                Icon(R.drawable.ic_square, muted, 14.dp)
                Spacer(GlanceModifier.width(7.dp))
            }
            Text(l.text, style = style(INK, 13.sp), maxLines = if (l.checked != null) 1 else 3)
        }
        if (done > 0) Text(LocalContext.current.getString(R.string.done_count, done), GlanceModifier.padding(top = 3.dp), style(muted, 12.sp))
        if (note.labels.isNotEmpty()) Text(note.labels.joinToString("  ") { "# $it" }, GlanceModifier.padding(top = 5.dp), style(muted, 12.sp), maxLines = 1)
        ReminderLine(note, muted)
    }
}

@Composable
private fun ReminderLine(note: Note, color: ColorProvider) {
    val r = Reminder.parse(note.reminder)?.takeIf { it.next(LocalDateTime.now()) != null } ?: return
    Row(GlanceModifier.padding(top = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(if (r.repeat.isEmpty()) R.drawable.ic_bell else R.drawable.ic_repeat, color, 12.dp)
        Spacer(GlanceModifier.width(5.dp))
        Text(r.text(LocalContext.current), style = style(color, 12.sp), maxLines = 1)
    }
}

/** Tekst bez znaczników Markdown, bo widżety nie umieją formatować fragmentów. */
private fun widgetLines(note: Note) = toLines(note.content.replace(IMAGE, "").take(5000)).filter { it.text.isNotBlank() }
    .map { it.copy(text = markdown(it.text.take(300), false, Color.Unspecified, Color.Unspecified).text) }

@Composable
fun NoteContent(note: Note?, loaded: Boolean, widget: Int) {
    val context = LocalContext.current
    val id = note?.color.orEmpty()
    val muted = day({ muted }, id)
    val root = GlanceModifier.fillMaxSize().appWidgetBackground().cornerRadius(24.dp).background(day({ bg }, id))
    if (note == null) {
        val setup = Intent(context, WidgetSetupActivity::class.java).setData(Uri.fromParts("karteczki", "setup/$widget", null))
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widget)
        Box(root.padding(16.dp).clickable(actionStartActivity(setup)), Alignment.Center) {
            if (loaded) Text(context.getString(R.string.widget_unavailable), style = style(muted))
        }
        return
    }
    val open = actionStartActivity(openIntent(context, MainActivity.OPEN, note.id))
    val lines = toLines(note.content.take(MAX_WIDGET_TEXT)).withIndex().filter { it.value.text.replace(IMAGE, "").isNotBlank() }.take(100)
    Column(root.padding(16.dp, 14.dp, 16.dp, 0.dp)) {
        Text(note.title.ifEmpty { deriveTitle(note.content) }, GlanceModifier.fillMaxWidth().clickable(open), style(INK, 18.sp, FontWeight.Bold), maxLines = 2)
        ReminderLine(note, muted)
        Spacer(GlanceModifier.height(6.dp))
        LazyColumn(GlanceModifier.fillMaxSize()) {
            items(lines, { it.index.toLong() }) { (index, l) ->
                val text = markdown(l.text.replace(IMAGE, "").take(1000), false, Color.Unspecified, Color.Unspecified).text
                if (l.checked == null) Text(text, GlanceModifier.fillMaxWidth().padding(vertical = 3.dp).clickable(open), style(INK, 15.sp))
                else {
                    val toggle = actionRunCallback<ToggleItem>(actionParametersOf(ToggleItem.NOTE to note.id, ToggleItem.INDEX to index, ToggleItem.RAW to l.raw))
                    val indent = l.prefix.takeWhile { it == ' ' }.length.coerceAtMost(8) * 5
                    Row(
                        GlanceModifier.fillMaxWidth().padding(start = indent.dp, top = 9.dp, bottom = 9.dp).clickable(if (note.readonly) open else toggle)
                            .semantics { contentDescription = "$text, ${context.getString(if (l.checked) R.string.checked else R.string.unchecked)}" },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(if (l.checked) R.drawable.ic_square_check else R.drawable.ic_square, if (l.checked) ACCENT else muted, 20.dp)
                        Spacer(GlanceModifier.width(10.dp))
                        Text(text, style = if (l.checked) TextStyle(muted, 15.sp, textDecoration = TextDecoration.LineThrough) else style(INK, 15.sp))
                    }
                }
            }
        }
    }
}

private const val MAX_WIDGET_TEXT = 20_000
