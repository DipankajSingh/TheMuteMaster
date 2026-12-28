package com.dipdev.themutemaster.utils

import org.junit.Test

class AlarmSchedulerTest {
    @Test
    fun weeklyWindowRegressionChecks() {
        ScheduleWindowPolicyCheck.runAll()
    }
}
