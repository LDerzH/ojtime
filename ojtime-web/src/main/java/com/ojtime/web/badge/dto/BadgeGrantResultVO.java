package com.ojtime.web.badge.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 批量授予/收回结果汇总。
 */
@Data
public class BadgeGrantResultVO {

    /** 请求中的用户名条目数（去重前后原始条数） */
    private int total;

    /** 成功处理数 */
    private int ok;

    /** 失败数（用户不存在等） */
    private int failed;

    private List<BadgeGrantItemVO> items = new ArrayList<>();
}
