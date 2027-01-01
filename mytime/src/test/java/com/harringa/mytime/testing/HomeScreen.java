package com.harringa.mytime.testing;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.AlarmManager;
import android.app.Application;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProviderInfo;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.Looper;
import android.os.SystemClock;
import android.text.format.DateFormat;
import android.util.SizeF;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextClock;
import android.widget.TextView;

import androidx.test.core.app.ApplicationProvider;

import com.harringa.mytime.widget.CheckInWidget;
import com.harringa.mytime.widget.WidgetClockReceiver;
import com.harringa.mytime.widget.Widgets;

import org.junit.rules.ExternalResource;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.ShadowAlarmManager.ScheduledAlarm;
import org.robolectric.shadows.ShadowBroadcastPendingResult;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.TimeZone;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * A home screen with the app's widgets on it, and a clock that a test sets. What a widget shows is read from its views, as
 * the launcher has them, and a tap is one on those.
 */
public class HomeScreen extends ExternalResource {

    /** Four cells by one on many phones, and two by one. */
    public static final SizeF WIDE = new SizeF(312, 102);
    public static final SizeF SMALL = new SizeF(148, 102);

    private final Application application = ApplicationProvider.getApplicationContext();
    private final AppWidgetManager manager = AppWidgetManager.getInstance(application);
    private ZonedDateTime now;
    private int widgets;
    private int alarms;
    private boolean isLate;
    private boolean isSavingTheBattery;

    @Override
    protected void before() {
        Widgets.Companion.setClock(() -> now);
        onTheDatabaseThread(Widgets.Companion::forgetSinceWhen);
    }

    @Override
    protected void after() {
        Widgets.Companion.setClock(ZonedDateTime::now);
    }

    public ZonedDateTime now() {
        return now;
    }

    /** Sets the clock, without any alarm going off: as if Android was late with it. */
    public void setClock(String time) {
        setClock(LocalDateTime.parse(time).atZone(ZoneId.systemDefault()));
    }

    public void setClock(ZonedDateTime time) {
        if (now != null && time.isAfter(now)) {
            SystemClock.setCurrentTimeMillis(SystemClock.uptimeMillis() + Duration.between(now, time).toMillis());
        }
        now = time;
    }

    /** Every alarm from now on goes off as late as Android may be with it. */
    public void isAsLateAsItMayBe() {
        isLate = true;
    }

    /** With Battery Saver on, Android holds back every alarm that does not ask to be let through. */
    public void isSavingTheBattery() {
        isSavingTheBattery = true;
    }

    /** As if Android had ended the app's process, and started it again. */
    public void restartTheApp() {
        onTheDatabaseThread(Widgets.Companion::forgetSinceWhen);
    }

    /** Lets time pass until then, with every alarm on the way. */
    public void waitUntil(String time) {
        final ZonedDateTime until = LocalDateTime.parse(time).atZone(ZoneId.systemDefault());
        letTheAppFinish();
        while (true) {
            final ScheduledAlarm alarm = alarm();
            if (alarm == null) {
                break;
            }
            Instant goesOff = Instant.ofEpochMilli(alarm.getTriggerAtMs());
            if (isLate) {
                goesOff = goesOff.plus(Duration.between(now.toInstant(), goesOff).multipliedBy(3).dividedBy(4));
            }
            if (goesOff.isAfter(until.toInstant())) {
                break;
            }
            assertTrue("alarms without end", ++alarms < 1_000);
            if (goesOff.isAfter(now.toInstant())) {
                setClock(goesOff.atZone(ZoneId.systemDefault()));
            }
            application.getSystemService(AlarmManager.class).cancel(alarm.operation);
            broadcast(WidgetClockReceiver.ACTION_LOOK);
        }
        setClock(until);
    }

    public int alarmsSoFar() {
        return alarms;
    }

    /**
     * The alarm that the widgets have set and that goes off next, or null. There are two for the same time, one of them for
     * Battery Saver. They never wake the phone.
     */
    public ScheduledAlarm alarm() {
        ScheduledAlarm found = null;
        for (ScheduledAlarm alarm : shadowOf(application.getSystemService(AlarmManager.class)).getScheduledAlarms()) {
            final ComponentName receiver = shadowOf(alarm.operation).getSavedIntent().getComponent();
            if (receiver != null && receiver.getClassName().equals(WidgetClockReceiver.class.getName())) {
                assertEquals(AlarmManager.RTC, alarm.getType());
                assertTrue("two of a kind, or for two times", found == null
                        || alarm.isAllowWhileIdle() != found.isAllowWhileIdle() && alarm.getTriggerAtMs() == found.getTriggerAtMs());
                found = found == null || alarm.isAllowWhileIdle() == isSavingTheBattery ? alarm : found;
            }
        }
        return found == null || found.isAllowWhileIdle() == isSavingTheBattery ? found : null;
    }

    /** Android tells the app of this, if the app has it do so. */
    public void broadcast(String action) {
        final boolean isForTheApp = action.equals(WidgetClockReceiver.ACTION_LOOK) ? isListening()
                : application.getPackageManager()
                        .queryBroadcastReceivers(new Intent(action).setPackage(application.getPackageName()), 0).stream()
                        .anyMatch(receiver -> receiver.activityInfo.name.equals(WidgetClockReceiver.class.getName()));
        if (isForTheApp) {
            send(new WidgetClockReceiver(), new Intent(action));
        }
    }

    /** As Android does, which stops an app that never says that it is done. */
    public void send(BroadcastReceiver receiver, Intent intent) {
        final BroadcastReceiver.PendingResult result = ReflectionHelpers.callStaticMethod(ShadowBroadcastPendingResult.class, "create",
                ClassParameter.from(int.class, 0), ClassParameter.from(String.class, null),
                ClassParameter.from(Bundle.class, null), ClassParameter.from(boolean.class, false));
        ReflectionHelpers.callInstanceMethod(BroadcastReceiver.class, receiver, "setPendingResult",
                ClassParameter.from(BroadcastReceiver.PendingResult.class, result));
        receiver.onReceive(application, intent);
        letTheAppFinish();
        if (shadowOf(receiver).wentAsync()) {
            final ShadowBroadcastPendingResult shadow = Shadow.extract(result);
            assertTrue("Android still waits for the app", shadow.getFuture().isDone());
        }
    }

    public boolean isListening() {
        return application.getPackageManager().getComponentEnabledSetting(
                new ComponentName(application, WidgetClockReceiver.class)) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED;
    }

    /** Puts one there. */
    public int add(SizeF size) {
        final int widget = bind(size);
        update(AppWidgetManager.ACTION_APPWIDGET_UPDATE);
        return widget;
    }

    /** As Android does before it asks which list it is for. */
    public int bind(SizeF size) {
        final int widget = ++widgets;
        final AppWidgetProviderInfo info = new AppWidgetProviderInfo();
        info.provider = new ComponentName(application, CheckInWidget.class);
        shadowOf(manager).addBoundWidget(widget, info);
        manager.updateAppWidgetOptions(widget, options(size));
        return widget;
    }

    /** From now on, a view that the launcher had before a change is still what it was, with what a tap on it does. */
    public void keepsOldViews() {
        shadowOf(manager).setAlwaysRecreateViewsDuringUpdate(true);
    }

    /** The only one. */
    public void remove(int widget) {
        final AppWidgetProviderInfo other = new AppWidgetProviderInfo();
        other.provider = new ComponentName(application, "Other");
        shadowOf(manager).addBoundWidget(widget, other);
        send(new CheckInWidget(), new Intent(AppWidgetManager.ACTION_APPWIDGET_DELETED)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widget));
        update(AppWidgetManager.ACTION_APPWIDGET_DISABLED);
    }

    /** Has all of them drawn again. */
    public void look() {
        update(AppWidgetManager.ACTION_APPWIDGET_UPDATE);
    }

    /** On a new phone, from the backup of the old one. */
    public void restored(int from, int to) {
        send(new CheckInWidget(), new Intent(AppWidgetManager.ACTION_APPWIDGET_RESTORED)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_OLD_IDS, new int[] {from})
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, new int[] {to}));
    }

    public void resize(int widget, SizeF size) {
        keepsOldViews();
        manager.updateAppWidgetOptions(widget, options(size));
        update(AppWidgetManager.ACTION_APPWIDGET_OPTIONS_CHANGED);
    }

    public static Bundle options(SizeF size) {
        final Bundle options = new Bundle();
        options.putParcelableArrayList(AppWidgetManager.OPTION_APPWIDGET_SIZES, new ArrayList<>(List.of(size)));
        options.putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, (int) size.getWidth());
        options.putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, (int) size.getWidth());
        options.putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, (int) size.getHeight());
        options.putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, (int) size.getHeight());
        return options;
    }

    private void update(String action) {
        send(new CheckInWidget(), new Intent(action));
    }

    /** All the texts that are to be seen on it, one after the other. */
    public String shows(int widget) {
        final List<String> texts = new ArrayList<>();
        for (TextView view : texts(view(widget))) {
            texts.add(text(view));
        }
        return String.join(" | ", texts);
    }

    public View view(int widget) {
        final View view = shadowOf(manager).getViewFor(widget);
        assertNotNull("not drawn", view);
        return view;
    }

    /** What a clock shows is what it would at the time of the test, which is not Robolectric's. */
    private String text(TextView view) {
        if (view instanceof TextClock) {
            final TextClock clock = (TextClock) view;
            final Calendar time = Calendar.getInstance(TimeZone.getTimeZone(clock.getTimeZone()));
            time.setTimeInMillis(now.toInstant().toEpochMilli());
            return Phone.plain(DateFormat.format(clock.getFormat24Hour(), time));
        }
        return Phone.plain(view.getText());
    }

    public static List<TextView> texts(View view) {
        final List<TextView> texts = new ArrayList<>();
        if (view.getVisibility() != View.VISIBLE) {
            return texts;
        }
        if (view instanceof TextView) {
            texts.add((TextView) view);
        } else if (view instanceof ViewGroup) {
            for (int i = 0; i < ((ViewGroup) view).getChildCount(); i++) {
                texts.addAll(texts(((ViewGroup) view).getChildAt(i)));
            }
        }
        return texts;
    }

    /** What a tap beside the button opens, or one on a button that opens something. */
    public Intent opens(View view) {
        while (shadowOf(application).getNextStartedActivity() != null) {
            // From before
        }
        tapAtOnce(view);
        final Intent opened = shadowOf(application).getNextStartedActivity();
        assertNotNull("opens nothing", opened);
        return opened;
    }

    /** The part of it that takes a tap on this text. */
    public View button(int widget, String text) {
        for (TextView view : texts(view(widget))) {
            if (text(view).equals(text)) {
                View button = view;
                while (!button.hasOnClickListeners()) {
                    button = (View) button.getParent();
                }
                return button;
            }
        }
        throw new AssertionError("No " + text + " on " + shows(widget));
    }

    /** A tap on the button that says this, by someone who has seen it: not right after it has changed. */
    public void tap(int widget, String text) {
        SystemClock.setCurrentTimeMillis(SystemClock.uptimeMillis() + 1_000);
        tapAtOnce(button(widget, text));
    }

    public void tapAtOnce(View button) {
        button.performClick();
        shadowOf(Looper.getMainLooper()).idle();
        letTheAppFinish();
    }

    /** Waits for what the app does on its database thread. */
    public void letTheAppFinish() {
        // Twice: a tap saves something, and that has the widgets looked at once more, after what was waiting already
        onTheDatabaseThread(() -> { });
        onTheDatabaseThread(() -> { });
        shadowOf(Looper.getMainLooper()).idle();
        final ScheduledAlarm alarm = alarm();
        if (alarm != null) {
            assertTrue("an alarm for the past", alarm.getTriggerAtMs() > now.toInstant().toEpochMilli());
        }
    }

    public static void onTheDatabaseThread(Runnable what) {
        try {
            final CountDownLatch isDone = new CountDownLatch(1);
            Databases.nextOnTheDatabaseThread(() -> {
                what.run();
                isDone.countDown();
            });
            assertTrue(isDone.await(5, TimeUnit.SECONDS));
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }
}
