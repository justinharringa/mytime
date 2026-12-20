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

private const val STATE_KEPT_TIME = "keptTime"
private const val STATE_KEPT_UNTIL = "keptUntil"

// How long after About opened a time the user had picked is shown again on resume, instead of
// the current time: longer than looking at About takes. After that the user has been away
// (About can stay open in the background for days) and gets the current time, as on any return.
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

    // Whether the user has moved the picker since it last showed the current time
    private var pickedByUser = false

    // The time to show on resume instead of the current time, as long as
    // SystemClock.elapsedRealtime() is before keptUntil. Set when About opens over a time the
    // user picked, so that the pick is still there on the way back.
    private var keptTime: LocalTime? = null
    private var keptUntil = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        // The activity can be recreated while About is open (rotation), with a fresh picker
        keptTime = savedInstanceState?.getString(STATE_KEPT_TIME)?.let(LocalTime::parse)
        keptUntil = savedInstanceState?.getLong(STATE_KEPT_UNTIL) ?: 0L

        checkInContentProvider = CheckInContentProvider.getInstance(this)

        findViewById<Button>(R.id.checkIn).setOnClickListener(::checkIn)
        checkInList = findViewById(R.id.checkInListView)
        timePicker = findViewById(R.id.timePicker)
        // Also called, before they return, by the calls in onResume that set the picker
        timePicker.setOnTimeChangedListener { _, hour, minute ->
            pickedByUser = true
            // A pick made after coming back from About replaces the one made before it
            if (keptTime != null) {
                keptTime = LocalTime.of(hour, minute)
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_KEPT_TIME, keptTime?.toString())
        outState.putLong(STATE_KEPT_UNTIL, keptUntil)
    }

    // The picker shows the current time whenever the user comes back to the app, so a check-in
    // is one tap. The exception is a time picked before opening About: see keptTime.
    override fun onResume() {
        super.onResume()
        updateCheckInList()
        // Showing the kept time does not use it up. The system can resume an activity twice in
        // a row (when it recreates one that is not in front), and the second resume must not
        // put the current time over the pick the first one restored.
        val kept = keptTime.takeIf { SystemClock.elapsedRealtime() < keptUntil }
        keptTime = kept
        val time = kept ?: LocalTime.now()
        timePicker.hour = time.hour
        timePicker.minute = time.minute
        // After setting the picker, which its listener took for a pick
        pickedByUser = kept != null
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.main, menu)
        return super.onCreateOptionsMenu(menu)
    }

    // One branch per item in res/menu/main.xml
    override fun onOptionsItemSelected(item: MenuItem): Boolean = when (item.itemId) {
        R.id.action_about -> {
            // An untouched picker is not kept: it would be out of date when About closes
            keptTime = if (pickedByUser) LocalTime.of(timePicker.hour, timePicker.minute) else null
            keptUntil = SystemClock.elapsedRealtime() + PICKED_TIME_KEPT_MILLIS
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
