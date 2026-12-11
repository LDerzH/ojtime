package com.ojtime.web.clazz.mapper;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.ojtime.web.clazz.entity.Clazz;

import java.util.Collection;
import java.util.List;

/**
 * 班级 Mapper。
 */
public interface ClazzMapper extends BaseMapper<Clazz> {
    // 与年级字典同序，没有年级的班级排在末尾。
    String DISPLAY_ORDER = """
            ORDER BY (SELECT g.sort FROM grade g WHERE g.id = clazz.grade_id) ASC NULLS LAST,
                     clazz.grade_id ASC NULLS LAST, clazz.name ASC, clazz.id ASC
            """;

    default List<Clazz> selectInDisplayOrder(Collection<Long> ids) {
        if (ids.isEmpty()) return List.of();
        return selectList(new LambdaQueryWrapper<Clazz>().in(Clazz::getId, ids).last(DISPLAY_ORDER));
    }
}
