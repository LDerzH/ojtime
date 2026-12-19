package com.ojtime.web.problem;

import com.ojtime.web.config.StorageProperties;
import com.ojtime.web.problem.entity.ProblemData;
import com.ojtime.web.problem.mapper.ProblemDataMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ProblemDataInventoryTest {
    @TempDir
    Path root;

    @Test
    void reportsMissingDataAndIncompletePairsWhileAcceptingBothAnswerSuffixes() throws IOException {
        ProblemDataMapper mapper = mock(ProblemDataMapper.class);
        StorageProperties properties = new StorageProperties();
        properties.setRoot(root.toString());
        ProblemData missing = new ProblemData();
        missing.setProblemId(1L);
        when(mapper.textDataInventory()).thenReturn(List.of(
                missing,
                createData(2L, 2, "1.in", "1.out", "2.in"),
                createData(3L, 2, "1.in", "1.out", "2.in", "2.ans", "config.yaml"),
                createData(4L, 2, "1.in", "1.ans")
        ));
        assertEquals(List.of(1L, 2L, 4L), new ProblemDataStorageService(mapper, properties).textProblemsWithDataIssues());
    }

    private ProblemData createData(long id, int count, String... files) throws IOException {
        String path = "problem/" + id + "/v1";
        Path dir = Files.createDirectories(root.resolve(path));
        for (String file : files) Files.createFile(dir.resolve(file));
        ProblemData data = new ProblemData();
        data.setProblemId(id);
        data.setStoragePath(path);
        data.setCaseCount(count);
        return data;
    }
}
