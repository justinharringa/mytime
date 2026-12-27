package com.harringa.mytime;

import static com.harringa.mytime.testing.TimePickerDialogKt.openTimePicker;
import static com.harringa.mytime.testing.TimePickerDialogKt.timePicker;
import static com.harringa.mytime.testing.Waits.waitUntil;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.Context;
import android.os.Looper;
import android.os.SystemClock;
import android.view.ViewConfiguration;
import android.widget.Toast;

import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;
import androidx.lifecycle.Lifecycle;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;

import com.harringa.mytime.repository.CheckInContentProvider;
import com.harringa.mytime.repository.SavedCheckIn;
import com.harringa.mytime.testing.CheckIns;
import com.harringa.mytime.testing.Databases;
import com.harringa.mytime.testing.Message;
import com.harringa.mytime.testing.Node;
import com.harringa.mytime.testing.ResetCheckInContentProviderRule;
import com.harringa.mytime.testing.Screen;
import com.harringa.mytime.testing.TimeZoneRule;
import com.harringa.mytime.transfer.TransferOutcome;
import com.harringa.mytime.transfer.TransferOutcomes;
import com.harringa.mytime.ui.TestTags;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowToast;

import java.lang.reflect.Field;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicReference;

import kotlin.coroutines.EmptyCoroutineContext;
import kotlinx.coroutines.CoroutineDispatcher;

/** Deleting one check-in from the list. */
@RunWith(RobolectricTestRunner.class)
public class MyTimeMainActivityDeleteTest {

    // A Monday. The list shows the newest day first.
    private static final LocalDate DAY = LocalDate.of(2026, 1, 5);
    private static final String MONDAY = "01/05/26";
    private static final String TUESDAY = "01/06/26";
    private static final String WEDNESDAY = "01/07/26";
    private static final String THURSDAY = "01/08/26";

    private static final long A_FRAME_MILLIS = 16;

    private static final String TITLE = "Delete a check-in";
    private static final String HOW_TO_DELETE = "To delete a check-in, press and hold its day";
    private static final String NINE_ON_MONDAY =
            "Delete the 9:00 AM check-in on Monday, January 5, 2026? This cannot be undone.";
    private static final String HALF_PAST_FIVE_ON_MONDAY =
            "Delete the 5:30 PM check-in on Monday, January 5, 2026? This cannot be undone.";
    private static final String NINE_ON_MONDAY_NOT_DELETED =
            "The 9:00 AM check-in on Monday, January 5, 2026 could not be deleted. It is still saved.";

    private static final String EXPORT_FAILED = "The check-ins could not be written to the file. The file may be"
            + " empty or incomplete, so do not rely on it. Export again.";

    @Rule
    public final ResetCheckInContentProviderRule resetProvider = new ResetCheckInContentProviderRule();

    @Rule
    public final TimeZoneRule timeZone = new TimeZoneRule("America/New_York");

    @Rule
    public final Screen screen = new Screen();

    private final Context context = ApplicationProvider.getApplicationContext();
    private CheckInContentProvider provider;

    @Before
    public void setUp() {
        provider = CheckInContentProvider.getInstance(context);
    }

    // ---- The question ----

    @Test
    public void aLongPressOnADayWithOneCheckInAsksBeforeItDeletesAnything() {
        save(DAY.atTime(9, 0));
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitForListRows(1);

            screen.row(MONDAY).longPress();

            // TalkBack reads the title and the text when the dialog opens
            final Message question = showingDialog();
            assertEquals(TITLE, question.title().text());
            assertEquals(NINE_ON_MONDAY, question.text());
            assertEquals(List.of("Cancel", "Delete"), question.buttons());
            settle();
            assertEquals(List.of(DAY.atTime(9, 0)), provider.getAll());
        }
    }

    @Test
    public void deleteDeletesTheCheckInTheQuestionNamedAndTheListFollows() {
        save(DAY.atTime(9, 0), DAY.plusDays(1).atTime(10, 0));
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitForListRows(2);

            screen.row(MONDAY).longPress();
            assertEquals(NINE_ON_MONDAY, showingDialog().text());
            answer("Delete");

            waitForListRows(1);
            assertEquals(List.of(DAY.plusDays(1).atTime(10, 0)), provider.getAll());
            assertEquals(List.of(TUESDAY), screen.shownDates());
            // And nothing more is said about it, also once a message would no longer wait
            readTheDialog();
            settle();
            assertNoDialog();
            assertTrue(outcomes().getUnseen().getValue().isEmpty());
        }
    }

    @Test
    public void cancelDeletesNothing() {
        save(DAY.atTime(9, 0));
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitForListRows(1);
            screen.row(MONDAY).longPress();

            answer("Cancel");

            settle();
            assertNoDialog();
            assertEquals(List.of(DAY.atTime(9, 0)), provider.getAll());
            waitForListRows(1);
        }
    }

    @Test
    public void backClosesTheQuestionAndDeletesNothing() {
        save(DAY.atTime(9, 0));
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitForListRows(1);
            screen.row(MONDAY).longPress();
            final Message question = showingDialog();
            // As does a tap beside it
            assertTrue(question.goesOnATapBeside());

            question.back();

            settle();
            assertNoDialog();
            assertEquals(List.of(DAY.atTime(9, 0)), provider.getAll());
            // And the next long press asks as ever
            screen.row(MONDAY).longPress();
            assertEquals(NINE_ON_MONDAY, showingDialog().text());
        }
    }

    // Only a long press asks. A tap on a day that has its check-ins says so, and so does a finger
    // that lifts before the press is a long one.
    @Test
    public void aTapOnADayAsksNothingAndSaysHowToDelete() {
        save(DAY.atTime(9, 0), DAY.atTime(17, 0));
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitForListRows(1);
            final Node row = screen.row(MONDAY);

            row.click();
            settle();
            assertNoDialog();
            assertEquals(HOW_TO_DELETE, ShadowToast.getTextOfLatestToast());

            row.fingerDown();
            row.fingerStaysFor(ViewConfiguration.getLongPressTimeout() / 2);
            row.fingerUp();
            settle();
            assertNoDialog();
            assertEquals(2, ShadowToast.shownToastCount());
            // TalkBack is not offered a tap: it has the delete itself as an action
            assertFalse(row.canBeClicked());
            assertEquals(2, provider.getAll().size());
        }
    }

    // A long press is not also a tap, and neither is a tap on a day that takes a check-in
    @Test
    public void onlyATapThatDoesNothingElseSaysHowToDelete() {
        save(DAY.atTime(9, 0), DAY.atTime(17, 0), DAY.plusDays(1).atTime(9, 0));
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitForListRows(2);
            screen.row(MONDAY).longPress();
            showingDialog().button("Cancel").click();
            readTheDialog();
            screen.row("01/06/26").click();
            readTheDialog();

            assertEquals(0, ShadowToast.shownToastCount());
        }
    }

    // Android would show the next toast after it, and has a toast on top of a question
    @Test
    public void theHintGoesWhenSomethingElseIsShown() {
        save(DAY.atTime(9, 0), DAY.atTime(17, 0), DAY.plusDays(1).atTime(9, 0));
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitForListRows(2);
            assertTheHintGoesWith(() -> screen.row(MONDAY).click());
            assertTheHintGoesWith(() -> {
                screen.row(MONDAY).longPress();
                showingDialog().button("Cancel").click();
            });
            assertTheHintGoesWith(() -> {
                openTimePicker(screen).cancel();
            });
            assertTheHintGoesWith(() -> {
                screen.checkInButton().click();
                waitUntil("the check-in", () -> screen.saidOfTheCheckIn() != null);
            });
            assertTheHintGoesWith(() -> {
                outcomes().add(TransferOutcome.ExportFailed.INSTANCE);
                waitUntil("the message", () -> screen.latestMessage() != null);
            });
        }
    }

    private void assertTheHintGoesWith(Runnable next) {
        readTheDialog();
        screen.row(MONDAY).click();
        assertEquals(HOW_TO_DELETE, ShadowToast.getTextOfLatestToast());
        final Toast hint = ShadowToast.getLatestToast();
        assertFalse(shadowOf(hint).isCancelled());
        next.run();
        assertTrue(shadowOf(hint).isCancelled());
    }

    // The finger can be on the day when an export ends
    @Test
    public void aTapSaysNothingUnderAMessageThatHasOpenedSince() {
        save(DAY.atTime(9, 0), DAY.atTime(17, 0));
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitForListRows(1);
            final Node row = screen.row(MONDAY);
            row.fingerDown();
            outcomes().add(TransferOutcome.ExportFailed.INSTANCE);
            waitUntil("the message", () -> screen.latestMessage() != null);
            row.fingerUp();
            assertEquals(0, ShadowToast.shownToastCount());
        }
    }

    // The same for a keyboard
    @Test
    public void enterOnADayThatHasItsCheckInsSaysHowToDelete() {
        save(DAY.atTime(9, 0), DAY.atTime(17, 0));
        screen.isUsedWithAKeyboard();
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitForListRows(1);
            final Node list = screen.tagged(TestTags.CHECK_IN_LIST);
            list.focus();
            list.press("Enter");

            assertNoDialog();
            assertEquals(HOW_TO_DELETE, ShadowToast.getTextOfLatestToast());
        }
    }

    // The second tap of a double tap on Cancel lands on the list
    @Test
    public void aSecondTapOnAButtonOfTheQuestionSaysNothing() {
        save(DAY.atTime(9, 0), DAY.atTime(17, 0));
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitForListRows(1);
            screen.row(MONDAY).longPress();
            showingDialog().button("Cancel").click();
            screen.row(MONDAY).click();
            assertEquals(0, ShadowToast.shownToastCount());

            readTheDialog();
            screen.row(MONDAY).click();
            assertEquals(1, ShadowToast.shownToastCount());
        }
    }

    // The list shows a check-in by its minute, and so does the question, also for one that an
    // old version of the app saved with its seconds
    @Test
    public void theQuestionNamesACheckInAsTheListShowsIt() {
        assertEquals(1, provider.saveCheckIns(List.of(moment(DAY.atTime(9, 0, 30)))));
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitForListRows(1);

            screen.row(MONDAY).longPress();

            assertEquals(NINE_ON_MONDAY, showingDialog().text());
        }
    }

    // ---- A day with more than one ----

    @Test
    public void aLongPressOnADayWithSeveralCheckInsAsksWhichOne() {
        save(DAY.atTime(17, 30), DAY.atTime(9, 0), DAY.atTime(12, 0));
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitForListRows(1);

            screen.row(MONDAY).longPress();

            final Message which = showingDialog();
            assertEquals(TITLE, which.title().text());
            // As the row shows them
            assertEquals(List.of("9:00 AM", "12:00 PM", "5:30 PM"), textsOf(which.choices()));
            assertEquals(List.of("Cancel"), which.buttons());
            // Each is a button for TalkBack, and big enough for a finger
            for (Node choice : which.choices()) {
                assertTrue(choice.canBeClicked());
                assertEquals("android.widget.Button", choice.forTalkBack().getClassName().toString());
                assertTrue(choice.bounds()[3] - choice.bounds()[1] >= 48);
            }
            settle();
            assertEquals(3, provider.getAll().size());
        }
    }

    @Test
    public void pickingOneAsksAboutThatOneAndDeletesOnlyIt() {
        save(DAY.atTime(17, 30), DAY.atTime(9, 0), DAY.atTime(12, 0));
        final List<SavedCheckIn> before = provider.getAllSaved();
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitForListRows(1);
            // Three on a past day: one of them has no partner
            assertEquals("Missing a time", shownTotal(MONDAY));
            screen.row(MONDAY).longPress();
            final Message which = showingDialog();

            // The last of the three, so that neither the first nor the one in the middle is it
            which.choices().get(2).click();

            // Picking is not deleting yet
            final Message question = showingDialog();
            assertNotSame(which, question);
            assertFalse(which.isShowing());
            assertEquals(HALF_PAST_FIVE_ON_MONDAY, question.text());
            settle();
            assertEquals(before, provider.getAllSaved());

            answer("Delete");

            // The day's times and its total follow
            waitUntil("the list to show the day without 5:30 PM", () -> "9:00 AM – 12:00 PM".equals(shownTimes(MONDAY)));
            assertEquals("3h 00m", shownTotal(MONDAY));
            // Newest first: 12:00 and 09:00, each still in its row of the database
            assertEquals(Arrays.asList(before.get(1), before.get(2)), provider.getAllSaved());
        }
    }

    // The question opens where the list of times was. The second tap of a double tap on a time
    // can land on Delete, before anyone has seen which check-in the question names. What makes
    // it the second tap is when the finger goes down: it may well lift later than that.
    @Test
    public void aTapThatFollowsThePickAtOnceDoesNotAnswerTheQuestion() {
        save(DAY.atTime(9, 0), DAY.atTime(12, 0), DAY.atTime(17, 30));
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitForListRows(1);
            screen.row(MONDAY).longPress();
            final int doubleTap = ViewConfiguration.getDoubleTapTimeout();

            final Node choice = showingDialog().choices().get(2);
            final long picked = SystemClock.uptimeMillis();
            choice.click();
            final Message question = showingDialog();
            final Node delete = question.button("Delete");
            // As late as the second tap of a double tap can come
            final long down = picked + doubleTap - 1;
            letPassUntil(down);
            delete.getsAFingerThatWentDownAt(down);
            letPass(doubleTap);
            delete.getsThatFingerLiftedAt(down, SystemClock.uptimeMillis());

            settle();
            assertSame(question, showingDialog());
            assertEquals(HALF_PAST_FIVE_ON_MONDAY, question.text());
            assertEquals(3, provider.getAll().size());

            // It is still there to be answered
            question.button("Delete").click();

            waitUntil("the list to show the day without 5:30 PM", () -> "9:00 AM – 12:00 PM".equals(shownTimes(MONDAY)));
            assertFalse(question.isShowing());
            assertEquals(List.of(DAY.atTime(12, 0), DAY.atTime(9, 0)), provider.getAll());
        }
    }

    // The second tap may reach the app late: it waits while the app is busy, with the list to
    // read again, say. It is still the second tap of a double tap, by when it was made.
    @Test
    public void aTapMadeRightAfterThePickDoesNotAnswerHoweverLateTheAppGetsIt() {
        save(DAY.atTime(9, 0), DAY.atTime(12, 0), DAY.atTime(17, 30));
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitForListRows(1);
            screen.row(MONDAY).longPress();
            final int doubleTap = ViewConfiguration.getDoubleTapTimeout();

            final Node choice = showingDialog().choices().get(2);
            final long picked = SystemClock.uptimeMillis();
            choice.click();
            final long asked = SystemClock.uptimeMillis();
            final Message question = showingDialog();
            final Node delete = question.button("Delete");
            letPassSince(picked, 3L * doubleTap);
            delete.getsATapMadeAt(picked + doubleTap - 1, picked + doubleTap + 50);

            settle();
            assertSame(question, showingDialog());
            assertEquals(3, provider.getAll().size());

            // A tap that was made when the question had been there for as long as a double
            // tap takes answers it
            delete.getsATapMadeAt(asked + doubleTap, asked + doubleTap + 50);

            waitUntil("the list to show the day without 5:30 PM", () -> "9:00 AM – 12:00 PM".equals(shownTimes(MONDAY)));
            assertFalse(question.isShowing());
        }
    }

    // Who does not tap has not tapped twice: TalkBack's click on Delete is one deliberate step,
    // however soon after the question it comes
    @Test
    public void talkBacksClickOnDeleteAnswersTheQuestionAtOnce() {
        save(DAY.atTime(9, 0), DAY.atTime(17, 30));
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitForListRows(1);
            screen.row(MONDAY).longPress();

            showingDialog().choices().get(0).accessibilityClick();
            showingDialog().button("Delete").accessibilityClick();

            waitUntil("the list to show the day without 9:00 AM", () -> "5:30 PM".equals(shownTimes(MONDAY)));
            assertEquals(List.of(DAY.atTime(17, 30)), provider.getAll());
        }
    }

    @Test
    public void cancelWhereTheCheckInsAreListedDeletesNothing() {
        save(DAY.atTime(9, 0), DAY.atTime(17, 30));
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitForListRows(1);
            screen.row(MONDAY).longPress();

            answer("Cancel");

            settle();
            assertNoDialog();
            assertEquals(2, provider.getAll().size());
        }
    }

    // A database from before the same-minute rule has such pairs, and an import brings them
    // back. One of the two is one too many: the other must stay.
    @Test
    public void ofTwoCheckInsAtTheSameTimeTheFirstCanBeDeletedAlone() {
        deletesOnlyThePickedOneOfTwoAtTheSameTime(0);
    }

    @Test
    public void ofTwoCheckInsAtTheSameTimeTheSecondCanBeDeletedAlone() {
        deletesOnlyThePickedOneOfTwoAtTheSameTime(1);
    }

    private void deletesOnlyThePickedOneOfTwoAtTheSameTime(int picked) {
        final Instant nine = moment(DAY.atTime(9, 0));
        assertEquals(3, provider.saveCheckIns(List.of(nine, nine, moment(DAY.atTime(17, 0)))));
        // Newest first, and of the two at 09:00 the one saved later first
        final List<SavedCheckIn> before = provider.getAllSaved();
        final SavedCheckIn firstNine = before.get(2);
        final SavedCheckIn secondNine = before.get(1);
        assertTrue(firstNine.getId() < secondNine.getId());
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitForListRows(1);
            screen.row(MONDAY).longPress();
            assertEquals(List.of("9:00 AM", "9:00 AM", "5:00 PM"), textsOf(showingDialog().choices()));

            showingDialog().choices().get(picked).click();
            assertEquals(NINE_ON_MONDAY, showingDialog().text());
            answer("Delete");

            waitUntil("the list to show one 9:00 AM", () -> "9:00 AM – 5:00 PM".equals(shownTimes(MONDAY)));
            assertEquals(
                    Arrays.asList(before.get(0), picked == 0 ? secondNine : firstNine), provider.getAllSaved());
        }
    }

    // The clock has 01:30 twice that night, an hour apart. The question says which one it is
    // about: there is no way back from the wrong one.
    @Test
    public void ofTwoTimesThatTheClockShowsTwiceTheQuestionSaysWhichItIs() {
        final Instant first = moment(LocalDateTime.of(2026, 11, 1, 1, 30));
        final Instant second = first.plusSeconds(60 * 60);
        assertEquals(3, provider.saveCheckIns(List.of(first, second, second.plusSeconds(60 * 60))));
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitForListRows(1);
            screen.row("11/01/26").longPress();
            assertEquals(List.of("1:30 AM EDT", "1:30 AM EST", "2:30 AM"), textsOf(showingDialog().choices()));

            showingDialog().choices().get(1).click();
            assertEquals("Delete the 1:30 AM EST check-in on Sunday, November 1, 2026? This cannot be undone.",
                    showingDialog().text());
            answer("Delete");

            waitUntil("the list to show one 1:30 AM", () -> "1:30 – 2:30 AM".equals(shownTimes("11/01/26")));
            assertEquals(List.of(second.plusSeconds(60 * 60), first), provider.getAllInstants());
        }
    }

    // ---- Without a long press ----

    // What TalkBack's actions menu offers for a row
    @Test
    public void theDeleteActionOfARowAsksTheSameQuestion() {
        save(DAY.atTime(9, 0), DAY.plusDays(1).atTime(10, 0));
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitForListRows(2);
            final Node row = screen.row(MONDAY);
            assertEquals(List.of("Delete a check-in"), row.actions());

            row.doAction("Delete a check-in");

            assertEquals(NINE_ON_MONDAY, showingDialog().text());
            answer("Delete");
            waitForListRows(1);
            assertEquals(List.of(DAY.plusDays(1).atTime(10, 0)), provider.getAll());
        }
    }

    // What an accessibility service is handed for a row: the long press, which TalkBack then
    // reads as "double-tap and hold to delete a check-in", and the action under its name. And
    // the row is still the one sentence it was.
    @Test
    public void aRowTellsTalkBackOfItsLongPressAndItsDeleteAction() {
        save(DAY.atTime(9, 0));
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitForListRows(1);
            final Node row = screen.row(MONDAY);

            final AccessibilityNodeInfoCompat info = row.forTalkBack();
            assertTrue(info.isLongClickable());
            final List<String> labels = new ArrayList<>();
            for (AccessibilityNodeInfoCompat.AccessibilityActionCompat action : info.getActionList()) {
                if (action.getLabel() != null) {
                    labels.add(action.getId() == AccessibilityNodeInfoCompat.ACTION_LONG_CLICK
                            ? "long click: " + action.getLabel()
                            : action.getLabel().toString());
                }
            }
            assertEquals(
                    List.of("add the missing check-in", "long click: Delete a check-in", "Delete a check-in"), labels);
            assertEquals("Delete a check-in", row.longClickLabel());
            assertTrue(row.isReadAsOne());
            assertEquals("Monday, January 5, 2026. Missing a time. Times: 9:00 AM", row.contentDescription());
            row.accessibilityLongClick();

            assertEquals(NINE_ON_MONDAY, showingDialog().text());
        }
    }

    // ---- With a keyboard ----

    // Who uses a keyboard or a D-pad has no long press. Theirs is Enter, or the middle of the
    // D-pad, held down on the day that the arrow keys have gone to.
    @Test
    public void enterHeldDownOnADayAsksAsALongPressDoes() {
        save(DAY.atTime(9, 0), DAY.plusDays(1).atTime(10, 0));
        screen.isUsedWithAKeyboard();
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitForListRows(2);
            final Node list = screen.tagged(TestTags.CHECK_IN_LIST);
            list.reachWithTab();
            list.press("Down");
            assertEquals(List.of(MONDAY), screen.chosenDays());

            list.hold("Enter");

            assertEquals(NINE_ON_MONDAY, showingDialog().text());
            answer("Delete");
            waitForListRows(1);
            assertEquals(List.of(DAY.plusDays(1).atTime(10, 0)), provider.getAll());
            // The keys are on the day that is left
            assertEquals(List.of(TUESDAY), screen.chosenDays());
        }
    }

    @Test
    public void theMiddleOfADPadHeldDownAsksToo() {
        save(DAY.atTime(9, 0), DAY.atTime(17, 30), DAY.plusDays(1).atTime(10, 0));
        screen.isUsedWithAKeyboard();
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitForListRows(2);
            final Node list = screen.tagged(TestTags.CHECK_IN_LIST);
            list.reachWithTab();
            list.press("Down");

            list.hold("Center");

            assertEquals(List.of("9:00 AM", "5:30 PM"), textsOf(showingDialog().choices()));
            assertEquals(3, provider.getAll().size());
        }
    }

    @Test
    public void theEnterOfANumberPadHeldDownAsksToo() {
        save(DAY.atTime(9, 0));
        screen.isUsedWithAKeyboard();
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitForListRows(1);
            final Node list = screen.tagged(TestTags.CHECK_IN_LIST);
            list.reachWithTab();

            list.hold("NumPadEnter");

            assertEquals(NINE_ON_MONDAY, showingDialog().text());
        }
    }

    // A press is not a long press
    @Test
    public void enterThatIsNotHeldAsksNothing() {
        save(DAY.atTime(9, 0), DAY.atTime(17, 0));
        screen.isUsedWithAKeyboard();
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitForListRows(1);
            final Node list = screen.tagged(TestTags.CHECK_IN_LIST);
            list.reachWithTab();
            assertEquals(List.of(MONDAY), screen.chosenDays());

            list.press("Enter");

            settle();
            assertNoDialog();
        }
    }

    // The key is still down when the question opens, and the question's first button has the
    // focus. What comes of the key from then on is not a click on that button: it would pick a
    // check-in that nobody picked.
    @Test
    public void theKeyThatAskedPicksNoCheckInWhenItIsLetGo() {
        save(DAY.atTime(9, 0), DAY.atTime(17, 30));
        screen.isUsedWithAKeyboard();
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitForListRows(1);
            final Node list = screen.tagged(TestTags.CHECK_IN_LIST);
            list.reachWithTab();
            list.hold("Enter");
            final Message which = showingDialog();
            final Node first = which.choices().get(0);
            first.focus();
            assertTrue(first.hasFocus());

            first.getsTheRestOfAHeldKey("Enter");

            settle();
            assertSame(which, showingDialog());
            assertEquals(List.of("9:00 AM", "5:30 PM"), textsOf(which.choices()));

            // A key that goes down on it picks it
            first.press("Enter");
            assertEquals(NINE_ON_MONDAY, showingDialog().text());
        }
    }

    @Test
    public void theKeyThatAskedDoesNotAnswerWhenItIsLetGo() {
        save(DAY.atTime(9, 0), DAY.plusDays(1).atTime(10, 0));
        screen.isUsedWithAKeyboard();
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitForListRows(2);
            final Node list = screen.tagged(TestTags.CHECK_IN_LIST);
            list.reachWithTab();
            list.press("Down");
            list.hold("Center");
            final Message question = showingDialog();
            assertEquals(NINE_ON_MONDAY, question.text());
            final Node delete = question.button("Delete");
            delete.focus();
            assertTrue(delete.hasFocus());

            delete.getsTheRestOfAHeldKey("Center");

            settle();
            assertSame(question, showingDialog());
            assertEquals(2, provider.getAll().size());

            // A key that goes down on Delete is the answer, with no wait: it is no second tap
            delete.press("Enter");
            waitForListRows(1);
            assertEquals(List.of(DAY.plusDays(1).atTime(10, 0)), provider.getAll());
        }
    }

    // ---- When it is done ----

    // A delete belongs to the process, as a check-in does: it is not lost with its screen
    @Test
    public void aDeleteConfirmedJustBeforeRecreationHappensAndTheListShowsIt() {
        save(DAY.atTime(9, 0), DAY.plusDays(1).atTime(10, 0));
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitForListRows(2);
            screen.row(MONDAY).longPress();

            readTheDialog();
            showingDialog().button("Delete").click();
            scenario.recreate();

            waitForListRows(1);
            assertEquals(List.of(DAY.plusDays(1).atTime(10, 0)), provider.getAll());
        }
    }

    // A question that nobody answered deletes nothing, and a dialog must not outlive its
    // screen. The new screen does not ask again: who still means it presses again.
    @Test
    public void aQuestionGoesAwayWithItsScreenAndDeletesNothing() {
        save(DAY.atTime(9, 0));
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitForListRows(1);
            screen.row(MONDAY).longPress();
            final Message question = showingDialog();

            scenario.recreate();

            assertFalse(question.isShowing());
            waitForListRows(1);
            assertNoDialog();
            assertEquals(List.of(DAY.atTime(9, 0)), provider.getAll());
        }
    }

    @Test
    public void theListOfADaysCheckInsGoesAwayWithItsScreenToo() {
        save(DAY.atTime(9, 0), DAY.atTime(17, 30));
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitForListRows(1);
            screen.row(MONDAY).longPress();
            final Message which = showingDialog();

            scenario.recreate();

            assertFalse(which.isShowing());
            waitForListRows(1);
            assertNoDialog();
            assertEquals(2, provider.getAll().size());
        }
    }

    // A second question takes the place of the first: only the check-in the user sees named
    // is deleted
    @Test
    public void aSecondQuestionReplacesTheFirst() {
        save(DAY.atTime(9, 0), DAY.plusDays(1).atTime(10, 0));
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitForListRows(2);
            screen.row(TUESDAY).longPress();
            final Message first = showingDialog();

            screen.row(MONDAY).longPress();

            assertFalse(first.isShowing());
            assertEquals(NINE_ON_MONDAY, showingDialog().text());
            answer("Delete");
            waitForListRows(1);
            assertEquals(List.of(DAY.plusDays(1).atTime(10, 0)), provider.getAll());
        }
    }

    // The first question is still on the screen for a moment when the second has been asked,
    // and a tap on its Cancel in that moment closes the first, which is gone anyway. The
    // second is the one to answer, and when it has been, the screen is as it was before both.
    @Test
    public void closingAQuestionThatAnotherHasReplacedLeavesTheOtherOpen() {
        save(DAY.atTime(9, 0), DAY.plusDays(1).atTime(10, 0));
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitForListRows(2);
            screen.row(TUESDAY).longPress();
            final Message first = showingDialog();
            anExportFails();
            settle();

            screen.atOnce(
                    screen.row(MONDAY).whenActionIsChosen("Delete a check-in"),
                    first.button("Cancel").whenClicked());

            assertFalse(first.isShowing());
            final Message second = showingDialog();
            assertEquals(NINE_ON_MONDAY, second.text());
            // It holds the message back as any question does
            readTheDialog();
            settle();
            assertSame(second, showingDialog());

            answer("Cancel");

            assertEquals(EXPORT_FAILED, waitForDialogAfter(second).text());
            waitForDialogAfter(second).ok();
            // At once it would be the second tap of a double tap on OK
            readTheDialog();
            screen.checkInButton().click();
            waitUntil("the check-in to be saved", () -> provider.getAll().size() == 3);
        }
    }

    // The day whose total just changed is the one the user is looking at: the list must not
    // jump back to its top, as it does to show a new check-in
    @Test
    public void theListStaysWhereItIsAfterADelete() {
        saveSixtyDays(DAY.atTime(9, 0).toLocalTime(), DAY.atTime(17, 0).toLocalTime());
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitForALongList();
            final Node list = screen.tagged(TestTags.CHECK_IN_LIST);
            // The newest day is row 0, so these are rows 40 and 41
            final String atTheTop = shownDate(DAY.plusDays(19));
            final String under = shownDate(DAY.plusDays(18));
            list.scrollToRow(40, 7);
            assertEquals(atTheTop, screen.shownDates().get(0));
            assertEquals(list.bounds()[1] - 7, screen.row(atTheTop).top());

            screen.row(under).longPress();
            showingDialog().choices().get(0).click();
            answer("Delete");

            waitUntil("the day to show one check-in less", () -> "5:00 PM".equals(shownTimes(under)));
            settle();
            assertEquals(atTheTop, screen.shownDates().get(0));
            assertEquals(list.bounds()[1] - 7, screen.row(atTheTop).top());

            // And a long press on the day asks about what it has now
            readTheDialog();
            screen.row(under).longPress();
            assertEquals(
                    "Delete the 5:00 PM check-in on Friday, January 23, 2026? This cannot be undone.",
                    showingDialog().text());
        }
    }

    // A finger is down on a day, and the list changes under it before the press is a long
    // one: the next delete right after one that took a day's last check-in, or a press while
    // an import ends. Another day is in that place now, and nobody pressed that day. (On a
    // phone, Compose may also end a press whose row has moved from under the finger, and then
    // nothing is asked. Here it does not.)
    @Test
    @Config(qualifiers = "w360dp-h800dp")
    public void aLongPressUnderWhichTheListChangesAsksAboutTheDayThatWasPressed() throws Exception {
        save(
                DAY.atTime(9, 0), DAY.plusDays(1).atTime(9, 0),
                DAY.plusDays(2).atTime(9, 0), DAY.plusDays(3).atTime(9, 0));
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitForListRows(4);
            final Node tuesday = screen.row(TUESDAY);
            final int[] pressedAt = tuesday.bounds();
            final CountDownLatch otherWork = occupyTheDatabaseThread();
            try {
                // Wednesday's only check-in, and the list has not caught up yet
                screen.row(WEDNESDAY).longPress();
                answer("Delete");
                settle();
                assertEquals(4, screen.shownDates().size());

                // A finger goes down on Tuesday, the third row
                tuesday.fingerDown();
            } finally {
                otherWork.countDown();
            }
            // The list catches up under the finger
            waitUntil("the list to show the delete", () -> screen.shownDates().size() == 3);
            assertEquals(List.of(THURSDAY, TUESDAY, MONDAY), screen.shownDates());
            assertEquals(Arrays.toString(pressedAt), Arrays.toString(screen.row(MONDAY).bounds()));
            assertNoDialog();

            tuesday.fingerStaysFor(2L * ViewConfiguration.getLongPressTimeout());

            // Monday is where the finger is now. The press was on Tuesday, and Tuesday is what
            // it asks about.
            assertEquals(
                    "Delete the 9:00 AM check-in on Tuesday, January 6, 2026? This cannot be undone.",
                    showingDialog().text());
            assertEquals(3, provider.getAll().size());
        }
    }

    // With TalkBack, the place in the list is the row it reads, and TalkBack goes back to that
    // row when the question closes. A list that is then made anew takes the row away under
    // it, and the user has to find the day again to hear its new total, or to delete a second
    // check-in from it. So after a delete the rows stay the rows they were, with new contents.
    // (That they stay is as far as a test can see: there is no TalkBack here.)
    @Test
    public void theRowsOfTheListStayTheRowsTheyWereAfterADelete() {
        saveSixtyDays(DAY.atTime(9, 0).toLocalTime(), DAY.atTime(17, 0).toLocalTime());
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitForALongList();
            final String atTheTop = shownDate(DAY.plusDays(19));
            final String under = shownDate(DAY.plusDays(18));
            screen.tagged(TestTags.CHECK_IN_LIST).scrollToRow(40, 7);
            final int rowBefore = screen.row(under).id();
            final int rowAboveBefore = screen.row(atTheTop).id();
            screen.row(under).doAction("Delete a check-in");
            showingDialog().choices().get(0).click();
            answer("Delete");

            waitUntil("the day to show one check-in less", () -> "5:00 PM".equals(shownTimes(under)));
            settle();
            assertEquals(atTheTop, screen.shownDates().get(0));
            assertEquals(rowBefore, screen.row(under).id());
            assertEquals(rowAboveBefore, screen.row(atTheTop).id());
            assertEquals(List.of("Delete a check-in"), screen.row(under).actions());
            // And what it asks about is what the day has now
            screen.row(under).doAction("Delete a check-in");
            assertEquals(
                    "Delete the 5:00 PM check-in on Friday, January 23, 2026? This cannot be undone.",
                    showingDialog().text());
        }
    }

    // A day whose last check-in is deleted goes, and the days around it stay the rows they were
    @Test
    public void theOtherRowsStayWhenADayGoes() {
        save(DAY.atTime(9, 0), DAY.plusDays(1).atTime(9, 0), DAY.plusDays(2).atTime(9, 0));
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitForListRows(3);
            final int monday = screen.row(MONDAY).id();
            final int wednesday = screen.row(WEDNESDAY).id();

            screen.row(TUESDAY).longPress();
            answer("Delete");

            waitForListRows(2);
            assertEquals(List.of(WEDNESDAY, MONDAY), screen.shownDates());
            assertEquals(monday, screen.row(MONDAY).id());
            assertEquals(wednesday, screen.row(WEDNESDAY).id());
        }
    }

    // Only then. Every other reload still starts at the top, where a new check-in shows
    @Test
    public void theListStillGoesBackToItsTopWhenTheUserComesBack() {
        saveSixtyDays(DAY.atTime(9, 0).toLocalTime());
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitForALongList();
            screen.tagged(TestTags.CHECK_IN_LIST).scrollToRow(40, 7);
            assertEquals(shownDate(DAY.plusDays(19)), screen.shownDates().get(0));

            final Object readBefore = listRead(scenario);
            scenario.moveToState(Lifecycle.State.CREATED);
            scenario.moveToState(Lifecycle.State.RESUMED);

            waitUntil("the list to be read again", () -> listRead(scenario) != readBefore);
            settle();
            assertEquals(shownDate(DAY.plusDays(59)), screen.shownDates().get(0));
            assertEquals(0, screen.tagged(TestTags.CHECK_IN_LIST).scrolledBy());
        }
    }

    // Nor does a delete keep the next list in its place: the check-in that follows it shows
    @Test
    public void theListGoesBackToItsTopForACheckInAfterADelete() {
        saveSixtyDays(DAY.atTime(9, 0).toLocalTime(), DAY.atTime(17, 0).toLocalTime());
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitForALongList();
            final String under = shownDate(DAY.plusDays(18));
            screen.tagged(TestTags.CHECK_IN_LIST).scrollToRow(40, 7);
            screen.row(under).longPress();
            showingDialog().choices().get(0).click();
            answer("Delete");
            waitUntil("the day to show one check-in less", () -> "5:00 PM".equals(shownTimes(under)));
            readTheDialog();

            screen.checkInButton().click();

            waitUntil("the check-in to be saved", () -> provider.getAll().size() == 120);
            waitUntil("the list to show its top", () -> screen.tagged(TestTags.CHECK_IN_LIST).scrolledBy() == 0);
        }
    }

    // ---- Together with the messages about exports and imports ----

    // An export or import ends when it ends, and its message opens over whatever is on screen.
    // Over a question about a delete, the tap on its way to Delete or Cancel would land on the
    // message's OK, and the message would count as read.
    @Test
    public void aMessageWaitsWhileAQuestionAboutADeleteIsOpen() {
        save(DAY.atTime(9, 0));
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitForListRows(1);
            screen.row(MONDAY).longPress();
            final Message question = showingDialog();

            anExportFails();

            settle();
            assertSame(question, showingDialog());
            assertEquals(NINE_ON_MONDAY, question.text());
            assertEquals(1, outcomes().getUnseen().getValue().size());

            answer("Cancel");

            assertEquals(EXPORT_FAILED, waitForDialogAfter(question).text());
            assertEquals(1, outcomes().getUnseen().getValue().size());
            assertEquals(List.of(DAY.atTime(9, 0)), provider.getAll());
        }
    }

    // The message opens where the question's buttons were. The second tap of a double tap on
    // Delete or Cancel must not land on its OK.
    @Test
    public void aMessageThatWaitedDoesNotOpenUnderASecondTapOnTheQuestion() {
        save(DAY.atTime(9, 0));
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitForListRows(1);
            screen.row(MONDAY).longPress();
            final Message question = showingDialog();
            anExportFails();
            settle();

            final long tapped = SystemClock.uptimeMillis();
            question.button("Cancel").click();
            letPassSince(tapped, lateForASecondTap());

            assertFalse(question.isShowing());
            assertNoDialog();
            assertEquals(EXPORT_FAILED, waitForDialogAfter(question).text());
        }
    }

    // Nor a message that only arrives in that moment: the one about the delete itself, when
    // the database refuses it
    @Test
    public void aMessageThatComesAsTheQuestionClosesDoesNotOpenUnderASecondTapEither() {
        save(DAY.atTime(9, 0));
        Databases.refuseToDelete(context);
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitForListRows(1);
            screen.row(MONDAY).longPress();
            final Message question = showingDialog();
            readTheDialog();

            final long tapped = SystemClock.uptimeMillis();
            question.button("Delete").click();
            // The delete fails and the activity hears of it, with next to no time passing on
            // the main thread's clock
            final long giveUpAt = System.currentTimeMillis() + 10_000;
            while (outcomes().getUnseen().getValue().isEmpty()) {
                assertTrue("the delete was never refused", System.currentTimeMillis() < giveUpAt);
                shadowOf(Looper.getMainLooper()).idle();
            }
            shadowOf(Looper.getMainLooper()).idle();
            assertFalse(question.isShowing());
            assertNoDialog();

            letPassSince(tapped, lateForASecondTap());
            assertNoDialog();

            assertEquals(NINE_ON_MONDAY_NOT_DELETED, waitForDialogAfter(question).text());
        }
    }

    // Nothing opens where the question was, but the screen under it is there: the second tap of
    // a double tap on Cancel can land on Check In
    @Test
    public void aSecondTapOnTheQuestionDoesNotCheckIn() {
        save(DAY.atTime(9, 0));
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitForListRows(1);
            screen.row(MONDAY).longPress();
            final Message question = showingDialog();
            readTheDialog();
            final int doubleTap = ViewConfiguration.getDoubleTapTimeout();
            final Node checkIn = screen.checkInButton();

            final long tapped = SystemClock.uptimeMillis();
            question.button("Cancel").click();
            assertFalse(question.isShowing());
            // The second tap: down while it still is one, and up when it pleases
            letPassSince(tapped, lateForASecondTap());
            checkIn.fingerDown();
            letPass(doubleTap);
            checkIn.fingerUp();

            settle();
            assertEquals(List.of(DAY.atTime(9, 0)), provider.getAll());

            // A tap on Check In that is one is a check-in as ever
            checkIn.click();
            waitUntil("the check-in to be saved", () -> provider.getAll().size() == 2);
        }
    }

    // While the question is open, the screen under it takes no tap. (A dialog keeps them from
    // it, but for the one that was on its way when the dialog opened.)
    @Test
    public void aTapOnCheckInUnderAQuestionDoesNotCheckIn() {
        save(DAY.atTime(9, 0));
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitForListRows(1);
            screen.row(MONDAY).longPress();
            final Message question = showingDialog();
            readTheDialog();

            screen.checkInButton().click();

            settle();
            assertSame(question, showingDialog());
            assertEquals(List.of(DAY.atTime(9, 0)), provider.getAll());
        }
    }

    // Enter may be down when a message opens: held on a day, or on Check In, while an import
    // ends. The message's one button has the focus, and what comes of the key from then on
    // must not be a click on it, which would count as having read the message.
    @Test
    public void aKeyHeldSinceBeforeAMessageOpenedDoesNotReadIt() {
        save(DAY.atTime(9, 0));
        screen.isUsedWithAKeyboard();
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitForListRows(1);
            anExportFails();
            waitUntil("the message", () -> {
                final Message dialog = screen.latestMessage();
                return dialog != null && dialog.isShowing();
            });
            final Message message = showingDialog();
            final Node ok = message.button("OK");
            ok.focus();
            assertTrue(ok.hasFocus());

            ok.getsTheRestOfAHeldKey("Enter");

            settle();
            assertSame(message, showingDialog());
            assertEquals(1, outcomes().getUnseen().getValue().size());

            // A key that goes down on OK is the user's OK
            ok.press("Enter");
            waitUntil("the message to close", () -> !message.isShowing());
            assertTrue(outcomes().getUnseen().getValue().isEmpty());
        }
    }

    // And the other way round. A long press that began before a message opened ends under it.
    @Test
    public void aLongPressThatEndsUnderAMessageAsksNothing() {
        save(DAY.atTime(9, 0));
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitForListRows(1);
            anExportFails();
            waitUntil("the message", () -> {
                final Message dialog = screen.latestMessage();
                return dialog != null && dialog.isShowing();
            });
            final Message message = showingDialog();

            screen.row(MONDAY).longPress();

            settle();
            assertSame(message, showingDialog());
            assertEquals(EXPORT_FAILED, message.text());

            // Once the message is read, the long press asks as ever
            message.ok();
            screen.row(MONDAY).longPress();
            assertEquals(NINE_ON_MONDAY, showingDialog().text());
        }
    }

    // From the list of a day's check-ins to the question about one of them, no message gets
    // in between
    @Test
    public void aMessageWaitsThroughBothQuestionsOfADelete() {
        save(DAY.atTime(9, 0), DAY.atTime(17, 30));
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitForListRows(1);
            screen.row(MONDAY).longPress();
            final Message which = showingDialog();
            anExportFails();
            settle();
            assertSame(which, showingDialog());

            which.choices().get(0).click();

            final Message question = showingDialog();
            settle();
            assertSame(question, showingDialog());
            assertEquals(NINE_ON_MONDAY, question.text());

            answer("Delete");

            assertEquals(EXPORT_FAILED, waitForDialogAfter(question).text());
            waitUntil("the list to show the day without 9:00 AM", () -> "5:30 PM".equals(shownTimes(MONDAY)));
            assertEquals(List.of(DAY.atTime(17, 30)), provider.getAll());
        }
    }

    // A question that the user cancels and asks again at once: the first one's moment of
    // holding messages back ends under the second, and must not let one through
    @Test
    public void aMessageWaitsForAQuestionAskedAgainRightAfterTheFirstWasClosed() {
        save(DAY.atTime(9, 0));
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitForListRows(1);
            screen.row(MONDAY).longPress();
            final Message first = showingDialog();
            anExportFails();
            settle();

            // Closed, and asked again with no time in between
            screen.atOnce(
                    first.button("Cancel").whenClicked(),
                    screen.row(MONDAY).whenActionIsChosen("Delete a check-in"));
            assertFalse(first.isShowing());

            final Message second = showingDialog();
            assertNotSame(first, second);
            readTheDialog();
            settle();
            assertSame(second, showingDialog());
            assertEquals(NINE_ON_MONDAY, second.text());

            answer("Cancel");

            assertEquals(EXPORT_FAILED, waitForDialogAfter(second).text());
            assertEquals(List.of(DAY.atTime(9, 0)), provider.getAll());
        }
    }

    // The question is gone with its screen, and the message is the next screen's to show
    @Test
    public void aMessageThatWaitedForAQuestionShowsOnTheNextScreen() {
        save(DAY.atTime(9, 0));
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitForListRows(1);
            screen.row(MONDAY).longPress();
            final Message question = showingDialog();
            anExportFails();
            settle();

            scenario.recreate();

            assertFalse(question.isShowing());
            assertEquals(EXPORT_FAILED, waitForDialogAfter(question).text());
            assertEquals(List.of(DAY.atTime(9, 0)), provider.getAll());
        }
    }

    // ---- Together with everything else that uses the database ----

    // All database work runs on one thread, one piece after the other. So a delete cannot land
    // in the middle of an import's transaction, and an export reads the check-ins either with
    // the deleted one or without it.
    @Test
    public void aDeleteWaitsForItsTurnOnTheDatabaseThread() throws Exception {
        save(DAY.atTime(9, 0));
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitForListRows(1);
            final CountDownLatch otherWork = occupyTheDatabaseThread();
            try {
                screen.row(MONDAY).longPress();
                answer("Delete");

                settle();
                Thread.sleep(300);
                settle();
                // Read on this thread, which waits for nothing
                assertEquals(List.of(DAY.atTime(9, 0)), provider.getAll());
            } finally {
                otherWork.countDown();
            }

            waitForListRows(0);
            assertEquals(Collections.emptyList(), provider.getAll());
        }
    }

    // A delete that the user has confirmed belongs to the process, not to the screen: the
    // screen may be rotated or closed while the delete still waits behind an import
    @Test
    public void aDeleteThatIsStillWaitingWhenItsScreenGoesStillHappens() throws Exception {
        save(DAY.atTime(9, 0), DAY.plusDays(1).atTime(10, 0));
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitForListRows(2);
            final CountDownLatch otherWork = occupyTheDatabaseThread();
            try {
                screen.row(MONDAY).longPress();
                answer("Delete");

                scenario.recreate();

                assertEquals(2, provider.getAll().size());
            } finally {
                otherWork.countDown();
            }

            waitForListRows(1);
            assertEquals(List.of(DAY.plusDays(1).atTime(10, 0)), provider.getAll());
        }
    }

    // ---- When the database refuses ----

    // A full disk, say
    @Test
    public void aDeleteTheDatabaseRefusesIsReportedAndTheCheckInStays() {
        save(DAY.atTime(9, 0));
        Databases.refuseToDelete(context);
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitForListRows(1);
            screen.row(MONDAY).longPress();
            final Message question = showingDialog();

            answer("Delete");

            final Message message = waitForDialogAfter(question);
            assertEquals(TITLE, message.title().text());
            assertEquals(NINE_ON_MONDAY_NOT_DELETED, message.text());
            assertEquals(List.of(DAY.atTime(9, 0)), provider.getAll());
            waitForListRows(1);
        }
    }

    // The user believes the check-in is gone: the next screen must tell them that it is not
    @Test
    public void aDeleteTheDatabaseRefusesIsReportedAlsoAfterTheActivityIsClosed() {
        save(DAY.atTime(9, 0));
        Databases.refuseToDelete(context);
        final Message question;
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitForListRows(1);
            screen.row(MONDAY).longPress();
            question = showingDialog();
            readTheDialog();
            question.button("Delete").click();
            scenario.onActivity(MyTimeMainActivity::finish);
        }

        try (ActivityScenario<MyTimeMainActivity> reopened = ActivityScenario.launch(MyTimeMainActivity.class)) {
            assertEquals(NINE_ON_MONDAY_NOT_DELETED, waitForDialogAfter(question).text());
        }
    }

    // ---- Helpers ----

    private void save(LocalDateTime... checkIns) {
        for (LocalDateTime checkIn : checkIns) {
            assertTrue(CheckIns.save(provider, checkIn));
        }
    }

    /** Sixty days from DAY on, each with a check-in at each of the times. */
    private void saveSixtyDays(java.time.LocalTime... times) {
        final List<Instant> checkIns = new ArrayList<>();
        for (int day = 0; day < 60; day++) {
            for (java.time.LocalTime time : times) {
                checkIns.add(moment(DAY.plusDays(day).atTime(time)));
            }
        }
        assertEquals(checkIns.size(), provider.saveCheckIns(checkIns));
    }

    private static String shownDate(LocalDate date) {
        return date.format(java.time.format.DateTimeFormatter.ofPattern("MM/dd/yy"));
    }

    private TransferOutcomes outcomes() {
        return TransferOutcomes.of((Application) context);
    }

    /** As when an export that was running ends badly: its message is the next to show. */
    private void anExportFails() {
        outcomes().add(TransferOutcome.ExportFailed.INSTANCE);
    }

    private static Instant moment(LocalDateTime localTime) {
        return localTime.atZone(ZoneId.systemDefault()).toInstant();
    }

    private void waitForListRows(int rows) {
        waitUntil("the list to show " + rows + " rows", () -> screen.rowCount() == rows);
    }

    /** A list of more days than the screen has room for shows as many as it has room for. */
    private void waitForALongList() {
        waitUntil("the list to show its rows", () -> screen.rowCount() > 1);
    }

    private Message showingDialog() {
        final Message dialog = screen.latestMessage();
        assertNotNull("no dialog was shown", dialog);
        assertTrue("the dialog is not showing", dialog.isShowing());
        return dialog;
    }

    private void assertNoDialog() {
        final Message dialog = screen.latestMessage();
        assertTrue("a dialog is showing", dialog == null || !dialog.isShowing());
    }

    private Message waitForDialogAfter(Message earlier) {
        waitUntil("the next message", () -> {
            final Message dialog = screen.latestMessage();
            return dialog != earlier && dialog.isShowing();
        });
        return screen.latestMessage();
    }

    /**
     * Taps a button of the dialog that is showing, as a user who has read it does: not in the
     * first moment that it is there. Then lets the tap arrive.
     */
    private void answer(String button) {
        final Message dialog = showingDialog();
        readTheDialog();
        dialog.button(button).click();
        waitUntil("the dialog to close", () -> !dialog.isShowing());
    }

    /**
     * How long after a tap a second one comes late, and is still the second of a double tap, on
     * the clock of the main thread. Not to the last millisecond: a tap takes a while on that
     * clock here, and so does every look at the screen, as Compose draws its frames.
     */
    private static long lateForASecondTap() {
        return ViewConfiguration.getDoubleTapTimeout() * 2L / 3;
    }

    /** Longer than the second tap of a double tap takes to follow the first. */
    private static void readTheDialog() {
        letPass(ViewConfiguration.getDoubleTapTimeout());
    }

    private static void letPass(long millis) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(millis));
    }

    /**
     * Lets time pass until it is {@code millis} after {@code since}, on the clock of the main thread.
     * A frame that is drawn at the very end takes it a little further.
     */
    private static void letPassSince(long since, long millis) {
        final long left = since + millis - SystemClock.uptimeMillis();
        assertTrue("it is later than that already, by " + -left, left >= 0);
        letPass(left);
        final long over = SystemClock.uptimeMillis() - since - millis;
        assertTrue("it is " + over + " later than that", over >= 0 && over <= A_FRAME_MILLIS);
    }

    /** Lets time pass until it is {@code time} on the clock of the main thread, if it is not yet. */
    private static void letPassUntil(long time) {
        final long left = time - SystemClock.uptimeMillis();
        if (left > 0) {
            letPass(left);
        }
    }

    /** Lets everything that is due on the main thread and the database thread happen. */
    private static void settle() {
        final long[] rounds = {0};
        waitUntil("three rounds", () -> ++rounds[0] > 3);
    }

    private String shownTimes(String date) {
        final Node row = screen.rowOrNull(date);
        return row == null ? null : row.tagged(TestTags.DAY_TIMES).get(0).text();
    }

    private String shownTotal(String date) {
        return screen.row(date).tagged(TestTags.DAY_TOTAL).get(0).text();
    }

    private static List<String> textsOf(List<Node> nodes) {
        final List<String> texts = new ArrayList<>();
        for (Node node : nodes) {
            texts.add(node.text());
        }
        return texts;
    }

    /** The list as the screen last read it: another one each time it is read. */
    private Object listRead(ActivityScenario<MyTimeMainActivity> scenario) {
        final AtomicReference<Object> read = new AtomicReference<>();
        scenario.onActivity(activity -> read.set(screen.listReadBy(activity)));
        return read.get();
    }

    /**
     * Gives the app's one database thread something to do that does not end until the latch
     * this returns is counted down. The dispatcher is found by its name in MyTimeMainActivity.kt.
     */
    static CountDownLatch occupyTheDatabaseThread() throws Exception {
        final Field field = Class.forName("com.harringa.mytime.MyTimeMainActivityKt")
                .getDeclaredField("databaseDispatcher");
        field.setAccessible(true);
        final CoroutineDispatcher databaseDispatcher = (CoroutineDispatcher) field.get(null);
        final CountDownLatch occupied = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        databaseDispatcher.dispatch(EmptyCoroutineContext.INSTANCE, () -> {
            occupied.countDown();
            try {
                release.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
        occupied.await();
        return release;
    }
}
