package com.ojtime.web.problem;

import com.ojtime.web.config.StorageProperties;
import com.ojtime.web.problem.entity.ProblemData;
import com.ojtime.web.problem.mapper.ProblemDataMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class ProblemDataRevisionTest {
    @TempDir Path root;

    @Test
    void atomicEditsAndRollbacksNeverTouchPublishedFilesOrOrphanVersions() throws Exception {
        var mapper = mock(ProblemDataMapper.class);
        var config = new StorageProperties();
        config.setRoot(root.toString());
        var storage = new ProblemDataStorageService(mapper, config);
        var revisions = new ProblemDataRevisionService(storage, mapper);
        var old = new ProblemData();
        old.setProblemId(1L);
        old.setVersion(1);
        old.setCaseCount(1);
        old.setCaseScores("[80]");
        old.setStoragePath("problem/1/v1");
        var original = Files.createDirectories(storage.currentDataDir(old));
        Files.writeString(original.resolve("1.out"), "old");
        when(mapper.lockProblem(1L)).thenReturn(1L);
        when(mapper.selectOne(any())).thenReturn(old);
        TransactionSynchronizationManager.initSynchronization();
        try {
            var next = revisions.beginEdit(1L);
            assertEquals(2, next.getVersion());
            assertEquals("[80]", next.getCaseScores());
            var dir = storage.currentDataDir(next);
            ProblemDataStorageService.atomicWrite(dir.resolve("1.out"), "new");
            assertEquals("old", Files.readString(original.resolve("1.out")));
            assertEquals("new", Files.readString(dir.resolve("1.out")));
            assertThrows(IllegalStateException.class, () -> revisions.reserve(next.getStoragePath()));
            assertEquals("new", Files.readString(dir.resolve("1.out")));
            TransactionSynchronizationManager.getSynchronizations().forEach(
                    sync -> sync.afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK));
            assertFalse(Files.exists(dir));
            assertEquals("old", Files.readString(original.resolve("1.out")));
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }
}
