package com.ojtime.web.record.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.ojtime.web.record.entity.User;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

/**
 * 用户 Mapper。
 */
public interface UserMapper extends BaseMapper<User> {

    /**
     * 原子变更哇点余额。
     *
     * <p>{@code countTotal=true} 时同时累加 {@code coin_total}（“累计获得”），否则只改余额。
     * “累计获得”只统计<b>应当计入</b>的入账（首次 AC 奖励、老师/管理员主动发放）；
     * 取消订单退款、同学间赠送等<b>不计入</b>。</p>
     *
     * <p>扣减时通过 {@code coin_balance + amount >= 0} 条件防止余额被扣成负数（超兑保护）。</p>
     *
     * @return 受影响行数（1=成功，0=余额不足或用户不存在）
     */
    @Update("UPDATE users SET coin_balance = coin_balance + #{amount}, " +
            "coin_total = coin_total + CASE WHEN #{countTotal} AND #{amount} > 0 THEN #{amount} ELSE 0 END " +
            "WHERE id = #{id} AND coin_balance + #{amount} >= 0")
    int changeBalance(@Param("id") Long id, @Param("amount") long amount, @Param("countTotal") boolean countTotal);

    /**
     * 仅查「id + status」两列的轻量查询（阶段41：JWT 过滤器实时校验账号启用状态用）。
     *
     * <p>只取鉴权必需的列，减少带宽；找不到用户返回 {@code null}。</p>
     */
    @Select("SELECT id, status FROM users WHERE id = #{id}")
    User selectStatusById(@Param("id") Long id);

    /**
     * 更新最近活跃时间（「在线用户」统计改进）。由
     * {@link com.ojtime.web.auth.ActivityTracker} 节流后调用，只改一列。
     *
     * @return 受影响行数（1=成功，0=用户不存在）
     */
    @Update("UPDATE users SET last_active_at = #{now} WHERE id = #{id}")
    int touchLastActive(@Param("id") Long id, @Param("now") java.time.OffsetDateTime now);

    /**
     * 在线用户名单（按最近活跃降序，只取展示所需列）。
     *
     * <p>在线窗口由调用方传入起点，与 {@link com.ojtime.web.auth.ActivityTracker#ONLINE_WINDOW_MINUTES} 一致。</p>
     */
    @Select("SELECT id, username, realname, last_active_at FROM users " +
            "WHERE last_active_at IS NOT NULL AND last_active_at >= #{since} " +
            "ORDER BY last_active_at DESC LIMIT #{limit}")
    List<User> selectOnlineUsers(@Param("since") java.time.OffsetDateTime since,
                                 @Param("limit") int limit);

    /**
     * 现有年级取值去重列表（升序，忽略 NULL/空串）。阶段25「学生名册」筛选用。
     */
    @Select("SELECT DISTINCT grade FROM users " +
            "WHERE grade IS NOT NULL AND grade <> '' ORDER BY grade")
    List<String> distinctGrades();

    /**
     * 用户名是否已存在（注册 / 管理员单个添加共用）。
     *
     * @return 已存在的条数（0 表示可用）
     */
    @Select("SELECT count(*) FROM users WHERE username = #{username}")
    int countByUsername(@Param("username") String username);

    /**
     * 邮箱是否已被占用（<b>大小写不敏感</b>；注册 / 管理员单个添加共用）。
     *
     * @return 已占用的条数（0 表示可用）
     */
    @Select("SELECT count(*) FROM users WHERE lower(email) = lower(#{email})")
    int countByEmailIgnoreCase(@Param("email") String email);

    /**
     * 批量导入用：插入用户，用户名冲突则忽略（幂等）。
     *
     * <p>固定 {@code hash_type='bcrypt'}、{@code password_salt=NULL}、{@code status=0}；
     * {@code created_at} 走库默认 {@code now()}。</p>
     *
     * @return 受影响行数（1=新增，0=已存在被忽略）
     */
    @Insert("INSERT INTO users(username, password_hash, hash_type, password_salt, email, realname, " +
            "grade, permission, status, is_owner, is_system) " +
            "VALUES (#{username}, #{passwordHash}, 'bcrypt', NULL, #{email}, #{realname}, " +
            "#{grade}, #{permission}, 0, #{isOwner}, #{isSystem}) " +
            "ON CONFLICT (username) DO NOTHING")
    int insertIgnore(@Param("username") String username,
                     @Param("passwordHash") String passwordHash,
                     @Param("email") String email,
                     @Param("realname") String realname,
                     @Param("grade") String grade,
                     @Param("permission") int permission,
                     @Param("isOwner") boolean isOwner,
                     @Param("isSystem") boolean isSystem);
}
