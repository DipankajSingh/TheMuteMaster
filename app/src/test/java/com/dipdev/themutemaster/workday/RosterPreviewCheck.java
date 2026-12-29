package com.dipdev.themutemaster.workday;

public final class RosterPreviewCheck {
    private static int checks;
    public static void main(String[] args) { runAll(); System.out.println(checks + " roster checks passed"); }
    private static void check(boolean result) { checks++; if (!result) throw new AssertionError("check " + checks); }
    private static void invalid(String input) {
        RosterPreview.Result result = RosterPreview.parse(input);
        check(!result.isValid() && !result.errors.isEmpty() && result.shifts.isEmpty());
    }
    public static void runAll() {
        checks = 0;
        RosterPreview.Result valid = RosterPreview.parse("2027-01-03 OFF\r\n2027-01-01 22:00-06:00\n2027-01-02 06:00 - 14:00");
        check(valid.isValid() && valid.shifts.size() == 3);
        check(valid.shifts.get(0).date.equals("2027-01-01") && valid.shifts.get(0).overnight);
        check(!valid.shifts.get(1).overnight && valid.shifts.get(2).off);
        check(RosterPreview.parse("2028-02-29 06:00-15:00").isValid());
        check(RosterPreview.parse("2027-01-01 22:00-06:00\n2027-01-02 off").isValid());
        check(RosterPreview.parse("2027-01-01 OFF\n2027-01-14 OFF").isValid());
        check(RosterPreview.parse("\n2027-01-01 OFF\n\n").isValid());
        invalid(null); invalid(" "); invalid("2027-02-29 OFF"); invalid("2027-04-31 OFF");
        invalid("2027-00-10 OFF"); invalid("2027-01-01 24:00-06:00");
        invalid("2027-01-01 06:60-15:00"); invalid("2027-01-01 06:00-06:00");
        invalid("01/02/2027 OFF"); invalid("2027-01-01 6am-3pm");
        invalid("2027-01-01 OFF\n2027-01-01 06:00-15:00");
        invalid("2027-01-01 22:00-06:00\n2027-01-02 05:59-15:00");
        invalid("2027-01-01 OFF\n2027-01-15 OFF");
        invalid("2027-01-01 06:00-15:00\nunknown");
        invalid(new String(new char[4097]).replace('\0', 'x'));
        StringBuilder tooMany = new StringBuilder();
        for (int i=1; i<=15; i++) tooMany.append(String.format(java.util.Locale.ROOT, "2027-01-%02d OFF\n", i));
        invalid(tooMany.toString());
    }
}
