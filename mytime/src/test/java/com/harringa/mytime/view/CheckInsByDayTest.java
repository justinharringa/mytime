package com.harringa.mytime.view;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** Which day a check-in counts for, for someone who travels. */
public class CheckInsByDayTest {

    private static final String LOS_ANGELES = "America/Los_Angeles";
    private static final String NEW_YORK = "America/New_York";
    private static final String TOKYO = "Asia/Tokyo";
    private static final String AMSTERDAM = "Europe/Amsterdam";

    @Test
    public void aDayIsTheDateWhereItsCheckInsWereMade() {
        // The first two are one day in Tokyo, and in New York they are on two
        assertDays(
                List.of(
                        at("2026-01-06T09:00", TOKYO), at("2026-01-06T18:00", TOKYO),
                        at("2026-01-08T09:00", NEW_YORK), at("2026-01-08T17:00", NEW_YORK)),
                "2026-01-08 [09:00, 17:00]",
                "2026-01-06 [09:00, 18:00]");
    }

    @Test
    public void aFlightEastOnOneDayIsOneDay() {
        assertDays(
                List.of(at("2026-01-06T08:00", LOS_ANGELES), at("2026-01-06T18:30", NEW_YORK)),
                "2026-01-06 [08:00, 18:30]");
    }

    @Test
    public void aFlightWestOnOneDayIsOneDay() {
        assertDays(
                List.of(at("2026-01-06T09:00", AMSTERDAM), at("2026-01-06T14:00", NEW_YORK)),
                "2026-01-06 [09:00, 14:00]");
    }

    // Through the night, and over the date line, where it is the next day
    @Test
    public void aCheckOutTheNextDayAfterAFlightGoesWithItsCheckIn() {
        assertDays(
                List.of(
                        at("2026-01-06T17:00", NEW_YORK), at("2026-01-07T07:00", AMSTERDAM),
                        at("2026-01-07T09:00", AMSTERDAM), at("2026-01-07T17:00", AMSTERDAM)),
                "2026-01-07 [09:00, 17:00]",
                "2026-01-06 [17:00, 07:00]");
        assertDays(
                List.of(at("2026-01-06T11:00", LOS_ANGELES), at("2026-01-07T16:00", TOKYO)),
                "2026-01-06 [11:00, 16:00]");
    }

    // From Tokyo in the evening it is the same morning in Los Angeles, and from just after midnight the
    // day before
    @Test
    public void aCheckOutOnTheDayBeforeGoesWithItsCheckIn() {
        assertDays(
                List.of(at("2026-01-06T00:30", TOKYO), at("2026-01-05T18:00", LOS_ANGELES)),
                "2026-01-06 [00:30, 18:00]");
    }

    @Test
    public void whoHasCheckedOutBeforeTheFlightChecksInOnTheDayThatItIsThere() {
        assertDays(
                List.of(
                        at("2026-01-06T17:00", NEW_YORK), at("2026-01-06T19:00", NEW_YORK),
                        at("2026-01-07T07:00", AMSTERDAM)),
                "2026-01-07 [07:00]",
                "2026-01-06 [17:00, 19:00]");
    }

    @Test
    public void aCheckInLongBeforeTheFlightWasForgotten() {
        final ZonedDateTime in = at("2026-01-06T17:00", NEW_YORK);
        final ZonedDateTime sixteenHoursLater = in.plusHours(16).withZoneSameInstant(ZoneId.of(AMSTERDAM));
        assertDays(List.of(in, sixteenHoursLater), "2026-01-06 [17:00, 15:00]");
        assertDays(List.of(in, sixteenHoursLater.plusMinutes(1)), "2026-01-07 [15:01]", "2026-01-06 [17:00]");
    }

    // A night shift from before the app saved the day of one. The user has seen its totals, and they stay
    @Test
    public void aShiftThroughMidnightWithoutADayIsTwoDays() {
        assertDays(
                List.of(at("2026-01-06T20:00", NEW_YORK), at("2026-01-07T04:00", NEW_YORK)),
                "2026-01-07 [04:00]", "2026-01-06 [20:00]");
        // Toronto has another name for the same clock
        assertDays(
                List.of(at("2026-01-06T20:00", NEW_YORK), at("2026-01-07T04:00", "America/Toronto")),
                "2026-01-07 [04:00]", "2026-01-06 [20:00]");
    }

    @Test
    public void aCheckInIsOfTheDayThatIsSavedWithIt() {
        final LocalDate day = LocalDate.of(2026, 1, 6);
        final List<ListedCheckIn> shifts = List.of(
                new ListedCheckIn(1, at("2026-01-06T22:00", NEW_YORK), day),
                new ListedCheckIn(2, at("2026-01-07T02:00", NEW_YORK), day),
                new ListedCheckIn(3, at("2026-01-07T02:30", NEW_YORK), day),
                new ListedCheckIn(4, at("2026-01-07T06:00", NEW_YORK), day),
                // The next one begins on the date that the last one has ended on
                new ListedCheckIn(5, at("2026-01-07T22:00", NEW_YORK)));
        final Map<LocalDate, List<ListedCheckIn>> days = CheckInsByDayKt.byDay(shifts);
        assertEquals(List.of(day.plusDays(1), day), List.copyOf(days.keySet()));
        assertEquals(shifts.subList(0, 4), days.get(day));
    }

    // Tokyo has another clock, and "Check in instead" has said that it is a new day there
    @Test
    public void theDayThatIsSavedCountsAlsoAfterAFlight() {
        final LocalDate landed = LocalDate.of(2026, 1, 7);
        final Map<LocalDate, List<ListedCheckIn>> days = CheckInsByDayKt.byDay(List.of(
                new ListedCheckIn(1, at("2026-01-06T11:00", LOS_ANGELES)),
                new ListedCheckIn(2, at("2026-01-07T16:00", TOKYO), landed),
                new ListedCheckIn(3, at("2026-01-07T18:00", TOKYO))));
        assertEquals(1, days.get(landed.minusDays(1)).size());
        assertEquals(2, days.get(landed).size());
    }

    // The same place has another offset the next morning, and nobody has flown
    @Test
    public void aNightThatTheClocksChangeIsNoFlight() {
        for (String day : List.of("2026-03-07", "2026-10-31")) {
            final LocalDateTime evening = LocalDateTime.parse(day + "T20:00");
            assertDays(
                    List.of(evening.atZone(ZoneId.of(NEW_YORK)), evening.plusHours(8).atZone(ZoneId.of(NEW_YORK))),
                    day.replace("03-07", "03-08").replace("10-31", "11-01") + " [04:00]", day + " [20:00]");
        }
    }

    // Back in Los Angeles it is Monday again. The day that they were at last is the first of the list.
    @Test
    public void theDayWithTheLatestCheckInIsFirstAlsoWhereItsDateIsEarlier() {
        assertDays(
                List.of(
                        at("2026-01-06T09:00", TOKYO), at("2026-01-06T12:00", TOKYO),
                        at("2026-01-05T20:00", LOS_ANGELES), at("2026-01-05T21:00", LOS_ANGELES)),
                "2026-01-05 [20:00, 21:00]",
                "2026-01-06 [09:00, 12:00]");
    }

    @Test
    public void aDayThatIsHadTwiceIsOneDay() {
        assertDays(
                List.of(
                        at("2026-01-05T09:00", TOKYO), at("2026-01-05T17:00", TOKYO),
                        at("2026-01-05T10:00", LOS_ANGELES), at("2026-01-05T12:00", LOS_ANGELES)),
                "2026-01-05 [09:00, 17:00, 10:00, 12:00]");
    }

    @Test
    public void nothingIsNoDay() {
        assertTrue(CheckInsByDayKt.byDay(List.of()).isEmpty());
    }

    // Arizona has no summer time
    @Test
    public void twoZonesAreOnOneClockForAsLongAsTheyShowTheSame() {
        final ZonedDateTime winter = at("2026-01-06T09:00", "America/Phoenix");
        assertTrue(CheckInsByDayKt.isOnTheClockOf(winter, ZoneId.of("America/Denver")));
        assertFalse(CheckInsByDayKt.isOnTheClockOf(winter.plusMonths(6), ZoneId.of("America/Denver")));
        assertTrue(CheckInsByDayKt.isOnTheClockOf(winter.plusMonths(6), ZoneId.of("America/Phoenix")));
    }

    private static void assertDays(List<ZonedDateTime> moments, String... days) {
        final List<ListedCheckIn> checkIns = new ArrayList<>();
        for (ZonedDateTime moment : moments) {
            checkIns.add(new ListedCheckIn(checkIns.size() + 1, moment));
        }
        // The database gives the newest first
        Collections.reverse(checkIns);
        assertEquals(
                List.of(days),
                CheckInsByDayKt.byDay(checkIns).entrySet().stream()
                        .map(day -> day.getKey() + " " + day.getValue().stream()
                                .map(checkIn -> checkIn.getMoment().toLocalTime()).collect(Collectors.toList()))
                        .collect(Collectors.toList()));
    }

    private static ZonedDateTime at(String dateTime, String zone) {
        return LocalDateTime.parse(dateTime).atZone(ZoneId.of(zone));
    }
}
