package com.harringa.mytime

import android.content.Context
import android.content.SharedPreferences
import com.harringa.mytime.repository.TimeList
import java.time.Duration

private const val FILE = "preferences"
private const val DAILY_TARGET_MINUTES = "dailyTargetMinutes"
private const val NO_TARGET = -1L
private const val OPEN_LIST = "openList"
private const val LEFT_HANDED = "leftHanded"

/** What the user has set on the Settings screen, and for each list. Android's backup of the app has it too. */
class Preferences(context: Context) {

    private val saved: SharedPreferences =
        context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    /**
     * The total at which a day of [list] has reached its target, in whole minutes, or null if the list has none. The first
     * list has one until the user takes it away, and the others have none until they set one.
     */
    fun targetOf(list: Long): Duration? =
        saved.getLong(targetKey(list), if (list == TimeList.FIRST) DEFAULT_DAILY_TARGET.toMinutes() else NO_TARGET)
            .takeIf { it != NO_TARGET }?.let(Duration::ofMinutes)

    fun setTarget(list: Long, target: Duration?) =
        saved.edit().putLong(targetKey(list), target?.toMinutes() ?: NO_TARGET).apply()

    /** Once [list] is deleted. */
    fun forget(list: Long) = saved.edit().remove(targetKey(list)).apply()

    // The first has the one from before there were others
    private fun targetKey(list: Long) = if (list == TimeList.FIRST) DAILY_TARGET_MINUTES else "$DAILY_TARGET_MINUTES-$list"

    /** The number of the list that the main screen shows. It may be deleted by now. */
    var openList: Long
        get() = saved.getLong(OPEN_LIST, TimeList.FIRST)
        set(value) = saved.edit().putLong(OPEN_LIST, value).apply()

    /** The one of [lists] that is [wanted], or if that is gone, the one that was opened last, or the first. */
    fun openListOf(lists: List<TimeList>, wanted: Long = openList): TimeList =
        lists.firstOrNull { it.id == wanted } ?: lists.firstOrNull { it.id == openList } ?: lists.first()

    /** Whether the minute buttons and Undo are near the thumb of a left hand. */
    var leftHanded: Boolean
        get() = saved.getBoolean(LEFT_HANDED, false)
        set(value) = saved.edit().putBoolean(LEFT_HANDED, value).apply()

    companion object {
        @JvmField
        val DEFAULT_DAILY_TARGET: Duration = Duration.ofHours(8)
    }
}
