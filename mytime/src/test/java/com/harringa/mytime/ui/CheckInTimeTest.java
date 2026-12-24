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

    // OK in a picker that was opened before midnight. 23:30 is from before it, not a time that is
    // a day away; 00:01 is the minute that has just been.
    @Test
    public void aTimeConfirmedAfterMidnightIsOfTheDayThatItIsNotAheadOn() {
        final LocalDate monday = LocalDate.of(2026, 1, 5);
        final ZonedDateTime tuesday = newYork(2026, 1, 6, 0, 2, 30);
        assertEquals(custom("2026-01-05T23:30"), confirmed("23:30", monday, tuesday));
        assertEquals(custom("2026-01-06T00:01"), confirmed("00:01", monday, tuesday));
        assertEquals(custom("2026-01-06T00:02"), confirmed("00:02", monday, tuesday));

        // On the day the picker opened, a time that is yet to come is today's all the same
        final ZonedDateTime sameDay = newYork(2026, 1, 5, 9, 5, 0);
        assertEquals(custom("2026-01-05T07:30"), confirmed("07:30", monday, sameDay));
        assertEquals(custom("2026-01-05T17:30"), confirmed("17:30", monday, sameDay));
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

    // Confirmed as it is, the picker must not move the check-in to another day: what it picks is
    // always a time of today
    @Test
    public void thePickerStartsWithATimeOfToday() {
        final ZonedDateTime midnight = newYork(2026, 1, 5, 0, 0, 30);
        assertEquals(LocalTime.of(0, 0), BEFORE.toStartThePickerWith(midnight));
        assertEquals(LocalTime.of(0, 1), AFTER.toStartThePickerWith(midnight));

        final ZonedDateTime lastMinute = newYork(2026, 1, 5, 23, 59, 30);
        assertEquals(LocalTime.of(23, 59), AFTER.toStartThePickerWith(lastMinute));
        assertEquals(LocalTime.of(23, 58), BEFORE.toStartThePickerWith(lastMinute));

        assertEquals(LocalTime.of(7, 30), custom("2026-01-05T07:30").toStartThePickerWith(lastMinute));
        assertEquals(LocalTime.of(23, 59), custom("2026-01-04T07:30").toStartThePickerWith(lastMinute));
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
