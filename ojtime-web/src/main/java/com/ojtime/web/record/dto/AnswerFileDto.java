package com.ojtime.web.record.dto;

import lombok.Data;

/**
 * 提交答案题（answer）的单个答案文件（阶段64）。
 *
 * <p>学生可提交多个文件作为答案；判题时对每个测试点，只要<b>任一</b>文件内容与
 * 该点标准答案一致即该点 AC（「提交多个答案文件，命中其一即可」）。</p>
 */
@Data
public class AnswerFileDto {

    /** 文件名（可选，仅作展示标识，不参与判分）。 */
    private String name;

    /** 文件内容（答案正文）。 */
    private String content;
}
