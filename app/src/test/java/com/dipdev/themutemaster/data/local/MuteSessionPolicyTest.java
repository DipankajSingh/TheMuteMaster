package com.dipdev.themutemaster.data.local;
import org.junit.Test;

public class MuteSessionPolicyTest {
    @Test public void sessionPolicyRegressions() {
        MuteSessionPolicyCheck.runAll();
    }
}
