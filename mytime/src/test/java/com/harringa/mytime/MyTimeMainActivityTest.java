package com.harringa.mytime;

import static com.harringa.mytime.MyTimeMainActivityTransferTest.waitForMessage;
import static com.harringa.mytime.testing.Waits.waitUntil;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ListAdapter;
import android.widget.ListView;
import android.widget.NumberPicker;
import android.widget.TimePicker;

import androidx.lifecycle.Lifecycle;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;

import com.harringa.mytime.repository.CheckInContentProvider;
import com.harringa.mytime.testing.Databases;
import com.harringa.mytime.testing.Documents;
import com.harringa.mytime.testing.ResetCheckInContentProviderRule;
import com.harringa.mytime.view.ListedCheckIn;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.shadows.ShadowActivity;
import org.robolectric.shadows.ShadowAlertDialog;
import org.robolectric.shadows.ShadowSystemClock;
import org.robolectric.shadows.ShadowToast;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.TimeZone;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

@RunWith(RobolectricTestRunner.class)
public class MyTimeMainActivityTest {

    private static final LocalDateTime EARLIER_CHECK_IN = LocalDateTime.of(2026, 1, 5, 9, 0);

    private static final Uri DOCUMENT = Uri.parse("content://com.example.documents/document/7");
    private static final Duration FIVE_MINUTES = Duration.ofMinutes(5);

    @Rule
    public final ResetCheckInContentProviderRule resetProvider = new ResetCheckInContentProviderRule();

    private CheckInContentProvider provider;

    @Before
    public void saveAnEarlierCheckIn() {
        provider = CheckInContentProvider.getInstance(ApplicationProvider.getApplicationContext());
        assertTrue(provider.saveCheckIn(EARLIER_CHECK_IN));
    }

    // TalkBack and Voice Access use the visible label: a contentDescription would replace it,
    // and "tap Check In" only works when the spoken name contains the text on the button
    @Test
    public void checkInButtonIsAnnouncedByItsVisibleLabel() {
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            scenario.onActivity(activity -> {
                Button checkIn = activity.findViewById(R.id.checkIn);
                assertNull(checkIn.getContentDescription());
                assertEquals(activity.getString(R.string.checkInButton), checkIn.getText().toString());
            });
        }
    }

    @Test
    public void menuOffersAbout() {
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            scenario.onActivity(activity -> {
                Menu menu = shadowOf(activity).getOptionsMenu();
                assertNotNull("the activity has no options menu", menu);
                MenuItem about = menu.findItem(R.id.action_about);
                assertNotNull("no About item in the menu", about);
                // TalkBack reads a menu item's title
                assertEquals("About", about.getTitle().toString());
                assertNull(about.getContentDescription());
                assertTrue(about.isVisible());
                assertTrue(about.isEnabled());
                // Last, also once other items join it
                assertEquals(about, menu.getItem(menu.size() - 1));
            });
        }
    }

    @Test
    public void aboutMenuItemOpensTheAboutScreen() {
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            scenario.onActivity(activity -> {
                assertTrue(shadowOf(activity).clickMenuItem(R.id.action_about));

                Intent started = shadowOf(activity).getNextStartedActivity();
                assertNotNull("nothing was started", started);
                assertEquals(AboutActivity.class.getName(), started.getComponent().getClassName());
                assertNull(shadowOf(activity).getNextStartedActivity());
            });
        }
    }

    @Test
    public void aMenuItemTheActivityDoesNotKnowIsLeftToTheSystem() {
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            scenario.onActivity(activity -> {
                assertFalse(shadowOf(activity).clickMenuItem(R.id.checkIn));

                assertNull(shadowOf(activity).getNextStartedActivity());
            });
        }
    }

    @Test
    public void showsSavedCheckInsOnLaunch() {
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitForListRows(scenario, 1);
        }
    }

    @Test
    public void listShowsTheNewestDayFirst() {
        final LocalDateTime nextDay = EARLIER_CHECK_IN.plusDays(1);
        assertTrue(provider.saveCheckIn(nextDay));

        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitForListRows(scenario, 2);
            scenario.onActivity(activity -> {
                ListAdapter adapter = ((ListView) activity.findViewById(R.id.checkInListView)).getAdapter();
                // Each with the row of the database it is in: the first and the second saved
                assertEquals(List.of(new ListedCheckIn(2, nextDay)), adapter.getItem(0));
                assertEquals(List.of(new ListedCheckIn(1, EARLIER_CHECK_IN)), adapter.getItem(1));
            });
        }
    }

    // Regression: onDestroy() closed the shared CheckInContentProvider, so the recreated
    // activity (rotation, any configuration change) crashed loading the list
    @Test
    public void listLoadsAgainAfterTheActivityIsRecreated() {
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitForListRows(scenario, 1);

            scenario.recreate();

            waitForListRows(scenario, 1);
        }
    }

    // Regression: same bug when the app is reopened after Back while the process is still alive
    @Test
    public void listLoadsWhenReopenedInTheSameProcess() {
        try (ActivityScenario<MyTimeMainActivity> first = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitForListRows(first, 1);
        }

        try (ActivityScenario<MyTimeMainActivity> reopened = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitForListRows(reopened, 1);
        }
    }

    @Test
    public void checkInButtonSavesTheSelectedTimeForToday() {
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitForListRows(scenario, 1);
            final LocalDate dayBefore = LocalDate.now();

            checkInAt(scenario, 7, 30);
            waitForListRows(scenario, 2);

            // Allow for the test running across midnight
            final LocalDateTime saved = provider.getAll().get(0);
            assertEquals(7, saved.getHour());
            assertEquals(30, saved.getMinute());
            assertEquals(0, saved.getSecond());
            assertTrue(saved.toLocalDate().equals(dayBefore) || saved.toLocalDate().equals(LocalDate.now()));
        }
    }

    // A save belongs to the process, not to the activity that started it
    @Test
    public void checkInTappedJustBeforeRecreationIsSavedAndListed() {
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitForListRows(scenario, 1);

            scenario.onActivity(activity -> {
                TimePicker timePicker = activity.findViewById(R.id.timePicker);
                timePicker.setHour(7);
                timePicker.setMinute(30);
                activity.findViewById(R.id.checkIn).performClick();
            });
            scenario.recreate();

            waitForListRows(scenario, 2);
            assertEquals(2, provider.getAll().size());
        }
    }

    // So that a check-in is one tap: the picker does not show the time of the last visit
    @Test
    public void timePickerShowsNowWhenTheUserComesBackToTheApp() {
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            pickAnHourThatIsNotNow(scenario);

            leaveTheAppAndComeBack(scenario);

            assertTimePickerShowsNow(scenario);
        }
    }

    // About is part of the app: a visit must not throw away a time the user has picked,
    // however long they read there
    @Test
    public void pickedTimeIsStillThereAfterAVisitToAbout() {
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            final int pickedHour = pickAnHourThatIsNotNow(scenario);

            visitAbout(scenario, about -> ShadowSystemClock.advanceBy(Duration.ofHours(1)));

            assertEquals(pickedHour, pickedHour(scenario));
        }
    }

    // About can stay open in the background for days. Yesterday's pick must not be what a
    // check-in saves today.
    @Test
    public void pickedTimeIsDroppedWhenTheUserLeavesTheAppFromAbout() {
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            pickAnHourThatIsNotNow(scenario);

            visitAbout(scenario, MyTimeMainActivityTest::leaveTheAppAndComeBack);

            assertTimePickerShowsNow(scenario);
        }
    }

    @Test
    public void pickedTimeIsDroppedWhenTheUserLeavesTheAppAfterAVisitToAbout() {
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            pickAnHourThatIsNotNow(scenario);
            visitAbout(scenario, about -> { });

            leaveTheAppAndComeBack(scenario);

            assertTimePickerShowsNow(scenario);
        }
    }

    // The file picker of an export or import is another app's screen, which covers this one.
    // Choosing a file is not leaving the app, however the visit to the picker ends.
    @Test
    public void pickedTimeIsStillThereAfterAnExport() {
        Documents.writable(ApplicationProvider.getApplicationContext(), DOCUMENT);
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            final int pickedHour = pickAnHourThatIsNotNow(scenario);

            visitFilePicker(scenario, R.id.action_export, DOCUMENT, () -> ShadowSystemClock.advanceBy(FIVE_MINUTES));

            assertEquals(pickedHour, pickedHour(scenario));
            assertEquals("Exported 1 check-in", shadowOf(waitForMessage()).getMessage().toString());
            assertEquals(pickedHour, pickedHour(scenario));
        }
    }

    @Test
    public void pickedTimeIsStillThereAfterAnImport() {
        shadowOf(ApplicationProvider.getApplicationContext().getContentResolver()).registerInputStream(
                DOCUMENT,
                new ByteArrayInputStream(
                        "mytime-check-ins-v1\r\n2026-01-06T09:00\r\nmytime-check-ins-end-1\r\n"
                                .getBytes(StandardCharsets.UTF_8)));
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            final int pickedHour = pickAnHourThatIsNotNow(scenario);

            visitFilePicker(scenario, R.id.action_import, DOCUMENT, () -> ShadowSystemClock.advanceBy(FIVE_MINUTES));

            assertEquals(pickedHour, pickedHour(scenario));
            assertEquals(
                    "Imported 1 check-in",
                    shadowOf(waitForMessage()).getMessage().toString());
            // Also once the list has been loaded again, and the message read
            waitForListRows(scenario, 2);
            scenario.onActivity(activity ->
                    ShadowAlertDialog.getLatestAlertDialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick());
            assertEquals(pickedHour, pickedHour(scenario));
        }
    }

    @Test
    public void pickedTimeIsStillThereAfterBackingOutOfAFilePicker() {
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            final int pickedHour = pickAnHourThatIsNotNow(scenario);

            visitFilePicker(scenario, R.id.action_export, null, () -> ShadowSystemClock.advanceBy(FIVE_MINUTES));
            assertEquals(pickedHour, pickedHour(scenario));

            visitFilePicker(scenario, R.id.action_import, null, () -> ShadowSystemClock.advanceBy(FIVE_MINUTES));
            assertEquals(pickedHour, pickedHour(scenario));
        }
    }

    // The user can leave the app from the picker, and it tells nobody. The picker is still
    // there when they open the app the next day: yesterday's pick must not be what a check-in
    // saves then.
    @Test
    public void pickedTimeIsDroppedWhenTheUserComesBackFromAFilePickerTheNextDay() {
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            pickAnHourThatIsNotNow(scenario);

            visitFilePicker(
                    scenario, R.id.action_import, null, () -> ShadowSystemClock.advanceBy(Duration.ofHours(20)));

            assertTimePickerShowsNow(scenario);
        }
    }

    // Once the picker's result is in, leaving the app is leaving again
    @Test
    public void pickedTimeIsDroppedWhenTheUserLeavesTheAppAfterAnExport() {
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            pickAnHourThatIsNotNow(scenario);
            visitFilePicker(scenario, R.id.action_export, null, () -> { });

            leaveTheAppAndComeBack(scenario);

            assertTimePickerShowsNow(scenario);
        }
    }

    @Test
    public void pickedTimeIsDroppedWhenTheUserLeavesTheAppAfterAnImport() {
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            pickAnHourThatIsNotNow(scenario);
            visitFilePicker(scenario, R.id.action_import, null, () -> { });

            leaveTheAppAndComeBack(scenario);

            assertTimePickerShowsNow(scenario);
        }
    }

    // After a rotation with the file picker open, the system may recreate the main screen
    // underneath at once, which resumes it and stops it again before the user is back
    @Test
    public void pickedTimeIsStillThereWhenTheScreenWasResumedUnderTheFilePicker() {
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            final int pickedHour = pickAnHourThatIsNotNow(scenario);

            visitFilePicker(scenario, R.id.action_export, null, () -> {
                scenario.moveToState(Lifecycle.State.RESUMED);
                scenario.moveToState(Lifecycle.State.CREATED);
            });

            assertEquals(pickedHour, pickedHour(scenario));
        }
    }

    // A picker the user had not touched offers the current time for a one-tap check-in
    @Test
    public void untouchedTimePickerShowsNowAfterAVisitToAFilePicker() {
        final TimeZone originalZone = TimeZone.getDefault();
        TimeZone.setDefault(TimeZone.getTimeZone("GMT"));
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            // The clock moves on five hours while the picker is open (the test cannot wait, so
            // the time zone changes instead)
            visitFilePicker(
                    scenario, R.id.action_import, null, () -> TimeZone.setDefault(TimeZone.getTimeZone("GMT+05:00")));

            assertTimePickerShowsNow(scenario);
        } finally {
            TimeZone.setDefault(originalZone);
        }
    }

    @Test
    public void minuteTypedIntoThePickerIsStillThereAfterAVisitToAFilePicker() {
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            final int typedMinute = typeAMinuteThatIsNotNow(scenario);

            visitFilePicker(scenario, R.id.action_export, null, () -> { });

            scenario.onActivity(activity -> assertEquals(typedMinute,
                    ((TimePicker) activity.findViewById(R.id.timePicker)).getMinute()));
        }
    }

    // Rotating the phone with the file picker open. Android recreates the activity underneath
    // only when the user comes back to it: the old one, long stopped, is destroyed, and a new
    // one is created from its saved state, started, given the result and resumed.
    @Test
    public void pickedTimeSurvivesRecreationUnderAFilePicker() {
        final int pickedHour = (LocalTime.now().getHour() + 3) % 24;
        final ActivityController<MyTimeMainActivity> stopped =
                Robolectric.buildActivity(MyTimeMainActivity.class).setup();
        stopped.get().<TimePicker>findViewById(R.id.timePicker).setHour(pickedHour);
        assertTrue(shadowOf(stopped.get()).clickMenuItem(R.id.action_export));
        final int requestCode = shadowOf(stopped.get()).getNextStartedActivityForResult().requestCode;
        final Bundle savedState = new Bundle();
        stopped.pause().stop().saveInstanceState(savedState);
        ShadowSystemClock.advanceBy(FIVE_MINUTES);

        stopped.destroy();
        final ActivityController<MyTimeMainActivity> recreated =
                Robolectric.buildActivity(MyTimeMainActivity.class).create(savedState).start();
        try {
            recreated.restoreInstanceState(savedState).postCreate(savedState);
            shadowOf(recreated.get()).callOnActivityResult(requestCode, Activity.RESULT_CANCELED, null);
            recreated.resume();

            assertEquals(pickedHour, recreated.get().<TimePicker>findViewById(R.id.timePicker).getHour());
        } finally {
            recreated.pause().stop().destroy();
        }
    }

    // When the system recreates an activity that is not in front, it resumes it, pauses it and
    // resumes it again. No resume may put the current time over the pick.
    @Test
    public void pickedTimeIsStillThereAfterResumingMoreThanOnce() {
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            final int pickedHour = pickAnHourThatIsNotNow(scenario);

            pauseAndResume(scenario);
            pauseAndResume(scenario);

            assertEquals(pickedHour, pickedHour(scenario));
        }
    }

    // Rotation. The recreated activity has a new picker, which starts at the current time.
    @Test
    public void pickedTimeSurvivesRecreation() {
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            final int pickedHour = pickAnHourThatIsNotNow(scenario);

            scenario.recreate();

            assertEquals(pickedHour, pickedHour(scenario));
        }
    }

    // Rotating the phone while About is open recreates the main screen underneath
    @Test
    public void pickedTimeSurvivesRecreationUnderAbout() {
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            final int pickedHour = pickAnHourThatIsNotNow(scenario);

            visitAbout(scenario, about -> scenario.recreate());

            assertEquals(pickedHour, pickedHour(scenario));
        }
    }

    // The user may read About for a while. A picker they had not touched would then offer a
    // stale time for a one-tap check-in.
    @Test
    public void untouchedTimePickerShowsNowAfterAVisitToAbout() {
        final TimeZone originalZone = TimeZone.getDefault();
        TimeZone.setDefault(TimeZone.getTimeZone("GMT"));
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            // The clock moves on five hours while About is open (the test cannot wait, so the
            // time zone changes instead)
            visitAbout(scenario, about -> TimeZone.setDefault(TimeZone.getTimeZone("GMT+05:00")));

            assertTimePickerShowsNow(scenario);
        } finally {
            TimeZone.setDefault(originalZone);
        }
    }

    // Leaving the app replaced the pick with the current time, so there is no pick to keep
    @Test
    public void aPickAlreadyReplacedByTheCurrentTimeIsNotKept() {
        final TimeZone originalZone = TimeZone.getDefault();
        TimeZone.setDefault(TimeZone.getTimeZone("GMT"));
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            pickAnHourThatIsNotNow(scenario);
            leaveTheAppAndComeBack(scenario);

            visitAbout(scenario, about -> TimeZone.setDefault(TimeZone.getTimeZone("GMT+05:00")));

            assertTimePickerShowsNow(scenario);
        } finally {
            TimeZone.setDefault(originalZone);
        }
    }

    // A pick is the user moving the picker, whatever time it ends up on: also back on the time
    // it showed to begin with
    @Test
    public void aPickOfTheTimeThePickerAlreadyShowedIsKeptToo() {
        final TimeZone originalZone = TimeZone.getDefault();
        TimeZone.setDefault(TimeZone.getTimeZone("GMT"));
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            final int hourFirstShown = pickedHour(scenario);
            pickAnHourThatIsNotNow(scenario);
            scenario.onActivity(activity ->
                    ((TimePicker) activity.findViewById(R.id.timePicker)).setHour(hourFirstShown));

            // So that "now" is no longer the hour first shown
            visitAbout(scenario, about -> TimeZone.setDefault(TimeZone.getTimeZone("GMT+05:00")));

            assertEquals(hourFirstShown, pickedHour(scenario));
        } finally {
            TimeZone.setDefault(originalZone);
        }
    }

    // The picker only takes typed digits as its time when their field loses focus, which
    // opening the menu does not make it do
    @Test
    public void minuteTypedIntoThePickerIsStillThereAfterAVisitToAbout() {
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            final int typedMinute = typeAMinuteThatIsNotNow(scenario);

            visitAbout(scenario, about -> { });

            scenario.onActivity(activity -> assertEquals(typedMinute,
                    ((TimePicker) activity.findViewById(R.id.timePicker)).getMinute()));
        }
    }

    @Test
    public void checkInSavesAMinuteTypedIntoThePicker() {
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitForListRows(scenario, 1);
            final int typedMinute = typeAMinuteThatIsNotNow(scenario);

            scenario.onActivity(activity -> activity.findViewById(R.id.checkIn).performClick());
            waitForListRows(scenario, 2);

            assertEquals(typedMinute, provider.getAll().get(0).getMinute());
        }
    }

    @Test
    public void duplicateCheckInIsSkippedWithAMessage() {
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitForListRows(scenario, 1);

            checkInAt(scenario, 7, 30);
            assertNull(ShadowToast.getTextOfLatestToast());
            checkInAt(scenario, 7, 30);

            assertEquals("Already checked in at 07:30", ShadowToast.getTextOfLatestToast());
            final List<LocalDateTime> checkIns = provider.getAll();
            assertEquals(2, checkIns.size());
            assertEquals(EARLIER_CHECK_IN, checkIns.get(1));
        }
    }

    // A full disk, say. Before, the check-in was dropped without a word.
    @Test
    public void aCheckInTheDatabaseRefusesIsReportedAndTheAppCarriesOn() {
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitForListRows(scenario, 1);
            Databases.refuseToSaveAnything(ApplicationProvider.getApplicationContext());

            checkInAt(scenario, 7, 30);

            assertEquals(
                    "The check-in at 07:30 could not be saved.", shadowOf(waitForMessage()).getMessage().toString());
            assertNull(ShadowToast.getTextOfLatestToast());
            assertEquals(List.of(EARLIER_CHECK_IN), provider.getAll());
            waitForListRows(scenario, 1);
        }
    }

    // The save may fail when the activity that started it has been closed. The user believes
    // they are checked in: the next screen must tell them.
    @Test
    public void aCheckInTheDatabaseRefusesIsReportedAlsoAfterTheActivityIsClosed() {
        Databases.refuseToSaveAnything(ApplicationProvider.getApplicationContext());
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            scenario.onActivity(activity -> {
                ((TimePicker) activity.findViewById(R.id.timePicker)).setHour(7);
                ((TimePicker) activity.findViewById(R.id.timePicker)).setMinute(30);
                activity.findViewById(R.id.checkIn).performClick();
                activity.finish();
            });
        }

        try (ActivityScenario<MyTimeMainActivity> reopened = ActivityScenario.launch(MyTimeMainActivity.class)) {
            assertEquals(
                    "The check-in at 07:30 could not be saved.", shadowOf(waitForMessage()).getMessage().toString());
        }
    }

    /** Sets the time picker three hours ahead, and returns that hour. */
    private static int pickAnHourThatIsNotNow(ActivityScenario<MyTimeMainActivity> scenario) {
        final int hour = (LocalTime.now().getHour() + 3) % 24;
        scenario.onActivity(activity -> ((TimePicker) activity.findViewById(R.id.timePicker)).setHour(hour));
        return hour;
    }

    private static int pickedHour(ActivityScenario<MyTimeMainActivity> scenario) {
        AtomicInteger hour = new AtomicInteger();
        scenario.onActivity(activity -> hour.set(((TimePicker) activity.findViewById(R.id.timePicker)).getHour()));
        return hour.get();
    }

    /**
     * Opens About from the menu, runs {@code whileOpen} with About covering the main screen, and
     * closes About again. As on a phone, the screen coming to the front starts before the one
     * going away stops.
     */
    private static void visitAbout(
            ActivityScenario<MyTimeMainActivity> main, Consumer<ActivityScenario<AboutActivity>> whileOpen) {
        main.onActivity(activity -> assertTrue(shadowOf(activity).clickMenuItem(R.id.action_about)));
        try (ActivityScenario<AboutActivity> about = ActivityScenario.launch(AboutActivity.class)) {
            main.moveToState(Lifecycle.State.CREATED);
            whileOpen.accept(about);
            main.moveToState(Lifecycle.State.RESUMED);
        }
    }

    /**
     * Chooses Export or Import from the menu, runs {@code whileOpen} with the system's file
     * picker covering the main screen, and comes back with {@code document}, or without one as
     * when the user backs out of the picker.
     */
    private static void visitFilePicker(
            ActivityScenario<MyTimeMainActivity> main, int menuItem, Uri document, Runnable whileOpen) {
        final ShadowActivity.IntentForResult picker = MyTimeMainActivityTransferTest.choose(main, menuItem);
        main.moveToState(Lifecycle.State.CREATED);
        whileOpen.run();
        MyTimeMainActivityTransferTest.deliver(main, picker, document);
        main.moveToState(Lifecycle.State.RESUMED);
    }

    /** Stops and restarts the activity: the home screen, another app or a locked phone in between. */
    private static void leaveTheAppAndComeBack(ActivityScenario<?> scenario) {
        scenario.moveToState(Lifecycle.State.CREATED);
        scenario.moveToState(Lifecycle.State.RESUMED);
    }

    /** Pauses and resumes the activity without stopping it. */
    private static void pauseAndResume(ActivityScenario<?> scenario) {
        scenario.moveToState(Lifecycle.State.STARTED);
        scenario.moveToState(Lifecycle.State.RESUMED);
    }

    /** Types a minute, 30 away from the current one, into the picker's minute field, and returns it. */
    private static int typeAMinuteThatIsNotNow(ActivityScenario<MyTimeMainActivity> scenario) {
        AtomicInteger typed = new AtomicInteger();
        scenario.onActivity(activity -> {
            TimePicker timePicker = activity.findViewById(R.id.timePicker);
            final int minute = (timePicker.getMinute() + 30) % 60;
            EditText minuteField = minuteFieldOf(timePicker);
            assertTrue("the minute field did not take focus", minuteField.requestFocus());
            minuteField.setText(String.valueOf(minute));
            // Typed, but not the picker's time yet
            assertTrue(timePicker.getMinute() != minute);
            typed.set(minute);
        });
        return typed.get();
    }

    private static EditText minuteFieldOf(View view) {
        if (view instanceof NumberPicker && ((NumberPicker) view).getMaxValue() == 59) {
            NumberPicker minutes = (NumberPicker) view;
            for (int i = 0; i < minutes.getChildCount(); i++) {
                if (minutes.getChildAt(i) instanceof EditText) {
                    return (EditText) minutes.getChildAt(i);
                }
            }
        } else if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                EditText found = minuteFieldOf(group.getChildAt(i));
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static void assertTimePickerShowsNow(ActivityScenario<MyTimeMainActivity> scenario) {
        scenario.onActivity(activity -> {
            TimePicker timePicker = activity.findViewById(R.id.timePicker);
            final LocalTime shown = LocalTime.of(timePicker.getHour(), timePicker.getMinute());
            // Allow for the minute changing, also across midnight
            final long secondsBehindNow = Math.floorMod(
                    Duration.between(shown, LocalTime.now()).getSeconds(), 24 * 60 * 60);
            assertTrue("picker shows " + shown, secondsBehindNow < 120);
        });
    }

    /** Picks a time, taps Check In, and waits for the save to finish (the button re-enables). */
    private static void checkInAt(ActivityScenario<MyTimeMainActivity> scenario, int hour, int minute) {
        scenario.onActivity(activity -> {
            TimePicker timePicker = activity.findViewById(R.id.timePicker);
            timePicker.setHour(hour);
            timePicker.setMinute(minute);
            activity.findViewById(R.id.checkIn).performClick();
        });
        waitUntil("the check-in to be saved", () -> {
            AtomicBoolean enabled = new AtomicBoolean();
            scenario.onActivity(activity -> enabled.set(activity.findViewById(R.id.checkIn).isEnabled()));
            return enabled.get();
        });
    }

    static void waitForListRows(ActivityScenario<MyTimeMainActivity> scenario, int rows) {
        waitUntil("the list to show " + rows + " row(s)", () -> listRowCount(scenario) == rows);
    }

    /** Rows in the check-in list, or -1 before the list has loaded. */
    private static int listRowCount(ActivityScenario<MyTimeMainActivity> scenario) {
        AtomicInteger count = new AtomicInteger();
        scenario.onActivity(activity -> {
            ListAdapter adapter = ((ListView) activity.findViewById(R.id.checkInListView)).getAdapter();
            count.set(adapter == null ? -1 : adapter.getCount());
        });
        return count.get();
    }
}
