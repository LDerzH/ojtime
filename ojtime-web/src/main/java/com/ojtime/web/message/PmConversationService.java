package com.ojtime.web.message;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.ojtime.web.auth.AuthUtils;
import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.auth.perm.PermissionService;
import com.ojtime.web.auth.perm.RealnameMasker;
import com.ojtime.web.cloud.AuditDispatcher;
import com.ojtime.web.common.ResourceNotFoundException;
import com.ojtime.web.limit.ContentLimitService;
import com.ojtime.web.limit.LimitSettings;
import com.ojtime.web.message.dto.ConversationDetailVO;
import com.ojtime.web.message.dto.ConversationMemberVO;
import com.ojtime.web.message.dto.ConversationMessagePageVO;
import com.ojtime.web.message.dto.ConversationVO;
import com.ojtime.web.message.dto.CreateGroupRequest;
import com.ojtime.web.message.dto.GroupMemberRequest;
import com.ojtime.web.message.dto.MessageVO;
import com.ojtime.web.message.dto.SendMessageRequest;
import com.ojtime.web.message.entity.Message;
import com.ojtime.web.message.entity.PmConversation;
import com.ojtime.web.message.entity.PmConversationMember;
import com.ojtime.web.message.mapper.MessageMapper;
import com.ojtime.web.message.mapper.PmConversationMapper;
import com.ojtime.web.message.mapper.PmConversationMemberMapper;
import com.ojtime.web.message.mute.MuteGuard;
import com.ojtime.web.message.mute.MuteScope;
import com.ojtime.web.myfile.entity.UserFile;
import com.ojtime.web.myfile.mapper.UserFileMapper;
import com.ojtime.web.problem.entity.Problem;
import com.ojtime.web.problem.mapper.ProblemMapper;
import com.ojtime.web.ratelimit.RateLimitGuard;
import com.ojtime.web.ratelimit.RateScope;
import com.ojtime.web.record.entity.User;
import com.ojtime.web.record.mapper.UserMapper;
import com.ojtime.web.sensitive.SensitiveGuard;
import com.ojtime.web.spam.SpamGuardFacade;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Lazy;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 会话 / 群聊服务。
 *
 * <p><b>站长硬身份判定</b>：建群 / 拉人 / 踢人只认 {@code users.id=2 且 users.is_owner=true}
 * 双条件（{@link #SITE_OWNER_ID}），<b>不走任何角色权限点</b>，避免日后角色配置变动被绕过。</p>
 *
 * <p><b>群消息审核链路</b>与单聊完全同构：成员校验 → 禁言（MuteGuard）→ 限流（RateLimitGuard）
 * → 内容长度 / 敏感词（ContentLimitService / SensitiveGuard）→ 刷屏（SpamGuardFacade）
 * → 送审（PmAuditService，按年级），审核字段落 pm_message，管理后台同一队列可查。</p>
 *
 * <p>群消息仍写 pm_message：{@code from_id}=发送者，{@code to_id}=群主 id（NOT NULL 外键兜底，
 * 群主恒在群），{@code conversation_id}=群会话。</p>
 */
@Service
public class PmConversationService {

    private static final Logger log = LoggerFactory.getLogger(PmConversationService.class);

    /** 单条消息正文长度上限（与 MessageService 保持一致）。 */
    private static final int MAX_CONTENT_LENGTH = 5000;

    /** 群名长度上限。 */
    private static final int MAX_TITLE_LENGTH = 50;

    /** 单次拉群 / 群成员上限。 */
    private static final int MAX_MEMBERS = 200;

    /**
     * 站长账号硬 id（2026-11-11 站长拍板）：建群 / 拉人 / 踢人双重判定
     * {@code id=2 AND is_owner=true}。生产库已核实 id=2 LDerzH 的 is_owner=t。
     */
    private static final Long SITE_OWNER_ID = 2L;

    private final PmConversationMapper conversationMapper;
    private final PmConversationMemberMapper memberMapper;
    private final MessageMapper messageMapper;
    private final UserMapper userMapper;
    private final ProblemMapper problemMapper;
    private final UserFileMapper userFileMapper;
    private final PmAuditService pmAuditService;
    private final PmForwardService pmForwardService;
    private final RealnameMasker realnameMasker;
    private final MessageService messageService;

    public PmConversationService(PmConversationMapper conversationMapper,
                                 PmConversationMemberMapper memberMapper,
                                 MessageMapper messageMapper,
                                 UserMapper userMapper,
                                 ProblemMapper problemMapper,
                                 UserFileMapper userFileMapper,
                                 PmAuditService pmAuditService,
                                 PmForwardService pmForwardService,
                                 RealnameMasker realnameMasker,
                                 @Lazy MessageService messageService) {
        this.conversationMapper = conversationMapper;
        this.memberMapper = memberMapper;
        this.messageMapper = messageMapper;
        this.userMapper = userMapper;
        this.problemMapper = problemMapper;
        this.userFileMapper = userFileMapper;
        this.pmAuditService = pmAuditService;
        this.pmForwardService = pmForwardService;
        this.realnameMasker = realnameMasker;
        this.messageService = messageService;
    }

    // ------------------------------------------------------------------
    // 读
    // ------------------------------------------------------------------

    /** 我的会话列表（单聊 + 群聊混排，一条 SQL 聚合，无 N+1）。 */
    public List<ConversationVO> listConversations() {
        CurrentUser cu = AuthUtils.requireUser();
        List<ConversationVO> list = conversationMapper.selectConversations(cu.id());
        for (ConversationVO vo : list) {
            vo.setLastFromMe(vo.getLastFromId() != null && vo.getLastFromId().equals(cu.id()));
            // 单聊对端真名按阶段55 掩码规则处理；群聊无对端字段
            if ("direct".equals(vo.getType()) && vo.getOtherUserId() != null) {
                vo.setOtherRealname(
                        realnameMasker.mask(vo.getOtherRealname(), vo.getOtherUserId(), cu));
            }
        }
        return list;
    }

    /** 会话详情（群名 / 成员 / 我的角色）。非成员 → 404（不泄露会话存在性）。 */
    public ConversationDetailVO getDetail(Long conversationId) {
        CurrentUser cu = AuthUtils.requireUser();
        PmConversation c = requireConversation(conversationId);
        requireMembership(conversationId, cu.id());

        ConversationDetailVO vo = new ConversationDetailVO();
        vo.setId(c.getId());
        vo.setType(c.getType());
        vo.setTitle(c.getTitle());
        vo.setOwnerId(c.getOwnerId());
        vo.setCreatedAt(c.getCreatedAt());
        vo.setLastMessageAt(c.getLastMessageAt());
        vo.setMyRole(c.getOwnerId() != null && c.getOwnerId().equals(cu.id()) ? "owner" : "member");

        List<ConversationMemberVO> members = memberMapper.selectMembers(conversationId);
        for (ConversationMemberVO m : members) {
            m.setRole(c.getOwnerId() != null && c.getOwnerId().equals(m.getUserId()) ? "owner" : "member");
            if (!m.getUserId().equals(cu.id())) {
                m.setRealname(realnameMasker.mask(m.getRealname(), m.getUserId(), cu));
            }
        }
        vo.setMembers(members);
        return vo;
    }

    /**
     * 会话历史消息（keyset 游标分页，{@code (conversation_id, id)} 索引导航）。
     * 读取即把我在该会话的未读清零（群：成员 last_read_at；单聊：额外置 read_at）。
     */
    @Transactional
    public ConversationMessagePageVO listMessages(Long conversationId, Long beforeId, long rawSize) {
        CurrentUser cu = AuthUtils.requireUser();
        PmConversation c = requireConversation(conversationId);
        requireMembership(conversationId, cu.id());

        long size = Math.min(Math.max(1, rawSize), 100);

        LambdaQueryWrapper<Message> qw = new LambdaQueryWrapper<>();
        qw.eq(Message::getConversationId, conversationId)
                .isNull(Message::getDeletedAt)
                .and(w -> w.eq(Message::getReviewStatus, "approved").or().eq(Message::getFromId, cu.id()));
        if (beforeId != null && beforeId > 0) {
            qw.lt(Message::getId, beforeId);
        }
        qw.orderByDesc(Message::getId).last("limit " + (size + 1));
        List<Message> rows = messageMapper.selectList(qw);

        boolean hasMore = rows.size() > size;
        if (hasMore) {
            rows = rows.subList(0, (int) size);
        }
        Long nextCursor = hasMore ? rows.get(rows.size() - 1).getId() : null;

        // 已读标记
        OffsetDateTime now = OffsetDateTime.now();
        memberMapper.update(null, new LambdaUpdateWrapper<PmConversationMember>()
                .eq(PmConversationMember::getConversationId, conversationId)
                .eq(PmConversationMember::getUserId, cu.id())
                .set(PmConversationMember::getLastReadAt, now));
        if ("direct".equals(c.getType())) {
            // 单聊未读仍以 pm_message.read_at 为准，同步置位，保证 /threads 与 /unread-count 口径一致
            messageMapper.update(null, new LambdaUpdateWrapper<Message>()
                    .eq(Message::getConversationId, conversationId)
                    .eq(Message::getToId, cu.id())
                    .isNull(Message::getReadAt)
                    .isNull(Message::getDeletedAt)
                    .eq(Message::getReviewStatus, "approved")
                    .set(Message::getReadAt, now));
        }

        Map<Long, Problem> problems = loadProblems(rows.stream().map(Message::getProblemId).toList());
        List<MessageVO> items = rows.stream()
                .map(m -> toVO(m, problems.get(m.getProblemId()), cu.id()))
                .collect(Collectors.toCollection(ArrayList::new));

        ConversationMessagePageVO vo = new ConversationMessagePageVO();
        vo.setItems(items);
        vo.setNextCursor(nextCursor);
        vo.setHasMore(hasMore);
        return vo;
    }

    // ------------------------------------------------------------------
    // 写：发消息
    // ------------------------------------------------------------------

    /**
     * 统一会话发信入口（POST /api/messages/conversations/{id}/messages）。
     * 单聊委托回 {@link MessageService#send}（旧链路行为不变），群聊走本类完整审核链路。
     */
    @Transactional
    public MessageVO sendToConversation(Long conversationId, SendMessageRequest req) {
        CurrentUser cu = AuthUtils.requireUser();
        PmConversation c = requireConversation(conversationId);
        // 先成员后权限：非成员一律 404，不泄露会话存在性（权限点 403 会暴露“资源存在但无权”）
        requireMembership(conversationId, cu.id());
        PermissionService.require(PermKeys.MESSAGE_SEND, "请登录后发送私信");

        if ("direct".equals(c.getType())) {
            // 找对端成员，复用既有单聊发送链路（限流 / 审核 / QQ 转发行为完全不变）
            Long otherId = memberMapper.selectList(new LambdaQueryWrapper<PmConversationMember>()
                            .eq(PmConversationMember::getConversationId, conversationId)
                            .ne(PmConversationMember::getUserId, cu.id())
                            .last("limit 1"))
                    .stream().findFirst().map(PmConversationMember::getUserId).orElse(null);
            if (otherId == null) {
                throw new ResourceNotFoundException("会话不存在");
            }
            SendMessageRequest delegated = new SendMessageRequest();
            delegated.setToUserId(otherId);
            delegated.setContent(req == null ? null : req.getContent());
            delegated.setProblemId(req == null ? null : req.getProblemId());
            delegated.setFileId(req == null ? null : req.getFileId());
            return messageService.send(delegated);
        }
        return sendGroupMessage(cu, c, req);
    }

    /** 群聊发消息：完整复刻单聊的闸门与审核链路，不得绕过。 */
    private MessageVO sendGroupMessage(CurrentUser cu, PmConversation conv, SendMessageRequest req) {
        Long convId = conv.getId();
        MuteGuard.check(cu.id(), MuteScope.PM);
        RateLimitGuard.check(cu.id(), RateScope.PM);

        String content = req == null || req.getContent() == null ? "" : req.getContent().trim();
        Long fileId = normalizeId(req == null ? null : req.getFileId());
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
            // 刷屏限流：对象标识带会话 id，不同群互不串
            SpamGuardFacade.check(cu.id(), MuteScope.PM, "conv:" + convId, content);
        }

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

        Long problemId = normalizeId(req == null ? null : req.getProblemId());
        Problem problem = null;
        if (problemId != null) {
            problem = problemMapper.selectById(problemId);
            if (problem == null || Boolean.TRUE.equals(problem.getDeleted())) {
                throw new IllegalArgumentException("关联题目不存在：id=" + problemId);
            }
        }

        // 送审范围：发件人年级 / 群主（收件代理）年级，任一命中即送，fail-open
        User fromUserRow = userMapper.selectById(cu.id());
        User ownerRow = conv.getOwnerId() == null ? null : userMapper.selectById(conv.getOwnerId());
        Long fromGradeId = fromUserRow == null ? null : fromUserRow.getGradeId();
        Long ownerGradeId = ownerRow == null ? null : ownerRow.getGradeId();
        boolean auditScope = !content.isEmpty() && pmAuditService.inScope(fromGradeId, ownerGradeId);
        AuditDispatcher.Verdict verdict = auditScope ? pmAuditService.audit(cu.id(), content) : null;
        boolean pendingReview = verdict != null && verdict.requiresReview();

        Message m = new Message();
        m.setFromId(cu.id());
        m.setToId(conv.getOwnerId());
        m.setConversationId(convId);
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
        if (hasFile) {
            m.setFileId(fileId);
            m.setFileName(userFile.getFileName());
            m.setFileSize(userFile.getSizeBytes());
        }
        m.setReadAt(null);
        messageMapper.insert(m);
        touch(convId, m.getCreatedAt());

        Message saved = messageMapper.selectById(m.getId());
        final String fwdContent = MessageServiceSupport.buildForwardContent(content, hasFile, userFile);
        final Long fwdFileId = hasFile ? userFile.getId() : null;
        final String fwdFileName = userFile == null ? null : userFile.getFileName();
        final boolean fwdIsImage = userFile != null && MessageServiceSupport.isImageMime(userFile.getMime());
        final String groupTitle = conv.getTitle();
        final String fromName = fromUserRow != null ? fromUserRow.getUsername() : String.valueOf(cu.id());

        if (pendingReview) {
            // 待审不转发 QQ；AI 复审放行后补发（带群名前缀）
            final Long mid = saved.getId();
            pmAuditService.submitAiSecondOpinion(mid, content, verdict, () -> {
                try {
                    pmForwardService.forwardGroupMessage(groupTitle, cu.id(), fromName,
                            fwdContent, fwdFileId, fwdFileName, fwdIsImage);
                } catch (Exception ignore) {
                    // fail-open
                }
            });
            MessageVO vo = toVO(saved, problem, cu.id());
            vo.setPendingReview(true);
            return vo;
        }

        try {
            pmForwardService.forwardGroupMessage(groupTitle, cu.id(), fromName,
                    fwdContent, fwdFileId, fwdFileName, fwdIsImage);
        } catch (Exception ignore) {
            // 转发失败绝不影响发信
        }
        return toVO(saved, problem, cu.id());
    }

    // ------------------------------------------------------------------
    // 写：群管理（仅站长硬身份）
    // ------------------------------------------------------------------

    /** 建群（仅站长本人）。站长自动入群并为群主。 */
    @Transactional
    public ConversationDetailVO createGroup(CreateGroupRequest req) {
        CurrentUser cu = AuthUtils.requireUser();
        requireSiteOwner(cu);

        if (req == null) {
            throw new IllegalArgumentException("请求体不能为空");
        }
        String title = req.getTitle() == null ? "" : req.getTitle().trim();
        if (title.isEmpty()) {
            throw new IllegalArgumentException("群名不能为空");
        }
        if (title.length() > MAX_TITLE_LENGTH) {
            throw new IllegalArgumentException("群名不能超过 " + MAX_TITLE_LENGTH + " 字符");
        }

        Set<Long> ids = new LinkedHashSet<>();
        if (req.getMemberIds() != null) {
            for (Long id : req.getMemberIds()) {
                if (id != null && id > 0 && !id.equals(cu.id())) {
                    ids.add(id);
                }
            }
        }
        if (ids.size() > MAX_MEMBERS) {
            throw new IllegalArgumentException("单次拉人不能超过 " + MAX_MEMBERS + " 人");
        }
        if (!ids.isEmpty()) {
            List<User> users = userMapper.selectBatchIds(ids);
            if (users.size() != ids.size()) {
                throw new IllegalArgumentException("部分用户不存在");
            }
        }

        PmConversation c = new PmConversation();
        c.setType("group");
        c.setTitle(title);
        c.setOwnerId(cu.id());
        c.setDeleted(false);
        c.setLastMessageAt(OffsetDateTime.now());
        conversationMapper.insert(c);

        OffsetDateTime now = OffsetDateTime.now();
        insertMember(c.getId(), cu.id(), now);
        for (Long uid : ids) {
            insertMember(c.getId(), uid, now);
        }
        log.info("站长建群: id={} title={} members={}", c.getId(), title, ids.size() + 1);
        return getDetail(c.getId());
    }

    /** 拉人进群（仅站长本人）。 */
    @Transactional
    public ConversationDetailVO addMembers(Long conversationId, GroupMemberRequest req) {
        CurrentUser cu = AuthUtils.requireUser();
        requireSiteOwner(cu);
        PmConversation c = requireGroup(conversationId);

        Set<Long> ids = new LinkedHashSet<>();
        if (req != null && req.getUserIds() != null) {
            for (Long id : req.getUserIds()) {
                if (id != null && id > 0) {
                    ids.add(id);
                }
            }
        }
        if (ids.isEmpty()) {
            throw new IllegalArgumentException("userIds 不能为空");
        }
        List<User> users = userMapper.selectBatchIds(ids);
        if (users.size() != ids.size()) {
            throw new IllegalArgumentException("部分用户不存在");
        }
        long current = memberMapper.selectCount(new LambdaQueryWrapper<PmConversationMember>()
                .eq(PmConversationMember::getConversationId, conversationId));
        if (current + ids.size() > MAX_MEMBERS + 1) {
            throw new IllegalArgumentException("群成员不能超过 " + MAX_MEMBERS + " 人");
        }
        OffsetDateTime now = OffsetDateTime.now();
        for (Long uid : ids) {
            insertMember(conversationId, uid, now);
        }
        return getDetail(conversationId);
    }

    /** 移出成员（仅站长本人；群主不可被移出）。 */
    @Transactional
    public void removeMember(Long conversationId, Long userId) {
        CurrentUser cu = AuthUtils.requireUser();
        requireSiteOwner(cu);
        PmConversation c = requireGroup(conversationId);
        if (userId == null) {
            throw new IllegalArgumentException("userId 不能为空");
        }
        if (c.getOwnerId() != null && c.getOwnerId().equals(userId)) {
            throw new IllegalArgumentException("不能移出群主");
        }
        int deleted = memberMapper.delete(new LambdaQueryWrapper<PmConversationMember>()
                .eq(PmConversationMember::getConversationId, conversationId)
                .eq(PmConversationMember::getUserId, userId));
        if (deleted == 0) {
            throw new ResourceNotFoundException("成员不存在");
        }
        log.info("站长移出群成员: conv={} uid={}", conversationId, userId);
    }

    /** 主动退群（站长除外）。 */
    @Transactional
    public void leaveGroup(Long conversationId) {
        CurrentUser cu = AuthUtils.requireUser();
        requireGroup(conversationId);
        if (isSiteOwner(cu)) {
            throw new IllegalArgumentException("站长不能退出群聊");
        }
        int deleted = memberMapper.delete(new LambdaQueryWrapper<PmConversationMember>()
                .eq(PmConversationMember::getConversationId, conversationId)
                .eq(PmConversationMember::getUserId, cu.id()));
        if (deleted == 0) {
            throw new ResourceNotFoundException("会话不存在");
        }
    }

    /**
     * 解散群聊（软删除，仅站长本人）。
     *
     * <p>仅把 {@code pm_conversation.deleted} 置为 {@code true}：群随即从所有成员的会话
     * 列表消失（列表 SQL 过滤 deleted=false），详情 / 历史 / 收发消息因
     * {@link #requireConversation} 过滤已删会话而返回 404。成员关系与历史消息全部留库，
     * 不做物理删除，便于审计与后续恢复。</p>
     */
    @Transactional
    public void dissolveGroup(Long conversationId) {
        CurrentUser cu = AuthUtils.requireUser();
        requireSiteOwner(cu);
        PmConversation c = requireGroup(conversationId);
        int rows = conversationMapper.update(null,
                new LambdaUpdateWrapper<PmConversation>()
                        .eq(PmConversation::getId, c.getId())
                        .eq(PmConversation::getDeleted, false)
                        .set(PmConversation::getDeleted, true));
        if (rows == 0) {
            throw new ResourceNotFoundException("会话不存在");
        }
        log.info("站长解散群聊(软删): conv={} title={}", c.getId(), c.getTitle());
    }

    // ------------------------------------------------------------------
    // 单聊会话维护（供 MessageService 调用）
    // ------------------------------------------------------------------

    /** 找或建两个用户之间的单聊会话（幂等，可并发重入）。 */
    @Transactional
    public Long findOrCreateDirect(Long a, Long b) {
        if (a == null || b == null || a.equals(b)) {
            throw new IllegalArgumentException("单聊会话双方不能为空且不能相同");
        }
        PmConversation existing = conversationMapper.selectDirectByPair(a, b);
        if (existing != null) {
            return existing.getId();
        }
        try {
            PmConversation c = new PmConversation();
            c.setType("direct");
            c.setDeleted(false);
            c.setLastMessageAt(OffsetDateTime.now());
            conversationMapper.insert(c);
            OffsetDateTime now = OffsetDateTime.now();
            insertMember(c.getId(), a, now);
            insertMember(c.getId(), b, now);
            return c.getId();
        } catch (DuplicateKeyException e) {
            // 并发下另一线程已建好：重查
            PmConversation again = conversationMapper.selectDirectByPair(a, b);
            if (again != null) {
                return again.getId();
            }
            throw e;
        }
    }

    /**
     * 单聊会话标记已读（仅在会话已存在时更新成员 last_read_at，不主动建会话）。
     * 供旧接口 GET /api/messages/with/{userId} 同步会话口径用。
     */
    @Transactional
    public void markDirectReadIfExists(Long me, Long other) {
        PmConversation c = conversationMapper.selectDirectByPair(me, other);
        if (c == null) {
            return;
        }
        memberMapper.update(null, new LambdaUpdateWrapper<PmConversationMember>()
                .eq(PmConversationMember::getConversationId, c.getId())
                .eq(PmConversationMember::getUserId, me)
                .set(PmConversationMember::getLastReadAt, OffsetDateTime.now()));
    }

    /** 维护会话最后消息时间。 */
    public void touch(Long conversationId, OffsetDateTime at) {
        if (conversationId == null) {
            return;
        }
        conversationMapper.update(null, new LambdaUpdateWrapper<PmConversation>()
                .eq(PmConversation::getId, conversationId)
                .set(PmConversation::getLastMessageAt, at == null ? OffsetDateTime.now() : at));
    }

    /** 群聊未读数（单聊未读仍由 MessageService 旧口径统计）。 */
    public long groupUnread(Long me) {
        if (me == null) {
            return 0L;
        }
        return conversationMapper.countGroupUnread(me);
    }

    // ------------------------------------------------------------------
    // 内部
    // ------------------------------------------------------------------

    /** 站长硬身份：id=2 且 users.is_owner=true 双条件，不看角色权限点。 */
    private void requireSiteOwner(CurrentUser cu) {
        if (!isSiteOwner(cu)) {
            throw new AccessDeniedException("仅站长本人可执行该操作");
        }
    }

    private boolean isSiteOwner(CurrentUser cu) {
        if (cu == null || !SITE_OWNER_ID.equals(cu.id())) {
            return false;
        }
        User u = userMapper.selectById(cu.id());
        return u != null && Boolean.TRUE.equals(u.getIsOwner());
    }

    private PmConversation requireConversation(Long id) {
        if (id == null) {
            throw new ResourceNotFoundException("会话不存在");
        }
        PmConversation c = conversationMapper.selectById(id);
        if (c == null || Boolean.TRUE.equals(c.getDeleted())) {
            throw new ResourceNotFoundException("会话不存在");
        }
        return c;
    }

    private PmConversation requireGroup(Long id) {
        PmConversation c = requireConversation(id);
        if (!"group".equals(c.getType())) {
            throw new IllegalArgumentException("该会话不是群聊");
        }
        return c;
    }

    /** 成员校验；非成员一律 404，不泄露会话存在性。 */
    private PmConversationMember requireMembership(Long conversationId, Long userId) {
        PmConversationMember m = memberMapper.selectOne(new LambdaQueryWrapper<PmConversationMember>()
                .eq(PmConversationMember::getConversationId, conversationId)
                .eq(PmConversationMember::getUserId, userId)
                .last("limit 1"));
        if (m == null) {
            throw new ResourceNotFoundException("会话不存在");
        }
        return m;
    }

    private void insertMember(Long conversationId, Long userId, OffsetDateTime joinedAt) {
        try {
            PmConversationMember m = new PmConversationMember();
            m.setConversationId(conversationId);
            m.setUserId(userId);
            m.setJoinedAt(joinedAt);
            m.setMuted(false);
            memberMapper.insert(m);
        } catch (DuplicateKeyException ignore) {
            // 已在群内：幂等跳过
        }
    }

    private Map<Long, Problem> loadProblems(List<Long> problemIds) {
        Set<Long> ids = new LinkedHashSet<>();
        for (Long id : problemIds) {
            if (id != null) {
                ids.add(id);
            }
        }
        if (ids.isEmpty()) {
            // 用 HashMap 而非 Map.of：下游会以 problemId=null 调 get，不可变 Map 不允许 null 键会 NPE
            return new HashMap<>();
        }
        return new HashMap<>(problemMapper.selectBatchIds(ids).stream()
                .filter(p -> !Boolean.TRUE.equals(p.getDeleted()))
                .collect(Collectors.toMap(Problem::getId, p -> p)));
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

    private static Long normalizeId(Long id) {
        if (id == null || id <= 0L) {
            return null;
        }
        return id;
    }
}
