package com.ojtime.web.solution;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.ojtime.web.audit.Audit;
import com.ojtime.web.audit.AuditContext;
import com.ojtime.web.auth.AuthUtils;
import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.auth.perm.PermissionService;
import com.ojtime.web.common.ResourceNotFoundException;
import com.ojtime.web.limit.ContentLimitService;
import com.ojtime.web.limit.LimitSettings;
import com.ojtime.web.message.mute.MuteGuard;
import com.ojtime.web.message.mute.MuteScope;
import com.ojtime.web.notify.ReplyNotifier;
import com.ojtime.web.ratelimit.RateLimitGuard;
import com.ojtime.web.ratelimit.RateScope;
import com.ojtime.web.sensitive.SensitiveGuard;
import com.ojtime.web.spam.SpamGuardFacade;
import com.ojtime.web.solution.dto.SolutionReplyRequest;
import com.ojtime.web.solution.dto.SolutionReplyVO;
import com.ojtime.web.solution.entity.Solution;
import com.ojtime.web.solution.entity.SolutionReply;
import com.ojtime.web.solution.mapper.SolutionReplyMapper;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 题解「回复 / 楼中楼」（完全对齐讨论区 {@code DiscussionReplyService} 的结构与体验）。
 *
 * <ul>
 *   <li>创建：{@code solution.post}（所有登录用户）；parentId 必须存在且属于本题解。</li>
 *   <li>编辑 / 删除：回复作者本人 或 {@code solution.moderate}（软删）。</li>
 *   <li>作者名 / 父回复作者名统一走 {@link SolutionService#loadAuthorNames} 的实名展示名逻辑。</li>
 * </ul>
 */
@Service
public class SolutionReplyService {

    /** 回复正文硬上限（与题解正文一致）。 */
    private static final int MAX_CONTENT_LENGTH = 65535;

    private final com.ojtime.web.clazz.CampusScope campusScope;
    private final SolutionReplyMapper solutionReplyMapper;
    private final SolutionService solutionService;
    private final ReplyNotifier replyNotifier;

    public SolutionReplyService(SolutionReplyMapper solutionReplyMapper,
                                SolutionService solutionService,
                                ReplyNotifier replyNotifier,
                                com.ojtime.web.clazz.CampusScope campusScope) {
        this.campusScope = campusScope;
        this.solutionReplyMapper = solutionReplyMapper;
        this.solutionService = solutionService;
        this.replyNotifier = replyNotifier;
    }

    /** 组装某题解的回复列表（未软删；创建时间升序）。 */
    public List<SolutionReplyVO> listForSolution(Long solutionId) {
        List<SolutionReply> replies = solutionReplyMapper.selectList(
                new LambdaQueryWrapper<SolutionReply>()
                        .eq(SolutionReply::getSolutionId, solutionId)
                        .eq(SolutionReply::getDeleted, false)
                        .orderByAsc(SolutionReply::getCreatedAt)
                        .orderByAsc(SolutionReply::getId));

        Set<Long> uids = new LinkedHashSet<>();
        replies.forEach(r -> uids.add(r.getAuthorId()));
        // 批量取被引用的父回复（含已软删，供降级显示），避免 N+1
        Map<Long, SolutionReply> parents = loadParents(
                replies.stream().map(SolutionReply::getParentId).toList());
        parents.values().forEach(p -> uids.add(p.getAuthorId()));
        Map<Long, String> names = solutionService.loadAuthorNames(new ArrayList<>(uids));

        List<SolutionReplyVO> out = new ArrayList<>();
        for (SolutionReply r : replies) {
            SolutionReplyVO vo = baseVO(r, names);
            applyParent(vo, r.getParentId(), parents, names);
            out.add(vo);
        }
        return out;
    }

    /** 回复（solution.post）。 */
    @Audit(action = "solution.reply.create", targetType = "solution_reply", idArg = 0)
    @Transactional
    public SolutionReplyVO createReply(Long id, SolutionReplyRequest req) {
        CurrentUser cu = PermissionService.require(PermKeys.SOLUTION_POST, "请登录后回复");
        MuteGuard.check(cu.id(), MuteScope.SOLUTION);
        RateLimitGuard.check(cu.id(), RateScope.POST);
        Solution sol = solutionService.requireVisible(id);

        String content = req == null ? null : req.getContent();
        if (content == null || content.isBlank()) {
            throw new IllegalArgumentException("回复内容不能为空");
        }
        if (content.length() > MAX_CONTENT_LENGTH) {
            throw new IllegalArgumentException("回复过长");
        }
        ContentLimitService.check(LimitSettings.SOLUTION_CONTENT, content);
        content = SensitiveGuard.check(cu.id(), MuteScope.SOLUTION, content);
        // 刷屏限流（纯行为判断：同人 → 同一题解 → 窗口内重复回复）
        SpamGuardFacade.check(cu.id(), MuteScope.SOLUTION, String.valueOf(id), content);

        // 「回复某条回复」：校验 parentId 存在、属于本题解、未删除
        Long parentId = req.getParentId();
        Long parentAuthorId = null;
        if (parentId != null) {
            SolutionReply parent = solutionReplyMapper.selectById(parentId);
            if (parent == null) {
                throw new ResourceNotFoundException("被回复的回复不存在: id=" + parentId);
            }
            if (!id.equals(parent.getSolutionId())) {
                throw new IllegalArgumentException("被回复的回复不属于本题解");
            }
            if (Boolean.TRUE.equals(parent.getDeleted())) {
                throw new IllegalArgumentException("被回复的回复已删除");
            }
            parentAuthorId = parent.getAuthorId();
        }

        SolutionReply r = new SolutionReply();
        r.setSolutionId(id);
        r.setContent(content);
        r.setAuthorId(cu.id());
        r.setParentId(parentId);
        r.setDeleted(false);
        solutionReplyMapper.insert(r);

        // 回复站内信通知（全站）：题解作者 + 被回复回复作者（去重、排除自己）；fail-open、提交后执行
        replyNotifier.notifyReply("题解", sol.getTitle(), "/solutions/" + id, content,
                cu.id(), sol.getAuthorId(), parentAuthorId);

        return toVO(solutionReplyMapper.selectById(r.getId()));
    }

    /** 编辑回复（回复作者本人 或 solution.moderate，含楼中楼）。 */
    @Audit(action = "solution.reply.update", targetType = "solution_reply", idArg = 1)
    @Transactional
    public SolutionReplyVO updateReply(Long id, Long replyId, SolutionReplyRequest req) {
        CurrentUser cu = AuthUtils.requireUser();
        SolutionReply r = requireReply(id, replyId);
        boolean author = r.getAuthorId() != null && r.getAuthorId().equals(cu.id());
        if (!author && !(PermissionService.has(cu, PermKeys.SOLUTION_MODERATE)
                && campusScope.coversAuthor(cu, r.getAuthorId(), PermKeys.SOLUTION_MODERATE_SCHOOL))) {
            throw new AccessDeniedException("无权编辑该回复");
        }
        // 作者编辑自己的回复同样受禁言约束（版主审核编辑不受限）
        if (author) {
            MuteGuard.check(cu.id(), MuteScope.SOLUTION);
        }
        String content = req == null ? null : req.getContent();
        if (content == null || content.isBlank()) {
            throw new IllegalArgumentException("回复内容不能为空");
        }
        if (content.length() > MAX_CONTENT_LENGTH) {
            throw new IllegalArgumentException("回复过长");
        }
        ContentLimitService.check(LimitSettings.SOLUTION_CONTENT, content);
        AuditContext.before(r);
        content = SensitiveGuard.check(cu.id(), MuteScope.SOLUTION, content);
        r.setContent(content);
        solutionReplyMapper.updateById(r);
        return toVO(solutionReplyMapper.selectById(replyId));
    }

    /** 删除回复（回复作者 或 solution.moderate；软删）。 */
    @Audit(action = "solution.reply.delete", targetType = "solution_reply", idArg = 1)
    @Transactional
    public void deleteReply(Long id, Long replyId) {
        CurrentUser cu = AuthUtils.requireUser();
        SolutionReply r = requireReply(id, replyId);
        if (!r.getAuthorId().equals(cu.id())
                && !(PermissionService.has(cu, PermKeys.SOLUTION_MODERATE)
                    && campusScope.coversAuthor(cu, r.getAuthorId(), PermKeys.SOLUTION_MODERATE_SCHOOL))) {
            throw new AccessDeniedException("无权删除该回复");
        }
        AuditContext.before(r);
        r.setDeleted(true);
        solutionReplyMapper.updateById(r);
    }

    // ------------------------------------------------------------------
    // 内部
    // ------------------------------------------------------------------

    /** 取未软删且属于该题解的回复，否则 404。 */
    private SolutionReply requireReply(Long solutionId, Long replyId) {
        SolutionReply r = solutionReplyMapper.selectById(replyId);
        if (r == null || Boolean.TRUE.equals(r.getDeleted())
                || !solutionId.equals(r.getSolutionId())) {
            throw new ResourceNotFoundException("回复不存在: id=" + replyId);
        }
        return r;
    }

    private SolutionReplyVO toVO(SolutionReply saved) {
        Map<Long, String> names = solutionService.loadAuthorNames(List.of(saved.getAuthorId()));
        SolutionReplyVO vo = baseVO(saved, names);
        applyParent(vo, saved.getParentId());
        return vo;
    }

    private SolutionReplyVO baseVO(SolutionReply r, Map<Long, String> names) {
        SolutionReplyVO vo = new SolutionReplyVO();
        vo.setId(r.getId());
        vo.setContent(r.getContent());
        vo.setAuthorId(r.getAuthorId());
        vo.setAuthorName(names.get(r.getAuthorId()));
        vo.setCreatedAt(r.getCreatedAt());
        return vo;
    }

    /** 批量取被引用的父回复（含已软删，供降级显示）。 */
    private Map<Long, SolutionReply> loadParents(Collection<Long> parentIds) {
        Set<Long> ids = new LinkedHashSet<>();
        for (Long pid : parentIds) {
            if (pid != null) {
                ids.add(pid);
            }
        }
        Map<Long, SolutionReply> map = new HashMap<>();
        if (ids.isEmpty()) {
            return map;
        }
        for (SolutionReply p : solutionReplyMapper.selectBatchIds(ids)) {
            map.put(p.getId(), p);
        }
        return map;
    }

    /** 批量场景下填充父回复引用字段（父回复已删/不存在时留空，前端降级显示）。 */
    private void applyParent(SolutionReplyVO vo, Long parentId,
                             Map<Long, SolutionReply> parents, Map<Long, String> names) {
        vo.setParentId(parentId);
        if (parentId == null) {
            return;
        }
        SolutionReply p = parents.get(parentId);
        if (p == null || Boolean.TRUE.equals(p.getDeleted())) {
            return;
        }
        vo.setParentAuthorId(p.getAuthorId());
        vo.setParentAuthorName(names.get(p.getAuthorId()));
        vo.setParentExcerpt(excerpt(p.getContent()));
    }

    /** 单条填充父回复引用字段（创建 / 编辑后返回的 VO）。 */
    private void applyParent(SolutionReplyVO vo, Long parentId) {
        vo.setParentId(parentId);
        if (parentId == null) {
            return;
        }
        SolutionReply p = solutionReplyMapper.selectById(parentId);
        if (p == null || Boolean.TRUE.equals(p.getDeleted())) {
            return;
        }
        vo.setParentAuthorId(p.getAuthorId());
        vo.setParentAuthorName(
                solutionService.loadAuthorNames(List.of(p.getAuthorId())).get(p.getAuthorId()));
        vo.setParentExcerpt(excerpt(p.getContent()));
    }

    /** 摘要：压平空白并截断至 80 字（超出补省略号）。 */
    private static String excerpt(String content) {
        if (content == null) {
            return null;
        }
        String s = content.replaceAll("\\s+", " ").trim();
        return s.length() > 80 ? s.substring(0, 80) + "…" : s;
    }
}
