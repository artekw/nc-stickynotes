package pl.karteczki

import org.json.JSONObject
import java.text.Collator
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
    /** Patrz [Reminder]; puste = brak. */
    val reminder: String = "",
)

fun now() = System.currentTimeMillis() / 1000

// CursorWindow ma 2 MB na wiersz, większa notatka wywalałaby odczyt całej bazy.
const val MAX_CONTENT = 500_000

// API Notes nie zna archiwum, koloru ani przypomnień: archiwum to folder (kategoria), reszta to komentarze na końcu pliku.
private const val ARCHIVE = "Archiwum"
private const val COLOR = """\\?<!-- color:(\w+) -->"""
private const val REMINDER = """\\?<!-- reminder:(\d{4}-\d\d-\d\dT\d\d:\d\d(?: [a-z]+)?) -->"""
private val META = Regex("""(?:\n\n)?(?:(?:$COLOR|$REMINDER)\s*)+$""")

fun Note.sameAs(o: Note) = title == o.title && content == o.content && color == o.color &&
    label == o.label && archived == o.archived && favorite == o.favorite && reminder == o.reminder

fun Note.toJson(): JSONObject = JSONObject().put("favorite", favorite).also {
    if (readonly) return@also // serwer przyjmuje tu tylko "favorite"
    it.put("title", title.ifBlank { deriveTitle(content) })
    // Kolor na końcu, bo tylko tam szuka go wersja 1.1.
    val meta = listOfNotNull(
        "<!-- reminder:$reminder -->".takeIf { reminder.isNotEmpty() }, "<!-- color:$color -->".takeIf { color.isNotEmpty() },
    )
    it.put("content", if (meta.isEmpty()) content else "$content\n\n${meta.joinToString("\n")}")
    it.put("category", if (!archived) label else if (label.isEmpty()) ARCHIVE else "$ARCHIVE/$label")
    it.put("modified", modified)
}

fun noteFromJson(o: JSONObject): Note {
    val raw = o.getString("content")
    val meta = META.find(raw)
    val content = if (meta == null) raw else raw.substring(0, meta.range.first)
    val tooBig = content.length > MAX_CONTENT
    val category = o.optString("category")
    val archived = category == ARCHIVE || category.startsWith("$ARCHIVE/")
    val title = o.optString("title")
    // Tytuł wzięty z pierwszej linii (także "Lista (2)" przy duplikacie nazwy pliku) nie jest osobnym tytułem.
    val derived = deriveTitle(content).let { title == it || title.replace(Regex(""" \(\d+\)$"""), "") == it }
    return Note(
        title = if (derived) "" else title,
        content = if (tooBig) content.take(MAX_CONTENT) + "\n\n[Notatka za duża — całość w Nextcloud]" else content,
        color = meta?.let { Regex(COLOR).find(it.value) }?.groupValues?.get(1).orEmpty(),
        reminder = meta?.let { Regex(REMINDER).find(it.value) }?.groupValues?.get(1).orEmpty(),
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
        Line.parse(line).text.replace(IMAGE, "").replace(Regex("""^\s*(#+|[-*+]|>)\s+"""), "")
            .replace(Regex("""[*|/\\:"<>?`]"""), "").trim().trimStart('.').take(100).trim()
    }.firstOrNull { it.isNotEmpty() } ?: "Notatka"

// API Notes nie podaje daty utworzenia, więc nie ma sortowania według niej.
val SORTS = listOf("" to "Ostatnio edytowane", "oldest" to "Najdawniej edytowane", "az" to "Tytuł A–Z", "za" to "Tytuł Z–A")

fun List<Note>.sortedAs(sort: String): List<Note> {
    if (sort == "oldest") return sortedBy { it.modified }
    if (sort != "az" && sort != "za") return sortedByDescending { it.modified }
    val collator = Collator.getInstance() // polska kolejność: a, ą, b…
    val byTitle = map { collator.getCollationKey(it.title.ifEmpty { deriveTitle(it.content) }) to it }.sortedBy { it.first }.map { it.second }
    return if (sort == "az") byTitle else byTitle.asReversed()
}

/** Karty chowają odhaczone pozycje, więc notatka zaczynająca się od takiej potrzebuje nagłówka. */
fun Note.cardTitle() = title.ifEmpty {
    if (content.lineSequence().firstOrNull { it.isNotBlank() }?.let { Line.parse(it).checked } == true) deriveTitle(content) else ""
}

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
