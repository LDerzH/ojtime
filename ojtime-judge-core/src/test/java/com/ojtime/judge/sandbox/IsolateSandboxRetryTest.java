package com.ojtime.judge.sandbox;

import com.ojtime.judge.enums.JudgeStatus;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IsolateSandboxRetryTest {

    @Test
    void cpuTimeoutStopsAtTheEffectiveLimit() {
        assertFalse(IsolateSandbox.shouldRetryCase(JudgeStatus.TLE, 6102, 6000, 1, 2));
        assertFalse(IsolateSandbox.shouldRetryCase(JudgeStatus.TLE, 6000, 6000, 1, 2));
    }

    @Test
    void wallTimeoutCanRetryOnceWhenEnabled() {
        assertTrue(IsolateSandbox.shouldRetryCase(JudgeStatus.TLE, 5999, 6000, 1, 2));
        assertFalse(IsolateSandbox.shouldRetryCase(JudgeStatus.TLE, 5999, 6000, 2, 2));
        assertFalse(IsolateSandbox.shouldRetryCase(JudgeStatus.TLE, 5999, 6000, 1, 0));
    }

    @Test
    void memoryLimitUsesConfiguredBudgetAndOtherVerdictsStop() {
        assertTrue(IsolateSandbox.shouldRetryCase(JudgeStatus.MLE, 250, 6000, 2, 2));
        assertFalse(IsolateSandbox.shouldRetryCase(JudgeStatus.MLE, 250, 6000, 3, 2));
        assertFalse(IsolateSandbox.shouldRetryCase(JudgeStatus.WA, 250, 6000, 1, 2));
    }
}
