package com.harringa.mytime.testing;

import com.harringa.mytime.repository.CheckInContentProvider;

import java.time.LocalDateTime;
import java.time.ZoneId;

/** Saves check-ins by what the phone's clock shows, which is how the tests have them. */
public final class CheckIns {

    private CheckIns() {
    }

    /** Returns whether it was saved. */
    public static boolean save(CheckInContentProvider provider, LocalDateTime checkIn) {
        return provider.saveCheckIn(checkIn.atZone(ZoneId.systemDefault()).toInstant());
    }
}
