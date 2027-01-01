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

/**
 * What the launcher opens the app with: as the user left it, if it is still open. With the package in it, as
 * Android gives this one, Android 10 and older take it for another intent than the launcher's, and open a second main screen.
 */
internal fun Context.launcherIntent(): Intent =
    checkNotNull(packageManager.getLaunchIntentForPackage(packageName)).setPackage(null)

/**
 * The list that the user has asked for from outside the app, on the home screen, until the main screen that comes to the
 * front has gone to it. Null for none. On the main thread.
 */
internal var listAskedFor: Long? = null
