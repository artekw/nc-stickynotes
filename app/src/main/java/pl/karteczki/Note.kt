package pl.karteczki

import org.json.JSONObject
import java.util.UUID

data class Note(
    val id: String = UUID.randomUUID().toString(),
    val title: String = "",
    val content: String = "",
    val color: String = "",
    val label: String = "",
    val archived: Boolean = false,
    val favorite: Boolean = false,
    val modified: Long = now(),
    val readonly: Boolean = false,
    val remoteId: Long? = null,
    val etag: String = "",
    /** Licznik lokalnych zmian od ostatniej synchronizacji; 0 = zgodna z serwerem. */
    val dirty: Int = 0,
    val deleted: Boolean = false,
)

fun now() = System.currentTimeMillis() / 1000

// CursorWindow ma 2 MB na wiersz, większa notatka wywalałaby odczyt całej bazy.
const val MAX_CONTENT = 500_000

// API Notes nie zna archiwum ani koloru: archiwum to folder (kategoria), kolor to komentarz na końcu pliku.
private const val ARCHIVE = "Archiwum"
private val COLOR = Regex("""(\n\n)?\\?<!-- color:(\w+) -->\s*$""")

fun Note.sameAs(o: Note) = title == o.title && content == o.content && color == o.color &&
    label == o.label && archived == o.archived && favorite == o.favorite

fun Note.toJson(): JSONObject = JSONObject().put("favorite", favorite).also {
    if (readonly) return@also // serwer przyjmuje tu tylko "favorite"
    it.put("title", title.ifBlank { deriveTitle(content) })
    it.put("content", if (color.isEmpty()) content else "$content\n\n<!-- color:$color -->")
    it.put("category", if (!archived) label else if (label.isEmpty()) ARCHIVE else "$ARCHIVE/$label")
    it.put("modified", modified)
}

fun noteFromJson(o: JSONObject): Note {
    val raw = o.getString("content")
    val color = COLOR.find(raw)
    val content = if (color == null) raw else raw.substring(0, color.range.first)
    val tooBig = content.length > MAX_CONTENT
    val category = o.optString("category")
    val archived = category == ARCHIVE || category.startsWith("$ARCHIVE/")
    val title = o.optString("title")
    // Tytuł wzięty z pierwszej linii (także "Lista (2)" przy duplikacie nazwy pliku) nie jest osobnym tytułem.
    val derived = deriveTitle(content).let { title == it || title.replace(Regex(""" \(\d+\)$"""), "") == it }
    return Note(
        title = if (derived) "" else title,
        content = if (tooBig) content.take(MAX_CONTENT) + "\n\n[Notatka za duża — całość w Nextcloud]" else content,
        color = color?.groupValues?.get(2).orEmpty(),
        label = if (archived) category.removePrefix(ARCHIVE).removePrefix("/") else category,
        archived = archived,
        favorite = o.optBoolean("favorite"),
        modified = o.optLong("modified"),
        readonly = tooBig || o.optBoolean("readonly"),
        remoteId = o.getLong("id"),
        etag = o.optString("etag"),
    )
}

fun deriveTitle(content: String): String =
    content.lineSequence().map { line ->
        Line.parse(line).text.replace(Regex("""^\s*(#+|[-*+]|>)\s+"""), "")
            .replace(Regex("""[*|/\\:"<>?`]"""), "").trim().trimStart('.').take(100).trim()
    }.firstOrNull { it.isNotEmpty() } ?: "Notatka"

/** Jedna linia notatki; checked == null to zwykły tekst, inaczej pozycja listy "- [ ] ". */
data class Line(val text: String, val checked: Boolean? = null, val prefix: String = "- ", val key: Long = next++) {
    val raw get() = if (checked == null) text else "$prefix[${if (checked) "x" else " "}] $text"

    companion object {
        private var next = 0L
        private val ITEM = Regex("""^(\s*[-*+] )\[([ xX])](?: (.*))?$""")
        fun parse(s: String): Line {
            val (prefix, mark, text) = ITEM.find(s)?.destructured ?: return Line(s)
            return Line(text, mark != " ", prefix)
        }
    }
}
