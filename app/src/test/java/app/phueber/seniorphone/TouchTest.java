package app.phueber.seniorphone;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class TouchTest {
    private static final Touch.Setting NORMAL = Touch.Setting.NORMAL;
    private static final Touch.Setting SLIDING = new Touch.Setting(true, 0);

    private static Touch.Setting hold(int ms) {
        return new Touch.Setting(false, ms);
    }

    private static Touch at(float... moves) {
        Touch t = new Touch(100, 100, 24);
        for (int i = 0; i < moves.length; i += 2) t.move(moves[i], moves[i + 1]);
        return t;
    }

    @Test public void normalNeverDrops() {
        assertFalse(at().drops(NORMAL, Touch.Rule.FULL, 0));
        assertFalse(at(400, 100).drops(NORMAL, Touch.Rule.FULL, 1));
    }

    @Test public void slidingDropsOnlyASlide() {
        assertFalse(at().drops(SLIDING, Touch.Rule.FULL, 0));
        assertFalse(at(112, 115).drops(SLIDING, Touch.Rule.FULL, 60)); // trembling
        assertTrue(at(130, 100).drops(SLIDING, Touch.Rule.FULL, 2000));
        assertTrue(at(100, 75).drops(SLIDING, Touch.Rule.FULL, 60));
        assertTrue(at(200, 100, 100, 100).drops(SLIDING, Touch.Rule.FULL, 60)); // and back
    }

    @Test public void theShortestPressIsExact() {
        assertTrue(at().drops(hold(125), Touch.Rule.FULL, 124));
        assertFalse(at().drops(hold(125), Touch.Rule.FULL, 125));
        assertFalse(at().drops(hold(125), Touch.Rule.FULL, 126));
        assertFalse(at(110, 100).drops(hold(125), Touch.Rule.FULL, 126));
    }

    @Test public void aShortestPressIgnoresSlidingToo() {
        assertTrue(hold(25).ignoresSliding());
        assertFalse(hold(25).slidingChoice());
        assertTrue(at(200, 100).drops(hold(125), Touch.Rule.FULL, 900));
        assertFalse(hold(25).withHold(0).ignoresSliding());
        assertTrue(SLIDING.withHold(50).withHold(0).ignoresSliding());
    }

    @Test public void aLongPressLeavesRoomForTheTap() {
        assertTrue(at().drops(hold(125), Touch.Rule.LONG_PRESS, 124));
        assertFalse(at().drops(hold(125), Touch.Rule.LONG_PRESS, 125));
        assertTrue(at().drops(hold(1000), Touch.Rule.LONG_PRESS, 199));
        assertFalse(at().drops(hold(1000), Touch.Rule.LONG_PRESS, 200));
    }

    @Test public void slideOnlyNeedsNoLength() {
        assertFalse(at().drops(hold(1000), Touch.Rule.SLIDE_ONLY, 10));
        assertTrue(at(200, 100).drops(hold(1000), Touch.Rule.SLIDE_ONLY, 10));
    }

    @Test public void alwaysMeansAlways() {
        assertFalse(at(300, 300).drops(hold(1000), Touch.Rule.ALWAYS, 1));
    }

    @Test public void stepsStayInRangeAndOnTheGrid() {
        assertEquals(25, NORMAL.step(true).holdMs);
        assertEquals(0, NORMAL.step(false).holdMs);
        assertEquals(1000, hold(1000).step(true).holdMs);
        assertEquals(975, hold(1000).step(false).holdMs);
        assertEquals(150, hold(130).step(true).holdMs);
        assertEquals(125, hold(130).step(false).holdMs);
        assertEquals(1000, hold(5000).holdMs);
        assertEquals(0, hold(-5).holdMs);
    }

    @Test public void automationExtras() {
        assertEquals(Integer.valueOf(0), Touch.holdExtra("0"));
        assertEquals(Integer.valueOf(125), Touch.holdExtra(" 125 MS "));
        assertEquals(Integer.valueOf(1000), Touch.holdExtra("1000"));
        for (String bad : new String[] {null, "", "ms", "-1", "1001", "short", "1.5"}) assertNull(Touch.holdExtra(bad));
        assertEquals(Boolean.TRUE, Touch.onOffExtra(" An "));
        assertEquals(Boolean.FALSE, Touch.onOffExtra("off"));
        assertNull(Touch.onOffExtra("maybe"));
        assertNull(Touch.onOffExtra(null));
    }

    @Test public void vibrateIsKeptAndDropsNothing() {
        Touch.Setting on = NORMAL.withVibrate(true);
        assertTrue(on.vibrate);
        assertFalse(NORMAL.vibrate);
        assertFalse(on.equals(NORMAL));
        assertTrue(on.withSliding(true).withHold(100).step(true).vibrate);
        assertEquals(new Touch.Setting(true, 125, true), on.withSliding(true).withHold(125));
        assertEquals(NORMAL, on.withVibrate(false));
        assertFalse(on.ignoresSliding());
        assertFalse(at(400, 100).drops(on, Touch.Rule.FULL, 0));
    }
}
