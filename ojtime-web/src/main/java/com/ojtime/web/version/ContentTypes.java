package com.ojtime.web.version;

/**
 * 内容版本历史 —— 内容类型常量（唯一命名出处）。
 *
 * <p>统一版本表 {@code content_version} 用 {@code content_type} 区分四类内容：
 * 公告 / 讨论帖 / 讨论回复 / 题解。</p>
 */
public final class ContentTypes {

    private ContentTypes() {
    }

    /** 公告（announcement.id）。 */
    public static final String ANNOUNCEMENT = "announcement";

    /** 讨论帖（discussion.id）。 */
    public static final String DISCUSSION = "discussion";

    /** 讨论回复（discussion_reply.id）。 */
    public static final String DISCUSSION_REPLY = "discussion_reply";

    /** 题解（solution.id）。 */
    public static final String SOLUTION = "solution";
}
