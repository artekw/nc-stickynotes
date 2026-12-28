package pl.karteczki

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SpokenListTest {
    private fun check(text: String, vararg items: String) = assertEquals(items.toList(), spokenList(text)?.items)

    @Test fun `przecinki i spojniki rozdzielaja produkty`() {
        check("Zrób listę zakupów, mleko, ser feta, 1,5 litra soku i chleb.", "Mleko", "Ser feta", "1,5 litra soku", "Chleb")
        check("zrób listę zakupów mleko przecinek ser feta", "Mleko", "Ser feta")
    }

    @Test fun `bez przecinkow dzieli na slowa, ale trzyma nazwy razem`() {
        check("zrób listę zakupów mleko chleb masło", "Mleko", "Chleb", "Masło")
        check("Zrób listę zakupów mleko chleb i masło", "Mleko", "Chleb", "Masło")
        check("lista zakupów dwa kilo ziemniaków masło orzechowe 10 jajek płyn do naczyń ser żółty", "Dwa kilo ziemniaków", "Masło orzechowe", "10 jajek", "Płyn do naczyń", "Ser żółty")
        check("zrób listę zakupów mleko czerwona papryka woda gazowana papier toaletowy", "Mleko", "Czerwona papryka", "Woda gazowana", "Papier toaletowy")
        check("zrób listę zakupów banany śmietana makarony cytryna kluski", "Banany", "Śmietana", "Makarony", "Cytryna", "Kluski")
        check("zrób listę zakupów chleb mleko dwa litry", "Chleb", "Mleko dwa litry")
    }

    @Test fun `wystarczy samo zrob liste`() {
        check("Zrób listę mleko chleb masło orzechowe", "Mleko", "Chleb", "Masło orzechowe")
        check("Zrób listę. Mleko, ser feta.", "Mleko", "Ser feta")
        check("make a list milk and peanut butter", "Milk", "Peanut butter")
    }

    @Test fun `inne listy dziela sie tylko w przerwach`() {
        check("Zrób listę zadań\nzadzwonić do mamy\nkupić kwiaty", "Zadzwonić do mamy", "Kupić kwiaty")
        check("Make a shopping list: milk, peanut butter and bread", "Milk", "Peanut butter", "Bread")
        assertEquals("Lista zadań", spokenList("zrób listę zadań pranie")!!.title)
        assertEquals("Lista zakupów", spokenList("dodaj do listy zakupów pranie")!!.title)
        assertEquals("", spokenList("zrób listę\npranie")!!.title)
    }

    @Test fun `zwykly tekst zostaje tekstem`() {
        for (t in listOf("Lista gości jest długa", "Kup mleko, chleb", "Listonosz był rano", "Zrób listę zakupów", "Zrób obiad")) assertNull(t, spokenList(t))
    }

    @Test fun `lista dopisuje sie do listy`() {
        assertEquals("- [ ] a\n- [ ] B", appendText("- [ ] a\n", spokenList("dodaj do listy b")!!.content))
        assertEquals("tekst\n\n- [ ] B", appendText("tekst", "- [ ] B"))
    }
}
