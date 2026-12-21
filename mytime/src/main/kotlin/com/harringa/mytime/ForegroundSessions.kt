package com.harringa.mytime

import android.app.Activity
import android.app.Application
import android.os.Bundle
import android.os.SystemClock
import java.util.UUID

/**
 * Knows when the user comes back to the app, as opposed to moving between its screens.
 *
 * Not an [Application] subclass, which would be the obvious home for it: for a backup or
 * restore, Android runs the process with a plain [Application], and an activity opened in that
 * process would not find the subclass.
 */
class ForegroundSessions private constructor() : Application.ActivityLifecycleCallbacks {

    /**
     * Identifies the current stay in the app. It gets a new value each time one of the app's
     * screens shows after none of them did (the user was in another app, on the home screen, or
     * the phone was locked), and in every new process.
     */
    var current: String = UUID.randomUUID().toString()
        private set

    // A set, not a count: a screen that started before anyone asked for the sessions, and so
    // was never added, takes nothing away when it stops
    private val startedActivities = mutableSetOf<Activity>()
    private var leftTheApp = false

    // When a screen of the app sent the user to one outside it for a result, on the
    // SystemClock.elapsedRealtime clock, which goes on while the phone sleeps. Null once the
    // result is in.
    private var awayForAResultSince: Long? = null

    /**
     * Call right after sending the user to a screen outside the app that brings them back
     * with a result: the system's file picker. That screen covers the app, so none of the
     * app's screens shows, yet the user has not gone anywhere: when they are back, the stay
     * goes on.
     *
     * Only if they are back within [RESULT_WAIT_MILLIS], though. The picker tells nobody when
     * the user leaves it for the home screen, and it is still what they find when they open
     * the app again the next day. That must not count as the same stay.
     */
    fun leavingForAResult() {
        awayForAResultSince = SystemClock.elapsedRealtime()
    }

    /**
     * Call when that screen's result has arrived, whatever it is: the user is back, and
     * leaving after this is leaving. Not before: under the screen outside the app, the system
     * may start and stop the app's own once more (to recreate it after a rotation), and that
     * is not the user coming back.
     */
    fun backWithAResult() {
        awayForAResultSince = null
    }

    // Going from one screen to the next, the next one starts before the first one stops
    override fun onActivityStarted(activity: Activity) {
        startedActivities += activity
        if (leftTheApp) {
            leftTheApp = false
            val awaySince = awayForAResultSince
            val backWithAResult =
                awaySince != null && SystemClock.elapsedRealtime() - awaySince <= RESULT_WAIT_MILLIS
            if (!backWithAResult) {
                current = UUID.randomUUID().toString()
            }
        }
    }


    override fun onActivityStopped(activity: Activity) {
        startedActivities -= activity
        // A screen that is being recreated (rotation) stops and starts again at once
        if (startedActivities.isEmpty() && !activity.isChangingConfigurations) {
            leftTheApp = true
        }
    }

    // The screen that waits for a result comes back as it was, or recreated from its saved
    // state. One that starts afresh is the user opening the app anew, not coming back to it.
    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {
        if (savedInstanceState == null) {
            awayForAResultSince = null
        }
    }

    override fun onActivityResumed(activity: Activity) = Unit
    override fun onActivityPaused(activity: Activity) = Unit
    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
    override fun onActivityDestroyed(activity: Activity) = Unit

    companion object {

        /**
         * How long the user may stay on a screen outside the app that returns a result, for
         * the stay in the app to go on when they are back. Long enough to find a folder and
         * name a file; short enough that a time picked before is still one the user means.
         */
        const val RESULT_WAIT_MILLIS = 10 * 60 * 1000L

        private var watched: Pair<Application, ForegroundSessions>? = null

        /**
         * The sessions of [application], which are watched from the first call on. An activity
         * that needs them calls this in `onCreate`, on the main thread, so that its own start
         * is seen.
         */
        fun of(application: Application): ForegroundSessions {
            watched?.let { (watchedApplication, sessions) ->
                if (watchedApplication === application) {
                    return sessions
                }
            }
            return ForegroundSessions().also {
                application.registerActivityLifecycleCallbacks(it)
                watched = application to it
            }
        }
    }
}
