package com.ojtime.judge.score;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * {@link CaseScoreAllocator} 单元测试：覆盖整除 / 有余数 / 余数给后点 / 1 点 / 0 点 /
 * 总分 0 / 总分小于点数 / 显式值优先 / 长度不符回退。
 */
class CaseScoreAllocatorTest {

    @Test
    void exactDivision_evenScores() {
        assertArrayEquals(new int[]{50, 50}, CaseScoreAllocator.allocate(100, 2));
        assertArrayEquals(new int[]{25, 25, 25, 25}, CaseScoreAllocator.allocate(100, 4));
        assertArrayEquals(new int[]{20, 20, 20, 20, 20}, CaseScoreAllocator.allocate(100, 5));
    }

    @Test
    void remainderOne_toLastCase() {
        // 100 / 3 = 33 余 1 → 余数给最后 1 个点 → 33 + 33 + 34
        assertArrayEquals(new int[]{33, 33, 34}, CaseScoreAllocator.allocate(100, 3));
    }

    @Test
    void remainderTwo_toLastTwoCases() {
        // 100 / 7 = 14 余 2 → 最后 2 个点各 +1 → 14×5 + 15×2 = 100
        assertArrayEquals(new int[]{14, 14, 14, 14, 14, 15, 15}, CaseScoreAllocator.allocate(100, 7));
    }

    @Test
    void remainderThree_toLastThreeCases() {
        // 100 / 8 = 12 余 4 → 最后 4 个点各 +1
        int[] a = CaseScoreAllocator.allocate(100, 8);
        assertArrayEquals(new int[]{12, 12, 12, 12, 13, 13, 13, 13}, a);
        assertEquals(100, sum(a));
    }

    @Test
    void singleCase_getsFullTotal() {
        assertArrayEquals(new int[]{100}, CaseScoreAllocator.allocate(100, 1));
    }

    @Test
    void zeroCases_emptyArray() {
        assertArrayEquals(new int[0], CaseScoreAllocator.allocate(100, 0));
        assertArrayEquals(new int[0], CaseScoreAllocator.allocate(100, -3));
    }

    @Test
    void zeroTotal_allZero() {
        assertArrayEquals(new int[]{0, 0, 0}, CaseScoreAllocator.allocate(0, 3));
    }

    @Test
    void totalLessThanCaseCount_distributesOnesToTail() {
        // 2 / 5 = 0 余 2 → 最后 2 个点各 1，其余 0；总和仍 = 2
        int[] a = CaseScoreAllocator.allocate(2, 5);
        assertArrayEquals(new int[]{0, 0, 0, 1, 1}, a);
        assertEquals(2, sum(a));
    }

    @Test
    void negativeTotal_treatedAsZero() {
        assertArrayEquals(new int[]{0, 0}, CaseScoreAllocator.allocate(-5, 2));
    }

    @Test
    void resolve_prefersExplicitWhenLengthMatches() {
        int[] a = CaseScoreAllocator.resolve(List.of(1, 2, 3), 100, 3);
        assertArrayEquals(new int[]{1, 2, 3}, a);
        // 显式设置允许总和 != 总分（此处 6 != 100）
        assertEquals(6, sum(a));
    }

    @Test
    void resolve_fallsBackToDefaultWhenLengthMismatchOrNull() {
        assertArrayEquals(new int[]{33, 33, 34}, CaseScoreAllocator.resolve(null, 100, 3));
        assertArrayEquals(new int[]{33, 33, 34}, CaseScoreAllocator.resolve(List.of(10, 20), 100, 3));
    }

    @Test
    void resolve_nullOrNegativeEntriesTreatedAsZero() {
        int[] a = CaseScoreAllocator.resolve(java.util.Arrays.asList(5, null, -2), 100, 3);
        assertArrayEquals(new int[]{5, 0, 0}, a);
    }

    private static int sum(int[] a) {
        int s = 0;
        for (int v : a) {
            s += v;
        }
        return s;
    }
}
