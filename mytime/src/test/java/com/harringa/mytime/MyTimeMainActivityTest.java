package com.harringa.mytime;

import static com.harringa.mytime.MyTimeMainActivityTransferTest.EXPORT;
import static com.harringa.mytime.MyTimeMainActivityTransferTest.IMPORT;
import static com.harringa.mytime.MyTimeMainActivityTransferTest.waitForMessage;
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
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.NumberPicker;
import android.widget.TimePicker;

import androidx.lifecycle.Lifecycle;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;

import com.harringa.mytime.repository.CheckInContentProvider;
import com.harringa.mytime.testing.Databases;
import com.harringa.mytime.testing.Documents;
import com.harringa.mytime.testing.Node;
import com.harringa.mytime.testing.ResetCheckInContentProviderRule;
import com.harringa.mytime.testing.Screen;
import com.harringa.mytime.ui.TestTags;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.shadows.ShadowActivity;
import org.robolectric.shadows.ShadowSystemClock;
import org.robolectric.shadows.ShadowToast;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.TimeZone;
import java.util.ArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

@RunWith(RobolectricTestRunner.class)
public class MyTimeMainActivityTest {

    private static final LocalDateTime EARLIER_CHECK_IN = LocalDateTime.of(2026, 1, 5, 9, 0);

    private static final Uri DOCUMENT = Uri.parse("content://com.example.documents/document/7");
    private static final Duration FIVE_MINUTES = Duration.ofMinutes(5);

    @Rule
    public final ResetCheckInContentProviderRule resetProvider = new ResetCheckInContentProviderRule();

    @Rule
    public final Screen screen = new Screen();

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
            final Node checkIn = screen.button("Check In");

            assertNull(checkIn.contentDescription());
            assertEquals("Check In", checkIn.text());
            assertTrue(checkIn.isEnabled());
        }
    }

    @Test
    public void menuOffersAbout() {
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            final List<Node> menu = screen.openMenu();

            // Last, also once other items join it
            final Node about = menu.get(menu.size() - 1);
            // TalkBack reads a menu item's text
            assertEquals("About", about.text());
            assertNull(about.contentDescription());
            assertTrue(about.isEnabled());
        }
    }

    @Test
    public void aboutMenuItemOpensTheAboutScreen() {
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            screen.chooseFromMenu("About");

            scenario.onActivity(activity -> {
                Intent started = shadowOf(activity).getNextStartedActivity();
                assertNotNull("nothing was started", started);
                assertEquals(AboutActivity.class.getName(), started.getComponent().getClassName());
                assertNull(shadowOf(activity).getNextStartedActivity());
            });
        }
    }

    // The menu closes when an item is chosen: it is not still open over the screen that the
    // user comes back to
    @Test
    public void theMenuIsClosedOnceAnItemIsChosen() {
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            assertEquals(3, screen.openMenu().size());

            screen.button("About").click();

            assertEquals(List.of(), menuItemsShown());
        }
    }

    // The menu takes a moment to close, and its items are still under the finger for that long
    @Test
    public void aSecondTapOnAMenuItemDoesNotChooseItAgain() {
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            screen.openMenu();

            screen.button("About").clickTwice();

            final Application application = ApplicationProvider.getApplicationContext();
            assertEquals(AboutActivity.class.getName(),
                    shadowOf(application).getNextStartedActivity().getComponent().getClassName());
            assertNull(shadowOf(application).getNextStartedActivity());
        }
    }

    private List<String> menuItemsShown() {
        final List<String> shown = new ArrayList<>();
        for (Node text : screen.texts()) {
            if (List.of(EXPORT, IMPORT, "About").contains(text.text())) {
                shown.add(text.text());
            }
        }
        return shown;
    }

    @Test
    public void showsSavedCheckInsOnLaunch() {
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitForListRows(scenario, 1);

            assertEquals("01/05/26", screen.tagged(TestTags.DAY_DATE).text());
            assertEquals("09:00", screen.tagged(TestTags.DAY_TIMES).text());
        }
    }

    @Test
    public void listShowsTheNewestDayFirst() {
        final LocalDateTime nextDay = EARLIER_CHECK_IN.plusDays(1);
        assertTrue(provider.saveCheckIn(nextDay));

        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitForListRows(scenario, 2);
            final List<Node> dates = screen.allTagged(TestTags.DAY_DATE);
            assertEquals("01/06/26", dates.get(0).text());
            assertEquals("01/05/26", dates.get(1).text());
            assertTrue(dates.get(0).bounds()[1] < dates.get(1).bounds()[1]);
        }
    }

    // A check-in goes to today's row, which is the first. Someone who had scrolled down to
    // older days sees it there.
    @Test
    public void listShowsItsStartAgainAfterACheckIn() {
        for (int day = 1; day <= 30; day++) {
            assertTrue(provider.saveCheckIn(EARLIER_CHECK_IN.minusDays(day)));
        }
        final String today = LocalDate.now().format(DateTimeFormatter.ofPattern("MM/dd/yy"));
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitUntil("the list", () -> screen.rowCount() > 0);
            assertEquals("01/05/26", screen.allTagged(TestTags.DAY_DATE).get(0).text());
            // A list this long is scrolled a stretch at a time
            waitUntil("the oldest day", () -> {
                screen.tagged(TestTags.CHECK_IN_LIST).scrollDownBy(1_000);
                final List<Node> scrolledTo = screen.allTagged(TestTags.DAY_DATE);
                return scrolledTo.get(scrolledTo.size() - 1).text().equals("12/06/25");
            });
            assertNotEquals("01/05/26", screen.allTagged(TestTags.DAY_DATE).get(0).text());

            screen.button("Check In").click();

            waitUntil("today's row", () -> screen.allTagged(TestTags.DAY_DATE).get(0).text().equals(today));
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
            });
            screen.button("Check In").click();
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

            visitFilePicker(scenario, EXPORT, DOCUMENT, () -> ShadowSystemClock.advanceBy(FIVE_MINUTES));

            assertEquals(pickedHour, pickedHour(scenario));
            assertEquals("Exported 1 check-in", waitForMessage(screen).text());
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

            visitFilePicker(scenario, IMPORT, DOCUMENT, () -> ShadowSystemClock.advanceBy(FIVE_MINUTES));

            assertEquals(pickedHour, pickedHour(scenario));
            assertEquals("Imported 1 check-in", waitForMessage(screen).text());
            // Also once the list has been loaded again, and the message read
            waitForListRows(scenario, 2);
            screen.latestMessage().ok();
            assertEquals(pickedHour, pickedHour(scenario));
        }
    }

    @Test
    public void pickedTimeIsStillThereAfterBackingOutOfAFilePicker() {
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            final int pickedHour = pickAnHourThatIsNotNow(scenario);

            visitFilePicker(scenario, EXPORT, null, () -> ShadowSystemClock.advanceBy(FIVE_MINUTES));
            assertEquals(pickedHour, pickedHour(scenario));

            visitFilePicker(scenario, IMPORT, null, () -> ShadowSystemClock.advanceBy(FIVE_MINUTES));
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
                    scenario, IMPORT, null, () -> ShadowSystemClock.advanceBy(Duration.ofHours(20)));

            assertTimePickerShowsNow(scenario);
        }
    }

    // Once the picker's result is in, leaving the app is leaving again
    @Test
    public void pickedTimeIsDroppedWhenTheUserLeavesTheAppAfterAnExport() {
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            pickAnHourThatIsNotNow(scenario);
            visitFilePicker(scenario, EXPORT, null, () -> { });

            leaveTheAppAndComeBack(scenario);

            assertTimePickerShowsNow(scenario);
        }
    }

    @Test
    public void pickedTimeIsDroppedWhenTheUserLeavesTheAppAfterAnImport() {
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            pickAnHourThatIsNotNow(scenario);
            visitFilePicker(scenario, IMPORT, null, () -> { });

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

            visitFilePicker(scenario, EXPORT, null, () -> {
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
                    scenario, IMPORT, null, () -> TimeZone.setDefault(TimeZone.getTimeZone("GMT+05:00")));

            assertTimePickerShowsNow(scenario);
        } finally {
            TimeZone.setDefault(originalZone);
        }
    }

    @Test
    public void minuteTypedIntoThePickerIsStillThereAfterAVisitToAFilePicker() {
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            final int typedMinute = typeAMinuteThatIsNotNow(scenario);

            visitFilePicker(scenario, EXPORT, null, () -> { });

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
        screen.chooseFromMenu(EXPORT);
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
            recreated.resume().visible();
            // The screen places the picker when it is first drawn
            screen.settle();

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

    // The picker is a view, which would save its time and take it back in the next activity, and
    // only once the screen is drawn, after onResume. It must not: whether a pick is kept is for
    // the activity to say (pickedTime), and this one was made in a stay that is over.
    @Test
    public void aPickFromAnEarlierStayIsNotBroughtBackByTheRecreatedPicker() {
        final ActivityController<MyTimeMainActivity> first =
                Robolectric.buildActivity(MyTimeMainActivity.class).setup();
        screen.settle();
        final int pickedHour = (LocalTime.now().getHour() + 3) % 24;
        first.get().<TimePicker>findViewById(R.id.timePicker).setHour(pickedHour);
        // Behind another app, where the system destroys the activity to have its memory
        final Bundle savedState = new Bundle();
        first.pause().stop().saveInstanceState(savedState).destroy();

        final ActivityController<MyTimeMainActivity> recreated =
                Robolectric.buildActivity(MyTimeMainActivity.class).create(savedState).start();
        try {
            recreated.restoreInstanceState(savedState).postCreate(savedState).resume().visible();
            screen.settle();

            final TimePicker timePicker = recreated.get().findViewById(R.id.timePicker);
            assertNotEquals(pickedHour, timePicker.getHour());
            // And it is not a pick of this stay either: the next visit shows the time it is then
            assertEquals(LocalTime.now().getHour(), timePicker.getHour());
        } finally {
            recreated.pause().stop().destroy();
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

            screen.button("Check In").click();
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

            assertEquals("The check-in at 07:30 could not be saved.", waitForMessage(screen).text());
            assertNull(ShadowToast.getTextOfLatestToast());
            assertEquals(List.of(EARLIER_CHECK_IN), provider.getAll());
            waitForListRows(scenario, 1);
        }
    }

    // A keyboard or a D-pad reaches the days that are further down, as it did in the old list:
    // the list takes the focus, the arrow keys go from day to day and Page Up and Page Down by
    // what is in view, the day they are on shows it, and at the list's end Down goes on, to
    // the time picker and the button under it
    @Test
    public void theListIsGoneThroughWithAKeyboard() {
        for (int day = 1; day <= 30; day++) {
            assertTrue(provider.saveCheckIn(EARLIER_CHECK_IN.minusDays(day)));
        }
        screen.isUsedWithAKeyboard();
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitUntil("the list to show its rows", () -> screen.rowCount() > 1);
            final Node list = screen.tagged(TestTags.CHECK_IN_LIST);
            final int rowHeight = heightOf(screen.allTagged(TestTags.DAY).get(0));
            assertEquals(0, list.scrolledBy());
            // No day shows it before the list has the focus
            assertEquals(List.of(), screen.chosenDays());

            // Tab: from the menu button, which has the focus to begin with, to the list
            assertTrue(screen.icon("More options").hasFocus());
            list.press("Tab");
            assertTrue(list.hasFocus());
            assertEquals(List.of("01/05/26"), screen.chosenDays());

            // Down: the next day, and nothing moves while that is in view
            list.press("Down");
            assertEquals(List.of("01/04/26"), screen.chosenDays());
            assertEquals(0, list.scrolledBy());
            list.press("Up");
            assertEquals(List.of("01/05/26"), screen.chosenDays());

            // A day that is not in view, or not all of it, comes into view: all of it, and no
            // more of the list than that
            for (int presses = 0; list.scrolledBy() == 0; presses++) {
                assertTrue(presses < 30);
                list.press("Down");
            }
            final Node firstBelow = screen.row(screen.chosenDays().get(0));
            assertEquals(rowHeight, heightOf(firstBelow));
            assertEquals(list.bounds()[3], firstBelow.bounds()[3]);
            assertTrue(list.hasFocus());
            final List<String> beforeAPage = screen.shownDates();

            list.press("PageDown");

            // Most of a screenful, and not more: the day that was last is still there. The day
            // the keys are on is one that is in view, from its top on.
            final List<String> afterAPage = screen.shownDates();
            assertFalse(afterAPage.toString(), afterAPage.contains("01/05/26"));
            assertTrue(afterAPage + " after " + beforeAPage, afterAPage.contains(last(beforeAPage)));
            assertEquals(1, screen.chosenDays().size());
            final Node afterThePage = screen.row(screen.chosenDays().get(0));
            assertEquals(rowHeight, heightOf(afterThePage));
            assertTrue(list.scrolledBy() > rowHeight);

            list.press("PageUp");
            assertEquals(beforeAPage, screen.shownDates());
            assertEquals(1, screen.chosenDays().size());
            assertTrue(beforeAPage.contains(screen.chosenDays().get(0)));

            // Up, back to the first day, and the list is where it began
            for (int presses = 0; !screen.chosenDays().equals(List.of("01/05/26")); presses++) {
                assertTrue(presses < 30);
                list.press("Up");
                assertTrue(list.hasFocus());
            }
            assertEquals(0, list.scrolledBy());
            assertEquals(rowHeight, heightOf(screen.row("01/05/26")));

            // At the end there is no day left, and the key that finds it so goes on to what
            // is under the list
            String lastChosen = "01/05/26";
            for (int presses = 0; list.hasFocus(); presses++) {
                assertTrue(presses < 100);
                lastChosen = screen.chosenDays().get(0);
                list.press("Down");
            }
            assertEquals("12/06/25", lastChosen);
            final List<Node> rowsAtTheEnd = screen.allTagged(TestTags.DAY);
            assertEquals("12/06/25", last(screen.shownDates()));
            assertEquals(list.bounds()[3], last(rowsAtTheEnd).bounds()[3]);
            assertEquals(rowHeight, heightOf(last(rowsAtTheEnd)));
            assertFalse(screen.icon("More options").hasFocus());
            // And no day shows the keys any more
            assertEquals(List.of(), screen.chosenDays());
        }
    }

    // An arrow key that is held down repeats, and the app may be busy when it does. Each
    // press goes on from the day the one before went to, also when that day had yet to come
    // into view.
    @Test
    public void arrowKeyPressesThatComeTogetherEachGoOneDayOn() {
        for (int day = 1; day <= 30; day++) {
            assertTrue(provider.saveCheckIn(EARLIER_CHECK_IN.minusDays(day)));
        }
        screen.isUsedWithAKeyboard();
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitUntil("the list to show its rows", () -> screen.rowCount() > 1);
            final Node list = screen.tagged(TestTags.CHECK_IN_LIST);
            list.press("Tab");
            // To the last day that is in view, which takes a little scrolling: the day after
            // it is then right under the list's edge
            for (int presses = 0; list.scrolledBy() == 0; presses++) {
                assertTrue(presses < 30);
                list.press("Down");
            }
            final String lastInView = screen.chosenDays().get(0);
            assertEquals(lastInView, last(screen.shownDates()));
            final LocalDate from = LocalDate.parse(lastInView, DateTimeFormatter.ofPattern("MM/dd/yy"));

            list.pressAtOnce("Down", 2);

            assertEquals(
                    List.of(from.minusDays(2).format(DateTimeFormatter.ofPattern("MM/dd/yy"))),
                    screen.chosenDays());
            final Node chosen = screen.row(screen.chosenDays().get(0));
            assertEquals(list.bounds()[3], chosen.top() + chosen.height());

            list.pressAtOnce("Up", 3);

            assertEquals(
                    List.of(from.plusDays(1).format(DateTimeFormatter.ofPattern("MM/dd/yy"))),
                    screen.chosenDays());
        }
    }

    // Page Down at the end of the list goes to the last day, and then leaves the list as Down
    // does; Page Up at its start likewise
    @Test
    public void thePageKeysReachTheFirstAndTheLastDayAndThenLeaveTheList() {
        for (int day = 1; day <= 30; day++) {
            assertTrue(provider.saveCheckIn(EARLIER_CHECK_IN.minusDays(day)));
        }
        screen.isUsedWithAKeyboard();
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitUntil("the list to show its rows", () -> screen.rowCount() > 1);
            final Node list = screen.tagged(TestTags.CHECK_IN_LIST);
            list.press("Tab");
            list.press("Down");
            assertEquals(List.of("01/04/26"), screen.chosenDays());

            // Nothing to scroll to at the start: the first day
            list.press("PageUp");
            assertEquals(List.of("01/05/26"), screen.chosenDays());
            assertTrue(list.hasFocus());

            int scrolled = -1;
            for (int presses = 0; list.scrolledBy() != scrolled; presses++) {
                assertTrue(presses < 30);
                scrolled = list.scrolledBy();
                list.press("PageDown");
                assertTrue(list.hasFocus());
            }
            // The press that found nothing left to scroll went to the last day
            assertEquals(List.of("12/06/25"), screen.chosenDays());

            list.press("PageDown");
            assertFalse(list.hasFocus());

            // And from the first day Page Up leaves it the other way
            list.focus();
            for (int presses = 0; !screen.chosenDays().equals(List.of("01/05/26")); presses++) {
                assertTrue(presses < 30);
                list.press("PageUp");
                assertTrue(list.hasFocus());
            }
            list.press("PageUp");
            assertFalse(list.hasFocus());
        }
    }

    // A day with more check-ins than the screen has room for: the arrow keys bring up the
    // rest of it, a step at a time, before they go on to the next day. (With the graphics of a
    // device: the others break no line.)
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void theArrowKeysScrollThroughADayThatIsHigherThanTheList() {
        final List<Instant> aLongDay = new ArrayList<>();
        final LocalDateTime start = EARLIER_CHECK_IN.minusDays(2).toLocalDate().atStartOfDay();
        for (int minute = 0; minute < 600; minute++) {
            aLongDay.add(start.plusMinutes(minute).atZone(ZoneId.systemDefault()).toInstant());
        }
        assertEquals(600, provider.saveCheckIns(aLongDay));
        assertTrue(provider.saveCheckIn(EARLIER_CHECK_IN.minusDays(1)));
        assertTrue(provider.saveCheckIn(EARLIER_CHECK_IN.minusDays(3)));
        screen.isUsedWithAKeyboard();
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitUntil("the list to show its rows", () -> screen.rowCount() > 1);
            final Node list = screen.tagged(TestTags.CHECK_IN_LIST);
            final int listHeight = heightOf(list);
            list.press("Tab");
            list.press("Down");
            assertEquals(List.of("01/04/26"), screen.chosenDays());

            // The long day, from its top
            list.press("Down");
            assertEquals(List.of("01/03/26"), screen.chosenDays());
            assertEquals(list.bounds()[1], screen.row("01/03/26").top());

            // Down its length, a step at a time: less than what is in view, so nothing is
            // skipped. The day after it is not the keys' until the long day's end is in view.
            final int step = Math.round(48 * ApplicationProvider.getApplicationContext()
                    .getResources().getDisplayMetrics().density);
            assertTrue(step < listHeight);
            final int toScroll = screen.row("01/03/26").height() - listHeight;
            assertTrue("" + toScroll, toScroll > 3 * step);
            int steps = 0;
            while (!endIsInView(screen.row("01/03/26"), list)) {
                final int before = list.scrolledBy();
                list.press("Down");
                steps++;
                assertTrue(list.hasFocus());
                assertEquals(List.of("01/03/26"), screen.chosenDays());
                final int by = list.scrolledBy() - before;
                assertTrue("" + by, by == step || (by > 0 && by < step && endIsInView(screen.row("01/03/26"), list)));
            }
            assertEquals((toScroll + step - 1) / step, steps);
            list.press("Down");
            assertEquals(List.of("01/02/26"), screen.chosenDays());

            // And up it again, from its end to its top, before the day above it
            list.press("Up");
            assertEquals(List.of("01/03/26"), screen.chosenDays());
            assertEquals(list.bounds()[3], screen.row("01/03/26").top() + screen.row("01/03/26").height());
            steps = 0;
            while (screen.row("01/03/26").top() < list.bounds()[1]) {
                list.press("Up");
                steps++;
                assertEquals(List.of("01/03/26"), screen.chosenDays());
            }
            assertEquals((toScroll + step - 1) / step, steps);
            assertEquals(list.bounds()[1], screen.row("01/03/26").top());
            list.press("Up");
            assertEquals(List.of("01/04/26"), screen.chosenDays());
        }
    }

    // The list is scrolled with a finger too, and the day the keys were on is then somewhere
    // out of view. They go on from a day that is in view.
    @Test
    public void theKeysGoOnFromADayThatIsInViewAfterTheListWasScrolledWithAFinger() {
        for (int day = 1; day <= 30; day++) {
            assertTrue(provider.saveCheckIn(EARLIER_CHECK_IN.minusDays(day)));
        }
        screen.isUsedWithAKeyboard();
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitUntil("the list to show its rows", () -> screen.rowCount() > 1);
            final Node list = screen.tagged(TestTags.CHECK_IN_LIST);
            list.press("Tab");
            assertEquals(List.of("01/05/26"), screen.chosenDays());

            // Row 10 is at the top, less a little: 12/26/25, and 12/25/25 is the first whole one
            list.scrollToRow(10, 7);

            assertEquals("12/26/25", screen.shownDates().get(0));
            assertEquals(List.of("12/25/25"), screen.chosenDays());
            list.press("Down");
            assertEquals(List.of("12/24/25"), screen.chosenDays());
        }
    }

    // With no day there is nothing to show where the keys are, and nothing for them to do
    @Test
    public void aListWithoutDaysIsNoStopForAKeyboard() {
        assertTrue(provider.deleteCheckIn(provider.getAllSaved().get(0).getId()));
        screen.isUsedWithAKeyboard();
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitForListRows(scenario, 0);
            final Node list = screen.tagged(TestTags.CHECK_IN_LIST);
            assertTrue(screen.icon("More options").hasFocus());

            list.press("Tab");

            assertFalse(list.hasFocus());
            assertFalse(screen.icon("More options").hasFocus());

            // With its first day it is one
            assertTrue(provider.saveCheckIn(EARLIER_CHECK_IN));
            pauseAndResume(scenario);
            waitForListRows(scenario, 1);
            list.focus();
            assertTrue(list.hasFocus());
            assertEquals(List.of("01/05/26"), screen.chosenDays());
        }
    }

    private static boolean endIsInView(Node row, Node list) {
        return row.top() + row.height() <= list.bounds()[3];
    }

    private static int heightOf(Node node) {
        return node.bounds()[3] - node.bounds()[1];
    }

    private static List<String> textsOf(List<Node> nodes) {
        final List<String> texts = new ArrayList<>();
        for (Node node : nodes) {
            texts.add(node.text());
        }
        return texts;
    }

    private static <T> T last(List<T> list) {
        return list.get(list.size() - 1);
    }

    // A second tap must not save a second check-in, and the button says so: it is greyed out,
    // and TalkBack calls it disabled, until the first one is saved
    @Test
    public void checkInCannotBeTappedWhileACheckInIsBeingSaved() {
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitForListRows(scenario, 1);
            scenario.onActivity(activity -> {
                ((TimePicker) activity.findViewById(R.id.timePicker)).setHour(7);
                ((TimePicker) activity.findViewById(R.id.timePicker)).setMinute(30);
            });

            try (Databases.Hold hold = Databases.holdUpSaves(ApplicationProvider.getApplicationContext())) {
                screen.button("Check In").click();

                assertFalse(screen.button("Check In").isEnabled());
                assertFalse(screen.button("Check In").forTalkBack().isEnabled());
            }

            waitUntil("the check-in to be saved", () -> screen.button("Check In").isEnabled());
            assertTrue(screen.button("Check In").forTalkBack().isEnabled());
            assertNull(screen.latestMessage());
            assertEquals(2, provider.getAll().size());
        }
    }

    // With a keyboard, Check In is pressed with Enter. The button is disabled for the length
    // of the save, and what is disabled cannot have the focus: it must have it again
    // afterwards, or every check-in starts with a search for the button.
    @Test
    public void checkInHasTheKeyboardsFocusAgainAfterACheckIn() {
        screen.isUsedWithAKeyboard();
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitForListRows(scenario, 1);
            scenario.onActivity(activity -> {
                ((TimePicker) activity.findViewById(R.id.timePicker)).setHour(7);
                ((TimePicker) activity.findViewById(R.id.timePicker)).setMinute(30);
            });
            screen.button("Check In").focus();
            assertTrue(screen.button("Check In").hasFocus());

            try (Databases.Hold hold = Databases.holdUpSaves(ApplicationProvider.getApplicationContext())) {
                screen.button("Check In").press("Enter");
                assertFalse(screen.button("Check In").isEnabled());
            }
            waitUntil("the check-in to be saved", () -> screen.button("Check In").isEnabled());

            assertTrue(screen.button("Check In").hasFocus());
            assertEquals(2, provider.getAll().size());
            // And Enter is a check-in again
            scenario.onActivity(activity -> ((TimePicker) activity.findViewById(R.id.timePicker)).setMinute(45));
            try (Databases.Hold hold = Databases.holdUpSaves(ApplicationProvider.getApplicationContext())) {
                screen.button("Check In").press("Enter");
                assertFalse(screen.button("Check In").isEnabled());
            }
            waitUntil("the second check-in to be saved", () -> provider.getAll().size() == 3);
            waitUntil("the button to be enabled again", () -> screen.button("Check In").isEnabled());
            assertTrue(screen.button("Check In").hasFocus());
        }
    }

    // The focus is given back to the button only if the save took it away: not when the user
    // has gone on to something else with the keyboard, before this check-in or after the last
    @Test
    public void checkInDoesNotTakeTheFocusItDidNotHave() {
        screen.isUsedWithAKeyboard();
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitForListRows(scenario, 1);
            scenario.onActivity(activity -> {
                ((TimePicker) activity.findViewById(R.id.timePicker)).setHour(7);
                ((TimePicker) activity.findViewById(R.id.timePicker)).setMinute(30);
            });
            // A check-in with Enter, after which the button has the focus again
            screen.button("Check In").focus();
            try (Databases.Hold hold = Databases.holdUpSaves(ApplicationProvider.getApplicationContext())) {
                screen.button("Check In").press("Enter");
                assertFalse(screen.button("Check In").isEnabled());
            }
            waitUntil("the check-in to be saved", () -> provider.getAll().size() == 2);
            waitUntil("the button to be enabled again", () -> screen.button("Check In").isEnabled());
            assertTrue(screen.button("Check In").hasFocus());
            // The user goes on to the list
            screen.tagged(TestTags.CHECK_IN_LIST).focus();
            assertTrue(screen.tagged(TestTags.CHECK_IN_LIST).hasFocus());
            assertFalse(screen.button("Check In").hasFocus());

            // A check-in that is not made with the keyboard: Voice Access, say
            scenario.onActivity(activity -> ((TimePicker) activity.findViewById(R.id.timePicker)).setMinute(45));
            try (Databases.Hold hold = Databases.holdUpSaves(ApplicationProvider.getApplicationContext())) {
                screen.button("Check In").accessibilityClick();
                assertFalse(screen.button("Check In").isEnabled());
            }
            waitUntil("the second check-in to be saved", () -> provider.getAll().size() == 3);
            waitUntil("the button to be enabled again", () -> screen.button("Check In").isEnabled());

            assertFalse(screen.button("Check In").hasFocus());
            assertTrue(screen.tagged(TestTags.CHECK_IN_LIST).hasFocus());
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
            });
            screen.button("Check In").click();
            scenario.onActivity(Activity::finish);
        }

        try (ActivityScenario<MyTimeMainActivity> reopened = ActivityScenario.launch(MyTimeMainActivity.class)) {
            assertEquals("The check-in at 07:30 could not be saved.", waitForMessage(screen).text());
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
    private void visitAbout(
            ActivityScenario<MyTimeMainActivity> main, Consumer<ActivityScenario<AboutActivity>> whileOpen) {
        screen.chooseFromMenu("About");
        assertNotNull(shadowOf((Application) ApplicationProvider.getApplicationContext()).getNextStartedActivity());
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
    private void visitFilePicker(
            ActivityScenario<MyTimeMainActivity> main, String menuItem, Uri document, Runnable whileOpen) {
        final ShadowActivity.IntentForResult picker = MyTimeMainActivityTransferTest.choose(screen, main, menuItem);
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
    private void checkInAt(ActivityScenario<MyTimeMainActivity> scenario, int hour, int minute) {
        scenario.onActivity(activity -> {
            TimePicker timePicker = activity.findViewById(R.id.timePicker);
            timePicker.setHour(hour);
            timePicker.setMinute(minute);
        });
        screen.button("Check In").click();
        waitUntil("the check-in to be saved", () -> screen.button("Check In").isEnabled());
    }

    private void waitForListRows(ActivityScenario<MyTimeMainActivity> scenario, int rows) {
        waitUntil("the list to show " + rows + " row(s)", () -> screen.rowCount() == rows);
    }
}
