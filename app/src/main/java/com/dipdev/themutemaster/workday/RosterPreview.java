package com.dipdev.themutemaster.workday;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.GregorianCalendar;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TimeZone;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Strict, local-only preview. Dates and times are wall-clock values, not alarm timestamps. */
public final class RosterPreview {
    private RosterPreview() {}
    public static final int MAX_INPUT = 4096;
    public static final int MAX_DAYS = 14;
    private static final Pattern ROW = Pattern.compile(
            "^(\\d{4}-\\d{2}-\\d{2})\\s+(?:(OFF)|(\\d{2}:\\d{2})\\s*-\\s*(\\d{2}:\\d{2}))$",
            Pattern.CASE_INSENSITIVE);

    public static final class Shift {
        public final String date;
        public final String start;
        public final String end;
        public final boolean off;
        public final boolean overnight;
        private final long day;
        private final int startMinutes;
        private final int endMinutes;
        private final int line;

        private Shift(String date, String start, String end, long day, int startMinutes,
                      int endMinutes, int line) {
            this.date = date;
            this.start = start;
            this.end = end;
            this.day = day;
            this.startMinutes = startMinutes;
            this.endMinutes = endMinutes;
            this.line = line;
            this.off = start == null;
            this.overnight = !off && endMinutes < startMinutes;
        }

        private long from() { return day * 1440 + startMinutes; }
        private long to() { return day * 1440 + endMinutes + (overnight ? 1440 : 0); }
    }

    public static final class Result {
        public final List<Shift> shifts;
        public final List<String> errors;
        private Result(List<Shift> shifts, List<String> errors) {
            // Invalid input must not produce an actionable partial roster.
            this.shifts = Collections.unmodifiableList(errors.isEmpty()
                    ? new ArrayList<>(shifts) : new ArrayList<>());
            this.errors = Collections.unmodifiableList(new ArrayList<>(errors));
        }
        public boolean isValid() { return errors.isEmpty() && !shifts.isEmpty(); }
    }

    public static Result parse(String raw) {
        List<Shift> shifts = new ArrayList<>();
        List<String> errors = new ArrayList<>();
        if (raw == null || raw.trim().isEmpty()) {
            errors.add("Enter at least one dated shift or day off.");
            return new Result(shifts, errors);
        }
        if (raw.length() > MAX_INPUT) {
            errors.add("Input exceeds 4,096 characters.");
            return new Result(shifts, errors);
        }
        Set<String> dates = new HashSet<>();
        String[] lines = raw.split("\\r\\n|\\n|\\r", -1);
        int rows = 0;
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i].trim();
            if (line.isEmpty()) continue;
            int lineNo = i + 1;
            if (++rows > MAX_DAYS) {
                errors.add("Use at most 14 dated rows per preview.");
                break;
            }
            Matcher matcher = ROW.matcher(line);
            if (!matcher.matches()) {
                errors.add("Line " + lineNo + ": use YYYY-MM-DD HH:mm-HH:mm or YYYY-MM-DD OFF.");
                continue;
            }
            String date = matcher.group(1);
            Long day = dayNumber(date);
            if (day == null) {
                errors.add("Line " + lineNo + ": invalid calendar date.");
                continue;
            }
            if (!dates.add(date)) {
                errors.add("Line " + lineNo + ": date appears more than once.");
                continue;
            }
            String start = matcher.group(3), end = matcher.group(4);
            int startMin = start == null ? 0 : minutes(start);
            int endMin = end == null ? 0 : minutes(end);
            if (start != null && (startMin < 0 || endMin < 0 || startMin == endMin)) {
                errors.add("Line " + lineNo + ": invalid or equal shift times.");
                continue;
            }
            shifts.add(new Shift(date, start, end, day, startMin, endMin, lineNo));
        }
        Collections.sort(shifts, Comparator.comparingLong(s -> s.day));
        if (!shifts.isEmpty() && shifts.get(shifts.size() - 1).day - shifts.get(0).day >= MAX_DAYS) {
            errors.add("Dates must fit within a 14-day window.");
        }
        Shift previous = null;
        for (Shift shift : shifts) {
            if (shift.off) continue;
            if (previous != null && previous.to() > shift.from()) {
                errors.add("Lines " + previous.line + " and " + shift.line + ": shifts overlap.");
            }
            previous = shift;
        }
        return new Result(shifts, errors);
    }

    private static int minutes(String time) {
        int hour = Integer.parseInt(time.substring(0, 2));
        int minute = Integer.parseInt(time.substring(3, 5));
        return hour < 24 && minute < 60 ? hour * 60 + minute : -1;
    }

    private static Long dayNumber(String date) {
        int year = Integer.parseInt(date.substring(0, 4));
        if (year < 1900 || year > 9999) return null;
        GregorianCalendar calendar = new GregorianCalendar(TimeZone.getTimeZone("UTC"), Locale.ROOT);
        calendar.clear();
        calendar.setLenient(false);
        calendar.set(year, Integer.parseInt(date.substring(5, 7)) - 1,
                Integer.parseInt(date.substring(8, 10)), 0, 0, 0);
        try {
            return calendar.getTimeInMillis() / 86400000L;
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }
}
