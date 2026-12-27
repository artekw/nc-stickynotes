package pl.karteczki

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "pl-w400dp-h800dp-xhdpi")
class UiTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()
    private val repo get() = ui.activity.repo

    /** Zrzuty lądują w app/build/screenshots. */
    private fun shot(name: String, view: View = ui.activity.window.decorView) {
        ui.waitForIdle()
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        ui.runOnUiThread { view.draw(Canvas(bitmap)) }
        File("build/screenshots").apply { mkdirs() }.resolve("$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun waitForNotes(check: (List<Note>) -> Boolean) = ui.waitUntil(5000) { repo.notes.value?.let(check) == true }

    @Test fun `nowa notatka, lista zadan, usuniecie i cofniecie`() {
        ui.onNodeWithContentDescription("Nowa notatka").performClick()
        ui.waitUntil(5000) { ui.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().size == 2 }
        ui.onNodeWithContentDescription("Tytuł").performTextInput("Zakupy")
        ui.onNodeWithContentDescription("Notatka").performTextInput("mleko\nchleb")
        ui.onNodeWithContentDescription("Lista zadań").performClick()
        ui.onNodeWithContentDescription("mleko").performClick()
        ui.onNodeWithText("chleb").performTextInput("a\nb") // wpis na początku: Enter dzieli pozycję
        ui.onNodeWithContentDescription("Kolor i tło").performClick()
        ui.onNodeWithContentDescription("Żółty").performClick()
        val sheet = (ui.onNodeWithContentDescription("Żółty").fetchSemanticsNode().root as ViewRootForTest).view
        shot("kolory", sheet.rootView)
        shot("edytor-lista")
        ui.onNodeWithContentDescription("Wstecz").performClick()
        waitForNotes { it.singleOrNull()?.color == "yellow" }
        val note = repo.notes.value!!.single()
        assertEquals("Zakupy", note.title)
        assertEquals("- [x] mleko\n- [ ] a\n- [ ] bchleb", note.content)

        ui.onNodeWithText("Zakupy").performClick()
        ui.waitUntil(5000) { ui.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().size > 2 }
        ui.onNodeWithContentDescription("Więcej").performClick()
        ui.onNodeWithText("Usuń").performClick()
        waitForNotes { it.isEmpty() }
        ui.onNodeWithText("Cofnij").performClick()
        waitForNotes { it.size == 1 }
        ui.onNodeWithText("Zakupy").assertIsDisplayed()
    }

    @Test fun ekrany() {
        listOf(
            Note(title = "Zakupy", content = "- [x] mleko\n- [ ] chleb\n- [ ] kawa **ziarnista**", color = "yellow", favorite = true, label = "Dom"),
            Note(title = "Wyjazd w góry", content = "## Plan\n- nocleg\n- *mapa* i `GPX`\n\nWięcej: [strona](https://example.com)", color = "travel", label = "Podróże"),
            Note(content = "Hasło do sieci gości jest na lodówce"),
            Note(title = "Pomysły", content = "> cytat na dziś\n\nNapisać **krótszy** tekst, ~~dłuższy~~ odpada", color = "waves"),
            Note(title = "Budżet", content = "- czynsz\n- jedzenie\n- **góry**: 900 zł\n\nCel: odłożyć 20%", color = "lines", favorite = true, label = "Pieniądze"),
            Note(title = "Książki", content = "1. Solaris\n2. Lalka\n3. Bieguni", color = "purple"),
        ).forEach(repo::save)
        waitForNotes { it.size == 6 }
        shot("lista")
        ui.onNodeWithText("Szukaj w notatkach").performTextInput("LODÓWCE")
        ui.onNodeWithText("Hasło do sieci gości jest na lodówce").assertIsDisplayed()
        ui.onNodeWithText("Pomysły").assertDoesNotExist()
        ui.onNodeWithContentDescription("Wyczyść").performClick()
        ui.onNodeWithText("Wyjazd w góry").performClick()
        ui.waitUntil(5000) { ui.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().size == 2 }
        shot("edytor")
        ui.onNodeWithContentDescription("Wstecz").performClick()
        ui.onNodeWithContentDescription("Menu").performClick()
        shot("menu")
    }

    @Test @Config(qualifiers = "+night") fun `ciemny motyw`() {
        for (c in COLORS + PATTERNS) repo.save(Note(title = c.name, content = "tekst", color = c.id))
        waitForNotes { it.size == (COLORS + PATTERNS).size }
        shot("ciemny")
    }
}
