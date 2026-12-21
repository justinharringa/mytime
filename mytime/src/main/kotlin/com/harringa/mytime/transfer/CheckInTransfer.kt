package com.harringa.mytime.transfer

import android.content.ContentResolver
import android.content.Context
import android.database.sqlite.SQLiteException
import android.net.Uri
import android.util.Log
import com.harringa.mytime.repository.CheckInContentProvider
import com.harringa.mytime.repository.CheckInLimits
import com.harringa.mytime.repository.SaveResult
import java.io.Closeable
import java.io.IOException
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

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
class CheckInTransfer(
    context: Context,
    private val checkIns: CheckInContentProvider,
    private val databaseDispatcher: CoroutineDispatcher,
) {

    // Of the application, as a transfer may outlive the screen that started it
    private val contentResolver: ContentResolver = context.applicationContext.contentResolver

    /** Writes every check-in to [document], oldest first, replacing what the document held. */
    suspend fun exportTo(document: Uri): TransferOutcome {
        // Before the document is opened, which empties it: the document may be an older
        // export the user is replacing, and must not be lost to a database that cannot be read.
        // The price is small: if the database thread is busy for long and the screen that
        // picked the document is closed meanwhile, the access to the document may be gone by
        // the time it is opened. The export then fails, and says so, with the document as it was.
        val oldestFirst = try {
            withContext(databaseDispatcher) { checkIns.getAllInstants() }.asReversed()
        } catch (e: SQLiteException) {
            Log.e(TAG, "Could not read the check-ins to export", e)
            return TransferOutcome.ExportFailed
        }
        // "wt": without the t, some providers keep the end of a longer file that was there
        val output = open(document) { contentResolver.openOutputStream(it, "wt") }
            ?: return TransferOutcome.ExportFailed
        return try {
            output.use { CheckInCsv.write(oldestFirst, ZoneId.systemDefault(), it) }
            TransferOutcome.Exported(oldestFirst.size)
        } catch (e: IOException) {
            Log.w(TAG, "Could not write the export", e)
            TransferOutcome.ExportFailed
        }
    }

    /**
     * Adds the check-ins in [document] that are not saved yet. The whole file is read and
     * checked first: a file with anything wrong in it changes nothing. Saved check-ins are
     * never changed or removed.
     */
    suspend fun importFrom(document: Uri): TransferOutcome {
        val input = open(document, contentResolver::openInputStream)
            ?: return TransferOutcome.ImportUnreadable
        val contents = try {
            input.use { CheckInCsv.read(it, ZoneId.systemDefault()) }
        } catch (e: IOException) {
            Log.w(TAG, "Could not read the import", e)
            return TransferOutcome.ImportUnreadable
        }
        return when (contents) {
            is CsvProblem -> TransferOutcome.ImportRejected(contents)
            is CsvContents.CheckIns -> try {
                // With what is saved already, no more than one file may hold, in all and for
                // any one day: or the next export could not be imported
                val result = withContext(databaseDispatcher) {
                    checkIns.saveCheckIns(contents.checkIns, LIMITS)
                }
                when (result) {
                    is SaveResult.Saved -> TransferOutcome.Imported(
                        added = result.count, duplicates = contents.checkIns.size - result.count,
                    )
                    SaveResult.TooManyInAll -> TransferOutcome.ImportTooManyInAll
                    is SaveResult.TooManyOnOneDay -> TransferOutcome.ImportTooManyOnOneDay(result.day)
                }
            } catch (e: SQLiteException) {
                // saveCheckIns is one transaction, so nothing was saved
                Log.e(TAG, "Could not save the import", e)
                TransferOutcome.ImportNotSaved
            }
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
            Log.w(TAG, "Not a document: $document")
            return null
        }
        return try {
            open(document)
        } catch (e: IOException) {
            Log.w(TAG, "Could not open the document", e)
            null
        } catch (e: RuntimeException) {
            Log.w(TAG, "Could not open the document", e)
            null
        }
    }

    private companion object {
        const val TAG = "CheckInTransfer"

        val LIMITS = CheckInLimits(
            inAll = CheckInCsv.MAX_CHECK_INS, onOneDay = CheckInCsv.MAX_CHECK_INS_ON_ONE_DAY,
        )
    }
}

/** How an export or an import ended. */
sealed interface TransferOutcome {

    /** The document now holds every check-in: [checkIns] of them. */
    data class Exported(val checkIns: Int) : TransferOutcome

    /** The document could not be written. It may hold part of an export. */
    data object ExportFailed : TransferOutcome

    /**
     * The file's check-ins are all saved now: [added] new ones, and [duplicates] that were in a
     * minute that already had one.
     */
    data class Imported(val added: Int, val duplicates: Int) : TransferOutcome

    /** The file is not a valid export, because of [problem]. Nothing was imported. */
    data class ImportRejected(val problem: CsvProblem) : TransferOutcome

    /**
     * With the file's check-ins, more would be saved than a file may hold
     * ([CheckInCsv.MAX_CHECK_INS]). Nothing was imported.
     */
    data object ImportTooManyInAll : TransferOutcome

    /**
     * With the file's check-ins, [day] would have more than a file may hold for one day
     * ([CheckInCsv.MAX_CHECK_INS_ON_ONE_DAY]). Nothing was imported.
     */
    data class ImportTooManyOnOneDay(val day: LocalDate) : TransferOutcome

    /** The file could not be read to its end. Nothing was imported. */
    data object ImportUnreadable : TransferOutcome

    /** The database did not take the check-ins. Nothing was imported. */
    data object ImportNotSaved : TransferOutcome

    /** The device has no app that picks a document, so nothing was started. */
    data class NoFilePicker(val forExport: Boolean) : TransferOutcome
}
