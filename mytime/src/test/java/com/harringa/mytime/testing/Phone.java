package com.harringa.mytime.testing;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.AlarmManager;
import android.app.Application;
import android.app.Notification;
import android.app.NotificationManager;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Looper;
import android.service.notification.StatusBarNotification;

import androidx.test.core.app.ApplicationProvider;

import com.harringa.mytime.reminder.ReminderReceiver;
import com.harringa.mytime.reminder.Reminders;

import org.junit.rules.ExternalResource;
import org.robolectric.shadows.ShadowAlarmManager.ScheduledAlarm;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * A phone on which time passes for the reminders: it has a clock that a test sets, and its alarms go off
 * when that clock gets there, or as late as Android may be with them.
 */
public class Phone extends ExternalResource {

    private final Application application = ApplicationProvider.getApplicationContext();
    private ZonedDateTime now;
    private boolean isLate;
    private int alarms;
    private ScheduledAlarm alarm;
    private Instant goesOff;

    @Override
    protected void before() {
        Reminders.Companion.setClock(() -> now);
    }

    @Override
    protected void after() {
        Reminders.Companion.setClock(ZonedDateTime::now);
    }

    /** Every alarm from now on goes off as late as Android may be with it. */
    public void isAsLateAsItMayBe() {
        isLate = true;
    }

    public ZonedDateTime now() {
        return now;
    }

    /** Sets the clock, without any alarm going off. */
    public void setClock(ZonedDateTime time) {
        now = time;
    }

    public void setClock(String time) {
        setClock(LocalDateTime.parse(time).atZone(ZoneId.systemDefault()));
    }

    /** Lets time pass until then, with every alarm on the way. */
    public void waitUntil(ZonedDateTime time) {
        letTheAppFinish();
        while (true) {
            final ScheduledAlarm alarm = alarm();
            if (alarm == null) {
                break;
            }
            if (goesOff.isAfter(time.toInstant())) {
                break;
            }
            now = goesOff.atZone(ZoneId.systemDefault());
            alarms++;
            assertTrue("alarms without end", alarms < 1_000);
            alarmManager().cancel(alarm.operation);
            broadcast(ReminderReceiver.ACTION_LOOK);
        }
        now = time;
    }

    public void waitUntil(String time) {
        waitUntil(LocalDateTime.parse(time).atZone(ZoneId.systemDefault()));
    }

    /** How many alarms have gone off. */
    public int alarmsSoFar() {
        return alarms;
    }

    /** Android tells the app of this, if the app has it do so. */
    public void broadcast(String action) {
        if (isListening()) {
            new ReminderReceiver().onReceive(application, new Intent(action));
        }
        letTheAppFinish();
    }

    /** Off for good, and on again at {@code time}: every alarm and notification is gone. */
    public void restartsAt(String time) {
        final ScheduledAlarm alarm = alarm();
        if (alarm != null) {
            alarmManager().cancel(alarm.operation);
        }
        notificationManager().cancelAll();
        ResetCheckInContentProviderRule.reset();
        setClock(time);
        broadcast(Intent.ACTION_BOOT_COMPLETED);
    }

    /** Whether Android starts the app after a restart, and tells it of another time or zone. */
    public boolean isListening() {
        return application.getPackageManager().getComponentEnabledSetting(
                new ComponentName(application, ReminderReceiver.class)) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED;
    }

    /** The one alarm that is set, or null. */
    public ScheduledAlarm alarm() {
        final List<ScheduledAlarm> alarms = shadowOf(alarmManager()).getScheduledAlarms();
        assertTrue("" + alarms.size(), alarms.size() <= 1);
        return alarms.isEmpty() ? null : alarms.get(0);
    }

    /** The titles of what is in the shade. */
    public List<String> shown() {
        final List<String> titles = new ArrayList<>();
        for (StatusBarNotification notification : notificationManager().getActiveNotifications()) {
            titles.add(plain(notification.getNotification().extras.getCharSequence(Notification.EXTRA_TITLE)));
        }
        titles.sort(null);
        return titles;
    }

    /** The only one in the shade. */
    public Notification notification() {
        final StatusBarNotification[] all = notificationManager().getActiveNotifications();
        assertEquals(1, all.length);
        return all[0].getNotification();
    }

    public void swipeAway() {
        notificationManager().cancelAll();
    }

    public NotificationManager notificationManager() {
        return application.getSystemService(NotificationManager.class);
    }

    private AlarmManager alarmManager() {
        return application.getSystemService(AlarmManager.class);
    }

    /** Waits for what the app does on its database thread. */
    public void letTheAppFinish() {
        try {
            final CountDownLatch isDone = new CountDownLatch(1);
            Databases.nextOnTheDatabaseThread(isDone::countDown);
            assertTrue(isDone.await(5, TimeUnit.SECONDS));
        } catch (Exception e) {
            throw new AssertionError(e);
        }
        shadowOf(Looper.getMainLooper()).idle();
        final ScheduledAlarm next = alarm();
        if (next != null && next != alarm) {
            // The kind that goes off while the phone sleeps, and as late as it may be here
            assertEquals(AlarmManager.RTC_WAKEUP, next.getType());
            assertTrue(next.isAllowWhileIdle());
            goesOff = Instant.ofEpochMilli(next.getTriggerAtMs());
            assertTrue("an alarm for the past", goesOff.isAfter(now.toInstant()));
            if (isLate) {
                final Duration late = Duration.between(now.toInstant(), goesOff).multipliedBy(3).dividedBy(4);
                goesOff = goesOff.plus(late.compareTo(Duration.ofHours(1)) > 0 ? Duration.ofHours(1) : late);
            }
        }
        alarm = next;
    }

    /** With plain spaces. */
    public static String plain(CharSequence text) {
        return text.toString().replace('\u202f', ' ').replace('\u00a0', ' ').replace("\u2060", "");
    }
}
