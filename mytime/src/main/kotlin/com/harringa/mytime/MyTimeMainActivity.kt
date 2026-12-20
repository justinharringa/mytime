package com.harringa.mytime

import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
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

private const val STATE_PICKED_BEFORE_ABOUT = "pickedBeforeAbout"
private const val STATE_ABOUT_OPENED_AT = "aboutOpenedAt"

// How long after About opened a time picked before that is still shown on the way back: longer
// than looking at About takes. After that the user has been away (About can stay open in the
// background for days), and the picker shows the current time, as on any return to the app.
private const val PICKED_TIME_KEPT_MILLIS = 5 * 60 * 1000L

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

    // The time onResume last put in the picker, to tell whether the user has picked another since
    private var shownTime: LocalTime? = null

    // The time the user had picked when About opened, until the main screen shows it again
    private var pickedBeforeAbout: LocalTime? = null

    // SystemClock.elapsedRealtime() when About opened
    private var aboutOpenedAt = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        // The activity can be recreated while About is open (rotation)
        pickedBeforeAbout = savedInstanceState?.getString(STATE_PICKED_BEFORE_ABOUT)?.let(LocalTime::parse)
        aboutOpenedAt = savedInstanceState?.getLong(STATE_ABOUT_OPENED_AT) ?: 0L

        checkInContentProvider = CheckInContentProvider.getInstance(this)

        findViewById<Button>(R.id.checkIn).setOnClickListener(::checkIn)
        checkInList = findViewById(R.id.checkInListView)
        timePicker = findViewById(R.id.timePicker)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_PICKED_BEFORE_ABOUT, pickedBeforeAbout?.toString())
        outState.putLong(STATE_ABOUT_OPENED_AT, aboutOpenedAt)
    }

    // The picker shows the current time whenever the user comes back to the app, so a check-in
    // is one tap. Coming back from About is the exception, for a time picked before opening it.
    override fun onResume() {
        super.onResume()
        updateCheckInList()
        val sinceAboutOpened = SystemClock.elapsedRealtime() - aboutOpenedAt
        val picked = pickedBeforeAbout.takeIf { sinceAboutOpened < PICKED_TIME_KEPT_MILLIS }
        pickedBeforeAbout = null
        if (picked != null) {
            // Set, not just left alone: a recreated activity starts with a fresh picker
            timePicker.hour = picked.hour
            timePicker.minute = picked.minute
            // Whatever the picker shows from here on is the user's pick, whichever time it is
            shownTime = null
        } else {
            val now = LocalDateTime.now()
            timePicker.hour = now.hour
            timePicker.minute = now.minute
            shownTime = LocalTime.of(now.hour, now.minute)
        }
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.main, menu)
        return super.onCreateOptionsMenu(menu)
    }

    // One branch per item in res/menu/main.xml
    override fun onOptionsItemSelected(item: MenuItem): Boolean = when (item.itemId) {
        R.id.action_about -> {
            // An untouched picker is not kept: it may be out of date by the time About closes
            pickedBeforeAbout = LocalTime.of(timePicker.hour, timePicker.minute).takeIf { it != shownTime }
            aboutOpenedAt = SystemClock.elapsedRealtime()
            startActivity(Intent(this, AboutActivity::class.java))
            true
        }
        else -> super.onOptionsItemSelected(item)
    }

    private fun checkIn(button: View) {
        Log.d(TAG, "Clicked... ")

        // Prevent rapid button clicks
        button.isEnabled = false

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
