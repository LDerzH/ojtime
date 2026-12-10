package com.ojtime.web.taglib.dto;

import lombok.Data;

import java.util.List;

/**
 * 标签新增/编辑请求。
 *
 * <p>规则（权威标签库口径）：同维度 {@code name} 唯一；别名全局唯一且不与任何 {@code name} 重复；
 * 题目只挂叶子。新增节点默认叶子，父节点自动变为非叶子。</p>
 */
@Data
public class TagUpsertRequest {

    /** 规范名（同维度唯一，≤64）。 */
    private String name;

    /** 维度：knowledge / source / type / year。新增必填，编辑不可改。 */
    private String dimension;

    /** 父节点 id；null = 该维度顶层。 */
    private Long parentId;

    /** 同层排序号；不传则追加到末尾。 */
    private Integer sortOrder;

    /** 仅 knowledge 维度有意义（1=入门 2=提高 3=NOI）；不传则继承父节点。 */
    private Integer level;

    /** 别名列表；编辑时传非 null 表示整体替换。 */
    private List<String> aliases;
}
