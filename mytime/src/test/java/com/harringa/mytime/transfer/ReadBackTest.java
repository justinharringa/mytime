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

public class ReadBackTest {

    private static final byte[] WRITTEN =
            "mytime-check-ins-v1\r\nmytime-check-ins-end-0\r\n".getBytes(StandardCharsets.UTF_8);

    @Test
    public void whatIsReadIsPassedOnUnchanged() throws IOException {
        final byte[] other = "something else entirely, and longer than what was written".getBytes(StandardCharsets.UTF_8);
        final ByteArrayOutputStream byBuffer = new ByteArrayOutputStream();
        final ByteArrayOutputStream byByte = new ByteArrayOutputStream();

        try (ReadBack reading = new ReadBack(WRITTEN, new ByteArrayInputStream(other))) {
            final byte[] buffer = new byte[7];
            for (int read = reading.read(buffer, 2, 5); read != -1; read = reading.read(buffer, 2, 5)) {
                byBuffer.write(buffer, 2, read);
            }
        }
        try (ReadBack reading = new ReadBack(WRITTEN, new ByteArrayInputStream(other))) {
            for (int next = reading.read(); next != -1; next = reading.read()) {
                byByte.write(next);
            }
        }

        assertArrayEquals(other, byBuffer.toByteArray());
        assertArrayEquals(other, byByte.toByteArray());
    }

    @Test
    public void theWholeOfItIsWhatWasWritten() throws IOException {
        assertTrue(readToTheEnd(WRITTEN).isWhatWasWritten());
    }

    // The end of an older, longer file behind it: what was written is there all the same
    @Test
    public void theWholeOfItWithMoreBehindItIsWhatWasWritten() throws IOException {
        final byte[] longer = Arrays.copyOf(WRITTEN, WRITTEN.length + 1);
        longer[WRITTEN.length] = '2';

        assertTrue(readToTheEnd(longer).isWhatWasWritten());
    }

    // Still being uploaded, or cut short
    @Test
    public void anythingLessThanTheWholeOfItIsNot() throws IOException {
        for (int length = 0; length < WRITTEN.length; length++) {
            assertFalse(String.valueOf(length), readToTheEnd(Arrays.copyOf(WRITTEN, length)).isWhatWasWritten());
        }
    }

    @Test
    public void aFileThatDiffersAnywhereIsNot() throws IOException {
        for (int at = 0; at < WRITTEN.length; at++) {
            final byte[] other = WRITTEN.clone();
            other[at]++;

            assertFalse(String.valueOf(at), readToTheEnd(other).isWhatWasWritten());
        }
    }

    @Test
    public void aFileReadByteByByteIsJudgedTheSame() throws IOException {
        final byte[] other = WRITTEN.clone();
        other[9]++;

        assertTrue(readByteByByte(WRITTEN).isWhatWasWritten());
        assertFalse(readByteByByte(other).isWhatWasWritten());
        assertFalse(readByteByByte(Arrays.copyOf(WRITTEN, 10)).isWhatWasWritten());
    }

    // A reader may ask for the bytes anywhere in its buffer
    @Test
    public void bytesReadIntoTheMiddleOfABufferAreJudgedWhereTheyWerePut() throws IOException {
        final ReadBack reading = new ReadBack(WRITTEN, new ByteArrayInputStream(WRITTEN));
        final byte[] buffer = new byte[WRITTEN.length + 3];
        Arrays.fill(buffer, (byte) '?');

        assertEquals(WRITTEN.length, reading.read(buffer, 3, WRITTEN.length));

        assertTrue(reading.isWhatWasWritten());
    }

    // The reader stops at the first thing that is wrong, such as one check-in too many. As
    // far as it got, it is what was written.
    @Test
    public void aFileNotReadToItsEndIsJudgedByWhatWasRead() throws IOException {
        final ReadBack reading = new ReadBack(WRITTEN, new ByteArrayInputStream(Arrays.copyOf(WRITTEN, 10)));

        assertEquals(10, reading.read(new byte[100], 0, 100));
        assertTrue(reading.isWhatWasWritten());
        // And then it turns out that there is no more
        assertEquals(-1, reading.read(new byte[100], 0, 100));
        assertFalse(reading.isWhatWasWritten());
    }

    @Test
    public void closingItClosesWhatItReads() throws IOException {
        final AtomicBoolean closed = new AtomicBoolean();
        new ReadBack(WRITTEN, new ByteArrayInputStream(WRITTEN) {
            @Override
            public void close() {
                closed.set(true);
            }
        }).close();

        assertTrue(closed.get());
    }

    private static ReadBack readToTheEnd(byte[] file) throws IOException {
        final ReadBack reading = new ReadBack(WRITTEN, new ByteArrayInputStream(file));
        final byte[] buffer = new byte[16];
        while (reading.read(buffer, 0, buffer.length) != -1) {
            // On to the end
        }
        return reading;
    }

    private static ReadBack readByteByByte(byte[] file) throws IOException {
        final ReadBack reading = new ReadBack(WRITTEN, new ByteArrayInputStream(file));
        while (reading.read() != -1) {
            // On to the end
        }
        return reading;
    }
}
