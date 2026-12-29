package com.harringa.mytime.reminder

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.database.sqlite.SQLiteException
import android.util.Log
import androidx.annotation.VisibleForTesting
import com.harringa.mytime.Preferences
import com.harringa.mytime.daysOfEachList
import com.harringa.mytime.repository.CheckInContentProvider
import com.harringa.mytime.repository.TimeList
import com.harringa.mytime.saveScope
import com.harringa.mytime.ui.CheckInList
import com.harringa.mytime.withoutMessages
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZonedDateTime
import kotlinx.coroutines.launch

private const val TAG = "Reminders"

private const val FILE = "reminders"
private const val LEFT_SOMETHING = "leftSomething"
private const val PLANNED = "planned-"
private const val SHOWN = "shown-"

/**
 * The reminders before a daily target: a notification for each list that has one, once a day.
 *
 * Everything is worked out anew at each [look], from what is saved and the time it is. There is a look after every change
 * ([com.harringa.mytime.somethingHasChanged]), when the app opens, when an alarm goes off, and after what takes the alarms
 * away or moves the clock ([ReminderReceiver]). So an alarm says nothing about what there is to show: it only makes the app look.
 *
 * With no reminder switched on, there is no alarm, no notification channel, and nothing for Android to start.
 */
internal class Reminders(
    private val context: Context,
    private val checkIns: CheckInContentProvider = CheckInContentProvider.getInstance(context),
) {
    private val preferences = Preferences(context)
    private val saved = savedIn(context)
    private val notifications = ReminderNotifications(context)

    /**
     * What was to come: the reminder of [day], at [due]. Only what was planned can come late. When the time of one is in the
     * past with a change that the user makes, they are looking at the total.
     */
    private data class Planned(val day: LocalDate, val due: Instant)

    /**
     * Shows, changes or takes away what the check-ins ask for at [now], and sets the alarm for the next look.
     *
     * On the database thread, as every change. So nobody checks out between what is read here and what is shown.
     */
    fun look(now: ZonedDateTime = clock()) {
        val lists = checkIns.getLists()
        val withOne = lists.filter { preferences.reminderOf(it.id).isOn && preferences.targetOf(it.id) != null }
        notifications.keepOnly(withOne.map { it.id })
        forgetAllBut(withOne, lists)
        if (withOne.isEmpty() || !notifications.areAllowed()) {
            alarms().cancel(alarm())
            letAndroidStartTheApp(false)
            if (withOne.isEmpty()) {
                notifications.deleteChannel()
                saved.edit().putBoolean(LEFT_SOMETHING, false).apply()
            } else {
                notifications.keepOnly(emptyList())
            }
            return
        }
        saved.edit().putBoolean(LEFT_SOMETHING, true).apply()
        notifications.createChannel()
        letAndroidStartTheApp(true)
        val days = checkIns.daysOfEachList(now.zone).associate { it.list.id to CheckInList(it.days, list = it.list.id) }
        val next = withOne.mapNotNull { list ->
            look(list, days.getValue(list.id), now, name = list.name.takeIf { lists.size > 1 })
        }.minOrNull()
        if (next == null) {
            alarms().cancel(alarm())
        } else {
            // Not an exact one, which takes a permission that is for alarm clocks. Of the others, the only kind that
            // goes off while the phone lies still and sleeps.
            alarms().setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next.toEpochMilli(), alarm())
        }
    }

    // Returns when to look again, or null if there is nothing to wait for
    private fun look(list: TimeList, days: CheckInList, now: ZonedDateTime, name: String?): Instant? {
        val target = checkNotNull(preferences.targetOf(list.id))
        val reached = days.reaches(target, now)
        val isCheckedIn = reached != null && days.isCheckedInFor(reached, now)
        if (!isCheckedIn) {
            notifications.takeAway(list.id)
        }
        if (reached == null) {
            // What was planned stays: with Undo, it is as it was
            return null
        }
        val due = reached.at - preferences.reminderOf(list.id).before
        val planned = Planned(reached.day, due.toInstant())
        val wasShown = shownFor(list.id) == reached.day
        val shows = when {
            // One a day. It goes with the check-ins while it is there, and does not come back.
            wasShown -> isCheckedIn && notifications.isShown(list.id)
            // Who checks in with less than that to go knows
            !due.isAfter(reached.since) -> false
            due.isAfter(now) -> {
                plan(list.id, planned)
                return nextLook(now.toInstant(), by = due.toInstant())
            }
            else -> isCheckedIn && plannedFor(list.id) == planned
        }
        if (!shows) {
            return null
        }
        if (!wasShown) {
            saved.edit().putString(SHOWN + list.id, reached.day.toString()).apply()
        }
        notifications.show(list.id, name, target, reached.at, now, until = days.closes(reached.day, now))
        // For it to say then that the target is reached
        return if (reached.at.isAfter(now)) nextLook(now.toInstant(), by = reached.at.toInstant()) else null
    }

    private fun plan(list: Long, planned: Planned) =
        saved.edit().putString(PLANNED + list, "${planned.day}/${planned.due.toEpochMilli()}").apply()

    private fun plannedFor(list: Long): Planned? = saved.getString(PLANNED + list, null)?.split('/')
        ?.let { (day, due) -> Planned(LocalDate.parse(day), Instant.ofEpochMilli(due.toLong())) }

    private fun shownFor(list: Long): LocalDate? = saved.getString(SHOWN + list, null)?.let(LocalDate::parse)

    // Not that one was shown today: switched off and on again, there is still one a day
    private fun forgetAllBut(withOne: List<TimeList>, lists: List<TimeList>) {
        val stay = withOne.map { PLANNED + it.id } + lists.map { SHOWN + it.id } + LEFT_SOMETHING
        val gone = saved.all.keys - stay.toSet()
        if (gone.isNotEmpty()) {
            saved.edit().apply { gone.forEach(::remove) }.apply()
        }
    }

    private fun alarms() = context.getSystemService(AlarmManager::class.java)

    private fun alarm(): PendingIntent = PendingIntent.getBroadcast(
        context, 0, Intent(context, ReminderReceiver::class.java).setAction(ReminderReceiver.ACTION_LOOK), PendingIntent.FLAG_IMMUTABLE,
    )

    // After a restart, or when the clock is set. This outlives a restart and an update.
    private fun letAndroidStartTheApp(on: Boolean) {
        val receiver = ComponentName(context, ReminderReceiver::class.java)
        val state = if (on) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
        if (context.packageManager.getComponentEnabledSetting(receiver) != state) {
            context.packageManager.setComponentEnabledSetting(receiver, state, PackageManager.DONT_KILL_APP)
        }
    }

    companion object {

        // Android may be late with an alarm by three quarters of the time that it is ahead, and up to an hour from
        // Android 12 on (AlarmManagerService.maxTriggerTime()). Then one that is set for 4/7 of the way goes off at the
        // end of it at the latest.
        private const val PARTS_OF_THE_WAY = 4
        private const val ALL_OF_THE_WAY = 7

        // Before this, the next look would be less than 10 minutes away, and in its sleep a phone may only let
        // an app have one in 9
        private val THE_LAST_BIT: Duration = Duration.ofSeconds(17 * 60 + 30)

        /**
         * When to look again for not to be late [by] then. An alarm never goes off early, and can be late by most of the
         * time that it was set ahead. So the ones that are far off are set for before that, and the last one, which can be late
         * by 13 minutes, for that very moment.
         */
        fun nextLook(now: Instant, by: Instant): Instant {
            val left = Duration.between(now, by)
            return if (left > THE_LAST_BIT) now + left.multipliedBy(PARTS_OF_THE_WAY.toLong()).dividedBy(ALL_OF_THE_WAY.toLong()) else by
        }

        /** The time that a look goes by. The tests have one of their own. */
        @VisibleForTesting
        var clock: () -> ZonedDateTime = ZonedDateTime::now

        /**
         * Makes the notification channel, for Android to say whether the user allows it: it remembers what they had set.
         * If no reminder is saved after all, the next look takes the channel away again.
         */
        fun createChannel(context: Context) {
            savedIn(context).edit().putBoolean(LEFT_SOMETHING, true).apply()
            ReminderNotifications(context).createChannel()
        }

        private fun savedIn(context: Context): SharedPreferences =
            context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

        /**
         * Has a [look] when the database thread gets to it. Returns at once, and does nothing at all if no reminder is on.
         *
         * @param then called once it is done, or at once if there is nothing to do
         */
        fun lookSoon(context: Context, then: () -> Unit = {}) {
            val application = context.applicationContext
            // One that has just been switched off is still to be taken away
            if (!Preferences(application).hasReminders && !savedIn(application).getBoolean(LEFT_SOMETHING, false)) {
                then()
                return
            }
            // Here, and not on the other thread: there is to be one of these
            val checkIns = CheckInContentProvider.getInstance(application)
            saveScope.launch {
                try {
                    Reminders(application, checkIns).look()
                } catch (e: SQLiteException) {
                    // The app says so when it is opened, and looks again
                    Log.e(TAG, "Could not read the check-ins", e.withoutMessages())
                } finally {
                    then()
                }
            }
        }
    }
}
