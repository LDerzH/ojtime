package com.ojtime.web.clazz;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.ojtime.web.auth.AuthUtils;
import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.auth.perm.RolePermissions;
import com.ojtime.web.clazz.entity.Clazz;
import com.ojtime.web.clazz.entity.ClazzFeature;
import com.ojtime.web.clazz.mapper.ClazzFeatureMapper;
import com.ojtime.web.clazz.mapper.ClazzMemberMapper;
import com.ojtime.web.clazz.mapper.ClazzMapper;
import com.ojtime.web.clazz.entity.ClazzMember;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 班级功能开关服务（阶段68）。
 *
 * <p><b>语义</b>：</p>
 * <ul>
 *   <li>键值式开关，当前支持 {@code shop}（商城/兑换）、{@code ai}（AI 答疑）。</li>
 *   <li>「没有对应行」= 开放（默认开启）。</li>
 *   <li><b>学生</b>：可用功能 = 其所在（未删除）班级的<b>并集</b> —— 任一班开启即可用；
 *       无班级 → 默认开启。任一功能在其所有班都被显式关闭时 → 不可用。</li>
 *   <li><b>教师/管理员</b>（持 {@code identity.teacher}/{@code identity.admin}）：<b>不受</b>班级开关限制（恒可用）。</li>
 * </ul>
 *
 * <p>身份判定复用现成口径 {@link RolePermissions#canSeeRealname(Set)}（即「持身份标识点」）。</p>
 */
@Service
public class ClazzFeatureService {

    /** 商城功能键。 */
    public static final String FEATURE_SHOP = "shop";

    /** AI 答疑功能键。 */
    public static final String FEATURE_AI = "ai";

    /** 当前支持的全部功能键（便于以后扩展）。 */
    private static final Set<String> KNOWN_FEATURES =
            new LinkedHashSet<>(List.of(FEATURE_SHOP, FEATURE_AI));

    /** 全部功能的默认值（默认开启）。 */
    private static final Boolean DEFAULT_ENABLED = Boolean.TRUE;

    private final ClazzFeatureMapper clazzFeatureMapper;
    private final ClazzMapper clazzMapper;
    private final ClazzMemberMapper clazzMemberMapper;

    public ClazzFeatureService(ClazzFeatureMapper clazzFeatureMapper,
                               ClazzMapper clazzMapper,
                               ClazzMemberMapper clazzMemberMapper) {
        this.clazzFeatureMapper = clazzFeatureMapper;
        this.clazzMapper = clazzMapper;
        this.clazzMemberMapper = clazzMemberMapper;
    }

    // ------------------------------------------------------------------
    // 当前用户可用功能
    // ------------------------------------------------------------------

    /**
     * 当前用户可用的功能集合（合并后）。
     *
     * <p>返回 {@code feature → 是否可用}。教师/管理员恒为可用；学生按所在班级并集计算；
     * 未登录返回全默认（可用）。</p>
     */
    public Map<String, Boolean> myFeatures(CurrentUser cu) {
        Map<String, Boolean> out = defaultMap();
        if (cu == null) {
            return out;
        }
        // 教师/管理员不受班级开关限制
        if (isStaff(cu)) {
            return out;
        }
        List<Long> clazzIds = liveClazzIdsOf(cu.id());
        if (clazzIds.isEmpty()) {
            return out;
        }
        for (String feature : KNOWN_FEATURES) {
            Set<Long> disabled = disabledClazzIds(clazzIds, feature);
            // 任一班未禁用 → 可用
            boolean anyEnabled = clazzIds.stream().anyMatch(cid -> !disabled.contains(cid));
            out.put(feature, anyEnabled);
        }
        return out;
    }

    /** 当前用户是否可用商城功能（学生按班级并集；教师/管理员恒可用）。 */
    public boolean shopEnabledFor(CurrentUser cu) {
        return Boolean.TRUE.equals(myFeatures(cu).get(FEATURE_SHOP));
    }

    /**
     * 硬校验：当前登录学生若所在班级全部关闭了商城功能 → 403。
     *
     * <p>未登录（匿名）直接放行（匿名不可能是「某班学生」；公开商品列表另行按需调用）。</p>
     */
    public void requireShopEnabled() {
        CurrentUser cu = AuthUtils.currentUser();
        if (cu == null) {
            return;
        }
        if (!shopEnabledFor(cu)) {
            throw new AccessDeniedException("你所在班级已关闭商城功能，如需使用请联系老师");
        }
    }

    /** 当前用户是否可用 AI 答疑（学生按班级并集；教师/管理员恒可用）。 */
    public boolean aiEnabledFor(CurrentUser cu) {
        return Boolean.TRUE.equals(myFeatures(cu).get(FEATURE_AI));
    }

    /**
     * 硬校验：当前用户所在班级全部关闭了 AI 答疑 → 403。
     *
     * <p>显式接收 {@link CurrentUser}：AI 流式接口在异步线程里执行，SecurityContext
     * （ThreadLocal）已不可用，必须由调用方在请求线程里取好再传进来；{@code null} 直接放行。</p>
     */
    public void requireAiEnabled(CurrentUser cu) {
        if (cu == null) {
            return;
        }
        if (!aiEnabledFor(cu)) {
            throw new AccessDeniedException("你所在班级已关闭 AI 答疑，如需使用请联系老师");
        }
    }

    // ------------------------------------------------------------------
    // 管理端：单班开关读写
    // ------------------------------------------------------------------

    /** 某班的功能开关（缺省补默认值）。 */
    public Map<String, Boolean> clazzFeatures(Long clazzId) {
        Map<String, Boolean> out = defaultMap();
        if (clazzId == null) {
            return out;
        }
        for (ClazzFeature f : clazzFeatureMapper.selectList(
                new LambdaQueryWrapper<ClazzFeature>().eq(ClazzFeature::getClazzId, clazzId))) {
            if (f.getFeature() != null) {
                out.put(f.getFeature(), Boolean.TRUE.equals(f.getEnabled()));
            }
        }
        return out;
    }

    /**
     * 批量设置某班的功能开关（幂等 upsert）。
     *
     * @param clazzId 班级 id
     * @param values  feature → enabled；未知 feature 键 → 400
     * @return 更新后的完整开关表
     */
    @Transactional
    public Map<String, Boolean> updateClazzFeatures(Long clazzId, Map<String, Boolean> values) {
        if (clazzId == null) {
            throw new IllegalArgumentException("班级 id 不能为空");
        }
        if (values != null) {
            for (Map.Entry<String, Boolean> e : values.entrySet()) {
                String feature = e.getKey() == null ? "" : e.getKey().trim();
                if (!KNOWN_FEATURES.contains(feature)) {
                    throw new IllegalArgumentException("未知的功能键: " + e.getKey());
                }
                boolean enabled = e.getValue() == null || e.getValue();
                clazzFeatureMapper.upsert(clazzId, feature, enabled);
            }
        }
        return clazzFeatures(clazzId);
    }

    /** 当前支持的功能键（供前端/文档展示）。 */
    public Set<String> knownFeatures() {
        return KNOWN_FEATURES;
    }

    // ------------------------------------------------------------------
    // 内部
    // ------------------------------------------------------------------

    /** 用户是否为教师/管理员（身份标识点口径）。 */
    private static boolean isStaff(CurrentUser cu) {
        return RolePermissions.canSeeRealname(cu.permissions());
    }

    /** 用户所在「未删除」班级 id 列表。 */
    private List<Long> liveClazzIdsOf(Long userId) {
        if (userId == null) {
            return List.of();
        }
        List<Long> ids = clazzMemberMapper.selectList(
                        new LambdaQueryWrapper<ClazzMember>().eq(ClazzMember::getUserId, userId))
                .stream().map(ClazzMember::getClazzId).filter(java.util.Objects::nonNull).distinct().toList();
        if (ids.isEmpty()) {
            return List.of();
        }
        return clazzMapper.selectList(new LambdaQueryWrapper<Clazz>()
                        .in(Clazz::getId, ids)
                        .eq(Clazz::getDeleted, false))
                .stream().map(Clazz::getId).toList();
    }

    /** 在给定班级中，显式关闭了某功能的班级 id 集合。 */
    private Set<Long> disabledClazzIds(List<Long> clazzIds, String feature) {
        Set<Long> disabled = new LinkedHashSet<>();
        List<ClazzFeature> rows = clazzFeatureMapper.selectList(
                new LambdaQueryWrapper<ClazzFeature>()
                        .in(ClazzFeature::getClazzId, clazzIds)
                        .eq(ClazzFeature::getFeature, feature));
        for (ClazzFeature f : rows) {
            if (f.getClazzId() != null && !Boolean.TRUE.equals(f.getEnabled())) {
                disabled.add(f.getClazzId());
            }
        }
        return disabled;
    }

    private static Map<String, Boolean> defaultMap() {
        Map<String, Boolean> out = new LinkedHashMap<>();
        for (String f : KNOWN_FEATURES) {
            out.put(f, DEFAULT_ENABLED);
        }
        return out;
    }
}
