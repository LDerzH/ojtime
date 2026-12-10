package com.ojtime.web.message.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 会话历史消息分页（keyset 游标）。
 *
 * <p>items 按 id 倒序（最新在前）；{@code nextCursor} 为本页最早一条消息 id，
 * 作为下一次请求的 beforeId；无更多数据时 nextCursor 为 null。</p>
 */
@Data
public class ConversationMessagePageVO {

    /** 消息列表，倒序（最新在前） */
    private List<MessageVO> items = new ArrayList<>();

    /** 下一页游标（本页最早消息 id），无更多时为 null */
    private Long nextCursor;

    private boolean hasMore;
}
