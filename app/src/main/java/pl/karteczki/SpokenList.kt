package pl.karteczki

/** Lista podyktowana po poleceniu; [title] jest pusty, gdy nie padło, co to za lista. */
class SpokenList(val title: String, val items: List<String>) {
    val content get() = items.joinToString("\n") { "- [ ] $it" }
}

private val COMMAND = Regex(
    """^\s*(?:proszę\s+)?(zrób|stwórz|utwórz|napisz|zapisz|przygotuj|dodaj|make|create|add|start)?\s*(?:mi\s+|do\s+|to\s+|me\s+)?(?:nową\s+|a\s+|an\s+|the\s+|my\s+)?""" +
        """(?:list[aęy](?:\s+(zakupów|zakupy|zakupową|zadań|rzeczy\s+do\s+(?:kupienia|zrobienia|zabrania|spakowania)))?|(shopping|grocery|to-?do|task)?\s*list)(?!\p{L})""",
    RegexOption.IGNORE_CASE,
)
private val COMMA = Regex("""(?<!\d),|,(?!\d)|;|(?<!\p{L})(?:przecinek|comma)(?!\p{L})""", RegexOption.IGNORE_CASE)
private val BREAK = Regex("""\n|[.!?:](?=\s|$)|(?<=\s)(?:i|oraz|potem|następnie|jeszcze|and|then)(?=\s)""", RegexOption.IGNORE_CASE)

/** null = zwykły tekst, nie polecenie. Nowe linie w [text] to przerwy w mówieniu. */
fun spokenList(text: String): SpokenList? {
    val command = COMMAND.find(text) ?: return null
    val (verb, polish, english) = command.destructured
    if (verb.isEmpty() && polish.isEmpty() && english.isEmpty()) return null // „Lista gości jest długa”
    val rest = text.substring(command.range.last + 1).trim { !it.isLetterOrDigit() }
    // Gdy są przecinki, produkty już są rozdzielone. Bez nich sama „lista” i lista zakupów dzielą się na słowa, bo to zwykle produkty.
    val split = !command.value.endsWith("list", true) && (polish.isEmpty() || polish.startsWith("zakup", true) || polish.endsWith("kupienia", true))
    val chunks = rest.split(COMMA).flatMap { it.split(BREAK) }
    val items = (if (split && !COMMA.containsMatchIn(rest)) chunks.flatMap(::products) else chunks)
        .map { i -> i.trim { !it.isLetterOrDigit() && it !in "%)" }.replaceFirstChar(Char::uppercase) }.filter { it.isNotEmpty() }
    if (items.isEmpty()) return null
    val title = when {
        polish.isNotEmpty() -> "Lista ${if (polish.startsWith("zakup", true)) "zakupów" else polish.lowercase()}"
        english.isNotEmpty() -> "${english.lowercase().replaceFirstChar(Char::uppercase)} list"
        else -> ""
    }
    return SpokenList(title, items)
}

private val AMOUNT = Regex(
    """\d+(?:[.,]\d+)?|pół|półtora|ćwierć|jeden|jedna|jedno|jedną|dwa|dwie|trzy|cztery|pięć|sześć|siedem|osiem|dziewięć|dziesięć|dwanaście|piętnaście|dwadzieścia|kilka|parę|""" +
        """kg|kilo|kilogram\p{L}*|gram\p{L}*|dag|deko|l|ml|litr\p{L}*|butelk\p{L}*|karton\p{L}*|pacz\p{L}*|opakowa\p{L}*|pusz\p{L}*|słoi\p{L}*|kost\p{L}*|główk\p{L}*|pęcz\p{L}*|wor\p{L}*|zgrzew\p{L}*|tablicz\p{L}*|bochen\p{L}*|sztuk\p{L}*""",
    RegexOption.IGNORE_CASE,
)
private val PREPOSITION = Regex("do|z|ze|na|bez|w|dla|od", RegexOption.IGNORE_CASE)
private val ADJECTIVE = Regex(
    """(?:\p{L}+ow|\p{L}+(?:ow|ej|ń|l)sk|śląsk|żółt|biał|czarn|czerwon|zielon|śwież|kiszon|wędzon|mielon|suszon|mrożon|gotowan|gazowan|niegazowan|mineraln|naturaln|słodk|gorzk|mleczn|ostr|chud|tłust|mał|duż|morsk)""" +
        """(?:y|i|a|e|ie|ego|iego|ej|iej|ych|ich|ą)""",
    RegexOption.IGNORE_CASE,
)

/**
 * „dwa kilo ziemniaków masło orzechowe chleb” na trzy produkty.
 * ponytail: końcówki zamiast słownika, więc nazwy z dwóch rzeczowników („ser feta”) się rozpadną; pewny podział dają przecinki.
 */
private fun products(chunk: String): List<String> {
    val words = chunk.trim().split(Regex("""\s+""")).filter { it.isNotEmpty() }
    val out = mutableListOf<String>()
    var glue = false // następne słowo należy do ostatniego produktu
    for ((i, word) in words.withIndex()) {
        val previous = words.getOrNull(i - 1)
        val preposition = PREPOSITION.matches(word)
        val describes = ADJECTIVE.matches(word)
        val last = i == words.lastIndex
        val back = previous != null && (glue || preposition || words.drop(i).all(AMOUNT::matches) || describes && (last || agrees(previous, word)))
        if (back) out[out.lastIndex] += " $word" else out += word
        glue = preposition || AMOUNT.matches(word) || describes && !back
    }
    return out
}

/** Czy przymiotnik pasuje rodzajem do słowa przed nim: „woda gazowana”, ale „mleko | czerwona papryka”. */
private fun agrees(noun: String, adjective: String): Boolean = when {
    ADJECTIVE.matches(noun) -> true
    adjective.endsWith("a") -> noun.endsWith("a")
    adjective.endsWith("ą") -> noun.endsWith("ę")
    adjective.endsWith("e") -> noun.last() in "oeiy"
    adjective.last() in "yi" -> noun.last() !in "aąeęioóuy"
    else -> true // „ogórków kiszonych”
}

/** Dyktowana lista przedłuża listę z końca notatki; poza tym nowy tekst to osobny akapit. */
fun appendText(content: String, text: String): String {
    if (content.isBlank()) return text
    val same = Line.parse(text.substringBefore("\n")).checked != null && Line.parse(content.trimEnd().substringAfterLast("\n")).checked != null
    return content.trimEnd() + (if (same) "\n" else "\n\n") + text
}
