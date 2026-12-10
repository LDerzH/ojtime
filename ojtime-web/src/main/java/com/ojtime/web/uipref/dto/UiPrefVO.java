package com.ojtime.web.uipref.dto;

import java.util.List;
import java.util.Map;

/**
 * 用户界面偏好返回体（192 + 184 + 186 + 190）。
 *
 * <pre>
 * {
 *   adminCardOrder: string[],   // 管理控制台卡片顺序
 *   ideFontSize: number,        // IDE 字号，10~32，默认 13
 *   ideFontFamily: string,      // IDE 等宽字体键，''=跟随默认
 *   ideTheme: 'site'|'light'|'dark',  // IDE 编辑器主题，默认 'site'
 *   ideLayout: 'normal'|'wide'|'fullscreen',  // IDE 布局档位，默认 'normal'（190）
 *   codeTemplates: { [lang: string]: string }  // 各语言代码模板（186），language 为 '' 表示无}
 * }
 * </pre>
 *
 * <p>无记录时 {@code adminCardOrder} 为空数组，IDE 项返回默认值，{@code codeTemplates} 为空对象。</p>
 */
public class UiPrefVO {

    /** IDE 布局默认档（190）：常规（页面原宽、左题面右 IDE 各半，与现状一致）。 */
    public static final String DEFAULT_LAYOUT = "normal";

    private List<String> adminCardOrder;

    private Integer ideFontSize;

    private String ideFontFamily;

    private String ideTheme;

    private String ideLayout;

    private Map<String, String> codeTemplates;

    public UiPrefVO() {
    }

    /** 兼容旧构造：仅管理卡片顺序，其余取默认。 */
    public UiPrefVO(List<String> adminCardOrder) {
        this(adminCardOrder, null, null, null, DEFAULT_LAYOUT, null);
    }

    /** 兼容 184 构造。 */
    public UiPrefVO(List<String> adminCardOrder, Integer ideFontSize, String ideFontFamily, String ideTheme) {
        this(adminCardOrder, ideFontSize, ideFontFamily, ideTheme, DEFAULT_LAYOUT, null);
    }

    /** 兼容 186 构造（不含布局，布局取默认）。 */
    public UiPrefVO(List<String> adminCardOrder, Integer ideFontSize, String ideFontFamily, String ideTheme,
                    Map<String, String> codeTemplates) {
        this(adminCardOrder, ideFontSize, ideFontFamily, ideTheme, DEFAULT_LAYOUT, codeTemplates);
    }

    public UiPrefVO(List<String> adminCardOrder, Integer ideFontSize, String ideFontFamily, String ideTheme,
                    String ideLayout, Map<String, String> codeTemplates) {
        this.adminCardOrder = adminCardOrder;
        this.ideFontSize = ideFontSize;
        this.ideFontFamily = ideFontFamily;
        this.ideTheme = ideTheme;
        this.ideLayout = ideLayout;
        this.codeTemplates = codeTemplates;
    }

    public List<String> getAdminCardOrder() {
        return adminCardOrder;
    }

    public void setAdminCardOrder(List<String> adminCardOrder) {
        this.adminCardOrder = adminCardOrder;
    }

    public Integer getIdeFontSize() {
        return ideFontSize;
    }

    public void setIdeFontSize(Integer ideFontSize) {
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

    public Map<String, String> getCodeTemplates() {
        return codeTemplates;
    }

    public void setCodeTemplates(Map<String, String> codeTemplates) {
        this.codeTemplates = codeTemplates;
    }
}
