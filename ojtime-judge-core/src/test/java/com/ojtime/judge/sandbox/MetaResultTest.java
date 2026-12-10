package com.ojtime.judge.sandbox;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * MetaResult 解析单元测试（不依赖 isolate）。
 *
 * <p>样本来自 VPS 实测 meta 输出。</p>
 */
class MetaResultTest {

    @Test
    void 解析正常结束meta() {
        MetaResult m = MetaResult.parse(
                "time:0.148\n"
                        + "time-wall:0.154\n"
                        + "max-rss:131712\n"
                        + "cg-mem:131072\n"
                        + "exitcode:0\n");
        assertEquals(148, m.getTimeMs());
        assertEquals(154, m.getWallMs());
        assertEquals(131072, m.getCgMemKb());
        assertEquals(0, m.getExitCode());
        assertEquals("", m.getStatus());
        assertFalse(m.isCgOomKilled());
    }

    @Test
    void 解析TLE() {
        MetaResult m = MetaResult.parse(
                "status:TO\nmessage:Time limit exceeded\nkilled:1\n"
                        + "time:1.098\ntime-wall:1.100\n");
        assertEquals("TO", m.getStatus());
        assertEquals(1098, m.getTimeMs());
        assertEquals(1100, m.getWallMs());
        assertEquals(0, m.getExitCode()); // 超时无 exitcode 字段，缺省为 0
    }

    @Test
    void 解析MLE() {
        MetaResult m = MetaResult.parse(
                "cg-mem:131072\ncg-oom-killed:1\nexitsig:9\nstatus:SG\nmessage:Caught fatal signal 9\n");
        assertTrue(m.isCgOomKilled());
        assertEquals(9, m.getExitSig());
        assertEquals("SG", m.getStatus());
    }

    @Test
    void 解析段错误() {
        MetaResult m = MetaResult.parse(
                "exitsig:11\nstatus:SG\nmessage:Caught fatal signal 11\n");
        assertEquals(11, m.getExitSig());
        assertEquals("SG", m.getStatus());
        assertFalse(m.isCgOomKilled());
    }

    @Test
    void 解析空内容不抛异常() {
        MetaResult m = MetaResult.parse(null);
        assertEquals("", m.getStatus());
        MetaResult m2 = MetaResult.parse("");
        assertEquals(0, m2.getExitCode());
    }
}
