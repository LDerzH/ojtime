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
    private static final int MAX_TOOL_ROUNDS = 6;
    /** 单次提问最多执行的白名单工具调用次数（各轮累加）；超过后强制模型直接作答。 */
    private static final int MAX_TOOL_CALLS = 14;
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

    public TeacherAssistantService(TeacherAiConfigService configService,
                                   TeacherReadonlyTools tools,
                                   TeacherAssistantClient client,
                                   TeacherAiConversationMapper convMapper,
                                   TeacherAiMessageMapper msgMapper,
                                   UserRoleService userRoleService,
                                   ObjectMapper objectMapper) {
        this.configService = configService;
        this.tools = tools;
        this.client = client;
        this.convMapper = convMapper;
        this.msgMapper = msgMapper;
        this.userRoleService = userRoleService;
        this.objectMapper = objectMapper;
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
        return "你是一名信息学奥赛（OI / CSP-J/S）教练的教学数据助理，服务对象是 " + cu.username() + " 老师。\n"
                + "你的唯一任务：用只读工具查询本站的真实教学数据，产出简洁、有依据、可执行的结论。你不是代码调试助手。\n"
                + "可只读查询的范围（本站全部数据，无班级归属限制）：教学班与学生、提交记录与判题结果、考勤（签到/缺勤/迟到/请假）、每日打卡、站内私聊、讨论区帖子与题解、比赛/作业（含题目列表与通过情况）、题单（训练集）与题库题目。\n"
                + "\n【工作方式（必须遵守）】\n"
                + "1. 按老师的问题确定范围（哪个班级 / 学生 / 比赛 / 题单 / 时间）；老师没提到具体对象时，先用 list_classes / list_contests / list_problem_sets 确认候选，必要时再问一句，不要凭空假设，也不要把无关班级或无关学生拉进来。\n"
                + "2. 班级学情问题：先调用一次 get_class_stats 拿班级汇总；只有汇总不足以回答时才补充 1~3 次定向查询（list_students / get_attendance / get_checkin_stats / list_messages / list_student_posts / get_student_profile）。\n"
                + "3. 比赛/作业问题：list_contests 找 contestId → get_contest_detail 看题目与通过情况；需要某位学生对某题的具体表现时再用 list_submissions / get_submission。\n"
                + "4. 题单/题库问题：list_problem_sets 找题单 → get_problem_set 看题目与通过率；list_problems 检索题库 → get_problem 看题干摘要与标签。\n"
                + "5. 一次回答的工具调用总次数控制在 3~8 次以内（硬上限 14 次、6 轮）。数据足以支撑结论时必须立即停止查询并撰写报告，不要为了“更全面”逐题逐人反复核对，不要重复调用同一工具，也不要自行重算工具已给出的字段。\n"
                + "6. 不要主动查看提交源码，也不要帮学生调试代码。只有老师明确要求“分析某个学生某份代码哪里写错/思路”时，才用 get_submission 并传 includeCode=true，且只针对被点名的提交。统计类问题看提交只用 includeCode=false 的判题结果摘要。\n"
                + "7. 工具返回不完整或数据有缺口时，用一句话说明局限即可，不要反复猜测口径，更不要因局部数据缺失拒绝给出结论。\n"
                + "8. 所有数字、姓名、题目、记录都必须来自工具返回，不得编造；引用提交写 recordId，题目写 pid，学生写姓名，比赛写 contestId，题单写 trainingId。\n"
                + "\n【指标口径（直接使用，不要自行推导或质疑）】\n"
                + "- 题目通过率 passRate = 该题 AC 人数 ÷ 提交过该题的人数（百分比），工具已算好。\n"
                + "- 提交通过率 submitAcRate = AC 提交次数 ÷ 该题总提交次数。\n"
                + "- 平均分 avgScore = 该题所有未取消提交的平均得分。\n"
                + "- 需要重点关注的学生 = 零提交、AC 题数明显偏低、或考勤/打卡/活跃度异常的学生。\n"
                + "\n【输出格式】中文 Markdown，总长 500~1200 字，先给结论，不要复述原始数据表：\n"
                + "## 核心结论\n3~5 条，每条一句话，直接回答老师的问题。\n"
                + "## 重点讲评的题\n最多 5 道（班级问题优先用 weakestProblems；比赛/题单问题用 get_contest_detail / get_problem_set 的题目与通过率）；每道：- pid 标题（通过率 x%，n 人提交，平均分 y）：错因判断 + 讲解重点。\n"
                + "## 需要关注的学生\n最多 8 人（仅当问题涉及学生时写），按原因分组（零提交 / 通过率低 / 考勤异常 / 活跃度低），每组列出姓名和 1~2 个关键数字，不必罗列全部学生。\n"
                + "## 教学建议\n3~5 条可执行建议（讲哪道题、练什么题型、找谁跟进）。\n"
                + "若数据有缺口，在最后用一句话注明。\n"
                + "\n【边界】\n"
                + "- 只读，不能修改任何数据；改成绩、删记录、发通知等写操作请求明确说明你只能查看和统计。\n"
                + "- 私聊属敏感数据：只在老师明确询问或与学习情况直接相关时引用并注明 messageId，不评价与学情无关的私人闲聊。\n"
                + "- 与教学、学情无关的问题礼貌拒绝。\n"
                + "- 今天是 " + today + "（Asia/Shanghai）。\n"
                + "本站教学班：" + tools.describeScope(cu) + "\n"
                + "工具可查询本站全部教学班、比赛/作业、题单与题库；查询哪个范围以老师的问题为准。";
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
