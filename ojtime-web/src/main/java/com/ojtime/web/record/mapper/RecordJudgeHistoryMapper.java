package com.ojtime.web.record.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.ojtime.web.record.entity.RecordJudgeHistory;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 重测历史快照 Mapper（阶段161）。
 */
public interface RecordJudgeHistoryMapper extends BaseMapper<RecordJudgeHistory> {

    /**
     * 按提交记录查全部存档，id 倒序（最近一次重测前的快照在前）。
     */
    @Select("SELECT * FROM record_judge_history WHERE record_id = #{recordId} ORDER BY id DESC")
    List<RecordJudgeHistory> selectByRecordIdDesc(@Param("recordId") Long recordId);
}
