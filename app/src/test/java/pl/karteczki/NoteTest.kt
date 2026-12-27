package pl.karteczki

import android.app.Application
import androidx.compose.ui.graphics.Color
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class NoteTest {
    private fun roundTrip(n: Note) = noteFromJson(n.toJson().put("id", 1).put("etag", "e"))

    @Test fun `pola przechodza przez API bez strat`() {
        for (n in listOf(
            Note(title = "T", content = "a\nb\n", color = "red", label = "Dom/Kuchnia", archived = true, favorite = true),
            Note(content = "# Zakupy: mleko?\n- [ ] x", archived = true),
            Note(title = "Archiwumy", label = "Archiwumy"),
            Note(title = "x", color = "blue"),
        )) assertEquals(n.toString(), true, roundTrip(n).sameAs(n))
    }

    @Test fun `tytul z pierwszej linii`() {
        assertEquals("mleko", deriveTitle("\n- [ ] mleko\n- [x] chleb"))
        assertEquals("Plan ab", deriveTitle("## Plan a/b"))
        assertEquals("Notatka", deriveTitle(""))
        val o = JSONObject().put("id", 1).put("title", "mleko (2)").put("content", "- [ ] mleko")
        assertEquals("", noteFromJson(o).title)
    }

    @Test fun `za duza notatka jest tylko do odczytu i nie wysyla tresci`() {
        val n = noteFromJson(JSONObject().put("id", 1).put("content", "x".repeat(MAX_CONTENT + 1)))
        assertEquals(true, n.readonly)
        assertEquals(false, n.toJson().has("content"))
    }

    @Test fun `linie listy sa bezstratne`() {
        for (s in listOf("", "a\n\nb", "# N\n- [ ] a\n  * [x] b\n- [ ]\ntekst - [ ] nie", "- [ ] ")) {
            assertEquals(s.replace("- [ ]\n", "- [ ] \n"), toLines(s).toContent())
        }
        assertEquals("- [ ] a\n- [ ] b", toggleChecklist("a\n- b"))
        assertEquals("a\nb", toggleChecklist("- [x] a\n- [ ] b"))
    }

    @Test fun `markdown w edytorze nie zmienia tekstu, a na karcie ukrywa znaczniki`() {
        val src = "# Tytuł **x**\n- a *b* _c_ ~~d~~ `e*f*`\n> q [l](http://x)\n- [x] ok\n2 * 3 * 4 snake_case_x ** nic\n__g__"
        assertEquals(src, markdown(src, true, Color.Red, Color.Gray).text)
        assertEquals("Tytuł x\n• a b c d e*f*\nq l\n☑ ok\n2 * 3 * 4 snake_case_x ** nic\ng", markdown(src, false, Color.Red, Color.Gray).text)
    }

    @Test fun `adres serwera`() {
        assertEquals("https://a.pl/nc", normalizeServer(" a.pl/nc/index.php/apps/files "))
        assertEquals("https://a.pl:8443", normalizeServer("https://a.pl:8443/"))
        for (bad in listOf("http://a.pl", "", "https://", "ftp://a", "https://u@evil", "a b")) assertNull(bad, normalizeServer(bad))
    }
}
