package pl.karteczki

import android.app.AlarmManager
import android.app.Application
import android.app.NotificationManager
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.time.LocalDateTime
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class NoteTest {
    private fun roundTrip(n: Note) = noteFromJson(n.toJson().put("id", 1).put("etag", "e"))

    @Test fun `pola przechodza przez API bez strat`() {
        for (n in listOf(
            Note(title = "T", content = "a\nb\n", color = "red", label = "Dom/Kuchnia", archived = true, favorite = true),
            Note(content = "# Zakupy: mleko?\n- [ ] x", archived = true),
            Note(title = "Archiwumy", label = "Archiwumy"),
            Note(title = "Buck Converter 3.65V", content = "# Buck Converter 3.65V\n\nSchemat"), // wpisany tytuł równy pierwszej linii
            Note(title = "mleko (2)", content = "- [ ] mleko", color = "red", extra = listOf("Pilne")),
            Note(title = "Notatka"),
            Note(title = "Co dalej: A/B?", content = "x"),
            Note(title = "???", content = "x"),
            Note(title = "x", color = "blue"),
            Note(title = "x", content = "a", color = "blue", label = "Dom", reminder = "2026-11-10T18:00", extra = listOf("Ważne", "Praca/Projekt A")),
            Note(title = "x", content = "a", extra = listOf("bez folderu")),
            Note(title = "x", content = "a", color = "blue", reminder = "2026-11-10T18:00 weekly"),
            Note(title = "x", content = "a\n<!-- komentarz -->", reminder = "2026-11-10T18:00"),
        )) assertEquals(n.toString(), true, roundTrip(n).sameAs(n))
    }

    @Test fun `kilka etykiet, a folder zmienia sie tylko z koniecznosci`() {
        val n = Note(label = "Dom")
        val two = n.withLabels(listOf("Ważne", "Dom", "a|b -->"))
        assertEquals("Dom" to listOf("Ważne", "a b --"), two.label to two.extra)
        assertEquals("Ważne" to listOf("a b --"), two.withLabels(two.labels - "Dom").let { it.label to it.extra })
        assertEquals(emptyList<String>(), two.withLabels(emptyList()).labels)
        // Inny program przeniósł plik do folderu, który był dodatkową etykietą; edytor Nextcloud dopisał "\"
        val moved = noteFromJson(JSONObject().put("id", 1).put("category", "Ważne").put("content", "x\n\n\\<!-- labels:Ważne|do\\_kupienia -->"))
        assertEquals("x" to listOf("Ważne", "do_kupienia"), moved.content to moved.labels)
    }

    @Test @Config(qualifiers = "en") fun `format pliku nie zalezy od jezyka`() {
        assertEquals("Archiwum/Dom", Note(content = "x", label = "Dom", archived = true).toJson().getString("category"))
        assertEquals("Note", deriveTitle(""))
        // Zastępczy tytuł z telefonu w innym języku to nadal brak tytułu
        for (t in listOf("Note", "Notatka", "Notatka (2)")) assertEquals("", noteFromJson(JSONObject().put("id", 1).put("title", t).put("content", "![](x.jpg)")).title)
        assertEquals("Notatka", noteFromJson(JSONObject().put("id", 1).put("title", "Notatka").put("content", "tekst")).title)
    }

    @Test fun `tytul z pierwszej linii`() {
        assertEquals("mleko", deriveTitle("\n- [ ] mleko\n- [x] chleb"))
        assertEquals("Plan ab", deriveTitle("## Plan a/b"))
        assertEquals("Notatka", deriveTitle(""))
        val o = JSONObject().put("id", 1).put("title", "mleko (2)").put("content", "- [ ] mleko")
        assertEquals("", noteFromJson(o).title)
        // Duplikat nazwy dostaje na serwerze "(2)", a nazwa zmieniona poza aplikacją wygrywa z komentarzem
        val typed = Note(title = "Plan: a?", content = "x").toJson().put("id", 1)
        assertEquals("Plan: a?", noteFromJson(typed.put("title", "Plan a (2)")).title)
        assertEquals("Nowa" to "x", noteFromJson(typed.put("title", "Nowa")).let { it.title to it.content })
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

    @Test fun `terminy przypomnien`() {
        fun next(r: String, after: String) = Reminder.parse(r)!!.next(LocalDateTime.parse(after))?.toString()
        assertEquals("2026-11-10T18:00", next("2026-11-10T18:00", "2026-11-10T17:59"))
        assertNull(next("2026-11-10T18:00", "2026-11-10T18:00"))
        assertEquals("2026-11-12T18:00", next("2026-11-10T18:00 daily", "2026-11-11T18:00"))
        assertEquals("2026-11-17T18:00", next("2026-11-10T18:00 weekly", "2026-11-10T18:00"))
        assertEquals("2027-02-28T09:00", next("2027-01-31T09:00 monthly", "2027-01-31T09:00"))
        assertEquals("2027-03-31T09:00", next("2027-01-31T09:00 monthly", "2027-02-28T09:00"))
        assertEquals("2029-02-28T09:00", next("2028-02-29T09:00 yearly", "2028-03-01T09:00"))
        for (bad in listOf("", "2026-99-10T18:00", "jutro")) assertNull(Reminder.parse(bad))
        assertEquals("2026-11-10T18:00 weekly", Reminder.parse("2026-11-10T18:00 weekly").toString())
    }

    @Test fun `powiadomienie pokazuje sie raz i ustawia kolejny alarm`() {
        val app = RuntimeEnvironment.getApplication()
        val shown = Shadows.shadowOf(app.getSystemService(NotificationManager::class.java))
        val alarms = Shadows.shadowOf(app.getSystemService(AlarmManager::class.java))
        val notes = listOf(Note(title = "Leki", reminder = "2026-11-10T18:00 daily"), Note(title = "bez"))
        Reminders.update(app, notes, LocalDateTime.parse("2026-11-10T17:00"))
        assertEquals(0, shown.size())
        assertEquals(1, alarms.scheduledAlarms.size)
        Reminders.update(app, notes, LocalDateTime.parse("2026-11-10T18:00"))
        assertEquals("Leki", shown.allNotifications.single().extras.getString("android.title"))
        app.getSystemService(NotificationManager::class.java).cancelAll()
        Reminders.update(app, notes, LocalDateTime.parse("2026-11-10T18:01"))
        assertEquals(0, shown.size())
        val next = LocalDateTime.parse("2026-11-11T18:00").atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        assertEquals(next, alarms.scheduledAlarms.single().triggerAtMs)
        Reminders.update(app, emptyList(), LocalDateTime.parse("2026-11-10T18:02"))
        assertEquals(0, alarms.scheduledAlarms.size)
    }

    @Test fun `aktualizacja z wersji 1_1 zachowuje notatki`() {
        val app = RuntimeEnvironment.getApplication()
        app.openOrCreateDatabase("notes.db", 0, null).use { db ->
            db.execSQL("""CREATE TABLE notes(id TEXT PRIMARY KEY, title TEXT NOT NULL, content TEXT NOT NULL, color TEXT NOT NULL,
                label TEXT NOT NULL, archived INTEGER NOT NULL, favorite INTEGER NOT NULL, modified INTEGER NOT NULL,
                readonly INTEGER NOT NULL, remote_id INTEGER UNIQUE, etag TEXT NOT NULL, dirty INTEGER NOT NULL, deleted INTEGER NOT NULL)""")
            db.execSQL("INSERT INTO notes VALUES('a','Fuszki','x','green','',0,1,5,0,NULL,'',3,0)")
            db.version = 1
        }
        val old = Note("a", "Fuszki", "x", "green", favorite = true, modified = 5, dirty = 3)
        Repo(app).use { repo -> assertEquals(old, runBlocking { repo.open("a") }) }
    }

    @Test @Config(qualifiers = "pl") fun sortowanie() {
        java.util.Locale.setDefault(java.util.Locale.forLanguageTag("pl"))
        val notes = listOf(Note("1", "Żaba", modified = 1), Note("2", "", "- [ ] ćma", modified = 3), Note("3", "czapla", modified = 2), Note("4", "Dudek", modified = 4))
        fun ids(sort: String) = notes.sortedAs(sort).joinToString("") { it.id }
        assertEquals(listOf("4231", "1324", "3241", "1423"), SORTS.map { ids(it.first) })
    }

    @Test fun `blok zdjec`() {
        for (s in listOf("a\n\n![](x.jpg)", "![](x.jpg)\n![b](y.jpg)\n", "a ![](x.jpg)", "![](x.jpg)\ntekst", "", "a\n")) {
            val (body, tail) = splitImages(s)
            assertEquals(s, body + tail)
        }
        assertEquals("a\n", splitImages("a\n").first)
        assertEquals("a", splitImages("a" + addImage(addImage("", "x"), "y")).first)
        assertEquals(listOf("x", "y"), images("a" + addImage(addImage("", "x"), "y") + "![](https://obcy.pl/z.png)"))
        assertEquals("", removeImage(addImage("", "x"), "x").trim())
        assertEquals("Notatka", deriveTitle("![](x.jpg)"))
    }

    @Test fun `adres serwera`() {
        assertEquals("https://a.pl/nc", normalizeServer(" a.pl/nc/index.php/apps/files "))
        assertEquals("https://a.pl:8443", normalizeServer("https://a.pl:8443/"))
        for (bad in listOf("http://a.pl", "", "https://", "ftp://a", "https://u@evil", "a b")) assertNull(bad, normalizeServer(bad))
    }
}
