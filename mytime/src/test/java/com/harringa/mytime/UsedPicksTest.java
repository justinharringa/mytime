package com.harringa.mytime;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.harringa.mytime.ui.CheckInTime;

import org.junit.Test;

import java.time.LocalDateTime;

/** Which picks count as used, in whatever order their saves end. */
public class UsedPicksTest {

    private final UsedPicks used = new UsedPicks();

    @Test
    public void aPickIsUsedFromTheTapOnAndOnceItIsSaved() {
        assertFalse(used.contains(five()));
        used.saveBegins(five());
        assertTrue(used.contains(five()));
        assertFalse(used.contains(six()));
        used.saveEnds(five(), true);
        assertTrue(used.contains(five()));
        used.forgetTheLast();
        assertFalse(used.contains(five()));
    }

    @Test
    public void aPickThatWasNotSavedIsNotUsed() {
        used.saveBegins(five());
        used.saveEnds(five(), false);
        assertFalse(used.contains(five()));
    }

    // Tapped again: the first tap has taken the minute, so the second saves nothing
    @Test
    public void aPickThatWasSavedStaysUsedWhenASecondSaveIsRefused() {
        used.saveBegins(five());
        used.saveBegins(five());
        used.saveEnds(five(), true);
        assertTrue(used.contains(five()));
        used.saveEnds(five(), false);
        assertTrue(used.contains(five()));
    }

    @Test
    public void aPickIsNotUsedWhenEverySaveOfItIsRefused() {
        used.saveBegins(five());
        used.saveBegins(five());
        used.saveEnds(five(), false);
        assertTrue(used.contains(five()));
        used.saveEnds(five(), false);
        assertFalse(used.contains(five()));
    }

    @Test
    public void aSaveThatIsRefusedDoesNotBringBackWhatIsForgotten() {
        used.saveBegins(five());
        used.saveEnds(five(), true);
        used.forgetTheLast();
        used.saveBegins(six());
        used.saveEnds(six(), false);
        assertFalse(used.contains(five()));
        assertFalse(used.contains(six()));
    }

    // Another object each time, as after a rotation
    private static CheckInTime.Custom five() {
        return new CheckInTime.Custom(LocalDateTime.of(2026, 1, 5, 17, 0), false, true);
    }

    private static CheckInTime.Custom six() {
        return new CheckInTime.Custom(LocalDateTime.of(2026, 1, 5, 18, 0), false, true);
    }
}
