package com.ojtime.web.file.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.ojtime.web.file.entity.FileObject;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;
import java.util.Map;

/**
 * 文件对象 Mapper（135 / 137）。
 *
 * <p>137 追加「被引用」反查（方案 A，实时扫内容表，<b>只读</b>，不改内容表与发布流程）：
 * 详情用 SQL 正则 {@code content ~ '/api/files/<id>([^0-9]|$)'} 精确匹配；
 * 列表批量计数用一条 {@link #selectAllRefTexts()}（UNION ALL）捞候选文本 + Java 侧解析。</p>
 *
 * <p><b>性能提示</b>：当前内容量很小（讨论 23 / 公告 2 …），直接全表扫文本即可；
 * 数据量大后应改为引用表（写入时登记）或给正文加全文/trigram 索引，否则每次列表都全表扫。</p>
 */
public interface FileObjectMapper extends BaseMapper<FileObject> {

    /**
     * 按内容 hash 查<b>未删除</b>记录（去重用）。命中即复用，不再落盘、不再新增行。
     *
     * @return 命中返回最早的一条；未命中返回 null
     */
    @Select("SELECT * FROM file_object WHERE hash = #{hash} AND deleted = false ORDER BY id LIMIT 1")
    FileObject selectByHash(@Param("hash") String hash);

    /**
     * 某用户「未删除」文件占用总字节数（配额判定用）。
     *
     * @return 无记录时返回 0
     */
    @Select("SELECT COALESCE(SUM(size_bytes), 0) FROM file_object " +
            "WHERE owner_id = #{ownerId} AND deleted = false")
    long sumSizeByOwner(@Param("ownerId") Long ownerId);

    // ------------------------------------------------------------------
    // 137 · 被引用反查（只读内容表；边界精确：id 后必须非数字或行尾）
    // ------------------------------------------------------------------

    /** 讨论帖正文引用该图。返回列：ref_id / title / author。 */
    @Select("SELECT d.id AS ref_id, d.title AS title, u.username AS author, u.id AS author_id " +
            "FROM discussion d LEFT JOIN users u ON u.id = d.author_id " +
            "WHERE d.deleted = false " +
            "AND d.content ~ ('/api/files/' || #{fileId}::text || '([^0-9]|$)') " +
            "ORDER BY d.id DESC")
    List<Map<String, Object>> selectDiscussionRefs(@Param("fileId") long fileId);

    /** 讨论回复正文引用该图（返回所属讨论，跳转仍到该讨论）。返回列：ref_id（讨论 id）/ title / author。 */
    @Select("SELECT d.id AS ref_id, d.title AS title, u.username AS author, u.id AS author_id " +
            "FROM discussion_reply r JOIN discussion d ON d.id = r.discussion_id " +
            "LEFT JOIN users u ON u.id = r.author_id " +
            "WHERE r.deleted = false AND d.deleted = false " +
            "AND r.content ~ ('/api/files/' || #{fileId}::text || '([^0-9]|$)') " +
            "ORDER BY d.id DESC")
    List<Map<String, Object>> selectDiscussionReplyRefs(@Param("fileId") long fileId);

    /** 公告正文引用该图。返回列：ref_id / title / author。 */
    @Select("SELECT a.id AS ref_id, a.title AS title, u.username AS author, u.id AS author_id " +
            "FROM announcement a LEFT JOIN users u ON u.id = a.owner_id " +
            "WHERE a.content ~ ('/api/files/' || #{fileId}::text || '([^0-9]|$)') " +
            "ORDER BY a.id DESC")
    List<Map<String, Object>> selectAnnouncementRefs(@Param("fileId") long fileId);

    /** 题解正文引用该图。返回列：ref_id / title / author。 */
    @Select("SELECT s.id AS ref_id, s.title AS title, u.username AS author, u.id AS author_id " +
            "FROM solution s LEFT JOIN users u ON u.id = s.author_id " +
            "WHERE s.deleted = false " +
            "AND s.content ~ ('/api/files/' || #{fileId}::text || '([^0-9]|$)') " +
            "ORDER BY s.id DESC")
    List<Map<String, Object>> selectSolutionRefs(@Param("fileId") long fileId);

    /** 题面引用该图。返回列：ref_id / pid / title / author（路由用 pid）。 */
    @Select("SELECT p.id AS ref_id, p.pid AS pid, p.title AS title, u.username AS author, u.id AS author_id " +
            "FROM problem p LEFT JOIN users u ON u.id = p.owner_id " +
            "WHERE p.deleted = false " +
            "AND p.content ~ ('/api/files/' || #{fileId}::text || '([^0-9]|$)') " +
            "ORDER BY p.id DESC")
    List<Map<String, Object>> selectProblemRefs(@Param("fileId") long fileId);

    /** 头像引用该图。返回列：ref_id（用户 id）/ username / realname。 */
    @Select("SELECT id AS ref_id, username, realname FROM users " +
            "WHERE avatar_file_id = #{fileId} ORDER BY id")
    List<Map<String, Object>> selectAvatarRefs(@Param("fileId") long fileId);

    /** 私信正文引用该图。返回列：ref_id（消息 id）/ from_name / to_name。 */
    @Select("SELECT m.id AS ref_id, fu.username AS from_name, fu.id AS author_id, tu.username AS to_name " +
            "FROM pm_message m " +
            "LEFT JOIN users fu ON fu.id = m.from_id " +
            "LEFT JOIN users tu ON tu.id = m.to_id " +
            "WHERE m.deleted_at IS NULL " +
            "AND m.content ~ ('/api/files/' || #{fileId}::text || '([^0-9]|$)') " +
            "ORDER BY m.id DESC")
    List<Map<String, Object>> selectPmRefs(@Param("fileId") long fileId);

    /** 横幅图片地址引用该图。返回列：ref_id / title。 */
    @Select("SELECT b.id AS ref_id, b.title AS title FROM banner b " +
            "WHERE b.image_url ~ ('/api/files/' || #{fileId}::text || '([^0-9]|$)') " +
            "ORDER BY b.id DESC")
    List<Map<String, Object>> selectBannerRefs(@Param("fileId") long fileId);

    /** 系统设置（站点 Logo）引用该图。返回列：ref_key。 */
    @Select("SELECT key AS ref_key FROM system_setting " +
            "WHERE key IN ('site.logoLight', 'site.logoDark') " +
            "AND value ~ ('/api/files/' || #{fileId}::text || '([^0-9]|$)') " +
            "ORDER BY key")
    List<Map<String, Object>> selectSettingRefs(@Param("fileId") long fileId);

    /**
     * 批量反查用：一次 UNION ALL 捞出所有「正文/图片地址含 /api/files/」的文本。
     * Java 侧用 {@code FileRefIndex.extractIds} 精确解析出 fileId 再计数（避免 N+1）。
     */
    @Select("SELECT d.content FROM discussion d WHERE d.deleted = false AND d.content LIKE '%/api/files/%' " +
            "UNION ALL SELECT r.content FROM discussion_reply r WHERE r.deleted = false AND r.content LIKE '%/api/files/%' " +
            "UNION ALL SELECT a.content FROM announcement a WHERE a.content LIKE '%/api/files/%' " +
            "UNION ALL SELECT s.content FROM solution s WHERE s.deleted = false AND s.content LIKE '%/api/files/%' " +
            "UNION ALL SELECT p.content FROM problem p WHERE p.deleted = false AND p.content LIKE '%/api/files/%' " +
            "UNION ALL SELECT b.image_url FROM banner b WHERE b.image_url LIKE '%/api/files/%' " +
            "UNION ALL SELECT m.content FROM pm_message m WHERE m.deleted_at IS NULL AND m.content LIKE '%/api/files/%' " +
            "UNION ALL SELECT s.value FROM system_setting s WHERE s.key IN ('site.logoLight', 'site.logoDark') AND s.value LIKE '%/api/files/%'")
    List<String> selectAllRefTexts();

    /** 批量反查用：所有被设为头像的 fileId。 */
    @Select("SELECT avatar_file_id FROM users WHERE avatar_file_id IS NOT NULL")
    List<Long> selectAllAvatarFileIds();
}
