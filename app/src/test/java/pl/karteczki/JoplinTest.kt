package pl.karteczki

import android.app.Application
import android.graphics.Bitmap
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class)
class JoplinTest {
    private fun id(n: Int) = "%032x".format(n)
    private val files = LinkedHashMap<String, ByteArray>()

    private fun item(n: Int, type: Int, title: String?, body: String? = null, vararg fields: Pair<String, Any>) {
        val all = listOf("id" to id(n)) + fields + listOf("updated_time" to "2024-05-06T07:08:09.123Z", "type_" to type)
        files["${id(n)}.md"] = (listOfNotNull(title, body).joinToString("\n\n") + (if (title != null) "\n\n" else "") + all.joinToString("\n") { "${it.first}: ${it.second}" }).toByteArray()
    }

    /** Prawdziwy `tar`, żeby czytnik nie był sprawdzany na własnym wyobrażeniu o formacie. */
    private fun tar(): ByteArray {
        val dir = File.createTempFile("jex", "").apply { delete(); mkdirs() }
        for ((name, bytes) in files) File(dir, name).apply { parentFile!!.mkdirs() }.writeBytes(bytes)
        val p = ProcessBuilder(listOf("tar", "--format=ustar", "-cf", "-", "-C", dir.path) + files.keys).start()
        return p.inputStream.readBytes().also { dir.deleteRecursively() }
    }

    private fun load(repo: Repo, jex: ByteArray) =
        runBlocking { repo.importJoplin(File.createTempFile("res", ""), {}) { jex.inputStream() } }

    @Test fun `caly eksport`() {
        val png = ByteArrayOutputStream().also { Bitmap.createBitmap(30, 20, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        val due = Instant.parse("2031-01-02T10:30:00Z")
        item(1, 2, "Dom")
        item(2, 2, "Kuchnia/spiżarnia", null, "parent_id" to id(1))
        item(3, 1, "Przepis", "Mąka: 1 kg\n\n![ciasto](:/${id(10)})\n\n[pdf](:/${id(11)}) i [notatka](:/${id(4)}) <img src=\":/${id(12)}\" width=\"5\"/>\n\n![](:/${id(10)})", "parent_id" to id(2))
        item(4, 1, "Kup mleko", "", "is_todo" to 1, "todo_due" to due.toEpochMilli(), "todo_completed" to 0)
        item(5, 1, "Zrobione", "szczegóły", "is_todo" to 1, "todo_due" to 5, "todo_completed" to 1714979289000)
        item(6, 1, "Tajne", "", "encryption_applied" to 1)
        item(7, 1, "Kosz", "x", "deleted_time" to 1714979289000)
        item(8, 1, "Strona", "<p>Ala <b>ma</b></p><p>kota</p>", "markup_language" to 2)
        item(9, 1, "Nagłówek", "# Nagłówek\ntekst")
        item(13, 1, "", "# Bez tytułu?\n\ntekst")
        item(14, 1, "Inny", "# Nagłówek\ntekst")
        item(10, 4, "foto.png", null, "mime" to "image/png")
        item(11, 4, "plik.pdf", null, "mime" to "application/pdf")
        item(12, 4, "zepsute.png", null, "mime" to "image/png")
        item(20, 5, "ciasta domowe")
        item(21, 6, null, null, "note_id" to id(3), "tag_id" to id(20))
        files["resources/${id(10)}.png"] = png
        files["resources/${id(11)}.pdf"] = ByteArray(1000)
        files["resources/${id(12)}.png"] = ByteArray(700) { 7 }

        Repo(RuntimeEnvironment.getApplication()).use { repo ->
            val jex = tar()
            val r = load(repo, jex)
            assertEquals(listOf(7, 1, 0, 1, 2), listOf(r.notes, r.pictures, r.existing, r.unreadable, r.attachments))
            val notes = repo.notes.value!!.associateBy { it.id }

            val recipe = notes[id(3)]!!
            val path = images(recipe.content).single()
            assertTrue(isLocal(path) && repo.images.file(path).exists())
            assertEquals("Mąka: 1 kg\n\n![ciasto]($path)\n\npdf (załącznik został w Joplinie) i notatka zepsute.png (załącznik został w Joplinie)\n\n#ciasta-domowe\n\n![]($path)", recipe.content)
            assertEquals("Przepis", recipe.title)
            assertEquals("Dom/Kuchnia-spiżarnia", recipe.label)
            assertEquals(Instant.parse("2024-05-06T07:08:09Z").epochSecond, recipe.modified)
            assertEquals(1, recipe.dirty)

            assertEquals("- [ ] Kup mleko", notes[id(4)]!!.content)
            assertEquals(LocalDateTime.ofInstant(due, ZoneId.systemDefault()), Reminder.parse(notes[id(4)]!!.reminder)!!.at)
            assertEquals("- [x] Zrobione\n\nszczegóły", notes[id(5)]!!.content)
            assertEquals("", notes[id(5)]!!.reminder)
            assertEquals("Ala ma\n\nkota", notes[id(8)]!!.content)
            for ((n, expected) in mapOf(9 to ("Nagłówek" to "tekst"), 13 to ("Bez tytułu?" to "tekst"), 14 to ("Inny" to "# Nagłówek\ntekst")))
                assertEquals(expected, notes[id(n)]!!.let { it.title to it.content })
            assertFalse(id(7) in notes)

            val again = load(repo, jex)
            assertEquals(listOf(0, 7), listOf(again.notes, again.existing))
            assertEquals(7, repo.notes.value!!.size)
        }
    }

    @Test fun `zly plik niczego nie dodaje`() {
        item(1, 1, "Notatka", "tekst")
        val jex = tar()
        Repo(RuntimeEnvironment.getApplication()).use { repo ->
            assertThrows(EOFException::class.java) { load(repo, jex.copyOf(700)) }
            assertThrows(IOException::class.java) { load(repo, ByteArray(2000) { 65 }) }
            assertThrows(IOException::class.java) { load(repo, ByteArray(1024)) }
            assertTrue(runBlocking { repo.ids() }.isEmpty())
        }
    }
}
