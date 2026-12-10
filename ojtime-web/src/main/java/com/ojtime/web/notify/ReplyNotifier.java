package com.ojtime.web.notify;

import com.ojtime.web.message.entity.Message;
import com.ojtime.web.message.mapper.MessageMapper;
import com.ojtime.web.record.entity.User;
import com.ojtime.web.record.mapper.UserMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.LinkedHashSet;
import java.util.Set;

/**
 * 讨论区 / 题解「回复」站内信通知（全站）。
 *
 * <p>语义：有人回复时，给被通知人发一条系统私信：</p>
 * <ul>
 *   <li>回复主帖 / 题解 → 通知主帖（题解）作者；</li>
 *   <li>回复某条回复（含楼中楼）→ 通知该回复作者，<b>并</b>通知主帖（题解）作者；</li>
 *   <li>去重、排除回复者本人。</li>
 * </ul>
 *
 * <p>发件人取系统账号（admin id=1，{@link #SYSTEM_USER_ID}），与审计告警等系统私信口径一致；
 * 正文里的「发信人名」用<b>用户名</b>（不用实名，避免真名泄露给普通学生）。</p>
 *
 * <p><b>fail-open</b>：写私信安排在业务事务<b>提交后</b>执行，且全程 try/catch 吞异常，
 * 绝不因通知失败影响回复本身。直接写 {@code pm_message}（绕过 {@code MessageService}），
 * 因此<b>不会</b>触发「私信转发到 QQ」（如需转发另开任务）。</p>
 */
@Service
public class ReplyNotifier {

    private static final Logger log = LoggerFactory.getLogger(ReplyNotifier.class);

    /** 系统发件人 users.id（admin id=1 = 系统账号，同 {@code MuteService.SYSTEM_USER_ID}）。 */
    public static final long SYSTEM_USER_ID = 1L;

    /** 摘要截断长度。 */
    private static final int EXCERPT_MAX = 60;

    private final MessageMapper messageMapper;
    private final UserMapper userMapper;

    public ReplyNotifier(MessageMapper messageMapper, UserMapper userMapper) {
        this.messageMapper = messageMapper;
        this.userMapper = userMapper;
    }

    /**
     * 通知「回复」事件（业务事务提交后执行，fail-open）。
     *
     * @param kindLabel      内容类型标签，如「讨论」「题解」
     * @param title          主帖 / 题解标题
     * @param contentUrl     跳转路径，如 {@code /discussions/12}
     * @param replyContent   回复正文（用于摘要）
     * @param replierId      回复者 users.id
     * @param mainAuthorId   主帖 / 题解作者 users.id（可空）
     * @param parentAuthorId 被回复的那条回复的作者 users.id（可空；回复主帖时为空）
     */
    public void notifyReply(String kindLabel, String title, String contentUrl, String replyContent,
                            Long replierId, Long mainAuthorId, Long parentAuthorId) {
        try {
            if (replierId == null) {
                return;
            }
            Set<Long> targets = new LinkedHashSet<>();
            if (mainAuthorId != null) {
                targets.add(mainAuthorId);
            }
            if (parentAuthorId != null) {
                targets.add(parentAuthorId);
            }
            targets.remove(replierId);
            targets.removeIf(id -> id == null || id <= 0 || id == SYSTEM_USER_ID);
            if (targets.isEmpty()) {
                return;
            }
            final String kind = kindLabel == null ? "讨论" : kindLabel;
            final String safeTitle = (title == null || title.isBlank()) ? "（无标题）" : title.trim();
            final String excerpt = excerpt(replyContent);
            final String url = contentUrl == null ? "" : contentUrl;
            final Long replier = replierId;

            Runnable task = () -> doNotify(kind, safeTitle, url, excerpt, replier, targets);
            if (TransactionSynchronizationManager.isSynchronizationActive()) {
                TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                    @Override
                    public void afterCommit() {
                        task.run();
                    }
                });
            } else {
                task.run();
            }
        } catch (Exception e) {
            log.warn("回复站内信通知登记失败（忽略）: err={}", e.toString());
        }
    }

    /** 系统账号发送的站内信（审核结果通知等）。 */
    public void notifySystem(Long toUserId, String body) {
        try {
            if (toUserId == null || toUserId <= 0 || toUserId == SYSTEM_USER_ID) {
                return;
            }
            Runnable task = () -> {
                try {
                    Message m = new Message();
                    m.setFromId(SYSTEM_USER_ID);
                    m.setToId(toUserId);
                    m.setContent(body);
                    messageMapper.insert(m);
                } catch (Exception e) {
                    log.warn("系统站内信写入失败（忽略）: to={} err={}", toUserId, e.toString());
                }
            };
            if (TransactionSynchronizationManager.isSynchronizationActive()) {
                TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                    @Override
                    public void afterCommit() {
                        task.run();
                    }
                });
            } else {
                task.run();
            }
        } catch (Exception e) {
            log.warn("系统站内信登记失败（忽略）: {}", e.toString());
        }
    }

    private void doNotify(String kind, String title, String url, String excerpt,
                          Long replierId, Set<Long> targets) {
        try {
            User replier = userMapper.selectById(replierId);
            String fromName = (replier != null && replier.getUsername() != null && !replier.getUsername().isBlank())
                    ? replier.getUsername() : String.valueOf(replierId);
            String body = "你在《" + title + "》的" + kind + "中收到一条回复：" + excerpt
                    + "（来自 " + fromName + "）" + "\n"
                    + "查看：[" + linkLabel(kind) + "](" + url + ")";
            for (Long toId : targets) {
                try {
                    Message m = new Message();
                    m.setFromId(SYSTEM_USER_ID);
                    m.setToId(toId);
                    m.setContent(body);
                    messageMapper.insert(m);
                } catch (Exception e) {
                    log.warn("回复站内信写入失败（忽略）: to={} err={}", toId, e.toString());
                }
            }
        } catch (Exception e) {
            log.warn("回复站内信通知执行失败（忽略）: err={}", e.toString());
        }
    }

    private static String linkLabel(String kind) {
        return "题解".equals(kind) ? "点此查看题解" : "点此查看讨论";
    }

    /** 摘要：压平空白、截断至 {@value #EXCERPT_MAX} 字（超出补省略号）。 */
    static String excerpt(String content) {
        if (content == null) {
            return "";
        }
        String s = content.replaceAll("\\s+", " ").trim();
        return s.length() > EXCERPT_MAX ? s.substring(0, EXCERPT_MAX) + "…" : s;
    }
}
