package com.ojtime.web.audit;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link AuditSummary} 测试（阶段91）：按动作 + 详情拼一句话摘要，容错回退。
 */
class AuditSummaryTest {

    @Test
    void 金币调整为用户加发金币() {
        String detail = "{\"args\":[11,5,\"审计验证\",1],\"durationMs\":1}";
        String s = AuditSummary.build("coin.adjust", true, "user", "11",
                null, "stu01", "stu01（张三）", null, null, detail);
        assertEquals("向用户 stu01 发放 5 哇点（理由：审计验证）", s);
    }

    @Test
    void 金币调整负数显示扣除() {
        String detail = "{\"args\":[11,-3,\"违规扣分\",1]}";
        String s = AuditSummary.build("coin.adjust", true, "user", "11",
                null, "stu01", "stu01", null, null, detail);
        assertEquals("向用户 stu01 扣除 3 哇点（理由：违规扣分）", s);
    }

    @Test
    void 题目更新用pid与标题() {
        String detail = "{\"args\":[1559,{\"title\":\"乘法问题\"}],\"before\":{\"pid\":\"1001\",\"title\":\"乘法问题\"}}";
        String s = AuditSummary.build("problem.update", true, "problem", "1559",
                null, null, null, "1001", "乘法问题", detail);
        assertEquals("修改题目 1001《乘法问题》", s);
    }

    @Test
    void 题目未反查到pid时用targetId兜底() {
        String detail = "{\"args\":[{\"pid\":\"1002\",\"title\":\"A+B\"}],\"result\":{\"id\":1600}}";
        // 未解析到 pid / title（模拟已删或未反查到）→ pid 用 targetId 兜底、标题用 targetName
        String s = AuditSummary.build("problem.create", true, "problem", "1600",
                "A+B", null, null, null, null, detail);
        assertEquals("新建题目 1600《A+B》", s);
    }

    @Test
    void 重置用户密码() {
        String s = AuditSummary.build("user.password.reset", true, "user", "stu01",
                "stu01", "stu01", "stu01", null, null, "{\"password\":\"***\"}");
        assertEquals("重置用户 stu01 的密码", s);
    }

    @Test
    void 发放订单带商品名() {
        String detail = "{\"args\":[12],\"before\":{\"id\":12,\"goodsName\":\"笔记本\"}}";
        String s = AuditSummary.build("shop.order.fulfill", true, "order", "12",
                null, null, null, null, null, detail);
        assertEquals("发放订单 #12（商品：笔记本）", s);
    }

    @Test
    void 登录失败带原因() {
        String s = AuditSummary.build("auth.login.fail", false, "auth", "stu01",
                "stu01", null, null, null, null, "{\"reason\":\"密码错误\"}");
        assertEquals("（失败）登录失败：密码错误", s);
    }

    @Test
    void 失败请求带前缀() {
        String s = AuditSummary.build("problem.delete", false, "problem", "1559",
                "乘法问题", null, null, "1001", "乘法问题", "{}");
        assertEquals("（失败）删除题目 1001《乘法问题》", s);
    }

    @Test
    void 系统设置带变更项数() {
        String detail = "{\"args\":[{\"site.name\":\"x\"}],\"changedKeys\":[\"site.name\",\"site.desc\"]}";
        String s = AuditSummary.build("system.setting.update", true, "setting", null,
                null, null, null, null, null, detail);
        assertEquals("保存系统设置（2 项）", s);
    }

    @Test
    void 未知动作回退到中文名() {
        String s = AuditSummary.build("unknown.action", true, null, null,
                null, null, null, null, null, null);
        assertEquals("unknown.action", s);
    }

    @Test
    void 空或非法详情不崩溃() {
        assertFalse(AuditSummary.build("auth.login", true, "auth", "a", "a", null, null, null, null, null).isBlank());
        assertFalse(AuditSummary.build("auth.login", true, "auth", "a", "a", null, null, null, null, "not-json").isBlank());
        assertTrue(AuditSummary.build("auth.login", true, null, null, null, null, null, null, null, null).contains("登录"));
    }
    @Test
    void 读取历史请求中的处理理由和失败信息() {
        var detail = AuditSummary.parse("""
                {"args":[21,{"action":"warn","reason":"不符合讨论规则"}],"error":"IllegalArgumentException: 已处理"}
                """);
        assertEquals("不符合讨论规则", AuditSummary.reason("report.handle", detail));
        assertEquals("IllegalArgumentException: 已处理", AuditSummary.failure(detail));
        assertEquals("材料不全", AuditSummary.reason("award.review",
                AuditSummary.parse("""
                        {"args":[9,"rejected","材料不全"]}
                        """)));
    }
}
