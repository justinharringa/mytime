package com.harringa.mytime.transfer

import android.content.ContentResolver
import android.content.Context
import android.database.sqlite.SQLiteException
import android.net.Uri
import android.util.Log
import com.harringa.mytime.Preferences
import com.harringa.mytime.R
import com.harringa.mytime.withoutMessages
import com.harringa.mytime.repository.CheckIn
import com.harringa.mytime.repository.CheckInContentProvider
import com.harringa.mytime.repository.CheckInLimits
import com.harringa.mytime.repository.SaveResult
import com.harringa.mytime.repository.TimeList
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.ZoneId
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Copies the check-ins to and from a document the user picked in the system's file picker (a
 * `content://` address), in the [CheckInCsv] format.
 *
 * Both calls read or write the document on the thread they are called on, which must be one
 * that may wait: the document can be on a network drive. Only for the database do they go to
 * [databaseDispatcher], the one thread all database work runs on, and then for no longer than
 * the database takes: a slow document does not hold up a check-in, and an import's check-ins
 * are saved with nothing else in between.
 */
class CheckInTransfer @JvmOverloads constructor(
    context: Context,
    private val checkIns: CheckInContentProvider,
    private val databaseDispatcher: CoroutineDispatcher,
    private val readBackMillis: Long = 30_000,
) {

    // Of the application, as a transfer may outlive the screen that started it
    private val contentResolver: ContentResolver = context.applicationContext.contentResolver

    private val preferences = Preferences(context)

    private val nameForTheFirst = context.applicationContext.getString(R.string.nameForTheFirstList)

    /**
     * Writes every check-in to [document], replacing what the document held: one list after another, and each
     * oldest first. They have the names of their lists if there are several.
     * Calls [beforeOpening] right before it opens the document, which may empty it.
     */
    suspend fun exportTo(document: Uri, beforeOpening: () -> Unit): TransferOutcome =
        turnOf(document).withLock { exportNow(document, beforeOpening) }

    private suspend fun exportNow(document: Uri, beforeOpening: () -> Unit): TransferOutcome {
        // Before the document is opened, which empties it: the document may be an older
        // export the user is replacing, and must not be lost to a database that cannot be read
        val written = try {
            val (lists, newestFirst) = withContext(databaseDispatcher) { checkIns.getLists() to checkIns.getAllSaved() }
            val ofEach = newestFirst.asReversed().groupBy { it.list }
            lists.flatMap { list ->
                val name = list.name.takeIf { lists.size > 1 }
                ofEach[list.id].orEmpty().map { CheckIn(it.moment, it.zone, it.day, name) }
            }
        } catch (e: SQLiteException) {
            Log.e(TAG, "Could not read the check-ins to export", e.withoutMessages())
            return TransferOutcome.ExportNotStarted
        }
        val zone = ZoneId.systemDefault()
        // In memory first, to compare with what the document gives back: at most a few
        // megabytes
        val file = ByteArrayOutputStream().also { CheckInCsv.write(written, zone, it) }.toByteArray()
        beforeOpening()
        val output = openToReplace(document) ?: return TransferOutcome.ExportNotOpened
        try {
            output.use { it.write(file) }
        } catch (e: IOException) {
            Log.w(TAG, "Could not write the export", e.withoutMessages())
            return TransferOutcome.ExportFailed
        }
        // Not for ever: a provider can block, say on a connection that is gone, and the user
        // has yet to be told of an export that is written. A blocked read cannot be stopped,
        // so it is left to itself.
        val check = CoroutineScope(Dispatchers.IO).async { readBack(document, written, file, zone) }
        return withTimeoutOrNull(readBackMillis) { check.await() }
            ?: TransferOutcome.ExportUnchecked(written.size)
    }

    // An export is only as good as the import it allows, and the user finds out which when
    // they need the backup. So the document is read back the way an import reads it, and the
    // export is only called one if that gives the check-ins that were written.
    //
    // If it does not, and what came back is what was written, then the file is no good: the
    // end of an older, longer file was left behind the check-ins, or there are more of them,
    // in all or on one day, than an import takes. If something else came back, nobody can
    // tell yet. A cloud drive takes a file in and uploads it afterwards, and may give back
    // nothing, the first part, or the older file it replaces in the meantime.
    private fun readBack(
        document: Uri,
        written: List<CheckIn>,
        writtenFile: ByteArray,
        zone: ZoneId,
    ): TransferOutcome {
        val input = open(document, contentResolver::openInputStream)
            ?: return TransferOutcome.ExportUnchecked(written.size)
        val (contents, isWhatWasWritten) = try {
            ReadBack(writtenFile, input).use { CheckInCsv.read(it, zone) to it.isWhatWasWritten() }
        } catch (e: IOException) {
            Log.w(TAG, "Could not read the export back", e.withoutMessages())
            return TransferOutcome.ExportUnchecked(written.size)
        }
        return when {
            contents is CsvContents.CheckIns && contents.checkIns == written ->
                TransferOutcome.Exported(written.size)
            contents is CsvProblem && isWhatWasWritten -> TransferOutcome.ExportNotImportable(contents)
            else -> TransferOutcome.ExportNotThereYet(written.size)
        }
    }

    /**
     * Adds the check-ins in [document] that are not saved yet. The whole file is read and
     * checked first: a file with anything wrong in it changes nothing. Saved check-ins are
     * never changed or removed.
     *
     * @param openList the list for those that do not say which one they are in
     */
    suspend fun importFrom(document: Uri, openList: Long): TransferOutcome =
        turnOf(document).withLock { importNow(document, openList) }

    private suspend fun importNow(document: Uri, openList: Long): TransferOutcome {
        val input = open(document, contentResolver::openInputStream)
            ?: return TransferOutcome.ImportUnreadable
        val contents = try {
            input.use { CheckInCsv.read(it, ZoneId.systemDefault()) }
        } catch (e: IOException) {
            Log.w(TAG, "Could not read the import", e.withoutMessages())
            return TransferOutcome.ImportUnreadable
        }
        return when (contents) {
            is CsvProblem -> TransferOutcome.ImportRejected(contents)
            is CsvContents.CheckIns -> try {
                // With what is saved already, no more than one file may hold, in all and for
                // any one day: or the next export could not be imported
                val result = withContext(databaseDispatcher) {
                    val before = checkIns.getLists()
                    checkIns.saveCheckIns(contents.checkIns, LIMITS, openList, nameForTheFirst).also {
                        // None has a target yet. There can be one of a list that had its number in a database that
                        // Android has had to make anew.
                        (checkIns.getLists() - before.toSet()).filter { list -> before.none { it.id == list.id } }
                            .forEach { list -> preferences.forget(list.id) }
                    }
                }
                when (result) {
                    is SaveResult.Saved -> TransferOutcome.Imported(
                        added = result.count, duplicates = contents.checkIns.size - result.count, result.lists,
                    )
                    SaveResult.TooManyInAll -> TransferOutcome.ImportTooManyInAll
                    SaveResult.TooManyLists -> TransferOutcome.ImportTooManyLists
                    // Deleted while the file was being read
                    SaveResult.NoSuchList -> TransferOutcome.ImportNotSaved
                    is SaveResult.TooManyOnOneDay -> TransferOutcome.ImportTooManyOnOneDay(result.day)
                }
            } catch (e: SQLiteException) {
                // saveCheckIns is one transaction, so nothing was saved
                Log.e(TAG, "Could not save the import", e.withoutMessages())
                TransferOutcome.ImportNotSaved
            }
        }
    }

    // Opens [document] to write it anew. "wt" asks for that: without the t, some providers
    // keep the end of a longer file that was there. Others do not know "wt" at all and refuse
    // it, and every export to them would fail, so those get "w", and what they held is cut
    // off here where the document is a file that can be. Where it cannot, an end of an older
    // file may stay behind the export: an import refuses such a file, for what comes after
    // its last line, rather than read it wrongly.
    private fun openToReplace(document: Uri): OutputStream? =
        open(document) { contentResolver.openOutputStream(it, "wt") }
            ?: open(document) { contentResolver.openOutputStream(it, "w") }?.also { output ->
                try {
                    (output as? FileOutputStream)?.channel?.truncate(0)
                } catch (e: IOException) {
                    Log.w(TAG, "Could not empty the document before writing it", e.withoutMessages())
                }
            }

    // Only a document of a documents provider. The address comes from whichever app answered
    // the request for a file, and the content resolver would as readily open "file:" ones,
    // this app's own database among them.
    //
    // The document belongs to another app (Files, Drive, ...), and what goes wrong in that app
    // while it opens one arrives here as whatever it threw: the document was deleted, access
    // to it was withdrawn, the app does not write, the app has a bug. None of that is a reason
    // to crash, and nothing has been read or written yet.
    private fun <T : Closeable> open(document: Uri, open: (Uri) -> T?): T? {
        if (document.scheme != ContentResolver.SCHEME_CONTENT) {
            // Its scheme only: the rest of the address may name the user's files
            Log.w(TAG, "Not a document: scheme ${document.scheme}")
            return null
        }
        return try {
            open(document)
        } catch (e: IOException) {
            Log.w(TAG, "Could not open the document", e.withoutMessages())
            null
        } catch (e: RuntimeException) {
            Log.w(TAG, "Could not open the document", e.withoutMessages())
            null
        }
    }

    private companion object {
        const val TAG = "CheckInTransfer"

        // One transfer of a document at a time, in the order the user started them. Of two
        // exports to one document at once, the older could be the last to arrive and take the
        // place of the newer. By document, so that one that hangs holds up no other.
        val turns = ConcurrentHashMap<Uri, Mutex>()

        fun turnOf(document: Uri): Mutex = turns.getOrPut(document) { Mutex() }

        val LIMITS = CheckInLimits(
            inAll = CheckInCsv.MAX_CHECK_INS, onOneDay = CheckInCsv.MAX_CHECK_INS_ON_ONE_DAY,
        )
    }
}

/** How an export or an import ended. */
sealed interface TransferOutcome {

    /**
     * The document now holds every check-in, [checkIns] of them, and read back as an import
     * would read it, it gives them all.
     */
    data class Exported(val checkIns: Int) : TransferOutcome

    /**
     * The document holds what was written, but it is not a file that an import would take,
     * because of [problem].
     */
    data class ExportNotImportable(val problem: CsvProblem) : TransferOutcome

    /** The [checkIns] check-ins were written, but the document could not be read back. */
    data class ExportUnchecked(val checkIns: Int) : TransferOutcome

    /**
     * The [checkIns] check-ins were written, but read back, the document gave something else:
     * nothing, a part of them, or an older file. They are still on their way to where the
     * document is kept, or they never got there.
     */
    data class ExportNotThereYet(val checkIns: Int) : TransferOutcome

    /**
     * The app was stopped before the user had been told how an export ended, or before it
     * did. The document may hold all of it, a part or nothing.
     */
    data object ExportInterrupted : TransferOutcome

    /** The check-ins could not be read, so the document was not touched. */
    data object ExportNotStarted : TransferOutcome

    /**
     * The document could not be opened. Most likely it is as it was, but the app it belongs to
     * may have emptied it before it failed.
     */
    data object ExportNotOpened : TransferOutcome

    /** The document could not be written to its end. It may hold part of an export. */
    data object ExportFailed : TransferOutcome

    /**
     * The file's check-ins are all saved now: [added] new ones, and [duplicates] that were in a
     * minute that already had one.
     *
     * @param lists where they are, if there is more than one list now
     */
    data class Imported @JvmOverloads constructor(
        val added: Int,
        val duplicates: Int,
        val lists: SaveResult.Lists? = null,
    ) : TransferOutcome

    /** The file is not a valid export, because of [problem]. Nothing was imported. */
    data class ImportRejected(val problem: CsvProblem) : TransferOutcome

    /**
     * With the file's check-ins, more would be saved than a file may hold
     * ([CheckInCsv.MAX_CHECK_INS]). Nothing was imported.
     */
    data object ImportTooManyInAll : TransferOutcome

    /** With the lists of the file, there would be more than [TimeList.MOST]. Nothing was imported. */
    data object ImportTooManyLists : TransferOutcome

    /**
     * With the file's check-ins, [day] would have more than a file may hold for one day
     * ([CheckInCsv.MAX_CHECK_INS_ON_ONE_DAY]). Nothing was imported.
     */
    data class ImportTooManyOnOneDay(val day: LocalDate) : TransferOutcome

    /** The file could not be read to its end. Nothing was imported. */
    data object ImportUnreadable : TransferOutcome

    /** The database did not take the check-ins. Nothing was imported. */
    data object ImportNotSaved : TransferOutcome

    /**
     * Not a transfer, but told in the same way: the database did not take the check-in the
     * user made for [checkIn], on the clock that they made it by.
     */
    data class CheckInNotSaved(val checkIn: ZonedDateTime) : TransferOutcome

    /**
     * Not a transfer either: the database did not delete the check-in that the list showed at
     * [checkIn]. It is still saved.
     */
    data class CheckInNotDeleted(val checkIn: ZonedDateTime) : TransferOutcome

    /**
     * Not a transfer either: nothing of what the user changed in the sheet of [day] was saved.
     *
     * @param haveChangedSince whether that is because the check-ins are not as the user has seen them any
     * more, and not because the database refused it
     */
    data class ChangesNotSaved(val day: LocalDate, val haveChangedSince: Boolean = false) : TransferOutcome

    /** Not a transfer either: nothing of what was saved there was taken back. */
    data class ChangesNotUndone(val day: LocalDate) : TransferOutcome

    /**
     * Not a transfer either: the list could not read the check-ins. After an update of the app, that
     * is also how it looks when the disk is too full for the database to get its new columns.
     */
    data object CheckInsNotRead : TransferOutcome

    /** The transfer is taking long. How it ended is still to come. */
    data class StillRunning(val export: Boolean) : TransferOutcome

    /** The device has no app that picks a document, so nothing was started. */
    data class NoFilePicker(val forExport: Boolean) : TransferOutcome
}
