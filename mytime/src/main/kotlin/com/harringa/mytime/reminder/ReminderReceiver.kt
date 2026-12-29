package com.harringa.mytime.reminder

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Has the app look at the reminders when an alarm goes off, and after what takes the alarms away or changes what a
 * reminder says: a restart, an update of the app, another time, time zone or language. Switched off in the manifest: [Reminders]
 * switches it on with the first reminder.
 */
class ReminderReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action !in ACTIONS) {
            return
        }
        // The phone stays awake until this is finished
        val isUnderWay = goAsync()
        Reminders.lookSoon(context, then = { isUnderWay?.finish() })
    }

    companion object {
        internal const val ACTION_LOOK = "com.harringa.mytime.reminder.LOOK"

        // Those that the manifest asks for, and the alarm
        private val ACTIONS = setOf(
            ACTION_LOOK,
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            Intent.ACTION_LOCALE_CHANGED,
        )
    }
}
