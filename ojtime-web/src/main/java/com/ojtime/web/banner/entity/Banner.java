package com.ojtime.web.banner.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 首页横幅。字段与 schema-stage26-banner.sql 保持一致。
 *
 * <p>公开接口只返回 enabled=true 的横幅，按 sort asc、id asc 排序；
 * 后台（{@code banner.manage}）可见全部并增删改。</p>
 */
@Data
@TableName("banner")
public class Banner {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 标题（后台标识 / 图片 alt），最长 128 字符 */
    private String title;

    /** 图片地址，最长 512 字符 */
    private String imageUrl;

    /** 点击跳转地址，可空，最长 512 字符 */
    private String linkUrl;

    /** 排序权重（越小越靠前，默认 0） */
    private Integer sort;

    /** 是否启用（false=隐藏，公开接口不返回） */
    private Boolean enabled;

    /** 校区 id（多校区改造 P3b）：NULL = 全校可见 */
    @com.baomidou.mybatisplus.annotation.TableField(updateStrategy = com.baomidou.mybatisplus.annotation.FieldStrategy.ALWAYS)
    private Long campusId;

    /** 上线时间（可空；为空表示不限开始，公开接口立即可见） */
    private OffsetDateTime startAt;

    /** 下线时间（可空；为空表示不限结束，公开接口永久可见） */
    private OffsetDateTime endAt;

    private OffsetDateTime createdAt;

    /**
     * 判断横幅在给定时刻是否对访客可见（公开接口口径）。
     *
     * <p>规则（父子关系，全部为「与」）：</p>
     * <ul>
     *   <li>{@code enabled=false} → 永不显示；</li>
     *   <li>{@code startAt} 为空 → 不限开始；{@code endAt} 为空 → 不限结束；</li>
     *   <li>否则仅当 {@code startAt <= now <= endAt}（闭区间）时显示。</li>
     * </ul>
     *
     * @param b   横幅（不可为 null）
     * @param now 当前时刻（不可为 null）
     * @return 可见返回 true
     */
    public static boolean visibleAt(Banner b, OffsetDateTime now) {
        if (!Boolean.TRUE.equals(b.getEnabled())) {
            return false;
        }
        if (b.getStartAt() != null && now.isBefore(b.getStartAt())) {
            return false;
        }
        if (b.getEndAt() != null && now.isAfter(b.getEndAt())) {
            return false;
        }
        return true;
    }
}
