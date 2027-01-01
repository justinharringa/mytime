package com.harringa.mytime.reminder

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.provider.Settings
import android.service.notification.StatusBarNotification
import com.harringa.mytime.R
import com.harringa.mytime.view.PhoneClock
import com.harringa.mytime.view.inWords
import java.time.Duration
import java.time.ZonedDateTime

private const val CHANNEL = "reminder"

// Together with the number of the list as its tag
private const val REMINDER = 1

private const val WAIT_MS = 10L
private const val LONGEST_WAIT_MS = 500L

/** What Android shows for the reminders: one notification for each list. */
internal class ReminderNotifications(private val context: Context) {

    private val manager = context.getSystemService(NotificationManager::class.java)

    /** Whether Android lets the app show one: the user can say no for the app, and for the one kind that it has. */
    fun areAllowed(): Boolean = areAllowedForTheApp() &&
        manager.getNotificationChannel(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE

    /** The first of the two alone. */
    fun areAllowedForTheApp(): Boolean = manager.areNotificationsEnabled()

    /** Before the first one. Android keeps what the user has set for it, also if it was deleted since. */
    fun createChannel() = manager.createNotificationChannel(
        // The name is in the language that the phone has now
        NotificationChannel(CHANNEL, context.getString(R.string.reminderTitle), NotificationManager.IMPORTANCE_DEFAULT),
    )

    fun deleteChannel() = manager.deleteNotificationChannel(CHANNEL)

    /** The screen of Android's settings where the user can allow them. That of the channel needs [createChannel] first. */
    fun settings(): Intent =
        if (areAllowedForTheApp()) {
            Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_CHANNEL_ID, CHANNEL)
        } else {
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
        }.putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)

    private fun shown(): List<StatusBarNotification> = manager.activeNotifications.filter { it.id == REMINDER }

    /** Whether that of [list] is there. Not if the user has swiped it away. */
    fun isShown(list: Long): Boolean = shown().any { it.tag == list.toString() }

    fun takeAway(list: Long) = manager.cancel(list.toString(), REMINDER)

    /** Takes away those of all lists but [lists]. */
    fun keepOnly(lists: List<Long>) =
        shown().filter { it.tag?.toLongOrNull() !in lists }.forEach { manager.cancel(it.tag, REMINDER) }

    /**
     * Shows that of [list], or changes the one that is there without a sound.
     *
     * It has the time at which the target is reached, and not how long that is from [now]: it stays there, and nobody
     * would change that every minute.
     *
     * @param name what the list is called, or null if there is only one
     * @param until when it is no longer true that the user is checked in, unless they do something: Android takes it away then
     */
    fun show(list: Long, name: String?, target: Duration, at: ZonedDateTime, now: ZonedDateTime, until: ZonedDateTime) {
        val isReached = !at.isAfter(now)
        val hours = target.inWords(context.resources)
        val time = PhoneClock(context).timeOnce(at)
        val title = when {
            name == null -> context.getString(if (isReached) R.string.targetIsReached else R.string.targetWillBeReached, hours, time)
            else -> context.getString(if (isReached) R.string.targetOfListIsReached else R.string.targetOfListWillBeReached, name, hours, time)
        }
        // With the time as well, and first: the title has one line until the user opens it, and that may end before the time
        val text = context.getString(if (isReached) R.string.targetIsReachedText else R.string.targetWillBeReachedText, time)
        val before = shown().firstOrNull { it.tag == list.toString() }?.notification
        manager.notify(
            list.toString(),
            REMINDER,
            Notification.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_reminder)
                .setContentTitle(title)
                .setContentText(text)
                // A long name of a list takes more than a line
                .setStyle(Notification.BigTextStyle().setBigContentTitle(title).bigText(text))
                .setCategory(Notification.CATEGORY_REMINDER)
                .setContentIntent(openTheApp())
                .setAutoCancel(true)
                .setOnlyAlertOnce(true)
                .setWhen(before?.`when` ?: now.toInstant().toEpochMilli())
                .setShowWhen(true)
                .setTimeoutAfter(Duration.between(now, until).toMillis())
                .build(),
        )
        waitUntilShown(list)
    }

    // Android does it on a thread of its own. The next look, which can be right after this one, is not to take it that the
    // user has swiped it away.
    private fun waitUntilShown(list: Long) {
        val giveUp = SystemClock.elapsedRealtime() + LONGEST_WAIT_MS
        while (!isShown(list) && SystemClock.elapsedRealtime() < giveUp) {
            SystemClock.sleep(WAIT_MS)
        }
    }

    // As the launcher does: to the app as the user left it, if it is still open. With the package in it, as this one comes,
    // Android 10 and older take it for another intent than the launcher's, and open a second main screen.
    private fun openTheApp(): PendingIntent = PendingIntent.getActivity(
        context,
        0,
        checkNotNull(context.packageManager.getLaunchIntentForPackage(context.packageName)).setPackage(null),
        PendingIntent.FLAG_IMMUTABLE,
    )
}
