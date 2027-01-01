package com.harringa.mytime.widget

import android.app.Activity
import android.os.Bundle
import com.harringa.mytime.launcherIntent
import com.harringa.mytime.listAskedFor

/**
 * Opens the app as the launcher does, and has it go to the list of the widget. There is nothing to see of this one.
 *
 * The widget cannot do that by itself: the launcher's intent says nothing of a list, and with any other one Android would
 * open a second main screen.
 */
class OpenFromWidgetActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        listAskedFor = intent.data?.schemeSpecificPart?.substringAfter('/')?.toLongOrNull()
        startActivity(launcherIntent())
        finish()
    }
}
