package com.harringa.mytime.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.stream.Collectors;

/** Which moment a check-in is for, at the edges of a minute, a day and a time zone's year. */
public class CheckInTimeTest {

    private static final ZoneId NEW_YORK = ZoneId.of("America/New_York");
    private static final CheckInTime AFTER = new CheckInTime.FromNow(1);
    private static final CheckInTime NOW = new CheckInTime.FromNow(0);
    private static final CheckInTime BEFORE = new CheckInTime.FromNow(-1);

    // A check-in is a minute: all of 09:05 is 09:05
    @Test
    public void nowIsTheMinuteThatTheClockShows() {
        assertEquals("2026-01-05T09:05", at(NOW, newYork(2026, 1, 5, 9, 5, 0)));
        assertEquals("2026-01-05T09:05", at(NOW, newYork(2026, 1, 5, 9, 5, 59)));
    }

    @Test
    public void aMinuteAfterAndBeforeAreTheMinutesNextToIt() {
        final ZonedDateTime now = newYork(2026, 1, 5, 9, 5, 59);
        assertEquals("2026-01-05T09:06", at(AFTER, now));
        assertEquals("2026-01-05T09:04", at(BEFORE, now));
    }

    // A minute after 23:59 is tomorrow's first, not a day that is nearly over
    @Test
    public void aMinuteAfterAndBeforeGoOverMidnight() {
        assertEquals("2026-01-06T00:00", at(AFTER, newYork(2026, 1, 5, 23, 59, 30)));
        assertEquals("2025-12-31T23:59", at(BEFORE, newYork(2026, 1, 1, 0, 0, 30)));
    }

    // The clocks go from 01:59 to 03:00: there is no 02:59 or 02:00 that night
    @Test
    public void aMinuteAfterAndBeforeGoOverTheHourThatIsSkippedInSpring() {
        assertEquals("2026-03-08T03:00", at(AFTER, newYork(2026, 3, 8, 1, 59, 0)));
        assertEquals("2026-03-08T01:59", at(BEFORE, newYork(2026, 3, 8, 3, 0, 0)));
    }

    // Picked at ten to midnight and saved at ten past, 23:30 is not almost a day away
    @Test
    public void aCustomTimeStaysOnTheDayItWasPickedOn() {
        final CheckInTime custom = custom("2026-01-05T23:30");
        assertEquals("2026-01-05T23:30", at(custom, newYork(2026, 1, 5, 23, 50, 0)));
        assertEquals("2026-01-05T23:30", at(custom, newYork(2026, 1, 6, 0, 10, 0)));
        // Also when it is yet to come, on the night that has 25 hours
        assertEquals("2026-11-01T07:30", at(custom("2026-11-01T07:30"), newYork(2026, 11, 1, 1, 30, 0)));
    }

    // OK on a time of day. It is the one nearest to now, of today or yesterday: 23:30 just after
    // midnight has been, and is not almost a day away
    @Test
    public void aTimeConfirmedOnTheDayThePickerOpenedIsTheNearestOfTodayAndYesterday() {
        final String[][] table = {
            // now, the time that is set, what it is
            {"2026-01-06T09:05", "07:30", "2026-01-06T07:30"},
            {"2026-01-06T09:05", "09:05", "2026-01-06T09:05"},
            {"2026-01-06T09:05", "17:30", "2026-01-06T17:30"},
            {"2026-01-06T23:50", "00:55", "2026-01-06T00:55"},
            {"2026-01-06T22:00", "08:00", "2026-01-06T08:00"},
            {"2026-01-06T00:10", "23:30", "2026-01-05T23:30"},
            {"2026-01-06T00:10", "09:00", "2026-01-06T09:00"},
            {"2026-01-06T00:00", "23:59", "2026-01-05T23:59"},
            {"2026-01-06T08:00", "20:00", "2026-01-06T20:00"},
            {"2026-01-06T08:00", "20:01", "2026-01-05T20:01"},
            {"2026-01-01T00:10", "23:30", "2025-12-31T23:30"},
        };
        for (String[] row : table) {
            final LocalDateTime now = LocalDateTime.parse(row[0]);
            assertConfirmed(row, now.toLocalDate());
        }
    }

    // A minute or so after midnight is tomorrow's already, as it is for "1 minute after"
    @Test
    public void aTimeRightAfterTheNextMidnightIsTomorrows() {
        final String[][] table = {
            {"2026-01-05T23:59", "00:00", "2026-01-06T00:00"},
            {"2026-01-05T23:59", "00:05", "2026-01-06T00:05"},
            {"2026-01-05T23:59", "00:59", "2026-01-06T00:59"},
            // Further ahead than an hour, it is more likely to be of the day that is ending
            {"2026-01-05T23:59", "01:00", "2026-01-05T01:00"},
            {"2025-12-31T23:59", "00:05", "2026-01-01T00:05"},
        };
        for (String[] row : table) {
            assertConfirmed(row, LocalDateTime.parse(row[0]).toLocalDate());
        }
    }

    // OK in a picker that was opened before midnight. A time that is further ahead than an hour
    // was set for the day that has ended since: 09:00 for this morning's check-in must not
    // become one of nine hours from now.
    @Test
    public void aTimeConfirmedAfterMidnightIsOfTheDayThatHasEndedUnlessItIsNear() {
        final String[][] table = {
            {"2026-01-06T00:02", "00:05", "2026-01-06T00:05"},
            {"2026-01-06T00:02", "00:02", "2026-01-06T00:02"},
            {"2026-01-06T00:02", "00:01", "2026-01-06T00:01"},
            {"2026-01-06T00:02", "01:02", "2026-01-06T01:02"},
            {"2026-01-06T00:02", "01:03", "2026-01-05T01:03"},
            {"2026-01-06T00:02", "23:30", "2026-01-05T23:30"},
            {"2026-01-06T00:01", "09:00", "2026-01-05T09:00"},
            {"2026-01-06T08:00", "07:30", "2026-01-06T07:30"},
        };
        for (String[] row : table) {
            assertConfirmed(row, LocalDate.of(2026, 1, 5));
        }
    }

    // How near a time is goes by the time that passes, not by the clock's face
    @Test
    public void aTimeConfirmedOnADayThatTheClocksChange() {
        final String[][] table = {
            // From 01:59 to 03:00: 02:30 is the moment that is called 03:30
            {"2026-03-08T01:50", "02:30", "2026-03-08T02:30"},
            {"2026-03-08T03:10", "02:30", "2026-03-08T02:30"},
            // 13:30 is 13 hours ahead on the clock's face, and 12 for who waits for it
            {"2026-03-08T00:30", "13:30", "2026-03-08T13:30"},
            {"2026-03-08T00:30", "13:31", "2026-03-07T13:31"},
            // From 01:59 back to 01:00: 11 hours on the clock's face are 12
            {"2026-11-01T00:30", "11:30", "2026-11-01T11:30"},
            {"2026-11-01T00:30", "11:31", "2026-10-31T11:31"},
        };
        for (String[] row : table) {
            assertConfirmed(row, LocalDateTime.parse(row[0]).toLocalDate());
        }

        // In the hour that is there twice, both times that the clock shows 01:10
        final LocalDate sunday = LocalDate.of(2026, 11, 1);
        final ZonedDateTime first = newYork(2026, 11, 1, 1, 10, 0);
        for (ZonedDateTime now : List.of(first, first.plusHours(1))) {
            for (String time : List.of("00:50", "01:05", "01:10", "01:40")) {
                assertEquals(now + " " + time, custom("2026-11-01T" + time), confirmed(time, sunday, now));
                assertEquals(now + " " + time, custom("2026-11-01T" + time),
                        confirmed(time, sunday.minusDays(1), now));
            }
        }
    }

    private static void assertConfirmed(String[] row, LocalDate openedOn) {
        final LocalDateTime now = LocalDateTime.parse(row[0]);
        // The same all through the minute
        for (int second : new int[] {0, 30, 59}) {
            assertEquals(row[1] + " at " + row[0] + ":" + second, custom(row[2]),
                    confirmed(row[1], openedOn, now.withSecond(second).atZone(NEW_YORK)));
        }
    }

    private static CheckInTime confirmed(String time, LocalDate openedOn, ZonedDateTime now) {
        return CheckInTime.confirmed(LocalTime.parse(time), openedOn, now);
    }

    // The clocks go from 01:59 to 03:00. A check-in at 02:30 is saved as the moment that is
    // 03:30 there, so that is what it is called before, too.
    @Test
    public void aCustomTimeInTheHourThatIsSkippedInSpringIsTheOneThatIsSaved() {
        assertEquals("2026-03-08T03:30", at(custom("2026-03-08T02:30"), newYork(2026, 3, 8, 9, 0, 0)));
    }

    // Confirmed as it is, the picker must not move the check-in to another day: it starts with
    // the time that is shown, or with now if OK would make another day's of that
    @Test
    public void whatThePickerStartsWithIsWhatOkPicks() {
        final ZonedDateTime midnight = newYork(2026, 1, 5, 0, 0, 30);
        assertEquals(LocalTime.of(23, 59), BEFORE.toStartThePickerWith(midnight));
        assertEquals(LocalTime.of(0, 1), AFTER.toStartThePickerWith(midnight));

        final ZonedDateTime lastMinute = newYork(2026, 1, 5, 23, 59, 30);
        assertEquals(LocalTime.of(0, 0), AFTER.toStartThePickerWith(lastMinute));
        assertEquals(LocalTime.of(23, 58), BEFORE.toStartThePickerWith(lastMinute));

        assertEquals(LocalTime.of(7, 30), custom("2026-01-05T07:30").toStartThePickerWith(lastMinute));
        assertEquals(LocalTime.of(23, 59), custom("2026-01-04T07:30").toStartThePickerWith(lastMinute));

        for (ZonedDateTime now : List.of(midnight, lastMinute, newYork(2026, 3, 8, 3, 0, 30))) {
            for (CheckInTime time : List.of(BEFORE, NOW, AFTER)) {
                assertEquals(now + " " + time.toSaved(), at(time, now),
                        at(CheckInTime.confirmed(time.toStartThePickerWith(now), now.toLocalDate(), now), now));
            }
        }
    }

    // The time on the screen is read again then. A moment too early, and it would be the old
    // minute's once more; more than a moment late, and it is behind the clock.
    @Test
    public void theNextMinuteIsNeverMissed() {
        for (long nanos : new long[] {0, 1, 999_999, 500_000_000, 999_000_000, 999_999_999}) {
            for (int second : new int[] {0, 30, 59}) {
                final ZonedDateTime now = newYork(2026, 1, 5, 9, 5, second).withNano((int) nanos);

                final ZonedDateTime then = now.plus(Duration.ofMillis(CheckInTime.millisToTheNextMinute(now)));

                assertEquals(now + " and " + then, "2026-01-05T09:06", at(NOW, then));
                assertTrue(now + " and " + then, then.getSecond() == 0 && then.getNano() <= 1_000_000);
            }
        }
    }

    // Saved with the screen, and the same again in the next one
    @Test
    public void isTheSameAgainAfterItWasSaved() {
        final List<CheckInTime> times =
                List.of(AFTER, NOW, BEFORE, custom("2026-01-05T00:00"), custom("2026-01-05T23:59"));
        times.forEach(time -> assertEquals(time, CheckInTime.fromSaved(time.toSaved())));
        assertEquals(5, times.stream().map(CheckInTime::toSaved).collect(Collectors.toSet()).size());
    }

    private static CheckInTime custom(String picked) {
        return new CheckInTime.Custom(LocalDateTime.parse(picked));
    }

    private static ZonedDateTime newYork(int year, int month, int day, int hour, int minute, int second) {
        return LocalDateTime.of(year, month, day, hour, minute, second).atZone(NEW_YORK);
    }

    private static String at(CheckInTime time, ZonedDateTime now) {
        return time.at(now).toString();
    }
}
