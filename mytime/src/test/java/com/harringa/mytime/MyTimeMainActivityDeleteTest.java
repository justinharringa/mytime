package com.harringa.mytime;

import static com.harringa.mytime.MyTimeMainActivityTest.waitForListRows;
import static com.harringa.mytime.testing.Waits.waitUntil;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.AlertDialog;
import android.app.Application;
import android.content.Context;
import android.os.Looper;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.accessibility.AccessibilityManager;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.ListView;
import android.widget.TextView;

import androidx.lifecycle.Lifecycle;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;

import com.harringa.mytime.repository.CheckInContentProvider;
import com.harringa.mytime.repository.SavedCheckIn;
import com.harringa.mytime.testing.Databases;
import com.harringa.mytime.testing.ResetCheckInContentProviderRule;
import com.harringa.mytime.testing.TimeZoneRule;
import com.harringa.mytime.transfer.TransferOutcome;
import com.harringa.mytime.transfer.TransferOutcomes;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.shadows.ShadowAlertDialog;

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

    // A Monday
    private static final LocalDate DAY = LocalDate.of(2026, 1, 5);

    private static final String TITLE = "Delete a check-in";
    private static final String NINE_ON_MONDAY =
            "Delete the 09:00 check-in on Monday, January 5, 2026? This cannot be undone.";

    private static final String EXPORT_FAILED = "The check-ins could not be written to the file. The file may be"
            + " empty or incomplete, so do not rely on it. Export again.";

    @Rule
    public final ResetCheckInContentProviderRule resetProvider = new ResetCheckInContentProviderRule();

    @Rule
    public final TimeZoneRule timeZone = new TimeZoneRule("America/New_York");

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
            waitForListRows(scenario, 1);

            longPress(scenario, 0);

            // TalkBack reads the title and the text when the dialog opens
            final AlertDialog question = showingDialog();
            assertEquals(TITLE, shadowOf(question).getTitle().toString());
            assertEquals(NINE_ON_MONDAY, shadowOf(question).getMessage().toString());
            assertEquals("Delete", question.getButton(AlertDialog.BUTTON_POSITIVE).getText().toString());
            assertEquals("Cancel", question.getButton(AlertDialog.BUTTON_NEGATIVE).getText().toString());
            assertEquals(View.GONE, question.getButton(AlertDialog.BUTTON_NEUTRAL).getVisibility());
            settle();
            assertEquals(List.of(DAY.atTime(9, 0)), provider.getAll());
        }
    }

    @Test
    public void deleteDeletesTheCheckInTheQuestionNamedAndTheListFollows() {
        save(DAY.atTime(9, 0), DAY.plusDays(1).atTime(10, 0));
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitForListRows(scenario, 2);

            // The newest day comes first
            longPress(scenario, 1);
            assertEquals(NINE_ON_MONDAY, shadowOf(showingDialog()).getMessage().toString());
            answer(AlertDialog.BUTTON_POSITIVE);

            waitForListRows(scenario, 1);
            assertEquals(List.of(DAY.plusDays(1).atTime(10, 0)), provider.getAll());
            assertEquals(List.of("01/06/26"), shownDates(scenario));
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
            waitForListRows(scenario, 1);
            longPress(scenario, 0);

            answer(AlertDialog.BUTTON_NEGATIVE);

            settle();
            assertNoDialog();
            assertEquals(List.of(DAY.atTime(9, 0)), provider.getAll());
            waitForListRows(scenario, 1);
        }
    }

    // Back, or a tap beside the dialog
    @Test
    public void closingTheQuestionWithoutAnAnswerDeletesNothing() {
        save(DAY.atTime(9, 0));
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitForListRows(scenario, 1);
            longPress(scenario, 0);

            scenario.onActivity(activity -> showingDialog().cancel());

            settle();
            assertNoDialog();
            assertEquals(List.of(DAY.atTime(9, 0)), provider.getAll());
        }
    }

    // The list shows a check-in by its minute, and so does the question, also for one that an
    // old version of the app saved with its seconds
    @Test
    public void theQuestionNamesACheckInAsTheListShowsIt() {
        assertEquals(1, provider.saveCheckIns(List.of(moment(DAY.atTime(9, 0, 30)))));
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitForListRows(scenario, 1);

            longPress(scenario, 0);

            assertEquals(NINE_ON_MONDAY, shadowOf(showingDialog()).getMessage().toString());
        }
    }

    // ---- A day with more than one ----

    @Test
    public void aLongPressOnADayWithSeveralCheckInsAsksWhichOne() {
        save(DAY.atTime(17, 30), DAY.atTime(9, 0), DAY.atTime(12, 0));
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitForListRows(scenario, 1);

            longPress(scenario, 0);

            final AlertDialog which = showingDialog();
            assertEquals(TITLE, shadowOf(which).getTitle().toString());
            // As the row shows them
            assertEquals(List.of("09:00", "12:00", "17:30"), itemsOf(which));
            assertEquals("Cancel", which.getButton(AlertDialog.BUTTON_NEGATIVE).getText().toString());
            assertEquals(View.GONE, which.getButton(AlertDialog.BUTTON_POSITIVE).getVisibility());
            settle();
            assertEquals(3, provider.getAll().size());
        }
    }

    @Test
    public void pickingOneAsksAboutThatOneAndDeletesOnlyIt() {
        save(DAY.atTime(17, 30), DAY.atTime(9, 0), DAY.atTime(12, 0));
        final List<SavedCheckIn> before = provider.getAllSaved();
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitForListRows(scenario, 1);
            // Three on a past day: one of them has no partner
            assertEquals("Missing Check In", shownTotal(scenario, 0));
            longPress(scenario, 0);
            final AlertDialog which = showingDialog();

            // The last of the three, so that neither the first nor the one in the middle is it
            pick(which, 2);

            // Picking is not deleting yet
            final AlertDialog question = showingDialog();
            assertNotSame(which, question);
            assertFalse(which.isShowing());
            assertEquals(
                    "Delete the 17:30 check-in on Monday, January 5, 2026? This cannot be undone.",
                    shadowOf(question).getMessage().toString());
            settle();
            assertEquals(before, provider.getAllSaved());

            answer(AlertDialog.BUTTON_POSITIVE);

            // The day's times and its total follow
            waitUntil("the list to show the day without 17:30", () -> "09:00  12:00".equals(shownTimes(scenario, 0)));
            assertEquals("03h 00m", shownTotal(scenario, 0));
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
            waitForListRows(scenario, 1);
            longPress(scenario, 0);
            final int doubleTap = ViewConfiguration.getDoubleTapTimeout();
            assertTrue("no time to tap twice in", doubleTap > 1);

            scenario.onActivity(activity -> {
                pick(showingDialog(), 2);
                final AlertDialog question = showingDialog();
                // As late as the second tap of a double tap can come
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(doubleTap - 1));
                tap(question.getButton(AlertDialog.BUTTON_POSITIVE));
            });

            settle();
            final AlertDialog question = showingDialog();
            assertEquals(
                    "Delete the 17:30 check-in on Monday, January 5, 2026? This cannot be undone.",
                    shadowOf(question).getMessage().toString());
            assertEquals(3, provider.getAll().size());

            // It is still there to be answered
            tap(question.getButton(AlertDialog.BUTTON_POSITIVE));

            waitUntil("the list to show the day without 17:30", () -> "09:00  12:00".equals(shownTimes(scenario, 0)));
            assertFalse(question.isShowing());
            assertEquals(List.of(DAY.atTime(12, 0), DAY.atTime(9, 0)), provider.getAll());
        }
    }

    @Test
    public void cancelWhereTheCheckInsAreListedDeletesNothing() {
        save(DAY.atTime(9, 0), DAY.atTime(17, 30));
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitForListRows(scenario, 1);
            longPress(scenario, 0);

            answer(AlertDialog.BUTTON_NEGATIVE);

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
            waitForListRows(scenario, 1);
            longPress(scenario, 0);
            assertEquals(List.of("09:00", "09:00", "17:00"), itemsOf(showingDialog()));

            pick(showingDialog(), picked);
            assertEquals(NINE_ON_MONDAY, shadowOf(showingDialog()).getMessage().toString());
            answer(AlertDialog.BUTTON_POSITIVE);

            waitUntil("the list to show one 09:00", () -> "09:00  17:00".equals(shownTimes(scenario, 0)));
            assertEquals(
                    Arrays.asList(before.get(0), picked == 0 ? secondNine : firstNine), provider.getAllSaved());
        }
    }

    // ---- Without a long press ----

    // What TalkBack's actions menu offers for a row
    @Test
    public void theDeleteActionOfARowAsksTheSameQuestion() {
        save(DAY.atTime(9, 0), DAY.plusDays(1).atTime(10, 0));
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitForListRows(scenario, 2);

            scenario.onActivity(activity -> {
                final View row = shownRow(activity, 1);
                assertEquals("Delete a check-in", labelOfAction(row, R.id.action_delete_check_in));
                assertTrue(row.performAccessibilityAction(R.id.action_delete_check_in, null));
            });

            assertEquals(NINE_ON_MONDAY, shadowOf(showingDialog()).getMessage().toString());
            answer(AlertDialog.BUTTON_POSITIVE);
            waitForListRows(scenario, 1);
            assertEquals(List.of(DAY.plusDays(1).atTime(10, 0)), provider.getAll());
        }
    }

    // The list gives each row what TalkBack needs to know of a list item, the long press among
    // it, unless the row brings a delegate of its own. The delete action must not cost the row
    // that.
    @Test
    public void withTalkBackOnARowHasTheListsLongPressAndTheDeleteAction() {
        turnOnTalkBack();
        save(DAY.atTime(9, 0));
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitForListRows(scenario, 1);

            scenario.onActivity(activity -> {
                final View row = shownRow(activity, 0);
                assertEquals("Delete a check-in", labelOfAction(row, R.id.action_delete_check_in));
                final AccessibilityNodeInfo info = row.createAccessibilityNodeInfo();
                assertTrue(info.isLongClickable());
                assertTrue(info.getActionList().contains(AccessibilityNodeInfo.AccessibilityAction.ACTION_LONG_CLICK));
                assertNotNull("not a list item", info.getCollectionItemInfo());

                assertTrue(row.performAccessibilityAction(AccessibilityNodeInfo.ACTION_LONG_CLICK, null));
            });

            assertEquals(NINE_ON_MONDAY, shadowOf(showingDialog()).getMessage().toString());
        }
    }

    // ---- When it is done ----

    // A delete belongs to the process, as a check-in does: it is not lost with its screen
    @Test
    public void aDeleteConfirmedJustBeforeRecreationHappensAndTheListShowsIt() {
        save(DAY.atTime(9, 0), DAY.plusDays(1).atTime(10, 0));
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitForListRows(scenario, 2);
            longPress(scenario, 1);

            readTheDialog();
            scenario.onActivity(activity -> showingDialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick());
            scenario.recreate();

            waitForListRows(scenario, 1);
            assertEquals(List.of(DAY.plusDays(1).atTime(10, 0)), provider.getAll());
        }
    }

    // A question that nobody answered deletes nothing, and a dialog must not outlive its screen
    @Test
    public void aQuestionGoesAwayWithItsScreenAndDeletesNothing() {
        save(DAY.atTime(9, 0));
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitForListRows(scenario, 1);
            longPress(scenario, 0);
            final AlertDialog question = showingDialog();

            scenario.recreate();

            assertFalse(question.isShowing());
            waitForListRows(scenario, 1);
            assertNoDialog();
            assertEquals(List.of(DAY.atTime(9, 0)), provider.getAll());
        }
    }

    @Test
    public void theListOfADaysCheckInsGoesAwayWithItsScreenToo() {
        save(DAY.atTime(9, 0), DAY.atTime(17, 30));
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitForListRows(scenario, 1);
            longPress(scenario, 0);
            final AlertDialog which = showingDialog();

            scenario.recreate();

            assertFalse(which.isShowing());
            assertEquals(2, provider.getAll().size());
        }
    }

    // A second question takes the place of the first: only the check-in the user sees named
    // is deleted
    @Test
    public void aSecondQuestionReplacesTheFirst() {
        save(DAY.atTime(9, 0), DAY.plusDays(1).atTime(10, 0));
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitForListRows(scenario, 2);
            longPress(scenario, 0);
            final AlertDialog first = showingDialog();

            longPress(scenario, 1);

            assertFalse(first.isShowing());
            assertEquals(NINE_ON_MONDAY, shadowOf(showingDialog()).getMessage().toString());
            answer(AlertDialog.BUTTON_POSITIVE);
            waitForListRows(scenario, 1);
            assertEquals(List.of(DAY.plusDays(1).atTime(10, 0)), provider.getAll());
        }
    }

    // The day whose total just changed is the one the user is looking at: the list must not
    // jump back to its top, as it does to show a new check-in
    @Test
    public void theListStaysWhereItIsAfterADelete() {
        final List<LocalDateTime> month = new ArrayList<>();
        for (int day = 0; day < 60; day++) {
            month.add(DAY.plusDays(day).atTime(9, 0));
            month.add(DAY.plusDays(day).atTime(17, 0));
        }
        save(month.toArray(new LocalDateTime[0]));
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitForListRows(scenario, 60);
            scenario.onActivity(activity -> {
                final ListView list = activity.findViewById(R.id.checkInListView);
                list.setSelectionFromTop(40, -7);
            });
            settle();
            assertEquals(40, firstShownRow(scenario));

            longPress(scenario, 41);
            pick(showingDialog(), 0);
            answer(AlertDialog.BUTTON_POSITIVE);

            waitUntil("the day to show one check-in less", () -> "17:00".equals(shownTimes(scenario, 41)));
            settle();
            assertEquals(40, firstShownRow(scenario));
            final AtomicReference<Integer> top = new AtomicReference<>();
            scenario.onActivity(activity ->
                    top.set(((ListView) activity.findViewById(R.id.checkInListView)).getChildAt(0).getTop()));
            assertEquals(Integer.valueOf(-7), top.get());
        }
    }

    // The list remembers a long press by the place in the list where the finger went down, and
    // asks about whatever day is in that place when the press has lasted long enough. A list
    // that changes in between has another day there: the next delete right after one that
    // took a day's last check-in, or a press while an import ends.
    @Test
    public void aLongPressUnderWhichTheListChangesAsksNothing() throws Exception {
        // Thursday comes first in the list, Monday last
        save(DAY.atTime(9, 0), DAY.plusDays(1).atTime(9, 0), DAY.plusDays(2).atTime(9, 0), DAY.plusDays(3).atTime(9, 0));
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitForListRows(scenario, 4);
            final long[] down = new long[1];
            final CountDownLatch otherWork = occupyTheDatabaseThread();
            try {
                // Wednesday's only check-in, and the list has not caught up yet
                longPress(scenario, 1);
                answer(AlertDialog.BUTTON_POSITIVE);
                settle();
                assertEquals(4, shownDates(scenario).size());

                // A finger goes down on Tuesday, the third row
                scenario.onActivity(activity -> down[0] = fingerDownOnRow(activity, 2));
            } finally {
                otherWork.countDown();
            }
            // The list catches up under the finger, in no time to speak of
            final long giveUpAt = System.currentTimeMillis() + 10_000;
            while (shownDates(scenario).size() != 3) {
                assertTrue("the list never showed the delete", System.currentTimeMillis() < giveUpAt);
                Thread.sleep(10);
                shadowOf(Looper.getMainLooper()).idle();
            }
            assertEquals(List.of("01/08/26", "01/06/26", "01/05/26"), shownDates(scenario));
            assertTrue("the press was long enough already",
                    SystemClock.uptimeMillis() - down[0] < ViewConfiguration.getLongPressTimeout());

            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(2L * ViewConfiguration.getLongPressTimeout()));

            // Monday is in the third row now, and nobody pressed Monday
            final AlertDialog latest = ShadowAlertDialog.getLatestAlertDialog();
            assertFalse(
                    "asked: " + (latest.isShowing() ? shadowOf(latest).getMessage() : ""),
                    latest.isShowing());
            assertEquals(3, provider.getAll().size());

            // A press that starts on the list as it is asks about the day it is on
            scenario.onActivity(activity -> {
                liftFinger(activity, down[0]);
                fingerDownOnRow(activity, 2);
            });
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(2L * ViewConfiguration.getLongPressTimeout()));
            assertEquals(NINE_ON_MONDAY, shadowOf(showingDialog()).getMessage().toString());
        }
    }

    // With TalkBack, the place in the list is the row it reads, and TalkBack goes back to that
    // row when the question closes. A list that is then loaded anew takes the row away under
    // it, and the user has to find the day again to hear its new total, or to delete a second
    // check-in from it. So after a delete the list keeps its rows and gives them new contents.
    // (That the views stay is as far as a test can see: there is no TalkBack here.)
    @Test
    public void theRowsOfTheListStayTheViewsTheyWereAfterADelete() {
        final List<LocalDateTime> days = new ArrayList<>();
        for (int day = 0; day < 60; day++) {
            days.add(DAY.plusDays(day).atTime(9, 0));
            days.add(DAY.plusDays(day).atTime(17, 0));
        }
        save(days.toArray(new LocalDateTime[0]));
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitForListRows(scenario, 60);
            scenario.onActivity(activity ->
                    ((ListView) activity.findViewById(R.id.checkInListView)).setSelectionFromTop(40, -7));
            settle();
            final AtomicReference<View> rowBefore = new AtomicReference<>();
            scenario.onActivity(activity -> {
                rowBefore.set(((ListView) activity.findViewById(R.id.checkInListView)).getChildAt(1));
                assertTrue(rowBefore.get().performAccessibilityAction(R.id.action_delete_check_in, null));
            });
            pick(showingDialog(), 0);
            answer(AlertDialog.BUTTON_POSITIVE);

            waitUntil("the day to show one check-in less", () -> "17:00".equals(shownTimes(scenario, 41)));
            settle();
            scenario.onActivity(activity -> {
                final ListView list = activity.findViewById(R.id.checkInListView);
                assertEquals(40, list.getFirstVisiblePosition());
                final View row = list.getChildAt(1);
                assertSame(rowBefore.get(), row);
                assertEquals("17:00", ((TextView) row.findViewById(R.id.checkInTimes)).getText().toString());
                assertEquals("Delete a check-in", labelOfAction(row, R.id.action_delete_check_in));
            });
        }
    }

    // Only then. Every other reload still starts at the top, where a new check-in shows
    @Test
    public void theListStillGoesBackToItsTopWhenTheUserComesBack() {
        final List<LocalDateTime> days = new ArrayList<>();
        for (int day = 0; day < 60; day++) {
            days.add(DAY.plusDays(day).atTime(9, 0));
        }
        save(days.toArray(new LocalDateTime[0]));
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitForListRows(scenario, 60);
            scenario.onActivity(activity ->
                    ((ListView) activity.findViewById(R.id.checkInListView)).setSelectionFromTop(40, -7));
            settle();
            assertEquals(40, firstShownRow(scenario));

            final Object loadedBefore = shownList(scenario);
            scenario.moveToState(Lifecycle.State.CREATED);
            scenario.moveToState(Lifecycle.State.RESUMED);

            waitUntil("the list to be loaded again", () -> shownList(scenario) != loadedBefore);
            settle();
            assertEquals(0, firstShownRow(scenario));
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
            waitForListRows(scenario, 1);
            longPress(scenario, 0);
            final AlertDialog question = showingDialog();

            anExportFails();

            settle();
            assertEquals(question, showingDialog());
            assertEquals(1, outcomes().getUnseen().getValue().size());

            answer(AlertDialog.BUTTON_NEGATIVE);

            assertEquals(EXPORT_FAILED, shadowOf(waitForDialogAfter(question)).getMessage().toString());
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
            waitForListRows(scenario, 1);
            longPress(scenario, 0);
            final AlertDialog question = showingDialog();
            anExportFails();
            settle();
            final int doubleTap = ViewConfiguration.getDoubleTapTimeout();

            scenario.onActivity(activity -> {
                question.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(doubleTap - 1));
                assertFalse(question.isShowing());
                assertNoDialog();
            });

            assertEquals(EXPORT_FAILED, shadowOf(waitForDialogAfter(question)).getMessage().toString());
        }
    }

    // Nor a message that only arrives in that moment: the one about the delete itself, when
    // the database refuses it
    @Test
    public void aMessageThatComesAsTheQuestionClosesDoesNotOpenUnderASecondTapEither() {
        save(DAY.atTime(9, 0));
        Databases.refuseToDelete(context);
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitForListRows(scenario, 1);
            longPress(scenario, 0);
            final AlertDialog question = showingDialog();
            readTheDialog();
            final int doubleTap = ViewConfiguration.getDoubleTapTimeout();

            scenario.onActivity(activity -> {
                final long tapped = SystemClock.uptimeMillis();
                question.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
                // The delete fails and the activity hears of it, with next to no time passing
                // on the main thread's clock
                final long giveUpAt = System.currentTimeMillis() + 10_000;
                while (outcomes().getUnseen().getValue().isEmpty()) {
                    assertTrue("the delete was never refused", System.currentTimeMillis() < giveUpAt);
                    shadowOf(Looper.getMainLooper()).idle();
                }
                shadowOf(Looper.getMainLooper()).idle();
                assertFalse(question.isShowing());
                assertNoDialog();

                // Not to the last millisecond: drawing a frame moves this clock on as well
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(doubleTap / 2));
                assertTrue("a second tap can no longer come", SystemClock.uptimeMillis() - tapped < doubleTap);
                assertNoDialog();
            });

            assertEquals(
                    "The 09:00 check-in on Monday, January 5, 2026 could not be deleted. It is still saved.",
                    shadowOf(waitForDialogAfter(question)).getMessage().toString());
        }
    }

    // Nothing opens where the question was, but the screen under it is there: the second tap of
    // a double tap on Cancel can land on Check In
    @Test
    public void aSecondTapOnTheQuestionDoesNotCheckIn() {
        save(DAY.atTime(9, 0));
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitForListRows(scenario, 1);
            longPress(scenario, 0);
            final AlertDialog question = showingDialog();
            readTheDialog();

            final int doubleTap = ViewConfiguration.getDoubleTapTimeout();
            scenario.onActivity(activity -> {
                final View checkIn = activity.findViewById(R.id.checkIn);
                final long tapped = SystemClock.uptimeMillis();
                question.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(doubleTap / 2));
                assertFalse(question.isShowing());

                // The second tap: down while it still is one, and up when it pleases
                final long down = SystemClock.uptimeMillis();
                assertTrue("too late for a second tap", down - tapped < doubleTap);
                touch(checkIn, down, MotionEvent.ACTION_DOWN);
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(doubleTap));
                touch(checkIn, down, MotionEvent.ACTION_UP);
            });

            settle();
            assertEquals(List.of(DAY.atTime(9, 0)), provider.getAll());

            // A tap on Check In that is one is a check-in as ever
            scenario.onActivity(activity -> tap(activity.findViewById(R.id.checkIn)));
            waitUntil("the check-in to be saved", () -> provider.getAll().size() == 2);
        }
    }

    // And the other way round. A long press that began before a message opened ends under it.
    @Test
    public void aLongPressThatEndsUnderAMessageAsksNothing() {
        save(DAY.atTime(9, 0));
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitForListRows(scenario, 1);
            anExportFails();
            waitUntil("the message", () -> {
                final AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
                return dialog != null && dialog.isShowing();
            });
            final AlertDialog message = showingDialog();

            longPress(scenario, 0);

            settle();
            assertSame(message, showingDialog());
            assertEquals(EXPORT_FAILED, shadowOf(message).getMessage().toString());

            // Once the message is read, the long press asks as ever
            answer(AlertDialog.BUTTON_POSITIVE);
            longPress(scenario, 0);
            assertEquals(NINE_ON_MONDAY, shadowOf(showingDialog()).getMessage().toString());
        }
    }

    // From the list of a day's check-ins to the question about one of them, no message gets
    // in between
    @Test
    public void aMessageWaitsThroughBothQuestionsOfADelete() {
        save(DAY.atTime(9, 0), DAY.atTime(17, 30));
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitForListRows(scenario, 1);
            longPress(scenario, 0);
            final AlertDialog which = showingDialog();
            anExportFails();
            settle();
            assertEquals(which, showingDialog());

            pick(which, 0);

            final AlertDialog question = showingDialog();
            settle();
            assertEquals(question, showingDialog());
            assertEquals(NINE_ON_MONDAY, shadowOf(question).getMessage().toString());

            answer(AlertDialog.BUTTON_POSITIVE);

            assertEquals(EXPORT_FAILED, shadowOf(waitForDialogAfter(question)).getMessage().toString());
            waitUntil("the list to show the day without 09:00", () -> "17:30".equals(shownTimes(scenario, 0)));
            assertEquals(List.of(DAY.atTime(17, 30)), provider.getAll());
        }
    }

    // A question that the user cancels and asks again at once: the first one's moment of
    // holding messages back ends under the second, and must not let one through
    @Test
    public void aMessageWaitsForAQuestionAskedAgainRightAfterTheFirstWasClosed() {
        save(DAY.atTime(9, 0));
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitForListRows(scenario, 1);
            longPress(scenario, 0);
            final AlertDialog first = showingDialog();
            anExportFails();
            settle();

            scenario.onActivity(activity -> {
                first.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
                shadowOf(Looper.getMainLooper()).idle();
                assertFalse(first.isShowing());
            });
            longPress(scenario, 0);

            final AlertDialog second = showingDialog();
            assertNotSame(first, second);
            readTheDialog();
            settle();
            assertEquals(second, showingDialog());
            assertEquals(NINE_ON_MONDAY, shadowOf(second).getMessage().toString());

            answer(AlertDialog.BUTTON_NEGATIVE);

            assertEquals(EXPORT_FAILED, shadowOf(waitForDialogAfter(second)).getMessage().toString());
            assertEquals(List.of(DAY.atTime(9, 0)), provider.getAll());
        }
    }

    // The question is gone with its screen, and the message is the next screen's to show
    @Test
    public void aMessageThatWaitedForAQuestionShowsOnTheNextScreen() {
        save(DAY.atTime(9, 0));
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitForListRows(scenario, 1);
            longPress(scenario, 0);
            final AlertDialog question = showingDialog();
            anExportFails();
            settle();

            scenario.recreate();

            assertFalse(question.isShowing());
            assertEquals(EXPORT_FAILED, shadowOf(waitForDialogAfter(question)).getMessage().toString());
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
            waitForListRows(scenario, 1);
            final CountDownLatch otherWork = occupyTheDatabaseThread();
            try {
                longPress(scenario, 0);
                answer(AlertDialog.BUTTON_POSITIVE);

                settle();
                Thread.sleep(300);
                settle();
                // Read on this thread, which waits for nothing
                assertEquals(List.of(DAY.atTime(9, 0)), provider.getAll());
            } finally {
                otherWork.countDown();
            }

            waitForListRows(scenario, 0);
            assertEquals(Collections.emptyList(), provider.getAll());
        }
    }

    // A delete that the user has confirmed belongs to the process, not to the screen: the
    // screen may be rotated or closed while the delete still waits behind an import
    @Test
    public void aDeleteThatIsStillWaitingWhenItsScreenGoesStillHappens() throws Exception {
        save(DAY.atTime(9, 0), DAY.plusDays(1).atTime(10, 0));
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitForListRows(scenario, 2);
            final CountDownLatch otherWork = occupyTheDatabaseThread();
            try {
                longPress(scenario, 1);
                answer(AlertDialog.BUTTON_POSITIVE);

                scenario.recreate();

                assertEquals(2, provider.getAll().size());
            } finally {
                otherWork.countDown();
            }

            waitForListRows(scenario, 1);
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
            waitForListRows(scenario, 1);
            longPress(scenario, 0);
            final AlertDialog question = showingDialog();

            answer(AlertDialog.BUTTON_POSITIVE);

            final AlertDialog message = waitForDialogAfter(question);
            assertEquals(TITLE, shadowOf(message).getTitle().toString());
            assertEquals(
                    "The 09:00 check-in on Monday, January 5, 2026 could not be deleted. It is still saved.",
                    shadowOf(message).getMessage().toString());
            assertEquals(List.of(DAY.atTime(9, 0)), provider.getAll());
            waitForListRows(scenario, 1);
        }
    }

    // The user believes the check-in is gone: the next screen must tell them that it is not
    @Test
    public void aDeleteTheDatabaseRefusesIsReportedAlsoAfterTheActivityIsClosed() {
        save(DAY.atTime(9, 0));
        Databases.refuseToDelete(context);
        final AlertDialog question;
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitForListRows(scenario, 1);
            longPress(scenario, 0);
            question = showingDialog();
            readTheDialog();
            scenario.onActivity(activity -> {
                question.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
                shadowOf(Looper.getMainLooper()).idle();
                activity.finish();
            });
        }

        try (ActivityScenario<MyTimeMainActivity> reopened = ActivityScenario.launch(MyTimeMainActivity.class)) {
            assertEquals(
                    "The 09:00 check-in on Monday, January 5, 2026 could not be deleted. It is still saved.",
                    shadowOf(waitForDialogAfter(question)).getMessage().toString());
        }
    }

    // ---- Helpers ----

    private void save(LocalDateTime... checkIns) {
        for (LocalDateTime checkIn : checkIns) {
            assertTrue(provider.saveCheckIn(checkIn));
        }
    }

    private TransferOutcomes outcomes() {
        return TransferOutcomes.of((Application) context);
    }

    /** As when an export that was running ends badly: its message is the next to show. */
    private void anExportFails() {
        outcomes().add(TransferOutcome.ExportFailed.INSTANCE);
    }

    private void turnOnTalkBack() {
        final AccessibilityManager manager =
                (AccessibilityManager) context.getSystemService(Context.ACCESSIBILITY_SERVICE);
        shadowOf(manager).setEnabled(true);
        shadowOf(manager).setTouchExplorationEnabled(true);
    }

    private static Instant moment(LocalDateTime localTime) {
        return localTime.atZone(ZoneId.systemDefault()).toInstant();
    }

    /** A long press on the row at {@code position} of the list, as the list reports one. */
    private static void longPress(ActivityScenario<MyTimeMainActivity> scenario, int position) {
        scenario.onActivity(activity -> {
            final ListView list = activity.findViewById(R.id.checkInListView);
            assertTrue(list.isLongClickable());
            assertTrue(list.getOnItemLongClickListener().onItemLongClick(
                    list, shownRow(activity, position), position, list.getItemIdAtPosition(position)));
        });
    }

    /** A finger goes down on the row at {@code position}, which is on screen, and stays. Returns when. */
    private static long fingerDownOnRow(MyTimeMainActivity activity, int position) {
        final ListView list = activity.findViewById(R.id.checkInListView);
        final View row = list.getChildAt(position - list.getFirstVisiblePosition());
        assertNotNull("the row is not on screen", row);
        final long down = SystemClock.uptimeMillis();
        final MotionEvent event = MotionEvent.obtain(
                down, down, MotionEvent.ACTION_DOWN, row.getLeft() + 1, row.getTop() + 1, 0);
        list.dispatchTouchEvent(event);
        event.recycle();
        return down;
    }

    private static void liftFinger(MyTimeMainActivity activity, long down) {
        final ListView list = activity.findViewById(R.id.checkInListView);
        final MotionEvent event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, 1, 1, 0);
        list.dispatchTouchEvent(event);
        event.recycle();
    }

    /** The row at {@code position}: the one on screen, or one made as the list would make it. */
    private static View shownRow(MyTimeMainActivity activity, int position) {
        final ListView list = activity.findViewById(R.id.checkInListView);
        final View onScreen = list.getChildAt(position - list.getFirstVisiblePosition());
        return onScreen != null ? onScreen : list.getAdapter().getView(position, null, list);
    }

    private static String labelOfAction(View row, int id) {
        for (AccessibilityNodeInfo.AccessibilityAction action : row.createAccessibilityNodeInfo().getActionList()) {
            if (action.getId() == id) {
                return String.valueOf(action.getLabel());
            }
        }
        return null;
    }

    private static AlertDialog showingDialog() {
        final AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
        assertNotNull("no dialog was shown", dialog);
        assertTrue("the dialog is not showing", dialog.isShowing());
        return dialog;
    }

    private static void assertNoDialog() {
        final AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
        assertTrue("a dialog is showing", dialog == null || !dialog.isShowing());
    }

    private static AlertDialog waitForDialogAfter(AlertDialog earlier) {
        waitUntil("the next message", () -> {
            final AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
            return dialog != earlier && dialog.isShowing();
        });
        return ShadowAlertDialog.getLatestAlertDialog();
    }

    private static List<String> itemsOf(AlertDialog dialog) {
        final List<String> items = new ArrayList<>();
        for (CharSequence item : shadowOf(dialog).getItems()) {
            items.add(item.toString());
        }
        return items;
    }

    private static void pick(AlertDialog dialog, int item) {
        shadowOf(dialog).clickOnItem(item);
    }

    /**
     * Taps a button of the dialog that is showing, as a user who has read it does: not in the
     * first moment that it is there. Then lets the tap arrive.
     */
    private static void answer(int button) {
        final AlertDialog dialog = showingDialog();
        readTheDialog();
        tap(dialog.getButton(button));
        waitUntil("the dialog to close", () -> !dialog.isShowing());
    }

    /** A finger that goes down on the view now and lifts a little later, which is the click. */
    private static void tap(View view) {
        final long down = SystemClock.uptimeMillis();
        touch(view, down, MotionEvent.ACTION_DOWN);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ViewConfiguration.getTapTimeout()));
        touch(view, down, MotionEvent.ACTION_UP);
        shadowOf(Looper.getMainLooper()).idle();
    }

    private static void touch(View view, long down, int action) {
        final MotionEvent event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, 1, 1, 0);
        view.dispatchTouchEvent(event);
        event.recycle();
    }

    /** Longer than the second tap of a double tap takes to follow the first. */
    private static void readTheDialog() {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ViewConfiguration.getDoubleTapTimeout()));
    }

    /** Lets everything that is due on the main thread and the database thread happen. */
    private static void settle() {
        final long[] rounds = {0};
        waitUntil("three rounds", () -> ++rounds[0] > 3);
    }

    private static String shownTimes(ActivityScenario<MyTimeMainActivity> scenario, int position) {
        return shownText(scenario, position, R.id.checkInTimes);
    }

    private static String shownTotal(ActivityScenario<MyTimeMainActivity> scenario, int position) {
        return shownText(scenario, position, R.id.dateTotal);
    }

    private static String shownText(ActivityScenario<MyTimeMainActivity> scenario, int position, int id) {
        final AtomicReference<String> text = new AtomicReference<>();
        scenario.onActivity(activity -> {
            final ListView list = activity.findViewById(R.id.checkInListView);
            if (list.getAdapter() != null && position < list.getAdapter().getCount()) {
                final View row = list.getAdapter().getView(position, null, list);
                text.set(((TextView) row.findViewById(id)).getText().toString());
            }
        });
        return text.get();
    }

    private static List<String> shownDates(ActivityScenario<MyTimeMainActivity> scenario) {
        final List<String> dates = new ArrayList<>();
        scenario.onActivity(activity -> {
            final ListView list = activity.findViewById(R.id.checkInListView);
            for (int position = 0; position < list.getAdapter().getCount(); position++) {
                dates.add(shownText(scenario, position, R.id.checkInDate));
            }
        });
        return dates;
    }

    /** What the list shows: another one each time the list is loaded. */
    private static Object shownList(ActivityScenario<MyTimeMainActivity> scenario) {
        final AtomicReference<Object> adapter = new AtomicReference<>();
        scenario.onActivity(activity ->
                adapter.set(((ListView) activity.findViewById(R.id.checkInListView)).getAdapter()));
        return adapter.get();
    }

    private static int firstShownRow(ActivityScenario<MyTimeMainActivity> scenario) {
        final AtomicReference<Integer> first = new AtomicReference<>();
        scenario.onActivity(activity ->
                first.set(((ListView) activity.findViewById(R.id.checkInListView)).getFirstVisiblePosition()));
        return first.get();
    }

    /**
     * Gives the app's one database thread something to do that does not end until the latch
     * this returns is counted down. The dispatcher is found by its name in MyTimeMainActivity.kt.
     */
    private static CountDownLatch occupyTheDatabaseThread() throws Exception {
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
