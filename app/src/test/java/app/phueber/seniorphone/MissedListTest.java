package app.phueber.seniorphone;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.Test;

public class MissedListTest {
    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
    private static final ContactInfo MARIA = new ContactInfo(7, "k", "Maria", false, null, null);

    private static long at(int day, int hour) {
        return LocalDateTime.of(2026, 12, day, hour, 0).atZone(BERLIN).toInstant().toEpochMilli();
    }

    private static MissedList.Call call(String number, long when, boolean fresh, ContactInfo who) {
        return new MissedList.Call(when, number, when, fresh, who);
    }

    private static List<MissedList.Entry> group(MissedList.Call... calls) {
        return MissedList.group(Arrays.asList(calls), BERLIN);
    }

    @Test public void onePersonIsOneRowWhicheverNumberTheyUsed() {
        List<MissedList.Entry> rows = group(call("0171 1", at(24, 14), false, MARIA),
                call("030 5", at(24, 12), false, null), call("030 2", at(24, 9), false, MARIA));
        assertEquals(2, rows.size());
        assertEquals("0171 1", rows.get(0).latest.number);
        assertEquals(2, rows.get(0).count);
        assertEquals("030 5", rows.get(1).latest.number);
    }

    @Test public void aStrangersNumberIsTheSameHoweverItIsWritten() {
        assertEquals(1, group(call("030 12-34", at(24, 14), false, null),
                call("0301234", at(24, 9), false, null)).size());
    }

    @Test public void withheldNumbersShareARowButNeverWithAKnownOne() {
        List<MissedList.Entry> rows = group(call(null, at(24, 14), false, null),
                call("0301234", at(24, 12), false, null), call(null, at(24, 9), false, null));
        assertEquals(2, rows.size());
        assertEquals(2, rows.get(0).count);
    }

    @Test public void countsOnlyTheDayShownButKeepsAnOlderCallNew() {
        MissedList.Entry e = group(call("1", at(24, 1), false, MARIA), call("1", at(23, 23), true, MARIA)).get(0);
        assertEquals(1, e.count);
        assertTrue(e.fresh);
        assertFalse(group(call("1", at(24, 1), false, MARIA)).get(0).fresh);
    }

    @Test public void noCallsNoRows() {
        assertTrue(MissedList.group(Collections.emptyList(), BERLIN).isEmpty());
    }

    @Test public void daysFollowTheCalendarNotTwentyFourHours() {
        assertEquals(0, MissedList.daysAgo(at(24, 0), at(24, 23), BERLIN));
        assertEquals(1, MissedList.daysAgo(at(23, 23), at(24, 0), BERLIN));
        assertEquals(2, MissedList.daysAgo(at(22, 23), at(24, 0), BERLIN));
    }

    @Test public void badge() {
        assertEquals("", MissedList.badge(0));
        assertEquals("9", MissedList.badge(9));
        assertEquals("9+", MissedList.badge(10));
    }
}
