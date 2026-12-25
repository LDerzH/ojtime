package com.ojtime.web.aimaker;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.ojtime.web.aimaker.entity.AiMakerMessage;
import com.ojtime.web.aimaker.entity.AiMakerSession;
import com.ojtime.web.aimaker.mapper.AiMakerMessageMapper;
import com.ojtime.web.aimaker.mapper.AiMakerSessionMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * AI 造题 watchdog 定时任务。
 *
 * <p>造题 agent 偶尔会忘记调用 ai-maker-reply 接口回话，导致前端卡住。
 * 本任务每 5 分钟检查一次所有 active 会话：</p>
 * <ul>
 *   <li>最后一条是 user 消息且距今 > 5 分钟、且重试次数 &lt; 1 → 重新派发一次</li>
 *   <li>最后一条是 user 消息且距今 > 10 分钟、且已重试过 → 标记为 stuck</li>
 * </ul>
 *
 * <p>调度依赖应用上的 {@code @EnableScheduling}（见 {@code config.SchedulingConfig}）。</p>
 */
@Component
public class AiMakerWatchdogJob {

    private static final Logger log = LoggerFactory.getLogger(AiMakerWatchdogJob.class);

    /** 首次重试阈值（分钟）：最后一条 user 消息距今超过此时长且尚未重试，则触发重试。 */
    private static final long FIRST_RETRY_MINUTES = 10L;

    /** stuck 阈值（分钟）：最后一条 user 消息距今超过此时长且已重试过，则标记 stuck。 */
    private static final long STUCK_MINUTES = 40L;

    private final AiMakerSessionMapper sessionMapper;
    private final AiMakerMessageMapper messageMapper;
    private final AiMakerChatService chatService;

    public AiMakerWatchdogJob(AiMakerSessionMapper sessionMapper,
                              AiMakerMessageMapper messageMapper,
                              AiMakerChatService chatService) {
        this.sessionMapper = sessionMapper;
        this.messageMapper = messageMapper;
        this.chatService = chatService;
    }

    /** 每 5 分钟执行一次。 */
    @Scheduled(fixedRate = 300000)
    public void checkStuckSessions() {
        try {
            LambdaQueryWrapper<AiMakerSession> w = new LambdaQueryWrapper<>();
            w.eq(AiMakerSession::getStatus, "active");
            List<AiMakerSession> sessions = sessionMapper.selectList(w);
            if (sessions.isEmpty()) {
                return;
            }

            OffsetDateTime now = OffsetDateTime.now();
            int retried = 0;
            int stuck = 0;

            for (AiMakerSession session : sessions) {
                // 取会话最后一条消息
                LambdaQueryWrapper<AiMakerMessage> mw = new LambdaQueryWrapper<>();
                mw.eq(AiMakerMessage::getSessionId, session.getId())
                        .orderByDesc(AiMakerMessage::getId)
                        .last("LIMIT 1");
                AiMakerMessage last = messageMapper.selectOne(mw);
                if (last == null || !"user".equals(last.getRole())) {
                    // 最后一条不是 user（是 assistant 或 system），不卡
                    continue;
                }

                long minutesSince = java.time.Duration.between(last.getCreatedAt(), now).toMinutes();
                int retryCount = session.getRetryCount() == null ? 0 : session.getRetryCount();

                if (minutesSince > STUCK_MINUTES && retryCount >= 1) {
                    // 已重试过且仍卡住 → 标记 stuck
                    session.setStatus("stuck");
                    session.setUpdatedAt(now);
                    sessionMapper.updateById(session);
                    stuck++;
                    log.info("AI 造题 watchdog 标记 stuck session={}", session.getId());
                } else if (minutesSince > FIRST_RETRY_MINUTES && retryCount < 1) {
                    // 首次卡住 → 重试派发
                    boolean ok = chatService.retryDispatch(session.getId());
                    if (ok) {
                        retried++;
                    }
                }
            }

            if (retried > 0 || stuck > 0) {
                log.info("AI 造题 watchdog 检查完成：active={}，重试={}，标记 stuck={}",
                        sessions.size(), retried, stuck);
            }
        } catch (Exception e) {
            log.warn("AI 造题 watchdog 执行异常(忽略): {}", e.getMessage());
        }
    }
}
