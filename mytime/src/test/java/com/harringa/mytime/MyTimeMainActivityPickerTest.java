package com.harringa.mytime;

import static com.harringa.mytime.testing.CheckIns.withoutZone;
import static com.harringa.mytime.testing.TimePickerDialogKt.checkInDay;
import static com.harringa.mytime.testing.DatePickerDialogKt.dayButton;
import static com.harringa.mytime.testing.DatePickerDialogKt.pickDay;
import static com.harringa.mytime.testing.TimePickerDialogKt.checkInTime;
import static com.harringa.mytime.testing.TimePickerDialogKt.openTimePicker;
import static com.harringa.mytime.testing.TimePickerDialogKt.isForNow;
import static com.harringa.mytime.testing.TimePickerDialogKt.pickTime;
import static com.harringa.mytime.testing.DaySheetOnScreenKt.daySheet;
import static com.harringa.mytime.testing.TimePickerDialogKt.timeButton;
import static com.harringa.mytime.testing.TimePickerDialogKt.timePicker;
import static com.harringa.mytime.testing.Waits.waitUntil;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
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
import android.view.ViewConfiguration;

import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;
import androidx.lifecycle.Lifecycle;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;

import com.harringa.mytime.repository.CheckInContentProvider;
import com.harringa.mytime.testing.CheckIns;
import com.harringa.mytime.testing.Databases;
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
import java.util.TimeZone;
import java.util.concurrent.CountDownLatch;
import java.util.function.Consumer;

/**
 * What a check-in is for: the three things to pick from under the list, and the time, which opens
 * the time picker. The day is in {@link MyTimeMainActivityOtherDayTest}. That a pick lasts as long as the stay
 * in the app is in {@link MyTimeMainActivityTest}.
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

    // ---- Now, and a minute from it ----

    // Day and time first, and then in the order of time. Now is picked: a check-in is one tap.
    @Test
    public void startsWithNow() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            int left = 0;
            for (Node button : controls()) {
                assertTrue(button.text(), button.bounds()[0] > left);
                left = button.bounds()[0];
            }
            assertTrue(isForNow(screen));
        }
    }

    // Now is on or off. The two beside it do something, and are neither.
    @Test
    public void talkBackIsToldWhetherItIsForNow() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            for (Node button : controls()) {
                assertTrue(button.insideForTalkBack().stream()
                        .anyMatch(part -> "android.widget.Button".contentEquals(part.getClassName())));
                assertTrue(button.forTalkBack().isEnabled());
                assertEquals(button.text().equals("Now"), button.forTalkBack().isChecked());
            }
            screen.button("−1 min").click();
            for (Node button : controls()) {
                assertFalse(button.text(), button.forTalkBack().isChecked());
            }
        }
    }

    // The short labels leave the list more room. TalkBack has room for all of it, after what
    // is on the button: "tap plus 1 min" only works if the spoken name has it.
    @Test
    public void talkBackSaysInWordsWhatTheShortLabelsMean() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            assertEquals("+1 min, 1 minute later", screen.button("+1 min").contentDescription());
            assertNull(screen.button("Now").contentDescription());
            assertEquals("−1 min, 1 minute earlier", screen.button("−1 min").contentDescription());
        }
    }

    // The button says the time that it saves. The one that changes it says it to TalkBack too, after
    // what is on it, for "tap Time" to work.
    @Test
    public void theTimeOfTheCheckInIsShownAndTalkBackIsToldWhatItIs() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            pickTime(screen, 7, 5);

            assertEquals("Today, 7:05 AM", screen.checkInWhen());
            assertEquals("Time, 7:05 AM", spokenTime());
            assertEquals("change the time", clickLabel(timeButton(screen)));
        }
    }

    @Test
    public void theTimeIsShownAsTheSystemsClockIs() {
        Settings.System.putString(context.getContentResolver(), Settings.System.TIME_12_24, "24");
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            pickTime(screen, 19, 5);

            assertEquals("Today, 19:05", screen.checkInWhen());
        }
    }

    @Test
    public void nowSavesTheMinuteItIs() {
        assertSaves(0, "−1 min", "Now");
    }

    // However often, and it is that minute which is saved
    @Test
    public void eachTapMovesTheTimeByAMinute() {
        assertSaves(-3, "−1 min", "−1 min", "−1 min");
    }

    @Test
    public void aMinuteAfterSavesTheMinuteAfterThisOne() {
        assertSaves(1, "+1 min");
    }

    // The two cancel out, and what is left is now, which goes on with the clock
    @Test
    public void backAtTheMinuteThatItIsItIsNowAgain() {
        assertSaves(0, "+1 min", "+1 min", "−1 min", "−1 min");
    }

    private void assertSaves(int minutesFromNow, String... taps) {
        waitForAMinuteWithTimeLeft();
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            for (String tap : taps) {
                // With no wait in between
                screen.button(tap).click();
            }

            assertEquals(minutesFromNow == 0, isForNow(screen));
            assertShows(minutesFromNow);
            final LocalDateTime before = thisMinute();
            checkIn(2);
            final LocalDateTime saved = provider.getAll().get(0);
            assertBetween(before.plusMinutes(minutesFromNow), saved, thisMinute().plusMinutes(minutesFromNow));
            assertEquals(0, saved.getSecond());
        }
    }

    // A time that is set is moved, and not given up for one of today
    @Test
    public void aTimeThatIsSetIsMovedByAMinuteToo() {
        final LocalDate yesterday = LocalDate.now().minusDays(1);
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            pickTime(screen, 17, 0);
            pickDay(screen, yesterday);
            screen.button("−1 min").click();
            assertEquals(inShort(yesterday) + ", 4:59 PM", screen.checkInWhen());
            screen.button("+1 min").click();
            screen.button("+1 min").click();
            assertEquals(inShort(yesterday) + ", 5:01 PM", screen.checkInWhen());

            screen.button("Now").click();
            assertTrue(isForNow(screen));
            assertEquals("Today", shownDay());
        }
    }

    // The app may stay open: "now" is when the button is tapped, not when the screen came up
    @Test
    public void nowIsWhenCheckInIsTapped() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            clock.letPassOnTheClock(Duration.ofHours(5));
            letPass(60_000);
            screen.settle();

            final LocalDateTime before = thisMinute();
            checkIn(2);

            assertBetween(before, provider.getAll().get(0), thisMinute());
        }
    }

    // What it says can change while a finger is on the button: the clock goes on. Checking out at
    // 11:59 PM must not become checking in at midnight. (Here another finger changes it, as the
    // test cannot have the clock go on by itself.)
    @Test
    public void whatIsSavedIsWhatWasOnTheButtonWhenTheFingerWentDown() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            pickTime(screen, 11, 30);
            final long down = SystemClock.uptimeMillis();
            screen.checkInButton().getsAFingerThatWentDownAt(down);
            screen.button("+1 min").accessibilityClick();
            assertEquals("Today, 11:31 AM", screen.checkInWhen());

            screen.checkInButton().getsThatFingerLiftedAt(down, SystemClock.uptimeMillis());

            waitUntil("the check-in", () -> provider.getAll().size() == 2);
            assertEquals(LocalDate.now().atTime(11, 30), provider.getAll().get(0));
        }
    }

    // What is shown is what Check In saves, so now goes on with the clock, and a time that is set
    // does not
    @Test
    public void onlyNowKeepsUpWithTheClock() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            clock.letPassOnTheClock(Duration.ofHours(1));
            letPass(60_000);
            screen.settle();
            assertShows(0);

            screen.button("−1 min").click();
            final LocalTime shown = checkInTime(screen);
            clock.letPassOnTheClock(Duration.ofHours(1));
            letPass(60_000);
            screen.settle();
            assertEquals(shown, checkInTime(screen));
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

            assertFalse(isForNow(screen));
            assertShows(-1);

            scenario.moveToState(Lifecycle.State.CREATED);
            scenario.moveToState(Lifecycle.State.RESUMED);

            assertTrue(isForNow(screen));
            assertShows(0);
        }
    }

    // ---- Another time ----

    @Test
    public void aCustomTimeIsTheOneCheckInSaves() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            pickTime(screen, 16, 45);

            assertNull(timePicker(screen));
            assertFalse(isForNow(screen));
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

            assertFalse(isForNow(screen));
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
            assertFalse(isForNow(screen));

            cancelled.cancel();

            assertNull(timePicker(screen));
            assertFalse(isForNow(screen));
            assertShows(1);

            final TimePickerDialog left = openTimePicker(screen);
            left.set(3, 33);
            left.back();
            assertNull(timePicker(screen));
            assertFalse(isForNow(screen));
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

            assertFalse(isForNow(screen));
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

    // ---- The day is shown ----

    @Test
    public void theDayIsShownNextToATimeOfYesterday() {
        clock.moveToWhereItIs(LocalTime.of(0, 10));
        final LocalDate yesterday = LocalDate.now().minusDays(1);
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            assertEquals("Today", shownDay());

            pickTime(screen, 23, 30);

            assertEquals(LocalTime.of(23, 30), checkInTime(screen));
            assertEquals(inShort(yesterday), shownDay());
            assertEquals("Time, 11:30 PM", spokenTime());
            checkIn(2);
            assertEquals(yesterday.atTime(23, 30), provider.getAll().get(0));

            assertEquals("Today", shownDay());
            assertEquals("Time, 12:10 AM", spokenTime());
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
            assertEquals("Today", shownDay());
            screen.button("−1 min").click();
            screen.button("−1 min").click();

            clock.letPassOnTheClock(Duration.ofMinutes(1));
            theNextMinuteStarts();
            assertEquals(LocalTime.of(23, 57), checkInTime(screen));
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
            assertTrue(total, total.matches("\\d+h \\d\\dm"));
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

    /** The day that is shown with the time of the check-in. */
    private String shownDay() {
        return checkInDay(screen);
    }

    /** What a tap on it does, as TalkBack is told: "double-tap to ...". */
    private static String clickLabel(Node button) {
        return button.forTalkBack().getActionList().stream()
                .filter(action -> action.getId() == AccessibilityNodeInfoCompat.ACTION_CLICK)
                .map(action -> String.valueOf(action.getLabel())).findFirst().orElse(null);
    }

    private String spokenTime() {
        return timeButton(screen).texts().get(0).contentDescription().replace('\u202f', ' ');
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
            assertFalse(isForNow(screen));
            checkIn(2);
            assertEquals(minute.minusSeconds(60), provider.getAllInstants().get(0));
        }
    }

    // The two are an hour apart, and not one check-in twice
    @Test
    public void theHourThatComesTwiceCountsTwice() {
        clock.moveToWhereTheClocksChange(LocalTime.of(1, 30), false, true);
        final Instant minute = thisMoment();
        assertEquals(2, provider.saveCheckIns(withoutZone(List.of(
                minute.minusSeconds(60 * 60), minute.minusSeconds(40 * 60)))));
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            screen.button("Now").click();
            checkIn(4);
            screen.button("+1 min").click();
            checkIn(5);

            waitUntil("today's row", () -> screen.allTagged(com.harringa.mytime.ui.TestTags.DAY_TIMES)
                    .get(0).text().equals("1:30 – 1:50 AM    1:30 – 1:31 AM"));
            assertEquals("0h 21m", screen.allTagged(com.harringa.mytime.ui.TestTags.DAY_TOTAL).get(0).text());
        }
    }

    // ---- After it is saved ----

    // Yesterday's forgotten 17:00 is done then. Whoever taps Check In next is thinking of now.
    @Test
    public void afterACheckInItIsForNowAgain() {
        final LocalDate yesterday = LocalDate.now().minusDays(1);
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            pickTime(screen, 17, 0);
            pickDay(screen, yesterday);
            checkIn(2);

            assertEquals(yesterday.atTime(17, 0), provider.getAll().get(0));
            assertTrue(isForNow(screen));
            assertEquals("Today", shownDay());
            assertShows(0);

            screen.button("+1 min").click();
            checkIn(3);
            assertTrue(isForNow(screen));

            // Also when the phone is turned, which does not bring it back
            scenario.recreate();
            settle();
            assertTrue(isForNow(screen));
            // And once: the same picked again is picked
            screen.button("+1 min").click();
            scenario.recreate();
            settle();
            assertFalse(isForNow(screen));
        }
    }

    // The save takes a while, behind an import say, and the phone is turned in the meantime
    @Test
    public void itIsForNowAgainAlsoWhenThePhoneIsTurnedBeforeItIsSaved() throws Exception {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            pickTime(screen, 17, 0);
            pickDay(screen, LocalDate.now().minusDays(1));
            final CountDownLatch otherWork = Databases.occupyTheDatabaseThread();
            try {
                screen.checkInButton().click();
                // Not before there is a check-in
                assertEquals(LocalTime.of(17, 0), checkInTime(screen));
                scenario.recreate();
                settle();
                assertEquals(LocalTime.of(17, 0), checkInTime(screen));
            } finally {
                otherWork.countDown();
            }
            waitUntil("now", () -> isForNow(screen));
            assertEquals("Today", shownDay());
        }
    }

    // What the user has picked in the meantime is for the next check-in, and stays
    @Test
    public void whatIsPickedWhileTheCheckInIsBeingSavedStays() throws Exception {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            final CountDownLatch otherWork = Databases.occupyTheDatabaseThread();
            try {
                screen.checkInButton().click();
                screen.button("+1 min").click();
            } finally {
                otherWork.countDown();
            }
            waitUntil("the check-in to be saved", () -> provider.getAll().size() == 2);
            waitUntil("the button", () -> screen.checkInButton().isEnabled());
            assertFalse(isForNow(screen));
        }
    }

    // As it was not saved, the user puts right what is picked: the next minute, of the same day
    @Test
    public void whatIsPickedStaysWhenItsMinuteWasTaken() {
        clock.moveToWhereItIs(LocalTime.of(17, 5));
        final LocalDate yesterday = LocalDate.now().minusDays(1);
        assertTrue(CheckIns.save(provider, yesterday.atTime(17, 0)));
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            pickTime(screen, 17, 0);
            pickDay(screen, yesterday);
            assertEquals("Already saved", screen.checkInAction());
            assertFalse(screen.checkInButton().isEnabled());
            screen.checkInButton().click();
            settle();
            assertEquals(LocalTime.of(17, 0), checkInTime(screen));

            pickTime(screen, 17, 1);

            assertEquals(inShort(yesterday), shownDay());
            checkIn(3);
            assertEquals(yesterday.atTime(17, 1), provider.getAll().get(0));
        }
    }

    // The time picker can be opened on what is being saved. The time that is set in it is for the
    // next check-in already, and so it is after a rotation.
    @Test
    public void theNextPickIsGuessedAnewAlsoWhileTheCheckInIsStillBeingSaved() throws Exception {
        clock.moveToWhereItIs(LocalTime.of(17, 5));
        for (boolean rotated : new boolean[] {false, true}) {
            try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
                pickTime(screen, 17, 0);
                pickDay(screen, LocalDate.now().minusDays(1));
                final CountDownLatch otherWork = Databases.occupyTheDatabaseThread();
                try {
                    screen.checkInButton().click();
                    if (rotated) {
                        scenario.recreate();
                        settle();
                    }
                    openTimePicker(screen).set(9, 0);
                } finally {
                    otherWork.countDown();
                }
                waitUntil("the check-in to be saved", () -> provider.getAll().size() == 2);
                settle();
                timePicker(screen).ok();
                assertEquals("rotated: " + rotated, "Today", shownDay());
                assertEquals(LocalTime.of(9, 0), checkInTime(screen));
            }
            assertTrue(provider.deleteCheckIn(provider.getAllSaved().get(0).getId()));
        }
    }

    // And while it is not known yet that its minute is taken
    @Test
    public void aDayThatWasPickedStaysWhenItsMinuteTurnsOutToBeTaken() throws Exception {
        clock.moveToWhereItIs(LocalTime.of(17, 5));
        final LocalDate yesterday = LocalDate.now().minusDays(1);
        assertTrue(CheckIns.save(provider, yesterday.atTime(17, 0)));
        for (boolean rotated : new boolean[] {false, true}) {
            try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
                pickTime(screen, 17, 0);
                pickDay(screen, yesterday);
                final CountDownLatch otherWork = Databases.occupyTheDatabaseThread();
                try {
                    screen.checkInButton().click();
                    if (rotated) {
                        // Where Check In can be tapped again
                        scenario.recreate();
                        settle();
                        screen.checkInButton().click();
                    }
                    openTimePicker(screen).set(17, 1);
                } finally {
                    otherWork.countDown();
                }
                // Its turn comes after the save
                Databases.occupyTheDatabaseThread().countDown();
                timePicker(screen).ok();
                assertEquals("rotated: " + rotated, inShort(yesterday), shownDay());
            }
        }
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
                screen.button("−1 min").scrollIntoView();
                screen.button("−1 min").click();
                pickTime(screen, 23, 30);

                assertNotEquals("Today", shownDay());
                final int bar = screen.tagged(com.harringa.mytime.ui.TestTags.CHECK_IN_BAR).bounds()[1];
                final int list = screen.tagged(com.harringa.mytime.ui.TestTags.CHECK_IN_LIST).bounds()[1];
                assertTrue(size + ": the list has " + (bar - list), bar - list >= 80);
                assertFalse(screen.checkInButton().isPartlyHidden());
            }
        }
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
            assertTrue(isForNow(screen));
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
            assertTrue(isForNow(screen));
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
            assertTrue(isForNow(screen));
        } finally {
            recreated.pause().stop().destroy();
        }
    }

    // ---- Taps that arrive at the wrong moment ----

    // The second tap of a double tap on the time is on the picker that has just opened there
    @Test
    public void aSecondTapOnTheTimeDoesNotAnswerThePicker() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            final long tapped = SystemClock.uptimeMillis();
            timeButton(screen).click();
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
    public void aSecondTapOnTheTimeDoesNotAnswerThePickerHoweverLateTheAppGetsIt() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            timeButton(screen).click();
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
        assertASecondTapDoesNothing("OK", "the big one");
    }

    @Test
    public void aSecondTapOnCancelDoesNotCheckIn() {
        assertASecondTapDoesNothing("Cancel", "the big one");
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
            final Node under = secondOn.equals("the big one") ? screen.checkInButton() : screen.button(secondOn);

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
            assertEquals(!firstOn.equals("OK"), isForNow(screen));
            final LocalTime shown = checkInTime(screen);

            // A tap that is one works as ever
            if (secondOn.equals("the big one")) {
                checkIn(2);
            } else {
                under.click();
                assertEquals(shown.minusMinutes(1), checkInTime(screen));
            }
        }
    }

    // An export or import may end while a time is being set. Its message would open under the
    // finger, and be taken for read. It waits, as it does for the sheet of a day.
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

    // Enter may be down when a message opens, held on Check In or on a day. What comes of the key
    // from then on is no click on the message's button, which would count as having read it.
    @Test
    public void aKeyHeldSinceBeforeAMessageOpenedDoesNotReadIt() {
        screen.isUsedWithAKeyboard();
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            anExportFails();
            waitUntil("the message", () -> screen.latestMessage() != null);
            final Message message = screen.latestMessage();
            final Node ok = message.button("OK");
            ok.focus();
            assertTrue(ok.hasFocus());

            ok.getsTheRestOfAHeldKey("Enter");
            settle();
            assertTrue(message.isShowing());
            assertEquals(1, TransferOutcomes.of(context).getUnseen().getValue().size());

            // A key that goes down on OK is the user's OK
            ok.press("Enter");
            waitUntil("the message to close", () -> !message.isShowing());
            assertTrue(TransferOutcomes.of(context).getUnseen().getValue().isEmpty());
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

    // The other way round: a tap on the time that was on its way when the message opened
    @Test
    public void thePickerDoesNotOpenOnTopOfAMessage() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            anExportFails();
            waitUntil("the message", () -> screen.latestMessage() != null);
            final Message message = screen.latestMessage();
            assertTrue(message.isShowing());

            timeButton(screen).click();

            assertNull(timePicker(screen));
            assertTrue(message.isShowing());
            message.ok();
            // At once it would be the second tap of a double tap on OK
            readTheDialog();
            assertNotNull(openTimePicker(screen));
        }
    }

    // Two fingers: one thing at a time
    @Test
    public void thePickerAndTheSheetOfADayAreNotOpenTogether() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            waitUntil("the list", () -> screen.rowCount() == 1);
            screen.atOnce(timeButton(screen).whenClicked(), screen.row("01/05/26").whenClicked());

            assertNotNull(timePicker(screen));
            assertNull(daySheet(screen));
            readTheDialog();
            timePicker(screen).cancel();
            assertNull(timePicker(screen));

            screen.atOnce(screen.row("01/05/26").whenClicked(), timeButton(screen).whenClicked());

            assertNull(timePicker(screen));
            assertNotNull(daySheet(screen));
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
            assertTrue(isForNow(screen));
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
            list.reachWithTab();

            for (Node button : controls()) {
                list.press("Tab");
                assertTrue(button.text(), button.hasFocus());
            }
            screen.button("+1 min").press("Enter");
            assertShows(1);
            assertTrue(screen.button("+1 min").hasFocus());

            list.press("Tab");
            assertTrue(screen.checkInButton().hasFocus());
        }
    }

    // Typed, confirmed and saved without a finger on the screen
    @Test
    public void aTimeIsPickedWithAKeyboard() {
        screen.isUsedWithAKeyboard();
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            waitUntil("the list", () -> screen.rowCount() == 1);
            timeButton(screen).focus();
            // No finger, so no double tap to wait for
            timeButton(screen).press("Enter");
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
            assertTrue(timeButton(screen).hasFocus());
        }
    }

    // ---- Helpers ----

    private ActivityScenario<MyTimeMainActivity> launch() {
        final ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class);
        waitUntil("the list", () -> screen.rowCount() > 0);
        return scenario;
    }

    /** What changes the day and the time, in the order that they are in. */
    private List<Node> controls() {
        return List.of(dayButton(screen), timeButton(screen),
                screen.button("−1 min"), screen.button("Now"), screen.button("+1 min"));
    }

    // Taps one after the other are for the same minute unless the clock goes on in between
    private void waitForAMinuteWithTimeLeft() {
        clock.moveToWhereItIs(LocalTime.NOON);
    }

    private void checkIn(int saved) {
        // It does nothing until the list has been read again, after a rotation or another time
        waitUntil("the button to be enabled", () -> screen.isReadyForTheNext());
        screen.checkInButton().click();
        waitUntil("the check-in to be saved", () -> provider.getAll().size() == saved);
        waitUntil("the button", () -> screen.isReadyForTheNext());
        // For what is tapped next not to be the second tap of a double tap
        letPass(ViewConfiguration.getDoubleTapTimeout());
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
