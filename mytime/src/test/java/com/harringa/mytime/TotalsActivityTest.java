package com.harringa.mytime;

import static com.harringa.mytime.testing.DaySheetOnScreenKt.daySheet;
import static com.harringa.mytime.testing.DaySheetOnScreenKt.openDay;
import static com.harringa.mytime.testing.TimePickerDialogKt.letADoubleTapPass;
import static com.harringa.mytime.testing.Waits.waitUntil;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.Intent;
import android.os.SystemClock;

import androidx.lifecycle.Lifecycle;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;

import com.harringa.mytime.repository.CheckInContentProvider;
import com.harringa.mytime.testing.CheckIns;
import com.harringa.mytime.testing.Databases;
import com.harringa.mytime.testing.HomeScreen;
import com.harringa.mytime.testing.DaySheetOnScreen;
import com.harringa.mytime.testing.Node;
import com.harringa.mytime.testing.ResetCheckInContentProviderRule;
import com.harringa.mytime.testing.Screen;
import com.harringa.mytime.testing.Themes;
import com.harringa.mytime.testing.TimeZoneRule;
import com.harringa.mytime.transfer.TransferOutcome;
import com.harringa.mytime.transfer.TransferOutcomes;
import com.harringa.mytime.ui.TestTags;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.stream.Collectors;

/** The total of this week in the top bar, and the screen with all of them. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {26, 36}, qualifiers = PickerScreens.PHONE)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class TotalsActivityTest {

    @Rule
    public final ResetCheckInContentProviderRule resetProvider = new ResetCheckInContentProviderRule();

    @Rule
    public final Screen screen = new Screen();

    @Rule
    public final TimeZoneRule clock = new TimeZoneRule("UTC");

    private final Application application = ApplicationProvider.getApplicationContext();
    private CheckInContentProvider provider;
    private LocalDate today;

    @Before
    public void setTheClock() {
        clock.moveToWhereItIs(LocalTime.of(12, 0));
        provider = CheckInContentProvider.getInstance(application);
        today = LocalDate.now();
    }

    // ---- In the top bar ----

    @Test
    public void theMainScreenHasTheTotalOfThisWeek() {
        save(today, 9, 11);
        // Of another week, whichever day this is
        save(today.minusDays(7), 9, 17);
        try (ActivityScenario<MyTimeMainActivity> scenario = launchMain()) {
            final Node week = screen.tagged(TestTags.WEEK_TOTAL);
            assertEquals("This week 2h 00m", week.texts().get(0).text());
            assertEquals("My Time", screen.tagged(TestTags.SCREEN_TITLE).text());

            week.click();

            assertOpened();
        }
    }

    @Test
    public void theMenuHasThemToo() {
        save(today, 9, 11);
        try (ActivityScenario<MyTimeMainActivity> scenario = launchMain()) {
            screen.chooseFromMenu("Totals");

            assertOpened();
        }
    }

    @Test
    public void talkBackReadsTheTotalInWordsAndWhatATapDoes() {
        save(today, 9, 11);
        try (ActivityScenario<MyTimeMainActivity> scenario = launchMain()) {
            final Node week = screen.tagged(TestTags.WEEK_TOTAL);
            assertEquals("This week 2 hours", week.texts().get(0).contentDescription());

            week.accessibilityClick();

            assertOpened();
        }
    }

    @Test
    public void theTotalIsNotThereBeforeTheFirstCheckInAndFollowsIt() {
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitUntil("the empty list", () -> !screen.allTagged(TestTags.NO_CHECK_INS).isEmpty());
            assertEquals(List.of(), screen.allTagged(TestTags.WEEK_TOTAL));

            screen.checkInButton().click();
            waitUntil("the check-in", () -> screen.rowCount() == 1);

            assertEquals("This week 0h 00m", screen.tagged(TestTags.WEEK_TOTAL).texts().get(0).text());
        }
    }

    @Test
    public void theTotalSaysThatADayIsNotInIt() {
        // One where yesterday is of this week
        RuntimeEnvironment.setQualifiers(today.getDayOfWeek() == DayOfWeek.SUNDAY ? "+en-rGB" : "+en-rUS");
        save(today, 9, 11);
        save(today.minusDays(1), 9);
        for (float text : new float[] {1f, 2f}) {
            RuntimeEnvironment.setQualifiers("+" + PickerScreens.SMALL);
            RuntimeEnvironment.setFontScale(text);
            try (ActivityScenario<MyTimeMainActivity> scenario = launchMain()) {
                final Node week = screen.tagged(TestTags.WEEK_TOTAL).texts().get(0);
                assertEquals("This week 2h 00m", week.text());
                assertEquals(
                        "This week 2 hours. 1 day is missing a time and is not counted", week.contentDescription());
                assertFalse(week.isCutOff());
                // The sign is before it
                assertTrue(week.bounds()[0] - screen.tagged(TestTags.WEEK_TOTAL).bounds()[0] > 50);
            }
        }
    }

    // One Save there can change several times
    @Test
    public void theTotalFollowsWhatIsSavedAndUndoneInTheSheetOfADay() {
        save(today, 6, 8);
        try (ActivityScenario<MyTimeMainActivity> scenario = launchMain()) {
            DaySheetOnScreen sheet = open(today);
            sheet.addABreak(6, 30, 7, 0);
            sheet.tapTime("Out, 8:00 AM");
            sheet.pick(9, 0);
            assertEquals("This week 2h 00m", week());
            sheet.tap("Save");
            waitUntil("the changes", () -> week().equals("This week 2h 30m"));

            // Or it may be the second tap on Save, where the database took longer than that
            letADoubleTapPass();
            daySheet(screen).tap("Undo");
            waitUntil("the undo", () -> week().equals("This week 2h 00m"));
        }
    }

    @Test
    public void theSecondTapOfADoubleTapThatClosesTheSheetOpensNothing() {
        save(today, 9, 11);
        try (ActivityScenario<MyTimeMainActivity> scenario = launchMain()) {
            open(today);
            screen.icon("Close").click();
            // It slides away first, and has the taps until it is gone
            waitUntil("the sheet to close", () -> daySheet(screen) == null);
            screen.tagged(TestTags.WEEK_TOTAL).click();
            assertNull(shadowOf(application).getNextStartedActivity());

            letADoubleTapPass();
            screen.tagged(TestTags.WEEK_TOTAL).click();
            assertOpened();
        }
    }

    // Or it would be saved, and not be in them
    @Test
    public void aTapRightAfterTheOneThatOpensTheTotalsSavesNothing() {
        save(today, 9, 11);
        try (ActivityScenario<MyTimeMainActivity> scenario = launchMain()) {
            final long tapped = SystemClock.uptimeMillis();
            screen.tagged(TestTags.WEEK_TOTAL).click();
            screen.checkInButton().getsATapMadeAt(tapped + 50, tapped + 90);
            letADoubleTapPass();
            screen.settle();

            assertOpened();
            assertEquals(2, provider.getAll().size());
        }
    }

    // With no room for both, the name of the app gives way. Nothing is ever cut off.
    @Test
    @Config(sdk = 36)
    public void theTotalIsWholeWhateverTheRoom() {
        save(today, 9, 11);
        for (String size : List.of(PickerScreens.PHONE, PickerScreens.SMALL, PickerScreens.LOW)) {
            for (float text : new float[] {1f, 1.3f, 2f}) {
                RuntimeEnvironment.setQualifiers(size);
                RuntimeEnvironment.setFontScale(text);
                try (ActivityScenario<MyTimeMainActivity> scenario = launchMain()) {
                    final String room = size + " " + text;
                    final Node week = screen.tagged(TestTags.WEEK_TOTAL);
                    assertFalse(room, week.texts().get(0).isCutOff());
                    assertTrue(room, week.bounds()[2] <= screen.icon("More options").bounds()[0]);
                    final List<Node> name = screen.allTagged(TestTags.SCREEN_TITLE);
                    if (text == 1f) {
                        assertEquals(room, 1, name.size());
                    }
                    for (Node title : name) {
                        assertFalse(room, title.isCutOff());
                        assertEquals(room, 1, title.lines());
                        assertTrue(room, title.bounds()[2] <= week.bounds()[0]);
                    }
                }
            }
        }
    }

    // ---- The screen ----

    @Test
    public void eachTotalHasItsNameAndItsAverage() {
        final LocalDate january = LocalDate.of(today.getYear() - 2, 1, 1);
        save(january.withDayOfMonth(5), 9, 17);
        save(january.withDayOfMonth(6), 9, 15);
        save(january.withDayOfMonth(7), 9);
        save(january.withDayOfMonth(20), 9, 17);
        try (ActivityScenario<TotalsActivity> scenario = launch(3)) {
            assertEquals("Totals", screen.tagged(TestTags.SCREEN_TITLE).text());
            assertEquals("This week", lines(0).get(0));
            assertEquals("0h 00m", lines(0).get(1));
            assertEquals(3, lines(0).size());
            assertEquals("1 day", lines(1).get(2));

            screen.button("Month").click();
            waitUntil("the months", () -> lines(0).get(0).equals("This month"));
            assertEquals(
                    List.of("January " + january.getYear(), "22h 00m", "3 days, average 7h 20m",
                            "1 day is missing a time and is not counted"),
                    lines(1));
            assertEquals(
                    "January " + january.getYear() + ". Total 22 hours. 3 days, average 7 hours 20 minutes. "
                            + "1 day is missing a time and is not counted",
                    screen.allTagged(TestTags.TOTAL).get(1).contentDescription());

            screen.button("Year").click();
            waitUntil("the years", () -> lines(0).get(0).equals("This year"));
            assertEquals(String.valueOf(january.getYear()), lines(1).get(0));
        }
    }

    // All of it in this year, unless that has only just begun
    @Test
    public void todayIsInTheTotalAndNotInTheAverage() {
        final LocalDate before = today.minusDays(today.getDayOfYear() > 1 ? 1 : 0);
        save(today, 9, 11);
        if (before.equals(today)) {
            return;
        }
        save(before, 9, 17);
        try (ActivityScenario<TotalsActivity> scenario = launch(1)) {
            screen.button("Year").click();
            waitUntil("the years", () -> lines(0).get(0).equals("This year"));
            assertEquals(
                    List.of("This year", "10h 00m", String.valueOf(today.getYear()), "1 earlier day, 8h 00m"),
                    lines(0));
        }
    }

    @Test
    public void whatIsPickedStaysThroughARotation() {
        save(today, 9, 11);
        try (ActivityScenario<TotalsActivity> scenario = launch(1)) {
            screen.button("Month").click();
            waitUntil("the months", () -> lines(0).get(0).equals("This month"));
            scenario.recreate();
            waitUntil("the totals", () -> !screen.allTagged(TestTags.TOTAL).isEmpty());

            assertEquals("This month", lines(0).get(0));
            assertTrue(screen.button("Month").isSelected());
            assertFalse(screen.button("Week").isSelected());
        }
    }

    @Test
    public void upGoesBackWithoutRestartingTheMainScreen() {
        try (ActivityScenario<TotalsActivity> scenario = launch(1)) {
            screen.icon("Navigate up").click();

            scenario.onActivity(activity -> assertTrue(activity.isFinishing()));
            assertNull(shadowOf(application).getNextStartedActivity());
        }
    }

    @Test
    public void anImportThatEndsMeanwhileIsInTheTotals() {
        save(today, 9, 11);
        try (ActivityScenario<TotalsActivity> scenario = launch(1)) {
            assertEquals("2h 00m", lines(0).get(1));
            save(today.minusDays(400), 9, 17);
            scenario.onActivity(activity ->
                    TransferOutcomes.of(application).add(new TransferOutcome.Imported(2, 0)));
            waitUntil("the import", () -> screen.allTagged(TestTags.TOTAL).size() == 2);
            assertEquals("8h 00m", lines(1).get(1));
        } finally {
            // No other test is told of it
            final TransferOutcomes outcomes = TransferOutcomes.of(application);
            outcomes.getUnseen().getValue().forEach(outcomes::seen);
        }
    }

    // On a screen that has both, as with a window over the home screen
    @Test
    public void followsWhatTheWidgetSaves() {
        final HomeScreen home = new HomeScreen();
        save(today, 9, 11);
        try (ActivityScenario<TotalsActivity> scenario = launch(1)) {
            final List<String> before = lines(0);
            home.setClock(ZonedDateTime.now());
            final int widget = home.add(HomeScreen.WIDE);
            // The one at 11, and the next is one hour later
            assertTrue(provider.deleteCheckIn(provider.getAllSaved().get(0).getId()));
            home.letTheAppFinish();
            home.tap(widget, "Check Out");
            waitUntil("the check-out", () -> !lines(0).equals(before));
        }
    }

    // The main screen says what is wrong
    @Test
    public void closesWhenTheCheckInsCannotBeRead() {
        save(today, 9, 11);
        try (ActivityScenario<MyTimeMainActivity> main = launchMain()) {
            Databases.loseTheCheckIns(application);
            try (ActivityScenario<TotalsActivity> scenario = ActivityScenario.launch(TotalsActivity.class)) {
                final boolean[] closed = new boolean[1];
                waitUntil("the screen to close", () -> {
                    if (scenario.getState() == Lifecycle.State.DESTROYED) {
                        return true;
                    }
                    scenario.onActivity(activity -> closed[0] = activity.isFinishing());
                    return closed[0];
                });
            }
            waitUntil("the message", () -> screen.latestMessage() != null);
            assertEquals("Check-ins not opened", screen.latestMessage().title().text());
        }
    }

    @Test
    @Config(sdk = 36)
    public void everythingIsWholeWithLargeTextOnASmallPhone() {
        save(today.minusDays(400), 9, 17);
        save(today.minusDays(400), 18);
        save(today, 9, 11);
        for (float text : new float[] {1f, 2f}) {
            RuntimeEnvironment.setQualifiers(PickerScreens.SMALL);
            RuntimeEnvironment.setFontScale(text);
            try (ActivityScenario<TotalsActivity> scenario = launch(1)) {
                for (Node node : screen.texts()) {
                    // The last row may go on under the edge of the screen
                    assertFalse(node.text() + " at " + text, node.isCutOff() && !node.isPartlyHidden());
                }
                for (String period : List.of("Week", "Month", "Year")) {
                    assertEquals(1, screen.button(period).texts().get(0).lines());
                }
            }
        }
    }

    // Two years of weeks, which no screen has room for
    @Test
    @Config(sdk = 36)
    public void aKeyboardScrollsTheTotals() {
        for (int week = 0; week < 104; week++) {
            save(today.minusWeeks(week), 9, 11);
        }
        screen.isUsedWithAKeyboard();
        try (ActivityScenario<TotalsActivity> scenario = launch(5)) {
            final Node list = screen.tagged(TestTags.TOTALS);
            // The arrow, the three buttons, and then the list
            screen.icon("Navigate up").reachWithTab();
            for (String period : List.of("Week", "Month", "Year")) {
                screen.tagged(TestTags.TOTALS).press("Tab");
                assertTrue(period, screen.button(period).hasFocus());
            }
            list.press("Tab");
            assertTrue(list.hasFocus());
            assertTrue(list.hasPixelOf(Themes.ofTheApp(screen).getRoles().get("primary")));
            list.press("PageDown");
            waitUntil("the next page", () -> !lines(0).get(0).equals("This week"));
        }
    }

    private void save(LocalDate day, int... hours) {
        for (int hour : hours) {
            assertTrue(CheckIns.save(provider, day.atTime(hour, 0)));
        }
    }

    private DaySheetOnScreen open(LocalDate day) {
        return openDay(screen, day.format(DateTimeFormatter.ofPattern("MM/dd/yy")));
    }

    private String week() {
        return screen.tagged(TestTags.WEEK_TOTAL).texts().get(0).text();
    }

    private List<String> lines(int row) {
        return screen.allTagged(TestTags.TOTAL).get(row).texts().stream().map(Node::text).collect(Collectors.toList());
    }

    private void assertOpened() {
        final Intent started = shadowOf(application).getNextStartedActivity();
        assertNotNull(started);
        assertEquals(TotalsActivity.class.getName(), started.getComponent().getClassName());
    }

    private ActivityScenario<MyTimeMainActivity> launchMain() {
        final ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class);
        waitUntil("the list", () -> screen.rowCount() > 0);
        return scenario;
    }

    private ActivityScenario<TotalsActivity> launch(int rows) {
        final ActivityScenario<TotalsActivity> scenario = ActivityScenario.launch(TotalsActivity.class);
        waitUntil("the totals", () -> screen.allTagged(TestTags.TOTAL).size() >= rows);
        return scenario;
    }
}
