package com.ojtime.web.clazz;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.ojtime.web.auth.AuthUtils;
import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.auth.perm.RolePermissions;
import com.ojtime.web.clazz.entity.Clazz;
import com.ojtime.web.clazz.entity.ClazzFeature;
import com.ojtime.web.clazz.mapper.ClazzFeatureMapper;
import com.ojtime.web.setting.SystemSettingService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.Map;

/** 班级功能开关及学生的功能访问范围。 */
@Service
public class ClazzFeatureService {

    public static final String FEATURE_SHOP = "shop";
    public static final String FEATURE_AI = "ai";
    public static final String FEATURE_STUDIO_PRACTICE = "studioPractice";
    public static final String FEATURE_DUEL = "duel";
    public static final String FEATURE_COMMUNITY_WRITE = "communityWrite";
    public static final String FEATURE_ONLINE_IDE = "onlineIde";

    private static final Map<String, Boolean> DEFAULTS = Map.of(
            FEATURE_SHOP, true,
            FEATURE_AI, false,
            FEATURE_STUDIO_PRACTICE, true,
            FEATURE_DUEL, true,
            FEATURE_COMMUNITY_WRITE, true,
            FEATURE_ONLINE_IDE, true);

    private final ClazzFeatureMapper clazzFeatureMapper;
    private final JdbcTemplate jdbc;

    public ClazzFeatureService(ClazzFeatureMapper clazzFeatureMapper, JdbcTemplate jdbc) {
        this.clazzFeatureMapper = clazzFeatureMapper;
        this.jdbc = jdbc;
    }

    public Map<String, Boolean> myFeatures(CurrentUser user) {
        Map<String, Boolean> features = defaultMap();
        for (String feature : DEFAULTS.keySet()) {
            features.put(feature, enabledFor(user, feature));
        }
        return features;
    }

    public boolean enabledFor(CurrentUser user, String feature) {
        return user == null ? DEFAULTS.get(feature)
                : enabledFor(user.id(), RolePermissions.canSeeRealname(user.permissions()), feature);
    }

    /** 教师不受班级开关限制；其余用户任一在籍班级开启即可用。 */
    public boolean enabledFor(long userId, boolean staff, String feature) {
        return staff || clazzFeatureMapper.enabledForStudent(userId, feature, DEFAULTS.get(feature));
    }

    /** 常规班级管理限制学生只在一个班；旧数据多班时用 ID 最小的已开启班级。 */
    public Clazz answerClass(long userId) {
        return clazzFeatureMapper.selectAnswerClass(userId, FEATURE_AI);
    }

    public boolean shopEnabledFor(CurrentUser user) {
        return enabledFor(user, FEATURE_SHOP);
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

    public CurrentUser requireCommunityWrite() {
        CurrentUser user = AuthUtils.requireUser();
        if (!enabledFor(user, FEATURE_COMMUNITY_WRITE)) {
            throw new AccessDeniedException("当前班级的题解与讨论为只读");
        }
        return user;
    }

    public void requireOnlineIdeEnabled() {
        CurrentUser user = AuthUtils.requireUser();
        if (!enabledFor(user, FEATURE_ONLINE_IDE)) {
            throw new AccessDeniedException("你所在班级已关闭在线 IDE，如需使用请联系老师");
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
            if (values.keySet().stream().anyMatch(k -> k != null && FEATURE_DUEL.equals(k.trim()))) {
                jdbc.execute(SystemSettingService.DUEL_MATCHMAKING_LOCK);
            }
            for (Map.Entry<String, Boolean> e : values.entrySet()) {
                String feature = e.getKey() == null ? "" : e.getKey().trim();
                if (!DEFAULTS.containsKey(feature)) {
                    throw new IllegalArgumentException("未知的功能键: " + e.getKey());
                }
                boolean enabled = e.getValue() == null ? DEFAULTS.get(feature) : e.getValue();
                clazzFeatureMapper.upsert(clazzId, feature, enabled);
            }
        }
        return clazzFeatures(clazzId);
    }

    private static Map<String, Boolean> defaultMap() {
        return new LinkedHashMap<>(DEFAULTS);
    }
}
