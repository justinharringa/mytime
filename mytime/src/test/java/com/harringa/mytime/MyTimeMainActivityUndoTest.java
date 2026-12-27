package com.harringa.mytime;

import static com.harringa.mytime.testing.TimePickerDialogKt.checkInDay;
import static com.harringa.mytime.testing.DatePickerDialogKt.pickDay;
import static com.harringa.mytime.testing.TimePickerDialogKt.checkInTime;
import static com.harringa.mytime.testing.TimePickerDialogKt.isForNow;
import static com.harringa.mytime.testing.TimePickerDialogKt.pickTime;
import static com.harringa.mytime.testing.Waits.waitUntil;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.os.Looper;
import android.os.SystemClock;
import android.view.ViewConfiguration;

import androidx.lifecycle.Lifecycle;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;

import com.harringa.mytime.repository.CheckInContentProvider;
import com.harringa.mytime.testing.CheckIns;
import com.harringa.mytime.testing.Databases;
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
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowToast;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;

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
    public void canBeUndoneAfterARotationToo() {
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            pickTime(screen, 17, 0);
            checkIn();
            scenario.recreate();
            settle();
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
            final CountDownLatch otherWork = MyTimeMainActivityDeleteTest.occupyTheDatabaseThread();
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
            screen.row(today).longPress();
            letPass(ViewConfiguration.getDoubleTapTimeout());
            assertTrue(said().startsWith("Checked in at "));
            screen.latestMessage().button("Delete").click();
            settle();
            assertNull(said());
            waitUntil("the delete", () -> provider.getAll().size() == 1);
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
            assertTrue(screen.latestMessage().text(), screen.latestMessage().text().contains("could not be deleted"));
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
            // With no time passing on the clock of the screen
            final long deadline = System.currentTimeMillis() + 5_000;
            while (provider.getAll().size() < 2 || !button.isEnabled()) {
                assertTrue("not saved", System.currentTimeMillis() < deadline);
                shadowOf(Looper.getMainLooper()).idle();
            }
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

    // A check-in on each side of midnight, for each day to have its part, and they go together
    @Test
    public void stillCheckedInIsOneTapThereAndOneBack() {
        clock.moveToWhereItIs(LocalTime.of(0, 40));
        final LocalDate today = LocalDate.now();
        final LocalDateTime evening = today.minusDays(1).atTime(19, 5);
        // In the zone that the clock has moved to
        final LocalDateTime earlier = provider.getAll().get(0);
        assertTrue(CheckIns.save(provider, evening));
        try (ActivityScenario<MyTimeMainActivity> scenario = launch()) {
            waitUntil("the evening", () -> screen.status().equals("Open since 7:05 PM yesterday"));
            assertEquals("Check In", screen.checkInButton().texts().get(0).text());

            screen.button("Still checked in").click();

            waitUntil("both", () -> provider.getAll().size() == 4);
            assertEquals(
                    List.of(today.atStartOfDay(), today.minusDays(1).atTime(23, 59), evening, earlier),
                    provider.getAll());
            waitUntil("the message", () -> screen.isReadyForTheNext() && said() != null);
            assertEquals("Check Out", screen.checkInButton().texts().get(0).text());
            letPass(1000);

            undo();

            waitUntil("the undo", () -> provider.getAll().size() == 2);
            assertEquals(List.of(evening, earlier), provider.getAll());
            waitUntil("the evening again", () -> screen.status().equals("Open since 7:05 PM yesterday"));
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
            assertEquals("Not saved yet. Today would go from 8h 00m to 2h 00m.", screen.status());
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
        }
    }

    // ---- Helpers ----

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
