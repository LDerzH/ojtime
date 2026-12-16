package com.ojtime.judge.model;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class JudgeRequestTimeLimitTest {

    @Test
    void preservesTheExistingMultiplierWhenExtraGraceIsOff() {
        JudgeRequest request = new JudgeRequest("cpp", "", null, 1000, 262144, "diff");
        request.setToleranceFactor(1.5);
        assertEquals(1500, request.effectiveTimeLimitMs());
    }

    @Test
    void calculatesGraceFromTheOriginalProblemLimit() {
        JudgeRequest request = new JudgeRequest("cpp", "", null, 1000, 262144, "diff");
        request.setTimeGracePercent(5);
        assertEquals(1050, request.effectiveTimeLimitMs());

        request.setToleranceFactor(1.5);
        assertEquals(1550, request.effectiveTimeLimitMs());
    }

    @Test
    void appliesBothBoundsToEnabledGrace() {
        JudgeRequest shortLimit = new JudgeRequest("cpp", "", null, 100, 262144, "diff");
        JudgeRequest longLimit = new JudgeRequest("cpp", "", null, 4000, 262144, "diff");
        shortLimit.setTimeGracePercent(5);
        longLimit.setTimeGracePercent(5);
        assertEquals(110, shortLimit.effectiveTimeLimitMs());
        assertEquals(4100, longLimit.effectiveTimeLimitMs());
    }
}
