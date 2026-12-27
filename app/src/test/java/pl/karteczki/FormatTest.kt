package pl.karteczki

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import org.junit.Assert.assertEquals
import org.junit.Test

class FormatTest {
    /** Zaznaczenie jako [ ] albo kursor jako |. */
    private fun v(s: String): TextFieldValue {
        val a = s.indexOfAny(charArrayOf('⟦', '|'))
        val b = if (s[a] == '|') a else s.indexOf('⟧') - 1
        return TextFieldValue(s.filterNot { it in "⟦⟧|" }, TextRange(a, b))
    }

    private fun show(v: TextFieldValue) = if (v.selection.collapsed) StringBuilder(v.text).insert(v.selection.min, "|").toString()
    else StringBuilder(v.text).insert(v.selection.max, "⟧").insert(v.selection.min, "⟦").toString()

    private fun check(from: String, to: String, f: (TextFieldValue) -> TextFieldValue) = assertEquals(from, to, show(f(v(from))))

    @Test fun `znaczniki w linii`() {
        check("a ⟦b⟧ c", "a **⟦b⟧** c") { toggleInline(it, "**") }
        check("a **⟦b⟧** c", "a ⟦b⟧ c") { toggleInline(it, "**") }
        check("a ⟦**b**⟧ c", "a ⟦b⟧ c") { toggleInline(it, "**") }
        check("**⟦b⟧**", "***⟦b⟧***") { toggleInline(it, "*") }
        check("***⟦b⟧***", "**⟦b⟧**") { toggleInline(it, "*") }
        check("***⟦b⟧***", "*⟦b⟧*") { toggleInline(it, "**") }
        check("*⟦b⟧*", "***⟦b⟧***") { toggleInline(it, "**") }
        check("a⟦ b ⟧c", "a ~~⟦b⟧~~ c") { toggleInline(it, "~~") }
        check("a|", "a`|`") { toggleInline(it, "`") }
        check("a`|`", "a|") { toggleInline(it, "`") }
        check("⟦a\n\nb⟧", "⟦*a*\n\n*b*⟧") { toggleInline(it, "*") }
    }

    @Test fun `linie`() {
        check("a\nb|", "a\n# b|") { toggleBlock(it, "#") }
        check("## b|", "### b|") { toggleBlock(it, "#") }
        check("### b|", "b|") { toggleBlock(it, "#") }
        check("⟦a\n- b⟧", "⟦- a\n- b⟧") { toggleBlock(it, "-") }
        check("⟦- a\n- b⟧\nc", "⟦a\nb⟧\nc") { toggleBlock(it, "-") }
        check("|", "> |") { toggleBlock(it, ">") }
        check("- a|", "  - a|") { indent(it, true) }
        check("  - a|", "- a|") { indent(it, false) }
        check("|a", "|a") { indent(it, false) }
        check("- a|\nb", "- [ ] a|\nb", ::toCheckboxes)
    }

    @Test fun `odnosnik`() {
        check("⟦a⟧", "[a](https://|)", ::insertLink)
        check("⟦https://a.pl⟧", "[|](https://a.pl)", ::insertLink)
    }

    @Test fun `enter kontynuuje liste`() {
        fun enter(from: String, to: String) = check(from, to) { old ->
            val at = old.selection.start
            continueList(old, TextFieldValue(old.text.replaceRange(at, at, "\n"), TextRange(at + 1)))
        }
        enter("- a|", "- a\n- |")
        enter("  9. a|\nx", "  9. a\n  10. |\nx")
        enter("- a\n- |", "- a\n|")
        enter("a|", "a\n|")
        enter("|", "\n|")
        check("- a|", "- a|") { continueList(it, it) }
    }
}
