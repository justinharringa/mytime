package com.harringa.mytime.transfer

import androidx.lifecycle.ViewModel
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Keeps the outcome of an export or import for the main screen until the user has seen it. A
 * view model, so it is still there for the screen that replaces one that is rotated: while the
 * file is being read, or while the message is showing.
 */
class TransferOutcomes : ViewModel() {

    /** The outcome the user has yet to dismiss, or null. */
    val unseen = MutableStateFlow<TransferOutcome?>(null)
}
