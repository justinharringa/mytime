package com.harringa.mytime.transfer

import android.app.Application
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * The outcomes of exports and imports that the user has yet to be told, oldest first.
 *
 * Kept for the process, not for one screen: an export or import goes on when its screen is
 * rotated, or closed and opened again, and whichever main screen is there when it ends shows
 * the outcome. A queue, not the latest: two can end close together, and a warning that an
 * export failed must not give way to the next one's success before it has been read.
 *
 * And if the process ends before the user has seen how an export did, the next one starts
 * with [TransferOutcome.ExportInterrupted].
 */
class TransferOutcomes private constructor(application: Application) {

    /** One outcome waiting to be seen. Two that say the same are still two. */
    class Unseen internal constructor(
        val outcome: TransferOutcome,
        // Of the exports it is about
        internal val marks: List<File> = emptyList(),
    )

    internal val documentAccess = DocumentAccess(application.contentResolver)

    private val unfinishedExports = UnfinishedExports(application)

    private val waiting = MutableStateFlow(
        unfinishedExports.leftOver().let { marks ->
            if (marks.isEmpty()) emptyList() else listOf(Unseen(TransferOutcome.ExportInterrupted, marks))
        },
    )

    /** The outcomes waiting to be seen, the one to show first. */
    val unseen: StateFlow<List<Unseen>> = waiting.asStateFlow()

    /** Called from any thread when an export or import has ended. */
    fun add(outcome: TransferOutcome) = waiting.update { it + Unseen(outcome) }

    /**
     * Runs [export] and adds its outcome, for the user to be told of even if the app is
     * stopped. [export] calls what it is given right before it touches the file: until then,
     * and if it never did, there is nothing to warn about at the next start.
     */
    suspend fun addExport(export: suspend (beforeOpening: () -> Unit) -> TransferOutcome) {
        var mark: File? = null
        val outcome = export { mark = unfinishedExports.mark() }
        if (outcome == TransferOutcome.ExportNotStarted) {
            mark?.delete()
        }
        waiting.update { it + Unseen(outcome, listOfNotNull(mark)) }
    }

    /** Called when the user has dismissed the message about [unseen]. */
    fun seen(unseen: Unseen) {
        unseen.marks.forEach(File::delete)
        waiting.update { it - unseen }
    }

    companion object {

        // MyTimeMainActivityTransferTest clears this field by name, to act out a new process.
        private var kept: Pair<Application, TransferOutcomes>? = null

        /** The outcomes of [application]'s exports and imports. Call on the main thread. */
        @JvmStatic
        fun of(application: Application): TransferOutcomes {
            kept?.let { (keptApplication, outcomes) ->
                if (keptApplication === application) {
                    return outcomes
                }
            }
            return TransferOutcomes(application).also { kept = application to it }
        }
    }
}
