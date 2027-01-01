package com.harringa.mytime.widget;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.app.Application;
import android.appwidget.AppWidgetManager;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Looper;
import android.util.SizeF;
import android.view.View;

import androidx.lifecycle.Lifecycle;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;

import com.harringa.mytime.MyTimeMainActivity;
import com.harringa.mytime.Preferences;
import com.harringa.mytime.repository.CheckInChanges;
import com.harringa.mytime.repository.CheckInContentProvider;
import com.harringa.mytime.repository.SavedCheckIn;
import com.harringa.mytime.repository.TimeList;
import com.harringa.mytime.testing.Databases;
import com.harringa.mytime.testing.HomeScreen;
import com.harringa.mytime.testing.Node;
import com.harringa.mytime.testing.ResetCheckInContentProviderRule;
import com.harringa.mytime.testing.Screen;
import com.harringa.mytime.testing.TimeZoneRule;
import com.harringa.mytime.testing.Waits;
import com.harringa.mytime.transfer.TransferOutcome;
import com.harringa.mytime.transfer.TransferOutcomes;
import com.harringa.mytime.ui.TestTags;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.ShadowContextImpl;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** What the widget shows, what a tap on it does, and when it does nothing. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class CheckInWidgetTest {

    private static final long WORK = TimeList.FIRST;

    @Rule
    public final TimeZoneRule zone = new TimeZoneRule("America/New_York");

    @Rule
    public final ResetCheckInContentProviderRule resetProvider = new ResetCheckInContentProviderRule();

    @Rule
    public final HomeScreen home = new HomeScreen();

    @Rule
    public final Screen screen = new Screen();

    private final Application application = ApplicationProvider.getApplicationContext();
    private CheckInContentProvider provider;

    @Before
    public void openTheDatabase() {
        home.setClock("2026-01-05T08:30");
        provider = CheckInContentProvider.getInstance(application);
    }

    // ---- A day ----

    @Test
    @Config(sdk = {26, 36})
    public void aDayOfWorkOnTheWidgetAlone() {
        final int widget = home.add(HomeScreen.WIDE);
        assertShows(widget, "Today | 0h 00m | Not checked in today | Check In");

        home.tap(widget, "Check In");
        assertShows(widget, "Saved | Checked in at 8:30 AM | Undo");
        assertSaved("2026-01-05T08:30");
        home.waitUntil("2026-01-05T08:31");
        assertShows(widget, "Today | 0h 01m | Checked in since 8:30 AM | Check Out");

        // By the clock in it, with no alarm
        final int alarms = home.alarmsSoFar();
        home.waitUntil("2026-01-05T11:36");
        assertShows(widget, "Today | 3h 06m | Checked in since 8:30 AM | Check Out");
        assertTrue(home.alarmsSoFar() - alarms <= 3);

        home.tap(widget, "Check Out");
        assertShows(widget, "Saved | Checked out at 11:36 AM | Undo");
        home.waitUntil("2026-01-05T12:20");
        assertShows(widget, "Today | 3h 06m | Checked out at 11:36 AM | Check In");
        home.tap(widget, "Check In");
        home.waitUntil("2026-01-05T17:22");
        assertShows(widget, "Today | 8h 08m | Checked in since 12:20 PM | Check Out");
        assertSaved("2026-01-05T08:30", "2026-01-05T11:36", "2026-01-05T12:20");

        home.tap(widget, "Check Out");
        home.waitUntil("2026-01-06T00:00");
        assertShows(widget, "Today | 0h 00m | Not checked in today | Check In");
    }

    @Test
    @Config(sdk = {26, 36})
    public void theSmallOneIsTheButtonAlone() {
        final int widget = home.add(HomeScreen.SMALL);
        assertShows(widget, "Check In | Today | 0h 00m");
        home.tap(widget, "Check In");
        assertShows(widget, "Checked in at 8:30 AM | Undo");
        home.waitUntil("2026-01-05T10:00");
        assertShows(widget, "Check Out | Today | 1h 30m");
        // All of it is the button
        assertEquals(View.VISIBLE, home.button(widget, "Check Out").getVisibility());
        assertEquals(home.button(widget, "Check Out"), home.button(widget, "Today"));
    }

    // ---- In step with the app ----

    @Test
    public void whatTheAppSavesIsThereAtOnce() {
        final int widget = home.add(HomeScreen.WIDE);
        final SavedCheckIn in = save(WORK, "2026-01-05T08:30");
        assertShows(widget, "Today | 0h 00m | Checked in since 8:30 AM | Saved");
        home.waitUntil("2026-01-05T08:31");
        assertShows(widget, "Today | 0h 01m | Checked in since 8:30 AM | Check Out");
        assertTrue(provider.deleteCheckIn(in.getId()));
        home.letTheAppFinish();
        assertShows(widget, "Today | 0h 00m | Not checked in today | Check In");
    }

    // ---- The button never does something else than it says ----

    @Test
    @Config(sdk = {26, 36})
    public void aTapOnOneThatIsBehindSavesNothingAndShowsHowThingsAre() {
        home.keepsOldViews();
        final int widget = home.add(HomeScreen.WIDE);
        // The launcher still has this one
        final View checkIn = home.button(widget, "Check In");
        save(WORK, "2026-01-05T08:30");
        home.setClock("2026-01-05T09:00");
        home.tapAtOnce(checkIn);
        assertSaved("2026-01-05T08:30");
        assertShows(widget, "Today | 0h 30m | Checked in since 8:30 AM | Check Out");
    }

    // Android can be late with the alarm at midnight
    @Test
    public void afterMidnightWithNoAlarm() {
        final int widget = home.add(HomeScreen.WIDE);
        save(WORK, "2026-01-05T09:00");
        save(WORK, "2026-01-05T17:00");
        home.waitUntil("2026-01-05T23:00");
        home.setClock("2026-01-06T08:00");
        home.tap(widget, "Check In");
        assertSaved("2026-01-05T09:00", "2026-01-05T17:00");
        assertShows(widget, "Today | 0h 00m | Not checked in today | Check In");
        home.tap(widget, "Check In");
        assertSaved("2026-01-05T09:00", "2026-01-05T17:00", "2026-01-06T08:00");
    }

    @Test
    @Config(sdk = {26, 36})
    public void aDoubleTapSavesOneAndDoesNotUndoIt() {
        home.keepsOldViews();
        final int widget = home.add(HomeScreen.WIDE);
        final View checkIn = home.button(widget, "Check In");
        home.tap(widget, "Check In");
        home.tapAtOnce(home.button(widget, "Undo"));
        assertSaved("2026-01-05T08:30");
        home.tapAtOnce(checkIn);
        assertSaved("2026-01-05T08:30");
        assertShows(widget, "Saved | Checked in at 8:30 AM | Undo");
    }

    @Test
    public void twoTapsBeforeTheAppGetsToThem() throws Exception {
        final int widget = home.add(HomeScreen.WIDE);
        home.waitUntil("2026-01-05T08:31");
        final var release = Databases.occupyTheDatabaseThread();
        final View checkIn = home.button(widget, "Check In");
        checkIn.performClick();
        checkIn.performClick();
        shadowOf(Looper.getMainLooper()).idle();
        release.countDown();
        home.letTheAppFinish();
        assertShows(widget, "Saved | Checked in at 8:31 AM | Undo");
        assertSaved("2026-01-05T08:31");
    }

    // The database can be busy for a while, as with an import
    @Test
    public void aTapIsForTheMinuteItWasIn() throws Exception {
        final int widget = home.add(HomeScreen.WIDE);
        home.waitUntil("2026-01-05T08:31");
        final View checkIn = home.button(widget, "Check In");
        final var release = Databases.occupyTheDatabaseThread();
        checkIn.performClick();
        shadowOf(Looper.getMainLooper()).idle();
        home.setClock("2026-01-05T08:33");
        release.countDown();
        home.letTheAppFinish();
        assertSaved("2026-01-05T08:31");
    }

    // Android has ended its process, and something else has started it a moment ago. The button is what it was.
    @Test
    public void aTapRightAfterTheAppHasStarted() {
        final int widget = home.add(HomeScreen.WIDE);
        home.restartTheApp();
        home.look();
        home.tapAtOnce(home.button(widget, "Check In"));
        assertSaved("2026-01-05T08:30");
        // The tap was what started it, and that has changed the button
        home.tapAtOnce(home.button(widget, "Undo"));
        assertSaved("2026-01-05T08:30");
    }

    // ---- Undo ----

    @Test
    public void aDoubleTapOnUndoDoesNotCheckInAgain() {
        home.keepsOldViews();
        final int widget = home.add(HomeScreen.WIDE);
        home.tap(widget, "Check In");
        home.tap(widget, "Undo");
        home.tapAtOnce(home.button(widget, "Check In"));
        assertSaved();
    }

    // The times before it had no day saved until the one after midnight
    @Test
    public void undoAlsoTakesBackTheDayThatOthersGot() {
        home.setClock("2026-01-05T22:00");
        final int widget = home.add(HomeScreen.WIDE);
        final SavedCheckIn in = save(WORK, "2026-01-05T22:00");
        assertNull(in.getDay());
        home.waitUntil("2026-01-06T02:00");
        home.tap(widget, "Check Out");
        assertEquals(LocalDate.of(2026, 1, 5), provider.getAllSaved().get(1).getDay());
        home.tap(widget, "Undo");
        assertEquals(List.of(in), provider.getAllSaved());
    }

    @Test
    public void undoIsGoneOnceTheCheckInIsChangedInTheApp() {
        home.keepsOldViews();
        final int widget = home.add(HomeScreen.WIDE);
        home.tap(widget, "Check In");
        final View undo = home.button(widget, "Undo");
        final SavedCheckIn in = provider.getAllSaved().get(0);
        change(Map.of(in.getId(), in.getMoment()), Map.of(in.getId(), at("2026-01-05T08:10").toInstant()), Set.of());
        assertShows(widget, "Today | 0h 20m | Checked in since 8:10 AM | Check Out");
        home.tapAtOnce(undo);
        assertSaved("2026-01-05T08:10");
    }

    // It was a check-out, and without the one before it is a check-in
    @Test
    public void whatWasSavedIsNotSaidAnyMoreOnceAnotherIsDeleted() {
        final int widget = home.add(HomeScreen.WIDE);
        final SavedCheckIn in = save(WORK, "2026-01-05T08:00");
        home.waitUntil("2026-01-05T08:30");
        home.tap(widget, "Check Out");
        assertShows(widget, "Saved | Checked out at 8:30 AM | Undo");
        change(Map.of(in.getId(), in.getMoment()), Map.of(), Set.of(in.getId()));
        home.setClock("2026-01-05T08:30:40");
        assertShows(widget, "Today | 0h 00m | Checked in since 8:30 AM | Saved");
    }

    @Test
    public void aCheckInInAnotherListDoesNotEndUndo() {
        final long guitar = provider.addList("Guitar", "Work");
        final int widget = home.bind(HomeScreen.WIDE);
        new WidgetStore(application).setList(widget, WORK);
        home.look();
        home.tap(widget, "Check In");
        assertNotNull(provider.saveNew(guitar, home.now(), home.now()));
        home.letTheAppFinish();
        assertShows(widget, "Work | Checked in at 8:30 AM | Undo");
        // But it is for the list that it was saved in
        new WidgetStore(application).setList(widget, guitar);
        home.look();
        assertFalse(home.shows(widget), home.shows(widget).contains("Undo"));
    }

    @Test
    @Config(sdk = {26, 36})
    public void undoTakesBackThatOneAndNothingElse() {
        final int widget = home.add(HomeScreen.WIDE);
        save(WORK, "2026-01-05T08:00");
        home.waitUntil("2026-01-05T08:30");
        home.tap(widget, "Check Out");
        assertSaved("2026-01-05T08:00", "2026-01-05T08:30");
        home.tap(widget, "Undo");
        assertSaved("2026-01-05T08:00");
        assertShows(widget, "Today | 0h 30m | Checked in since 8:00 AM | Check Out");
    }

    @Test
    public void undoIsGoneOnceSomethingElseIsSaved() {
        home.keepsOldViews();
        final int widget = home.add(HomeScreen.WIDE);
        home.tap(widget, "Check In");
        final View undo = home.button(widget, "Undo");
        assertNotNull(provider.saveNew(WORK, at("2026-01-05T08:00"), home.now()));
        home.letTheAppFinish();
        assertFalse(home.shows(widget), home.shows(widget).contains("Undo"));
        home.setClock("2026-01-05T08:30:10");
        home.tapAtOnce(undo);
        assertSaved("2026-01-05T08:00", "2026-01-05T08:30");
    }

    @Test
    public void undoGoesAfterAMinuteAndDoesNothingAfterTwo() {
        final int widget = home.add(HomeScreen.WIDE);
        home.setClock("2026-01-05T08:30:40");
        home.tap(widget, "Check In");
        home.waitUntil("2026-01-05T08:31:39");
        assertShows(widget, "Saved | Checked in at 8:30 AM | Undo");
        // Android is late
        home.setClock("2026-01-05T08:32:41");
        home.tap(widget, "Undo");
        assertSaved("2026-01-05T08:30");
        assertShows(widget, "Today | 0h 02m | Checked in since 8:30 AM | Check Out");
    }

    @Test
    public void undoThatAndroidIsLateToTakeAwayStillDoesWhatItSays() {
        final int widget = home.add(HomeScreen.WIDE);
        home.tap(widget, "Check In");
        home.isAsLateAsItMayBe();
        home.waitUntil("2026-01-05T08:31:40");
        home.tap(widget, "Undo");
        assertSaved();
    }

    @Test
    public void withBatterySaver() {
        home.isSavingTheBattery();
        final int widget = home.add(HomeScreen.WIDE);
        home.tap(widget, "Check In");
        home.waitUntil("2026-01-05T17:00");
        assertShows(widget, "Today | 8h 30m | Checked in since 8:30 AM | Check Out");
        home.tap(widget, "Check Out");
        home.waitUntil("2026-01-06T00:00");
        assertShows(widget, "Today | 0h 00m | Not checked in today | Check In");
    }

    // ---- The night, and what is only for the app to decide ----

    @Test
    public void throughMidnight() {
        home.setClock("2026-01-05T22:00");
        final int widget = home.add(HomeScreen.WIDE);
        home.tap(widget, "Check In");
        home.waitUntil("2026-01-06T00:00");
        assertShows(widget, "Mon, Jan 5 | 2h 00m | Checked in since 10:00 PM yesterday | Check Out");
        home.waitUntil("2026-01-06T02:00");
        home.tap(widget, "Check Out");
        home.waitUntil("2026-01-06T02:10");
        assertTrue(home.shows(widget), home.shows(widget).startsWith("Mon, Jan 5 | 4h 00m | Checked out at 2:00 AM"));
        home.tap(widget, "Check In");
        final SavedCheckIn back = provider.getAllSaved().get(0);
        assertEquals(LocalDate.of(2026, 1, 5), back.getDay());
        home.tap(widget, "Undo");
        home.waitUntil("2026-01-06T05:01");
        assertShows(widget, "Mon, Jan 5 | 4h 00m | Checked out at 2:00 AM | Check In");
    }

    @Test
    public void yesterdayIsStillOpen() {
        final int widget = home.add(HomeScreen.WIDE);
        home.waitUntil("2026-01-05T13:00");
        home.tap(widget, "Check In");
        home.waitUntil("2026-01-06T03:00");
        assertShows(widget, "Mon, Jan 5 | 14h 00m | Checked in since 1:00 PM yesterday | Check Out");
        home.waitUntil("2026-01-06T03:01");
        assertShows(widget, "Open since 1:00 PM yesterday | Open My Time");
        home.tap(widget, "Open My Time");
        assertSaved("2026-01-05T13:00");
        assertEquals(OpenFromWidgetActivity.class.getName(),
                shadowOf(application).getNextStartedActivity().getComponent().getClassName());
    }

    @Test
    public void aTimeThatIsSavedForLater() {
        final int widget = home.add(HomeScreen.WIDE);
        assertNotNull(provider.saveNew(WORK, at("2026-01-05T17:00"), home.now()));
        home.letTheAppFinish();
        assertShows(widget, "Already saved for later today: 5:00 PM | Open My Time");
        home.waitUntil("2026-01-05T17:01");
        assertShows(widget, "Today | 0h 01m | Checked in since 5:00 PM | Check Out");
    }

    @Test
    public void theNightTheClocksChange() {
        home.setClock("2026-03-07T22:00");
        final int widget = home.add(HomeScreen.WIDE);
        home.tap(widget, "Check In");
        home.waitUntil("2026-03-08T04:00");
        assertShows(widget, "Sat, Mar 7 | 5h 00m | Checked in since 10:00 PM yesterday | Check Out");
    }

    // ---- What goes wrong ----

    @Test
    public void aCheckInThatCannotBeSavedSaysSoHereAndInTheApp() {
        final int widget = home.add(HomeScreen.WIDE);
        provider.getLists();
        Databases.refuseToSaveAnything(application);
        home.tap(widget, "Check In");
        assertShows(widget, "Not saved | Open My Time");
        assertSaved();
        final List<TransferOutcomes.Unseen> unseen = TransferOutcomes.Companion.of(application).getUnseen().getValue();
        assertEquals(1, unseen.size());
        assertTrue(unseen.get(0).getOutcome() instanceof TransferOutcome.CheckInNotSaved);
        home.waitUntil("2026-01-05T08:32");
        assertShows(widget, "Today | 0h 00m | Not checked in today | Check In");
    }

    @Test
    public void notSavedIsOverOnceItIsSavedInTheApp() {
        final int widget = home.add(HomeScreen.WIDE);
        provider.getLists();
        Databases.refuseToSaveAnything(application);
        home.tap(widget, "Check In");
        assertShows(widget, "Not saved | Open My Time");
        Databases.saveAgain(application);
        save(WORK, "2026-01-05T08:30");
        assertShows(widget, "Today | 0h 00m | Checked in since 8:30 AM | Saved");
    }

    @Test
    public void anUndoThatFailsSaysSo() {
        final int widget = home.add(HomeScreen.WIDE);
        home.tap(widget, "Check In");
        Databases.refuseToDelete(application);
        home.tap(widget, "Undo");
        assertShows(widget, "Not undone | Open My Time");
        assertSaved("2026-01-05T08:30");
        final List<TransferOutcomes.Unseen> unseen = TransferOutcomes.Companion.of(application).getUnseen().getValue();
        assertEquals(1, unseen.size());
        assertTrue(unseen.get(0).getOutcome() instanceof TransferOutcome.CheckInNotDeleted);
    }

    @Test
    public void checkInsThatCannotBeRead() {
        final int widget = home.add(HomeScreen.WIDE);
        provider.getLists();
        Databases.loseTheCheckIns(application);
        home.tap(widget, "Check In");
        assertShows(widget, "Check-ins not opened | Open My Time");
    }

    // ---- Lists ----

    @Test
    public void eachWidgetIsForItsOwnList() {
        final int work = home.add(HomeScreen.WIDE);
        assertEquals(1, provider.getLists().size());
        final long guitar = provider.addList("Guitar", "Work");
        home.letTheAppFinish();
        assertShows(work, "Work · Today | 0h 00m | Not checked in today | Check In");
        final int other = home.add(HomeScreen.SMALL);
        assertShows(other, "Pick a list | No list picked yet");
        new WidgetStore(application).setList(other, guitar);
        home.broadcast(Intent.ACTION_LOCALE_CHANGED);
        assertShows(other, "Check In | Guitar | Today | 0h 00m");

        home.tap(other, "Check In");
        assertShows(other, "Guitar · Checked in at 8:30 AM | Undo");
        assertShows(work, "Work · Today | 0h 00m | Not checked in today | Check In");
        assertEquals(guitar, provider.getAllSaved().get(0).getList());
    }

    @Test
    public void narrowOnesOfListsWhoseNamesBeginTheSameTellThemApart() {
        final long first = provider.addList("Renovation of the kitchen", "Renovation of the bathroom");
        final int kitchen = home.bind(new SizeF(250, 66));
        final int bathroom = home.bind(new SizeF(250, 66));
        new WidgetStore(application).setList(kitchen, first);
        new WidgetStore(application).setList(bathroom, WORK);
        home.look();
        assertTrue(home.shows(kitchen), home.shows(kitchen).matches("Ren.*….*en · Today .*"));
        assertTrue(home.shows(bathroom), home.shows(bathroom).matches("Ren.*….*om · Today .*"));
    }

    @Test
    public void aListThatIsDeletedLeavesItWithoutOne() {
        final long guitar = provider.addList("Guitar", "Work");
        final int widget = home.bind(HomeScreen.WIDE);
        new WidgetStore(application).setList(widget, guitar);
        home.broadcast(Intent.ACTION_LOCALE_CHANGED);
        assertTrue(provider.deleteList(guitar, 0));
        home.letTheAppFinish();
        // It never goes to another one by itself
        assertShows(widget, "This list was deleted | Pick a list");
    }

    // ---- The app ----

    @Test
    public void aTapBesideTheButtonOpensTheAppWithTheListOfTheWidget() {
        final long guitar = provider.addList("Guitar", "Work");
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            Waits.waitUntil("the lists", () -> !tabs().isEmpty());
            assertEquals(WORK, new Preferences(application).getOpenList());
            final int widget = home.bind(HomeScreen.WIDE);
            new WidgetStore(application).setList(widget, guitar);
            home.look();
            scenario.moveToState(Lifecycle.State.STARTED);
            final Intent intent = home.opens(home.view(widget).findViewById(android.R.id.background));
            assertEquals(OpenFromWidgetActivity.class.getName(), intent.getComponent().getClassName());
            final Activity opens = Robolectric.buildActivity(OpenFromWidgetActivity.class, intent).create().get();
            assertTrue(opens.isFinishing());
            final Intent opened = shadowOf(opens).getNextStartedActivity();
            // As the launcher does, or there would be a second main screen
            assertEquals(Intent.ACTION_MAIN, opened.getAction());
            assertTrue(opened.hasCategory(Intent.CATEGORY_LAUNCHER));
            assertNull(opened.getPackage());
            scenario.moveToState(Lifecycle.State.RESUMED);
            Waits.waitUntil("the other list", () -> new Preferences(application).getOpenList() == guitar);

            // Once: who goes to another list finds that one again
            tabs().get(0).click();
            Waits.waitUntil("the first list", () -> new Preferences(application).getOpenList() == WORK);
            scenario.moveToState(Lifecycle.State.STARTED);
            scenario.moveToState(Lifecycle.State.RESUMED);
            home.letTheAppFinish();
            assertEquals(WORK, new Preferences(application).getOpenList());
        }
    }

    // In a window over the home screen, where Android does not pause it
    @Test
    public void theAppThatIsOpenOverTheWidgetGoesToItsListToo() {
        final long guitar = provider.addList("Guitar", "Work");
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            Waits.waitUntil("the lists", () -> !tabs().isEmpty());
            Robolectric.buildActivity(OpenFromWidgetActivity.class, new Intent().setData(Uri.parse("mytime-widget:open/" + guitar))).create();
            scenario.onActivity(activity -> activity.onTopResumedActivityChanged(true));
            Waits.waitUntil("the other list", () -> new Preferences(application).getOpenList() == guitar);
        }
    }

    // That only brings the screen of the new list back, and then the new one is what they want to see
    @Test
    public void aNewListIsGoneToAlsoAfterATapOnAWidget() {
        final long guitar = provider.addList("Guitar", "Work");
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            Waits.waitUntil("the lists", () -> !tabs().isEmpty());
            screen.chooseFromMenu("New list");
            final Intent asked = shadowOf(application).getNextStartedActivity();
            scenario.moveToState(Lifecycle.State.CREATED);
            Robolectric.buildActivity(OpenFromWidgetActivity.class, new Intent().setData(Uri.parse("mytime-widget:open/" + guitar))).create();
            final long garden = provider.addList("Garden", null);
            scenario.onActivity(activity ->
                    shadowOf(activity).receiveResult(asked, Activity.RESULT_OK, new Intent().putExtra("list", garden)));
            scenario.moveToState(Lifecycle.State.RESUMED);
            Waits.waitUntil("another list", () -> new Preferences(application).getOpenList() != WORK);
            assertEquals(garden, new Preferences(application).getOpenList());
        }
    }

    @Test
    public void theWidgetIsDrawnAgainAsTheAppOpens() {
        final int widget = home.add(HomeScreen.WIDE);
        home.setClock("2026-01-06T09:00");
        home.broadcast("android.intent.action.NOTHING");
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            home.letTheAppFinish();
            home.tap(widget, "Check In");
            assertSaved("2026-01-06T09:00");
        }
    }

    // Android does not start its service for widgets on some
    @Test
    @Config(sdk = {28, 36})
    public void onADeviceWithoutWidgets() {
        ((ShadowContextImpl) Shadow.extract(application.getBaseContext())).removeSystemService(Context.APPWIDGET_SERVICE);
        assertNull(AppWidgetManager.getInstance(application));
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            Waits.waitUntil("the button", () -> screen.checkInButton().isEnabled());
            screen.checkInButton().click();
            Waits.waitUntil("the check-in", () -> screen.rowCount() == 1);
        }
        assertFalse(Widgets.Companion.isOne(application, 1));
    }

    // In half of a split screen, both are there at once
    @Test
    public void theAppShowsAtOnceWhatTheWidgetSavesAndUndoes() {
        final int widget = home.add(HomeScreen.WIDE);
        home.setClock(ZonedDateTime.now());
        home.broadcast(Intent.ACTION_TIME_CHANGED);
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            Waits.waitUntil("the button", () -> screen.checkInButton().isEnabled());
            home.tap(widget, "Check In");
            Waits.waitUntil("the check-in", () -> screen.rowCount() == 1);
            home.tap(widget, "Undo");
            Waits.waitUntil("the undo", () -> screen.rowCount() == 0 && screen.checkInButton().isEnabled());
        }
    }

    @Test
    public void whatTheAppOfferedToUndoIsNotTheLastOneAnyMore() {
        final int widget = home.add(HomeScreen.WIDE);
        home.setClock(ZonedDateTime.now());
        home.broadcast(Intent.ACTION_TIME_CHANGED);
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            Waits.waitUntil("the button", () -> screen.checkInButton().isEnabled());
            screen.checkInButton().click();
            Waits.waitUntil("Undo", () -> screen.saidOfTheCheckIn() != null);
            home.setClock(home.now().plusMinutes(2));
            home.broadcast(Intent.ACTION_TIME_CHANGED);
            home.tap(widget, "Check Out");
            Waits.waitUntil("no Undo", () -> screen.saidOfTheCheckIn() == null);
            assertEquals(2, provider.getAllSaved().size());
        }
    }

    private List<Node> tabs() {
        return screen.allTagged(TestTags.LIST_TAB);
    }

    // ---- When it looks ----

    @Test
    public void afterARestart() {
        final int widget = home.add(HomeScreen.WIDE);
        home.tap(widget, "Check In");
        ResetCheckInContentProviderRule.reset();
        home.setClock("2026-01-05T12:00");
        home.broadcast(Intent.ACTION_BOOT_COMPLETED);
        assertShows(widget, "Today | 3h 30m | Checked in since 8:30 AM | Check Out");
    }

    @Test
    public void afterWhateverElseTakesTheAlarmAwayOrSetsAnotherTime() {
        final int widget = home.add(HomeScreen.WIDE);
        int day = 6;
        for (String action : List.of(Intent.ACTION_MY_PACKAGE_REPLACED, Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED,
                Intent.ACTION_LOCALE_CHANGED)) {
            final String time = "2026-01-0" + day++ + "T07:00";
            home.setClock(time);
            home.broadcast(action);
            // If it still were that of the day before, this would save nothing
            home.tap(widget, "Check In");
            assertEquals(action, List.of(at(time).toInstant()), provider.getAllSaved().stream().map(SavedCheckIn::getMoment).toList());
            home.tap(widget, "Undo");
        }
    }

    @Test
    public void onANewPhoneItKeepsItsListUnderItsNewNumber() {
        final long guitar = provider.addList("Guitar", "Work");
        new WidgetStore(application).setList(41, guitar);
        final int widget = home.bind(HomeScreen.WIDE);
        home.restored(41, widget);
        assertShows(widget, "Guitar · Today | 0h 00m | Not checked in today | Check In");
        assertNull(new WidgetStore(application).listOf(41));
        // Or the home screen asks the user to set it up
        assertTrue(AppWidgetManager.getInstance(application).getAppWidgetOptions(widget)
                .getBoolean(AppWidgetManager.OPTION_APPWIDGET_RESTORE_COMPLETED));
    }

    // The same as it was, and Android has to know that the app is done with it
    @Test
    public void aTapIsOverOnceItIsDone() {
        final int widget = home.add(HomeScreen.WIDE);
        home.tap(widget, "Check In");
        final Intent tap = shadowOf(application).getBroadcastIntents().stream()
                .filter(intent -> CheckInWidget.class.getName().equals(intent.getComponent() == null ? null : intent.getComponent().getClassName()))
                .reduce((first, last) -> last).orElseThrow();
        home.send(new CheckInWidget(), tap);
        // Or it would do nothing after the user has stopped the app in Android's settings
        assertTrue((tap.getFlags() & Intent.FLAG_INCLUDE_STOPPED_PACKAGES) != 0);
        assertSaved("2026-01-05T08:30");
    }

    @Test
    public void withNoWidgetThereIsNothing() {
        save(WORK, "2026-01-05T08:30");
        assertNull(home.alarm());
        assertFalse(home.isListening());
        final int widget = home.add(HomeScreen.WIDE);
        new WidgetStore(application).setList(widget, WORK);
        assertNotNull(home.alarm());
        assertTrue(home.isListening());

        home.remove(widget);
        assertNull(home.alarm());
        assertFalse(home.isListening());
        assertNull(new WidgetStore(application).listOf(widget));
    }

    // ---- ----

    private void assertShows(int widget, String texts) {
        assertEquals(texts, home.shows(widget));
    }

    private SavedCheckIn save(long list, String time) {
        home.setClock(time);
        final SavedCheckIn saved = provider.saveNew(list, home.now(), home.now()).getCheckIn();
        home.letTheAppFinish();
        return saved;
    }

    /** As the sheet of a day does. */
    private void change(Map<Long, Instant> seen, Map<Long, Instant> moved, Set<Long> deleted) {
        assertNotNull(provider.change(new CheckInChanges(WORK, seen, moved, deleted, List.of()), home.now()));
        home.letTheAppFinish();
    }

    private static ZonedDateTime at(String time) {
        return LocalDateTime.parse(time).atZone(ZoneId.systemDefault());
    }

    private void assertSaved(String... times) {
        final List<SavedCheckIn> saved = provider.getAllSaved();
        assertEquals(times.length, saved.size());
        for (int i = 0; i < times.length; i++) {
            assertEquals(at(times[i]).toInstant(), saved.get(times.length - 1 - i).getMoment());
        }
    }
}
