package com.ojtime.web.tool;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.auth.perm.PermissionService;
import com.ojtime.web.common.ResourceNotFoundException;
import com.ojtime.web.tool.dto.SiteToolUpsertRequest;
import com.ojtime.web.tool.dto.SiteToolVO;
import com.ojtime.web.tool.entity.SiteTool;
import com.ojtime.web.tool.mapper.SiteToolMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 站点工具服务（首页右侧栏「工具」卡片数据源）。
 *
 * <p>公开读：只返回 enabled=true，按 sort asc、id asc。
 * 管理写：需 {@code tool.manage}（管理员）。</p>
 */
@Service
public class SiteToolService {

    private static final int MAX_NAME = 64;
    private static final int MAX_SHORT = 16;
    private static final int MAX_URL = 512;
    private static final int MAX_DESC = 255;

    private final SiteToolMapper mapper;

    public SiteToolService(SiteToolMapper mapper) {
        this.mapper = mapper;
    }

    /** 公开列表：仅启用的工具。 */
    public List<SiteToolVO> listEnabled() {
        LambdaQueryWrapper<SiteTool> qw = new LambdaQueryWrapper<>();
        qw.eq(SiteTool::getEnabled, true);
        qw.orderByAsc(SiteTool::getSort).orderByAsc(SiteTool::getId);
        return toVOList(mapper.selectList(qw));
    }

    /** 管理列表：全部（含停用）。 */
    public List<SiteToolVO> adminList() {
        requireManage();
        LambdaQueryWrapper<SiteTool> qw = new LambdaQueryWrapper<>();
        qw.orderByAsc(SiteTool::getSort).orderByAsc(SiteTool::getId);
        return toVOList(mapper.selectList(qw));
    }

    /** 新建工具。 */
    @Transactional
    public SiteToolVO create(SiteToolUpsertRequest req) {
        requireManage();
        SiteTool t = new SiteTool();
        t.setName(requireName(req == null ? null : req.getName()));
        t.setShortName(normalizeShort(req == null ? null : req.getShortName()));
        t.setUrl(requireUrl(req == null ? null : req.getUrl()));
        t.setDescription(normalizeDesc(req == null ? null : req.getDescription()));
        t.setSort(normalizeSort(req == null ? null : req.getSort()));
        t.setEnabled(req == null || req.getEnabled() == null || req.getEnabled());
        OffsetDateTime now = OffsetDateTime.now();
        t.setCreatedAt(now);
        t.setUpdatedAt(now);
        mapper.insert(t);
        return toVO(mapper.selectById(t.getId()));
    }

    /** 更新工具（字段全可选）。 */
    @Transactional
    public SiteToolVO update(Long id, SiteToolUpsertRequest req) {
        requireManage();
        SiteTool t = mapper.selectById(id);
        if (t == null) {
            throw new ResourceNotFoundException("工具不存在: id=" + id);
        }
        if (req.getName() != null) {
            t.setName(requireName(req.getName()));
        }
        if (req.getShortName() != null) {
            t.setShortName(normalizeShort(req.getShortName()));
        }
        if (req.getUrl() != null) {
            t.setUrl(requireUrl(req.getUrl()));
        }
        if (req.getDescription() != null) {
            t.setDescription(normalizeDesc(req.getDescription()));
        }
        if (req.getSort() != null) {
            t.setSort(normalizeSort(req.getSort()));
        }
        if (req.getEnabled() != null) {
            t.setEnabled(req.getEnabled());
        }
        t.setUpdatedAt(OffsetDateTime.now());
        mapper.updateById(t);
        return toVO(mapper.selectById(id));
    }

    /** 删除工具。 */
    @Transactional
    public void delete(Long id) {
        requireManage();
        SiteTool t = mapper.selectById(id);
        if (t == null) {
            throw new ResourceNotFoundException("工具不存在: id=" + id);
        }
        mapper.deleteById(id);
    }

    // ------------------------------------------------------------------ 辅助

    private void requireManage() {
        PermissionService.require(PermKeys.TOOL_MANAGE, "仅管理员可管理站点工具");
    }

    private static String requireName(String raw) {
        String s = trim(raw);
        if (s.isEmpty()) {
            throw new IllegalArgumentException("名称不能为空");
        }
        if (s.length() > MAX_NAME) {
            throw new IllegalArgumentException("名称过长（最多 " + MAX_NAME + " 字）");
        }
        return s;
    }

    private static String normalizeShort(String raw) {
        String s = trim(raw);
        if (s.length() > MAX_SHORT) {
            throw new IllegalArgumentException("短名称过长（最多 " + MAX_SHORT + " 字）");
        }
        return s.isEmpty() ? null : s;
    }

    private static String requireUrl(String raw) {
        String s = trim(raw);
        if (s.isEmpty()) {
            throw new IllegalArgumentException("地址不能为空");
        }
        if (s.length() > MAX_URL) {
            throw new IllegalArgumentException("地址过长");
        }
        if (!s.startsWith("http://") && !s.startsWith("https://")) {
            throw new IllegalArgumentException("地址必须以 http:// 或 https:// 开头");
        }
        return s;
    }

    private static String normalizeDesc(String raw) {
        String s = trim(raw);
        if (s.length() > MAX_DESC) {
            throw new IllegalArgumentException("简介过长（最多 " + MAX_DESC + " 字）");
        }
        return s.isEmpty() ? null : s;
    }

    private static Integer normalizeSort(Integer raw) {
        if (raw == null) {
            return 0;
        }
        return Math.max(0, raw);
    }

    private static String trim(String s) {
        return s == null ? "" : s.trim();
    }

    private static List<SiteToolVO> toVOList(List<SiteTool> list) {
        List<SiteToolVO> out = new ArrayList<>(list.size());
        for (SiteTool t : list) {
            out.add(toVO(t));
        }
        return out;
    }

    private static SiteToolVO toVO(SiteTool t) {
        SiteToolVO vo = new SiteToolVO();
        vo.setId(t.getId());
        vo.setName(t.getName());
        vo.setShortName(t.getShortName());
        vo.setUrl(t.getUrl());
        vo.setDescription(t.getDescription());
        vo.setSort(t.getSort());
        vo.setEnabled(t.getEnabled());
        vo.setCreatedAt(t.getCreatedAt());
        vo.setUpdatedAt(t.getUpdatedAt());
        return vo;
    }
}
