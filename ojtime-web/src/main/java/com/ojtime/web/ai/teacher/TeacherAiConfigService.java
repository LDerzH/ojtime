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
import com.ojtime.web.ai.teacher.dto.TeacherAiConfigItemRequest;
import com.ojtime.web.ai.teacher.dto.TeacherAiConfigItemVO;
import com.ojtime.web.ai.teacher.dto.TeacherAiConfigRequest;
import com.ojtime.web.ai.teacher.dto.TeacherAiConfigVO;
import com.ojtime.web.ai.teacher.dto.TeacherAiGrantVO;
import com.ojtime.web.ai.teacher.dto.TeacherAiStatusVO;
import com.ojtime.web.ai.teacher.entity.TeacherAiConfigItem;
import com.ojtime.web.ai.teacher.entity.TeacherAiGrant;
import com.ojtime.web.ai.teacher.mapper.TeacherAiConfigItemMapper;
import com.ojtime.web.ai.teacher.mapper.TeacherAiGrantMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 教师个人 AI 配置（可多条、可排序）+ 站点 AI 授权服务。
 *
 * <p>2026-12-24 起：同一教师可保存多条配置（teacher_ai_config_item），按 sortOrder 升序优先使用，
 * 前面的不可用/失败时依次尝试后面的；旧单条配置（teacher_ai_config）由 V9 迁移搬入新表，旧表保留不动。</p>
 *
 * <p>apiKey 以 AES-GCM 密文存 {@code api_key_enc}；回显只给掩码。</p>
 */
@Service
public class TeacherAiConfigService {

    private final TeacherAiConfigItemMapper itemMapper;
    private final TeacherAiGrantMapper grantMapper;
    private final SecretCipher cipher;
    private final UserMapper userMapper;
    private final UserRoleService userRoleService;
    private final SystemSettingService settingService;

    public TeacherAiConfigService(TeacherAiConfigItemMapper itemMapper,
                                  TeacherAiGrantMapper grantMapper,
                                  SecretCipher cipher,
                                  UserMapper userMapper,
                                  UserRoleService userRoleService,
                                  SystemSettingService settingService) {
        this.itemMapper = itemMapper;
        this.grantMapper = grantMapper;
        this.cipher = cipher;
        this.userMapper = userMapper;
        this.userRoleService = userRoleService;
        this.settingService = settingService;
    }

    // ------------------------------------------------------------------
    // 教师个人配置（多条 + 排序）
    // ------------------------------------------------------------------

    /** 我的全部配置（掩码回显，按 sortOrder 升序）。 */
    public List<TeacherAiConfigItemVO> listMine() {
        CurrentUser cu = AuthUtils.requireUser();
        List<TeacherAiConfigItemVO> out = new ArrayList<>();
        for (TeacherAiConfigItem it : itemsOf(cu.id())) {
            out.add(toItemVO(it));
        }
        return out;
    }

    /** 新增一条配置，排在最后。 */
    @Audit(action = "train.ai.config.create", targetType = "teacher_ai_config_item")
    @Transactional
    public TeacherAiConfigItemVO createMine(TeacherAiConfigItemRequest req) {
        CurrentUser cu = AuthUtils.requireUser();
        if (req == null) {
            throw new IllegalArgumentException("请求不能为空");
        }
        String baseUrl = trim(req.getBaseUrl());
        String model = trim(req.getModel());
        if (baseUrl.isEmpty()) {
            throw new IllegalArgumentException("请填写 API 地址（baseUrl）");
        }
        if (model.isEmpty()) {
            throw new IllegalArgumentException("请填写模型名称（model）");
        }
        TeacherAiConfigItem it = new TeacherAiConfigItem();
        it.setUserId(cu.id());
        it.setName(nameOrDefault(req.getName()));
        it.setBaseUrl(baseUrl);
        it.setModel(model);
        String key = req.getApiKey();
        if (!SecretCipher.isMaskedOrBlank(key)) {
            it.setApiKeyEnc(cipher.encrypt(key.trim()));
        }
        it.setEnabled(req.getEnabled() == null || req.getEnabled());
        it.setSortOrder(nextSortOrder(cu.id()));
        OffsetDateTime now = OffsetDateTime.now();
        it.setCreatedAt(now);
        it.setUpdatedAt(now);
        itemMapper.insert(it);
        return toItemVO(it);
    }

    /** 更新我的一条配置（apiKey 空/掩码 = 保留原值）。 */
    @Audit(action = "train.ai.config.update", targetType = "teacher_ai_config_item", idArg = 0)
    @Transactional
    public TeacherAiConfigItemVO updateMine(long id, TeacherAiConfigItemRequest req) {
        CurrentUser cu = AuthUtils.requireUser();
        TeacherAiConfigItem it = requireOwn(cu.id(), id);
        if (req != null) {
            if (req.getName() != null) {
                it.setName(nameOrDefault(req.getName()));
            }
            if (req.getBaseUrl() != null) {
                String v = trim(req.getBaseUrl());
                if (v.isEmpty()) {
                    throw new IllegalArgumentException("请填写 API 地址（baseUrl）");
                }
                it.setBaseUrl(v);
            }
            if (req.getModel() != null) {
                String v = trim(req.getModel());
                if (v.isEmpty()) {
                    throw new IllegalArgumentException("请填写模型名称（model）");
                }
                it.setModel(v);
            }
            if (req.getEnabled() != null) {
                it.setEnabled(req.getEnabled());
            }
            String key = req.getApiKey();
            if (!SecretCipher.isMaskedOrBlank(key)) {
                it.setApiKeyEnc(cipher.encrypt(key.trim()));
            }
        }
        it.setUpdatedAt(OffsetDateTime.now());
        itemMapper.updateById(it);
        return toItemVO(it);
    }

    /** 删除我的一条配置。 */
    @Audit(action = "train.ai.config.delete", targetType = "teacher_ai_config_item", idArg = 0)
    @Transactional
    public void deleteMine(long id) {
        CurrentUser cu = AuthUtils.requireUser();
        TeacherAiConfigItem it = requireOwn(cu.id(), id);
        itemMapper.deleteById(it.getId());
    }

    /**
     * 调整我的配置顺序：按传入 ids 的顺序排列，未列出的保持原相对顺序排在后面。
     * 只会重排当前用户自己的条目。
     */
    @Audit(action = "train.ai.config.order", targetType = "teacher_ai_config_item")
    @Transactional
    public List<TeacherAiConfigItemVO> reorderMine(List<Long> ids) {
        CurrentUser cu = AuthUtils.requireUser();
        List<TeacherAiConfigItem> items = itemsOf(cu.id());
        List<TeacherAiConfigItem> ordered = new ArrayList<>();
        Set<Long> seen = new HashSet<>();
        if (ids != null) {
            for (Long id : ids) {
                if (id == null || seen.contains(id)) {
                    continue;
                }
                for (TeacherAiConfigItem it : items) {
                    if (it.getId().equals(id)) {
                        ordered.add(it);
                        seen.add(id);
                        break;
                    }
                }
            }
        }
        for (TeacherAiConfigItem it : items) {
            if (!seen.contains(it.getId())) {
                ordered.add(it);
            }
        }
        int order = 0;
        OffsetDateTime now = OffsetDateTime.now();
        for (TeacherAiConfigItem it : ordered) {
            if (it.getSortOrder() == null || it.getSortOrder() != order) {
                it.setSortOrder(order);
                it.setUpdatedAt(now);
                itemMapper.updateById(it);
            }
            order++;
        }
        return listMine();
    }

    // ------------------------------------------------------------------
    // 兼容旧的单条配置接口（读写第一条）
    // ------------------------------------------------------------------

    /** 我的配置（旧单条接口：取第一条 = 最优先的一条，掩码回显）。 */
    public TeacherAiConfigVO getMine() {
        CurrentUser cu = AuthUtils.requireUser();
        List<TeacherAiConfigItem> items = itemsOf(cu.id());
        TeacherAiConfigItem first = items.isEmpty() ? null : items.get(0);
        TeacherAiConfigVO vo = toVO(first);
        vo.setMode(resolveMode(cu.id(), items));
        return vo;
    }

    /** 保存我的配置（旧单条接口：没有则新建第一条，有则更新第一条）。 */
    @Audit(action = "train.ai.config.save", targetType = "teacher_ai_config", idArg = -1)
    @Transactional
    public TeacherAiConfigVO saveMine(TeacherAiConfigRequest req) {
        CurrentUser cu = AuthUtils.requireUser();
        List<TeacherAiConfigItem> items = itemsOf(cu.id());
        TeacherAiConfigItemRequest itemReq = new TeacherAiConfigItemRequest();
        if (req != null) {
            itemReq.setName(req.getName());
            itemReq.setBaseUrl(req.getBaseUrl());
            itemReq.setModel(req.getModel());
            itemReq.setApiKey(req.getApiKey());
            itemReq.setEnabled(req.getEnabled());
        }
        if (items.isEmpty()) {
            createMine(itemReq);
        } else {
            updateMine(items.get(0).getId(), itemReq);
        }
        return getMine();
    }

    /** AI 配置状态。 */
    public TeacherAiStatusVO status() {
        CurrentUser cu = AuthUtils.requireUser();
        List<TeacherAiConfigItem> items = itemsOf(cu.id());
        boolean granted = isGranted(cu.id());
        boolean siteAi = siteAiAvailable();
        String mode = resolveMode(cu.id(), items);
        TeacherAiStatusVO vo = new TeacherAiStatusVO();
        vo.setMode(mode);
        vo.setConfigured(!"rule".equals(mode));
        vo.setSiteGranted(granted);
        vo.setSiteAiAvailable(siteAi);
        return vo;
    }

    // ------------------------------------------------------------------
    // 解析：给选题 / 学情助手用的可用 provider 配置
    // ------------------------------------------------------------------

    /**
     * 解析某教师可用的 AI provider 候选（按优先级；含 failover）。
     * 先把教师自己的配置按 sortOrder 依次放入，全部不可用时（若已被授权）再列站点共享的可用 provider。
     */
    public List<AiProvider> resolveProviders(Long userId) {
        List<AiProvider> out = new ArrayList<>(resolveOwnProviders(userId));
        if (!out.isEmpty()) {
            return out;
        }
        if (userId != null && isGranted(userId)) {
            for (AiProvider p : settingService.getAiProviders()) {
                if (p != null && p.usable()) {
                    out.add(p);
                }
            }
        }
        return out;
    }

    /** 按优先级解析个人模型，供班级答疑使用。 */
    public List<AiProvider> resolveOwnProviders(Long userId) {
        List<AiProvider> out = new ArrayList<>();
        if (userId == null) {
            return out;
        }
        for (TeacherAiConfigItem it : itemsOf(userId)) {
            AiProvider p = toCfg(it);
            if (p != null && p.usable()) {
                out.add(p);
            }
        }
        return out;
    }

    /** 我当前最优先的可用配置（第一条可用）。 */
    AiProvider findOwnProvider(long userId) {
        for (TeacherAiConfigItem it : itemsOf(userId)) {
            AiProvider p = toCfg(it);
            if (p != null && p.usable()) {
                return p;
            }
        }
        return null;
    }

    /** 指定某条配置（测试连接用）；非本人 → 404。 */
    AiProvider findOwnProvider(long userId, long id) {
        TeacherAiConfigItem it = requireOwn(userId, id);
        return toCfg(it);
    }

    /** own | site | rule */
    private String resolveMode(Long userId, List<TeacherAiConfigItem> items) {
        for (TeacherAiConfigItem it : items) {
            AiProvider own = toCfg(it);
            if (own != null && own.usable()) {
                return "own";
            }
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
    private AiProvider toCfg(TeacherAiConfigItem c) {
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
        Set<Long> grantedIds = new LinkedHashSet<>();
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

    /** 某用户的全部配置条目，按 sortOrder 升序（同序按 id）。 */
    private List<TeacherAiConfigItem> itemsOf(Long userId) {
        if (userId == null) {
            return List.of();
        }
        return itemMapper.selectList(new LambdaQueryWrapper<TeacherAiConfigItem>()
                .eq(TeacherAiConfigItem::getUserId, userId)
                .orderByAsc(TeacherAiConfigItem::getSortOrder)
                .orderByAsc(TeacherAiConfigItem::getId));
    }

    private TeacherAiConfigItem requireOwn(long userId, long id) {
        TeacherAiConfigItem it = itemMapper.selectById(id);
        if (it == null || !Long.valueOf(userId).equals(it.getUserId())) {
            throw new ResourceNotFoundException("AI 配置不存在: id=" + id);
        }
        return it;
    }

    private int nextSortOrder(long userId) {
        int max = -1;
        for (TeacherAiConfigItem it : itemsOf(userId)) {
            if (it.getSortOrder() != null && it.getSortOrder() > max) {
                max = it.getSortOrder();
            }
        }
        return max + 1;
    }

    private TeacherAiConfigItemVO toItemVO(TeacherAiConfigItem c) {
        TeacherAiConfigItemVO vo = new TeacherAiConfigItemVO();
        vo.setId(c.getId());
        vo.setName(c.getName());
        vo.setBaseUrl(c.getBaseUrl());
        vo.setModel(c.getModel());
        vo.setEnabled(c.getEnabled());
        vo.setSortOrder(c.getSortOrder());
        String plain = cipher.decrypt(c.getApiKeyEnc());
        vo.setHasApiKey(plain != null && !plain.isBlank());
        vo.setApiKeyMasked(plain == null ? "" : SecretCipher.mask(plain));
        return vo;
    }

    /** 旧单条 VO（兼容 /config 接口）。 */
    private TeacherAiConfigVO toVO(TeacherAiConfigItem c) {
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

    private static String nameOrDefault(String name) {
        String v = trim(name);
        return v.isEmpty() ? "我的 AI" : v;
    }

    private static String trim(String s) {
        return s == null ? "" : s.trim();
    }
}
