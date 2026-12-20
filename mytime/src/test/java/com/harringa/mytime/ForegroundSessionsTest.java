package com.harringa.mytime;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertSame;

import android.app.Application;

import androidx.lifecycle.Lifecycle;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
public class ForegroundSessionsTest {

    private final Application application = ApplicationProvider.getApplicationContext();

    /** The session as the main screen, which asked for the sessions when it was created, sees it. */
    private String session() {
        return ForegroundSessions.Companion.of(application).getCurrent();
    }

    @Test
    public void aNewSessionStartsWhenTheUserLeavesTheAppAndComesBack() {
        try (ActivityScenario<MyTimeMainActivity> main = ActivityScenario.launch(MyTimeMainActivity.class)) {
            final String session = session();

            // Stopped: the home screen, another app or a locked phone
            main.moveToState(Lifecycle.State.CREATED);
            main.moveToState(Lifecycle.State.RESUMED);

            final String nextSession = session();
            assertNotEquals(session, nextSession);

            main.moveToState(Lifecycle.State.CREATED);
            main.moveToState(Lifecycle.State.RESUMED);

            assertNotEquals(nextSession, session());
            assertNotEquals(session, session());
        }
    }

    @Test
    public void theSessionGoesOnWhileAScreenIsOnlyPaused() {
        try (ActivityScenario<MyTimeMainActivity> main = ActivityScenario.launch(MyTimeMainActivity.class)) {
            final String session = session();

            main.moveToState(Lifecycle.State.STARTED);
            main.moveToState(Lifecycle.State.RESUMED);

            assertEquals(session, session());
        }
    }

    // Rotation stops the screen and starts it again
    @Test
    public void theSessionGoesOnWhenAScreenIsRecreated() {
        try (ActivityScenario<MyTimeMainActivity> main = ActivityScenario.launch(MyTimeMainActivity.class)) {
            final String session = session();

            main.recreate();

            assertEquals(session, session());
        }
    }

    @Test
    public void theSessionGoesOnFromOneScreenOfTheAppToAnotherAndBack() {
        try (ActivityScenario<MyTimeMainActivity> main = ActivityScenario.launch(MyTimeMainActivity.class)) {
            final String session = session();

            try (ActivityScenario<AboutActivity> about = ActivityScenario.launch(AboutActivity.class)) {
                main.moveToState(Lifecycle.State.CREATED);
                assertEquals(session, session());
                main.moveToState(Lifecycle.State.RESUMED);
            }

            assertEquals(session, session());
        }
    }

    @Test
    public void aNewSessionStartsWhenTheUserLeavesTheAppFromAnotherScreen() {
        try (ActivityScenario<MyTimeMainActivity> main = ActivityScenario.launch(MyTimeMainActivity.class);
                ActivityScenario<AboutActivity> about = ActivityScenario.launch(AboutActivity.class)) {
            final String session = session();
            main.moveToState(Lifecycle.State.CREATED);

            about.moveToState(Lifecycle.State.CREATED);
            about.moveToState(Lifecycle.State.RESUMED);

            assertNotEquals(session, session());
        }
    }

    // After the process was killed with About in front, Android brings About back first, and
    // the main screen only when the user goes back to it: About started before anyone watched
    @Test
    public void aScreenThatStartedUnwatchedDoesNotEndTheSessionWhenItStops() {
        try (ActivityScenario<AboutActivity> about = ActivityScenario.launch(AboutActivity.class);
                ActivityScenario<MyTimeMainActivity> main = ActivityScenario.launch(MyTimeMainActivity.class)) {
            final String session = session();

            about.moveToState(Lifecycle.State.CREATED);
            about.moveToState(Lifecycle.State.RESUMED);

            assertEquals(session, session());
        }
    }

    @Test
    public void oneApplicationHasOneSetOfSessions() {
        assertSame(ForegroundSessions.Companion.of(application), ForegroundSessions.Companion.of(application));
    }

    // The session only says "the same stay in the app" within one process, which is one
    // Application: a pick saved by a process that was killed must not match
    @Test
    public void everyProcessStartsWithASessionOfItsOwn() {
        final String session = session();

        assertNotEquals(session, ForegroundSessions.Companion.of(new Application()).getCurrent());
    }
}
