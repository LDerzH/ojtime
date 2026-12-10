package com.ojtime.web.taglib.dto;

import lombok.Data;

/** 搜索命中行（按 name 或 alias 命中，统一落到规范标签 id）。 */
@Data
public class TagSearchHit {

    private Long id;
    private String name;
    private String dimension;
    private Boolean isLeaf;
    private String path;
    /** name / alias */
    private String matchedOn;
    private String matchedText;
}
