package com.harringa.mytime.testing;

import com.harringa.mytime.repository.TimeList;
import com.harringa.mytime.repository.CheckIn;
import com.harringa.mytime.repository.CheckInContentProvider;
import com.harringa.mytime.repository.SavedCheckIn;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;

/** Saves check-ins by what the phone's clock shows, which is how the tests have them. */
public final class CheckIns {

    private CheckIns() {
    }

    /** As the big button does. Returns whether it was saved. */
    public static boolean save(CheckInContentProvider provider, LocalDateTime checkIn) {
        return provider.saveNew(TimeList.FIRST, checkIn.atZone(ZoneId.systemDefault()), ZonedDateTime.now()) != null;
    }

    /** Check-ins at these moments as older versions of the app saved them. */
    public static List<CheckIn> withoutZone(List<Instant> moments) {
        final List<CheckIn> checkIns = new ArrayList<>(moments.size());
        for (Instant moment : moments) {
            checkIns.add(new CheckIn(moment, null));
        }
        return checkIns;
    }

    /** What is saved, newest first, without the rows it is saved in. */
    public static List<CheckIn> allOf(CheckInContentProvider provider) {
        final List<CheckIn> checkIns = new ArrayList<>();
        for (SavedCheckIn saved : provider.getAllSaved()) {
            checkIns.add(new CheckIn(saved.getMoment(), saved.getZone(), saved.getDay()));
        }
        return checkIns;
    }
}
