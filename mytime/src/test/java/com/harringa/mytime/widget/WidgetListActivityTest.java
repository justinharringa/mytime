package com.harringa.mytime.widget;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.app.Application;
import android.appwidget.AppWidgetManager;
import android.content.Intent;
import android.os.Looper;

import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;

import com.harringa.mytime.repository.CheckInContentProvider;
import com.harringa.mytime.testing.HomeScreen;
import com.harringa.mytime.testing.ResetCheckInContentProviderRule;
import com.harringa.mytime.testing.Screen;
import com.harringa.mytime.testing.Waits;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.time.Duration;

/** The question which list a widget is for. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class WidgetListActivityTest {

    @Rule
    public final ResetCheckInContentProviderRule resetProvider = new ResetCheckInContentProviderRule();

    @Rule
    public final HomeScreen home = new HomeScreen();

    @Rule
    public final Screen screen = new Screen();

    private final Application application = ApplicationProvider.getApplicationContext();
    private CheckInContentProvider provider;
    private int widget;

    @Before
    public void openTheDatabase() {
        home.setClock("2026-01-05T08:30");
        provider = CheckInContentProvider.getInstance(application);
        widget = home.bind(HomeScreen.WIDE);
    }

    @Test
    public void withOneListThereIsNothingToAsk() {
        try (ActivityScenario<WidgetListActivity> scenario = ask(widget)) {
            assertEquals(Activity.RESULT_OK, scenario.getResult().getResultCode());
            assertEquals(widget, scenario.getResult().getResultData().getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, 0));
        }
        home.letTheAppFinish();
        assertEquals("Today | 0h 00m | Not checked in today | Check In", home.shows(widget));
        // It stays with that one
        provider.addList("Guitar", "Work");
        home.letTheAppFinish();
        assertEquals("Work · Today | 0h 00m | Not checked in today | Check In", home.shows(widget));
    }

    @Test
    public void withMoreTheUserPicksOne() {
        final long guitar = provider.addList("Guitar", "Work");
        try (ActivityScenario<WidgetListActivity> scenario = ask(widget)) {
            Waits.waitUntil("the question", () -> screen.shows("Which list?"));
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1));
            screen.button("Guitar").click();
            assertEquals(Activity.RESULT_OK, scenario.getResult().getResultCode());
        }
        home.letTheAppFinish();
        assertEquals(guitar, (long) new WidgetStore(application).listOf(widget));
        assertEquals("Guitar · Today | 0h 00m | Not checked in today | Check In", home.shows(widget));
    }

    // From the widget itself, whose list is gone
    @Test
    public void pickAListAsksForTheWidgetThatWasTapped() {
        provider.addList("Guitar", "Work");
        home.look();
        assertEquals("No list picked yet | Pick a list", home.shows(widget));
        final Intent asks = home.opens(home.button(widget, "Pick a list"));
        // Or one for another widget that was left open would be there again after this
        assertTrue((asks.getFlags() & Intent.FLAG_ACTIVITY_CLEAR_TASK) != 0);
        try (ActivityScenario<WidgetListActivity> scenario = ActivityScenario.launchActivityForResult(asks)) {
            Waits.waitUntil("the question", () -> screen.shows("Which list?"));
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1));
            screen.button("Guitar").click();
        }
        home.letTheAppFinish();
        assertEquals("Guitar · Today | 0h 00m | Not checked in today | Check In", home.shows(widget));
    }

    @Test
    public void whoLeavesGetsNoWidget() {
        provider.addList("Guitar", "Work");
        try (ActivityScenario<WidgetListActivity> scenario = ask(widget)) {
            Waits.waitUntil("the question", () -> screen.shows("Which list?"));
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1));
            screen.button("Cancel").click();
            assertEquals(Activity.RESULT_CANCELED, scenario.getResult().getResultCode());
        }
        assertNull(new WidgetStore(application).listOf(widget));
    }

    @Test
    public void oneThatIsNotOfTheAppIsNone() {
        try (ActivityScenario<WidgetListActivity> scenario = ask(widget + 7)) {
            assertEquals(Activity.RESULT_CANCELED, scenario.getResult().getResultCode());
        }
        assertNull(new WidgetStore(application).listOf(widget + 7));
    }

    // A new phone, with the backup of the old one
    @Test
    public void anotherNumberOnAnotherPhone() {
        final WidgetStore store = new WidgetStore(application);
        store.setList(1, 10);
        store.setList(2, 20);
        store.move(new int[] {1, 2, 3}, new int[] {2, 3, 4});
        assertNull(store.listOf(1));
        assertEquals(10, (long) store.listOf(2));
        assertEquals(20, (long) store.listOf(3));
        assertNull(store.listOf(4));
        store.forget(new int[] {2});
        assertNull(store.listOf(2));
    }

    private ActivityScenario<WidgetListActivity> ask(int widget) {
        return ActivityScenario.launchActivityForResult(new Intent(application, WidgetListActivity.class)
                .setAction(AppWidgetManager.ACTION_APPWIDGET_CONFIGURE)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widget));
    }
}
