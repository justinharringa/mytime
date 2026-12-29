package com.harringa.mytime;

import static com.harringa.mytime.testing.DatePickerDialogKt.datePicker;
import static com.harringa.mytime.testing.DatePickerDialogKt.dayButton;
import static com.harringa.mytime.testing.DatePickerDialogKt.openDatePicker;
import static com.harringa.mytime.testing.DatePickerDialogKt.pickDay;
import static com.harringa.mytime.testing.TimePickerDialogKt.checkInDay;
import static com.harringa.mytime.testing.TimePickerDialogKt.checkInTime;
import static com.harringa.mytime.testing.TimePickerDialogKt.isForNow;
import static com.harringa.mytime.testing.TimePickerDialogKt.pickTime;
import static com.harringa.mytime.testing.TimePickerDialogKt.timeButton;
import static com.harringa.mytime.testing.TimePickerDialogKt.timePicker;
import static com.harringa.mytime.testing.Waits.waitUntil;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.os.Looper;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewConfiguration;

import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;
import androidx.lifecycle.Lifecycle;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;

import com.harringa.mytime.repository.CheckInContentProvider;
import com.harringa.mytime.testing.CheckIns;
import com.harringa.mytime.testing.DatePickerDialog;
import com.harringa.mytime.testing.Node;
import com.harringa.mytime.testing.ResetCheckInContentProviderRule;
import com.harringa.mytime.testing.Screen;
import com.harringa.mytime.testing.TimePickerDialog;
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

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;

/** The day of a check-in, which is a button under the list, and the date picker that it opens. */
@RunWith(RobolectricTestRunner.class)
@Config(qualifiers = PickerScreens.PHONE)
public class MyTimeMainActivityOtherDayTest {

    @Rule
    public final ResetCheckInContentProviderRule resetProvider = new ResetCheckInContentProviderRule();

    @Rule
    public final Screen screen = new Screen();

    // About noon, for a time of day to be today's
    @Rule
    public final TimeZoneRule clock = new TimeZoneRule("UTC");

    private final Application context = ApplicationProvider.getApplicationContext();
    private CheckInContentProvider provider;
    private LocalDate today;
    private LocalDate yesterday;

    @Before
    public void setUp() {
        clock.moveToWhereItIs(LocalTime.NOON);
        provider = CheckInContentProvider.getInstance(context);
        today = LocalDate.now();
        yesterday = today.minusDays(1);
    }

    // ---- The button ----

    // What is on it comes first, for "tap Day" to work. The line above it says the day by itself when
    // it changes: it can be a guess.
    @Test
    public void talkBackIsToldWhatTheDayIsAndWhatATapDoes() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            assertEquals("Day, Today", dayButton(screen).texts().get(0).contentDescription());
            assertEquals("change the day", clickLabel(dayButton(screen)));
            assertTrue(dayButton(screen).insideForTalkBack().stream()
                    .anyMatch(part -> "android.widget.Button".contentEquals(part.getClassName())));

            pickTime(screen, 17, 0);
            pickDay(screen, yesterday);

            assertEquals("Day, " + inShort(yesterday), dayButton(screen).texts().get(0).contentDescription());
            final Node line = screen.tagged(TestTags.STATUS);
            assertEquals(View.ACCESSIBILITY_LIVE_REGION_POLITE, line.forTalkBack().getLiveRegion());
            assertEquals(inShort(yesterday) + ", 5:00 PM. " + screen.status(),
                    line.contentDescription().replace('\u202f', ' '));
        }
    }

    // ---- With a time that has been set ----

    @Test
    public void aTimeThatIsSetGoesToTheDayThatIsPicked() {
        final LocalDate longAgo = today.minusDays(45);
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            pickTime(screen, 17, 0);
            pickDay(screen, longAgo);

            assertNull(timePicker(screen));
            assertEquals(inShort(longAgo), shownDay().replaceAll(", \\d{4}$", ""));
            assertEquals(LocalTime.of(17, 0), checkInTime(screen));
            assertFalse(isForNow(screen));

            waitUntil("the list", () -> screen.checkInButton().isEnabled());
            screen.checkInButton().click();
            waitUntil("the check-in", () -> provider.getAll().size() == 1);
            assertEquals(longAgo.atTime(17, 0), provider.getAll().get(0));
        }
    }

    // Another time does not change the day, nor the day the time
    @Test
    public void theDayThatIsPickedStaysWithAnotherTime() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            pickTime(screen, 17, 0);
            pickDay(screen, yesterday);
            pickTime(screen, 18, 30);
            assertEquals(inShort(yesterday), shownDay());

            pickDay(screen, today);
            assertEquals("Today", shownDay());
            assertEquals(LocalTime.of(18, 30), checkInTime(screen));
        }
    }

    // ---- With now, or a minute from it ----

    // The time that it happens to be is not one that anybody chose for yesterday
    @Test
    public void anotherDayAsksForTheTimeToo() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            pickDay(screen, yesterday);

            final TimePickerDialog picker = timePicker(screen);
            assertNotNull("no time picker opened", picker);
            assertTrue(picker.texts().stream().anyMatch(text -> text.text().equals(inShort(yesterday))));
            // Nothing is picked before that is answered
            assertTrue(isForNow(screen));
            picker.set(17, 0);
            picker.ok();

            assertEquals(inShort(yesterday), shownDay());
            assertEquals(LocalTime.of(17, 0), checkInTime(screen));
        }
    }

    @Test
    public void withoutATimeItStaysAsItWas() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            pickDay(screen, yesterday);
            timePicker(screen).cancel();

            assertEquals("Today", shownDay());
            assertTrue(isForNow(screen));
            assertNull(datePicker(screen));
        }
    }

    // It is one that the user has set, if only by a minute
    @Test
    public void aTimeThatWasMovedGoesToTheDayThatIsPicked() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            screen.button("+1 min").click();
            final LocalTime time = checkInTime(screen);
            pickDay(screen, yesterday);
            assertNull(timePicker(screen));
            assertEquals(inShort(yesterday), shownDay());
            assertEquals(time, checkInTime(screen));
        }
    }

    @Test
    public void okOnTheDayThatItIsChangesNothing() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            openDatePicker(screen).ok();

            assertNull(timePicker(screen));
            assertTrue(isForNow(screen));
            assertEquals("Today", shownDay());
        }
    }

    // ---- The date picker ----

    @Test
    public void aDayIsPickedFromTheCalendar() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            pickTime(screen, 17, 0);
            final DatePickerDialog picker = openDatePicker(screen);
            assertTrue(picker.showsTheCalendar());
            if (yesterday.getMonth() != today.getMonth()) {
                picker.toTheMonthBefore();
            }
            picker.day(yesterday).click();
            picker.ok();

            assertEquals(inShort(yesterday), shownDay());
        }
    }

    @Test
    public void cancelAndBackChangeNothing() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            pickTime(screen, 17, 0);
            for (boolean back : new boolean[] {false, true}) {
                final DatePickerDialog picker = openDatePicker(screen);
                picker.set(yesterday);
                if (back) {
                    picker.back();
                } else {
                    picker.cancel();
                }
                assertFalse(picker.isShowing());
                assertEquals("Today", shownDay());
            }
        }
    }

    // A check-in is of what happens, not a plan. Tomorrow is for one around midnight.
    @Test
    public void aDayAfterTomorrowCannotBePicked() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            pickTime(screen, 17, 0);
            final DatePickerDialog picker = openDatePicker(screen);
            picker.set(today.plusDays(2));
            assertFalse(picker.okButton().isEnabled());
            picker.set(today.plusDays(1));
            assertTrue(picker.okButton().isEnabled());
            picker.ok();
            assertEquals(inShort(today.plusDays(1)), shownDay());
        }
    }

    // The calendar does not fit on a small phone, and a field to type in does
    @Test
    public void onASmallScreenTheDayIsTyped() {
        for (String size : List.of("w320dp-h470dp-port-xhdpi", "w740dp-h360dp-land-xxhdpi")) {
            RuntimeEnvironment.setQualifiers("en-rUS-" + size);
            try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
                pickTime(screen, 17, 0);
                final DatePickerDialog picker = openDatePicker(screen);
                assertFalse(size, picker.showsTheCalendar());
                assertFalse(size, picker.canSwitch());
                picker.set(yesterday);
                assertFalse(size, picker.okButton().isPartlyHidden());
                picker.ok();
                assertEquals(size, inShort(yesterday), shownDay());
            }
        }
    }

    @Test
    public void aRotationKeepsThePickerOpenWithWhatIsSelected() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            pickTime(screen, 17, 0);
            openDatePicker(screen).set(yesterday);

            scenario.recreate();

            final DatePickerDialog picker = datePicker(screen);
            assertNotNull("the date picker is gone", picker);
            assertFalse(picker.showsTheCalendar());
            readTheDialog();
            picker.ok();
            assertEquals(inShort(yesterday), shownDay());
        }
    }

    // On its side the calendar does not fit, and it is the same field all the same
    @Test
    public void whatIsTypedOfADateIsThereAfterARotation() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            final DatePickerDialog upright = openDatePicker(screen);
            upright.switchToTyping();
            upright.field().type("1215");
            final String typed = upright.field().typed();
            for (String size : List.of(PickerScreens.LOW, PickerScreens.PHONE)) {
                RuntimeEnvironment.setQualifiers(size);
                scenario.recreate();
                final DatePickerDialog picker = datePicker(screen);
                assertNotNull("the date picker is gone", picker);
                assertEquals(size, size.equals(PickerScreens.PHONE), picker.canSwitch());
                assertEquals(size, typed, picker.field().typed());
            }
        }
    }

    // And the time picker that it opens for the day is that of the day
    @Test
    public void aRotationKeepsTheDayThatTheTimeIsAskedFor() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            pickDay(screen, yesterday);
            scenario.recreate();
            readTheDialog();
            timePicker(screen).ok();
            assertEquals(inShort(yesterday), shownDay());
        }
    }

    @Test
    public void thePickerIsClosedWhenTheUserComesBackToTheApp() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            final DatePickerDialog picker = openDatePicker(screen);
            scenario.moveToState(Lifecycle.State.CREATED);
            scenario.moveToState(Lifecycle.State.RESUMED);

            assertNull(datePicker(screen));
            assertFalse(picker.isShowing());
            assertTrue(isForNow(screen));
        }
    }

    // ---- What else opens ----

    @Test
    public void aMessageWaitsUntilTheDayIsPicked() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            final DatePickerDialog picker = openDatePicker(screen);
            TransferOutcomes.of(context).add(TransferOutcome.ExportFailed.INSTANCE);
            settle();
            assertTrue(picker.isShowing());
            assertNotNull(datePicker(screen));

            picker.cancelButton().click();
            waitUntil("the message", () -> screen.latestMessage() != null);
            assertEquals("Export check-ins", screen.latestMessage().title().text());
        }
    }

    // And goes on waiting while the time is asked for
    @Test
    public void aMessageWaitsUntilTheTimeOfTheDayIsPickedToo() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            openDatePicker(screen).set(yesterday);
            TransferOutcomes.of(context).add(TransferOutcome.ExportFailed.INSTANCE);
            datePicker(screen).ok();
            settle();

            final TimePickerDialog picker = timePicker(screen);
            assertNotNull("a message is over the time picker, or it did not open", picker);
            picker.cancelButton().click();
            waitUntil("the message", () -> screen.latestMessage() != null);
        }
    }

    // Two fingers, or TalkBack, can tap both before the screen shows either
    @Test
    public void theDayAndTheTimeAreNotAskedForAtOnce() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            screen.atOnce(dayButton(screen).whenClicked(), timeButton(screen).whenClicked());
            settle();
            assertNotNull(datePicker(screen));
            datePicker(screen).cancel();
            assertNull(timePicker(screen));
        }
    }

    // The second tap of a double tap on the day is on whatever the picker has there
    @Test
    public void aSecondTapOnTheDayDoesNotAnswerThePicker() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            dayButton(screen).click();
            final DatePickerDialog picker = datePicker(screen);
            picker.cancelButton().click();
            assertTrue(picker.isShowing());

            readTheDialog();
            picker.cancelButton().click();
            assertFalse(picker.isShowing());
        }
    }

    @Test
    public void aSecondTapOnOkDoesNotCheckIn() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            pickTime(screen, 17, 0);
            final DatePickerDialog picker = openDatePicker(screen);
            picker.set(yesterday);
            final Node under = screen.checkInButton();
            final long tapped = SystemClock.uptimeMillis();
            picker.okButton().click();
            assertFalse(picker.isShowing());
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(
                    Math.max(0, tapped + ViewConfiguration.getDoubleTapTimeout() * 2L / 3 - SystemClock.uptimeMillis())));
            under.click();

            settle();
            assertEquals(List.of(), provider.getAll());
        }
    }

    // ---- Keyboard ----

    @Test
    public void aDayIsPickedWithAKeyboard() {
        screen.isUsedWithAKeyboard();
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            pickTime(screen, 17, 0);
            dayButton(screen).focus();
            dayButton(screen).press("Enter");
            final DatePickerDialog picker = datePicker(screen);
            assertNotNull(picker);
            readTheDialog();
            picker.set(yesterday);
            int tabs = 0;
            while (!picker.okButton().hasFocus()) {
                assertTrue("OK is not reached with Tab", tabs++ < 8);
                picker.okButton().press("Tab");
            }
            picker.okButton().press("Enter");

            assertFalse(picker.isShowing());
            assertEquals(inShort(yesterday), shownDay());
            // And goes on from where it was
            assertTrue(dayButton(screen).hasFocus());
        }
    }

    // ---- The list ----

    // The day that it counts for, and not its date, which the list need not have
    @Test
    public void theListGoesToTheDayOfAShiftThatHasGotItsEnd() {
        final LocalDate night = today.minusDays(60);
        for (int day = 5; day < 90; day++) {
            if (day != 60 && day != 59) {
                save(today.minusDays(day).atTime(9, 0));
                save(today.minusDays(day).atTime(17, 0));
            }
        }
        save(night.atTime(22, 0));
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            waitUntil("the list", () -> screen.rowCount() > 1);
            assertNull(screen.rowOrNull(listed(night)));
            pickDay(screen, night.plusDays(1));
            pickTime(screen, 6, 0);
            checkIn(provider.getAll().size() + 1);
            waitUntil("the night", () -> screen.shownDates().contains(listed(night)));
            assertEquals("8h 00m", screen.row(listed(night)).tagged(TestTags.DAY_TOTAL).get(0).text());
        }
    }

    // A check-in of today shows at the top of the list, and one of a day further down does not
    @Test
    public void theListStaysAtTheDayThatGotTheCheckIn() {
        final LocalDate newest = today.minusDays(11);
        final LocalDate further = newest.minusDays(20);
        for (int day = 0; day < 40; day++) {
            save(newest.minusDays(day).atTime(9, 0));
            if (day % 20 != 0) {
                save(newest.minusDays(day).atTime(17, 0));
            }
        }
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            waitUntil("the list", () -> screen.rowCount() > 1);
            final Node list = screen.tagged(TestTags.CHECK_IN_LIST);
            list.scrollToRow(19, 7);
            pickDay(screen, further);
            pickTime(screen, 17, 0);
            final int top = screen.row(listed(further)).top();
            checkIn(79);
            waitUntil("the total", () -> "8h 00m".equals(screen.row(listed(further)).tagged(TestTags.DAY_TOTAL).get(0).text()));
            settle();
            assertEquals(top, screen.row(listed(further)).top());

            // Where the list is somewhere else, it goes to the day
            pickDay(screen, newest);
            pickTime(screen, 17, 0);
            list.scrollToRow(30, 0);
            assertNull(screen.rowOrNull(listed(newest)));
            checkIn(80);
            waitUntil("the day", () -> screen.shownDates().contains(listed(newest)));

            // And one of today shows at the top as ever
            list.scrollToRow(30, 0);
            screen.button("Now").click();
            checkIn(81);
            waitUntil("the top", () -> list.scrolledBy() == 0);
        }
    }

    // ---- Helpers ----

    private void save(LocalDateTime checkIn) {
        assertTrue(CheckIns.save(provider, checkIn));
    }

    private void checkIn(int saved) {
        // After another day or time has been picked, it does nothing for a moment
        waitUntil("the button", () -> screen.isReadyForTheNext());
        screen.checkInButton().click();
        waitUntil("the check-in", () -> provider.getAll().size() == saved);
        waitUntil("the button", () -> screen.isReadyForTheNext());
        readTheDialog();
    }

    private static String listed(LocalDate day) {
        return day.format(DateTimeFormatter.ofPattern("MM/dd/yy"));
    }

    private ActivityScenario<MyTimeMainActivity> launch() {
        return ActivityScenario.launch(MyTimeMainActivity.class);
    }

    private String shownDay() {
        return checkInDay(screen);
    }

    private static String clickLabel(Node button) {
        return button.forTalkBack().getActionList().stream()
                .filter(action -> action.getId() == AccessibilityNodeInfoCompat.ACTION_CLICK)
                .map(action -> String.valueOf(action.getLabel())).findFirst().orElse(null);
    }

    private static String inShort(LocalDate day) {
        return day.format(DateTimeFormatter.ofPattern("EEE, MMM d", Locale.US));
    }

    private static void readTheDialog() {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ViewConfiguration.getDoubleTapTimeout()));
    }

    private static void settle() {
        final long[] rounds = {0};
        waitUntil("three rounds", () -> ++rounds[0] > 3);
    }
}
