package com.ojtime.web.award;

import com.ojtime.web.audit.Audit;
import com.ojtime.web.audit.AuditContext;
import com.ojtime.web.auth.AuthUtils;
import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.auth.perm.PermissionService;
import com.ojtime.web.campus.CampusOierSchoolsChangedEvent;
import com.ojtime.web.campus.CampusService;
import com.ojtime.web.common.ResourceNotFoundException;
import com.ojtime.web.clazz.CampusScope;
import com.ojtime.web.realname.RealnameStatus;
import com.ojtime.web.setting.SystemSettingService;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.URI;
import java.math.BigDecimal;
import java.time.Year;
import java.time.ZoneId;
import java.util.List;
import java.util.Set;

@Service
public class ContestAwardService {
    private static final Set<String> COMPETITIONS = Set.of("CSP-J", "CSP-S", "NOIP", "NOI");
    private static final Set<String> STATUSES = Set.of("pending", "approved", "rejected", "revoked");
    private static final int PAGE_SIZE = 20;
    private static final String COLUMNS = """
            a.id, a.user_id, a.applicant_name, a.competition, a.award_year, a.score, a.certificate_number, a.prize,
            a.proof_url, a.proof_kind, a.status, a.displayed, a.score_displayed, a.review_reason
            """;
    private static final RowMapper<Application> APPLICATION = (rs, row) -> new Application(
            rs.getLong("id"), rs.getLong("user_id"), rs.getString("applicant_name"),
            rs.getString("competition"), rs.getInt("award_year"), rs.getBigDecimal("score"),
            rs.getString("certificate_number"), rs.getString("prize"), rs.getString("proof_url"), rs.getString("proof_kind"),
            rs.getString("status"), rs.getBoolean("displayed"), rs.getBoolean("score_displayed"), rs.getString("review_reason"));

    private final JdbcTemplate jdbc;
    private final SystemSettingService settings;

    private final ApplicationEventPublisher events;
    private final OierAwardLookup lookup;
    private final CampusScope campusScope;

    public ContestAwardService(JdbcTemplate jdbc, SystemSettingService settings,
                               ApplicationEventPublisher events, OierAwardLookup lookup, CampusScope campusScope) {
        this.jdbc = jdbc;
        this.settings = settings;
        this.events = events;
        this.lookup = lookup;
        this.campusScope = campusScope;
    }

    public List<PublicAward> publicAwards(long userId) {
        if (!enabled()) return List.of();
        return jdbc.query("""
                SELECT a.id, a.competition, a.award_year, CASE WHEN a.score_displayed THEN a.score END AS score, a.prize
                FROM contest_award a JOIN users u ON u.id = a.user_id
                WHERE a.user_id = ? AND a.status = 'approved' AND a.displayed
                  AND u.realname_status = ? AND u.realname = a.applicant_name
                ORDER BY a.award_year DESC,
                    CASE a.competition
                        WHEN 'NOI' THEN 1
                        WHEN 'NOIP' THEN 2
                        WHEN 'CSP-S' THEN 3
                        WHEN 'CSP-J' THEN 4
                        ELSE 5
                    END, a.id DESC
                """, (rs, row) -> new PublicAward(rs.getLong("id"), rs.getString("competition"),
                rs.getInt("award_year"), rs.getBigDecimal("score"), rs.getString("prize")),
                userId, RealnameStatus.APPROVED);
    }

    public List<Application> mine() {
        requireEnabled();
        return jdbc.query("SELECT " + COLUMNS + " FROM contest_award a WHERE a.user_id = ? ORDER BY a.id DESC",
                APPLICATION, AuthUtils.requireUser().id());
    }

    private String verifiedName(long user, boolean lock) {
        requireEnabled();
        List<String> names = jdbc.query("""
                SELECT realname FROM users WHERE id = ? AND realname_status = ?
                  AND NULLIF(BTRIM(realname), '') IS NOT NULL
                """ + (lock ? " FOR UPDATE" : ""), (rs, row) -> rs.getString(1), user, RealnameStatus.APPROVED);
        if (names.isEmpty()) throw new IllegalArgumentException("请先完成实名认证");
        return names.getFirst();
    }

    private Long userCampusId(long userId) {
        var ids = jdbc.queryForList("SELECT campus_id FROM users WHERE id = ?", Long.class, userId);
        return ids.isEmpty() ? null : ids.getFirst();
    }

    public List<OierAwardLookup.Award> lookupAwards() {
        long user = AuthUtils.requireUser().id();
        return lookup.awards(verifiedName(user, false), userCampusId(user));
    }

    @Transactional
    public int applyFromLookup(List<Long> recordIds) {
        if (recordIds == null || recordIds.isEmpty() || recordIds.size() > 40 || recordIds.stream().anyMatch(java.util.Objects::isNull)) {
            throw new IllegalArgumentException("请选择 1 至 40 条获奖记录");
        }
        Set<Long> selected = Set.copyOf(recordIds);
        long user = AuthUtils.requireUser().id();
        String name = verifiedName(user, false);
        var records = lookup.awards(name, userCampusId(user)).stream().filter(award -> selected.contains(award.id())).toList();
        if (records.size() != selected.size()) throw new IllegalArgumentException("部分记录无法核验，请重新查询");
        if (!name.equals(verifiedName(user, true))) throw new IllegalArgumentException("实名信息已变更，请重新查询");
        long total = jdbc.queryForObject("SELECT count(*) FROM contest_award WHERE user_id = ?", Long.class, user);
        int submitted = 0;
        for (var award : records) {
            if (award.competition() == null) throw new IllegalArgumentException("该赛事暂不支持认证");
            validateResult(award.competition(), award.year(), award.score());
            String prize = text(award.prize(), 80, "奖项");
            String source = award.sourceUrl();
            boolean exists = Boolean.TRUE.equals(jdbc.queryForObject("""
                    SELECT EXISTS (SELECT 1 FROM contest_award
                        WHERE user_id = ? AND status IN ('pending', 'approved')
                          AND (proof_url = ? OR (competition = ? AND award_year = ? AND score = ? AND prize = ?)))
                    """, Boolean.class, user, source, award.competition(), award.year(), award.score(), prize));
            if (exists) continue;
            if (total + submitted >= 40) throw new IllegalArgumentException("奖项申请已达到 40 条上限");
            Long id = jdbc.queryForObject("""
                    INSERT INTO contest_award (user_id, applicant_name, competition, award_year, score, prize, proof_url)
                    VALUES (?, ?, ?, ?, ?, ?, ?) RETURNING id
                    """, Long.class, user, name, award.competition(), award.year(), award.score(), prize, source);
            events.publishEvent(new ContestAwardNotifier.Pending(id, user, name, award.year(), award.competition(), prize, award.score()));
            submitted++;
        }
        return submitted;
    }

    private static void validateResult(String competition, int year, BigDecimal score) {
        if (!COMPETITIONS.contains(competition)) throw new IllegalArgumentException("请选择支持的赛事");
        int currentYear = Year.now(ZoneId.of("Asia/Shanghai")).getValue();
        if (year < 1984 || year > currentYear) throw new IllegalArgumentException("获奖年份无效");
        if (score == null || score.signum() < 0 || score.compareTo(BigDecimal.valueOf(999999)) > 0
                || score.stripTrailingZeros().scale() > 3) {
            throw new IllegalArgumentException("成绩分数须为非负数，最多三位小数");
        }
    }

    @Audit(action = "award.correct", targetType = "user")
    @Transactional
    public void correct(long id, String competition, int year, BigDecimal score,
                        String certificateNumber, String prize, String proofUrl) {
        CurrentUser actor = requireReviewer();
        requireAwardInCampus(id, actor);
        long reviewer = actor.id();
        validateResult(competition, year, score);
        certificateNumber = text(certificateNumber, 80, "证书编号");
        prize = text(prize, 80, "奖项");
        proofUrl = checkUrl(proofUrl);
        List<Long> updated;
        try {
            updated = jdbc.queryForList("""
                    UPDATE contest_award SET competition = ?, award_year = ?, score = ?,
                        certificate_number = ?, prize = ?, proof_url = ?, division = NULL
                    WHERE id = ? AND status = 'pending' AND user_id <> ?
                      AND (proof_bytes IS NOT NULL OR CAST(? AS text) IS NOT NULL)
                    RETURNING user_id
                    """, Long.class, competition, year, score, certificateNumber, prize,
                    proofUrl, id, reviewer, proofUrl);
        } catch (DuplicateKeyException e) {
            throw new IllegalArgumentException("更正后的奖项与已有申请重复");
        }
        if (updated.isEmpty()) throw new IllegalArgumentException("只能更正他人的待审核申请，且须保留至少一项证明");
        AuditContext.targetId(updated.getFirst());
        AuditContext.put("awardId", id);
    }

    public Page queue(String status, int page) {
        Long campusId = campusScope.resolve(requireReviewer(), null, PermKeys.AWARD_REVIEW_SCHOOL);
        if (!STATUSES.contains(status) || page < 1) throw new IllegalArgumentException("无效的筛选条件");
        List<Application> rows = jdbc.query("SELECT " + COLUMNS + """
                 FROM contest_award a JOIN users u ON u.id = a.user_id
                 WHERE a.status = ? AND (CAST(? AS bigint) IS NULL OR u.campus_id = ?)
                 ORDER BY a.id DESC LIMIT ? OFFSET ?
                """, APPLICATION, status, campusId, campusId, PAGE_SIZE + 1, (page - 1L) * PAGE_SIZE);
        return new Page(rows.subList(0, Math.min(rows.size(), PAGE_SIZE)), rows.size() > PAGE_SIZE, lookup.syncStatus());
    }

    @Audit(action = "award.review", targetType = "user")
    @Transactional
    public void review(long id, String decision, String reason) {
        CurrentUser actor = requireReviewer();
        requireAwardInCampus(id, actor);
        long reviewer = actor.id();
        String previous = switch (decision) {
            case "approved", "rejected" -> "pending";
            case "revoked" -> "approved";
            default -> throw new IllegalArgumentException("无效的审核操作");
        };
        String note = "approved".equals(decision) ? null : text(reason, 500, "审核原因");
        AuditContext.put("awardId", id);
        List<ContestAwardNotifier.Reviewed> updated = jdbc.query("""
                UPDATE contest_award a SET status = ?, displayed = FALSE, review_reason = ?,
                      reviewer_id = ?, reviewed_at = NOW()
                WHERE a.id = ? AND a.status = ? AND a.user_id <> ?
                  AND (? <> 'approved' OR EXISTS (
                      SELECT 1 FROM users u WHERE u.id = a.user_id
                          AND u.realname_status = ? AND u.realname = a.applicant_name))
                RETURNING a.user_id, a.award_year, a.competition, a.prize, a.score
                """, (rs, row) -> new ContestAwardNotifier.Reviewed(id, rs.getLong(1),
                        rs.getInt(2), rs.getString(3), rs.getString(4), rs.getBigDecimal(5), decision, note),
                decision, note, reviewer, id, previous, reviewer, decision, RealnameStatus.APPROVED);
        if (updated.isEmpty()) throw new IllegalArgumentException("无法审核此申请，申请状态或实名信息可能已变更，也不能审核自己的申请");
        AuditContext.targetId(updated.getFirst().applicant());
        AuditContext.put("previousStatus", previous);
        AuditContext.put("newStatus", decision);
        events.publishEvent(updated.getFirst());
    }

    public void display(long id, Boolean displayed, Boolean scoreDisplayed) {
        requireEnabled();
        if (displayed == null && scoreDisplayed == null) {
            throw new IllegalArgumentException("请选择要更新的展示设置");
        }
        int updated = jdbc.update("""
                UPDATE contest_award a SET displayed = coalesce(?, a.displayed),
                    score_displayed = coalesce(?, a.score_displayed)
                WHERE a.id = ? AND a.user_id = ? AND a.status = 'approved'
                  AND EXISTS (SELECT 1 FROM users u WHERE u.id = a.user_id
                    AND u.realname_status = ? AND u.realname = a.applicant_name)
                """, displayed, scoreDisplayed, id, AuthUtils.requireUser().id(), RealnameStatus.APPROVED);
        if (updated == 0) throw new ResourceNotFoundException("奖项不存在或无法展示");
    }

    public Proof proof(long id, boolean reviewing) {
        CurrentUser viewer;
        Long campusId = null;
        if (reviewing) {
            viewer = requireReviewer();
            campusId = campusScope.resolve(viewer, null, PermKeys.AWARD_REVIEW_SCHOOL);
        } else {
            requireEnabled();
            viewer = AuthUtils.requireUser();
        }
        List<Proof> matches = jdbc.query("""
                SELECT a.proof_kind, a.proof_bytes FROM contest_award a JOIN users u ON u.id = a.user_id
                WHERE a.id = ? AND a.proof_bytes IS NOT NULL AND (? OR a.user_id = ?)
                    AND (CAST(? AS bigint) IS NULL OR u.campus_id = ?)
                """, (rs, row) -> new Proof(rs.getString(1), rs.getBytes(2)), id, reviewing, viewer.id(), campusId, campusId);
        if (matches.isEmpty()) throw new ResourceNotFoundException("证书附件不存在");
        return matches.getFirst();
    }

    private boolean enabled() {
        return Boolean.parseBoolean(settings.getRaw(SystemSettingService.CONTEST_AWARD_ENABLED));
    }

    private void requireEnabled() {
        AuthUtils.requireUser();
        if (!enabled()) throw new AccessDeniedException("竞赛奖项认证已关闭");
    }

    private CurrentUser requireReviewer() {
        requireEnabled();
        return PermissionService.require(PermKeys.AWARD_REVIEW);
    }

    private void requireAwardInCampus(long id, CurrentUser actor) {
        Long campusId = campusScope.resolve(actor, null, PermKeys.AWARD_REVIEW_SCHOOL);
        if (campusId != null && jdbc.queryForList("""
                SELECT u.id FROM contest_award a JOIN users u ON u.id = a.user_id
                WHERE a.id = ? AND u.campus_id = ? FOR UPDATE OF u
                """, Long.class, id, campusId).isEmpty()) {
            throw new AccessDeniedException("只能审核本校区学生的竞赛奖项");
        }
    }

    private static String text(String value, int max, String field) {
        String clean = value == null ? "" : value.strip();
        if (clean.isEmpty() || clean.length() > max || clean.codePoints().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException(field + "须填写，最多 " + max + " 字");
        }
        return clean;
    }

    private static String checkUrl(String value) {
        if (value == null || value.isBlank()) return null;
        String url = text(value, 1500, "公示链接");
        try {
            URI uri = URI.create(url);
            if ("https".equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null && uri.getUserInfo() == null) {
                return url;
            }
        } catch (IllegalArgumentException ignored) {
            // 无效 URI 统一提示。
        }
        throw new IllegalArgumentException("公示链接须为有效的 HTTPS 地址");
    }

    public record PublicAward(long id, String competition, int year, BigDecimal score, String prize) {}
    public record Application(long id, long userId, String applicantName, String competition, int year,
                              BigDecimal score, String certificateNumber, String prize, String proofUrl, String proofKind, String status,
                              boolean displayed, boolean scoreDisplayed, String reviewReason) {}
    public record Page(List<Application> items, boolean hasMore, OierAwardLookup.SyncStatus syncStatus) {}
    public List<CampusSchoolsItem> listEditableCampusSchools() {
        CurrentUser actor = requireReviewer();
        Long scopeCampusId = campusScope.resolve(actor, null, PermKeys.AWARD_REVIEW_SCHOOL);
        if (scopeCampusId == null) {
            return jdbc.query("""
                    SELECT id, name, COALESCE(oier_schools, '') AS oier_schools
                    FROM campus WHERE enabled = true ORDER BY sort, id
                    """, (rs, row) -> new CampusSchoolsItem(
                    rs.getLong("id"), rs.getString("name"), rs.getString("oier_schools")));
        }
        return jdbc.query("""
                SELECT id, name, COALESCE(oier_schools, '') AS oier_schools
                FROM campus WHERE id = ? AND enabled = true
                """, (rs, row) -> new CampusSchoolsItem(
                rs.getLong("id"), rs.getString("name"), rs.getString("oier_schools")), scopeCampusId);
    }

    @Audit(action = "award.oier-schools.update", targetType = "campus")
    @Transactional
    public CampusSchoolsItem updateCampusSchools(UpdateCampusSchoolsRequest req) {
        CurrentUser actor = requireReviewer();
        if (req == null) {
            throw new IllegalArgumentException("请求体不能为空");
        }
        long targetCampusId;
        if (campusScope.canCross(actor, PermKeys.AWARD_REVIEW_SCHOOL)) {
            if (req.campusId() == null) {
                throw new IllegalArgumentException("请选择校区");
            }
            targetCampusId = req.campusId();
        } else {
            long ownCampusId = campusScope.requireOwnCampusId(actor);
            if (req.campusId() != null && !req.campusId().equals(ownCampusId)) {
                throw new AccessDeniedException("仅可配置本校区的 OIerDb 匹配校名");
            }
            targetCampusId = ownCampusId;
        }
        String normalized = String.join("\n", CampusService.parseOierSchools(req.oierSchools()));
        if (normalized.length() > 2000) {
            throw new IllegalArgumentException("OIerDb 匹配校名总长度不能超过 2000 个字符");
        }
        List<String> names = jdbc.queryForList(
                "SELECT name FROM campus WHERE id = ? AND enabled = true FOR UPDATE",
                String.class, targetCampusId);
        if (names.isEmpty()) {
            throw new ResourceNotFoundException("校区不存在或已停用");
        }
        jdbc.update("UPDATE campus SET oier_schools = ?, updated_at = now() WHERE id = ?",
                normalized, targetCampusId);
        AuditContext.targetId(targetCampusId);
        AuditContext.targetName(names.getFirst());
        events.publishEvent(new CampusOierSchoolsChangedEvent(targetCampusId));
        return new CampusSchoolsItem(targetCampusId, names.getFirst(), normalized);
    }

    public record Proof(String kind, byte[] bytes) {}
    public record CampusSchoolsItem(long campusId, String campusName, String oierSchools) {}
    public record UpdateCampusSchoolsRequest(Long campusId, String oierSchools) {}
}
