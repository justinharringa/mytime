package com.harringa.mytime

import android.database.sqlite.SQLiteException
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.lifecycleScope
import com.harringa.mytime.repository.CheckInContentProvider
import com.harringa.mytime.repository.TimeList
import com.harringa.mytime.ui.MyTimeTheme
import com.harringa.mytime.ui.SettingsScreen
import java.time.Duration
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val TAG = "SettingsActivity"
private const val THE_ONLY_LIST = "theOnlyList"

/**
 * The Settings screen (com.harringa.mytime.ui.SettingsScreen). What is set is saved at once, and
 * the main screen reads it when the user is back there.
 */
class SettingsActivity : ComponentActivity() {

    private lateinit var preferences: Preferences
    private var dailyTarget by mutableStateOf<Duration?>(null)
    private var reminder by mutableStateOf<Reminder?>(null)

    // The one that the main screen shows, once it has been read, and whether there are others
    private var list by mutableStateOf<TimeList?>(null)
    private var isOneOfSeveral by mutableStateOf(false)

    // Until then: the one that there was before a rotation. It need not be the one that this was opened for.
    private var onlyList: Long? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        // As on the main screen
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        preferences = Preferences(this)
        onlyList = savedInstanceState?.takeIf { it.containsKey(THE_ONLY_LIST) }?.getLong(THE_ONLY_LIST)
        // At once, or the screen would be too short for a moment to be where the user has scrolled it to
        reminder = onlyList?.let { preferences.reminderOf(it) }
        var leftHanded by mutableStateOf(preferences.leftHanded)
        setContent {
            MyTimeTheme {
                SettingsScreen(
                    dailyTarget = dailyTarget,
                    onDailyTarget = {
                        preferences.setTarget(listToSet(), it)
                        dailyTarget = it
                    },
                    reminder = reminder,
                    onReminder = {
                        preferences.setReminder(listToSet(), it)
                        reminder = it
                    },
                    list = if (isOneOfSeveral) list?.name else null,
                    onEditList = { startActivity(ListActivity.intent(this, list?.id)) },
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

    // The user may be back from the screen of the list, with another name or target, or without the list
    override fun onResume() {
        super.onResume()
        dailyTarget = preferences.targetOf(listToSet())
        val provider = CheckInContentProvider.getInstance(this)
        lifecycleScope.launch {
            try {
                val lists = withContext(databaseDispatcher) { provider.getLists() }
                val open = preferences.openListOf(lists, listItIsFor(preferences))
                list = open
                isOneOfSeveral = lists.size > 1
                dailyTarget = preferences.targetOf(open.id)
                reminder = preferences.reminderOf(open.id)
            } catch (e: SQLiteException) {
                // The main screen says so. What can be set here is not in the database.
                Log.e(TAG, "Could not read the lists", e.withoutMessages())
                reminder = preferences.reminderOf(listToSet())
            }
        }
    }

    private fun listToSet(): Long = list?.id ?: onlyList ?: listItIsFor(preferences)

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        (if (isOneOfSeveral) null else list?.id ?: onlyList)?.let { outState.putLong(THE_ONLY_LIST, it) }
    }
}
