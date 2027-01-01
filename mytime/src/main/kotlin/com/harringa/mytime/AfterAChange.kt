package com.harringa.mytime

import android.content.Context
import com.harringa.mytime.reminder.Reminders
import com.harringa.mytime.widget.Widgets

/**
 * What has to happen after every change to what is saved: to the check-ins, the lists, a target or a reminder. All
 * of it is here, and nothing that changes something has to think of it: [com.harringa.mytime.repository.CheckInContentProvider]
 * calls this after each transaction that was committed, and [Preferences] after what a day is measured by has changed.
 *
 * Whatever is added here must read what is saved when it gets its turn, and not be told what has changed: there may have
 * been more since. It also has to be right where nothing has changed, as after an import that added nothing.
 *
 * On any thread, and returns at once.
 */
internal fun Context.somethingHasChanged() {
    Reminders.lookSoon(this)
    Widgets.lookSoon(this)
}
