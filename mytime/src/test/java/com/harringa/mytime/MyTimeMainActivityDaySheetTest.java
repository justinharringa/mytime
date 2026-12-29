package com.harringa.mytime;

import static com.harringa.mytime.testing.CheckIns.withoutZone;
import static com.harringa.mytime.testing.DaySheetOnScreenKt.daySheet;
import static com.harringa.mytime.testing.DaySheetOnScreenKt.openDay;
import static com.harringa.mytime.testing.TimePickerDialogKt.checkInTime;
import static com.harringa.mytime.testing.TimePickerDialogKt.pickTime;
import static com.harringa.mytime.testing.TimePickerDialogKt.timePicker;
import static com.harringa.mytime.testing.Waits.waitUntil;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.Context;
import android.graphics.Rect;
import android.os.Looper;
import android.os.SystemClock;
import android.view.ViewConfiguration;

import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat.AccessibilityActionCompat;
import androidx.lifecycle.Lifecycle;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;

import com.harringa.mytime.math.TimeCalculator;
import com.harringa.mytime.repository.CheckIn;
import com.harringa.mytime.repository.CheckInContentProvider;
import com.harringa.mytime.testing.CheckIns;
import com.harringa.mytime.testing.Databases;
import com.harringa.mytime.testing.DaySheetOnScreen;
import com.harringa.mytime.testing.Message;
import com.harringa.mytime.testing.Node;
import com.harringa.mytime.testing.ResetCheckInContentProviderRule;
import com.harringa.mytime.testing.Screen;
import com.harringa.mytime.testing.TimePickerDialog;
import com.harringa.mytime.testing.SystemInsets;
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
import org.robolectric.shadows.ShadowDialog;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;

/** The sheet of a day: its times, to change, delete and add, and one Save for all of it. */
@RunWith(RobolectricTestRunner.class)
@Config(qualifiers = "w360dp-h800dp")
public class MyTimeMainActivityDaySheetTest {

    private static final String EXPORT_FAILED = "The check-ins could not be written to the file. The file may be"
            + " empty or incomplete, so do not rely on it. Export again.";
    private static final String[] AS_SAVED = {"In, 9:00 AM", "Out, 12:00 PM", "In, 1:00 PM", "Out, 5:00 PM"};

    @Rule
    public final ResetCheckInContentProviderRule resetProvider = new ResetCheckInContentProviderRule();

    @Rule
    public final Screen screen = new Screen();

    @Rule
    public final TimeZoneRule clock = new TimeZoneRule("UTC");

    private final Context context = ApplicationProvider.getApplicationContext();
    private CheckInContentProvider provider;

    // Six days ago, with a break
    private LocalDate day;

    @Before
    public void saveADay() {
        clock.moveToWhereItIs(LocalTime.of(18, 0));
        day = LocalDate.now().minusDays(6);
        provider = CheckInContentProvider.getInstance(context);
        save(day.atTime(9, 0), day.atTime(12, 0), day.atTime(13, 0), day.atTime(17, 0));
    }

    // ---- What it is for ----

    @Test
    public void aTapOnADayShowsItsTimesAndItsTotal() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch(1)) {
            final DaySheetOnScreen sheet = open(day);

            assertEquals(inFull(day) + ". Total 7 hours", sheet.title());
            assertTrue(sheet.titleNode().isHeading());
            assertEquals(List.of(AS_SAVED), sheet.times());
            assertEquals(List.of("Delete 9:00 AM", "Delete 12:00 PM", "Delete 1:00 PM", "Delete 5:00 PM"), sheet.icons());
            assertFalse(sheet.has("Save"));
            assertFalse(sheet.has("Cancel"));
        }
    }

    // A forgotten break and a wrong time, put right in one go
    @Test
    public void severalChangesAreSavedWithOneSaveAndTakenBackWithOneUndo() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch(1)) {
            final DaySheetOnScreen sheet = open(day);
            sheet.addABreak(15, 0, 15, 20);
            sheet.tapTime("Out, 5:00 PM");
            sheet.pick(17, 30);
            sheet.tapIcon("Delete 12:00 PM");
            sheet.tapIcon("Delete 1:00 PM");

            assertEquals(
                    List.of("In, 9:00 AM", "12:00 PM, deleted", "1:00 PM, deleted", "Out, 3:00 PM, new", "In, 3:20 PM, new",
                            "Out, 5:30 PM, was 5:00 PM"),
                    sheet.times());
            assertEquals("Not saved yet. " + inShort(day) + " would go from 7h 00m to 8h 10m.", sheet.status());
            assertDay(LocalTime.of(9, 0), LocalTime.of(12, 0), LocalTime.of(13, 0), LocalTime.of(17, 0));

            saveIn(sheet);
            assertEquals(inShort(day) + " is saved", sheet.status());
            assertEquals(List.of("In, 9:00 AM", "Out, 3:00 PM", "In, 3:20 PM", "Out, 5:30 PM"), sheet.times());
            assertEquals(inFull(day) + ". Total 8 hours 10 minutes", sheet.title());
            assertEquals("8h 10m", total(day));
            assertFalse(sheet.has("Save"));
            assertDay(LocalTime.of(9, 0), LocalTime.of(15, 0), LocalTime.of(15, 20), LocalTime.of(17, 30));

            sheet.tap("Undo");
            waitUntil("the undo", () -> sheet.times().equals(List.of(AS_SAVED)));
            assertFalse(sheet.has("Undo"));
            assertDay(LocalTime.of(9, 0), LocalTime.of(12, 0), LocalTime.of(13, 0), LocalTime.of(17, 0));
        }
    }

    @Test
    public void theMainScreenHasTheUndoAsWell() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch(1)) {
            final DaySheetOnScreen sheet = open(day);
            sheet.tapIcon("Delete 5:00 PM");
            saveIn(sheet);
            sheet.back();
            assertNull(daySheet(screen));
            assertEquals(inShort(day) + " is saved", screen.status());
            assertEquals("Missing a time", total(day));

            screen.button("Undo").click();

            waitUntil("the undo", () -> "7h 00m".equals(total(day)));
            assertEquals(4, provider.getAll().size());
        }
    }

    @Test
    public void aDayThatIsMissingATimeGetsItHere() {
        final LocalDate missing = day.minusDays(2);
        save(missing.atTime(9, 0));
        try (ActivityScenario<MyTimeMainActivity> scenario = launch(2)) {
            assertEquals(1, screen.row(listed(missing)).tagged(TestTags.ADDS_A_CHECK_IN).size());
            assertEquals(0, screen.row(listed(day)).tagged(TestTags.ADDS_A_CHECK_IN).size());
            final DaySheetOnScreen sheet = open(missing);
            assertEquals(inFull(missing) + ". Missing a time", sheet.title());

            sheet.addATime(17, 30);
            assertEquals("Not saved yet. " + inShort(missing) + " would be 8h 30m.", sheet.status());
            saveIn(sheet);

            assertEquals("8h 30m", total(missing));
        }
    }

    // The day goes from the list. The sheet stays for the undo.
    @Test
    public void aDayWithoutTimesIsStillThereToBeUndone() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch(1)) {
            final DaySheetOnScreen sheet = open(day);
            for (String icon : List.of("Delete 9:00 AM", "Delete 12:00 PM", "Delete 1:00 PM", "Delete 5:00 PM")) {
                sheet.tapIcon(icon);
            }
            assertEquals("Not saved yet. " + inShort(day) + " would have no times.", sheet.status());
            saveIn(sheet);
            assertTrue(sheet.has("No times"));
            assertEquals(inFull(day), sheet.title());
            assertEquals(0, screen.rowCount());

            sheet.tap("Undo");
            waitUntil("the undo", () -> sheet.times().equals(List.of(AS_SAVED)));
            assertEquals("7h 00m", total(day));
        }
    }

    // ---- A break is both its times or neither ----

    @Test
    public void aBreakThatIsNotFinishedAddsNothing() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch(1)) {
            final DaySheetOnScreen sheet = open(day);
            sheet.tap("Add a break");
            assertEquals("Break starts, " + inShort(day), titleOfThePicker());
            sheet.pick(15, 0);
            assertEquals("Break ends, " + inShort(day), titleOfThePicker());
            timePicker(screen).cancel();

            assertEquals(List.of(AS_SAVED), sheet.times());
            assertFalse(sheet.has("Save"));
        }
    }

    // The second picker is where the first one was
    @Test
    public void aSecondTapOnOkDoesNotEndTheBreak() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch(1)) {
            final DaySheetOnScreen sheet = open(day);
            sheet.tap("Add a break");
            timePicker(screen).set(15, 0);
            final long tapped = SystemClock.uptimeMillis();
            timePicker(screen).okButton().click();
            assertEquals("Break ends, " + inShort(day), titleOfThePicker());

            timePicker(screen).okButton().getsATapMadeAt(tapped + 100, tapped + 150);

            assertNotNull(timePicker(screen));
            assertFalse(sheet.has("Save"));
        }
    }

    @Test
    public void aBreakWhileTheUserWasOutIsRefusedAndTheSheetSaysWhy() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch(1)) {
            final DaySheetOnScreen sheet = open(day);
            sheet.tap("Add a break");
            sheet.pick(12, 30);
            assertNull(timePicker(screen));
            assertEquals("No break added: you were not checked in at 12:30 PM.", sheet.status());

            sheet.addABreak(11, 0, 14, 0);
            assertEquals("No break added: you were not checked in all the time from 11:00 AM to 2:00 PM.", sheet.status());
            sheet.addABreak(11, 0, 10, 0);
            assertEquals("No break added: it has to end after 11:00 AM, when it starts.", sheet.status());
            sheet.addATime(12, 0);
            assertEquals("12:00 PM is already saved.", sheet.status());
            assertEquals(List.of(AS_SAVED), sheet.times());

            // It goes with the next step
            sheet.addATime(18, 0);
            assertFalse(sheet.status(), sheet.status().contains("already"));
        }
    }

    // ---- A shift through midnight ----

    // Forgotten on the way home, and put right the day after
    @Test
    public void theMorningOfAShiftIsAddedInTheSheetOfItsDay() {
        final LocalDate evening = LocalDate.now().minusDays(2);
        save(evening.atTime(22, 0));
        try (ActivityScenario<MyTimeMainActivity> scenario = launch(2)) {
            assertEquals("Missing a time", total(evening));
            final DaySheetOnScreen sheet = open(evening);
            sheet.addATime(6, 0);

            final String next = inShort(evening.plusDays(1));
            assertEquals(List.of("In, 10:00 PM", "Out, 6:00 AM, " + next + ", new"), sheet.times());
            assertEquals("Not saved yet. " + inShort(evening) + " would be 8h 00m.", sheet.status());
            saveIn(sheet);
            assertEquals(List.of("In, 10:00 PM", "Out, 6:00 AM, " + next), sheet.times());
            assertEquals(inFull(evening) + ". Total 8 hours", sheet.title());
            assertEquals("8h 00m", total(evening));
            assertEquals(evening.plusDays(1).atTime(6, 0), provider.getAll().get(0));
            assertNull(screen.rowOrNull(listed(evening.plusDays(1))));

            sheet.tap("Undo");
            waitUntil("the undo", () -> "Missing a time".equals(total(evening)));
            assertEquals(List.of("In, 10:00 PM"), sheet.times());
        }
    }

    @Test
    public void theDateOfATimeThatCanBeOfTwoIsAButton() {
        final LocalDate before = LocalDate.now().minusDays(2);
        save(before.atTime(17, 0));
        try (ActivityScenario<MyTimeMainActivity> scenario = launch(2)) {
            final DaySheetOnScreen sheet = open(before);
            sheet.addATime(8, 0);
            assertEquals(List.of("In, 8:00 AM, " + inShort(before) + ", new", "Out, 5:00 PM"), sheet.times());
            assertEquals("Day, " + inShort(before), dateOfTheTime().contentDescription());
            assertTrue(dateOfTheTime().touchBounds()[3] - dateOfTheTime().touchBounds()[1] >= dp(48));
            // The keys find it, and TalkBack
            assertEquals("change the day", clickLabel(dateOfTheTime()));

            dateOfTheTime().click();
            waitForADoubleTap();
            settle();
            assertEquals(List.of("In, 5:00 PM", "Out, 8:00 AM, " + inShort(before.plusDays(1)) + ", new"), sheet.times());
            assertEquals("Not saved yet. " + inShort(before) + " would be 15h 00m.", sheet.status());
            // It opens no time picker, which the row around it does
            assertNull(timePicker(screen));

            dateOfTheTime().click();
            waitForADoubleTap();
            settle();
            assertEquals("Not saved yet. " + inShort(before) + " would be 9h 00m.", sheet.status());
        }
    }

    // They tapped the button at the end of a night, and it was a check-in for the next day
    @Test
    public void aTimeThatIsSavedForAnotherDaySaysWhichOne() {
        final LocalDate before = LocalDate.now().minusDays(3);
        save(before.atTime(22, 0));
        save(before.plusDays(1).atTime(6, 10));
        try (ActivityScenario<MyTimeMainActivity> scenario = launch(3)) {
            final DaySheetOnScreen sheet = open(before);
            sheet.addATime(6, 10);
            dateOfTheTime().click();
            settle();
            final String notice = "6:10 AM is already saved for " + inShort(before.plusDays(1)) + ".";
            assertTrue(sheet.status(), sheet.status().startsWith(notice));
        }
    }

    // "8:00 AM, was 8:00 AM" would say nothing
    @Test
    public void whatATimeWasHasItsDateIfThatWasAnotherOne() {
        final LocalDate before = LocalDate.now().minusDays(3);
        final String next = inShort(before.plusDays(1));
        provider.saveCheckIns(List.of(
                new CheckIn(at(before.atTime(17, 0)), ZoneId.systemDefault().getId(), before),
                new CheckIn(at(before.plusDays(1).atTime(8, 0)), ZoneId.systemDefault().getId(), before)));
        try (ActivityScenario<MyTimeMainActivity> scenario = launch(2)) {
            final DaySheetOnScreen sheet = open(before);
            sheet.tapTime("Out, 8:00 AM, " + next);
            sheet.pick(7, 30);
            assertEquals("Out, 7:30 AM, " + next + ", was 8:00 AM", sheet.times().get(1));
            dateOfTheTime().click();
            waitForADoubleTap();
            settle();
            assertEquals("In, 7:30 AM, " + inShort(before) + ", was 8:00 AM, " + next, sheet.times().get(0));
            assertEquals("Change back to 8:00 AM, " + next, sheet.icons().get(0));
        }
    }

    @Test
    public void aSecondEnterOnTheDateDoesNotSwitchItBack() {
        final LocalDate before = LocalDate.now().minusDays(2);
        save(before.atTime(17, 0));
        screen.isUsedWithAKeyboard();
        try (ActivityScenario<MyTimeMainActivity> scenario = launch(2)) {
            final DaySheetOnScreen sheet = open(before);
            sheet.addATime(8, 0);
            dateOfTheTime().focus();
            dateOfTheTime().press("Enter");
            dateOfTheTime().press("Enter");
            settle();
            final String next = inShort(before.plusDays(1));
            assertEquals(List.of("In, 5:00 PM", "Out, 8:00 AM, " + next + ", new"), sheet.times());
            assertTrue(dateOfTheTime().hasFocus());
            waitForADoubleTap();
            letPass(1000);
            dateOfTheTime().press("Enter");
            settle();
            assertEquals("Out, 5:00 PM", sheet.times().get(1));
        }
    }

    private Node dateOfTheTime() {
        final List<Node> dates = screen.allTagged(TestTags.SHEET_TIME_DATE);
        assertEquals(1, dates.size());
        return dates.get(0);
    }

    // ---- Nothing is lost, and nothing is saved, without the user saying so ----

    @Test
    public void closingASheetWithoutChangesAsksNothing() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch(1)) {
            open(day).back();
            assertNull(daySheet(screen));

            open(day);
            screen.icon("Close").click();
            settle();
            assertNull(daySheet(screen));
            assertEquals(4, provider.getAll().size());
        }
    }

    @Test
    public void closingItWithChangesAsksFirst() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch(1)) {
            final DaySheetOnScreen sheet = open(day);
            sheet.tapIcon("Delete 5:00 PM");
            sheet.back();
            Message question = screen.latestMessage();
            assertEquals("Discard the changes?", question.title().text());
            assertEquals(List.of("Keep editing", "Discard"), question.buttons());

            question.button("Keep editing").click();
            waitForADoubleTap();
            assertFalse(question.isShowing());
            assertEquals("5:00 PM, deleted", sheet.times().get(3));

            screen.icon("Close").click();
            waitForADoubleTap();
            question = screen.latestMessage();
            assertTrue(question.isShowing());
            question.back();
            waitForADoubleTap();
            assertTrue(sheet.isShowing());

            sheet.back();
            screen.latestMessage().button("Discard").click();
            settle();
            assertNull(daySheet(screen));
            assertEquals(4, provider.getAll().size());
            assertEquals(List.of(AS_SAVED), open(day).times());
        }
    }

    // Cancel says itself what it does
    @Test
    public void aSwipeDownClosesItAndAsksFirstWithChanges() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch(1)) {
            for (String on : List.of(TestTags.SHEET_TITLE, TestTags.SHEET_LIST)) {
                DaySheetOnScreen sheet = open(day);
                screen.tagged(on).swipeDownFrom(dp(60), dp(10), dp(250));
                waitForADoubleTap();
                assertNull(on, daySheet(screen));

                sheet = open(day);
                sheet.tapIcon("Delete 9:00 AM");
                screen.tagged(on).swipeDownFrom(dp(60), dp(10), dp(8));
                assertFalse(aMessageShows());
                screen.tagged(on).swipeDownFrom(dp(60), dp(10), dp(250));
                assertEquals(on, "Discard the changes?", screen.latestMessage().title().text());
                waitForADoubleTap();
                screen.latestMessage().button("Discard").click();
                waitForADoubleTap();
                assertNull(on, daySheet(screen));
            }
        }
    }

    @Test
    public void aSwipeThatTheFingerTakesBackAsksNothing() {
        save(day.atTime(18, 0), day.atTime(19, 0), day.atTime(20, 0), day.atTime(21, 0), day.atTime(21, 30),
                day.atTime(22, 0), day.atTime(22, 30), day.atTime(23, 0), day.atTime(23, 15), day.atTime(23, 30));
        try (ActivityScenario<MyTimeMainActivity> scenario = launch(1)) {
            final DaySheetOnScreen sheet = open(day);
            sheet.tapIcon("Delete 9:00 AM");
            screen.tagged(TestTags.SHEET_LIST).swipeFrom(dp(60), dp(10), dp(150), -dp(150));
            assertFalse(aMessageShows());
        }
    }

    // The gestures end with the first change, and with them what brings the sheet back
    @Test
    @Config(qualifiers = "w360dp-h560dp")
    public void aChangeWhileTheSheetGoesBackUpDoesNotStopItThere() {
        save(day.atTime(18, 0), day.atTime(19, 0), day.atTime(20, 0), day.atTime(21, 0), day.atTime(21, 30),
                day.atTime(22, 0), day.atTime(22, 30), day.atTime(23, 0), day.atTime(23, 15), day.atTime(23, 30));
        try (ActivityScenario<MyTimeMainActivity> scenario = launch(1)) {
            final DaySheetOnScreen sheet = open(day);
            final int top = sheet.titleNode().top();
            screen.withoutAnimations(() -> {
                screen.tagged(TestTags.SHEET_LIST).swipeFrom(dp(60), dp(10), dp(150), -dp(85));
                screen.advanceBy(32);
                assertTrue(sheet.titleNode().top() > top);
                sheet.icon("Delete 9:00 AM").click();
                screen.advanceBy(16);
            });
            assertEquals("9:00 AM, deleted", sheet.times().get(0));
            assertEquals(top, sheet.titleNode().top());
        }
    }

    // Material moves the sheet with what the list has no use for, and expects a finger to lift after it
    @Test
    public void onlyAFingerMovesTheSheet() {
        screen.isUsedWithAKeyboard();
        try (ActivityScenario<MyTimeMainActivity> scenario = launch(1)) {
            final DaySheetOnScreen sheet = open(day);
            final int top = sheet.titleNode().top();
            sheet.icon("Delete 5:00 PM").focus();
            for (int press = 0; press < 3; press++) {
                screen.tagged(TestTags.SHEET).press("PageUp");
            }
            assertEquals(top, sheet.titleNode().top());

            RuntimeEnvironment.setQualifiers("+h320dp");
            scenario.recreate();
            final DaySheetOnScreen low = daySheet(screen);
            final int lowTop = low.titleNode().top();
            final AccessibilityNodeInfoCompat list = screen.tagged(TestTags.SHEET_LIST).forTalkBack();
            assertTrue(list.performAction(AccessibilityNodeInfoCompat.ACTION_SCROLL_FORWARD));
            settle();
            for (int back = 0; back < 3; back++) {
                list.performAction(AccessibilityNodeInfoCompat.ACTION_SCROLL_BACKWARD);
                settle();
            }
            assertEquals(lowTop, low.titleNode().top());

            low.tapIcon("Delete 9:00 AM");
            screen.icon("Close sheet").accessibilityClick();
            assertEquals("Discard the changes?", screen.latestMessage().title().text());
        }
    }

    // It is no second tap of a double tap, however soon it comes
    @Test
    public void backClosesItAlsoRightAfterItHasOpenedAndRightAfterASave() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch(1)) {
            screen.row(listed(day)).click();
            settle();
            daySheet(screen).back();
            assertNull(daySheet(screen));

            final DaySheetOnScreen sheet = open(day);
            sheet.tapIcon("Delete 9:00 AM");
            sheet.button("Save").click();
            waitUntil("the save", () -> sheet.has("Undo"));
            sheet.back();
            assertNull(daySheet(screen));
            assertEquals(3, provider.getAll().size());
        }
    }

    // It is after a touch, and nothing has the focus then
    @Test
    @Config(sdk = {34, 36})
    public void escapeIsAsBackAlsoAfterATouch() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch(1)) {
            final DaySheetOnScreen sheet = open(day);
            sheet.tapIcon("Delete 9:00 AM");
            sheet.escape();
            waitForADoubleTap();
            screen.latestMessage().button("Discard").click();
            settle();
            assertNull(daySheet(screen));

            open(day).escape();
            assertNull(daySheet(screen));
        }
    }

    // Up to Android 14, and from 15 on
    @Test
    @Config(sdk = {34, 36})
    public void escapeOnAKeyboardIsAsBack() {
        screen.isUsedWithAKeyboard();
        try (ActivityScenario<MyTimeMainActivity> scenario = launch(1)) {
            open(day).escape();
            assertNull(daySheet(screen));

            final DaySheetOnScreen sheet = open(day);
            sheet.endOfEscape();
            assertNotNull(daySheet(screen));
            sheet.tapIcon("Delete 9:00 AM");
            sheet.escape();
            assertEquals("Discard the changes?", screen.latestMessage().title().text());
            screen.latestMessage().button("Keep editing").click();
            assertTrue(sheet.has("Save"));
        }
    }

    // Escape or Back can have brought it up while Enter was down
    @Test
    public void aKeyHeldSinceBeforeTheQuestionDoesNotAnswerIt() {
        screen.isUsedWithAKeyboard();
        try (ActivityScenario<MyTimeMainActivity> scenario = launch(1)) {
            final DaySheetOnScreen sheet = open(day);
            sheet.tapIcon("Delete 5:00 PM");
            sheet.back();
            final Message question = screen.latestMessage();
            final Node discard = question.button("Discard");
            discard.focus();
            discard.getsTheRestOfAHeldKey("Enter");
            settle();
            assertTrue(question.isShowing());
            assertEquals("5:00 PM, deleted", sheet.times().get(3));

            discard.press("Enter");
            settle();
            assertNull(daySheet(screen));
        }
    }

    @Test
    public void cancelClosesItWithoutTheChanges() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch(1)) {
            final DaySheetOnScreen sheet = open(day);
            sheet.tapIcon("Delete 5:00 PM");
            sheet.tap("Cancel");
            settle();
            assertNull(daySheet(screen));
            assertEquals(4, provider.getAll().size());
        }
    }

    @Test
    public void theChangesStayThroughRotationsAndOtherApps() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch(1)) {
            open(day).tapIcon("Delete 5:00 PM");
            scenario.recreate();
            settle();
            assertEquals("5:00 PM, deleted", daySheet(screen).times().get(3));

            daySheet(screen).tap("Add a break");
            timePicker(screen).set(10, 0);
            scenario.recreate();
            waitForADoubleTap();
            timePicker(screen).ok();
            assertEquals("Break ends, " + inShort(day), titleOfThePicker());
            scenario.recreate();
            waitForADoubleTap();
            daySheet(screen).pick(10, 15);
            assertEquals(6, daySheet(screen).times().size());

            // To look up when it was, say
            scenario.moveToState(Lifecycle.State.CREATED);
            scenario.moveToState(Lifecycle.State.RESUMED);
            settle();
            assertEquals(6, daySheet(screen).times().size());

            daySheet(screen).back();
            assertTrue(screen.latestMessage().isShowing());
            scenario.recreate();
            waitForADoubleTap();
            assertEquals("Discard the changes?", screen.latestMessage().title().text());
        }
    }

    // Who comes back to the app mostly wants to check in
    @Test
    public void withoutChangesItIsClosedWhenTheUserComesBack() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch(1)) {
            open(day);
            scenario.moveToState(Lifecycle.State.CREATED);
            scenario.moveToState(Lifecycle.State.RESUMED);
            settle();
            assertNull(daySheet(screen));
        }
    }

    @Test
    public void theUndoEndsWhenTheUserLeavesTheApp() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch(1)) {
            final DaySheetOnScreen sheet = open(day);
            sheet.tapIcon("Delete 5:00 PM");
            saveIn(sheet);
            sheet.back();
            scenario.recreate();
            settle();
            assertEquals(1, buttons("Undo"));

            scenario.moveToState(Lifecycle.State.CREATED);
            scenario.moveToState(Lifecycle.State.RESUMED);
            settle();
            assertEquals(0, buttons("Undo"));
        }
    }

    // One thing at a time can be undone: what was done last
    @Test
    public void aCheckInTakesThePlaceOfTheUndo() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch(1)) {
            final DaySheetOnScreen sheet = open(day);
            sheet.tapIcon("Delete 5:00 PM");
            saveIn(sheet);
            sheet.back();
            waitForADoubleTap();
            letPass(1_000);

            screen.checkInButton().click();
            waitUntil("the check-in", () -> provider.getAll().size() == 4);
            waitUntil("the line", () -> String.valueOf(screen.status()).startsWith("Checked in at"));
            waitForADoubleTap();

            screen.button("Undo").click();
            waitUntil("the undo", () -> provider.getAll().size() == 3);
            assertFalse(provider.getAll().contains(day.atTime(17, 0)));
        }
    }

    // The pick was for another purpose, and is still there afterwards
    @Test
    public void aTimeThatIsSetOnTheMainScreenStays() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch(1)) {
            pickTime(screen, 16, 0);
            final DaySheetOnScreen sheet = open(day);
            sheet.tapIcon("Delete 5:00 PM");
            saveIn(sheet);
            sheet.back();
            assertEquals(LocalTime.of(16, 0), checkInTime(screen));
        }
    }

    // ---- Taps that are not meant for it ----

    // The sheet opens under the finger that tapped the day
    @Test
    public void aSecondTapOnTheDayDoesNothingInTheSheet() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch(1)) {
            waitForADoubleTap();
            screen.row(listed(day)).click();
            final long opened = SystemClock.uptimeMillis();
            final DaySheetOnScreen sheet = daySheet(screen);

            sheet.icon("Delete 9:00 AM").getsATapMadeAt(opened, opened);
            sheet.time("In, 9:00 AM").getsATapMadeAt(opened, opened);

            assertTrue(sheet.isShowing());
            assertNull(timePicker(screen));
            assertEquals(List.of(AS_SAVED), sheet.times());
        }
    }

    // The bin is the button that takes it back after that
    @Test
    public void aSecondTapOnTheBinDoesNotTakeItBack() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch(1)) {
            final DaySheetOnScreen sheet = open(day);
            final long tapped = SystemClock.uptimeMillis();
            sheet.icon("Delete 9:00 AM").click();
            sheet.icon("Keep 9:00 AM").getsATapMadeAt(tapped + 50, tapped + 100);
            assertEquals("9:00 AM, deleted", sheet.times().get(0));

            waitForADoubleTap();
            sheet.tapIcon("Keep 9:00 AM");
            assertEquals(List.of(AS_SAVED), sheet.times());
        }
    }

    // Undo is where Save was
    @Test
    public void aSecondTapOnSaveDoesNotUndoIt() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch(1)) {
            final DaySheetOnScreen sheet = open(day);
            sheet.tapIcon("Delete 9:00 AM");
            sheet.button("Save").click();
            waitUntil("the save", () -> sheet.has("Undo"));
            final long shown = SystemClock.uptimeMillis();
            sheet.button("Undo").getsATapMadeAt(shown, shown);
            settle();
            assertEquals(3, provider.getAll().size());
            assertTrue(sheet.has("Undo"));
        }
    }

    // The screen under the sheet is there again, and Check In is where Cancel was
    @Test
    public void aSecondTapOnCancelDoesNotCheckIn() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch(1)) {
            final DaySheetOnScreen sheet = open(day);
            sheet.tapIcon("Delete 9:00 AM");
            sheet.button("Cancel").click();
            waitUntil("the sheet to close", () -> !sheet.isShowing());
            final long closed = SystemClock.uptimeMillis();
            screen.checkInButton().getsATapMadeAt(closed, closed);
            settle();
            assertEquals(4, provider.getAll().size());

            waitForADoubleTap();
            screen.checkInButton().click();
            waitUntil("the check-in", () -> provider.getAll().size() == 5);
        }
    }

    @Test
    public void theScreenUnderItTakesNoTaps() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch(1)) {
            open(day);
            screen.checkInButton().click();
            settle();
            assertEquals(4, provider.getAll().size());
        }
    }

    // ---- TalkBack and Switch Access ----

    @Test
    public void talkBackSaysWhatATapOnADayAndOnATimeDoes() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch(1)) {
            final Node row = screen.row(listed(day));
            assertEquals("see and change its times", clickLabel(row));
            assertTrue(row.isReadAsOne());
            assertFalse(row.canBeLongClicked());
            assertEquals(List.of(), row.actions());

            // It is a click with no touch, and there is no wait before the next one
            row.accessibilityClick();
            final DaySheetOnScreen sheet = daySheet(screen);
            final Node time = sheet.time("Out, 5:00 PM");
            assertEquals("change the time", clickLabel(time));
            assertTrue(time.isReadAsOne());
            time.accessibilityClick();
            assertNotNull(timePicker(screen));
            timePicker(screen).cancelButton().accessibilityClick();
            sheet.icon("Delete 5:00 PM").accessibilityClick();
            sheet.button("Save").accessibilityClick();
            waitUntil("the save", () -> sheet.has("Undo"));
            sheet.button("Undo").accessibilityClick();
            waitUntil("the undo", () -> provider.getAll().size() == 4);
            waitUntil("the list", () -> sheet.times().equals(List.of(AS_SAVED)));
            screen.icon("Close").accessibilityClick();
            settle();
            assertNull(daySheet(screen));
        }
    }

    // It hears of what a change does without looking for it
    @Test
    public void whatTheDayWouldBeIsReadOut() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch(1)) {
            final DaySheetOnScreen sheet = open(day);
            assertEquals("Nothing to save", sheet.statusNode().contentDescription());
            sheet.tapTime("Out, 5:00 PM");
            sheet.pick(17, 30);
            assertEquals("Not saved yet. " + inShort(day) + " would go from 7 hours to 7 hours 30 minutes.",
                    sheet.statusNode().contentDescription());
            assertEquals(android.view.View.ACCESSIBILITY_LIVE_REGION_POLITE,
                    sheet.statusNode().forTalkBack().getLiveRegion());
        }
    }

    // TalkBack only hears of a change of what was there before it
    @Test
    @Config(sdk = 36)
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void theLineIsThereForTalkBackBeforeTheFirstChange() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch(1)) {
            final DaySheetOnScreen sheet = open(day);
            assertEquals("Nothing to save", String.valueOf(sheet.statusNode().forTalkBack().getContentDescription()));
        }
    }

    // Beside why a time is not there, it would seem to be about that
    @Test
    public void undoIsNotBesideWhyATimeIsNotThere() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch(1)) {
            final DaySheetOnScreen sheet = open(day);
            sheet.tapIcon("Delete 5:00 PM");
            saveIn(sheet);
            sheet.addATime(9, 0);
            assertEquals("9:00 AM is already saved.", sheet.status());
            assertFalse(sheet.has("Undo"));
            sheet.back();
            assertEquals(inShort(day) + " is saved", screen.saidOfTheCheckIn().text());
        }
    }

    // A frame around it is what Switch Access shows: not one around Save
    @Test
    @Config(sdk = 36)
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void whatClosesItBesideItIsBesideIt() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch(1)) {
            open(day);
            final Rect beside = new Rect();
            screen.icon("Close sheet").forTalkBack().getBoundsInScreen(beside);
            assertTrue(beside.toShortString(), beside.top == 0 && !beside.isEmpty());
            assertTrue(beside.toShortString(), beside.bottom <= screen.tagged(TestTags.SHEET).top());
        }
    }

    // ---- A keyboard ----

    @Test
    public void allOfItWorksWithAKeyboard() {
        save(day.minusDays(1).atTime(9, 0));
        screen.isUsedWithAKeyboard();
        try (ActivityScenario<MyTimeMainActivity> scenario = launch(2)) {
            final Node list = screen.tagged(TestTags.CHECK_IN_LIST);
            list.reachWithTab();
            assertEquals(List.of(listed(day)), screen.chosenDays());
            list.press("Enter");
            waitForADoubleTap();
            final DaySheetOnScreen sheet = daySheet(screen);

            Node bin = sheet.icon("Delete 5:00 PM");
            bin.focus();
            bin.press("Enter");
            assertEquals("5:00 PM, deleted", sheet.times().get(3));
            // It stays where it is, to be taken back
            assertTrue(sheet.icon("Keep 5:00 PM").hasFocus());

            final Node save = sheet.button("Save");
            save.focus();
            save.press("Enter");
            waitUntil("the save", () -> sheet.has("Undo"));
            // Save has gone, and the keys have not gone with it
            assertTrue(sheet.titleNode().hasFocus());
            sheet.titleNode().press("Tab");
            assertTrue(sheet.time("In, 9:00 AM").hasFocus());
        }
    }

    @Test
    public void aSecondEnterOnTheBinDoesNotTakeItBack() {
        screen.isUsedWithAKeyboard();
        try (ActivityScenario<MyTimeMainActivity> scenario = launch(1)) {
            final DaySheetOnScreen sheet = open(day);
            final Node bin = sheet.icon("Delete 5:00 PM");
            bin.focus();
            bin.press("Enter");
            sheet.icon("Keep 5:00 PM").press("Enter");
            assertEquals("5:00 PM, deleted", sheet.times().get(3));
            letPass(1_100);
            sheet.icon("Keep 5:00 PM").press("Enter");
            assertEquals("Out, 5:00 PM", sheet.times().get(3));
        }
    }

    @Test
    @Config(qualifiers = "w360dp-h560dp")
    public void theKeysGoWithTheListToANewTime() {
        save(day.atTime(18, 0), day.atTime(19, 0), day.atTime(20, 0), day.atTime(21, 0), day.atTime(21, 30),
                day.atTime(22, 0), day.atTime(22, 30), day.atTime(23, 0), day.atTime(23, 15), day.atTime(23, 30));
        screen.isUsedWithAKeyboard();
        try (ActivityScenario<MyTimeMainActivity> scenario = launch(1)) {
            final DaySheetOnScreen sheet = open(day);
            sheet.scrollToButton("Add a time");
            sheet.button("Add a time").focus();
            sheet.button("Add a time").press("Enter");
            waitForADoubleTap();
            sheet.pick(8, 5);
            assertTrue(sheet.time("In, 8:05 AM, new").hasFocus());
        }
    }

    // Not out of view, where the button has gone that they were on
    @Test
    @Config(qualifiers = "w360dp-h560dp")
    public void theKeysAreOnABreakThatIsNew() {
        screen.isUsedWithAKeyboard();
        try (ActivityScenario<MyTimeMainActivity> scenario = launch(1)) {
            final DaySheetOnScreen sheet = open(day);
            for (int hour : new int[] {14, 15}) {
                sheet.addABreak(hour, 5, hour, 25);
                final Node start = sheet.time("Out, " + (hour - 12) + ":05 PM, new");
                assertTrue(start.hasFocus());
                assertFalse(start.isPartlyHidden());
            }
        }
    }

    // It goes back to the top, and the keys with it, to its button
    @Test
    @Config(qualifiers = "w360dp-h560dp")
    public void aTimeThatIsChangedBackStaysInViewWithTheKeys() {
        save(day.atTime(6, 0), day.atTime(7, 0), day.atTime(18, 0), day.atTime(19, 0), day.atTime(20, 0),
                day.atTime(21, 0), day.atTime(21, 30), day.atTime(22, 0), day.atTime(22, 30), day.atTime(22, 45));
        screen.isUsedWithAKeyboard();
        try (ActivityScenario<MyTimeMainActivity> scenario = launch(1)) {
            final DaySheetOnScreen sheet = open(day);
            sheet.tapTime("In, 6:00 AM");
            sheet.pick(23, 0);
            final Node back = sheet.icon("Change back to 6:00 AM");
            assertFalse(back.isPartlyHidden());
            back.focus();
            back.press("Enter");
            assertTrue(sheet.icon("Delete 6:00 AM").hasFocus());
            assertFalse(sheet.icon("Delete 6:00 AM").isPartlyHidden());
            sheet.icon("Delete 6:00 AM").press("Enter");
            assertEquals("In, 6:00 AM", sheet.times().get(0));
            assertEquals("Nothing to save", sheet.statusNode().contentDescription());
        }
    }

    // What the day would be comes in under the list then, and takes the room
    @Test
    @Config(sdk = 36, qualifiers = "w740dp-h360dp-land")
    public void aTimeThatIsDeletedStaysInView() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch(1)) {
            final DaySheetOnScreen sheet = open(day);
            sheet.tapIcon("Delete 1:00 PM");
            assertFalse(sheet.icon("Keep 1:00 PM").isPartlyHidden());
        }
    }

    // It was out of view for a moment, with what comes in under the list
    @Test
    @Config(sdk = 36, qualifiers = "w740dp-h360dp-land")
    public void theLastTimeIsAtTheEndOfTheListWhenItIsDeleted() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch(1)) {
            final DaySheetOnScreen sheet = open(day);
            sheet.tapIcon("Delete 5:00 PM");
            final Node last = sheet.icon("Keep 5:00 PM");
            assertFalse(last.isPartlyHidden());
            final int below = screen.tagged(TestTags.SHEET_LIST).bounds()[3] - last.bounds()[3];
            assertTrue("" + below, below < dp(12));
        }
    }

    // The list would go with it
    @Test
    @Config(sdk = 36, qualifiers = "w740dp-h360dp-land")
    public void aFirstTimeThatGoesPastTheNextOneDoesNotHideThat() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch(1)) {
            final DaySheetOnScreen sheet = open(day);
            sheet.tapTime("In, 9:00 AM");
            sheet.pick(12, 30);
            assertEquals(List.of("In, 12:00 PM", "Out, 12:30 PM, was 9:00 AM"), sheet.times().subList(0, 2));
            assertFalse(sheet.time("In, 12:00 PM").isPartlyHidden());
        }
    }

    // Not down by those that come back above it
    @Test
    @Config(sdk = 36, qualifiers = "w360dp-h440dp")
    public void theListStaysWhereItIsWhenAnUndoBringsTimesBack() {
        save(day.atTime(6, 0), day.atTime(7, 0), day.atTime(18, 0), day.atTime(19, 0), day.atTime(20, 0),
                day.atTime(21, 0), day.atTime(22, 0), day.atTime(23, 0));
        try (ActivityScenario<MyTimeMainActivity> scenario = launch(1)) {
            final DaySheetOnScreen sheet = open(day);
            sheet.tapIcon("Delete 6:00 AM");
            sheet.tapIcon("Delete 7:00 AM");
            sheet.tapTime("Out, 12:00 PM");
            sheet.pick(12, 5);
            saveIn(sheet);
            screen.tagged(TestTags.SHEET_LIST).scrollToRow(1, 0);
            assertEquals("Out, 12:05 PM", sheet.times().get(0));

            sheet.tap("Undo");
            waitUntil("the undo", () -> provider.getAll().contains(day.atTime(6, 0)));
            settle();
            assertEquals("Out, 12:00 PM", sheet.times().get(0));
        }
    }

    // Else it looks as if only half of it is there. The second is for a start that is in view already.
    @Test
    @Config(sdk = 36)
    public void bothTimesOfANewBreakAreInView() {
        for (String size : List.of("w740dp-h360dp-land", "w360dp-h440dp-port")) {
            RuntimeEnvironment.setQualifiers(size);
            try (ActivityScenario<MyTimeMainActivity> scenario = launch(1)) {
                final DaySheetOnScreen sheet = open(day);
                sheet.addABreak(14, 5, 14, 25);
                assertFalse(size, sheet.time("Out, 2:05 PM, new").isPartlyHidden());
                assertFalse(size, sheet.time("In, 2:25 PM, new").isPartlyHidden());
            }
        }
    }

    // At the end of the list and not at the top of it, where the finger would be on another time
    @Test
    @Config(sdk = 36, qualifiers = "w360dp-h640dp")
    public void theListGoesNoFurtherThanItTakesToShowWhatIsDeleted() {
        save(day.atTime(18, 0), day.atTime(19, 0), day.atTime(20, 0), day.atTime(21, 0), day.atTime(21, 30),
                day.atTime(22, 0));
        try (ActivityScenario<MyTimeMainActivity> scenario = launch(1)) {
            final DaySheetOnScreen sheet = open(day);
            for (String time : List.of("7:00 PM", "8:00 PM", "9:00 PM")) {
                sheet.tapIcon("Delete " + time);
                final Node deleted = sheet.icon("Keep " + time);
                assertFalse(time, deleted.isPartlyHidden());
                final int[] list = screen.tagged(TestTags.SHEET_LIST).bounds();
                final int[] bounds = deleted.bounds();
                assertTrue(time, bounds[1] > (list[1] + list[3]) / 2);
            }
        }
    }

    @Test
    public void aSecondEnterOnADayDoesNotCloseItsSheet() {
        screen.isUsedWithAKeyboard();
        try (ActivityScenario<MyTimeMainActivity> scenario = launch(1)) {
            final Node list = screen.tagged(TestTags.CHECK_IN_LIST);
            list.reachWithTab();
            list.press("Enter");
            assertTrue(screen.icon("Close").hasFocus());
            screen.icon("Close").press("Enter");
            assertNotNull(daySheet(screen));
            letPass(1_100);
            screen.icon("Close").press("Enter");
            assertNull(daySheet(screen));
        }
    }

    // Where the title scrolls with the times, the focus goes to the handle
    @Test
    @Config(sdk = 36, qualifiers = "w400dp-h330dp-land")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void inALowWindowTheKeysReachAllOfIt() {
        RuntimeEnvironment.setFontScale(2f);
        screen.isUsedWithAKeyboard();
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            final DaySheetOnScreen sheet = open(day);
            sheet.tapIcon("Delete 12:00 PM");
            sheet.addABreak(11, 0, 14, 0);
            final Node keys = screen.tagged(TestTags.SHEET);
            final int end = sheet.button("Save").top();
            assertTrue(sheet.statusNode().bottom() + " in " + end, sheet.statusNode().bottom() > end);
            sheet.button("Save").focus();
            keys.press("Up");
            for (int press = 0; press < 10 && sheet.statusNode().bottom() > end; press++) {
                keys.press("Down");
            }
            assertTrue(sheet.statusNode().bottom() <= end);
            assertTrue(sheet.statusNode().height() > dp(48));

            for (int press = 0; press < 30 && !screen.icon("Close").hasFocus(); press++) {
                keys.press("Up");
            }
            assertTrue(screen.icon("Close").hasFocus());
            assertFalse(sheet.titleNode().isPartlyHidden());

            // The second Enter on Save is not for the handle, which has the focus now
            sheet.button("Save").focus();
            sheet.button("Save").press("Enter");
            keys.press("Enter");
            waitUntil("the save", () -> sheet.has("Undo"));
            assertTrue(sheet.isShowing());
        }
    }

    // The bars take of it as well, and why there is no break is as long as what the day would be
    @Test
    @Config(sdk = 36)
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void whateverItHasToSayThereIsRoomForATime() {
        for (String window : List.of("w320dp-h640dp 2", "w360dp-h640dp 2", "w360dp-h480dp 1.5", "w411dp-h400dp 1.3", "w360dp-h310dp 1")) {
            RuntimeEnvironment.setQualifiers("en-rUS-" + window.split(" ")[0] + "-port-xhdpi");
            RuntimeEnvironment.setFontScale(Float.parseFloat(window.split(" ")[1]));
            try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
                final DaySheetOnScreen sheet = open(day);
                SystemInsets.give(ShadowDialog.getLatestDialog().getWindow(), dp(24), dp(48), 0, 0);
                settle();
                sheet.tapIcon("Delete 12:00 PM");
                sheet.addABreak(11, 0, 14, 0);
                assertTrue(window, sheet.status().startsWith("No break added"));
                final int room = screen.tagged(TestTags.SHEET_LIST).height();
                assertTrue(window + ": " + room, room >= dp(56));
                assertFalse(window, sheet.button("Save").isPartlyHidden());
                sheet.tapIcon("Keep 12:00 PM");
                assertEquals(window, List.of(AS_SAVED), sheet.times());
            }
        }
    }

    @Test
    public void whatIsNewCanBeTakenBackWithTheKeys() {
        screen.isUsedWithAKeyboard();
        try (ActivityScenario<MyTimeMainActivity> scenario = launch(1)) {
            final DaySheetOnScreen sheet = open(day);
            sheet.addATime(15, 0);
            final Node notThis = sheet.icon("Do not add 3:00 PM");
            notThis.focus();
            notThis.press("Enter");
            assertEquals(List.of(AS_SAVED), sheet.times());
            assertTrue(sheet.titleNode().hasFocus());
        }
    }

    // Held down it is one click, on the day, and none on what opens
    @Test
    public void enterHeldDownOnADayOpensItAndDoesNothingInIt() {
        for (String key : List.of("Enter", "Center", "NumPadEnter")) {
            screen.isUsedWithAKeyboard();
            try (ActivityScenario<MyTimeMainActivity> scenario = launch(1)) {
                final Node list = screen.tagged(TestTags.CHECK_IN_LIST);
                list.reachWithTab();
                list.hold(key);
                waitForADoubleTap();
                final DaySheetOnScreen sheet = daySheet(screen);
                assertNotNull(key, sheet);
                if (!key.equals("NumPadEnter")) {
                    final Node bin = sheet.icon("Delete 9:00 AM");
                    bin.focus();
                    bin.getsTheRestOfAHeldKey(key);
                }
                assertEquals(List.of(AS_SAVED), sheet.times());
            }
        }
    }

    // The list can get another row while the key is down, and another day is then in the place of
    // the one that it went down on
    @Test
    public void enterDoesNotOpenAnotherDayThanItWentDownOn() {
        save(day.minusDays(1).atTime(9, 0));
        screen.isUsedWithAKeyboard();
        try (ActivityScenario<MyTimeMainActivity> scenario = launch(2)) {
            final Node list = screen.tagged(TestTags.CHECK_IN_LIST);
            list.reachWithTab();
            list.press("Down");
            screen.settle();
            assertEquals(List.of(listed(day.minusDays(1))), screen.chosenDays());
            list.enterDown();
            screen.checkInButton().accessibilityClick();
            waitUntil("the day that is new", () -> screen.rowCount() == 3);
            assertEquals(List.of(listed(day)), screen.chosenDays());

            list.enterUp();

            assertNull(daySheet(screen));
            waitForADoubleTap();
            list.press("Enter");
            assertTrue(daySheet(screen).title().startsWith(inFull(day)));
        }
    }

    // ---- The list under it ----

    // The day whose total just changed is the one the user is looking at: the list must not jump back to its top,
    // as it does to show a new check-in. And the rows stay the rows they were, or TalkBack loses its place.
    @Test
    public void theListStaysWhereItIsAfterAChange() {
        saveSixtyDays();
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            final Node list = screen.tagged(TestTags.CHECK_IN_LIST);
            final LocalDate atTheTop = LocalDate.now().minusDays(60);
            final LocalDate under = atTheTop.minusDays(1);
            list.scrollToRow(41, 7);
            assertEquals(listed(atTheTop), screen.shownDates().get(0));
            final int row = screen.row(listed(under)).id();
            final int above = screen.row(listed(atTheTop)).id();

            final DaySheetOnScreen sheet = open(under);
            sheet.tapIcon("Delete 9:00 AM");
            saveIn(sheet);
            sheet.back();

            assertEquals("Missing a time", total(under));
            assertEquals(listed(atTheTop), screen.shownDates().get(0));
            assertEquals(list.bounds()[1] - 7, screen.row(listed(atTheTop)).top());
            assertEquals(row, screen.row(listed(under)).id());
            assertEquals(above, screen.row(listed(atTheTop)).id());

            // A check-in of today shows at the top as ever
            letPass(1_000);
            screen.checkInButton().click();
            waitUntil("the top", () -> list.scrolledBy() == 0);

            // So does the list when the user comes back
            list.scrollToRow(41, 7);
            scenario.moveToState(Lifecycle.State.CREATED);
            scenario.moveToState(Lifecycle.State.RESUMED);
            waitUntil("the top once more", () -> list.scrolledBy() == 0);
        }
    }

    // An import that ends while the sheet is open, or a check-in on its way
    @Test
    public void whatIsSavedElsewhereShowsAndTheChangesStay() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch(1)) {
            final DaySheetOnScreen sheet = open(day);
            sheet.tapIcon("Delete 5:00 PM");
            provider.saveCheckIns(withoutZone(List.of(at(day.atTime(15, 0)), at(day.atTime(15, 30)))));
            outcomes().add(new TransferOutcome.Imported(2, 0));

            waitUntil("the import", () -> sheet.times().size() == 6);
            assertEquals("5:00 PM, deleted", sheet.times().get(5));
            saveIn(sheet);
            assertEquals(5, provider.getAll().size());
        }
    }

    // ---- When the database refuses, or is slow ----

    @Test
    public void nothingIsSavedIfTheDatabaseRefusesAnyOfItAndTheSheetStillHasIt() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch(1)) {
            final DaySheetOnScreen sheet = open(day);
            sheet.addABreak(15, 0, 15, 20);
            sheet.tapIcon("Delete 9:00 AM");
            // The last of the three things to do
            Databases.refuseToSave(context, at(day.atTime(15, 20)));
            sheet.tap("Save");

            waitUntil("the message", this::aMessageShows);
            assertEquals("The changes to " + inFull(day) + " could not be saved. The day is as it was.",
                    screen.latestMessage().text());
            screen.latestMessage().ok();
            waitForADoubleTap();
            assertEquals(4, provider.getAll().size());
            assertEquals("9:00 AM, deleted", sheet.times().get(0));
            assertEquals(6, sheet.times().size());
            assertTrue(sheet.has("Save"));
        }
    }

    @Test
    public void anUndoThatTheDatabaseRefusesCanBeTriedAgain() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch(1)) {
            final DaySheetOnScreen sheet = open(day);
            sheet.tapIcon("Delete 9:00 AM");
            saveIn(sheet);
            Databases.refuseToSave(context, at(day.atTime(9, 0)));
            sheet.tap("Undo");

            waitUntil("the message", this::aMessageShows);
            assertEquals("Not undone", screen.latestMessage().title().text());
            assertEquals("The changes to " + inFull(day) + " could not be undone. They are still saved.",
                    screen.latestMessage().text());
            assertEquals(3, provider.getAll().size());
            screen.latestMessage().ok();
            waitForADoubleTap();
            assertTrue(sheet.has("Undo"));
        }
    }

    // The times that the user looked at are not the ones that would be changed
    @Test
    public void aDayThatHasChangedSinceIsNotSavedOver() throws Exception {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch(1)) {
            final DaySheetOnScreen sheet = open(day);
            sheet.tapTime("Out, 5:00 PM");
            sheet.pick(17, 30);
            // Something else gets there first, and the list has not been read again
            provider.saveCheckIns(withoutZone(List.of(at(day.atTime(17, 30)))));
            sheet.tap("Save");

            waitUntil("the message", this::aMessageShows);
            assertEquals("The changes to " + inFull(day) + " were not saved, because its times have changed since."
                    + " Look at the day again before you save.", screen.latestMessage().text());
            screen.latestMessage().ok();
            waitForADoubleTap();
            assertEquals(5, sheet.times().size());
            assertTrue(provider.getAll().contains(day.atTime(17, 0)));
        }
    }

    @Test
    public void whyNothingWasSavedIsStillSaidAfterARotation() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch(1)) {
            final DaySheetOnScreen sheet = open(day);
            sheet.tapIcon("Delete 9:00 AM");
            provider.saveCheckIns(withoutZone(List.of(at(day.atTime(19, 0)))));
            sheet.tap("Save");
            waitUntil("the message", this::aMessageShows);
            scenario.recreate();
            waitUntil("the message again", this::aMessageShows);
            assertTrue(screen.latestMessage().text().contains("have changed since"));
            screen.latestMessage().ok();
            waitForADoubleTap();
            assertEquals("9:00 AM, deleted", daySheet(screen).times().get(0));
        }
    }

    // Not again and again that the day has changed since, when it has not
    @Test
    public void aTimeThatAnImportHasTakenIsNamed() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch(1)) {
            final DaySheetOnScreen sheet = open(day);
            sheet.tapTime("Out, 5:00 PM");
            sheet.pick(17, 30);
            provider.saveCheckIns(withoutZone(List.of(at(day.atTime(17, 30)))));
            outcomes().add(new TransferOutcome.Imported(1, 0));
            waitUntil("the import", () -> sheet.times().size() == 5);
            assertTrue(sheet.status(), sheet.status().startsWith("5:30 PM is already saved. Not saved yet."));
            sheet.tap("Save");
            assertFalse(aMessageShows());
            assertTrue(sheet.status(), sheet.status().startsWith("5:30 PM is already saved."));
            sheet.tapIcon("Change back to 5:00 PM");
            assertEquals("Nothing to save", sheet.statusNode().contentDescription());
        }
    }

    // A time that has come in between would turn the break into time worked
    @Test
    public void aBreakIsNotSavedIntoADayThatHasGotOtherTimesSince() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch(1)) {
            final DaySheetOnScreen sheet = open(day);
            sheet.addABreak(15, 0, 15, 20);
            provider.saveCheckIns(withoutZone(List.of(at(day.atTime(14, 30)), at(day.atTime(16, 0)))));
            sheet.tap("Save");

            waitUntil("the message", this::aMessageShows);
            assertTrue(screen.latestMessage().text().contains("have changed since"));
            assertEquals(6, provider.getAll().size());
            screen.latestMessage().ok();
            waitForADoubleTap();
            assertEquals(8, sheet.times().size());
        }
    }

    @Test
    public void aDayThatIsSavedDoesNotSayThatItIsNotWhenTheListCannotBeReadThen() throws Exception {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch(1)) {
            final DaySheetOnScreen sheet = open(day);
            sheet.tapIcon("Delete 9:00 AM");
            final CountDownLatch otherWork = Databases.occupyTheDatabaseThread();
            sheet.tap("Save");
            Databases.nextOnTheDatabaseThread(() -> Databases.loseTheCheckIns(context));
            otherWork.countDown();

            waitUntil("the message", this::aMessageShows);
            assertEquals("Check-ins not opened", screen.latestMessage().title().text());
            assertNull(daySheet(screen));
        }
    }

    // There is no sheet to be seen then, and nothing else would say why
    @Test
    public void aListThatCannotBeReadIsSaidAlsoWithATimePickerOpen() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch(1)) {
            open(day).tap("Add a time");
            Databases.loseTheCheckIns(context);
            scenario.recreate();
            waitUntil("the message", this::aMessageShows);
            assertEquals("Check-ins not opened", screen.latestMessage().title().text());
        }
    }

    // What is not saved can still be left, with the list as it was
    @Test
    public void theSheetCanBeClosedWhenTheListCannotBeReadAnyMore() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch(1)) {
            final DaySheetOnScreen sheet = open(day);
            sheet.tapIcon("Delete 9:00 AM");
            Databases.loseTheCheckIns(context);
            sheet.tap("Save");
            waitUntil("the messages", this::aMessageShows);
            while (aMessageShows()) {
                screen.latestMessage().ok();
                waitForADoubleTap();
            }
            assertEquals("9:00 AM, deleted", sheet.times().get(0));
            sheet.tap("Cancel");
            assertNull(daySheet(screen));
        }
    }

    // Material asks again whether it can go when it is out of view. The end of the save is in between.
    @Test
    public void aSheetThatIsOnItsWayOutWhenTheSaveEndsIsGone() throws Exception {
        for (int frames : new int[] {1, 2, 3, 5}) {
            try (ActivityScenario<MyTimeMainActivity> scenario = launch(1)) {
                final DaySheetOnScreen sheet = open(day);
                sheet.tapIcon("Delete 9:00 AM");
                final CountDownLatch otherWork = Databases.occupyTheDatabaseThread();
                sheet.tap("Save");
                final Object[] list = new Object[2];
                scenario.onActivity(activity -> list[0] = screen.listReadBy(activity));
                screen.withoutAnimations(() -> {
                    screen.icon("Close sheet").accessibilityClick();
                    screen.advanceBy(16L * frames);
                    otherWork.countDown();
                    waitUntil("the save", () -> {
                        scenario.onActivity(activity -> list[1] = screen.listReadBy(activity));
                        return list[1] != list[0];
                    });
                });
                waitForADoubleTap();
                assertNull("after " + frames, daySheet(screen));
                screen.button("Undo").click();
                waitUntil("the undo", () -> provider.getAll().size() == 4);
            }
        }
    }

    // The save belongs to the process: it is not lost with its screen
    @Test
    public void aSaveThatIsStillWaitingWhenItsScreenGoesStillHappens() throws Exception {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch(1)) {
            final DaySheetOnScreen sheet = open(day);
            sheet.tapIcon("Delete 9:00 AM");
            final CountDownLatch otherWork = Databases.occupyTheDatabaseThread();
            try {
                sheet.tap("Save");
                assertEquals(4, provider.getAll().size());
                // It takes no other step in the meantime
                sheet.tapIcon("Delete 5:00 PM");
                assertEquals("Out, 5:00 PM", sheet.times().get(3).replace("In", "Out"));
                sheet.button("Save").click();
                scenario.recreate();
                settle();
                assertFalse(screen.checkInButton().isEnabled());
                assertEquals(4, provider.getAll().size());
            } finally {
                otherWork.countDown();
            }
            waitUntil("the save", () -> daySheet(screen) != null && daySheet(screen).has("Undo"));
            assertEquals(3, daySheet(screen).times().size());
            assertEquals(3, provider.getAll().size());
            waitUntil("the button", () -> screen.checkInButton().isEnabled());
        }
    }

    @Test
    public void aSheetThatIsClosedDuringASaveIsSavedAndAFailureIsStillSaid() throws Exception {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch(1)) {
            final DaySheetOnScreen sheet = open(day);
            sheet.tapIcon("Delete 9:00 AM");
            Databases.refuseToDelete(context);
            final CountDownLatch otherWork = Databases.occupyTheDatabaseThread();
            try {
                sheet.tap("Save");
                sheet.back();
                assertNull(daySheet(screen));
            } finally {
                otherWork.countDown();
            }
            waitUntil("the message", this::aMessageShows);
            assertTrue(screen.latestMessage().text().endsWith("could not be saved. The day is as it was."));
            assertEquals(4, provider.getAll().size());
        }
    }

    // ---- Together with the messages about exports and imports ----

    // The tap on its way to a button of the sheet would land on the message's OK
    @Test
    public void aMessageWaitsUntilTheSheetIsClosed() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch(1)) {
            final DaySheetOnScreen sheet = open(day);
            outcomes().add(TransferOutcome.ExportFailed.INSTANCE);
            settle();
            waitForADoubleTap();
            assertFalse(aMessageShows());
            sheet.tapIcon("Delete 9:00 AM");
            saveIn(sheet);
            assertFalse(aMessageShows());

            sheet.back();
            waitUntil("the message", this::aMessageShows);
            assertEquals(EXPORT_FAILED, screen.latestMessage().text());
        }
    }

    @Test
    public void itDoesNotOpenOnTopOfAMessageNorAtTheSecondTapOnItsOk() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch(1)) {
            final Runnable click = screen.row(listed(day)).whenClicked();
            outcomes().add(TransferOutcome.ExportFailed.INSTANCE);
            waitUntil("the message", this::aMessageShows);
            screen.atOnce(click);
            assertNull(daySheet(screen));

            final long tapped = SystemClock.uptimeMillis();
            screen.latestMessage().ok();
            screen.row(listed(day)).getsATapMadeAt(tapped + 100, tapped + 150);
            assertNull(daySheet(screen));

            assertNotNull(open(day));
        }
    }

    // ---- Clocks and time zones ----

    @Test
    public void ofTwoTimesThatTheClockShowsTwiceEachSaysWhichItIs() {
        clock.moveTo("America/New_York");
        final LocalDate back = LocalDate.of(2025, 11, 2);
        final Instant first = back.atTime(1, 30).atZone(ZoneId.of("America/New_York")).toInstant();
        assertEquals(2, provider.saveCheckIns(withoutZone(List.of(first, first.plusSeconds(3_600)))));
        try (ActivityScenario<MyTimeMainActivity> scenario = launch(2)) {
            final DaySheetOnScreen sheet = open(back);
            assertEquals(List.of("In, 1:30 AM EDT", "Out, 1:30 AM EST"), sheet.times());

            sheet.tapIcon("Delete 1:30 AM EST");
            saveIn(sheet);
            assertTrue(provider.getAllInstants().contains(first));
            assertFalse(provider.getAllInstants().contains(first.plusSeconds(3_600)));
        }
    }

    // The user was in Tokyo that day and is not now. A time that is added is one of there too.
    @Test
    public void aTimeOfADayElsewhereIsOnTheClockOfThere() {
        final LocalDate inTokyo = day.minusDays(1);
        final ZoneId tokyo = ZoneId.of("Asia/Tokyo");
        final Instant nine = inTokyo.atTime(9, 0).atZone(tokyo).toInstant();
        assertEquals(1, provider.saveCheckIns(List.of(new CheckIn(nine, tokyo.getId()))));
        try (ActivityScenario<MyTimeMainActivity> scenario = launch(2)) {
            final DaySheetOnScreen sheet = open(inTokyo);
            assertEquals(List.of("In, 9:00 AM Japan Time"), sheet.times());
            sheet.tap("Add a time");
            assertEquals(inShort(inTokyo) + ", Japan Time", titleOfThePicker());
            sheet.pick(17, 30);
            sheet.tapTime("In, 9:00 AM Japan Time");
            sheet.pick(9, 15);
            saveIn(sheet);

            assertEquals(
                    List.of(new CheckIn(nine.plus(Duration.ofMinutes(8 * 60 + 30)), tokyo.getId()),
                            new CheckIn(nine.plus(Duration.ofMinutes(15)), tokyo.getId())),
                    CheckIns.allOf(provider).subList(4, 6));
        }
    }

    // Who is checked in at midnight still is after it, on the same day, with the app open too
    @Test
    public void aDayGoesOnThroughMidnightWhileTheAppIsOpen() {
        clock.moveToWhereItIs(LocalTime.of(23, 58));
        final LocalDate today = LocalDate.now();
        save(today.atTime(20, 0));
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            assertEquals("3h 58m", total(today));
            final DaySheetOnScreen sheet = open(today);
            assertTrue(sheet.title(), sheet.title().endsWith("Total 3 hours 58 minutes"));

            clock.letPassOnTheClock(Duration.ofMinutes(3));
            TimeCalculator.setClock(Clock.offset(Clock.systemDefaultZone(), Duration.ofMinutes(3)));
            letPass(Duration.ofMinutes(1).toMillis());

            waitUntil("midnight", () -> "4h 01m".equals(total(today)));
            assertTrue(sheet.title(), sheet.title().endsWith("Total 4 hours 1 minute"));
        } finally {
            TimeCalculator.setClock(Clock.systemDefaultZone());
        }
    }

    // Longer than anyone works: they have forgotten to check out
    @Test
    public void aDayWithoutACheckOutIsMissingATimeOnceItIsTooLong() {
        clock.moveToWhereItIs(LocalTime.of(12, 10));
        final LocalDate yesterday = LocalDate.now().minusDays(1);
        save(yesterday.atTime(20, 0));
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            assertEquals("Missing a time", total(yesterday));
            assertTrue(open(yesterday).title().endsWith("Missing a time"));
        }
    }

    // While the user is checked in, today's total goes on with the clock, also with the app open
    @Test
    public void todaysTotalGoesUpWithTheClock() {
        clock.moveToWhereItIs(LocalTime.of(17, 5));
        final LocalDate today = LocalDate.now();
        save(today.atTime(9, 0));
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            final DaySheetOnScreen sheet = open(today);
            assertEquals("8h 05m", total(today));

            // One is the clock of the screen, the other that of the total
            clock.letPassOnTheClock(Duration.ofMinutes(10));
            TimeCalculator.setClock(Clock.offset(Clock.systemDefaultZone(), Duration.ofMinutes(10)));
            letPass(Duration.ofMinutes(1).toMillis());

            waitUntil("ten minutes more", () -> "8h 15m".equals(total(today)));
            assertTrue(sheet.title(), sheet.title().endsWith("Total 8 hours 15 minutes"));
        } finally {
            TimeCalculator.setClock(Clock.systemDefaultZone());
        }
    }

    // ---- Small screens, large text and the left hand ----

    @Test
    @Config(sdk = 36)
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void nothingIsCutOffAndAllOfItCanBeReached() {
        for (String size : List.of("w320dp-h470dp-port-xhdpi", "w360dp-h740dp-port-xxhdpi", "w569dp-h290dp-land-xhdpi")) {
            for (float scale : new float[] {1f, 2f}) {
                RuntimeEnvironment.setQualifiers("en-rUS-" + size);
                RuntimeEnvironment.setFontScale(scale);
                final String where = size + " at " + scale;
                try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
                    final DaySheetOnScreen sheet = open(day);
                    assertFalse(where, sheet.titleNode().texts().stream().anyMatch(Node::isCutOff));
                    sheet.addATime(15, 0);
                    sheet.tapTime("In, 5:00 PM");
                    sheet.pick(17, 30);
                    for (Node text : screen.tagged(TestTags.SHEET).texts()) {
                        assertFalse(where + ": " + text.text(), !text.isPartlyHidden() && text.isCutOff());
                    }
                    // Whatever the list has, these are on the screen
                    for (String button : List.of("Save", "Cancel")) {
                        assertFalse(where + ": " + button, sheet.button(button).isPartlyHidden());
                        assertTrue(where + ": " + button, sheet.button(button).height() >= dp(48));
                    }
                    // The one that was just changed is in view, to be seen and to be taken back
                    assertFalse(where, sheet.icon("Change back to 5:00 PM").isPartlyHidden());
                    sheet.tapIcon("Delete 9:00 AM");
                    saveIn(sheet);
                    assertFalse(where, sheet.button("Undo").isPartlyHidden());
                    assertFalse(where, sheet.statusNode().isCutOff());
                    sheet.tap("Undo");
                    waitUntil("the undo", () -> provider.getAll().size() == 4);
                }
            }
        }
    }

    @Test
    public void whatChangesADayIsAtTheSideOfTheThumb() {
        for (boolean leftHanded : List.of(false, true)) {
            new Preferences(context).setLeftHanded(leftHanded);
            try (ActivityScenario<MyTimeMainActivity> scenario = launch(1)) {
                final DaySheetOnScreen sheet = open(day);
                assertEquals(leftHanded, left(sheet.icon("Delete 9:00 AM")) < left(sheet.time("In, 9:00 AM")));
                sheet.tapIcon("Delete 9:00 AM");
                assertEquals(leftHanded, left(sheet.button("Save")) < left(sheet.button("Cancel")));
                saveIn(sheet);
                assertEquals(leftHanded, left(sheet.button("Undo")) < left(sheet.statusNode()));
                sheet.tap("Undo");
                waitUntil("the undo", () -> provider.getAll().size() == 4);
            }
        }
    }

    // The year is what tells the day from the same date a year later: it must not be the part that
    // has no room. The longest dates are not the English ones.
    @Test
    @Config(sdk = 36)
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void theYearOfADayLongPastIsNotCutOff() {
        final LocalDate old = LocalDate.now().minusMonths(10);
        save(old.atTime(9, 0));
        for (String size : List.of("en-rUS-w280dp-h653dp", "pt-rBR-w280dp-h653dp", "pt-rBR-w360dp-h740dp")) {
            RuntimeEnvironment.setQualifiers(size + "-port-xhdpi");
            RuntimeEnvironment.setFontScale(2f);
            try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
                screen.tagged(TestTags.CHECK_IN_LIST).scrollToRow(1, 0);
                final String year = String.valueOf(old.getYear());
                // Not a tap, for which the middle of the row has to be in view
                screen.allTagged(TestTags.DAY).stream()
                        .filter(row -> row.tagged(TestTags.DAY_DATE).get(0).text().contains(year))
                        .findFirst().orElseThrow().accessibilityClick();
                waitForADoubleTap();
                final Node title = daySheet(screen).titleNode().texts().get(0);
                assertTrue(title.text(), title.text().contains(year));
                assertFalse(size + ": " + title.text(), title.isCutOff());
            }
        }
    }

    // ---- Helpers ----

    private ActivityScenario<MyTimeMainActivity> launch(int days) {
        final ActivityScenario<MyTimeMainActivity> scenario = launch();
        waitUntil("the list", () -> screen.rowCount() == days);
        return scenario;
    }

    private ActivityScenario<MyTimeMainActivity> launch() {
        final ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class);
        waitUntil("the list", () -> screen.rowCount() > 0);
        settle();
        return scenario;
    }

    private DaySheetOnScreen open(LocalDate day) {
        return openDay(screen, listed(day));
    }

    private void saveIn(DaySheetOnScreen sheet) {
        sheet.tap("Save");
        waitUntil("the save", () -> sheet.has("Undo"));
        waitForADoubleTap();
    }

    private void save(LocalDateTime... checkIns) {
        for (LocalDateTime checkIn : checkIns) {
            assertTrue(CheckIns.save(provider, checkIn));
        }
    }

    /** Before the one that is there, each from 9 to 5. */
    private void saveSixtyDays() {
        final List<Instant> checkIns = new ArrayList<>();
        for (int days = 20; days < 80; days++) {
            checkIns.add(at(LocalDate.now().minusDays(days).atTime(9, 0)));
            checkIns.add(at(LocalDate.now().minusDays(days).atTime(17, 0)));
        }
        assertEquals(120, provider.saveCheckIns(withoutZone(checkIns)));
    }

    private void assertDay(LocalTime... times) {
        final List<LocalDateTime> saved = new ArrayList<>();
        for (LocalTime time : times) {
            saved.add(0, day.atTime(time));
        }
        assertEquals(saved, provider.getAll());
    }

    private String titleOfThePicker() {
        final TimePickerDialog picker = timePicker(screen);
        assertNotNull("no time picker is open", picker);
        return picker.texts().get(0).text();
    }

    private boolean aMessageShows() {
        final Message message = screen.latestMessage();
        return message != null && message.isShowing();
    }

    private TransferOutcomes outcomes() {
        return TransferOutcomes.of((Application) context);
    }

    private int buttons(String label) {
        return (int) screen.texts().stream().filter(text -> text.text().equals(label)).count();
    }

    private static String clickLabel(Node node) {
        return String.valueOf(node.forTalkBack().getActionList().stream()
                .filter(action -> action.getId() == AccessibilityActionCompat.ACTION_CLICK.getId())
                .findFirst().orElseThrow().getLabel());
    }

    private String total(LocalDate day) {
        return screen.row(listed(day)).tagged(TestTags.DAY_TOTAL).get(0).text();
    }

    private static int left(Node node) {
        return node.bounds()[0];
    }

    private int dp(int size) {
        return (int) (size * RuntimeEnvironment.getApplication().getResources().getDisplayMetrics().density);
    }

    private static Instant at(LocalDateTime local) {
        return local.atZone(ZoneId.systemDefault()).toInstant();
    }

    private static String listed(LocalDate day) {
        return day.format(DateTimeFormatter.ofPattern("MM/dd/yy"));
    }

    private static String inShort(LocalDate day) {
        return day.format(DateTimeFormatter.ofPattern("EEE, MMM d", Locale.US));
    }

    private static String inFull(LocalDate day) {
        return day.format(DateTimeFormatter.ofPattern("EEEE, MMMM d, yyyy", Locale.US));
    }

    private static void waitForADoubleTap() {
        letPass(ViewConfiguration.getDoubleTapTimeout());
    }

    private static void letPass(long millis) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(millis));
    }

    /** Lets everything that is due on the main thread and the database thread happen. */
    private static void settle() {
        final long[] rounds = {0};
        waitUntil("three rounds", () -> ++rounds[0] > 3);
    }
}
