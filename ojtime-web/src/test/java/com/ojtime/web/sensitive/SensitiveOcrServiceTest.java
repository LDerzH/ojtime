package com.ojtime.web.sensitive;

import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.auth.perm.PermissionService;
import com.ojtime.web.sensitive.dto.OcrTestResultVO;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.AbstractExecutorService;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * {@link SensitiveOcrService} 单测：异步投递不阻塞、关闭跳过、失败放行、命中转交词库、测试连接。
 */
class SensitiveOcrServiceTest {

    private SensitiveOcrClient client;
    private SensitiveWordService wordService;
    private SensitiveSettings settings;
    private RecordingExecutor executor;

    /** 记录投递任务、可手动运行的 Executor（证明投递不阻塞）。 */
    static final class RecordingExecutor extends AbstractExecutorService {
        final List<Runnable> tasks = new CopyOnWriteArrayList<>();
        boolean autoRun = false;

        @Override
        public void execute(Runnable command) {
            if (autoRun) {
                command.run();
            } else {
                tasks.add(command);
            }
        }

        @Override
        public void shutdown() {
        }

        @Override
        public List<Runnable> shutdownNow() {
            return List.of();
        }

        @Override
        public boolean isShutdown() {
            return false;
        }

        @Override
        public boolean isTerminated() {
            return false;
        }

        @Override
        public boolean awaitTermination(long timeout, TimeUnit unit) {
            return true;
        }
    }

    @BeforeEach
    void setUp() {
        client = mock(SensitiveOcrClient.class);
        wordService = mock(SensitiveWordService.class);
        settings = mock(SensitiveSettings.class);
        executor = new RecordingExecutor();
        CurrentUser cu = new CurrentUser(1L, "admin", 100, 0, Set.of(PermKeys.SENSITIVE_MANAGE));
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(cu, null, List.of()));
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private SensitiveOcrService service() {
        return new SensitiveOcrService(client, wordService, settings, executor);
    }

    private static SensitiveSettings.OcrCfg cfg(boolean enabled) {
        return new SensitiveSettings.OcrCfg(enabled, "ark", "https://ark/api/v3", "doubao-lite", "key", 5000, "p");
    }

    @Test
    void submitDoesNotRunOcrSynchronously() {
        SensitiveOcrService svc = service();
        svc.submitImage(7L, "file", "hash1", new byte[]{1, 2}, "image/png");
        // 投递即返回：尚未调用 OCR，任务已入队
        assertThat(executor.tasks).hasSize(1);
        verify(client, never()).recognize(any(), any(), anyString());
    }

    @Test
    void queuedTaskScansRecognizedText() {
        when(settings.loadOcr()).thenReturn(cfg(true));
        when(client.recognize(any(), any(), anyString()))
                .thenReturn(new SensitiveOcrClient.Result(true, "caonima 群123", null));
        SensitiveOcrService svc = service();
        svc.submitImage(7L, "file", "hash1", new byte[]{1, 2}, "image/png");
        executor.tasks.get(0).run();
        verify(client).recognize(any(), any(), anyString());
        verify(wordService).scanImageText(7L, "file", "caonima 群123");
    }

    @Test
    void disabledSkipsOcr() {
        when(settings.loadOcr()).thenReturn(cfg(false));
        SensitiveOcrService svc = service();
        svc.submitImage(7L, "file", "h", new byte[]{1}, "image/png");
        executor.tasks.get(0).run();
        verify(client, never()).recognize(any(), any(), anyString());
        verify(wordService, never()).scanImageText(any(), anyString(), anyString());
    }

    @Test
    void ocrFailureIsFailOpen() {
        when(settings.loadOcr()).thenReturn(cfg(true));
        when(client.recognize(any(), any(), anyString()))
                .thenReturn(new SensitiveOcrClient.Result(false, "", "TIMEOUT"));
        SensitiveOcrService svc = service();
        svc.submitImage(7L, "file", "h", new byte[]{1}, "image/png");
        executor.tasks.get(0).run();
        verify(wordService, never()).scanImageText(any(), anyString(), anyString());
    }

    @Test
    void nonImageIsSkipped() {
        SensitiveOcrService svc = service();
        svc.submitImage(7L, "myfile", "h", new byte[]{1}, "application/pdf");
        assertThat(executor.tasks).isEmpty();
    }

    @Test
    void emptyBytesSkipped() {
        SensitiveOcrService svc = service();
        svc.submitImage(7L, "file", "h", new byte[0], "image/png");
        assertThat(executor.tasks).isEmpty();
    }

    @Test
    void scannedHashNotResubmittedForWork() {
        when(settings.loadOcr()).thenReturn(cfg(true));
        when(client.recognize(any(), any(), anyString()))
                .thenReturn(new SensitiveOcrClient.Result(true, "文字", null));
        SensitiveOcrService svc = service();
        svc.submitImage(7L, "file", "samehash", new byte[]{1}, "image/png");
        executor.tasks.get(0).run();
        assertThat(executor.tasks).hasSize(1);
        // 第二次同图：直接跳过，不再入队
        svc.submitImage(7L, "file", "samehash", new byte[]{1}, "image/png");
        assertThat(executor.tasks).hasSize(1);
    }

    @Test
    void testConnectionUsesSavedKeyWhenOverrideBlank() {
        when(settings.loadOcr()).thenReturn(cfg(true));
        when(client.recognize(any(), any(), anyString()))
                .thenReturn(new SensitiveOcrClient.Result(true, "hello", null));
        OcrTestResultVO vo = service().testConnection(Map.of("sensitive.ocr.model", "doubao-pro"));
        assertThat(vo.isOk()).isTrue();
        assertThat(vo.getModel()).isEqualTo("doubao-pro");
        assertThat(vo.getMessage()).contains("连接成功");
        ArgumentCaptor<SensitiveSettings.OcrCfg> cap = ArgumentCaptor.forClass(SensitiveSettings.OcrCfg.class);
        verify(client).recognize(cap.capture(), any(), eq("image/png"));
        assertThat(cap.getValue().apiKey()).isEqualTo("key");
        assertThat(cap.getValue().model()).isEqualTo("doubao-pro");
    }

    @Test
    void testConnectionWithoutKeyReportsFailure() {
        when(settings.loadOcr()).thenReturn(
                new SensitiveSettings.OcrCfg(true, "ark", "https://ark/api/v3", "m", "", 5000, "p"));
        OcrTestResultVO vo = service().testConnection(null);
        assertThat(vo.isOk()).isFalse();
        assertThat(vo.getMessage()).contains("未配置 API Key");
        verify(client, never()).recognize(any(), any(), anyString());
    }

    @Test
    void mergeKeepsBaseWhenOverridesBlank() {
        SensitiveSettings base = mock(SensitiveSettings.class);
        SensitiveOcrService svc = new SensitiveOcrService(client, wordService, base, executor);
        SensitiveSettings.OcrCfg b = cfg(true);
        SensitiveSettings.OcrCfg m = svc.merge(b, Map.of("sensitive.ocr.timeoutMs", "8000"));
        assertThat(m.timeoutMs()).isEqualTo(8000);
        assertThat(m.apiKey()).isEqualTo("key");
        assertThat(m.model()).isEqualTo("doubao-lite");
    }

    @Test
    void failureNotCachedAllowsRetry() {
        when(settings.loadOcr()).thenReturn(cfg(true));
        when(client.recognize(any(), any(), anyString()))
                .thenReturn(new SensitiveOcrClient.Result(false, "", "TIMEOUT"))
                .thenReturn(new SensitiveOcrClient.Result(true, "text", null));
        List<Runnable> tasks = new ArrayList<>();
        SensitiveOcrService svc = service();
        svc.submitImage(7L, "file", "h2", new byte[]{1}, "image/png");
        executor.tasks.get(0).run();
        // 失败未缓存 → 再次投递仍入队（可重试）
        svc.submitImage(7L, "file", "h2", new byte[]{1}, "image/png");
        assertThat(executor.tasks).hasSize(2);
        executor.tasks.get(1).run();
        verify(wordService).scanImageText(7L, "file", "text");
        assertThat(tasks).isEmpty();
    }
}
