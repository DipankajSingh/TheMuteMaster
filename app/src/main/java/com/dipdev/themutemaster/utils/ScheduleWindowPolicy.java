package com.dipdev.themutemaster.utils;

import java.util.Calendar;
import java.util.HashSet;
import java.util.Set;

/** Calculates weekly intervals using the selected START day, independently of Android. */
public final class ScheduleWindowPolicy {
    private ScheduleWindowPolicy() {}

    public static final class Evaluation {
        public final boolean active;
        public final Long nextStartMillis;
        public final Long nextEndMillis;

        Evaluation(boolean active, Long nextStartMillis, Long nextEndMillis) {
            this.active = active;
            this.nextStartMillis = nextStartMillis;
            this.nextEndMillis = nextEndMillis;
        }
    }

    public static Evaluation evaluate(Calendar now, int startMins, int endMins, String days) {
        // Equal times represent an empty interval, not an accidental 24-hour mute.
        if (startMins < 0 || startMins >= 1440 || endMins < 0 || endMins >= 1440
                || startMins == endMins || days == null) {
            return new Evaluation(false, null, null);
        }
        Set<Integer> selected = new HashSet<>();
        for (String day : days.split(",")) {
            try {
                int value = Integer.parseInt(day.trim());
                if (value >= 1 && value <= 7) selected.add(value);
            } catch (NumberFormatException ignored) {}
        }
        long current = now.getTimeInMillis();
        boolean active = false;
        Long nextStart = null, nextEnd = null;
        // Yesterday covers an active overnight interval. Two weeks cover the next
        // occurrence even when today's DST adjustment collapses an interval.
        for (int offset = -1; offset <= 14; offset++) {
            Calendar day = (Calendar) now.clone();
            day.set(Calendar.HOUR_OF_DAY, 12);
            day.set(Calendar.MINUTE, 0);
            day.set(Calendar.SECOND, 0);
            day.set(Calendar.MILLISECOND, 0);
            day.add(Calendar.DAY_OF_MONTH, offset);
            int dow = day.get(Calendar.DAY_OF_WEEK);
            if (!selected.contains(dow == Calendar.SUNDAY ? 7 : dow - 1)) continue;
            Calendar start = atTime(day, startMins);
            Calendar endDay = (Calendar) day.clone();
            if (endMins < startMins) endDay.add(Calendar.DAY_OF_MONTH, 1);
            Calendar end = atTime(endDay, endMins);

            long s = start.getTimeInMillis(), e = end.getTimeInMillis();
            // A nonexistent wall time can advance through the spring DST gap.
            // Never arm an inverted or zero-length interval.
            if (e <= s) continue;
            if (s <= current && current < e) active = true;
            if (s > current && (nextStart == null || s < nextStart)) nextStart = s;
            if (e > current && (nextEnd == null || e < nextEnd)) nextEnd = e;
        }
        return new Evaluation(active, nextStart, nextEnd);
    }

    private static Calendar atTime(Calendar day, int minutes) {
        Calendar result = (Calendar) day.clone();
        result.set(Calendar.HOUR_OF_DAY, minutes / 60);
        result.set(Calendar.MINUTE, minutes % 60);
        result.set(Calendar.SECOND, 0);
        result.set(Calendar.MILLISECOND, 0);
        return result;
    }
}
