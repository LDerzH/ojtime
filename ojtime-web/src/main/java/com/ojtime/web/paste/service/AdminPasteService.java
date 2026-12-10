package com.ojtime.web.paste.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.ojtime.web.audit.Audit;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.auth.perm.PermissionService;
import com.ojtime.web.common.ResourceNotFoundException;
import com.ojtime.web.paste.dto.AdminPasteBatchDeleteRequest;
import com.ojtime.web.paste.dto.AdminPasteDetailVO;
import com.ojtime.web.paste.dto.AdminPasteListItemVO;
import com.ojtime.web.paste.dto.AdminPastePageVO;
import com.ojtime.web.paste.dto.AdminPasteStatsVO;
import com.ojtime.web.paste.dto.AdminPasteUpdateRequest;
import com.ojtime.web.paste.entity.Paste;
import com.ojtime.web.paste.mapper.PasteMapper;
import com.ojtime.web.record.entity.User;
import com.ojtime.web.record.mapper.UserMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 云剪贴板后台管理服务（157）。
 *
 * <p>所有方法需权限点 {@link PermKeys#PASTE_MANAGE}（管理员专属）。管理员可看任意
 * 条目（含 private）、编辑、物理删除。写操作均落审计。</p>
 *
 * <p>约束沿用用户侧：内容 ≤ {@value PasteService#MAX_CONTENT_BYTES} 字节（UTF-8），
 * 标题 ≤ {@value PasteService#MAX_TITLE_CHARS} 字，可见性只能是 private / public。</p>
 */
@Service
public class AdminPasteService {

    /** 批量删除单次上限。 */
    public static final int MAX_BATCH_DELETE = 200;

    /** 统计「今日新增」所用的时区。 */
    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");

    private final PasteMapper pasteMapper;
    private final UserMapper userMapper;

    public AdminPasteService(PasteMapper pasteMapper, UserMapper userMapper) {
        this.pasteMapper = pasteMapper;
        this.userMapper = userMapper;
    }

    // ------------------------------------------------------------------ 读

    /** 分页列表（支持关键词 / 可见性筛选，默认按创建时间倒序）。 */
    public AdminPastePageVO page(String keyword, String visibility, long page, long size) {
        PermissionService.require(PermKeys.PASTE_MANAGE, "无权限管理云剪贴板");

        long p = Math.max(1, page);
        long s = Math.min(Math.max(1, size <= 0 ? 20 : size), 100);

        LambdaQueryWrapper<Paste> w = new LambdaQueryWrapper<>();
        if (visibility != null && !visibility.isBlank()) {
            String v = visibility.trim().toLowerCase(Locale.ROOT);
            if (PasteService.VIS_PRIVATE.equals(v) || PasteService.VIS_PUBLIC.equals(v)) {
                w.eq(Paste::getVisibility, v);
            }
        }
        if (keyword != null && !keyword.isBlank()) {
            String kw = keyword.trim();
            // 标题 / 内容 / 作者用户名 模糊匹配（作者名先解析出 id 集合，再并入条件）
            Set<Long> authorIds = matchAuthorIds(kw);
            String like = "%" + kw + "%";
            w.and(q -> {
                q.apply("lower(coalesce(title, '')) LIKE lower({0})", like)
                        .or().apply("lower(content) LIKE lower({0})", like);
                if (!authorIds.isEmpty()) {
                    q.or().in(Paste::getUserId, authorIds);
                }
            });
        }
        w.orderByDesc(Paste::getCreatedAt).orderByDesc(Paste::getId);

        Page<Paste> result = pasteMapper.selectPage(new Page<>(p, s), w);

        AdminPastePageVO vo = new AdminPastePageVO();
        vo.setTotal(result.getTotal());
        vo.setPage(p);
        vo.setSize(s);
        for (Paste row : result.getRecords()) {
            vo.getItems().add(toListItem(row));
        }
        return vo;
    }

    /** 统计概览。 */
    public AdminPasteStatsVO stats() {
        PermissionService.require(PermKeys.PASTE_MANAGE, "无权限管理云剪贴板");

        AdminPasteStatsVO vo = new AdminPasteStatsVO();
        long total = pasteMapper.selectCount(new LambdaQueryWrapper<>());
        long pub = pasteMapper.selectCount(new LambdaQueryWrapper<Paste>()
                .eq(Paste::getVisibility, PasteService.VIS_PUBLIC));
        vo.setTotal(total);
        vo.setPublicCount(pub);
        vo.setPrivateCount(Math.max(0, total - pub));

        // 今日新增：按 Asia/Shanghai 自然日 [今日00:00, 明日00:00)
        OffsetDateTime dayStart = LocalDate.now(ZONE).atStartOfDay(ZONE).toOffsetDateTime();
        OffsetDateTime dayEnd = dayStart.plusDays(1);
        long today = pasteMapper.selectCount(new LambdaQueryWrapper<Paste>()
                .ge(Paste::getCreatedAt, dayStart)
                .lt(Paste::getCreatedAt, dayEnd));
        vo.setTodayCount(today);

        // 总占用字节：octet_length(content) 合计（UTF-8 字节）
        Long bytes = pasteMapper.selectObjs(new com.baomidou.mybatisplus.core.conditions.query.QueryWrapper<Paste>()
                        .select("COALESCE(SUM(octet_length(content)), 0) AS total_bytes"))
                .stream()
                .filter(o -> o instanceof Number)
                .map(o -> ((Number) o).longValue())
                .findFirst()
                .orElse(0L);
        vo.setTotalBytes(bytes == null ? 0L : bytes);
        return vo;
    }

    /** 详情（含全文，管理员可看任意条目含 private）。 */
    public AdminPasteDetailVO detail(Long id) {
        PermissionService.require(PermKeys.PASTE_MANAGE, "无权限管理云剪贴板");
        Paste p = requireById(id);
        return toDetail(p);
    }

    // ------------------------------------------------------------------ 写

    @Audit(action = "paste.admin.update", targetType = "paste", idArg = 0)
    @Transactional
    public AdminPasteDetailVO update(Long id, AdminPasteUpdateRequest req) {
        PermissionService.require(PermKeys.PASTE_MANAGE, "无权限管理云剪贴板");
        Paste p = requireById(id);

        String content = requireContent(req == null ? null : req.getContent());
        String title = normTitle(req == null ? null : req.getTitle());
        String visibility = normVisibility(req == null ? null : req.getVisibility(),
                p.getVisibility());

        OffsetDateTime now = OffsetDateTime.now();
        pasteMapper.update(null, new LambdaUpdateWrapper<Paste>()
                .eq(Paste::getId, p.getId())
                .set(Paste::getTitle, title)
                .set(Paste::getContent, content)
                .set(Paste::getVisibility, visibility)
                .set(Paste::getUpdatedAt, now));

        p.setTitle(title);
        p.setContent(content);
        p.setVisibility(visibility);
        p.setUpdatedAt(now);
        return toDetail(p);
    }

    @Audit(action = "paste.admin.delete", targetType = "paste", idArg = 0)
    @Transactional
    public void delete(Long id) {
        PermissionService.require(PermKeys.PASTE_MANAGE, "无权限管理云剪贴板");
        requireById(id);
        pasteMapper.deleteById(id);
    }

    /**
     * 批量物理删除（上限 {@value #MAX_BATCH_DELETE} 个）。
     *
     * @return 实际删除条数
     */
    @Audit(action = "paste.admin.batch-delete", targetType = "paste")
    @Transactional
    public int batchDelete(AdminPasteBatchDeleteRequest req) {
        PermissionService.require(PermKeys.PASTE_MANAGE, "无权限管理云剪贴板");
        List<Long> ids = req == null ? null : req.getIds();
        if (ids == null || ids.isEmpty()) {
            throw new IllegalArgumentException("请选择要删除的条目");
        }
        // 去重 + 过滤 null
        Set<Long> idSet = new LinkedHashSet<>();
        for (Long id : ids) {
            if (id != null) {
                idSet.add(id);
            }
        }
        if (idSet.isEmpty()) {
            throw new IllegalArgumentException("请选择要删除的条目");
        }
        if (idSet.size() > MAX_BATCH_DELETE) {
            throw new IllegalArgumentException("单次批量删除最多 " + MAX_BATCH_DELETE + " 条");
        }
        return pasteMapper.delete(new LambdaQueryWrapper<Paste>().in(Paste::getId, idSet));
    }

    // ------------------------------------------------------------------ 内部

    /** 关键词是否命中用户名 → 返回匹配的 user id 集合（用于列表按作者筛选）。 */
    private Set<Long> matchAuthorIds(String kw) {
        Set<Long> ids = new LinkedHashSet<>();
        List<User> users = userMapper.selectList(new LambdaQueryWrapper<User>()
                .apply("lower(username) LIKE lower({0})", "%" + kw + "%")
                .select(User::getId));
        for (User u : users) {
            if (u.getId() != null) {
                ids.add(u.getId());
            }
        }
        return ids;
    }

    private Paste requireById(Long id) {
        if (id == null) {
            throw new ResourceNotFoundException("剪贴板不存在或已删除");
        }
        Paste p = pasteMapper.selectById(id);
        if (p == null) {
            throw new ResourceNotFoundException("剪贴板不存在或已删除");
        }
        return p;
    }

    private AdminPasteListItemVO toListItem(Paste p) {
        AdminPasteListItemVO v = new AdminPasteListItemVO();
        v.setId(p.getId());
        v.setShortId(p.getShortId());
        v.setTitle(p.getTitle());
        v.setAuthorId(p.getUserId());
        v.setAuthorName(usernameOf(p.getUserId()));
        v.setVisibility(p.getVisibility());
        v.setContentBytes(byteLen(p.getContent()));
        v.setCreatedAt(p.getCreatedAt());
        v.setUpdatedAt(p.getUpdatedAt());
        v.setUrl("/paste/" + p.getShortId());
        return v;
    }

    private AdminPasteDetailVO toDetail(Paste p) {
        AdminPasteDetailVO v = new AdminPasteDetailVO();
        v.setId(p.getId());
        v.setShortId(p.getShortId());
        v.setTitle(p.getTitle());
        v.setContent(p.getContent());
        v.setOwnerId(p.getUserId());
        v.setOwnerName(usernameOf(p.getUserId()));
        v.setVisibility(p.getVisibility());
        v.setContentBytes(byteLen(p.getContent()));
        v.setCreatedAt(p.getCreatedAt());
        v.setUpdatedAt(p.getUpdatedAt());
        v.setUrl("/paste/" + p.getShortId());
        return v;
    }

    private String usernameOf(Long userId) {
        if (userId == null) {
            return null;
        }
        User u = userMapper.selectById(userId);
        return u == null ? null : u.getUsername();
    }

    private static int byteLen(String s) {
        return s == null ? 0 : s.getBytes(StandardCharsets.UTF_8).length;
    }

    private static String requireContent(String content) {
        if (content == null || content.isEmpty()) {
            throw new IllegalArgumentException("内容不能为空");
        }
        int bytes = content.getBytes(StandardCharsets.UTF_8).length;
        if (bytes > PasteService.MAX_CONTENT_BYTES) {
            throw new IllegalArgumentException("内容过长（上限 100KB）");
        }
        return content;
    }

    private static String normTitle(String title) {
        if (title == null) {
            return null;
        }
        String t = title.trim();
        if (t.isEmpty()) {
            return null;
        }
        if (t.length() > PasteService.MAX_TITLE_CHARS) {
            throw new IllegalArgumentException("标题过长（上限 " + PasteService.MAX_TITLE_CHARS + " 字）");
        }
        return t;
    }

    private static String normVisibility(String visibility, String fallback) {
        if (visibility == null || visibility.isBlank()) {
            return fallback;
        }
        String v = visibility.trim().toLowerCase(Locale.ROOT);
        if (!PasteService.VIS_PUBLIC.equals(v) && !PasteService.VIS_PRIVATE.equals(v)) {
            throw new IllegalArgumentException("可见性只能是 private 或 public");
        }
        return v;
    }
}
