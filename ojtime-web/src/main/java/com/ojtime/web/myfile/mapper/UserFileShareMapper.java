package com.ojtime.web.myfile.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.ojtime.web.myfile.entity.UserFileShare;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;
import java.util.Map;

/**
 * 文件分享 Mapper（136）。
 */
public interface UserFileShareMapper extends BaseMapper<UserFileShare> {

    /** 按 token 查（唯一；用于公开下载与 info）。 */
    @Select("SELECT * FROM user_file_share WHERE token = #{token} LIMIT 1")
    UserFileShare selectByToken(@Param("token") String token);

    /** 原子累加下载次数 + 刷新最近下载时间。 */
    @Update("UPDATE user_file_share SET download_count = download_count + 1, "
            + "last_download_at = now() WHERE id = #{id}")
    int incrementDownload(@Param("id") Long id);

    /**
     * 按文件分组统计分享条数（137，含已撤销/已过期；用于管理端列表 {@code shareCount} 与「有无分享」筛选）。
     * 返回列：file_id / cnt。
     */
    @Select("SELECT file_id AS file_id, COUNT(*) AS cnt FROM user_file_share GROUP BY file_id")
    List<Map<String, Object>> groupShareCounts();
}
