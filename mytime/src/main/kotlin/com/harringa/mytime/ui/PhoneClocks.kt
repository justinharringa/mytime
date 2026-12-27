package com.harringa.mytime.ui

import android.text.format.DateFormat
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import com.harringa.mytime.view.PhoneClock

/** Another one when the phone has another language, or 24 hours instead of 12. */
@Composable
fun phoneClock(): PhoneClock {
    val context = LocalContext.current
    return remember(context, LocalConfiguration.current, DateFormat.is24HourFormat(context)) { PhoneClock(context) }
}
