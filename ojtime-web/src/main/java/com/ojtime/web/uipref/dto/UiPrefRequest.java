package com.ojtime.web.uipref.dto;

/**
 * 用户界面偏好请求体（192 + 184）：
 * {@code { adminCardOrder?: string[], ideFontSize?: number, ideFontFamily?: string, ideTheme?: string }}。
 *
 * <p>字段全部可选：<b>为 null 表示「不改该项」</b>（PUT 为局部覆盖语义），
 * 这样控制台只保存卡片顺序时不会清掉 IDE 设置，反之亦然。</p>
 *
 * <p>186 新增 {@code codeTemplates}（各语言代码模板，形如
 * {@code { "cpp": "...", "python": "..." }}）。同样声明为 {@link Object},
 * 反序列化后进 service 统一校验（必须是字符串到字符串的对象）。</p>
 *
 * <p>故意把 {@code adminCardOrder} 与 {@code ideFontSize} 声明为 {@link Object}
 * （而非强类型）：避免非法类型在 Jackson 反序列化阶段抛
 * {@code HttpMessageNotReadableException}（500），改为进入 service 统一校验 → 400。</p>
 */
public class UiPrefRequest {

    private Object adminCardOrder;

    private Object ideFontSize;

    private String ideFontFamily;

    private String ideTheme;

    /** 190：IDE 布局档位（normal|wide|fullscreen）；null = 不改该项。 */
    private String ideLayout;

    private Object codeTemplates;

    public Object getAdminCardOrder() {
        return adminCardOrder;
    }

    public void setAdminCardOrder(Object adminCardOrder) {
        this.adminCardOrder = adminCardOrder;
    }

    public Object getIdeFontSize() {
        return ideFontSize;
    }

    public void setIdeFontSize(Object ideFontSize) {
        this.ideFontSize = ideFontSize;
    }

    public String getIdeFontFamily() {
        return ideFontFamily;
    }

    public void setIdeFontFamily(String ideFontFamily) {
        this.ideFontFamily = ideFontFamily;
    }

    public String getIdeTheme() {
        return ideTheme;
    }

    public void setIdeTheme(String ideTheme) {
        this.ideTheme = ideTheme;
    }

    public String getIdeLayout() {
        return ideLayout;
    }

    public void setIdeLayout(String ideLayout) {
        this.ideLayout = ideLayout;
    }

    public Object getCodeTemplates() {
        return codeTemplates;
    }

    public void setCodeTemplates(Object codeTemplates) {
        this.codeTemplates = codeTemplates;
    }
}
