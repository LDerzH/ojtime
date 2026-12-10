package com.ojtime.web.uipref.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 用户界面偏好（192）。字段与 {@code schema-stage192-user-ui-pref.sql} 一致。
 *
 * <p>承载「管理控制台卡片顺序」（{@code adminCardOrder}）与「在线 IDE 可调设置」
 * （{@code ideFontSize}/{@code ideFontFamily}/{@code ideTheme}，184；{@code ideLayout}，190）
 * 以及「代码模板」（{@code codeTemplates}，186）。表按 {@code user_id}
 * 主键一对一，每个登录用户至多一行。{@code adminCardOrder} 存 JSON 字符串数组
 * （卡片 {@code path} 的顺序），已失效/无权限的 path 由前端在渲染时忽略。</p>
 */
@Data
@TableName("user_ui_pref")
public class UserUiPref {

    /** 归属用户 id（主键，非自增；由登录用户决定） */
    @TableId(value = "user_id", type = IdType.INPUT)
    private Long userId;

    /** 管理控制台卡片顺序（JSON 字符串数组，如 ["/admin/users","/admin/settings"]） */
    @TableField("admin_card_order")
    private String adminCardOrder;

    /** IDE 编辑器字号（12~20），默认 13（184） */
    @TableField("ide_font_size")
    private Integer ideFontSize;

    /** IDE 编辑器等宽字体键（空 = 跟随默认；jetbrains/consolas/system/courier），184 */
    @TableField("ide_font_family")
    private String ideFontFamily;

    /** IDE 编辑器主题（site=跟随站点 / light / dark），默认 site（184） */
    @TableField("ide_theme")
    private String ideTheme;

    /** IDE 布局档位（normal=常规 / wide=宽屏 / fullscreen=全屏），默认 normal（190） */
    @TableField("ide_layout")
    private String ideLayout;

    /**
     * 各语言的代码模板（JSON 对象，key=语言如 cpp/python/java/pascal，value=模板文本；186）。
     * 编辑器为空时按当前语言自动填入，跨设备随账号保存。null / 空白 = 未设置（前端用内置默认）。
     */
    @TableField("code_templates")
    private String codeTemplates;

    @TableField("updated_at")
    private OffsetDateTime updatedAt;
}
