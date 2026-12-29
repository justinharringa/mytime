package com.harringa.mytime.ui;

import com.harringa.mytime.view.PhoneClock;
import android.provider.Settings;
import android.icu.text.BreakIterator;
import java.time.format.DateTimeFormatter;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.os.Parcel;

import androidx.test.core.app.ApplicationProvider;

import com.harringa.mytime.Preferences;

import com.harringa.mytime.testing.TimeZoneRule;
import org.junit.Rule;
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

    @Rule
    public final TimeZoneRule timeZone = new TimeZoneRule("America/New_York");

    private final Context context = ApplicationProvider.getApplicationContext();

    @Test
    public void showsTheDateAndTheDaysCheckInTimes() {
        final LocalDate day = LocalDate.now().minusDays(8);

        assertEquals(day, dayOf(day.atTime(9, 0)).getDate());
        assertEquals(
                day.format(DateTimeFormatter.ofPattern("EEE, MMM d", Locale.US)), dayOf(day.atTime(9, 0)).getDateText());
        assertEquals("Today", dayOf(LocalDate.now().atStartOfDay()).getDateText());
        // The other one with that date would be about as near
        final LocalDate longAgo = LocalDate.now().minusMonths(7);
        assertEquals(
                longAgo.format(DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US)),
                dayOf(longAgo.atTime(9, 0)).getDateText());
    }

    // AM or PM is there once where it is the same for both
    @Test
    @Config(sdk = {26, 36})
    public void eachCheckInIsShownWithTheOneThatItPairsUpWith() {
        assertEquals("9:00 AM – 5:30 PM", timesOf(PAST_DAY.atTime(9, 0), PAST_DAY.atTime(17, 30)));
        assertEquals("8:58 AM – 12:04 PM    12:41 – 5:22 PM", timesOf(
                PAST_DAY.atTime(8, 58), PAST_DAY.atTime(12, 4), PAST_DAY.atTime(12, 41), PAST_DAY.atTime(17, 22)));
        assertEquals("8:58 AM – 12:04 PM    12:41 PM", timesOf(
                PAST_DAY.atTime(8, 58), PAST_DAY.atTime(12, 4), PAST_DAY.atTime(12, 41)));
        // By the minute they are the same, and there are two of them all the same
        assertEquals("9:00 AM – 9:00 AM", timesOf(PAST_DAY.atTime(9, 0), PAST_DAY.atTime(9, 0, 30)));
    }

    @Test
    @Config(sdk = {26, 36})
    public void theTimesHave24HoursWhereThePhoneHas() {
        Settings.System.putString(context.getContentResolver(), Settings.System.TIME_12_24, "24");

        assertEquals("09:00 – 17:30    18:05", timesOf(
                PAST_DAY.atTime(9, 0), PAST_DAY.atTime(17, 30), PAST_DAY.atTime(18, 5)));
    }

    // The day before it is the one that it is under, and nobody needs to be told that 6 AM is after 10 PM
    @Test
    @Config(sdk = {26, 36})
    public void aShiftThroughMidnightIsADayLikeAnyOther() {
        final Day day = Day.of(
                List.of(PAST_DAY.atTime(22, 0).atZone(ZoneId.systemDefault()), PAST_DAY.plusDays(1).atTime(6, 0).atZone(ZoneId.systemDefault())),
                Preferences.DEFAULT_DAILY_TARGET, context.getResources(), new PhoneClock(context), false, PAST_DAY);
        assertEquals("10:00 PM – 6:00 AM", plain(day.getTimes()));
        assertEquals("8h 00m", day.getTotal());
        assertEquals(dayOf(PAST_DAY.atTime(9, 0)).getDateText(), day.getDateText());
        assertTrue(day.getReachedTarget());
    }

    // What is left of it can be on the next date alone, and is still of its day
    @Test
    public void theDateIsThatOfTheDayAlsoWhereNoTimeIsOnIt() {
        final Day day = Day.of(
                List.of(PAST_DAY.plusDays(1).atTime(2, 0).atZone(ZoneId.systemDefault()), PAST_DAY.plusDays(1).atTime(6, 0).atZone(ZoneId.systemDefault())),
                Preferences.DEFAULT_DAILY_TARGET, context.getResources(), new PhoneClock(context), false, PAST_DAY);
        assertEquals(dayOf(PAST_DAY.atTime(9, 0)).getDateText(), day.getDateText());
    }

    // A line ends between two of them, and not between a time and its PM or after the dash
    @Test
    public void aLineCanOnlyEndBetweenTwoPairs() {
        final String times = dayOf(
                PAST_DAY.atTime(8, 0), PAST_DAY.atTime(12, 0), PAST_DAY.atTime(13, 0), PAST_DAY.atTime(17, 0)).getTimes();

        // Android's own, which is what a text on the screen is cut into lines with
        final BreakIterator lines = BreakIterator.getLineInstance(Locale.US);
        lines.setText(times);
        assertEquals(times.indexOf("1:00"), lines.next());
        assertEquals(times.length(), lines.next());
    }

    // Today's last one is still going on. One that is set for later has not begun.
    @Test
    public void theOpenCheckInOfTodayIsUntilNow() {
        final LocalDate today = LocalDate.now();

        assertEquals("12:00 AM – now", timesOf(today.atStartOfDay()));
        final String spoken = dayOf(today.atStartOfDay()).getSpoken();
        assertTrue(spoken, spoken.endsWith("Times: 12:00 AM until now"));
        // With its zone: in the night that the clocks go back, a local time can be an hour ago
        final Day later = Day.of(List.of(ZonedDateTime.now().plusMinutes(2)), Preferences.DEFAULT_DAILY_TARGET,
                context.getResources(), new PhoneClock(context));
        assertFalse(later.getTimes(), later.getTimes().contains("now"));
        assertFalse(later.getSpoken(), later.getSpoken().contains("now"));
    }

    // Welsh has nothing but a space between the two, in what the system makes of them
    @Test
    @Config(qualifiers = "cy-rGB", sdk = {26, 36})
    public void thereIsADashBetweenTheTwoInEveryLanguage() {
        for (int from = 0; from < 24; from += 3) {
            final String times = timesOf(PAST_DAY.atTime(from, 15), PAST_DAY.atTime(from + 2, 48));
            // By itself between the two in some versions of Android
            assertTrue(times, times.contains("–"));
        }
    }

    // Red is for a day that did not get there. Today still can.
    @Test
    public void onlyADayBeforeTodayIsOver() {
        assertTrue(dayOf(LocalDate.now().minusDays(1).atTime(9, 0)).isOver());
        assertFalse(dayOf(LocalDate.now().atStartOfDay()).isOver());
    }

    @Test
    public void dayOfEightHoursOrMoreHasReachedTheTarget() {
        Day day = dayOf(PAST_DAY.atTime(9, 0), PAST_DAY.atTime(17, 30));

        assertEquals("8h 30m", day.getTotal());
        assertTrue(day.getReachedTarget());
    }

    @Test
    public void dayOfExactlyEightHoursHasReachedTheTarget() {
        Day day = dayOf(PAST_DAY.atTime(9, 0), PAST_DAY.atTime(17, 0));

        assertEquals("8h 00m", day.getTotal());
        assertTrue(day.getReachedTarget());
    }

    @Test
    public void dayUnderEightHoursIsBelowTheTarget() {
        Day day = dayOf(PAST_DAY.atTime(9, 0), PAST_DAY.atTime(16, 59));

        assertEquals("7h 59m", day.getTotal());
        assertFalse(day.getReachedTarget());
    }

    @Test
    public void totalAddsUpEveryPairOfCheckIns() {
        Day day = dayOf(
                PAST_DAY.atTime(8, 0), PAST_DAY.atTime(12, 0),
                PAST_DAY.atTime(12, 30), PAST_DAY.atTime(17, 0));

        assertEquals("8h 30m", day.getTotal());
    }

    @Test
    public void pastDayWithAnUnpairedCheckInShowsMissingCheckIn() {
        Day day = dayOf(PAST_DAY.atTime(1, 0), PAST_DAY.atTime(12, 0), PAST_DAY.atTime(13, 0));

        assertEquals("Missing a time", day.getTotal());
        assertTrue(day.isMissingACheckIn());
        // Eleven hours are there, but the day is not one to mark as done
        assertFalse(day.getReachedTarget());
    }

    // Today's last check-in is still open, so it counts up to now rather than being flagged
    @Test
    public void todayWithAnUnpairedCheckInShowsATotal() {
        Day day = dayOf(LocalDate.now().atStartOfDay());

        assertTrue(day.getTotal(), day.getTotal().matches("\\d+h \\d\\dm"));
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
                "Monday, January 5, 2026. Missing a time. Times: 9:00 AM, 12:00 PM, 1:00 PM", day.getSpoken());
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

    // Robolectric's Android 8 has the formats of American English only
    @Test
    @Config(sdk = 36)
    public void theDateIsWrittenAsThePhonesLanguageHasIt() {
        final LocalDate day = LocalDate.now().minusMonths(7).withDayOfMonth(5);
        for (String[] expected : new String[][] {
                {"en-rGB", "d MMM yyyy"}, {"de-rDE", "d. MMM yyyy"}, {"ja-rJP", "yyyy年M月d日"}}) {
            RuntimeEnvironment.setQualifiers(expected[0]);
            final Locale locale = Locale.forLanguageTag(expected[0].replace("-r", "-"));
            assertEquals(
                    expected[0],
                    day.format(DateTimeFormatter.ofPattern(expected[1], locale)),
                    dayOf(day.atTime(9, 0)).getDateText());
        }
    }

    // ---- Elsewhere ----

    // The heading above the day says which zone that is, and TalkBack can get to the day without it
    @Test
    public void aDayElsewhereHasItsTimesOfThereAndTalkBackSaysWhereThatIs() {
        final Day day = dayOf(
                List.of(at("2026-01-06T09:00", "Asia/Tokyo"), at("2026-01-06T17:30", "Asia/Tokyo")), false);
        assertEquals("9:00 AM – 5:30 PM", plain(day.getTimes()));
        assertEquals("8h 30m", day.getTotal());
        assertEquals(LocalDate.of(2026, 1, 6), day.getDate());
        assertEquals(
                "Tuesday, January 6, 2026. Total 8 hours 30 minutes. Times in Japan Time: 9:00 AM, 5:30 PM",
                day.getSpoken());
        assertEquals(
                "Tuesday, January 6, 2026. Missing a time. Times in Pacific Time: 9:00 AM",
                dayOf(List.of(at("2026-01-06T09:00", "America/Los_Angeles")), false).getSpoken());
    }

    @Test
    public void theDayOfAFlightNamesTheZonesItself() {
        final Day day = dayOf(
                List.of(
                        at("2026-01-06T06:00", "America/Los_Angeles"), at("2026-01-06T07:00", "America/Los_Angeles"),
                        at("2026-01-06T08:00", "America/Los_Angeles"), at("2026-01-06T18:30", "America/New_York")),
                false);
        assertEquals("6:00 – 7:00 AM PT    8:00 AM PT – 6:30 PM ET", plain(day.getTimes()));
        assertEquals("8h 30m", day.getTotal());
        assertEquals(
                "Tuesday, January 6, 2026. Total 8 hours 30 minutes. Times: 6:00 AM PT, 7:00 AM PT, 8:00 AM PT, 6:30 PM ET",
                day.getSpoken());
    }

    // In New York and Toronto the clocks are the same all year
    @Test
    public void aZoneWithTheSameClockIsNotNamed() {
        final Day day = dayOf(
                List.of(at("2026-01-06T09:00", "America/Toronto"), at("2026-01-06T17:00", "America/New_York")), false);
        assertEquals("9:00 AM – 5:00 PM", plain(day.getTimes()));
        assertEquals("Tuesday, January 6, 2026. Total 8 hours. Times: 9:00 AM, 5:00 PM", day.getSpoken());
    }

    // Still checked in after a flight: also where it is another day now. The total goes up to now.
    @Test
    public void theDayThatIsStillOpenAfterAFlightGoesOnToNow() {
        final ZonedDateTime in = ZonedDateTime.now(ZoneId.of("Asia/Tokyo")).truncatedTo(ChronoUnit.MINUTES).minusHours(14);
        final Day day = dayOf(List.of(in), true);
        assertTrue(day.getTimes(), plain(day.getTimes()).endsWith("M Japan Time – now"));
        // The minute may turn while the test is at it
        assertTrue(day.getTotal(), day.getTotal().matches("14h 0[01]m"));
        assertFalse(day.isOver());
        assertFalse(day.isMissingACheckIn());
        assertTrue(day.getSpoken(), day.getSpoken().endsWith("M Japan Time until now"));
    }

    // Letters where people use them, and else the country or the city. The same in summer and winter.
    @Test
    @Config(sdk = {26, 36})
    public void aZoneIsCalledWhatPeopleCallIt() {
        final PhoneClock clock = new PhoneClock(context);
        for (String[] zone : new String[][] {
                {"America/Los_Angeles", "PT", "Pacific Time"},
                {"America/Phoenix", "MST", "Mountain Standard Time"},
                {"Asia/Tokyo", "Japan Time", "Japan Time"},
                {"Europe/London", "United Kingdom Time", "United Kingdom Time"},
                {"America/Argentina/Buenos_Aires", "Buenos Aires Time", "Buenos Aires Time"},
                {"+05:30", "GMT+5:30", "GMT+05:30"}}) {
            for (String day : List.of("2026-01-06T09:00", "2026-07-06T09:00")) {
                final ZonedDateTime moment = at(day, zone[0]);
                assertEquals(zone[1], clock.zoneInShort(moment));
                assertEquals(zone[2], clock.zoneInFull(moment));
                assertEquals("9:00 AM " + zone[1], plain(clock.timeThere(moment, ZoneId.of("Pacific/Apia"))));
            }
        }
        assertEquals("9:00 AM", plain(clock.timeThere(at("2026-01-06T09:00", "America/Toronto"), ZoneId.of("America/New_York"))));
    }

    // Japanese has no spaces to tell a name from an abbreviation by, and names Los Angeles in both
    @Test
    @Config(sdk = {26, 36}, qualifiers = "ja-rJP")
    public void aZoneHasOneNameInALanguageWithoutSpaces() {
        final PhoneClock clock = new PhoneClock(context);
        final ZonedDateTime moment = at("2026-01-06T09:00", "America/Los_Angeles");
        assertEquals(clock.zoneInShort(moment), clock.zoneInFull(moment));
        assertTrue(clock.zoneInFull(moment), clock.zoneInFull(moment).contains("ロサンゼルス"));
    }

    private Day dayOf(List<ZonedDateTime> checkIns, boolean isOpen) {
        return Day.of(checkIns, Preferences.DEFAULT_DAILY_TARGET, context.getResources(), new PhoneClock(context), isOpen);
    }

    private static ZonedDateTime at(String dateTime, String zone) {
        return LocalDateTime.parse(dateTime).atZone(ZoneId.of(zone));
    }

    private static String plain(String text) {
        return text.replaceAll("[\u00a0\u202f\u2009]", " ").replace("\u2060", "");
    }

    private String timesOf(LocalDateTime... checkIns) {
        return plain(dayOf(checkIns).getTimes());
    }

    private Day dayOf(LocalDateTime... checkIns) {
        return dayOf(Preferences.DEFAULT_DAILY_TARGET, checkIns);
    }

    private Day dayOf(Duration target, LocalDateTime... checkIns) {
        return Day.of(
                Arrays.stream(checkIns).map(checkIn -> checkIn.atZone(ZoneId.systemDefault())).collect(Collectors.toList()),
                target,
                context.getResources(),
                new PhoneClock(context));
    }
}
