package com.ojtime.web.setting;

import com.ojtime.web.ai.dto.AiProvider;
import com.ojtime.web.audit.Audit;
import com.ojtime.web.audit.AuditContext;
import com.ojtime.web.auth.AuthUtils;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.auth.perm.PermissionService;
import org.springframework.security.access.AccessDeniedException;
import com.ojtime.web.role.RolePermissionResolver;
import com.ojtime.web.setting.mapper.SystemSettingMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 系统设置服务：键值对读写。
 *
 * <p>可配置项（白名单 + 默认值）：</p>
 * <ul>
 *   <li>{@code site.name} —— 站点名（默认 OJTime）</li>
 *   <li>{@code footer.tagline} —— 页脚左侧小字说明（默认「自研在线评测系统」）</li>
 *   <li>{@code footer.text} —— 页脚附加文案（默认空；通用附加文案）</li>
 *   <li>{@code footer.icp} —— ICP 备案号（默认空；非空时页脚底部一行，链向 beian.miit.gov.cn）</li>
 *   <li>{@code footer.gongan} —— 公网安备号（默认空；非空时页脚底部一行，链向 beian.mps.gov.cn）</li>
 *   <li>{@code dashboard.eyebrow} —— Dashboard Hero 眉题</li>
 *   <li>{@code dashboard.title} —— Dashboard Hero 主标题（支持 {@code <br/>} 换行）</li>
 *   <li>{@code dashboard.subtitle} —— Dashboard Hero 副文案（{@code {username}} 占位符由前端替换）</li>
 *   <li>{@code coin.gift_enabled} / {@code coin.enabled} / {@code coin.contest_enabled} / {@code coin.amount}</li>
 *   <li>{@code user.renameCoinCost} —— 修改用户名的哇点费用（默认 {@code 20}；{@code 0} = 免费。
 *       终身首次改名免费，之后每次扣此数；<b>非私有项</b>，管理后台可改）</li>
 *   <li>{@code checkin.lucks} —— 签到运势 7 档（JSON 数组）</li>
 *   <li>{@code home.countdown} —— 首页倒计时（JSON 数组）</li>
 *   <li>{@code ai.enabled} —— AI 答疑开关（默认 false）</li>
 *   <li>{@code ai.providers} —— 大模型列表（JSON 数组，每项 name/baseUrl/apiKey/model/enabled，顺序即优先级）</li>
 *   <li>{@code ai.systemPrompt} —— 系统提示（引导思路、不直接给完整可提交代码/题解）</li>
 *   <li>{@code ai.dailyLimit} —— 每用户每日提问上限（默认 20）</li>
 *   <li>{@code judge.cpp.allowedStds} —— 允许的 C++ 编译标准集合（逗号分隔，默认 c++11,c++14,c++17,c++20,c++23）</li>
 *   <li>{@code judge.cpp.defaultStd} —— C++ 提交默认标准（默认 c++17，必须在允许集合内）</li>
 *   <li>{@code judge.cpp.defaultOptimize} —— C++ 提交默认是否开 -O2（默认 true）</li>
 *   <li>{@code site.baseUrl} —— 站点对外基地址（默认 {@code http://120.53.91.100}；重置密码链接用它拼）</li>
 *   <li>{@code mail.enabled} / {@code mail.host} / {@code mail.port} / {@code mail.username}
 *       / {@code mail.password} / {@code mail.from} / {@code mail.fromName} / {@code mail.ssl}
 *       —— SMTP 邮件配置（阶段37；默认关闭）</li>
 *   <li>{@code auth.allowRegister} —— 是否开放注册（默认 {@code true}；关闭时公开注册被拒，
 *       登录页隐藏注册 tab；管理员仍可通过「添加用户 / 批量导入」建号）</li>
 *   <li>{@code realname.role.unverified} / {@code realname.role.pending} / {@code realname.role.approved}
 *       —— 实名认证三态角色绑定（阶段49；值为角色 id，私有配置，由专门的实名设置接口读写，
 *       不经本类的 {@link #set} 白名单接口）</li>
 * </ul>
 *
 * <p>写操作仅管理员；key 白名单校验 + 单值长度限制。</p>
 *
 * <p><b>敏感项</b>：{@code ai.providers} 属私有配置，不出现在公开 {@link #getAll()}；
 * 管理接口 {@link #getAllForAdmin()} 回显时每项 {@code apiKey} 只给<b>掩码</b>（如 {@code sk-****abcd}）；
 * 保存时某 provider 的 apiKey 若为掩码或空，则按 {@code name} 对回原值保留。
 * 真实值只经 {@link #getAiProviders()} 供内部（AI 服务）使用，绝不落日志/报告。</p>
 *
 * <p><b>门面（facade）</b>：本类保留通用键值读写（{@link #getAll()} / {@link #getBatch} /
 * {@link #getAllForAdmin()} / {@link #getRaw} / {@link #set}）+ 哇点 / C++ 评测参数 / 注册开关；
 * AI 大模型配置已迁至 {@link AiProviderSettings}，邮件 / SMTP 配置已迁至 {@link MailSettings}，
 * 默认值与纯工具（布尔解析 / 掩码）已抽到 {@link SettingDefaults}。本类相关公有方法仅作
 * 签名不变的委托转发，供既有调用方（AiService / MailService / AuthService / 各 Controller）零改动使用。</p>
 */
@Service
public class SystemSettingService {
    public static final String DUEL_ENABLED = "duel.enabled";
    public static final String CONTEST_AWARD_ENABLED = "contestAward.enabled";
    public static final String SPECIALTY_TRAINING_ENABLED = "specialtyTraining.enabled";
    public static final String DUEL_MATCHMAKING_LOCK = "SELECT pg_advisory_xact_lock(619814720311)";

    /** 单值最大长度（字符） */
    private static final int MAX_VALUE_LENGTH = 2000;

    /** C++ 标准 token 合法格式（如 c++17）。 */
    private static final Pattern CPP_STD_PATTERN = Pattern.compile("^c\\+\\+\\d{2}$");

    /** 内置 C++ 标准集合（允许集合为空/全非法时的兑底）。 */
    private static final List<String> DEFAULT_CPP_STDS =
            List.of("c++11", "c++14", "c++17", "c++20", "c++23");

    /** 私有配置项（不出现在公开 GET /api/settings；仅管理端可见）。 */
    private static final Set<String> PRIVATE_KEYS = Set.of(
            "ai.enabled", "ai.providers", "ai.systemPrompt", "ai.dailyLimit",
            "site.baseUrl",
            "mail.enabled", "mail.host", "mail.port", "mail.username",
            "mail.password", "mail.from", "mail.fromName", "mail.ssl",
            "realname.role.unverified", "realname.role.pending", "realname.role.approved",
            "sensitive.enabled", "sensitive.action", "sensitive.muteDuration",
            "sensitive.muteThreshold", "sensitive.muteScope", "sensitive.normalize",
            "sensitive.muteWindowMinutes", "sensitive.autoMute", "sensitive.exemptStaff",
            // 171 评测机配置（仅站点所有者可见，不对外公开）
            "judge.judgingTimeoutMs",
            "judge.timeoutCheckIntervalMs", "judge.selfrunMaxConcurrent",
            // 174 测评机配置化（全部仅站点所有者可见）
            "judge.output.execLimitBytes",
            "judge.output.dynamicFactor", "judge.output.minReadLimitBytes", "judge.output.fsizeFloorKb",
            "judge.default.timeMs", "judge.default.memoryKb",
            "judge.checker.timeS", "judge.checker.wallS", "judge.checker.memKb",
            "judge.checker.processes", "judge.checker.msgMax",
            "judge.interactive.memMarginKb", "judge.interactive.processesExtra",
            "judge.scheduler.pollIntervalMs", "judge.scheduler.concurrency", "judge.scheduler.parallelCaseProblems",
            "judge.time.toleranceFactor", "judge.time.gracePercent", "judge.time.retryCount",
            // Studio 在线调试配置（仅站点所有者可改，不对外公开）
            "studio.practiceEnabled", "studio.contestEnabled", "studio.allowContestMode",
            "studio.rateLimitPerMin", "studio.maxRelayConcurrent",
            "system.restartCommand",
            "backup.dir",
            // 防AI作弊配置（仅管理端可见，不对外公开）
            "antiai.enabled", "antiai.defaultVar", "antiai.behaviorPenalty", "antiai.punishEnabled",
            "antiai.escalation.enabled", "antiai.escalation.since",
            "antiai.escalation.shortWindowDays", "antiai.escalation.longWindowDays",
            "antiai.escalation.coalesceMinutes",
            "antiai.escalation.l2Short", "antiai.escalation.l2Long",
            "antiai.escalation.l3Short", "antiai.escalation.l3Long",
            "antiai.escalation.l4Short", "antiai.escalation.l4Long",
            "antiai.escalation.cheaterDaysL2", "antiai.escalation.cheaterDaysL3",
            "antiai.escalation.askTeacherBeforeBroadcast", "antiai.escalation.broadcastExpireDays",
            // 健康监控告警配置（仅管理端可见；由宿主机 ojtime-healthcheck / ojtime-alert 读取）
            "alert.enabled", "alert.email.enabled", "alert.email.to",
            "alert.wecom.webhook", "alert.serverchan.key", "alert.pushplus.token",
            "alert.cooldownSec", "alert.restartThreshold", "alert.restartWindowSec");

    /** 171/174 评测机整型参数的可接受范围（写入时截取；读取时再兜底一次）。 */
    private static final Map<String, long[]> JUDGE_MACHINE_RANGES = Map.ofEntries(
            Map.entry("judge.judgingTimeoutMs", new long[]{1_000L, 86_400_000L}),
            Map.entry("judge.timeoutCheckIntervalMs", new long[]{1_000L, 3_600_000L}),
            Map.entry("judge.selfrunMaxConcurrent", new long[]{1L, 8L}),
            // 174 安全保护
            Map.entry("judge.output.execLimitBytes", new long[]{65_536L, 67_108_864L}),
            // 174 动态输出上限
            Map.entry("judge.output.dynamicFactor", new long[]{1L, 100L}),
            Map.entry("judge.output.minReadLimitBytes", new long[]{1_024L, 134_217_728L}),
            Map.entry("judge.output.fsizeFloorKb", new long[]{1_024L, 10_485_760L}),
            // 174 默认限制
            Map.entry("judge.default.timeMs", new long[]{100L, 600_000L}),
            Map.entry("judge.default.memoryKb", new long[]{16_384L, 4_194_304L}),
            // 174 checker
            Map.entry("judge.checker.timeS", new long[]{1L, 300L}),
            Map.entry("judge.checker.wallS", new long[]{2L, 600L}),
            Map.entry("judge.checker.memKb", new long[]{16_384L, 4_194_304L}),
            Map.entry("judge.checker.processes", new long[]{1L, 256L}),
            Map.entry("judge.checker.msgMax", new long[]{50L, 10_000L}),
            // 174 交互题
            Map.entry("judge.interactive.memMarginKb", new long[]{0L, 2_097_152L}),
            Map.entry("judge.interactive.processesExtra", new long[]{0L, 128L}),
            // 174 调度
            Map.entry("judge.scheduler.pollIntervalMs", new long[]{100L, 60_000L}),
            Map.entry("judge.scheduler.concurrency", new long[]{1L, 16L}),
            // 抗抖动：TLE/MLE 智能重试次数（0 = 不重试）
            Map.entry("judge.time.gracePercent", new long[]{0L, 10L}),
            Map.entry("judge.time.retryCount", new long[]{0L, 10L}),
            // Studio 在线调试：每用户每分钟请求上限、全局最大中继并发
            Map.entry("studio.rateLimitPerMin", new long[]{30L, 600L}),
            Map.entry("studio.maxRelayConcurrent", new long[]{1L, 32L}));

    /** 时限宽容系数的可接受范围（double，支持小数）。 */
    private static final double[] TOLERANCE_FACTOR_RANGE = {1.0, 10.0};

    private final SystemSettingMapper settingMapper;
    private final AiProviderSettings aiProviderSettings;
    private final MailSettings mailSettings;
    private final AlertSettings alertSettings;
    private final JdbcTemplate jdbc;
    private final RolePermissionResolver rolePermissionResolver;

    public SystemSettingService(SystemSettingMapper settingMapper,
                                AiProviderSettings aiProviderSettings,
                                MailSettings mailSettings,
                                AlertSettings alertSettings, JdbcTemplate jdbc,
                                RolePermissionResolver rolePermissionResolver) {
        this.settingMapper = settingMapper;
        this.aiProviderSettings = aiProviderSettings;
        this.mailSettings = mailSettings;
        this.alertSettings = alertSettings;
        this.jdbc = jdbc;
        this.rolePermissionResolver = rolePermissionResolver;
    }

    /** 返回所有公开设置项（含默认值兜底；不含私有项）。 */
    public Map<String, String> getAll() {
        Map<String, String> result = new LinkedHashMap<>();
        for (String key : SettingDefaults.DEFAULTS.keySet()) {
            if (PRIVATE_KEYS.contains(key)) {
                continue;
            }
            result.put(key, resolve(key));
        }
        return result;
    }

    /** 返回指定 key 的设置值（含默认值兜底，跳过白名单之外的 key；不含私有项）。 */
    public Map<String, String> getBatch(Set<String> keys) {
        Map<String, String> result = new LinkedHashMap<>();
        for (String key : keys) {
            if (!SettingDefaults.DEFAULTS.containsKey(key) || PRIVATE_KEYS.contains(key)) {
                continue;
            }
            result.put(key, resolve(key));
        }
        return result;
    }

    /** 管理员视角读取全部设置（写表单用；ai.providers 的 key 回显掩码）。 */
    public Map<String, String> getAllForAdmin() {
        requireAdmin();
        Map<String, String> result = new LinkedHashMap<>();
        for (String key : SettingDefaults.DEFAULTS.keySet()) {
            if (AiProviderSettings.PROVIDERS_KEY.equals(key)) {
                result.put(key, aiProviderSettings.maskedProvidersJson(resolve(key)));
            } else if (isMaskedSettingKey(key)) {
                result.put(key, SettingDefaults.mask(resolve(key)));
            } else {
                result.put(key, resolve(key));
            }
        }
        return result;
    }

    /** 读取原始值（含默认值兜底），供内部服务使用——<b>不得用于对外回显</b>。 */
    public String getRaw(String key) {
        return resolve(key);
    }

    public boolean isDuelEnabled() {
        return SettingDefaults.parseBool(resolve(DUEL_ENABLED), true);
    }

    public boolean isSpecialtyTrainingEnabled() {
        return SettingDefaults.parseBool(resolve(SPECIALTY_TRAINING_ENABLED), true);
    }

    /** 批量写入（仅管理员，仅接受白名单 key）。返回写入后的全部设置（管理端视角）。 */
    @Audit(action = "system.setting.update", targetType = "setting")
    @Transactional
    public Map<String, String> set(Map<String, String> updates) {
        requireAdmin();
        if (updates == null || updates.isEmpty()) {
            throw new IllegalArgumentException("没有要保存的设置项");
        }
        if (updates.containsKey(CONTEST_AWARD_ENABLED)
                && !"true".equals(updates.get(CONTEST_AWARD_ENABLED))
                && !"false".equals(updates.get(CONTEST_AWARD_ENABLED))) {
            throw new IllegalArgumentException("无效的竞赛奖项认证开关值");
        }
        for (String key : updates.keySet()) {
            if (key != null && key.startsWith("studio.")) {
                requireOwner("仅站点所有者可修改 Studio 在线调试配置");
                break;
            }
        }
        for (String boolKey : List.of("studio.practiceEnabled", "studio.contestEnabled", "studio.allowContestMode")) {
            if (updates.containsKey(boolKey)
                    && !"true".equals(updates.get(boolKey))
                    && !"false".equals(updates.get(boolKey))) {
                throw new IllegalArgumentException("无效的 Studio 开关值: " + boolKey);
            }
        }
        if (updates.containsKey(SPECIALTY_TRAINING_ENABLED)
                && !"true".equals(updates.get(SPECIALTY_TRAINING_ENABLED))
                && !"false".equals(updates.get(SPECIALTY_TRAINING_ENABLED))) {
            throw new IllegalArgumentException("无效的专项训练开关值");
        }
        if (updates.containsKey(DUEL_ENABLED)) {
            String value = updates.get(DUEL_ENABLED);
            if (!"true".equals(value) && !"false".equals(value)) {
                throw new IllegalArgumentException("无效的对战开关值");
            }
            jdbc.execute(DUEL_MATCHMAKING_LOCK);
            if ("false".equals(value)) jdbc.update("DELETE FROM duel_queue");
        }
        // 审计：记录被修改的键名 + 改前旧值（键名 / 值里的敏感信息由 AuditJson 自动脱敏）
        Map<String, String> before = new LinkedHashMap<>();
        for (String key : updates.keySet()) {
            before.put(key, resolve(key));
        }
        AuditContext.before(before);
        AuditContext.put("changedKeys", new ArrayList<>(updates.keySet()));
        validateCppJudgeSettings(updates);
        for (Map.Entry<String, String> e : updates.entrySet()) {
            String key = e.getKey();
            String value = e.getValue() == null ? "" : e.getValue();
            if (!SettingDefaults.DEFAULTS.containsKey(key)) {
                throw new IllegalArgumentException("不允许的配置项: " + key);
            }
            int limit = AiProviderSettings.PROVIDERS_KEY.equals(key)
                    ? AiProviderSettings.MAX_PROVIDERS_LENGTH : MAX_VALUE_LENGTH;
            if (value.length() > limit) {
                throw new IllegalArgumentException(
                        "配置项 " + key + " 长度不能超过 " + limit + " 字符");
            }
            if (isSiteLogoKey(key)) {
                value = normalizeAndValidateLogoUrl(value);
            }
            // ai.providers：掩码/空 key 按 name 对回原值
            if (AiProviderSettings.PROVIDERS_KEY.equals(key)) {
                value = aiProviderSettings.normalizeForSave(value);
            }
            // 敏感项（mail.password / pmforward.* / alert.* 密钥）：留空或仅掩码 = 保留原值，防误清空；
            // 传入清除标记（后台「清除」按钮）= 清空
            if (isMaskedSettingKey(key)) {
                if (AlertSettings.CLEAR_SENTINEL.equals(value.trim())) {
                    value = "";
                } else if (value.isBlank() || value.contains(SettingDefaults.MASK)) {
                    value = resolve(key);
                }
            }
            // 告警整型参数（冷却 / 阈值 / 窗口）：非法拒绝；越界截取到范围内
            if (AlertSettings.RANGES.containsKey(key) && !value.isBlank()) {
                long parsed;
                try {
                    parsed = Long.parseLong(value.trim());
                } catch (NumberFormatException ex) {
                    throw new IllegalArgumentException("配置项 " + key + " 必须是整数");
                }
                long[] r = AlertSettings.RANGES.get(key);
                value = String.valueOf(Math.max(r[0], Math.min(r[1], parsed)));
            }
            // 告警收件人逗号分隔邮箱：逐个校验格式（空 = 发给发件邮箱）
            if ("alert.email.to".equals(key)) {
                List<String> recipients = AlertSettings.parseRecipients(value);
                value = String.join(",", recipients);
            }
            // 171/174 评测机整型参数：非法（非整数）拒绝；越界截取到范围内
            if (JUDGE_MACHINE_RANGES.containsKey(key) && !value.isBlank()) {
                long parsed;
                try {
                    parsed = Long.parseLong(value.trim());
                } catch (NumberFormatException ex) {
                    throw new IllegalArgumentException("配置项 " + key + " 必须是整数");
                }
                long[] r = JUDGE_MACHINE_RANGES.get(key);
                value = String.valueOf(Math.max(r[0], Math.min(r[1], parsed)));
            }
            // 抗抖动：时限宽容系数（double，支持小数）：非法拒绝；越界截取到 [1.0, 10.0]
            if ("judge.time.toleranceFactor".equals(key) && !value.isBlank()) {
                double parsed;
                try {
                    parsed = Double.parseDouble(value.trim());
                } catch (NumberFormatException ex) {
                    throw new IllegalArgumentException("配置项 " + key + " 必须是数字（支持小数）");
                }
                if (!Double.isFinite(parsed)) {
                    throw new IllegalArgumentException("配置项 " + key + " 必须是有限数字");
                }
                parsed = Math.max(TOLERANCE_FACTOR_RANGE[0], Math.min(TOLERANCE_FACTOR_RANGE[1], parsed));
                value = String.valueOf(parsed);
            }
            SystemSetting row = settingMapper.selectById(key);
            if (row == null) {
                row = new SystemSetting();
                row.setKey(key);
                row.setValue(value);
                settingMapper.insert(row);
            } else {
                row.setValue(value);
                row.setUpdatedAt(OffsetDateTime.now());
                settingMapper.updateById(row);
            }
        }
        return getAllForAdmin();
    }

    // ------------------------------------------------------------------
    // AI 答疑配置读取（委托 AiProviderSettings）
    // ------------------------------------------------------------------

    /** AI 答疑是否开启（默认关闭）。 */
    public boolean isAiEnabled() {
        return aiProviderSettings.isEnabled();
    }

    /** AI 系统提示（可能为空）。 */
    public String getAiSystemPrompt() {
        return aiProviderSettings.systemPrompt();
    }

    /** 每用户每日提问上限（默认 20；非法值回退 20）。 */
    public int getAiDailyLimit() {
        return aiProviderSettings.dailyLimit();
    }

    /** 大模型列表（<b>含真实 key</b>，仅供内部 AI 服务使用；顺序即优先级）。 */
    public List<AiProvider> getAiProviders() {
        return aiProviderSettings.providers();
    }

    // ------------------------------------------------------------------
    // 站点基地址 / 邮件配置读取（供内部服务使用，绝不对外回显真实值）
    // ------------------------------------------------------------------

    /** 判断文件 ID 是否被当前站点 Logo（浅色/深色）引用。 */
    public boolean isSiteLogoFile(long fileId) {
        String path = "/api/files/" + fileId;
        return path.equals(SettingDefaults.trimToEmpty(resolve("site.logoLight")))
                || path.equals(SettingDefaults.trimToEmpty(resolve("site.logoDark")));
    }

    static boolean isSiteLogoKey(String key) {
        return "site.logoLight".equals(key) || "site.logoDark".equals(key);
    }

    static String normalizeAndValidateLogoUrl(String raw) {
        String v = SettingDefaults.trimToEmpty(raw);
        if (v.isEmpty()) {
            return "";
        }
        if (v.length() > 500) {
            throw new IllegalArgumentException("站点 Logo 地址长度不能超过 500 字符");
        }
        boolean isInternalPath = v.startsWith("/") && !v.startsWith("//");
        boolean isHttpUrl = v.startsWith("http://") || v.startsWith("https://");
        if (!isInternalPath && !isHttpUrl) {
            throw new IllegalArgumentException("站点 Logo 地址必须是站内路径或 http(s) 链接");
        }
        return v;
    }

    /** 站点对外基地址（去尾斜杠；缺省回退默认值）。 */
    public String getSiteBaseUrl() {
        String v = resolve("site.baseUrl");
        if (v == null || v.isBlank()) {
            v = SettingDefaults.DEFAULTS.get("site.baseUrl");
        }
        v = v.trim();
        while (v.endsWith("/")) {
            v = v.substring(0, v.length() - 1);
        }
        return v;
    }

    /** 邮件功能是否开启（默认关闭）。 */
    public boolean isMailEnabled() {
        return mailSettings.isEnabled();
    }

    /** SMTP 服务器地址。 */
    public String getMailHost() {
        return mailSettings.host();
    }

    /** SMTP 端口（非法值回退 465）。 */
    public int getMailPort() {
        return mailSettings.port();
    }

    /** SMTP 用户名（通常即发件邮箱）。 */
    public String getMailUsername() {
        return mailSettings.username();
    }

    /** SMTP 授权码/密码（<b>敏感</b>，仅供发信内部使用，绝不落日志/响应）。 */
    public String getMailPassword() {
        return mailSettings.password();
    }

    /** 发件地址（为空时回退为 username）。 */
    public String getMailFrom() {
        return mailSettings.from();
    }

    /** 发件人显示名（默认「OJTime 在线评测」）。 */
    public String getMailFromName() {
        return mailSettings.fromName();
    }

    /** 是否使用 SSL（465 直连 SSL；false 且端口 587 走 STARTTLS）。 */
    public boolean isMailSsl() {
        return mailSettings.ssl();
    }

    // ------------------------------------------------------------------
    // 注册开关（auth.allowRegister）
    // ------------------------------------------------------------------

    /**
     * 是否开放注册（默认 {@code true}）。
     *
     * <p>关闭时：公开注册 {@code POST /api/auth/register} 被拒（400），
     * 登录页隐藏「注册」tab；管理员仍可通过「添加用户 / 批量导入」建号（不受影响）。</p>
     */
    public boolean isAllowRegister() {
        return SettingDefaults.parseBool(resolve("auth.allowRegister"), true);
    }

    /** 哇点互赠开关是否开启（默认关闭）。 */
    public boolean isGiftEnabled() {
        return SettingDefaults.parseBool(resolve("coin.gift_enabled"), false);
    }

    /** 首次 AC 发币开关（默认开启）。 */
    public boolean isCoinEnabled() {
        return SettingDefaults.parseBool(resolve("coin.enabled"), true);
    }

    /** 比赛内 AC 发币开关（默认开启）。 */
    public boolean isCoinContestEnabled() {
        return SettingDefaults.parseBool(resolve("coin.contest_enabled"), true);
    }

    // ------------------------------------------------------------------
    // C++ 评测参数（judge.cpp.*）
    // ------------------------------------------------------------------

    /** 允许的 C++ 编译标准列表（逗号分隔解析；非法 token 忽略；全非法/空则回退内置默认）。 */
    public List<String> getCppAllowedStds() {
        List<String> out = parseStdList(resolve("judge.cpp.allowedStds"));
        return out.isEmpty() ? DEFAULT_CPP_STDS : out;
    }

    /** C++ 提交默认标准（必须在允许集合内，否则回退集合首个）。 */
    public String getCppDefaultStd() {
        List<String> allowed = getCppAllowedStds();
        String d = resolve("judge.cpp.defaultStd");
        if (d != null) {
            String t = d.trim().toLowerCase(Locale.ROOT);
            if (allowed.contains(t)) {
                return t;
            }
        }
        return allowed.get(0);
    }

    /** C++ 提交默认是否开 -O2（默认 true）。 */
    public boolean isCppDefaultOptimize() {
        return SettingDefaults.parseBool(resolve("judge.cpp.defaultOptimize"), true);
    }

    // ------------------------------------------------------------------
    // 171 评测机配置（judge.*）：每次读取即时解析 → 改完下次轮询即热生效
    // ------------------------------------------------------------------

    /** 判题超时阈值（毫秒）。读取 {@code judge.judgingTimeoutMs}，截取到 {@code [1000, 86400000]}。 */
    public long getJudgeJudgingTimeoutMs(long fallback) {
        return resolveJudgeLong("judge.judgingTimeoutMs", fallback);
    }

    /** 超时回收检查周期（毫秒）。读取 {@code judge.timeoutCheckIntervalMs}，截取到 {@code [1000, 3600000]}。 */
    public long getJudgeTimeoutCheckIntervalMs(long fallback) {
        return resolveJudgeLong("judge.timeoutCheckIntervalMs", fallback);
    }

    /** 自测运行全局并发槽位。读取 {@code judge.selfrunMaxConcurrent}，截取到 {@code [1, 8]}。 */
    public int getSelfrunMaxConcurrent(int fallback) {
        return (int) resolveJudgeLong("judge.selfrunMaxConcurrent", fallback);
    }

    // ------------------------------------------------------------------
    // 174 测评机配置化：安全保护 / 默认限制 / checker / 交互题 / 调度
    // ------------------------------------------------------------------

    /** exec 命令输出上限（字节）。读取 {@code judge.output.execLimitBytes}。 */
    public int getJudgeOutputExecLimitBytes(int fallback) {
        return (int) resolveJudgeLong("judge.output.execLimitBytes", fallback);
    }

    /** 动态输出上限因子。读取 {@code judge.output.dynamicFactor}。 */
    public int getJudgeOutputDynamicFactor(int fallback) {
        return (int) resolveJudgeLong("judge.output.dynamicFactor", fallback);
    }

    /** 动态输出读截断下限（字节）。读取 {@code judge.output.minReadLimitBytes}。 */
    public int getJudgeOutputMinReadLimitBytes(int fallback) {
        return (int) resolveJudgeLong("judge.output.minReadLimitBytes", fallback);
    }

    /** 动态输出 fsize 下限（KB）。读取 {@code judge.output.fsizeFloorKb}。 */
    public int getJudgeOutputFsizeFloorKb(int fallback) {
        return (int) resolveJudgeLong("judge.output.fsizeFloorKb", fallback);
    }

    /** 默认时限（毫秒）。读取 {@code judge.default.timeMs}。 */
    public int getJudgeDefaultTimeMs(int fallback) {
        return (int) resolveJudgeLong("judge.default.timeMs", fallback);
    }

    /** 默认内存（KB）。读取 {@code judge.default.memoryKb}。 */
    public int getJudgeDefaultMemoryKb(int fallback) {
        return (int) resolveJudgeLong("judge.default.memoryKb", fallback);
    }

    /** checker 运行时限（秒）。读取 {@code judge.checker.timeS}。 */
    public int getJudgeCheckerTimeS(int fallback) {
        return (int) resolveJudgeLong("judge.checker.timeS", fallback);
    }

    /** checker 墙钟时限（秒）。读取 {@code judge.checker.wallS}。 */
    public int getJudgeCheckerWallS(int fallback) {
        return (int) resolveJudgeLong("judge.checker.wallS", fallback);
    }

    /** checker 内存上限（KB）。读取 {@code judge.checker.memKb}。 */
    public int getJudgeCheckerMemKb(int fallback) {
        return (int) resolveJudgeLong("judge.checker.memKb", fallback);
    }

    /** checker 进程数上限。读取 {@code judge.checker.processes}。 */
    public int getJudgeCheckerProcesses(int fallback) {
        return (int) resolveJudgeLong("judge.checker.processes", fallback);
    }

    /** checker 输出消息最大长度。读取 {@code judge.checker.msgMax}。 */
    public int getJudgeCheckerMsgMax(int fallback) {
        return (int) resolveJudgeLong("judge.checker.msgMax", fallback);
    }

    /** 交互题内存余量（KB）。读取 {@code judge.interactive.memMarginKb}。 */
    public int getJudgeInteractiveMemMarginKb(int fallback) {
        return (int) resolveJudgeLong("judge.interactive.memMarginKb", fallback);
    }

    /** 交互题额外进程数。读取 {@code judge.interactive.processesExtra}。 */
    public int getJudgeInteractiveProcessesExtra(int fallback) {
        return (int) resolveJudgeLong("judge.interactive.processesExtra", fallback);
    }

    /** 调度轮询间隔（毫秒）。读取 {@code judge.scheduler.pollIntervalMs}。 */
    public long getJudgeSchedulerPollIntervalMs(long fallback) {
        return resolveJudgeLong("judge.scheduler.pollIntervalMs", fallback);
    }

    /** 调度并发数。读取 {@code judge.scheduler.concurrency}。 */
    public int getJudgeSchedulerConcurrency(int fallback) {
        return (int) resolveJudgeLong("judge.scheduler.concurrency", fallback);
    }

    /**
     * 时限宽容系数（抗抖动）。读取 {@code judge.time.toleranceFactor}，截取到 {@code [1.0, 10.0]}。
     * 无值/非法回退 {@code fallback}。
     */
    public double getJudgeTimeToleranceFactor(double fallback) {
        String raw = resolve("judge.time.toleranceFactor");
        double v;
        if (raw == null || raw.isBlank()) {
            v = fallback;
        } else {
            try {
                v = Double.parseDouble(raw.trim());
            } catch (NumberFormatException e) {
                v = fallback;
            }
        }
        if (!Double.isFinite(v)) {
            v = fallback;
        }
        return Math.max(TOLERANCE_FACTOR_RANGE[0], Math.min(TOLERANCE_FACTOR_RANGE[1], v));
    }

    /** 普通题逐点并行试点名单，题号以逗号或空白分隔。 */
    public boolean isParallelCaseProblem(String pid) {
        if (pid == null) {
            return false;
        }
        String configured = resolve("judge.scheduler.parallelCaseProblems");
        return configured != null && java.util.Arrays.stream(configured.split("[,，\\s]+"))
                .anyMatch(pid::equalsIgnoreCase);
    }

    /** 额外时限宽限比例，0 表示关闭。 */
    public int getJudgeTimeGracePercent() {
        return (int) resolveJudgeLong("judge.time.gracePercent", 0);
    }

    /**
     * TLE/MLE 智能重试次数（抗抖动）。读取 {@code judge.time.retryCount}，截取到 {@code [0, 10]}。
     */
    public int getJudgeTimeRetryCount(int fallback) {
        return (int) resolveJudgeLong("judge.time.retryCount", fallback);
    }

    /**
     * 读评测机整型参数：库值 → 解析 → 范围截取；无值/解析失败回退 {@code fallback}（同样截取）。
     * 每次调用都读库，保证站内改完即热生效。
     */
    private long resolveJudgeLong(String key, long fallback) {
        long[] r = JUDGE_MACHINE_RANGES.get(key);
        String raw = resolve(key);
        long v;
        if (raw == null || raw.isBlank()) {
            v = fallback;
        } else {
            try {
                v = Long.parseLong(raw.trim());
            } catch (NumberFormatException e) {
                v = fallback;
            }
        }
        if (r != null) {
            v = Math.max(r[0], Math.min(r[1], v));
        }
        return v;
    }

    /** 解析逗号分隔的 C++ 标准串（合法 token 保留，去重保序）；空/非法返回空列表。 */
    private static List<String> parseStdList(String raw) {
        List<String> out = new ArrayList<>();
        if (raw != null) {
            for (String s : raw.split(",")) {
                String t = s.trim().toLowerCase(Locale.ROOT);
                if (!t.isEmpty() && CPP_STD_PATTERN.matcher(t).matches() && !out.contains(t)) {
                    out.add(t);
                }
            }
        }
        return out;
    }

    /** 校验 C++ 评测参数（允许集合 / 默认标准 / 默认开关）；不合法抛 IllegalArgumentException。 */
    private void validateCppJudgeSettings(Map<String, String> updates) {
        if (updates.containsKey("judge.cpp.allowedStds")) {
            String raw = updates.get("judge.cpp.allowedStds");
            if (raw != null) {
                for (String s : raw.split(",")) {
                    String t = s.trim().toLowerCase(Locale.ROOT);
                    if (t.isEmpty()) {
                        continue;
                    }
                    if (!CPP_STD_PATTERN.matcher(t).matches()) {
                        throw new IllegalArgumentException(
                                "非法的 C++ 标准: " + s.trim() + "（应形如 c++17）");
                    }
                }
            }
            if (parseStdList(raw).isEmpty()) {
                throw new IllegalArgumentException("允许的 C++ 标准集合不能为空");
            }
        }
        if (updates.containsKey("judge.cpp.defaultStd")) {
            String raw = updates.get("judge.cpp.defaultStd");
            String t = raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
            if (!CPP_STD_PATTERN.matcher(t).matches()) {
                throw new IllegalArgumentException("默认 C++ 标准非法: " + raw + "（应形如 c++17）");
            }
            List<String> allowed = updates.containsKey("judge.cpp.allowedStds")
                    ? parseStdList(updates.get("judge.cpp.allowedStds"))
                    : getCppAllowedStds();
            if (!allowed.contains(t)) {
                throw new IllegalArgumentException("默认 C++ 标准 " + t + " 不在允许集合内");
            }
        }
        if (updates.containsKey("judge.cpp.defaultOptimize")) {
            String raw = updates.get("judge.cpp.defaultOptimize");
            if (raw != null && !raw.isBlank()) {
                String v = raw.trim();
                boolean ok = v.equalsIgnoreCase("true") || v.equalsIgnoreCase("false")
                        || v.equals("1") || v.equals("0")
                        || v.equalsIgnoreCase("on") || v.equalsIgnoreCase("off")
                        || v.equalsIgnoreCase("yes") || v.equalsIgnoreCase("no");
                if (!ok) {
                    throw new IllegalArgumentException("默认 O2 开关必须是布尔值（true/false）");
                }
            }
        }
    }

    /** 每题首次 AC 发币数（默认 1；非法值回退 1，0/负数保留给发币逻辑禁发）。 */
    public int getCoinAmount() {
        String v = resolve("coin.amount");
        if (v == null) {
            return 1;
        }
        try {
            return Integer.parseInt(v.trim());
        } catch (NumberFormatException e) {
            return 1;
        }
    }

    /**
     * 修改用户名的哇点费用（145）：读系统设置 {@code user.renameCoinCost}。
     *
     * <p>默认 {@code 20}；非法值回退 20，负数按 0 处理（= 免费）。
     * 终身首次改名免费（不读此值），之后每次扣此数。</p>
     */
    public int getRenameCoinCost() {
        String v = resolve("user.renameCoinCost");
        if (v == null || v.isBlank()) {
            return 20;
        }
        try {
            int n = Integer.parseInt(v.trim());
            return Math.max(0, n);
        } catch (NumberFormatException e) {
            return 20;
        }
    }

    // ------------------------------------------------------------------
    // 内部
    // ------------------------------------------------------------------

    /** 需掩码回显、留空保留原值的敏感配置键。 */
    private boolean isMaskedSettingKey(String key) {
        return mailSettings.isMaskedKey(key)
                || alertSettings.isMaskedKey(key)
                || "pmforward.token".equals(key)
                || "pmforward.replySecret".equals(key);
    }

    /** 数据库有值用库值，否则用默认值兜底。 */
    private String resolve(String key) {
        return SettingDefaults.resolve(settingMapper, key);
    }

    public boolean isStudioPracticeEnabled() {
        return SettingDefaults.parseBool(resolve("studio.practiceEnabled"), true);
    }

    public boolean isStudioContestEnabled() {
        return SettingDefaults.parseBool(resolve("studio.contestEnabled"), true);
    }

    public boolean isStudioAllowContestMode() {
        return SettingDefaults.parseBool(resolve("studio.allowContestMode"), true);
    }

    public int getStudioRateLimitPerMin() {
        return (int) resolveJudgeLong("studio.rateLimitPerMin", 150);
    }

    public int getStudioMaxRelayConcurrent() {
        return (int) resolveJudgeLong("studio.maxRelayConcurrent", 8);
    }

    private void requireAdmin() {
        PermissionService.require(PermKeys.SYSTEM_SETTING, "仅管理员可管理系统设置");
    }

    private void requireOwner(String message) {
        if (!rolePermissionResolver.isOwner(AuthUtils.requireUser().id())) {
            throw new AccessDeniedException(message);
        }
    }
}
