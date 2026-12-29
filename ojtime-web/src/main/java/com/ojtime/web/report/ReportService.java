package com.ojtime.web.report;

import org.springframework.security.access.AccessDeniedException;
import com.ojtime.web.limit.ContentLimitService;
import com.ojtime.web.limit.LimitSettings;
import com.ojtime.web.sensitive.SensitiveGuard;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.ojtime.web.message.PmConversationService;
import com.ojtime.web.audit.Audit;
import com.ojtime.web.audit.AuditContext;
import com.ojtime.web.auth.AuthUtils;
import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.auth.perm.PermissionService;
import com.ojtime.web.common.ResourceNotFoundException;
import com.ojtime.web.discussion.entity.Discussion;
import com.ojtime.web.discussion.entity.DiscussionReply;
import com.ojtime.web.discussion.mapper.DiscussionMapper;
import com.ojtime.web.discussion.mapper.DiscussionReplyMapper;
import com.ojtime.web.message.entity.Message;
import com.ojtime.web.message.mapper.MessageMapper;
import com.ojtime.web.record.entity.User;
import com.ojtime.web.record.mapper.UserMapper;
import com.ojtime.web.report.dto.ReportCreateRequest;
import com.ojtime.web.report.dto.ReportHandleRequest;
import com.ojtime.web.report.dto.ReportVO;
import com.ojtime.web.report.entity.Report;
import com.ojtime.web.report.mapper.ReportMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 内容审核 / 举报服务（阶段26）。
 *
 * <p>规则：</p>
 * <ul>
 *   <li>举报（{@code POST /api/reports}）：任何登录用户；防重复举报同一目标同一人（幂等）。</li>
 *   <li>查看 / 处理（{@code /api/admin/reports**}）：权限点 {@code content.moderate}（teacher 起）。</li>
 *   <li>处理 {@code delete}：被举报讨论/回复软删（deleted=true），举报置 resolved；
 *       {@code ignore}：举报置 ignored。</li>
 * </ul>
 */
@Service
public class ReportService {

    private static final String TYPE_DISCUSSION = "discussion";
    private static final String TYPE_REPLY = "reply";
    /** 私信（2026-10-27 起支持举报单条私信）。 */
    private static final String TYPE_PM = "pm";
    private static final String STATUS_PENDING = "pending";
    private static final String STATUS_RESOLVED = "resolved";
    private static final String STATUS_IGNORED = "ignored";
    private static final int MAX_REASON_LENGTH = 255;
    private static final int SNIPPET_LENGTH = 80;

    private final ReportMapper reportMapper;
    private final com.ojtime.web.clazz.CampusScope campusScope;
    private final DiscussionMapper discussionMapper;
    private final DiscussionReplyMapper discussionReplyMapper;
    private final UserMapper userMapper;
    private final MessageMapper messageMapper;
    private final PmConversationService conversations;

    public ReportService(ReportMapper reportMapper,
                         DiscussionMapper discussionMapper,
                         DiscussionReplyMapper discussionReplyMapper,
                         UserMapper userMapper,
                         MessageMapper messageMapper, PmConversationService conversations,
                          com.ojtime.web.clazz.CampusScope campusScope) {
        this.campusScope = campusScope;
        this.reportMapper = reportMapper;
        this.discussionMapper = discussionMapper;
        this.discussionReplyMapper = discussionReplyMapper;
        this.userMapper = userMapper;
        this.messageMapper = messageMapper;
        this.conversations = conversations;
    }

    // ------------------------------------------------------------------
    // 举报（登录用户）
    // ------------------------------------------------------------------

    /** 举报内容（任意登录用户）；同一目标同一人重复举报幂等返回。 */
    @Audit(action = "report.create", targetType = "report")
    @Transactional
    public ReportVO create(ReportCreateRequest req) {
        CurrentUser cu = AuthUtils.requireUser();
        PermissionService.require(PermKeys.CONTENT_REPORT, "无权限举报内容");

        String type = normalizeType(req == null ? null : req.getTargetType());
        Long targetId = req == null ? null : req.getTargetId();
        if (targetId == null || targetId <= 0) {
            throw new IllegalArgumentException("举报目标 id 非法");
        }
        String reason = trim(req.getReason());
        if (reason.isEmpty()) {
            throw new IllegalArgumentException("举报原因不能为空");
        }
        if (reason.length() > MAX_REASON_LENGTH) {
            throw new IllegalArgumentException("举报原因不能超过 " + MAX_REASON_LENGTH + " 字符");
        }
        ContentLimitService.check(LimitSettings.REPORT_REASON, reason);
        reason = SensitiveGuard.check(cu.id(), "report", reason);
        requireTargetExists(type, targetId);

        // 防重复：同一举报人对同一目标已存在举报 → 幂等返回已有记录
        LambdaQueryWrapper<Report> dupQw = new LambdaQueryWrapper<>();
        dupQw.eq(Report::getReporterId, cu.id())
                .eq(Report::getTargetType, type)
                .eq(Report::getTargetId, targetId)
                .orderByDesc(Report::getId);
        List<Report> existing = reportMapper.selectList(dupQw);
        if (!existing.isEmpty()) {
            ReportVO vo = buildVOs(List.of(existing.get(0))).get(0);
            vo.setDuplicated(true);
            return vo;
        }

        Report r = new Report();
        r.setTargetType(type);
        r.setTargetId(targetId);
        r.setReporterId(cu.id());
        r.setReason(reason);
        r.setStatus(STATUS_PENDING);
        reportMapper.insert(r);

        ReportVO vo = buildVOs(List.of(reportMapper.selectById(r.getId()))).get(0);
        vo.setDuplicated(false);
        return vo;
    }

    // ------------------------------------------------------------------
    // 管理（content.moderate）
    // ------------------------------------------------------------------

    /** 举报列表（content.moderate）；status 可选过滤（pending/resolved/ignored）。 */
    public List<ReportVO> adminList(String status) {
        return adminList(status, null);
    }

    /**
     * 举报列表（content.moderate）；status 可选过滤，userId 非空时仅保留「被举报对象作者 = userId」的举报。
     *
     * <p>不改 SQL / 实体 / 表结构：在 {@link #buildVOs} 填充好 targetAuthorId 后于内存过滤，
     * 不传 userId 时行为与旧接口完全一致。</p>
     */
    public List<ReportVO> adminList(String status, Long userId) {
        CurrentUser actor = PermissionService.requireAny(PermKeys.CONTENT_MODERATE, PermKeys.CONTENT_REVIEW_CAMPUS);
        Long campusId = campusScope.resolve(actor, null, PermKeys.CONTENT_MODERATE_SCHOOL);
        LambdaQueryWrapper<Report> qw = new LambdaQueryWrapper<>();
        if (!PermissionService.has(actor, PermKeys.CONTENT_MODERATE)) {
            qw.ne(Report::getTargetType, TYPE_PM);
        }
        if (status != null && !status.isBlank()) {
            String s = status.trim().toLowerCase();
            if (!STATUS_PENDING.equals(s) && !STATUS_RESOLVED.equals(s) && !STATUS_IGNORED.equals(s) && !"warned".equals(s)) {
                throw new IllegalArgumentException("非法状态: " + status);
            }
            qw.eq(Report::getStatus, s);
        }
        qw.orderByDesc(Report::getCreatedAt).orderByDesc(Report::getId);
        List<ReportVO> vos = buildVOs(reportMapper.selectList(qw));
        // 多校区改造 R6d：校区级处理人只看本校区学生的举报
        if (campusId != null) {
            vos = vos.stream().filter(v -> campusId.equals(campusScope.campusIdOf(v.getTargetAuthorId()))).toList();
        }
        if (userId == null) {
            return vos;
        }
        return vos.stream()
                .filter(r -> r.getTargetAuthorId() != null && userId.equals(r.getTargetAuthorId()))
                .toList();
    }

    private void requireTargetCampus(CurrentUser actor, Long authorId) {
        if (!campusScope.coversAuthor(actor, authorId, PermKeys.CONTENT_MODERATE_SCHOOL)) {
            throw new AccessDeniedException("无权处理其他校区学生的举报");
        }
    }

    public record TargetContent(String text, String attachmentName) {}

    /** 按举报单读取目标原文，避免在列表中传输全文。 */
    public TargetContent targetContent(Long id) {
        CurrentUser actor = PermissionService.requireAny(PermKeys.CONTENT_MODERATE, PermKeys.CONTENT_REVIEW_CAMPUS);
        Report report = reportMapper.selectById(id);
        if (report == null) {
            throw new ResourceNotFoundException("举报不存在: id=" + id);
        }
        if (TYPE_PM.equals(report.getTargetType()) && !PermissionService.has(actor, PermKeys.CONTENT_MODERATE)) {
            throw new AccessDeniedException("学生协作权限不可处理私信举报");
        }
        Long targetId = report.getTargetId();
        return switch (report.getTargetType()) {
            case TYPE_DISCUSSION -> {
                Discussion target = discussionMapper.selectById(targetId);
                requireTargetCampus(actor, target == null ? null : target.getAuthorId());
                yield new TargetContent(target == null ? null : target.getContent(), null);
            }
            case TYPE_REPLY -> {
                DiscussionReply target = discussionReplyMapper.selectById(targetId);
                requireTargetCampus(actor, target == null ? null : target.getAuthorId());
                yield new TargetContent(target == null ? null : target.getContent(), null);
            }
            case TYPE_PM -> {
                Message target = messageMapper.selectById(targetId);
                requireTargetCampus(actor, target == null ? null : target.getFromId());
                yield target == null ? new TargetContent(null, null)
                        : new TargetContent(target.getContent(), target.getFileName());
            }
            default -> new TargetContent(null, null);
        };
    }

    /** 处理举报（content.moderate）：delete=删除内容并置 resolved，ignore=置 ignored。 */
    @Transactional
    @Audit(action = "report.handle", targetType = "report", idArg = 0)
    public ReportVO handle(Long id, ReportHandleRequest req) {
        CurrentUser operator = PermissionService.requireAny(PermKeys.CONTENT_MODERATE, PermKeys.CONTENT_REVIEW_CAMPUS);
        String action = req == null ? "" : java.util.Objects.toString(req.getAction(), "");
        String reason = req == null ? "" : java.util.Objects.toString(req.getReason(), "").strip();
        if (reason.isBlank() || reason.length() > 255) {
            throw new IllegalArgumentException("请填写处理理由（1 至 255 字）");
        }
        String status = switch (action) {
            case "delete" -> STATUS_RESOLVED;
            case "warn" -> "warned";
            case "ignore" -> STATUS_IGNORED;
            default -> throw new IllegalArgumentException("无效的处理方式");
        };
        Report report = reportMapper.selectById(id);
        if (report == null) throw new ResourceNotFoundException("举报不存在: id=" + id);
        if (TYPE_PM.equals(report.getTargetType()) && !PermissionService.has(operator, PermKeys.CONTENT_MODERATE)) {
            throw new AccessDeniedException("学生协作权限不可处理私信举报");
        }
        // 多校区改造 R6d：校区级处理人只能处理本校区学生的举报
        ReportVO pre = buildVOs(List.of(report)).getFirst();
        requireTargetCampus(operator, pre.getTargetAuthorId());
        AuditContext.before(report);
        OffsetDateTime now = OffsetDateTime.now();
        int written = reportMapper.update(null, new LambdaUpdateWrapper<Report>()
                .eq(Report::getId, id).eq(Report::getStatus, STATUS_PENDING)
                .set(Report::getStatus, status).set(Report::getResolutionReason, reason)
                .set(Report::getHandledAt, now).set(Report::getHandledBy, operator.id()));
        if (written != 1) throw new IllegalArgumentException("该举报已处理，请刷新列表");
        if ("delete".equals(action)) softDeleteTarget(report.getTargetType(), report.getTargetId());
        ReportVO result = buildVOs(List.of(reportMapper.selectById(id))).getFirst();
        Long author = result.getTargetAuthorId();
        if ("warn".equals(action) && (author == null || author.equals(1L) || result.getTargetDeleted() == Boolean.TRUE)) {
            throw new IllegalArgumentException("该内容已删除或无法向作者发送警告");
        }
        String conclusion = switch (action) {
            case "delete" -> "已删除被举报内容";
            case "warn" -> "已向内容作者发出警告";
            default -> "已结案，保留原内容";
        };
        String safeReason = reason.replaceAll("[\r\n]+", " ").replace("&", "&amp;")
                .replace("<", "&lt;").replace(">", "&gt;").replace("[", "&#91;").replace("]", "&#93;");
        String suffix = "\n\n处理理由：" + safeReason;
        sendNotice(report.getReporterId(), "你的举报 #" + id + " 已处理，" + conclusion + "。" + suffix, now);
        if (!"ignore".equals(action) && author != null && !author.equals(report.getReporterId())) {
            String target = switch (report.getTargetType()) {
                case TYPE_DISCUSSION -> "讨论";
                case TYPE_REPLY -> "回复";
                default -> "私信";
            };
            sendNotice(author, "你的" + target + " #" + report.getTargetId() + " 经举报复核，"
                    + ("delete".equals(action) ? "已删除。" : "收到一次警告，原内容保留。") + suffix, now);
        }
        return result;
    }

    private void sendNotice(Long recipient, String text, OffsetDateTime now) {
        if (recipient == null || recipient.equals(1L)) return;
        Long conversationId = conversations.findOrCreateDirect(1L, recipient);
        Message message = new Message();
        message.setFromId(1L);
        message.setToId(recipient);
        message.setConversationId(conversationId);
        message.setReviewStatus("approved");
        message.setContent(text);
        message.setCreatedAt(now);
        messageMapper.insert(message);
        conversations.touch(conversationId, now);
    }

    // ------------------------------------------------------------------
    // 内部
    // ------------------------------------------------------------------

    private static String normalizeType(String raw) {
        String t = raw == null ? "" : raw.trim().toLowerCase();
        if (!TYPE_DISCUSSION.equals(t) && !TYPE_REPLY.equals(t) && !TYPE_PM.equals(t)) {
            throw new IllegalArgumentException("非法目标类型: " + raw + "（应为 discussion / reply / pm）");
        }
        return t;
    }

    private void requireTargetExists(String type, Long targetId) {
        if (TYPE_DISCUSSION.equals(type)) {
            Discussion d = discussionMapper.selectById(targetId);
            if (d == null || Boolean.TRUE.equals(d.getDeleted())) {
                throw new IllegalArgumentException("讨论不存在或已删除");
            }
        } else if (TYPE_REPLY.equals(type)) {
            DiscussionReply r = discussionReplyMapper.selectById(targetId);
            if (r == null || Boolean.TRUE.equals(r.getDeleted())) {
                throw new IllegalArgumentException("回复不存在或已删除");
            }
        } else {
            // 私信：必须存在、未被删除，且举报人必须是收发双方之一（看不到的私信不能举报）
            Message m = messageMapper.selectById(targetId);
            if (m == null || m.getDeletedAt() != null) {
                throw new IllegalArgumentException("私信不存在或已删除");
            }
            CurrentUser reporter = AuthUtils.requireUser();
            boolean party = (m.getFromId() != null && m.getFromId().equals(reporter.id()))
                    || (m.getToId() != null && m.getToId().equals(reporter.id()));
            if (!party) {
                throw new IllegalArgumentException("只能举报自己参与的私信");
            }
        }
    }

    private void softDeleteTarget(String type, Long targetId) {
        if (TYPE_DISCUSSION.equals(type)) {
            Discussion d = discussionMapper.selectById(targetId);
            if (d != null && !Boolean.TRUE.equals(d.getDeleted())) {
                d.setDeleted(true);
                d.setUpdatedAt(OffsetDateTime.now());
                discussionMapper.updateById(d);
            }
        } else if (TYPE_REPLY.equals(type)) {
            DiscussionReply r = discussionReplyMapper.selectById(targetId);
            if (r != null && !Boolean.TRUE.equals(r.getDeleted())) {
                r.setDeleted(true);
                discussionReplyMapper.updateById(r);
            }
        } else if (TYPE_PM.equals(type)) {
            Message m = messageMapper.selectById(targetId);
            if (m != null && m.getDeletedAt() == null) {
                m.setDeletedAt(OffsetDateTime.now());
                m.setDeletedBy(AuthUtils.requireUser().id());
                messageMapper.updateById(m);
            }
        }
    }

    /** 组装 VO 列表（含举报人、目标摘要；批量查询避免 N+1）。 */
    private List<ReportVO> buildVOs(List<Report> reports) {
        List<ReportVO> out = new ArrayList<>(reports.size());

        Set<Long> discussionIds = new LinkedHashSet<>();
        Set<Long> replyIds = new LinkedHashSet<>();
        Set<Long> pmIds = new LinkedHashSet<>();
        for (Report r : reports) {
            if (TYPE_DISCUSSION.equals(r.getTargetType())) {
                discussionIds.add(r.getTargetId());
            } else if (TYPE_REPLY.equals(r.getTargetType())) {
                replyIds.add(r.getTargetId());
            } else if (TYPE_PM.equals(r.getTargetType())) {
                pmIds.add(r.getTargetId());
            }
        }

        Map<Long, Message> pms = new HashMap<>();
        if (!pmIds.isEmpty()) {
            for (Message m : messageMapper.selectBatchIds(pmIds)) {
                pms.put(m.getId(), m);
            }
        }

        Map<Long, Discussion> discussions = new HashMap<>();
        if (!discussionIds.isEmpty()) {
            for (Discussion d : discussionMapper.selectBatchIds(discussionIds)) {
                discussions.put(d.getId(), d);
            }
        }
        Map<Long, DiscussionReply> replies = new HashMap<>();
        Set<Long> parentDiscussionIds = new LinkedHashSet<>();
        if (!replyIds.isEmpty()) {
            for (DiscussionReply r : discussionReplyMapper.selectBatchIds(replyIds)) {
                replies.put(r.getId(), r);
                if (r.getDiscussionId() != null) {
                    parentDiscussionIds.add(r.getDiscussionId());
                }
            }
        }
        Map<Long, Discussion> parents = new HashMap<>();
        if (!parentDiscussionIds.isEmpty()) {
            for (Discussion d : discussionMapper.selectBatchIds(parentDiscussionIds)) {
                parents.put(d.getId(), d);
            }
        }

        // 批量取用户名（举报人 + 内容作者）
        Set<Long> userIds = new LinkedHashSet<>();
        for (Report r : reports) {
            if (r.getReporterId() != null) {
                userIds.add(r.getReporterId());
            }
        }
        for (Discussion d : discussions.values()) {
            if (d.getAuthorId() != null) {
                userIds.add(d.getAuthorId());
            }
        }
        for (DiscussionReply rp : replies.values()) {
            if (rp.getAuthorId() != null) {
                userIds.add(rp.getAuthorId());
            }
        }
        for (Message m : pms.values()) {
            if (m.getFromId() != null) {
                userIds.add(m.getFromId());
            }
            if (m.getToId() != null) {
                userIds.add(m.getToId());
            }
        }
        Map<Long, String> names = new HashMap<>();
        if (!userIds.isEmpty()) {
            for (User u : userMapper.selectBatchIds(userIds)) {
                names.put(u.getId(), u.getUsername());
            }
        }

        for (Report r : reports) {
            ReportVO vo = new ReportVO();
            vo.setId(r.getId());
            vo.setTargetType(r.getTargetType());
            vo.setTargetId(r.getTargetId());
            vo.setReporterId(r.getReporterId());
            vo.setReporterName(names.get(r.getReporterId()));
            vo.setReason(r.getReason());
            vo.setStatus(r.getStatus());
            vo.setCreatedAt(r.getCreatedAt());
            vo.setResolutionReason(r.getResolutionReason());
            vo.setHandledAt(r.getHandledAt());
            vo.setHandledBy(r.getHandledBy());

            if (TYPE_DISCUSSION.equals(r.getTargetType())) {
                Discussion d = discussions.get(r.getTargetId());
                if (d != null) {
                    vo.setTargetAuthorId(d.getAuthorId());
                    vo.setTargetAuthorName(names.get(d.getAuthorId()));
                    vo.setTargetTitle(d.getTitle());
                    vo.setTargetSnippet(snippet(d.getContent()));
                    vo.setTargetDeleted(d.getDeleted());
                    vo.setParentDiscussionId(d.getId());
                }
            } else if (TYPE_REPLY.equals(r.getTargetType())) {
                DiscussionReply rp = replies.get(r.getTargetId());
                if (rp != null) {
                    vo.setTargetAuthorId(rp.getAuthorId());
                    vo.setTargetAuthorName(names.get(rp.getAuthorId()));
                    vo.setTargetSnippet(snippet(rp.getContent()));
                    vo.setTargetDeleted(rp.getDeleted());
                    vo.setParentDiscussionId(rp.getDiscussionId());
                    Discussion parent = rp.getDiscussionId() == null ? null : parents.get(rp.getDiscussionId());
                    if (parent != null) {
                        vo.setTargetTitle(parent.getTitle());
                    }
                }
            } else if (TYPE_PM.equals(r.getTargetType())) {
                Message m = pms.get(r.getTargetId());
                if (m != null) {
                    vo.setTargetAuthorId(m.getFromId());
                    vo.setTargetAuthorName(names.get(m.getFromId()));
                    String toName = names.get(m.getToId());
                    vo.setTargetTitle("私信：" + (names.get(m.getFromId()) == null ? m.getFromId() : names.get(m.getFromId()))
                            + " → " + (toName == null ? m.getToId() : toName));
                    String text = m.getContent() == null ? "" : m.getContent();
                    if (m.getFileId() != null) {
                        text = (text.isBlank() ? "" : text + " ") + "[附件] " + (m.getFileName() == null ? "" : m.getFileName());
                    }
                    vo.setTargetSnippet(snippet(text));
                    vo.setTargetDeleted(m.getDeletedAt() != null);
                }
            }
            out.add(vo);
        }
        return out;
    }

    private static String snippet(String content) {
        if (content == null) {
            return null;
        }
        String s = content.strip();
        return s.length() <= SNIPPET_LENGTH ? s : s.substring(0, SNIPPET_LENGTH) + "…";
    }

    private static String trim(String s) {
        return s == null ? "" : s.trim();
    }
}
