package com.ojtime.web.coin.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.ojtime.web.coin.entity.ShopGoods;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

/**
 * 商城商品 Mapper。
 */
public interface ShopGoodsMapper extends BaseMapper<ShopGoods> {

    /**
     * 原子扣减库存（仅限有限库存商品）。
     *
     * @return 受影响行数（1=扣减成功，0=库存不足）
     */
    @Update("UPDATE shop_goods SET stock = stock - #{quantity} WHERE id = #{id} AND stock >= #{quantity}")
    int decrementStock(@Param("id") Long id, @Param("quantity") int quantity);

    /**
     * 原子回补库存（取消订单时恢复，仅限有限库存商品）。
     *
     * @return 受影响行数（1=成功，0=商品不存在）
     */
    @Update("UPDATE shop_goods SET stock = stock + #{quantity} WHERE id = #{id}")
    int incrementStock(@Param("id") Long id, @Param("quantity") int quantity);
}
