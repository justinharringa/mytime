package com.harringa.mytime

import android.app.Activity
import android.content.Context
import android.content.Intent

private const val EXTRA_OPEN_LIST = "openList"

/** The intent for a [screen] that goes by [list], the one that is open where the user comes from. */
internal fun Context.screenFor(list: Long, screen: Class<out Activity>): Intent =
    Intent(this, screen).putExtra(EXTRA_OPEN_LIST, list)

/**
 * The list that is open where the user comes from. That is not always the one that was opened last: there can be two
 * copies of the main screen, each with its own.
 */
internal fun Activity.listItIsFor(preferences: Preferences): Long =
    intent.getLongExtra(EXTRA_OPEN_LIST, preferences.openList)
