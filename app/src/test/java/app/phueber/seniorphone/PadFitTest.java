package app.phueber.seniorphone;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class PadFitTest {
    private static int key(int viewport) {
        return PadFit.key(viewport, 100, 8, 48, 76);
    }

    @Test public void roomyScreensKeepFullKeysAndGiveTheRestToTheNumber() {
        assertEquals(76, key(600));
        assertEquals(264, PadFit.number(600, 76, 8, 100));
    }

    @Test public void tightScreensShrinkTheKeysUntilEverythingFits() {
        for (int viewport = 324; viewport <= 436; viewport++) {
            int k = key(viewport);
            assertTrue(k >= 48 && k <= 76);
            assertTrue(4 * (k + 8) + PadFit.number(viewport, k, 8, 100) <= viewport);
        }
    }

    @Test public void tinyScreensStopAtAKeyThatCanStillBeHit() {
        assertEquals(48, key(200));
        assertEquals(100, PadFit.number(200, 48, 8, 100));
    }
}
