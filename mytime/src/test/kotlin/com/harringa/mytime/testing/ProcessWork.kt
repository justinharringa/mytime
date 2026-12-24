package com.harringa.mytime.testing

import com.harringa.mytime.saveScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

/** The saves, deletes, exports and imports of the main screen, which outlive the screen. */
object ProcessWork {

    // Longer than any of them takes once nothing holds it up. SQLite alone may wait 2.5 seconds.
    private const val TIMEOUT_MILLIS = 10_000L

    // What a test held up for good. That has failed the test, and later ones do not wait for it
    // again. One that needs what it still holds (its document's turn, or the database thread)
    // fails all the same: the first failure is the one to look at.
    private val givenUpOn = mutableSetOf<Job>()

    /**
     * Returns when none is running or waiting for its turn, and fails if that takes longer than
     * [timeoutMillis]. A test that holds one up must let it go first. None of them needs the main
     * thread to get to its end, so this may block it.
     */
    @JvmStatic
    @JvmOverloads
    fun waitUntilDone(timeoutMillis: Long = TIMEOUT_MILLIS) {
        val done = runBlocking {
            withTimeoutOrNull(timeoutMillis) {
                // Again, for what was started in the meantime
                while (running().isNotEmpty()) {
                    running().joinAll()
                }
                true
            }
        }
        if (done == null) {
            val stuck = running()
            givenUpOn += stuck
            // So that it does as little as it can if it is let go after all
            stuck.forEach { it.cancel() }
            throw AssertionError("Still running after the test: $stuck. Did it hold one up and not let it go?")
        }
    }

    private fun running(): List<Job> =
        saveScope.coroutineContext.job.children.filter { it !in givenUpOn }.toList()
}
