package com.harringa.mytime.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.harringa.mytime.math.TimeCalculator;
import com.harringa.mytime.view.CheckInsByDayKt;
import com.harringa.mytime.view.ListedCheckIn;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

/** What the days come to by week, month and year. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36)
public class TotalsTest {

    private static final ZoneId NEW_YORK = ZoneId.of("America/New_York");
    private static final ZoneId LOS_ANGELES = ZoneId.of("America/Los_Angeles");

    private final List<ListedCheckIn> saved = new ArrayList<>();

    @After
    public void setTheClockBack() {
        TimeCalculator.setClock(Clock.systemDefaultZone());
    }

    @Test
    public void aWeekBeginsWhereTheRegionHasIt() {
        day("2026-10-10", "09:00", "10:00"); // Saturday
        day("2026-10-11", "09:00", "11:00"); // Sunday
        day("2026-10-12", "09:00", "13:00"); // Monday

        final Totals us = totals("2026-10-14T12:00", DayOfWeek.SUNDAY);
        assertEquals(List.of("2026-10-11..2026-10-17 6h", "2026-10-04..2026-10-10 1h"), shown(us, Period.WEEK));

        final Totals europe = totals("2026-10-14T12:00", DayOfWeek.MONDAY);
        assertEquals(List.of("2026-10-12..2026-10-18 4h", "2026-10-05..2026-10-11 3h"), shown(europe, Period.WEEK));
    }

    // One week, and two months and years
    @Test
    public void aMonthAndAYearEndInTheMiddleOfAWeek() {
        day("2025-12-31", "09:00", "10:00");
        day("2026-01-01", "09:00", "11:00");
        final Totals totals = totals("2026-01-02T12:00", DayOfWeek.SUNDAY);

        assertEquals(List.of("2025-12-28..2026-01-03 3h"), shown(totals, Period.WEEK));
        assertEquals(List.of("2026-01-01..2026-01-31 2h", "2025-12-01..2025-12-31 1h"), shown(totals, Period.MONTH));
        assertEquals(List.of("2026-01-01..2026-12-31 2h", "2025-01-01..2025-12-31 1h"), shown(totals, Period.YEAR));
    }

    @Test
    public void aMonthHasAllOfItsDays() {
        day("2028-02-01", "09:00", "10:00");
        day("2028-02-29", "09:00", "10:00");
        day("2028-03-01", "09:00", "10:00");

        assertEquals(
                List.of("2028-03-01..2028-03-31 1h", "2028-02-01..2028-02-29 2h"),
                shown(totals("2028-03-02T12:00", DayOfWeek.SUNDAY), Period.MONTH));
    }

    // It is the time that has passed, as for the day itself
    @Test
    public void theNightsTheClocksChangeCountTheTimeThatPassed() {
        day("2026-03-08", "01:00", "04:00"); // 2 hours: they go forward
        day("2026-11-01", "00:00", "04:00"); // 5 hours: they go back
        final Totals totals = totals("2026-11-04T12:00", DayOfWeek.SUNDAY);

        assertEquals(
                List.of("2026-11-01..2026-11-07 5h", "2026-03-08..2026-03-14 2h"), shown(totals, Period.WEEK));
        assertEquals("2026-01-01..2026-12-31 7h", shown(totals, Period.YEAR).get(0));
    }

    @Test
    public void aTimeThroughMidnightIsOfTheDaysThatItIsOn() {
        day("2026-10-31", "22:00", "23:59");
        day("2026-11-01", "00:00", "06:00");
        final Totals totals = totals("2026-11-02T12:00", DayOfWeek.MONDAY);

        // The clocks go back in that night as well
        assertEquals(List.of("2026-11-01..2026-11-30 7h", "2026-10-01..2026-10-31 1h59m"), shown(totals, Period.MONTH));
    }

    @Test
    public void aFlightIsOfTheDayThatItBeganOn() {
        save("2026-10-31T22:00", LOS_ANGELES);
        save("2026-11-01T06:00", NEW_YORK);
        final Totals totals = totals("2026-11-02T12:00", DayOfWeek.MONDAY);

        // 10 PM is 1 AM in New York, and there the clocks go back before 6 AM
        assertEquals(
                List.of("2026-11-01..2026-11-30 0h", "2026-10-01..2026-10-31 6h"), shown(totals, Period.MONTH));
    }

    // From the last evening of one into the first morning of the next
    @Test
    public void aShiftThroughMidnightIsOfTheWeekTheMonthAndTheYearThatItBeganIn() {
        saveFor("2026-12-31", "2026-12-31T22:00", "2027-01-01T06:00"); // a Thursday
        saveFor("2027-01-31", "2027-01-31T22:00", "2027-02-01T06:00"); // a Sunday
        final Totals totals = totals("2027-02-01T12:00", DayOfWeek.MONDAY);

        assertEquals(List.of("2027-02-01..2027-02-28 0h", "2027-01-01..2027-01-31 8h", "2026-12-01..2026-12-31 8h"),
                shown(totals, Period.MONTH));
        assertEquals(List.of("2027-01-01..2027-12-31 8h", "2026-01-01..2026-12-31 8h"), shown(totals, Period.YEAR));
        assertEquals(List.of("2027-02-01..2027-02-07 0h", "2027-01-25..2027-01-31 8h", "2026-12-28..2027-01-03 8h"),
                shown(totals, Period.WEEK));
    }

    // While it goes on, it counts up in the week that it began in, and in none after that
    @Test
    public void aShiftThatGoesOnThroughMidnightCountsUpToNow() {
        save("2026-10-11T22:00", NEW_YORK); // a Sunday
        final Totals totals = totals("2026-10-12T02:15", DayOfWeek.MONDAY);

        assertEquals(List.of("2026-10-12..2026-10-18 0h", "2026-10-05..2026-10-11 4h15m"), shown(totals, Period.WEEK));
        assertEquals(0, totals.all(Period.WEEK).get(1).getDaysOver());
        // Longer ago than anyone works
        final PeriodTotal forgotten = totals("2026-10-12T14:01", DayOfWeek.MONDAY).all(Period.WEEK).get(1);
        assertEquals(1, forgotten.getDaysMissingATime());
        assertEquals(Duration.ZERO, forgotten.getTime());
    }

    @Test
    public void aDayThatIsMissingATimeIsLeftOutAndCounted() {
        day("2026-10-12", "09:00", "17:00");
        day("2026-10-13", "09:00", "12:00", "13:00"); // Nothing of it counts, as the day has no total
        day("2026-10-14", "09:00", "15:00");
        final PeriodTotal week = totals("2026-10-15T12:00", DayOfWeek.SUNDAY).current(Period.WEEK);

        assertEquals(Duration.ofHours(14), week.getTime());
        assertEquals(1, week.getDaysMissingATime());
        assertEquals(2, week.getDaysOver());
        assertEquals(Duration.ofHours(7), week.getAverage());
    }

    @Test
    public void todayCountsUpToNowInTheTotalAndNotInTheAverage() {
        day("2026-10-14", "09:00", "17:00");
        day("2026-10-15", "09:00");
        final PeriodTotal week = totals("2026-10-15T10:30", DayOfWeek.SUNDAY).current(Period.WEEK);

        assertEquals(Duration.ofMinutes(9 * 60 + 30), week.getTime());
        assertEquals(0, week.getDaysMissingATime());
        assertEquals(1, week.getDaysOver());
        assertEquals(Duration.ofHours(8), week.getAverage());
    }

    // Checked in on the day before, elsewhere: that day goes on as today does
    @Test
    public void theDayOfAFlightThatGoesOnIsNotInTheAverage() {
        day("2026-10-13", "09:00", "17:00");
        save("2026-10-14T22:00", LOS_ANGELES);
        final PeriodTotal week = totals("2026-10-15T06:00", DayOfWeek.SUNDAY).current(Period.WEEK);

        assertEquals(Duration.ofHours(8 + 5), week.getTime());
        assertEquals(0, week.getDaysMissingATime());
        assertEquals(1, week.getDaysOver());
    }

    @Test
    public void daysOffAreNotInTheAverage() {
        day("2026-09-01", "09:00", "17:00");
        day("2026-09-30", "09:00", "15:00");
        final PeriodTotal september = totals("2026-10-15T12:00", DayOfWeek.SUNDAY).all(Period.MONTH).get(1);

        assertEquals(2, september.getDaysOver());
        assertEquals(Duration.ofHours(7), september.getAverage());
        assertFalse(september.isCurrent());
    }

    @Test
    public void thisWeekIsThereBeforeItHasACheckInAndOthersAreNot() {
        day("2026-09-21", "09:00", "17:00");
        final Totals totals = totals("2026-10-15T12:00", DayOfWeek.SUNDAY);

        assertEquals(List.of("2026-10-11..2026-10-17 0h", "2026-09-20..2026-09-26 8h"), shown(totals, Period.WEEK));
        assertNull(totals.current(Period.WEEK).getAverage());
        assertTrue(totals.current(Period.WEEK).isCurrent());
    }

    // Both ways to get to it
    @Test
    public void theCurrentOneIsTheOneInTheList() {
        day("2026-10-12", "09:00", "17:00");
        day("2026-10-13", "09:00");
        day("2026-10-15", "09:00");
        final Totals totals = totals("2026-10-15T12:00", DayOfWeek.SUNDAY);
        for (Period period : Period.getEntries()) {
            assertEquals(totals.all(period).get(0), totals.current(period));
        }
    }

    @Test
    @Config(sdk = {26, 36})
    public void theWeekBeginsAsThePhoneHasIt() {
        assertEquals(DayOfWeek.SUNDAY, Totals.weekStart(Locale.US));
        assertEquals(DayOfWeek.MONDAY, Totals.weekStart(Locale.forLanguageTag("nl-NL")));
        assertEquals(DayOfWeek.MONDAY, Totals.weekStart(Locale.UK));
        assertEquals(DayOfWeek.SATURDAY, Totals.weekStart(Locale.forLanguageTag("ar-EG")));
    }

    // Android 14 has a setting for it, and puts what is picked there in the locale
    @Test
    public void theWeekBeginsAsTheUserHasPickedIt() {
        assertEquals(DayOfWeek.MONDAY, Totals.weekStart(Locale.forLanguageTag("en-US-u-fw-mon")));
        assertEquals(DayOfWeek.SUNDAY, Totals.weekStart(Locale.forLanguageTag("nl-NL-u-fw-sun")));
    }

    private void day(String date, String... times) {
        for (String time : times) {
            save(date + "T" + time, NEW_YORK);
        }
    }

    private void saveFor(String day, String... dateTimes) {
        for (String dateTime : dateTimes) {
            saved.add(new ListedCheckIn(saved.size(), LocalDateTime.parse(dateTime).atZone(NEW_YORK), LocalDate.parse(day)));
        }
    }

    private void save(String dateTime, ZoneId zone) {
        saved.add(new ListedCheckIn(saved.size(), LocalDateTime.parse(dateTime).atZone(zone)));
    }

    private Totals totals(String now, DayOfWeek weekStart) {
        final ZonedDateTime then = LocalDateTime.parse(now).atZone(NEW_YORK);
        TimeCalculator.setClock(Clock.fixed(then.toInstant(), NEW_YORK));
        return new Totals(new CheckInList(CheckInsByDayKt.byDay(saved)), then, weekStart);
    }

    private static List<String> shown(Totals totals, Period period) {
        return totals.all(period).stream()
                .map(it -> it.getFirst() + ".." + it.getLast() + " "
                        + it.getTime().toString().substring(2).toLowerCase(Locale.ROOT).replace("0s", "0h"))
                .collect(Collectors.toList());
    }
}
