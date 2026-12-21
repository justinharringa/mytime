package com.harringa.mytime.transfer;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicBoolean;

public class StartOfTest {

    private static final byte[] WRITTEN = "mytime-check-ins-v1\r\nmytime-check-ins-end-0\r\n".getBytes(StandardCharsets.UTF_8);

    @Test
    public void whatIsReadIsPassedOnUnchanged() throws IOException {
        final byte[] other = "something else entirely, and longer than what was written".getBytes(StandardCharsets.UTF_8);
        final ByteArrayOutputStream byBuffer = new ByteArrayOutputStream();
        final ByteArrayOutputStream byByte = new ByteArrayOutputStream();

        try (StartOf reading = new StartOf(WRITTEN, new ByteArrayInputStream(other))) {
            final byte[] buffer = new byte[7];
            for (int read = reading.read(buffer, 2, 5); read != -1; read = reading.read(buffer, 2, 5)) {
                byBuffer.write(buffer, 2, read);
            }
        }
        try (StartOf reading = new StartOf(WRITTEN, new ByteArrayInputStream(other))) {
            for (int next = reading.read(); next != -1; next = reading.read()) {
                byByte.write(next);
            }
        }

        assertArrayEquals(other, byBuffer.toByteArray());
        assertArrayEquals(other, byByte.toByteArray());
    }

    @Test
    public void anythingShorterThatBeginsTheSameIsOnlyTheStart() throws IOException {
        for (int length = 0; length < WRITTEN.length; length++) {
            assertTrue(String.valueOf(length), readToTheEnd(Arrays.copyOf(WRITTEN, length)).wasOnlyTheStart());
        }
    }

    @Test
    public void theWholeOfItIsNotOnlyTheStart() throws IOException {
        assertFalse(readToTheEnd(WRITTEN).wasOnlyTheStart());
    }

    // The end of an older, longer file behind it
    @Test
    public void moreThanTheWholeOfItIsNotOnlyTheStart() throws IOException {
        final byte[] longer = Arrays.copyOf(WRITTEN, WRITTEN.length + 1);
        longer[WRITTEN.length] = '2';

        assertFalse(readToTheEnd(longer).wasOnlyTheStart());
    }

    @Test
    public void aFileThatDiffersAnywhereIsNotOnlyTheStart() throws IOException {
        for (int at = 0; at < WRITTEN.length; at++) {
            // Up to and with the byte that differs, and with what follows it too
            for (int length : new int[] {at + 1, WRITTEN.length}) {
                final byte[] other = Arrays.copyOf(WRITTEN, length);
                other[at]++;

                assertFalse(at + " of " + length, readToTheEnd(other).wasOnlyTheStart());
            }
        }
    }

    // Read by the byte as well as by the buffer
    @Test
    public void aFileReadByteByByteIsJudgedTheSame() throws IOException {
        final byte[] start = Arrays.copyOf(WRITTEN, 10);
        final byte[] other = start.clone();
        other[9]++;

        assertTrue(readByteByByte(start).wasOnlyTheStart());
        assertFalse(readByteByByte(other).wasOnlyTheStart());
        assertFalse(readByteByByte(WRITTEN).wasOnlyTheStart());
    }

    // A reader may ask for the bytes anywhere in its buffer
    @Test
    public void bytesReadIntoTheMiddleOfABufferAreJudgedWhereTheyWerePut() throws IOException {
        final StartOf reading = new StartOf(WRITTEN, new ByteArrayInputStream(Arrays.copyOf(WRITTEN, 10)));
        final byte[] buffer = new byte[20];
        Arrays.fill(buffer, (byte) '?');

        assertEquals(10, reading.read(buffer, 3, 17));
        assertEquals(-1, reading.read(buffer, 3, 17));

        assertTrue(reading.wasOnlyTheStart());
    }

    // Whoever reads it may stop before the end. What was not read could be anything.
    @Test
    public void aFileNotReadToItsEndIsNotCalledOnlyTheStart() throws IOException {
        final StartOf reading = new StartOf(WRITTEN, new ByteArrayInputStream(Arrays.copyOf(WRITTEN, 10)));

        assertEquals(5, reading.read(new byte[5], 0, 5));
        assertFalse(reading.wasOnlyTheStart());
        assertEquals(5, reading.read(new byte[100], 0, 100));
        // All of it, but nobody has been told yet that there is no more
        assertFalse(reading.wasOnlyTheStart());
        assertEquals(-1, reading.read(new byte[100], 0, 100));
        assertTrue(reading.wasOnlyTheStart());
    }

    @Test
    public void closingItClosesWhatItReads() throws IOException {
        final AtomicBoolean closed = new AtomicBoolean();
        new StartOf(WRITTEN, new ByteArrayInputStream(WRITTEN) {
            @Override
            public void close() {
                closed.set(true);
            }
        }).close();

        assertTrue(closed.get());
    }

    private static StartOf readToTheEnd(byte[] file) throws IOException {
        final StartOf reading = new StartOf(WRITTEN, new ByteArrayInputStream(file));
        final byte[] buffer = new byte[16];
        while (reading.read(buffer, 0, buffer.length) != -1) {
            // On to the end
        }
        return reading;
    }

    private static StartOf readByteByByte(byte[] file) throws IOException {
        final StartOf reading = new StartOf(WRITTEN, new ByteArrayInputStream(file));
        while (reading.read() != -1) {
            // On to the end
        }
        return reading;
    }
}
