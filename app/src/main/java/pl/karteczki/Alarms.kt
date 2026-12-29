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
import java.time.LocalDateTime
import java.time.ZoneId

object Reminders {
    private const val CHANNEL = "reminders"

    /**
     * Pokazuje to, co stało się wymagalne od poprzedniego wywołania, i ustawia jeden alarm na najbliższy termin.
     * Wywoływane po każdej zmianie notatek, przez alarm i po restarcie telefonu, więc nic nie trzeba pamiętać osobno.
     */
    fun update(context: Context, notes: List<Note>, now: LocalDateTime = LocalDateTime.now()) {
        val zone = ZoneId.systemDefault()
        for (note in dueReminders(context, notes, now)) notify(context, note)

        val alarms = context.getSystemService(AlarmManager::class.java)
        val alarm = PendingIntent.getBroadcast(context, 0, Intent(context, ReminderReceiver::class.java), PendingIntent.FLAG_IMMUTABLE)
        val next = notes.mapNotNull { Reminder.parse(it.reminder)?.next(now) }.minOrNull()?.atZone(zone)?.toInstant()?.toEpochMilli()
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
        val body = note.plainText()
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
