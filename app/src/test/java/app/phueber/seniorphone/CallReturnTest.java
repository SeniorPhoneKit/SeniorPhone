package app.phueber.seniorphone;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.fail;

import org.junit.Test;

public class CallReturnTest {
    private static CallReturn.Do next(boolean live, boolean showing, boolean on, boolean keyguard, boolean locked) {
        return CallReturn.next(live, showing, on, keyguard, () -> locked);
    }

    @Test public void leftDuringACallOnALockedPhoneComesBack() {
        assertEquals(CallReturn.Do.OPEN, next(true, false, true, false, true));
    }

    @Test public void theHelperMayLeaveButALaterLockCounts() {
        assertEquals(CallReturn.Do.WAIT, next(true, false, true, false, false));
    }

    @Test public void stopsWithoutACallOrOnceShowing() {
        assertEquals(CallReturn.Do.STOP, next(false, false, true, false, true));
        assertEquals(CallReturn.Do.STOP, next(true, true, true, false, true));
        assertEquals(CallReturn.Do.STOP, next(false, true, false, true, true));
    }

    @Test public void neverLightsTheScreenUpOrCoversTheLockScreen() {
        assertEquals(CallReturn.Do.WAIT, next(true, false, false, false, true));
        assertEquals(CallReturn.Do.WAIT, next(true, false, true, true, true));
    }

    @Test public void theLauncherIsOnlyAskedWhenItMatters() {
        java.util.function.BooleanSupplier never = () -> { fail("asked"); return true; };
        CallReturn.next(false, false, true, false, never);
        CallReturn.next(true, true, true, false, never);
        CallReturn.next(true, false, false, false, never);
        CallReturn.next(true, false, true, true, never);
    }
}
