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
            throw AssertionError("Still running after the test: ${running()}. Did it hold one up and not let it go?")
        }
    }

    private fun running(): List<Job> = saveScope.coroutineContext.job.children.toList()
}
