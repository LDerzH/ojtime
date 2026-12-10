package com.ojtime.web.version.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.ojtime.web.version.entity.ContentVersion;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/**
 * 内容版本历史 Mapper。
 */
public interface ContentVersionMapper extends BaseMapper<ContentVersion> {

    /** 某内容当前最大版本号（无记录返回 0）。 */
    @Select("SELECT COALESCE(MAX(version_no), 0) FROM content_version "
            + "WHERE content_type = #{type} AND content_id = #{contentId}")
    Integer maxVersionNo(@Param("type") String type, @Param("contentId") Long contentId);

    /**
     * 淘汰旧版本：删除版本号 ≤ keepBelow 的记录（保留最近 keep 条）。
     *
     * @param keepBelow = 当前最大版本号 − keep（≤0 时不淘汰）
     */
    @Delete("DELETE FROM content_version "
            + "WHERE content_type = #{type} AND content_id = #{contentId} AND version_no <= #{keepBelow}")
    int deleteOldVersions(@Param("type") String type,
                          @Param("contentId") Long contentId,
                          @Param("keepBelow") int keepBelow);
}
