package com.ojtime.web.badge.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.ojtime.web.badge.dto.BadgeCountRow;
import com.ojtime.web.badge.dto.BadgeVO;
import com.ojtime.web.badge.dto.UserBadgeLite;
import com.ojtime.web.badge.entity.UserBadge;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

/**
 * 用户已获徽章 Mapper。
 *
 * <p>{@link #insertIgnore} 用 {@code ON CONFLICT DO NOTHING} 实现幂等授予——重复授予不会抛异常，
 * 因此可安全地在签到事务内、判题线程内调用，不会污染外层事务。</p>
 */
@Mapper
public interface UserBadgeMapper extends BaseMapper<UserBadge> {

    /** 幂等授予：已存在则不动作（不抛唯一冲突异常）。 */
    @Insert("INSERT INTO user_badge (user_id, badge_key) VALUES (#{userId}, #{badgeKey}) " +
            "ON CONFLICT (user_id, badge_key) DO NOTHING")
    int insertIgnore(@Param("userId") Long userId, @Param("badgeKey") String badgeKey);

    /** 某用户已获徽章（join 定义表，按定义 sort 排序），含佩戴标记与自定义样式。 */
    @Select("""
            SELECT b.key         AS key,
                   b.name        AS name,
                   b.description AS description,
                   b.icon        AS icon,
                   b.display     AS display,
                   b.sort        AS sort,
                   b.bg_color    AS bg_color,
                   b.text_color  AS text_color,
                   b.font_size   AS font_size,
                   b.bold        AS bold,
                   ub.displayed  AS displayed,
                   ub.awarded_at AS awarded_at
            FROM user_badge ub
            JOIN badge b ON b.key = ub.badge_key
            WHERE ub.user_id = #{userId}
            ORDER BY ub.displayed DESC, b.sort ASC, b.key ASC
            """)
    List<BadgeVO> selectUserBadges(@Param("userId") Long userId);

    /** 批量取多个用户「佩戴中」的徽章（名字旁展示，避免 N+1）。 */
    @Select("""
            <script>
            SELECT ub.user_id     AS user_id,
                   b.key         AS key,
                   b.name        AS name,
                   b.description AS description,
                   b.icon        AS icon,
                   b.display     AS display,
                   b.sort        AS sort,
                   b.bg_color    AS bg_color,
                   b.text_color  AS text_color,
                   b.font_size   AS font_size,
                   b.bold        AS bold
            FROM user_badge ub
            JOIN badge b ON b.key = ub.badge_key
            WHERE ub.displayed = true
              AND ub.user_id IN
              <foreach collection="userIds" item="id" open="(" separator="," close=")">#{id}</foreach>
            ORDER BY ub.user_id ASC, b.sort ASC
            </script>
            """)
    List<UserBadgeLite> selectDisplayedByUsers(@Param("userIds") List<Long> userIds);

    /** 清空某用户全部佩戴标记。 */
    @Update("UPDATE user_badge SET displayed = false WHERE user_id = #{userId} AND displayed = true")
    int clearDisplayed(@Param("userId") Long userId);

    /** 标记某枚徽章为佩戴中。 */
    @Update("UPDATE user_badge SET displayed = true WHERE user_id = #{userId} AND badge_key = #{badgeKey}")
    int markDisplayed(@Param("userId") Long userId, @Param("badgeKey") String badgeKey);

    /** 每枚徽章的获得人数（管理页用）。 */
    @Select("SELECT badge_key AS badge_key, count(*) AS cnt FROM user_badge GROUP BY badge_key")
    List<BadgeCountRow> countByBadge();
}
