package com.ojtime.web.taglib.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 标签库管理页节点 VO（树/扁平通用）。
 *
 * <p>比只读 {@link TagVO} 多带别名列表；前端「标签库管理」页用它渲染
 * 「名称 + 别名 + 挂题数 + 叶子/非叶子」。</p>
 */
@Data
public class TagAdminVO {

    private Long id;
    private String name;
    private String dimension;
    private Long parentId;
    private Integer level;
    private Boolean isLeaf;
    private Integer sortOrder;
    private String path;
    /** 关联的在用题数（非叶子为其后代叶子之和由前端决定，此处仅本节点直接挂载数）。 */
    private Long problemCount;
    /** 别名（不区分大小写，全局唯一）。 */
    private List<String> aliases = new ArrayList<>();
    private List<TagAdminVO> children = new ArrayList<>();
}
