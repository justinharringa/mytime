package com.harringa.mytime

import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.sqlite.SQLiteException
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.text.format.DateFormat
import android.util.Log
import android.view.ViewConfiguration
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.harringa.mytime.repository.CheckInContentProvider
import com.harringa.mytime.transfer.CheckInTransfer
import com.harringa.mytime.transfer.TransferOutcome
import com.harringa.mytime.transfer.TransferOutcomes
import com.harringa.mytime.ui.CheckInList
import com.harringa.mytime.ui.CheckInTime
import com.harringa.mytime.ui.CustomTime
import com.harringa.mytime.ui.OtherDay
import com.harringa.mytime.ui.DeleteQuestion
import com.harringa.mytime.ui.MainScreen
import com.harringa.mytime.ui.MyTimeTheme
import com.harringa.mytime.ui.NextCheckIn
import com.harringa.mytime.view.ListedCheckIn
import com.harringa.mytime.view.PhoneClock
import com.harringa.mytime.view.fullDate
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Locale
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

private const val TAG = "MyTimeMainActivity"

private const val RELOAD_DEBOUNCE_MILLIS = 100L

// As long as the second of two clicks may take that were meant as one
private const val NOT_A_SECOND_CLICK_MILLIS = 1_000L

private const val STATE_CHECK_IN_TIME = "checkInTime"
private const val STATE_CUSTOM_TIME = "customTime"
private const val STATE_OTHER_DAY = "otherDay"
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

private val usedPicks = UsedPicks()

private val lastSaved = LastSaved()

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
    // be read again); the target for a day's total, and the side of the screen that its buttons are
    // on; whether Check In can be tapped; the outcome its message is about; and what it asks about
    // a delete.
    internal var checkIns by mutableStateOf<CheckInList?>(null)
        private set
    private var dailyTarget by mutableStateOf(Preferences.DEFAULT_DAILY_TARGET)
    private var leftHanded by mutableStateOf(false)
    private var checkInEnabled by mutableStateOf(true)

    // Whether a check-in is on its way to the database, and whether the list has yet to be read
    // after one, or after an undo. What the button says is out of date until both are done.
    private var isSaving = false
    private var listIsBehind = false

    // To another time zone, and the list has not been read again since
    private var phoneHasMoved = false
    private var shownOutcome by mutableStateOf<TransferOutcomes.Unseen?>(null)
    private var deleteQuestion by mutableStateOf<DeleteQuestion?>(null)

    // What the user has opened that messages wait for, the time picker, the date picker or a question
    // about a delete: the one that is open, and still that one for a moment after the user has closed
    // it (see letMessagesThroughAfter())
    private var messagesWaitFor: Any? = null

    // What a tap on a day of the list last said
    private var hint: Toast? = null

    // When what is under the user's finger last became something else at their tap, with no dialog
    // to wait for: a message was dismissed, or a check-in was saved or undone
    private var changedAt: Long? = null

    // When the button last became one for another check-in at a save or an undo
    private var buttonChangedAt: Long? = null

    private lateinit var foregroundSessions: ForegroundSessions

    // What the next check-in is for, and the time picker or the date picker while it is open; and
    // the stay in the app that they belong to (ForegroundSessions.current). All are saved with the
    // activity, and onResume drops all but the last when the user is in another stay by then. A
    // picker's own state is in here too, not remembered by the screen, which would bring it
    // back whatever the stay.
    private var checkInTime by mutableStateOf(CheckInTime.NOW)
    private var customTime by mutableStateOf<CustomTime?>(null)
    private var otherDay by mutableStateOf<OtherDay?>(null)
    private var pickedInSession: String? = null

    // The check-in that the screen offers to undo
    private var justSaved by mutableStateOf<JustSaved?>(null)

    // The time on the clock, as of the last full minute, while the screen is there to show it
    private var now by mutableStateOf(ZonedDateTime.now())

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
        savedInstanceState?.getString(STATE_CHECK_IN_TIME)?.let { checkInTime = CheckInTime.fromSaved(it) }
        customTime = savedInstanceState?.getBundle(STATE_CUSTOM_TIME)?.let(CustomTime::fromSaved)
        otherDay = savedInstanceState?.getBundle(STATE_OTHER_DAY)?.let { OtherDay.fromSaved(it, locale()) }
        messagesWaitFor = customTime ?: otherDay
        pickedInSession = savedInstanceState?.getString(STATE_PICKED_IN_SESSION)

        checkInContentProvider = CheckInContentProvider.getInstance(this)

        setContent {
            MyTimeTheme {
                MainScreen(
                    checkIns = checkIns,
                    dailyTarget = dailyTarget,
                    leftHanded = leftHanded,
                    checkInTime = checkInTime,
                    now = now,
                    onNow = { pick(CheckInTime.NOW) },
                    onMoveBy = { minutes -> pick(checkInTime.movedBy(minutes, now)) },
                    onCustom = ::openCustomTime,
                    customTime = customTime,
                    onCustomPicked = ::pick,
                    onCustomClosed = ::close,
                    onOtherDay = ::openOtherDay,
                    otherDay = otherDay,
                    onOtherDayPicked = ::pick,
                    onOtherDayClosed = ::close,
                    checkInEnabled = checkInEnabled,
                    onCheckIn = ::checkIn,
                    onStillCheckedIn = { save(it.aroundMidnight, CheckInTime.NOW) },
                    justSaved = justSaved,
                    onUndo = ::undo,
                    // When the time picker, a question about a delete or the last message
                    // closes, nothing opens in its place, and the second tap of a double tap on
                    // its OK or Cancel reaches the screen under it. A touch that begins there a
                    // moment after one has closed is that tap. So it is after a check-in, when a
                    // second one would be for now, which the user has not asked for.
                    ignoresTaps = { messagesWaitFor != null || somethingJustChanged() },
                    ignoresTouch = { wentDownAt -> messagesWaitFor != null || somethingJustChanged(wentDownAt) },
                    onExport = ::export,
                    onImport = ::import,
                    onSettings = { startActivity(Intent(this, SettingsActivity::class.java)) },
                    onHelp = { startActivity(Intent(this, HelpActivity::class.java)) },
                    onAbout = { startActivity(Intent(this, AboutActivity::class.java)) },
                    message = shownOutcome,
                    // Its collector below then shows the next in line, or none
                    onMessageRead = {
                        changedAt = SystemClock.uptimeMillis()
                        transferOutcomes.seen(it)
                    },
                    onAddTo = ::openCustomTimeFor,
                    onNothingToAdd = ::sayHowToDelete,
                    onDeleteFrom = ::askWhichToDelete,
                    deleteQuestion = deleteQuestion,
                    onDeletePicked = ::askWhetherToDelete,
                    onDelete = ::delete,
                    onDeleteQuestionClosed = ::closed,
                )
            }
        }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                // The button saves the time that it shows, so that has to be right at once
                val clockIsSet = Channel<Unit>(Channel.CONFLATED)
                val receiver = object : BroadcastReceiver() {
                    override fun onReceive(context: Context, intent: Intent) {
                        clockIsSet.trySend(Unit)
                    }
                }
                val changes = IntentFilter(Intent.ACTION_TIME_CHANGED).apply { addAction(Intent.ACTION_TIMEZONE_CHANGED) }
                registerReceiver(receiver, changes)
                try {
                    while (true) {
                        // One look at the clock for both. With a second one, which can be in the
                        // next minute already, the time would stay a minute behind until the one
                        // after that.
                        val clock = ZonedDateTime.now()
                        if (clock.zone != now.zone) {
                            // Another day may have begun or ended here, and each check-in without a
                            // zone goes with the phone
                            phoneHasMoved = true
                            updateCheckInList(isBehind = true)
                        }
                        now = clock
                        withTimeoutOrNull(CheckInTime.millisToTheNextMinute(clock)) { clockIsSet.receive() }
                    }
                } finally {
                    unregisterReceiver(receiver)
                }
            }
        }

        // Also one of a save that an earlier activity began
        lifecycleScope.launch {
            lastSaved.justSaved.collect { saved ->
                saved?.let(::goBackToNow)
                justSaved = saved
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
                    updateCheckInList(isBehind = true)
                }
                show(unseen.firstOrNull())
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_CHECK_IN_TIME, checkInTime.toSaved())
        outState.putBundle(STATE_CUSTOM_TIME, customTime?.toSaved())
        outState.putBundle(STATE_OTHER_DAY, otherDay?.toSaved())
        outState.putString(STATE_PICKED_IN_SESSION, pickedInSession)
    }

    // A check-in is for now whenever the user comes back to the app, so it is one tap. While the
    // app stays in front, what the user picked stays until it is saved, and a picker if it is open: through
    // a visit to Settings, Help or About, or to the file picker of an export or import, a rotation, and the system
    // resuming the activity more than once in a row.
    override fun onResume() {
        super.onResume()
        // The user may be back from the Settings screen
        val preferences = Preferences(this)
        dailyTarget = preferences.dailyTarget
        leftHanded = preferences.leftHanded
        updateCheckInList()
        if (pickedInSession != foregroundSessions.current) {
            pickedInSession = foregroundSessions.current
            pick(CheckInTime.NOW)
            customTime?.let(::close)
            otherDay?.let(::close)
            lastSaved.end()
        }
    }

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
    // Not on top of a question about a delete or a picker, or where one was a moment
    // ago: the tap on its way to Delete or Cancel would land on the message's OK, and count as
    // having read it. The message shows when the question has been answered.
    private fun show(unseen: TransferOutcomes.Unseen?) {
        shownOutcome = unseen.takeUnless { isFinishing || messagesWaitFor != null }
        if (shownOutcome != null) {
            takeTheHintAway()
        }
    }

    // At [at], or not long before it, or since. A touch may reach the app late, while that is busy.
    private fun somethingJustChanged(at: Long = SystemClock.uptimeMillis()): Boolean = changedAt.let {
        it != null && at - it < ViewConfiguration.getDoubleTapTimeout()
    }

    // The list shows a day in one row, so the first question is which of the day's check-ins,
    // unless it has only one. [day] is earliest first, as the row shows it, and two check-ins
    // at the same time are two entries: each is its own row in the database.
    private fun askWhichToDelete(day: List<ListedCheckIn>) {
        // Not on top of a message either, as show() has it the other way round, or of a picker. A
        // long press that began before it opened ends here all the same.
        if (shownOutcome != null || aPickerIsOpen()) {
            return
        }
        if (day.size == 1) {
            askWhetherToDelete(day.single())
        } else {
            ask(DeleteQuestion.Which(day))
        }
    }

    // A tap on a day that has all its check-ins is most likely a try to change one. Nothing on
    // the screen says how: a long press.
    private fun sayHowToDelete() {
        // Not under what has opened since the tap
        if (shownOutcome != null || deleteQuestion != null || aPickerIsOpen()) {
            return
        }
        takeTheHintAway()
        hint = Toast.makeText(this, R.string.howToDeleteHint, Toast.LENGTH_SHORT).also(Toast::show)
    }

    // Android shows toasts one after the other, for as long as that takes: what comes next must
    // not wait for the hint, nor have it on top
    private fun takeTheHintAway() {
        hint?.cancel()
        hint = null
    }

    private fun askWhetherToDelete(checkIn: ListedCheckIn) {
        val askedAt = SystemClock.uptimeMillis()
        ask(
            DeleteQuestion.Whether(checkIn) { wentDownAt ->
                wentDownAt - askedAt < ViewConfiguration.getDoubleTapTimeout()
            },
        )
    }

    // One at a time, in place of any other: the check-in that Delete deletes is the one named
    // on screen. A question goes with the screen when the activity is destroyed, unanswered,
    // and the new activity does not ask again: it is one the user repeats if they still mean
    // it.
    private fun ask(question: DeleteQuestion) {
        takeTheHintAway()
        deleteQuestion = question
        messagesWaitFor = question
    }

    // The user has closed [question], whichever way
    private fun closed(question: DeleteQuestion) {
        if (deleteQuestion === question) {
            deleteQuestion = null
            letMessagesThroughAfter(question)
        }
    }

    // Opens the time picker, at the time that Check In would save now
    private fun openCustomTime() = open { now, is24Hour -> CustomTime(checkInTime, now, is24Hour) }

    // The same for [day], which the list shows as missing a check-in
    private fun openCustomTimeFor(day: LocalDate) =
        open { now, is24Hour -> CustomTime(day, zoneOf(day, now), now, is24Hour) }

    // A time that is set for a day that was spent elsewhere is one of there, as the list shows them.
    // Today is where the phone is.
    private fun zoneOf(day: LocalDate, now: ZonedDateTime): ZoneId? =
        if (day == now.toLocalDate()) null else checkIns?.zoneOf(day, now.zone)

    private fun open(picker: (now: ZonedDateTime, is24Hour: Boolean) -> CustomTime) {
        if (aPickerCanOpen()) {
            takeTheHintAway()
            customTime = picker(ZonedDateTime.now(), DateFormat.is24HourFormat(this))
            messagesWaitFor = customTime
        }
    }

    // Opens the date picker, on the day that Check In would save now
    private fun openOtherDay() {
        if (aPickerCanOpen()) {
            takeTheHintAway()
            val now = ZonedDateTime.now()
            otherDay = OtherDay.of(checkInTime.at(now).toLocalDate(), now.toLocalDate(), locale())
            messagesWaitFor = otherDay
        }
    }

    // One thing at a time, as in askWhichToDelete(): the tap may have been on its way when the
    // other opened.
    private fun aPickerCanOpen() = shownOutcome == null && deleteQuestion == null && !aPickerIsOpen()

    private fun aPickerIsOpen() = customTime != null || otherDay != null

    // The one that the screen writes its dates in
    private fun locale(): Locale = resources.configuration.locales[0]

    private fun pick(time: CheckInTime) {
        checkInTime = time
        // Whoever has picked something since has asked for that
        buttonChangedAt = null
        usedPicks.forgetTheLast()
    }

    // The user has confirmed the time that is set in [custom]
    private fun pick(custom: CustomTime) {
        if (customTime === custom) {
            val now = ZonedDateTime.now()
            val picked = custom.picked(now, usedPicks::contains)
            pick(picked.whereTheUserWas(zoneOf(picked.picked.toLocalDate(), now), now))
            close(custom)
        }
    }

    // The user has confirmed [day] in [other]. A time that they have set goes to that day. "Now"
    // cannot: the time that it happens to be is not one that anybody chose for
    // another day, so the time picker asks for it. What was picked before stays if that is closed.
    private fun pick(other: OtherDay, day: LocalDate) {
        if (otherDay === other) {
            close(other)
            val now = ZonedDateTime.now()
            when (val picked = checkInTime) {
                is CheckInTime.Custom -> pick(picked.onDay(day, now, zoneOf(day, now)))
                CheckInTime.Now -> if (day != picked.at(now).toLocalDate()) openCustomTimeFor(day)
            }
        }
    }

    private fun close(other: OtherDay) {
        if (otherDay === other) {
            otherDay = null
            letMessagesThroughAfter(other)
        }
    }

    private fun close(custom: CustomTime) {
        if (customTime === custom) {
            customTime = null
            letMessagesThroughAfter(custom)
        }
    }

    // What has just closed, [closed], goes on holding messages back for a moment: one would
    // open where its buttons were, and the second tap of a double tap on them would land on the
    // message's OK. Then the message that waited shows, if there is one, unless something else
    // has been opened since.
    private fun letMessagesThroughAfter(closed: Any) {
        lifecycleScope.launch {
            delay(ViewConfiguration.getDoubleTapTimeout().toLong())
            if (messagesWaitFor === closed) {
                messagesWaitFor = null
                show(knownOutcomes.firstOrNull())
            }
        }
    }

    // The next check-in is for now again: a day or a time that stayed picked would be saved with
    // the next tap, by someone who is thinking of today. Once for each check-in, and not if the user
    // has picked something else since. The time picker can be open by now, on this pick, and must
    // still find that it is used: so not with pick().
    private fun goBackToNow(saved: JustSaved) {
        if (!saved.isPickDropped) {
            saved.isPickDropped = true
            changedAt = SystemClock.uptimeMillis()
            if (checkInTime == saved.pick) {
                checkInTime = CheckInTime.NOW
                buttonChangedAt = changedAt
            } else if (saved.checkIns.size > 1) {
                // Still checked in: the time that is set stays, and is one to check out at now
                buttonChangedAt = changedAt
            }
        }
    }

    // Takes away what was just saved, and no other, and brings back what was picked for it: most
    // likely that is nearly right. The line under the list then says how things are again.
    private fun undo(saved: JustSaved) {
        // Not while the next one is on its way: that is in or out by this one
        if (isSaving || !lastSaved.end(saved)) {
            return
        }
        changedAt = SystemClock.uptimeMillis()
        if (checkInTime == CheckInTime.NOW) {
            pick(saved.toCorrect(ZonedDateTime.now()))
            // The keys are on the button now, and the second of two clicks would save it again
            buttonChangedAt = changedAt
        }
        // If that fails, a message says so
        checkInDays.delete(*saved.checkIns.toTypedArray())
        updateCheckInList(keepPlace = true, isBehind = true)
    }

    // Deletes the row the user was shown, and shows the list without it
    private fun delete(checkIn: ListedCheckIn) {
        lastSaved.justSaved.value?.takeIf { saved -> saved.checkIns.any { it.id == checkIn.id } }?.let(lastSaved::end)
        checkInDays.delete(checkIn)
        // Reads the check-ins on the database thread too, so after the delete above
        updateCheckInList(keepPlace = true, isBehind = true)
    }

    // Saves the minute that the button names, also if the clock has gone on since
    private fun checkIn(next: NextCheckIn, byTouch: Boolean) {
        // A second click may come late, with a keyboard or Switch Access. By then the button is for
        // another check-in, which the user has not asked for. A second touch is dropped before it
        // gets here.
        val sinceItChanged = SystemClock.uptimeMillis() - (buttonChangedAt ?: Long.MIN_VALUE / 2)
        if (byTouch || sinceItChanged >= NOT_A_SECOND_CLICK_MILLIS) {
            save(listOf(next.moment), next.pick)
        }
    }

    /** Saves a check-in at each of [moments], or none if one of those minutes has one. */
    private fun save(moments: List<ZonedDateTime>, picked: CheckInTime) {
        // Prevent rapid button clicks. The button only shows it at the next frame, and a
        // second tap may come before that.
        if (!checkInEnabled) {
            return
        }
        isSaving = true
        takeTheHintAway()
        updateCheckInEnabled()

        val custom = picked as? CheckInTime.Custom
        custom?.let(usedPicks::saveBegins)

        Log.d(TAG, "Saving $moments")

        // Whether it was saved (false for a duplicate), or null if the database refused it
        val saved = CompletableDeferred<Boolean?>()
        // Locals, so the save does not hold on to the activity
        val provider = checkInContentProvider
        val outcomes = transferOutcomes
        // For now is the minute that the button named, also if midnight has come since it was touched.
        // "Still checked in" is for now as well, and ends then.
        val now = if (picked == CheckInTime.NOW) moments.last() else now
        saveScope.launch {
            saved.complete(
                try {
                    val new = provider.saveAllNew(moments, now)
                    custom?.let { usedPicks.saveEnds(it, isSaved = new != null) }
                    // Not one that had the minute already: what is picked stays, to be put right
                    new?.zip(moments) { row, moment -> ListedCheckIn(row.id, moment) }
                        ?.let { lastSaved.offer(JustSaved(it, picked)) }
                    new != null
                } catch (e: SQLiteException) {
                    // A full disk, say. Nothing was saved, and the user must hear of it: also
                    // when this activity is gone by now, so not from the code below.
                    Log.e(TAG, "Could not save the check-in", e.withoutMessages())
                    custom?.let { usedPicks.saveEnds(it, isSaved = false) }
                    outcomes.add(TransferOutcome.CheckInNotSaved(moments.last()))
                    null
                },
            )
        }

        // Cancelled with the activity, so nothing below touches a destroyed activity
        lifecycleScope.launch {
            val isSaved = saved.await()
            // Before the button can be tapped again
            lastSaved.justSaved.value?.let(::goBackToNow)
            if (isSaved == false) {
                // The button does not offer a minute that is taken: something else has just saved
                // it, an import say
                Toast.makeText(
                    this@MyTimeMainActivity,
                    duplicateMessage(moments.last()),
                    Toast.LENGTH_SHORT,
                ).show()
            }
            // One of an earlier day is not at the top, where a new check-in shows
            val day = checkIns?.dayWith(moments.last())?.day ?: moments.last().toLocalDate()
            updateCheckInList(showing = day.takeIf { it.isBefore(LocalDate.now().minusDays(1)) }, isBehind = true)
            isSaving = false
            updateCheckInEnabled()
        }
    }

    // Not until the list is as it is in the database again: whether the next one is in or out
    // follows from that
    private fun updateCheckInEnabled() {
        checkInEnabled = !isSaving && !listIsBehind
    }

    // With its day if that is not today, which the time does not say
    private fun duplicateMessage(checkIn: ZonedDateTime): String {
        val time = PhoneClock(this).timeThere(checkIn)
        val day = checkIn.toLocalDate()
        return if (day == LocalDate.now()) {
            getString(R.string.duplicateCheckInMessage, time)
        } else {
            getString(R.string.duplicateCheckInOnDayMessage, time, day.fullDate(resources))
        }
    }

    // Reloads the list shortly, once however often it is asked to in the meantime. A new list
    // starts at its top, which is where a new check-in shows. With [keepPlace] it stays where
    // the user has scrolled it to, and TalkBack stays on the day it was reading: after a
    // delete, that is the day whose total just changed. With [showing] it goes to that day, or
    // stays where it is if the day is in view. With [isBehind] the check-ins are known to be others
    // than the list has, and it is read at once, as it is the first time.
    private fun updateCheckInList(
        keepPlace: Boolean = false,
        showing: LocalDate? = null,
        isBehind: Boolean = false,
    ) {
        if (isBehind) {
            listIsBehind = true
            updateCheckInEnabled()
        }
        reload?.cancel()
        reload = lifecycleScope.launch {
            if (!listIsBehind && checkIns != null) {
                delay(RELOAD_DEBOUNCE_MILLIS)
            }
            val read = try {
                checkInDays.load()
            } catch (e: SQLiteException) {
                // The first time after an update, this is where the database gets its new columns, and
                // a full disk has no room for them. The next look at the list tries again.
                Log.e(TAG, "Could not read the check-ins", e.withoutMessages())
                if (transferOutcomes.unseen.value.none { it.outcome == TransferOutcome.CheckInsNotRead }) {
                    transferOutcomes.add(TransferOutcome.CheckInsNotRead)
                }
                return@launch
            }
            // Not over the list that it says is not there
            transferOutcomes.unseen.value.filter { it.outcome == TransferOutcome.CheckInsNotRead }.forEach {
                if (it === shownOutcome) {
                    // A tap on its OK may be on its way
                    changedAt = SystemClock.uptimeMillis()
                }
                transferOutcomes.seen(it)
            }
            if (!isFinishing) {
                checkIns = CheckInList(read, keepsItsPlace = keepPlace, showing = showing)
                if (phoneHasMoved) {
                    phoneHasMoved = false
                    // The day that a time is set for is now one that was spent elsewhere
                    val now = ZonedDateTime.now()
                    (checkInTime as? CheckInTime.Custom)?.let {
                        checkInTime = it.whereTheUserWas(zoneOf(it.picked.toLocalDate(), now), now)
                    }
                }
                listIsBehind = false
                updateCheckInEnabled()
            }
        }
    }
}
