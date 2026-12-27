package pl.karteczki

import android.app.Application
import android.appwidget.AppWidgetHostView
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View

import android.widget.TextView
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.core.view.descendants
import androidx.glance.appwidget.ExperimentalGlanceRemoteViewsApi
import androidx.glance.appwidget.GlanceRemoteViews
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@OptIn(ExperimentalGlanceRemoteViewsApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "pl-w400dp-h800dp-xhdpi", application = Application::class)
class WidgetTest {
    private val app = RuntimeEnvironment.getApplication()

    private fun render(name: String, w: Int, h: Int, content: @Composable () -> Unit): List<String> {
        val views = runBlocking { GlanceRemoteViews().compose(app, DpSize(w.dp, h.dp), content = content) }.remoteViews
        val parent = AppWidgetHostView(app) // listy działają tylko w nim
        parent.addView(views.apply(app, parent))
        repeat(3) {
            parent.measure(View.MeasureSpec.makeMeasureSpec(w * 2, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h * 2, View.MeasureSpec.EXACTLY))
            parent.layout(0, 0, w * 2, h * 2)
            Shadows.shadowOf(Looper.getMainLooper()).idle()
        }
        val bitmap = Bitmap.createBitmap(w * 2, h * 2, Bitmap.Config.ARGB_8888)
        parent.draw(Canvas(bitmap))
        File("build/screenshots").apply { mkdirs() }.resolve("$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return parent.descendants.filterIsInstance<TextView>().map { it.text.toString() }.toList()
    }

    private val notes = listOf(
        Note("a", "Zakupy", "- [x] mleko\n- [ ] chleb\n- [ ] kawa **ziarnista**", "yellow", "Dom", extra = listOf("Pilne")),
        Note("b", "Wyjazd w góry", "## Plan\n- nocleg\n- *mapa*", "travel", "Podróże", favorite = true, reminder = "2030-06-10T09:00 yearly"),
        Note("c", content = "Hasło do sieci gości jest na lodówce"),
        Note("d", "Stare", "x", archived = true),
    )

    @Test fun `widzet z kartami`() {
        val all = render("widget-notatki", 340, 300) { NotesContent(notes, "") }
        assertTrue("$all", all.containsAll(listOf("Notatki", "Zakupy", "chleb", "kawa ziarnista", "Zrobione: 1", "Wyjazd w góry", "# Dom  # Pilne")))
        assertTrue("$all", "Stare" !in all && all.indexOf("Wyjazd w góry") < all.indexOf("Zakupy"))
        val label = render("widget-etykieta", 180, 200) { NotesContent(notes, "label:Dom") }
        assertTrue("$label", "Dom" in label && "Zakupy" in label && "Wyjazd w góry" !in label)
        assertTrue("Zakupy" in render("widget-pilne", 180, 200) { NotesContent(notes, "label:Pilne") })
        assertTrue("Brak notatek" in render("widget-pusty", 180, 200) { NotesContent(emptyList(), "pinned") })
    }

    @Test @Config(qualifiers = "en-w400dp-h800dp-xhdpi") fun `widzety po angielsku`() {
        val english = listOf(
            Note("a", "Shopping", "- [x] milk\n- [ ] bread\n- [ ] coffee, **whole bean**", "yellow", "Home", extra = listOf("Urgent")),
            Note("b", "Mountain trip", "## Plan\n- a place to stay\n- *map*", "travel", "Travel", favorite = true, reminder = "2030-06-10T09:00 yearly"),
            Note("c", content = "The guest Wi-Fi password is on the fridge"),
        )
        val all = render("en-widget-notatki", 340, 300) { NotesContent(english, "") }
        assertTrue("$all", "Notes" in all && "Done: 1" in all)
        render("en-widget-notatka", 200, 220) { NoteContent(english[0], true, 1) }
        assertTrue(render("en-widget-brak", 200, 120) { NoteContent(null, true, 1) }.single().startsWith("Note unavailable"))
    }

    @Test fun `widzet z jedna notatka`() {
        val one = render("widget-notatka", 200, 220) { NoteContent(notes[0], true, 1) }
        assertTrue("$one", one.containsAll(listOf("Zakupy", "mleko", "chleb", "kawa ziarnista")))
        assertTrue(render("widget-brak", 200, 120) { NoteContent(null, true, 1) }.single().startsWith("Notatka niedostępna"))
    }

    @Test fun `odhaczenie z widzetu`() {
        Repo(app).use { repo ->
            runBlocking {
                repo.save(notes[0]).join()
                repo.toggleItem("a", 1, "- [ ] chleb")
                repo.toggleItem("a", 0, "- [ ] mleko") // widżet sprzed zmiany: nic nie rób
                val n = repo.open("a")!!
                assertEquals("- [x] mleko\n- [x] chleb\n- [ ] kawa **ziarnista**", n.content)
                assertTrue(n.dirty > 0)
            }
        }
    }
}
