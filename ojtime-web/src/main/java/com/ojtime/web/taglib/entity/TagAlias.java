package com.ojtime.web.taglib.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/**
 * 标签别名（表 {@code tag_alias}）。别名全局唯一（不区分大小写），用于搜索/打标映射到规范名。
 */
@Data
@TableName("tag_alias")
public class TagAlias {

    private String alias;

    private Long tagId;
}
