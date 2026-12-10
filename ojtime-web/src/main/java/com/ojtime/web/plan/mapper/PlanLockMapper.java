package com.ojtime.web.plan.mapper;

import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/**
 * 学习规划学生级串行锁（方案 §4.4）。
 *
 * <p>PostgreSQL 事务级咨询锁：随事务提交/回滚自动释放，无需清理；同连接同锁可重入。
 * 判题 worker 线程与 HTTP 请求线程不在同一调用链，JVM 锁无法覆盖事务边界，故用本锁。
 * B1 仅提供挂载点，B4 推题引擎 / B5 评测回调开始实际调用。</p>
 */
public interface PlanLockMapper {

    /** 学习规划模块咨询锁固定 key（模块唯一，避免与其它 pg_advisory_lock 用法碰撞）。 */
    long PLAN_LOCK_KEY = 710111L;

    /**
     * 获取学生级事务咨询锁（阻塞到获得为止；锁在事务结束自动释放）。
     *
     * @param key       固定模块 key（{@link #PLAN_LOCK_KEY}）
     * @param studentId 学生 id
     */
    // PG 双参咨询锁签名为 (integer, integer)，两个参数都必须显式 cast
    // （传 long/Long 会报 function pg_advisory_xact_lock(bigint, ...) does not exist）；
    // PLAN_LOCK_KEY(710111) 与 users.id 均在 int 范围内。
    // 两个坑：
    //  1) 直接 SELECT pg_advisory_xact_lock(...) 返回 void 列，MyBatis 报
    //     「No constructor found in void」→ 外包一层 SELECT 1 FROM，结果列变 integer；
    //  2) DO $$ ... $$ 块不支持 JDBC ? 参数绑定（column index out of range），不能用。
    // 锁在事务提交/回滚时由 PG 自动释放。
    @Select("SELECT 1 FROM pg_advisory_xact_lock(#{key}::int, #{studentId}::int)")
    Integer lockStudent(@Param("key") long key, @Param("studentId") Long studentId);
}
