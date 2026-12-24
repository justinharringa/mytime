package com.harringa.mytime

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.database.sqlite.SQLiteException
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import android.view.ViewConfiguration
import android.widget.FrameLayout
import android.widget.TimePicker
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.lifecycleScope
import com.harringa.mytime.repository.CheckInContentProvider
import com.harringa.mytime.transfer.CheckInTransfer
import com.harringa.mytime.transfer.TransferOutcome
import com.harringa.mytime.transfer.TransferOutcomes
import com.harringa.mytime.ui.CheckInList
import com.harringa.mytime.ui.DeleteQuestion
import com.harringa.mytime.ui.MainScreen
import com.harringa.mytime.ui.MyTimeTheme
import com.harringa.mytime.view.ListedCheckIn
import com.harringa.mytime.view.listedTime
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val TAG = "MyTimeMainActivity"

private const val RELOAD_DEBOUNCE_MILLIS = 100L

private const val STATE_PICKED_TIME = "pickedTime"
private const val STATE_PICKED_IN_SESSION = "pickedInSession"

private const val EXPORT_MIME_TYPE = "text/csv"

// The existing files the export picker lets the user tap to replace (it asks before replacing
// one). It offers only files of these types, and a .csv file is not always "text/csv": Android's
// own name for one is "text/comma-separated-values", which is what an export saved in Downloads
// is called there on Android 10 and later. Without that type, the picker greyed out an earlier
// export, so it could not be replaced at all. Saving under the same name without tapping the
// file still makes a second one ("... (1).csv"); that is the picker's choice, not the app's. A
// provider that calls a .csv something else again (such as "text/plain") still greys it out.
private val EXPORT_REPLACEABLE_MIME_TYPES = arrayOf(EXPORT_MIME_TYPE, "text/comma-separated-values")

// Any file: what a .csv file is called depends on the app that holds it ("text/csv",
// "text/comma-separated-values", or no more than "application/octet-stream"), and a file the
// picker greys out cannot be imported at all. Whatever is picked is checked before anything
// is saved.
private val IMPORT_MIME_TYPES = arrayOf("*/*")

// One thread at a time for the whole process, so database work runs in order even across
// activity recreation (e.g. a save started just before rotation finishes before the new activity
// reloads the list)
private val databaseDispatcher = Dispatchers.IO.limitedParallelism(1)

// For saves and deletes, and for exports and imports. A save belongs to the process, not to the
// activity that started it: it still happens if the activity is destroyed first, and a failure
// the code does not expect reaches the uncaught exception handler (and crash reporting) even
// then. So does a delete the user has confirmed. (The tests look at it, to wait for what is
// still running on it.)
internal val saveScope = CoroutineScope(SupervisorJob() + databaseDispatcher)

// For reading and writing the documents of an export or import, which may be on a network
// drive and take their time: not something to make the database thread, and with it the next
// check-in, wait for
private val documentDispatcher = Dispatchers.IO

// The pickers offer only documents that can be read and written as a stream of bytes, which is
// what CATEGORY_OPENABLE asks for. The new file still gets EXPORT_MIME_TYPE; the system picker
// reads EXTRA_MIME_TYPES, when there is one, as the types of the files it offers to replace (and
// of the places it lists, which an extra type can only add to).
private class CreateExportDocument : ActivityResultContracts.CreateDocument(EXPORT_MIME_TYPE) {
    override fun createIntent(context: Context, input: String): Intent =
        super.createIntent(context, input)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .putExtra(Intent.EXTRA_MIME_TYPES, EXPORT_REPLACEABLE_MIME_TYPES)
}

private class OpenImportDocument : ActivityResultContracts.OpenDocument() {
    override fun createIntent(context: Context, input: Array<String>): Intent =
        super.createIntent(context, input).addCategory(Intent.CATEGORY_OPENABLE)
}

class MyTimeMainActivity : ComponentActivity() {

    private lateinit var checkInContentProvider: CheckInContentProvider

    // The check-ins the list shows and the delete of one, apart from this screen. Made when
    // first used, which is after onCreate has what it needs.
    private val checkInDays by lazy {
        CheckInDays(checkInContentProvider, transferOutcomes, saveScope, databaseDispatcher)
    }
    private var reload: Job? = null

    // What the screen shows (com.harringa.mytime.ui.MainScreen), which follows these as they
    // change: the list, null until it has been read (the tests look at it, to wait for it to
    // be read again); whether Check In can be tapped; the outcome its message is about; and
    // what it asks about a delete. The time picker is a view, which the screen only places.
    internal var checkIns by mutableStateOf<CheckInList?>(null)
        private set
    private var checkInEnabled by mutableStateOf(true)
    private var shownOutcome by mutableStateOf<TransferOutcomes.Unseen?>(null)
    private var deleteQuestion by mutableStateOf<DeleteQuestion?>(null)

    // The question about a delete that messages wait for: the one that is open, and still
    // that one for a moment after the user has closed it (see closed())
    private var messagesWaitFor: DeleteQuestion? = null
    private lateinit var timePicker: TimePicker

    private lateinit var foregroundSessions: ForegroundSessions

    // The time the user has set the picker to, and the stay in the app during which they did
    // (ForegroundSessions.current). Null while the picker shows the current time that onResume
    // put there. Saved with the activity: a recreated one has a new picker showing the current
    // time, as this picker does not save its own. (One that did would report its restored time
    // to the listener in onCreate as a pick, and would get it back only once the screen is
    // drawn, after onResume has set the time.)
    private var pickedTime: LocalTime? = null
    private var pickedInSession: String? = null

    // The system's file pickers, which need no storage permission: the user picks where the
    // export goes and which file to import, and the app gets access to that one document. Each
    // callback gets null when the user backs out of the picker. Registered here rather than at
    // the click: a result can come back to an activity that was recreated in the meantime.
    private val exportPicker = registerForActivityResult(CreateExportDocument()) { document ->
        foregroundSessions.backWithAResult()
        if (document != null) {
            val access = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            transfer(document, access) { outcomes ->
                outcomes.addExport { beforeOpening -> exportTo(document, beforeOpening) }
            }
        }
        transferOutcomes.documentAccess.pickerClosed()
    }
    private val importPicker = registerForActivityResult(OpenImportDocument()) { document ->
        foregroundSessions.backWithAResult()
        if (document != null) {
            transfer(document, Intent.FLAG_GRANT_READ_URI_PERMISSION) { outcomes ->
                outcomes.add(importFrom(document))
            }
        }
        transferOutcomes.documentAccess.pickerClosed()
    }

    private lateinit var transferOutcomes: TransferOutcomes

    // The outcomes this activity has been handed so far
    private var knownOutcomes: List<TransferOutcomes.Unseen> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        // The screen draws behind the system bars, whose icons are dark or light to suit it,
        // on every Android version. (From Android 15 the system would do the first half alone.)
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        foregroundSessions = ForegroundSessions.of(application)
        pickedTime = savedInstanceState?.getString(STATE_PICKED_TIME)?.let(LocalTime::parse)
        pickedInSession = savedInstanceState?.getString(STATE_PICKED_IN_SESSION)

        checkInContentProvider = CheckInContentProvider.getInstance(this)

        timePicker =
            layoutInflater.inflate(R.layout.time_picker, FrameLayout(this), false) as TimePicker
        // The picker does not keep its own time: see pickedTime. (The fields inside it never do.)
        timePicker.isSaveEnabled = false
        // Also called, before they return, by the calls in onResume that set the picker
        timePicker.setOnTimeChangedListener { _, hour, minute ->
            pickedTime = LocalTime.of(hour, minute)
            pickedInSession = foregroundSessions.current
        }

        setContent {
            MyTimeTheme {
                MainScreen(
                    checkIns = checkIns,
                    timePicker = timePicker,
                    checkInEnabled = checkInEnabled,
                    onCheckIn = ::checkIn,
                    // When a question about a delete closes, nothing opens in its place, and
                    // the second tap of a double tap on its Cancel reaches the screen under
                    // it. A touch that begins on Check In while a question is open, or was a
                    // moment ago, is that tap.
                    checkInIgnoresTouch = { messagesWaitFor != null },
                    onExport = ::export,
                    onImport = ::import,
                    onAbout = { startActivity(Intent(this, AboutActivity::class.java)) },
                    message = shownOutcome,
                    // Its collector below then shows the next in line, or none
                    onMessageRead = { transferOutcomes.seen(it) },
                    onDeleteFrom = ::askWhichToDelete,
                    deleteQuestion = deleteQuestion,
                    onDeletePicked = ::askWhetherToDelete,
                    onDelete = ::delete,
                    onDeleteQuestionClosed = ::closed,
                )
            }
        }

        transferOutcomes = TransferOutcomes.of(application)
        // Starts with what an earlier activity was showing or waiting for: one that was
        // rotated, or closed while a file was still being read
        lifecycleScope.launch {
            transferOutcomes.unseen.collect { unseen ->
                val imported = (unseen - knownOutcomes.toSet())
                    .any { it.outcome is TransferOutcome.Imported }
                knownOutcomes = unseen
                if (imported) {
                    // The file may have been read long after the list was loaded on the way
                    // back from the file picker
                    updateCheckInList()
                }
                show(unseen.firstOrNull())
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_PICKED_TIME, pickedTime?.toString())
        outState.putString(STATE_PICKED_IN_SESSION, pickedInSession)
    }

    // The picker shows the current time whenever the user comes back to the app, so a check-in
    // is one tap. While the app stays in front, a time the user picked stays: through a visit to
    // About or to the file picker of an export or import, a rotation, and the system resuming
    // the activity more than once in a row.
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

    // The name the picker suggests, which the user can change: mytime-2026-01-05.csv
    private fun export() =
        openPicker(forExport = true) { exportPicker.launch("mytime-${LocalDate.now()}.csv") }

    private fun import() = openPicker(forExport = false) { importPicker.launch(IMPORT_MIME_TYPES) }

    private fun openPicker(forExport: Boolean, launch: () -> Unit) {
        try {
            launch()
        } catch (e: ActivityNotFoundException) {
            // A device without the system's Files app
            Log.w(TAG, "No file picker", e.withoutMessages())
            transferOutcomes.add(TransferOutcome.NoFilePicker(forExport))
            return
        }
        // The picker belongs to another app and covers this one, but the user has not left
        foregroundSessions.leavingForAResult()
        transferOutcomes.documentAccess.pickerOpened()
    }

    // Runs an export or import, which puts its outcome in line for show() below. Off the
    // database thread, which it only goes to for its part in the database: that part cannot
    // interleave with a check-in, and a document that is slow to read or write holds nothing
    // up. The access to the document is kept until it is done, also if this activity is not.
    private fun transfer(
        document: Uri,
        modeFlags: Int,
        work: suspend CheckInTransfer.(TransferOutcomes) -> Unit,
    ) {
        // Locals, so the work does not hold on to the activity
        val checkInTransfer =
            CheckInTransfer(applicationContext, checkInContentProvider, databaseDispatcher)
        val outcomes = transferOutcomes
        val access = outcomes.documentAccess.keep(document, modeFlags)
        val export = modeFlags and Intent.FLAG_GRANT_WRITE_URI_PERMISSION != 0
        saveScope.launch(documentDispatcher) {
            access.use { outcomes.sayingWhenSlow(export) { checkInTransfer.work(outcomes) } }
        }
    }

    // Shows the message about the outcome that is first in line, in place of any other. The
    // next in line shows when the user has dismissed this one, which takes it out of the line.
    // Taking a message away here is not the user dismissing it: its outcome stays unseen. The
    // message goes with the screen when the activity is destroyed, and its outcome stays
    // unseen then, too.
    //
    // Not on top of a question about a delete, or where one was a moment ago: the tap on its
    // way to Delete or Cancel would land on the message's OK, and count as having read it. The
    // message shows when the question has been answered.
    private fun show(unseen: TransferOutcomes.Unseen?) {
        shownOutcome = unseen.takeUnless { isFinishing || messagesWaitFor != null }
    }

    // The list shows a day in one row, so the first question is which of the day's check-ins,
    // unless it has only one. [day] is earliest first, as the row shows it, and two check-ins
    // at the same time are two entries: each is its own row in the database.
    private fun askWhichToDelete(day: List<ListedCheckIn>) {
        // Not on top of a message either, as show() has it the other way round. A long press
        // that began before the message opened ends here all the same.
        if (shownOutcome != null) {
            return
        }
        if (day.size == 1) {
            askWhetherToDelete(day.single())
        } else {
            ask(DeleteQuestion.Which(day))
        }
    }

    private fun askWhetherToDelete(checkIn: ListedCheckIn) {
        val askedAt = SystemClock.uptimeMillis()
        ask(
            DeleteQuestion.Whether(checkIn) {
                SystemClock.uptimeMillis() - askedAt < ViewConfiguration.getDoubleTapTimeout()
            },
        )
    }

    // One at a time, in place of any other: the check-in that Delete deletes is the one named
    // on screen. A question goes with the screen when the activity is destroyed, unanswered,
    // and the new activity does not ask again: it is one the user repeats if they still mean
    // it.
    private fun ask(question: DeleteQuestion) {
        deleteQuestion = question
        messagesWaitFor = question
    }

    // The user has closed [question], whichever way. It goes on holding messages back for a
    // moment: one would open where its buttons were, and the second tap of a double tap on
    // Delete or Cancel would land on the message's OK. Then the message that waited shows, if
    // there is one, unless another question has been asked since.
    private fun closed(question: DeleteQuestion) {
        if (deleteQuestion !== question) {
            return
        }
        deleteQuestion = null
        lifecycleScope.launch {
            delay(ViewConfiguration.getDoubleTapTimeout().toLong())
            if (messagesWaitFor === question) {
                messagesWaitFor = null
                show(knownOutcomes.firstOrNull())
            }
        }
    }

    // Deletes the row the user was shown, and shows the list without it
    private fun delete(checkIn: ListedCheckIn) {
        checkInDays.delete(checkIn)
        // Reads the check-ins on the database thread too, so after the delete above
        updateCheckInList(keepPlace = true)
    }

    private fun checkIn() {
        Log.d(TAG, "Clicked... ")

        // Prevent rapid button clicks. The button only shows it at the next frame, and a
        // second tap may come before that.
        if (!checkInEnabled) {
            return
        }
        checkInEnabled = false

        commitTypedTime()

        val newTime = LocalDateTime.now()
            .withHour(timePicker.hour)
            .withMinute(timePicker.minute)
            .withSecond(0)
            .withNano(0)

        Log.d(TAG, "Saving $newTime")

        // Whether it was saved (false for a duplicate), or null if the database refused it
        val saved = CompletableDeferred<Boolean?>()
        // Locals, so the save does not hold on to the activity
        val provider = checkInContentProvider
        val outcomes = transferOutcomes
        saveScope.launch {
            saved.complete(
                try {
                    provider.saveCheckIn(newTime)
                } catch (e: SQLiteException) {
                    // A full disk, say. Nothing was saved, and the user must hear of it: also
                    // when this activity is gone by now, so not from the code below.
                    Log.e(TAG, "Could not save the check-in", e.withoutMessages())
                    outcomes.add(TransferOutcome.CheckInNotSaved(newTime.toLocalTime()))
                    null
                },
            )
        }

        // Cancelled with the activity, so nothing below touches a destroyed activity
        lifecycleScope.launch {
            if (saved.await() == false) {
                Toast.makeText(
                    this@MyTimeMainActivity,
                    getString(
                        R.string.duplicateCheckInMessage,
                        newTime.listedTime(),
                    ),
                    Toast.LENGTH_SHORT,
                ).show()
            }
            updateCheckInList()
            // Re-enable button after operation completes
            checkInEnabled = true
        }
    }

    // Reloads the list shortly, once however often it is asked to in the meantime. A new list
    // starts at its top, which is where a new check-in shows. With [keepPlace] it stays where
    // the user has scrolled it to, and TalkBack stays on the day it was reading: after a
    // delete, that is the day whose total just changed.
    private fun updateCheckInList(keepPlace: Boolean = false) {
        reload?.cancel()
        reload = lifecycleScope.launch {
            delay(RELOAD_DEBOUNCE_MILLIS)
            val read = checkInDays.load()
            if (!isFinishing) {
                checkIns = CheckInList(read, keepsItsPlace = keepPlace)
            }
        }
    }
}
