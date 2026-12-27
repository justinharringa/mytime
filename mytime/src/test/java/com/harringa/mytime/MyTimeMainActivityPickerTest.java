package com.harringa.mytime;

import static com.harringa.mytime.testing.TimePickerDialogKt.checkInTime;
import static com.harringa.mytime.testing.TimePickerDialogKt.openTimePicker;
import static com.harringa.mytime.testing.TimePickerDialogKt.optionPicked;
import static com.harringa.mytime.testing.TimePickerDialogKt.options;
import static com.harringa.mytime.testing.TimePickerDialogKt.pickTime;
import static com.harringa.mytime.testing.TimePickerDialogKt.timePicker;
import static com.harringa.mytime.testing.Waits.waitUntil;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.app.Application;
import android.os.Bundle;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.View;
import android.view.ViewConfiguration;

import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;
import androidx.lifecycle.Lifecycle;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;

import com.harringa.mytime.repository.CheckInContentProvider;
import com.harringa.mytime.testing.CheckIns;
import com.harringa.mytime.testing.Message;
import com.harringa.mytime.testing.Node;
import com.harringa.mytime.testing.ResetCheckInContentProviderRule;
import com.harringa.mytime.testing.Screen;
import com.harringa.mytime.testing.SystemInsets;
import com.harringa.mytime.testing.TimeZoneRule;
import com.harringa.mytime.testing.TimePickerDialog;
import com.harringa.mytime.transfer.TransferOutcome;
import com.harringa.mytime.transfer.TransferOutcomes;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowToast;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.TimeZone;
import java.util.concurrent.CountDownLatch;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * What a check-in is for: the four things to pick from under the list, and the time picker that
 * one of them opens. That a pick lasts as long as the stay in the app is in
 * {@link MyTimeMainActivityTest}.
 */
@RunWith(RobolectricTestRunner.class)
@Config(qualifiers = PickerScreens.PHONE)
public class MyTimeMainActivityPickerTest {

    private static final LocalDateTime EARLIER_CHECK_IN = LocalDateTime.of(2026, 1, 5, 9, 0);

    @Rule
    public final ResetCheckInContentProviderRule resetProvider = new ResetCheckInContentProviderRule();

    @Rule
    public final Screen screen = new Screen();

    // About noon, for a time of day to be today's
    @Rule
    public final TimeZoneRule clock = new TimeZoneRule("UTC");

    private final Application context = ApplicationProvider.getApplicationContext();
    private CheckInContentProvider provider;

    @Before
    public void saveAnEarlierCheckIn() {
        clock.moveToWhereItIs(LocalTime.NOON);
        provider = CheckInContentProvider.getInstance(context);
        assertTrue(CheckIns.save(provider, EARLIER_CHECK_IN));
    }

    // ---- The four options ----

    // In the order of issue #9, with "Now" picked: a check-in is one tap
    @Test
    public void offersTheFourOptionsAndStartsWithNow() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            assertEquals(List.of("Custom", "−1 min", "Now", "+1 min"), textsOf(options(screen)));
            assertEquals("Now", optionPicked(screen));
        }
    }

    // One of four, which TalkBack must not call a box to tick
    @Test
    public void talkBackIsToldThatTheOptionsAreOneChoice() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            for (Node option : options(screen)) {
                assertTrue(option.insideForTalkBack().stream()
                        .anyMatch(part -> "android.widget.RadioButton".contentEquals(part.getClassName())));
                assertTrue(option.forTalkBack().isEnabled());
                assertEquals(option.text().equals("Now"), option.forTalkBack().isChecked());
            }
        }
    }

    // The short labels leave the list more room. TalkBack has room for all of it, after what
    // is on the button: "tap plus 1 min" only works if the spoken name has it.
    @Test
    public void talkBackSaysInWordsWhatTheShortLabelsMean() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            assertNull(screen.button("Custom").contentDescription());
            assertEquals("+1 min, 1 minute after", screen.button("+1 min").contentDescription());
            assertNull(screen.button("Now").contentDescription());
            assertEquals("−1 min, 1 minute before", screen.button("−1 min").contentDescription());
        }
    }

    // The time that Check In would save, which TalkBack says what it is
    @Test
    public void theTimeOfTheCheckInIsShownAndTalkBackIsToldWhatItIs() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            pickTime(screen, 7, 5);

            final Node time = screen.tagged(com.harringa.mytime.ui.TestTags.CHECK_IN_TIME);
            assertEquals("7:05 AM", time.text().replace('\u202f', ' '));
            assertEquals("Check-in time: 7:05 AM", time.contentDescription().replace('\u202f', ' '));
        }
    }

    @Test
    public void theTimeIsShownAsTheSystemsClockIs() {
        Settings.System.putString(context.getContentResolver(), Settings.System.TIME_12_24, "24");
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            pickTime(screen, 19, 5);

            assertEquals("19:05", screen.tagged(com.harringa.mytime.ui.TestTags.CHECK_IN_TIME).text());
        }
    }

    @Test
    public void nowSavesTheMinuteItIs() {
        assertOptionSaves("Now", 0);
    }

    @Test
    public void aMinuteAfterSavesTheMinuteAfterThisOne() {
        assertOptionSaves("+1 min", 1);
    }

    @Test
    public void aMinuteBeforeSavesTheMinuteBeforeThisOne() {
        assertOptionSaves("−1 min", -1);
    }

    private void assertOptionSaves(String option, int minutesFromNow) {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            // Not only the first pick counts
            screen.button("+1 min").click();
            screen.button("−1 min").click();

            screen.button(option).click();

            assertEquals(option, optionPicked(screen));
            assertShows(minutesFromNow);
            final LocalDateTime before = thisMinute();
            checkIn(2);
            final LocalDateTime saved = provider.getAll().get(0);
            assertBetween(before.plusMinutes(minutesFromNow), saved, thisMinute().plusMinutes(minutesFromNow));
            assertEquals(0, saved.getSecond());
        }
    }

    // The app may stay open: "now" is when the button is tapped, not when the screen came up
    @Test
    public void nowIsWhenCheckInIsTapped() {
        final TimeZone originalZone = TimeZone.getDefault();
        TimeZone.setDefault(TimeZone.getTimeZone("GMT"));
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            // The clock moves on five hours (the test cannot wait, so the time zone changes)
            TimeZone.setDefault(TimeZone.getTimeZone("GMT+05:00"));

            final LocalDateTime before = thisMinute();
            checkIn(2);

            assertBetween(before, provider.getAll().get(0), thisMinute());
        } finally {
            TimeZone.setDefault(originalZone);
        }
    }

    // What is shown is what Check In saves, so it goes on with the clock
    @Test
    public void theTimeShownKeepsUpWithTheClock() {
        final TimeZone originalZone = TimeZone.getDefault();
        TimeZone.setDefault(TimeZone.getTimeZone("GMT"));
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            screen.button("−1 min").click();
            assertShows(-1);
            TimeZone.setDefault(TimeZone.getTimeZone("GMT+05:00"));

            letPass(60_000);
            screen.settle();

            assertShows(-1);
            assertEquals("−1 min", optionPicked(screen));
        } finally {
            TimeZone.setDefault(originalZone);
        }
    }

    // Nothing on the screen moves while nobody looks at it, and it is right when they do
    @Test
    public void theTimeShownIsRightAgainWhenTheScreenIsBack() {
        final TimeZone originalZone = TimeZone.getDefault();
        TimeZone.setDefault(TimeZone.getTimeZone("GMT"));
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            scenario.moveToState(Lifecycle.State.CREATED);
            TimeZone.setDefault(TimeZone.getTimeZone("GMT+05:00"));
            scenario.moveToState(Lifecycle.State.RESUMED);

            assertShows(0);
        } finally {
            TimeZone.setDefault(originalZone);
        }
    }

    // As a custom time does: until the user leaves the app
    @Test
    public void aMinuteBeforeIsStillPickedAfterARotationButNotInTheNextStay() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            screen.button("−1 min").click();

            scenario.recreate();

            assertEquals("−1 min", optionPicked(screen));
            assertShows(-1);

            scenario.moveToState(Lifecycle.State.CREATED);
            scenario.moveToState(Lifecycle.State.RESUMED);

            assertEquals("Now", optionPicked(screen));
            assertShows(0);
        }
    }

    // ---- Custom ----

    @Test
    public void aCustomTimeIsTheOneCheckInSaves() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            pickTime(screen, 16, 45);

            assertNull(timePicker(screen));
            assertEquals("Custom", optionPicked(screen));
            assertEquals(LocalTime.of(16, 45), checkInTime(screen));
            final LocalDate dayBefore = LocalDate.now();
            checkIn(2);
            // Allow for the test running across midnight
            final LocalDateTime saved = provider.getAll().get(0);
            assertEquals(LocalTime.of(16, 45), saved.toLocalTime());
            assertTrue(saved.toLocalDate().equals(dayBefore) || saved.toLocalDate().equals(LocalDate.now()));
        }
    }

    // It starts from the time that is there: a time a few minutes ago is then near
    @Test
    public void thePickerStartsWithTheTimeThatIsShown() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            pickTime(screen, 16, 45);

            final TimePickerDialog picker = openTimePicker(screen);
            picker.switchToTyping();

            assertEquals("04", picker.hourField().typed());
            assertEquals("45", picker.minuteField().typed());
            picker.ok();
            assertEquals(LocalTime.of(16, 45), checkInTime(screen));
        }
    }

    @Test
    public void thePickerOpensAtNowWhenNothingElseWasPicked() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            openTimePicker(screen).ok();

            assertEquals("Custom", optionPicked(screen));
            assertShows(0);
        }
    }

    // Until OK, nothing is picked: what was picked before stays
    @Test
    public void aTimeThatIsNotConfirmedIsNotPicked() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            screen.button("+1 min").click();
            final TimePickerDialog cancelled = openTimePicker(screen);
            cancelled.set(3, 33);
            assertEquals("+1 min", optionPicked(screen));

            cancelled.cancel();

            assertNull(timePicker(screen));
            assertEquals("+1 min", optionPicked(screen));
            assertShows(1);

            final TimePickerDialog left = openTimePicker(screen);
            left.set(3, 33);
            left.back();
            assertNull(timePicker(screen));
            assertEquals("+1 min", optionPicked(screen));
            assertShows(1);
        }
    }

    // A tap beside the dial must not throw away the time that has been set so far
    @Test
    public void aTapBesideThePickerDoesNotCloseIt() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            assertFalse(openTimePicker(screen).goesOnATapBeside());
        }
    }

    @Test
    public void theDialSetsTheHourAndThenTheMinute() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            pickTime(screen, 16, 45);
            final TimePickerDialog picker = openTimePicker(screen);
            assertTrue(picker.showsTheDial());

            picker.tapPeriod("AM");
            picker.tapOnTheDial("7 o'clock");
            picker.tapOnTheDial("30 minutes");
            picker.ok();

            assertEquals(LocalTime.of(7, 30), checkInTime(screen));
        }
    }

    // Both ways to set it are the same picker: what one has set, the other shows
    @Test
    public void theTimeStaysWhenThePickerGoesFromTheDialToTypingAndBack() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            pickTime(screen, 16, 45);
            final TimePickerDialog picker = openTimePicker(screen);
            picker.tapOnTheDial("7 o'clock");

            picker.switchToTyping();

            assertFalse(picker.showsTheDial());
            assertEquals("07", picker.hourField().typed());
            picker.typeMinute("10");
            picker.switchToTheDial();
            assertTrue(picker.showsTheDial());
            picker.ok();
            assertEquals(LocalTime.of(19, 10), checkInTime(screen));
        }
    }

    // Noon and midnight, where a 12-hour clock says 12
    @Test
    public void twelveIsMidnightInTheMorningAndNoonInTheAfternoon() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            pickTime(screen, 0, 5);
            assertEquals(LocalTime.of(0, 5), checkInTime(screen));

            pickTime(screen, 12, 5);
            assertEquals(LocalTime.of(12, 5), checkInTime(screen));
        }
    }

    @Test
    public void thePickerHas24HoursWhenTheSystemsClockDoes() {
        Settings.System.putString(context.getContentResolver(), Settings.System.TIME_12_24, "24");
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            final TimePickerDialog picker = openTimePicker(screen);
            assertFalse(picker.has12Hours());

            picker.set(23, 15);
            picker.ok();

            assertEquals(LocalTime.of(23, 15), checkInTime(screen));
        }
    }

    // The picker's own time stays at the last one that was right (07) while "75" is in its
    // field. OK would save a time that nobody can see.
    @Test
    public void aTimeThatThereIsNotCannotBeConfirmed() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            final TimePickerDialog picker = openTimePicker(screen);
            picker.set(8, 30);
            assertTrue(picker.okButton().isEnabled());

            picker.typeMinute("75");
            assertFalse(picker.okButton().isEnabled());
            picker.typeMinute("45");
            assertTrue(picker.okButton().isEnabled());

            picker.typeHour("13");
            assertFalse(picker.okButton().isEnabled());
            picker.typeHour("09");
            assertTrue(picker.okButton().isEnabled());
            picker.ok();
            assertEquals(LocalTime.of(9, 45), checkInTime(screen));
        }
    }

    // To Material an empty field is a 12 or a 00, and nothing outside it can tell which it was.
    // So OK takes it, and what it took shows under the list before Check In saves it.
    @Test
    public void anEmptiedFieldIsTwelveOrZeroAndThatShowsBeforeTheCheckIn() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            final TimePickerDialog picker = openTimePicker(screen);
            picker.set(16, 45);

            picker.typeMinute("");
            picker.ok();

            assertEquals(LocalTime.of(16, 0), checkInTime(screen));
            assertEquals(List.of(EARLIER_CHECK_IN), provider.getAll());

            final TimePickerDialog again = openTimePicker(screen);
            again.switchToTyping();
            again.typeHour("");
            again.ok();

            assertEquals(LocalTime.of(12, 0), checkInTime(screen));
        }
    }

    // The dial cannot show "75", and goes on from the last minute there was. That one can be
    // confirmed, and typing goes on from it too.
    @Test
    public void theDialShowsATimeThatCanBeConfirmedAfterOneThatThereIsNot() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            final TimePickerDialog picker = openTimePicker(screen);
            picker.set(8, 30);
            picker.typeMinute("75");
            assertFalse(picker.okButton().isEnabled());

            picker.switchToTheDial();
            assertTrue(picker.okButton().isEnabled());

            picker.switchToTyping();
            assertTrue(picker.okButton().isEnabled());
            assertEquals("30", picker.minuteField().typed());
            picker.ok();
            assertEquals(LocalTime.of(8, 30), checkInTime(screen));
        }
    }

    // Material counts the hours of the afternoon from 12, and would show the 13 as 25
    @Test
    public void whatIsTypedIsTheSameAfterARotation() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            final TimePickerDialog picker = openTimePicker(screen);
            picker.set(16, 45);
            for (String typed : List.of("13", "")) {
                timePicker(screen).typeHour(typed);

                scenario.recreate();

                assertEquals(typed, timePicker(screen).hourField().typed());
                readTheDialog();
            }

            // And only then: the next picker starts afresh
            timePicker(screen).cancel();
            pickTime(screen, 16, 45);
            openTimePicker(screen).switchToTyping();
            assertEquals("04", timePicker(screen).hourField().typed());
        }
    }

    // Turned upright there is room for the dial, and what it is set to is the time from then on:
    // not what was typed before, which the fields would bring back
    @Test
    @Config(qualifiers = PickerScreens.LOW)
    public void theFieldsShowWhatTheDialWasSetToAfterARotation() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            openTimePicker(screen).set(9, 20);

            RuntimeEnvironment.setQualifiers(PickerScreens.PHONE);
            scenario.recreate();
            final TimePickerDialog upright = timePicker(screen);
            assertTrue(upright.showsTheDial());
            readTheDialog();
            upright.toTheHours();
            upright.tapOnTheDial("7 o'clock");
            upright.tapOnTheDial("30 minutes");

            // Back on its side, where there are only the fields, and by the button
            RuntimeEnvironment.setQualifiers(PickerScreens.LOW);
            scenario.recreate();
            assertEquals("30", timePicker(screen).minuteField().typed());
            timePicker(screen).typeMinute("40");
            RuntimeEnvironment.setQualifiers(PickerScreens.PHONE);
            scenario.recreate();
            readTheDialog();
            timePicker(screen).switchToTyping();
            assertEquals("40", timePicker(screen).minuteField().typed());

            readTheDialog();
            timePicker(screen).ok();
            assertEquals(LocalTime.of(7, 40), checkInTime(screen));
        }
    }

    // ---- The day it is for ----

    // Picked before midnight and saved after it, with the app open all along: it is still for
    // the day it was picked on, not for a time tonight that is yet to come
    @Test
    public void aTimePickedBeforeMidnightIsNotMovedToTheNextDay() {
        final LocalDateTime picked = LocalDate.now().minusDays(1).atTime(23, 30);
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            pickTime(screen, 23, 30);
            recreateWith(scenario, state -> {
                assertEquals(LocalDate.now().atTime(23, 30).toString(), state.getString("checkInTime"));
                state.putString("checkInTime", picked.toString());
            });

            assertEquals("Custom", optionPicked(screen));
            assertEquals(LocalTime.of(23, 30), checkInTime(screen));
            checkIn(2);

            assertEquals(List.of(picked, EARLIER_CHECK_IN), provider.getAll());
        }
    }

    // Nor is one that is confirmed after midnight, in a picker that opened before it
    @Test
    public void aTimeConfirmedAfterMidnightIsOfTheDayItWasSetOn() {
        clock.moveToWhereItIs(LocalTime.of(23, 55));
        final LocalDate monday = LocalDate.now();
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            final TimePickerDialog picker = openTimePicker(screen);
            picker.set(9, 0);
            clock.letPassOnTheClock(Duration.ofMinutes(10));
            assertEquals(monday.plusDays(1), LocalDate.now());
            picker.ok();
            theNextMinuteStarts();

            assertEquals(LocalTime.of(9, 0), checkInTime(screen));
            assertEquals(inShort(monday), shownDay());
            checkIn(2);
            assertEquals(monday.atTime(9, 0), provider.getAll().get(0));
        }
    }

    // But a time that is a few minutes ahead is one of the day that has begun
    @Test
    public void aTimeAFewMinutesAheadIsNotADayAgoWhenMidnightPasses() {
        clock.moveToWhereItIs(LocalTime.of(23, 59));
        final LocalDate tuesday = LocalDate.now().plusDays(1);
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            final TimePickerDialog picker = openTimePicker(screen);
            picker.set(0, 5);
            clock.letPassOnTheClock(Duration.ofMinutes(3));
            picker.ok();
            theNextMinuteStarts();

            assertEquals(LocalTime.of(0, 5), checkInTime(screen));
            assertEquals("Today", shownDay());
            checkIn(2);
            assertEquals(tuesday.atTime(0, 5), provider.getAll().get(0));
        }
    }

    // ---- The day is shown when it is not today ----

    @Test
    public void theDayIsShownNextToATimeOfYesterday() {
        clock.moveToWhereItIs(LocalTime.of(0, 10));
        final LocalDate yesterday = LocalDate.now().minusDays(1);
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            assertNull(shownDay());

            pickTime(screen, 23, 30);

            assertEquals(LocalTime.of(23, 30), checkInTime(screen));
            assertEquals(inShort(yesterday), shownDay());
            assertEquals("Check-in time: 11:30 PM on " + inFull(yesterday), spokenTime());
            checkIn(2);
            assertEquals(yesterday.atTime(23, 30), provider.getAll().get(0));

            // And not next to one of today
            screen.button("Now").click();
            assertNull(shownDay());
            assertEquals("Check-in time: 12:10 AM", spokenTime());
        }
    }

    @Test
    public void theDayIsShownNextToAMinuteOfTomorrowOrYesterday() {
        clock.moveToWhereItIs(LocalTime.of(23, 59));
        final LocalDate monday = LocalDate.now();
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            screen.button("+1 min").click();
            assertEquals(LocalTime.MIDNIGHT, checkInTime(screen));
            assertEquals(inShort(monday.plusDays(1)), shownDay());
            screen.button("−1 min").click();
            assertNull(shownDay());

            clock.letPassOnTheClock(Duration.ofMinutes(1));
            theNextMinuteStarts();
            assertEquals(LocalTime.of(23, 59), checkInTime(screen));
            assertEquals(inShort(monday), shownDay());
        }
    }

    // And is saved on that day, which is not missing a check-in before it has begun
    @Test
    public void aCheckInForTomorrowIsNotMissingAnother() {
        clock.moveToWhereItIs(LocalTime.of(23, 58));
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            pickTime(screen, 0, 5);
            checkIn(2);

            assertEquals(LocalDate.now().plusDays(1).atTime(0, 5), provider.getAll().get(0));
            waitUntil("tomorrow's row", () -> screen.rowCount() == 2);
            final String total = screen.allTagged(com.harringa.mytime.ui.TestTags.DAY_TOTAL).get(0).text();
            assertTrue(total, total.matches("\\d\\dh \\d\\dm"));
        }
    }

    // A pick of today becomes one of yesterday when midnight passes, and says so then
    @Test
    public void theDayIsShownOnceMidnightHasPassed() {
        clock.moveToWhereItIs(LocalTime.of(23, 50));
        final LocalDate monday = LocalDate.now();
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            pickTime(screen, 23, 30);
            assertEquals("Today", shownDay());

            clock.letPassOnTheClock(Duration.ofMinutes(20));
            theNextMinuteStarts();

            assertEquals(LocalTime.of(23, 30), checkInTime(screen));
            assertEquals(inShort(monday), shownDay());
        }
    }

    /** The day that is shown with the time of the check-in, or null if there is none. */
    private String shownDay() {
        final List<Node> days = screen.allTagged(com.harringa.mytime.ui.TestTags.CHECK_IN_DATE);
        assertTrue(days.size() <= 1);
        return days.isEmpty() ? null : days.get(0).text();
    }

    private String spokenTime() {
        return screen.tagged(com.harringa.mytime.ui.TestTags.CHECK_IN_TIME)
                .contentDescription().replace('\u202f', ' ');
    }

    private static String inFull(LocalDate day) {
        return day.format(DateTimeFormatter.ofPattern("EEEE, MMMM d, yyyy", Locale.US));
    }

    private static String inShort(LocalDate day) {
        return day.format(DateTimeFormatter.ofPattern("EEE, MMM d", Locale.US));
    }

    /** The screen looks at the clock again then, which a test sets while no time passes for it. */
    private void theNextMinuteStarts() {
        letPass(60_000);
        screen.settle();
    }

    // On the day the clocks go forward there is no 02:30. What is shown is what is saved.
    @Test
    public void aTimeThatTheClockSkipsIsShownAsItIsSaved() {
        final TimeZone originalZone = TimeZone.getDefault();
        TimeZone.setDefault(TimeZone.getTimeZone("America/New_York"));
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            pickTime(screen, 2, 30);
            recreateWith(scenario, state -> state.putString("checkInTime", "2026-03-08T02:30"));

            assertEquals(LocalTime.of(3, 30), checkInTime(screen));
            checkIn(2);

            assertEquals(LocalDateTime.of(2026, 3, 8, 3, 30), provider.getAll().get(0));
        } finally {
            TimeZone.setDefault(originalZone);
        }
    }

    // As a rotation does, with something else in what is saved: the tests cannot set the clock,
    // but can have had an earlier day in here
    private void recreateWith(ActivityScenario<MyTimeMainActivity> scenario, Consumer<Bundle> change) {
        final Application.ActivityLifecycleCallbacks changing = new Application.ActivityLifecycleCallbacks() {
            @Override
            public void onActivityPostSaveInstanceState(Activity activity, Bundle state) {
                change.accept(state);
            }

            @Override
            public void onActivityCreated(Activity activity, Bundle state) { }

            @Override
            public void onActivityStarted(Activity activity) { }

            @Override
            public void onActivityResumed(Activity activity) { }

            @Override
            public void onActivityPaused(Activity activity) { }

            @Override
            public void onActivityStopped(Activity activity) { }

            @Override
            public void onActivitySaveInstanceState(Activity activity, Bundle state) { }

            @Override
            public void onActivityDestroyed(Activity activity) { }
        };
        context.registerActivityLifecycleCallbacks(changing);
        try {
            scenario.recreate();
        } finally {
            context.unregisterActivityLifecycleCallbacks(changing);
        }
        settle();
    }

    // ---- When the clocks change ----

    // Each lands on the moment that is meant, which the time on the clock does not always tell:
    // when the clocks go back it shows an hour twice, and when they go forward it skips one
    @Test
    public void aCheckInIsSavedAtTheMomentThatIsMeantWhenTheClocksGoBack() {
        assertSaved("01:30", false, false, "Now", 0, "01:30");
        assertSaved("01:30", false, true, "Now", 0, "01:30");
        assertSaved("01:59", false, false, "+1 min", 1, "01:00");
        assertSaved("01:59", false, true, "+1 min", 1, "02:00");
        assertSaved("01:00", false, true, "−1 min", -1, "01:59");
        assertSaved("02:00", false, true, "−1 min", -1, "01:59");
        assertSaved("01:30", false, false, "01:20", -10, "01:20");
        assertSaved("01:30", false, true, "01:20", -10, "01:20");
        assertSaved("01:30", false, false, "01:35", 5, "01:35");
        assertSaved("01:30", false, true, "01:35", 5, "01:35");
        // Near to both, and nearer to the second
        assertSaved("02:10", false, true, "01:50", -20, "01:50");
        assertSaved("00:50", false, false, "01:10", 20, "01:10");
    }

    @Test
    public void aCheckInIsSavedAtTheMomentThatIsMeantWhenTheClocksGoForward() {
        assertSaved("01:59", true, false, "Now", 0, "01:59");
        assertSaved("01:59", true, false, "+1 min", 1, "03:00");
        assertSaved("03:00", true, true, "−1 min", -1, "01:59");
        assertSaved("03:10", true, true, "01:50", -20, "01:50");
        // A time that there is not is the one that the clock shows an hour later
        assertSaved("03:10", true, true, "02:30", 20, "03:30");
        assertSaved("01:50", true, false, "02:30", 40, "03:30");
    }

    /** @param pick one of the options, or a time to set with Custom */
    private void assertSaved(
            String now, boolean forward, boolean changed, String pick, int minutesFromNow, String shown) {
        final String what = pick + " at " + now + (changed ? " after" : " before") + " the clocks change";
        clock.moveToWhereTheClocksChange(LocalTime.parse(now), forward, changed);
        final int before = provider.getAllInstants().size();
        final Instant minute = thisMoment();
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            if (pick.contains(":")) {
                final LocalTime time = LocalTime.parse(pick);
                pickTime(screen, time.getHour(), time.getMinute());
            } else {
                screen.button(pick).click();
            }
            assertEquals(what, LocalTime.parse(shown), checkInTime(screen));
            // Also after a rotation
            scenario.recreate();
            settle();
            assertEquals(what, LocalTime.parse(shown), checkInTime(screen));
            checkIn(before + 1);
        }
        final Instant saved = provider.getAllInstants().get(0);
        assertEquals(what, minutesFromNow, ChronoUnit.MINUTES.between(minute, saved));
        assertTrue(provider.deleteCheckIn(provider.getAllSaved().get(0).getId()));
    }

    // Opened and confirmed as it is, the picker leaves it the moment it was
    @Test
    public void okOnAnUnchangedTimeKeepsItsMoment() {
        clock.moveToWhereTheClocksChange(LocalTime.of(1, 0), false, true);
        final Instant minute = thisMoment();
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            screen.button("−1 min").click();
            openTimePicker(screen).ok();
            assertEquals("Custom", optionPicked(screen));
            checkIn(2);
            assertEquals(minute.minusSeconds(60), provider.getAllInstants().get(0));
        }
    }

    // The two are an hour apart, and not one check-in twice
    @Test
    public void theHourThatComesTwiceCountsTwice() {
        clock.moveToWhereTheClocksChange(LocalTime.of(1, 30), false, true);
        final Instant minute = thisMoment();
        assertEquals(2, provider.saveCheckIns(List.of(
                minute.minusSeconds(60 * 60), minute.minusSeconds(40 * 60))));
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            screen.button("Now").click();
            checkIn(4);
            screen.button("+1 min").click();
            checkIn(5);

            waitUntil("today's row", () -> screen.allTagged(com.harringa.mytime.ui.TestTags.DAY_TIMES)
                    .get(0).text().equals("01:30  01:50  01:30  01:31"));
            assertEquals("00h 21m", screen.allTagged(com.harringa.mytime.ui.TestTags.DAY_TOTAL).get(0).text());
        }
    }

    // ---- Switching the day ----

    // The day of a custom time is a guess, and the user has the last word: a tap goes on to the
    // next of the three, and from today to yesterday first
    @Test
    public void aTapOnTheDaySwitchesIt() {
        clock.moveToWhereItIs(LocalTime.of(8, 0));
        final LocalDate today = LocalDate.now();
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            pickTime(screen, 21, 0);
            assertEquals(inShort(today.minusDays(1)), day().text());

            day().click();
            assertEquals(inShort(today.plusDays(1)), day().text());
            assertEquals("Check-in time: 9:00 PM on " + inFull(today.plusDays(1)), spokenTime());
            day().click();
            assertEquals("Today", day().text());
            assertEquals("Check-in time: 9:00 PM", spokenTime());
            day().click();
            assertEquals(inShort(today.minusDays(1)), day().text());
            assertEquals("Check-in time: 9:00 PM on " + inFull(today.minusDays(1)), spokenTime());
            day().click();
            day().click();

            assertEquals(LocalTime.of(21, 0), checkInTime(screen));
            assertEquals("Custom", optionPicked(screen));
            checkIn(2);
            assertEquals(today.atTime(21, 0), provider.getAll().get(0));
        }
    }

    // The case that no guess gets right: a check-out from just after midnight, added just before
    // the next one
    @Test
    public void aTimeOfTheOtherEndOfTheDayCanBeSaved() {
        clock.moveToWhereItIs(LocalTime.of(23, 10));
        final LocalDate today = LocalDate.now();
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            pickTime(screen, 0, 5);
            assertEquals(inShort(today.plusDays(1)), day().text());
            day().click();
            assertEquals("Today", day().text());
            checkIn(2);
            assertEquals(today.atTime(0, 5), provider.getAll().get(0));
        }
    }

    // Forgotten yesterday, and added the next morning: 17:00 is taken for one of today then
    @Test
    public void theCheckOutThatWasForgottenIsOneTapAway() {
        clock.moveToWhereItIs(LocalTime.of(9, 0));
        final LocalDate today = LocalDate.now();
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            pickTime(screen, 17, 0);
            assertEquals("Today", day().text());
            day().click();
            checkIn(2);
            assertEquals(today.minusDays(1).atTime(17, 0), provider.getAll().get(0));
        }
    }

    // It is part of what is picked: it stays as long as that does, and goes with it
    @Test
    public void aSwitchedDayStaysThroughARotationAndGoesWithThePick() {
        final LocalDate today = LocalDate.now();
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            pickTime(screen, 9, 0);
            assertEquals("Today", day().text());
            day().click();
            scenario.recreate();
            settle();
            assertEquals(inShort(today.minusDays(1)), day().text());

            // The picker opened and confirmed as it is changes nothing
            openTimePicker(screen).ok();
            assertEquals(LocalTime.of(9, 0), checkInTime(screen));
            assertEquals(inShort(today.minusDays(1)), day().text());

            // Nor does another time change the day that the user has put right, also with a
            // rotation while the picker is open
            openTimePicker(screen).set(9, 1);
            scenario.recreate();
            readTheDialog();
            timePicker(screen).ok();
            assertEquals(LocalTime.of(9, 1), checkInTime(screen));
            assertEquals(inShort(today.minusDays(1)), day().text());

            screen.button("Now").click();
            assertNull(shownDay());

            pickTime(screen, 9, 0);
            assertEquals("Today", day().text());
            day().click();
            scenario.moveToState(Lifecycle.State.CREATED);
            scenario.moveToState(Lifecycle.State.RESUMED);
            assertEquals("Now", optionPicked(screen));
            assertNull(shownDay());
            pickTime(screen, 9, 1);
            assertEquals("Today", day().text());
        }
    }

    // Yesterday's forgotten 17:00 is done then, and the next one is today's as likely as any
    @Test
    public void afterACheckInWithASwitchedDayTheNextPickIsGuessedAnew() {
        clock.moveToWhereItIs(LocalTime.of(17, 5));
        final LocalDate today = LocalDate.now();
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            pickTime(screen, 17, 0);
            day().click();
            checkIn(2);
            assertEquals(today.minusDays(1).atTime(17, 0), provider.getAll().get(0));
            // What is picked stays, as ever
            assertEquals(inShort(today.minusDays(1)), day().text());
            scenario.recreate();
            settle();
            assertEquals(inShort(today.minusDays(1)), day().text());

            // The picker opens at 17:00, and OK can only mean another one
            openTimePicker(screen).ok();

            assertEquals(LocalTime.of(17, 0), checkInTime(screen));
            assertEquals("Today", day().text());
            checkIn(3);
            assertEquals(today.atTime(17, 0), provider.getAll().get(0));
        }
    }

    // A second tap saves nothing, as the first one has taken the minute. It was used all the same.
    @Test
    public void aSecondCheckInForTheSamePickDoesNotKeepItsDay() {
        clock.moveToWhereItIs(LocalTime.of(17, 5));
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            pickTime(screen, 17, 0);
            day().click();
            checkIn(2);
            checkIn(2);
            assertNotNull(ShadowToast.getTextOfLatestToast());

            pickTime(screen, 9, 0);

            assertEquals("Today", day().text());
        }
    }

    // The save takes a while, behind an import say. The time that the user sets in the meantime
    // is for the next check-in already, and so it is after a rotation.
    @Test
    public void theNextPickIsGuessedAnewAlsoWhileTheCheckInIsStillBeingSaved() throws Exception {
        clock.moveToWhereItIs(LocalTime.of(17, 5));
        for (boolean rotated : new boolean[] {false, true}) {
            try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
                pickTime(screen, 17, 0);
                day().click();
                final CountDownLatch otherWork = MyTimeMainActivityDeleteTest.occupyTheDatabaseThread();
                try {
                    screen.button("Check In").click();
                    if (rotated) {
                        scenario.recreate();
                        settle();
                    }
                    openTimePicker(screen).set(9, 0);
                } finally {
                    otherWork.countDown();
                }
                waitUntil("the check-in to be saved", () -> provider.getAll().size() == 2);
                timePicker(screen).ok();
                assertEquals("rotated: " + rotated, "Today", day().text());
            }
            assertTrue(provider.deleteCheckIn(provider.getAllSaved().get(0).getId()));
        }
    }

    // And while it is not known yet that its minute is taken
    @Test
    public void aSwitchedDayStaysWhenItsMinuteTurnsOutToBeTaken() throws Exception {
        clock.moveToWhereItIs(LocalTime.of(17, 5));
        final LocalDate yesterday = LocalDate.now().minusDays(1);
        assertTrue(CheckIns.save(provider, yesterday.atTime(17, 0)));
        for (boolean rotated : new boolean[] {false, true}) {
            try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
                pickTime(screen, 17, 0);
                day().click();
                final CountDownLatch otherWork = MyTimeMainActivityDeleteTest.occupyTheDatabaseThread();
                try {
                    screen.button("Check In").click();
                    if (rotated) {
                        // Where Check In can be tapped again
                        scenario.recreate();
                        settle();
                        screen.button("Check In").click();
                    }
                    openTimePicker(screen).set(17, 1);
                } finally {
                    otherWork.countDown();
                }
                // Its turn comes after the save
                MyTimeMainActivityDeleteTest.occupyTheDatabaseThread().countDown();
                timePicker(screen).ok();
                assertEquals("rotated: " + rotated, inShort(yesterday), day().text());
            }
        }
    }

    // Its minute is taken, so the user goes on to the next: of the same day
    @Test
    public void aSwitchedDayStaysWhenItsMinuteWasTaken() {
        clock.moveToWhereItIs(LocalTime.of(17, 5));
        final LocalDate yesterday = LocalDate.now().minusDays(1);
        assertTrue(CheckIns.save(provider, yesterday.atTime(17, 0)));
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            pickTime(screen, 17, 0);
            day().click();
            screen.button("Check In").click();
            waitUntil("the button", () -> screen.button("Check In").isEnabled());
            // For another day than the one that is seen in the list now
            assertEquals("Already checked in at 17:00 on " + inFull(yesterday), ShadowToast.getTextOfLatestToast());

            pickTime(screen, 17, 1);

            assertEquals(inShort(yesterday), day().text());
            checkIn(3);
            assertEquals(yesterday.atTime(17, 1), provider.getAll().get(0));
        }
    }

    // One of these three also when the app has been open for days
    @Test
    public void aDayLongPastIsSwitchedToToday() {
        final LocalDate today = LocalDate.now();
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            pickTime(screen, 9, 0);
            recreateWith(scenario, state -> state.putString("checkInTime", today.minusDays(4) + "T09:00"));
            assertEquals(inShort(today.minusDays(4)), day().text());
            day().click();
            assertEquals("Today", day().text());
        }
    }

    // "+1 min" and "−1 min" have the day that the clock gives them: it is shown, and
    // there is nothing to switch
    @Test
    public void theDayOfAMinuteFromNowIsNotSwitched() {
        clock.moveToWhereItIs(LocalTime.of(0, 0));
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            screen.button("−1 min").click();
            assertNotNull(shownDay());
            assertEquals(5, screen.tagged(com.harringa.mytime.ui.TestTags.CHECK_IN_BAR).clickables().size());
            openTimePicker(screen).ok();
            assertEquals(6, screen.tagged(com.harringa.mytime.ui.TestTags.CHECK_IN_BAR).clickables().size());
        }
    }

    @Test
    public void talkBackReadsTheDayAndOffersToSwitchIt() {
        final LocalDate today = LocalDate.now();
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            pickTime(screen, 9, 0);
            LocalDate shown = today;
            for (LocalDate next : List.of(today.minusDays(1), today.plusDays(1), today)) {
                final AccessibilityNodeInfoCompat day = day().forTalkBack();
                final List<AccessibilityNodeInfoCompat> parts = day().insideForTalkBack();
                assertTrue(parts.stream().anyMatch(part -> "android.widget.Button".contentEquals(part.getClassName())));
                assertTrue(day.isVisibleToUser());
                // In full, and once
                assertEquals(List.of(shown.equals(today) ? "Today" : inFull(shown)), Stream.concat(Stream.of(day), parts.stream())
                        .map(part -> part.getContentDescription() != null ? part.getContentDescription() : part.getText())
                        .filter(Objects::nonNull).map(String::valueOf).collect(Collectors.toList()));
                shown = next;
                assertEquals("switch to " + inFull(next), day.getActionList().stream()
                        .filter(action -> action.getId() == AccessibilityNodeInfoCompat.ACTION_CLICK)
                        .map(action -> String.valueOf(action.getLabel())).findFirst().orElse(null));
                // And says the new one by itself
                assertEquals(View.ACCESSIBILITY_LIVE_REGION_POLITE, day.getLiveRegion());
                day().accessibilityClick();
            }
            assertEquals("Today", day().text());
        }
    }

    @Test
    public void theDayIsSwitchedWithAKeyboard() {
        screen.isUsedWithAKeyboard();
        final LocalDate today = LocalDate.now();
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            pickTime(screen, 9, 0);
            screen.button("+1 min").focus();
            screen.button("+1 min").press("Tab");
            assertTrue(day().hasFocus());

            day().press("Enter");

            assertEquals(inShort(today.minusDays(1)), day().text());
            assertTrue(day().hasFocus());
            day().press("Tab");
            assertTrue(screen.button("Check In").hasFocus());
        }
    }

    @Test
    public void theDayIsLargeEnoughToTap() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            pickTime(screen, 9, 0);
            final int[] target = day().touchBounds();
            final float density = context.getResources().getDisplayMetrics().density;
            assertTrue(target[2] - target[0] >= 48 * density);
            assertTrue(target[3] - target[1] >= 48 * density);
            for (String other : List.of("−1 min", "+1 min", "Check In")) {
                assertFalse(other, ThemeTest.overlap(target, screen.button(other).touchBounds()));
            }
        }
    }

    // The second tap of a double tap on OK, which is above it
    @Test
    public void aSecondTapOnOkDoesNotSwitchTheDay() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            pickTime(screen, 9, 0);
            final TimePickerDialog picker = openTimePicker(screen);
            final long tapped = SystemClock.uptimeMillis();
            picker.okButton().click();
            day().getsATapMadeAt(tapped + lateForASecondTap(), tapped + lateForASecondTap() + 50);
            assertEquals("Today", day().text());
        }
    }

    /** The button with the day of a custom time. */
    private Node day() {
        return screen.button(shownDay());
    }

    // ---- The size of the screen ----

    // There is no room for the dial on a phone on its side: the two fields, and no button to
    // go to a dial that would be cut off
    @Test
    @Config(qualifiers = PickerScreens.LOW)
    public void aLowScreenGetsTheFieldsToTypeIn() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            final TimePickerDialog picker = openTimePicker(screen);

            assertFalse(picker.showsTheDial());
            assertFalse(picker.canSwitch());

            picker.typeHour("09");
            picker.typeMinute("20");
            picker.tapPeriod("PM");
            picker.ok();
            assertEquals(LocalTime.of(21, 20), checkInTime(screen));
        }
    }

    // Large text on a small screen, or on a phone on its side, leaves little room. The bar must
    // not take all of it: the list has room for a day, and the option that is picked is in view.
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void theBarLeavesRoomForTheListWhereTextIsLargeAndTheScreenSmall() {
        clock.moveToWhereItIs(LocalTime.of(0, 10));
        for (String size : List.of("w320dp-h480dp-port-mdpi", "w360dp-h560dp-port-mdpi", "w569dp-h320dp-land-mdpi")) {
            RuntimeEnvironment.setQualifiers(size);
            RuntimeEnvironment.setFontScale(2f);
            try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
                scenario.onActivity(activity -> SystemInsets.give(activity.getWindow(), 24, 24, 0, 0));
                screen.settle();
                assertPickedOptionIsInView(size);
                screen.button("−1 min").scrollIntoView();
                screen.button("−1 min").click();
                assertPickedOptionIsInView(size);
                screen.button("Custom").scrollIntoView();
                pickTime(screen, 23, 30);

                assertPickedOptionIsInView(size);
                assertNotNull(shownDay());
                final int bar = screen.tagged(com.harringa.mytime.ui.TestTags.CHECK_IN_BAR).bounds()[1];
                final int list = screen.tagged(com.harringa.mytime.ui.TestTags.CHECK_IN_LIST).bounds()[1];
                assertTrue(size + ": the list has " + (bar - list), bar - list >= 80);
                assertFalse(screen.button("Check In").isPartlyHidden());
            }
        }
    }

    private void assertPickedOptionIsInView(String size) {
        final Node picked = screen.button(optionPicked(screen));
        assertFalse(size + ": " + picked.text() + " is partly hidden", picked.isPartlyHidden());
    }

    // ---- Rotation, and leaving the app ----

    // On its side the fields are in another place, beside OK, and they are the same ones there
    @Test
    public void theFieldsShowWhatWasTypedLastHoweverOftenThePhoneIsTurned() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            openTimePicker(screen).set(9, 20);
            int minute = 40;
            for (String size : List.of(PickerScreens.LOW, PickerScreens.PHONE, PickerScreens.LOW, PickerScreens.PHONE)) {
                RuntimeEnvironment.setQualifiers(size);
                scenario.recreate();
                final TimePickerDialog picker = timePicker(screen);
                assertNotNull(picker);
                assertFalse(picker.showsTheDial());
                assertEquals(size, String.valueOf(minute == 40 ? 20 : minute - 1), picker.minuteField().typed());
                picker.typeMinute(String.valueOf(minute++));
            }
            readTheDialog();
            assertEquals("43", timePicker(screen).minuteField().typed());
            timePicker(screen).ok();
            assertEquals(LocalTime.of(9, 43), checkInTime(screen));
        }
    }

    // The time that is being set, and the way it is set, are still there after a rotation
    @Test
    public void aRotationKeepsThePickerOpenWithTheTimeThatIsBeingSet() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            openTimePicker(screen).set(16, 45);

            scenario.recreate();

            final TimePickerDialog picker = timePicker(screen);
            assertNotNull("the time picker is gone", picker);
            assertFalse(picker.showsTheDial());
            assertEquals("04", picker.hourField().typed());
            assertEquals("45", picker.minuteField().typed());
            assertEquals("Now", optionPicked(screen));
            readTheDialog();
            picker.ok();
            assertEquals(LocalTime.of(16, 45), checkInTime(screen));
        }
    }

    // On the dial, the hour has been set and the minute is next
    @Test
    public void aRotationKeepsTheDialAtTheMinute() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            pickTime(screen, 16, 45);
            final TimePickerDialog before = openTimePicker(screen);
            before.tapOnTheDial("7 o'clock");

            scenario.recreate();

            final TimePickerDialog picker = timePicker(screen);
            assertNotNull("the time picker is gone", picker);
            assertTrue(picker.showsTheDial());
            readTheDialog();
            picker.tapOnTheDial("30 minutes");
            picker.ok();
            assertEquals(LocalTime.of(19, 30), checkInTime(screen));
        }
    }

    // The fields bring back what was typed by themselves. The picker must know it for what it
    // is: "75" on the screen and OK for the minute before it was typed would save another time
    // than is shown.
    @Test
    public void aTimeThatThereIsNotCannotBeConfirmedAfterARotationEither() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            final TimePickerDialog opened = openTimePicker(screen);
            opened.set(8, 30);
            opened.typeMinute("75");

            scenario.recreate();

            final TimePickerDialog picker = timePicker(screen);
            assertNotNull("the time picker is gone", picker);
            assertEquals("75", picker.minuteField().typed());
            assertFalse(picker.okButton().isEnabled());
            readTheDialog();
            picker.typeMinute("50");
            picker.ok();
            assertEquals(LocalTime.of(8, 50), checkInTime(screen));
        }
    }

    // A picker left open yesterday must not offer yesterday's time today
    @Test
    public void thePickerIsClosedWhenTheUserComesBackToTheApp() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            openTimePicker(screen).set(16, 45);

            scenario.moveToState(Lifecycle.State.CREATED);
            scenario.moveToState(Lifecycle.State.RESUMED);

            assertNull(timePicker(screen));
            assertEquals("Now", optionPicked(screen));
            assertShows(0);
            // Nothing is left of it that keeps Check In from working
            readTheDialog();
            checkIn(2);
        }
    }

    // Nor when the system closed the app in the meantime, to have its memory
    @Test
    public void thePickerOfAnEarlierStayIsNotBroughtBack() {
        final ActivityController<MyTimeMainActivity> first =
                Robolectric.buildActivity(MyTimeMainActivity.class).setup();
        openTimePicker(screen).set(16, 45);
        final Bundle savedState = new Bundle();
        first.pause().stop().saveInstanceState(savedState).destroy();

        final ActivityController<MyTimeMainActivity> recreated =
                Robolectric.buildActivity(MyTimeMainActivity.class).create(savedState).start();
        try {
            recreated.restoreInstanceState(savedState).postCreate(savedState).resume().visible();
            screen.settle();

            assertNull(timePicker(screen));
            assertEquals("Now", optionPicked(screen));
        } finally {
            recreated.pause().stop().destroy();
        }
    }

    // ---- Taps that arrive at the wrong moment ----

    // The second tap of a double tap on Custom is on the picker that has just opened there
    @Test
    public void aSecondTapOnCustomDoesNotAnswerThePicker() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            final long tapped = SystemClock.uptimeMillis();
            screen.button("Custom").click();
            final TimePickerDialog picker = timePicker(screen);
            assertNotNull("no time picker opened", picker);
            letPassSince(tapped, lateForASecondTap());

            final long down = SystemClock.uptimeMillis();
            picker.cancelButton().getsAFingerThatWentDownAt(down);
            readTheDialog();
            picker.cancelButton().getsThatFingerLiftedAt(down, SystemClock.uptimeMillis());

            assertTrue(picker.isShowing());

            picker.cancelButton().click();
            assertFalse(picker.isShowing());
        }
    }

    // It may reach the app late, while that is busy. It is a second tap all the same, by when
    // it was made.
    @Test
    public void aSecondTapOnCustomDoesNotAnswerThePickerHoweverLateTheAppGetsIt() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            screen.button("Custom").click();
            final long opened = SystemClock.uptimeMillis();
            final TimePickerDialog picker = timePicker(screen);
            final int doubleTap = ViewConfiguration.getDoubleTapTimeout();
            letPassSince(opened, 3L * doubleTap);

            picker.cancelButton().getsATapMadeAt(opened, opened + 50);
            assertTrue(picker.isShowing());

            picker.cancelButton().getsATapMadeAt(opened + doubleTap, opened + doubleTap + 50);
            assertFalse(picker.isShowing());
        }
    }

    // Nothing opens where the picker was, but the screen under it is there: the second tap of
    // a double tap on OK or Cancel can land on Check In, or on another option
    @Test
    public void aSecondTapOnOkDoesNotCheckIn() {
        assertASecondTapDoesNothing("OK", "Check In");
    }

    @Test
    public void aSecondTapOnCancelDoesNotCheckIn() {
        assertASecondTapDoesNothing("Cancel", "Check In");
    }

    @Test
    public void aSecondTapOnOkDoesNotPickAnotherOption() {
        assertASecondTapDoesNothing("OK", "−1 min");
    }

    private void assertASecondTapDoesNothing(String firstOn, String secondOn) {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            final TimePickerDialog picker = openTimePicker(screen);
            picker.set(16, 45);
            readTheDialog();
            final Node under = screen.button(secondOn);

            final long tapped = SystemClock.uptimeMillis();
            screen.button(firstOn).click();
            assertFalse(picker.isShowing());
            // Down while it still is a second tap, and up when it pleases
            letPassSince(tapped, lateForASecondTap());
            under.fingerDown();
            readTheDialog();
            under.fingerUp();

            settle();
            assertEquals(List.of(EARLIER_CHECK_IN), provider.getAll());
            assertEquals(firstOn.equals("OK") ? "Custom" : "Now", optionPicked(screen));

            // A tap that is one works as ever
            if (secondOn.equals("Check In")) {
                checkIn(2);
            } else {
                under.click();
                assertEquals(secondOn, optionPicked(screen));
            }
        }
    }

    // An export or import may end while a time is being set. Its message would open under the
    // finger, and be taken for read. It waits, as it does for a question about a delete.
    @Test
    public void aMessageWaitsUntilTheTimeIsPicked() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            final TimePickerDialog picker = openTimePicker(screen);
            picker.set(16, 45);

            anExportFails();
            settle();

            assertTrue(picker.isShowing());
            assertNotNull(timePicker(screen));
            readTheDialog();
            final long tapped = SystemClock.uptimeMillis();
            picker.okButton().click();
            // Nor under the second tap of a double tap on OK
            letPassSince(tapped, lateForASecondTap());
            assertNull(screen.latestMessage());

            waitUntil("the message", () -> screen.latestMessage() != null);
            assertTrue(screen.latestMessage().isShowing());
            assertEquals("Export check-ins", screen.latestMessage().title().text());
            assertEquals(LocalTime.of(16, 45), checkInTime(screen));
        }
    }

    // Also with the picker that a rotation brought back
    @Test
    public void aMessageWaitsForThePickerAlsoAfterARotation() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            openTimePicker(screen);
            anExportFails();
            settle();

            scenario.recreate();
            settle();

            final TimePickerDialog picker = timePicker(screen);
            assertNotNull("a message is over the time picker, or it is gone", picker);
            readTheDialog();
            picker.cancelButton().click();
            waitUntil("the message", () -> screen.latestMessage() != null);
            assertEquals("Export check-ins", screen.latestMessage().title().text());
        }
    }

    // And is not lost when the picker goes with the stay in the app
    @Test
    public void aMessageThatWaitedForThePickerShowsWhenTheUserIsBack() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            openTimePicker(screen);
            anExportFails();
            settle();

            scenario.moveToState(Lifecycle.State.CREATED);
            scenario.moveToState(Lifecycle.State.RESUMED);

            waitUntil("the message", () -> screen.latestMessage() != null);
            assertEquals("Export check-ins", screen.latestMessage().title().text());
        }
    }

    // The other way round: a tap on Custom that was on its way when the message opened
    @Test
    public void thePickerDoesNotOpenOnTopOfAMessage() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            anExportFails();
            waitUntil("the message", () -> screen.latestMessage() != null);
            final Message message = screen.latestMessage();
            assertTrue(message.isShowing());

            screen.button("Custom").click();

            assertNull(timePicker(screen));
            assertTrue(message.isShowing());
            message.ok();
            // At once it would be the second tap of a double tap on OK
            readTheDialog();
            assertNotNull(openTimePicker(screen));
        }
    }

    // Two fingers, or a long press that ends as the picker opens: one question at a time
    @Test
    public void thePickerAndAQuestionAboutADeleteAreNotOpenTogether() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            waitUntil("the list", () -> screen.rowCount() == 1);
            screen.atOnce(
                    screen.button("Custom").whenClicked(),
                    screen.row("01/05/26").whenActionIsChosen("Delete a check-in"));

            assertNotNull(timePicker(screen));
            readTheDialog();
            timePicker(screen).cancel();
            assertNull(timePicker(screen));
            assertNull(screen.latestMessage());

            screen.atOnce(
                    screen.row("01/05/26").whenActionIsChosen("Delete a check-in"),
                    screen.button("Custom").whenClicked());

            assertNull(timePicker(screen));
            assertTrue(screen.latestMessage().isShowing());
            assertEquals("Delete a check-in", screen.latestMessage().title().text());
        }
    }

    // OK and Cancel in the same moment, before the picker is gone: the first one counts
    @Test
    public void onlyTheFirstAnswerToThePickerCounts() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            final TimePickerDialog picker = openTimePicker(screen);
            picker.set(16, 45);

            screen.atOnce(picker.cancelButton().whenClicked(), picker.okButton().whenClicked());

            assertFalse(picker.isShowing());
            assertEquals("Now", optionPicked(screen));
        }
    }

    // ---- With a keyboard ----

    // From the list to the options, along them, to Check In: and Enter picks
    @Test
    public void theOptionsAreGoneThroughWithAKeyboard() {
        screen.isUsedWithAKeyboard();
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            waitUntil("the list", () -> screen.rowCount() == 1);
            final Node list = screen.tagged(com.harringa.mytime.ui.TestTags.CHECK_IN_LIST);
            list.press("Tab");
            assertTrue(list.hasFocus());

            for (String option : List.of("Custom", "−1 min", "Now", "+1 min")) {
                list.press("Tab");
                assertTrue(option, screen.button(option).hasFocus());
            }
            screen.button("+1 min").press("Enter");
            assertEquals("+1 min", optionPicked(screen));
            assertTrue(screen.button("+1 min").hasFocus());

            list.press("Tab");
            assertTrue(screen.button("Check In").hasFocus());
        }
    }

    // Typed, confirmed and saved without a finger on the screen
    @Test
    public void aTimeIsPickedWithAKeyboard() {
        screen.isUsedWithAKeyboard();
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            waitUntil("the list", () -> screen.rowCount() == 1);
            screen.button("Custom").focus();
            // No finger, so no double tap to wait for
            screen.button("Custom").press("Enter");
            final TimePickerDialog picker = timePicker(screen);
            assertNotNull("no time picker opened", picker);
            screen.icon("Switch to text input mode").focus();
            screen.icon("Switch to text input mode").press("Enter");
            assertFalse(picker.showsTheDial());

            // The hour has the focus, and the minute gets it once the hour is there
            assertTrue(picker.hourField().hasFocus());
            picker.typeHour("07");
            assertTrue(picker.minuteField().hasFocus());
            picker.typeMinute("30");
            int tabs = 0;
            while (!picker.okButton().hasFocus()) {
                assertTrue("OK is not reached with Tab", tabs++ < 8);
                picker.okButton().press("Tab");
            }
            picker.okButton().press("Enter");

            assertFalse(picker.isShowing());
            assertEquals(LocalTime.of(checkInTime(screen).getHour() < 12 ? 7 : 19, 30), checkInTime(screen));
            // And goes on from where it was
            assertTrue(screen.button("Custom").hasFocus());
        }
    }

    // ---- Helpers ----

    private ActivityScenario<MyTimeMainActivity> launch() {
        return ActivityScenario.launch(MyTimeMainActivity.class);
    }

    private void checkIn(int saved) {
        screen.button("Check In").click();
        waitUntil("the check-in to be saved", () -> provider.getAll().size() == saved);
        waitUntil("the button to be enabled again", () -> screen.button("Check In").isEnabled());
    }

    /** When the minute that the clock shows began. */
    private static Instant thisMoment() {
        return ZonedDateTime.now().truncatedTo(ChronoUnit.MINUTES).toInstant();
    }

    private static LocalDateTime thisMinute() {
        return LocalDateTime.now().truncatedTo(ChronoUnit.MINUTES);
    }

    // The clock goes on while a test runs, sometimes to the next minute
    private static void assertBetween(LocalDateTime earliest, LocalDateTime time, LocalDateTime latest) {
        assertTrue(time + " is before " + earliest, !time.isBefore(earliest));
        assertTrue(time + " is after " + latest, !time.isAfter(latest));
    }

    /** That the time shown is this many minutes from now, or one less if the clock has just moved on. */
    private void assertShows(int minutesFromNow) {
        final LocalTime shown = checkInTime(screen);
        final long behind = Math.floorMod(
                ChronoUnit.MINUTES.between(shown, thisMinute().plusMinutes(minutesFromNow).toLocalTime()), 24 * 60);
        assertTrue("shows " + shown + " for " + minutesFromNow + " from " + thisMinute(), behind <= 1);
        if (behind == 1) {
            assertTrue("shows the minute before", LocalTime.now().getSecond() < 30);
        }
    }

    private void anExportFails() {
        TransferOutcomes.of(context).add(TransferOutcome.ExportFailed.INSTANCE);
    }

    private static List<String> textsOf(List<Node> nodes) {
        final List<String> texts = new ArrayList<>();
        for (Node node : nodes) {
            texts.add(node.text());
        }
        return Collections.unmodifiableList(texts);
    }

    private static long lateForASecondTap() {
        return ViewConfiguration.getDoubleTapTimeout() * 2L / 3;
    }

    private static void readTheDialog() {
        letPass(ViewConfiguration.getDoubleTapTimeout());
    }

    private static void letPass(long millis) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(millis));
    }

    private static void letPassSince(long since, long millis) {
        final long left = since + millis - SystemClock.uptimeMillis();
        assertTrue("it is later than that already, by " + -left, left >= 0);
        letPass(left);
    }

    private static void settle() {
        final long[] rounds = {0};
        waitUntil("three rounds", () -> ++rounds[0] > 3);
    }
}
