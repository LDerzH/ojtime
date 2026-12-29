package com.ojtime.web.ai;

import com.ojtime.web.ai.dto.AiChatReplyVO;
import com.ojtime.web.ai.dto.AiChatRequest;
import com.ojtime.web.ai.dto.AiConversationDetailVO;
import com.ojtime.web.ai.dto.AiConversationListVO;
import com.ojtime.web.ai.dto.AiHistoryPageVO;
import com.ojtime.web.ai.dto.AiStatusVO;
import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.auth.perm.PermissionService;
import com.ojtime.web.common.ApiResult;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.http.MediaType;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;

import java.util.Map;

/**
 * AI 答疑接口（阶段24；阶段163 增加会话/对话历史）。
 *
 * <p>全部需登录（不在 SecurityConfig 白名单内）；提问走权限点 {@code ai.use}
 * （service 层校验）。</p>
 */
@RestController
@RequestMapping("/api/ai")
public class AiController {

    private final AiService aiService;
    private final AiCreditExchangeService creditExchangeService;

    public AiController(AiService aiService, AiCreditExchangeService creditExchangeService) {
        this.aiService = aiService;
        this.creditExchangeService = creditExchangeService;
    }

    /** GET /api/ai/status 当前开关 / 配置 / 今日剩余次数（登录）。 */
    @GetMapping("/status")
    public ApiResult<AiStatusVO> status() {
        return ApiResult.ok(aiService.status());
    }

    /**
     * POST /api/ai/credit/exchange 用哇点兑换 AI 使用次数（1 哇点 = 1 次）。
     * body：{ count }。需登录。
     */
    @PostMapping("/credit/exchange")
    public ApiResult<Map<String, Object>> exchangeCredit(@RequestBody CreditExchangeRequest req) {
        CurrentUser cu = PermissionService.require(PermKeys.AI_USE, "请登录后使用 AI 答疑");
        if (req == null || req.count() == null) {
            throw new IllegalArgumentException("请填写兑换次数");
        }
        aiService.requireProviders(cu);
        int remain = creditExchangeService.exchange(cu.id(), req.count());
        Map<String, Object> data = new java.util.LinkedHashMap<>();
        data.put("creditRemain", remain);
        return ApiResult.ok(data);
    }

    /** 兑换次数请求体。 */
    public record CreditExchangeRequest(Integer count) {
    }

    /** POST /api/ai/chat 提问（ai.use）；body 可带 conversationId 续聊。 */
    @PostMapping("/chat")
    public ApiResult<AiChatReplyVO> chat(@RequestBody AiChatRequest req) {
        return ApiResult.ok(aiService.chat(req));
    }

    /**
     * POST /api/ai/chat/stream 流式提问（阶段215）：SSE 推送思考过程与正文增量。
     *
     * <p>事件：{@code meta}（conversationId）/ {@code reasoning}（思考增量）/
     * {@code content}（正文增量）/ {@code done} / {@code error}。</p>
     */
    @PostMapping(value = "/chat/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter chatStream(
            @RequestBody AiChatRequest req) {
        // 5 分钟上限，推理模型思考链较长
        SseEmitter emitter = new SseEmitter(300_000L);
        // 关键：SecurityContext 是 ThreadLocal，异步线程里读不到，
        // 必须在请求线程先取好当前用户并做权限校验，再把对象传进去。
        final com.ojtime.web.auth.CurrentUser cu =
                com.ojtime.web.auth.perm.PermissionService.require(
                        com.ojtime.web.auth.perm.PermKeys.AI_USE, "请登录后使用 AI 答疑");
        // The upstream may spend a long time thinking before the first delta.
        Thread heartbeat = Thread.ofVirtual().name("ai-stream-heartbeat").unstarted(() -> {
            try {
                while (!Thread.currentThread().isInterrupted()) {
                    emitter.send(SseEmitter.event().comment("keepalive"));
                    Thread.sleep(5_000);
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (IOException | IllegalStateException e) {
                // The servlet container handles disconnects and completed streams.
            }
        });
        emitter.onCompletion(heartbeat::interrupt);
        emitter.onTimeout(heartbeat::interrupt);
        emitter.onError(error -> heartbeat.interrupt());
        heartbeat.start();
        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newSingleThreadExecutor();
        pool.submit(() -> {
            try {
                aiService.chatStream(req, cu, (type, data) -> {
                    try {
                        emitter.send(SseEmitter.event().name(type).data(data));
                    } catch (Exception ignore) {
                        // 客户端断开
                    }
                }, emitter::complete);
            } catch (Exception e) {
                try {
                    emitter.send(SseEmitter.event().name("error")
                            .data(Map.of("message", e.getMessage() == null ? "AI 调用失败" : e.getMessage())));
                } catch (Exception ignore) {
                    // 客户端已断开
                }
                emitter.complete();
            } finally {
                heartbeat.interrupt();
                pool.shutdown();
            }
        });
        return emitter;
    }

    /** GET /api/ai/history 我的历史消息（分页，倒序；旧接口保留）。 */
    @GetMapping("/history")
    public ApiResult<AiHistoryPageVO> history(@RequestParam(defaultValue = "1") long page,
                                              @RequestParam(defaultValue = "20") long size) {
        return ApiResult.ok(aiService.history(page, size));
    }

    /** GET /api/ai/conversations 我的会话列表（未删，倒序，分页）。 */
    @GetMapping("/conversations")
    public ApiResult<AiConversationListVO> conversations(@RequestParam(defaultValue = "1") long page,
                                                         @RequestParam(defaultValue = "20") long size) {
        return ApiResult.ok(aiService.conversations(page, size));
    }

    /** GET /api/ai/conversations/{id} 某会话全部消息（校验归属）。 */
    @GetMapping("/conversations/{id}")
    public ApiResult<AiConversationDetailVO> conversation(@PathVariable long id) {
        return ApiResult.ok(aiService.conversation(id));
    }

    /** DELETE /api/ai/conversations/{id} 软删会话（校验归属）。 */
    @DeleteMapping("/conversations/{id}")
    public ApiResult<Void> deleteConversation(@PathVariable long id) {
        aiService.deleteConversation(id);
        return ApiResult.ok(null);
    }
}
