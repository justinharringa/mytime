package com.harringa.mytime.widget;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.app.Application;
import android.graphics.Rect;
import android.os.Looper;
import android.text.Layout;
import android.util.SizeF;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.RemoteViews;
import android.widget.TextClock;
import android.widget.TextView;

import androidx.test.core.app.ApplicationProvider;

import com.harringa.mytime.R;
import com.harringa.mytime.testing.HomeScreen;
import com.harringa.mytime.testing.Phone;
import com.harringa.mytime.testing.TimeZoneRule;
import com.harringa.mytime.ui.NextCheckIn.Line;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.shadows.ShadowSystem;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;

/** That what is on the widget fits, in every size that it can have and with every size of the text. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {26, 36}, qualifiers = "w411dp-h891dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class WidgetViewsTest {

    static final LocalDate TODAY = LocalDate.of(2026, 1, 6);

    private static final String LONG_NAME = "Renovation of the kitchen";

    private static final List<SizeF> SIZES = List.of(new SizeF(110, 40), new SizeF(110, 102), HomeScreen.SMALL, new SizeF(203, 66),
            new SizeF(250, 40), new SizeF(250, 66), HomeScreen.WIDE, new SizeF(400, 84));

    @Rule
    public final TimeZoneRule zone = new TimeZoneRule("America/New_York");

    final Application application = ApplicationProvider.getApplicationContext();

    @Test
    public void nothingIsCutOff() {
        for (float text : new float[] {0.85f, 1f, 1.3f, 2f}) {
            RuntimeEnvironment.setFontScale(text);
            for (Map.Entry<String, WidgetContent> state : states().entrySet()) {
                for (SizeF size : SIZES) {
                    assertFits(state.getKey() + " at " + size + ", text " + text, draw(state.getValue(), size));
                }
            }
        }
    }

    // Android has the launcher draw every text bolder then, and wider
    @Test
    @Config(sdk = {31, 36})
    public void nothingIsCutOffWithBoldText() {
        for (int bolder : new int[] {300, 500}) {
            application.getResources().getConfiguration().fontWeightAdjustment = bolder;
            nothingIsCutOff();
        }
    }

    // It has digits of its own, and its letters are taller
    @Test
    @Config(sdk = 36, qualifiers = "ar-rEG-w411dp-h891dp-xxhdpi")
    public void nothingIsCutOffOnAnArabicPhone() {
        nothingIsCutOff();
        final List<String> total = new ArrayList<>();
        for (String state : List.of("in", "out")) {
            final View widget = draw(states().get(state), HomeScreen.WIDE);
            final TextView text = widget.findViewById(state.equals("in") ? R.id.widget_running : R.id.widget_total);
            total.add(Phone.plain(text.getText()).replaceAll("[hm0-9]", ""));
        }
        assertTrue("" + total, total.stream().noneMatch(String::isBlank));
    }

    // Where a dp is not a whole number of pixels, and with digits that are not as wide as each other
    @Test
    @Config(sdk = 36)
    public void nothingIsCutOffInAnyWidth() {
        final WidgetContent out = states().get("out");
        final WidgetContent total = new WidgetContent(out.getButton(), out.getList(), out.getName(), out.getSays(),
                new WidgetContent.Total.Fixed(TODAY, Duration.ofMinutes(13 * 60 + 34)), out.getToday(), out.getZone());
        for (String phone : List.of("w411dp-h891dp-420dpi", "ar-rEG-w411dp-h891dp-420dpi")) {
            RuntimeEnvironment.setQualifiers(phone);
            for (float text : new float[] {1f, 1.5f}) {
                RuntimeEnvironment.setFontScale(text);
                for (int width = 130; width < 340; width++) {
                    final String where = phone + ", " + width + ", text " + text;
                    assertFits(where, draw(total, new SizeF(width, 102)));
                    assertFits(where, draw(states().get("long-out"), new SizeF(width, 102)));
                    assertFits(where, draw(states().get("long-notSaved"), new SizeF(width, 102)));
                    // Its last letter is a wider one than it was in the middle of a word
                    assertFits(where, draw(named(states().get("long-night"), "تجديد المطبخ الكبير في البيت القديم"), new SizeF(width, 102)));
                }
            }
        }
    }

    // Two widgets that only say Check In would look the same
    @Test
    public void theNameOfTheListIsThereInTheSmallestSize() {
        for (String state : List.of("list-in", "list-out", "list-none")) {
            final List<TextView> texts = HomeScreen.texts(draw(states().get(state), new SizeF(110, 40)));
            assertEquals(state, "Guitar", Phone.plain(texts.get(1).getText()));
        }
    }

    @Test
    @Config(sdk = 36)
    public void listsWhoseNamesAreAlikeNeverLookTheSame() {
        for (List<String> names : List.of(List.of("Customer A", "Customer B"), List.of("Client Anderson", "Client Andrews"),
                List.of("Renovation of Smith kitchen", "Renovation of Jones kitchen", "Renovation of the kitchen"),
                List.of("Meetings in Berlin Anna Smith", "Meetings in Berlin Bob Smith", "Meetings in Munich Anna Smith",
                        "Meetings in Munich Bob Smith"))) {
            for (float text : new float[] {1f, 1.3f, 2f}) {
                RuntimeEnvironment.setFontScale(text);
                for (String state : List.of("list-in", "list-night", "list-open")) {
                    for (int width = 110; width < 330; width += 17) {
                        for (int height : new int[] {40, 66, 102}) {
                            assertAllLookDifferent(names, states().get(state), new SizeF(width, height), state + ", text " + text);
                        }
                    }
                }
            }
        }
    }

    private void assertAllLookDifferent(List<String> names, WidgetContent state, SizeF size, String what) {
        final Set<String> shown = new HashSet<>();
        for (String name : names) {
            final List<String> others = new ArrayList<>(names);
            others.remove(name);
            final View widget = draw(named(state, name), size, others);
            assertFits(what + ": " + name + " at " + size, widget);
            final StringBuilder all = new StringBuilder();
            // One letter more before the dots is not enough to tell them apart
            HomeScreen.texts(widget).forEach(view -> all.append(view.getText().toString().replaceAll("…$", "")).append('|'));
            // Where it is this low, there can be no room for any part of the name
            final boolean hasNone = size.getHeight() == 40 && HomeScreen.texts(widget).size() == 1;
            assertTrue(what + " at " + size + ": " + all + " as well as " + shown, shown.add(all.toString()) || hasNone);
        }
    }

    // Or a tap beside the button, which opens the app, would be one on it a minute later
    @Test
    @Config(sdk = 36)
    public void aLongNameDoesNotMakeAllOfItTheButton() {
        final WidgetContent in = named(states().get("list-in"), "Client meetings Anna Smith");
        for (int width = 250; width < 330; width += 5) {
            for (int height : new int[] {66, 90}) {
                final View widget = draw(in, new SizeF(width, height), List.of("Client meetings Bob Smith"));
                assertEquals(width + "x" + height, View.VISIBLE, widget.findViewById(R.id.widget_button).getVisibility());
            }
        }
    }

    private static WidgetContent named(WidgetContent content, String name) {
        return new WidgetContent(content.getButton(), content.getList(), name, content.getSays(), content.getTotal(),
                content.getToday(), content.getZone());
    }

    @Test
    public void whatIsLeftOutIsThereForTalkBack() {
        final View widget = draw(states().get("in"), HomeScreen.SMALL);
        assertEquals("Checked in since 12:41 PM, Today", Phone.plain(widget.findViewById(R.id.widget_small_button_day).getContentDescription()));
        final View smallest = draw(states().get("undo"), new SizeF(110, 40));
        assertEquals("Checked in at 12:41 PM, Undo",
                Phone.plain(smallest.findViewById(R.id.widget_small_other_text).getContentDescription()));
    }

    @Test
    public void theButtonSaysWhatItDoesInEverySizeAndCanBeHit() {
        for (float text : new float[] {1f, 2f}) {
            RuntimeEnvironment.setFontScale(text);
            for (Map.Entry<String, WidgetContent> state : states().entrySet()) {
                for (SizeF size : List.of(new SizeF(110, 50), HomeScreen.SMALL, HomeScreen.WIDE)) {
                    final View widget = draw(state.getValue(), size);
                    final String button = application.getString(buttonOf(state.getValue()));
                    TextView found = null;
                    for (TextView view : HomeScreen.texts(widget)) {
                        if (Phone.plain(view.getText()).equals(button)) {
                            found = view;
                        }
                    }
                    assertNotNull(state.getKey() + " " + size, found);
                    View target = found;
                    while (!target.hasOnClickListeners()) {
                        target = (View) target.getParent();
                    }
                    final float density = application.getResources().getDisplayMetrics().density;
                    assertTrue(state.getKey() + " " + size, target.getHeight() >= Math.min(48, size.getHeight()) * density);
                    assertTrue(state.getKey() + " " + size, target.getWidth() >= 48 * density);
                }
            }
        }
    }

    // With a larger text, what is left out is for TalkBack
    @Test
    public void largeTextIsLargerThanUsual() {
        final WidgetContent content = states().get("in");
        RuntimeEnvironment.setFontScale(1f);
        final float usual = sizeOf(draw(content, HomeScreen.SMALL), R.id.widget_small_button_text);
        RuntimeEnvironment.setFontScale(1.5f);
        assertTrue(sizeOf(draw(content, HomeScreen.SMALL), R.id.widget_small_button_text) > usual * 1.1);
        assertTrue(sizeOf(draw(content, new SizeF(380, 180)), R.id.widget_button) > usual * 1.1);
    }

    @Test
    public void aWidgetThatBecomesAnotherHasNothingLeftOfWhatItWas() {
        final WidgetViews views = new WidgetViews(application);
        for (SizeF size : List.of(HomeScreen.SMALL, HomeScreen.WIDE)) {
            for (WidgetContent before : someStates()) {
                for (WidgetContent after : someStates()) {
                    final RemoteViews then = at(views, after, size);
                    final View widget = at(views, before, size).apply(application, new FrameLayout(application));
                    final View other = then.apply(application, new FrameLayout(application));
                    if (widget.getClass() != other.getClass()) {
                        // The launcher makes a new one then: it is another layout
                        continue;
                    }
                    then.reapply(application, widget);
                    assertEquals(said(other), said(widget));
                }
            }
        }
    }

    @Test
    public void theClockThatCountsIsInAZoneThatThereCanBe() {
        final Instant midnight = Instant.parse("2026-01-06T00:00:00Z");
        for (int minute = 0; minute < 24 * 60; minute++) {
            final Instant since = midnight.plusSeconds(minute * 60L);
            final String zone = WidgetViews.Companion.zoneWhereItIsMidnightAt(since);
            assertEquals(zone, 0, since.atZone(ZoneId.of(zone)).toLocalTime().toSecondOfDay());
            final TimeZone known = TimeZone.getTimeZone(zone);
            assertTrue(zone, Math.abs(known.getRawOffset()) <= Duration.ofHours(12).toMillis());
            assertEquals(zone, 0, Math.floorMod(since.toEpochMilli() + known.getRawOffset(), Duration.ofDays(1).toMillis()));
        }
    }

    // In Android's list of widgets, and until the app has drawn it
    @Test
    public void whatAndroidShowsBeforeTheAppDoes() {
        for (int layout : new int[] {R.layout.widget_preview, R.layout.widget_start}) {
            final FrameLayout cell = new FrameLayout(application);
            final View view = new RemoteViews(application.getPackageName(), layout).apply(application, cell);
            cell.addView(view);
            // As narrow as the widget can be put there
            for (int width = 250; width < 320; width += 10) {
                layOut(cell, new SizeF(width, 66));
                assertFits(layout + " at " + width, view);
            }
        }
    }

    // Android's own text, and not what it should be: on Android 8, a clock has none before it is in a window
    @Test
    public void theClockThatCountsShowsWhatWasWorked() {
        final WidgetContent content = states().get("in");
        final ActivityController<Activity> home = Robolectric.buildActivity(Activity.class).setup();
        home.get().setContentView((View) draw(content, HomeScreen.WIDE).getParent());
        shadowOf(Looper.getMainLooper()).idle();
        final TextClock clock = home.get().findViewById(R.id.widget_running);
        final Instant now = Instant.ofEpochMilli(ShadowSystem.currentTimeMillis());
        final long worked = Math.floorMod(Duration.between(at("2026-01-06T09:35").toInstant(), now).toMinutes(), 24 * 60);
        assertEquals(String.format(Locale.ROOT, "%dh %02dm", worked / 60, worked % 60), Phone.plain(clock.getText()));
        home.pause().stop().destroy();
    }

    // ---- ----

    /** Every kind of thing that it can show. */
    static Map<String, WidgetContent> states() {
        final Map<String, WidgetContent> states = new LinkedHashMap<>();
        final ZonedDateTime in = at("2026-01-06T12:41");
        final WidgetContent.Total running = new WidgetContent.Total.Running(TODAY, at("2026-01-06T09:35").toInstant());
        final WidgetContent.Total night = new WidgetContent.Total.Running(TODAY.minusDays(1), at("2026-01-06T09:35").toInstant());
        final WidgetContent.Total three = new WidgetContent.Total.Fixed(TODAY, Duration.ofMinutes(186));
        for (String name : new String[] {null, "Guitar", LONG_NAME}) {
            final String as = name == null ? "" : name.equals(LONG_NAME) ? "long-" : "list-";
            states.put(as + "in", how(WidgetContent.Button.CHECK_OUT, name, new Line.CheckedInSince(in), running));
            states.put(as + "out", how(WidgetContent.Button.CHECK_IN, name, new Line.CheckedOutAt(in), three));
            states.put(as + "none", how(WidgetContent.Button.CHECK_IN, name, Line.NotCheckedInToday.INSTANCE,
                    new WidgetContent.Total.Fixed(TODAY, Duration.ZERO)));
            states.put(as + "night", how(WidgetContent.Button.CHECK_OUT, name,
                    new Line.CheckedInSince(at("2026-01-05T22:00")), night));
            states.put(as + "break", how(WidgetContent.Button.CHECK_IN, name,
                    new Line.CheckedOutAt(at("2026-01-06T02:00"), TODAY.minusDays(1)),
                    new WidgetContent.Total.Fixed(TODAY.minusDays(1), Duration.ofMinutes(425))));
            states.put(as + "taken", how(WidgetContent.Button.SAVED, name, new Line.CheckedInSince(in), running));
            states.put(as + "undo", with(WidgetContent.Button.UNDO, name, new WidgetContent.Says.JustSaved(7, in, true)));
            states.put(as + "undoOut", with(WidgetContent.Button.UNDO, name, new WidgetContent.Says.JustSaved(7, in, false)));
            states.put(as + "open", how(WidgetContent.Button.OPEN_THE_APP, name, new Line.OpenSince(at("2026-01-05T13:00")), null));
            states.put(as + "flight", how(WidgetContent.Button.CHECK_OUT, name,
                    new Line.CheckedInSince(LocalDateTime.parse("2026-01-05T22:00").atZone(ZoneId.of("Asia/Tokyo"))), night));
            states.put(as + "later", how(WidgetContent.Button.OPEN_THE_APP, name, new Line.LaterToday(at("2026-01-06T17:00")), null));
            states.put(as + "notSaved", with(WidgetContent.Button.OPEN_THE_APP, name, WidgetContent.Says.NotSaved.INSTANCE));
            states.put(as + "notUndone", with(WidgetContent.Button.OPEN_THE_APP, name, WidgetContent.Says.NotUndone.INSTANCE));
        }
        states.put("gone", with(WidgetContent.Button.PICK_A_LIST, null, WidgetContent.Says.ListIsGone.INSTANCE));
        states.put("unpicked", with(WidgetContent.Button.PICK_A_LIST, null, WidgetContent.Says.NoListPicked.INSTANCE));
        states.put("unread", with(WidgetContent.Button.OPEN_THE_APP, null, WidgetContent.Says.NotRead.INSTANCE));
        return states;
    }

    private static List<WidgetContent> someStates() {
        final List<WidgetContent> some = new ArrayList<>();
        states().forEach((name, state) -> {
            if (!name.startsWith("l") || name.equals("list-in") || name.equals("list-undo")) {
                some.add(state);
            }
        });
        return some;
    }

    private static WidgetContent how(WidgetContent.Button button, String name, Line line, WidgetContent.Total total) {
        return new WidgetContent(button, 1L, name, new WidgetContent.Says.HowThingsAre(line), total, TODAY, ZoneId.systemDefault());
    }

    private static WidgetContent with(WidgetContent.Button button, String name, WidgetContent.Says says) {
        return new WidgetContent(button, 1L, name, says, null, TODAY, ZoneId.systemDefault());
    }

    private static ZonedDateTime at(String time) {
        return LocalDateTime.parse(time).atZone(ZoneId.of("America/New_York"));
    }

    private static int buttonOf(WidgetContent content) {
        switch (content.getButton()) {
            case CHECK_IN: return R.string.checkInButton;
            case CHECK_OUT: return R.string.checkOutButton;
            case SAVED: return R.string.savedButton;
            case UNDO: return R.string.undoButton;
            case OPEN_THE_APP: return R.string.widgetOpenButton;
            default: return R.string.widgetPickListButton;
        }
    }

    /** As the launcher does, in this size. */
    View draw(WidgetContent content, SizeF size) {
        return draw(content, size, List.of());
    }

    private View draw(WidgetContent content, SizeF size, List<String> otherNames) {
        final FrameLayout cell = new FrameLayout(application);
        final View widget = at(new WidgetViews(application), content, size, otherNames).apply(application, cell);
        cell.addView(widget);
        layOut(cell, size);
        return widget;
    }

    private void layOut(View cell, SizeF size) {
        final float density = application.getResources().getDisplayMetrics().density;
        final int width = Math.round(size.getWidth() * density);
        final int height = Math.round(size.getHeight() * density);
        cell.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        cell.layout(0, 0, width, height);
    }

    private static RemoteViews at(WidgetViews views, WidgetContent content, SizeF size) {
        return at(views, content, size, List.of());
    }

    private static RemoteViews at(WidgetViews views, WidgetContent content, SizeF size, List<String> otherNames) {
        return views.of(1, content, otherNames, HomeScreen.options(size));
    }

    private static float sizeOf(View widget, int id) {
        return ((TextView) widget.findViewById(id)).getTextSize();
    }

    private static String said(View view) {
        final StringBuilder all = new StringBuilder();
        for (TextView text : HomeScreen.texts(view)) {
            all.append(text.getId()).append(text instanceof TextClock ? ((TextClock) text).getTimeZone() : text.getText())
                    .append('/').append(text instanceof TextClock ? "" : text.getContentDescription()).append('\n');
        }
        return all + described(view);
    }

    private static String described(View view) {
        if (view.getVisibility() != View.VISIBLE) {
            return "";
        }
        final StringBuilder all = new StringBuilder();
        if (!(view instanceof TextView)) {
            all.append(view.getContentDescription()).append(';');
        }
        if (view instanceof ViewGroup) {
            for (int i = 0; i < ((ViewGroup) view).getChildCount(); i++) {
                all.append(described(((ViewGroup) view).getChildAt(i)));
            }
        }
        return all.toString();
    }

    private static void assertFits(String where, View widget) {
        final ViewGroup cell = (ViewGroup) widget.getParent();
        final List<TextView> texts = HomeScreen.texts(widget);
        assertTrue(where, !texts.isEmpty());
        for (TextView view : texts) {
            final String what = where + ": " + view.getText();
            final Layout layout = view.getLayout();
            final Rect bounds = new Rect(0, 0, view.getWidth(), view.getHeight());
            cell.offsetDescendantRectToMyCoords(view, bounds);
            assertTrue(what + " is outside", bounds.left >= 0 && bounds.top >= 0
                    && bounds.right <= cell.getWidth() && bounds.bottom <= cell.getHeight());
            assertTrue(what + " is cut off below",
                    layout.getHeight() <= view.getHeight() - view.getTotalPaddingTop() - view.getTotalPaddingBottom() + 1
                            || view.isClickable() && layout.getHeight() <= view.getHeight());
            for (int line = 0; line < layout.getLineCount(); line++) {
                assertTrue(what + " is too wide",
                        layout.getLineMax(line) <= view.getWidth() - view.getTotalPaddingLeft() - view.getTotalPaddingRight() + 1);
                assertEquals(what + " ends in dots", 0, layout.getEllipsisCount(line));
                final int end = layout.getLineEnd(line);
                assertTrue(what + " ends inside a word",
                        end == view.getText().length() || view.getText().charAt(end - 1) == ' ');
            }
        }
    }
}
