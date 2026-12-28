package pl.karteczki

import android.Manifest
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.os.Looper
import android.view.View
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextInputSelection
import androidx.compose.ui.text.TextRange
import androidx.test.platform.app.InstrumentationRegistry
import androidx.core.view.WindowCompat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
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
    private fun shot(name: String, view: View = ui.activity.window.decorView, wait: Boolean = true) {
        if (wait) ui.waitForIdle()
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        ui.runOnUiThread { view.draw(Canvas(bitmap)) }
        File("build/screenshots").apply { mkdirs() }.resolve("$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun pump(frames: Int = 60) = repeat(frames) {
        ui.mainClock.advanceTimeByFrame()
        repeat(30) { Shadows.shadowOf(Looper.getMainLooper()).runOneTask() }
    }

    private fun waitForNotes(check: (List<Note>) -> Boolean) = ui.waitUntil(5000) { repo.notes.value?.let(check) == true }

    @Test fun `komunikat o blokadzie ma przycisk, inne bledy nie`() {
        val e = LockedError("V-Dipole Hub", 1)
        repo.error.value = errorText(ui.activity, e)
        ui.onNodeWithText("Odblokuj").assertDoesNotExist()
        repo.locked.value = e
        ui.onNodeWithText("Odblokuj").assertExists()
        shot("blokada")
    }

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

    @Test fun `bez rozpoznawania mowy okno nagrywania mowi dlaczego i sie zamyka`() {
        Shadows.shadowOf(ui.activity.application).grantPermissions(Manifest.permission.RECORD_AUDIO)
        ui.onNodeWithContentDescription("Nowa notatka").performClick()
        ui.waitUntil(5000) { ui.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().size == 2 }
        ui.onNodeWithContentDescription("Nagraj i zamień na tekst").performClick()
        ui.waitUntil(10_000) { ui.onAllNodes(hasText("niedostępne", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        shot("nagrywanie", (ui.onNodeWithText("Zamknij").fetchSemanticsNode().root as ViewRootForTest).view.rootView)
        ui.onNodeWithText("Zamknij").performClick()
        ui.onNodeWithText("Zamknij").assertDoesNotExist()
        shot("edytor-mikrofon")
    }

    @Test fun `pasek formatowania`() {
        repo.save(Note(title = "Plan", content = "mleko"))
        waitForNotes { it.size == 1 }
        ui.onNodeWithText("Plan").performClick()
        ui.waitUntil(5000) { ui.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().size == 2 }
        ui.onNodeWithContentDescription("Pogrubienie").assertDoesNotExist()
        val body = ui.onNodeWithContentDescription("Notatka")
        body.performClick()
        body.performTextInputSelection(TextRange(0, 5))
        ui.onNodeWithContentDescription("Pogrubienie").performClick()
        ui.onNodeWithText("**mleko**").assertIsDisplayed()
        shot("pasek")
        ui.onNodeWithContentDescription("Cofnij zmianę").performClick()
        ui.onNodeWithText("mleko").assertIsDisplayed()
        ui.onNodeWithContentDescription("Ponów zmianę").performClick()
        ui.onNodeWithContentDescription("Pole wyboru").performClick()
        ui.onNodeWithText("**mleko**").performTextInput(" 2%") // kursor na końcu
        ui.onNodeWithContentDescription("Zwiększ wcięcie").performScrollTo().performClick()
        shot("pasek-lista")
        ui.onNodeWithContentDescription("Wstecz").performClick()
        ui.waitForIdle()
        Thread.sleep(500) // zapis w tle
        assertEquals("  - [ ] **mleko** 2%", repo.notes.value!!.single().content)
    }

    @Test fun `nowa lista z widzetu`() {
        ui.activityRule.scenario.onActivity {
            it.startActivity(Intent(it, MainActivity::class.java).setAction(MainActivity.NEW_LIST).putExtra(MainActivity.LABEL, "Dom"))
            InstrumentationRegistry.getInstrumentation().callActivityOnNewIntent(it, Shadows.shadowOf(it).nextStartedActivity)
        }
        ui.waitUntil(5000) { ui.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().size == 2 }
        ui.onAllNodes(hasSetTextAction())[1].performTextInput("jajka")
        ui.onNodeWithContentDescription("Wstecz").performClick()
        waitForNotes { l -> l.singleOrNull()?.let { it.content == "- [ ] jajka" && it.label == "Dom" } == true }
    }

    @Test fun `wybor motywu`() {
        fun night() = ui.activity.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        val scale = ui.activity.resources.configuration.fontScale
        ui.onNodeWithContentDescription("Menu").performClick()
        ui.onNodeWithText("Ustawienia").performScrollTo().performClick()
        ui.onNodeWithText("Ciemny").performClick()
        ui.waitForIdle()
        assertEquals(Configuration.UI_MODE_NIGHT_YES, night())
        assertEquals(scale, ui.activity.resources.configuration.fontScale)
        ui.onNodeWithText("Karteczki, wersja 1.", substring = true).assertIsDisplayed()
        shot("motyw", (ui.onNodeWithText("Ciemny").fetchSemanticsNode().root as ViewRootForTest).view.rootView)
        ui.onNodeWithText("Jak w telefonie").performClick()
        ui.waitForIdle()
        assertEquals(Configuration.UI_MODE_NIGHT_NO, night())
    }

    @Test @Config(qualifiers = "+night") fun `jasny mimo ciemnego telefonu`() {
        ui.onNodeWithContentDescription("Menu").performClick()
        ui.onNodeWithText("Ustawienia").performScrollTo().performClick()
        ui.onNodeWithText("Jasny").performClick()
        shot("motyw-jasny", (ui.onNodeWithText("Jasny").fetchSemanticsNode().root as ViewRootForTest).view.rootView)
        assertTrue(WindowCompat.getInsetsController(ui.activity.window, ui.activity.window.decorView).isAppearanceLightStatusBars)
        assertEquals(Configuration.UI_MODE_NIGHT_NO, ui.activity.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK)
    }

    @Test fun `import z Joplina`() {
        ui.onNodeWithContentDescription("Menu").performClick()
        ui.onNodeWithText("Ustawienia").performScrollTo().performClick()
        ui.onNodeWithText("Importuj z Joplin").performScrollTo().performClick()
        ui.onNodeWithText("Motyw", ignoreCase = true).assertDoesNotExist()
        shot("import", (ui.onNodeWithText("Wybierz plik").fetchSemanticsNode().root as ViewRootForTest).view.rootView)
        ui.onNodeWithText("Anuluj").performClick()
        repo.startImport(File.createTempFile("res", "")) { UiTest::class.java.getResourceAsStream("/joplin.jex")!! }
        ui.waitUntil(5000) { repo.importing.value?.running == false }
        ui.onNodeWithText("Zaimportowane notatki: 3", substring = true).assertIsDisplayed()
        shot("import-wynik", (ui.onNodeWithText("OK").fetchSemanticsNode().root as ViewRootForTest).view.rootView)
        ui.onNodeWithText("OK").performClick()
        ui.onNodeWithText("Szarlotka").assertIsDisplayed()
        ui.onNodeWithText("Oddaj książkę").assertIsDisplayed()
        shot("po-imporcie")
    }

    @Test fun `lista zadan - przeciaganie i odhaczone`() {
        repo.save(Note(title = "Zakupy", content = "- [ ] mleko\n- [ ] chleb\n  - [ ] razowy\n- [ ] kawa\n- [x] ser"))
        waitForNotes { it.size == 1 }
        ui.onNodeWithText("Zakupy").performClick()
        ui.waitUntil(5000) { ui.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().size == 6 }
        fun top(t: String) = ui.onNodeWithContentDescription(t).fetchSemanticsNode().positionInRoot.y
        fun drag(t: String, rows: Float, release: Boolean = true) = ui.onNodeWithContentDescription("Przeciągnij: $t").performTouchInput {
            down(center)
            repeat(20) { moveBy(Offset(0f, rows * 88 / 20)) }
            if (release) up()
        }
        drag("chleb", 1.4f)
        ui.waitForIdle()
        assertTrue(top("mleko") < top("kawa") && top("kawa") < top("chleb") && top("chleb") < top("razowy") && top("razowy") < top("ser"))
        ui.onNodeWithContentDescription("mleko").performClick()
        ui.waitForIdle()
        assertTrue(top("kawa") < top("chleb") && top("razowy") < top("mleko") && top("mleko") < top("ser"))
        ui.mainClock.autoAdvance = false
        drag("chleb", -0.45f, release = false)
        pump()
        shot("przeciaganie")
        ui.onNodeWithContentDescription("Przeciągnij: chleb").performTouchInput { up() }
        ui.mainClock.autoAdvance = true
        ui.waitForIdle()
        ui.onNodeWithContentDescription("Więcej").performClick()
        ui.onNodeWithText("Usuń odhaczone").performClick()
        ui.waitForIdle()
        ui.onNodeWithContentDescription("mleko").assertDoesNotExist()
        ui.onNodeWithText("Cofnij").performClick()
        ui.waitForIdle()
        ui.onNodeWithContentDescription("mleko").assertIsDisplayed()
        shot("odhaczone")
        ui.onNodeWithContentDescription("Wstecz").performClick()
        waitForNotes { it.single().content == "- [x] mleko\n- [ ] kawa\n- [ ] chleb\n  - [ ] razowy\n- [x] ser" }
    }

    @Test fun `przeciaganie do krawedzi przewija dluga liste`() {
        repo.save(Note(title = "Długa", content = (1..40).joinToString("\n") { "- [ ] p$it" }))
        waitForNotes { it.size == 1 }
        ui.onNodeWithText("Długa").performClick()
        ui.waitUntil(5000) { ui.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().size > 8 }
        ui.mainClock.autoAdvance = false
        val handle = ui.onNodeWithContentDescription("Przeciągnij: p2")
        handle.performTouchInput { down(center); repeat(20) { moveBy(Offset(0f, 55f)) } }
        pump(400)
        shot("przewijanie")
        handle.performTouchInput { up() }
        pump()
        ui.mainClock.autoAdvance = true
        ui.onNodeWithContentDescription("Wstecz").performClick()
        waitForNotes { l -> l.single().content == ((1..40) - 2 + 2).joinToString("\n") { "- [ ] p$it" } }
    }

    @Test fun `zaznaczanie i sortowanie`() {
        for ((i, t) in listOf("Banan", "Ananas", "Cytryna").withIndex()) repo.save(Note(title = t, content = "x", modified = 100L + i))
        repo.save(Note(title = "Cudza", content = "x", modified = 1))
        waitForNotes { it.size == 4 }
        fun top(t: String) = ui.onNodeWithText(t).fetchSemanticsNode().positionInRoot.let { it.y * 10 + it.x }
        assertTrue(top("Cytryna") < top("Ananas") && top("Ananas") < top("Banan"))
        ui.onNodeWithContentDescription("Sortowanie").performClick()
        ui.onNodeWithText("Tytuł A–Z").performClick()
        ui.waitForIdle()
        assertTrue(top("Ananas") < top("Banan") && top("Banan") < top("Cudza") && top("Cudza") < top("Cytryna"))

        ui.onNodeWithText("Banan").performTouchInput { longClick() }
        ui.onNodeWithText("Cytryna").performClick()
        ui.onNodeWithContentDescription("Zaznaczone: 2").assertIsDisplayed()
        shot("zaznaczanie")
        ui.onNodeWithText("Cytryna").performClick()
        ui.onNodeWithContentDescription("Zaznaczone: 1").assertIsDisplayed()
        ui.onNodeWithContentDescription("Zaznacz wszystkie").performClick()
        ui.onNodeWithContentDescription("Przypnij").performClick()
        waitForNotes { l -> l.all { it.favorite } }
        ui.onNodeWithContentDescription("Zaznaczone: 4").assertDoesNotExist()

        ui.onNodeWithText("Ananas").performTouchInput { longClick() }
        ui.onNodeWithText("Banan").performClick()
        // Przy tym oknie automatyczne waitForIdle nigdy się nie kończy, choć aplikacja nic już nie przelicza.
        ui.mainClock.autoAdvance = false
        ui.onNodeWithContentDescription("Etykiety").performClick()
        pump()
        ui.onNodeWithText("Nowa etykieta").performTextInput("Owoce")
        pump()
        var changes = 0
        val observer = Snapshot.registerApplyObserver { _, _ -> changes++ }
        pump(20)
        observer.dispose()
        assertTrue("okno w kółko się przelicza: $changes", changes < 5) // najwyżej miganie kursora
        ui.onNodeWithText("Zapisz").performClick()
        pump()
        ui.mainClock.autoAdvance = true
        waitForNotes { l -> l.filter { it.label == "Owoce" }.map { it.title }.toSet() == setOf("Ananas", "Banan") }

        ui.onNodeWithText("Ananas").performTouchInput { longClick() }
        ui.onNodeWithText("Banan").performClick()
        ui.onNodeWithContentDescription("Usuń").performClick()
        waitForNotes { it.size == 2 }
        ui.onNodeWithText("Usunięto: 2").assertIsDisplayed()
        ui.onNodeWithText("Cofnij").performClick()
        waitForNotes { l -> l.size == 4 && l.count { it.label == "Owoce" } == 2 }
        shot("sortowanie")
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
        val picture = repo.images.newLocal()
        val photo = Bitmap.createBitmap(900, 600, Bitmap.Config.ARGB_8888)
        Canvas(photo).apply {
            drawColor(0xFF8EC5E8.toInt())
            drawCircle(700f, 150f, 70f, Paint().apply { color = 0xFFFFE08A.toInt() })
            drawPath(Path().apply { moveTo(0f, 600f); lineTo(300f, 200f); lineTo(520f, 480f); lineTo(650f, 330f); lineTo(900f, 600f); close() }, Paint().apply { color = 0xFF4C6B5A.toInt() })
        }
        repo.images.file(picture).outputStream().use { photo.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        repo.save(Note(title = "Tatry", content = "Szlak przez przełęcz\n\n- [ ] kije" + addImage(addImage("", picture), repo.images.newLocal()),
            color = "blue", label = "Podróże", reminder = "2030-06-10T09:00 yearly"))
        waitForNotes { it.size == 7 }
        ui.waitForIdle()
        Thread.sleep(700) // wczytanie zdjęcia
        shot("lista")
        ui.onNodeWithText("Szukaj w notatkach").performTextInput("LODÓWCE")
        ui.onNodeWithText("Hasło do sieci gości jest na lodówce").assertIsDisplayed()
        ui.onNodeWithText("Pomysły").assertDoesNotExist()
        ui.onNodeWithContentDescription("Wyczyść").performClick()
        ui.onNodeWithText("Wyjazd w góry").performClick()
        ui.waitUntil(5000) { ui.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().size == 2 }
        ui.onNodeWithText("Plan\n• nocleg\n• mapa i GPX\n\nWięcej: strona").assertIsDisplayed()
        shot("edytor")
        ui.onNodeWithContentDescription("Notatka").performClick()
        ui.onNodeWithContentDescription("Notatka").performTextInputSelection(TextRange(20))
        ui.onNodeWithText("Plan\n• nocleg\n- *mapa* i `GPX`\n\nWięcej: strona").assertIsDisplayed()
        shot("edytor-kursor")
        ui.onNodeWithContentDescription("Wstecz").performClick()
        ui.onNodeWithContentDescription("Menu").performClick()
        shot("menu")
        ui.onNodeWithText("Archiwum").performClick()
        ui.onNodeWithContentDescription("Menu").performClick()
        ui.onNodeWithText("Notatki").performClick()
        ui.onNodeWithText("Tatry").performClick()
        ui.waitUntil(5000) { ui.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().size > 2 }
        Thread.sleep(700)
        shot("zdjecia")
        ui.onNodeWithContentDescription("Przypomnienie").performClick()
        shot("przypomnienie", (ui.onNodeWithText("Jutro rano").fetchSemanticsNode().root as ViewRootForTest).view.rootView)
        ui.onNodeWithText("Jutro rano").performClick()
        ui.onNodeWithContentDescription("Wstecz").performClick()
        waitForNotes { l -> l.any { it.title == "Tatry" && it.reminder.endsWith("T09:00 yearly") && !it.reminder.startsWith("2030") } }
    }

    @Test fun `kilka etykiet`() {
        repo.save(Note(title = "Lista", content = "x", label = "Dom"))
        repo.save(Note(title = "Raport", content = "y", label = "Praca", extra = listOf("Pilne")))
        waitForNotes { it.size == 2 }
        fun labels(t: String) = repo.notes.value!!.single { it.title == t }.labels
        // Okno z polem tekstowym nie kończy automatycznego waitForIdle, jak w teście zaznaczania.
        fun dialog(open: () -> Unit, inside: () -> Unit) {
            ui.mainClock.autoAdvance = false
            open()
            pump()
            inside()
            pump()
            ui.onNodeWithText("Zapisz").performClick()
            pump()
            ui.mainClock.autoAdvance = true
        }
        fun row(l: String) = ui.onNode(isToggleable() and hasText(l))

        ui.onNodeWithText("Lista").performClick()
        ui.waitUntil(5000) { ui.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().size == 2 }
        dialog({ ui.onNodeWithText("Dodaj etykietę").performClick() }) {
            row("Dom").assertIsOn()
            row("Pilne").performClick()
            pump()
            ui.onNodeWithText("Nowa etykieta").performTextInput("Zakupy")
            pump()
            shot("etykiety", (row("Pilne").fetchSemanticsNode().root as ViewRootForTest).view.rootView, wait = false)
        }
        shot("edytor-etykiety")
        ui.onNodeWithContentDescription("Wstecz").performClick()
        waitForNotes { labels("Lista") == listOf("Dom", "Pilne", "Zakupy") }

        ui.onNodeWithText("Lista").performTouchInput { longClick() }
        ui.onNodeWithText("Raport").performClick()
        dialog({ ui.onNodeWithContentDescription("Etykiety").performClick() }) {
            row("Pilne").assertIsOn()
            row("Dom").assert(SemanticsMatcher.expectValue(SemanticsProperties.ToggleableState, ToggleableState.Indeterminate))
            row("Pilne").performClick()
            pump()
        }
        waitForNotes { labels("Lista") == listOf("Dom", "Zakupy") && labels("Raport") == listOf("Praca") }
        ui.onNodeWithText("Cofnij").performClick()
        waitForNotes { labels("Lista") == listOf("Dom", "Pilne", "Zakupy") && labels("Raport") == listOf("Praca", "Pilne") }

        shot("karty-etykiety")
        ui.onNodeWithContentDescription("Menu").performClick()
        ui.onNode(hasText("Zakupy") and hasClickAction() and isSelectable()).performClick()
        ui.waitForIdle()
        ui.onNodeWithText("Lista").assertIsDisplayed()
        ui.onNodeWithText("Raport").assertDoesNotExist()
    }

    @Test @Config(qualifiers = "+night") fun `ciemny motyw`() {
        for (c in COLORS + PATTERNS) repo.save(Note(title = ui.activity.getString(c.name), content = "tekst", color = c.id))
        waitForNotes { it.size == (COLORS + PATTERNS).size }
        shot("ciemny")
    }

    @Test @Config(qualifiers = "en-w400dp-h800dp-xhdpi") fun `wersja angielska`() {
        listOf(
            Note(title = "Shopping", content = "- [x] milk\n- [ ] bread\n- [ ] coffee, **whole bean**", color = "yellow", favorite = true, label = "Home"),
            Note(title = "Mountain trip", content = "## Plan\n- a place to stay\n- *map* and `GPX`\n\nMore: [website](https://example.com)", color = "travel", label = "Travel"),
            Note(content = "The guest Wi-Fi password is on the fridge"),
            Note(title = "Ideas", content = "> quote of the day\n\nWrite a **shorter** text, the ~~longer~~ one is out", color = "waves"),
            Note(title = "Budget", content = "- rent\n- food\n- **trip**: 900\n\nGoal: save 20%", color = "lines", favorite = true, label = "Money"),
            Note(title = "Old", content = "x", archived = true),
        ).forEach(repo::save)
        waitForNotes { it.size == 6 }
        shot("en-lista")
        fun noPolish() = ui.onAllNodes(SemanticsMatcher("polski tekst") { n ->
            (n.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } + n.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty())
                .any { t -> t.any { it in "ąćęłńóśźżĄĆĘŁŃÓŚŹŻ" } }
        }).assertCountEquals(0)
        noPolish()
        ui.onNodeWithContentDescription("Menu").performClick()
        ui.onNodeWithText("StickyNotes").assertIsDisplayed()
        shot("en-menu")
        ui.onNodeWithText("Archive").performClick()
        ui.onNodeWithText("Old").assertIsDisplayed()
        ui.onNodeWithContentDescription("Menu").performClick()
        ui.onNodeWithText("Settings").performScrollTo().performClick()
        ui.onNodeWithText("StickyNotes, version 1.", substring = true).assertIsDisplayed()
        noPolish()
        shot("en-ustawienia", (ui.onNodeWithText("Dark").fetchSemanticsNode().root as ViewRootForTest).view.rootView)
        ui.onNodeWithText("Import from Joplin").performScrollTo().performClick()
        noPolish()
        ui.onNodeWithText("Cancel").performClick()
        ui.onNodeWithContentDescription("Menu").performClick()
        ui.onNodeWithText("Notes").performClick()
        ui.onNodeWithText("Shopping").performClick()
        ui.waitUntil(5000) { ui.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().size > 2 }
        ui.onNodeWithText("Edited today  ·  Words: 6").assertIsDisplayed()
        ui.onNodeWithText("bread").performClick()
        ui.onNodeWithContentDescription("Bold").assertIsDisplayed()
        noPolish()
        shot("en-pasek")
        ui.onNodeWithContentDescription("Reminder").performClick()
        ui.onNodeWithText("Tomorrow morning").assertIsDisplayed()
        noPolish()
        shot("en-przypomnienie", (ui.onNodeWithText("Tomorrow morning").fetchSemanticsNode().root as ViewRootForTest).view.rootView)
    }

    @Test @Config(qualifiers = "en-w400dp-h800dp-night-xhdpi") fun `ciemny motyw po angielsku`() {
        for (c in COLORS + PATTERNS) repo.save(Note(title = ui.activity.getString(c.name), content = "text", color = c.id))
        waitForNotes { it.size == (COLORS + PATTERNS).size }
        shot("en-ciemny")
    }
}
