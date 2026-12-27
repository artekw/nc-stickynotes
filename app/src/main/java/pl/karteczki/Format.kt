package pl.karteczki

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue

// Operacje paska formatowania na źródle Markdown.

private val BLOCK = Regex("""^(\s*)(#{1,6}\s+|[-*+]\s+|\d+[.)]\s+|>\s?)?(.*)$""")
private val ITEM = Regex("""^(\s*)(?:([-*+])|(\d+)([.)]))\s+(.*)$""")

/** Pogrubienie, kursywa, skreślenie, kod: włącza [mark] wokół zaznaczenia albo go zdejmuje. */
fun toggleInline(v: TextFieldValue, mark: String): TextFieldValue {
    val s = v.text
    var a = v.selection.min
    var b = v.selection.max
    while (a < b && s[a].isWhitespace()) a++
    while (b > a && s[b - 1].isWhitespace()) b--
    if (s.substring(a, b).contains("\n")) { // znacznik nie może obejmować kilku linii
        val lines = s.substring(a, b).split("\n").joinToString("\n") { if (it.isBlank()) it else "$mark$it$mark" }
        return v.replace(a, b, lines, TextRange(a, a + lines.length))
    }
    val n = mark.length
    // "*" i "**" różnią się tylko liczbą gwiazdek, więc licz cały ciąg
    fun has(run: Int) = if (mark == "*") run % 2 == 1 else run >= n
    val before = s.substring(0, a).takeLastWhile { it == mark[0] }.length
    val after = s.substring(b).takeWhile { it == mark[0] }.length
    if (has(before) && has(after)) return v.replace(a - n, b + n, s.substring(a, b), TextRange(a - n, b - n))
    val inner = s.substring(a, b)
    val lead = inner.takeWhile { it == mark[0] }.length
    if (inner.length > 2 * n && has(lead) && has(inner.takeLastWhile { it == mark[0] }.length)) {
        return v.replace(a, b, inner.substring(n, inner.length - n), TextRange(a, b - 2 * n))
    }
    return v.replace(a, b, "$mark$inner$mark", TextRange(a + n, b + n))
}

fun insertLink(v: TextFieldValue): TextFieldValue {
    val (a, b) = v.selection.min to v.selection.max
    val text = v.text.substring(a, b)
    return if ("://" in text) v.replace(a, b, "[]($text)", TextRange(a + 1))
    else v.replace(a, b, "[$text](https://)", if (text.isEmpty()) TextRange(a + 1) else TextRange(a + text.length + 11))
}

/** Nagłówek przechodzi # → ## → ### → brak; "- " i "> " włączają się i wyłączają. */
fun toggleBlock(v: TextFieldValue, mark: String) = mapLines(v) { lines ->
    val current = blockOf(lines.first())
    val new = when {
        mark != "#" -> if (lines.filter { it.isNotBlank() }.let { l -> l.isNotEmpty() && l.all { blockOf(it) == mark } }) "" else "$mark "
        current.startsWith("#") -> if (current.length < 3) "$current# " else ""
        else -> "# "
    }
    lines.map { if (it.isBlank() && lines.size > 1) it else BLOCK.find(it)!!.destructured.let { (indent, _, text) -> "$indent$new$text" } }
}

/** "#", "##", "-", ">" albo "" dla zwykłej linii. */
fun blockOf(line: String): String = BLOCK.find(line)?.groupValues?.get(2).orEmpty().trim().let { if (it == "*" || it == "+") "-" else it }

fun currentLine(v: TextFieldValue) = v.text.substring(v.text.lastIndexOf('\n', v.selection.min - 1) + 1).substringBefore("\n")

fun indent(v: TextFieldValue, more: Boolean) = mapLines(v) { l -> l.map { indent(it, more) } }
fun indent(prefix: String, more: Boolean) = if (more) "  $prefix" else prefix.removePrefix("\t").let { it.drop(it.take(2).takeWhile { c -> c == ' ' }.length) }

fun toCheckboxes(v: TextFieldValue) = mapLines(v) { lines ->
    lines.map { if (it.isBlank() && lines.size > 1) it else BLOCK.find(it)!!.destructured.let { (indent, _, text) -> "$indent- [ ] $text" } }
}

/** Enter na liście zaczyna kolejny punkt, a na pustym punkcie kończy listę. */
fun continueList(old: TextFieldValue, new: TextFieldValue): TextFieldValue {
    val at = new.selection.start
    if (!new.selection.collapsed || at == 0 || new.text.length != old.text.length + 1 || new.text[at - 1] != '\n') return new
    if (new.text.removeRange(at - 1, at) != old.text) return new
    val start = new.text.lastIndexOf('\n', at - 2) + 1
    val (indent, bullet, number, dot, text) = ITEM.find(new.text.substring(start, at - 1))?.destructured ?: return new
    if (text.isBlank()) return new.replace(start, at, "", TextRange(start))
    val mark = indent + if (bullet.isNotEmpty()) "$bullet " else "${(number.toLongOrNull() ?: return new) + 1}$dot "
    return new.replace(at, at, mark, TextRange(at + mark.length))
}

private fun TextFieldValue.replace(from: Int, to: Int, with: String, selection: TextRange) =
    TextFieldValue(text.replaceRange(from, to, with), selection)

private fun mapLines(v: TextFieldValue, f: (List<String>) -> List<String>): TextFieldValue {
    val start = v.text.lastIndexOf('\n', v.selection.min - 1) + 1
    val end = v.text.indexOf('\n', v.selection.max).let { if (it < 0) v.text.length else it }
    val old = v.text.substring(start, end)
    val new = f(old.split("\n")).joinToString("\n")
    val selection = if (v.selection.collapsed) TextRange((v.selection.start + new.length - old.length).coerceIn(start, start + new.length))
    else TextRange(start, start + new.length)
    return v.replace(start, end, new, selection)
}
