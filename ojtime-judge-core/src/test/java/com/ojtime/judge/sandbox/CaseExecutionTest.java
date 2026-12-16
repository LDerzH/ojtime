package com.ojtime.judge.sandbox;

import com.ojtime.judge.enums.JudgeStatus;
import com.ojtime.judge.model.CaseResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Timeout(10)
class CaseExecutionTest {

    @Test
    void idleWorkerRunsConcurrentlyAndResultsKeepOriginalOrder() throws IOException {
        CountDownLatch helperStarted = new CountDownLatch(1);
        CountDownLatch primaryStarted = new CountDownLatch(1);
        AtomicInteger helpers = new AtomicInteger();
        try (var worker = Executors.newSingleThreadExecutor()) {
            List<CaseResult> results = CaseExecution.run(4, index -> {
                primaryStarted.countDown();
                await(helperStarted);
                return result(index);
            }, index -> {
                helpers.incrementAndGet();
                helperStarted.countDown();
                await(primaryStarted);
                return result(index);
            }, task -> {
                worker.execute(task);
                return true;
            });
            assertEquals(List.of(1, 2, 3, 4), results.stream().map(CaseResult::getCaseIdx).toList());
            assertTrue(helpers.get() >= 1);
            assertEquals(50, IsolateSandbox.aggregate(results, new int[]{25, 25, 25, 25}, List.of()).getScore());
        }
    }

    @Test
    void whenAnotherSubmissionNeedsTheWorkerAllCasesStayOnThePrimary() throws IOException {
        List<CaseResult> results = CaseExecution.run(4, CaseExecutionTest::result,
                index -> { throw new AssertionError("helper must stay idle"); }, task -> false);
        assertEquals(List.of(1, 2, 3, 4), results.stream().map(CaseResult::getCaseIdx).toList());
    }

    @Test
    void primaryFailureWaitsForTheRunningHelperToFinish() {
        CountDownLatch helperStarted = new CountDownLatch(1);
        CountDownLatch continueHelper = new CountDownLatch(1);
        AtomicInteger finished = new AtomicInteger();
        try (var worker = Executors.newSingleThreadExecutor()) {
            assertThrows(IOException.class, () -> CaseExecution.run(2, index -> {
                await(helperStarted);
                continueHelper.countDown();
                throw new IOException("primary failed");
            }, index -> {
                helperStarted.countDown();
                await(continueHelper);
                finished.incrementAndGet();
                return result(index);
            }, task -> {
                worker.execute(task);
                return true;
            }));
            assertEquals(1, finished.get());
        }
    }

    private static CaseResult result(int index) {
        JudgeStatus status = index % 2 == 0 ? JudgeStatus.AC : JudgeStatus.TLE;
        return new CaseResult(index + 1, status, 10, 1024, null);
    }

    private static void await(CountDownLatch latch) {
        try {
            assertTrue(latch.await(4, TimeUnit.SECONDS));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AssertionError(e);
        }
    }
}
