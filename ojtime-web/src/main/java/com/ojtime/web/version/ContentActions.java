package com.ojtime.web.version;

/**
 * 内容版本历史 —— 操作动作常量。
 *
 * <p>每条版本记录存的是「该次操作发生<b>之前</b>」的内容快照，
 * 动作标识本次是什么操作触发了留档。</p>
 */
public final class ContentActions {

    private ContentActions() {
    }

    /** 编辑保存（留档编辑前的上一版）。 */
    public static final String EDIT = "edit";

    /** 删除（留档删除前的内容）。 */
    public static final String DELETE = "delete";

    /** 回滚（留档回滚前的当前内容，故「回滚的回滚」也能恢复）。 */
    public static final String ROLLBACK = "rollback";
}
