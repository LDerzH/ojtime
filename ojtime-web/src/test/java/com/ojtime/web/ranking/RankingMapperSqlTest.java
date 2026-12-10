package com.ojtime.web.ranking;

import com.ojtime.web.ranking.mapper.RankingMapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertFalse;

/**
 * {@link RankingMapper} 班级筛选 SQL 的静态校验（无需数据库）。
 *
 * <p>两大目标：</p>
 * <ol>
 *   <li><b>班级筛选已接入</b>：三榜 SQL 均在 {@code <if test="clazzId != null">} 内加了
 *       {@code clazz_member} 半连接过滤，且方法签名带 {@code @Param("clazzId")}。</li>
 *   <li><b>无 clazzId 回归等价</b>：把动态 {@code <if>} 块去掉后，SQL 与引入该参数
 *       <b>之前</b>的原 SQL 逐字符等价（仅空白归一化），确保不传 clazzId 时行为不变。</li>
 * </ol>
 */
class RankingMapperSqlTest {

    /** 引入班级筛选 + staff 上榜过滤后（阶段206）三榜的基准 SQL（空白归一化后逐字比对）。
     * 阶段206：教师/管理员默认不上榜，仅当 show_in_ranking=true 时才显示；
     * 该过滤是永久 WHERE 条件（非动态 if 块），班级筛选才走 if 块。 */
    private static final String ORIG_AC = "SELECT u.id AS user_id, u.username AS username, u.realname AS realname, "
            + "count(DISTINCT r.problem_id) AS \"value\" FROM users u "
            + "JOIN record r ON r.user_id = u.id AND r.status = 'AC' "
            + "JOIN problem p ON p.id = r.problem_id AND p.deleted = false "
            + "WHERE ( -- 非 staff 用户始终上榜；staff 仅当 show_in_ranking=true 时上榜（阶段206） "
            + "u.id NOT IN ( SELECT DISTINCT ur.user_id FROM user_role ur "
            + "JOIN role r ON r.id = ur.role_id "
            + "WHERE jsonb_exists_any(r.permissions::jsonb, array['identity.teacher','identity.admin']) ) "
            + "OR u.show_in_ranking = true ) "
            + "GROUP BY u.id, u.username, u.realname ORDER BY \"value\" DESC, u.id ASC LIMIT #{limit}";

    private static final String ORIG_ACTIVE = "WITH first_ac AS ( SELECT r.user_id, r.problem_id, min(r.created_at) AS first_at "
            + "FROM record r JOIN problem p ON p.id = r.problem_id AND p.deleted = false WHERE r.status = 'AC' "
            + "GROUP BY r.user_id, r.problem_id ) "
            + "SELECT u.id AS user_id, u.username AS username, u.realname AS realname, count(*) AS \"value\" "
            + "FROM first_ac fa JOIN users u ON u.id = fa.user_id "
            + "WHERE fa.first_at >= now() - interval '7 days' "
            + "AND ( -- 非 staff 用户始终上榜；staff 仅当 show_in_ranking=true 时上榜（阶段206） "
            + "u.id NOT IN ( SELECT DISTINCT ur.user_id FROM user_role ur "
            + "JOIN role r ON r.id = ur.role_id "
            + "WHERE jsonb_exists_any(r.permissions::jsonb, array['identity.teacher','identity.admin']) ) "
            + "OR u.show_in_ranking = true ) "
            + "GROUP BY u.id, u.username, u.realname ORDER BY \"value\" DESC, u.id ASC LIMIT #{limit}";

    private static final String ORIG_COIN = "SELECT u.id AS user_id, u.username AS username, u.realname AS realname, "
            + "u.coin_total AS \"value\" FROM users u WHERE u.coin_total > 0 "
            + "AND ( -- 非 staff 用户始终上榜；staff 仅当 show_in_ranking=true 时上榜（阶段206） "
            + "u.id NOT IN ( SELECT DISTINCT ur.user_id FROM user_role ur "
            + "JOIN role r ON r.id = ur.role_id "
            + "WHERE jsonb_exists_any(r.permissions::jsonb, array['identity.teacher','identity.admin']) ) "
            + "OR u.show_in_ranking = true ) "
            + "ORDER BY u.coin_total DESC, u.id ASC LIMIT #{limit}";

    // ------------------------------------------------------------------
    // 反射取注解 SQL
    // ------------------------------------------------------------------

    private static String sqlOf(String method) throws Exception {
        Method m = RankingMapper.class.getMethod(method, int.class, Long.class);
        Select select = m.getAnnotation(Select.class);
        assertNotNull(select, method + " 应带 @Select");
        return String.join("\n", select.value());
    }

    private static void assertHasClazzParam(String method) throws Exception {
        Method m = RankingMapper.class.getMethod(method, int.class, Long.class);
        boolean hasClazzId = false;
        for (int i = 0; i < m.getParameterAnnotations().length; i++) {
            for (java.lang.annotation.Annotation a : m.getParameterAnnotations()[i]) {
                if (a instanceof Param p && "clazzId".equals(p.value())) {
                    hasClazzId = true;
                }
            }
        }
        assertTrue(hasClazzId, method + " 应有 @Param(\"clazzId\")");
    }

    /** 去掉 {@code <script>} 包装与动态 {@code <if>} 块，并归一化空白。 */
    private static String stripDynamic(String sql) {
        String s = sql;
        s = s.replaceAll("(?s)<script>", "").replaceAll("</script>", "");
        s = s.replaceAll("(?s)<if[^>]*>.*?</if>", " ");
        return s.replaceAll("\\s+", " ").trim();
    }

    /** 取出 {@code <if>} 块内部文本（不含标签），归一化空白。 */
    private static String ifBlockOf(String sql) {
        java.util.regex.Matcher mt =
                java.util.regex.Pattern.compile("(?s)<if[^>]*>(.*?)</if>").matcher(sql);
        assertTrue(mt.find(), "应存在 <if> 动态块");
        return mt.group(1).replaceAll("\\s+", " ").trim();
    }

    // ------------------------------------------------------------------
    // 目标1：班级筛选已接入
    // ------------------------------------------------------------------

    @Test
    void 三榜SQL均含班级筛选if块与clazz_member半连接() throws Exception {
        for (String method : new String[]{"topAc", "topActive", "topCoin"}) {
            String sql = sqlOf(method);
            assertTrue(sql.contains("<script>"), method + " 应用 <script> 包裹动态 SQL");
            assertTrue(sql.contains("<if test=\"clazzId != null\">"),
                    method + " 应以 clazzId != null 为条件");
            assertTrue(sql.contains("clazz_member"),
                    method + " 班级筛选应查 clazz_member");
            assertTrue(sql.contains("clazz_id = #{clazzId}"),
                    method + " 班级筛选应绑定 #{clazzId}");
            // 半连接：DISTINCT 子查询，避免重复成员关系放大聚合值
            String ifBlock = ifBlockOf(sql);
            assertTrue(ifBlock.contains("SELECT DISTINCT cm.user_id FROM clazz_member cm"),
                    method + " 应用 DISTINCT 子查询做半连接（防重复计数）");
            assertHasClazzParam(method);
        }
    }

    // ------------------------------------------------------------------
    // 目标2：无 clazzId 时与原 SQL 等价
    // ------------------------------------------------------------------

    @Test
    void 去掉动态块后_AC榜SQL与原逻辑逐字等价() throws Exception {
        assertEquals(ORIG_AC, stripDynamic(sqlOf("topAc")));
    }

    @Test
    void 去掉动态块后_活跃榜SQL与原逻辑逐字等价() throws Exception {
        assertEquals(ORIG_ACTIVE, stripDynamic(sqlOf("topActive")));
    }

    @Test
    void 去掉动态块后_金币榜SQL与原逻辑逐字等价() throws Exception {
        assertEquals(ORIG_COIN, stripDynamic(sqlOf("topCoin")));
    }

    @Test
    void 去掉动态块后_不再引用clazz_member() throws Exception {
        for (String method : new String[]{"topAc", "topActive", "topCoin"}) {
            assertFalse(stripDynamic(sqlOf(method)).toLowerCase().contains("clazz_member"),
                    method + " 不传 clazzId 时不应触碰 clazz_member");
        }
    }

    @Test
    void 去掉动态块后_仍含staff上榜过滤() throws Exception {
        // 阶段206：staff 上榜过滤是永久 WHERE 条件，不走 <if> 动态块
        for (String method : new String[]{"topAc", "topActive", "topCoin"}) {
            String stripped = stripDynamic(sqlOf(method));
            assertTrue(stripped.contains("show_in_ranking"),
                    method + " 应含 staff 上榜开关 show_in_ranking");
            assertTrue(stripped.contains("jsonb_exists_any"),
                    method + " 应含 staff 身份判定 jsonb_exists_any");
        }
    }

    @Test
    void 方法名一览_防漏改() {
        var names = Arrays.stream(RankingMapper.class.getDeclaredMethods())
                .map(Method::getName).collect(Collectors.toSet());
        assertTrue(names.containsAll(java.util.Set.of("topAc", "topActive", "topCoin")));
    }
}
