package com.harringa.mytime.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.core.net.toUri

private const val ACTION_TAP = "com.harringa.mytime.widget.TAP"
private const val ACTION_UNDO = "com.harringa.mytime.widget.UNDO"

private const val SCHEME = "mytime-widget"

/** What Android tells of the widgets on the home screen, and what their buttons do: see [Widgets]. */
class CheckInWidget : AppWidgetProvider() {

    override fun onReceive(context: Context, intent: Intent) {
        // Those of Android go to the functions below
        super.onReceive(context, intent)
        // Until it is drawn, for Android not to stop the app before that
        val isUnderWay = goAsync()
        val then = { isUnderWay?.finish() ?: Unit }
        val (widget, what) = intent.data?.schemeSpecificPart?.split('/').let { (it?.getOrNull(0)?.toIntOrNull()) to it?.getOrNull(1) }
        when {
            widget == null || what == null -> Widgets.lookSoon(context, then)
            intent.action == ACTION_TAP -> Widgets.changeSoon(context, then) { at, tappedAt, outcomes -> tap(widget, what, at, tappedAt, outcomes) }
            intent.action == ACTION_UNDO -> Widgets.changeSoon(context, then) { at, tappedAt, outcomes ->
                undo(widget, what.toLong(), at, tappedAt, outcomes)
            }
            else -> Widgets.lookSoon(context, then)
        }
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) = WidgetStore(context).forget(appWidgetIds)

    // On a new phone, from the backup of the old one
    override fun onRestored(context: Context, oldWidgetIds: IntArray, newWidgetIds: IntArray) {
        val store = WidgetStore(context)
        store.move(oldWidgetIds, newWidgetIds)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            // Or the home screen has the user set it up again, although its list is known
            val isReady = Bundle().apply { putBoolean(AppWidgetManager.OPTION_APPWIDGET_RESTORE_COMPLETED, true) }
            newWidgetIds.filter { store.listOf(it) != null }
                .forEach { AppWidgetManager.getInstance(context).updateAppWidgetOptions(it, isReady) }
        }
    }

    internal companion object {

        /**
         * What a tap on the button of [widget] sends while it shows what [key] stands for. Each has an intent of its own, and so
         * a tap that was on its way when the widget changed still says what it was on.
         */
        fun tap(context: Context, widget: Int, key: String): PendingIntent = broadcast(context, ACTION_TAP, "$widget/$key")

        fun undo(context: Context, widget: Int, row: Long): PendingIntent = broadcast(context, ACTION_UNDO, "$widget/$row")

        private fun broadcast(context: Context, action: String, what: String): PendingIntent = PendingIntent.getBroadcast(
            context,
            0,
            Intent(context, CheckInWidget::class.java)
                .setAction(action)
                .setData("$SCHEME:$what".toUri())
                // Someone is waiting for it, also after the app was stopped in Android's settings
                .addFlags(Intent.FLAG_RECEIVER_FOREGROUND or Intent.FLAG_INCLUDE_STOPPED_PACKAGES),
            PendingIntent.FLAG_IMMUTABLE,
        )

        fun openTheApp(context: Context, list: Long?): PendingIntent = activity(
            context, Intent(context, OpenFromWidgetActivity::class.java).setData("$SCHEME:open/${list ?: ""}".toUri()),
        )

        fun pickAList(context: Context, widget: Int): PendingIntent = activity(
            context,
            Intent(context, WidgetListActivity::class.java)
                .setData("$SCHEME:pick/$widget".toUri())
                // Not on top of a question for another widget that was left open: that one would be there again after this
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widget),
        )

        private fun activity(context: Context, intent: Intent): PendingIntent = PendingIntent.getActivity(
            context, 0, intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }
}

/**
 * Has the widgets drawn again when an alarm goes off, and after what takes the alarms away or changes what a widget says: a
 * restart, an update of the app, another time, time zone or language. Switched off in the manifest: [Widgets] switches it
 * on with the first widget.
 */
class WidgetClockReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action !in ACTIONS) {
            return
        }
        val isUnderWay = goAsync()
        Widgets.lookSoon(context, then = { isUnderWay?.finish() })
    }

    internal companion object {
        const val ACTION_LOOK = "com.harringa.mytime.widget.LOOK"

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
