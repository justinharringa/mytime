package com.harringa.mytime.testing;

import com.harringa.mytime.repository.CheckInContentProvider;

import org.junit.rules.ExternalResource;

import java.lang.reflect.Field;

/**
 * Clears the process-wide {@link CheckInContentProvider} singleton around each test.
 *
 * <p>Robolectric gives every test a fresh application and database, but static fields survive
 * between tests, so without this a test would get a provider bound to the previous test's
 * (deleted) database.
 *
 * <p>After the test it first waits for the saves, deletes, exports and imports that the test
 * started and did not see to their end. They belong to the process too, so they would go on into
 * the next test, where Robolectric has forgotten the documents and the database they use: what
 * they throw then fails that test, whichever it is.
 */
public class ResetCheckInContentProviderRule extends ExternalResource {

    @Override
    protected void before() {
        reset();
    }

    @Override
    protected void after() {
        try {
            ProcessWork.waitUntilDone();
        } finally {
            reset();
        }
    }

    /** Drops the singleton, as if the app process had been restarted. */
    public static void reset() {
        try {
            Field instance = CheckInContentProvider.class.getDeclaredField("instance");
            instance.setAccessible(true);
            instance.set(null, null);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("CheckInContentProvider.instance not found; update this rule", e);
        }
    }
}
