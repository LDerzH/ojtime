package com.ojtime.web.audit;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 审计动作目录（阶段57）：动作标识 → 中文名，供前端筛选下拉展示。
 *
 * <p>仅作「展示元数据」；真正的动作标识由各 Service 方法上的 {@link Audit#action()} 决定。
 * 新增埋点动作时建议同步登记于此（未登记的动作仍会被记录，只是下拉里没有中文名）。</p>
 */
public final class AuditActions {

    private AuditActions() {
    }

    private static final Map<String, String> CATALOG = buildCatalog();

    /** 动作标识 → 中文名（有序：登记顺序即展示顺序）。 */
    public static Map<String, String> catalog() {
        return CATALOG;
    }

    /** 中文名（未登记返回动作标识本身）。 */
    public static String labelOf(String action) {
        if (action == null) {
            return "";
        }
        return CATALOG.getOrDefault(action, action);
    }

    private static Map<String, String> buildCatalog() {
        Map<String, String> m = new LinkedHashMap<>();
        // 题目
        m.put("problem.create", "新建题目");
        m.put("problem.update", "编辑题目");
        m.put("problem.delete", "删除题目");
        m.put("problem.tags.set", "设置题目标签");
        m.put("problem.data.upload", "上传测试数据");
        m.put("problem.data.write", "编辑测试数据文件");
        m.put("problem.data.create", "新建测试数据文件");
        m.put("problem.data.delete", "删除测试数据文件");
        m.put("problem.checker.upload", "上传 checker");
        m.put("problem.interactor.upload", "上传交互器");
        // 标签定义
        m.put("tag.create", "新建标签");
        m.put("tag.update", "编辑标签");
        m.put("tag.category", "调整标签分类");
        m.put("tag.delete", "删除标签");
        // 用户
        m.put("user.create", "添加用户");
        m.put("user.update", "编辑用户");
        m.put("user.password.reset", "重置用户密码");
        m.put("user.grade.batch", "批量设年级");
        m.put("user.roles.batch", "批量设角色");
        m.put("user.roles.set", "设置用户角色");
        m.put("user.import", "批量导入用户");
        // 角色
        m.put("role.create", "新建角色");
        m.put("role.update", "编辑角色");
        m.put("role.delete", "删除角色");
        // 比赛 / 训练 / 班级
        m.put("contest.create", "新建比赛");
        m.put("contest.update", "编辑比赛");
        m.put("contest.delete", "删除比赛");
        m.put("contest.participants.add", "添加参赛者");
        m.put("contest.register", "自主报名");
        m.put("training.create", "新建训练题单");
        m.put("training.update", "编辑训练题单");
        m.put("training.delete", "删除训练题单");
        m.put("clazz.create", "新建班级");
        m.put("clazz.update", "编辑班级");
        m.put("clazz.delete", "删除班级");
        m.put("clazz.member.add", "班级加成员");
        m.put("clazz.member.remove", "班级移除成员");
        // 教学计划（155 Slice1）
        m.put("teach.plan.create", "新建教学计划");
        m.put("teach.plan.update", "编辑教学计划");
        m.put("teach.plan.delete", "删除教学计划");
        m.put("teach.plan.stages.save", "保存教学计划阶段");
        m.put("teach.plan.import", "导入教学计划");
        m.put("teach.plan.copy", "复制教学计划");
        m.put("teach.plan.export", "导出教学计划");
        m.put("clazz.teach.plan.bind", "班级挂载教学计划");
        m.put("clazz.teach.plan.unbind", "班级解绑教学计划");
        m.put("clazz.teach.plan.advance", "推进教学计划阶段");
        m.put("clazz.teach.plan.generate-next", "生成下一阶段训练");
        m.put("clazz.join", "加入班级");
        m.put("clazz.leave", "退出班级");
        // 公告 / 横幅 / 友链 / 徽章 / 商品
        m.put("announcement.create", "发布公告");
        m.put("announcement.update", "编辑公告");
        m.put("announcement.delete", "删除公告");
        m.put("banner.create", "新建横幅");
        m.put("banner.update", "编辑横幅");
        m.put("banner.delete", "删除横幅");
        m.put("link.create", "新建友链");
        m.put("link.update", "编辑友链");
        m.put("link.delete", "删除友链");
        m.put("badge.create", "新建徽章");
        m.put("badge.update", "编辑徽章");
        m.put("badge.delete", "删除徽章");
        m.put("badge.grant", "授予徽章");
        m.put("badge.revoke", "收回徽章");
        m.put("goods.create", "新建商品");
        m.put("goods.update", "编辑商品");
        m.put("goods.delete", "删除商品");
        // 哇点 / 商城
        m.put("coin.adjust", "手动调整哇点");
        m.put("coin.batch", "批量发币");
        m.put("coin.gift", "用户互赠哇点");
        m.put("order.exchange", "商城兑换");
        m.put("order.cancel", "取消订单");
        m.put("order.custom.submit", "提交定制徽章内容");
        m.put("shop.order.fulfill", "商城订单发放");
        m.put("shop.order.badge.approve", "定制徽章审核通过");
        m.put("shop.order.badge.reject", "定制徽章驳回");
        // 实名 / 年级
        m.put("realname.submit", "提交实名");
        m.put("realname.approve", "实名审核通过");
        m.put("realname.reject", "实名审核拒绝");
        m.put("realname.fill", "管理员代实名");
        m.put("realname.settings.update", "实名三态角色绑定设置");
        m.put("grade.create", "新建年级");
        m.put("grade.update", "编辑年级");
        m.put("grade.delete", "删除年级");
        // 重测 / 系统
        m.put("judge.rejudge.problem", "整题重测");
        m.put("judge.rejudge.record", "单条重测");
        m.put("system.setting.update", "保存系统设置");
        // 社区
        m.put("discuss.moderate", "讨论版主操作");
        m.put("discuss.create", "发帖");
        m.put("discuss.update", "编辑帖子");
        m.put("discuss.delete", "删除帖子");
        m.put("discuss.reply.create", "发表回复");
        m.put("discuss.reply.delete", "删除回复");
        m.put("solution.create", "发布题解");
        m.put("solution.update", "编辑题解");
        m.put("solution.delete", "删除题解");
        m.put("solution.review", "审核题解");
        m.put("award.review", "审核竞赛奖项");
        m.put("report.create", "提交举报");
        m.put("report.handle", "处理举报");
        // 系统自身
        m.put("system.audit.cleanup", "清理过期审计日志");
        // 网站管理工具（阶段100）
        m.put("system.backup.create", "创建数据库备份");
        m.put("system.backup.delete", "删除备份文件");
        m.put("system.backup.restore", "恢复数据库（危险）");
        m.put("system.backup.prune", "轮转清理旧备份");
        m.put("audit.alert.ack", "处理审计告警");
        m.put("admin.batch.mute", "批量禁言");
        m.put("admin.batch.unmute", "批量解除禁言");
        m.put("admin.batch.pm.delete", "批量删除私信");
        m.put("admin.batch.problem.delete", "批量删除题目");
        m.put("admin.batch.export.users", "导出用户");
        m.put("admin.batch.export.records", "导出提交记录");
        // 私信管理 / 禁言（阶段99）
        m.put("mute.apply", "禁言");
        m.put("mute.lift", "解除禁言");
        m.put("pm.delete", "删除私信");
        m.put("pm.restore", "恢复私信");
        m.put("pm.purge", "清理过期私信");
        m.put("mute.expire", "禁言到期自动解除");
        // 敏感词过滤 + 自动禁言（阶段「敏感词过滤 + 自动禁言」）
        m.put("sensitive.word.create", "新增敏感词");
        m.put("sensitive.word.update", "编辑敏感词");
        m.put("sensitive.word.delete", "删除敏感词");
        m.put("sensitive.word.import", "批量导入敏感词");
        m.put("sensitive.settings.update", "保存敏感词策略");
        m.put("sensitive.hit", "敏感词命中");
        m.put("sensitive.auto.mute", "敏感词触发自动禁言");
        m.put("sensitive.allow.create", "新增豁免词");
        m.put("sensitive.allow.delete", "删除豁免词");
        // 认证（登录 / 登出 / 注册 / 改密 / 找回密码；阶段91补登记）
        m.put("auth.login", "登录");
        m.put("auth.login.fail", "登录失败");
        m.put("auth.logout", "退出登录");
        m.put("auth.register", "注册账号");
        m.put("auth.password.change", "修改密码");
        m.put("auth.password.forgot", "申请找回密码");
        m.put("auth.password.reset", "邮箱重置密码");
        return Collections.unmodifiableMap(m);
    }
}
