package com.ojtime.web.ai.teacher;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.ojtime.web.ai.dto.AiProvider;
import com.ojtime.web.audit.Audit;
import com.ojtime.web.auth.AuthUtils;
import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.auth.perm.PermissionService;
import com.ojtime.web.common.ResourceNotFoundException;
import com.ojtime.web.record.entity.User;
import com.ojtime.web.record.mapper.UserMapper;
import com.ojtime.web.role.UserRoleService;
import com.ojtime.web.setting.SystemSettingService;
import com.ojtime.web.ai.teacher.crypto.SecretCipher;
import com.ojtime.web.ai.teacher.dto.TeacherAiAdminVO;
import com.ojtime.web.ai.teacher.dto.TeacherAiConfigRequest;
import com.ojtime.web.ai.teacher.dto.TeacherAiConfigVO;
import com.ojtime.web.ai.teacher.dto.TeacherAiGrantVO;
import com.ojtime.web.ai.teacher.dto.TeacherAiStatusVO;
import com.ojtime.web.ai.teacher.entity.TeacherAiConfig;
import com.ojtime.web.ai.teacher.entity.TeacherAiGrant;
import com.ojtime.web.ai.teacher.mapper.TeacherAiConfigMapper;
import com.ojtime.web.ai.teacher.mapper.TeacherAiGrantMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * 教师个人 AI 配置 + 站点 AI 授权服务。
 *
 * <p>apiKey 以 AES-GCM 密文存 {@code teacher_ai_config.api_key_enc}；回显只给掩码。</p>
 */
@Service
public class TeacherAiConfigService {

    private final TeacherAiConfigMapper configMapper;
    private final TeacherAiGrantMapper grantMapper;
    private final SecretCipher cipher;
    private final UserMapper userMapper;
    private final UserRoleService userRoleService;
    private final SystemSettingService settingService;

    public TeacherAiConfigService(TeacherAiConfigMapper configMapper,
                                  TeacherAiGrantMapper grantMapper,
                                  SecretCipher cipher,
                                  UserMapper userMapper,
                                  UserRoleService userRoleService,
                                  SystemSettingService settingService) {
        this.configMapper = configMapper;
        this.grantMapper = grantMapper;
        this.cipher = cipher;
        this.userMapper = userMapper;
        this.userRoleService = userRoleService;
        this.settingService = settingService;
    }

    // ------------------------------------------------------------------
    // 教师个人配置
    // ------------------------------------------------------------------

    /** 我的配置（掩码回显）。 */
    public TeacherAiConfigVO getMine() {
        CurrentUser cu = AuthUtils.requireUser();
        TeacherAiConfig c = configMapper.selectById(cu.id());
        TeacherAiConfigVO vo = toVO(c);
        vo.setMode(resolveMode(cu.id(), c));
        return vo;
    }

    /** 保存我的配置（apiKey 空/掩码 = 保留原值）。 */
    @Audit(action = "train.ai.config.save", targetType = "teacher_ai_config", idArg = -1)
    @Transactional
    public TeacherAiConfigVO saveMine(TeacherAiConfigRequest req) {
        CurrentUser cu = AuthUtils.requireUser();
        TeacherAiConfig c = configMapper.selectById(cu.id());
        boolean create = c == null;
        if (create) {
            c = new TeacherAiConfig();
            c.setUserId(cu.id());
            c.setCreatedAt(OffsetDateTime.now());
        }
        if (req != null) {
            if (req.getName() != null) {
                c.setName(trim(req.getName()));
            }
            if (req.getBaseUrl() != null) {
                c.setBaseUrl(trim(req.getBaseUrl()));
            }
            if (req.getModel() != null) {
                c.setModel(trim(req.getModel()));
            }
            if (req.getEnabled() != null) {
                c.setEnabled(req.getEnabled());
            }
            // apiKey：空 / 只含掩码 → 保留原密文；否则加密新值
            String key = req.getApiKey();
            if (!SecretCipher.isMaskedOrBlank(key)) {
                c.setApiKeyEnc(cipher.encrypt(key.trim()));
            }
        }
        if (c.getEnabled() == null) {
            c.setEnabled(true);
        }
        c.setUpdatedAt(OffsetDateTime.now());
        if (create) {
            configMapper.insert(c);
        } else {
            configMapper.updateById(c);
        }
        TeacherAiConfigVO vo = toVO(c);
        vo.setMode(resolveMode(cu.id(), c));
        return vo;
    }

    /** AI 配置状态。 */
    public TeacherAiStatusVO status() {
        CurrentUser cu = AuthUtils.requireUser();
        TeacherAiConfig c = configMapper.selectById(cu.id());
        boolean granted = isGranted(cu.id());
        boolean siteAi = siteAiAvailable();
        String mode = resolveMode(cu.id(), c);
        TeacherAiStatusVO vo = new TeacherAiStatusVO();
        vo.setMode(mode);
        vo.setConfigured(!"rule".equals(mode));
        vo.setSiteGranted(granted);
        vo.setSiteAiAvailable(siteAi);
        return vo;
    }

    // ------------------------------------------------------------------
    // 解析：给选题用的可用 provider 配置
    // ------------------------------------------------------------------

    /**
     * 解析某教师可用的 AI provider 候选（按优先级；含 failover）。
     * 优先教师自己的配置（单条），其次（若被授权）站点共享的全部可用 provider。
     */
    public List<AiProvider> resolveProviders(Long userId) {
        TeacherAiConfig c = userId == null ? null : configMapper.selectById(userId);
        AiProvider own = toCfg(c);
        if (own != null && own.usable()) {
            List<AiProvider> single = new ArrayList<>();
            single.add(own);
            return single;
        }
        List<AiProvider> out = new ArrayList<>();
        if (userId != null && isGranted(userId)) {
            for (AiProvider p : settingService.getAiProviders()) {
                if (p != null && p.usable()) {
                    out.add(p);
                }
            }
        }
        return out;
    }

    AiProvider findOwnProvider(long userId) {
        AiProvider provider = toCfg(configMapper.selectById(userId));
        return provider != null && provider.usable() ? provider : null;
    }

    /** own | site | rule */
    private String resolveMode(Long userId, TeacherAiConfig c) {
        AiProvider own = toCfg(c);
        if (own != null && own.usable()) {
            return "own";
        }
        if (userId != null && isGranted(userId) && siteAiAvailable()) {
            return "site";
        }
        return "rule";
    }

    private boolean siteAiAvailable() {
        for (AiProvider p : settingService.getAiProviders()) {
            if (p != null && p.usable()) {
                return true;
            }
        }
        return false;
    }

    /** 实体 → provider 配置（解密 apiKey）；不完整返回 null。 */
    private AiProvider toCfg(TeacherAiConfig c) {
        if (c == null || Boolean.FALSE.equals(c.getEnabled())) {
            return null;
        }
        AiProvider p = new AiProvider();
        p.setName(c.getName() == null || c.getName().isBlank() ? "teacher-own" : c.getName());
        p.setBaseUrl(c.getBaseUrl());
        p.setModel(c.getModel());
        p.setEnabled(true);
        p.setApiKey(cipher.decrypt(c.getApiKeyEnc()));
        return p;
    }

    // ------------------------------------------------------------------
    // Owner / 管理员：站点 AI 授权
    // ------------------------------------------------------------------

    /** 是否被授权用站点共享 AI。 */
    public boolean isGranted(Long userId) {
        if (userId == null) {
            return false;
        }
        return grantMapper.selectById(userId) != null;
    }

    /** 授权列表 + 候选（全部教师/员工）。 */
    public TeacherAiAdminVO adminList() {
        PermissionService.require(PermKeys.TRAIN_AI_GRANT, "仅管理员可管理站点 AI 授权");
        TeacherAiAdminVO vo = new TeacherAiAdminVO();
        Set<Long> grantedIds = new java.util.LinkedHashSet<>();
        List<TeacherAiGrant> grants = grantMapper.selectList(
                new LambdaQueryWrapper<TeacherAiGrant>().orderByDesc(TeacherAiGrant::getCreatedAt));
        for (TeacherAiGrant g : grants) {
            grantedIds.add(g.getUserId());
            TeacherAiGrantVO item = toGrantVO(g.getUserId(), true);
            item.setGrantedAt(g.getCreatedAt());
            item.setGrantedBy(g.getGrantedBy());
            vo.getGrants().add(item);
        }
        for (Long uid : userRoleService.staffUserIds()) {
            if (grantedIds.contains(uid)) {
                continue;
            }
            TeacherAiGrantVO item = toGrantVO(uid, false);
            if (item.getUsername() != null) {
                vo.getCandidates().add(item);
            }
        }
        return vo;
    }

    /** 授权某教师使用站点共享 AI（幂等）。 */
    @Audit(action = "train.ai.grant", targetType = "teacher_ai_grant")
    @Transactional
    public void grant(Long userId) {
        CurrentUser cu = PermissionService.require(PermKeys.TRAIN_AI_GRANT, "仅管理员可管理站点 AI 授权");
        if (userId == null) {
            throw new IllegalArgumentException("userId 不能为空");
        }
        User u = userMapper.selectById(userId);
        if (u == null) {
            throw new ResourceNotFoundException("用户不存在: id=" + userId);
        }
        if (grantMapper.selectById(userId) != null) {
            return;
        }
        TeacherAiGrant g = new TeacherAiGrant();
        g.setUserId(userId);
        g.setGrantedBy(cu.id());
        g.setCreatedAt(OffsetDateTime.now());
        grantMapper.insert(g);
    }

    /** 撤销授权。 */
    @Audit(action = "train.ai.revoke", targetType = "teacher_ai_grant")
    @Transactional
    public void revoke(Long userId) {
        PermissionService.require(PermKeys.TRAIN_AI_GRANT, "仅管理员可管理站点 AI 授权");
        if (userId == null) {
            return;
        }
        grantMapper.deleteById(userId);
    }

    // ------------------------------------------------------------------
    // 内部
    // ------------------------------------------------------------------

    private TeacherAiConfigVO toVO(TeacherAiConfig c) {
        TeacherAiConfigVO vo = new TeacherAiConfigVO();
        if (c == null) {
            vo.setEnabled(false);
            vo.setHasApiKey(false);
            vo.setApiKeyMasked("");
            return vo;
        }
        vo.setName(c.getName());
        vo.setBaseUrl(c.getBaseUrl());
        vo.setModel(c.getModel());
        vo.setEnabled(c.getEnabled());
        String plain = cipher.decrypt(c.getApiKeyEnc());
        vo.setHasApiKey(plain != null && !plain.isBlank());
        vo.setApiKeyMasked(plain == null ? "" : SecretCipher.mask(plain));
        return vo;
    }

    private TeacherAiGrantVO toGrantVO(Long userId, boolean granted) {
        TeacherAiGrantVO vo = new TeacherAiGrantVO();
        vo.setUserId(userId);
        vo.setGranted(granted);
        User u = userId == null ? null : userMapper.selectById(userId);
        if (u != null) {
            vo.setUsername(u.getUsername());
            vo.setRealname(u.getRealname());
        }
        return vo;
    }

    private static String trim(String s) {
        return s == null ? "" : s.trim();
    }
}
