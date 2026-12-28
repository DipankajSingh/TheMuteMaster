package com.dipdev.themutemaster.data.local;

import java.util.Collections;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** Pure per-channel policy. Android IO and persistence are handled by MuteStateManager. */
public final class MuteSessionPolicy {
    private MuteSessionPolicy() {}

    public static final class ChannelState {
        public final Integer original;
        public final Integer applied;
        public final Set<String> overridden;

        public ChannelState(Integer original, Integer applied, Set<String> overridden) {
            this.original = original;
            this.applied = applied;
            this.overridden = Collections.unmodifiableSet(new HashSet<>(overridden));
        }

        public static ChannelState empty() {
            return new ChannelState(null, null, Collections.emptySet());
        }
    }

    public static final class Plan {
        public final ChannelState state;
        public final Integer target;
        Plan(ChannelState state, Integer target) {
            this.state = state;
            this.target = target;
        }
    }

    /**
     * A manual change relinquishes ownership for the rules already active on this channel.
     * A newly entered rule is NOT suppressed by an old override. Duplicate ENTER never
     * creates a new session. EXIT prunes the override so a later ENTER starts fresh.
     * Lower values mean stricter modes (ringer) or lower volume (media).
     */
    public static Plan plan(ChannelState old, Set<String> previousTargets,
                            Map<String, Integer> targets, int actual,
                            boolean keepStricterOriginal) {
        Set<String> suppressed = new HashSet<>(old.overridden);
        Integer original = old.original;
        Integer applied = old.applied;
        if (applied != null && actual != applied) {
            suppressed.addAll(previousTargets);
            original = null;
            applied = null;
        }
        suppressed.retainAll(targets.keySet());
        Integer desired = null;
        for (Map.Entry<String, Integer> entry : targets.entrySet()) {
            if (!suppressed.contains(entry.getKey())) {
                desired = desired == null ? entry.getValue() : Math.min(desired, entry.getValue());
            }
        }
        if (desired == null) {
            Integer restore = original != null && applied != null && actual == applied
                    && actual != original ? original : null;
            return new Plan(new ChannelState(null, null, suppressed), restore);
        }
        if (original == null) original = actual;
        if (keepStricterOriginal) desired = Math.min(desired, original);
        return new Plan(new ChannelState(original, desired, suppressed),
                actual == desired ? null : desired);
    }
}
