package com.ojtime.web.problem;

import com.ojtime.web.common.ResourceNotFoundException;
import com.ojtime.web.problem.entity.ProblemData;
import com.ojtime.web.problem.mapper.ProblemDataMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;

/** Version the input/answer files and scoring rules together. Writers serialize on the problem. */
@Service
@Transactional(propagation = Propagation.MANDATORY)
public class ProblemDataRevisionService {
    private final ProblemDataStorageService storage;
    private final ProblemDataMapper mapper;

    public ProblemDataRevisionService(ProblemDataStorageService storage, ProblemDataMapper mapper) {
        this.storage = storage;
        this.mapper = mapper;
    }

    public void lock(Long problemId) {
        if (mapper.lockProblem(problemId) == null) throw new ResourceNotFoundException("题目不存在");
    }

    /** Never overwrite or remove an existing directory, even if a database restore left it orphaned. */
    public Path reserve(String relative) {
        Path dir = storage.resolvePath(relative);
        try {
            Files.createDirectories(dir.getParent());
            Files.createDirectory(dir);
        } catch (IOException e) {
            throw new IllegalStateException("无法创建新版本的测试数据目录，请检查存储空间及版本冲突", e);
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override public void afterCompletion(int status) {
                if (status == STATUS_ROLLED_BACK) ProblemDataStorageService.deleteQuietly(dir);
            }
        });
        return dir;
    }

    public ProblemData beginEdit(Long problemId) {
        lock(problemId);
        ProblemData original = storage.requireLatest(problemId);
        int version = Math.incrementExact(original.getVersion());
        String relative = "problem/" + problemId + "/v" + version;
        Path source = storage.currentDataDir(original);
        Path target = reserve(relative);
        try (var files = Files.list(source)) {
            for (var file : files.toList()) {
                if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
                    throw new IllegalStateException("测试数据包中含目录或链接，请重新上传");
                }
                Path copy = target.resolve(file.getFileName());
                // All edits replace a file atomically. Unchanged files need no additional data blocks.
                try {
                    Files.createLink(copy, file);
                } catch (UnsupportedOperationException | IOException e) {
                    Files.copy(file, copy);
                }
            }
        } catch (IOException e) {
            throw new IllegalStateException("复制测试数据版本失败", e);
        }
        ProblemData next = new ProblemData();
        next.setProblemId(problemId);
        next.setVersion(version);
        next.setStoragePath(relative);
        next.setCheckerType(original.getCheckerType());
        next.setSpjPath(original.getSpjPath());
        next.setScorerPath(original.getScorerPath());
        next.setCaseCount(original.getCaseCount());
        next.setCaseScores(original.getCaseScores());
        next.setSubtaskConfig(original.getSubtaskConfig());
        mapper.insert(next);
        return next;
    }
}
