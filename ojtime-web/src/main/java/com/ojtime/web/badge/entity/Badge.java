package com.ojtime.web.badge.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/**
 * 徽章定义。字段与 schema-stage20-badge.sql 保持一致。
 *
 * <p>key 为业务主键（如 first_ac / ac_10 / checkin_7），手动指定而非自增。</p>
 */
@Data
@TableName("badge")
public class Badge {

    @TableId(type = IdType.INPUT)
    private String key;

    /** 徽章名（如「初露锋芒」） */
    private String name;

    /** 描述（获取条件） */
    private String description;

    /** 图标（Element Plus 图标名，见前端 BadgeIcon.vue） */
    private String icon;

    /** 挂在用户名后面展示的文本（小圆角标签）；为空时前端回退显示 name */
    private String display;

    /** 展示排序，越大越靠后 */
    private Integer sort;

    // ------- 自定义样式（阶段60，普通内置徽章留空 → 前端按默认样式渲染） -------

    /** 背景色，如 #409EFF */
    private String bgColor;

    /** 文字 / 图标颜色 */
    private String textColor;

    /** 字号（px） */
    private Integer fontSize;

    /** 是否加粗 */
    private Boolean bold;
}
