package com.ojtime.web.message;

import com.ojtime.web.live.LiveUpdates;

import com.ojtime.web.limit.ContentLimitService;
import com.ojtime.web.limit.LimitSettings;
import com.ojtime.web.sensitive.SensitiveGuard;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.ojtime.web.auth.AuthUtils;
import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.auth.perm.PermissionService;
import com.ojtime.web.auth.perm.RealnameMasker;
import com.ojtime.web.common.ResourceNotFoundException;
import com.ojtime.web.message.dto.MessagePageVO;
import com.ojtime.web.message.dto.MessageVO;
import com.ojtime.web.message.dto.SendMessageRequest;
import com.ojtime.web.message.dto.ThreadVO;
import com.ojtime.web.message.dto.UnreadCountVO;
import com.ojtime.web.message.dto.UserSearchVO;
import com.ojtime.web.message.entity.Message;
import com.ojtime.web.message.mapper.MessageMapper;
import com.ojtime.web.message.mute.MuteGuard;
import com.ojtime.web.ratelimit.RateLimitGuard;
import com.ojtime.web.ratelimit.RateScope;
import com.ojtime.web.message.mute.MuteScope;
import com.ojtime.web.spam.SpamGuardFacade;
import com.ojtime.web.myfile.entity.UserFile;
import com.ojtime.web.myfile.mapper.UserFileMapper;
import com.ojtime.web.problem.entity.Problem;
import com.ojtime.web.problem.mapper.ProblemMapper;
import com.ojtime.web.record.entity.User;
import com.ojtime.web.record.mapper.UserMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 私信 / 答疑服务（阶段23）。
 *
 * <p>权限：读（会话列表 / 对话 / 未读数）需登录；发信需权限点 {@code message.send}
 * （所有登录用户）。只能读写与自己相关（from_id / to_id）的消息——会话按无序对分组，
 * 查询恒以当前用户为一端，故不会泄露他人会话。</p>
 *
 * <p>不在本阶段范围：群聊、撤回、图片/文件、实时推送、屏蔽/举报、消息审核、
 * 发件策略限制（当前允许任意登录用户 → 任意登录用户）。</p>
 */
@Service
public class MessageService {

    /** 单条消息正文长度上限。 */
    private static final int MAX_CONTENT_LENGTH = 5000;

    private final MessageMapper messageMapper;
    private final UserMapper userMapper;
    private final ProblemMapper problemMapper;
    private final UserFileMapper userFileMapper;

    private final RealnameMasker realnameMasker;

    private final PmForwardService pmForwardService;

    private final PmAuditService pmAuditService;

    private final PmConversationService pmConversationService;
    private final LiveUpdates live;

    public MessageService(
                      RealnameMasker realnameMasker,
                  MessageMapper messageMapper,
                          UserMapper userMapper,
                          ProblemMapper problemMapper,
                          UserFileMapper userFileMapper,
                          PmForwardService pmForwardService,
                          PmAuditService pmAuditService,
                          PmConversationService pmConversationService, LiveUpdates live) {
        this.pmAuditService = pmAuditService;

        this.realnameMasker = realnameMasker;
        this.messageMapper = messageMapper;
        this.userMapper = userMapper;
        this.problemMapper = problemMapper;
        this.userFileMapper = userFileMapper;
        this.pmForwardService = pmForwardService;
        this.pmConversationService = pmConversationService;
        this.live = live;
    }

    // ------------------------------------------------------------------
    // 读
    // ------------------------------------------------------------------

    /** 我的会话列表（按最后消息时间倒序）。 */
    public List<ThreadVO> listThreads() {
        CurrentUser cu = AuthUtils.requireUser();
        List<ThreadVO> threads = messageMapper.selectThreads(cu.id());
        // 阶段55：非 staff 看不到对端真名（对端不可能是我自己）
        for (ThreadVO t : threads) {
            t.setOtherRealname(realnameMasker.mask(t.getOtherRealname(), t.getOtherUserId(), cu));
        }
        return threads;
    }

    /**
     * 与某人的消息（时间升序、分页）；返回前把该人发给我且未读的消息标记为已读。
     */
    @Transactional
    public MessagePageVO getWith(Long userId, long page, long size) {
        CurrentUser cu = AuthUtils.requireUser();
        Long me = cu.id();
        if (userId == null) {
            throw new IllegalArgumentException("用户 id 不能为空");
        }
        requireUserExists(userId);

        long p = Math.max(1, page);
        long s = Math.min(Math.max(1, size), 200);

        // 先标记已读（该对端 → 我 的未读）
        int read = messageMapper.update(null, new LambdaUpdateWrapper<Message>()
                .eq(Message::getFromId, userId)
                .eq(Message::getToId, me)
                .isNull(Message::getReadAt)
                .isNull(Message::getDeletedAt)
                .eq(Message::getReviewStatus, "approved")
                .set(Message::getReadAt, OffsetDateTime.now()));
        // 同步会话成员的 last_read_at（会话列表群/单聊统一未读口径）；无会话则不创建
        pmConversationService.markDirectReadIfExists(me, userId);
        if (read > 0) live.changed(LiveUpdates.MESSAGES, List.of(me));

        LambdaQueryWrapper<Message> qw = new LambdaQueryWrapper<>();
        qw.isNull(Message::getDeletedAt);
        qw.and(w -> w
                .nested(x -> x.eq(Message::getFromId, me).eq(Message::getToId, userId))
                .or()
                .nested(x -> x.eq(Message::getFromId, userId).eq(Message::getToId, me)));
        // 待审/驳回的私信只对发件人可见（收件人看不到），管理员另有审核队列
        qw.and(w -> w.eq(Message::getReviewStatus, "approved").or().eq(Message::getFromId, me));
        // 第一页取最新的消息，每页仍按聊天时间正序展示。
        qw.orderByDesc(Message::getCreatedAt).orderByDesc(Message::getId);
        Page<Message> result = messageMapper.selectPage(new Page<>(p, s), qw);

        MessagePageVO vo = new MessagePageVO();
        vo.setTotal(result.getTotal());
        vo.setPage(result.getCurrent());
        vo.setSize(result.getSize());
        Map<Long, Problem> problems = loadProblems(result.getRecords().stream()
                .map(Message::getProblemId).toList());
        for (Message m : result.getRecords().reversed()) {
            vo.getItems().add(toVO(m, problems.get(m.getProblemId()), me));
        }
        return vo;
    }

    /** 我的未读消息数（导航红点用）：单聊 read_at 口径 + 群聊成员 last_read_at 口径。 */
    public UnreadCountVO unreadCount() {
        CurrentUser cu = AuthUtils.requireUser();
        Long cnt = messageMapper.selectCount(new LambdaQueryWrapper<Message>()
                .eq(Message::getToId, cu.id())
                .eq(Message::getReviewStatus, "approved")
                .isNull(Message::getReadAt)
                .isNull(Message::getDeletedAt));
        long direct = cnt == null ? 0L : cnt;
        return new UnreadCountVO(direct + pmConversationService.groupUnread(cu.id()));
    }

    // ------------------------------------------------------------------
    // 写
    // ------------------------------------------------------------------

    /** 发私信（{@code message.send}）。 */
    @Transactional
    public MessageVO send(SendMessageRequest req) {
        CurrentUser cu = PermissionService.require(PermKeys.MESSAGE_SEND, "请登录后发送私信");
        // 统一发信入口：带 conversationId 时转会话服务（群聊走完整审核链路）
        if (req != null && req.getConversationId() != null) {
            return pmConversationService.sendToConversation(req.getConversationId(), req);
        }
        MuteGuard.check(cu.id(), MuteScope.PM);
        RateLimitGuard.check(cu.id(), RateScope.PM);
        if (req == null || req.getToUserId() == null) {
            throw new IllegalArgumentException("收件人不能为空");
        }
        Long toId = req.getToUserId();
        if (toId.equals(cu.id())) {
            throw new IllegalArgumentException("不能给自己发私信");
        }
        if (userMapper.selectById(toId) == null) {
            throw new IllegalArgumentException("收件人不存在: id=" + toId);
        }

        Long problemId = normalizeId(req.getProblemId());
        if (problemId != null && messageMapper.selectStaff(cu.id()).stream()
                .noneMatch(candidate -> toId.equals(candidate.getId()))) {
            throw new IllegalArgumentException("只能向本教学班的老师提问，未加入教学班时只能向本校区负责人提问");
        }

        String content = req.getContent() == null ? "" : req.getContent().trim();
        Long fileId = normalizeId(req.getFileId());
        boolean hasFile = fileId != null;
        if (!hasFile && content.isEmpty()) {
            throw new IllegalArgumentException("消息内容不能为空");
        }
        if (content.length() > MAX_CONTENT_LENGTH) {
            throw new IllegalArgumentException("消息内容不能超过 " + MAX_CONTENT_LENGTH + " 字符");
        }
        if (!content.isEmpty()) {
            ContentLimitService.check(LimitSettings.PM_CONTENT, content);
            content = SensitiveGuard.check(cu.id(), MuteScope.PM, content);
            // 刷屏限流（纯行为判断）
            SpamGuardFacade.check(cu.id(), MuteScope.PM, String.valueOf(toId), content);
        }

        // 校验文件：必须存在且属于当前用户
        UserFile userFile = null;
        if (hasFile) {
            userFile = userFileMapper.selectById(fileId);
            if (userFile == null || Boolean.TRUE.equals(userFile.getDeleted())) {
                throw new IllegalArgumentException("文件不存在：id=" + fileId);
            }
            if (userFile.getOwnerId() == null || !userFile.getOwnerId().equals(cu.id())) {
                throw new IllegalArgumentException("无权发送该文件");
            }
        }

        Problem problem = null;
        if (problemId != null) {
            problem = problemMapper.selectById(problemId);
            if (problem == null || Boolean.TRUE.equals(problem.getDeleted())) {
                throw new IllegalArgumentException("关联题目不存在：id=" + problemId);
            }
        }

        // 私信内容审核（阶段212）：按年级送审，命中先存为待审（收件人看不到）
        User fromUserRow = userMapper.selectById(cu.id());
        User toUserRow = userMapper.selectById(toId);
        Long fromGradeId = fromUserRow == null ? null : fromUserRow.getGradeId();
        Long toGradeId = toUserRow == null ? null : toUserRow.getGradeId();
        boolean auditScope = !content.isEmpty() && pmAuditService.inScope(fromGradeId, toGradeId);
        com.ojtime.web.cloud.AuditDispatcher.Verdict verdict = auditScope
                ? pmAuditService.audit(cu.id(), content) : null;
        boolean pendingReview = verdict != null && verdict.requiresReview();

        // 单聊会话 find-or-create（历史私信已由迁移脚本回填）
        Long conversationId = pmConversationService.findOrCreateDirect(cu.id(), toId);

        Message m = new Message();
        m.setFromId(cu.id());
        m.setToId(toId);
        m.setConversationId(conversationId);
        m.setContent(content);
        m.setProblemId(problemId);
        if (pendingReview) {
            m.setReviewStatus("pending");
            m.setReviewLabel(verdict.label());
            m.setReviewEngine(verdict.engine());
            m.setReviewedAt(OffsetDateTime.now());
        } else {
            m.setReviewStatus("approved");
        }
        if (hasFile && userFile != null) {
            m.setFileId(fileId);
            m.setFileName(userFile.getFileName());
            m.setFileSize(userFile.getSizeBytes());
        }
        m.setReadAt(null);
        messageMapper.insert(m);

        Message saved = messageMapper.selectById(m.getId());
        pmConversationService.touch(conversationId, saved.getCreatedAt());
        live.changed(LiveUpdates.MESSAGES, pendingReview ? List.of(cu.id()) : List.of(cu.id(), toId));

        // 命中审核：异步 AI 语义复审，认为没问题就自动放出并补发站内信→QQ 转发
        if (pendingReview) {
            final Long mid = saved.getId();
            final String savedContent = content;
            final String finalContent = content;
            final Long finalToId = toId;
            final Long finalFromId = cu.id();
            final UserFile finalFile = userFile;
            final boolean finalHasFile = hasFile;
            pmAuditService.submitAiSecondOpinion(mid, savedContent, verdict, () -> {
                try {
                    Message fresh = messageMapper.selectById(mid);
                    User fu = userMapper.selectById(finalFromId);
                    String fn = fu != null ? fu.getUsername() : String.valueOf(finalFromId);
                    pmForwardService.forwardIfToOwner(finalToId, finalFromId, fn,
                            MessageServiceSupport.buildForwardContent(finalContent, finalHasFile, finalFile),
                            finalHasFile && finalFile != null ? finalFile.getId() : null,
                            finalFile != null ? finalFile.getFileName() : null,
                            finalFile != null && MessageServiceSupport.isImageMime(finalFile.getMime()));
                } catch (Exception ignore) {
                    // ignore
                }
            });
            // 待审内容不转发到 QQ，避免扩散
            MessageVO vo = toVO(saved, problem, saved.getFromId());
            vo.setPendingReview(true);
            return vo;
        }

        // 站内信转发：若收件人是站长，异步转发到 OpenClaw 网关 → QQ（fail-open）
        try {
            User fromUser = userMapper.selectById(cu.id());
            String fromName = fromUser != null ? fromUser.getUsername() : String.valueOf(cu.id());
            String forwardContent = MessageServiceSupport.buildForwardContent(content, hasFile, userFile);
            pmForwardService.forwardIfToOwner(toId, cu.id(), fromName, forwardContent,
                    hasFile && userFile != null ? userFile.getId() : null,
                    userFile != null ? userFile.getFileName() : null,
                    userFile != null && MessageServiceSupport.isImageMime(userFile.getMime()));
        } catch (Exception ignore) {
            // 转发失败绝不影响发信
        }
        return toVO(saved, problem, saved.getFromId());
    }

    /**
     * 以指定用户身份发私信（内部接口用，跳过登录/权限/限流/禁言，保留敏感词检查）。
     * 用于站长从 QQ 回复站内信。
     */
    public Long sendAsUser(Long fromId, Long toUserId, String rawContent) {
        return sendAsUser(fromId, toUserId, rawContent, null);
    }

    /**
     * 以指定用户身份发私信（可带附件）。
     *
     * @param fileId 附件 id（已上传到 {@code user_file} 的文件）；null 表示纯文本。
     *               有附件时允许正文为空。
     */
    public Long sendAsUser(Long fromId, Long toUserId, String rawContent, Long fileId) {
        if (fromId == null || toUserId == null) {
            throw new IllegalArgumentException("发件人/收件人不能为空");
        }
        if (toUserId.equals(fromId)) {
            throw new IllegalArgumentException("不能给自己发私信");
        }
        if (userMapper.selectById(toUserId) == null) {
            throw new IllegalArgumentException("收件人不存在: id=" + toUserId);
        }
        String content = rawContent == null ? "" : rawContent.trim();
        UserFile att = null;
        if (fileId != null) {
            att = userFileMapper.selectById(fileId);
            if (att == null || Boolean.TRUE.equals(att.getDeleted())) {
                throw new IllegalArgumentException("附件不存在: id=" + fileId);
            }
        }
        if (content.isEmpty() && att == null) {
            throw new IllegalArgumentException("消息内容不能为空");
        }
        if (content.length() > MAX_CONTENT_LENGTH) {
            throw new IllegalArgumentException("消息内容不能超过 " + MAX_CONTENT_LENGTH + " 字符");
        }
        if (!content.isEmpty()) {
            content = SensitiveGuard.check(fromId, MuteScope.PM, content);
            // 刷屏限流（纯行为判断：同人 → 同一对端 → 窗口内重复发送）
            SpamGuardFacade.check(fromId, MuteScope.PM, String.valueOf(toUserId), content);
        }
        Long conversationId = pmConversationService.findOrCreateDirect(fromId, toUserId);
        Message m = new Message();
        m.setFromId(fromId);
        m.setToId(toUserId);
        m.setConversationId(conversationId);
        m.setContent(content);
        m.setReadAt(null);
        if (att != null) {
            m.setFileId(att.getId());
            m.setFileName(att.getFileName());
            m.setFileSize(att.getSizeBytes());
        }
        messageMapper.insert(m);
        pmConversationService.touch(conversationId, m.getCreatedAt());
        live.changed(LiveUpdates.MESSAGES, List.of(fromId, toUserId));
        return m.getId();
    }

    /** 站长用户 id（is_owner=true 的第一个）。 */
    public Long ownerUserId() {
        User u = userMapper.selectList(new LambdaQueryWrapper<User>()
                .eq(User::getIsOwner, true).orderByAsc(User::getId).last("limit 1"))
                .stream().findFirst().orElse(null);
        return u == null ? null : u.getId();
    }

    /** 最近一个给站长发私信的人（from_id）。 */
    public Long latestSenderToOwner() {
        Long ownerId = ownerUserId();
        if (ownerId == null) {
            return null;
        }
        Message last = messageMapper.selectOne(new LambdaQueryWrapper<Message>()
                .eq(Message::getToId, ownerId)
                .isNull(Message::getDeletedAt)
                .orderByDesc(Message::getCreatedAt)
                .last("limit 1"));
        return last == null ? null : last.getFromId();
    }

    // ------------------------------------------------------------------
    // 用户搜索
    // ------------------------------------------------------------------

    /** 搜索用户（登录；空关键词返回空列表）。 */
    public List<UserSearchVO> searchUsers(String keyword) {
        CurrentUser cu = AuthUtils.requireUser();
        String kw = keyword == null ? "" : keyword.trim();
        if (kw.isEmpty()) {
            return new ArrayList<>();
        }
        List<UserSearchVO> list = messageMapper.searchUsers(kw);
        maskSearchRealname(list, cu);
        return list;
    }

    /** 当前用户可提问的老师或校区负责人（登录；「向老师提问」选人用）。 */
    public List<UserSearchVO> listStaff() {
        CurrentUser cu = AuthUtils.requireUser();
        List<UserSearchVO> list = messageMapper.selectStaff(cu.id());
        maskSearchRealname(list, cu);
        return list;
    }

    /** 阶段55：搜索结果 / 员工列表中的名字均属「他人」，非 staff 看不到真名（本人恒可见）。 */
    private void maskSearchRealname(List<UserSearchVO> list, CurrentUser viewer) {
        for (UserSearchVO vo : list) {
            vo.setRealname(realnameMasker.mask(vo.getRealname(), vo.getId(), viewer));
        }
    }

    // ------------------------------------------------------------------
    // 内部
    // ------------------------------------------------------------------

    private void requireUserExists(Long userId) {
        User u = userMapper.selectById(userId);
        if (u == null) {
            throw new ResourceNotFoundException("用户不存在: id=" + userId);
        }
    }

    private MessageVO toVO(Message m, Problem problem, Long viewerId) {
        MessageVO vo = new MessageVO();
        vo.setId(m.getId());
        vo.setFromId(m.getFromId());
        vo.setToId(m.getToId());
        vo.setConversationId(m.getConversationId());
        vo.setContent(m.getContent());
        vo.setProblemId(m.getProblemId());
        if (problem != null) {
            vo.setProblemPid(problem.getPid());
        }
        vo.setFileId(m.getFileId());
        vo.setFileName(m.getFileName());
        vo.setFileSize(m.getFileSize());
        vo.setReadAt(m.getReadAt());
        vo.setCreatedAt(m.getCreatedAt());
        vo.setReviewStatus(m.getReviewStatus());
        if ("rejected".equals(m.getReviewStatus()) && m.getFromId().equals(viewerId)) {
            vo.setReviewReason(m.getReviewReason());
        }
        return vo;
    }

    /** 批量取题目（过滤软删），避免 N+1。 */
    private Map<Long, Problem> loadProblems(Collection<Long> problemIds) {
        Set<Long> ids = new LinkedHashSet<>();
        for (Long id : problemIds) {
            if (id != null) {
                ids.add(id);
            }
        }
        Map<Long, Problem> map = new HashMap<>();
        if (ids.isEmpty()) {
            return map;
        }
        for (Problem p : problemMapper.selectBatchIds(ids)) {
            if (!Boolean.TRUE.equals(p.getDeleted())) {
                map.put(p.getId(), p);
            }
        }
        return map;
    }

    private static Long normalizeId(Long id) {
        if (id == null || id <= 0L) {
            return null;
        }
        return id;
    }

}
