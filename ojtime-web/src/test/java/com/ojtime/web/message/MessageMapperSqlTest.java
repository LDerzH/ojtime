package com.ojtime.web.message;

import com.ojtime.web.message.mapper.MessageMapper;
import org.apache.ibatis.annotations.Select;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * MessageMapper 管理端 SQL 静态校验（阶段99 修复）。
 *
 * <p>背景：PostgreSQL 对形如 {@code WHERE (? IS NULL OR col = ?)} 的参数无法推断类型，
 * 运行期报 {@code could not determine data type of parameter $1}（500）。修复方式是对
 * {@code #{userId}} / {@code #{includeDeleted}} 显式 {@code CAST}。</p>
 *
 * <p>单测环境无数据库、mapper 为接口注解 SQL 无法真跑（项目其余测试均为 Mockito mock），
 * 故此处读取 {@code @Select} 注解文本做静态断言：含 {@code CAST(...)} 且不含裸露的
 * {@code #{userId} IS NULL} / {@code #{includeDeleted})}，防止回归。</p>
 */
class MessageMapperSqlTest {

    private static String sqlOf(String method, Class<?>... params) throws Exception {
        Method m = MessageMapper.class.getMethod(method, params);
        Select select = m.getAnnotation(Select.class);
        assertNotNull(select, method + " 应带 @Select");
        return String.join("\n", select.value());
    }

    @Test
    void countAllThreads_无userId时参数已CAST_不再裸IS_NULL() throws Exception {
        String sql = sqlOf("countAllThreads", Long.class);
        assertTrue(sql.contains("CAST(#{userId} AS bigint)"), "countAllThreads 的 userId 必须 CAST");
        assertFalse(sql.contains("#{userId} IS NULL"), "countAllThreads 不应出现裸 #{userId} IS NULL");
    }

    @Test
    void selectAllThreads_无userId时参数已CAST_不再裸IS_NULL() throws Exception {
        String sql = sqlOf("selectAllThreads", Long.class, long.class, long.class);
        assertTrue(sql.contains("CAST(#{userId} AS bigint)"), "selectAllThreads 的 userId 必须 CAST");
        assertFalse(sql.contains("#{userId} IS NULL"), "selectAllThreads 不应出现裸 #{userId} IS NULL");
    }

    @Test
    void selectPairMessages_includeDeleted已CAST() throws Exception {
        String sql = sqlOf("selectPairMessages", Long.class, Long.class, boolean.class, long.class, long.class);
        assertTrue(sql.contains("CAST(#{includeDeleted} AS boolean)"), "includeDeleted 必须 CAST");
        assertFalse(sql.contains("#{includeDeleted})"), "不应出现裸 #{includeDeleted})");
    }

    @Test
    void countPairMessages_includeDeleted已CAST() throws Exception {
        String sql = sqlOf("countPairMessages", Long.class, Long.class, boolean.class);
        assertTrue(sql.contains("CAST(#{includeDeleted} AS boolean)"), "includeDeleted 必须 CAST");
        assertFalse(sql.contains("#{includeDeleted})"), "不应出现裸 #{includeDeleted})");
    }
}
