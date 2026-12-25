package app.phueber.seniorphone;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The missed calls as the list shows them: one row per caller, newest first.
 * Pure (no android.* imports), unit tested.
 */
final class MissedList {
    /** One missed call from the call log. */
    static final class Call {
        final long id;
        /** Null when the caller withheld it. */
        final String number;
        final long when;
        /** Not seen yet (the call log's NEW). */
        final boolean fresh;
        /** The caller in the address book, or null. */
        final ContactInfo contact;

        Call(long id, String number, long when, boolean fresh, ContactInfo contact) {
            this.id = id;
            this.number = number;
            this.when = when;
            this.fresh = fresh;
            this.contact = contact;
        }

        /** The person, whichever of their numbers they used; else the number; "" for all withheld ones. */
        private String caller() {
            if (contact != null) return "contact " + contact.id;
            if (number == null) return "";
            String key = ContactForm.numberKey(number);
            return key.isEmpty() ? number : key;
        }
    }

    /** One row. */
    static final class Entry {
        /** The caller's newest call: its time, and the number a tap offers. */
        final Call latest;
        /** How often they called on the day of that call; older days would only puzzle. */
        int count;
        /** Any of their calls has not been seen yet, also one of an earlier day. */
        boolean fresh;

        private Entry(Call latest) {
            this.latest = latest;
        }
    }

    private MissedList() {}

    static List<Entry> group(List<Call> newestFirst, ZoneId zone) {
        Map<String, Entry> rows = new LinkedHashMap<>();
        for (Call c : newestFirst) {
            Entry e = rows.computeIfAbsent(c.caller(), k -> new Entry(c));
            if (day(c.when, zone).equals(day(e.latest.when, zone))) e.count++;
            e.fresh |= c.fresh;
        }
        return new ArrayList<>(rows.values());
    }

    /** Days from the call to now: 0 today, 1 yesterday. */
    static long daysAgo(long when, long now, ZoneId zone) {
        return day(now, zone).toEpochDay() - day(when, zone).toEpochDay();
    }

    /** The number on the button; "" hides it. */
    static String badge(int fresh) {
        return fresh <= 0 ? "" : fresh > 9 ? "9+" : String.valueOf(fresh);
    }

    private static LocalDate day(long when, ZoneId zone) {
        return Instant.ofEpochMilli(when).atZone(zone).toLocalDate();
    }
}
