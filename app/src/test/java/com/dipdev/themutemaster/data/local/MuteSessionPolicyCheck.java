package com.dipdev.themutemaster.data.local;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import static com.dipdev.themutemaster.data.local.MuteSessionPolicy.ChannelState;
import static com.dipdev.themutemaster.data.local.MuteSessionPolicy.Plan;

public final class MuteSessionPolicyCheck {
    private static final Map<String, Integer> NONE = Collections.emptyMap();
    private static final Set<String> NO_IDS = Collections.emptySet();

    private static Map<String, Integer> targets(String id, int level) {
        Map<String, Integer> result = new HashMap<>();
        result.put(id, level);
        return result;
    }

    private static void check(boolean condition, String description) {
        if (!condition) throw new AssertionError(description);
    }

    public static void runAll() {
        Map<String, Integer> zone = targets("zone", 1);
        Plan first = MuteSessionPolicy.plan(ChannelState.empty(), NO_IDS, zone, 2, true);
        check(first.target == 1 && first.state.original == 2, "initial entry mutes");

        Plan manual = MuteSessionPolicy.plan(first.state, zone.keySet(), zone, 2, true);
        check(manual.target == null && manual.state.overridden.contains("zone"), "manual override remains scoped");
        Plan duplicate = MuteSessionPolicy.plan(manual.state, zone.keySet(), zone, 2, true);
        check(duplicate.target == null, "duplicate enter doesn't override manual choice");

        Plan exit = MuteSessionPolicy.plan(duplicate.state, zone.keySet(), NONE, 2, true);
        check(exit.target == null && exit.state.overridden.isEmpty(), "exit ends override");
        Plan reentry = MuteSessionPolicy.plan(exit.state, NO_IDS, zone, 2, true);
        check(reentry.target == 1 && reentry.state.original == 2, "fresh entry re-mutes");
        Plan finalExit = MuteSessionPolicy.plan(reentry.state, zone.keySet(), NONE, 1, true);
        check(finalExit.target == 2, "normal final exit restores");

        Map<String, Integer> overlap = targets("zone", 1);
        overlap.put("schedule", 0);
        Plan stricter = MuteSessionPolicy.plan(first.state, zone.keySet(), overlap, 1, true);
        check(stricter.target == 0, "most restrictive rule wins");
        Plan strictEnds = MuteSessionPolicy.plan(stricter.state, overlap.keySet(), zone, 0, true);
        check(strictEnds.target == 1, "remaining rule recomputed on exit");
        Plan reverse = MuteSessionPolicy.plan(ChannelState.empty(), NO_IDS, overlap, 2, true);
        check(reverse.target == 0, "overlap independent of insertion order");

        Plan existingSilent = MuteSessionPolicy.plan(ChannelState.empty(), NO_IDS, zone, 0, true);
        check(existingSilent.target == null, "don't loosen pre-existing silent mode");

        Map<String, Integer> media = targets("media", 0);
        Plan mediaOnly = MuteSessionPolicy.plan(ChannelState.empty(), NO_IDS, media, 7, false);
        check(mediaOnly.target == 0, "mute media independently");
        Plan mediaRestore = MuteSessionPolicy.plan(mediaOnly.state, media.keySet(), NONE, 0, false);
        check(mediaRestore.target == 7, "restore media independently");
        Plan changedMedia = MuteSessionPolicy.plan(mediaOnly.state, media.keySet(), NONE, 4, false);
        check(changedMedia.target == null, "manual media change is never overwritten at exit");

        Map<String,Integer> newRule = targets("zone", 1);
        newRule.put("new", 0);
        Plan newSession = MuteSessionPolicy.plan(manual.state, zone.keySet(), newRule, 2, true);
        check(newSession.target == 0 && newSession.state.overridden.contains("zone")
                && !newSession.state.overridden.contains("new"), "new rule not suppressed by old override");
    }

    public static void main(String[] args) {
        runAll();
        System.out.println("PASS: 14 mute-session policy checks");
    }
}
