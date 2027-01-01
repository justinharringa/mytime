package com.harringa.mytime

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.database.sqlite.SQLiteException
import android.net.Uri
import android.os.Build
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
import androidx.activity.viewModels
import androidx.annotation.RequiresApi
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.harringa.mytime.reminder.Reminders
import com.harringa.mytime.repository.CheckInContentProvider
import com.harringa.mytime.repository.TimeList
import com.harringa.mytime.transfer.CheckInTransfer
import com.harringa.mytime.transfer.TransferOutcome
import com.harringa.mytime.transfer.TransferOutcomes
import com.harringa.mytime.ui.CheckInList
import com.harringa.mytime.ui.CheckInTime
import com.harringa.mytime.ui.CustomTime
import com.harringa.mytime.ui.DaySheet
import com.harringa.mytime.ui.DaySheetActions
import com.harringa.mytime.ui.ListTab
import com.harringa.mytime.ui.OtherDay
import com.harringa.mytime.ui.MainScreen
import com.harringa.mytime.ui.MyTimeTheme
import com.harringa.mytime.ui.NOT_A_SECOND_CLICK_MILLIS
import com.harringa.mytime.ui.NextCheckIn
import com.harringa.mytime.view.ListedCheckIn
import com.harringa.mytime.view.PhoneClock
import com.harringa.mytime.view.fullDate
import com.harringa.mytime.widget.Widgets
import java.time.Duration
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Locale
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val TAG = "MyTimeMainActivity"

private const val RELOAD_DEBOUNCE_MILLIS = 100L

private const val STATE_OPEN_LIST = "openList"
private const val STATE_LIST_TO_OPEN = "listToOpen"

private const val STATE_CHECK_IN_TIME = "checkInTime"
private const val STATE_CUSTOM_TIME = "customTime"
private const val STATE_OTHER_DAY = "otherDay"
private const val STATE_DAY_SHEET = "daySheet"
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
internal val databaseDispatcher = Dispatchers.IO.limitedParallelism(1)

// For saves and undos, and for exports and imports. A save belongs to the process, not to the
// activity that started it: it still happens if the activity is destroyed first, and a failure
// the code does not expect reaches the uncaught exception handler (and crash reporting) even
// then. So does an undo.
internal val saveScope = CoroutineScope(SupervisorJob() + databaseDispatcher)

private val usedPicks = UsedPicks()

// The widget on the home screen saves and undoes as well: see com.harringa.mytime.widget.Widgets
internal val lastSaved = LastSaved()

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

    /**
     * The check-in since which the next one is for now again. Of this screen alone, also after a rotation: there can be a
     * second copy of it, behind it, with a pick of its own.
     */
    internal class BackToNow : ViewModel() {
        var since: JustSaved? = null
    }

    private val backToNow by viewModels<BackToNow>()

    private lateinit var checkInContentProvider: CheckInContentProvider

    // The check-ins the list shows and the undo of one, apart from this screen. Made when
    // first used, which is after onCreate has what it needs.
    private val checkInDays by lazy {
        CheckInDays(checkInContentProvider, transferOutcomes, saveScope, databaseDispatcher)
    }
    private var reload: Job? = null

    // What the screen shows (com.harringa.mytime.ui.MainScreen), which follows these as they
    // change: the list, null until it has been read (the tests look at it, to wait for it to
    // be read again); all of the user's lists, of which that is one; the target for a day's total, and the side of the screen that its buttons are
    // on; whether Check In can be tapped; the outcome its message is about; and the sheet of a day.
    internal var checkIns by mutableStateOf<CheckInList?>(null)
        private set
    private var lists by mutableStateOf<List<TimeList>>(emptyList())
    private var checkInsOfEach by mutableStateOf<Map<Long, CheckInList>>(emptyMap())
    private var dailyTarget by mutableStateOf<Duration?>(null)
    private var leftHanded by mutableStateOf(false)
    private var checkInEnabled by mutableStateOf(true)

    // The number of the list that is open. Preferences has it as well, for the next time. The screen of a list may have
    // changed it there, or a second copy of this screen: this one is what this one shows.
    private var openList by mutableLongStateOf(TimeList.FIRST)

    // The one that the user has just made, to go to once it has been read, or null to stay
    private var listToOpen: Long? = null

    // What the screen says of each list, or nothing while there is only one
    private val tabs by derivedStateOf {
        if (lists.size < 2) {
            emptyList()
        } else {
            lists.map { ListTab(it.id, it.name.orEmpty(), it.id == openList, checkInsOfEach[it.id]?.checkedInSince(now)) }
        }
    }

    private val preferences by lazy { Preferences(this) }

    // Whether a check-in is on its way to the database, and whether the list has yet to be read
    // after one, or after an undo. What the button says is out of date until both are done.
    private var isSaving = false
    private var listIsBehind = false

    // To another time zone, and the list has not been read again since
    private var phoneHasMoved = false
    private var shownOutcome by mutableStateOf<TransferOutcomes.Unseen?>(null)
    private var daySheet by mutableStateOf<DaySheet?>(null)

    // Whether what was changed in the sheet is on its way to the database, or an undo of that, and until
    // the list has been read again after it
    private var isSavingChanges by mutableStateOf(false)

    // What the user has opened that messages wait for, the time picker, the date picker or the id of the
    // sheet of a day: the one that is open, and still that one for a moment after the user has closed
    // it (see letMessagesThroughAfter())
    private var messagesWaitFor: Any? = null

    // When what is under the user's finger last became something else at their tap, with no dialog
    // to wait for: a message was dismissed, a check-in was saved or undone, something about the sheet
    // of a day has changed, or the totals are about to open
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

    // The changes to a day that it offers to undo
    private var justChanged by mutableStateOf<JustChanged?>(null)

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
            // The one that was open when the user picked it, whichever is by the time that it has been read
            val list = openList
            transfer(document, Intent.FLAG_GRANT_READ_URI_PERMISSION) { outcomes ->
                outcomes.add(importFrom(document, list))
            }
        }
        transferOutcomes.documentAccess.pickerClosed()
    }

    // The screen for a new list or to change one. Its button goes away with the tap, and a second one would be for
    // what is here in its place.
    private val listScreen = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == RESULT_OK) {
            changedAt = SystemClock.uptimeMillis()
            // Before onResume(), which reads it
            listToOpen = ListActivity.madeOf(result.data)
            if (listToOpen != null) {
                // It is newer than a tap on a widget that only brought that screen back
                listAskedFor = null
            }
        }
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
        daySheet = savedInstanceState?.getBundle(STATE_DAY_SHEET)?.let(DaySheet::fromSaved)
        messagesWaitFor = customTime ?: otherDay ?: daySheet?.id
        pickedInSession = savedInstanceState?.getString(STATE_PICKED_IN_SESSION)

        checkInContentProvider = CheckInContentProvider.getInstance(this)
        // The one that this screen showed, also if another one is open since: what was picked was for it
        openList = preferences.openList.let { savedInstanceState?.getLong(STATE_OPEN_LIST, it) ?: it }
        listToOpen = savedInstanceState?.getLong(STATE_LIST_TO_OPEN)?.takeIf { it != 0L }
        dailyTarget = preferences.targetOf(openList)

        setContent {
            MyTimeTheme {
                MainScreen(
                    checkIns = checkIns,
                    lists = tabs,
                    onList = ::goTo,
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
                    onInstead = { next, other -> save(next, other.day, other.withThese) },
                    // Of another list, there is nothing of it to be seen here
                    justSaved = justSaved?.takeIf { it.list == openList },
                    onUndo = ::undo,
                    justChanged = justChanged?.takeIf { it.list == openList },
                    onUndoChanges = ::undoChanges,
                    // When the time picker, the sheet of a day or the last message closes, nothing opens in
                    // its place, and the second tap of a double tap on its OK or Cancel reaches the screen
                    // under it. A touch that begins there a moment after one has closed is that tap. So it
                    // is after a check-in, when a second one would be for now, which the user has not asked
                    // for.
                    ignoresTaps = { messagesWaitFor != null || somethingJustChanged() },
                    ignoresTouch = { wentDownAt -> messagesWaitFor != null || somethingJustChanged(wentDownAt) },
                    onTotals = {
                        // It reads the check-ins as it opens. A tap here until it is there would save
                        // one that it does not have.
                        changedAt = SystemClock.uptimeMillis()
                        startActivity(screenFor(openList, TotalsActivity::class.java))
                    },
                    onNewList = { listScreen.launch(ListActivity.intent(this)) },
                    onEditList = { listScreen.launch(ListActivity.intent(this, openList)) },
                    onExport = ::export,
                    onImport = ::import,
                    onSettings = { startActivity(screenFor(openList, SettingsActivity::class.java)) },
                    onHelp = { startActivity(screenFor(openList, HelpActivity::class.java)) },
                    onAbout = { startActivity(Intent(this, AboutActivity::class.java)) },
                    message = shownOutcome,
                    // Its collector below then shows the next in line, or none
                    onMessageRead = {
                        changedAt = SystemClock.uptimeMillis()
                        transferOutcomes.seen(it)
                    },
                    onOpenDay = ::openDaySheet,
                    daySheet = daySheet,
                    daySheetActions = daySheetActions,
                    isSavingChanges = isSavingChanges,
                )
            }
        }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                // The button saves the time that it shows, so that has to be right at once
                clockByTheMinute().collect { clock ->
                    if (clock.zone != now.zone) {
                        // Another day may have begun or ended here, and each check-in without a
                        // zone goes with the phone
                        phoneHasMoved = true
                        updateCheckInList(isBehind = true)
                    }
                    now = clock
                }
            }
        }

        if (savedInstanceState == null) {
            // From before this screen, which nothing has changed on yet
            backToNow.since = lastSaved.justSaved.value
        }
        // Also one of a save that an earlier activity began
        lifecycleScope.launch {
            lastSaved.justSaved.collect { saved ->
                saved?.let(::goBackToNow)
                justSaved = saved
            }
        }
        lifecycleScope.launch { lastSaved.justChanged.collect { justChanged = it } }
        // Also what an earlier activity has saved or undone in the sheet of a day
        val endedBefore = lastSaved.changing.value.ended
        lifecycleScope.launch {
            lastSaved.changing.collect { changing ->
                if (changing.isUnderWay) {
                    isSavingChanges = true
                    updateCheckInEnabled()
                } else if (changing.ended != endedBefore) {
                    updateCheckInList(keepPlace = true, isBehind = true)
                }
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
                show()
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putLong(STATE_OPEN_LIST, openList)
        listToOpen?.let { outState.putLong(STATE_LIST_TO_OPEN, it) }
        outState.putString(STATE_CHECK_IN_TIME, checkInTime.toSaved())
        outState.putBundle(STATE_CUSTOM_TIME, customTime?.toSaved())
        outState.putBundle(STATE_OTHER_DAY, otherDay?.toSaved())
        outState.putBundle(STATE_DAY_SHEET, daySheet?.toSaved())
        outState.putString(STATE_PICKED_IN_SESSION, pickedInSession)
    }

    // A check-in is for now whenever the user comes back to the app, so it is one tap. While the
    // app stays in front, what the user picked stays until it is saved, and a picker if it is open: through
    // a visit to Totals, Settings, Help or About, or to the file picker of an export or import, a rotation,
    // and the system resuming the activity more than once in a row.
    override fun onResume() {
        super.onResume()
        // The user may be back from the Settings screen
        dailyTarget = preferences.targetOf(openList)
        leftHanded = preferences.leftHanded
        takeTheListAskedFor()
        // Or from the screen of a new list, which is the one to go on with. Not from a second copy of this screen: that
        // has a list of its own. But the one that is open here may be deleted since, and is not to be saved to.
        updateCheckInList(isBehind = listToOpen != null || preferences.openList != openList)
        if (pickedInSession != foregroundSessions.current) {
            pickedInSession = foregroundSessions.current
            pick(CheckInTime.NOW)
            customTime?.let(::close)
            otherDay?.let(::close)
            // Not what the user has changed and not saved: they may only have looked something up
            if (daySheet?.let { it.canClose && it.picking == null } == true) {
                daySheetActions.close()
            }
            lastSaved.end()
        }
        // The alarm of a reminder is gone if the user has stopped the app in Android's settings, and on a new phone
        // there never was one
        Reminders.lookSoon(this)
        Widgets.lookSoon(this)
    }

    // In a window over the home screen, this is not paused by a tap there, and so not resumed after it
    @RequiresApi(Build.VERSION_CODES.Q)
    override fun onTopResumedActivityChanged(isTopResumedActivity: Boolean) {
        super.onTopResumedActivityChanged(isTopResumedActivity)
        if (isTopResumedActivity && takeTheListAskedFor()) {
            updateCheckInList(isBehind = true)
        }
    }

    // From the widget of a list. It is gone to as a new one is.
    private fun takeTheListAskedFor(): Boolean {
        val list = listAskedFor ?: return false
        listAskedFor = null
        listToOpen = list
        return true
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
    // Not on top of a picker or the sheet of a day, or where one was a moment ago: the tap on its way to
    // OK or Cancel would land on the message's OK, and count as having read it. The message shows when
    // that is closed. Over the sheet only what is about its day, with nothing else in front of it.
    private fun show() {
        val sheet = daySheet
        shownOutcome = when {
            isFinishing -> null
            // Without a list there is no sheet to be seen, nor what is over it
            sheet != null && checkIns == null -> knownOutcomes.firstOrNull { it.outcome == TransferOutcome.CheckInsNotRead }
            messagesWaitFor == null -> knownOutcomes.firstOrNull()
            sheet == null || messagesWaitFor != sheet.id || sheet.picking != null || sheet.asksToDiscard -> null
            else -> knownOutcomes.firstOrNull { it.outcome.isAboutTheSheet }
        }
    }

    private val TransferOutcome.isAboutTheSheet: Boolean
        get() = this is TransferOutcome.ChangesNotSaved || this is TransferOutcome.ChangesNotUndone ||
            this == TransferOutcome.CheckInsNotRead

    // At [at], or not long before it, or since. A touch may reach the app late, while that is busy.
    private fun somethingJustChanged(at: Long = SystemClock.uptimeMillis()): Boolean = changedAt.let {
        it != null && at - it < ViewConfiguration.getDoubleTapTimeout()
    }

    // Shows another list. What was picked for a check-in was for the one that was open, and so was the day.
    private fun goTo(list: Long) {
        // Also if it is that one: the menu of all lists has closed, and the button may have been under it
        changedAt = SystemClock.uptimeMillis()
        val itsCheckIns = checkInsOfEach[list]
        if (list != openList && itsCheckIns != null && aPickerCanOpen()) {
            listToOpen = null
            // From its top, wherever it was
            showList(list, itsCheckIns.fromItsTop())
        }
    }

    private fun showList(list: Long, itsCheckIns: CheckInList) {
        if (list != openList) {
            openList = list
            // For the next time
            preferences.openList = list
            pick(CheckInTime.NOW)
            customTime?.let(::close)
            otherDay?.let(::close)
            // Only if its list is gone
            daySheet?.let { daySheetActions.close() }
        }
        dailyTarget = preferences.targetOf(list)
        checkIns = itsCheckIns
    }

    // Opens the sheet of [day], whatever the day is like. One thing at a time: the tap may have been on its
    // way when something else opened.
    private fun openDaySheet(day: LocalDate) {
        if (aPickerCanOpen()) {
            changedAt = SystemClock.uptimeMillis()
            daySheet = DaySheet(day).also { messagesWaitFor = it.id }
        }
    }

    private val daySheetActions = object : DaySheetActions {

        override fun change(id: Long, moment: ZonedDateTime) =
            becomes { it.changing(id, moment, ZonedDateTime.now(), is24Hour()) }

        override fun delete(id: Long) = becomes { it.with(it.changes.deleting(id)) }

        override fun switchDate(id: Long, moment: ZonedDateTime) = becomes { it.onTheOtherDate(id, moment, checkIns!!) }

        override fun takeBack(id: Long) = becomes { it.takingBack(id, checkIns!!) }

        override fun addATime() = becomes {
            val now = ZonedDateTime.now()
            it.addingATime(zoneOf(it.day, now), now, is24Hour())
        }

        override fun addABreak() = becomes {
            val now = ZonedDateTime.now()
            it.addingABreak(checkIns!!.with(it.changes, it.day), zoneOf(it.day, now), now, is24Hour())
        }

        override fun picked(picker: CustomTime) {
            becomes(picker) { it.picked(checkIns!!, ZonedDateTime.now(), is24Hour()) }
            letMessagesThroughOverTheSheet()
        }

        override fun close(picker: CustomTime) {
            becomes(picker) { it.copy(picking = null) }
            letMessagesThroughOverTheSheet()
        }

        override fun save() = saveChanges()

        override fun undo(changed: JustChanged) = undoChanges(changed)

        override fun askToDiscard() = becomes { it.copy(asksToDiscard = true) }

        override fun keepEditing() {
            becomes { it.copy(asksToDiscard = false) }
            letMessagesThroughOverTheSheet()
        }

        override fun close() {
            daySheet?.let { sheet ->
                daySheet = null
                letMessagesThroughAfter(sheet.id)
            }
        }

        override fun ignoresTouch(wentDownAt: Long) = somethingJustChanged(wentDownAt)

        // What is under the finger is something else then, and not for the second tap of a double tap.
        // With a [picker], only while that is the one that is open; without, only while none is.
        private fun becomes(picker: CustomTime? = null, then: (DaySheet) -> DaySheet) {
            daySheet?.takeIf { it.picking?.picker === picker && checkIns != null }?.let {
                changedAt = SystemClock.uptimeMillis()
                daySheet = then(it)
            }
        }
    }

    // As letMessagesThroughAfter(), for what is about the sheet that stays open
    private fun letMessagesThroughOverTheSheet() {
        lifecycleScope.launch {
            delay(ViewConfiguration.getDoubleTapTimeout().toLong())
            show()
        }
    }

    // Writes all that the user has changed in the sheet, or nothing. The sheet keeps it until the list has
    // it: if nothing was saved, nothing has to be done again.
    private fun saveChanges() {
        val sheet = daySheet ?: return
        val seen = checkIns ?: return
        if (!checkInEnabled || sheet.changes.isEmpty()) {
            return
        }
        val refused = sheet.whyNotSaved(sheet.changes, seen)
        daySheet = sheet.copy(refused = refused)
        if (refused != null) {
            return
        }
        val day = sheet.day
        val changes = sheet.changes.toSave(seen, day)
        val now = ZonedDateTime.now()
        val provider = checkInContentProvider
        val outcomes = transferOutcomes
        changeTheDatabase {
            try {
                val changed = provider.change(changes, now)
                if (changed == null) {
                    outcomes.add(TransferOutcome.ChangesNotSaved(day, haveChangedSince = true))
                } else {
                    lastSaved.offer(JustChanged(day, sheet.changes, changed))
                }
            } catch (e: SQLiteException) {
                Log.e(TAG, "Could not save the changes", e.withoutMessages())
                outcomes.add(TransferOutcome.ChangesNotSaved(day))
            }
        }
    }

    // Takes back all that was saved with one Save, or nothing
    private fun undoChanges(justChanged: JustChanged) {
        if (!checkInEnabled || !lastSaved.end(justChanged)) {
            return
        }
        daySheet = daySheet?.copy(refused = null)
        val provider = checkInContentProvider
        val outcomes = transferOutcomes
        changeTheDatabase {
            val isUndone = try {
                provider.undo(justChanged.changed)
            } catch (e: SQLiteException) {
                Log.e(TAG, "Could not undo the changes", e.withoutMessages())
                // There may be room for it later
                lastSaved.offerAgain(justChanged)
                false
            }
            if (!isUndone) {
                outcomes.add(TransferOutcome.ChangesNotUndone(justChanged.day))
            }
        }
    }

    // In the scope of the process, as a check-in. Whichever activity is there when it ends reads the list
    // again: see the collector of lastSaved.changing.
    private fun changeTheDatabase(work: () -> Unit) {
        changedAt = SystemClock.uptimeMillis()
        // With a keyboard, the button of the screen has the focus after Undo there
        buttonChangedAt = changedAt
        // One that is under way has the check-ins from before this
        reload?.cancel()
        isSavingChanges = true
        updateCheckInEnabled()
        lastSaved.changeBegins()
        saveScope.launch {
            work()
            lastSaved.changeEnds()
        }
    }

    private fun is24Hour() = DateFormat.is24HourFormat(this)

    // Opens the time picker, at the time that Check In would save now
    private fun openCustomTime() = open { now, is24Hour -> CustomTime(checkInTime, now, is24Hour) }

    // The same for [day], which the user has picked
    private fun openCustomTimeFor(day: LocalDate) =
        open { now, is24Hour -> CustomTime(day, zoneOf(day, now), now, is24Hour) }

    // A time that is set for a day that was spent elsewhere is one of there, as the list shows them.
    // Today is where the phone is.
    private fun zoneOf(day: LocalDate, now: ZonedDateTime): ZoneId? =
        if (day == now.toLocalDate()) null else checkIns?.zoneOf(day, now.zone)

    private fun open(picker: (now: ZonedDateTime, is24Hour: Boolean) -> CustomTime) {
        if (aPickerCanOpen()) {
            customTime = picker(ZonedDateTime.now(), is24Hour())
            messagesWaitFor = customTime
        }
    }

    // Opens the date picker, on the day that Check In would save now
    private fun openOtherDay() {
        if (aPickerCanOpen()) {
            val now = ZonedDateTime.now()
            otherDay = OtherDay.of(checkInTime.at(now).toLocalDate(), now.toLocalDate(), locale())
            messagesWaitFor = otherDay
        }
    }

    // One thing at a time: the tap may have been on its way when the other opened
    private fun aPickerCanOpen() = shownOutcome == null && daySheet == null && !aPickerIsOpen()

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
            if (messagesWaitFor == closed) {
                messagesWaitFor = null
                show()
            }
        }
    }

    // The next check-in is for now again: a day or a time that stayed picked would be saved with
    // the next tap, by someone who is thinking of today. Once for each check-in, and not if the user
    // has picked something else since. The time picker can be open by now, on this pick, and must
    // still find that it is used: so not with pick().
    private fun goBackToNow(saved: JustSaved) {
        if (backToNow.since != saved) {
            backToNow.since = saved
            changedAt = SystemClock.uptimeMillis()
            // The same time may be picked in another list
            if (saved.list == openList && checkInTime == saved.pick) {
                checkInTime = CheckInTime.NOW
                buttonChangedAt = changedAt
            }
        }
    }

    // Takes away what was just saved, and no other, and brings back what was picked for it: most
    // likely that is nearly right. The line under the list then says how things are again.
    private fun undo(saved: JustSaved) {
        // Not while the next one is on its way: that is in or out by this one
        if (!checkInEnabled || !lastSaved.end(saved)) {
            return
        }
        changedAt = SystemClock.uptimeMillis()
        if (checkInTime == CheckInTime.NOW) {
            pick(saved.toCorrect(ZonedDateTime.now()))
            // The keys are on the button now, and the second of two clicks would save it again
            buttonChangedAt = changedAt
        }
        // If that fails, a message says so
        checkInDays.delete(saved.checkIn, saved.gotADay)
        updateCheckInList(keepPlace = true, isBehind = true)
    }

    // Saves the minute that the button names, also if the clock has gone on since
    private fun checkIn(next: NextCheckIn, byTouch: Boolean) {
        // A second click may come late, with a keyboard or Switch Access. By then the button is for
        // another check-in, which the user has not asked for. A second touch is dropped before it
        // gets here.
        val sinceItChanged = SystemClock.uptimeMillis() - (buttonChangedAt ?: Long.MIN_VALUE / 2)
        if (byTouch || sinceItChanged >= NOT_A_SECOND_CLICK_MILLIS) {
            save(next, next.day, next.withThese)
        }
    }

    /**
     * Saves the check-in that the button names with [next], in the list that it names, or none if that minute has one.
     *
     * @param day the day to save it for, or null for the one that follows from its time
     * @param withThese the rows that count for that day
     */
    private fun save(next: NextCheckIn, day: LocalDate?, withThese: List<Long>) {
        val moment = next.moment
        val picked = next.pick
        val list = next.list ?: return
        // Prevent rapid button clicks. The button only shows it at the next frame, and a
        // second tap may come before that.
        if (!checkInEnabled) {
            return
        }
        isSaving = true
        updateCheckInEnabled()

        val custom = picked as? CheckInTime.Custom
        custom?.let(usedPicks::saveBegins)

        Log.d(TAG, "Saving $moment")

        // Whether it was saved (false for a duplicate), or null if the database refused it
        val saved = CompletableDeferred<Boolean?>()
        // Locals, so the save does not hold on to the activity
        val provider = checkInContentProvider
        val outcomes = transferOutcomes
        // For now is the minute that the button named, also if midnight has come since it was touched.
        val now = if (picked == CheckInTime.NOW) moment else now
        saveScope.launch {
            saved.complete(
                try {
                    val new = provider.saveNew(list, moment, now, day, withThese)
                    custom?.let { usedPicks.saveEnds(it, isSaved = new != null) }
                    // Not one that had the minute already: what is picked stays, to be put right
                    new?.let { lastSaved.offer(JustSaved(ListedCheckIn(it.checkIn.id, moment, day), picked, it.gotADay, list)) }
                    new != null
                } catch (e: SQLiteException) {
                    // A full disk, say. Nothing was saved, and the user must hear of it: also
                    // when this activity is gone by now, so not from the code below.
                    Log.e(TAG, "Could not save the check-in", e.withoutMessages())
                    custom?.let { usedPicks.saveEnds(it, isSaved = false) }
                    outcomes.add(TransferOutcome.CheckInNotSaved(moment))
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
                    duplicateMessage(moment),
                    Toast.LENGTH_SHORT,
                ).show()
            }
            // One of an earlier day is not at the top, where a new check-in shows
            val itsDay = day ?: moment.toLocalDate()
            updateCheckInList(
                showing = itsDay.takeIf { it.isBefore(LocalDate.now().minusDays(1)) && list == openList },
                isBehind = true,
            )
            isSaving = false
            updateCheckInEnabled()
        }
    }

    // Not until the list is as it is in the database again: whether the next one is in or out
    // follows from that
    private fun updateCheckInEnabled() {
        checkInEnabled = !isSaving && !isSavingChanges && !listIsBehind
    }

    // What was read since has them. Not if there are more on their way by now.
    private fun changesHaveEnded() {
        if (isSavingChanges && !lastSaved.changing.value.isUnderWay) {
            isSavingChanges = false
            // The buttons are others now
            changedAt = SystemClock.uptimeMillis()
        }
        updateCheckInEnabled()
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
    // change, that is the day whose total just changed. With [showing] it goes to that day, or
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
                // What was changed there is saved, and only the list does not have it: the sheet would
                // go on saying that it is not
                if (isSavingChanges && daySheet?.changes == lastSaved.justChanged.value?.changes) {
                    daySheetActions.close()
                }
                changesHaveEnded()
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
                // The one that is open stays for as long as it is there. Two copies of this screen can be side by side,
                // each with its own.
                val wanted = listToOpen.takeIf { daySheet == null } ?: openList
                listToOpen = null
                val open = preferences.openListOf(read.map { it.list }, wanted)
                val ofEach = read.associate {
                    it.list.id to if (it.list.id == openList) {
                        CheckInList(it.days, keepsItsPlace = keepPlace, showing = showing, list = it.list.id)
                    } else {
                        CheckInList(it.days, list = it.list.id)
                    }
                }
                val list = ofEach.getValue(open.id)
                // Together: nothing that the list has is still to be saved
                lists = read.map { it.list }
                checkInsOfEach = ofEach
                showList(open.id, list)
                daySheet = daySheet?.upToDateWith(list)
                changesHaveEnded()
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
                // What an earlier activity was showing over the sheet, which is there again
                show()
            }
        }
    }
}
