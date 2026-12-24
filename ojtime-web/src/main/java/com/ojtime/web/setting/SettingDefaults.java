package com.ojtime.web.setting;

import com.ojtime.web.setting.mapper.SystemSettingMapper;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 系统设置默认值 + 纯工具（自 {@link SystemSettingService} 抽出）。
 *
 * <p>供门面 {@link SystemSettingService} 与 {@link AiProviderSettings} / {@link MailSettings}
 * 共用，保证三方对「缺省值 / 布尔解析 / 掩码」的口径完全一致，避免各写一份而漂移。</p>
 *
 * <p>本类无状态、不注册为 bean，仅是 {@code package-private} 的工具与常量集合，
 * 行为与抽出前 {@code SystemSettingService} 内的同名私有方法一致。</p>
 */
final class SettingDefaults {

    /** 掩码中的固定片段（保存时识别「未改动」）。 */
    static final String MASK = "****";

    /** 白名单 + 默认值（key 不存在时兜底）。 */
    static final Map<String, String> DEFAULTS = buildDefaults();

    private SettingDefaults() {
    }

    /** 数据库有值用库值，否则用默认值兜底。 */
    static String resolve(SystemSettingMapper settingMapper, String key) {
        SystemSetting row = settingMapper.selectById(key);
        if (row != null && row.getValue() != null) {
            return row.getValue();
        }
        return DEFAULTS.getOrDefault(key, "");
    }

    static String trimToEmpty(String v) {
        return v == null ? "" : v.trim();
    }

    static boolean parseBool(String v, boolean defaultVal) {
        if (v == null || v.isBlank()) {
            return defaultVal;
        }
        String t = v.trim();
        if ("true".equalsIgnoreCase(t) || "1".equals(t) || "on".equalsIgnoreCase(t) || "yes".equalsIgnoreCase(t)) {
            return true;
        }
        if ("false".equalsIgnoreCase(t) || "0".equals(t) || "off".equalsIgnoreCase(t) || "no".equalsIgnoreCase(t)) {
            return false;
        }
        return defaultVal;
    }

    /** 掩码：首 3 位 + **** + 末 4 位（太短则整体 ****）。 */
    static String mask(String v) {
        if (v == null || v.isBlank()) {
            return "";
        }
        String s = v.trim();
        if (s.length() <= 4) {
            return MASK;
        }
        String head = s.length() >= 7 ? s.substring(0, 3) : "";
        return head + MASK + s.substring(s.length() - 4);
    }

    private static Map<String, String> buildDefaults() {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("site.name", "OJTime");
        m.put("site.version", "1.0.1");
        m.put("footer.tagline", "自研在线评测系统");
        m.put("footer.text", "");
        m.put("footer.icp", "");
        m.put("footer.gongan", "");
        m.put("dashboard.eyebrow", "K12 信息学奥赛训练平台");
        m.put("dashboard.title", "从第一行代码，<br/>到国赛领奖台");
        m.put("dashboard.subtitle", "欢迎回来，{username}。判题引擎已就绪，今天也来刷一题吧。");
        m.put("coin.gift_enabled", "false");
        m.put("coin.enabled", "true");
        m.put("coin.contest_enabled", "true");
        m.put("coin.amount", "1");
        // 修改用户名的哇点费用（145）：0 = 免费；终身首次改名免费，之后每次扣此数。
        m.put("user.renameCoinCost", "20");
        m.put("checkin.lucks",
                "[{\"text\":\"大吉\",\"color\":\"#e6a23c\",\"desc\":\"上上签 · 今日宜刷题，AC 在等你\"},"
                        + "{\"text\":\"中吉\",\"color\":\"#f7901f\",\"desc\":\"好运加持，适合挑战难题\"},"
                        + "{\"text\":\"小吉\",\"color\":\"#f0c400\",\"desc\":\"稳步推进，今天的努力看得见\"},"
                        + "{\"text\":\"吉\",\"color\":\"#4a9e4b\",\"desc\":\"宜按部就班，把计划做扎实\"},"
                        + "{\"text\":\"末吉\",\"color\":\"#4a90d9\",\"desc\":\"宜复习巩固，别赶进度\"},"
                        + "{\"text\":\"凶\",\"color\":\"#8e5ad9\",\"desc\":\"宜多练基础，少碰玄学题\"},"
                        + "{\"text\":\"大凶\",\"color\":\"#8a8a8a\",\"desc\":\"宜停一停，读题比写码更重要\"}]");
        m.put("home.countdown", "[]");
        m.put("ai.enabled", "false");
        m.put("ai.providers", "[]");
        m.put("ai.systemPrompt",
                "你是 OJTime 信息学奥赛训练平台的 AI 答疑助手，面向中小学信奥学生。"
                        + "请用中文耐心引导：先讲清题意与关键点，再给思路/算法方向、复杂度分析、常见坑，"
                        + "必要时给伪代码或关键代码片段。"
                        + "不要直接给出可以整段复制提交的完整代码，也不要直接给完整题解——"
                        + "要通过提问和提示引导学生自己想到解法。回答简洁、分点，公式用 LaTeX（$...$）。");
        m.put("ai.dailyLimit", "20");
        // 比赛/作业榜单 AI 分析总开关（默认开启）
        m.put("ai.contestAnalysisEnabled", "true");
        // ---- 内容审核 AI（阶段210）：主方案阿里云、备用 AI 助手，后台可配 ----
        m.put("audit.enabled", "false");
        m.put("audit.scopes", "discussion");
        m.put("audit.dailyLimit", "500");
        m.put("audit.primary.enabled", "true");
        m.put("audit.backup.enabled", "true");
        // 私信按年级送审（阶段212）：空=不送审；填年级 id 逗号分隔
        m.put("audit.pm.toGrades", "");
        m.put("audit.pm.fromGrades", "");
        m.put("cloud.audit.akId", "");
        m.put("cloud.audit.akSecret", "");
        m.put("cloud.audit.service", "comment_detection");
        m.put("cloud.audit.timeoutMs", "3000");
        m.put("judge.cpp.allowedStds", "c++11,c++14,c++17,c++20,c++23");
        m.put("judge.cpp.defaultStd", "c++17");
        m.put("judge.cpp.defaultOptimize", "true");
        // ---- 171 评测机配置（可站内调；动态读取、热生效）----
        // 判题超时阈值（毫秒）：JUDGING 持续超过该时长视为卡死，回收为 WAITING 重判；默认 600000（10 分钟）。
        m.put("judge.judgingTimeoutMs", "600000");
        // 超时回收检查周期（毫秒）：多久扫一次卡死记录；默认 60000（1 分钟）。
        m.put("judge.timeoutCheckIntervalMs", "60000");
        // 自测运行全局并发槽位（同时最多几个自测在跑；范围 1-8，越界截取）；默认 1。
        m.put("judge.selfrunMaxConcurrent", "1");
        // 171 一键重启：重启命令（可配置；默认适配本机 systemd 服务 ojtime-web）。
        // 换机器时只改此值即可（填新环境的等价命令），无需改代码。
        m.put("system.restartCommand", "sudo -n systemctl restart ojtime-web");
        // 数据库备份目录（绝对路径）。默认随本机部署：/vol1/@appdata/ojtime/backups
        m.put("backup.dir", "/vol1/@appdata/ojtime/backups");
        // 站点对外基地址（重置密码链接用；暂时用公网 IP）
        m.put("site.baseUrl", "http://120.53.91.100");
        // SMTP 邮件配置（默认关闭、留空；站长填了即生效）
        m.put("mail.enabled", "false");
        m.put("mail.host", "");
        m.put("mail.port", "465");
        m.put("mail.username", "");
        m.put("mail.password", "");
        m.put("mail.from", "");
        m.put("mail.fromName", "OJTime 在线评测");
        m.put("mail.ssl", "true");
        // 健康监控告警（宿主机 ojtime-healthcheck / ojtime-alert 读取 system_setting 的 mail.* + alert.*）
        // 邮件告警复用上面的 SMTP 配置；收件人留空 = 发给发件邮箱 mail.from
        m.put("alert.enabled", "true");
        m.put("alert.email.enabled", "true");
        m.put("alert.email.to", "");
        // 微信推送通道（密钥类，管理端回显掩码；留空 = 未启用）
        m.put("alert.wecom.webhook", "");
        m.put("alert.serverchan.key", "");
        m.put("alert.pushplus.token", "");
        // 同一故障持续时的重复提醒间隔（秒）
        m.put("alert.cooldownSec", "1800");
        // 反复重启告警：restartWindowSec 秒内自动重启达到 restartThreshold 次即升级告警
        m.put("alert.restartThreshold", "3");
        m.put("alert.restartWindowSec", "600");
        // 是否开放注册（默认开启；关闭时公开注册被拒，登录页隐藏注册 tab）
        m.put("auth.allowRegister", "true");
        m.put(SystemSettingService.DUEL_ENABLED, "true");
        m.put(SystemSettingService.SPECIALTY_TRAINING_ENABLED, "true");
        m.put(SystemSettingService.CONTEST_AWARD_ENABLED, "true");
        // 实名认证三态角色绑定（阶段49）：值为角色 id 的字符串；空 = 未绑定。
        // 默认由迁移脚本 schema-stage49-realname.sql 回填（未实名组 / 待审组 / 内置学生）。
        m.put("realname.role.unverified", "");
        m.put("realname.role.pending", "");
        m.put("realname.role.approved", "");
        // 敏感词过滤 + 自动禁言（阶段「敏感词过滤 + 自动禁言」）
        m.put("sensitive.enabled", "true");
        m.put("sensitive.action", "block");
        m.put("sensitive.muteDuration", "1800");
        m.put("sensitive.muteThreshold", "3");
        m.put("sensitive.muteScope", "post,solution,pm");
        m.put("sensitive.normalize", "true");
        m.put("sensitive.muteWindowMinutes", "1440");
        m.put("sensitive.autoMute", "true");
        m.put("sensitive.exemptStaff", "true");
        // ---- 135 文件上传 / 图床 ----
        // 上传总开关（关 = 所有上传 400，已有图片仍可读）。
        m.put("file.uploadEnabled", "true");
        // 单文件上限（MB）。
        m.put("file.maxSizeMb", "5");
        // 允许的扩展名（逗号分隔；魔数嗅探 + 重编码后以真实类型为准）。
        m.put("file.allowedExt", "png,jpg,jpeg,gif,webp");
        // 每用户每分钟上传次数。
        m.put("file.ratePerMinute", "20");
        // 每用户总配额（MB，0 = 不限）。
        m.put("file.quotaPerUserMb", "200");
        // /api/files/{id} 是否公开读（关 = 需登录）。
        m.put("file.publicRead", "true");
        // 磁盘最低剩余（MB，0 = 不检查）。
        m.put("file.minFreeMb", "1024");
        // 最大像素数（宽×高），防解码炸弹。
        m.put("file.maxPixels", "40000000");
        // ---- 136 「我的文件」（学生私人文件柜；非图片，原样落盘）----
        // 总开关（关 = 上传 400，已有文件仍可下载）。
        m.put("myfile.enabled", "true");
        // 单文件上限（MB）。
        m.put("myfile.maxSizeMb", "20");
        // 每用户总配额（MB，0 = 不限）。
        m.put("myfile.quotaPerUserMb", "500");
        // 允许的扩展名（逗号分隔；白名单 + 魔数嗅探，不重编码）。
        // 138：纳入常见图片类型（png/jpg/jpeg/gif/webp/bmp），使图片也可在线预览。
        m.put("myfile.allowedExt",
                "pdf,zip,doc,docx,ppt,pptx,xls,xlsx,txt,md,cpp,c,h,hpp,py,java,js,ts,html,css,json,csv,7z,rar"
                        + ",png,jpg,jpeg,gif,webp,bmp");
        // 每用户每分钟上传次数（0 = 不限）。
        m.put("myfile.ratePerMinute", "20");
        // 磁盘最低剩余（MB，0 = 不检查）。
        m.put("myfile.minFreeMb", "1024");
        // ---- 天梯（Elo 积分）----
        // 总开关：关 = 天梯页仍可看，但不再结算新比赛。
        m.put("ladder.enabled", "true");
        // 初始分。
        m.put("ladder.initialRating", "1500");
        // K 值（每场最大加减幅度系数）。
        m.put("ladder.k", "100");
        // 分数上下限（防极端）。
        m.put("ladder.minRating", "100");
        m.put("ladder.maxRating", "4000");
        // 有效参赛人数下限（少于则不结算本场）。
        m.put("ladder.minParticipants", "2");
        // 计入天梯的比赛类型（逗号分隔；contest / homework）。
        m.put("ladder.includeKinds", "contest");
        // 计入天梯的赛制（逗号分隔；空 = 全部）。
        m.put("ladder.rules", "");
        // 段位线（JSON 数组，按 min 升序；取不超过当前分的最高一档）。
        m.put("ladder.tiers",
                "[{\"name\":\"灰\",\"min\":0,\"color\":\"#8a8a8a\"}" +
                ",{\"name\":\"绿\",\"min\":950,\"color\":\"#4a9e4b\"}" +
                ",{\"name\":\"青\",\"min\":1050,\"color\":\"#17b3a3\"}" +
                ",{\"name\":\"蓝\",\"min\":1150,\"color\":\"#4a90d9\"}" +
                ",{\"name\":\"紫\",\"min\":1250,\"color\":\"#8e5ad9\"}" +
                ",{\"name\":\"橙\",\"min\":1400,\"color\":\"#e6a23c\"}" +
                ",{\"name\":\"红\",\"min\":1600,\"color\":\"#e5484d\"}]");
        m.put("ladder.note", "正式排位从 1000 分起，按 Elo 结算。完成 5 场后显示段位。");
        // ---- 内容版本历史（公告 / 讨论 / 题解）----
        // 每个内容默认保留的最近版本数（超出自动淘汰最旧）。
        m.put("content.versionKeep", "20");
        // ---- 站内信转发到站长的即时通讯（QQ）----
        // 总开关：开 = 有人给站长发私信时，转发到 OpenClaw 网关（由网关转 QQ）。
        m.put("pmforward.enabled", "false");
        // OpenClaw 网关 hook 端点（如 http://127.0.0.1:14613/hooks/agent）。
        m.put("pmforward.url", "");
        // 网关鉴权 token（敏感项，回显时打码）。
        m.put("pmforward.token", "");
        // 反向回复密钥：站长从 QQ 回复站内信时校验（内部接口 body.secret）。
        m.put("pmforward.replySecret", "");
        // ---- AI 造题卡片（172）----
        // 总开关：开 = 老师提交造题需求时，异步触发 OpenClaw 造题 agent。
        m.put("aitask.enabled", "true");
        // 造题 agent 的 id（需与 openclaw.json 里定义的 agent 一致）。hook 端点/token 复用 pmforward.url / pmforward.token。
        m.put("aitask.agentId", "maker");
        // 频次限制：同一用户每 rateWindowMinutes 分钟内最多 rateMax 次提交。
        m.put("aitask.rateMax", "5");
        m.put("aitask.rateWindowMinutes", "10");
        // ---- AI 造题 · 对话式（173）----
        // 频次限制：同一用户每 rateWindowMinutes 分钟内最多新建 rateMax 个对话。
        m.put("aimaker.rateMax", "10");
        m.put("aimaker.rateWindowMinutes", "10");

        // ---- 防AI作弊系统（蜜罐变量检测）----
        // 总开关：开 = 提交时扫描蜜罐变量，命中自动处罚
        m.put("antiai.enabled", "true");
        // 全局默认蜜罐变量名（题目未单独设置时使用）
        m.put("antiai.defaultVar", "answer_buffer");
        // 每次命中扣的行为分（最低扣到 0）
        m.put("antiai.behaviorPenalty", "20");
        // 是否自动执行处罚（关 = 只记录不处罚，便于观察/灰度）
        m.put("antiai.punishEnabled", "true");
        // ---- 防AI作弊 · 命中自动升级阶梯（L1~L4；默认关，改 enabled 一行为一键回滚）----
        m.put("antiai.escalation.enabled", "false");
        // 判级起点（不追溯历史）：ISO 带偏移时间，如 2026-12-24T15:30:00+08:00；空 = 不限
        m.put("antiai.escalation.since", "");
        // 短/长窗口天数
        m.put("antiai.escalation.shortWindowDays", "7");
        m.put("antiai.escalation.longWindowDays", "30");
        // 同题连击合并：N 分钟内同题多个命中只计 1 次
        m.put("antiai.escalation.coalesceMinutes", "30");
        // 各级阀值：短窗口 / 长窗口内有效命中数
        m.put("antiai.escalation.l2Short", "2");
        m.put("antiai.escalation.l2Long", "3");
        m.put("antiai.escalation.l3Short", "3");
        m.put("antiai.escalation.l3Long", "4");
        m.put("antiai.escalation.l4Short", "5");
        m.put("antiai.escalation.l4Long", "8");
        // 灰名天数：L1=7（固定）、L2、L3/L4
        m.put("antiai.escalation.cheaterDaysL2", "14");
        m.put("antiai.escalation.cheaterDaysL3", "30");
        // L3 全班通报前先问班主任（是否通报 / 是否点名）；false = 回到旧的自动匿名通报
        m.put("antiai.escalation.askTeacherBeforeBroadcast", "true");
        // 待班主任确认的有效期（天）：超期未确认 = 不通报
        m.put("antiai.escalation.broadcastExpireDays", "14");

        // ---- 174 测评机配置化（安全保护 / 默认限制 / 调度，热加载）----
        // 安全保护：exec 输出上限字节（输出 fsizize/读截断改为按答案动态计算）
        m.put("judge.output.execLimitBytes", "8388608");
        // 动态输出上限：读截断 = max(答案大小 × factor, minReadLimit)；fsize = max(答案大小 × factor, fsizeFloor)
        m.put("judge.output.dynamicFactor", "2");
        m.put("judge.output.minReadLimitBytes", "1048576");
        m.put("judge.output.fsizeFloorKb", "131072");
        // 默认限制：题目未设置时限/内存时的默认值
        m.put("judge.default.timeMs", "1000");
        m.put("judge.default.memoryKb", "262144");
        // checker 运行参数（SPJ / testlib / scorer 通用）
        m.put("judge.checker.timeS", "5");
        m.put("judge.checker.wallS", "11");
        m.put("judge.checker.memKb", "262144");
        m.put("judge.checker.processes", "10");
        m.put("judge.checker.msgMax", "500");
        // 交互题：内存余量 KB、额外进程数
        m.put("judge.interactive.memMarginKb", "65536");
        m.put("judge.interactive.processesExtra", "8");
        // 调度：轮询间隔 ms、并发数
        m.put("judge.scheduler.pollIntervalMs", "2000");
        m.put("judge.scheduler.concurrency", "2");
        m.put("judge.scheduler.parallelCaseProblems", "");
        // ---- 抗抖动：时限宽容系数 + TLE/MLE 智能重试（热生效）----
        // 时限宽容系数：倍率宽限时限 = 题面时限 × 系数（支持小数如 1.5）。范围 1.0 ~ 10.0。
        m.put("judge.time.toleranceFactor", "1.0");
        m.put("judge.time.gracePercent", "0");
        // 单点重试上限：内存超限按配置重试，墙钟超时最多重试一次，CPU 超时直接采用结果。
        // 0 = 不重试。范围 0 ~ 10。
        m.put("judge.time.retryCount", "2");

        // ---- 个性化学习规划（plan，B1 地基登记；热生效，PlanSettings 类型化读取）----
        // 每组题数。
        m.put("plan.group.size", "3");
        // 每组复测题上限。
        m.put("plan.group.retest-max", "2");
        // 进入待复测需自己做出题数 / 其中提高题要求。
        m.put("plan.retest.solved-required", "2");
        m.put("plan.retest.adv-required", "1");
        // 复测间隔天数。
        m.put("plan.retest.interval-days", "3");
        // 同时推进的学习中知识点上限。
        m.put("plan.learning.max-active", "2");
        // 题解解锁未 AC 提交数（第二步帮助体系用）。
        m.put("plan.help.solution-unlock-fails", "3");
        // 自动降级连续没做出阈值（第二步用）。
        m.put("plan.help.degrade-fail-streak", "2");
        // AI 看代码每日 / 每题上限（第二步用）。
        m.put("plan.ai-review.daily-limit", "10");
        m.put("plan.ai-review.per-problem-limit", "3");
        // 看板「没在练」/「卡住」天数阈值（第二步看板用）。
        m.put("plan.board.inactive-days", "7");
        m.put("plan.board.stuck-days", "7");
        // 难度批量转换阈值：difficulty ≤ 该值为基础题；NULL 难度题批量转换时跳过。
        m.put("plan.convert.adv-min-difficulty", "3");

        return m;
    }
}
