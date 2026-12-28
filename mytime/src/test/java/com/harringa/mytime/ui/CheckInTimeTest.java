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
    private static final CheckInTime NOW = CheckInTime.Now.INSTANCE;

    // A check-in is a minute: all of 09:05 is 09:05
    @Test
    public void nowIsTheMinuteThatTheClockShows() {
        assertEquals("2026-01-05T09:05", at(NOW, newYork(2026, 1, 5, 9, 5, 0)));
        assertEquals("2026-01-05T09:05", at(NOW, newYork(2026, 1, 5, 9, 5, 59)));
    }

    @Test
    public void aMinuteAfterAndBeforeAreTheMinutesNextToIt() {
        final ZonedDateTime now = newYork(2026, 1, 5, 9, 5, 59);
        assertEquals("2026-01-05T09:06", after(now));
        assertEquals("2026-01-05T09:04", before(now));
    }

    // A minute after 23:59 is tomorrow's first, not a day that is nearly over
    @Test
    public void aMinuteAfterAndBeforeGoOverMidnight() {
        assertEquals("2026-01-06T00:00", after(newYork(2026, 1, 5, 23, 59, 30)));
        assertEquals("2025-12-31T23:59", before(newYork(2026, 1, 1, 0, 0, 30)));
    }

    // The clocks go from 01:59 to 03:00: there is no 02:59 or 02:00 that night
    @Test
    public void aMinuteAfterAndBeforeGoOverTheHourThatIsSkippedInSpring() {
        assertEquals("2026-03-08T03:00", after(newYork(2026, 3, 8, 1, 59, 0)));
        assertEquals("2026-03-08T01:59", before(newYork(2026, 3, 8, 3, 0, 0)));
    }

    // They go from 01:59 back to 01:00: the minute after the first 01:59 is the second 01:00
    @Test
    public void aMinuteAfterAndBeforeGoOverTheHourThatIsRepeatedInAutumn() {
        final ZonedDateTime first = newYork(2026, 11, 1, 1, 59, 0);
        final ZonedDateTime second = first.plusMinutes(1);
        assertEquals("2026-11-01T01:00", after(first));
        assertEquals(second, moved(1, first));
        assertEquals(second, NOW.at(second));
        assertEquals(first, moved(-1, second));
        assertEquals(second.plusHours(1), moved(1, second.plusMinutes(59)));
    }

    // It is the time that the user sees when they tap, and stays that while they look at it
    @Test
    public void aTimeThatIsMovedDoesNotGoOnWithTheClock() {
        final ZonedDateTime now = newYork(2026, 1, 5, 9, 5, 59);
        final CheckInTime earlier = NOW.movedBy(-1, now).movedBy(-1, now.plusSeconds(1));
        assertEquals("2026-01-05T09:03", at(earlier, now));
        assertEquals("2026-01-05T09:03", at(earlier, now.plusMinutes(30)));
    }

    // From either side, and also from a time and a day that were set
    @Test
    public void aTimeThatIsMovedToTheMinuteThatItIsIsNowAgain() {
        final ZonedDateTime now = newYork(2026, 1, 5, 9, 5, 59);
        assertEquals(NOW, NOW.movedBy(-1, now).movedBy(1, now));
        assertEquals(NOW, NOW.movedBy(1, now).movedBy(-1, now));
        assertEquals(NOW, custom("2026-01-05T09:04").movedBy(1, now));
        assertEquals(NOW, switched("2026-01-05T09:06").movedBy(-1, now));
    }

    // Also over midnight. What the user has chosen as the day stays a choice of theirs.
    @Test
    public void aTimeThatWasSetIsMovedToo() {
        final ZonedDateTime now = newYork(2026, 1, 5, 9, 5, 59);
        assertEquals(custom("2026-01-04T16:59"), custom("2026-01-04T17:00").movedBy(-1, now));
        assertEquals(switched("2026-01-03T23:59"), switched("2026-01-04T00:00").movedBy(-1, now));
        // The second 01:00 of the night, and then the first 01:59
        final CheckInTime second = new CheckInTime.Custom(LocalDateTime.parse("2026-11-01T01:00"), true, false);
        final ZonedDateTime november = newYork(2026, 11, 2, 9, 0, 0);
        assertEquals(custom("2026-11-01T01:59"), second.movedBy(-1, november));
        assertEquals(second, custom("2026-11-01T01:59").movedBy(1, november));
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

    // A minute or so after midnight is tomorrow's already, as it is for "+1 min"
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
    }

    // The clock shows 01:00 to 01:59 twice. Of the two it is the one nearest to now, and the one
    // that has been if they are as near.
    @Test
    public void aTimeThatTheClockShowsTwiceIsTheNearestOfTheTwo() {
        final ZonedDateTime oneOClock = newYork(2026, 11, 1, 1, 0, 0);
        final Object[][] table = {
            // minutes after the first 01:00, the time that is set, minutes after the first 01:00
            {-50, "01:10", 10},
            {10, "01:05", 5},
            {10, "01:10", 10},
            {10, "01:40", 40},
            {55, "01:05", 65},
            {55, "01:30", 30},
            {60, "01:00", 60},
            {60, "01:30", 30},
            {60, "01:31", 31},
            {60, "01:29", 89},
            {65, "01:50", 50},
            {90, "01:20", 80},
            {90, "01:30", 90},
            {90, "01:35", 95},
            {130, "01:50", 110},
            {600, "01:50", 110},
        };
        for (Object[] row : table) {
            for (int second : new int[] {0, 30, 59}) {
                final ZonedDateTime now = oneOClock.plusMinutes((int) row[0]).plusSeconds(second);
                for (int daysAgo : new int[] {0, 1}) {
                    final CheckInTime picked = confirmed((String) row[1], now.toLocalDate().minusDays(daysAgo), now);
                    assertEquals(row[1] + " at " + now, (int) row[2],
                            Duration.between(oneOClock, picked.at(now)).toMinutes());
                    // And stays that one
                    assertEquals(picked.at(now), picked.at(now.plusHours(5)));
                    assertEquals(picked, CheckInTime.fromSaved(picked.toSaved()));
                }
            }
        }
    }

    // The user chooses a day: any, however far away, and the time stays
    @Test
    public void theDayThatIsChosenHasTheSameTime() {
        final ZonedDateTime now = newYork(2026, 1, 1, 9, 0, 0);
        for (String day : List.of("2026-01-02", "2026-01-01", "2025-12-31", "2025-12-28", "2000-01-01")) {
            assertEquals(switched(day + "T21:00"), custom("2026-01-02T21:00").onDay(LocalDate.parse(day), now));
        }
    }

    // The picker opened with a time of yesterday at 09:00, and the user sets one
    @Test
    public void whatBecomesOfTheDayWhenAnotherTimeIsSet() {
        final Object[][] table = {
            // whether the day was switched, the time that is set, what it is
            {false, "17:00", custom("2026-01-05T17:00")},
            {false, "17:15", custom("2026-01-06T17:15")},
            {true, "17:00", switched("2026-01-05T17:00")},
            {true, "17:15", switched("2026-01-05T17:15")},
        };
        final ZonedDateTime now = newYork(2026, 1, 6, 9, 0, 0);
        for (Object[] row : table) {
            assertEquals(row[0] + " " + row[1], row[2], custom("2026-01-05T17:00", (boolean) row[0])
                    .changedTo(LocalTime.parse((String) row[1]), now.toLocalDate(), now));
        }
        // On the day the clocks went back, the later of two moments is the nearer one
        assertEquals(new CheckInTime.Custom(LocalDateTime.parse("2026-11-01T01:50"), true, true),
                switched("2026-11-01T17:00").changedTo(
                        LocalTime.of(1, 50), LocalDate.of(2026, 11, 2), newYork(2026, 11, 2, 9, 0, 0)));
    }

    @Test
    public void theDayThatIsChosenMayBeOneThatTheClocksChange() {
        // Yesterday's 01:50: the later of the two is nearer
        final ZonedDateTime monday = newYork(2026, 11, 2, 9, 0, 0);
        assertEquals(new CheckInTime.Custom(LocalDateTime.parse("2026-11-01T01:50"), true, true),
                custom("2026-11-02T01:50").onDay(LocalDate.parse("2026-11-01"), monday));
        // Tomorrow's: the earlier
        final ZonedDateTime saturday = newYork(2026, 10, 31, 9, 0, 0);
        assertEquals(switched("2026-11-01T01:50"), custom("2026-10-30T01:50").onDay(LocalDate.parse("2026-11-01"), saturday));
        // 02:30 is skipped, and 02:30 again on a day that has it
        final ZonedDateTime sunday = newYork(2026, 3, 8, 9, 0, 0);
        assertEquals("2026-03-08T03:30", at(custom("2026-03-09T02:30").onDay(LocalDate.parse("2026-03-08"), sunday), sunday));
        assertEquals("2026-03-07T02:30", at(custom("2026-03-08T02:30").onDay(LocalDate.parse("2026-03-07"), sunday), sunday));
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

    // What the picker opens with, and picks if it is confirmed as it is: the moment that was shown
    @Test
    public void aTimeByTheClockIsTheSameMomentAsACustomOne() {
        for (ZonedDateTime now : List.of(
                newYork(2026, 1, 5, 0, 0, 30), newYork(2026, 1, 5, 23, 59, 30), newYork(2026, 3, 8, 3, 0, 30),
                newYork(2026, 11, 1, 1, 0, 30), newYork(2026, 11, 1, 1, 59, 30),
                newYork(2026, 11, 1, 1, 0, 30).plusHours(1), newYork(2026, 11, 1, 1, 59, 30).plusHours(1))) {
            for (CheckInTime time : List.of(NOW, custom("2026-01-04T07:30"))) {
                final CheckInTime custom = CheckInTime.custom(time, now);
                assertEquals(now + " " + time.toSaved(), time.at(now), custom.at(now));
                assertEquals(now + " " + time.toSaved(), time.at(now), custom.at(now.plusDays(1)));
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
    public void whatAnOlderVersionSavedIsNow() {
        for (String saved : List.of("now", "now-1", "now+1", "now-15")) {
            assertEquals(saved, NOW, CheckInTime.fromSaved(saved));
        }
    }

    @Test
    public void isTheSameAgainAfterItWasSaved() {
        final List<CheckInTime> times =
                List.of(NOW, custom("2026-01-05T00:00"), custom("2026-01-05T23:59"),
                        custom("2026-11-01T01:30"), new CheckInTime.Custom(LocalDateTime.parse("2026-11-01T01:30"), true),
                        switched("2026-11-01T01:30"),
                        new CheckInTime.Custom(LocalDateTime.parse("2026-11-01T01:30"), true, true));
        times.forEach(time -> assertEquals(time, CheckInTime.fromSaved(time.toSaved())));
        assertEquals(7, times.stream().map(CheckInTime::toSaved).collect(Collectors.toSet()).size());
    }

    private static CheckInTime.Custom custom(String picked) {
        return custom(picked, false);
    }

    private static CheckInTime.Custom switched(String picked) {
        return custom(picked, true);
    }

    private static CheckInTime.Custom custom(String picked, boolean switched) {
        return new CheckInTime.Custom(LocalDateTime.parse(picked), false, switched);
    }

    private static ZonedDateTime moved(int minutes, ZonedDateTime now) {
        return NOW.movedBy(minutes, now).at(now);
    }

    private static String after(ZonedDateTime now) {
        return moved(1, now).toLocalDateTime().toString();
    }

    private static String before(ZonedDateTime now) {
        return moved(-1, now).toLocalDateTime().toString();
    }

    private static ZonedDateTime newYork(int year, int month, int day, int hour, int minute, int second) {
        return LocalDateTime.of(year, month, day, hour, minute, second).atZone(NEW_YORK);
    }

    // One of a day that was spent elsewhere, on whatever clock the phone is by now
    @Test
    public void aTimeOfAnotherZoneStaysOneOfThereUntilItIsForAnotherDay() {
        final ZoneId tokyo = ZoneId.of("Asia/Tokyo");
        final ZonedDateTime now = newYork(2026, 1, 12, 9, 5, 0);
        final LocalDate day = LocalDate.of(2026, 1, 6);
        final CheckInTime.Custom inTokyo = CheckInTime.onDay(day, now, tokyo);
        assertEquals(day.atTime(9, 5).atZone(tokyo), inTokyo.at(now));

        final CheckInTime.Custom changed = inTokyo.changedTo(LocalTime.of(17, 30), day, now);
        assertEquals(day.atTime(17, 30).atZone(tokyo), changed.at(now));
        assertEquals(day.atTime(17, 31).atZone(tokyo), changed.movedBy(1, now).at(now));
        assertEquals(day.plusDays(1).atTime(17, 30).atZone(tokyo), changed.onDay(day.plusDays(1), now, tokyo).at(now));
        assertEquals(newYork(2026, 1, 11, 17, 30, 0), changed.onDay(LocalDate.of(2026, 1, 11), now).at(now));

        for (CheckInTime time : new CheckInTime[] {inTokyo, changed, changed.movedBy(1, now)}) {
            assertEquals(time, CheckInTime.fromSaved(time.toSaved()));
        }
        // It has one, and that stays
        assertEquals(changed, changed.whereTheUserWas(NEW_YORK, now));
    }

    // Landed in New York at 23:50, and it is 00:40 now. On the clock of where the user checked in, 23:50
    // is yet to come, and nobody means that when the app has guessed the day.
    @Test
    public void aTimeOnAGuessedDayIsNotMovedIntoTheFuture() {
        final ZoneId losAngeles = ZoneId.of("America/Los_Angeles");
        final ZonedDateTime now = newYork(2026, 1, 7, 0, 40, 0);
        final CheckInTime.Custom landed = CheckInTime.confirmed(LocalTime.of(23, 50), now.toLocalDate(), now);
        assertEquals(newYork(2026, 1, 6, 23, 50, 0), landed.whereTheUserWas(losAngeles, now).at(now));
        assertEquals(landed, landed.whereTheUserWas(null, now));

        final CheckInTime.Custom before = CheckInTime.confirmed(LocalTime.of(15, 0), now.toLocalDate(), now);
        assertEquals(LocalDateTime.of(2026, 1, 6, 15, 0).atZone(losAngeles), before.whereTheUserWas(losAngeles, now).at(now));
        // Soon, at 00:05, which is tomorrow here. Someone who flew over the date line has had that day in Tokyo.
        final ZonedDateTime late = newYork(2026, 1, 6, 23, 50, 0);
        final CheckInTime.Custom soon = CheckInTime.confirmed(LocalTime.of(0, 5), late.toLocalDate(), late);
        assertEquals(newYork(2026, 1, 7, 0, 5, 0), soon.whereTheUserWas(ZoneId.of("Asia/Tokyo"), late).at(late));
        // Set in Tokyo on landing in Honolulu, before the phone knew: that is still that day in Tokyo
        final ZonedDateTime tokyo = ZonedDateTime.of(2026, 12, 7, 17, 0, 0, 0, ZoneId.of("Asia/Tokyo"));
        final ZonedDateTime honolulu = tokyo.withZoneSameInstant(ZoneId.of("Pacific/Honolulu"));
        final CheckInTime.Custom out = CheckInTime.confirmed(LocalTime.of(16, 50), tokyo.toLocalDate(), tokyo);
        assertEquals(tokyo.minusMinutes(10), out.whereTheUserWas(tokyo.getZone(), honolulu).at(honolulu));
        // The user has chosen the day
        final CheckInTime.Custom chosen = landed.onDay(LocalDate.of(2026, 1, 6), now);
        assertEquals(LocalDateTime.of(2026, 1, 6, 23, 50).atZone(losAngeles), chosen.whereTheUserWas(losAngeles, now).at(now));
    }

    // The picker has named the day this time, for its zone, and must not go to another one
    @Test
    public void aTimeThatIsCorrectedStaysOnTheDayElsewhereThatThePickerNames() {
        final ZoneId losAngeles = ZoneId.of("America/Los_Angeles");
        final ZonedDateTime now = newYork(2026, 1, 12, 10, 0, 0);
        final CheckInTime.Custom lateYesterday = CheckInTime.confirmed(LocalTime.of(21, 0), now.toLocalDate(), now)
                .onDay(LocalDate.of(2026, 1, 11), now, losAngeles);
        final CheckInTime.Custom guessed = new CheckInTime.Custom(lateYesterday.getPicked(), false, false, losAngeles);

        final CheckInTime.Custom corrected = guessed.changedTo(LocalTime.of(8, 0), now.toLocalDate(), now);

        assertEquals(LocalDateTime.of(2026, 1, 11, 8, 0).atZone(losAngeles), corrected.at(now));
    }

    // 01:30 comes twice in New York that night. Seen from later, the second one is nearer.
    @Test
    public void aTimeThatAnotherZoneShowsTwiceIsTheOneNearestToNow() {
        final ZonedDateTime now = ZonedDateTime.of(2026, 11, 3, 9, 0, 0, 0, ZoneId.of("Asia/Tokyo"));
        final CheckInTime.Custom time = new CheckInTime.Custom(LocalDateTime.of(2026, 11, 1, 1, 30)).whereTheUserWas(NEW_YORK, now);
        assertEquals(newYork(2026, 11, 1, 1, 30, 0).withLaterOffsetAtOverlap(), time.at(now));
        assertEquals(time, CheckInTime.fromSaved(time.toSaved()));
    }

    private static String at(CheckInTime time, ZonedDateTime now) {
        return time.at(now).toLocalDateTime().toString();
    }
}
