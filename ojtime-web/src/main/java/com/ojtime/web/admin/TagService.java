package com.ojtime.web.admin;

import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.auth.perm.PermissionService;
import com.ojtime.web.problem.TagCategories;
import com.ojtime.web.taglib.dto.TagOptionVO;
import com.ojtime.web.taglib.service.TagLibraryService;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 题目标签服务（「整体替换」后：只读，标签源为规范标签库 {@code tag}）。
 *
 * <p>读：查看（教师/管理员）、维度汇总。写：规范标签库由 OI 标签库统一维护
 * （导入脚本 / 标签库管理页），本服务不再支持手工增删改，调用即报错说明。</p>
 */
@Service
public class TagService {

    private final TagLibraryService tagLibraryService;

    public TagService(TagLibraryService tagLibraryService) {
        this.tagLibraryService = tagLibraryService;
    }

    /** 查看全部标签（教师/管理员，权限由 SecurityConfig 的 /api/admin/** 保证）。 */
    public List<TagOptionVO> list() {
        return tagLibraryService.options();
    }

    /** 维度白名单 + 每维度标签数（前端一级下拉 / 分组渲染用）。 */
    public Map<String, Object> categories() {
        List<TagOptionVO> all = tagLibraryService.options();
        Map<String, Long> counts = all.stream()
                .filter(t -> t.getDimension() != null)
                .collect(java.util.stream.Collectors.groupingBy(
                        TagOptionVO::getDimension, java.util.LinkedHashMap::new,
                        java.util.stream.Collectors.counting()));
        List<Map<String, Object>> items = new ArrayList<>();
        for (Map.Entry<String, String> e : TagCategories.all().entrySet()) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("value", e.getKey());
            item.put("label", e.getValue());
            item.put("count", counts.getOrDefault(e.getKey(), 0L));
            items.add(item);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("categories", items);
        out.put("uncategorized", all.stream().filter(t -> t.getDimension() == null).count());
        return out;
    }

    // ------------------------------------------------------------------
    // 写：已由规范标签库接管
    // ------------------------------------------------------------------

    private static UnsupportedOperationException readonly() {
        return new UnsupportedOperationException(
                "标签已由 OI 标签库统一维护（替换旧标签体系），不支持手工增删改；"
                        + "如需调整请更新标签库导入数据或使用标签库管理页。");
    }

    public TagOptionVO create(String name, String color, String category) {
        PermissionService.require(PermKeys.PROBLEM_TAG_MANAGE, "仅管理员可管理标签");
        throw readonly();
    }

    public TagOptionVO update(Long id, String name, String color, String category) {
        PermissionService.require(PermKeys.PROBLEM_TAG_MANAGE, "仅管理员可管理标签");
        throw readonly();
    }

    public TagOptionVO setCategory(Long id, String category) {
        PermissionService.require(PermKeys.PROBLEM_TAG_MANAGE, "仅管理员可管理标签");
        throw readonly();
    }

    public void delete(Long id) {
        PermissionService.require(PermKeys.PROBLEM_TAG_MANAGE, "仅管理员可管理标签");
        throw readonly();
    }
}
