package com.ojtime.web.admin.dto;

import lombok.Data;

import java.util.List;

/**
 * 批量设置年级请求体（阶段25）。
 *
 * <p>body：{@code {"usernames":["stu1","stu2"],"grade":"高一"}}。</p>
 */
@Data
public class BatchGradeRequest {

    private List<String> usernames;

    private String grade;
}
