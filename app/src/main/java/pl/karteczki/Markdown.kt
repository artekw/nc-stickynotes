package pl.karteczki

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.em

private val BLOCK = Regex("""^(#{1,6}\s+|\s*[-*+]\s+|>\s?)(.*)$""")
private val INLINE = Regex(
    """(\*\*|__|~~)(?=\S)(.+?)(?<=\S)\1|(`)([^`]+)`|(?<![\w*])\*(?=[^\s*])([^*]+?)(?<=\S)\*(?![\w*])|(?<![\w_])_(?=[^\s_])([^_]+?)(?<=\S)_(?![\w_])|\[([^\]]+)]\(([^)\s]+)\)"""
)

/** Znacznik w źródle, który podgląd chowa albo zastępuje innym tekstem. */
class Cut(val start: Int, val end: Int, val with: String = "")

/**
 * Podgląd w edytorze: znaczniki widać tylko w liniach z kursorem ([active] = zaznaczenie, null = pole nieaktywne).
 * Zdjęcia z notatki znikają z tekstu, bo pokazuje je pasek miniatur.
 */
fun preview(text: String, active: TextRange?, accent: Color, dim: Color): TransformedText {
    val cuts = ArrayList<Cut>()
    val full = markdown(text, true, accent, dim, cuts)
    val pictures = IMAGE.findAll(text).filter { "://" !in it.groupValues[1] }.map { Cut(it.range.first, it.range.last + 1) }.toList()
    val from = active?.let { text.lastIndexOf('\n', it.min.coerceAtMost(text.length) - 1) + 1 } ?: -1
    val to = active?.let { text.indexOf('\n', it.max.coerceAtMost(text.length)).let { end -> if (end < 0) text.length else end } } ?: -1
    val hidden = (cuts.filter { c -> pictures.none { c.start < it.end && it.start < c.end } } + pictures)
        .filter { active == null || it.end <= from || it.start > to }.sortedBy { it.start }

    val out = StringBuilder()
    val toOut = IntArray(text.length + 1)
    val toSource = ArrayList<Int>(text.length + 1)
    var at = 0
    fun copy(until: Int) {
        while (at < until) {
            toOut[at] = out.length
            toSource += at
            out.append(text[at++])
        }
    }
    for (c in hidden) {
        copy(c.start)
        while (at < c.end) toOut[at++] = out.length
        c.with.forEach { _ -> toSource += c.start }
        out.append(c.with)
    }
    copy(text.length)
    toOut[text.length] = out.length
    toSource += text.length
    val spans = full.spanStyles.map { AnnotatedString.Range(it.item, toOut[it.start], toOut[it.end]) }.filter { it.start < it.end }
    return TransformedText(AnnotatedString(out.toString(), spans), object : OffsetMapping {
        override fun originalToTransformed(offset: Int) = toOut[offset]
        override fun transformedToOriginal(offset: Int) = toSource[offset]
    })
}

private val URL = Regex("""https?://[^\s)>\]]+""")
fun linkIn(line: String) = URL.find(line)?.value

/**
 * ponytail: tylko nagłówki, listy, cytaty, pogrubienie, kursywa, skreślenie, kod i linki; tabele i bloki ``` zostają tekstem.
 *
 * [markers] = true zachowuje znak w znak tekst źródłowy (edytor), false ukrywa znaczniki (karta na liście).
 */
fun markdown(text: String, markers: Boolean, accent: Color, dim: Color, cuts: MutableList<Cut>? = null): AnnotatedString = buildAnnotatedString {
    fun marker(s: String) {
        if (!markers) return
        cuts?.add(Cut(length, length + s.length))
        withStyle(SpanStyle(dim)) { append(s) }
    }

    fun inline(s: String) {
        var at = 0
        for (m in INLINE.findAll(s)) {
            append(s.substring(at, m.range.first))
            at = m.range.last + 1
            val g = m.groupValues
            fun wrap(mark: String, style: SpanStyle, body: () -> Unit) {
                marker(mark)
                withStyle(style) { body() }
                marker(mark)
            }
            when {
                g[1] == "~~" -> wrap("~~", SpanStyle(textDecoration = TextDecoration.LineThrough)) { inline(g[2]) }
                g[1].isNotEmpty() -> wrap(g[1], SpanStyle(fontWeight = FontWeight.Bold)) { inline(g[2]) }
                g[3].isNotEmpty() -> wrap("`", SpanStyle(fontFamily = FontFamily.Monospace)) { append(g[4]) }
                g[5].isNotEmpty() -> wrap("*", SpanStyle(fontStyle = FontStyle.Italic)) { inline(g[5]) }
                g[6].isNotEmpty() -> wrap("_", SpanStyle(fontStyle = FontStyle.Italic)) { inline(g[6]) }
                else -> {
                    marker("[")
                    withStyle(SpanStyle(accent, textDecoration = TextDecoration.Underline)) { append(g[7]) }
                    marker("](${g[8]})")
                }
            }
        }
        append(s.substring(at))
    }

    text.split("\n").forEachIndexed { i, raw ->
        if (i > 0) append("\n")
        val item = Line.parse(raw)
        val block = BLOCK.find(raw)
        when {
            item.checked != null && !markers -> {
                append(if (item.checked) "☑ " else "☐ ")
                val style = if (item.checked) SpanStyle(dim, textDecoration = TextDecoration.LineThrough) else SpanStyle()
                withStyle(style) { inline(item.text) }
            }
            block == null -> inline(raw)
            else -> {
                val (mark, rest) = block.destructured
                when (mark.trim().first()) {
                    '#' -> withStyle(SpanStyle(fontWeight = FontWeight.Bold, fontSize = (1.55 - 0.15 * mark.trim().length.coerceAtMost(3)).em)) { marker(mark); inline(rest) }
                    '>' -> withStyle(SpanStyle(dim, fontStyle = FontStyle.Italic)) { marker(mark); inline(rest) }
                    else -> {
                        if (markers) {
                            val at = length + mark.indexOfFirst { !it.isWhitespace() }
                            cuts?.add(Cut(at, at + 1, "•"))
                            withStyle(SpanStyle(dim)) { append(mark) }
                        } else append(mark.takeWhile { it == ' ' } + "• ")
                        inline(rest)
                    }
                }
            }
        }
    }
}
