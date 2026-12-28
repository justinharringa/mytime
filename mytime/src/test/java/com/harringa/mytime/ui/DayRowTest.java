package com.harringa.mytime.ui;

import java.time.format.DateTimeFormatter;
import java.util.Locale;
import static com.harringa.mytime.testing.Waits.waitUntil;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;

import com.harringa.mytime.MyTimeMainActivity;
import com.harringa.mytime.repository.CheckInContentProvider;
import com.harringa.mytime.testing.CheckIns;
import com.harringa.mytime.testing.Node;
import com.harringa.mytime.testing.ResetCheckInContentProviderRule;
import com.harringa.mytime.testing.Screen;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * A day's row on the main screen, on the oldest and the newest Android the app supports: what
 * it shows, and what TalkBack is given for it.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {26, 36})
public class DayRowTest {

    private static final LocalDate PAST_DAY = LocalDate.of(2026, 1, 5);

    @Rule
    public final ResetCheckInContentProviderRule resetProvider = new ResetCheckInContentProviderRule();

    @Rule
    public final Screen screen = new Screen();

    // Saved out of order. Two days, the newer one first in the list.
    @Before
    public void saveTwoDays() {
        CheckInContentProvider provider =
                CheckInContentProvider.getInstance(ApplicationProvider.getApplicationContext());
        assertTrue(CheckIns.save(provider, PAST_DAY.atTime(17, 30)));
        assertTrue(CheckIns.save(provider, PAST_DAY.atTime(9, 0)));
        assertTrue(CheckIns.save(provider, PAST_DAY.plusDays(1).atTime(10, 0)));
    }

    @Test
    public void showsTheDayItsTotalAndItsTimes() {
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            final List<Node> rows = waitForRows(2);

            assertEquals(List.of(shown(PAST_DAY.plusDays(1)), "Missing a time", "10:00 AM"), textsOf(rows.get(0)));
            assertEquals(List.of(shown(PAST_DAY), "8h 30m", "9:00 AM – 5:30 PM"), textsOf(rows.get(1)));
            // The date is above the times, and the total is at the end of the date's line
            final int[] date = rows.get(1).tagged(TestTags.DAY_DATE).get(0).bounds();
            final int[] total = rows.get(1).tagged(TestTags.DAY_TOTAL).get(0).bounds();
            final int[] times = rows.get(1).tagged(TestTags.DAY_TIMES).get(0).bounds();
            assertTrue(total[0] >= date[2]);
            assertTrue(times[1] >= date[3] && times[1] >= total[3]);
        }
    }

    // The three texts do not read aloud well one by one ("Mon, Jan 5", "8h 30m", "9:00 AM – 5:30 PM")
    @Test
    public void talkBackReadsTheRowAsOneSentenceAndNotItsTexts() {
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            final List<Node> rows = waitForRows(2);
            final Node row = rows.get(1);

            assertEquals(
                    "Monday, January 5, 2026. Total 8 hours 30 minutes. Times: 9:00 AM, 5:30 PM",
                    row.contentDescription());
            assertTrue(row.isReadAsOne());
            assertEquals(
                    "Tuesday, January 6, 2026. Missing a time. Times: 10:00 AM",
                    rows.get(0).contentDescription());
            for (String part : List.of(
                    TestTags.DAY_DATE, TestTags.DAY_TOTAL, TestTags.DAY_TIMES, TestTags.TARGET_REACHED)) {
                final List<Node> parts = row.tagged(part);
                assertEquals(part, 1, parts.size());
                assertTrue(part, parts.get(0).isHiddenFromTalkBack());
                assertNull(part, parts.get(0).contentDescription());
            }

            // As an accessibility service gets it: one thing to stop at. In it, the sentence
            // is all there is to read: the row's own parts are marked as not for the user.
            final AccessibilityNodeInfoCompat forTalkBack = row.forTalkBack();
            assertTrue(forTalkBack.isScreenReaderFocusable());
            assertNull(forTalkBack.getText());
            final List<String> read = new ArrayList<>();
            final List<String> passedOver = new ArrayList<>();
            for (AccessibilityNodeInfoCompat part : row.insideForTalkBack()) {
                assertFalse(part.isScreenReaderFocusable());
                if (part.isVisibleToUser() && part.isImportantForAccessibility()) {
                    assertNull(part.getText());
                    read.add(part.getContentDescription().toString());
                } else {
                    assertFalse(part.isVisibleToUser());
                    assertFalse(part.isImportantForAccessibility());
                    assertNull(part.getContentDescription());
                    passedOver.add(String.valueOf(part.getText())
                            .replaceAll("[\u00a0\u202f]", " ").replace("\u2060", ""));
                }
            }
            assertEquals(List.of(row.contentDescription()), read);
            // The check mark has no text
            assertEquals(List.of(shown(PAST_DAY), "8h 30m", "null", "9:00 AM – 5:30 PM"), passedOver);
            // It takes the tap itself, which opens the day's sheet
            assertTrue(forTalkBack.isClickable());
            assertTrue(row.canBeClicked());
            assertFalse(forTalkBack.isLongClickable());
        }
    }

    // TalkBack says what the list is when it gets there, and how many rows it has
    @Test
    public void theListIsNamedForTalkBack() {
        try (ActivityScenario<MyTimeMainActivity> scenario = ActivityScenario.launch(MyTimeMainActivity.class)) {
            waitForRows(2);
            final Node list = screen.tagged(TestTags.CHECK_IN_LIST);

            assertEquals("List of check-in times grouped by date", list.contentDescription());
            final AccessibilityNodeInfoCompat forTalkBack = list.forTalkBack();
            assertEquals("List of check-in times grouped by date", forTalkBack.getContentDescription().toString());
            assertEquals(2, list.insideForTalkBack().size());
            assertTrue(list.insideForTalkBack().get(0).isScreenReaderFocusable());
        }
    }

    private List<Node> waitForRows(int rows) {
        waitUntil("the list to show " + rows + " row(s)", () -> screen.rowCount() == rows);
        return screen.allTagged(TestTags.DAY);
    }

    // Without the day of the week, and with the year, once it is half a year ago
    private static String shown(LocalDate day) {
        final boolean isLongAgo = !day.isAfter(LocalDate.now().minusMonths(6));
        return day.format(DateTimeFormatter.ofPattern(isLongAgo ? "MMM d, yyyy" : "EEE, MMM d", Locale.US));
    }

    private static List<String> textsOf(Node row) {
        return List.of(
                row.tagged(TestTags.DAY_DATE).get(0).text(),
                row.tagged(TestTags.DAY_TOTAL).get(0).text(),
                row.tagged(TestTags.DAY_TIMES).get(0).text());
    }
}
