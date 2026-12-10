package com.ojtime.web.ai.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.ojtime.web.ai.entity.AiCreditBalance;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

/**
 * AI 额度池 Mapper。
 */
public interface AiCreditBalanceMapper extends BaseMapper<AiCreditBalance> {

    /** 原子扣减（仅在余额足够时扣，返回受影响行数）。 */
    @Update("UPDATE ai_credit_balance SET remaining = remaining - #{n}, updated_at = now() "
            + "WHERE user_id = #{userId} AND remaining >= #{n}")
    int deductIfEnough(@Param("userId") Long userId, @Param("n") int n);

    /** upsert 增加额度（不改变已有用户行，仅 +n）。 */
    @Insert("INSERT INTO ai_credit_balance(user_id, remaining, updated_at) VALUES (#{userId}, #{n}, now()) "
            + "ON CONFLICT (user_id) DO UPDATE SET remaining = ai_credit_balance.remaining + #{n}, updated_at = now()")
    int addCredit(@Param("userId") Long userId, @Param("n") int n);

    @Select("SELECT COALESCE(remaining, 0) FROM ai_credit_balance WHERE user_id = #{userId}")
    Integer selectRemaining(@Param("userId") Long userId);
}
