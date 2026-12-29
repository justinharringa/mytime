package com.harringa.mytime

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.harringa.mytime.ui.HelpScreen
import com.harringa.mytime.ui.MyTimeTheme

/** The Help screen (com.harringa.mytime.ui.HelpScreen). */
class HelpActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        // As on the main screen
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val dailyTarget = Preferences(this).let { it.targetOf(listItIsFor(it)) }
        setContent {
            MyTimeTheme {
                // Up goes back to the main screen as it was, like Back
                HelpScreen(dailyTarget = dailyTarget, onUp = ::finish)
            }
        }
    }
}
