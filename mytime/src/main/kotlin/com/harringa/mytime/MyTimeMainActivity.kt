package com.harringa.mytime

import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.widget.Button
import android.widget.ListView
import android.widget.TimePicker
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import com.harringa.mytime.repository.CheckInContentProvider
import com.harringa.mytime.view.CheckInAdapter
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val TAG = "MyTimeMainActivity"

private const val RELOAD_DEBOUNCE_MILLIS = 100L

private const val STATE_PICKED_TIME = "pickedTime"
private const val STATE_PICKED_IN_SESSION = "pickedInSession"

// Same format as the check-in times in the list
private val CHECK_IN_TIME_FORMATTER = DateTimeFormatter.ofPattern("HH:mm")

// One thread at a time for the whole process, so database work runs in order even across
// activity recreation (e.g. a save started just before rotation finishes before the new activity
// reloads the list)
private val databaseDispatcher = Dispatchers.IO.limitedParallelism(1)

// For saves. A save belongs to the process, not to the activity that started it: it still
// happens if the activity is destroyed first, and a failure reaches the uncaught exception
// handler (and crash reporting) even then.
private val saveScope = CoroutineScope(SupervisorJob() + databaseDispatcher)

class MyTimeMainActivity : ComponentActivity() {

    private lateinit var checkInContentProvider: CheckInContentProvider
    private lateinit var checkInList: ListView
    private lateinit var timePicker: TimePicker
    private var reload: Job? = null

    private lateinit var foregroundSessions: ForegroundSessions

    // The time the user has set the picker to, and the stay in the app during which they did
    // (ForegroundSessions.current). Null while the picker shows the current time that onResume
    // put there. Saved with the activity: a recreated one has a new picker showing the current
    // time, as this picker does not save its own. (One that did would report its restored time
    // to the listener below as a pick; read these two again after that if the picker changes.)
    private var pickedTime: LocalTime? = null
    private var pickedInSession: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        foregroundSessions = ForegroundSessions.of(application)
        pickedTime = savedInstanceState?.getString(STATE_PICKED_TIME)?.let(LocalTime::parse)
        pickedInSession = savedInstanceState?.getString(STATE_PICKED_IN_SESSION)

        checkInContentProvider = CheckInContentProvider.getInstance(this)

        findViewById<Button>(R.id.checkIn).setOnClickListener(::checkIn)
        checkInList = findViewById(R.id.checkInListView)
        timePicker = findViewById(R.id.timePicker)
        // Also called, before they return, by the calls in onResume that set the picker
        timePicker.setOnTimeChangedListener { _, hour, minute ->
            pickedTime = LocalTime.of(hour, minute)
            pickedInSession = foregroundSessions.current
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_PICKED_TIME, pickedTime?.toString())
        outState.putString(STATE_PICKED_IN_SESSION, pickedInSession)
    }

    // The picker shows the current time whenever the user comes back to the app, so a check-in
    // is one tap. While the app stays in front, a time the user picked stays: through a visit to
    // About, a rotation, and the system resuming the activity more than once in a row.
    override fun onResume() {
        super.onResume()
        updateCheckInList()
        val picked = pickedTime.takeIf { pickedInSession == foregroundSessions.current }
        val time = picked ?: LocalTime.now()
        timePicker.hour = time.hour
        timePicker.minute = time.minute
        // After setting the picker, which its listener took for a pick
        pickedTime = picked
    }

    override fun onPause() {
        super.onPause()
        commitTypedTime()
    }

    // Digits typed into the picker only become its time when their field loses focus
    private fun commitTypedTime() = timePicker.clearFocus()

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.main, menu)
        return super.onCreateOptionsMenu(menu)
    }

    // One branch per item in res/menu/main.xml
    override fun onOptionsItemSelected(item: MenuItem): Boolean = when (item.itemId) {
        R.id.action_about -> {
            startActivity(Intent(this, AboutActivity::class.java))
            true
        }
        else -> super.onOptionsItemSelected(item)
    }

    private fun checkIn(button: View) {
        Log.d(TAG, "Clicked... ")

        // Prevent rapid button clicks
        button.isEnabled = false

        commitTypedTime()

        val newTime = LocalDateTime.now()
            .withHour(timePicker.hour)
            .withMinute(timePicker.minute)
            .withSecond(0)
            .withNano(0)

        Log.d(TAG, "Saving $newTime")

        val saved = CompletableDeferred<Boolean>()
        // A local, so the save does not hold on to the activity
        val provider = checkInContentProvider
        saveScope.launch { saved.complete(provider.saveCheckIn(newTime)) }

        // Cancelled with the activity, so nothing below touches a destroyed activity
        lifecycleScope.launch {
            val wasSaved = saved.await()
            if (!wasSaved) {
                // Show message for duplicate check-in
                Toast.makeText(
                    this@MyTimeMainActivity,
                    getString(
                        R.string.duplicateCheckInMessage,
                        newTime.format(CHECK_IN_TIME_FORMATTER),
                    ),
                    Toast.LENGTH_SHORT,
                ).show()
            }
            updateCheckInList()
            // Re-enable button after operation completes
            button.isEnabled = true
        }
    }

    // Reloads the list shortly, once however often it is asked to in the meantime
    private fun updateCheckInList() {
        reload?.cancel()
        reload = lifecycleScope.launch {
            delay(RELOAD_DEBOUNCE_MILLIS)
            // groupBy keeps the order of the check-ins, so the newest day comes first
            val checkInsByDate = withContext(databaseDispatcher) {
                checkInContentProvider.getAll().groupBy { it.toLocalDate() }
            }
            if (!isFinishing) {
                checkInList.adapter = CheckInAdapter(this@MyTimeMainActivity, checkInsByDate)
            }
        }
    }
}
