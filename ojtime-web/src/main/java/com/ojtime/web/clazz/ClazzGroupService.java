package com.ojtime.web.clazz;

import com.ojtime.web.clazz.mapper.ClazzMapper;

import com.ojtime.web.audit.Audit;
import com.ojtime.web.auth.AuthUtils;
import com.ojtime.web.role.UserRoleService;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

@Service
public class ClazzGroupService {

    public record Group(Long id, String name) {}
    public record Membership(Long userId, Long groupId, boolean leader) {}
    public record Student(Long userId, String username, String realname, boolean inGroup, boolean leader) {}
    public record LedGroup(Long clazzId, String clazzName, Long id, String name, List<Student> students) {}
    public record Groups(List<Group> groups, List<Membership> memberships) {}

    private final ClazzService clazzService;
    private final UserRoleService userRoleService;
    private final JdbcTemplate jdbc;

    public ClazzGroupService(ClazzService clazzService, UserRoleService userRoleService, JdbcTemplate jdbc) {
        this.clazzService = clazzService;
        this.userRoleService = userRoleService;
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Groups list(Long clazzId) {
        clazzService.requireMemberManager(clazzId);
        return readGroups(clazzId);
    }

    @Audit(action = "clazz.group.save", targetType = "clazz", idArg = 0)
    @Transactional
    public Groups save(Long clazzId, Long groupId, String rawName) {
        lockClass(clazzId);
        String name = rawName == null ? "" : rawName.strip();
        if (name.isEmpty() || name.codePointCount(0, name.length()) > 40) {
            throw new IllegalArgumentException("小组名称须为 1–40 个字符");
        }
        for (Group group : readGroupNames(clazzId)) {
            if (!group.id().equals(groupId) && group.name().equalsIgnoreCase(name)) {
                throw new IllegalArgumentException("该班已存在同名小组");
            }
        }
        if (groupId == null) {
            jdbc.update("INSERT INTO clazz_group (clazz_id, name) VALUES (?, ?)", clazzId, name);
        } else if (jdbc.update("UPDATE clazz_group SET name = ? WHERE clazz_id = ? AND id = ?",
                name, clazzId, groupId) == 0) {
            throw new IllegalArgumentException("小组不存在");
        }
        return readGroups(clazzId);
    }

    @Audit(action = "clazz.group.delete", targetType = "clazz", idArg = 0)
    @Transactional
    public Groups delete(Long clazzId, Long groupId) {
        lockClass(clazzId);
        jdbc.update("DELETE FROM clazz_group WHERE clazz_id = ? AND id = ?", clazzId, groupId);
        return readGroups(clazzId);
    }

    @Audit(action = "clazz.group.assign", targetType = "clazz", idArg = 0)
    @Transactional
    public Groups assign(Long clazzId, Long groupId, List<Long> userIds) {
        lockClass(clazzId);
        if (userIds == null || userIds.isEmpty() || userIds.stream().anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException("请选择要调整分组的学生");
        }
        if (groupId != null && readGroupNames(clazzId).stream().noneMatch(group -> group.id().equals(groupId))) {
            throw new IllegalArgumentException("小组不存在");
        }

        var staff = userRoleService.staffUserIds();
        var selected = new HashSet<>(userIds);
        var members = jdbc.queryForList(
                "SELECT user_id FROM clazz_member WHERE clazz_id = ? FOR UPDATE", Long.class, clazzId);
        if (!new HashSet<>(members).containsAll(selected) || selected.stream().anyMatch(staff::contains)) {
            throw new IllegalArgumentException("只能调整本班学生的分组");
        }

        if (groupId == null) {
            jdbc.batchUpdate("DELETE FROM clazz_group_member WHERE clazz_id = ? AND user_id = ?",
                    selected.stream().map(userId -> new Object[]{clazzId, userId}).toList());
        } else {
            jdbc.batchUpdate("""
                    INSERT INTO clazz_group_member (clazz_id, user_id, group_id) VALUES (?, ?, ?)
                    ON CONFLICT (clazz_id, user_id) DO UPDATE
                    SET group_id = EXCLUDED.group_id, leader = FALSE
                    WHERE clazz_group_member.group_id <> EXCLUDED.group_id
                    """, selected.stream().map(userId -> new Object[]{clazzId, userId, groupId}).toList());
        }
        return readGroups(clazzId);
    }

    @Audit(action = "clazz.group.leader", targetType = "clazz", idArg = 0)
    @Transactional
    public Groups setLeader(Long clazzId, Long groupId, Long userId) {
        lockClass(clazzId);
        if (readGroupNames(clazzId).stream().noneMatch(group -> group.id().equals(groupId))) {
            throw new IllegalArgumentException("小组不存在");
        }
        jdbc.update("UPDATE clazz_group_member SET leader = FALSE WHERE clazz_id = ? AND group_id = ? AND leader",
                clazzId, groupId);
        if (userId != null && (userRoleService.staffUserIds().contains(userId) || jdbc.update("""
                UPDATE clazz_group_member SET leader = TRUE
                WHERE clazz_id = ? AND group_id = ? AND user_id = ?
                """, clazzId, groupId, userId) != 1)) {
            throw new IllegalArgumentException("组长必须是本组学生");
        }
        return readGroups(clazzId);
    }

    private static final String LED_GROUPS_FROM = """
                FROM clazz_group_member m
                JOIN clazz_group g ON g.clazz_id = m.clazz_id AND g.id = m.group_id
                JOIN clazz ON clazz.id = m.clazz_id
                WHERE m.user_id = ? AND m.leader AND NOT clazz.deleted
            """;

    @Transactional(readOnly = true)
    public boolean leadsAnyGroup() {
        long userId = AuthUtils.requireUser().id();
        boolean leads = Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT EXISTS (SELECT 1 " + LED_GROUPS_FROM + ")", Boolean.class, userId));
        return leads && !userRoleService.staffUserIds().contains(userId);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public List<LedGroup> myGroups() {
        Long userId = AuthUtils.requireUser().id();
        if (userRoleService.staffUserIds().contains(userId)) {
            return List.of();
        }
        return jdbc.query("""
                SELECT clazz.id AS clazz_id, clazz.name AS clazz_name, g.id AS group_id, g.name AS group_name
                """ + LED_GROUPS_FROM + ClazzMapper.DISPLAY_ORDER + ", g.id", (rs, row) -> new LedGroup(rs.getLong("clazz_id"), rs.getString("clazz_name"),
                rs.getLong("group_id"), rs.getString("group_name"), List.of()), userId)
                .stream().map(this::ledGroup).toList();
    }

    @Audit(action = "clazz.group.leader.members", targetType = "clazz", idArg = 0)
    @Transactional
    public LedGroup changeLedGroup(Long clazzId, Long groupId, Long memberId, boolean add) {
        Long actorId = AuthUtils.requireUser().id();
        if (jdbc.queryForList("SELECT id FROM clazz WHERE id = ? AND NOT deleted FOR NO KEY UPDATE",
                Long.class, clazzId).isEmpty() || jdbc.queryForList("""
                SELECT user_id FROM clazz_member WHERE clazz_id = ? AND user_id = ? FOR UPDATE
                """, Long.class, clazzId, actorId).isEmpty()) {
            throw new AccessDeniedException("只能管理自己的小组");
        }
        LedGroup group = myGroups().stream()
                .filter(item -> item.clazzId().equals(clazzId) && item.id().equals(groupId))
                .findFirst().orElseThrow(() -> new AccessDeniedException("只能管理自己的小组"));
        Student member = group.students().stream().filter(item -> item.userId().equals(memberId))
                .findFirst().orElseThrow(() -> new IllegalArgumentException("只能调整本组或本班未分组的学生"));
        if (member.leader()) {
            throw new IllegalArgumentException("组长由班级管理员调整");
        }
        if (add && !member.inGroup()) {
            if (jdbc.queryForList("SELECT user_id FROM clazz_member WHERE clazz_id = ? AND user_id = ? FOR UPDATE",
                    Long.class, clazzId, memberId).isEmpty()) {
                throw new IllegalArgumentException("该学生已离开教学班");
            }
            jdbc.update("""
                    INSERT INTO clazz_group_member (clazz_id, user_id, group_id) VALUES (?, ?, ?)
                    ON CONFLICT (clazz_id, user_id) DO NOTHING
                    """, clazzId, memberId, groupId);
        } else if (!add && member.inGroup()) {
            jdbc.update("""
                    DELETE FROM clazz_group_member WHERE clazz_id = ? AND group_id = ? AND user_id = ? AND NOT leader
                    """, clazzId, groupId, memberId);
        }
        return ledGroup(group);
    }

    /** Contest and homework rankings only: leaders may see names of their teaching-class peers. */
    public Set<Long> rankingRealnamePeers(Long leaderId) {
        return new HashSet<>(jdbc.queryForList("""
                SELECT DISTINCT peer.user_id
                FROM clazz_group_member leader
                JOIN clazz c ON c.id = leader.clazz_id AND NOT c.deleted
                JOIN clazz_member peer ON peer.clazz_id = leader.clazz_id
                WHERE leader.user_id = ? AND leader.leader
                """, Long.class, leaderId));
    }

    public record RankingGroup(Long clazzId, Group group, Long userId) {}

    public List<RankingGroup> rankingGroups(Set<Long> clazzIds) {
        if (clazzIds.isEmpty()) {
            return List.of();
        }
        return new NamedParameterJdbcTemplate(jdbc).query("""
                SELECT g.clazz_id, g.id, g.name, m.user_id
                FROM clazz_group g
                JOIN clazz c ON c.id = g.clazz_id AND NOT c.deleted
                LEFT JOIN clazz_group_member m ON m.clazz_id = g.clazz_id AND m.group_id = g.id
                WHERE g.clazz_id IN (:clazzIds)
                ORDER BY g.id
                """, Map.of("clazzIds", clazzIds), (rs, row) -> new RankingGroup(
                rs.getLong("clazz_id"), new Group(rs.getLong("id"), rs.getString("name")),
                rs.getObject("user_id", Long.class)));
    }

    private LedGroup ledGroup(LedGroup group) {
        var staff = userRoleService.staffUserIds();
        List<Student> students = jdbc.query("""
                SELECT u.id, u.username, u.realname, m.group_id IS NOT NULL AS in_group, COALESCE(m.leader, FALSE) AS leader
                FROM clazz_member cm
                JOIN users u ON u.id = cm.user_id
                LEFT JOIN clazz_group_member m ON m.clazz_id = cm.clazz_id AND m.user_id = cm.user_id
                WHERE cm.clazz_id = ? AND (m.group_id IS NULL OR m.group_id = ?)
                ORDER BY u.username, u.id
                """, (rs, row) -> new Student(rs.getLong("id"), rs.getString("username"), rs.getString("realname"),
                rs.getBoolean("in_group"), rs.getBoolean("leader")), group.clazzId(), group.id())
                .stream().filter(student -> !staff.contains(student.userId())).toList();
        return new LedGroup(group.clazzId(), group.clazzName(), group.id(), group.name(), students);
    }

    private void lockClass(Long clazzId) {
        clazzService.requireMemberManager(clazzId);
        jdbc.queryForObject("SELECT id FROM clazz WHERE id = ? FOR NO KEY UPDATE", Long.class, clazzId);
        clazzService.requireMemberManager(clazzId);
    }

    private List<Group> readGroupNames(Long clazzId) {
        return jdbc.query("SELECT id, name FROM clazz_group WHERE clazz_id = ? ORDER BY id",
                (rs, row) -> new Group(rs.getLong("id"), rs.getString("name")), clazzId);
    }

    private Groups readGroups(Long clazzId) {
        return new Groups(readGroupNames(clazzId), jdbc.query(
                "SELECT user_id, group_id, leader FROM clazz_group_member WHERE clazz_id = ? ORDER BY user_id",
                (rs, row) -> new Membership(rs.getLong("user_id"), rs.getLong("group_id"), rs.getBoolean("leader")), clazzId));
    }
}
