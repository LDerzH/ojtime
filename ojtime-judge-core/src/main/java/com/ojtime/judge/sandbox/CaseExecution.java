package com.ojtime.judge.sandbox;

import com.ojtime.judge.model.CaseResult;

import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.Predicate;

/** Uses at most one idle judge worker in addition to the submission's own worker. */
final class CaseExecution {

    @FunctionalInterface
    interface Runner {
        CaseResult run(int index) throws IOException;
    }

    static List<CaseResult> run(int size, Runner primary, Runner secondary,
                                Predicate<Runnable> trySchedule) throws IOException {
        CaseResult[] results = new CaseResult[size];
        CompletableFuture<Void> pending = null;
        try {
            for (int i = 0; i < size; i++) {
                if (pending != null && pending.isDone()) {
                    pending.join();
                    pending = null;
                }
                if (pending == null && trySchedule != null && i + 1 < size) {
                    int next = i + 1;
                    CompletableFuture<Void> task = new CompletableFuture<>();
                    if (trySchedule.test(() -> runSecondary(secondary, results, next, task))) {
                        pending = task;
                        results[i] = primary.run(i);
                        i++;
                        continue;
                    }
                }
                results[i] = primary.run(i);
            }
            if (pending != null) {
                pending.join();
            }
            return Arrays.asList(results);
        } finally {
            // Keep the compiled files and sandbox allocation alive until the helper has cleaned up.
            if (pending != null) {
                pending.handle((ignored, failure) -> null).join();
            }
        }
    }

    private static void runSecondary(Runner runner, CaseResult[] results, int index,
                                     CompletableFuture<Void> task) {
        try {
            results[index] = runner.run(index);
            task.complete(null);
        } catch (Throwable failure) {
            task.completeExceptionally(failure);
        }
    }

    private CaseExecution() {
    }
}
