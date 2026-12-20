package com.harringa.mytime

import android.app.Activity
import android.app.Application
import android.os.Bundle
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

    // Going from one screen to the next, the next one starts before the first one stops
    override fun onActivityStarted(activity: Activity) {
        startedActivities += activity
        if (leftTheApp) {
            leftTheApp = false
            current = UUID.randomUUID().toString()
        }
    }

    override fun onActivityStopped(activity: Activity) {
        startedActivities -= activity
        // A screen that is being recreated (rotation) stops and starts again at once
        if (startedActivities.isEmpty() && !activity.isChangingConfigurations) {
            leftTheApp = true
        }
    }

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
    override fun onActivityResumed(activity: Activity) = Unit
    override fun onActivityPaused(activity: Activity) = Unit
    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
    override fun onActivityDestroyed(activity: Activity) = Unit

    companion object {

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
