package pl.karteczki

import android.content.Context
import androidx.annotation.StringRes
import androidx.core.text.HtmlCompat
import java.io.DataInputStream
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeParseException
import java.time.temporal.ChronoUnit

// Import pliku JEX z Joplina: archiwum tar z elementami "<id>.md" (notatki, notatniki, tagi) i "resources/<id>.<rozszerzenie>".

private const val ID = "[0-9a-fA-F]{32}"
private val ITEM_FILE = Regex("""(?:\./)?($ID)\.md""")
private val RESOURCE_FILE = Regex("""(?:\./)?resources/($ID)(?:\..*)?""")
private val LINK = Regex("""!?\[([^]\n]*)]\(:/($ID)[^)\s]*(?:\s+"[^"\n]*")?\)""")
private val IMG_TAG = Regex("""<img\b[^>]*?src=["']:/($ID)["'][^>]*>""", RegexOption.IGNORE_CASE)
private const val MAX_ITEM = 4L shl 20

class ImportResult(val notes: Int, val pictures: Int, val existing: Int, val unreadable: Int, val attachments: Int) {
    fun text(context: Context) = listOfNotNull(
        context.getString(R.string.result_notes, notes),
        context.getString(R.string.result_photos, pictures).takeIf { pictures > 0 },
        context.getString(R.string.result_existing, existing).takeIf { existing > 0 },
        context.getString(R.string.result_unreadable, unreadable).takeIf { unreadable > 0 },
        context.getString(R.string.result_attachments, attachments).takeIf { attachments > 0 },
    ).joinToString("\n")
}

class ImportError(@param:StringRes val text: Int) : IOException()

/** Element Joplina: tytuł, pusta linia, treść, pusta linia, pola "klucz: wartość". */
class JoplinItem(text: String) {
    private val lines = text.replace("\r\n", "\n").split("\n")
    private val gap = lines.indexOfLast { it.isBlank() }
    private val fields = lines.drop(gap + 1).associate { it.substringBefore(":").trim() to it.substringAfter(":", "").trim() }
    val title = if (gap > 0) lines[0].trim() else ""
    val body = lines.take(gap.coerceAtLeast(0)).drop(2).joinToString("\n")
    operator fun get(key: String) = fields[key].orEmpty()
    fun flag(key: String) = get(key).let { it.isNotEmpty() && it != "0" }
}

/** Woła [each] dla każdego zwykłego pliku; strumień jest ważny tylko w trakcie wywołania. Nazwy w JEX mieszczą się w nagłówku. */
fun readTar(input: InputStream, each: (name: String, size: Long, data: InputStream) -> Unit) {
    val data = DataInputStream(input.buffered(1 shl 16))
    val header = ByteArray(512)
    fun text(from: Int, length: Int) = String(header, from, length).substringBefore('\u0000').trim()
    while (true) {
        data.readFully(header)
        if (header.all { it == 0.toByte() }) return
        val sum = header.indices.sumOf { if (it in 148..155) 32 else header[it].toInt() and 255 }
        val size = text(124, 12).toLongOrNull(8) ?: -1
        if (text(148, 8).toIntOrNull(8) != sum || size < 0) throw ImportError(R.string.import_not_jex)
        val entry = object : InputStream() {
            var left = size
            override fun read(): Int = ByteArray(1).let { if (read(it, 0, 1) < 0) -1 else it[0].toInt() and 255 }
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (left == 0L) return -1
                val n = data.read(b, off, minOf(len.toLong(), left).toInt())
                if (n < 0) throw EOFException()
                left -= n
                return n
            }
        }
        if (header[156] == '0'.code.toByte() || header[156] == 0.toByte()) each(text(0, 100), size, entry)
        val buffer = ByteArray(1 shl 16)
        while (entry.read(buffer, 0, buffer.size) >= 0) Unit
        data.readFully(buffer, 0, ((512 - size % 512) % 512).toInt())
    }
}

/** Czyta plik dwa razy: najpierw notatki, potem tylko potrzebne zdjęcia, więc nie trzyma ich w pamięci. */
suspend fun Repo.importJoplin(temp: File, progress: (String) -> Unit, open: () -> InputStream): ImportResult {
    val items = HashMap<String, JoplinItem>()
    var unreadable = 0
    open().use { stream ->
        readTar(stream) { name, size, data ->
            val id = ITEM_FILE.matchEntire(name)?.groupValues?.get(1) ?: return@readTar
            if (size > MAX_ITEM) unreadable++ else items[id.lowercase()] = JoplinItem(String(data.readBytes()))
        }
    }
    fun type(n: Int) = items.filterValues { it["type_"] == "$n" }
    if (items.values.none { it["type_"].isNotEmpty() }) throw ImportError(R.string.import_no_notes)
    val folders = type(2)
    val resources = type(4)
    val tags = type(5)
    val noteTags = type(6).values.groupBy({ it["note_id"].lowercase() }, { tags[it["tag_id"].lowercase()]?.title })

    val known = ids()
    val (old, fresh) = type(1).filterValues { !it.flag("deleted_time") }.entries.partition { it.key in known }
    val (locked, notes) = fresh.partition { it.value.flag("encryption_applied") || it.value.flag("is_locked") }
    unreadable += locked.size

    fun linked(n: JoplinItem) = (LINK.findAll(n.body).map { it.groupValues[2] } + IMG_TAG.findAll(n.body).map { it.groupValues[1] }).map { it.lowercase() }
    val used = notes.flatMapTo(HashSet()) { linked(it.value) }.filterTo(HashSet()) { it in resources }
    val wanted = used.filterTo(HashSet()) { resources[it]!!["mime"].startsWith("image/") }
    val pictures = HashMap<String, String>()
    if (wanted.isNotEmpty()) open().use { stream ->
        var done = 0
        readTar(stream) { name, _, data ->
            val id = RESOURCE_FILE.matchEntire(name)?.groupValues?.get(1)?.lowercase()?.takeIf { it in wanted } ?: return@readTar
            progress(context.getString(R.string.import_photos, ++done, wanted.size))
            temp.outputStream().use { data.copyTo(it) }
            try {
                pictures[id] = images.import(temp)
            } catch (_: android.graphics.ImageDecoder.DecodeException) {
                // np. SVG: zostanie sama nazwa, jak przy innych załącznikach
            } finally {
                temp.delete()
            }
        }
    }

    fun label(folder: String): String = generateSequence(folders[folder.lowercase()]) { folders[it["parent_id"].lowercase()] }
        .take(20).map { it.title.replace("/", "-").trim() }.filter { it.isNotEmpty() }.toList().reversed().joinToString("/")

    fun link(id: String, text: String): String {
        val path = pictures[id.lowercase()]
        val name = text.ifBlank { resources[id.lowercase()]?.title ?: context.getString(R.string.attachment) }
        return if (path != null) "![$text]($path)" else if (id.lowercase() in resources) context.getString(R.string.attachment_left, name) else name
    }

    val converted = notes.mapNotNull { (id, n) ->
        var body = n.body.replace(IMG_TAG) { link(it.groupValues[1], "") }.replace(LINK) { link(it.groupValues[2], it.groupValues[1]) }
        if (n["markup_language"] == "2") body = HtmlCompat.fromHtml(body, HtmlCompat.FROM_HTML_MODE_LEGACY).toString().trim()
        val tagLine = noteTags[id].orEmpty().filterNotNull().filter { it.isNotBlank() }.sorted().joinToString(" ") { "#" + it.trim().replace(' ', '-') }
        if (tagLine.isNotEmpty()) body = splitImages(body).let { (text, tail) -> (if (text.isBlank()) "" else text.trimEnd() + "\n\n") + tagLine + (if (tail.isEmpty()) "" else "\n\n" + tail.trim()) }
        var title = n.title
        val todo = n.flag("is_todo")
        if (todo || title.length > 200) {
            body = (if (todo) "- [${if (n.flag("todo_completed")) "x" else " "}] " else "") + title + if (body.isBlank()) "" else "\n\n$body"
            title = ""
        }
        if (!todo) splitTitle(title, body).let { title = it.first; body = it.second }
        val due = n["todo_due"].toLongOrNull()?.takeIf { it > 0 && !n.flag("todo_completed") }
        Note(
            id = id,
            title = title,
            content = body,
            label = label(n["parent_id"]),
            modified = time(n["user_updated_time"]) ?: time(n["updated_time"]) ?: now(),
            reminder = due?.let { Reminder(LocalDateTime.ofInstant(Instant.ofEpochMilli(it), ZoneId.systemDefault()).truncatedTo(ChronoUnit.MINUTES), "").toString() }.orEmpty(),
        ).takeIf { body.length <= MAX_CONTENT }
    }
    unreadable += notes.size - converted.size
    val saved = converted.filter { (it.title + it.content).isNotBlank() }
    addAll(saved)
    return ImportResult(saved.size, pictures.size, old.size, unreadable, used.size - pictures.size)
}

/** Pierwsza linia powtarzająca tytuł znika z treści; bez tytułu staje się nim nagłówek "# ". */
private fun splitTitle(title: String, body: String): Pair<String, String> {
    fun plain(s: String) = s.trim().replace(Regex("""^#+\s+"""), "").trim(' ', '*', '_')
    val text = body.trimStart('\n', '\r')
    val first = text.lineSequence().first()
    val name = title.ifBlank { if (first.startsWith("# ")) plain(first) else "" }
    // Znaków < > \ komentarz z tytułem nie przechowa, więc wtedy treść zostaje cała.
    if (name.isBlank() || name.length > 200 || name.any { it in "<>\\" } || plain(first) != plain(name)) return title to body
    return name to text.drop(first.length).trimStart('\n', '\r')
}

private fun time(s: String): Long? = try {
    Instant.parse(s).epochSecond.takeIf { it > 0 }
} catch (_: DateTimeParseException) {
    null
}
