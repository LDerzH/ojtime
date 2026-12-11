import com.baomidou.mybatisplus.annotation.DbType;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.PaginationInnerInterceptor;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.spring.MybatisSqlSessionFactoryBean;
import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.clazz.ClazzGroupService;
import com.ojtime.web.clazz.ClazzService;
import com.ojtime.web.clazz.entity.Clazz;
import com.ojtime.web.clazz.mapper.ClazzMapper;
import org.mybatis.spring.SqlSessionTemplate;
import com.ojtime.web.role.UserRoleService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.support.TransactionTemplate;
import java.util.List;
import java.util.Set;
import static org.mockito.Mockito.*;

class GroupSmoke {
    static void user(long id) {
        SecurityContextHolder.getContext().setAuthentication(
            new UsernamePasswordAuthenticationToken(new CurrentUser(id, "test", 0, 0, Set.of()), null, List.of()));
    }
    static void check(boolean value) {
        if (!value) throw new AssertionError();
    }
    static void fails(Class<? extends RuntimeException> type, Runnable action) {
        try { action.run(); }
        catch (RuntimeException error) {
            if (type.isInstance(error)) return;
            throw error;
        }
        throw new AssertionError("Expected " + type.getSimpleName());
    }
    public static void main(String[] args) throws Exception {
        var source = new DriverManagerDataSource("jdbc:postgresql://127.0.0.1:" + System.getenv("PGPORT") + "/ojtime_ranking_groups",
            System.getProperty("user.name"), "");
        var jdbc = new JdbcTemplate(source);
        var mapperFactory = new MybatisSqlSessionFactoryBean();
        mapperFactory.setDataSource(source);
        var config = new MybatisConfiguration();
        config.addMapper(ClazzMapper.class);
        mapperFactory.setConfiguration(config);
        var interceptor = new MybatisPlusInterceptor();
        interceptor.addInnerInterceptor(new PaginationInnerInterceptor(DbType.POSTGRE_SQL));
        mapperFactory.setPlugins(interceptor);
        var clazzMapper = new SqlSessionTemplate(mapperFactory.getObject()).getMapper(ClazzMapper.class);
        var sortedPage = clazzMapper.selectPage(new Page<>(1, 3), new LambdaQueryWrapper<Clazz>()
                .eq(Clazz::getDeleted, false).last(ClazzMapper.DISPLAY_ORDER));
        check(sortedPage.getTotal() == 5);
        check(sortedPage.getRecords().stream().map(Clazz::getId).toList().equals(List.of(20L, 30L, 40L)));
        check(clazzMapper.selectInDisplayOrder(Set.of(50L, 40L, 20L, 10L)).stream()
                .map(Clazz::getId).toList().equals(List.of(20L, 40L, 10L, 50L)));
        var tx = new TransactionTemplate(new DataSourceTransactionManager(source));
        var roles = mock(UserRoleService.class);
        when(roles.staffUserIds()).thenReturn(Set.of(6L));
        var service = new ClazzGroupService(mock(ClazzService.class), roles, jdbc);
        long a = tx.execute(status -> service.save(10L, null, "Alpha").groups().getFirst().id());
        long b = tx.execute(status -> service.save(10L, null, "Beta").groups().getLast().id());
        tx.execute(status -> service.assign(10L, a, List.of(1L, 2L)));
        tx.execute(status -> service.assign(10L, b, List.of(3L)));
        tx.execute(status -> service.setLeader(10L, a, 1L));
        long empty = tx.execute(status -> service.save(10L, null, "Empty").groups().getLast().id());
        tx.execute(status -> service.save(20L, null, "Other class"));
        var rankingGroups = service.rankingGroups(Set.of(10L));
        check(rankingGroups.stream().allMatch(row -> row.clazzId().equals(10L)));
        check(rankingGroups.stream().anyMatch(row -> row.group().id().equals(empty) && row.userId() == null));
        check(rankingGroups.stream().anyMatch(row -> row.group().id().equals(a) && row.userId().equals(2L)));
        check(rankingGroups.stream().anyMatch(row -> row.group().id().equals(b) && row.userId().equals(3L)));
        check(service.rankingGroups(Set.of()).isEmpty());
        fails(IllegalArgumentException.class, () -> tx.execute(status -> service.setLeader(10L, a, 3L)));
        check(service.rankingRealnamePeers(1L).equals(Set.of(1L, 2L, 3L, 4L, 6L)));
        check(service.rankingRealnamePeers(2L).isEmpty());
        user(2);
        check(!service.leadsAnyGroup());
        check(service.myGroups().isEmpty());
        fails(AccessDeniedException.class, () -> tx.execute(status -> service.changeLedGroup(10L, a, 4L, true)));
        user(1);
        check(service.leadsAnyGroup());
        check(service.myGroups().getFirst().students().stream().map(ClazzGroupService.Student::userId)
            .collect(java.util.stream.Collectors.toSet()).equals(Set.of(1L, 2L, 4L)));
        check(service.myGroups().getFirst().students().stream()
            .anyMatch(student -> student.userId().equals(4L) && student.realname().equals("Name 4")));
        for (long id : List.of(1L, 3L, 5L, 6L)) {
            fails(IllegalArgumentException.class, () -> tx.execute(status -> service.changeLedGroup(10L, a, id, false)));
        }
        fails(AccessDeniedException.class, () -> tx.execute(status -> service.changeLedGroup(10L, b, 4L, true)));
        tx.execute(status -> service.changeLedGroup(10L, a, 4L, true));
        tx.execute(status -> service.changeLedGroup(10L, a, 2L, false));
        check(jdbc.queryForObject("SELECT count(*) FROM clazz_group_member WHERE group_id = ?", Long.class, a) == 2);
        jdbc.update("DELETE FROM clazz_member WHERE clazz_id = 10 AND user_id = 4");
        check(jdbc.queryForObject("SELECT count(*) FROM clazz_group_member WHERE group_id = ?", Long.class, a) == 1);
        tx.execute(status -> service.assign(10L, b, List.of(1L)));
        check(!service.leadsAnyGroup());
        check(service.myGroups().isEmpty());
        check(service.rankingRealnamePeers(1L).isEmpty());
        tx.execute(status -> service.delete(10L, b));
        check(jdbc.queryForObject("SELECT count(*) FROM clazz_group_member", Long.class) == 0);
        check(jdbc.queryForObject("SELECT count(*) FROM clazz_member WHERE clazz_id = 10", Long.class) == 4);
        System.out.println("Class grade ordering, pagination, and group permissions verified");
    }
}
