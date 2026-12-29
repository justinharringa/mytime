package com.harringa.mytime

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import com.harringa.mytime.ui.CheckInTime
import java.time.ZonedDateTime
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withTimeoutOrNull

/** The time now, and again with each minute, and at once when the clock or its time zone is set. */
fun Context.clockByTheMinute(): Flow<ZonedDateTime> = flow {
    val clockIsSet = Channel<Unit>(Channel.CONFLATED)
    val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            clockIsSet.trySend(Unit)
        }
    }
    val changes = IntentFilter(Intent.ACTION_TIME_CHANGED).apply { addAction(Intent.ACTION_TIMEZONE_CHANGED) }
    registerReceiver(receiver, changes)
    try {
        while (true) {
            // One look at the clock for both. With a second one, which can be in the next minute
            // already, the time would stay a minute behind until the one after that.
            val clock = ZonedDateTime.now()
            emit(clock)
            withTimeoutOrNull(CheckInTime.millisToTheNextMinute(clock)) { clockIsSet.receive() }
        }
    } finally {
        unregisterReceiver(receiver)
    }
}
