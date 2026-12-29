package com.harringa.mytime;

import static com.harringa.mytime.testing.DaySheetOnScreenKt.daySheet;
import static com.harringa.mytime.testing.DaySheetOnScreenKt.openDay;
import static com.harringa.mytime.testing.DatePickerDialogKt.pickDay;
import static com.harringa.mytime.testing.TimePickerDialogKt.pickTime;
import static com.harringa.mytime.testing.Waits.waitUntil;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.content.Intent;
import android.os.Looper;

import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;

import com.harringa.mytime.repository.CheckIn;
import com.harringa.mytime.repository.CheckInContentProvider;
import com.harringa.mytime.testing.CheckIns;
import com.harringa.mytime.testing.DaySheetOnScreen;
import com.harringa.mytime.testing.Message;
import com.harringa.mytime.testing.Node;
import com.harringa.mytime.testing.ResetCheckInContentProviderRule;
import com.harringa.mytime.testing.Screen;
import com.harringa.mytime.testing.TimeZoneRule;
import com.harringa.mytime.ui.TestTags;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

/** The list and the bar for someone who has been in another time zone. The phone is in New York. */
@RunWith(RobolectricTestRunner.class)
@Config(qualifiers = PickerScreens.PHONE)
public class MyTimeMainActivityTimeZoneTest {

    private static final String LOS_ANGELES = "America/Los_Angeles";
    private static final String NEW_YORK = "America/New_York";
    private static final String TOKYO = "Asia/Tokyo";

    @Rule
    public final ResetCheckInContentProviderRule resetProvider = new ResetCheckInContentProviderRule();

    @Rule
    public final Screen screen = new Screen();

    @Rule
    public final TimeZoneRule clock = new TimeZoneRule(NEW_YORK);

    private CheckInContentProvider provider;

    // Everything is of days that are over everywhere
    private LocalDate last;

    @Before
    public void findTheDay() {
        provider = CheckInContentProvider.getInstance(ApplicationProvider.getApplicationContext());
        last = LocalDate.now().minusDays(3);
    }

    @Test
    public void whoStaysInOneZoneSeesNoneNamed() {
        saveDays(last, 3, NEW_YORK);
        try (ActivityScenario<MyTimeMainActivity> scenario = launch(3)) {
            assertEquals(List.of(), screen.headings());
            assertEquals(List.of(), screen.allTagged(TestTags.ZONE_ON_TOP));
        }
    }

    @Test
    public void theDaysOfATripAreUnderTheNameOfTheirZone() {
        saveDays(last, 1, NEW_YORK);
        final LocalDate flight = last.minusDays(1);
        save(flight.atTime(8, 0).atZone(ZoneId.of(LOS_ANGELES)));
        save(flight.atTime(18, 30).atZone(ZoneId.of(NEW_YORK)));
        saveDays(last.minusDays(2), 2, LOS_ANGELES);
        saveDays(last.minusDays(4), 1, NEW_YORK);
        try (ActivityScenario<MyTimeMainActivity> scenario = launch(5)) {
            final List<Node> headings = screen.allTagged(TestTags.ZONE);
            assertEquals(List.of("Pacific Time", "Eastern Time"), headings.stream().map(Node::text).collect(Collectors.toList()));
            assertEquals(2, screen.headings().size());
            assertTrue(headings.get(0).isHeading());

            // Right above the first of its days, and none above the flight
            assertEquals(row(last.minusDays(2)).bounds()[1], headings.get(0).bounds()[3]);
            assertEquals(row(flight).bounds()[3], headings.get(0).bounds()[1]);
            assertEquals(row(last.minusDays(4)).bounds()[1], headings.get(1).bounds()[3]);
            assertEquals(row(last).bounds()[3], row(flight).bounds()[1]);

            assertEquals("8:00 AM PT – 6:30 PM ET", times(flight));
            assertEquals("7h 30m", row(flight).tagged(TestTags.DAY_TOTAL).get(0).text());
            assertEquals("9:00 AM – 5:00 PM", times(last.minusDays(2)));
            assertTrue(row(last.minusDays(2)).contentDescription().endsWith("Times in Pacific Time: 9:00 AM, 5:00 PM"));
            // Nothing is on top of the list while it is at its start
            assertEquals(List.of(), screen.allTagged(TestTags.ZONE_ON_TOP));
        }
    }

    @Test
    public void theNameStaysAtTheTopUntilTheNextOnePushesItOut() {
        saveDays(last, 15, LOS_ANGELES);
        saveDays(last.minusDays(15), 25, NEW_YORK);
        try (ActivityScenario<MyTimeMainActivity> scenario = launch(1)) {
            final Node list = screen.tagged(TestTags.CHECK_IN_LIST);
            final int height = screen.tagged(TestTags.ZONE).height();

            list.scrollToRow(5, 0);
            assertEquals("Pacific Time", onTop().text());
            assertEquals(list.bounds()[1], onTop().bounds()[1]);
            assertEquals(height, onTop().height());
            assertTrue(onTop().isHiddenFromTalkBack());

            // Half of it is out of the way for the next one
            list.scrollToRow(15, -height / 2);
            assertEquals("Pacific Time", onTop().text());
            assertEquals(list.bounds()[1] + height / 2, screen.tagged(TestTags.ZONE).top());
            assertEquals(screen.tagged(TestTags.ZONE).top(), onTop().top() + height);

            // That has its own place, and then stays too
            list.scrollToRow(15, 0);
            assertEquals(List.of(), screen.allTagged(TestTags.ZONE_ON_TOP));
            assertEquals("Eastern Time", screen.tagged(TestTags.ZONE).text());
            list.scrollDownBy(10);
            assertEquals("Eastern Time", onTop().text());
        }
    }

    // Where a long name takes two lines, the one that stays at the top is still one
    @Test
    @Config(sdk = 36, qualifiers = PickerScreens.SMALL)
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void aLongNameIsNotCutOffWithLargeText() {
        RuntimeEnvironment.setFontScale(2f);
        saveDays(last, 10, "America/Phoenix");
        try (ActivityScenario<MyTimeMainActivity> scenario = launch(1)) {
            final Node heading = screen.tagged(TestTags.ZONE);
            assertEquals("Mountain Standard Time", heading.text());
            assertEquals(2, heading.lines());
            assertFalse(heading.isCutOff());

            final Node list = screen.tagged(TestTags.CHECK_IN_LIST);
            list.scrollToRow(3, 0);
            assertEquals(1, onTop().lines());
            assertEquals(list.bounds()[1], onTop().bounds()[1]);
        }
    }

    // The name says nothing of the day that is under it, and must not do what a tap there does
    @Test
    public void aTapOnTheNameAtTheTopIsNotOneOnTheDayUnderIt() {
        for (int day = 0; day < 20; day++) {
            save(last.minusDays(day).atTime(9, 0).atZone(ZoneId.of(LOS_ANGELES)));
        }
        try (ActivityScenario<MyTimeMainActivity> scenario = launch(1)) {
            final Node list = screen.tagged(TestTags.CHECK_IN_LIST);
            list.scrollToRow(5, 0);
            final int height = onTop().height();

            list.clickAt(100, height / 2f);
            assertNull(daySheet(screen));
            assertNull(screen.latestMessage());

            // The list still scrolls by it
            final int scrolled = list.scrolledBy();
            list.dragDownFrom(100, height / 2f, 200);
            assertTrue(list.scrolledBy() < scrolled);
            assertNull(daySheet(screen));

            list.scrollToRow(5, 0);
            list.clickAt(100, height + 5);
            assertTrue(daySheet(screen).isShowing());
        }
    }

    // The day that the keys are on is all in view, and not half under the name
    @Test
    public void theKeysNeverGoToADayThatIsUnderTheName() {
        saveDays(last, 30, LOS_ANGELES);
        screen.isUsedWithAKeyboard();
        try (ActivityScenario<MyTimeMainActivity> scenario = launch(1)) {
            final Node list = screen.tagged(TestTags.CHECK_IN_LIST);
            final int rowHeight = screen.allTagged(TestTags.DAY).get(0).height();
            list.focus();
            for (int press = 0; press < 20; press++) {
                list.press("Down");
            }
            assertEquals(listed(last.minusDays(20)), screen.chosenDays().get(0));
            for (int day = 19; day >= 0; day--) {
                list.press("Up");
                assertEquals(List.of(listed(last.minusDays(day))), screen.chosenDays());
                final Node chosen = row(last.minusDays(day));
                assertEquals(rowHeight, chosen.bounds()[3] - chosen.bounds()[1]);
                final List<Node> onTop = screen.allTagged(TestTags.ZONE_ON_TOP);
                final int coveredTo = onTop.isEmpty() ? list.bounds()[1] : onTop.get(0).bounds()[3];
                assertTrue(day + ": " + chosen.bounds()[1] + " is under " + coveredTo, chosen.bounds()[1] >= coveredTo);
            }
            // At the first day its name has its own place again
            assertEquals(0, list.scrolledBy());

            // A page: the day that was cut off by the name is whole now
            for (String key : List.of("PageDown", "PageDown", "PageUp")) {
                list.press(key);
                final Node chosen = screen.row(screen.chosenDays().get(0));
                assertEquals(key, rowHeight, chosen.bounds()[3] - chosen.bounds()[1]);
                assertTrue(key, chosen.bounds()[1] >= onTop().bounds()[3]);
            }
        }
    }

    // The first day of a zone holds the name itself, and is under the one on top once it is scrolled that far
    @Test
    public void theKeysDoNotStayOnTheFirstDayOnceTheNameIsAllThatIsThere() {
        saveDays(last, 30, LOS_ANGELES);
        screen.isUsedWithAKeyboard();
        try (ActivityScenario<MyTimeMainActivity> scenario = launch(1)) {
            final Node list = screen.tagged(TestTags.CHECK_IN_LIST);
            final int rowHeight = screen.allTagged(TestTags.DAY).get(0).height();
            final int height = screen.tagged(TestTags.ZONE).height();
            list.focus();
            assertEquals(List.of(listed(last)), screen.chosenDays());

            list.scrollDownBy(rowHeight + height / 2);

            assertEquals(List.of(listed(last.minusDays(2))), screen.chosenDays());
        }
    }

    // It has just landed, and the clock shows another time and perhaps another day
    @Test
    public void whoIsCheckedInSinceBeforeTheFlightChecksOutOfThatDay() {
        final ZonedDateTime in = ZonedDateTime.now(ZoneId.of(TOKYO)).withSecond(0).withNano(0).minusHours(11);
        save(in);
        try (ActivityScenario<MyTimeMainActivity> scenario = launch(1)) {
            assertEquals("Check Out", screen.checkInAction());
            assertTrue(screen.status(), screen.status().startsWith("Checked in since "));
            assertTrue(screen.status(), screen.status().endsWith("M Japan Time"));
            final Node row = screen.allTagged(TestTags.DAY).get(0);
            assertTrue(plain(row.tagged(TestTags.DAY_TIMES).get(0).text()).endsWith("M Japan Time – now"));
            assertIsAboutElevenHours(row);
            assertEquals(List.of(), screen.headings());

            screen.checkInButton().click();
            waitUntil("the check-out", () -> provider.getAll().size() == 2 && screen.isReadyForTheNext());

            assertEquals(
                    "Checked out at " + provider.getAll().get(0).format(DateTimeFormatter.ofPattern("h:mm a", Locale.US)),
                    screen.status());
            assertEquals(1, screen.rowCount());
            assertIsAboutElevenHours(screen.allTagged(TestTags.DAY).get(0));
        }
        assertEquals(ZoneId.systemDefault().getId(), CheckIns.allOf(provider).get(0).getZone());
    }

    // Only the time is picked, and the day that it falls on was spent elsewhere
    @Test
    public void aTimeThatFallsOnADayElsewhereIsOnTheClockOfThere() {
        clock.moveToWhereItIs(LocalTime.of(1, 0));
        // Behind the phone by more than five hours, so a time of yesterday morning has been there
        final ZonedDateTime now = ZonedDateTime.now();
        final LocalDate yesterday = now.toLocalDate().minusDays(1);
        final String there = ZoneId.ofOffset("GMT", ZoneOffset.ofHours(now.getOffset().getTotalSeconds() / 3600 - 6)).getId();
        save(yesterday.atTime(1, 0).atZone(ZoneId.of(there)));
        try (ActivityScenario<MyTimeMainActivity> scenario = launch(1)) {
            pickTime(screen, 15, 0);
            assertTrue(screen.checkInWhen(), screen.checkInWhen().contains(", 3:00 PM GMT"));
        }
    }

    // It is set for a day in New York, and is still for that when the phone is in Los Angeles
    @Test
    public void aTimeThatIsSetForAnotherDayStaysOneOfThereWhenThePhoneMoves() {
        saveDays(last, 1, NEW_YORK);
        try (ActivityScenario<MyTimeMainActivity> scenario = launch(1)) {
            pickTime(screen, 17, 30);
            pickDay(screen, last);
            assertTrue(screen.checkInWhen(), screen.checkInWhen().endsWith(", 5:30 PM"));

            clock.moveTo(LOS_ANGELES);
            ApplicationProvider.getApplicationContext().sendBroadcast(new Intent(Intent.ACTION_TIMEZONE_CHANGED));

            waitUntil("the zone", () -> screen.checkInWhen().endsWith(", 5:30 PM ET"));
        }
    }

    // The check-in is from before the app saved zones. What is saved now is made here, whichever day it is of.
    @Test
    public void aCheckOutOfTheNightHasAZoneAlsoWhereItsCheckInHasNone() {
        clock.moveToWhereItIs(LocalTime.of(1, 0));
        final LocalDate today = LocalDate.now();
        provider.saveCheckIns(CheckIns.withoutZone(
                List.of(today.minusDays(1).atTime(20, 0).atZone(ZoneId.systemDefault()).toInstant())));
        try (ActivityScenario<MyTimeMainActivity> scenario = launch(1)) {
            screen.button("Check in instead").click();
            waitUntil("the check-in", () -> provider.getAll().size() == 2);
            assertEquals(ZoneId.systemDefault().getId(), CheckIns.allOf(provider).get(0).getZone());
            waitUntil("the message", () -> screen.isReadyForTheNext());
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1));
            screen.settle();
            screen.button("Undo").click();
            waitUntil("the undo", () -> provider.getAll().size() == 1 && screen.isReadyForTheNext());
            assertEquals("Check Out", screen.checkInAction());
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1));
            screen.settle();
            screen.checkInButton().click();
            waitUntil("the check-out", () -> provider.getAll().size() == 2);
        }
        final List<CheckIn> saved = CheckIns.allOf(provider);
        assertEquals(ZoneId.systemDefault().getId(), saved.get(0).getZone());
        assertEquals(today.minusDays(1), saved.get(0).getDay());
        assertNull(saved.get(1).getZone());
    }

    // A day that was spent there and is picked in the calendar, for a time to add
    @Test
    public void aDayThatIsPickedIsOnTheClockOfWhereItWasSpent() {
        saveDays(last, 1, TOKYO);
        try (ActivityScenario<MyTimeMainActivity> scenario = launch(1)) {
            pickTime(screen, 17, 30);
            pickDay(screen, last);
            assertTrue(screen.checkInWhen(), screen.checkInWhen().endsWith(", 5:30 PM Japan Time"));
            assertTrue(screen.button("Time").contentDescription(), screen.button("Time").contentDescription().endsWith(" Japan Time"));
            pickDay(screen, last.minusDays(1));
            assertTrue(screen.checkInWhen(), screen.checkInWhen().endsWith(", 5:30 PM"));
        }
    }

    // The day has a time of each place. Each is told with the one it is of.
    @Test
    public void theTimesOfADayWithAFlightAreNamedWithTheirZones() {
        save(last.atTime(8, 0).atZone(ZoneId.of(LOS_ANGELES)));
        save(last.atTime(18, 30).atZone(ZoneId.of(NEW_YORK)));
        try (ActivityScenario<MyTimeMainActivity> scenario = launch(1)) {
            final DaySheetOnScreen sheet = openDay(screen, last.format(DateTimeFormatter.ofPattern("MM/dd/yy")));
            assertEquals(List.of("In, 8:00 AM PT", "Out, 6:30 PM ET"), sheet.times());
            assertEquals(List.of("Delete 8:00 AM PT", "Delete 6:30 PM ET"), sheet.icons());
        }
    }

    private ActivityScenario<MyTimeMainActivity> launch(int atLeast) {
        final ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class);
        waitUntil("the list", () -> screen.rowCount() >= atLeast);
        return scenario;
    }

    // Nine to five
    private void saveDays(LocalDate newest, int days, String zone) {
        final List<CheckIn> checkIns = new ArrayList<>();
        for (int day = 0; day < days; day++) {
            final ZonedDateTime in = newest.minusDays(day).atTime(9, 0).atZone(ZoneId.of(zone));
            checkIns.add(new CheckIn(in.toInstant(), zone));
            checkIns.add(new CheckIn(in.plus(Duration.ofHours(8)).toInstant(), zone));
        }
        assertEquals(checkIns.size(), provider.saveCheckIns(checkIns));
    }

    private void save(ZonedDateTime moment) {
        assertEquals(1, provider.saveCheckIns(List.of(new CheckIn(moment.toInstant(), moment.getZone().getId()))));
    }

    // The minute may turn while the test is at it
    private static void assertIsAboutElevenHours(Node row) {
        final String total = row.tagged(TestTags.DAY_TOTAL).get(0).text();
        assertTrue(total, total.matches("11h 0[0-2]m"));
    }

    private Node onTop() {
        return screen.tagged(TestTags.ZONE_ON_TOP);
    }

    private Node row(LocalDate day) {
        return screen.row(listed(day));
    }

    private String times(LocalDate day) {
        return plain(row(day).tagged(TestTags.DAY_TIMES).get(0).text());
    }

    private static String listed(LocalDate day) {
        return day.format(DateTimeFormatter.ofPattern("MM/dd/yy"));
    }

    private static String plain(String text) {
        return text.replaceAll("[\u00a0\u202f\u2009]", " ").replace("\u2060", "");
    }
}
