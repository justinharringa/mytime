package com.harringa.mytime;

import static com.harringa.mytime.testing.TimePickerDialogKt.checkInDay;
import static com.harringa.mytime.testing.DatePickerDialogKt.pickDay;
import static com.harringa.mytime.testing.TimePickerDialogKt.checkInTime;
import static com.harringa.mytime.testing.TimePickerDialogKt.isForNow;
import static com.harringa.mytime.testing.DaySheetOnScreenKt.openDay;
import static com.harringa.mytime.testing.TimePickerDialogKt.pickTime;
import static com.harringa.mytime.testing.Waits.waitUntil;
import static com.harringa.mytime.testing.Waits.waitUntilWithTheClockStill;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.Intent;
import android.os.Looper;
import android.os.SystemClock;
import android.view.ViewConfiguration;
import androidx.core.view.ViewCompat;

import androidx.lifecycle.Lifecycle;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;

import com.harringa.mytime.repository.TimeList;
import com.harringa.mytime.repository.CheckIn;
import com.harringa.mytime.repository.CheckInContentProvider;
import com.harringa.mytime.testing.CheckIns;
import com.harringa.mytime.testing.Databases;
import com.harringa.mytime.testing.DaySheetOnScreen;
import com.harringa.mytime.testing.Node;
import com.harringa.mytime.testing.ResetCheckInContentProviderRule;
import com.harringa.mytime.testing.Screen;
import com.harringa.mytime.testing.TimeZoneRule;
import com.harringa.mytime.ui.CheckInTime;
import com.harringa.mytime.ui.TestTags;
import com.harringa.mytime.view.ListedCheckIn;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowToast;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.function.Consumer;
import java.util.stream.Collectors;

/** What is said after a check-in, and taking it back from there. */
@RunWith(RobolectricTestRunner.class)
@Config(qualifiers = PickerScreens.PHONE)
public class MyTimeMainActivityUndoTest {

    private static final LocalDateTime EARLIER_CHECK_IN = LocalDateTime.of(2026, 1, 5, 9, 0);

    @Rule
    public final ResetCheckInContentProviderRule resetProvider = new ResetCheckInContentProviderRule();

    @Rule
    public final Screen screen = new Screen();

    // The evening, for five o'clock to be today's
    @Rule
    public final TimeZoneRule clock = new TimeZoneRule("UTC");

    private final Application context = ApplicationProvider.getApplicationContext();
    private CheckInContentProvider provider;
    private LocalDate yesterday;

    @Before
    public void saveAnEarlierCheckIn() {
        clock.moveToWhereItIs(LocalTime.of(18, 0));
        provider = CheckInContentProvider.getInstance(context);
        assertTrue(CheckIns.save(provider, EARLIER_CHECK_IN));
        yesterday = LocalDate.now().minusDays(1);
    }

    // ---- What it says ----

    @Test
    public void saysWhatWasSaved() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            assertNull(said());
            pickTime(screen, 17, 0);
            checkIn();
            assertEquals("Checked in at 5:00 PM", said());

            // The next one takes its place, and the day is only told when it is not today
            letPass(1000);
            pickTime(screen, 9, 5);
            pickDay(screen, yesterday);
            checkIn();
            waitUntil("the next one", () -> !said().endsWith("5:00 PM"));
            assertEquals("9:05 AM is saved for " + inShort(yesterday), said());
        }
    }

    // No clock runs out on who reads slowly, or finds out later. The next check-in takes its place.
    @Test
    public void staysUntilTheNextCheckIn() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            pickTime(screen, 17, 0);
            checkIn();
            clock.letPassOnTheClock(Duration.ofMinutes(20));
            letPass(60_000);
            assertTrue(said(), said().startsWith("Checked in at "));

            checkIn();
            assertTrue(said(), said().startsWith("Checked out at "));
        }
    }

    // Undo next to a time that is not saved yet would look like the way back from that
    @Test
    public void isNotThereWhileAnotherTimeIsPicked() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            pickTime(screen, 17, 0);
            checkIn();
            letPass(1000);
            screen.button("+1 min").click();
            assertNull(said());
            assertTrue(screen.status(), screen.status().startsWith("Not saved yet."));

            screen.button("Now").click();
            assertEquals("Checked in at 5:00 PM", said());
        }
    }

    // There is nothing to save, and nothing to undo, when the minute is taken
    @Test
    public void saysNothingOfACheckInThatWasThereAlready() {
        assertTrue(CheckIns.save(provider, LocalDate.now().atTime(17, 0)));
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            pickTime(screen, 17, 0);
            assertEquals("Already saved", screen.checkInAction());
            assertFalse(screen.checkInButton().isEnabled());
            screen.checkInButton().click();
            settle();
            assertNull(said());
            assertEquals(2, provider.getAll().size());
        }
    }

    // ---- Undo ----

    // It takes away that check-in and no other, and what was picked for it is there to be put right
    @Test
    public void undoTakesTheCheckInAwayAndBringsBackWhatWasPicked() {
        assertTrue(CheckIns.save(provider, yesterday.atTime(9, 0)));
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            pickTime(screen, 17, 0);
            pickDay(screen, yesterday);
            checkIn();
            assertTrue(isForNow(screen));
            letPass(1000);

            undo();

            waitUntil("the undo", () -> provider.getAll().size() == 2);
            assertEquals(List.of(yesterday.atTime(9, 0), EARLIER_CHECK_IN), provider.getAll());
            assertEquals(LocalTime.of(17, 0), checkInTime(screen));
            assertEquals(inShort(yesterday), checkInDay(screen));
            assertNull(said());
            waitUntil("the list", () -> screen.row(yesterday.format(DateTimeFormatter.ofPattern("MM/dd/yy")))
                    .tagged(TestTags.DAY_TOTAL).get(0).text().equals("Missing a time"));

            // And it can be made again
            letPass(1000);
            checkIn();
            assertEquals(yesterday.atTime(17, 0), provider.getAll().get(0));
        }
    }

    @Test
    public void undoOfACheckInForNowIsForNowInTheSameMinute() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            checkIn();
            letPass(1000);
            undo();
            waitUntil("the undo", () -> provider.getAll().size() == 1);
            assertTrue(isForNow(screen));
        }
    }

    // The time is what has to be put right, and the clock has gone on since
    @Test
    public void undoOfACheckInForNowBringsBackItsMinute() {
        final ZonedDateTime moment = LocalDate.now().atTime(18, 0).atZone(ZoneId.of("Europe/Berlin"));
        final ListedCheckIn checkIn = new ListedCheckIn(7, moment);
        final JustSaved saved = new JustSaved(checkIn, CheckInTime.Now.INSTANCE);

        assertEquals(CheckInTime.Now.INSTANCE, saved.toCorrect(moment.plusSeconds(59)));
        assertEquals(moment, saved.toCorrect(moment.plusSeconds(60)).at(moment.plusSeconds(60)));
        // In another time zone by then
        final ZonedDateTime elsewhere = moment.plusHours(5).withZoneSameInstant(ZoneId.of("Asia/Tokyo"));
        assertTrue(saved.toCorrect(elsewhere).at(elsewhere).isEqual(moment));
        final CheckInTime six = CheckInTime.Now.INSTANCE.movedBy(-60, moment.plusHours(1));
        assertTrue(new JustSaved(checkIn, six).toCorrect(elsewhere).at(elsewhere).isEqual(moment));
        final CheckInTime picked = CheckInTime.Now.INSTANCE.movedBy(-5, moment);
        assertEquals(picked, new JustSaved(new ListedCheckIn(7, moment.minusMinutes(5)), picked)
                .toCorrect(moment.plusHours(1)));
    }

    // Saved for a day in New York, and taken back after the flight home
    @Test
    public void aTimeOfAnotherDayIsPutRightWhereThatWas() {
        final ZoneId newYork = ZoneId.of("America/New_York");
        final ZonedDateTime now = ZonedDateTime.of(2026, 1, 7, 9, 0, 0, 0, ZoneId.of("America/Los_Angeles"));
        final ZonedDateTime moment = ZonedDateTime.of(2026, 1, 5, 17, 30, 0, 0, newYork);
        final CheckInTime.Custom pick = new CheckInTime.Custom(moment.toLocalDateTime(), false, true, null);

        final CheckInTime again = new JustSaved(new ListedCheckIn(1, moment), pick).toCorrect(now);

        assertEquals(moment, again.at(now));
        assertEquals(new CheckInTime.Custom(moment.toLocalDateTime(), false, true, newYork), again);
    }

    // Whether the next one is in or out has been shown by then, and it would be the wrong way round
    @Test
    public void thereIsNoUndoWhileTheNextOneIsBeingSaved() throws Exception {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            checkIn();
            setTheClockForward(Duration.ofMinutes(5));
            letPass(1000);
            waitUntil("the button", () -> screen.isReadyForTheNext());
            try (Databases.Hold hold = Databases.holdUpSaves(context)) {
                screen.checkInButton().click();
                undo();
            }
            // For a moment there is none: it is saved, and the list has yet to be read again. So look once.
            waitUntil("the next one", () -> "Checked out at 6:05 PM".equals(said()));
            assertEquals(3, provider.getAll().size());
        }
    }

    // One thing at a time can be undone: what the user did last
    @Test
    public void givesWayToTheUndoOfAChangeToAnotherDay() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            pickTime(screen, 17, 0);
            checkIn();
            letPass(1000);
            final LocalDate day = EARLIER_CHECK_IN.toLocalDate();
            final DaySheetOnScreen sheet = openDay(screen, day.format(DateTimeFormatter.ofPattern("MM/dd/yy")));
            sheet.tapIcon(sheet.icons().get(0));
            sheet.tap("Save");
            waitUntil("the delete", () -> provider.getAll().size() == 1);
            waitUntil("the sheet", () -> sheet.has("Undo"));
            letPass(1000);
            sheet.back();
            assertTrue(said(), said().endsWith(" is saved"));

            undo();
            waitUntil("the undo", () -> provider.getAll().size() == 2);
            settle();
            assertNull(said());
        }
    }

    @Test
    public void undoIsAtTheSideOfTheThumb() {
        for (boolean leftHanded : List.of(false, true)) {
            new Preferences(context).setLeftHanded(leftHanded);
            try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
                pickTime(screen, leftHanded ? 16 : 17, 0);
                checkIn();
                final int undo = screen.button("Undo").bounds()[0];
                assertEquals(leftHanded, undo < screen.tagged(TestTags.STATUS).bounds()[0]);
                assertEquals(leftHanded, screen.button("−1 min").bounds()[0] < screen.button("Day").bounds()[0]);
            }
        }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void whatIsSavedIsAllThereAndClearOfUndo() {
        onEachPhoneAndForEachHand(which -> {
            pickTime(screen, 9, 5);
            pickDay(screen, yesterday);
            checkIn();
            assertIsClearOfItsButton(which, "Undo");
            letPass(1000);
            undo();
            waitUntil("the undo", () -> said() == null);
        });
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void sinceWhenTheUserIsInIsAllThereAndClearOfTheOtherChoice() {
        clock.moveToWhereItIs(LocalTime.of(6, 20));
        assertTrue(CheckIns.save(provider, LocalDate.now().minusDays(1).atTime(22, 0)));
        onEachPhoneAndForEachHand(which -> assertIsClearOfItsButton(which, "Check in instead"));
    }

    // With the text as it is, and as large as it gets
    private void onEachPhoneAndForEachHand(Consumer<String> check) {
        for (String size : List.of(PickerScreens.PHONE, PickerScreens.SMALL)) {
            for (float text : new float[] {1f, 2f}) {
                for (boolean leftHanded : List.of(false, true)) {
                    RuntimeEnvironment.setQualifiers(size);
                    RuntimeEnvironment.setFontScale(text);
                    new Preferences(context).setLeftHanded(leftHanded);
                    try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
                        check.accept(size + ", text " + text + (leftHanded ? ", left" : ", right"));
                    }
                }
            }
        }
    }

    private void assertIsClearOfItsButton(String which, String button) {
        final Node said = screen.tagged(TestTags.STATUS);
        final String all = which + ": " + screen.status();
        assertFalse(all, said.isCutOff());
        final int[] text = said.bounds();
        final int[] itsButton = screen.button(button).bounds();
        assertTrue(all + " " + Arrays.toString(text) + " and " + button + " " + Arrays.toString(itsButton),
                text[2] <= itsButton[0] || itsButton[2] <= text[0] || text[3] <= itsButton[1] || itsButton[3] <= text[1]);
    }

    // The longest there is, and it has no button
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void aWarningIsNotCutOff() {
        assertTrue(CheckIns.save(provider, LocalDate.now().atTime(9, 0)));
        assertTrue(CheckIns.save(provider, LocalDate.now().atTime(12, 0)));
        for (float text : new float[] {1f, 2f}) {
            RuntimeEnvironment.setQualifiers(PickerScreens.SMALL);
            RuntimeEnvironment.setFontScale(text);
            try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
                pickTime(screen, 10, 0);
                assertTrue(screen.status(), screen.tagged(TestTags.STATUS).lines() > 2);
                assertFalse(text + ": " + screen.status(), screen.tagged(TestTags.STATUS).isCutOff());
            }
        }
    }

    // Large text on a low screen: the five are in a row that scrolls, and those near the thumb come first
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void theMinutesComeFirstForALeftHandAlsoWhereTheRowScrolls() {
        RuntimeEnvironment.setQualifiers("w320dp-h480dp-port-mdpi");
        RuntimeEnvironment.setFontScale(2f);
        for (boolean leftHanded : List.of(false, true)) {
            new Preferences(context).setLeftHanded(leftHanded);
            try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
                assertEquals(leftHanded, screen.button("−1 min").bounds()[0] < screen.button("Day").bounds()[0]);
                screen.button(leftHanded ? "−1 min" : "Day").scrollIntoView();
                assertFalse(screen.button(leftHanded ? "−1 min" : "Day").isPartlyHidden());
            }
        }
    }

    // A strip of a split screen. There is a line for what was just saved and one for what is yet to
    // come, and room for one.
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void undoIsInViewInALowWindow() {
        RuntimeEnvironment.setQualifiers("w411dp-h290dp-land-mdpi");
        assertTrue(CheckIns.save(provider, LocalDate.now().atTime(20, 0)));
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            checkIn();
            assertTrue(screen.status(), screen.status().startsWith("6:00 PM is saved"));
            assertFalse(screen.button("Undo").isPartlyHidden());
            // Or it is the second tap of a double tap
            letPass(1000);
            undo();
            waitUntil("the undo", () -> provider.getAll().size() == 2);
        }
    }

    // It would take the time of another one, that the user has not asked for
    @Test
    public void aSecondEnterIsNotTheNextCheckIn() {
        screen.isUsedWithAKeyboard();
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            screen.checkInButton().focus();
            screen.checkInButton().press("Enter");
            waitUntil("the check-in", () -> provider.getAll().size() == 2);
            // The clock goes to the next minute between the two
            setTheClockForward(Duration.ofMinutes(1));
            waitUntil("the button", () -> screen.checkInAction().equals("Check Out"));
            screen.checkInButton().press("Enter");
            settle();
            assertEquals(2, provider.getAll().size());

            letPass(1000);
            waitUntil("the button", () -> screen.isReadyForTheNext());
            screen.checkInButton().press("Enter");
            waitUntil("the next one", () -> provider.getAll().size() == 3);
        }
    }

    @Test
    public void canBeUndoneAfterARotationToo() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            pickTime(screen, 17, 0);
            checkIn();
            scenario.recreate();
            waitUntil("the message", () -> said() != null);
            assertEquals("Checked in at 5:00 PM", said());
            letPass(1000);
            undo();
            waitUntil("the undo", () -> provider.getAll().size() == 1);
            assertEquals(LocalTime.of(17, 0), checkInTime(screen));
        }
    }

    // It was turned before the save was done
    @Test
    public void canBeUndoneWhenThePhoneWasTurnedBeforeItWasSaved() throws Exception {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            final CountDownLatch otherWork = Databases.occupyTheDatabaseThread();
            try {
                screen.checkInButton().click();
                scenario.recreate();
                settle();
                assertNull(said());
            } finally {
                otherWork.countDown();
            }
            waitUntil("the message", () -> said() != null);
            letPass(1000);
            undo();
            waitUntil("the undo", () -> provider.getAll().size() == 1);
        }
    }

    // Whoever comes back hours later has forgotten which check-in that was
    @Test
    public void isGoneWhenTheUserComesBackToTheApp() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            checkIn();
            scenario.moveToState(Lifecycle.State.CREATED);
            scenario.moveToState(Lifecycle.State.RESUMED);
            settle();
            assertNull(said());
            assertEquals(2, provider.getAll().size());
        }
    }

    // It would say that there is a check-in which is not there any more
    @Test
    public void isGoneWhenTheCheckInIsDeletedFromTheList() {
        final String today = LocalDate.now().format(DateTimeFormatter.ofPattern("MM/dd/yy"));
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            pickTime(screen, 17, 0);
            checkIn();
            letPass(1000);
            waitUntil("the list", () -> screen.rowOrNull(today) != null);
            final DaySheetOnScreen sheet = openDay(screen, today);
            assertTrue(said().startsWith("Checked in at "));
            sheet.tapIcon("Delete 5:00 PM");
            sheet.tap("Save");
            waitUntil("the delete", () -> provider.getAll().size() == 1);
            waitUntil("the bar", () -> "Today is saved".equals(said()));
        }
    }

    // A full disk, say. The check-in is still there, and the user must hear of it.
    @Test
    public void anUndoThatFailsIsReported() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            pickTime(screen, 17, 0);
            checkIn();
            letPass(1000);
            Databases.refuseToDelete(context);
            undo();
            waitUntil("the message", () -> screen.latestMessage() != null);
            assertTrue(screen.latestMessage().text(), screen.latestMessage().text().contains("could not be undone"));
            assertEquals(0, ShadowToast.shownToastCount());
            assertEquals(2, provider.getAll().size());
        }
    }

    // ---- Double taps ----

    // What was picked for the first tap is not picked any more: a second one would be for now
    @Test
    public void aDoubleTapOnCheckInIsOneCheckIn() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            pickTime(screen, 17, 0);
            pickDay(screen, yesterday);
            final Node button = screen.checkInButton();
            final long tapped = SystemClock.uptimeMillis();
            button.click();
            waitUntilWithTheClockStill("the check-in", () -> provider.getAll().size() == 2 && button.isEnabled());
            assertTrue(SystemClock.uptimeMillis() - tapped < ViewConfiguration.getDoubleTapTimeout());
            button.click();
            settle();
            assertEquals(List.of(yesterday.atTime(17, 0), EARLIER_CHECK_IN), provider.getAll());

            // A tap that is one works as ever
            letPass(1000);
            button.click();
            waitUntil("the next check-in", () -> provider.getAll().size() == 3);
        }
    }

    // It comes up where a finger may be on its way to a day in the list
    @Test
    public void undoIsNotForAFingerThatWasOnItsWay() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            final long before = SystemClock.uptimeMillis();
            checkIn();
            screen.button("Undo").getsATapMadeAt(before, before + 50);
            settle();
            assertEquals(2, provider.getAll().size());
            assertTrue(said().startsWith("Checked in at "));
        }
    }

    // With the date in it again, the bar can be higher, and have an option where Undo was
    @Test
    public void aSecondTapOnUndoPicksNothing() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            pickTime(screen, 17, 0);
            checkIn();
            letPass(1000);
            undo();
            screen.button("+1 min").click();
            assertFalse(isForNow(screen));
            assertEquals(LocalTime.of(17, 0), checkInTime(screen));
        }
    }

    // ---- Through midnight ----

    // One shift with one total, on the day that it began
    @Test
    public void aNightShiftIsEndedWithTheBigButton() {
        clock.moveToWhereItIs(LocalTime.of(6, 0));
        final LocalDate today = LocalDate.now();
        final LocalDateTime evening = today.minusDays(1).atTime(22, 0);
        assertTrue(CheckIns.save(provider, evening));
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            waitUntil("the night", () -> screen.status().equals("Checked in since 10:00 PM yesterday"));
            assertEquals("Check Out", screen.checkInAction());
            screen.button("Check in instead").bounds();

            checkIn();

            assertEquals(List.of(today.minusDays(1), today.minusDays(1)), daysOfTheLast(2));
            assertEquals(List.of(today.atTime(6, 0), evening), provider.getAll().subList(0, 2));
            final String row = screen.row(today.minusDays(1).format(DateTimeFormatter.ofPattern("MM/dd/yy", Locale.US))).contentDescription();
            assertTrue(row, row.contains("8 hours"));
            assertFalse(row, row.contains("Missing"));
            letPass(1000);

            undo();

            waitUntil("the undo", () -> provider.getAll().size() == 2);
            // As it was before: with no day of its own
            assertEquals(Collections.singletonList(null), daysOfTheLast(1));
            waitUntil("the night again", () -> screen.status().equals("Checked in since 10:00 PM yesterday"));
        }
    }

    // They have forgotten to check out, and come in early
    @Test
    public void checkInInsteadBeginsToday() {
        clock.moveToWhereItIs(LocalTime.of(6, 0));
        final LocalDate today = LocalDate.now();
        assertTrue(CheckIns.save(provider, today.minusDays(1).atTime(17, 0)));
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            waitUntil("the evening", () -> screen.status().equals("Checked in since 5:00 PM yesterday"));
            pickTime(screen, 5, 50);

            screen.button("Check in instead").click();

            waitUntil("the check-in", () -> provider.getAll().size() == 3);
            waitUntil("the message", () -> screen.isReadyForTheNext() && said() != null);
            assertEquals("Checked in at 5:50 AM", said());
            assertEquals(Arrays.asList(today, null), daysOfTheLast(2));
            assertEquals("Check Out", screen.checkInAction());
            letPass(1000);

            undo();

            waitUntil("the undo", () -> provider.getAll().size() == 2);
            // For the same time once more, and the choice is there again
            waitUntil("the time", () -> screen.checkInWhen().endsWith("5:50 AM"));
            screen.button("Check in instead").bounds();
            letPass(1000);
            screen.button("Now").click();
            waitUntil("the evening again", () -> screen.status().equals("Checked in since 5:00 PM yesterday"));
        }
    }

    // It is longer than the app takes a shift for, and they know better
    @Test
    public void checkOutInsteadEndsTheDayBefore() {
        clock.moveToWhereItIs(LocalTime.of(6, 0));
        final LocalDate today = LocalDate.now();
        assertTrue(CheckIns.save(provider, today.minusDays(1).atTime(13, 0)));
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            waitUntil("the day before", () -> screen.status().equals("Open since 1:00 PM yesterday"));
            assertEquals("Check In", screen.checkInAction());

            screen.button("Check out instead").click();

            waitUntil("the check-out", () -> provider.getAll().size() == 3);
            waitUntil("the message", () -> screen.isReadyForTheNext() && said() != null);
            assertEquals(List.of(today.minusDays(1), today.minusDays(1)), daysOfTheLast(2));
            final String row = screen.row(today.minusDays(1).format(DateTimeFormatter.ofPattern("MM/dd/yy", Locale.US))).contentDescription();
            assertTrue(row, row.contains("17 hours"));
            letPass(1000);

            undo();

            waitUntil("the undo", () -> provider.getAll().size() == 2);
            waitUntil("the day before again", () -> screen.status().equals("Open since 1:00 PM yesterday"));
        }
    }

    // Not "Not checked in today": the day has changed, and they are still in
    @Test
    public void aMinuteAfterMidnightTheUserIsStillCheckedIn() {
        clock.moveToWhereItIs(LocalTime.of(23, 59));
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            checkIn();
            assertEquals("Checked in at 11:59 PM", said());
            letPass(1000);
            setTheClockForward(Duration.ofMinutes(2));

            waitUntil("the night", () -> allThatIsSaid().contains("Checked in since 11:59 PM yesterday"));
            assertTrue(allThatIsSaid().toString(), allThatIsSaid().stream().noneMatch(text -> text.contains("Not checked in")));
            // The one button does not take the place of the other: a tap that is meant for Undo must not save another time
            screen.button("Undo").bounds();
            assertEquals("Check Out", screen.checkInAction());
            screen.button("Check in instead").click();
            waitUntil("the check-in", () -> provider.getAll().size() == 3);
        }
    }

    // They left at six and see the app at twenty past
    @Test
    public void aShiftThroughMidnightIsEndedAtATimeThatIsSet() {
        clock.moveToWhereItIs(LocalTime.of(6, 20));
        final LocalDate today = LocalDate.now();
        assertTrue(CheckIns.save(provider, today.minusDays(1).atTime(22, 0)));
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            pickTime(screen, 6, 0);
            assertEquals("Check Out", screen.checkInAction());
            assertEquals("Not saved yet. " + inShort(today.minusDays(1)) + " would be 8h 00m.", screen.status());
            screen.button("Check in instead").bounds();
            letPass(1000);
            screen.checkInButton().click();
            waitUntil("the check-out", () -> provider.getAll().size() == 3);
            assertEquals(today.atTime(6, 0), provider.getAll().get(0));
            assertEquals(List.of(today.minusDays(1), today.minusDays(1)), daysOfTheLast(2));
        }
    }

    // Also where a phone on its side has no room for what is not needed
    @Test
    public void aCheckInAfterABreakInTheNightSaysWhichDayItIsOf() {
        clock.moveToWhereItIs(LocalTime.of(2, 20));
        final LocalDate night = LocalDate.now().minusDays(1);
        assertTrue(CheckIns.save(provider, night.atTime(20, 0)));
        assertNotNull(provider.saveNew(TimeList.FIRST, night.plusDays(1).atTime(2, 0).atZone(ZoneId.systemDefault()), ZonedDateTime.now(), night,
                List.of(provider.getAllSaved().get(0).getId())));
        for (String size : List.of(PickerScreens.PHONE, PickerScreens.SMALL, PickerScreens.LOW)) {
            for (float text : new float[] {1f, 2f}) {
                RuntimeEnvironment.setQualifiers(size);
                RuntimeEnvironment.setFontScale(text);
                try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
                    assertEquals("Checked out at 2:00 AM. A check-in now counts for " + inShort(night) + ".", screen.status());
                    assertEquals("Check In", screen.checkInAction());
                    final boolean isLow = size.equals(PickerScreens.LOW);
                    assertEquals(isLow ? "2:20 AM, for " + inShort(night) : "Today, 2:20 AM", screen.checkInWhen());
                }
            }
        }
    }

    // In a strip of a split screen there is no line to say that it is not for today
    @Test
    @Config(qualifiers = "w411dp-h120dp-land")
    public void theButtonByItselfSaysWhichDayACheckOutIsOf() {
        clock.moveToWhereItIs(LocalTime.of(8, 0));
        final LocalDate yesterday = LocalDate.now().minusDays(1);
        assertTrue(CheckIns.save(provider, yesterday.atTime(19, 30)));
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            assertNull(screen.status());
            assertEquals("8:00 AM, for " + inShort(yesterday), screen.checkInWhen());
        }
    }

    // The line is about that one, and the button says what a tap does
    @Test
    public void theButtonSaysWhichDayACheckInIsOfWhileTheLineHasALaterTime() {
        clock.moveToWhereItIs(LocalTime.of(2, 20));
        final LocalDate today = LocalDate.now();
        assertTrue(CheckIns.save(provider, today.minusDays(1).atTime(14, 0)));
        assertTrue(CheckIns.save(provider, today.minusDays(1).atTime(23, 50)));
        assertTrue(CheckIns.save(provider, today.atTime(9, 0)));
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            assertEquals("Already saved for later today: 9:00 AM", screen.status());
            assertEquals("2:20 AM, for " + inShort(today.minusDays(1)), screen.checkInWhen());
        }
    }

    @Test
    public void theOtherChoiceIsThereOnALowScreenToo() {
        clock.moveToWhereItIs(LocalTime.of(6, 0));
        assertTrue(CheckIns.save(provider, LocalDate.now().minusDays(1).atTime(22, 0)));
        RuntimeEnvironment.setQualifiers(PickerScreens.LOW);
        for (float text : new float[] {1f, 1.3f, 2f}) {
            RuntimeEnvironment.setFontScale(text);
            try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
                assertEquals("Checked in since 10:00 PM yesterday", screen.status());
                assertTrue(screen.button("Check in instead").isEnabled());
            }
        }
    }

    // The line has Undo then, and the button says it
    @Test
    public void theButtonSaysWhichDayACheckInIsOfWhileTheLineHasUndo() {
        clock.moveToWhereItIs(LocalTime.of(23, 58));
        final LocalDate night = LocalDate.now();
        assertTrue(CheckIns.save(provider, night.atTime(20, 0)));
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            checkIn();
            assertEquals("Checked out at 11:58 PM", said());
            letPass(1000);
            setTheClockForward(Duration.ofMinutes(10));

            waitUntil("midnight", () -> screen.checkInWhen().equals("12:08 AM, for " + inShort(night)));
            assertEquals("11:58 PM is saved for " + inShort(night), said());
            assertEquals("Check In", screen.checkInAction());
            checkIn();
            assertEquals(List.of(night, night), daysOfTheLast(2));
        }
    }

    // On Tuesday, for the night from Sunday to Monday
    @Test
    public void theDayThatIsSaidIsTheOneThatItCountsFor() {
        final LocalDate sunday = LocalDate.now().minusDays(2);
        assertTrue(CheckIns.save(provider, sunday.atTime(22, 0)));
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            pickTime(screen, 6, 0);
            pickDay(screen, sunday.plusDays(1));
            assertEquals("Not saved yet. " + inShort(sunday) + " would be 8h 00m.", screen.status());
            checkIn();
            assertEquals("6:00 AM is saved for " + inShort(sunday), said());
        }
    }

    // As with the big button: the minute may turn before the finger lifts
    @Test
    public void theOtherChoiceSavesWhatItWasWhenTheFingerWentDown() {
        clock.moveToWhereItIs(LocalTime.of(5, 0));
        final String zone = ZoneId.systemDefault().getId();
        assertTrue(CheckIns.save(provider, LocalDate.now().minusDays(1).atTime(22, 0)));
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            final Node button = screen.button("Check in instead");
            button.fingerDown();
            // Another time of the clock is another zone here
            setTheClockForward(Duration.ofMinutes(20));
            button.fingerUp();
            waitUntil("the check-in", () -> provider.getAll().size() == 3);
            assertEquals(zone, CheckIns.allOf(provider).get(0).getZone());
        }
    }

    // In is not out: a finger that is on the one does not tap the other
    @Test
    public void theOtherChoiceSavesNothingOnceItHasBecomeTheOpposite() {
        clock.moveToWhereItIs(LocalTime.of(5, 0));
        assertTrue(CheckIns.save(provider, LocalDate.now().minusDays(1).atTime(15, 20)));
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            final Node button = screen.button("Check in instead");
            button.fingerDown();
            setTheClockForward(Duration.ofMinutes(40));
            waitUntil("14 hours", () -> screen.checkInAction().equals("Check In"));
            screen.checkInButton().fingerUp();
            settle();
            assertEquals(2, provider.getAll().size());
            letPass(1000);
            screen.button("Check out instead").click();
            waitUntil("the check-out", () -> provider.getAll().size() == 3);
        }
    }

    /** The day that each of the last ones is saved for, the latest first. */
    private List<LocalDate> daysOfTheLast(int count) {
        return CheckIns.allOf(provider).stream().limit(count).map(CheckIn::getDay).collect(Collectors.toCollection(ArrayList::new));
    }

    private List<String> allThatIsSaid() {
        return screen.allTagged(TestTags.CHECK_IN_BAR).get(0).texts().stream()
                .map(text -> text.text().replace('\u202f', ' ')).collect(Collectors.toList());
    }

    // ---- The clock ----

    // The button saves the time that it shows
    @Test
    public void theButtonIsRightAsSoonAsTheClockIsSet() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            assertEquals(LocalTime.of(18, 0), checkInTime(screen));
            clock.letPassOnTheClock(Duration.ofMinutes(25));
            tellOfTheClock();
            assertEquals(LocalTime.of(18, 25), checkInTime(screen));

            clock.letPassOnTheClock(Duration.ofHours(-1));
            tellOf(Intent.ACTION_TIMEZONE_CHANGED);
            assertEquals(LocalTime.of(17, 25), checkInTime(screen));
        }
    }

    // ---- TalkBack ----

    // It hears of what is new, and not of a total that goes up by a minute with nobody doing anything
    @Test
    public void talkBackIsToldOnlyOfWhatIsNew() {
        assertTrue(CheckIns.save(provider, LocalDate.now().atTime(9, 0)));
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            screen.advanceBy(1100);
            assertEquals(ViewCompat.ACCESSIBILITY_LIVE_REGION_NONE, liveRegion());
            pickTime(screen, 8, 0);
            assertEquals("Not saved yet. You would be checked out at 9:00 AM. Today: 1h 00m, not 9h 00m.", screen.status());
            assertEquals(ViewCompat.ACCESSIBILITY_LIVE_REGION_POLITE, liveRegion());
            screen.advanceBy(1100);
            assertEquals(ViewCompat.ACCESSIBILITY_LIVE_REGION_NONE, liveRegion());

            setTheClockForward(Duration.ofMinutes(1));
            waitUntil("the list", () -> screen.isReadyForTheNext());
            assertEquals("Not saved yet. You would be checked out at 9:00 AM. Today: 1h 00m, not 9h 01m.", screen.status());
            assertEquals(ViewCompat.ACCESSIBILITY_LIVE_REGION_NONE, liveRegion());

            pickTime(screen, 9, 0);
            assertEquals("9:00 AM is already saved", screen.status());
            assertEquals(ViewCompat.ACCESSIBILITY_LIVE_REGION_POLITE, liveRegion());
        }
    }

    // The warning is what cannot wait for the end of a sentence
    @Test
    public void talkBackHearsTheWarningFirst() {
        assertTrue(CheckIns.save(provider, LocalDate.now().atTime(9, 0)));
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            pickTime(screen, 8, 0);
            final String warning = screen.tagged(TestTags.STATUS).contentDescription();
            assertTrue(warning, warning.startsWith("Not saved yet. You would be checked out at 9:00 AM."));
            assertTrue(warning, warning.contains("8:00 AM"));

            pickTime(screen, 17, 0);
            final String usual = screen.tagged(TestTags.STATUS).contentDescription();
            assertTrue(usual, usual.contains("5:00 PM") && usual.indexOf("5:00 PM") < usual.indexOf("Not saved yet"));
        }
    }

    // With no room for the line, what it would say is still there for who listens
    @Test
    public void talkBackHearsWhatWasSavedAlsoWhereThereIsNoRoomForTheLine() {
        RuntimeEnvironment.setQualifiers("w569dp-h320dp-land-mdpi");
        RuntimeEnvironment.setFontScale(2f);
        assertTrue(CheckIns.save(provider, LocalDate.now().atTime(9, 0)));
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            assertEquals("", screen.status());
            // There is none for a time that is set either, and it is said all the same
            pickTime(screen, 17, 0);
            assertEquals("", screen.status());
            final String spoken = screen.tagged(TestTags.STATUS).contentDescription();
            assertTrue(spoken, spoken.contains("5:00 PM"));
            screen.button("Now").scrollIntoView();
            screen.button("Now").click();
            final int id = screen.tagged(TestTags.STATUS).id();
            assertTrue(screen.tagged(TestTags.STATUS).height() > 0);
            screen.advanceBy(1100);
            checkIn();
            assertEquals("Checked out at 6:00 PM", said());
            assertEquals(id, screen.tagged(TestTags.STATUS).id());
            assertEquals(ViewCompat.ACCESSIBILITY_LIVE_REGION_POLITE, liveRegion());

            // And a warning is seen as well
            pickTime(screen, 8, 0);
            assertTrue(screen.status(), screen.status().startsWith("Not saved yet. You would be checked "));
            assertEquals(id, screen.tagged(TestTags.STATUS).id());
        }
    }

    // ---- A warning ----

    // What the day has and what it would have, and nobody has to tell colours apart or see the sign
    @Test
    public void warnsBeforeATimeThatTakesTimeAway() {
        final LocalDate today = LocalDate.now();
        for (LocalTime time : List.of(LocalTime.of(9, 0), LocalTime.of(12, 0), LocalTime.of(13, 0))) {
            assertTrue(CheckIns.save(provider, today.atTime(time)));
        }
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            pickTime(screen, 10, 0);
            assertEquals("Not saved yet. You would be checked out at 1:00 PM. Today: 2h 00m, not 8h 00m.", screen.status());
            assertEquals("Check Out", screen.checkInButton().texts().get(0).text());

            screen.button("Now").click();
            assertEquals("Checked in since 1:00 PM", screen.status());
        }
    }

    // ---- Keyboard ----

    @Test
    public void undoIsReachedWithAKeyboard() {
        screen.isUsedWithAKeyboard();
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            screen.checkInButton().focus();
            screen.checkInButton().press("Enter");
            waitUntil("the message", () -> said() != null);
            int tabs = 0;
            while (!screen.button("Undo").hasFocus()) {
                assertTrue("Undo is not reached with Tab", tabs++ < 12);
                screen.button("Undo").press("Tab");
            }
            screen.button("Undo").press("Enter");
            waitUntil("the undo", () -> provider.getAll().size() == 1);
            // Undo is gone, and the keys go on from the button that the line is about
            waitUntil("the focus", () -> screen.checkInButton().hasFocus());

            // A second Enter would save it again
            waitUntil("the button", () -> screen.checkInButton().isEnabled());
            screen.checkInButton().press("Enter");
            settle();
            assertEquals(1, provider.getAll().size());
        }
    }

    // The button is there for the next time at once, and a second Enter would save that too
    @Test
    public void theOtherChoicePassesTheFocusOnAndASecondEnterSavesNothing() {
        screen.isUsedWithAKeyboard();
        clock.moveToWhereItIs(LocalTime.of(6, 20));
        assertTrue(CheckIns.save(provider, LocalDate.now().minusDays(1).atTime(19, 5)));
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            pickTime(screen, 6, 0);
            screen.button("Check in instead").focus();
            screen.button("Check in instead").press("Enter");
            waitUntil("the check-in", () -> provider.getAll().size() == 3);
            waitUntil("the focus", () -> screen.checkInButton().hasFocus());
            screen.checkInButton().press("Enter");
            settle();
            assertEquals(3, provider.getAll().size());
        }
    }

    // They cannot be used until the next minute, and who has just used them keeps their place
    @Test
    public void nowKeepsTheFocusWhileItsMinuteIsTaken() {
        screen.isUsedWithAKeyboard();
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            checkIn();
            screen.button("+1 min").focus();
            screen.button("+1 min").press("Enter");
            screen.button("Now").focus();
            screen.button("Now").press("Enter");
            assertEquals("Saved", screen.checkInAction());
            assertFalse(screen.button("Now").isEnabled());
            assertFalse(screen.button("Now").forTalkBack().isEnabled());
            assertTrue(screen.button("Now").hasFocus());
            assertFalse(screen.button("−1 min").isEnabled());
            screen.button("−1 min").click();
            screen.button("−1 min").focus();
            screen.button("−1 min").press("Enter");
            assertTrue(isForNow(screen));
        }
    }

    // ---- Helpers ----

    private void setTheClockForward(Duration time) {
        Databases.makeOlder(context, time);
        clock.letPassOnTheClock(time);
        tellOfTheClock();
    }

    // As the system does when the clock is set
    private void tellOfTheClock() {
        tellOf(Intent.ACTION_TIME_CHANGED);
    }

    private void tellOf(String change) {
        context.sendBroadcast(new Intent(change));
        shadowOf(Looper.getMainLooper()).idle();
        screen.settle();
    }

    private int liveRegion() {
        return screen.tagged(TestTags.STATUS).forTalkBack().getLiveRegion();
    }

    private ActivityScenario<MyTimeMainActivity> launch() {
        final ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class);
        waitUntil("the list", () -> screen.rowCount() > 0);
        return scenario;
    }

    /** What is said of the last check-in, or null while nothing is. */
    private String said() {
        final Node message = screen.saidOfTheCheckIn();
        return message == null ? null : screen.status();
    }

    private void checkIn() {
        final int before = provider.getAll().size();
        // It does nothing until the list has been read again, after a rotation or another time
        waitUntil("the button to be enabled", () -> screen.isReadyForTheNext());
        screen.checkInButton().click();
        waitUntil("the check-in to be saved", () -> provider.getAll().size() == before + 1);
        waitUntil("the button and the message", () -> screen.isReadyForTheNext() && said() != null);
    }

    private void undo() {
        screen.button("Undo").click();
    }

    private static String inShort(LocalDate day) {
        return day.format(DateTimeFormatter.ofPattern("EEE, MMM d", Locale.US));
    }

    private void letPass(long millis) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(millis));
        screen.settle();
    }

    private static void settle() {
        final long[] rounds = {0};
        waitUntil("three rounds", () -> ++rounds[0] > 3);
    }
}
