package pl.karteczki

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.text.format.DateUtils
import androidx.compose.ui.graphics.Color
import androidx.core.content.edit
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
    fun text(context: Context): String = DateUtils.formatDateTime(
        context, (next(LocalDateTime.now()) ?: at).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(),
        DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_ALL,
    )

    companion object {
        fun parse(s: String): Reminder? = try {
            s.split(" ").let { p -> Reminder(LocalDateTime.parse(p[0]), p.getOrElse(1) { "" }.takeIf { r -> REPEATS.any { it.first == r } }.orEmpty()) }
        } catch (_: DateTimeException) {
            null
        }
    }
}

object Reminders {
    private const val CHANNEL = "reminders"

    /**
     * Pokazuje to, co stało się wymagalne od poprzedniego wywołania, i ustawia jeden alarm na najbliższy termin.
     * Wywoływane po każdej zmianie notatek, przez alarm i po restarcie telefonu, więc nic nie trzeba pamiętać osobno.
     */
    fun update(context: Context, notes: List<Note>, now: LocalDateTime = LocalDateTime.now()) {
        val zone = ZoneId.systemDefault()
        val prefs = context.getSharedPreferences("ui", Context.MODE_PRIVATE)
        val nowMillis = now.atZone(zone).toInstant().toEpochMilli()
        val checked = prefs.getLong("checked", nowMillis).coerceAtMost(nowMillis)
        val since = Instant.ofEpochMilli(checked).atZone(zone).toLocalDateTime()
        val reminders = notes.mapNotNull { n -> Reminder.parse(n.reminder)?.let { n to it } }

        for ((note, r) in reminders) if (r.next(since)?.let { it <= now } == true) notify(context, note)
        prefs.edit { putLong("checked", nowMillis) }

        val alarms = context.getSystemService(AlarmManager::class.java)
        val alarm = PendingIntent.getBroadcast(context, 0, Intent(context, ReminderReceiver::class.java), PendingIntent.FLAG_IMMUTABLE)
        val next = reminders.mapNotNull { it.second.next(now) }.minOrNull()?.atZone(zone)?.toInstant()?.toEpochMilli()
        when {
            next == null -> alarms.cancel(alarm)
            Build.VERSION.SDK_INT >= 31 && !alarms.canScheduleExactAlarms() -> alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, alarm)
            else -> alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, alarm)
        }
    }

    private fun notify(context: Context, note: Note) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, context.getString(R.string.reminders), NotificationManager.IMPORTANCE_HIGH))
        val open = Intent(context, MainActivity::class.java).setAction(MainActivity.OPEN).putExtra(MainActivity.OPEN, note.id)
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val body = markdown(note.content.replace(IMAGE, "").trim().take(500), false, Color.Unspecified, Color.Unspecified).text
        manager.notify(
            note.id.hashCode(),
            Notification.Builder(context, CHANNEL).setSmallIcon(R.drawable.ic_bell).setColor(0xFFC4572A.toInt())
                .setContentTitle(note.title.ifEmpty { deriveTitle(note.content) }).setContentText(body)
                .setStyle(Notification.BigTextStyle().bigText(body)).setCategory(Notification.CATEGORY_REMINDER).setAutoCancel(true)
                .setContentIntent(PendingIntent.getActivity(context, note.id.hashCode(), open, flags)).build(),
        )
    }
}

/** Alarm, restart telefonu, aktualizacja aplikacji, zmiana czasu lub strefy. */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        context.repo.refresh(pending::finish)
    }
}
