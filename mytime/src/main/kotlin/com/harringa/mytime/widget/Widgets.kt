package com.harringa.mytime.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.database.sqlite.SQLiteException
import android.os.SystemClock
import android.util.Log
import androidx.annotation.VisibleForTesting
import com.harringa.mytime.LastSaved
import com.harringa.mytime.daysOfEachList
import com.harringa.mytime.lastSaved
import com.harringa.mytime.repository.CheckInContentProvider
import com.harringa.mytime.saveScope
import com.harringa.mytime.transfer.TransferOutcome
import com.harringa.mytime.transfer.TransferOutcomes
import com.harringa.mytime.ui.CheckInList
import com.harringa.mytime.ui.NOT_A_SECOND_CLICK_MILLIS
import com.harringa.mytime.ui.nameOnTheButton
import com.harringa.mytime.withoutMessages
import java.time.Instant
import java.time.ZonedDateTime
import kotlinx.coroutines.launch

private const val TAG = "Widgets"

/**
 * The widgets on the home screen, each with one button that checks in or out of one list.
 *
 * As with [com.harringa.mytime.reminder.Reminders], everything is worked out anew at each [look], from what is saved and the
 * time it is: after every change, when the app opens, when Android asks, and at the time at which one of them is to
 * show something else, by an alarm. A widget can still be behind, as that alarm is late, or not as the app last drew it.
 * So a tap says what it was on ([WidgetContent.key]), and does nothing if that is not how things are by then.
 *
 * With no widget, there is no alarm, and nothing for Android to start.
 */
internal class Widgets(
    private val context: Context,
    private val checkIns: CheckInContentProvider = CheckInContentProvider.getInstance(context),
) {
    private val manager = managerOf(context)
    private val store = WidgetStore(context)

    /** Draws all of them as they are to be at [now], and sets the alarm for the next look. On the database thread. */
    fun look(now: ZonedDateTime = clock()) {
        val widgets = idsOfTheApp(context)
        letAndroidStartTheApp(widgets.isNotEmpty())
        changedAt.keys.retainAll(widgets.toSet())
        if (widgets.isEmpty() || manager == null) {
            alarms().cancel(alarm(ALARM))
            alarms().cancel(alarm(ALARM_IN_BATTERY_SAVER))
            return
        }
        val looks = looksAt(widgets, now)
        val views = WidgetViews(context)
        looks.forEach { (widget, look) ->
            manager.updateAppWidget(widget, views.of(widget, look.content, manager.getAppWidgetOptions(widget)))
            if (store.shownOn(widget) != look.content.key) {
                store.setShown(widget, look.content.key)
                changedAt[widget] = SystemClock.elapsedRealtime()
            }
        }
        // It does not wake the phone: nobody looks at the home screen then, and it goes off as soon as someone does.
        // Android 12 and later make more of the time that it can be late, up to three quarters of the time it is ahead.
        val next = looks.values.minOf { it.until }.toEpochMilli()
        alarms().setWindow(AlarmManager.RTC, next, LATE_BY_MILLIS, alarm(ALARM))
        // Battery Saver holds that one back for as long as the app is not open, but not this one. It can be up to an hour
        // late, and if it is not needed, the look at the first one has set it for the next time already.
        alarms().setAndAllowWhileIdle(AlarmManager.RTC, next, alarm(ALARM_IN_BATTERY_SAVER))
    }

    private fun looksAt(widgets: IntArray, now: ZonedDateTime): Map<Int, WidgetLook> = try {
        val lists = checkIns.getLists()
        val saved = checkIns.getAllSaved()
        val days = checkIns.daysOfEachList(now.zone).associateBy { it.list.id }
        widgets.associateWith { widget ->
            val picked = store.listOf(widget)
            if (picked == null && lists.size == 1) {
                // It stays with that one when there is another
                store.setList(widget, lists.single().id)
            }
            val list = if (picked == null) lists.singleOrNull() else lists.withId(picked)
            if (list == null) {
                lookWithoutAList(if (picked == null) WidgetContent.Says.NoListPicked else WidgetContent.Says.ListIsGone, now)
            } else {
                lookAt(
                    list.id,
                    list.name?.takeIf { lists.size > 1 }?.let { name -> nameOnTheButton(name, lists.mapNotNull { it.name }) },
                    CheckInList(days.getValue(list.id).days, list = list.id),
                    store.noticeOf(widget)?.takeIf { it.all == keyOfAll(saved, list.id) },
                    now,
                )
            }
        }
    } catch (e: SQLiteException) {
        Log.e(TAG, "Could not read the check-ins", e.withoutMessages())
        widgets.associateWith { lookWithoutAList(WidgetContent.Says.NotRead, now) }
    }

    /**
     * Saves what the button says that was tapped at [at], if it still says that. On the database thread, so that nothing
     * can change between the look and the save.
     *
     * @param key that of what the widget showed
     * @param tappedAt the same time as [at], on the clock that nobody can set
     */
    fun tap(widget: Int, key: String, at: ZonedDateTime, tappedAt: Long, outcomes: TransferOutcomes) {
        val look = looksAt(intArrayOf(widget), at).getValue(widget)
        val next = look.next
        val content = look.content
        val saves = content.button == WidgetContent.Button.CHECK_IN || content.button == WidgetContent.Button.CHECK_OUT
        if (!saves || next == null || content.key != key || isSecondTap(widget, tappedAt)) {
            Log.d(TAG, "Not saving: the widget is behind, or has just changed")
            return
        }
        val list = checkNotNull(content.list)
        try {
            val before = keyOfAll(checkIns.getAllSaved(), list)
            val new = try {
                checkIns.saveNew(list, next.moment, next.moment, next.day, next.withThese)
            } catch (e: SQLiteException) {
                Log.e(TAG, "Could not save the check-in", e.withoutMessages())
                store.setNotice(widget, Notice.NotSaved(at.toInstant(), before))
                outcomes.add(TransferOutcome.CheckInNotSaved(next.moment))
                return
            }
            // Null if there is one in that minute, and then the button did not say so
            if (new != null) {
                // What the app offers to undo is not the last one any more
                lastSaved.end()
                val after = keyOfAll(checkIns.getAllSaved(), list)
                val isCheckIn = content.button == WidgetContent.Button.CHECK_IN
                store.setNotice(widget, Notice.Saved(at.toInstant(), after, new.checkIn.id, new.checkIn.moment, isCheckIn, new.gotADay))
            }
        } catch (e: SQLiteException) {
            // The widget says so as it is drawn
            Log.e(TAG, "Could not read the check-ins", e.withoutMessages())
        }
    }

    /**
     * Takes back the check-in in [row], if that is what the widget has saved last, and nothing in its list was saved, changed or
     * deleted since.
     */
    fun undo(widget: Int, row: Long, at: ZonedDateTime, tappedAt: Long, outcomes: TransferOutcomes) {
        val notice = store.noticeOf(widget) as? Notice.Saved ?: return
        if (notice.row != row || !notice.isInTimeAt(at.toInstant()) || isSecondTap(widget, tappedAt)) {
            Log.d(TAG, "Not undoing: too late, or too soon")
            return
        }
        try {
            if (notice.all == store.listOf(widget)?.let { keyOfAll(checkIns.getAllSaved(), it) }) {
                checkIns.deleteCheckIn(row, notice.gotADay)
            }
            store.setNotice(widget, null)
        } catch (e: SQLiteException) {
            Log.e(TAG, "Could not delete the check-in", e.withoutMessages())
            store.setNotice(widget, Notice.NotUndone(at.toInstant(), notice.all))
            outcomes.add(TransferOutcome.CheckInNotDeleted(notice.moment.atZone(at.zone)))
        }
    }

    // What is under the finger has just become something else, and the second tap of a double tap is not for that
    private fun isSecondTap(widget: Int, tappedAt: Long): Boolean =
        changedAt[widget]?.let { tappedAt - it < NOT_A_SECOND_CLICK_MILLIS } == true

    private fun alarms() = context.getSystemService(AlarmManager::class.java)

    private fun alarm(which: Int): PendingIntent = PendingIntent.getBroadcast(
        context, which, Intent(context, WidgetClockReceiver::class.java).setAction(WidgetClockReceiver.ACTION_LOOK), PendingIntent.FLAG_IMMUTABLE,
    )

    // After a restart, or when the clock is set. This outlives a restart and an update.
    private fun letAndroidStartTheApp(on: Boolean) {
        if (isStartedByAndroid(context) != on) {
            val state = if (on) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
            context.packageManager.setComponentEnabledSetting(receiverIn(context), state, PackageManager.DONT_KILL_APP)
        }
    }

    companion object {

        private const val LATE_BY_MILLIS = 15_000L

        private const val ALARM = 0
        private const val ALARM_IN_BATTERY_SAVER = 1

        // Since when each widget shows what it does. Only on the database thread. Nothing for one that has not changed since
        // the process started: then nobody can have seen something else a moment ago.
        private val changedAt = HashMap<Int, Long>()

        /** The time that a look or a tap goes by. The tests have one of their own. */
        @VisibleForTesting
        var clock: () -> ZonedDateTime = ZonedDateTime::now

        /** As if the process had just started. On the database thread. */
        @VisibleForTesting
        fun forgetSinceWhen() = changedAt.clear()

        // Null on a device that has no widgets at all: Android does not say so, and some are
        private fun managerOf(context: Context): AppWidgetManager? = AppWidgetManager.getInstance(context)

        private fun idsOfTheApp(context: Context): IntArray =
            managerOf(context)?.getAppWidgetIds(ComponentName(context, CheckInWidget::class.java)) ?: intArrayOf()

        /** Whether [widget] is one of the app's: anyone can name a number. */
        fun isOne(context: Context, widget: Int): Boolean =
            widget in idsOfTheApp(context)

        /**
         * Has a [look] when the database thread gets to it. Returns at once, and does nothing at all if there is no widget.
         *
         * @param then called once it is done, or at once if there is nothing to do
         */
        fun lookSoon(context: Context, then: () -> Unit = {}) {
            val application = context.applicationContext
            // When the last one has just been taken away, its alarm is still to go
            if (idsOfTheApp(application).isEmpty() && !isStartedByAndroid(application)) {
                then()
            } else {
                soon(application, then) {}
            }
        }

        private fun receiverIn(context: Context) = ComponentName(context, WidgetClockReceiver::class.java)

        private fun isStartedByAndroid(context: Context): Boolean =
            context.packageManager.getComponentEnabledSetting(receiverIn(context)) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED

        private fun soon(context: Context, then: () -> Unit, before: Widgets.() -> Unit) {
            val application = context.applicationContext
            // Here, and not on the other thread: there is to be one of these
            val checkIns = CheckInContentProvider.getInstance(application)
            saveScope.launch {
                try {
                    Widgets(application, checkIns).run {
                        before()
                        look()
                    }
                } finally {
                    then()
                }
            }
        }

        /** The button was tapped just now, and is to do [what]. On the main thread. */
        fun changeSoon(
            context: Context,
            then: () -> Unit,
            what: Widgets.(at: ZonedDateTime, tappedAt: Long, outcomes: TransferOutcomes) -> Unit,
        ) {
            val at = clock()
            val tappedAt = SystemClock.elapsedRealtime()
            val outcomes = TransferOutcomes.of(context.applicationContext as android.app.Application)
            // The app can be open beside it, and must not save on top of what it has not read
            val inTheApp: LastSaved = lastSaved
            inTheApp.changeBegins()
            soon(context, then) {
                try {
                    what(at, tappedAt, outcomes)
                } finally {
                    inTheApp.changeEnds()
                }
            }
        }
    }
}
