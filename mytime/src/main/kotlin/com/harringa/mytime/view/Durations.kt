package com.harringa.mytime.view

import android.content.res.Resources
import android.text.TextUtils
import com.harringa.mytime.R
import java.time.Duration
import java.util.Locale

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

/** A duration in short, by the minute: 8h 05m. */
fun Duration.inShort(): String = String.format(Locale.ENGLISH, "%dh %02dm", toHours(), toMinutes() % 60)
