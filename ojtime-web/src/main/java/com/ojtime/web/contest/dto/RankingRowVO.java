package com.ojtime.web.contest.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 榜单行 VO：名次、用户、每题表现、总分/罚时。
 */
@Data
public class RankingRowVO {

    private Integer rank;

    private Long userId;

    private String username;

    private String realname;

    private boolean teacher;

    /** 所属班级名（学生唯一；无班级为 null，阶段178） */
    private String clazzName;

    /** 文化课班级（行政班，可空）。 */
    private String cultureClass;

    private Long clazzId;

    private Long groupId;

    /** ACM：解出题数 */
    private Integer solvedCount;

    /** ACM：总罚时（分钟） */
    private Integer penalty;

    /** OI：总分 */
    private Integer totalScore;

    private List<RankingCellVO> cells = new ArrayList<>();
}
