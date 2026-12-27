package pl.karteczki

import org.junit.Assert.assertEquals
import org.junit.Test

class ChecklistTest {
    /** "a", "b+" zrobione, " c" podpunkt, "#x" zwykły tekst */
    private fun parse(s: String) = s.split(",").map {
        val t = it.trim().removeSuffix("+")
        if (t.startsWith("#")) Line(t) else Line(t, it.endsWith("+"), it.takeWhile { c -> c == ' ' } + "- ")
    }
    private fun List<Line>.show() = joinToString(",") { it.prefix.dropLast(2).takeIf { _ -> it.checked != null }.orEmpty() + it.text + if (it.checked == true) "+" else "" }
    private fun List<Line>.key(t: String) = first { it.text == t }.key
    private fun moved(s: String, what: String, target: String, after: Boolean) = parse(s).let { move(it, it.key(what), it.key(target), after)?.show() }

    @Test fun zrobioneNaDole() {
        assertEquals("b,c,a+,#x,e,d+", arrange(parse("a+,b,c,#x,d+,e")).show())
        assertEquals("a, d, c+,b+, e+", arrange(parse("b+, e+,a, c+, d")).show())
        assertEquals("a+, b,c", arrange(parse("a+, b,c")).show()) // niezrobiony podpunkt trzyma rodzica na górze
    }

    @Test fun przenoszenie() {
        assertEquals("b,a, c", moved("a, c,b", "b", "a", false))
        assertEquals("b,a, c", moved("a, c,b", "a", "b", true))
        assertEquals(null, moved("b,a, c", "b", "a", true)) // nie przejmuje cudzego podpunktu
        assertEquals("a, c,b", moved("b,a, c", "b", "c", true))
        assertEquals("a,#x,b", moved("a,b,#x", "b", "#x", true))
        assertEquals(null, moved("b+,a", "a", "b", false)) // na ekranie bez zmian, więc plik też nie
        val l = parse("a,b+,c")
        assertEquals("b+,c,a", step(l, l.key("a"), true)!!.show())
        assertEquals("c,a,b+", step(l, l.key("c"), false)!!.show())
        assertEquals(null, step(l, l.key("a"), false))
    }

    @Test fun usuwanieIDodawanie() {
        assertEquals("a+, b,#x", removeDone(parse("a+, b, c+,d+, e+,#x")).show())
        assertEquals("a, c+,n,b+", addItem(parse("a, c+,b+"), Line("n", false)).show())
        assertEquals("a,#x,b+, c+,n", addItem(parse("a,#x,b+, c+"), Line("n", false)).show())
        assertEquals("#x,n", addItem(parse("#x"), Line("n", false)).show())
    }
}
