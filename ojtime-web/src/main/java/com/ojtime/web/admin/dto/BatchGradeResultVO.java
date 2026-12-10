package com.ojtime.web.admin.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 批量设置年级结果 VO（阶段25）。
 */
@Data
public class BatchGradeResultVO {

    /** 本次设置的年级 */
    private String grade;

    /** 成功人数 */
    private int updated;

    /** 用户不存在人数 */
    private int notFound;

    /** 逐人结果 */
    private List<BatchGradeItemVO> results = new ArrayList<>();
}
