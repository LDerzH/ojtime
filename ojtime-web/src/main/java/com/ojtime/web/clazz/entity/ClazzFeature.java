package com.ojtime.web.clazz.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 班级功能开关（阶段68）。
 *
 * <p>键值式：{@code (clazz_id, feature)} 唯一。当前 feature 支持 {@code shop}、{@code ai}。
 * <b>缺省语义</b>：某班某功能「没有对应行」= 开放（默认开启）。</p>
 */
@Data
@TableName("clazz_feature")
public class ClazzFeature {

    private Long clazzId;

    /** 功能键（shop / ai）。 */
    private String feature;

    /** 是否开启。 */
    private Boolean enabled;

    private OffsetDateTime updatedAt;
}
