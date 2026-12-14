package com.ojtime.web.audit;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 审计上下文（阶段57）：业务方法可主动补充切面拿不到的信息（如「改前的值」快照），
 * 或覆盖目标 id / 名称（如 void 方法拿不到返回值时）。
 *
 * <p>典型用法（在 Service 的 update 方法里，读到旧实体后立即打点）：</p>
 * <pre>{@code
 * Entity old = mapper.selectById(id);
 * AuditContext.before(old);   // 立即序列化快照，后续对 old 的修改不影响已存内容
 * ... 修改 old ...
 * }</pre>
 *
 * <p>线程隔离（ThreadLocal）；切面在方法结束后统一 {@link #drain()} / {@link #drainTargetId()}
 * 并 {@link #clear()}。</p>
 */
public final class AuditContext {

    private AuditContext() {
    }

    private static final ThreadLocal<Map<String, JsonNode>> HOLDER =
            ThreadLocal.withInitial(LinkedHashMap::new);
    private static final ThreadLocal<String> TARGET_ID = new ThreadLocal<>();
    private static final ThreadLocal<String> TARGET_NAME = new ThreadLocal<>();
    private static final ThreadLocal<Boolean> UNCHANGED = new ThreadLocal<>();

    public static void unchanged() {
        UNCHANGED.set(true);
    }

    static boolean isUnchanged() {
        return Boolean.TRUE.equals(UNCHANGED.get());
    }

    /**
     * 记录「改前」快照（立即脱敏序列化，避免后续对象被原地修改影响内容）。
     *
     * <p>键为 {@code before}；重复调用覆盖前值。</p>
     */
    public static void before(Object snapshot) {
        put("before", snapshot);
    }

    /** 记录自定义明细键值（同样立即脱敏序列化）。 */
    public static void put(String key, Object value) {
        if (key == null || key.isBlank()) {
            return;
        }
        try {
            HOLDER.get().put(key, AuditJson.sanitize(value));
        } catch (Exception ignored) {
            // 打点失败绝不影响业务
        }
    }

    /** 覆盖目标 id（当方法无返回值 / idArg 取不到时用，如重置密码对应用户名）。 */
    public static void targetId(Object id) {
        if (id != null) {
            TARGET_ID.set(String.valueOf(id));
        }
    }

    /** 覆盖目标名称。 */
    public static void targetName(String name) {
        if (name != null && !name.isBlank()) {
            TARGET_NAME.set(name);
        }
    }

    /** 取出并返回当前线程累积的明细（不清空）。 */
    static Map<String, JsonNode> drain() {
        return HOLDER.get();
    }

    static String drainTargetId() {
        return TARGET_ID.get();
    }

    static String drainTargetName() {
        return TARGET_NAME.get();
    }

    /** 清理当前线程累积的明细与目标覆盖。 */
    static void clear() {
        HOLDER.remove();
        TARGET_ID.remove();
        TARGET_NAME.remove();
        UNCHANGED.remove();
    }
}
