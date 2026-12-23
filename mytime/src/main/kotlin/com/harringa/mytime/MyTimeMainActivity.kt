package com.harringa.mytime

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.database.sqlite.SQLiteException
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.ViewConfiguration
import android.widget.Button
import android.widget.ListView
import android.widget.TimePicker
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import com.harringa.mytime.repository.CheckInContentProvider
import com.harringa.mytime.transfer.CheckInTransfer
import com.harringa.mytime.transfer.TransferOutcome
import com.harringa.mytime.transfer.TransferOutcomes
import com.harringa.mytime.transfer.describe
import com.harringa.mytime.transfer.title
import com.harringa.mytime.view.CheckInAdapter
import com.harringa.mytime.view.ListedCheckIn
import com.harringa.mytime.view.fullDate
import com.harringa.mytime.view.listedTime
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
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
// then. So does a delete the user has confirmed.
private val saveScope = CoroutineScope(SupervisorJob() + databaseDispatcher)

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

    // The outcomes this activity has been handed so far, the one its dialog is about, and
    // the dialog
    private var knownOutcomes: List<TransferOutcomes.Unseen> = emptyList()
    private var shownOutcome: TransferOutcomes.Unseen? = null
    private var outcomeDialog: AlertDialog? = null

    // The dialog that asks which check-in of a day to delete, or whether to delete one. Still
    // this for a moment after the user has closed it: see showDeleteDialog
    private var deleteDialog: AlertDialog? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        foregroundSessions = ForegroundSessions.of(application)
        pickedTime = savedInstanceState?.getString(STATE_PICKED_TIME)?.let(LocalTime::parse)
        pickedInSession = savedInstanceState?.getString(STATE_PICKED_IN_SESSION)

        checkInContentProvider = CheckInContentProvider.getInstance(this)

        findViewById<Button>(R.id.checkIn).setOnClickListener(::checkIn)
        checkInList = findViewById(R.id.checkInListView)
        // A long press on a day starts the delete of one of its check-ins. The list tells
        // TalkBack that its rows take one, and each row offers the same as an action of its
        // own (CheckInRow), for those who cannot press and hold or do not think to.
        checkInList.setOnItemLongClickListener { _, _, position, _ ->
            // A row to press is one of a CheckInAdapter: updateCheckInList sets no other
            askWhichToDelete((checkInList.adapter as CheckInAdapter).getItem(position))
            true
        }
        timePicker = findViewById(R.id.timePicker)
        // Also called, before they return, by the calls in onResume that set the picker
        timePicker.setOnTimeChangedListener { _, hour, minute ->
            pickedTime = LocalTime.of(hour, minute)
            pickedInSession = foregroundSessions.current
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

    override fun onDestroy() {
        // A dialog must not outlive its activity
        closeOutcomeDialog()
        // Unanswered, so nothing is deleted. The new activity does not ask again: a question
        // about deleting is one the user repeats if they still mean it.
        closeDeleteDialog()
        super.onDestroy()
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

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.main, menu)
        return super.onCreateOptionsMenu(menu)
    }

    // One branch per item in res/menu/main.xml
    override fun onOptionsItemSelected(item: MenuItem): Boolean = when (item.itemId) {
        R.id.action_export -> {
            // The name the picker suggests, which the user can change: mytime-2026-01-05.csv
            openPicker(forExport = true) { exportPicker.launch("mytime-${LocalDate.now()}.csv") }
            true
        }
        R.id.action_import -> {
            openPicker(forExport = false) { importPicker.launch(IMPORT_MIME_TYPES) }
            true
        }
        R.id.action_about -> {
            startActivity(Intent(this, AboutActivity::class.java))
            true
        }
        else -> super.onOptionsItemSelected(item)
    }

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

    // Shows the outcome that is first in line, if it is not showing already. A dialog rather
    // than a toast: it stays until the user has read it, and TalkBack reads its title and
    // text when it opens. The next in line shows when this one has been dismissed.
    private fun show(unseen: TransferOutcomes.Unseen?) {
        if (unseen === shownOutcome) {
            return
        }
        closeOutcomeDialog()
        // Not on top of a question about a delete, or where one was a moment ago: the tap on
        // its way to Delete or Cancel would land on this message's OK, and count as having
        // read it. The message shows when the question has been answered.
        if (unseen == null || isFinishing || deleteDialog != null) {
            return
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle(unseen.outcome.title)
            .setMessage(unseen.outcome.describe(resources))
            .setPositiveButton(android.R.string.ok, null)
            .create()
        // It opens when the export or import ends, which may be under a finger that is on its
        // way to Check In: a tap beside it must not count as having read it
        dialog.setCanceledOnTouchOutside(false)
        // Only when the user dismisses it: closeOutcomeDialog() takes this listener off first
        dialog.setOnDismissListener {
            outcomeDialog = null
            shownOutcome = null
            transferOutcomes.seen(unseen)
        }
        dialog.show()
        outcomeDialog = dialog
        shownOutcome = unseen
    }

    // Not the user dismissing it: the outcome stays unseen
    private fun closeOutcomeDialog() {
        outcomeDialog?.let {
            it.setOnDismissListener(null)
            it.dismiss()
        }
        outcomeDialog = null
        shownOutcome = null
    }

    // The list shows a day in one row, so the first question is which of the day's check-ins,
    // unless it has only one. [day] is earliest first, as the row shows it, and two check-ins
    // at the same time are two entries: each is its own row in the database.
    private fun askWhichToDelete(day: List<ListedCheckIn>) {
        // Not on top of a message either, as show() has it the other way round. A long press
        // that began before the message opened ends here all the same.
        if (outcomeDialog != null) {
            return
        }
        if (day.size == 1) {
            askWhetherToDelete(day.single())
            return
        }
        showDeleteDialog(
            AlertDialog.Builder(this)
                .setTitle(R.string.deleteCheckInTitle)
                .setItems(day.map { it.time }.toTypedArray()) { _, picked ->
                    askWhetherToDelete(day[picked])
                }
                .setNegativeButton(android.R.string.cancel, null)
                .create(),
        )
    }

    // Nothing is deleted before the user has seen exactly which check-in and said yes. A
    // question first, rather than a delete at once with an Undo after it: Check In only ever
    // saves a time of today, so a deleted check-in of an earlier day cannot be made again by
    // hand, and an Undo that shows for a few seconds is easy to miss, with TalkBack more so.
    //
    // ClickableViewAccessibility: the touch listener below makes no click of its own for a
    // screen reader to miss. It only drops a touch, and the button's click is the usual one.
    @SuppressLint("ClickableViewAccessibility")
    private fun askWhetherToDelete(checkIn: ListedCheckIn) {
        val question = AlertDialog.Builder(this)
            .setTitle(R.string.deleteCheckInTitle)
            .setMessage(
                getString(
                    R.string.deleteCheckInQuestion,
                    checkIn.time,
                    checkIn.dateTime.fullDate(resources),
                ),
            )
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.deleteCheckInButton) { _, _ -> delete(checkIn) }
            .create()
        showDeleteDialog(question)
        val shownAt = SystemClock.uptimeMillis()
        // A tap that was on its way before the question was there is not an answer to it. The
        // question opens where the list of the day's check-ins was, and the second tap of a
        // double tap on one of them can land on Delete. Judged by when the finger went down,
        // which is what follows the first tap that closely: the click comes when it lifts.
        // Delete from TalkBack or a keyboard is not a touch on the button, and is one
        // deliberate step there.
        question.getButton(AlertDialog.BUTTON_POSITIVE).setOnTouchListener { _, touch ->
            touch.downTime - shownAt < ViewConfiguration.getDoubleTapTimeout()
        }
    }

    // One at a time: the check-in that Delete deletes is the one named on screen
    private fun showDeleteDialog(dialog: AlertDialog) {
        closeDeleteDialog()
        // However the user closes it. It goes on holding messages back for a moment: one
        // would open where its buttons were, and the second tap of a double tap on Delete or
        // Cancel would land on the message's OK. Then the message that waited shows, if there
        // is one, unless this is no longer the question: another has taken its place, or
        // closeDeleteDialog() closed it.
        dialog.setOnDismissListener {
            lifecycleScope.launch {
                delay(ViewConfiguration.getDoubleTapTimeout().toLong())
                if (deleteDialog === dialog) {
                    deleteDialog = null
                    show(knownOutcomes.firstOrNull())
                }
            }
        }
        dialog.show()
        deleteDialog = dialog
    }

    // Not the user closing it: no message follows from here
    private fun closeDeleteDialog() {
        deleteDialog?.dismiss()
        deleteDialog = null
    }

    // Deletes the row the user was shown, whatever else is at the same time: see
    // CheckInContentProvider.deleteCheckIn. On the database thread like every other read and
    // write, so in turn: not in the middle of an import, and an export has read the check-ins
    // either with this one or without it.
    private fun delete(checkIn: ListedCheckIn) {
        // Locals, so the delete does not hold on to the activity
        val provider = checkInContentProvider
        val outcomes = transferOutcomes
        saveScope.launch {
            try {
                // False if it was gone already, which is what the user asked for
                provider.deleteCheckIn(checkIn.id)
            } catch (e: SQLiteException) {
                // A full disk, say. The check-in is still there, and the user must hear of it:
                // also when this activity is gone by now, so through the outcomes.
                Log.e(TAG, "Could not delete the check-in", e.withoutMessages())
                outcomes.add(TransferOutcome.CheckInNotDeleted(checkIn.dateTime))
            }
        }
        // Reads the check-ins on the database thread too, so after the delete above
        updateCheckInList(keepPlace = true)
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
            button.isEnabled = true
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
            // groupBy keeps the order of the check-ins, so the newest day comes first
            val checkInsByDate = withContext(databaseDispatcher) {
                val zone = ZoneId.systemDefault()
                checkInContentProvider.getAllSaved()
                    .map { ListedCheckIn(it.id, it.moment.atZone(zone).toLocalDateTime()) }
                    .groupBy { it.dateTime.toLocalDate() }
            }
            if (!isFinishing) {
                val shown = checkInList.adapter as? CheckInAdapter
                if (keepPlace && shown != null) {
                    shown.show(checkInsByDate)
                } else {
                    // Takes every row out of the list, and with it TalkBack's place in it
                    checkInList.adapter =
                        CheckInAdapter(this@MyTimeMainActivity, checkInsByDate, ::askWhichToDelete)
                }
            }
        }
    }
}
