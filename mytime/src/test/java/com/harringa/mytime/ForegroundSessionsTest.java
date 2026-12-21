package com.harringa.mytime;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.app.Application;

import androidx.lifecycle.Lifecycle;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.shadows.ShadowSystemClock;

import java.time.Duration;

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

    // The system's file picker is another app's screen. It covers this app's, and brings the
    // user back with a file: they have not left.
    @Test
    public void theSessionGoesOnThroughAScreenOutsideTheAppThatReturnsAResult() {
        try (ActivityScenario<MyTimeMainActivity> main = ActivityScenario.launch(MyTimeMainActivity.class)) {
            final String session = session();

            ForegroundSessions.Companion.of(application).leavingForAResult();
            main.moveToState(Lifecycle.State.CREATED);
            // Most of the time there is. Not all of it: stopping and starting take some too.
            ShadowSystemClock.advanceBy(
                    Duration.ofMillis(ForegroundSessions.RESULT_WAIT_MILLIS).minusSeconds(10));
            main.moveToState(Lifecycle.State.RESUMED);

            assertEquals(session, session());
        }
    }

    // The user can leave from that screen too, and nothing tells the app. The next day, the
    // screen is still there when they open the app.
    @Test
    public void aNewSessionStartsWhenTheResultTakesLongerThanChoosingAFileDoes() {
        try (ActivityScenario<MyTimeMainActivity> main = ActivityScenario.launch(MyTimeMainActivity.class)) {
            final String session = session();

            ForegroundSessions.Companion.of(application).leavingForAResult();
            main.moveToState(Lifecycle.State.CREATED);
            ShadowSystemClock.advanceBy(Duration.ofMillis(ForegroundSessions.RESULT_WAIT_MILLIS + 1));
            main.moveToState(Lifecycle.State.RESUMED);

            assertNotEquals(session, session());
        }
    }

    // After a rotation with the picker open, the system may recreate the screen underneath
    // at once: it starts it, resumes it, and stops it again. The user is still at the picker.
    @Test
    public void theSessionGoesOnWhenTheScreenIsStartedAndStoppedAgainBeforeTheResult() {
        try (ActivityScenario<MyTimeMainActivity> main = ActivityScenario.launch(MyTimeMainActivity.class)) {
            final String session = session();

            ForegroundSessions.Companion.of(application).leavingForAResult();
            main.moveToState(Lifecycle.State.CREATED);
            main.moveToState(Lifecycle.State.RESUMED);
            main.moveToState(Lifecycle.State.CREATED);
            main.moveToState(Lifecycle.State.RESUMED);

            assertEquals(session, session());
        }
    }

    // The user leaves from the file picker for the home screen, and opens the app in a way that
    // starts it anew. No result will come, and leaving that screen is leaving.
    @Test
    public void aNewSessionStartsWhenTheAppIsOpenedAnewInsteadOfComingBackWithAResult() {
        try (ActivityScenario<MyTimeMainActivity> waiting = ActivityScenario.launch(MyTimeMainActivity.class)) {
            final String session = session();
            ForegroundSessions.Companion.of(application).leavingForAResult();
            waiting.moveToState(Lifecycle.State.CREATED);

            try (ActivityScenario<MyTimeMainActivity> anew = ActivityScenario.launch(MyTimeMainActivity.class)) {
                final String sessionAnew = session();
                assertNotEquals(session, sessionAnew);

                anew.moveToState(Lifecycle.State.CREATED);
                anew.moveToState(Lifecycle.State.RESUMED);

                assertNotEquals(sessionAnew, session());
            }
        }
    }

    @Test
    public void thereIsTimeToChooseAFileButNotAnHour() {
        assertTrue(ForegroundSessions.RESULT_WAIT_MILLIS >= Duration.ofMinutes(5).toMillis());
        assertTrue(ForegroundSessions.RESULT_WAIT_MILLIS < Duration.ofHours(1).toMillis());
    }

    // Once the user is back, leaving is leaving again
    @Test
    public void aNewSessionStartsWhenTheUserLeavesTheAppAfterComingBackWithAResult() {
        try (ActivityScenario<MyTimeMainActivity> main = ActivityScenario.launch(MyTimeMainActivity.class)) {
            ForegroundSessions.Companion.of(application).leavingForAResult();
            main.moveToState(Lifecycle.State.CREATED);
            main.moveToState(Lifecycle.State.RESUMED);
            ForegroundSessions.Companion.of(application).backWithAResult();
            final String session = session();

            main.moveToState(Lifecycle.State.CREATED);
            main.moveToState(Lifecycle.State.RESUMED);

            assertNotEquals(session, session());
        }
    }

    // On a tablet the picker is a window over the app, which is only paused under it
    @Test
    public void aNewSessionStartsWhenTheUserLeavesTheAppAfterAResultThatDidNotStopIt() {
        try (ActivityScenario<MyTimeMainActivity> main = ActivityScenario.launch(MyTimeMainActivity.class)) {
            final String session = session();
            ForegroundSessions.Companion.of(application).leavingForAResult();
            main.moveToState(Lifecycle.State.STARTED);
            ForegroundSessions.Companion.of(application).backWithAResult();
            main.moveToState(Lifecycle.State.RESUMED);
            assertEquals(session, session());

            main.moveToState(Lifecycle.State.CREATED);
            main.moveToState(Lifecycle.State.RESUMED);

            assertNotEquals(session, session());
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
