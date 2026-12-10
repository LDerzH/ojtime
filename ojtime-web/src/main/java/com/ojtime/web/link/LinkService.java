package com.ojtime.web.link;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.ojtime.web.audit.Audit;
import com.ojtime.web.audit.AuditContext;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.auth.perm.PermissionService;
import com.ojtime.web.common.ResourceNotFoundException;
import com.ojtime.web.limit.ContentLimitService;
import com.ojtime.web.limit.LimitSettings;
import com.ojtime.web.link.dto.FriendLinkVO;
import com.ojtime.web.link.dto.LinkUpsertRequest;
import com.ojtime.web.link.entity.FriendLink;
import com.ojtime.web.link.mapper.FriendLinkMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;

/**
 * 友情链接服务：公开列表（仅启用，按 sort asc、id asc）+ 后台增删改（{@code link.manage}，管理员起）。
 */
@Service
public class LinkService {

    private static final int MAX_NAME_LENGTH = 128;
    private static final int MAX_URL_LENGTH = 512;
    private static final int MAX_DESC_LENGTH = 255;

    private final FriendLinkMapper linkMapper;

    public LinkService(FriendLinkMapper linkMapper) {
        this.linkMapper = linkMapper;
    }

    // ------------------------------------------------------------------
    // 公开读
    // ------------------------------------------------------------------

    /** 公开列表：仅 enabled=true，按 sort asc、id asc。 */
    public List<FriendLinkVO> listEnabled() {
        LambdaQueryWrapper<FriendLink> qw = new LambdaQueryWrapper<>();
        qw.eq(FriendLink::getEnabled, true);
        qw.orderByAsc(FriendLink::getSort).orderByAsc(FriendLink::getId);
        return toVOList(linkMapper.selectList(qw));
    }

    // ------------------------------------------------------------------
    // 管理读 / 写
    // ------------------------------------------------------------------

    /** 后台列表：全部（含未启用），sort asc、id asc。 */
    public List<FriendLinkVO> adminList() {
        requireManage();
        LambdaQueryWrapper<FriendLink> qw = new LambdaQueryWrapper<>();
        qw.orderByAsc(FriendLink::getSort).orderByAsc(FriendLink::getId);
        return toVOList(linkMapper.selectList(qw));
    }

    /** 创建友链（link.manage）。 */
    @Audit(action = "link.create", targetType = "link")
    @Transactional
    public FriendLinkVO create(LinkUpsertRequest req) {
        requireManage();

        FriendLink l = new FriendLink();
        l.setName(requireName(req == null ? null : req.getName()));
        l.setUrl(requireUrl(req == null ? null : req.getUrl()));
        l.setDescription(normalizeDesc(req.getDescription()));
        l.setSort(normalizeSort(req.getSort()));
        l.setEnabled(req.getEnabled() == null || req.getEnabled());
        linkMapper.insert(l);
        return toVO(linkMapper.selectById(l.getId()));
    }

    /** 更新友链（link.manage）；字段全可选。 */
    @Audit(action = "link.update", targetType = "link", idArg = 0)
    @Transactional
    public FriendLinkVO update(Long id, LinkUpsertRequest req) {
        requireManage();
        FriendLink l = linkMapper.selectById(id);
        if (l == null) {
            throw new ResourceNotFoundException("友链不存在: id=" + id);
        }
        AuditContext.before(l);
        if (req.getName() != null) {
            l.setName(requireName(req.getName()));
        }
        if (req.getUrl() != null) {
            l.setUrl(requireUrl(req.getUrl()));
        }
        if (req.getDescription() != null) {
            l.setDescription(normalizeDesc(req.getDescription()));
        }
        if (req.getSort() != null) {
            l.setSort(normalizeSort(req.getSort()));
        }
        if (req.getEnabled() != null) {
            l.setEnabled(req.getEnabled());
        }
        linkMapper.updateById(l);
        return toVO(linkMapper.selectById(id));
    }

    /** 删除友链（link.manage，物理删除）。 */
    @Audit(action = "link.delete", targetType = "link", idArg = 0)
    @Transactional
    public void delete(Long id) {
        requireManage();
        FriendLink l = linkMapper.selectById(id);
        if (l == null) {
            throw new ResourceNotFoundException("友链不存在: id=" + id);
        }
        AuditContext.before(l);
        linkMapper.deleteById(id);
    }

    // ------------------------------------------------------------------
    // 内部
    // ------------------------------------------------------------------

    private void requireManage() {
        PermissionService.require(PermKeys.LINK_MANAGE, "仅管理员可管理友链");
    }

    private static String requireName(String raw) {
        String name = trim(raw);
        if (name.isEmpty()) {
            throw new IllegalArgumentException("名称不能为空");
        }
        ContentLimitService.check(LimitSettings.LINK_NAME, name);
        if (name.length() > MAX_NAME_LENGTH) {
            throw new IllegalArgumentException("名称不能超过 " + MAX_NAME_LENGTH + " 字符");
        }
        return name;
    }

    private static String requireUrl(String raw) {
        String url = trim(raw);
        if (url.isEmpty()) {
            throw new IllegalArgumentException("站点地址不能为空");
        }
        if (url.length() > MAX_URL_LENGTH) {
            throw new IllegalArgumentException("站点地址不能超过 " + MAX_URL_LENGTH + " 字符");
        }
        return url;
    }

    /** 可空简介：空串归一为 null，非空则校验长度。 */
    private static String normalizeDesc(String raw) {
        String desc = trim(raw);
        if (desc.isEmpty()) {
            return null;
        }
        ContentLimitService.check(LimitSettings.LINK_DESCRIPTION, desc);
        if (desc.length() > MAX_DESC_LENGTH) {
            throw new IllegalArgumentException("简介不能超过 " + MAX_DESC_LENGTH + " 字符");
        }
        return desc;
    }

    private static Integer normalizeSort(Integer sort) {
        if (sort == null) {
            return 0;
        }
        if (sort < 0) {
            throw new IllegalArgumentException("排序权重不能为负数");
        }
        return sort;
    }

    private static String trim(String s) {
        return s == null ? "" : s.trim();
    }

    private static List<FriendLinkVO> toVOList(List<FriendLink> list) {
        List<FriendLinkVO> items = new ArrayList<>(list.size());
        for (FriendLink l : list) {
            items.add(toVO(l));
        }
        return items;
    }

    private static FriendLinkVO toVO(FriendLink l) {
        FriendLinkVO vo = new FriendLinkVO();
        vo.setId(l.getId());
        vo.setName(l.getName());
        vo.setUrl(l.getUrl());
        vo.setDescription(l.getDescription());
        vo.setSort(l.getSort());
        vo.setEnabled(l.getEnabled());
        vo.setCreatedAt(l.getCreatedAt());
        return vo;
    }
}
