package com.harringa.mytime.view;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.database.DataSetObserver;
import android.graphics.Color;
import android.os.Parcel;
import android.text.Spanned;
import android.text.SpannedString;
import android.text.TextUtils;
import android.text.style.TtsSpan;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.FrameLayout;
import android.widget.TextView;

import androidx.test.core.app.ApplicationProvider;

import com.harringa.mytime.R;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@RunWith(RobolectricTestRunner.class)
public class CheckInAdapterTest {

    // A past day, so totals don't depend on the current time
    private static final LocalDate PAST_DAY = LocalDate.of(2026, 1, 5);

    private final Context context = ApplicationProvider.getApplicationContext();

    @Test
    public void showsOneRowPerDate() {
        CheckInAdapter adapter = adapterFor(
                PAST_DAY.atTime(9, 0), PAST_DAY.atTime(17, 0),
                PAST_DAY.plusDays(1).atTime(9, 0), PAST_DAY.plusDays(1).atTime(17, 0));

        assertEquals(2, adapter.getCount());
        assertEquals("01/05/26", text(row(adapter, 0), R.id.checkInDate));
        assertEquals("01/06/26", text(row(adapter, 1), R.id.checkInDate));
    }

    @Test
    public void rowsFollowTheOrderOfTheMap() {
        CheckInAdapter adapter = adapterFor(
                PAST_DAY.plusDays(1).atTime(9, 0), PAST_DAY.plusDays(1).atTime(17, 0),
                PAST_DAY.atTime(9, 0), PAST_DAY.atTime(17, 0));

        assertEquals("01/06/26", text(row(adapter, 0), R.id.checkInDate));
        assertEquals("01/05/26", text(row(adapter, 1), R.id.checkInDate));
    }

    @Test
    public void dayWithoutCheckInsGetsNoRow() {
        Map<LocalDate, List<ListedCheckIn>> byDate = new LinkedHashMap<>();
        byDate.put(PAST_DAY, Collections.emptyList());
        byDate.put(
                PAST_DAY.plusDays(1),
                Collections.singletonList(new ListedCheckIn(1, PAST_DAY.plusDays(1).atTime(9, 0))));
        CheckInAdapter adapter = new CheckInAdapter(context, byDate);

        assertEquals(1, adapter.getCount());
        assertEquals("01/06/26", text(row(adapter, 0), R.id.checkInDate));
    }

    @Test
    public void recycledRowShowsItsNewDay() {
        CheckInAdapter adapter = adapterFor(
                PAST_DAY.atTime(9, 0), PAST_DAY.atTime(17, 30),
                PAST_DAY.plusDays(1).atTime(10, 0));
        View recycled = row(adapter, 0);

        View row = adapter.getView(1, recycled, new FrameLayout(context));

        assertSame(recycled, row);
        assertEquals("01/06/26", text(row, R.id.checkInDate));
        assertEquals("10:00", text(row, R.id.checkInTimes));
        assertEquals(context.getString(R.string.missingCheckInText), text(row, R.id.dateTotal));
        assertEquals("Tuesday, January 6, 2026. Missing check in. Times: 10:00",
                row.getContentDescription().toString());
    }

    @Test
    public void listsTheDaysCheckInTimesInOrder() {
        View row = row(adapterFor(PAST_DAY.atTime(17, 30), PAST_DAY.atTime(9, 0)), 0);

        assertEquals("09:00  17:30", text(row, R.id.checkInTimes));
    }

    @Test
    public void dayOfEightHoursOrMoreIsGreen() {
        View row = row(adapterFor(PAST_DAY.atTime(9, 0), PAST_DAY.atTime(17, 30)), 0);

        assertEquals("08h 30m", text(row, R.id.dateTotal));
        assertEquals(context.getColor(R.color.forest_green), textColor(row, R.id.dateTotal));
    }

    @Test
    public void dayOfExactlyEightHoursIsGreen() {
        View row = row(adapterFor(PAST_DAY.atTime(9, 0), PAST_DAY.atTime(17, 0)), 0);

        assertEquals("08h 00m", text(row, R.id.dateTotal));
        assertEquals(context.getColor(R.color.forest_green), textColor(row, R.id.dateTotal));
    }

    @Test
    public void dayUnderEightHoursIsRed() {
        View row = row(adapterFor(PAST_DAY.atTime(9, 0), PAST_DAY.atTime(12, 15)), 0);

        assertEquals("03h 15m", text(row, R.id.dateTotal));
        assertEquals(Color.RED, textColor(row, R.id.dateTotal));
    }

    @Test
    public void totalAddsUpEveryPairOfCheckIns() {
        View row = row(adapterFor(
                PAST_DAY.atTime(8, 0), PAST_DAY.atTime(12, 0),
                PAST_DAY.atTime(12, 30), PAST_DAY.atTime(17, 0)), 0);

        assertEquals("08h 30m", text(row, R.id.dateTotal));
    }

    @Test
    public void pastDayWithAnUnpairedCheckInShowsMissingCheckIn() {
        View row = row(adapterFor(PAST_DAY.atTime(9, 0), PAST_DAY.atTime(12, 0), PAST_DAY.atTime(13, 0)), 0);

        assertEquals(context.getString(R.string.missingCheckInText), text(row, R.id.dateTotal));
        assertEquals(Color.RED, textColor(row, R.id.dateTotal));
    }

    // Today's last check-in is still open, so it counts up to now rather than being flagged
    @Test
    public void todayWithAnUnpairedCheckInShowsATotal() {
        View row = row(adapterFor(LocalDate.now().atStartOfDay()), 0);

        assertTrue(text(row, R.id.dateTotal), text(row, R.id.dateTotal).matches("\\d\\dh \\d\\dm"));
        assertTrue(row.getContentDescription().toString().contains(" Total "));
    }

    @Test
    public void talkBackReadsTheDayAsOneSpelledOutSentence() {
        View row = row(adapterFor(PAST_DAY.atTime(17, 30), PAST_DAY.atTime(9, 0)), 0);

        assertEquals("Monday, January 5, 2026. Total 8 hours 30 minutes. Times: 09:00, 17:30",
                row.getContentDescription().toString());
        for (int id : new int[] {R.id.checkInDate, R.id.dateTotal, R.id.checkInTimes}) {
            assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO, row.findViewById(id).getImportantForAccessibility());
        }
    }

    @Test
    public void eachTimeIsMarkedAsATimeOfDayForTextToSpeech() {
        View row = row(adapterFor(PAST_DAY.atTime(9, 5), PAST_DAY.atTime(17, 30)), 0);
        Spanned description = (Spanned) row.getContentDescription();

        TtsSpan[] spans = description.getSpans(0, description.length(), TtsSpan.class);
        assertEquals(2, spans.length);
        assertArrayEquals(new String[] {"09:05", "17:30"}, new String[] {spanned(description, spans[0]), spanned(description, spans[1])});
        assertEquals(TtsSpan.TYPE_TIME, spans[0].getType());
        assertEquals(9, spans[0].getArgs().getInt(TtsSpan.ARG_HOURS));
        assertEquals(5, spans[0].getArgs().getInt(TtsSpan.ARG_MINUTES));
        assertEquals(17, spans[1].getArgs().getInt(TtsSpan.ARG_HOURS));
        assertEquals(30, spans[1].getArgs().getInt(TtsSpan.ARG_MINUTES));
    }

    // TalkBack gets the description in one message, which holds half a megabyte at most. An
    // imported file can have 5,000 check-ins for a day, and a mark on each would be too much.
    @Test
    public void theDescriptionOfADayWithVeryManyCheckInsStaysSmallEnoughToSend() {
        final CharSequence most = row(adapterFor(everyTenSeconds(5_000)), 0).getContentDescription();
        final Parcel parcel = Parcel.obtain();
        try {
            TextUtils.writeToParcel(most, parcel, 0);
            assertTrue(parcel.dataSize() + " bytes", parcel.dataSize() < 100_000);
        } finally {
            parcel.recycle();
        }
        // The times are all still in it
        assertEquals(5_000, most.toString().split(", ").length - 2);
    }

    @Test
    public void onlyADayWithMoreCheckInsThanAnyoneMakesGoesWithoutTheMarks() {
        assertEquals(200, timesMarkedIn(row(adapterFor(everyTenSeconds(200)), 0)));
        assertEquals(0, timesMarkedIn(row(adapterFor(everyTenSeconds(201)), 0)));
    }

    private static int timesMarkedIn(View row) {
        final Spanned description = SpannedString.valueOf(row.getContentDescription());
        return description.getSpans(0, description.length(), TtsSpan.class).length;
    }

    private static LocalDateTime[] everyTenSeconds(int count) {
        final LocalDateTime[] times = new LocalDateTime[count];
        for (int i = 0; i < count; i++) {
            times[i] = PAST_DAY.atTime(8, 0).plusSeconds(10L * i);
        }
        return times;
    }

    @Test
    public void talkBackSaysAPastDayIsMissingACheckIn() {
        View row = row(adapterFor(PAST_DAY.atTime(9, 0), PAST_DAY.atTime(12, 0), PAST_DAY.atTime(13, 0)), 0);

        assertEquals("Monday, January 5, 2026. Missing check in. Times: 09:00, 12:00, 13:00",
                row.getContentDescription().toString());
    }

    @Test
    public void spokenTotalUsesWordsAndDropsAZeroPart() {
        assertEquals("Total 8 hours.", spokenTotal(PAST_DAY.atTime(9, 0), PAST_DAY.atTime(17, 0)));
        assertEquals("Total 45 minutes.", spokenTotal(PAST_DAY.atTime(9, 0), PAST_DAY.atTime(9, 45)));
        assertEquals("Total 1 hour 1 minute.", spokenTotal(PAST_DAY.atTime(9, 0), PAST_DAY.atTime(10, 1)));
        assertEquals("Total 0 minutes.", spokenTotal(PAST_DAY.atTime(9, 0), PAST_DAY.atTime(9, 0, 30)));
    }

    // ---- Deleting a check-in ----

    // A long press is not a gesture everyone can make. TalkBack lists a row's actions in its
    // menu.
    @Test
    public void aRowOffersAnActionToDeleteACheckIn() {
        CheckInAdapter adapter =
                new CheckInAdapter(context, byDate(listed(PAST_DAY.atTime(9, 0))), day -> { });

        final AccessibilityNodeInfo.AccessibilityAction delete = deleteActionOf(row(adapter, 0));

        assertNotNull("the row has no delete action", delete);
        assertEquals("Delete a check-in", delete.getLabel().toString());
    }

    @Test
    public void theDeleteActionAsksAboutTheCheckInsOfItsRow() {
        final List<ListedCheckIn> checkIns = listed(
                PAST_DAY.atTime(17, 30), PAST_DAY.atTime(9, 0),
                PAST_DAY.plusDays(1).atTime(10, 0));
        final List<List<ListedCheckIn>> asked = new ArrayList<>();
        CheckInAdapter adapter = new CheckInAdapter(context, byDate(checkIns), asked::add);

        assertTrue(row(adapter, 0).performAccessibilityAction(R.id.action_delete_check_in, null));

        // Earliest first, as the row shows them, each with the row of the database it is in
        assertEquals(List.of(List.of(checkIns.get(1), checkIns.get(0))), asked);
        assertEquals(asked.get(0), adapter.getItem(0));
    }

    @Test
    public void aRecycledRowAsksAboutItsNewDay() {
        final List<ListedCheckIn> checkIns = listed(PAST_DAY.atTime(9, 0), PAST_DAY.plusDays(1).atTime(10, 0));
        final List<List<ListedCheckIn>> asked = new ArrayList<>();
        CheckInAdapter adapter = new CheckInAdapter(context, byDate(checkIns), asked::add);
        View recycled = row(adapter, 0);

        View row = adapter.getView(1, recycled, new FrameLayout(context));
        assertTrue(row.performAccessibilityAction(R.id.action_delete_check_in, null));

        assertEquals(List.of(List.of(checkIns.get(1))), asked);
    }

    // Two saved at the same moment are told apart by their rows alone: they keep one order,
    // the order they were saved in, or "the second 09:00" would not be the same one twice
    @Test
    public void checkInsAtTheSameTimeAreListedInTheOrderTheyWereSaved() {
        final ListedCheckIn first = new ListedCheckIn(3, PAST_DAY.atTime(9, 0));
        final ListedCheckIn second = new ListedCheckIn(7, PAST_DAY.atTime(9, 0));
        final ListedCheckIn earlier = new ListedCheckIn(9, PAST_DAY.atTime(8, 0));

        CheckInAdapter adapter = new CheckInAdapter(context, byDate(List.of(second, earlier, first)));

        assertEquals(List.of(earlier, first, second), adapter.getItem(0));
        assertEquals("08:00  09:00  09:00", text(row(adapter, 0), R.id.checkInTimes));
    }

    // After a delete the same adapter shows what is left, so that the list stays where it is
    @Test
    public void showsOtherCheckInsInPlaceOfTheOnesItHad() {
        final List<ListedCheckIn> before = listed(PAST_DAY.atTime(9, 0), PAST_DAY.plusDays(1).atTime(10, 0));
        final List<List<ListedCheckIn>> asked = new ArrayList<>();
        CheckInAdapter adapter = new CheckInAdapter(context, byDate(before), asked::add);
        final int[] changes = {0};
        adapter.registerDataSetObserver(new DataSetObserver() {
            @Override
            public void onChanged() {
                changes[0]++;
            }
        });

        final ListedCheckIn second = new ListedCheckIn(7, PAST_DAY.atTime(17, 30));
        final ListedCheckIn first = new ListedCheckIn(3, PAST_DAY.atTime(9, 0));
        adapter.show(byDate(List.of(second, first)));

        // The list is told, and the rows are the new ones, each day sorted as ever
        assertEquals(1, changes[0]);
        assertEquals(1, adapter.getCount());
        assertEquals(List.of(first, second), adapter.getItem(0));
        View row = row(adapter, 0);
        assertEquals("09:00  17:30", text(row, R.id.checkInTimes));
        assertTrue(row.performAccessibilityAction(R.id.action_delete_check_in, null));
        assertEquals(List.of(List.of(first, second)), asked);
    }

    @Test
    public void aRowWithNobodyToAskOffersNoDeleteAction() {
        View row = row(adapterFor(PAST_DAY.atTime(9, 0)), 0);

        assertNull(deleteActionOf(row));
        assertFalse(row.performAccessibilityAction(R.id.action_delete_check_in, null));
    }

    // A row a list shows is not the row of an earlier adapter that asked
    @Test
    public void aRowRecycledByAnAdapterWithNobodyToAskStopsOfferingTheAction() {
        final List<List<ListedCheckIn>> asked = new ArrayList<>();
        View recycled = row(new CheckInAdapter(context, byDate(listed(PAST_DAY.atTime(9, 0))), asked::add), 0);

        View row = adapterFor(PAST_DAY.atTime(9, 0)).getView(0, recycled, new FrameLayout(context));

        assertNull(deleteActionOf(row));
        assertFalse(row.performAccessibilityAction(R.id.action_delete_check_in, null));
        assertEquals(List.of(), asked);
    }

    // Every other action is the view's own business, and is not taken for a delete
    @Test
    public void anotherActionOfTheRowDeletesNothing() {
        final List<List<ListedCheckIn>> asked = new ArrayList<>();
        View row = row(new CheckInAdapter(context, byDate(listed(PAST_DAY.atTime(9, 0))), asked::add), 0);

        row.performAccessibilityAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null);
        row.performAccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK, null);
        row.performAccessibilityAction(AccessibilityNodeInfo.ACTION_LONG_CLICK, null);

        assertEquals(List.of(), asked);
    }

    private String spokenTotal(LocalDateTime in, LocalDateTime out) {
        String description = row(adapterFor(in, out), 0).getContentDescription().toString();
        return description.substring(description.indexOf("Total"), description.indexOf(" Times:"));
    }

    private static String spanned(Spanned text, Object span) {
        return text.subSequence(text.getSpanStart(span), text.getSpanEnd(span)).toString();
    }

    private CheckInAdapter adapterFor(LocalDateTime... checkIns) {
        return new CheckInAdapter(context, byDate(listed(checkIns)));
    }

    /** The check-ins as rows 1, 2, 3 and so on of the database, in the order given. */
    private static List<ListedCheckIn> listed(LocalDateTime... checkIns) {
        final List<ListedCheckIn> listed = new ArrayList<>();
        for (LocalDateTime checkIn : checkIns) {
            listed.add(new ListedCheckIn(listed.size() + 1, checkIn));
        }
        return listed;
    }

    private static Map<LocalDate, List<ListedCheckIn>> byDate(List<ListedCheckIn> checkIns) {
        return checkIns.stream().collect(Collectors.groupingBy(
                checkIn -> checkIn.getDateTime().toLocalDate(), LinkedHashMap::new, Collectors.toList()));
    }

    private static AccessibilityNodeInfo.AccessibilityAction deleteActionOf(View row) {
        final AccessibilityNodeInfo info = row.createAccessibilityNodeInfo();
        for (AccessibilityNodeInfo.AccessibilityAction action : info.getActionList()) {
            if (action.getId() == R.id.action_delete_check_in) {
                return action;
            }
        }
        return null;
    }

    private View row(CheckInAdapter adapter, int position) {
        return adapter.getView(position, null, new FrameLayout(context));
    }

    private static String text(View row, int id) {
        return ((TextView) row.findViewById(id)).getText().toString();
    }

    private static int textColor(View row, int id) {
        return ((TextView) row.findViewById(id)).getCurrentTextColor();
    }
}
