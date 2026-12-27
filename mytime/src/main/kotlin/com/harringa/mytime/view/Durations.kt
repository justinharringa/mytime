package com.harringa.mytime.view

import android.content.res.Resources
import android.text.TextUtils
import com.harringa.mytime.R
import java.time.Duration

/** A duration in words, by the minute: 8 hours 30 minutes. */
fun Duration.inWords(resources: Resources): String {
    val hours = toHours().toInt()
    val minutes = (toMinutes() % 60).toInt()
    val hoursText = resources.getQuantityString(R.plurals.durationHours, hours, hours)
    val minutesText = resources.getQuantityString(R.plurals.durationMinutes, minutes, minutes)
    return when {
        hours == 0 -> minutesText
        minutes == 0 -> hoursText
        else -> TextUtils.expandTemplate(
            resources.getText(R.string.durationHoursAndMinutes), hoursText, minutesText,
        ).toString()
    }
}
