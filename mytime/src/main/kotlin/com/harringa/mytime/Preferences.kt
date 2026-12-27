package com.harringa.mytime

import android.content.Context
import android.content.SharedPreferences
import java.time.Duration

private const val FILE = "preferences"
private const val DAILY_TARGET_MINUTES = "dailyTargetMinutes"
private const val LEFT_HANDED = "leftHanded"

/** What the user has set on the Settings screen. Android's backup of the app has it too. */
class Preferences(context: Context) {

    private val saved: SharedPreferences =
        context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    /** The total at which a day has reached its target, in whole minutes. */
    var dailyTarget: Duration
        get() = Duration.ofMinutes(saved.getLong(DAILY_TARGET_MINUTES, DEFAULT_DAILY_TARGET.toMinutes()))
        set(value) = saved.edit().putLong(DAILY_TARGET_MINUTES, value.toMinutes()).apply()

    /** Whether Check In is on the left of the screen, for the thumb of a left hand. */
    var leftHanded: Boolean
        get() = saved.getBoolean(LEFT_HANDED, false)
        set(value) = saved.edit().putBoolean(LEFT_HANDED, value).apply()

    companion object {
        @JvmField
        val DEFAULT_DAILY_TARGET: Duration = Duration.ofHours(8)
    }
}
