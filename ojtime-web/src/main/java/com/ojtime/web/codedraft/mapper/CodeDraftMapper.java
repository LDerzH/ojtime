package com.ojtime.web.codedraft.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.ojtime.web.codedraft.entity.CodeDraft;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;

/** 编程题代码草稿 Mapper。原子 upsert（依赖唯一约束 user_id+problem_id+language）。 */
public interface CodeDraftMapper extends BaseMapper<CodeDraft> {

    @Insert("INSERT INTO code_draft (user_id, problem_id, language, code, updated_at) "
            + "VALUES (#{userId}, #{problemId}, #{language}, #{code}, now()) "
            + "ON CONFLICT (user_id, problem_id, language) "
            + "DO UPDATE SET code = EXCLUDED.code, updated_at = now()")
    int upsert(@Param("userId") Long userId,
               @Param("problemId") Long problemId,
               @Param("language") String language,
               @Param("code") String code);
}
