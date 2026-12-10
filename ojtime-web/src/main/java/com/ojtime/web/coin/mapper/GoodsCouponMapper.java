package com.ojtime.web.coin.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.ojtime.web.coin.entity.GoodsCoupon;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

/**
 * 商品兑换券 Mapper。
 */
public interface GoodsCouponMapper extends BaseMapper<GoodsCoupon> {

    /**
     * 原子认领一张可用券（未使用、未过期）。
     *
     * <p>取满足条件中 id 最小的一张。认领后 {@code used_order_id} 先置 -1，
     * 待订单插入拿到真实 id 后再调 {@link #bindOrder} 回写。</p>
     *
     * @return 受影响行数（1=认领成功，0=无可用券）
     */
    @Update("""
            UPDATE goods_coupon SET used = TRUE, used_order_id = -1, used_at = NOW()
            WHERE id = (
                SELECT id FROM goods_coupon
                WHERE user_id = #{userId} AND goods_id = #{goodsId}
                  AND used = FALSE
                  AND (expires_at IS NULL OR expires_at > NOW())
                ORDER BY id
                LIMIT 1
            ) AND used = FALSE
            """)
    int claimOne(@Param("userId") Long userId,
                 @Param("goodsId") Long goodsId);

    /**
     * 订单插入后回写券的 {@code used_order_id}（用于取消订单时归还）。
     *
     * @return 受影响行数
     */
    @Update("""
            UPDATE goods_coupon SET used_order_id = #{orderId}
            WHERE user_id = #{userId} AND goods_id = #{goodsId}
              AND used = TRUE AND used_order_id = -1
            """)
    int bindOrder(@Param("userId") Long userId,
                  @Param("goodsId") Long goodsId,
                  @Param("orderId") Long orderId);

    /**
     * 归还券（订单取消时）。
     *
     * @return 受影响行数（1=归还成功，0=该单未用券）
     */
    @Update("""
            UPDATE goods_coupon SET used = FALSE, used_order_id = NULL, used_at = NULL
            WHERE used_order_id = #{orderId} AND used = TRUE
            """)
    int releaseByOrder(@Param("orderId") Long orderId);

    /** 统计该用户对该商品当前可用券数量。 */
    @Select("""
            SELECT COUNT(*) FROM goods_coupon
            WHERE user_id = #{userId} AND goods_id = #{goodsId}
              AND used = FALSE
              AND (expires_at IS NULL OR expires_at > NOW())
            """)
    long countUsable(@Param("userId") Long userId, @Param("goodsId") Long goodsId);
}
