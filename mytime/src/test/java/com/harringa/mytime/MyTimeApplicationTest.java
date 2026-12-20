package com.harringa.mytime;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;

import androidx.lifecycle.Lifecycle;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
public class MyTimeApplicationTest {

    private final MyTimeApplication application = ApplicationProvider.getApplicationContext();

    @Test
    public void aNewSessionStartsWhenTheUserLeavesTheAppAndComesBack() {
        try (ActivityScenario<MyTimeMainActivity> main = ActivityScenario.launch(MyTimeMainActivity.class)) {
            final String session = application.getForegroundSession();

            // Stopped: the home screen, another app or a locked phone
            main.moveToState(Lifecycle.State.CREATED);
            main.moveToState(Lifecycle.State.RESUMED);

            final String nextSession = application.getForegroundSession();
            assertNotEquals(session, nextSession);

            main.moveToState(Lifecycle.State.CREATED);
            main.moveToState(Lifecycle.State.RESUMED);

            assertNotEquals(nextSession, application.getForegroundSession());
            assertNotEquals(session, application.getForegroundSession());
        }
    }

    @Test
    public void theSessionGoesOnWhileAScreenIsOnlyPaused() {
        try (ActivityScenario<MyTimeMainActivity> main = ActivityScenario.launch(MyTimeMainActivity.class)) {
            final String session = application.getForegroundSession();

            main.moveToState(Lifecycle.State.STARTED);
            main.moveToState(Lifecycle.State.RESUMED);

            assertEquals(session, application.getForegroundSession());
        }
    }

    // Rotation stops the screen and starts it again
    @Test
    public void theSessionGoesOnWhenAScreenIsRecreated() {
        try (ActivityScenario<MyTimeMainActivity> main = ActivityScenario.launch(MyTimeMainActivity.class)) {
            final String session = application.getForegroundSession();

            main.recreate();

            assertEquals(session, application.getForegroundSession());
        }
    }

    @Test
    public void theSessionGoesOnFromOneScreenOfTheAppToAnotherAndBack() {
        try (ActivityScenario<MyTimeMainActivity> main = ActivityScenario.launch(MyTimeMainActivity.class)) {
            final String session = application.getForegroundSession();

            try (ActivityScenario<AboutActivity> about = ActivityScenario.launch(AboutActivity.class)) {
                main.moveToState(Lifecycle.State.CREATED);
                assertEquals(session, application.getForegroundSession());
                main.moveToState(Lifecycle.State.RESUMED);
            }

            assertEquals(session, application.getForegroundSession());
        }
    }

    @Test
    public void aNewSessionStartsWhenTheUserLeavesTheAppFromAnotherScreen() {
        try (ActivityScenario<MyTimeMainActivity> main = ActivityScenario.launch(MyTimeMainActivity.class);
                ActivityScenario<AboutActivity> about = ActivityScenario.launch(AboutActivity.class)) {
            final String session = application.getForegroundSession();
            main.moveToState(Lifecycle.State.CREATED);

            about.moveToState(Lifecycle.State.CREATED);
            about.moveToState(Lifecycle.State.RESUMED);

            assertNotEquals(session, application.getForegroundSession());
        }
    }

    // The session only says "the same stay in the app" within one process
    @Test
    public void everyProcessStartsWithASessionOfItsOwn() {
        assertNotEquals(new MyTimeApplication().getForegroundSession(), application.getForegroundSession());
    }
}
