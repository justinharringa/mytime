package com.harringa.mytime

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.harringa.mytime.ui.MyTimeTheme
import com.harringa.mytime.ui.SettingsScreen

/**
 * The Settings screen (com.harringa.mytime.ui.SettingsScreen). What is set is saved at once, and
 * the main screen reads it when the user is back there.
 */
class SettingsActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        // As on the main screen
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val preferences = Preferences(this)
        var dailyTarget by mutableStateOf(preferences.dailyTarget)
        var leftHanded by mutableStateOf(preferences.leftHanded)
        setContent {
            MyTimeTheme {
                SettingsScreen(
                    dailyTarget = dailyTarget,
                    onDailyTarget = {
                        preferences.dailyTarget = it
                        dailyTarget = it
                    },
                    leftHanded = leftHanded,
                    onLeftHanded = {
                        preferences.leftHanded = it
                        leftHanded = it
                    },
                    // Up goes back to the main screen as it was, like Back
                    onUp = ::finish,
                )
            }
        }
    }
}
