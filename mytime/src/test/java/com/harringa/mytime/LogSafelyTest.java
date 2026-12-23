package com.harringa.mytime;

import static com.harringa.mytime.LogSafelyKt.withoutMessages;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import org.junit.Test;

public class LogSafelyTest {

    private static final String ADDRESS =
            "content://com.android.externalstorage.documents/document/primary%3ADownload%2Fmy-hours.csv";

    // As Log.w(tag, message, throwable) writes it, through Log.getStackTraceString
    private static String logged(Throwable throwable) {
        final StringWriter text = new StringWriter();
        throwable.printStackTrace(new PrintWriter(text));
        return text.toString();
    }

    @Test
    public void keepsTheClassesAndFramesButNoMessage() {
        final IOException cause = new FileNotFoundException("No item at " + ADDRESS);
        final IOException original = new IOException("Could not open " + ADDRESS, cause);
        original.addSuppressed(new IllegalStateException("closing " + ADDRESS));

        final Throwable shown = withoutMessages(original);
        final String log = logged(shown);

        assertFalse(log, log.contains("content:"));
        assertFalse(log, log.contains("my-hours"));
        assertTrue(log, log.startsWith("java.io.IOException" + System.lineSeparator()));
        assertTrue(log, log.contains("Caused by: java.io.FileNotFoundException" + System.lineSeparator()));
        assertTrue(log, log.contains("Suppressed: java.lang.IllegalStateException" + System.lineSeparator()));
        // Where it was thrown, which is what a bug report is read for
        assertTrue(log, log.contains("keepsTheClassesAndFramesButNoMessage"));
        assertArrayEquals(original.getStackTrace(), shown.getStackTrace());
        assertArrayEquals(cause.getStackTrace(), shown.getCause().getStackTrace());
        assertNull(shown.getMessage());
    }

    @Test
    public void aCauseChainThatGoesRoundIsShownOnce() {
        final IOException first = new IOException(ADDRESS);
        final IllegalStateException second = new IllegalStateException(ADDRESS);
        first.initCause(second);
        second.initCause(first);

        final Throwable shown = withoutMessages(first);

        assertEquals("java.lang.IllegalStateException", shown.getCause().toString());
        assertNull(shown.getCause().getCause());
        assertFalse(logged(shown).contains("content:"));
    }

    @Test
    public void aThrowableWithoutCauseHasNone() {
        final Throwable shown = withoutMessages(new SecurityException(ADDRESS));

        assertEquals("java.lang.SecurityException", shown.toString());
        assertNull(shown.getCause());
        assertEquals(0, shown.getSuppressed().length);
    }
}
