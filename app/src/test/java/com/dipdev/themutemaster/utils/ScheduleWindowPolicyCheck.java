package com.dipdev.themutemaster.utils;

import java.util.Calendar;
import java.util.TimeZone;
import static com.dipdev.themutemaster.utils.ScheduleWindowPolicy.evaluate;

public final class ScheduleWindowPolicyCheck {
    private static int checks;
    private static Calendar time(String zone, int year, int month, int day, int hour, int min) {
        Calendar c = Calendar.getInstance(TimeZone.getTimeZone(zone));
        c.clear();
        c.set(year, month - 1, day, hour, min, 0);
        return c;
    }
    private static Calendar t(int day, int hour, int min) {
        return time("Asia/Kolkata", 2026, 12, day, hour, min);
    }
    private static long ms(Calendar at) { return at.getTimeInMillis(); }
    private static void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
        checks++;
    }
    public static void runAll() {
        checks=0;
        // Dec 25, 2026 is Friday; the overnight end belongs to Saturday.
        var pre = evaluate(t(25, 21, 59),1320,360,"5");
        check(!pre.active && pre.nextStartMillis == ms(t(25,22,0)), "Friday start");
        check(pre.nextEndMillis == ms(t(26,6,0)), "Saturday end paired with Friday");
        check(evaluate(t(25,22,0),1320,360,"5").active, "inclusive start");
        check(evaluate(t(26,5,59),1320,360,"5").active, "overnight active Saturday");
        var end = evaluate(t(26,6,0),1320,360,"5");
        check(!end.active, "exclusive end");
        check(end.nextStartMillis == ms(time("Asia/Kolkata",2027,1,1,22,0)), "next Friday");
        check(!evaluate(t(26,23,0),1320,360,"5").active, "Saturday evening inactive");
        check(evaluate(t(28,5,0),1320,360,"7").active,"Sunday rolls into Monday");
        check(evaluate(t(25,10,0),540,1020,"5").active,"same-day active");
        check(!evaluate(t(25,17,0),540,1020,"5").active,"delayed start after end is inactive");
        check(evaluate(t(26,5,0),1320,360,"1,2,3,4,5,6,7").active,"daily overnight");
        var invalid=evaluate(t(25,13,0),120,120,"5");
        check(!invalid.active && invalid.nextStartMillis == null && invalid.nextEndMillis == null,"equal time rejected");
        check(evaluate(t(25,13,0),-1,120,"5").nextStartMillis == null,"invalid time rejected");
        check(evaluate(t(25,13,0),120,150,"0,8,9,bad").nextEndMillis==null,"invalid days");
        check(evaluate(t(25,10,0),540,1020,"bad, 5").active,"valid day survives mixed input");
        var spring=evaluate(time("America/New_York",2027,3,14,1,45),150,240,"7");
        check(!spring.active && spring.nextStartMillis == ms(time("America/New_York",2027,3,14,3,30)),"spring gap moves start forward");
        check(spring.nextEndMillis == ms(time("America/New_York",2027,3,14,4,0)),"spring gap end");
        var collapse=evaluate(time("America/New_York",2027,3,14,1,0),150,195,"7");
        check(collapse.nextStartMillis == ms(time("America/New_York",2027,3,21,2,30)),"inverted spring interval skipped");
        var fall=evaluate(time("America/New_York",2027,11,7,0,30),60,120,"7");
        check(fall.nextEndMillis == ms(time("America/New_York",2027,11,7,2,0)), "fall overlap end");
        check(!evaluate(t(27,12,0),540,1020,"").active,"empty days inactive");
    }
    public static void main(String[] args) {
        runAll();
        System.out.println("PASS: "+checks+" schedule-window policy checks");
    }
}
