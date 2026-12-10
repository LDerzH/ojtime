package com.ojtime.web.version;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.ojtime.web.record.entity.User;
import com.ojtime.web.record.mapper.UserMapper;
import com.ojtime.web.setting.SystemSettingService;
import com.ojtime.web.version.dto.ContentVersionVO;
import com.ojtime.web.version.entity.ContentVersion;
import com.ojtime.web.version.mapper.ContentVersionMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 内容版本历史服务（公告 / 讨论帖 / 讨论回复 / 题解 统一复用）。
 *
 * <p><b>留档语义</b>：{@link #record} 存入的是「本次操作发生<b>之前</b>」的内容快照，
 * 故「回滚到 vN」= 把 vN 的 title/content 写回当前内容；回滚本身也 {@code record} 一次
 * （action=rollback），因此可以再回滚。</p>
 *
 * <p><b>保留策略</b>：每次留档后按 {@code content.versionKeep}（系统设置，默认 20）
 * 淘汰最旧版本。</p>
 */
@Service
public class ContentVersionService {

    /** 默认保留版本数。 */
    public static final int DEFAULT_KEEP = 20;

    /** 保留版本数上限（防误配置成巨大值）。 */
    public static final int MAX_KEEP = 200;

    /** 标题列长度（VARCHAR(255)）。 */
    private static final int MAX_TITLE_LENGTH = 255;

    private final ContentVersionMapper versionMapper;
    private final UserMapper userMapper;
    private final SystemSettingService settingService;

    public ContentVersionService(ContentVersionMapper versionMapper,
                                 UserMapper userMapper,
                                 SystemSettingService settingService) {
        this.versionMapper = versionMapper;
        this.userMapper = userMapper;
        this.settingService = settingService;
    }

    /** 保留版本数（content.versionKeep，非法/缺省回退 {@link #DEFAULT_KEEP}，截到 [1, MAX_KEEP]）。 */
    public int keepLimit() {
        int n;
        try {
            String v = settingService.getRaw("content.versionKeep");
            n = Integer.parseInt(v == null ? "" : v.trim());
        } catch (Exception e) {
            n = DEFAULT_KEEP;
        }
        if (n < 1) {
            n = 1;
        }
        if (n > MAX_KEEP) {
            n = MAX_KEEP;
        }
        return n;
    }

    /**
     * 记录一条版本（存「操作前」的快照），随后按保留策略淘汰最旧版本。
     *
     * @param contentType 见 {@link ContentTypes}
     * @param contentId   内容 id
     * @param title       操作前标题（可空）
     * @param content     操作前正文（可空）
     * @param action      见 {@link ContentActions}
     * @param operatorId  操作人 users.id（可空）
     */
    @Transactional
    public void record(String contentType, Long contentId,
                       String title, String content, String action, Long operatorId) {
        if (contentType == null || contentId == null || action == null) {
            return;
        }
        Integer max = versionMapper.maxVersionNo(contentType, contentId);
        int next = (max == null ? 0 : max) + 1;

        ContentVersion v = new ContentVersion();
        v.setContentType(contentType);
        v.setContentId(contentId);
        v.setVersionNo(next);
        v.setTitle(truncateTitle(title));
        v.setContent(content);
        v.setAction(action);
        v.setOperatorId(operatorId);
        v.setCreatedAt(OffsetDateTime.now());
        versionMapper.insert(v);

        // 淘汰：只留最近 keep 条
        int keep = keepLimit();
        int keepBelow = next - keep;
        if (keepBelow >= 1) {
            versionMapper.deleteOldVersions(contentType, contentId, keepBelow);
        }
    }

    /** 某内容的全部版本（版本号倒序，最新在前），批量回填操作人名。 */
    public List<ContentVersionVO> list(String contentType, Long contentId) {
        List<ContentVersion> rows = versionMapper.selectList(new LambdaQueryWrapper<ContentVersion>()
                .eq(ContentVersion::getContentType, contentType)
                .eq(ContentVersion::getContentId, contentId)
                .orderByDesc(ContentVersion::getVersionNo));
        Map<Long, String> names = loadNames(rows);
        List<ContentVersionVO> out = new ArrayList<>(rows.size());
        for (ContentVersion r : rows) {
            out.add(toVO(r, names.get(r.getOperatorId())));
        }
        return out;
    }

    /** 取某版本；不存在返回 null。 */
    public ContentVersionVO get(String contentType, Long contentId, int versionNo) {
        ContentVersion r = versionMapper.selectOne(new LambdaQueryWrapper<ContentVersion>()
                .eq(ContentVersion::getContentType, contentType)
                .eq(ContentVersion::getContentId, contentId)
                .eq(ContentVersion::getVersionNo, versionNo)
                .last("LIMIT 1"));
        if (r == null) {
            return null;
        }
        Map<Long, String> names = loadNames(List.of(r));
        return toVO(r, names.get(r.getOperatorId()));
    }

    /** 版本总数（含最新版；供内部/测试）。 */
    public long count(String contentType, Long contentId) {
        Long c = versionMapper.selectCount(new LambdaQueryWrapper<ContentVersion>()
                .eq(ContentVersion::getContentType, contentType)
                .eq(ContentVersion::getContentId, contentId));
        return c == null ? 0L : c;
    }

    // ------------------------------------------------------------------
    // 内部
    // ------------------------------------------------------------------

    private Map<Long, String> loadNames(List<ContentVersion> rows) {
        Set<Long> ids = new LinkedHashSet<>();
        for (ContentVersion r : rows) {
            if (r.getOperatorId() != null) {
                ids.add(r.getOperatorId());
            }
        }
        Map<Long, String> names = new HashMap<>();
        if (ids.isEmpty()) {
            return names;
        }
        for (User u : userMapper.selectBatchIds(ids)) {
            names.put(u.getId(), u.getUsername());
        }
        return names;
    }

    private ContentVersionVO toVO(ContentVersion r, String operatorName) {
        ContentVersionVO vo = new ContentVersionVO();
        vo.setId(r.getId());
        vo.setContentType(r.getContentType());
        vo.setContentId(r.getContentId());
        vo.setVersionNo(r.getVersionNo());
        vo.setTitle(r.getTitle());
        vo.setContent(r.getContent());
        vo.setAction(r.getAction());
        vo.setOperatorId(r.getOperatorId());
        vo.setOperatorName(operatorName);
        vo.setCreatedAt(r.getCreatedAt());
        return vo;
    }

    private static String truncateTitle(String title) {
        if (title == null) {
            return null;
        }
        return title.length() > MAX_TITLE_LENGTH ? title.substring(0, MAX_TITLE_LENGTH) : title;
    }
}
