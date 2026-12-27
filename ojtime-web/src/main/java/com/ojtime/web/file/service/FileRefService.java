package com.ojtime.web.file.service;

import com.ojtime.web.file.dto.FileRefVO;
import com.ojtime.web.file.mapper.FileObjectMapper;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 图床文件「被引用」反查服务（137 · 方案 A）。
 *
 * <p><b>不建引用表、不改发布流程</b>：实时扫内容表（discussion / discussion_reply /
 * announcement / solution / problem / banner）的文本字段找 {@code /api/files/{id}}，
 * 外加 {@code users.avatar_file_id} 直查。全部<b>只读</b>。</p>
 *
 * <ul>
 *   <li>{@link #refsFor(long)} —— 某图的全部出处（详情/展开时调用，7 条定向查询）。</li>
 *   <li>{@link #countIndex()} —— 全站 {@code fileId → 引用次数}（列表页批量展示 + 「未被引用」筛选用，2 条查询）。</li>
 * </ul>
 *
 * <p><b>性能提示</b>：当前数据量小（讨论 23 条 / 公告 2 条），直接扫即可。
 * <b>数据量大后</b>应改为写入时维护的引用表，或对正文加全文 / trigram 索引；
 * 否则 {@link #countIndex()} 每次都会全表扫文本。</p>
 */
@Service
public class FileRefService {

    private final FileObjectMapper mapper;

    public FileRefService(FileObjectMapper mapper) {
        this.mapper = mapper;
    }

    /**
     * 该图被引用的全部出处（实时反查；同一出处的「帖子正文 + 回复」按 type+url 去重）。
     */
    public List<FileRefVO> refsFor(long fileId) {
        List<FileRefVO> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();

        for (Map<String, Object> r : mapper.selectDiscussionRefs(fileId)) {
            add(out, seen, FileRefIndex.DISCUSSION, num(r.get("ref_id")),
                    str(r.get("title")), str(r.get("author")), authorId(r), null);
        }
        for (Map<String, Object> r : mapper.selectDiscussionReplyRefs(fileId)) {
            add(out, seen, FileRefIndex.DISCUSSION, num(r.get("ref_id")),
                    str(r.get("title")), str(r.get("author")), authorId(r), "回复");
        }
        for (Map<String, Object> r : mapper.selectAnnouncementRefs(fileId)) {
            add(out, seen, FileRefIndex.ANNOUNCEMENT, num(r.get("ref_id")),
                    str(r.get("title")), str(r.get("author")), authorId(r), null);
        }
        for (Map<String, Object> r : mapper.selectSolutionRefs(fileId)) {
            add(out, seen, FileRefIndex.SOLUTION, num(r.get("ref_id")),
                    str(r.get("title")), str(r.get("author")), authorId(r), null);
        }
        for (Map<String, Object> r : mapper.selectProblemRefs(fileId)) {
            long id = num(r.get("ref_id"));
            String pid = str(r.get("pid"));
            long urlId = id;
            String url = FileRefIndex.urlOf(FileRefIndex.PROBLEM, urlId, pid);
            String key = FileRefIndex.PROBLEM + "|" + url;
            if (url != null && seen.add(key)) {
                FileRefVO vo = new FileRefVO();
                vo.setType(FileRefIndex.PROBLEM);
                vo.setId(id);
                vo.setTitle(str(r.get("title")));
                vo.setUrl(url);
                vo.setAuthorName(str(r.get("author")));
                vo.setAuthorId(authorId(r));
                out.add(vo);
            }
        }
        for (Map<String, Object> r : mapper.selectAvatarRefs(fileId)) {
            long uid = num(r.get("ref_id"));
            String username = str(r.get("username"));
            String realname = str(r.get("realname"));
            String title = username == null ? ("用户 #" + uid) : username;
            if (realname != null && !realname.isBlank()) {
                title = title + "（" + realname + "）";
            }
            add(out, seen, FileRefIndex.AVATAR, uid, title, null, null, null);
        }
        for (Map<String, Object> r : mapper.selectPmRefs(fileId)) {
            long mid = num(r.get("ref_id"));
            String from = str(r.get("from_name"));
            String to = str(r.get("to_name"));
            String title = (from == null ? "未知" : from) + " 与 " + (to == null ? "未知" : to) + " 的私信";
            add(out, seen, FileRefIndex.PM, mid, title, from, authorId(r), null);
        }
        for (Map<String, Object> r : mapper.selectBannerRefs(fileId)) {
            add(out, seen, FileRefIndex.BANNER, num(r.get("ref_id")),
                    str(r.get("title")), null, null, null);
        }
        for (Map<String, Object> r : mapper.selectSettingRefs(fileId)) {
            String key = str(r.get("ref_key"));
            if (key == null || !seen.add(FileRefIndex.SETTING + "|" + key)) {
                continue;
            }
            FileRefVO vo = new FileRefVO();
            vo.setType(FileRefIndex.SETTING);
            vo.setId("site.logoDark".equals(key) ? 2L : 1L);
            vo.setTitle("site.logoDark".equals(key) ? "系统设置 · 深色主题 Logo" : "系统设置 · 浅色主题 Logo");
            vo.setUrl(FileRefIndex.urlOf(FileRefIndex.SETTING, vo.getId(), null));
            out.add(vo);
        }
        return out;
    }

    /**
     * 全站「fileId → 引用次数」索引：2 条查询（正文 UNION ALL + 头像），Java 侧精确解析计数。
     * 列表页据此展示每行引用次数、并做「未被引用」筛选（避免逐行反查的 N+1）。
     */
    public Map<Long, Integer> countIndex() {
        Map<Long, Integer> counts = new HashMap<>();
        for (String text : mapper.selectAllRefTexts()) {
            for (Long id : FileRefIndex.extractIds(text)) {
                counts.merge(id, 1, Integer::sum);
            }
        }
        for (Long id : mapper.selectAllAvatarFileIds()) {
            if (id != null) {
                counts.merge(id, 1, Integer::sum);
            }
        }
        return counts;
    }

    // ------------------------------------------------------------------

    private static void add(List<FileRefVO> out, Set<String> seen, String type, long id,
                            String title, String author, Long authorId, String via) {
        String url = FileRefIndex.urlOf(type, id, null);
        if (url == null) {
            return;
        }
        String key = type + "|" + url;
        if (!seen.add(key)) {
            return;
        }
        FileRefVO vo = new FileRefVO();
        vo.setType(type);
        vo.setId(id);
        vo.setTitle(title);
        vo.setUrl(url);
        vo.setAuthorName(author);
        vo.setAuthorId(authorId);
        vo.setVia(via);
        out.add(vo);
    }

    private static Long authorId(Map<String, Object> row) {
        return row.get("author_id") instanceof Number id ? id.longValue() : null;
    }

    private static long num(Object o) {
        return o == null ? 0L : ((Number) o).longValue();
    }

    private static String str(Object o) {
        return o == null ? null : String.valueOf(o);
    }
}
