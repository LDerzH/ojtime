package com.ojtime.web.audit;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * 审计条目「一句话中文摘要」生成（阶段91）。
 *
 * <p>把 {@code action}（动作标识）+ {@code detail}（JSON 文本：{@code args / before / result / error}）
 * 拼成人读的一句话，供列表「摘要」列展示。</p>
 *
 * <p><b>容错优先</b>：detail 可能为 {@code null}、非 JSON、或缺字段——任何取不到的信息都逐级回退，
 * 模板匹配不到时回退到动作中文名（{@link AuditActions#labelOf}）。<b>本方法永不抛异常、永不返回空白</b>。</p>
 *
 * <p>纯函数、无外部依赖，便于单测。</p>
 */
final class AuditSummary {

    private AuditSummary() {
    }

    private static final ObjectMapper MAPPER = new ObjectMapper();

    /**
     * @param action         动作标识
     * @param success        成功 / 失败（失败时前缀「（失败）」）
     * @param targetType     目标类型（可空）
     * @param targetId       目标 id（可空）
     * @param targetName     目标名称（可空）
     * @param targetUsername 目标用户登录名（{@code targetType=user} 且已解析时非空）
     * @param targetDisplay  目标显示名（用户名（实名）），摘要里的用户标识优先用它
     * @param problemPid     题目 pid（{@code targetType=problem} 且已解析时非空）
     * @param problemTitle   题目标题（同上）
     * @param detailJson     详情 JSON 文本（可空）
     * @return 摘要文本，非空白
     */
    static String build(String action, boolean success, String targetType, String targetId,
                        String targetName, String targetUsername, String targetDisplay,
                        String problemPid, String problemTitle, String detailJson) {
        JsonNode root = parse(detailJson);
        String body = compose(action, targetType, targetId, targetName, targetUsername,
                targetDisplay, problemPid, problemTitle, root);
        if (body == null || body.isBlank()) {
            body = label(action);
        }
        return success ? body : "（失败）" + body;
    }

    // ------------------------------------------------------------------
    // 主分发
    // ------------------------------------------------------------------

    private static String compose(String action, String targetType, String targetId, String targetName,
                                  String targetUsername, String targetDisplay, String problemPid,
                                  String problemTitle, JsonNode root) {
        if (action == null || action.isBlank()) {
            return null;
        }
        String user = userName(targetUsername, targetDisplay, targetName, targetId);
        String prob = problemLabel(problemPid, problemTitle, targetName, targetId);
        String obj = objLabel(targetName, targetId);

        switch (action) {
            // ---- 题目 ----
            case "problem.create":
                return "新建题目 " + prob;
            case "problem.update":
                return "修改题目 " + prob;
            case "problem.delete":
                return "删除题目 " + prob;
            case "problem.tags.set":
                return "设置题目标签：" + prob;
            case "problem.data.upload":
                return "上传测试数据：" + prob;
            case "problem.data.write":
                return "编辑测试数据文件：" + prob;
            case "problem.data.create":
                return "新建测试数据文件：" + prob;
            case "problem.data.delete":
                return "删除测试数据文件：" + prob;
            case "problem.checker.upload":
                return "上传 checker：" + prob;
            case "problem.interactor.upload":
                return "上传交互器：" + prob;
            case "judge.rejudge.problem":
                return "整题重测：" + prob;
            case "judge.rejudge.record":
                return "重测提交记录 #" + id(targetId);

            // ---- 标签 ----
            case "tag.create":
                return "新建标签 " + obj;
            case "tag.update":
                return "编辑标签 " + obj;
            case "tag.category":
                return "调整标签分类：" + obj;
            case "tag.delete":
                return "删除标签 " + obj;

            // ---- 用户 ----
            case "user.create":
                return "新建用户 " + user;
            case "user.update":
                return "编辑用户 " + user;
            case "user.password.reset":
                return "重置用户 " + user + " 的密码";
            case "user.grade.batch":
                return "批量设置用户年级";
            case "user.roles.set":
                return "设置用户 " + user + " 的角色";
            case "user.roles.batch":
                return "批量设置用户角色";
            case "user.import":
                return "批量导入用户";

            // ---- 角色 ----
            case "role.create":
                return "新建角色 " + obj;
            case "role.update":
                return "编辑角色 " + obj;
            case "role.delete":
                return "删除角色 " + obj;

            // ---- 比赛 / 训练 / 班级 ----
            case "contest.create":
                return "新建比赛 " + obj;
            case "contest.update":
                return "编辑比赛 " + obj;
            case "contest.delete":
                return "删除比赛 " + obj;
            case "contest.register":
                return "报名比赛 " + obj;
            case "contest.participants.add":
                return "为比赛添加参赛者 " + obj;
            case "training.create":
                return "新建训练题单 " + obj;
            case "training.update":
                return "编辑训练题单 " + obj;
            case "training.delete":
                return "删除训练题单 " + obj;
            case "clazz.create":
                return "新建班级 " + obj;
            case "clazz.update":
                return "编辑班级 " + obj;
            case "clazz.delete":
                return "删除班级 " + obj;
            case "clazz.join":
                return "加入班级 " + obj;
            case "clazz.member.add":
                return "为班级添加成员 " + obj;
            case "clazz.member.remove":
                return "班级移除成员 " + obj;
            case "clazz.leave":
                return "退出班级 " + obj;

            // ---- 公告 / 横幅 / 友链 / 徽章 / 商品 ----
            case "announcement.create":
                return "发布公告 " + obj;
            case "announcement.update":
                return "编辑公告 " + obj;
            case "announcement.delete":
                return "删除公告 " + obj;
            case "banner.create":
                return "新建横幅 " + obj;
            case "banner.update":
                return "编辑横幅 " + obj;
            case "banner.delete":
                return "删除横幅 " + obj;
            case "link.create":
                return "新建友链 " + obj;
            case "link.update":
                return "编辑友链 " + obj;
            case "link.delete":
                return "删除友链 " + obj;
            case "badge.create":
                return "新建徽章 " + obj;
            case "badge.update":
                return "编辑徽章 " + obj;
            case "badge.delete":
                return "删除徽章 " + obj;
            case "badge.grant":
                return "授予徽章 " + obj;
            case "badge.revoke":
                return "收回徽章 " + obj;
            case "goods.create":
                return "新建商品 " + obj;
            case "goods.update":
                return "编辑商品 " + obj;
            case "goods.delete":
                return "删除商品 " + obj;

            // ---- 哇点 / 商城 ----
            case "coin.adjust": {
                Integer amount = intArg(root, 1);
                String reason = txt(arg(root, 2));
                String verb = (amount != null && amount < 0)
                        ? "扣除 " + Math.abs(amount) + " 哇点"
                        : "发放 " + (amount == null ? "" : amount + " ") + "哇点";
                return "向用户 " + user + " " + verb + reasonSuffix(reason);
            }
            case "coin.batch":
                return "批量发放哇点";
            case "coin.gift": {
                Integer amount = intArg(root, 2);
                String toUsername = txt(arg(root, 1));
                String message = txt(arg(root, 3));
                return "赠送 " + (amount == null ? "" : amount + " ") + "哇点给 "
                        + (notBlank(toUsername) ? toUsername : user) + messageSuffix(message);
            }
            case "order.exchange":
                return "兑换商品 " + goodsName(root, obj);
            case "order.cancel":
                return "取消订单 #" + id(targetId);
            case "order.custom.submit":
                return "提交定制徽章内容（订单 #" + id(targetId) + "）";
            case "shop.order.fulfill":
                return "发放订单 #" + id(targetId) + goodsSuffix(root);
            case "shop.order.badge.approve":
                return "定制徽章审核通过（订单 #" + id(targetId) + "）";
            case "shop.order.badge.reject":
                return "定制徽章驳回（订单 #" + id(targetId) + "）";

            // ---- 实名 / 年级 ----
            case "realname.submit":
                return "提交实名认证";
            case "realname.approve":
                return "实名审核通过：" + user;
            case "realname.reject":
                return "实名审核拒绝：" + user;
            case "realname.settings.update":
                return "更新实名三态角色绑定设置";
            case "grade.create":
                return "新建年级 " + obj;
            case "grade.update":
                return "编辑年级 " + obj;
            case "grade.delete":
                return "删除年级 " + obj;

            // ---- 系统 ----
            case "system.setting.update": {
                int n = sizeOf(root, "changedKeys");
                return n > 0 ? "保存系统设置（" + n + " 项）" : "保存系统设置";
            }
            case "system.audit.cleanup":
                return "清理过期审计日志";

            // ---- 社区 ----
            case "discuss.create":
                return "发布帖子";
            case "discuss.update":
                return "编辑帖子";
            case "discuss.delete":
                return "删除帖子";
            case "discuss.moderate":
                return "版主操作（帖子）";
            case "discuss.reply.create":
                return "发表回复";
            case "discuss.reply.delete":
                return "删除回复";
            case "solution.create":
                return "发布题解";
            case "solution.update":
                return "编辑题解";
            case "solution.delete":
                return "删除题解";
            case "report.create":
                return "提交举报";
            case "report.handle": {
                String decision = txt(path(arg(root, 1), "action"));
                return switch (decision == null ? "" : decision) {
                    case "delete" -> "处理举报：删除内容";
                    case "warn" -> "处理举报：警告作者";
                    case "ignore" -> "处理举报：保留原内容";
                    default -> "处理举报";
                };
            }
            case "solution.review": {
                String decision = txt(arg(root, 1));
                return switch (decision == null ? "" : decision) {
                    case "approve", "approved", "pass" -> "通过题解审核";
                    case "reject", "rejected" -> "驳回题解";
                    default -> "审核题解";
                };
            }
            case "award.review": {
                String decision = txt(arg(root, 1));
                return switch (decision == null ? "" : decision) {
                    case "approved" -> "通过竞赛奖项认证";
                    case "rejected" -> "驳回竞赛奖项认证";
                    case "revoked" -> "撤销竞赛奖项认证";
                    default -> "审核竞赛奖项认证";
                };
            }
            case "mute.expire": {
                Integer count = root != null && root.path("result").isIntegralNumber()
                        ? root.path("result").asInt() : null;
                return count == null ? "检查到期禁言" : "自动解除 " + count + " 条到期禁言";
            }

            // ---- 认证 ----
            case "auth.login":
                return "登录成功";
            case "auth.login.fail": {
                String reason = txt(path(root, "reason"));
                return "登录失败" + (notBlank(reason) ? "：" + reason : "");
            }
            case "auth.logout":
                return "退出登录";
            case "auth.register":
                return "注册账号 " + user;
            case "auth.password.change":
                return "修改密码";
            case "auth.password.forgot":
                return "申请找回密码";
            case "auth.password.reset":
                return "通过邮件重置密码";

            default:
                return null;
        }
    }

    // ------------------------------------------------------------------
    // 取值 / 回退
    // ------------------------------------------------------------------

    /** 用户标识：优先登录名，其次显示名，再退到目标名 / id。 */
    private static String userName(String username, String display, String targetName, String targetId) {
        if (notBlank(username)) {
            return username.trim();
        }
        if (notBlank(display)) {
            return display.trim();
        }
        if (notBlank(targetName)) {
            return targetName.trim();
        }
        if (notBlank(targetId)) {
            return targetId.trim();
        }
        return "该用户";
    }

    /** 题目标识：优先「pid《标题》」，缺一退一。 */
    private static String problemLabel(String pid, String title, String targetName, String targetId) {
        String p = firstNonBlank(pid, targetId);
        String t = firstNonBlank(title, targetName);
        if (p != null && t != null) {
            return p + "《" + t + "》";
        }
        if (p != null) {
            return p;
        }
        if (t != null) {
            return "《" + t + "》";
        }
        return "该题目";
    }

    /** 通用对象名：目标名优先，否则 #id。 */
    private static String objLabel(String targetName, String targetId) {
        if (notBlank(targetName)) {
            return targetName.trim();
        }
        if (notBlank(targetId)) {
            return "#" + targetId.trim();
        }
        return "";
    }

    private static String goodsName(JsonNode root, String fallback) {
        String g = firstNonBlank(
                txt(path(path(root, "result"), "goodsName")),
                txt(path(path(root, "before"), "goodsName")));
        return g != null ? g : fallback;
    }

    private static String goodsSuffix(JsonNode root) {
        String g = goodsName(root, null);
        return notBlank(g) ? "（商品：" + g + "）" : "";
    }

    private static String reasonSuffix(String reason) {
        return notBlank(reason) ? "（理由：" + reason + "）" : "";
    }

    private static String messageSuffix(String message) {
        return notBlank(message) ? "（留言：" + message + "）" : "";
    }

    private static String id(String targetId) {
        return notBlank(targetId) ? targetId.trim() : "?";
    }

    private static String label(String action) {
        return notBlank(action) ? AuditActions.labelOf(action) : "未知操作";
    }

    // ------------------------------------------------------------------
    // JSON 辅助（全部容错）
    // ------------------------------------------------------------------

    static JsonNode parse(String json) {
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            return MAPPER.readTree(json);
        } catch (Exception e) {
            return null;
        }
    }

    private static JsonNode path(JsonNode node, String field) {
        if (node == null || field == null) {
            return null;
        }
        JsonNode v = node.get(field);
        return v == null || v.isNull() ? null : v;
    }

    private static JsonNode arg(JsonNode root, int i) {
        JsonNode args = path(root, "args");
        if (args == null || !args.isArray() || i < 0 || i >= args.size()) {
            return null;
        }
        JsonNode v = args.get(i);
        return v == null || v.isNull() ? null : v;
    }

    private static String txt(JsonNode n) {
        if (n == null) {
            return null;
        }
        if (n.isTextual()) {
            return n.asText();
        }
        if (n.isNumber() || n.isBoolean()) {
            return n.asText();
        }
        return null;
    }

    private static Integer intArg(JsonNode root, int i) {
        JsonNode n = arg(root, i);
        if (n == null) {
            return null;
        }
        if (n.isNumber()) {
            return n.asInt();
        }
        if (n.isTextual()) {
            try {
                return Integer.parseInt(n.asText().trim());
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return null;
    }

    private static int sizeOf(JsonNode root, String field) {
        JsonNode n = path(root, field);
        return n != null && n.isArray() ? n.size() : 0;
    }

    static String reason(String action, JsonNode root) {
        String positional = switch (action == null ? "" : action) {
            case "solution.review", "coin.adjust", "award.review" -> txt(arg(root, 2));
            case "mute.apply", "mute.batch.apply" -> txt(arg(root, 3));
            default -> null;
        };
        String reason = firstNonBlank(txt(path(root, "reason")), positional);
        if (reason != null) return reason;
        JsonNode args = path(root, "args");
        if (args != null && args.isArray()) {
            for (JsonNode item : args) {
                reason = firstNonBlank(txt(path(item, "reason")), txt(path(item, "remark")));
                if (reason != null) return reason;
            }
        }
        JsonNode result = path(root, "result");
        return firstNonBlank(txt(path(result, "resolutionReason")), txt(path(result, "reviewReason")),
                txt(path(result, "rejectReason")), txt(path(result, "reason")));
    }

    static String failure(JsonNode root) {
        return txt(path(root, "error"));
    }

    private static String firstNonBlank(String... vals) {
        for (String v : vals) {
            if (notBlank(v)) {
                return v.trim();
            }
        }
        return null;
    }

    private static boolean notBlank(String s) {
        return s != null && !s.isBlank();
    }
}
