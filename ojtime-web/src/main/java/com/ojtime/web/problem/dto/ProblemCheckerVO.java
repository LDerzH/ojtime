package com.ojtime.web.problem.dto;

import lombok.Data;

import java.time.OffsetDateTime;

/**
 * SPJ checker 配置状态 VO（不回传源码内容）。
 */
@Data
public class ProblemCheckerVO {

    private Long problemId;

    /** 是否已配置 checker */
    private boolean configured;

    /** checker 类型：spj（已配置） / diff（未配置） */
    private String checkerType;

    /** checker 源码在 storage 的相对路径（配置后非空） */
    private String spjPath;

    /** 落盘文件名（固定 checker.cpp） */
    private String fileName;

    /** 源码字节数 */
    private Long sizeBytes;

    /** 最后更新时间 */
    private OffsetDateTime updatedAt;
}
