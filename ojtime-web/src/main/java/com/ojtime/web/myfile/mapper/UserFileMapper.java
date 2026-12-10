package com.ojtime.web.myfile.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.ojtime.web.myfile.entity.UserFile;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.Collection;

/**
 * 用户私人文件 Mapper（136）。
 */
public interface UserFileMapper extends BaseMapper<UserFile> {

    /**
     * 按「同一 owner + 内容 hash」查未删除记录（按 owner 去重用）。
     * 命中即复用既有行（不重复计配额、不重复落盘）。
     */
    @Select("SELECT * FROM user_file WHERE owner_id = #{ownerId} AND hash = #{hash} "
            + "AND deleted = false ORDER BY id LIMIT 1")
    UserFile selectAliveByOwnerAndHash(@Param("ownerId") Long ownerId, @Param("hash") String hash);

    /**
     * 某用户「未删除」文件占用总字节数（配额判定用）。无记录返回 0。
     */
    @Select("SELECT COALESCE(SUM(size_bytes), 0) FROM user_file "
            + "WHERE owner_id = #{ownerId} AND deleted = false")
    long sumSizeByOwner(@Param("ownerId") Long ownerId);

    /**
     * 管理端汇总：按（可选）owner + （可选）文件 id 白/黑名单统计占用字节（137）。
     * <p>黑名单 = 未删除、且带分享之外的 id 集合（用于「无分享」筛选）。</p>
     */
    @Select("<script>SELECT COALESCE(SUM(size_bytes), 0) FROM user_file WHERE deleted = false "
            + "<if test='ownerId != null'>AND owner_id = #{ownerId} </if>"
            + "<if test='includeIds != null and includeIds.size() > 0'>"
            + "AND id IN <foreach collection='includeIds' item='x' open='(' separator=',' close=')'>#{x}</foreach> </if>"
            + "<if test='excludeIds != null and excludeIds.size() > 0'>"
            + "AND id NOT IN <foreach collection='excludeIds' item='x' open='(' separator=',' close=')'>#{x}</foreach> </if>"
            + "</script>")
    long sumSizeFiltered(@Param("ownerId") Long ownerId,
                         @Param("includeIds") Collection<Long> includeIds,
                         @Param("excludeIds") Collection<Long> excludeIds);
}
