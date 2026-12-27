package pl.karteczki

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.em

private val BLOCK = Regex("""^(#{1,6}\s+|\s*[-*+]\s+|>\s?)(.*)$""")
private val INLINE = Regex(
    """(\*\*|__|~~)(?=\S)(.+?)(?<=\S)\1|(`)([^`]+)`|(?<![\w*])\*(?=[^\s*])([^*]+?)(?<=\S)\*(?![\w*])|(?<![\w_])_(?=[^\s_])([^_]+?)(?<=\S)_(?![\w_])|\[([^\]]+)]\(([^)\s]+)\)"""
)

/**
 * ponytail: tylko nagłówki, listy, cytaty, pogrubienie, kursywa, skreślenie, kod i linki; tabele i bloki ``` zostają tekstem.
 *
 * [markers] = true zachowuje znak w znak tekst źródłowy (edytor), false ukrywa znaczniki (karta na liście).
 */
fun markdown(text: String, markers: Boolean, accent: Color, dim: Color): AnnotatedString = buildAnnotatedString {
    fun marker(s: String) { if (markers) withStyle(SpanStyle(dim)) { append(s) } }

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
                        if (markers) marker(mark) else append(mark.takeWhile { it == ' ' } + "• ")
                        inline(rest)
                    }
                }
            }
        }
    }
}
