package com.harringa.mytime;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.res.Resources;

import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;

import com.harringa.mytime.repository.TimeList;
import com.harringa.mytime.testing.Node;
import com.harringa.mytime.testing.Screen;
import com.harringa.mytime.ui.TestTags;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/** The Help screen, on the oldest and the newest Android the app supports. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {26, 36})
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class HelpActivityTest {

    private final Application application = ApplicationProvider.getApplicationContext();

    @Rule
    public final Screen screen = new Screen();

    @Test
    public void saysWhatTheAppCanDoSectionBySection() {
        try (ActivityScenario<HelpActivity> scenario = ActivityScenario.launch(HelpActivity.class)) {
            assertEquals("Help", screen.tagged(TestTags.SCREEN_TITLE).text());
            scenario.onActivity(activity -> assertEquals("Help", activity.getTitle().toString()));

            final List<String> headings = new ArrayList<>();
            for (Node heading : screen.headings()) {
                headings.add(heading.text());
            }
            assertEquals(
                    List.of(
                            "Checking in and out",
                            "Another time",
                            "Changing a day",
                            "Separate lists",
                            "A backup, or a new phone"),
                    headings);
        }
    }

    // It sends the user to buttons and menu entries by the words that are on them. If one of
    // those changes, so must this.
    @Test
    public void namesTheButtonsAsTheyAreLabelled() {
        final Resources resources = application.getResources();
        try (ActivityScenario<HelpActivity> scenario = ActivityScenario.launch(HelpActivity.class)) {
            final StringBuilder help = new StringBuilder();
            for (Node paragraph : screen.allTagged(TestTags.HELP_PARAGRAPH)) {
                // A label with a space that does not break is still that label
                help.append(paragraph.text().replace('\u00a0', ' ')).append('\n');
            }
            for (int label : new int[] {
                    R.string.checkInButton, R.string.checkOutButton, R.string.dayButton, R.string.timeButton,
                    R.string.minuteBefore, R.string.minuteAfter, R.string.now, R.string.undoButton,
                    R.string.checkInInsteadButton,
                    R.string.checkOutInsteadButton,
                    R.string.missingCheckInText, R.string.addATimeButton, R.string.addABreakButton,
                    R.string.saveButton, R.string.exportTitle,
                    R.string.importTitle, R.string.totalsTitle, R.string.settingsTitle, R.string.leftHandedTitle,
                    R.string.newListTitle, R.string.editListTitle}) {
                final String text = resources.getString(label);
                assertTrue(text + " in " + help, help.toString().contains(text));
            }
        }
    }

    // Not the 8 hours that it is at first
    @Test
    public void saysWhatTheDailyTargetIsNow() {
        new Preferences(application).setTarget(TimeList.FIRST, Duration.ofMinutes(7 * 60 + 30));
        try (ActivityScenario<HelpActivity> scenario = ActivityScenario.launch(HelpActivity.class)) {
            assertTrue(screen.allTagged(TestTags.HELP_PARAGRAPH).get(2).text()
                    .contains("The target is 7 hours 30 minutes."));
        }
    }

    @Test
    public void saysThatTheOpenListHasNoTarget() {
        // The first one has
        new Preferences(application).setOpenList(2);
        try (ActivityScenario<HelpActivity> scenario = ActivityScenario.launch(HelpActivity.class)) {
            assertTrue(screen.allTagged(TestTags.HELP_PARAGRAPH).get(2).text().contains("There is none at the moment."));
        }
    }

    // A contentDescription on a text replaces the text for TalkBack
    @Test
    public void talkBackIsHandedEveryTextAsItIsShown() {
        try (ActivityScenario<HelpActivity> scenario = ActivityScenario.launch(HelpActivity.class)) {
            final List<Node> texts = screen.tagged(TestTags.HELP_CONTENT).texts();
            assertEquals(screen.headings().size() + screen.allTagged(TestTags.HELP_PARAGRAPH).size(), texts.size());
            for (Node text : texts) {
                final String shown = text.text();
                assertNull(shown, text.contentDescription());
                assertFalse(shown, text.isHiddenFromTalkBack());
                text.scrollIntoView();
                final AccessibilityNodeInfoCompat node = text.forTalkBack();
                assertNull(shown, node.getContentDescription());
                assertEquals(shown, node.getText().toString().replace('\u00a0', ' '));
                assertEquals(shown, text.isHeading(), node.isHeading());
            }
        }
    }

    @Test
    public void upGoesBackWithoutRestartingTheMainScreen() {
        try (ActivityScenario<HelpActivity> scenario = ActivityScenario.launch(HelpActivity.class)) {
            screen.icon("Navigate up").click();

            scenario.onActivity(activity -> assertTrue(activity.isFinishing()));
            assertNull(shadowOf(application).getNextStartedActivity());
        }
    }

    // Nothing in the text takes the focus, so the keys must scroll it from the arrow
    @Test
    @Config(qualifiers = "w360dp-h400dp")
    public void aKeyboardScrollsTheTextToItsEndAndBack() {
        screen.isUsedWithAKeyboard();
        try (ActivityScenario<HelpActivity> scenario = ActivityScenario.launch(HelpActivity.class)) {
            final Node content = screen.tagged(TestTags.HELP_CONTENT);
            final Node up = screen.icon("Navigate up");
            assertTrue(up.hasFocus());

            up.press("Down");
            final int step = content.scrolledBy();
            assertTrue("" + step, step > 0);
            up.press("PageDown");
            assertTrue(content.scrolledBy() + " and " + step, content.scrolledBy() > 3 * step);
            for (int i = 0; i < 20; i++) {
                up.press("PageDown");
            }
            final List<Node> paragraphs = screen.allTagged(TestTags.HELP_PARAGRAPH);
            assertFalse(paragraphs.get(paragraphs.size() - 1).isPartlyHidden());
            for (int i = 0; i < 20; i++) {
                up.press("PageUp");
            }
            assertEquals(0, content.scrolledBy());
            assertTrue(up.hasFocus());
        }
    }

    // Rotation, or any other configuration change
    @Test
    @Config(qualifiers = "w360dp-h400dp")
    public void keepsItsScrollPositionWhenRecreated() {
        try (ActivityScenario<HelpActivity> scenario = ActivityScenario.launch(HelpActivity.class)) {
            screen.tagged(TestTags.HELP_CONTENT).scrollDownBy(100);

            scenario.recreate();

            assertEquals(100, screen.tagged(TestTags.HELP_CONTENT).scrolledBy());
        }
    }
}
