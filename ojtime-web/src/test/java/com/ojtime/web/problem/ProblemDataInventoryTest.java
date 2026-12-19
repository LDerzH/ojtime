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
        when(mapper.textDataInventory(null)).thenReturn(List.of(
                missing,
                createData(2L, 2, "1.in", "1.out", "2.in"),
                createData(3L, 2, "1.in", "1.out", "2.in", "2.ans", "config.yaml"),
                createData(4L, 2, "1.in", "1.ans")
        ));
        var service = new ProblemDataStorageService(mapper, properties);
        var issues = service.textDataIssues(null);
        assertEquals(List.of(1L, 2L, 4L), List.copyOf(issues.keySet()));
        assertEquals("未上传测试数据", issues.get(1L));
        assertEquals("第 2 组缺少答案", issues.get(2L));
        assertEquals("登记 2 组，实际 1 组", issues.get(4L));
        assertEquals(java.util.Map.of(), service.textDataIssues(List.of()));
    }

    @Test
    void checksOnlySelectedIdsAndReportsInvalidNumbersOrOrphans() throws IOException {
        ProblemDataMapper mapper = mock(ProblemDataMapper.class);
        StorageProperties properties = new StorageProperties();
        properties.setRoot(root.toString());
        var ids = List.of(2L, 3L, 4L, 5L, 6L);
        when(mapper.textDataInventory(ids)).thenReturn(List.of(
                createData(2L, 1, "1.in", "1.out", "2.ans"),
                createData(3L, 1, "1.in", "1.out", "01.in"),
                createData(4L, 1, "99999999999.in"),
                createData(5L, 1, "foo.in", "config.yml"),
                createData(6L, 1, "2.in", "2.ans", "2.out")));
        var service = new ProblemDataStorageService(mapper, properties);
        var issues = service.textDataIssues(ids);
        assertEquals(4, issues.size());
        assertEquals("第 2 组缺少输入", issues.get(2L));
        assertEquals("第 1 组输入编号重复", issues.get(3L));
        assertEquals("测试点编号超出范围", issues.get(4L));
        assertEquals("没有可判分的测试点", issues.get(5L));
        var inventory = com.ojtime.judge.sandbox.TestCaseFiles.scan(root.resolve("problem/6/v1"));
        assertEquals("2.out", inventory.pairs().getFirst().answer().getFileName().toString());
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
