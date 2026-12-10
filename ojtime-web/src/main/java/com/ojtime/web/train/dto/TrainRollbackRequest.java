package com.ojtime.web.train.dto;

import lombok.Data;

/** 计划版本回滚请求。 */
@Data
public class TrainRollbackRequest {
    /** 目标版本号；为空 = 回滚到「上一版」（当前版本之前的最高版本快照）。 */
    private Integer version;
    /** 起始回滚课次（默认：当前课次+1，即只回滚未来课次）。 */
    private Integer fromSeq;
}
