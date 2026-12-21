package com.harringa.mytime.transfer

import android.content.ContentResolver
import android.content.Context
import android.database.sqlite.SQLiteException
import android.net.Uri
import android.util.Log
import com.harringa.mytime.repository.CheckInContentProvider
import com.harringa.mytime.repository.CheckInLimits
import com.harringa.mytime.repository.SaveResult
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.time.Instant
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
        val zone = ZoneId.systemDefault()
        // In memory first, to compare with what the document gives back: at most a few
        // megabytes
        val file = ByteArrayOutputStream().also { CheckInCsv.write(oldestFirst, zone, it) }.toByteArray()
        val output = openToReplace(document) ?: return TransferOutcome.ExportFailed
        try {
            output.use { it.write(file) }
        } catch (e: IOException) {
            Log.w(TAG, "Could not write the export", e)
            return TransferOutcome.ExportFailed
        }
        return readBack(document, oldestFirst, file, zone)
    }

    // An export is only as good as the import it allows, and the user finds out which when
    // they need the backup. So the document is read back the way an import reads it, and the
    // export is only called one if that gives the check-ins that were written. It may not:
    // the end of an older, longer file was left behind them; there are more of them, in all
    // or on one day, than an import takes; the provider stored something else.
    //
    // Or the document is not all there yet. A cloud drive takes a file in and uploads it
    // afterwards, and may give back nothing, or the first part, in the meantime. That reads
    // as an empty or a cut-off file, which it may or may not still be a minute later, so it
    // is told apart: by being exactly the start of what was written, and no more.
    private fun readBack(
        document: Uri,
        written: List<Instant>,
        writtenFile: ByteArray,
        zone: ZoneId,
    ): TransferOutcome {
        val input = open(document, contentResolver::openInputStream)
            ?: return TransferOutcome.ExportUnchecked(written.size)
        val (contents, onlyTheStart) = try {
            StartOf(writtenFile, input).use { CheckInCsv.read(it, zone) to it.wasOnlyTheStart() }
        } catch (e: IOException) {
            Log.w(TAG, "Could not read the export back", e)
            return TransferOutcome.ExportUnchecked(written.size)
        }
        return when {
            contents is CsvContents.CheckIns && contents.checkIns == written ->
                TransferOutcome.Exported(written.size)
            onlyTheStart -> TransferOutcome.ExportNotAllThere(written.size)
            else -> TransferOutcome.ExportNotImportable(contents as? CsvProblem)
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
                    Log.w(TAG, "Could not empty the document before writing it", e)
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

    /**
     * The document now holds every check-in, [checkIns] of them, and read back as an import
     * would read it, it gives them all.
     */
    data class Exported(val checkIns: Int) : TransferOutcome

    /**
     * The document was written, but read back, it is not a file an import would take the
     * check-ins from: because of [problem], or, if that is null, because it reads as other
     * check-ins than were written.
     */
    data class ExportNotImportable(val problem: CsvProblem?) : TransferOutcome

    /** The [checkIns] check-ins were written, but the document could not be read back. */
    data class ExportUnchecked(val checkIns: Int) : TransferOutcome

    /**
     * The [checkIns] check-ins were written, but read back, the document held only the start
     * of them, or nothing: it is still on its way to where it is kept, or it was cut short.
     */
    data class ExportNotAllThere(val checkIns: Int) : TransferOutcome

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
