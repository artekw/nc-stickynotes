package pl.karteczki

import androidx.compose.ui.graphics.Color
import java.time.DateTimeException
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit

val REPEATS = listOf("" to R.string.repeat_once, "daily" to R.string.repeat_daily, "weekly" to R.string.repeat_weekly, "monthly" to R.string.repeat_monthly, "yearly" to R.string.repeat_yearly)

/** Czas lokalny bez strefy: „9:00” zostaje 9:00 także po podróży. W pliku: "2026-11-10T18:00 weekly". */
data class Reminder(val at: LocalDateTime, val repeat: String = "") {
    override fun toString() = "${at.truncatedTo(ChronoUnit.MINUTES)} $repeat".trim()

    /** Pierwszy termin później niż [after]; null, gdy jednorazowe już minęło. */
    fun next(after: LocalDateTime): LocalDateTime? {
        if (at > after) return at
        val unit = when (repeat) {
            "daily" -> ChronoUnit.DAYS
            "weekly" -> ChronoUnit.WEEKS
            "monthly" -> ChronoUnit.MONTHS
            "yearly" -> ChronoUnit.YEARS
            else -> return null
        }
        // Liczone zawsze od daty początkowej, więc 31. dzień miesiąca nie przesuwa się na stałe na 28.
        return generateSequence(unit.between(at, after)) { it + 1 }.map { at.plus(it, unit) }.first { it > after }
    }

    /** Najbliższy termin, a dla minionego jednorazowego — ten miniony. */
    fun text(context: Context): String = formatTime(context, next(LocalDateTime.now()) ?: at)

    companion object {
        fun parse(s: String): Reminder? = try {
            s.split(" ").let { p -> Reminder(LocalDateTime.parse(p[0]), p.getOrElse(1) { "" }.takeIf { r -> REPEATS.any { it.first == r } }.orEmpty()) }
        } catch (_: DateTimeException) {
            null
        }
    }
}

/** Notatki, których termin nadszedł od poprzedniego wywołania. */
fun dueReminders(context: Context, notes: List<Note>, now: LocalDateTime): List<Note> {
    val zone = ZoneId.systemDefault()
    val prefs = context.prefs("ui")
    val nowMillis = now.atZone(zone).toInstant().toEpochMilli()
    val checked = prefs.getLong("checked", nowMillis).coerceAtMost(nowMillis)
    val since = Instant.ofEpochMilli(checked).atZone(zone).toLocalDateTime()
    prefs.edit { putLong("checked", nowMillis) }
    return notes.filter { n -> Reminder.parse(n.reminder)?.next(since)?.let { it <= now } == true }
}

/** Treść powiadomienia, bez znaczników Markdown. */
fun Note.plainText() = markdown(content.replace(IMAGE, "").trim().take(500), false, Color.Unspecified, Color.Unspecified).text
