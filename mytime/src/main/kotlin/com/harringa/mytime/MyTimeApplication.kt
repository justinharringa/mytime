package com.harringa.mytime

import android.app.Activity
import android.app.Application
import android.os.Bundle
import java.util.UUID

/** Knows when the user comes back to the app, as opposed to moving between its screens. */
class MyTimeApplication : Application() {

    /**
     * Identifies the current stay in the app. It gets a new value each time one of the app's
     * screens shows after none of them did (the user was in another app, on the home screen, or
     * the phone was locked), and in every new process.
     */
    var foregroundSession: String = UUID.randomUUID().toString()
        private set

    private var startedActivities = 0
    private var leftTheApp = false

    override fun onCreate() {
        super.onCreate()
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {

            // Going from one screen to the next, the next one starts before the first one stops
            override fun onActivityStarted(activity: Activity) {
                startedActivities++
                if (leftTheApp) {
                    leftTheApp = false
                    foregroundSession = UUID.randomUUID().toString()
                }
            }

            override fun onActivityStopped(activity: Activity) {
                startedActivities--
                // A screen that is being recreated (rotation) stops and starts again at once
                if (startedActivities == 0 && !activity.isChangingConfigurations) {
                    leftTheApp = true
                }
            }

            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
            override fun onActivityResumed(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })
    }
}
