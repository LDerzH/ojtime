package com.ojtime.web.message;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.ojtime.web.audit.Audit;
import com.ojtime.web.auth.AuthUtils;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.auth.perm.PermissionService;
import com.ojtime.web.common.ResourceNotFoundException;
import com.ojtime.web.message.dto.AdminPmMessageVO;
import com.ojtime.web.message.dto.AdminPmPageVO;
import com.ojtime.web.message.dto.AdminThreadPageVO;
import com.ojtime.web.message.dto.AdminThreadVO;
import com.ojtime.web.message.entity.Message;
import com.ojtime.web.message.mapper.MessageMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * 私信管理服务（阶段99，管理员专属）。
 *
 * <p>权限点：查看全部私信 {@link PermKeys#PM_VIEW}、软删 {@link PermKeys#PM_DELETE}、
 * 恢复 {@link PermKeys#PM_RESTORE}（均管理员专属）。</p>
 *
 * <p>软删用 {@code pm_message.deleted_at / deleted_by} 原地标记：普通读接口
 * （{@link MessageService} 的会话列表 / 对话 / 未读数，以及 {@code MessageMapper.selectThreads}）
 * 一律过滤 {@code deleted_at IS NULL}；管理员走本类的管理视角查询（默认也过滤，
 * {@code includeDeleted=true} 才含已删）。</p>
 */
@Service
public class PmAdminService {

    /** 回收站保留期（天）；超过由 {@code PmCleanupJob} 物理清理。 */
    public static final int RETENTION_DAYS = 90;

    private final MessageMapper messageMapper;

    public PmAdminService(MessageMapper messageMapper) {
        this.messageMapper = messageMapper;
    }

    // ------------------------------------------------------------------
    // 写：软删 / 恢复 / 清理
    // ------------------------------------------------------------------

    /** 软删私信（{@code pm.delete}）。 */
    @Audit(action = "pm.delete", targetType = "pm", idArg = 0)
    @Transactional
    public void softDelete(Long id) {
        PermissionService.require(PermKeys.PM_DELETE, "无权限删除私信");
        Message m = messageMapper.selectById(id);
        if (m == null) {
            throw new ResourceNotFoundException("私信不存在: id=" + id);
        }
        if (m.getDeletedAt() != null) {
            return; // 已软删，幂等
        }
        m.setDeletedAt(OffsetDateTime.now());
        m.setDeletedBy(AuthUtils.requireUser().id());
        messageMapper.updateById(m);
    }

    /** 恢复私信（{@code pm.restore}）：清空软删标记。 */
    @Audit(action = "pm.restore", targetType = "pm", idArg = 0)
    @Transactional
    public void restore(Long id) {
        PermissionService.require(PermKeys.PM_RESTORE, "无权限恢复私信");
        Message m = messageMapper.selectById(id);
        if (m == null) {
            throw new ResourceNotFoundException("私信不存在: id=" + id);
        }
        // 需显式 set null：MyBatis-Plus 默认 NOT_NULL 策略会跳过 null 字段
        messageMapper.update(null, new LambdaUpdateWrapper<Message>()
                .eq(Message::getId, id)
                .set(Message::getDeletedAt, null)
                .set(Message::getDeletedBy, null));
    }

    /**
     * 物理清理「软删超过 {@code days} 天」的私信（供回收站清理任务调用，无权限校验）。
     *
     * @return 删除条数
     */
    @Audit(action = "pm.purge", targetType = "pm")
    @Transactional
    public int purgeBefore(int days) {
        OffsetDateTime cutoff = OffsetDateTime.now().minusDays(Math.max(0, days));
        return messageMapper.delete(new LambdaQueryWrapper<Message>()
                .isNotNull(Message::getDeletedAt)
                .lt(Message::getDeletedAt, cutoff));
    }

    // ------------------------------------------------------------------
    // 读：管理视角（均需 pm.view）
    // ------------------------------------------------------------------

    /** 全部会话（分页；可选按 userId 过滤为其参与的会话）。 */
    public AdminThreadPageVO threads(Long userId, long page, long size) {
        PermissionService.require(PermKeys.PM_VIEW, "无权限查看私信");
        long p = Math.max(1, page);
        long s = Math.min(Math.max(1, size), 200);
        long total = messageMapper.countAllThreads(userId);
        List<AdminThreadVO> items = messageMapper.selectAllThreads(userId, s, (p - 1) * s);
        AdminThreadPageVO vo = new AdminThreadPageVO();
        vo.setTotal(total);
        vo.setPage(p);
        vo.setSize(s);
        vo.setItems(items);
        return vo;
    }

    /** 任意两人对话（分页，时间降序，最新在前）；默认过滤软删，{@code includeDeleted=true} 含已删。 */
    public AdminPmPageVO with(Long a, Long b, boolean includeDeleted, long page, long size) {
        PermissionService.require(PermKeys.PM_VIEW, "无权限查看私信");
        if (a == null || b == null) {
            throw new IllegalArgumentException("用户 id 不能为空");
        }
        long p = Math.max(1, page);
        long s = Math.min(Math.max(1, size), 200);
        long total = messageMapper.countPairMessages(a, b, includeDeleted);
        List<AdminPmMessageVO> items =
                messageMapper.selectPairMessages(a, b, includeDeleted, s, (p - 1) * s);
        AdminPmPageVO vo = new AdminPmPageVO();
        vo.setTotal(total);
        vo.setPage(p);
        vo.setSize(s);
        vo.setItems(items);
        return vo;
    }

    /** 回收站：仅列已软删私信（分页，按软删时间倒序）。 */
    public AdminPmPageVO recycle(long page, long size) {
        PermissionService.require(PermKeys.PM_VIEW, "无权限查看私信");
        long p = Math.max(1, page);
        long s = Math.min(Math.max(1, size), 200);
        long total = messageMapper.countRecycle();
        List<AdminPmMessageVO> items = messageMapper.selectRecycle(s, (p - 1) * s);
        AdminPmPageVO vo = new AdminPmPageVO();
        vo.setTotal(total);
        vo.setPage(p);
        vo.setSize(s);
        vo.setItems(items);
        return vo;
    }
}
