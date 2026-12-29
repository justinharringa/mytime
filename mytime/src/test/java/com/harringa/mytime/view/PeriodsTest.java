package com.harringa.mytime.view;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.content.res.Resources;

import androidx.test.core.app.ApplicationProvider;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.time.LocalDate;

/** How a week and a month are called. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {26, 36})
public class PeriodsTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 1, 14);

    @Test
    public void aWeekHasItsMonthOnceWhereItIsTheSame() {
        assertEquals("Jan 11 – 17", week(2026, 1, 11));
        assertEquals("Nov 30 – Dec 6", week(2025, 11, 30));
    }

    @Test
    public void aWeekFromLongAgoHasItsYear() {
        // The one that ends less than half a year ago has not
        assertEquals("Jul 13 – 19", week(2025, 7, 13));
        assertEquals("Jul 6 – 12, 2025", week(2025, 7, 6));
        assertEquals("Dec 29, 2024 – Jan 4, 2025", week(2024, 12, 29));
    }

    // It is over New Year that nobody needs to be told the year
    @Test
    public void theWeekOfNewYearCanBeRead() {
        assertEquals("Dec 28, 2025 – Jan 3, 2026", week(2025, 12, 28));
    }

    @Test
    @Config(qualifiers = "nl-rNL")
    public void isInTheLanguageOfThePhone() {
        assertEquals("12–18 jan", week(2026, 1, 12).replace(" – ", "–").replace(".", ""));
        assertEquals("januari 2026", PeriodsKt.monthAndYear(LocalDate.of(2026, 1, 1), resources()));
    }

    // Where the region counts the years otherwise, or the months: the days of the list have those of here
    @Test
    @Config(qualifiers = "en-rTH")
    public void isInTheCalendarOfTheRestOfTheApp() {
        assertEquals("Dec 29, 2024 – Jan 4, 2025", week(2024, 12, 29).replace(" AD", ""));
    }

    @Test
    @Config(qualifiers = "fa-rIR")
    public void isInTheMonthsOfTheRestOfTheApp() {
        final String week = week(2026, 1, 11);
        assertTrue(week, week.contains("\u0698\u0627\u0646\u0648")); // January
    }

    @Test
    public void aMonthHasItsYear() {
        assertEquals("January 2026", PeriodsKt.monthAndYear(LocalDate.of(2026, 1, 1), resources()));
    }

    private static String week(int year, int month, int day) {
        final LocalDate first = LocalDate.of(year, month, day);
        return PeriodsKt.spanOfDates(first, first.plusDays(6), resources(), TODAY).replaceAll("[\u2009\u202f\u00a0]", " ");
    }

    private static Resources resources() {
        return ApplicationProvider.getApplicationContext().getResources();
    }
}
