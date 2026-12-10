package com.ojtime.web.realname;

import com.ojtime.web.realname.dto.RealnameSettingsVO;
import com.ojtime.web.role.entity.Role;
import com.ojtime.web.role.mapper.RoleMapper;
import com.ojtime.web.setting.SystemSetting;
import com.ojtime.web.setting.SystemSettingService;
import com.ojtime.web.setting.mapper.SystemSettingMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 实名认证「三态角色绑定」设置（阶段49）。
 *
 * <p>三条系统设置存三个角色 id：</p>
 * <ul>
 *   <li>{@value #KEY_UNVERIFIED} —— 未提交 / 已拒绝 时挂的角色（默认「未实名组」，空权限）</li>
 *   <li>{@value #KEY_PENDING} —— 已提交待审 时挂的角色（默认「待审组」）</li>
 *   <li>{@value #KEY_APPROVED} —— 审核通过 时挂的角色（默认内置「学生」）</li>
 * </ul>
 *
 * <p><b>为何不用 {@link SystemSettingService#set} 写</b>：那条路径要求 system.setting 权限点；
 * 而本设置的写权限按需求是「realname.review 或 system.setting」。故这里直接走 mapper 落库，
 * 权限由 {@link com.ojtime.web.realname.RealnameController} 统一校验。</p>
 */
@Service
public class RealnameSettings {

    /** 未提交 / 已拒绝 → 未实名组。 */
    public static final String KEY_UNVERIFIED = "realname.role.unverified";
    /** 待审核 → 待审组。 */
    public static final String KEY_PENDING = "realname.role.pending";
    /** 已通过 → 通过组（默认内置「学生」）。 */
    public static final String KEY_APPROVED = "realname.role.approved";

    private final SystemSettingService settingService;
    private final SystemSettingMapper settingMapper;
    private final RoleMapper roleMapper;

    public RealnameSettings(SystemSettingService settingService,
                            SystemSettingMapper settingMapper,
                            RoleMapper roleMapper) {
        this.settingService = settingService;
        this.settingMapper = settingMapper;
        this.roleMapper = roleMapper;
    }

    // ------------------------------------------------------------------
    // 读
    // ------------------------------------------------------------------

    /** 某实名状态应挂的角色 id；未配置 / 非法 → null。 */
    public Long roleIdForStatus(int status) {
        return parseId(settingService.getRaw(RealnameStatus.settingKeyOf(status)));
    }

    /** 三个已配置（非空）的状态角色 id 列表（用于换角色时先摘除旧状态角色）。 */
    public List<Long> statusRoleIds() {
        List<Long> ids = new ArrayList<>(3);
        for (String key : List.of(KEY_UNVERIFIED, KEY_PENDING, KEY_APPROVED)) {
            Long id = parseId(settingService.getRaw(key));
            if (id != null && !ids.contains(id)) {
                ids.add(id);
            }
        }
        return ids;
    }

    /** 当前三态角色绑定快照（含角色名，供设置页展示）。 */
    public RealnameSettingsVO snapshot() {
        RealnameSettingsVO vo = new RealnameSettingsVO();
        vo.setUnverifiedRoleId(parseId(settingService.getRaw(KEY_UNVERIFIED)));
        vo.setPendingRoleId(parseId(settingService.getRaw(KEY_PENDING)));
        vo.setApprovedRoleId(parseId(settingService.getRaw(KEY_APPROVED)));
        vo.setUnverifiedRoleName(nameOf(vo.getUnverifiedRoleId()));
        vo.setPendingRoleName(nameOf(vo.getPendingRoleId()));
        vo.setApprovedRoleName(nameOf(vo.getApprovedRoleId()));
        return vo;
    }

    // ------------------------------------------------------------------
    // 写
    // ------------------------------------------------------------------

    /**
     * 覆盖三态角色绑定。任一项为 null 表示「清空该项」（该项不再换角色）。
     *
     * @throws IllegalArgumentException 指定的角色 id 不存在
     */
    @Transactional
    public RealnameSettingsVO update(Long unverifiedRoleId, Long pendingRoleId, Long approvedRoleId) {
        requireRole(unverifiedRoleId);
        requireRole(pendingRoleId);
        requireRole(approvedRoleId);
        put(KEY_UNVERIFIED, unverifiedRoleId);
        put(KEY_PENDING, pendingRoleId);
        put(KEY_APPROVED, approvedRoleId);
        return snapshot();
    }

    // ------------------------------------------------------------------
    // 内部
    // ------------------------------------------------------------------

    private void put(String key, Long roleId) {
        String value = roleId == null ? "" : roleId.toString();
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

    private void requireRole(Long roleId) {
        if (roleId == null) {
            return;
        }
        if (roleMapper.selectById(roleId) == null) {
            throw new IllegalArgumentException("角色不存在: id=" + roleId);
        }
    }

    private String nameOf(Long roleId) {
        if (roleId == null) {
            return null;
        }
        Role r = roleMapper.selectById(roleId);
        return r == null ? null : r.getName();
    }

    private static Long parseId(String raw) {
        if (raw == null) {
            return null;
        }
        String v = raw.trim();
        if (v.isEmpty()) {
            return null;
        }
        try {
            long id = Long.parseLong(v);
            return id > 0 ? id : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
