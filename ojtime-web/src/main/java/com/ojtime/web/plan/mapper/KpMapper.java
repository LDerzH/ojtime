package com.ojtime.web.plan.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.ojtime.web.plan.dto.KpCountRow;
import com.ojtime.web.plan.entity.Kp;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/** 知识点 Mapper。 */
public interface KpMapper extends BaseMapper<Kp> {

    /** 每个知识点已标注的在用题数（problem.deleted=false）。 */
    @Select("SELECT pk.kp_id AS \"kpId\", count(*) AS total, "
            + "       count(*) FILTER (WHERE pk.level = 'basic') AS basic, "
            + "       count(*) FILTER (WHERE pk.level = 'adv') AS adv "
            + "FROM problem_kp pk JOIN problem p ON p.id = pk.problem_id AND p.deleted = false "
            + "GROUP BY pk.kp_id")
    List<KpCountRow> countProblemsByKp();

    /** 当前最大排序号（新增时不传 sortOrder 用）。 */
    @Select("SELECT COALESCE(max(sort_order), 0) FROM kp")
    Integer maxSortOrder();
}
