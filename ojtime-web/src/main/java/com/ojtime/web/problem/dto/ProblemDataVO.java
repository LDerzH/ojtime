package com.ojtime.web.problem.dto;

import lombok.Data;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 题目测试数据当前版本信息 VO（不含文件内容）。
 */
@Data
public class ProblemDataVO {

    private Long problemId;

    private Integer version;

    private Integer caseCount;

    private String checkerType;

    /** SPJ checker 源码在 storage 的相对路径（checker_type=spj 时非空） */
    private String spjPath;

    private String storagePath;

    /** 测试点文件名列表，如 ["1.in","1.out","2.in","2.out"] */
    private List<String> files = new ArrayList<>();

    /** 测试点文件元信息（文件名 + 大小 + 行数），供前端在线预览列表使用 */
    private List<ProblemDataFileInfo> fileInfos = new ArrayList<>();

    /**
     * 显式设置的各测试点分数（长度 = 测试点数）；为空表示未显式设置（前端按总分默认规则展示）。
     * 见 schema-stage62-percase-score.sql。
     */
    private List<Integer> caseScores = new ArrayList<>();

    /**
     * 子任务分组配置（阶段66）；为空表示未配置（判题按阶段62 默认规则）。
     * 字段细节见 {@link SubtaskVO}（JSON 键名 {@code if} 对应 {@code dependsOn}）。
     */
    private List<SubtaskVO> subtasks = new ArrayList<>();

    private OffsetDateTime createdAt;
}
