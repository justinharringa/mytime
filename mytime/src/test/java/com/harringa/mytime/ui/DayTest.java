package com.harringa.mytime.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.os.Parcel;

import androidx.test.core.app.ApplicationProvider;

import com.harringa.mytime.Preferences;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.stream.Collectors;

/** What a day's row shows, and the sentence TalkBack reads for it. */
@RunWith(RobolectricTestRunner.class)
public class DayTest {

    // A past day, so totals don't depend on the current time
    private static final LocalDate PAST_DAY = LocalDate.of(2026, 1, 5);

    private final Context context = ApplicationProvider.getApplicationContext();

    @Test
    public void showsTheDateAndTheDaysCheckInTimes() {
        Day day = dayOf(PAST_DAY.atTime(9, 0), PAST_DAY.atTime(17, 30));

        assertEquals(PAST_DAY, day.getDate());
        assertEquals("01/05/26", day.getDateText());
        assertEquals("09:00  17:30", day.getTimes());
    }

    @Test
    public void dayOfEightHoursOrMoreHasReachedTheTarget() {
        Day day = dayOf(PAST_DAY.atTime(9, 0), PAST_DAY.atTime(17, 30));

        assertEquals("08h 30m", day.getTotal());
        assertTrue(day.getReachedTarget());
    }

    @Test
    public void dayOfExactlyEightHoursHasReachedTheTarget() {
        Day day = dayOf(PAST_DAY.atTime(9, 0), PAST_DAY.atTime(17, 0));

        assertEquals("08h 00m", day.getTotal());
        assertTrue(day.getReachedTarget());
    }

    @Test
    public void dayUnderEightHoursIsBelowTheTarget() {
        Day day = dayOf(PAST_DAY.atTime(9, 0), PAST_DAY.atTime(16, 59));

        assertEquals("07h 59m", day.getTotal());
        assertFalse(day.getReachedTarget());
    }

    @Test
    public void totalAddsUpEveryPairOfCheckIns() {
        Day day = dayOf(
                PAST_DAY.atTime(8, 0), PAST_DAY.atTime(12, 0),
                PAST_DAY.atTime(12, 30), PAST_DAY.atTime(17, 0));

        assertEquals("08h 30m", day.getTotal());
    }

    @Test
    public void pastDayWithAnUnpairedCheckInShowsMissingCheckIn() {
        Day day = dayOf(PAST_DAY.atTime(1, 0), PAST_DAY.atTime(12, 0), PAST_DAY.atTime(13, 0));

        assertEquals("Missing Check In", day.getTotal());
        assertTrue(day.isMissingACheckIn());
        // Eleven hours are there, but the day is not one to mark as done
        assertFalse(day.getReachedTarget());
    }

    // Today's last check-in is still open, so it counts up to now rather than being flagged
    @Test
    public void todayWithAnUnpairedCheckInShowsATotal() {
        Day day = dayOf(LocalDate.now().atStartOfDay());

        assertTrue(day.getTotal(), day.getTotal().matches("\\d\\dh \\d\\dm"));
        assertTrue(day.getSpoken().contains(" Total "));
    }

    @Test
    public void talkBackReadsTheDayAsOneSpelledOutSentence() {
        Day day = dayOf(PAST_DAY.atTime(9, 5), PAST_DAY.atTime(17, 30));

        assertEquals(
                "Monday, January 5, 2026. Total 8 hours 25 minutes. Times: 9:05 AM, 5:30 PM", day.getSpoken());
    }

    // "09:05" may be read as a number or as digits. In the form the device's language writes a
    // time of day in, a speech engine reads one. Between the time and AM or PM, that form has a
    // space that does not break, which an engine may not take for a space.
    @Test
    public void eachTimeIsSpokenAsATimeOfDayWithOrdinarySpaces() {
        String spoken = dayOf(PAST_DAY.atTime(0, 0), PAST_DAY.atTime(12, 0), PAST_DAY.atTime(23, 59)).getSpoken();

        assertTrue(spoken, spoken.endsWith("Times: 12:00 AM, 12:00 PM, 11:59 PM"));
        assertTrue(spoken, spoken.chars().allMatch(c -> c < 0x80));
    }

    @Test
    @Config(qualifiers = "de")
    public void theDateAndTheTimesAreSpokenInTheDevicesLanguage() {
        String spoken = dayOf(PAST_DAY.atTime(9, 5), PAST_DAY.atTime(17, 30)).getSpoken();

        assertTrue(spoken, spoken.startsWith("Montag, 5. Januar 2026. "));
        assertTrue(spoken, spoken.endsWith("Times: 09:05, 17:30"));
    }

    // TalkBack gets the sentence in one message, which holds half a megabyte at most. An
    // imported file can have 5,000 check-ins for a day.
    @Test
    public void theSentenceOfADayWithVeryManyCheckInsStaysSmallEnoughToSend() {
        final String most = dayOf(everyTenSeconds(5_000)).getSpoken();
        final Parcel parcel = Parcel.obtain();
        try {
            parcel.writeString(most);
            assertTrue(parcel.dataSize() + " bytes", parcel.dataSize() < 100_000);
        } finally {
            parcel.recycle();
        }
        // The times are all still in it
        assertEquals(5_000, most.split(", ").length - 2);
    }

    @Test
    public void onlyADayWithMoreCheckInsThanAnyoneMakesIsSpokenInTheShortForm() {
        final String usual = dayOf(everyTenSeconds(200)).getSpoken();
        final String tooMany = dayOf(everyTenSeconds(201)).getSpoken();

        assertTrue(usual.contains("Times: 8:00 AM, 8:00 AM, "));
        assertTrue(tooMany.contains("Times: 08:00, 08:00, "));
        assertFalse(tooMany.contains("AM"));
    }

    private static LocalDateTime[] everyTenSeconds(int count) {
        final LocalDateTime[] times = new LocalDateTime[count];
        for (int i = 0; i < count; i++) {
            times[i] = PAST_DAY.atTime(8, 0).plusSeconds(10L * i);
        }
        return times;
    }

    @Test
    public void talkBackSaysAPastDayIsMissingACheckIn() {
        Day day = dayOf(PAST_DAY.atTime(9, 0), PAST_DAY.atTime(12, 0), PAST_DAY.atTime(13, 0));

        assertEquals(
                "Monday, January 5, 2026. Missing check in. Times: 9:00 AM, 12:00 PM, 1:00 PM", day.getSpoken());
    }

    @Test
    public void spokenTotalUsesWordsAndDropsAZeroPart() {
        assertEquals("Total 8 hours.", spokenTotal(PAST_DAY.atTime(9, 0), PAST_DAY.atTime(17, 0)));
        assertEquals("Total 45 minutes.", spokenTotal(PAST_DAY.atTime(9, 0), PAST_DAY.atTime(9, 45)));
        assertEquals("Total 1 hour 1 minute.", spokenTotal(PAST_DAY.atTime(9, 0), PAST_DAY.atTime(10, 1)));
        assertEquals("Total 0 minutes.", spokenTotal(PAST_DAY.atTime(9, 0), PAST_DAY.atTime(9, 0, 30)));
    }

    private String spokenTotal(LocalDateTime in, LocalDateTime out) {
        String spoken = dayOf(in, out).getSpoken();
        return spoken.substring(spoken.indexOf("Total"), spoken.indexOf(" Times:"));
    }

    // The target is the user's, to the minute
    @Test
    public void theTargetIsTheOneGiven() {
        final LocalDateTime[] day = {PAST_DAY.atTime(9, 0), PAST_DAY.atTime(16, 36)};

        assertTrue(dayOf(Duration.ofMinutes(7 * 60 + 36), day).getReachedTarget());
        assertFalse(dayOf(Duration.ofMinutes(7 * 60 + 37), day).getReachedTarget());
        // A day that is missing a check-in has no total to reach any target with
        assertFalse(dayOf(Duration.ZERO, PAST_DAY.atTime(9, 0)).getReachedTarget());
    }

    // In the order of the phone's language, always with two digits each
    @Test
    @Config(sdk = {26, 36})
    public void theDateIsWrittenAsThePhonesLanguageHasIt() {
        for (String[] expected : new String[][] {
                {"en-rUS", "01/05/26"}, {"en-rGB", "05/01/26"}, {"de-rDE", "05.01.26"}, {"fr-rFR", "05/01/26"},
                {"ja-rJP", "26/01/05"}, {"ar-rEG", "05/01/26"}, {"iw-rIL", "05.01.26"}}) {
            RuntimeEnvironment.setQualifiers(expected[0]);
            assertEquals(expected[0], expected[1], dayOf(PAST_DAY.atTime(9, 0)).getDateText());
        }
    }

    private Day dayOf(LocalDateTime... checkIns) {
        return dayOf(Preferences.DEFAULT_DAILY_TARGET, checkIns);
    }

    private Day dayOf(Duration target, LocalDateTime... checkIns) {
        return Day.of(
                Arrays.stream(checkIns).map(checkIn -> checkIn.atZone(ZoneId.systemDefault())).collect(Collectors.toList()),
                target,
                context.getResources());
    }
}
