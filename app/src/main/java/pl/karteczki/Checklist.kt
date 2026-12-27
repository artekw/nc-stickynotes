package pl.karteczki

private val Line.depth get() = prefix.takeWhile { it == ' ' || it == '\t' }.length

/** Koniec pozycji [i] razem z jej podpunktami. */
private fun List<Line>.treeEnd(i: Int): Int {
    if (this[i].checked == null) return i + 1
    var end = i + 1
    while (end < size && this[end].checked != null && this[end].depth > this[i].depth) end++
    return end
}

fun List<Line>.tree(key: Long): List<Line> = indexOfFirst { it.key == key }.let { if (it < 0) emptyList() else subList(it, treeEnd(it)) }

private fun List<Line>.done() = all { it.checked == true }

/**
 * Kolejność na ekranie: zrobione pozycje na dole swojej listy. W pliku nic się nie przestawia,
 * więc odznaczona pozycja wraca na miejsce. Pozycja z niezrobionym podpunktem nie jest zrobiona.
 */
fun arrange(lines: List<Line>): List<Line> = buildList {
    var i = 0
    while (i < lines.size) {
        if (lines[i].checked == null) add(lines[i++])
        else {
            val trees = mutableListOf<List<Line>>()
            while (i < lines.size && lines[i].checked != null) lines.treeEnd(i).let { trees += lines.subList(i, it); i = it }
            val (done, todo) = trees.partition { it.done() }
            for (tree in todo + done) {
                add(tree.first())
                addAll(arrange(tree.drop(1)))
            }
        }
    }
}

/** Przenosi pozycję z podpunktami przed lub za [target]; null, gdy nic by to nie zmieniło albo rozbiło cudze podpunkty. */
fun move(lines: List<Line>, key: Long, target: Long, after: Boolean): List<Line>? {
    val tree = lines.tree(key).ifEmpty { return null }
    val rest = lines - tree.toSet()
    val at = rest.indexOfFirst { it.key == target }.also { if (it < 0) return null } + if (after) 1 else 0
    val next = rest.getOrNull(at)
    if (next?.checked != null && next.depth > tree.first().depth) return null
    val new = rest.take(at) + tree + rest.drop(at)
    return new.takeIf { arrange(it) != arrange(lines) }
}

/** Najbliższe możliwe przesunięcie o jeden krok, dla czytników ekranu. */
fun step(lines: List<Line>, key: Long, down: Boolean): List<Line>? {
    val rows = arrange(lines)
    val tree = lines.tree(key).toSet()
    val i = rows.indexOfFirst { it.key == key }
    return (if (down) rows.drop(i) else rows.take(i).asReversed()).filter { it !in tree }.firstNotNullOfOrNull { move(lines, key, it.key, down) }
}

fun removeDone(lines: List<Line>) = lines.filterIndexed { i, l -> l.checked != true || !lines.subList(i, lines.treeEnd(i)).done() }

/** Nowa pozycja na końcu niezrobionych z ostatniej listy. */
fun addItem(lines: List<Line>, new: Line): List<Line> {
    val end = lines.indexOfLast { it.checked != null } + 1
    val start = lines.take(end).indexOfLast { it.checked == null } + 1
    val list = lines.subList(start, end)
    val last = arrange(list).lastOrNull { it.checked == false } ?: list.firstOrNull() ?: return lines + new
    val at = if (last.checked == false) lines.indexOf(last).let { lines.treeEnd(it) } else end
    return lines.take(at) + new.copy(prefix = last.prefix) + lines.drop(at)
}
