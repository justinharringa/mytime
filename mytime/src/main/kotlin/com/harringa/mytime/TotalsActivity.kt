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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.harringa.mytime.repository.CheckInContentProvider
import com.harringa.mytime.transfer.TransferOutcome
import com.harringa.mytime.transfer.TransferOutcomes
import com.harringa.mytime.ui.CheckInList
import com.harringa.mytime.ui.MyTimeTheme
import com.harringa.mytime.ui.TotalsScreen
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlinx.coroutines.launch

private const val TAG = "TotalsActivity"

/** The totals by week, month and year (com.harringa.mytime.ui.TotalsScreen). */
class TotalsActivity : ComponentActivity() {

    private var checkIns by mutableStateOf<CheckInList?>(null)
    private var now by mutableStateOf(ZonedDateTime.now())

    override fun onCreate(savedInstanceState: Bundle?) {
        // As on the main screen
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            MyTimeTheme {
                // Up goes back to the main screen as it was, like Back
                TotalsScreen(checkIns, now, onUp = ::finish)
            }
        }
        val outcomes = TransferOutcomes.of(application)
        val days = CheckInDays(CheckInContentProvider.getInstance(this), outcomes, lifecycleScope, databaseDispatcher)
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                // Nothing changes the check-ins while this is in front but an import that was begun
                // before, and its message is on the main screen
                var readIn: ZoneId? = null
                clockByTheMinute().collect { clock ->
                    // Each check-in without a zone goes with the phone
                    if (clock.zone != readIn) {
                        val read = try {
                            days.load(clock.zone)
                        } catch (e: SQLiteException) {
                            Log.e(TAG, "Could not read the check-ins", e.withoutMessages())
                            // The main screen says so, and has the same check-ins to read
                            if (outcomes.unseen.value.none { it.outcome == TransferOutcome.CheckInsNotRead }) {
                                outcomes.add(TransferOutcome.CheckInsNotRead)
                            }
                            finish()
                            return@collect
                        }
                        checkIns = CheckInList(read)
                        readIn = clock.zone
                    }
                    now = clock
                }
            }
        }
    }
}
