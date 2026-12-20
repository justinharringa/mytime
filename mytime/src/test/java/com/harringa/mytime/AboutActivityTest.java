package com.harringa.mytime;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.ActionBar;
import android.app.Application;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.net.Uri;
import android.os.Looper;
import android.os.SystemClock;
import android.text.Spanned;
import android.text.style.URLSpan;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;

import com.harringa.mytime.licenses.OpenSourceLicenses;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/** Runs on the oldest and the newest Android the app supports (minSdk and targetSdk). */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {26, 36})
public class AboutActivityTest {

    private static final String REPOSITORY = "https://github.com/justinharringa/mytime";

    private final Application application = ApplicationProvider.getApplicationContext();

    private static String textOf(View parent, int id) {
        return ((TextView) parent.getRootView().findViewById(id)).getText().toString();
    }

    private static List<TextView> textViewsIn(View view) {
        List<TextView> found = new ArrayList<>();
        if (view instanceof TextView) {
            found.add((TextView) view);
        } else if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                found.addAll(textViewsIn(group.getChildAt(i)));
            }
        }
        return found;
    }

    private void assertOpenedTheRepositoryOnce() {
        Intent opened = shadowOf(application).getNextStartedActivity();
        assertNotNull("nothing was opened", opened);
        assertEquals(Intent.ACTION_VIEW, opened.getAction());
        assertEquals(Uri.parse(REPOSITORY), opened.getData());
        assertNull("opened twice", shadowOf(application).getNextStartedActivity());
    }

    /** What an accessibility service such as TalkBack gets for a view. */
    private static AccessibilityNodeInfoCompat nodeOf(View view) {
        AccessibilityNodeInfo node = view.createAccessibilityNodeInfo();
        assertNotNull(node);
        return AccessibilityNodeInfoCompat.wrap(node);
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
            scenario.onActivity(activity -> {
                View content = activity.findViewById(android.R.id.content);
                assertEquals("About", activity.getTitle().toString());
                assertEquals("My Time", textOf(content, R.id.aboutAppName));
                assertEquals("Version 9.8.7 (build 90807)", textOf(content, R.id.aboutVersion));
            });
        }
    }

    @Test
    public void namesTheAppsOwnLicense() {
        try (ActivityScenario<AboutActivity> scenario = ActivityScenario.launch(AboutActivity.class)) {
            scenario.onActivity(activity -> assertEquals("Licensed under the Apache License 2.0",
                    textOf(activity.findViewById(android.R.id.content), R.id.aboutAppLicense)));
        }
    }

    @Test
    public void sourceLinkOpensTheRepositoryOnAClick() {
        try (ActivityScenario<AboutActivity> scenario = ActivityScenario.launch(AboutActivity.class)) {
            scenario.onActivity(activity -> {
                TextView link = activity.findViewById(R.id.aboutSourceLink);
                assertEquals("Source code on GitHub", link.getText().toString());

                assertTrue(link.performClick());

                assertOpenedTheRepositoryOnce();
                // With a LinkMovementMethod as well as the click listener, a tap on the link
                // would reach both and open it twice. (Robolectric does not show that: its
                // text layout does not place the touch on the link.)
                assertNull(link.getMovementMethod());
            });
        }
    }

    // How Switch Access, Voice Access and TalkBack activate a view. A LinkMovementMethod alone
    // would leave this click without effect: it only answers a touch on the link.
    @Test
    public void sourceLinkOpensTheRepositoryOnAnAccessibilityClick() {
        try (ActivityScenario<AboutActivity> scenario = ActivityScenario.launch(AboutActivity.class)) {
            scenario.onActivity(activity -> {
                TextView link = activity.findViewById(R.id.aboutSourceLink);

                assertTrue(link.performAccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK, null));

                assertOpenedTheRepositoryOnce();
            });
        }
    }

    // A real touch, down and up, rather than a call to performClick()
    @Test
    public void sourceLinkOpensTheRepositoryOnATap() {
        try (ActivityScenario<AboutActivity> scenario = ActivityScenario.launch(AboutActivity.class)) {
            scenario.onActivity(activity -> {
                TextView link = activity.findViewById(R.id.aboutSourceLink);
                assertTrue("the link has no size: " + link.getWidth() + "x" + link.getHeight(),
                        link.getWidth() > 20 && link.getHeight() > 0);
                final float x = 10;
                final float y = link.getHeight() / 2f;
                final long now = SystemClock.uptimeMillis();

                MotionEvent down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, x, y, 0);
                MotionEvent up = MotionEvent.obtain(now, now + 50, MotionEvent.ACTION_UP, x, y, 0);
                assertTrue(link.dispatchTouchEvent(down));
                assertTrue(link.dispatchTouchEvent(up));
                down.recycle();
                up.recycle();
                // The view runs its click from the message queue
                shadowOf(Looper.getMainLooper()).idle();

                assertOpenedTheRepositoryOnce();
            });
        }
    }

    // TalkBack says "link" for text that carries a URLSpan
    @Test
    public void sourceLinkIsHandedToTalkBackAsAClickableLinkOverItsWholeText() {
        try (ActivityScenario<AboutActivity> scenario = ActivityScenario.launch(AboutActivity.class)) {
            scenario.onActivity(activity -> {
                TextView link = activity.findViewById(R.id.aboutSourceLink);
                AccessibilityNodeInfoCompat node = nodeOf(link);

                assertNull(node.getContentDescription());
                assertEquals("Source code on GitHub", node.getText().toString());
                Spanned spoken = (Spanned) node.getText();
                URLSpan[] spans = spoken.getSpans(0, spoken.length(), URLSpan.class);
                assertEquals(1, spans.length);
                assertEquals(REPOSITORY, spans[0].getURL());
                assertEquals(0, spoken.getSpanStart(spans[0]));
                assertEquals(spoken.length(), spoken.getSpanEnd(spans[0]));
                assertTrue(node.isClickable());
                // A long press would do nothing, so TalkBack should not offer one
                assertFalse(node.isLongClickable());
            });
        }
    }

    @Test
    public void sectionTitlesAreAccessibilityHeadingsAndNothingElseIs() {
        try (ActivityScenario<AboutActivity> scenario = ActivityScenario.launch(AboutActivity.class)) {
            scenario.onActivity(activity -> {
                List<String> headings = new ArrayList<>();
                for (TextView textView : textViewsIn(activity.findViewById(android.R.id.content))) {
                    if (nodeOf(textView).isHeading()) {
                        headings.add(textView.getText().toString());
                    }
                }

                assertEquals(List.of("My Time", "Open-source licenses", "Apache License 2.0"), headings);
            });
        }
    }

    // A contentDescription on a TextView replaces its text for TalkBack
    @Test
    public void talkBackIsHandedEveryTextAsItIsShown() {
        try (ActivityScenario<AboutActivity> scenario = ActivityScenario.launch(AboutActivity.class)) {
            scenario.onActivity(activity -> {
                List<TextView> textViews = textViewsIn(activity.findViewById(android.R.id.content));
                assertTrue("text views: " + textViews.size(), textViews.size() > 60);
                for (TextView textView : textViews) {
                    String shown = textView.getText().toString();
                    assertFalse(shown.trim().isEmpty());
                    assertNull(shown, textView.getContentDescription());
                    AccessibilityNodeInfoCompat node = nodeOf(textView);
                    assertNull(shown, node.getContentDescription());
                    assertEquals(shown, node.getText().toString());
                    assertTrue(shown, textView.isImportantForAccessibility());
                    assertEquals(shown, View.VISIBLE, textView.getVisibility());
                }
            });
        }
    }

    @Test
    public void listsEveryLibraryWithItsVersionCoordinatesAndLicense() {
        try (ActivityScenario<AboutActivity> scenario = ActivityScenario.launch(AboutActivity.class)) {
            scenario.onActivity(activity -> {
                List<String> shown = new ArrayList<>();
                for (TextView textView : textViewsIn(activity.findViewById(R.id.aboutComponents))) {
                    shown.add(textView.getText().toString());
                }

                List<String> expected = new ArrayList<>();
                List<OpenSourceLicenses.Component> components =
                        OpenSourceLicenses.Companion.load(activity).getComponents();
                for (OpenSourceLicenses.Component component : components) {
                    String title = component.getName() + " " + component.getVersion();
                    // A library whose name is its coordinates does not show them twice
                    expected.add(component.getName().equals(component.getCoordinates())
                            ? title + "\nApache License 2.0"
                            : title + "\n" + component.getCoordinates() + "\nApache License 2.0");
                }
                assertEquals(expected, shown);

                // Three known ones, spelled out: named by the library, named by its coordinates,
                // and brought in by another library
                AtomicInteger found = new AtomicInteger();
                for (String entry : shown) {
                    if (entry.matches("Activity [\\d.]+\nandroidx\\.activity:activity\nApache License 2\\.0")
                            || entry.matches("androidx\\.core:core-viewtree [\\d.]+\nApache License 2\\.0")
                            || entry.matches("Kotlin Stdlib [\\d.]+\norg\\.jetbrains\\.kotlin:kotlin-stdlib\n"
                                    + "Apache License 2\\.0")) {
                        found.incrementAndGet();
                    }
                }
                assertEquals(shown.toString(), 3, found.get());
            });
        }
    }

    // Apache-2.0 section 4(a): whoever gets the app gets a copy of the licence
    @Test
    public void showsTheFullTextOfTheLicenseUnderItsName() throws IOException {
        // Unit tests run in the module directory
        String licenseFile = new String(Files.readAllBytes(Paths.get("../LICENSE")), StandardCharsets.UTF_8);

        try (ActivityScenario<AboutActivity> scenario = ActivityScenario.launch(AboutActivity.class)) {
            scenario.onActivity(activity -> {
                List<TextView> texts = textViewsIn(activity.findViewById(R.id.aboutLicenseTexts));
                assertEquals("Apache License 2.0", texts.get(0).getText().toString());

                List<String> paragraphs = new ArrayList<>();
                for (TextView paragraph : texts.subList(1, texts.size())) {
                    paragraphs.add(paragraph.getText().toString());
                }
                assertEquals(licenseFile.trim().replaceAll("\\s+", " "), String.join(" ", paragraphs));
            });
        }
    }

    @Test
    public void upGoesBackWithoutRestartingTheMainScreen() {
        try (ActivityScenario<AboutActivity> scenario = ActivityScenario.launch(AboutActivity.class)) {
            scenario.onActivity(activity -> {
                assertTrue((activity.getActionBar().getDisplayOptions() & ActionBar.DISPLAY_HOME_AS_UP) != 0);

                assertTrue(shadowOf(activity).clickMenuItem(android.R.id.home));

                assertTrue(activity.isFinishing());
                assertNull(shadowOf(application).getNextStartedActivity());
            });
        }
    }

    // Rotation, or any other configuration change
    @Test
    public void keepsItsContentAndScrollPositionWhenRecreated() {
        try (ActivityScenario<AboutActivity> scenario = ActivityScenario.launch(AboutActivity.class)) {
            AtomicInteger textViews = new AtomicInteger();
            scenario.onActivity(activity -> {
                textViews.set(textViewsIn(activity.findViewById(android.R.id.content)).size());
                ScrollView scroll = activity.findViewById(R.id.aboutScroll);
                scroll.scrollTo(0, 400);
                assertEquals(400, scroll.getScrollY());
            });

            scenario.recreate();

            scenario.onActivity(activity -> {
                assertEquals(textViews.get(), textViewsIn(activity.findViewById(android.R.id.content)).size());
                assertEquals(400, ((ScrollView) activity.findViewById(R.id.aboutScroll)).getScrollY());
            });
        }
    }
}
