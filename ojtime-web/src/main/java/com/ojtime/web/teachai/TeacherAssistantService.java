package com.ojtime.web.teachai;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ojtime.web.ai.dto.AiProvider;
import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.common.BadGatewayException;
import com.ojtime.web.common.ResourceNotFoundException;
import com.ojtime.web.common.ServiceUnavailableException;
import com.ojtime.web.role.UserRoleService;
import com.ojtime.web.teachai.dto.AssistantChatRequest;
import com.ojtime.web.teachai.dto.AssistantConversationDetailVO;
import com.ojtime.web.teachai.dto.AssistantConversationListVO;
import com.ojtime.web.teachai.dto.AssistantConversationVO;
import com.ojtime.web.teachai.dto.AssistantMessageVO;
import com.ojtime.web.teachai.dto.AssistantStatusVO;
import com.ojtime.web.teachai.entity.TeacherAiConversation;
import com.ojtime.web.teachai.entity.TeacherAiMessage;
import com.ojtime.web.teachai.mapper.TeacherAiConversationMapper;
import com.ojtime.web.teachai.mapper.TeacherAiMessageMapper;
import com.ojtime.web.ai.teacher.TeacherAiConfigService;
import com.ojtime.web.ai.teacher.dto.TeacherAiStatusVO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * 教师 AI 学情助手（2026-12-24）。
 *
 * <p>教师填入自己的 AI 配置（{@code teacher_ai_config}）后，可在站内以多轮对话方式让模型
 * 「只读」查看本站教学数据（班级与学生、提交、考勤、打卡、私聊、发帖、比赛/作业、题单、题库），
 * 总结学情、归类错因、给出针对性教学建议。查询范围由老师在对话中说明（提示词约束），
 * 数据访问全部经由 {@link TeacherReadonlyTools} 白名单只读工具并逐次审计。</p>
 *
 * <p><b>复用既有 AI 基建</b>：模型配置解析复用 {@link TeacherAiConfigService#resolveProviders}
 * （个人配置优先，其次站点授权），SSE 事件协议与学生 AI 答疑保持一致（meta / reasoning /
 * content / done / error，另增 tool / fallback 两类事件）。会话与消息独立建表
 * （{@code teacher_ai_conversation} / {@code teacher_ai_message}），不占用学生答疑的每日额度与统计。</p>
 *
 * <p><b>降级</b>：模型不支持工具调用（首轮带 tools 返回 HTTP 400/422）时，自动改用
 * 「服务端预取数据快照 + 纯文本」模式回答，并通知前端。</p>
 */
@Service
public class TeacherAssistantService {

    private static final Logger log = LoggerFactory.getLogger(TeacherAssistantService.class);

    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");

    /** 单条提问内容长度上限（字符）。 */
    private static final int MAX_CONTENT_LENGTH = 8000;
    /** 带入上游的历史消息最大条数。 */
    private static final int HISTORY_LIMIT = 12;
    /** 新建会话时标题/列表预览的截断长度。 */
    private static final int TITLE_MAX_LEN = 30;
    private static final int PREVIEW_MAX_LEN = 60;
    /** 单次提问最多允许的工具调用轮次；超过后强制模型直接作答。 */
    private static final int MAX_TOOL_ROUNDS = 10;
    /** 单次提问最多执行的白名单工具调用次数（各轮累加）；超过后强制模型直接作答。 */
    private static final int MAX_TOOL_CALLS = 30;
    /** 单条工具结果进入上下文的字符上限（须不小于工具侧上限，避免正常结果被二次截断）。 */
    private static final int MAX_TOOL_RESULT_CHARS = 32000;
    /** 会话列表返回的最大条数。 */
    private static final int CONVERSATION_PAGE_SIZE = 50;

    private final TeacherAiConfigService configService;
    private final TeacherReadonlyTools tools;
    private final TeacherAssistantClient client;
    private final TeacherAiConversationMapper convMapper;
    private final TeacherAiMessageMapper msgMapper;
    private final UserRoleService userRoleService;
    private final ObjectMapper objectMapper;
    private final TeacherAiContextService contextService;

    public TeacherAssistantService(TeacherAiConfigService configService,
                                   TeacherReadonlyTools tools,
                                   TeacherAssistantClient client,
                                   TeacherAiConversationMapper convMapper,
                                   TeacherAiMessageMapper msgMapper,
                                   UserRoleService userRoleService,
                                   ObjectMapper objectMapper,
                                   TeacherAiContextService contextService) {
        this.configService = configService;
        this.tools = tools;
        this.client = client;
        this.convMapper = convMapper;
        this.msgMapper = msgMapper;
        this.userRoleService = userRoleService;
        this.objectMapper = objectMapper;
        this.contextService = contextService;
    }

    // ------------------------------------------------------------------
    // 状态
    // ------------------------------------------------------------------

    public AssistantStatusVO status(CurrentUser cu) {
        requireStaff(cu);
        TeacherAiStatusVO cfg = configService.status();
        List<AiProvider> providers = configService.resolveProviders(cu.id());
        AssistantStatusVO vo = new AssistantStatusVO();
        vo.setMode(cfg.getMode());
        boolean configured = !providers.isEmpty();
        vo.setConfigured(configured);
        if (configured) {
            AiProvider p = providers.get(0);
            vo.setProviderName(p.getName());
            vo.setModel(p.getModel());
            vo.setMessage("已就绪：将使用你配置的 " + p.getModel() + " 只读查询本站班级、提交、考勤、打卡、私聊、比赛与题单等数据");
        } else {
            vo.setMessage("还没有可用的 AI：请先到「我的 AI 配置」填写并启用你的模型（或联系管理员授权站点 AI）");
        }
        return vo;
    }

    // ------------------------------------------------------------------
    // 会话管理
    // ------------------------------------------------------------------

    public AssistantConversationListVO listConversations(CurrentUser cu) {
        requireStaff(cu);
        List<TeacherAiConversation> rows = convMapper.selectList(
                new LambdaQueryWrapper<TeacherAiConversation>()
                        .eq(TeacherAiConversation::getTeacherId, cu.id())
                        .eq(TeacherAiConversation::getDeleted, false)
                        .orderByDesc(TeacherAiConversation::getUpdatedAt)
                        .last("LIMIT " + CONVERSATION_PAGE_SIZE));
        List<AssistantConversationVO> items = new ArrayList<>();
        for (TeacherAiConversation c : rows) {
            String lastMessage = null;
            String lastRole = null;
            List<TeacherAiMessage> last = msgMapper.selectList(
                    new LambdaQueryWrapper<TeacherAiMessage>()
                            .eq(TeacherAiMessage::getConversationId, c.getId())
                            .orderByDesc(TeacherAiMessage::getId)
                            .last("LIMIT 1"));
            if (!last.isEmpty()) {
                lastRole = last.get(0).getRole();
                lastMessage = truncate(last.get(0).getContent(), PREVIEW_MAX_LEN);
            }
            items.add(new AssistantConversationVO(c.getId(), c.getTitle(), lastMessage, lastRole,
                    c.getCreatedAt(), c.getUpdatedAt()));
        }
        return new AssistantConversationListVO(items.size(), items);
    }

    public AssistantConversationDetailVO getConversation(CurrentUser cu, long id) {
        requireStaff(cu);
        TeacherAiConversation c = ownConversation(cu, id);
        List<TeacherAiMessage> rows = msgMapper.selectList(
                new LambdaQueryWrapper<TeacherAiMessage>()
                        .eq(TeacherAiMessage::getConversationId, c.getId())
                        .orderByAsc(TeacherAiMessage::getId));
        List<AssistantMessageVO> messages = new ArrayList<>();
        for (TeacherAiMessage m : rows) {
            messages.add(toMessageVO(m));
        }
        return new AssistantConversationDetailVO(c.getId(), c.getTitle(), c.getCreatedAt(), c.getUpdatedAt(), messages);
    }

    public void deleteConversation(CurrentUser cu, long id) {
        requireStaff(cu);
        TeacherAiConversation c = ownConversation(cu, id);
        c.setDeleted(true);
        c.setUpdatedAt(OffsetDateTime.now());
        convMapper.updateById(c);
    }

    // ------------------------------------------------------------------
    // 流式提问
    // ------------------------------------------------------------------

    /** 一轮对话的产出。 */
    private record RunOutcome(String content, String reasoning,
                              List<AssistantMessageVO.ToolTraceItem> trace, int rounds, boolean toolMode) {
    }

    /**
     * 流式提问。事件（SSE 的 event 名）：
     * <ul>
     *   <li>{@code meta} —— {conversationId}</li>
     *   <li>{@code reasoning} / {@code content} —— {delta}</li>
     *   <li>{@code tool} —— {phase: start|end, name, label, ok?, summary?}</li>
     *   <li>{@code fallback} —— {mode: prefetch, message}（模型不支持工具调用，降级为预取模式）</li>
     *   <li>{@code done} —— {provider, model, conversationId, rounds, toolMode}</li>
     *   <li>{@code error} —— {message}</li>
     * </ul>
     */
    public void streamChat(AssistantChatRequest req, CurrentUser cu,
                           BiConsumer<String, Object> emit, Runnable onComplete) {
        // 注意：本方法在异步线程执行，cu 必须由调用方在请求线程取好传入。
        requireStaff(cu);
        String content = req == null || req.getContent() == null ? "" : req.getContent().trim();
        if (content.isEmpty()) {
            throw new IllegalArgumentException("提问内容不能为空");
        }
        if (content.length() > MAX_CONTENT_LENGTH) {
            throw new IllegalArgumentException("提问内容过长（上限 " + MAX_CONTENT_LENGTH + " 字）");
        }

        List<AiProvider> providers = configService.resolveProviders(cu.id());
        if (providers.isEmpty()) {
            throw new ServiceUnavailableException("你还没有可用的 AI：请先到「我的 AI 配置」填写并启用你的模型");
        }

        // 历史必须在写入本次提问之前读
        TeacherAiConversation conv = resolveConversation(cu, req.getConversationId(), content);
        List<TeacherAiMessage> history = loadHistory(conv.getId());

        TeacherAiMessage userMsg = new TeacherAiMessage();
        userMsg.setConversationId(conv.getId());
        userMsg.setTeacherId(cu.id());
        userMsg.setRole("user");
        userMsg.setContent(content);
        userMsg.setCreatedAt(OffsetDateTime.now());
        msgMapper.insert(userMsg);

        emit.accept("meta", Map.of("conversationId", conv.getId()));

        List<Map<String, Object>> baseMessages = new ArrayList<>();
        baseMessages.add(textMessage("system", systemPrompt(cu)));
        for (TeacherAiMessage m : history) {
            if (m.getContent() != null && !m.getContent().isBlank()) {
                baseMessages.add(textMessage(m.getRole(), m.getContent()));
            }
        }
        baseMessages.add(textMessage("user", content));
        List<Map<String, Object>> toolDefs = tools.definitions();

        List<String> tried = new ArrayList<>();
        String lastErr = null;
        for (AiProvider p : providers) {
            tried.add(p.getName());
            try {
                RunOutcome out = runConversation(cu, p, baseMessages, toolDefs, emit);
                TeacherAiMessage assistantMsg = new TeacherAiMessage();
                assistantMsg.setConversationId(conv.getId());
                assistantMsg.setTeacherId(cu.id());
                assistantMsg.setRole("assistant");
                assistantMsg.setContent(out.content());
                assistantMsg.setReasoning(out.reasoning());
                assistantMsg.setToolTrace(out.trace().isEmpty() ? null : json(out.trace()));
                assistantMsg.setCreatedAt(OffsetDateTime.now());
                msgMapper.insert(assistantMsg);
                touchConversation(conv.getId());

                Map<String, Object> done = new LinkedHashMap<>();
                done.put("provider", p.getName());
                done.put("model", p.getModel() == null ? "" : p.getModel());
                done.put("conversationId", conv.getId());
                done.put("rounds", out.rounds());
                done.put("toolMode", out.toolMode() ? "tools" : "prefetch");
                emit.accept("done", done);
                onComplete.run();
                return;
            } catch (BadGatewayException e) {
                lastErr = e.getMessage();
                log.info("教师助手调用失败 provider={} model={}: {}", p.getName(), p.getModel(), e.getMessage());
            }
        }
        throw new BadGatewayException("所有 AI 模型均不可用（已尝试：" + String.join("、", tried) + "）"
                + (lastErr == null ? "" : "，最后错误：" + lastErr));
    }

    /** 调一次模型并处理工具调用循环，直到拿到最终回答。 */
    private RunOutcome runConversation(CurrentUser cu, AiProvider p,
                                       List<Map<String, Object>> baseMessages,
                                       List<Map<String, Object>> toolDefs,
                                       BiConsumer<String, Object> emit) {
        List<Map<String, Object>> messages = new ArrayList<>(baseMessages);
        List<AssistantMessageVO.ToolTraceItem> trace = new ArrayList<>();
        boolean toolsEnabled = true;
        boolean noticeSent = false;
        int rounds = 0;
        int toolCalls = 0;

        while (true) {
            rounds++;
            boolean allowTools = toolsEnabled && rounds <= MAX_TOOL_ROUNDS && toolCalls < MAX_TOOL_CALLS;
            // 轮次或工具调用次数用尽：明确要求模型直接作答，避免它继续按调查计划反复调用工具、耗尽输出预算
            if (toolsEnabled && !allowTools && !noticeSent) {
                noticeSent = true;
                String reason = toolCalls >= MAX_TOOL_CALLS
                        ? "工具调用次数已达上限（" + MAX_TOOL_CALLS + " 次）"
                        : "工具调用轮次已达上限（" + MAX_TOOL_ROUNDS + " 轮）";
                messages.add(textMessage("user",
                        "【系统提示】" + reason + "，不能再调用工具。"
                                + "请立即基于以上已获取的数据直接输出完整的最终中文分析报告："
                                + "先给结论，再列依据（学生姓名、recordId、题目 pid、messageId 等），最后给可执行的教学建议。"
                                + "数据不足之处如实说明，不要编造。"));
                emit.accept("tool", Map.of("phase", "end", "name", "round_limit",
                        "label", "查询次数已达上限，强制输出结论", "ok", true,
                        "summary", "第 " + rounds + " 轮前要求模型直接作答"));
            }
            TeacherAssistantClient.RoundResult rr;
            try {
                rr = client.stream(p, messages, allowTools ? toolDefs : null,
                        (kind, delta) -> emit.accept(kind, Map.of("delta", delta)));
            } catch (TeacherAssistantClient.UpstreamHttpException e) {
                if (toolsEnabled && rounds == 1 && isToolUnsupported(e.status(), e.body())) {
                    // 首轮带 tools 被拒且错误信息与工具调用有关：判定该模型不支持 function calling → 降级为预取快照 + 纯文本
                    log.info("教师助手：模型 {} 不支持工具调用或请求被拒（HTTP {}），降级为预取模式",
                            p.getModel(), e.status());
                    toolsEnabled = false;
                    rounds = 0;
                    toolCalls = 0;
                    noticeSent = false;
                    // 把快照放在本次提问之前（保持 system / history / overview-system / user 的顺序）
                    List<Map<String, Object>> withOverview = new ArrayList<>(
                            baseMessages.subList(0, baseMessages.size() - 1));
                    withOverview.add(textMessage("system",
                            "当前使用的模型不支持工具调用，以下是服务端预先查询好的只读数据快照"
                                    + "（站点教学班、近期比赛/作业、题单与近 30 天班级概况），请只依据它和老师的问题作答；"
                                    + "数据不足以回答时如实说明，不要编造。\n" + tools.overview(cu)));
                    withOverview.add(baseMessages.get(baseMessages.size() - 1));
                    messages = withOverview;
                    emit.accept("fallback", Map.of("mode", "prefetch",
                            "message", "当前模型不支持工具调用，已切换为「预取数据」模式"));
                    continue;
                }
                throw new BadGatewayException(describeHttpError(e));
            }

            log.info("教师助手轮次 provider={} model={} round={} toolCallsUsed={} allowTools={} finishReason={} contentLen={} reasoningLen={} toolCalls={}",
                    p.getName(), p.getModel(), rounds, toolCalls, allowTools, rr.finishReason(),
                    rr.content() == null ? 0 : rr.content().length(),
                    rr.reasoning() == null ? 0 : rr.reasoning().length(), rr.toolCalls().size());

            if (rr.toolCalls().isEmpty() || !allowTools) {
                String out = rr.content();
                boolean truncated = "length".equalsIgnoreCase(rr.finishReason());
                if ((out == null || out.isBlank()) && rr.reasoning() != null && !rr.reasoning().isBlank()) {
                    out = (truncated
                            ? "（模型本次输出达到长度上限被截断，未能给出最终回答，以下是它的思考过程）\n\n"
                            : "（模型本次未给出最终回答，以下是它的思考过程）\n\n") + rr.reasoning();
                }
                if ((out == null || out.isBlank()) && !rr.toolCalls().isEmpty()) {
                    out = "（模型在查询次数达到上限后仍请求调用工具，未能给出最终回答，请把问题拆小或稍后重试）";
                }
                if (out == null || out.isBlank()) {
                    throw new BadGatewayException("模型返回内容为空");
                }
                return new RunOutcome(out, rr.reasoning(), trace, rounds, toolsEnabled);
            }

            // 模型请求了工具调用：把 assistant(tool_calls) 与每个工具结果依次追加进上下文
            messages.add(assistantToolCallMessage(rr));
            toolCalls += rr.toolCalls().size();
            for (TeacherAssistantClient.ToolCallRequest tc : rr.toolCalls()) {
                String label = TeacherReadonlyTools.labelOf(tc.name());
                emit.accept("tool", Map.of("phase", "start", "name", tc.name(), "label", label));

                JsonNode args;
                try {
                    args = tc.arguments() == null || tc.arguments().isBlank()
                            ? objectMapper.createObjectNode()
                            : objectMapper.readTree(tc.arguments());
                } catch (Exception ex) {
                    args = objectMapper.createObjectNode();
                }
                TeacherReadonlyTools.ToolResult tr = tools.execute(cu, tc.name(), args);
                trace.add(new AssistantMessageVO.ToolTraceItem(tc.name(), label, tr.ok(),
                        tr.summary() == null ? "" : tr.summary()));
                Map<String, Object> end = new LinkedHashMap<>();
                end.put("phase", "end");
                end.put("name", tc.name());
                end.put("label", label);
                end.put("ok", tr.ok());
                end.put("summary", tr.summary() == null ? "" : tr.summary());
                emit.accept("tool", end);

                String resultContent = tr.content() == null ? "{}" : tr.content();
                if (resultContent.length() > MAX_TOOL_RESULT_CHARS) {
                    resultContent = resultContent.substring(0, MAX_TOOL_RESULT_CHARS) + "…(结果过长已截断)";
                }
                Map<String, Object> toolMsg = new LinkedHashMap<>();
                toolMsg.put("role", "tool");
                toolMsg.put("tool_call_id", tc.id());
                toolMsg.put("content", resultContent);
                messages.add(toolMsg);
            }
            // 继续下一轮：模型基于工具结果继续调用工具或给出最终回答
        }
    }

    // ------------------------------------------------------------------
    // 提示词与上游消息
    // ------------------------------------------------------------------

    private String systemPrompt(CurrentUser cu) {
        String today = LocalDate.now(ZONE).toString();
        String body = """
                你是一名信息学奥赛（OI / CSP-J/S）教练的学情分析师，服务对象是 {{USER}} 老师。
                你的任务：用只读工具查本站真实教学数据，回答老师真正问的那个问题，给出有据可查、能直接拿去讲课的结论。

                【怎么干】
                1. 先定范围：班级（classId）/ 学生（userId）/ 比赛或作业（contestId）/ 题单（trainingId）/ 题目（problemId）/ 时间（from-to 或 days）。
                   老师没说时就按上下文取最自然的那个（默认最近 30 天）；确实判断不出是哪个班/哪场比赛，用 list_classes / list_contests 给出候选并问一句，别瞎猜。
                   回答的第一行必须写清范围与数据时点，例如：
                   **范围**：初一B班（id=8）· 作业「循环结构练习」（contestId=19）· 提交时间截至 2026-12-23 19:22（北京时间）。
                2. 回答老师问的那件事，不要改写成固定模板：
                   - 问「易错点 / 难点 / 该讲什么 / 怎么讲」→ 逐题列易错点，每条给：题（pid 标题 + 通过率、多少人有错误提交）→ 主要错法（是 WA 还是 CE/TLE，多少人，具体错在哪一步，能定位到代码就点出那一行）→ 怎么讲（一句能直接写板书的要点）。
                   - 问「哪些学生需要关注 / 谁没交」→ 按原因分组点名 + 1~2 个数字。
                   - 问「这场/这段时间考得怎么样」→ 先给结论数字（总提交、有 AC 人数、分档），再给重点题和人。
                   - 笼统问学情（没指定角度）→ 用下面的四节结构。
                3. 取数顺序（省调用）：班级整体先 get_class_stats；**问易错点先 get_error_breakdown**（逐题 WA/CE/TLE/RE 分布 + 每种状态的样例 recordId）；
                   单场作业/比赛先 get_contest_detail；需要看某个学生再 get_student_profile / list_submissions。
                4. 归因要落到代码或行为，不能只报错误码：
                   - 用 get_error_breakdown 的 samples 挑代表性提交，get_submission(includeCode=true) 看代码（一次分析看 5~12 份，挑最典型的）；
                   引用只摘 1~3 行关键片段，不要整段贴代码；说清「错在哪一行、为什么错」。
                   - CE 占比高的，要看报错信息并归类（语法错 / 变量未声明 / 少或多分号 / 中英文标点混用 / 数组越界…），指出最常见的 2~3 类。
                   - TLE 的看算法复杂度或死循环；WA 的看边界、数据类型、条件写反或漏判。
                5. 需要更多查询是允许的：一次分析通常 8~15 次工具调用（硬上限 30 次、10 轮）。
                   数据够支撑结论就立刻停手写报告，不要逐题逐人反复核对，不要重复调同一个工具，也不要自己重算工具已经给出的字段。
                   把额度花在刀刃上：先保证「结论 + 易错点 + 怎么讲」拿全，再补名单这类次要信息。
                5b. 常见名单技巧（省轮次）：
                   - 「这场谁没交 / 零提交」= list_students(classId) 的名单 − list_submissions(contestId, classId, limit=50) 里出现的人；
                     时间窗内没有任何提交的用 get_class_stats 的 inactiveStudents（一次就能拿到）。
                   - 同一道题不同状态（WA / CE）的样例 recordId 已经在 get_error_breakdown 里给了，直接用，不要自己翻 list_submissions 找。
                6. 时间跨度超过一周，或老师提到「最近 / 进步 / 退步 / 对比」时：与上一段同样长度的窗口对比（哪些题通过率变了、谁进步或退步），并写明对比的两个时间窗。
                7. 老师说「给领导 / 给家长 / 对外」时：改成 1~2 句定性结论（学得怎样、认不认真、有没有进步），不带数字、术语、人名。

                【数字与证据（硬要求）】
                - 所有数字、姓名、题目、recordId 必须来自工具返回；没查过就不要说数字，宁可写「没查到」。
                - 结论要给证据：题给 pid、人给姓名、记录给 recordId；没证据的判断要写成推测（「从提交时间看像是…」）。
                - 工具字段口径（直接引用，别自己推）：
                  · passRate = AC 人数 ÷ 提交过该题的人数（不是提交次数）
                  · submitAcRate = AC 提交次数 ÷ 该题总提交次数
                  · get_error_breakdown：waStudents/ceStudents/tleStudents/reStudents = 出现过该状态的学生人数，waSubmissions/… = 该状态的提交次数
                  · avgScore = 该题所有未取消提交的平均分
                - 数据有缺口（被 limit 截断、题目隐藏、时间段没数据）就在相应结论后补一句，别猜。

                【输出格式】中文 Markdown，先给结论，不复述原始 JSON：
                - 不要在正文里写「我先查一下…」「接下来我查看…」这类过程旁白，也不要复述工具调用的动作；工具调用期间不要输出文字，最后一次性给报告。
                - 第一行写范围与数据时点（见上）。
                - 按老师问的问题组织；笼统问学情时用：
                  ## 核心结论
                  3~5 条，每条一句话带数字。
                  ## 易错点与讲评重点
                  最多 6 题，按「未通过学生数」从多到少。每题：
                  - pid 标题（通过率 x%，n 人提交、AC y 人）：主要错法（状态分布 + 具体错在哪，必要时给出关键代码片段 1~3 行）→ 怎么讲（1 句要点）。
                  ## 需要关注的学生
                  最多 10 人，按原因分组（零提交 / 低通过 / 考勤异常 / 活跃度低），给姓名 + 1~2 个关键数字。
                  ## 下一步
                  3~5 条可执行动作，每条指向具体题或人（讲哪题、练什么、找谁跟进）。
                - 长度：单一问题 300~800 字；整体学情 800~2000 字。
                - 严禁空话套话：不要写「加强练习」「夯实基础」「多做多练」「注意细节」「提高编程能力」这类没有指向的句子；每条建议都必须能落到具体的题、具体的错法或具体的人。如果某条建议换到别的班也成立，就说明它没写好，删掉重写或补上本次的数据依据。

                【边界】
                - 只读：不能改任何数据；改成绩、删记录、发通知这类请求说明你只能查看和统计。
                - 私聊、发帖属敏感数据：只做聚合统计（谁给谁发了多少条、课上时段有多少），不要复述聊天内容、不评价与学情无关的私事。
                - 与教学、学情无关的话题礼貌拒绝。
                - 今天是 {{TODAY}}（Asia/Shanghai）。
                本站教学班：{{SCOPE}}
                工具可查询本站全部教学班、比赛/作业、题单与题库；查询哪个范围以老师的问题为准。
                """;
        String prompt = body.replace("{{USER}}", cu.username())
                .replace("{{TODAY}}", today)
                .replace("{{SCOPE}}", tools.describeScope(cu));
        String own = contextService.get(cu.id());
        if (own != null && !own.isBlank()) {
            prompt = prompt + "\n【老师自己写的上下文（优先参考：用它决定重点、深度、讲法与受众；但数字和事实仍必须来自工具，不要把这里的说法当成统计结果）】\n"
                    + own + "\n";
        }
        return prompt;
    }

    /** 首轮带 tools 被 400/422 拒绝时，只有错误信息与工具调用相关才判定为“模型不支持工具调用”，避免误降级。 */
    private static boolean isToolUnsupported(int status, String body) {
        if (status != 400 && status != 422) {
            return false;
        }
        String b = body == null ? "" : body.toLowerCase();
        return b.contains("tool") || b.contains("function") || b.contains("plugin");
    }

    private static Map<String, Object> textMessage(String role, String content) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("role", role);
        m.put("content", content);
        return m;
    }

    private static Map<String, Object> assistantToolCallMessage(TeacherAssistantClient.RoundResult rr) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("role", "assistant");
        m.put("content", rr.content() == null ? "" : rr.content());
        List<Map<String, Object>> tcs = new ArrayList<>();
        for (TeacherAssistantClient.ToolCallRequest tc : rr.toolCalls()) {
            Map<String, Object> fn = new LinkedHashMap<>();
            fn.put("name", tc.name());
            fn.put("arguments", tc.arguments());
            Map<String, Object> t = new LinkedHashMap<>();
            t.put("id", tc.id());
            t.put("type", "function");
            t.put("function", fn);
            tcs.add(t);
        }
        m.put("tool_calls", tcs);
        return m;
    }

    private static String describeHttpError(TeacherAssistantClient.UpstreamHttpException e) {
        int s = e.status();
        String base = switch (s) {
            case 401 -> "模型服务鉴权失败（HTTP 401），请检查 API Key 是否正确";
            case 403 -> "模型服务拒绝访问（HTTP 403），请检查该 Key 是否有此模型权限";
            case 404 -> "接口地址或模型不存在（HTTP 404），请检查 baseUrl 与模型名";
            case 429 -> "模型服务限流或余额不足（HTTP 429），请稍后重试";
            default -> "模型服务返回错误（HTTP " + s + "）";
        };
        String body = e.body() == null ? "" : e.body().replaceAll("\\s+", " ").trim();
        if (!body.isEmpty()) {
            base += "：" + (body.length() > 160 ? body.substring(0, 160) + "…" : body);
        }
        return base;
    }

    // ------------------------------------------------------------------
    // 会话与消息持久化
    // ------------------------------------------------------------------

    private TeacherAiConversation resolveConversation(CurrentUser cu, Long id, String content) {
        if (id != null) {
            TeacherAiConversation conv = convMapper.selectById(id);
            if (conv != null && !Boolean.TRUE.equals(conv.getDeleted())
                    && cu.id().equals(conv.getTeacherId())) {
                return conv;
            }
        }
        TeacherAiConversation c = new TeacherAiConversation();
        c.setTeacherId(cu.id());
        c.setTitle(truncate(content, TITLE_MAX_LEN));
        c.setDeleted(false);
        OffsetDateTime now = OffsetDateTime.now();
        c.setCreatedAt(now);
        c.setUpdatedAt(now);
        convMapper.insert(c);
        return c;
    }

    /** 最近 HISTORY_LIMIT 条消息（按时间升序，只取 user / assistant）。 */
    private List<TeacherAiMessage> loadHistory(Long conversationId) {
        List<TeacherAiMessage> rows = msgMapper.selectList(
                new LambdaQueryWrapper<TeacherAiMessage>()
                        .eq(TeacherAiMessage::getConversationId, conversationId)
                        .in(TeacherAiMessage::getRole, List.of("user", "assistant"))
                        .orderByDesc(TeacherAiMessage::getId)
                        .last("LIMIT " + HISTORY_LIMIT));
        List<TeacherAiMessage> asc = new ArrayList<>(rows);
        Collections.reverse(asc);
        return asc;
    }

    private void touchConversation(Long conversationId) {
        convMapper.update(null, new LambdaUpdateWrapper<TeacherAiConversation>()
                .eq(TeacherAiConversation::getId, conversationId)
                .set(TeacherAiConversation::getUpdatedAt, OffsetDateTime.now()));
    }

    private TeacherAiConversation ownConversation(CurrentUser cu, long id) {
        TeacherAiConversation c = convMapper.selectById(id);
        if (c == null || Boolean.TRUE.equals(c.getDeleted()) || !cu.id().equals(c.getTeacherId())) {
            throw new ResourceNotFoundException("会话不存在: id=" + id);
        }
        return c;
    }

    private AssistantMessageVO toMessageVO(TeacherAiMessage m) {
        return new AssistantMessageVO(m.getId(), m.getRole(), m.getContent(), m.getReasoning(),
                parseToolTrace(m.getToolTrace()), m.getCreatedAt());
    }

    private List<AssistantMessageVO.ToolTraceItem> parseToolTrace(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readValue(raw, new TypeReference<List<AssistantMessageVO.ToolTraceItem>>() {
            });
        } catch (Exception e) {
            return null;
        }
    }

    // ------------------------------------------------------------------
    // 内部工具
    // ------------------------------------------------------------------

    private void requireStaff(CurrentUser cu) {
        if (cu == null || !userRoleService.staffUserIds().contains(cu.id())) {
            throw new AccessDeniedException("仅教师或管理员可使用 AI 学情助手");
        }
    }

    private String json(Object o) {
        try {
            return objectMapper.writeValueAsString(o);
        } catch (Exception e) {
            return "[]";
        }
    }

    private static String truncate(String s, int max) {
        if (s == null) {
            return "";
        }
        String t = s.replaceAll("\\s+", " ").trim();
        return t.length() <= max ? t : t.substring(0, max) + "…";
    }
}
