package com.ojtime.web.judge;

/** 判题结果和全部明细已提交。只传递不可变的标识信息，避免跨组件共享可变的 Record。 */
public record JudgeCompleted(Long recordId, Long problemId, Long userId, Long contestId, String status) {}
