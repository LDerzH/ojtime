package com.ojtime.web.coin;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.ojtime.web.audit.Audit;
import com.ojtime.web.audit.AuditContext;
import com.ojtime.web.auth.AuthUtils;
import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.auth.perm.PermissionService;
import com.ojtime.web.auth.perm.RolePermissions;
import com.ojtime.web.clazz.TeachingScope;
import com.ojtime.web.clazz.entity.Clazz;
import com.ojtime.web.clazz.mapper.ClazzMapper;
import com.ojtime.web.coin.mapper.ShopGoodsMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

@Service
public class ShopClassCatalog {
    private final JdbcTemplate jdbc;
    private final TeachingScope scope;
    private final ClazzMapper classes;
    private final ShopGoodsMapper goods;

    private final com.ojtime.web.clazz.CampusScope campusScope;

    public ShopClassCatalog(JdbcTemplate jdbc, TeachingScope scope, ClazzMapper classes, ShopGoodsMapper goods,
                            com.ojtime.web.clazz.CampusScope campusScope) {
        this.campusScope = campusScope;
        this.jdbc = jdbc;
        this.scope = scope;
        this.classes = classes;
        this.goods = goods;
    }

    public record ClassOption(long id, String name) {}
    public record Selection(boolean restricted, List<Long> goodsIds) {}

    public List<ClassOption> classOptions() {
        CurrentUser teacher = PermissionService.require(PermKeys.COIN_MANAGE);
        LambdaQueryWrapper<Clazz> query = new LambdaQueryWrapper<Clazz>().eq(Clazz::getDeleted, false);
        // 多校区改造 R6c：clazz.edit.any 只在本校区生效；跨校区需 clazz.edit.school
        boolean any = PermissionService.has(teacher, PermKeys.CLAZZ_EDIT_ANY);
        if (any && !campusScope.canCross(teacher, PermKeys.CLAZZ_EDIT_SCHOOL)) {
            Long own = campusScope.campusIdOf(teacher);
            if (own == null) return List.of();
            query.eq(Clazz::getCampusId, own);
        } else if (!any) {
            Set<Long> ids = scope.classes(teacher);
            if (ids.isEmpty()) return List.of();
            query.in(Clazz::getId, ids);
        }
        return classes.selectList(query.last(ClazzMapper.DISPLAY_ORDER)).stream()
                .map(clazz -> new ClassOption(clazz.getId(), clazz.getName())).toList();
    }

    public Selection selection(long clazzId) {
        requireClass(clazzId);
        return readSelection(clazzId);
    }

    @Audit(action = "shop.class-catalog.update", targetType = "clazz", idArg = 0)
    @Transactional
    public Selection save(long clazzId, Selection selection) {
        requireClass(clazzId);
        if (selection == null) throw new IllegalArgumentException("请选择商品展示方式");
        if (selection.restricted() && (selection.goodsIds() == null
                || selection.goodsIds().stream().anyMatch(id -> id == null || id <= 0))) {
            throw new IllegalArgumentException("商品编号无效");
        }
        List<Long> ids = selection.restricted() ? selection.goodsIds().stream().distinct().sorted().toList() : List.of();
        if (!ids.isEmpty() && goods.selectBatchIds(ids).size() != ids.size()) {
            throw new IllegalArgumentException("部分商品已不存在，请刷新商品列表");
        }
        AuditContext.before(readSelection(clazzId));
        if (selection.restricted()) {
            String values = ids.stream().map(Objects::toString).collect(Collectors.joining(","));
            jdbc.update("""
                    INSERT INTO shop_clazz_catalog(clazz_id, goods_ids)
                    VALUES (?, string_to_array(?, ',')::bigint[])
                    ON CONFLICT (clazz_id) DO UPDATE SET goods_ids = excluded.goods_ids, updated_at = now()
                    """, clazzId, values);
        } else {
            jdbc.update("DELETE FROM shop_clazz_catalog WHERE clazz_id = ?", clazzId);
        }
        return new Selection(selection.restricted(), ids);
    }

    /** 跨班学生取已配置且启用商城的教学班允许兑换范围的交集。 */
    public Optional<Set<Long>> allowedGoods(Long userId) {
        if (userId == null) return Optional.empty();
        CurrentUser viewer = AuthUtils.currentUser();
        if (viewer != null && viewer.id().equals(userId) && RolePermissions.canSeeRealname(viewer.permissions())) {
            return Optional.empty();
        }
        List<Set<Long>> configurations = jdbc.query("""
                SELECT p.goods_ids
                FROM clazz_member m JOIN clazz c ON c.id = m.clazz_id AND NOT c.deleted
                JOIN shop_clazz_catalog p ON p.clazz_id = m.clazz_id
                LEFT JOIN clazz_feature f ON f.clazz_id = m.clazz_id AND f.feature = 'shop'
                WHERE m.user_id = ? AND coalesce(f.enabled, true)
                """, (rs, row) -> new HashSet<>(Arrays.asList((Long[]) rs.getArray(1).getArray())), userId);
        if (configurations.isEmpty()) return Optional.empty();
        Set<Long> allowed = configurations.getFirst();
        configurations.stream().skip(1).forEach(allowed::retainAll);
        return Optional.of(Set.copyOf(allowed));
    }

    private Selection readSelection(long clazzId) {
        return jdbc.query("""
                SELECT goods_ids FROM shop_clazz_catalog WHERE clazz_id = ?
                """, (rs, row) -> new Selection(true, List.of((Long[]) rs.getArray(1).getArray())), clazzId)
                .stream().findFirst().orElseGet(() -> new Selection(false, List.of()));
    }

    private void requireClass(long clazzId) {
        CurrentUser teacher = PermissionService.require(PermKeys.COIN_MANAGE);
        Clazz pre = classes.selectById(clazzId);
        boolean any = PermissionService.has(teacher, PermKeys.CLAZZ_EDIT_ANY)
                && (pre == null || campusScope.withinCampus(teacher, pre.getCampusId(), PermKeys.CLAZZ_EDIT_SCHOOL));
        if (!any && !scope.classes(teacher).contains(clazzId)) {
            throw new AccessDeniedException("只能设置本人负责教学班的商品");
        }
        Clazz clazz = classes.selectById(clazzId);
        if (clazz == null || Boolean.TRUE.equals(clazz.getDeleted())) {
            throw new IllegalArgumentException("教学班不存在");
        }
    }
}
