package com.harringa.mytime.transfer

import android.content.ContentResolver
import android.content.Intent
import android.net.Uri
import android.util.Log
import com.harringa.mytime.withoutMessages
import java.io.Closeable

/**
 * Keeps the access to the documents the user picked for as long as transfers run. The file
 * picker gives it to the screen that asked, and it goes when that is closed, which a transfer
 * may outlast. One instance for the process, in [TransferOutcomes].
 */
internal class DocumentAccess(private val contentResolver: ContentResolver) {

    private var transfers = 0
    private var pickerIsOpen = false

    /**
     * Call when the file picker opens. It gives the access before the app hears of it, so
     * nothing is given back while it is open: that could be what it has just given.
     */
    @Synchronized
    fun pickerOpened() {
        pickerIsOpen = true
    }

    /** Call when the picker's result has arrived, and [keep] has been called for it. */
    @Synchronized
    fun pickerClosed() {
        pickerIsOpen = false
        giveBackIfUnused()
    }

    /**
     * Keeps the access to [document] until at least when the result is closed. Call it as soon
     * as the document is picked. [modeFlags] is [Intent.FLAG_GRANT_READ_URI_PERMISSION], and
     * [Intent.FLAG_GRANT_WRITE_URI_PERMISSION] too for an export.
     */
    @Synchronized
    fun keep(document: Uri, modeFlags: Int): Closeable {
        transfers++
        try {
            contentResolver.takePersistableUriPermission(document, modeFlags)
        } catch (e: SecurityException) {
            // Not every app that hands out documents offers this. The transfer goes on with
            // the access of the screen.
            Log.w(TAG, "Could not keep the access to the document", e.withoutMessages())
        }
        return Closeable(::transferEnded)
    }

    // All at once, after the last one. Two transfers of one document share its access, so the
    // first to end must not give it back. This also gives back what a process that was stopped
    // half way through a transfer had kept.
    @Synchronized
    private fun transferEnded() {
        transfers--
        giveBackIfUnused()
    }

    private fun giveBackIfUnused() {
        if (transfers > 0 || pickerIsOpen) {
            return
        }
        for (kept in contentResolver.persistedUriPermissions.toList()) {
            val read = if (kept.isReadPermission) Intent.FLAG_GRANT_READ_URI_PERMISSION else 0
            val write = if (kept.isWritePermission) Intent.FLAG_GRANT_WRITE_URI_PERMISSION else 0
            try {
                contentResolver.releasePersistableUriPermission(kept.uri, read or write)
            } catch (e: SecurityException) {
                Log.w(TAG, "The access was gone already", e.withoutMessages())
            }
        }
    }

    private companion object {
        const val TAG = "DocumentAccess"
    }
}
