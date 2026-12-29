package com.harringa.mytime.transfer

import android.content.Context
import android.content.res.Resources
import androidx.annotation.StringRes
import com.harringa.mytime.R
import com.harringa.mytime.repository.CheckIn
import com.harringa.mytime.repository.SaveResult
import com.harringa.mytime.repository.TimeList
import com.harringa.mytime.view.PhoneClock
import com.harringa.mytime.view.fullDate
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

// As much of a line that is not a check-in as the message quotes
private const val QUOTED_LENGTH = 100

// Shown to say what a check-in in the file looks like, written as an export on this phone
// writes it
private val EXAMPLE_CHECK_IN = LocalDateTime.of(2026, 1, 5, 9, 0)

/** The title for the message about this outcome: the menu entry that led to it. */
@get:StringRes
val TransferOutcome.title: Int
    get() = when (this) {
        is TransferOutcome.Exported,
        is TransferOutcome.ExportNotImportable,
        is TransferOutcome.ExportUnchecked,
        is TransferOutcome.ExportNotThereYet,
        TransferOutcome.ExportInterrupted,
        TransferOutcome.ExportNotStarted,
        TransferOutcome.ExportNotOpened,
        TransferOutcome.ExportFailed,
        -> R.string.exportTitle
        is TransferOutcome.StillRunning -> if (export) R.string.exportTitle else R.string.importTitle
        is TransferOutcome.CheckInNotSaved -> R.string.checkInNotSavedTitle
        is TransferOutcome.ChangesNotSaved -> R.string.checkInNotSavedTitle
        is TransferOutcome.CheckInNotDeleted, is TransferOutcome.ChangesNotUndone -> R.string.notUndoneTitle
        TransferOutcome.CheckInsNotRead -> R.string.checkInsNotReadTitle
        is TransferOutcome.NoFilePicker -> if (forExport) R.string.exportTitle else R.string.importTitle
        is TransferOutcome.Imported,
        is TransferOutcome.ImportRejected,
        TransferOutcome.ImportTooManyInAll,
        TransferOutcome.ImportTooManyLists,
        is TransferOutcome.ImportTooManyOnOneDay,
        TransferOutcome.ImportUnreadable,
        TransferOutcome.ImportNotSaved,
        -> R.string.importTitle
    }

/** What to tell the user about this outcome. */
fun TransferOutcome.describe(context: Context): String = describe(context.resources, PhoneClock(context))

private fun TransferOutcome.describe(resources: Resources, clock: PhoneClock): String = when (this) {
    is TransferOutcome.Exported ->
        resources.getQuantityString(R.plurals.exportedCheckIns, checkIns, checkIns)
    is TransferOutcome.ExportNotImportable ->
        resources.getString(R.string.exportNotImportable, problem.describe(resources))
    is TransferOutcome.ExportUnchecked ->
        resources.getQuantityString(R.plurals.exportedUnchecked, checkIns, checkIns)
    is TransferOutcome.ExportNotThereYet ->
        resources.getQuantityString(R.plurals.exportedNotThereYet, checkIns, checkIns)
    TransferOutcome.ExportInterrupted -> resources.getString(R.string.exportInterrupted)
    TransferOutcome.ExportNotStarted -> resources.getString(R.string.exportNotStarted)
    TransferOutcome.ExportNotOpened -> resources.getString(R.string.exportNotOpened)
    TransferOutcome.ExportFailed -> resources.getString(R.string.exportFailed)
    is TransferOutcome.Imported -> when {
        added == 0 && duplicates == 0 -> resources.getString(R.string.importedNoCheckIns)
        added == 0 ->
            resources.getQuantityString(R.plurals.importedAllSavedAlready, duplicates, duplicates)
        duplicates == 0 -> resources.getQuantityString(R.plurals.importedCheckIns, added, added)
        else -> resources.getString(
            R.string.importedAndSkipped,
            resources.getQuantityString(R.plurals.importedCheckIns, added, added),
            resources.getQuantityString(R.plurals.skippedSavedAlready, duplicates, duplicates),
        )
    }.let { message -> lists?.describe(resources, message) ?: message }
    is TransferOutcome.ImportRejected -> resources.nothingImported(problem.describe(resources))
    TransferOutcome.ImportTooManyInAll -> resources.nothingImported(
        resources.getQuantityString(
            R.plurals.importTooManyInAll, CheckInCsv.MAX_CHECK_INS, CheckInCsv.MAX_CHECK_INS,
        ),
    )
    is TransferOutcome.ImportTooManyOnOneDay -> resources.nothingImported(
        resources.getQuantityString(
            R.plurals.importTooManyOnOneDayInAll,
            CheckInCsv.MAX_CHECK_INS_ON_ONE_DAY,
            CheckInCsv.MAX_CHECK_INS_ON_ONE_DAY,
            day.toString(),
        ),
    )
    TransferOutcome.ImportTooManyLists -> resources.nothingImported(
        resources.getQuantityString(R.plurals.importTooManyLists, TimeList.MOST, TimeList.MOST),
    )
    TransferOutcome.ImportUnreadable ->
        resources.nothingImported(resources.getString(R.string.importUnreadable))
    TransferOutcome.ImportNotSaved ->
        resources.nothingImported(resources.getString(R.string.importNotSaved))
    is TransferOutcome.StillRunning ->
        resources.getString(if (export) R.string.exportStillRunning else R.string.importStillRunning)
    is TransferOutcome.CheckInNotSaved -> {
        val day = checkIn.toLocalDate()
        // The user makes it again, and the time alone would be taken for one of today
        if (day == LocalDate.now()) {
            resources.getString(R.string.checkInNotSavedMessage, clock.timeThere(checkIn))
        } else {
            resources.getString(
                R.string.checkInNotSavedOnDayMessage, clock.timeThere(checkIn), day.fullDate(resources),
            )
        }
    }
    is TransferOutcome.CheckInNotDeleted -> resources.getString(
        R.string.checkInNotDeletedMessage, clock.timeThere(checkIn), checkIn.toLocalDate().fullDate(resources),
    )
    is TransferOutcome.ChangesNotSaved -> resources.getString(
        if (haveChangedSince) R.string.changesOutOfDateMessage else R.string.changesNotSavedMessage,
        day.fullDate(resources),
    )
    is TransferOutcome.ChangesNotUndone ->
        resources.getString(R.string.changesNotUndoneMessage, day.fullDate(resources))
    TransferOutcome.CheckInsNotRead -> resources.getString(R.string.checkInsNotReadMessage)
    is TransferOutcome.NoFilePicker -> resources.getString(R.string.noFilePicker)
}

// Which lists they are in, and what the user finds under another name than before
private fun SaveResult.Lists.describe(resources: Resources, message: String): String {
    val names = into.joinToString(", ") { if (it in new) resources.getString(R.string.newListInMessage, it) else it }
    return listOfNotNull(
        // The sentences that say nothing was added end in a full stop
        message.removeSuffix(".") + ".",
        if (into.isEmpty()) null else resources.getQuantityString(R.plurals.importedIntoLists, into.size, names),
        firstIsNow?.let { resources.getString(R.string.importNamedTheFirst, it) },
        if (new.isEmpty()) null else resources.getString(R.string.importHasNoTargets),
    ).joinToString(" ")
}

private fun Resources.nothingImported(why: String): String =
    getString(R.string.importNothingImported, why)

// A count of check-ins is written as the phone writes numbers, 100,000 in English (%,d in the
// strings). A line number is not: it is passed as a string, 100002, as a text editor shows it,
// so that the user can find that line.
private fun CsvProblem.describe(resources: Resources): String = when (this) {
    CsvProblem.Empty -> resources.getString(R.string.importEmptyFile)
    is CsvProblem.NotAnExport ->
        resources.getString(R.string.importNotAnExport, line.toString(), CheckInCsv.HEADER)
    is CsvProblem.NewerFormat -> resources.getString(R.string.importNewerFormat, version)
    is CsvProblem.NotACheckIn ->
        resources.getString(R.string.importNotACheckIn, line.toString(), quoted(text), exampleCheckIn(withZone, withDay))
    is CsvProblem.NotAListName -> resources.getQuantityString(
        R.plurals.importNotAListName, TimeList.LONGEST_NAME, line.toString(), TimeList.LONGEST_NAME,
    )
    is CsvProblem.LineTooLong -> resources.getString(R.string.importLineTooLong, line.toString())
    CsvProblem.TooManyCheckIns -> resources.getQuantityString(
        R.plurals.importTooManyCheckIns, CheckInCsv.MAX_CHECK_INS, CheckInCsv.MAX_CHECK_INS,
    )
    is CsvProblem.TooManyOnOneDay -> resources.getQuantityString(
        R.plurals.importTooManyOnOneDay,
        CheckInCsv.MAX_CHECK_INS_ON_ONE_DAY,
        CheckInCsv.MAX_CHECK_INS_ON_ONE_DAY,
        line.toString(),
        day.toString(),
    )
    is CsvProblem.CutShort -> resources.getString(R.string.importCutShort, line.toString())
    is CsvProblem.WrongCount -> resources.getQuantityString(
        R.plurals.importWrongCount, said, line.toString(), said, found,
    )
    is CsvProblem.AfterTheEnd -> resources.getString(R.string.importAfterTheEnd, line.toString())
}

private fun exampleCheckIn(withZone: Boolean, withDay: Boolean): String {
    val zone = ZoneId.systemDefault()
    val moment = EXAMPLE_CHECK_IN.atZone(zone).toInstant()
    // Without the commas at its end, which need not be there and are hard to see before a full stop
    return if (withZone) CheckInCsv.format(CheckIn(moment, zone.id, EXAMPLE_CHECK_IN.toLocalDate().takeIf { withDay }), zone).trimEnd(',') else CheckInCsv.time(moment, zone)
}

// The line may be anything at all: keep the message short and on one line
private fun quoted(text: String): String {
    val shown = if (text.length > QUOTED_LENGTH) text.take(QUOTED_LENGTH) + "…" else text
    return shown.map { if (it.isInvisible()) ' ' else it }.joinToString("")
}

// Characters that show as nothing and change what is around them: control characters, line
// and paragraph separators, and the format characters, which can turn the direction of the
// text after them and so put the words of the message in another order
private fun Char.isInvisible(): Boolean = isISOControl() || category in INVISIBLE

private val INVISIBLE = setOf(
    CharCategory.FORMAT, CharCategory.LINE_SEPARATOR, CharCategory.PARAGRAPH_SEPARATOR,
)
