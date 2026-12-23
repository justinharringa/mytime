package com.harringa.mytime.transfer

import android.content.Context
import android.util.Log
import com.harringa.mytime.withoutMessages
import java.io.File
import java.io.IOException
import java.util.UUID

/**
 * Remembers, across the end of the process, which exports the user has yet to hear about. An
 * export empties the file it replaces before it writes it, so one that the system stops half
 * way leaves the user without the old backup and without the new one. They must be told.
 *
 * One empty file for each export, in a directory that Android does not back up: on a new
 * phone, an export of the old one is nothing to warn about.
 */
internal class UnfinishedExports(context: Context) {

    private val directory = File(context.noBackupFilesDir, "unfinished-exports")

    /** The marks an earlier process left behind. Ask before this one makes any. */
    fun leftOver(): List<File> = directory.listFiles().orEmpty().toList()

    /** Marks an export as started. Null if that cannot be noted: the export goes on without. */
    fun mark(): File? = try {
        directory.mkdirs()
        File(directory, UUID.randomUUID().toString()).also { it.createNewFile() }
    } catch (e: IOException) {
        Log.w("UnfinishedExports", "Could not mark the export as started", e.withoutMessages())
        null
    }
}
