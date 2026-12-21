package com.harringa.mytime.transfer

import android.app.Application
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
 */
class TransferOutcomes private constructor() {

    /** One outcome waiting to be seen. Two that say the same are still two. */
    class Unseen internal constructor(val outcome: TransferOutcome)

    private val waiting = MutableStateFlow<List<Unseen>>(emptyList())

    /** The outcomes waiting to be seen, the one to show first. */
    val unseen: StateFlow<List<Unseen>> = waiting.asStateFlow()

    /** Called from any thread when an export or import has ended. */
    fun add(outcome: TransferOutcome) = waiting.update { it + Unseen(outcome) }

    /** Called when the user has dismissed the message about [unseen]. */
    fun seen(unseen: Unseen) = waiting.update { it - unseen }

    companion object {

        private var kept: Pair<Application, TransferOutcomes>? = null

        /** The outcomes of [application]'s exports and imports. Call on the main thread. */
        @JvmStatic
        fun of(application: Application): TransferOutcomes {
            kept?.let { (keptApplication, outcomes) ->
                if (keptApplication === application) {
                    return outcomes
                }
            }
            return TransferOutcomes().also { kept = application to it }
        }
    }
}
