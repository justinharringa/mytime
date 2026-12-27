package com.harringa.mytime;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.net.Uri;
import android.text.Spanned;
import android.text.style.URLSpan;

import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;

import com.harringa.mytime.licenses.OpenSourceLicenses;
import com.harringa.mytime.testing.Link;
import com.harringa.mytime.testing.Node;
import com.harringa.mytime.testing.Screen;
import com.harringa.mytime.testing.Themes;
import com.harringa.mytime.ui.TestTags;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

/**
 * Runs on the oldest and the newest Android the app supports (minSdk and targetSdk), and with
 * Android's own text layout: the link is where its text is drawn.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {26, 36})
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class AboutActivityTest {

    private static final String REPOSITORY = "https://github.com/justinharringa/mytime";

    private final Application application = ApplicationProvider.getApplicationContext();

    @Rule
    public final Screen screen = new Screen();

    private void assertOpenedTheRepositoryOnce() {
        Intent opened = shadowOf(application).getNextStartedActivity();
        assertNotNull("nothing was opened", opened);
        assertEquals(Intent.ACTION_VIEW, opened.getAction());
        assertEquals(Uri.parse(REPOSITORY), opened.getData());
        assertNull("opened twice", shadowOf(application).getNextStartedActivity());
    }

    @Test
    @SuppressWarnings("deprecation") // PackageInfo.versionCode: its replacement needs API 28
    public void showsTheAppNameAndTheInstalledVersion() {
        // What the system knows about the installed app, not a build-time constant
        PackageInfo installed = shadowOf(application.getPackageManager())
                .getInternalMutablePackageInfo(application.getPackageName());
        installed.versionName = "9.8.7";
        installed.versionCode = 90807;

        try (ActivityScenario<AboutActivity> scenario = ActivityScenario.launch(AboutActivity.class)) {
            // The top bar's title, which is also what the system calls the screen
            assertEquals("About", screen.tagged(TestTags.SCREEN_TITLE).text());
            scenario.onActivity(activity -> assertEquals("About", activity.getTitle().toString()));
            assertEquals("My Time", screen.tagged(TestTags.ABOUT_APP_NAME).text());
            assertEquals("Version 9.8.7 (build 90807)", screen.tagged(TestTags.ABOUT_VERSION).text());
        }
    }

    @Test
    public void namesTheAppsOwnLicense() {
        try (ActivityScenario<AboutActivity> scenario = ActivityScenario.launch(AboutActivity.class)) {
            assertEquals(
                    "Licensed under the Apache License 2.0", screen.tagged(TestTags.ABOUT_APP_LICENSE).text());
        }
    }

    @Test
    public void sourceLinkOpensTheRepositoryOnATapOnItsText() {
        try (ActivityScenario<AboutActivity> scenario = ActivityScenario.launch(AboutActivity.class)) {
            final Node text = screen.tagged(TestTags.ABOUT_SOURCE_LINK);
            assertEquals("Source code on GitHub", text.text());
            final Link link = text.link();
            assertEquals(REPOSITORY, link.getUrl());

            // On the first letters, in the middle of the line
            final int[] bounds = text.bounds();
            text.clickAt(10, (bounds[3] - bounds[1]) / 2f);

            // The tap is on the link, and in the 48dp around it that open it too. Only one of
            // them may answer.
            final int[] linkBounds = link.getNode().bounds();
            assertTrue(linkBounds[0] <= bounds[0] + 10 && bounds[0] + 10 < linkBounds[2]);
            assertTrue(linkBounds[1] <= (bounds[1] + bounds[3]) / 2 && (bounds[1] + bounds[3]) / 2 < linkBounds[3]);
            assertOpenedTheRepositoryOnce();
        }
    }

    // The text is one line in a place 48dp high, which is easier to hit than the line
    @Test
    public void sourceLinkOpensTheRepositoryOnATapJustAboveItsText() {
        try (ActivityScenario<AboutActivity> scenario = ActivityScenario.launch(AboutActivity.class)) {
            final Node text = screen.tagged(TestTags.ABOUT_SOURCE_LINK);
            final int[] bounds = text.bounds();
            final int[] linkBounds = text.link().getNode().bounds();
            assertTrue("48dp: " + (bounds[3] - bounds[1]), bounds[3] - bounds[1] >= 48 * density());
            assertTrue("the line fills the place", linkBounds[1] - bounds[1] > 4);

            text.clickAt(10, 2);

            assertOpenedTheRepositoryOnce();
        }
    }

    // How Switch Access, Voice Access and TalkBack's double tap activate it: not by a touch,
    // and not on the link in the text, which Compose only hands them as a span
    @Test
    public void sourceLinkOpensTheRepositoryOnAnAccessibilityClick() {
        try (ActivityScenario<AboutActivity> scenario = ActivityScenario.launch(AboutActivity.class)) {
            final Node text = screen.tagged(TestTags.ABOUT_SOURCE_LINK);
            assertTrue(text.forTalkBack().isClickable());

            text.accessibilityClick();

            assertOpenedTheRepositoryOnce();
        }
    }

    // A phone without a browser has nothing to open the link with
    @Test
    public void sourceLinkDoesNothingWhenNoAppCanOpenIt() {
        shadowOf(application).checkActivities(true);
        try (ActivityScenario<AboutActivity> scenario = ActivityScenario.launch(AboutActivity.class)) {
            final Node text = screen.tagged(TestTags.ABOUT_SOURCE_LINK);
            final int[] bounds = text.bounds();

            text.clickAt(10, (bounds[3] - bounds[1]) / 2f);
            text.clickAt(10, 2);
            text.accessibilityClick();

            assertNull(shadowOf(application).getNextStartedActivity());
            assertEquals("Source code on GitHub", screen.tagged(TestTags.ABOUT_SOURCE_LINK).text());
        }
    }

    // TalkBack says "link" for text that carries a URLSpan
    @Test
    public void sourceLinkIsHandedToTalkBackAsALinkOverItsWholeText() {
        try (ActivityScenario<AboutActivity> scenario = ActivityScenario.launch(AboutActivity.class)) {
            final Node text = screen.tagged(TestTags.ABOUT_SOURCE_LINK);
            final AccessibilityNodeInfoCompat node = text.forTalkBack();

            assertNull(node.getContentDescription());
            assertEquals("Source code on GitHub", node.getText().toString());
            Spanned spoken = (Spanned) node.getText();
            URLSpan[] spans = spoken.getSpans(0, spoken.length(), URLSpan.class);
            assertEquals(1, spans.length);
            assertEquals(REPOSITORY, spans[0].getURL());
            assertEquals(0, spoken.getSpanStart(spans[0]));
            assertEquals(spoken.length(), spoken.getSpanEnd(spans[0]));
            // A long press would do nothing, so TalkBack should not offer one
            assertFalse(node.isLongClickable());
            assertFalse(text.link().getNode().canBeLongClicked());
        }
    }

    @Test
    public void sectionTitlesAreAccessibilityHeadingsAndNothingElseIs() {
        try (ActivityScenario<AboutActivity> scenario = ActivityScenario.launch(AboutActivity.class)) {
            List<String> headings = new ArrayList<>();
            for (Node text : screen.tagged(TestTags.ABOUT_CONTENT).texts()) {
                if (text.isHeading()) {
                    text.scrollIntoView();
                    assertTrue(text.text(), text.forTalkBack().isHeading());
                    headings.add(text.text());
                }
            }

            assertEquals(List.of("My Time", "Open-source licenses", "Apache License 2.0"), headings);
            // Nothing that is not a text is one, either
            assertEquals(3, screen.headings().size());
        }
    }

    // A contentDescription on a text replaces the text for TalkBack
    @Test
    public void talkBackIsHandedEveryTextAsItIsShown() {
        try (ActivityScenario<AboutActivity> scenario = ActivityScenario.launch(AboutActivity.class)) {
            List<Node> texts = screen.tagged(TestTags.ABOUT_CONTENT).texts();
            assertTrue("texts: " + texts.size(), texts.size() > 60);
            for (Node text : texts) {
                String shown = text.text();
                assertFalse(shown.trim().isEmpty());
                assertNull(shown, text.contentDescription());
                assertFalse(shown, text.isHiddenFromTalkBack());
                text.scrollIntoView();
                AccessibilityNodeInfoCompat node = text.forTalkBack();
                assertNull(shown, node.getContentDescription());
                assertEquals(shown, node.getText().toString());
                assertTrue(shown, node.isImportantForAccessibility());
            }
        }
    }

    @Test
    public void listsEveryLibraryWithItsVersionCoordinatesAndLicense() {
        try (ActivityScenario<AboutActivity> scenario = ActivityScenario.launch(AboutActivity.class)) {
            List<String> shown = new ArrayList<>();
            for (Node component : screen.allTagged(TestTags.ABOUT_COMPONENT)) {
                shown.add(component.text());
            }

            List<String> expected = new ArrayList<>();
            for (OpenSourceLicenses.Component component : OpenSourceLicenses.Companion.load(application).getComponents()) {
                // Code that a library carries inside it has no version of its own
                String title = component.getVersion().isEmpty()
                        ? component.getName()
                        : component.getName() + " " + component.getVersion();
                // A library whose name is its coordinates does not show them twice
                expected.add(component.getName().equals(component.getCoordinates())
                        ? title + "\nApache License 2.0"
                        : title + "\n" + component.getCoordinates() + "\nApache License 2.0");
            }
            assertEquals(expected, shown);

            // Four known ones, spelled out: named by the library, named by its coordinates,
            // brought in by another library, and carried inside another library
            int found = 0;
            for (String entry : shown) {
                if (entry.matches("Activity Compose [\\d.]+\nandroidx\\.activity:activity-compose\nApache License 2\\.0")
                        || entry.matches("androidx\\.core:core-viewtree [\\d.]+\nApache License 2\\.0")
                        || entry.matches("Kotlin Stdlib [\\d.]+\norg\\.jetbrains\\.kotlin:kotlin-stdlib\n"
                                + "Apache License 2\\.0")
                        || entry.equals("FlatBuffers (bundled in androidx.emoji2)\n"
                                + "com.google.flatbuffers:flatbuffers-java\nApache License 2.0")) {
                    found++;
                }
            }
            assertEquals(shown.toString(), 4, found);
        }
    }

    // Apache-2.0 section 4(a): whoever gets the app gets a copy of the licence
    @Test
    public void showsTheFullTextOfTheLicenseUnderItsName() throws IOException {
        // Unit tests run in the module directory
        String licenseFile = new String(Files.readAllBytes(Paths.get("../LICENSE")), StandardCharsets.UTF_8);

        try (ActivityScenario<AboutActivity> scenario = ActivityScenario.launch(AboutActivity.class)) {
            assertEquals(1, screen.allTagged(TestTags.ABOUT_LICENSE_NAME).size());
            assertEquals("Apache License 2.0", screen.tagged(TestTags.ABOUT_LICENSE_NAME).text());

            // Under the name: all of it, and after everything else on the screen
            List<Node> texts = screen.tagged(TestTags.ABOUT_CONTENT).texts();
            int name = -1;
            for (int i = 0; i < texts.size(); i++) {
                if (texts.get(i).isHeading() && texts.get(i).text().equals("Apache License 2.0")) {
                    name = i;
                }
            }
            List<String> paragraphs = new ArrayList<>();
            for (Node paragraph : texts.subList(name + 1, texts.size())) {
                paragraphs.add(paragraph.text());
            }
            assertEquals(licenseFile.trim().replaceAll("\\s+", " "), String.join(" ", paragraphs));
            assertEquals(paragraphs.size(), screen.allTagged(TestTags.ABOUT_LICENSE_PARAGRAPH).size());
        }
    }

    @Test
    public void upGoesBackWithoutRestartingTheMainScreen() {
        try (ActivityScenario<AboutActivity> scenario = ActivityScenario.launch(AboutActivity.class)) {
            // The arrow has no text: this is what TalkBack calls it
            final Node up = screen.icon("Navigate up");

            up.click();

            scenario.onActivity(activity -> assertTrue(activity.isFinishing()));
            assertNull(shadowOf(application).getNextStartedActivity());
        }
    }

    // With a keyboard, the text is reached from the link, the one thing in it that takes the
    // focus: the arrow keys scroll it a step, and Page Up and Page Down a screenful, as they
    // did in the old screen
    @Test
    public void theTextIsScrolledWithAKeyboardOnceTheLinkHasTheFocus() {
        screen.isUsedWithAKeyboard();
        try (ActivityScenario<AboutActivity> scenario = ActivityScenario.launch(AboutActivity.class)) {
            final Node content = screen.tagged(TestTags.ABOUT_CONTENT);
            final Node link = screen.tagged(TestTags.ABOUT_SOURCE_LINK).link().getNode();
            assertTrue(screen.icon("Navigate up").hasFocus());
            content.press("Tab");
            assertTrue(link.hasFocus());
            assertEquals(0, content.scrolledBy());

            content.press("Down");
            final int step = content.scrolledBy();
            assertTrue("" + step, step > 0);
            content.press("Down");
            assertEquals(2 * step, content.scrolledBy());

            content.press("PageDown");
            final int page = content.scrolledBy() - 2 * step;
            assertTrue(page + " and " + step, page > 2 * step);
            content.press("PageUp");
            assertEquals(2 * step, content.scrolledBy());

            content.press("Up");
            content.press("Up");
            assertEquals(0, content.scrolledBy());
            assertTrue(link.hasFocus());
        }
    }

    // Down from the arrow goes to the link, and does not scroll past it
    @Test
    public void theArrowKeysGetToTheLink() {
        screen.isUsedWithAKeyboard();
        try (ActivityScenario<AboutActivity> scenario = ActivityScenario.launch(AboutActivity.class)) {
            final Node up = screen.icon("Navigate up");
            assertTrue(up.hasFocus());
            up.press("Down");
            assertTrue(screen.tagged(TestTags.ABOUT_SOURCE_LINK).link().getNode().hasFocus());
            assertEquals(0, screen.tagged(TestTags.ABOUT_CONTENT).scrolledBy());
        }
    }

    // Tab stops at the link once, and the link shows that it has the focus
    @Test
    public void theLinkIsOneStopForAKeyboardAndShowsItsFocus() {
        screen.isUsedWithAKeyboard();
        final int marked = Themes.ofTheApp(screen).getRoles().get("primaryContainer");
        try (ActivityScenario<AboutActivity> scenario = ActivityScenario.launch(AboutActivity.class)) {
            final Node content = screen.tagged(TestTags.ABOUT_CONTENT);
            final Node text = screen.tagged(TestTags.ABOUT_SOURCE_LINK);
            assertTrue(screen.icon("Navigate up").hasFocus());
            assertFalse(text.hasPixelOf(marked));

            content.press("Tab");

            assertTrue(text.link().getNode().hasFocus());
            assertTrue(text.hasPixelOf(marked));

            content.press("Tab");

            assertTrue(screen.icon("Navigate up").hasFocus());
            assertFalse(text.hasPixelOf(marked));
        }
    }

    // Rotation, or any other configuration change
    @Test
    public void keepsItsContentAndScrollPositionWhenRecreated() {
        try (ActivityScenario<AboutActivity> scenario = ActivityScenario.launch(AboutActivity.class)) {
            final int texts = screen.texts().size();
            screen.tagged(TestTags.ABOUT_CONTENT).scrollDownBy(400);
            assertEquals(400, screen.tagged(TestTags.ABOUT_CONTENT).scrolledBy());

            scenario.recreate();

            assertEquals(texts, screen.texts().size());
            assertEquals(400, screen.tagged(TestTags.ABOUT_CONTENT).scrolledBy());
        }
    }

    private float density() {
        return application.getResources().getDisplayMetrics().density;
    }
}
