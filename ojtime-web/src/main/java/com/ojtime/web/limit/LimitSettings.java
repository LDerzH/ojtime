package com.ojtime.web.limit;

import com.ojtime.web.audit.Audit;
import com.ojtime.web.audit.AuditContext;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.auth.perm.PermissionService;
import com.ojtime.web.setting.SystemSetting;
import com.ojtime.web.setting.mapper.SystemSettingMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 内容字数限制策略配置（阶段143「内容字数限制」）。
 *
 * <p>配置存于 {@code system_setting}（键见常量，前缀 {@code limit.}）。读取走
 * {@link #limit(String)}（带默认值兜底，供热路径调用，内部异常一律 fail-open 返回默认值）；
 * 写入走 {@link #update(Map)}（权限 {@code system.setting}，写审计）。</p>
 *
 * <p><b>计数口径</b>：按 Java 原始字符数（{@code String.length()}），含 Markdown 符号 /
 * 代码块 / 空白，不做任何解析或剥离——实现简单且防绕过。图片不计。</p>
 *
 * <p><b>fail-open</b>：任何读取 / 解析异常都不阻断正常发布，退回内置默认值。</p>
 */
@Service
public class LimitSettings {

    // ---------------- 配置键 ----------------
    /** 讨论帖标题上限 */
    public static final String DISCUSSION_TITLE = "limit.discussion.title";
    /** 讨论帖正文上限 */
    public static final String DISCUSSION_CONTENT = "limit.discussion.content";
    /** 讨论回复上限 */
    public static final String DISCUSSION_REPLY = "limit.discussion.reply";
    /** 题解标题上限 */
    public static final String SOLUTION_TITLE = "limit.solution.title";
    /** 题解正文上限 */
    public static final String SOLUTION_CONTENT = "limit.solution.content";
    /** 私信正文上限 */
    public static final String PM_CONTENT = "limit.pm.content";
    /** 公告标题上限 */
    public static final String ANNOUNCEMENT_TITLE = "limit.announcement.title";
    /** 公告正文上限 */
    public static final String ANNOUNCEMENT_CONTENT = "limit.announcement.content";
    /** 举报理由上限 */
    public static final String REPORT_REASON = "limit.report.reason";
    /** 班级名称上限 */
    public static final String CLAZZ_NAME = "limit.clazz.name";
    /** 班级描述上限 */
    public static final String CLAZZ_DESCRIPTION = "limit.clazz.description";
    /** 题单名称上限 */
    public static final String TRAINING_TITLE = "limit.training.title";
    /** 题单描述上限 */
    public static final String TRAINING_DESCRIPTION = "limit.training.description";
    /** 比赛标题上限 */
    public static final String CONTEST_TITLE = "limit.contest.title";
    /** 题目标题上限 */
    public static final String PROBLEM_TITLE = "limit.problem.title";
    /** 题目题面上限 */
    public static final String PROBLEM_CONTENT = "limit.problem.content";
    /** 友链名称上限 */
    public static final String LINK_NAME = "limit.link.name";
    /** 友链描述上限 */
    public static final String LINK_DESCRIPTION = "limit.link.description";
    /** 横幅标题上限 */
    public static final String BANNER_TITLE = "limit.banner.title";
    /** 用户昵称上限（预留：当前站点无昵称入口，见报告） */
    public static final String USER_NICKNAME = "limit.user.nickname";
    /** 用户签名上限（预留：当前站点无签名入口，见报告） */
    public static final String USER_SIGNATURE = "limit.user.signature";
    /** 提交代码上限 */
    public static final String RECORD_CODE = "limit.record.code";
    /** 实名姓名上限 */
    public static final String REALNAME_NAME = "limit.realname.name";
    /** 文件展示名上限 */
    public static final String FILE_NAME = "limit.file.name";
    /** 是否豁免教师 / 管理员（默认 false，不豁免） */
    public static final String EXEMPT_STAFF = "limit.exemptStaff";

    /** 单值上限范围（含两端）。 */
    public static final int MAX_LIMIT = 1_000_000;

    /** 键 → 默认上限（保持插入顺序，供管理端展示）。 */
    private static final Map<String, Integer> DEFAULTS;

    static {
        Map<String, Integer> m = new LinkedHashMap<>();
        m.put(DISCUSSION_TITLE, 100);
        m.put(DISCUSSION_CONTENT, 30000);
        m.put(DISCUSSION_REPLY, 30000);
        m.put(SOLUTION_TITLE, 100);
        m.put(SOLUTION_CONTENT, 30000);
        m.put(PM_CONTENT, 5000);
        m.put(ANNOUNCEMENT_TITLE, 100);
        m.put(ANNOUNCEMENT_CONTENT, 30000);
        m.put(REPORT_REASON, 500);
        m.put(CLAZZ_NAME, 50);
        m.put(CLAZZ_DESCRIPTION, 1000);
        m.put(TRAINING_TITLE, 100);
        m.put(TRAINING_DESCRIPTION, 5000);
        m.put(CONTEST_TITLE, 100);
        m.put(PROBLEM_TITLE, 100);
        m.put(PROBLEM_CONTENT, 100000);
        m.put(LINK_NAME, 50);
        m.put(LINK_DESCRIPTION, 200);
        m.put(BANNER_TITLE, 100);
        m.put(USER_NICKNAME, 30);
        m.put(USER_SIGNATURE, 200);
        m.put(RECORD_CODE, 65536);
        m.put(REALNAME_NAME, 64);
        m.put(FILE_NAME, 128);
        DEFAULTS = Collections.unmodifiableMap(m);
    }

    private final SystemSettingMapper settingMapper;

    public LimitSettings(SystemSettingMapper settingMapper) {
        this.settingMapper = settingMapper;
    }

    /** 全部默认值（键 → 默认上限），供管理端展示与 fail-open 兜底。 */
    public static Map<String, Integer> defaults() {
        return DEFAULTS;
    }

    /** 键是否受支持。 */
    public static boolean isKnown(String key) {
        return DEFAULTS.containsKey(key);
    }

    /** 键的默认上限；未知键返回 -1。 */
    public static int defaultOf(String key) {
        Integer v = DEFAULTS.get(key);
        return v == null ? -1 : v;
    }

    /**
     * 读取某键当前生效上限（含默认值兜底与 fail-open）。
     *
     * @return 正整数上限；未知键 / 非法配置回退默认值；内部异常回退默认值。
     */
    public int limit(String key) {
        Integer def = DEFAULTS.get(key);
        if (def == null) {
            return -1;
        }
        Integer v = readInt(key);
        if (v == null || v <= 0 || v > MAX_LIMIT) {
            return def;
        }
        return v;
    }

    /** 是否豁免教师 / 管理员（默认 false）。 */
    public boolean exemptStaff() {
        Boolean b = readBool(EXEMPT_STAFF);
        return b != null && b;
    }

    /** 当前全部生效上限（键 → 上限），供热路径 / 公开接口使用。 */
    public Map<String, Integer> load() {
        Map<String, Integer> m = new LinkedHashMap<>();
        for (String k : DEFAULTS.keySet()) {
            m.put(k, limit(k));
        }
        return m;
    }

    /** 管理端读取全部配置（字符串形式，含默认值；exemptStaff 一起返回）。 */
    public Map<String, String> readAll() {
        Map<String, String> m = new LinkedHashMap<>();
        for (Map.Entry<String, Integer> e : load().entrySet()) {
            m.put(e.getKey(), String.valueOf(e.getValue()));
        }
        m.put(EXEMPT_STAFF, String.valueOf(exemptStaff()));
        return m;
    }

    /** 公开接口读取（供前端表单做 maxlength / 计数器；exemptStaff 不外泄细节意义不大，一并返回）。 */
    public Map<String, String> readPublic() {
        return readAll();
    }

    /**
     * 管理端写入（权限 system.setting）；仅接受本模块键，非法值 400。
     *
     * <p>fail-open 仅作用于读取侧；写入侧严格校验，避免写坏配置。</p>
     */
    @Audit(action = "limit.settings.update", targetType = "setting")
    @Transactional
    public Map<String, String> update(Map<String, String> updates) {
        PermissionService.require(PermKeys.SYSTEM_SETTING, "无权限修改字数限制");
        if (updates == null || updates.isEmpty()) {
            throw new IllegalArgumentException("没有要保存的配置项");
        }
        Map<String, String> norm = new LinkedHashMap<>();
        for (Map.Entry<String, String> e : updates.entrySet()) {
            String k = e.getKey();
            String v = e.getValue() == null ? "" : e.getValue().trim();
            if (EXEMPT_STAFF.equals(k)) {
                if (!isBool(v)) {
                    throw new IllegalArgumentException(k + " 必须为 true / false");
                }
                norm.put(k, v.toLowerCase());
                continue;
            }
            if (!DEFAULTS.containsKey(k)) {
                throw new IllegalArgumentException("不允许的配置项: " + k);
            }
            norm.put(k, String.valueOf(requireInt(k, v, 1, MAX_LIMIT)));
        }
        Map<String, String> before = new LinkedHashMap<>();
        for (String k : norm.keySet()) {
            before.put(k, String.valueOf(rawWithDefault(k)));
        }
        AuditContext.before(before);
        for (Map.Entry<String, String> e : norm.entrySet()) {
            SystemSetting row = settingMapper.selectById(e.getKey());
            if (row == null) {
                row = new SystemSetting();
                row.setKey(e.getKey());
                row.setValue(e.getValue());
                settingMapper.insert(row);
            } else {
                row.setValue(e.getValue());
                row.setUpdatedAt(OffsetDateTime.now());
                settingMapper.updateById(row);
            }
        }
        return readAll();
    }

    // ------------------------------------------------------------------
    // 内部（全部 fail-open：任何异常都不抛出）
    // ------------------------------------------------------------------

    private String raw(String key) {
        try {
            SystemSetting row = settingMapper.selectById(key);
            return row == null ? null : row.getValue();
        } catch (Exception e) {
            return null;
        }
    }

    private String rawWithDefault(String key) {
        String v = raw(key);
        return v == null ? "" : v;
    }

    private Integer readInt(String key) {
        String v = raw(key);
        if (v == null || v.isBlank()) {
            return null;
        }
        try {
            return Integer.parseInt(v.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private Boolean readBool(String key) {
        String v = raw(key);
        if (v == null || v.isBlank()) {
            return null;
        }
        String t = v.trim().toLowerCase();
        if ("true".equals(t) || "1".equals(t) || "on".equals(t) || "yes".equals(t)) {
            return true;
        }
        if ("false".equals(t) || "0".equals(t) || "off".equals(t) || "no".equals(t)) {
            return false;
        }
        return null;
    }

    private static boolean isBool(String v) {
        if (v == null) {
            return false;
        }
        String t = v.trim().toLowerCase();
        return "true".equals(t) || "false".equals(t) || "1".equals(t) || "0".equals(t)
                || "on".equals(t) || "off".equals(t) || "yes".equals(t) || "no".equals(t);
    }

    private static int requireInt(String key, String v, int min, int max) {
        if (v == null || v.isBlank()) {
            throw new IllegalArgumentException(key + " 不能为空");
        }
        int x;
        try {
            x = Integer.parseInt(v.trim());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(key + " 必须为整数");
        }
        if (x < min || x > max) {
            throw new IllegalArgumentException(key + " 必须在 [" + min + ", " + max + "] 之间");
        }
        return x;
    }
}
