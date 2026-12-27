package com.ojtime.web.file.service;

import java.util.LinkedHashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 图床文件「被引用」反查的纯函数工具（137）：Markdown 内嵌图 {@code ![](/api/files/{id})}
 * 的 <b>id 边界精确</b>解析，以及「引用类型 → 前端路由」映射。
 *
 * <p>无状态、无副作用，便于单测。详情反查在 SQL 层用等价正则
 * （{@code content ~ '/api/files/<id>([^0-9]|$)'}）做精确匹配，本类的
 * {@link #extractIds(String)} 用于「列表批量计数」时在 Java 侧解析正文。</p>
 */
public final class FileRefIndex {

    public static final String DISCUSSION = "DISCUSSION";
    public static final String ANNOUNCEMENT = "ANNOUNCEMENT";
    public static final String SOLUTION = "SOLUTION";
    public static final String PROBLEM = "PROBLEM";
    public static final String AVATAR = "AVATAR";
    public static final String BANNER = "BANNER";
    public static final String PM = "PM";
    public static final String SETTING = "SETTING";

    /**
     * 匹配 {@code /api/files/{id}}，且 <b>id 之后必须是非数字或字符串结尾</b>。
     *
     * <p>负向前瞻 {@code (?![0-9])} 保证 {@code /api/files/2} <b>不会</b>命中
     * {@code /api/files/20}；前缀 {@code /api/files/} 本身已排除「短 id 命中长 id」的反向误匹配。</p>
     */
    private static final Pattern REF = Pattern.compile("/api/files/(\\d+)(?![0-9])");

    private FileRefIndex() {
    }

    /**
     * 提取文本里被引用的全部 fileId（去重、保持出现顺序、数字边界精确）。
     *
     * @param text Markdown 正文 / 图片地址；null/空返回空集合
     */
    public static Set<Long> extractIds(String text) {
        Set<Long> ids = new LinkedHashSet<>();
        if (text == null || text.isEmpty()) {
            return ids;
        }
        Matcher m = REF.matcher(text);
        while (m.find()) {
            try {
                ids.add(Long.parseLong(m.group(1)));
            } catch (NumberFormatException ignore) {
                // 超长数字串（>= 19 位）解析失败：忽略，不影响其它 id
            }
        }
        return ids;
    }

    /** 文本是否引用了指定 fileId（边界精确）。 */
    public static boolean containsRef(String text, long fileId) {
        return extractIds(text).contains(fileId);
    }

    /**
     * 「引用类型 → 前端路由」映射。路由以 {@code src/router/index.ts} 为准。
     *
     * <ul>
     *   <li>DISCUSSION → {@code /discussions/{id}}</li>
     *   <li>ANNOUNCEMENT → {@code /announcements/{id}}</li>
     *   <li>SOLUTION → {@code /solutions/{id}}</li>
     *   <li>PROBLEM → {@code /problems/{pid}}（<b>题目详情路由用的是 pid，不是内部 id</b>）</li>
     *   <li>AVATAR → {@code /user/{id}}</li>
     *   <li>BANNER → {@code /admin/banners}（管理端横幅页）</li>
     * </ul>
     *
     * @param pid PROBLEM 专用；为空则退化用 id
     * @return 路由字符串；未知类型返回 null
     */
    public static String urlOf(String type, long id, String pid) {
        if (type == null) {
            return null;
        }
        return switch (type) {
            case DISCUSSION -> "/discussions/" + id;
            case ANNOUNCEMENT -> "/announcements/" + id;
            case SOLUTION -> "/solutions/" + id;
            case PROBLEM -> "/problems/" + (pid == null || pid.isBlank() ? String.valueOf(id) : pid);
            case AVATAR -> "/user/" + id;
            case BANNER -> "/admin/banners";
            case PM -> "/messages";
            case SETTING -> "/admin/settings";
            default -> null;
        };
    }
}
