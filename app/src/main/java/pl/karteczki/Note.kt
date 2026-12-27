package pl.karteczki

import org.json.JSONObject
import java.text.Collator
import java.text.Normalizer
import java.util.Locale
import java.util.UUID

data class Note(
    val id: String = UUID.randomUUID().toString(),
    val title: String = "",
    val content: String = "",
    val color: String = "",
    /** Folder (kategoria) w Nextcloud, czyli pierwsza z etykiet; zmieniać przez [withLabels]. */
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
    /** Etykiety poza [label]; plik leży tylko w jednym folderze, więc te są w komentarzu. */
    val extra: List<String> = emptyList(),
) {
    val labels get() = (listOf(label) + extra).filter { it.isNotEmpty() }.distinct()

    /** Folder zostaje, dopóki jego etykieta zostaje: samo dodanie etykiety nie przenosi pliku. */
    fun withLabels(new: Collection<String>): Note {
        val folder = label.takeIf { it in new } ?: new.firstOrNull().orEmpty()
        return copy(label = folder, extra = (new - folder).map(::cleanLabel).filter { it.isNotEmpty() && it != folder }.distinct())
    }
}

fun List<Note>.labels() = flatMap { it.labels }.distinct().sorted()

/** Bez znaków, które rozbiłyby komentarz z etykietami. */
fun cleanLabel(s: String) = s.replace(Regex("""[|<>\\\s]+"""), " ").trim(' ', '/')

fun joinLabels(l: List<String>) = l.joinToString("|")
fun splitLabels(s: String) = s.split("|").filter { it.isNotEmpty() }

/** Dla funkcji bez Context; reszta tekstów jest w res/values. Android ustawia tu język, w którym pokazuje aplikację. */
fun local(pl: String, en: String) = if (Locale.getDefault().language == "pl") pl else en

fun now() = System.currentTimeMillis() / 1000

// CursorWindow ma 2 MB na wiersz, większa notatka wywalałaby odczyt całej bazy.
const val MAX_CONTENT = 500_000

// API Notes nie zna archiwum, koloru, przypomnień ani kilku etykiet: archiwum to folder (kategoria), reszta to komentarze na końcu pliku.
// Nazwa folderu jest częścią formatu, a nie tekstem: jest taka sama w każdym języku, żeby zarchiwizowane notatki nie wróciły na listę.
private const val ARCHIVE = "Archiwum"
private const val COLOR = """\\?<!-- color:(\w+) -->"""
private const val REMINDER = """\\?<!-- reminder:(\d{4}-\d\d-\d\dT\d\d:\d\d(?: [a-z]+)?) -->"""
private const val LABELS = """\\?<!-- labels:([^<>\n]+) -->"""
private const val TITLE = """\\?<!-- title:([^<>\n]+) -->"""
private val META = Regex("""(?:\n\n)?(?:(?:$COLOR|$REMINDER|$LABELS|$TITLE)\s*)+$""")

fun Note.sameAs(o: Note) = title == o.title && content == o.content && color == o.color &&
    label == o.label && archived == o.archived && favorite == o.favorite && reminder == o.reminder && extra == o.extra

fun Note.toJson(): JSONObject = JSONObject().put("favorite", favorite).also {
    if (readonly) return@also // serwer przyjmuje tu tylko "favorite"
    val title = nfc(title)
    it.put("title", if (cleanTitle(title).isEmpty()) deriveTitle(content) else title)
    // Tytuł jest na serwerze nazwą pliku. Gdy ta go zniekształci albo nie odróżni od wziętego z treści, pełny idzie w komentarzu.
    val typed = title.replace(Regex("""[<>\\\n]"""), "").trim()
        .takeIf { t -> t.isNotEmpty() && (cleanTitle(title) != title.trim() || isDerived(title, content)) }
    // Kolor na końcu, bo tylko tam szuka go wersja 1.1; etykiety na początku, żeby 1.7 nadal widziała resztę.
    val meta = listOfNotNull(
        typed?.let { t -> "<!-- title:$t -->" },
        "<!-- labels:${joinLabels(extra)} -->".takeIf { extra.isNotEmpty() },
        "<!-- reminder:$reminder -->".takeIf { reminder.isNotEmpty() }, "<!-- color:$color -->".takeIf { color.isNotEmpty() },
    )
    it.put("content", if (meta.isEmpty()) content else "$content\n\n${meta.joinToString("\n")}")
    val folder = nfc(label)
    it.put("category", if (!archived) folder else if (folder.isEmpty()) ARCHIVE else "$ARCHIVE/$folder")
    it.put("modified", modified)
}

fun noteFromJson(o: JSONObject): Note {
    val raw = o.getString("content")
    val meta = META.find(raw)
    val content = if (meta == null) raw else raw.substring(0, meta.range.first)
    val tooBig = content.length > MAX_CONTENT
    val category = o.optString("category")
    val archived = category == ARCHIVE || category.startsWith("$ARCHIVE/")
    val label = if (archived) category.removePrefix(ARCHIVE).removePrefix("/") else category
    val title = o.optString("title")
    // Komentarz liczy się, dopóki nikt nie zmienił nazwy pliku poza aplikacją.
    val typed = meta?.let { Regex(TITLE).find(it.value) }?.groupValues?.get(1)?.replace("\\", "")
        ?.takeIf { cleanTitle(it).let { t -> t.isEmpty() || t == cleanTitle(title) || t == cleanTitle(bare(title)) } }
    return Note(
        title = typed ?: if (isDerived(title, content)) "" else title,
        content = if (tooBig) content.take(MAX_CONTENT) + "\n\n[" + local("Notatka za duża — całość w Nextcloud", "Note too large — see the full text in Nextcloud") + "]" else content,
        color = meta?.let { Regex(COLOR).find(it.value) }?.groupValues?.get(1).orEmpty(),
        reminder = meta?.let { Regex(REMINDER).find(it.value) }?.groupValues?.get(1).orEmpty(),
        label = label,
        // Edytor w Nextcloud dopisuje "\" przed znakami takimi jak "_".
        extra = meta?.let { Regex(LABELS).find(it.value) }?.groupValues?.get(1).orEmpty().replace("\\", "").let(::splitLabels).distinct() - label,
        archived = archived,
        favorite = o.optBoolean("favorite"),
        modified = o.optLong("modified"),
        readonly = tooBig || o.optBoolean("readonly"),
        remoteId = o.getLong("id"),
        etag = o.optString("etag"),
    )
}

/** Zastępcze tytuły, które mógł nadać telefon w innym języku. */
private val UNTITLED = listOf("Notatka", "Note")

/** Bez dopisku, który Nextcloud dodaje przy powtórzonej nazwie pliku: "Lista (2)". */
private fun bare(title: String) = title.replace(Regex(""" \(\d+\)$"""), "")

/** Tytuł wzięty z pierwszej linii nie jest osobnym tytułem. */
private fun isDerived(title: String, content: String) =
    firstText(content)?.let { it == cleanTitle(title) || it == cleanTitle(bare(title)) } ?: (bare(title) in UNTITLED)

/**
 * Import (np. z Maca) miewa "ó" zapisane jako dwa znaki, a Nextcloud w nazwach plików łączy je w jeden. Wysłana bez zmian,
 * taka nazwa wygląda dla niego na inną: przenosi plik na niego samego i sam się blokuje (423, bez końca).
 */
private fun nfc(s: String) = Normalizer.normalize(s, Normalizer.Form.NFC)

/** Tyle z tytułu zostaje w nazwie pliku. */
private fun cleanTitle(s: String) = nfc(s).replace(Regex("""[*|/\\:"<>?`]"""), "").trim().trimStart('.').take(100).trim()

fun deriveTitle(content: String) = firstText(content) ?: local(UNTITLED[0], UNTITLED[1])

private fun firstText(content: String): String? =
    content.lineSequence().map { line ->
        cleanTitle(Line.parse(line).text.replace(IMAGE, "").replace(Regex("""^\s*(#+|[-*+]|>)\s+"""), ""))
    }.firstOrNull { it.isNotEmpty() }

// API Notes nie podaje daty utworzenia, więc nie ma sortowania według niej.
val SORTS = listOf("" to R.string.sort_newest, "oldest" to R.string.sort_oldest, "az" to R.string.sort_az, "za" to R.string.sort_za)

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
