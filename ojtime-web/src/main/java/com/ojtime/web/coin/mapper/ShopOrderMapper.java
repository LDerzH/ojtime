package com.ojtime.web.coin.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.ojtime.web.coin.entity.ShopOrder;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

/**
 * 商城订单 Mapper。
 */
public interface ShopOrderMapper extends BaseMapper<ShopOrder> {

    /**
     * 条件状态流转（原子，防并发重复处理）。
     *
     * <p>仅当当前状态等于 {@code fromStatus} 时置为 {@code toStatus}，用于发放 / 撤销发放的状态守卫：
     * 影响行数 0 表示状态已被他人改动（或订单不存在）。</p>
     *
     * @return 受影响行数（1=成功，0=状态不匹配）
     */
    @Update("UPDATE shop_order SET status = #{toStatus} WHERE id = #{id} AND status = #{fromStatus}")
    int updateStatusIf(@Param("id") Long id,
                       @Param("fromStatus") String fromStatus,
                       @Param("toStatus") String toStatus);

    /**
     * 学生提交 / 修改定制徽章内容（阶段60，原子守卫）。
     *
     * <p>仅当订单属于该用户、状态为 {@code PENDING} 且审核状态为 {@code PENDING_REVIEW} 时写入。</p>
     *
     * @return 受影响行数（1=成功，0=不满足条件）
     */
    @Update("UPDATE shop_order SET custom_style = #{customStyle} " +
            "WHERE id = #{id} AND user_id = #{userId} " +
            "  AND status = 'PENDING' AND grant_status = 'PENDING_REVIEW'")
    int updateCustomStyleIf(@Param("id") Long id,
                            @Param("userId") Long userId,
                            @Param("customStyle") String customStyle);

    /**
     * 定制徽章「审核通过」（阶段60，原子状态流转）：
     * {@code PENDING + PENDING_REVIEW} → {@code toStatus + toGrantStatus}，并记录审核人 / 审核时间。
     *
     * @return 受影响行数（1=成功，0=已被处理）
     */
    @Update("UPDATE shop_order " +
            "SET status = #{toStatus}, grant_status = #{toGrantStatus}, " +
            "    reviewed_by = #{reviewerId}, reviewed_at = now(), reject_reason = NULL " +
            "WHERE id = #{id} AND status = 'PENDING' AND grant_status = #{fromGrantStatus}")
    int approveBadgeIf(@Param("id") Long id,
                       @Param("fromGrantStatus") String fromGrantStatus,
                       @Param("toStatus") String toStatus,
                       @Param("toGrantStatus") String toGrantStatus,
                       @Param("reviewerId") Long reviewerId);

    /**
     * 定制徽章「驳回」（阶段60，原子状态流转）：
     * {@code PENDING + PENDING_REVIEW} → {@code toStatus + toGrantStatus}，并记录驳回理由 / 审核人 / 审核时间。
     *
     * @return 受影响行数（1=成功，0=已被处理）
     */
    @Update("UPDATE shop_order " +
            "SET status = #{toStatus}, grant_status = #{toGrantStatus}, reject_reason = #{reason}, " +
            "    reviewed_by = #{reviewerId}, reviewed_at = now() " +
            "WHERE id = #{id} AND status = 'PENDING' AND grant_status = #{fromGrantStatus}")
    int rejectBadgeIf(@Param("id") Long id,
                      @Param("fromGrantStatus") String fromGrantStatus,
                      @Param("toStatus") String toStatus,
                      @Param("toGrantStatus") String toGrantStatus,
                      @Param("reason") String reason,
                      @Param("reviewerId") Long reviewerId);
}
