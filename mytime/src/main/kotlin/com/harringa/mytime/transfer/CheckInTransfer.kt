package com.harringa.mytime.transfer

import android.content.ContentResolver
import android.content.Context
import android.database.sqlite.SQLiteException
import android.net.Uri
import android.util.Log
import com.harringa.mytime.repository.CheckInContentProvider
import java.io.Closeable
import java.io.IOException

/**
 * Copies the check-ins to and from a document the user picked (a `content://` address from the
 * system's file picker), in the [CheckInCsv] format.
 *
 * Both calls read or write a file and the database, so they belong on the database thread.
 */
class CheckInTransfer(context: Context, private val checkIns: CheckInContentProvider) {

    // Of the application, as a transfer may outlive the screen that started it
    private val contentResolver: ContentResolver = context.applicationContext.contentResolver

    /** Writes every check-in to [document], oldest first, replacing what the document held. */
    fun exportTo(document: Uri): TransferOutcome {
        val oldestFirst = checkIns.getAll().asReversed()
        // "wt": without the t, some providers keep the end of a longer file that was there
        val output = open { contentResolver.openOutputStream(document, "wt") }
            ?: return TransferOutcome.ExportFailed
        return try {
            output.use { CheckInCsv.write(oldestFirst, it) }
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
    fun importFrom(document: Uri): TransferOutcome {
        val input = open { contentResolver.openInputStream(document) }
            ?: return TransferOutcome.ImportUnreadable
        val contents = try {
            input.use(CheckInCsv::read)
        } catch (e: IOException) {
            Log.w(TAG, "Could not read the import", e)
            return TransferOutcome.ImportUnreadable
        }
        return when (contents) {
            is CsvProblem -> TransferOutcome.ImportRejected(contents)
            is CsvContents.CheckIns -> try {
                val added = checkIns.saveCheckIns(contents.checkIns)
                TransferOutcome.Imported(added = added, duplicates = contents.checkIns.size - added)
            } catch (e: SQLiteException) {
                // saveCheckIns is one transaction, so nothing was saved
                Log.e(TAG, "Could not save the import", e)
                TransferOutcome.ImportNotSaved
            }
        }
    }

    // The document belongs to another app (Files, Drive, ...), and what goes wrong in that app
    // while it opens one arrives here as whatever it threw: the document was deleted, access
    // to it was withdrawn, the app does not write, the app has a bug. None of that is a reason
    // to crash, and nothing has been read or written yet.
    private fun <T : Closeable> open(document: () -> T?): T? = try {
        document()
    } catch (e: IOException) {
        Log.w(TAG, "Could not open the document", e)
        null
    } catch (e: RuntimeException) {
        Log.w(TAG, "Could not open the document", e)
        null
    }

    private companion object {
        const val TAG = "CheckInTransfer"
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

    /** The file could not be read to its end. Nothing was imported. */
    data object ImportUnreadable : TransferOutcome

    /** The database did not take the check-ins. Nothing was imported. */
    data object ImportNotSaved : TransferOutcome

    /** The device has no app that picks a document, so nothing was started. */
    data class NoFilePicker(val forExport: Boolean) : TransferOutcome
}
