package com.harringa.mytime

import com.harringa.mytime.ui.CheckInTime

/**
 * The custom times that there is a check-in for, or is about to be. When the user goes on from
 * one of them to set a time, that is for another check-in.
 *
 * One for the process, as long-lived as a save, which can take a while: the time picker can open
 * in the meantime, or the phone be turned and Check In tapped again. Two picks are the same if
 * they are equal: the next activity has a copy.
 */
internal class UsedPicks {

    // One for each save that has not ended, so the same pick can be there more than once
    private val beingSaved = mutableListOf<CheckInTime.Custom>()
    private var saved: CheckInTime.Custom? = null

    @Synchronized
    operator fun contains(pick: CheckInTime.Custom): Boolean = pick == saved || pick in beingSaved

    @Synchronized
    fun saveBegins(pick: CheckInTime.Custom) {
        beingSaved.add(pick)
    }

    /** @param isSaved whether there is a new check-in, and not one that had the minute already */
    @Synchronized
    fun saveEnds(pick: CheckInTime.Custom, isSaved: Boolean) {
        beingSaved.remove(pick)
        if (isSaved) {
            saved = pick
        }
    }

    /** The user has picked something else since, or the same once more. */
    @Synchronized
    fun forgetTheLast() {
        saved = null
    }
}
