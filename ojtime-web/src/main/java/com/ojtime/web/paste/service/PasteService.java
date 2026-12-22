package com.ojtime.web.paste.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.ojtime.web.common.ResourceNotFoundException;
import com.ojtime.web.paste.dto.CreatePasteRequest;
import com.ojtime.web.paste.dto.PasteCreatedVO;
import com.ojtime.web.paste.dto.PasteListItemVO;
import com.ojtime.web.paste.dto.PastePageVO;
import com.ojtime.web.paste.dto.PasteVO;
import com.ojtime.web.paste.dto.UpdatePasteRequest;
import com.ojtime.web.paste.entity.Paste;
import com.ojtime.web.paste.mapper.PasteMapper;
import com.ojtime.web.record.entity.User;
import com.ojtime.web.record.mapper.UserMapper;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Locale;

/**
 * 云剪贴板服务（157，仿洛谷 Luogu Paste）。
 *
 * <ul>
 *   <li>{@link #create} —— 新建；生成全局唯一随机短码，返回 {@code /paste/{shortId}}。</li>
 *   <li>{@link #page}   —— 我的列表（按创建时间倒序分页）。</li>
 *   <li>{@link #get}    —— 查看单条：public 任何人可读；private 仅作者本人（否则 404，不泄露存在性）。</li>
 *   <li>{@link #update}/{@link #delete} —— 仅作者本人。</li>
 * </ul>
 *
 * <p>限制：单条内容 ≤ {@link #MAX_CONTENT_BYTES}（100KB，按 UTF-8 字节计）超限 400；
 * 标题 ≤ {@link #MAX_TITLE_CHARS} 字。列表仅限制分页显示，不自动清理旧条目。</p>
 */
@Service
public class PasteService {

    /** 单条内容上限（字节，UTF-8）。 */
    public static final int MAX_CONTENT_BYTES = 100 * 1024;

    /** 标题上限（字符）。 */
    public static final int MAX_TITLE_CHARS = 200;

    /** 短码长度（8~10 位随机串，取 10 位 base62 → 约 59.5 bit 熵）。 */
    private static final int SHORT_ID_LEN = 10;

    private static final String ALPHABET =
            "0123456789abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ";

    private static final int MAX_GEN_RETRY = 6;

    public static final String VIS_PRIVATE = "private";
    public static final String VIS_PUBLIC = "public";

    private final PasteMapper pasteMapper;
    private final UserMapper userMapper;

    private final SecureRandom random = new SecureRandom();

    public PasteService(PasteMapper pasteMapper, UserMapper userMapper) {
        this.pasteMapper = pasteMapper;
        this.userMapper = userMapper;
    }

    // ------------------------------------------------------------------ 写

    @Transactional
    public PasteCreatedVO create(Long userId, CreatePasteRequest req) {
        String content = requireContent(req == null ? null : req.getContent());
        String title = normTitle(req == null ? null : req.getTitle());
        String visibility = normVisibility(req == null ? null : req.getVisibility(),
                VIS_PRIVATE);

        Paste p = new Paste();
        p.setUserId(userId);
        p.setTitle(title);
        p.setContent(content);
        p.setVisibility(visibility);

        // 短码唯一索引兜底防撞：撞码换码重试
        for (int attempt = 0; attempt < MAX_GEN_RETRY; attempt++) {
            p.setShortId(randomShortId());
            try {
                pasteMapper.insert(p);
                return new PasteCreatedVO(p.getShortId());
            } catch (DuplicateKeyException dup) {
                // 极低概率撞码，换一个再试
            }
        }
        throw new IllegalStateException("生成剪贴板链接失败，请重试");
    }

    @Transactional
    public PasteVO update(Long userId, String shortId, UpdatePasteRequest req) {
        Paste p = requireOwned(userId, shortId);
        String content = requireContent(req == null ? null : req.getContent());
        String title = normTitle(req == null ? null : req.getTitle());
        String visibility = normVisibility(req == null ? null : req.getVisibility(),
                p.getVisibility());

        // 用 update wrapper 显式 set：title 允许被清空（null 也写入），
        // 且只更新可编辑列 + updated_at（避免覆盖 created_at/short_id/user_id）
        java.time.OffsetDateTime now = java.time.OffsetDateTime.now();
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
        return toVO(p, true);
    }

    @Transactional
    public void delete(Long userId, String shortId) {
        Paste p = requireOwned(userId, shortId);
        pasteMapper.deleteById(p.getId());
    }

    // ------------------------------------------------------------------ 读

    public PastePageVO page(Long userId, long page, long size) {
        long p = Math.max(1, page);
        long s = Math.min(Math.max(1, size <= 0 ? 20 : size), 100);
        Page<Paste> q = new Page<>(p, s);
        LambdaQueryWrapper<Paste> w = new LambdaQueryWrapper<Paste>()
                .eq(Paste::getUserId, userId)
                .orderByDesc(Paste::getCreatedAt)
                .orderByDesc(Paste::getId);
        Page<Paste> result = pasteMapper.selectPage(q, w);

        PastePageVO vo = new PastePageVO();
        vo.setTotal(result.getTotal());
        vo.setPage(p);
        vo.setSize(s);
        for (Paste row : result.getRecords()) {
            PasteListItemVO item = new PasteListItemVO();
            item.setShortId(row.getShortId());
            item.setTitle(row.getTitle());
            item.setVisibility(row.getVisibility());
            item.setCreatedAt(row.getCreatedAt());
            item.setUpdatedAt(row.getUpdatedAt());
            item.setUrl("/paste/" + row.getShortId());
            vo.getItems().add(item);
        }
        return vo;
    }

    /**
     * 查看单条。
     *
     * @param viewerId 当前登录用户 id（匿名传 null）
     * @throws ResourceNotFoundException 不存在 / 私有且非作者（统一 404，不泄露存在性）
     */
    public PasteVO get(String shortId, Long viewerId) {
        Paste p = pasteMapper.selectOne(new LambdaQueryWrapper<Paste>()
                .eq(Paste::getShortId, shortId)
                .last("LIMIT 1"));
        if (p == null) {
            throw new ResourceNotFoundException("剪贴板不存在或已删除");
        }
        boolean owner = viewerId != null && viewerId.equals(p.getUserId());
        if (VIS_PRIVATE.equals(p.getVisibility()) && !owner) {
            throw new ResourceNotFoundException("剪贴板不存在或已删除");
        }
        return toVO(p, owner);
    }

    // ------------------------------------------------------------------ 内部

    private PasteVO toVO(Paste p, boolean owner) {
        PasteVO vo = new PasteVO();
        vo.setShortId(p.getShortId());
        vo.setTitle(p.getTitle());
        vo.setContent(p.getContent());
        vo.setVisibility(p.getVisibility());
        vo.setCreatedAt(p.getCreatedAt());
        vo.setUpdatedAt(p.getUpdatedAt());
        vo.setOwner(owner);
        if (p.getUserId() != null) {
            User u = userMapper.selectById(p.getUserId());
            if (u != null) {
                vo.setOwnerId(u.getId());
                vo.setOwnerName(u.getUsername());
            }
        }
        return vo;
    }

    /** 取本人拥有的条目；不存在或非本人 → 404（不泄露存在性）。 */
    private Paste requireOwned(Long userId, String shortId) {
        Paste p = pasteMapper.selectOne(new LambdaQueryWrapper<Paste>()
                .eq(Paste::getShortId, shortId)
                .last("LIMIT 1"));
        if (p == null || !p.getUserId().equals(userId)) {
            throw new ResourceNotFoundException("剪贴板不存在或已删除");
        }
        return p;
    }

    private static String requireContent(String content) {
        if (content == null || content.isEmpty()) {
            throw new IllegalArgumentException("内容不能为空");
        }
        int bytes = content.getBytes(StandardCharsets.UTF_8).length;
        if (bytes > MAX_CONTENT_BYTES) {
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
        if (t.length() > MAX_TITLE_CHARS) {
            throw new IllegalArgumentException("标题过长（上限 " + MAX_TITLE_CHARS + " 字）");
        }
        return t;
    }

    private static String normVisibility(String visibility, String fallback) {
        if (visibility == null || visibility.isBlank()) {
            return fallback;
        }
        String v = visibility.trim().toLowerCase(Locale.ROOT);
        if (!VIS_PUBLIC.equals(v) && !VIS_PRIVATE.equals(v)) {
            throw new IllegalArgumentException("可见性只能是 private 或 public");
        }
        return v;
    }

    private String randomShortId() {
        StringBuilder sb = new StringBuilder(SHORT_ID_LEN);
        for (int i = 0; i < SHORT_ID_LEN; i++) {
            sb.append(ALPHABET.charAt(random.nextInt(ALPHABET.length())));
        }
        return sb.toString();
    }
}
