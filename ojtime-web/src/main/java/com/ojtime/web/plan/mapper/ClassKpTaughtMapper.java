package com.ojtime.web.plan.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.ojtime.web.plan.dto.KpRefCountRow;
import com.ojtime.web.plan.dto.TaughtKpRow;
import com.ojtime.web.plan.entity.ClassKpTaught;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * 班级已讲授知识点 Mapper。
 *
 * <p>B2 仅用于删除影响面统计；B3 落地正式写入口（幂等 upsert）、班级讲授清单、
 * 多班讲授并集查询（方案 §2.3，供 openDownstream / B4 推题引擎复用）。</p>
 */
public interface ClassKpTaughtMapper extends BaseMapper<ClassKpTaught> {

    /** 每知识点被多少个班级勾选讲授。 */
    @Select("SELECT kp_id AS \"kpId\", count(*) AS cnt FROM class_kp_taught GROUP BY kp_id")
    List<KpRefCountRow> countByKp();

    /**
     * 勾选讲授（幂等）：(class_id, kp_id) 冲突时刷新讲授时间与操作人。
     *
     * @return 插入 1 / 刷新 1（uq_class_kp_taught 保证一行）
     */
    @Insert("INSERT INTO class_kp_taught (class_id, kp_id, taught_at, operator_id) "
            + "VALUES (#{classId}, #{kpId}, #{taughtAt}, #{operatorId}) "
            + "ON CONFLICT (class_id, kp_id) DO UPDATE "
            + "SET taught_at = EXCLUDED.taught_at, operator_id = EXCLUDED.operator_id")
    int upsert(@Param("classId") Long classId,
               @Param("kpId") Long kpId,
               @Param("taughtAt") OffsetDateTime taughtAt,
               @Param("operatorId") Long operatorId);

    /**
     * 全量替换：删除本班「不在保留清单内」的讲授记录。
     * 保留清单为空时清空本班全部勾选。
     */
    @Delete("<script>"
            + "DELETE FROM class_kp_taught WHERE class_id = #{classId} "
            + "<if test='keepKpIds != null and keepKpIds.size() > 0'>"
            + "  AND kp_id NOT IN "
            + "  <foreach collection='keepKpIds' item='k' open='(' separator=',' close=')'>#{k}</foreach>"
            + "</if>"
            + "</script>")
    int deleteForReplace(@Param("classId") Long classId,
                         @Param("keepKpIds") List<Long> keepKpIds);

    /** 某班已讲授知识点清单（ join kp 取名称/排序，过滤已软删知识点），按知识点排序。 */
    @Select("SELECT t.id AS \"id\", t.class_id AS \"classId\", t.kp_id AS \"kpId\", "
            + "       t.taught_at AS \"taughtAt\", t.operator_id AS \"operatorId\", "
            + "       k.name AS \"kpName\", k.sort_order AS \"sortOrder\", "
            + "       u.username AS \"operatorUsername\", u.realname AS \"operatorRealname\" "
            + "FROM class_kp_taught t "
            + "JOIN kp k ON k.id = t.kp_id AND k.deleted = false "
            + "LEFT JOIN users u ON u.id = t.operator_id "
            + "WHERE t.class_id = #{classId} "
            + "ORDER BY k.sort_order ASC, k.id ASC")
    List<TaughtKpRow> listTaught(@Param("classId") Long classId);

    /**
     * 学生所在全部班级（role=0）已讲授知识点的<b>并集</b>（方案 §2.3 / 对齐点 6）。
     * 不取交集、不区分主班；退班后 clazz_member 行消失，集合自然缩小（已开放状态不收回）。
     */
    @Select("SELECT DISTINCT t.kp_id "
            + "FROM class_kp_taught t "
            + "JOIN clazz_member m ON m.clazz_id = t.class_id AND m.role = 0 "
            + "JOIN kp k ON k.id = t.kp_id AND k.deleted = false "
            + "WHERE m.user_id = #{studentId}")
    List<Long> taughtKpIdsByStudent(@Param("studentId") Long studentId);

    /** 全班学生 id（role=0，升序，供上课勾选后逐人开放检查；批量加锁按此顺序防死锁）。 */
    @Select("SELECT user_id FROM clazz_member WHERE clazz_id = #{classId} AND role = 0 ORDER BY user_id")
    List<Long> studentIdsOfClass(@Param("classId") Long classId);
}
