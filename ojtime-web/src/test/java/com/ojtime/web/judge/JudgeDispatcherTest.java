package com.ojtime.web.judge;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.ojtime.web.setting.SystemSettingService;
import com.ojtime.web.record.entity.Record;
import com.ojtime.web.record.mapper.RecordMapper;

import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link JudgeDispatcher} 内部纯逻辑测试。
 *
 * <p>JudgeDispatcher 的多数方法依赖 mapper（需 DB），这里只通过反射覆盖其
 * <b>不触碰数据库/存储配置</b> 的纯函数：分数格式化 {@code formatScore}、
 * 测试点标准答案发现 {@code discoverExpectedOutputs}、超时文案 {@code timeoutDisplay}。
 * 构造器全部传 null（这些纯函数不会解引用依赖）。</p>
 */
class JudgeDispatcherTest {

    private static final JudgeDispatcher DISPATCHER =
            new JudgeDispatcher(null, null, null, null, null, null, null, null, null, null, null, null);

    private static Method privateMethod(String name, Class<?>... params) {
        try {
            Method m = JudgeDispatcher.class.getDeclaredMethod(name, params);
            m.setAccessible(true);
            return m;
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    @Test
    void 整数分格式化为无小数() throws Exception {
        Method m = privateMethod("formatScore", double.class);
        assertEquals("3", m.invoke(null, 3.0));
        assertEquals("0", m.invoke(null, 0.0));
        assertEquals("100", m.invoke(null, 100.0));
    }

    @Test
    void 小数分保留小数() throws Exception {
        Method m = privateMethod("formatScore", double.class);
        assertEquals("1.5", m.invoke(null, 1.5));
        assertEquals("2.25", m.invoke(null, 2.25));
    }

    @Test
    void 标准答案按序号数值升序发现并读内容(@TempDir Path dir) throws Exception {
        Files.writeString(dir.resolve("10.out"), "ten", StandardCharsets.UTF_8);
        Files.writeString(dir.resolve("2.out"), "two", StandardCharsets.UTF_8);
        Files.writeString(dir.resolve("1.out"), "one", StandardCharsets.UTF_8);
        // 干扰文件：.in、非 N.out 命名
        Files.writeString(dir.resolve("1.in"), "input", StandardCharsets.UTF_8);
        Files.writeString(dir.resolve("data.out"), "junk", StandardCharsets.UTF_8);

        Method m = privateMethod("discoverExpectedOutputs", Path.class);
        @SuppressWarnings("unchecked")
        List<String> out = (List<String>) m.invoke(DISPATCHER, dir);

        assertEquals(3, out.size());
        assertEquals("one", out.get(0));
        assertEquals("two", out.get(1));
        assertEquals("ten", out.get(2));
    }

    @Test
    void 目录不存在时返回空列表(@TempDir Path dir) throws Exception {
        Method m = privateMethod("discoverExpectedOutputs", Path.class);
        @SuppressWarnings("unchecked")
        List<String> out = (List<String>) m.invoke(DISPATCHER, dir.resolve("not-exist"));
        assertTrue(out.isEmpty());
    }

    @Test
    void null目录返回空列表() throws Exception {
        Method m = privateMethod("discoverExpectedOutputs", Path.class);
        @SuppressWarnings("unchecked")
        List<String> out = (List<String>) m.invoke(DISPATCHER, (Object) null);
        assertTrue(out.isEmpty());
    }

    @Test
    void 超时文案整分钟显示分钟() throws Exception {
        JudgeDispatcher d = withJudgingTimeout(600_000L);
        Method m = privateMethod("timeoutDisplay");
        assertEquals("10 分钟", m.invoke(d));
    }

    @Test
    void 超时文案非整分钟显示秒() throws Exception {
        Method m = privateMethod("timeoutDisplay");
        JudgeDispatcher d = withJudgingTimeout(90_000L);
        assertEquals("90 秒", m.invoke(d));

        JudgeDispatcher d2 = withJudgingTimeout(500L);
        assertEquals("1 秒", m.invoke(d2));
    }

    @Test
    void waitingSubmissionTakesPriorityOverAnExtraCase() throws Exception {
        RecordMapper records = mock(RecordMapper.class);
        when(records.selectOneWaiting()).thenReturn(new Record());
        JudgeDispatcher dispatcher = new JudgeDispatcher(records, null, null, null, null, null,
                null, null, null, null, null, null);
        var running = JudgeDispatcher.class.getDeclaredField("running");
        running.setAccessible(true);
        ((AtomicBoolean) running.get(dispatcher)).set(true);
        var queue = JudgeDispatcher.class.getDeclaredField("spareCases");
        queue.setAccessible(true);
        @SuppressWarnings("unchecked")
        var handoffs = (SynchronousQueue<Runnable>) queue.get(dispatcher);
        try (var worker = java.util.concurrent.Executors.newSingleThreadExecutor()) {
            var helper = worker.submit(handoffs::take);
            Method offer = privateMethod("tryScheduleSpareCase", Runnable.class);
            try {
                Runnable testCase = () -> { };
                assertFalse((boolean) offer.invoke(dispatcher, testCase));
                assertFalse(helper.isDone());
            } finally {
                helper.cancel(true);
            }
        }
    }

    /**
     * 171：超时阈值改为运行时从系统设置动态读取（{@code judge.judgingTimeoutMs}），
     * 故此用 mock 注入指定值后校验文案。
     */
    private static JudgeDispatcher withJudgingTimeout(long ms) {
        SystemSettingService s = org.mockito.Mockito.mock(SystemSettingService.class);
        org.mockito.Mockito.when(s.getJudgeJudgingTimeoutMs(org.mockito.ArgumentMatchers.anyLong()))
                .thenReturn(ms);
        return new JudgeDispatcher(null, null, null, null, null, null, null, null, null, s, null, null);
    }
}
