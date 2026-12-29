package com.ojtime.web.ai;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ojtime.web.ai.dto.AiChatReplyVO;
import com.ojtime.web.ai.dto.AiChatRequest;
import com.ojtime.web.ai.dto.AiConversationDetailVO;
import com.ojtime.web.ai.dto.AiConversationListVO;
import com.ojtime.web.ai.dto.AiConversationVO;
import com.ojtime.web.ai.dto.AiHistoryPageVO;
import com.ojtime.web.ai.dto.AiMessageVO;
import com.ojtime.web.ai.dto.AiProvider;
import com.ojtime.web.ai.dto.AiStatusVO;
import com.ojtime.web.ai.teacher.TeacherAiConfigService;
import com.ojtime.web.auth.perm.RolePermissions;
import com.ojtime.web.clazz.ClazzFeatureService;
import com.ojtime.web.clazz.entity.Clazz;
import com.ojtime.web.ai.dto.ChatMessage;
import com.ojtime.web.ai.entity.AiConversation;
import com.ojtime.web.ai.entity.AiMessage;
import com.ojtime.web.ai.mapper.AiConversationMapper;
import com.ojtime.web.ai.mapper.AiCreditBalanceMapper;
import com.ojtime.web.ai.mapper.AiMessageMapper;
import org.springframework.security.access.AccessDeniedException;
import com.ojtime.web.auth.AuthUtils;
import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.auth.perm.PermissionService;
import com.ojtime.web.common.BadGatewayException;
import com.ojtime.web.common.ResourceNotFoundException;
import com.ojtime.web.common.ServiceUnavailableException;
import com.ojtime.web.common.TooManyRequestsException;
import com.ojtime.web.problem.entity.Problem;
import com.ojtime.web.problem.mapper.ProblemMapper;
import com.ojtime.web.setting.SystemSettingService;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * AI 答疑服务（阶段24；阶段163 增加会话/对话历史）。
 *
 * <p>权限：需登录且具备权限点 {@code ai.use}（所有登录用户）。</p>
 *
 * <p><b>多模型 + 自动切换</b>：{@code ai.providers} 为有序列表，调用时按顺序尝试；
 * 某个失败/超时/返回错误 → 自动切到下一个（failover）；返回体附上实际应答的
 * {@code provider} 名与 {@code model}。</p>
 *
 * <p><b>会话（163）</b>：{@code ai_message} 通过 {@code conversation_id} 归属到
 * {@code ai_conversation}。提问时：传了有效会话 → 续聊；否则新建会话（标题取本次
 * 提问截断），返回体带 {@code conversationId}。会话支持软删（{@code deleted=true}）。</p>
 *
 * <p>流程（{@link #chat}）：开关/配置校验 → 每日限流 → 归属会话 → 存 user 消息 →
 * 依次尝试各 provider（OpenAI 兼容 {@code /chat/completions}）→ 存 assistant 消息
 * → 更新会话时间 → 返回 {@code {reply, provider, model, conversationId}}。</p>
 *
 * <p>错误码：未开启/未配置 → 503；超每日上限 → 429；全部 provider 失败 → 502；
 * 会话不存在/非本人 → 404；参数非法 → 400（由全局异常处理统一映射）。</p>
 *
 * <p><b>安全</b>：apiKey 仅在请求头中使用，绝不写入日志或对外返回。</p>
 */
@Service
public class AiService {

    /** 单条提问/回复内容长度上限（字符）。 */
    private static final int MAX_CONTENT_LENGTH = 8000;

    /** 送入上游的对话历史最大条数（含本次提问）。 */
    private static final int MAX_HISTORY = 12;

    /** 注入的题面摘要最大长度（字符）。 */
    private static final int PROBLEM_CONTEXT_LIMIT = 1500;

    /** 新建会话标题取提问内容的最大长度（字符，阶段163）。 */
    private static final int TITLE_MAX_LEN = 30;

    /** 会话列表「最后一条消息」预览最大长度（字符，阶段163）。 */
    private static final int PREVIEW_MAX_LEN = 60;

    private final AiMessageMapper aiMessageMapper;
    private final AiConversationMapper aiConversationMapper;
    private final ProblemMapper problemMapper;
    private final SystemSettingService settingService;
    private final ObjectMapper objectMapper;
    private final AiCreditExchangeService creditExchangeService;
    private final AiCreditBalanceMapper creditMapper;
    private final AiContestGuard contestGuard;
    private final ClazzFeatureService clazzFeatures;
    private final TeacherAiConfigService teacherConfigs;

    /** 单次上游调用的输出上限（阶段214）：推理模型的思考也占 token，给足 4096 才够正文。 */
    private static final int UPSTREAM_MAX_TOKENS = 4096;

    public AiService(AiMessageMapper aiMessageMapper,
                     AiConversationMapper aiConversationMapper,
                     ProblemMapper problemMapper,
                     SystemSettingService settingService,
                     ObjectMapper objectMapper,
                     AiCreditExchangeService creditExchangeService,
                     AiCreditBalanceMapper creditMapper,
                     AiContestGuard contestGuard,
                     ClazzFeatureService clazzFeatures,
                     TeacherAiConfigService teacherConfigs) {
        this.aiMessageMapper = aiMessageMapper;
        this.aiConversationMapper = aiConversationMapper;
        this.problemMapper = problemMapper;
        this.settingService = settingService;
        this.objectMapper = objectMapper;
        this.creditExchangeService = creditExchangeService;
        this.creditMapper = creditMapper;
        this.contestGuard = contestGuard;
        this.clazzFeatures = clazzFeatures;
        this.teacherConfigs = teacherConfigs;
    }

    // ------------------------------------------------------------------
    // 状态
    // ------------------------------------------------------------------

    /** AI 答疑状态（登录即可读）。 */
    public AiStatusVO status() {
        CurrentUser cu = AuthUtils.requireUser();
        AnswerSource source = settingService.isAiEnabled() ? answerSource(cu) : null;
        List<AiProvider> usable = source == null ? List.of() : teacherConfigs.resolveOwnProviders(source.teacherId());
        int limit = settingService.getAiDailyLimit();
        long used = aiMessageMapper.countTodayUserMessages(cu.id());
        long dayRemain = Math.max(0, (long) limit - used);
        int creditRemain = creditExchangeService.remaining(cu.id());
        long remain = dayRemain + creditRemain;
        List<String> names = new ArrayList<>();
        for (AiProvider p : usable) {
            names.add(p.getName());
        }
        AiStatusVO vo = new AiStatusVO(source != null, !usable.isEmpty(), remain, limit, names);
        if (source != null) vo.setClazzName(source.clazzName());
        vo.setDayRemain(dayRemain);
        vo.setCreditRemain(creditRemain);
        return vo;
    }

    // ------------------------------------------------------------------
    // 提问
    // ------------------------------------------------------------------

    /** 提问（{@code ai.use}）。 */
    public AiChatReplyVO chat(AiChatRequest req) {
        CurrentUser cu = PermissionService.require(PermKeys.AI_USE, "请登录后使用 AI 答疑");

        List<AiProvider> providers = requireProviders(cu);

        List<ChatMessage> clean = normalizeMessages(req);
        if (clean.isEmpty()) {
            throw new IllegalArgumentException("提问内容不能为空");
        }
        AiConversation existing = findOwnedConversation(cu.id(), req.getConversationId());
        Long requestedId = normalizeId(req.getProblemId());
        Long associatedId = existing == null ? null : existing.getProblemId();
        contestGuard.check(cu, requestedId, associatedId, clean.stream()
                .filter(message -> "user".equals(message.getRole())).map(ChatMessage::getContent).toList());

        int limit = settingService.getAiDailyLimit();
        long used = aiMessageMapper.countTodayUserMessages(cu.id());
        boolean withinDaily = limit > 0 && used < limit;
        // 超出每日免费额度 → 使用额度池（哇点兑换的额外次数）
        if (!withinDaily) {
            int deducted = creditMapper.deductIfEnough(cu.id(), 1);
            if (deducted == 0) {
                throw new TooManyRequestsException(
                        "今日提问次数已用完（每日上限 " + Math.max(limit, 0) + " 次），可用哇点兑换更多次数");
            }
        }

        // 本次提问内容 = 最后一条消息
        String question = clean.get(clean.size() - 1).getContent();

        // 归属会话：传了有效会话则续聊，否则新建（163）
        AiConversation conv = existing == null ? createConversation(cu.id(), question, requestedId) : existing;

        // 题目上下文：优先请求参数，其次沿用会话记录的关联题目
        Long problemId = requestedId == null ? associatedId : requestedId;
        String problemContext = buildProblemContext(problemId);

        // 存 user 消息（problemId 记在 user 侧；归属会话）
        AiMessage userMsg = new AiMessage();
        userMsg.setUserId(cu.id());
        userMsg.setRole("user");
        userMsg.setContent(question);
        userMsg.setProblemId(problemId);
        userMsg.setConversationId(conv.getId());
        aiMessageMapper.insert(userMsg);

        // 组装上游请求（system + 历史 + 本次提问）
        List<Map<String, String>> upstream = buildUpstreamMessages(clean, problemContext);

        // 依次尝试各 provider（failover）
        List<String> tried = new ArrayList<>();
        String lastErr = null;
        for (AiProvider p : providers) {
            tried.add(p.getName());
            try {
                UpstreamResult result = callUpstream(p, upstream);
                // 存 assistant 消息（归属同一会话；思考过程单独存，前端可折叠展示）
                AiMessage aiMsg = new AiMessage();
                aiMsg.setUserId(cu.id());
                aiMsg.setRole("assistant");
                aiMsg.setContent(result.content());
                aiMsg.setReasoning(result.reasoning());
                aiMsg.setProblemId(null);
                aiMsg.setConversationId(conv.getId());
                aiMessageMapper.insert(aiMsg);
                touchConversation(conv.getId());
                return new AiChatReplyVO(result.content(), result.reasoning(),
                        p.getName(), p.getModel(), conv.getId());
            } catch (BadGatewayException e) {
                lastErr = e.getMessage();
                // 记录但不含敏感信息，继续下一个
            }
        }
        throw new BadGatewayException(
                "所有 AI 模型均不可用（已尝试：" + String.join("、", tried) + "）"
                        + (lastErr == null ? "" : "，最后错误：" + lastErr));
    }

    /**
     * 流式提问（阶段215）：边收边推，前端能实时看到「思考过程」逐字冒出。
     *
     * <p>事件类型（SSE）：</p>
     * <ul>
     *   <li>{@code meta} —— 会话 id（先发给前端，便于中途出错也能挂到正确会话）</li>
     *   <li>{@code reasoning} —— 思考过程增量（推理模型才有）</li>
     *   <li>{@code content} —— 正文增量</li>
     *   <li>{@code done} —— 结束，带上 provider / model / conversationId</li>
     *   <li>{@code error} —— 出错信息</li>
     * </ul>
     *
     * <p>与 {@link #chat} 共用同一套前置校验 / 额度扣减 / 会话归属逻辑。</p>
     */
    public void chatStream(AiChatRequest req, CurrentUser cu,
                           java.util.function.BiConsumer<String, Object> emit,
                           Runnable onComplete) {
        // 注意：本方法在异步线程里执行，SecurityContext（ThreadLocal）已不可用，
        // 所以 cu 必须由调用方在请求线程里取好传进来。

        List<AiProvider> providers = requireProviders(cu);

        List<ChatMessage> clean = normalizeMessages(req);
        if (clean.isEmpty()) {
            throw new IllegalArgumentException("提问内容不能为空");
        }
        AiConversation existing = findOwnedConversation(cu.id(), req.getConversationId());
        Long requestedId = normalizeId(req.getProblemId());
        Long associatedId = existing == null ? null : existing.getProblemId();
        contestGuard.check(cu, requestedId, associatedId, clean.stream()
                .filter(message -> "user".equals(message.getRole())).map(ChatMessage::getContent).toList());

        int limit = settingService.getAiDailyLimit();
        long used = aiMessageMapper.countTodayUserMessages(cu.id());
        boolean withinDaily = limit > 0 && used < limit;
        if (!withinDaily) {
            int deducted = creditMapper.deductIfEnough(cu.id(), 1);
            if (deducted == 0) {
                throw new TooManyRequestsException(
                        "今日提问次数已用完（每日上限 " + Math.max(limit, 0) + " 次），可用哇点兑换更多次数");
            }
        }

        String question = clean.get(clean.size() - 1).getContent();
        AiConversation conv = existing == null ? createConversation(cu.id(), question, requestedId) : existing;

        Long problemId = requestedId == null ? associatedId : requestedId;
        String problemContext = buildProblemContext(problemId);

        AiMessage userMsg = new AiMessage();
        userMsg.setUserId(cu.id());
        userMsg.setRole("user");
        userMsg.setContent(question);
        userMsg.setProblemId(problemId);
        userMsg.setConversationId(conv.getId());
        aiMessageMapper.insert(userMsg);

        List<Map<String, String>> upstream = buildUpstreamMessages(clean, problemContext);

        // 先告诉前端会话 id
        emit.accept("meta", Map.of("conversationId", conv.getId()));

        List<String> tried = new ArrayList<>();
        String lastErr = null;
        for (AiProvider p : providers) {
            tried.add(p.getName());
            StringBuilder sbContent = new StringBuilder();
            StringBuilder sbReason = new StringBuilder();
            String[] failed = {null};
            try {
                streamUpstream(p, upstream, (kind, delta) -> {
                    if ("reasoning".equals(kind)) {
                        sbReason.append(delta);
                    } else {
                        sbContent.append(delta);
                    }
                    emit.accept(kind, Map.of("delta", delta));
                });
            } catch (BadGatewayException e) {
                failed[0] = e.getMessage();
            }
            if (failed[0] == null) {
                String content = sbContent.toString();
                String reasoning = sbReason.length() == 0 ? null : sbReason.toString();
                if (content.isBlank()) {
                    if (reasoning != null && !reasoning.isBlank()) {
                        content = "（模型本次未给出最终回答，以下是它的思考过程）\n\n" + reasoning;
                    } else {
                        failed[0] = "返回内容为空";
                    }
                }
                if (failed[0] == null) {
                    AiMessage aiMsg = new AiMessage();
                    aiMsg.setUserId(cu.id());
                    aiMsg.setRole("assistant");
                    aiMsg.setContent(content);
                    aiMsg.setReasoning(reasoning);
                    aiMsg.setProblemId(null);
                    aiMsg.setConversationId(conv.getId());
                    aiMessageMapper.insert(aiMsg);
                    touchConversation(conv.getId());
                    emit.accept("done", Map.of(
                            "provider", p.getName(),
                            "model", p.getModel() == null ? "" : p.getModel(),
                            "conversationId", conv.getId()));
                    onComplete.run();
                    return;
                }
            }
            lastErr = failed[0];
        }
        throw new BadGatewayException(
                "所有 AI 模型均不可用（已尝试：" + String.join("、", tried) + "）"
                        + (lastErr == null ? "" : "，最后错误：" + lastErr));
    }

    /** 流式调用单个 provider（OpenAI 兼容 SSE）。回调参数：kind=reasoning|content, delta。 */
    private void streamUpstream(AiProvider provider, List<Map<String, String>> messages,
                                java.util.function.BiConsumer<String, String> onDelta) {
        String url = chatCompletionsUrl(provider.getBaseUrl());

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", provider.getModel());
        body.put("messages", messages);
        body.put("stream", true);
        body.put("max_tokens", UPSTREAM_MAX_TOKENS);

        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(8));
        factory.setReadTimeout(Duration.ofSeconds(120));
        RestClient client = RestClient.builder().requestFactory(factory).build();

        final boolean[] gotAnything = {false};
        try {
            client.post()
                    .uri(url)
                    .contentType(MediaType.APPLICATION_JSON)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + provider.getApiKey())
                    .body(body)
                    .exchange((request, response) -> {
                        if (!response.getStatusCode().is2xxSuccessful()) {
                            return null;
                        }
                        try (BufferedReader reader = new BufferedReader(
                                new InputStreamReader(response.getBody(), StandardCharsets.UTF_8))) {
                            String line;
                            while ((line = reader.readLine()) != null) {
                                if (line.isBlank() || !line.startsWith("data:")) {
                                    continue;
                                }
                                String data = line.substring(5).trim();
                                if ("[DONE]".equals(data)) {
                                    break;
                                }
                                try {
                                    JsonNode node = objectMapper.readTree(data);
                                    JsonNode delta = node.path("choices").path(0).path("delta");
                                    String rc = textOrNull(delta.path("reasoning_content"));
                                    if (rc == null) {
                                        rc = textOrNull(delta.path("reasoning"));
                                    }
                                    if (rc != null) {
                                        gotAnything[0] = true;
                                        onDelta.accept("reasoning", rc);
                                    }
                                    String c = textOrNull(delta.path("content"));
                                    if (c != null) {
                                        gotAnything[0] = true;
                                        onDelta.accept("content", c);
                                    }
                                } catch (Exception ignore) {
                                    // 单个分片解析失败不影响整体
                                }
                            }
                        }
                        return null;
                    });
        } catch (RestClientResponseException e) {
            throw new BadGatewayException("HTTP " + e.getStatusCode().value());
        } catch (ResourceAccessException e) {
            throw new BadGatewayException("连接失败/超时");
        } catch (Exception e) {
            throw new BadGatewayException("调用失败: " + e.getClass().getSimpleName());
        }
        if (!gotAnything[0]) {
            throw new BadGatewayException("上游未返回任何内容");
        }
    }

    // ------------------------------------------------------------------
    // 会话（163）
    // ------------------------------------------------------------------

    /** 我的会话列表（未删，按 updated_at 倒序，分页）。 */
    public AiConversationListVO conversations(long page, long size) {
        CurrentUser cu = AuthUtils.requireUser();
        long p = Math.max(1, page);
        long s = Math.min(Math.max(1, size), 100);

        LambdaQueryWrapper<AiConversation> qw = new LambdaQueryWrapper<>();
        qw.eq(AiConversation::getUserId, cu.id());
        qw.eq(AiConversation::getDeleted, false);
        qw.orderByDesc(AiConversation::getUpdatedAt).orderByDesc(AiConversation::getId);
        Page<AiConversation> result = aiConversationMapper.selectPage(new Page<>(p, s), qw);

        AiConversationListVO vo = new AiConversationListVO();
        vo.setTotal(result.getTotal());
        vo.setPage(result.getCurrent());
        vo.setSize(result.getSize());
        for (AiConversation c : result.getRecords()) {
            vo.getItems().add(toConversationVO(c));
        }
        return vo;
    }

    /** 某会话详情（含全部消息）；非本人 / 不存在 → 404。 */
    public AiConversationDetailVO conversation(long id) {
        CurrentUser cu = AuthUtils.requireUser();
        AiConversation c = requireOwnedConversation(cu.id(), id);

        AiConversationDetailVO vo = new AiConversationDetailVO();
        vo.setId(c.getId());
        vo.setTitle(c.getTitle());
        vo.setProblemId(c.getProblemId());
        vo.setCreatedAt(c.getCreatedAt());
        vo.setUpdatedAt(c.getUpdatedAt());

        LambdaQueryWrapper<AiMessage> qw = new LambdaQueryWrapper<>();
        qw.eq(AiMessage::getConversationId, c.getId());
        qw.orderByAsc(AiMessage::getId);
        for (AiMessage m : aiMessageMapper.selectList(qw)) {
            vo.getMessages().add(toMessageVO(m));
        }
        return vo;
    }

    /** 软删会话（校验归属）；消息保留。 */
    public void deleteConversation(long id) {
        CurrentUser cu = AuthUtils.requireUser();
        AiConversation c = requireOwnedConversation(cu.id(), id);
        c.setDeleted(true);
        c.setUpdatedAt(OffsetDateTime.now());
        aiConversationMapper.updateById(c);
    }

    // ------------------------------------------------------------------
    // 历史（旧接口，保留向后兼容）
    // ------------------------------------------------------------------

    /** 我的历史消息（分页，倒序）。 */
    public AiHistoryPageVO history(long page, long size) {
        CurrentUser cu = AuthUtils.requireUser();
        long p = Math.max(1, page);
        long s = Math.min(Math.max(1, size), 100);

        LambdaQueryWrapper<AiMessage> qw = new LambdaQueryWrapper<>();
        qw.eq(AiMessage::getUserId, cu.id());
        qw.orderByDesc(AiMessage::getCreatedAt).orderByDesc(AiMessage::getId);
        Page<AiMessage> result = aiMessageMapper.selectPage(new Page<>(p, s), qw);

        AiHistoryPageVO vo = new AiHistoryPageVO();
        vo.setTotal(result.getTotal());
        vo.setPage(result.getCurrent());
        vo.setSize(result.getSize());
        for (AiMessage m : result.getRecords()) {
            vo.getItems().add(toMessageVO(m));
        }
        return vo;
    }

    // ------------------------------------------------------------------
    // 会话内部
    // ------------------------------------------------------------------

    /** 仅使用当前用户可续聊的会话。 */
    private AiConversation findOwnedConversation(Long userId, Long cid) {
        if (cid != null && cid > 0L) {
            AiConversation existing = aiConversationMapper.selectById(cid);
            if (existing != null
                    && userId.equals(existing.getUserId())
                    && !Boolean.TRUE.equals(existing.getDeleted())) {
                return existing;
            }
            // 非法 / 非本人 / 已删除 → 退化为新建（不报错，保证提问可用）
        }
        return null;
    }

    private AiConversation createConversation(Long userId, String question, Long problemId) {
        AiConversation conv = new AiConversation();
        conv.setUserId(userId);
        conv.setTitle(makeTitle(question));
        conv.setProblemId(normalizeId(problemId));
        conv.setDeleted(false);
        aiConversationMapper.insert(conv);
        return conv;
    }

    /** 标题：提问前 TITLE_MAX_LEN 字（压缩空白），空则「新对话」。 */
    private String makeTitle(String question) {
        String q = question == null ? "" : question.trim().replaceAll("\\s+", " ");
        if (q.isEmpty()) {
            return "新对话";
        }
        return q.length() > TITLE_MAX_LEN ? q.substring(0, TITLE_MAX_LEN) : q;
    }

    private void touchConversation(Long conversationId) {
        if (conversationId == null) {
            return;
        }
        AiConversation conv = new AiConversation();
        conv.setId(conversationId);
        conv.setUpdatedAt(OffsetDateTime.now());
        aiConversationMapper.updateById(conv);
    }

    /** 归属校验：不存在 / 非本人 / 已删 → 404（不泄露他人会话存在性）。 */
    private AiConversation requireOwnedConversation(Long userId, long id) {
        AiConversation c = id <= 0L ? null : aiConversationMapper.selectById(id);
        if (c == null || !userId.equals(c.getUserId()) || Boolean.TRUE.equals(c.getDeleted())) {
            throw new ResourceNotFoundException("会话不存在");
        }
        return c;
    }

    private AiConversationVO toConversationVO(AiConversation c) {
        AiConversationVO item = new AiConversationVO();
        item.setId(c.getId());
        item.setTitle(c.getTitle());
        item.setProblemId(c.getProblemId());
        item.setCreatedAt(c.getCreatedAt());
        item.setUpdatedAt(c.getUpdatedAt());
        AiMessage last = lastMessage(c.getId());
        if (last != null) {
            item.setLastRole(last.getRole());
            item.setLastMessage(preview(last.getContent()));
        }
        return item;
    }

    private AiMessage lastMessage(Long conversationId) {
        LambdaQueryWrapper<AiMessage> qw = new LambdaQueryWrapper<>();
        qw.eq(AiMessage::getConversationId, conversationId);
        qw.orderByDesc(AiMessage::getId);
        qw.last("limit 1");
        List<AiMessage> list = aiMessageMapper.selectList(qw);
        return list.isEmpty() ? null : list.get(0);
    }

    private String preview(String content) {
        if (content == null) {
            return "";
        }
        String c = content.trim().replaceAll("\\s+", " ");
        return c.length() > PREVIEW_MAX_LEN ? c.substring(0, PREVIEW_MAX_LEN) + "…" : c;
    }

    private AiMessageVO toMessageVO(AiMessage m) {
        AiMessageVO item = new AiMessageVO();
        item.setId(m.getId());
        item.setRole(m.getRole());
        item.setContent(m.getContent());
        item.setProblemId(m.getProblemId());
        item.setConversationId(m.getConversationId());
        item.setCreatedAt(m.getCreatedAt());
        item.setReasoning(m.getReasoning());
        return item;
    }

    // ------------------------------------------------------------------
    // 上游调用
    // ------------------------------------------------------------------

    private List<Map<String, String>> buildUpstreamMessages(List<ChatMessage> clean, String problemContext) {
        List<Map<String, String>> upstream = new ArrayList<>();
        StringBuilder sys = new StringBuilder();
        String systemPrompt = settingService.getAiSystemPrompt();
        if (systemPrompt != null && !systemPrompt.isBlank()) {
            sys.append(systemPrompt.trim());
        }
        if (sys.length() > 0) {
            sys.append("\n\n");
        }
        sys.append("输出代码或伪代码时，请使用 Markdown 围栏代码块，保留缩进和实际换行。"
                + "默认每条语句或每个伪代码步骤单独一行。");
        if (problemContext != null && !problemContext.isBlank()) {
            if (sys.length() > 0) {
                sys.append("\n\n");
            }
            sys.append(problemContext);
        }
        if (sys.length() > 0) {
            upstream.add(msg("system", sys.toString()));
        }
        for (ChatMessage m : clean) {
            upstream.add(msg(normalizeRole(m.getRole()), m.getContent()));
        }
        return upstream;
    }

    /** 调用单个 provider（OpenAI 兼容 /chat/completions）。失败抛 {@link BadGatewayException}。 */
    /** 上游返回：正文 + 思考过程（推理模型才有 reasoning）。 */
    private record UpstreamResult(String content, String reasoning) {
    }

    private UpstreamResult callUpstream(AiProvider provider, List<Map<String, String>> messages) {
        String url = chatCompletionsUrl(provider.getBaseUrl());

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", provider.getModel());
        body.put("messages", messages);
        body.put("stream", false);
        // 阶段214：推理模型（如 deepseek-flash）会先吐 reasoning_content，不限制输出长度时
        // 思考可能把 token 吃光导致正文为空。这里显式给足上限，保证正文能出来。
        body.put("max_tokens", UPSTREAM_MAX_TOKENS);

        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(8));
        factory.setReadTimeout(Duration.ofSeconds(45));
        RestClient client = RestClient.builder().requestFactory(factory).build();

        String resp;
        try {
            resp = client.post()
                    .uri(url)
                    .contentType(MediaType.APPLICATION_JSON)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + provider.getApiKey())
                    .body(body)
                    .retrieve()
                    .body(String.class);
        } catch (RestClientResponseException e) {
            // 不回传上游响应体（可能含敏感信息）
            throw new BadGatewayException("HTTP " + e.getStatusCode().value());
        } catch (ResourceAccessException e) {
            throw new BadGatewayException("连接失败/超时");
        } catch (Exception e) {
            throw new BadGatewayException("调用失败");
        }

        if (resp == null || resp.isBlank()) {
            throw new BadGatewayException("返回内容为空");
        }
        try {
            JsonNode root = objectMapper.readTree(resp);
            JsonNode msg = root.path("choices").path(0).path("message");
            // 正文：标准字段 content；部分兼容实现放在 reasoning_content 之外时也回落读
            String content = textOrNull(msg.path("content"));
            // 思考过程：推理模型字段名不统一，两个都试
            String reasoning = textOrNull(msg.path("reasoning_content"));
            if (reasoning == null) {
                reasoning = textOrNull(msg.path("reasoning"));
            }
            if (content == null || content.isBlank()) {
                // 正文为空但思考有内容：用思考内容兜底，至少别让学生看到空白
                if (reasoning != null && !reasoning.isBlank()) {
                    return new UpstreamResult(
                            "（模型本次未给出最终回答，以下是它的思考过程）\n\n" + reasoning, reasoning);
                }
                throw new BadGatewayException("返回内容为空");
            }
            return new UpstreamResult(content, reasoning);
        } catch (BadGatewayException e) {
            throw e;
        } catch (Exception e) {
            throw new BadGatewayException("解析响应失败");
        }
    }

    /** 取 JSON 文本节点；缺失/为 null/空白一律返回 null。 */
    private static String textOrNull(JsonNode node) {
        if (node == null || node.isMissingNode() || node.isNull()) {
            return null;
        }
        String t = node.asText();
        return t == null || t.isBlank() ? null : t;
    }

    /** base 规范化：去掉末尾 /，必要时补 /chat/completions。 */
    private String chatCompletionsUrl(String baseUrl) {
        String b = baseUrl == null ? "" : baseUrl.trim();
        while (b.endsWith("/")) {
            b = b.substring(0, b.length() - 1);
        }
        if (b.endsWith("/chat/completions")) {
            return b;
        }
        return b + "/chat/completions";
    }

    // ------------------------------------------------------------------
    // 内部
    // ------------------------------------------------------------------

    private record AnswerSource(Long teacherId, String clazzName) {}

    private AnswerSource answerSource(CurrentUser user) {
        if (RolePermissions.canSeeRealname(user.permissions())) return new AnswerSource(user.id(), null);
        Clazz clazz = clazzFeatures.answerClass(user.id());
        return clazz == null ? null : new AnswerSource(clazz.getAiTeacherId(), clazz.getName());
    }

    List<AiProvider> requireProviders(CurrentUser user) {
        if (!settingService.isAiEnabled()) {
            throw new ServiceUnavailableException("站点暂未开放 AI 答疑");
        }
        AnswerSource source = answerSource(user);
        if (source == null) {
            throw new AccessDeniedException("当前班级未开启 AI 答疑，请联系班主任");
        }
        List<AiProvider> providers = teacherConfigs.resolveOwnProviders(source.teacherId());
        if (providers.isEmpty()) {
            throw new ServiceUnavailableException(source.clazzName() == null
                    ? "请在我的 AI 配置中添加可用的大模型"
                    : "班级尚未配置可用的 AI 模型，请联系老师");
        }
        return providers;
    }

    private List<ChatMessage> normalizeMessages(AiChatRequest req) {
        List<ChatMessage> out = new ArrayList<>();
        if (req == null || req.getMessages() == null) {
            return out;
        }
        for (ChatMessage m : req.getMessages()) {
            if (m == null || m.getContent() == null || m.getContent().isBlank()) {
                continue;
            }
            ChatMessage c = new ChatMessage();
            c.setRole(normalizeRole(m.getRole()));
            c.setContent(m.getContent().trim());
            out.add(c);
        }
        if (out.size() > MAX_HISTORY) {
            out = new ArrayList<>(out.subList(out.size() - MAX_HISTORY, out.size()));
        }
        for (ChatMessage c : out) {
            if (c.getContent().length() > MAX_CONTENT_LENGTH) {
                c.setContent(c.getContent().substring(0, MAX_CONTENT_LENGTH));
            }
        }
        return out;
    }

    private String normalizeRole(String role) {
        if (role == null) {
            return "user";
        }
        String r = role.trim().toLowerCase();
        if ("assistant".equals(r) || "system".equals(r) || "user".equals(r)) {
            return r;
        }
        return "user";
    }

    private Map<String, String> msg(String role, String content) {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("role", role);
        m.put("content", content);
        return m;
    }

    private Long normalizeId(Long id) {
        if (id == null || id <= 0L) {
            return null;
        }
        return id;
    }

    private String buildProblemContext(Long problemId) {
        if (problemId == null) {
            return null;
        }
        Problem p = problemMapper.selectById(problemId);
        if (p == null || Boolean.TRUE.equals(p.getDeleted())) {
            throw new IllegalArgumentException("关联题目不存在：id=" + problemId);
        }
        StringBuilder sb = new StringBuilder();
        sb.append("【当前题目上下文】\n");
        sb.append("题号：").append(p.getPid()).append("\n");
        sb.append("标题：").append(p.getTitle()).append("\n");
        if (p.getDifficulty() != null) {
            sb.append("难度：").append(p.getDifficulty()).append("\n");
        }
        String content = p.getContent() == null ? "" : p.getContent();
        if (content.length() > PROBLEM_CONTEXT_LIMIT) {
            content = content.substring(0, PROBLEM_CONTEXT_LIMIT) + "…";
        }
        sb.append("题面：\n").append(content);
        sb.append("\n\n请结合以上题目，用启发式提问引导学生，不要直接给出完整可提交代码或完整题解。");
        return sb.toString();
    }
}
