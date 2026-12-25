package com.ojtime.web.aimaker;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.ojtime.web.aimaker.dto.AiMakerMessageVO;
import com.ojtime.web.aimaker.dto.AiMakerSessionDetailVO;
import com.ojtime.web.aimaker.dto.AiMakerSessionPageVO;
import com.ojtime.web.aimaker.dto.AiMakerSessionVO;
import com.ojtime.web.aimaker.dto.InternalAiMakerReplyRequest;
import com.ojtime.web.aimaker.dto.SendMessageRequest;
import com.ojtime.web.aimaker.entity.AiMakerMessage;
import com.ojtime.web.aimaker.entity.AiMakerSession;
import com.ojtime.web.aimaker.mapper.AiMakerMessageMapper;
import com.ojtime.web.aimaker.mapper.AiMakerSessionMapper;
import com.ojtime.web.aitask.AiMakerHookService;
import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.auth.JwtService;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.common.ResourceNotFoundException;
import com.ojtime.web.common.TooManyRequestsException;
import com.ojtime.web.file.entity.FileObject;
import com.ojtime.web.file.mapper.FileObjectMapper;
import com.ojtime.web.setting.SystemSettingService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * AI 造题 · 对话式服务（173）。
 *
 * <p>老师与造题 agent 多轮对话（像聊天）→ agent 讨论/定稿 → 老师点「确认并上传」→
 * 后端签发<b>新的短期令牌</b>并派发「确认上传」指令 → agent 建题入库 → 回填实际题号。</p>
 *
 * <p><b>硬闸门</b>：普通对话（{@link #sendMessage}）派发的消息里明确写「不要建题」；
 * 只有 {@link #finalizeUpload} 派发的消息带「确认上传」标记 + 令牌，agent 才被允许建题。</p>
 */
@Service
public class AiMakerChatService {

    private static final Logger log = LoggerFactory.getLogger(AiMakerChatService.class);

    /** 单条消息长度上限（字符）。 */
    private static final int CONTENT_MAX = 4000;

    /** 派发消息里拼装历史对话的字符上限（避免消息过大）。 */
    private static final int HISTORY_MAX = 12000;

    /** finalize 时为提出人签发的短期令牌有效期（分钟）。 */
    private static final long SHORT_TOKEN_MINUTES = 30L;

    /** 给 agent 的附件访问基址（本机 nginx 8088 → 后端 8080；图片公开可读 file.publicRead=true）。 */
    private static final String FILE_BASE = "http://127.0.0.1:8088";

    private final AiMakerSessionMapper sessionMapper;
    private final AiMakerMessageMapper messageMapper;
    private final FileObjectMapper fileObjectMapper;
    private final AiMakerHookService hookService;
    private final JwtService jwtService;
    private final SystemSettingService settingService;

    public AiMakerChatService(AiMakerSessionMapper sessionMapper,
                              AiMakerMessageMapper messageMapper,
                              FileObjectMapper fileObjectMapper,
                              AiMakerHookService hookService,
                              JwtService jwtService,
                              SystemSettingService settingService) {
        this.sessionMapper = sessionMapper;
        this.messageMapper = messageMapper;
        this.fileObjectMapper = fileObjectMapper;
        this.hookService = hookService;
        this.jwtService = jwtService;
        this.settingService = settingService;
    }

    // ------------------------------------------------------------------ 会话

    /** 新建对话（限流）。 */
    public AiMakerSessionVO createSession(CurrentUser cu) {
        int windowMin = intSetting("aimaker.rateWindowMinutes", 10);
        int max = intSetting("aimaker.rateMax", 10);
        if (windowMin > 0 && max > 0) {
            long recent = sessionMapper.countRecent(cu.id(), windowMin);
            if (recent >= max) {
                throw new TooManyRequestsException(
                        "新建对话过于频繁：每 " + windowMin + " 分钟最多 " + max + " 次，请稍后再试");
            }
        }
        AiMakerSession s = new AiMakerSession();
        s.setUserId(cu.id());
        s.setUsername(cu.username());
        s.setTitle("新对话");
        s.setStatus("active");
        OffsetDateTime now = OffsetDateTime.now();
        s.setCreatedAt(now);
        s.setUpdatedAt(now);
        sessionMapper.insert(s);
        return toVO(s);
    }

    /** 我的会话列表（倒序分页）；管理员加 all=true 可看全部。 */
    public AiMakerSessionPageVO listSessions(CurrentUser cu, long page, long size, boolean all) {
        long p = Math.max(1, page);
        long s = Math.min(Math.max(1, size <= 0 ? 20 : size), 100);
        LambdaQueryWrapper<AiMakerSession> w = new LambdaQueryWrapper<>();
        if (!(all && isAdmin(cu))) {
            w.eq(AiMakerSession::getUserId, cu.id());
        }
        w.orderByDesc(AiMakerSession::getUpdatedAt).orderByDesc(AiMakerSession::getId);
        Page<AiMakerSession> result = sessionMapper.selectPage(new Page<>(p, s), w);
        AiMakerSessionPageVO vo = new AiMakerSessionPageVO();
        vo.setTotal(result.getTotal());
        vo.setPage(p);
        vo.setSize(s);
        for (AiMakerSession row : result.getRecords()) {
            vo.getItems().add(toVO(row));
        }
        for (AiMakerSessionVO item : vo.getItems()) {
            item.setPendingReply(computePending(item));
        }
        return vo;
    }

    /** 「AI 正在处理中」：会话未关闭、且最后一条消息是用户发的（agent 还没回）。 */
    private Boolean computePending(AiMakerSessionVO item) {
        if (item == null || !"active".equals(item.getStatus())) {
            return false;
        }
        LambdaQueryWrapper<AiMakerMessage> w = new LambdaQueryWrapper<>();
        w.eq(AiMakerMessage::getSessionId, item.getId())
                .orderByDesc(AiMakerMessage::getId)
                .last("LIMIT 1");
        AiMakerMessage last = messageMapper.selectOne(w);
        return last != null && "user".equals(last.getRole());
    }

    /** 会话详情（含全部消息，正序）。 */
    public AiMakerSessionDetailVO detail(CurrentUser cu, long sessionId) {
        AiMakerSession session = requireVisible(cu, sessionId);
        AiMakerSessionDetailVO vo = new AiMakerSessionDetailVO();
        AiMakerSessionVO sv = toVO(session);
        sv.setPendingReply(computePending(sv));
        vo.setSession(sv);
        vo.setMessages(listMessages(sessionId));
        return vo;
    }

    // ------------------------------------------------------------------ 消息

    /**
     * 发送一条对话消息：入库 + 异步派发给 agent（对话模式，agent 只讨论不建题）。
     *
     * <p>立即返回；前端轮询会话详情拿 assistant 新回复。</p>
     */
    public AiMakerMessageVO sendMessage(CurrentUser cu, long sessionId, SendMessageRequest req) {
        AiMakerSession session = requireVisible(cu, sessionId);
        if (!"active".equals(session.getStatus())) {
            throw new IllegalArgumentException("该会话已结束，无法继续发送");
        }
        String text = req == null || req.content() == null ? "" : req.content().trim();
        if (text.isEmpty()) {
            throw new IllegalArgumentException("消息内容不能为空");
        }
        if (text.length() > CONTENT_MAX) {
            throw new IllegalArgumentException("消息不能超过 " + CONTENT_MAX + " 字");
        }
        List<Long> attIds = normalizeAttachmentIds(req.attachmentIds());

        AiMakerMessage msg = new AiMakerMessage();
        msg.setSessionId(sessionId);
        msg.setRole("user");
        msg.setContent(text);
        msg.setAttachmentIds(joinIds(attIds));
        msg.setCreatedAt(OffsetDateTime.now());
        messageMapper.insert(msg);

        // 首条消息 → 用摘要作为会话标题
        if (isDefaultTitle(session.getTitle())) {
            session.setTitle(summarize(text));
        }
        session.setUpdatedAt(OffsetDateTime.now());
        sessionMapper.updateById(session);

        // 组装派发消息（普通对话，明确禁止建题）
        List<FileObject> atts = loadAttachments(attIds);
        String dispatch = buildChatDispatch(session, text, atts);
        hookService.dispatch(sessionKey(sessionId), dispatch);

        log.info("AI 造题对话消息入库 session={} msg={} attachments={}", sessionId, msg.getId(), attIds.size());
        return toVO(msg);
    }

    /**
     * 确认上传（硬闸门）：老师明确表示「确认/上传/可以了」时调用。
     *
     * <p>后端<b>此刻</b>为用户签发新的短期令牌，并派发带「确认上传」标记 + 令牌 + 可选题号的指令；
     * agent 收到后才被允许建题。</p>
     *
     * @param pid 老师指定的题号（可空 = agent 自动取 T 系列下一个空号）
     */
    public AiMakerSessionVO finalizeUpload(CurrentUser cu, long sessionId, String pid) {
        AiMakerSession session = requireVisible(cu, sessionId);
        if (!"active".equals(session.getStatus())) {
            throw new IllegalArgumentException("该会话已结束");
        }
        if (session.getProblemPid() != null && !session.getProblemPid().isBlank()) {
            throw new IllegalArgumentException("该会话已建题（" + session.getProblemPid() + "），无需重复上传");
        }
        String wantPid = pid == null ? "" : pid.trim();
        if (!wantPid.isEmpty() && !wantPid.matches("[A-Za-z0-9_-]{1,16}")) {
            throw new IllegalArgumentException("题号格式非法（1-16 位字母/数字/下划线/连字符）");
        }

        // 记录系统事件（老师确认上传）
        AiMakerMessage sys = new AiMakerMessage();
        sys.setSessionId(sessionId);
        sys.setRole("system");
        sys.setContent(wantPid.isEmpty()
                ? "老师已确认上传（题号默认走 T 系列下一个空号）。"
                : "老师已确认上传，指定题号：" + wantPid + "。");
        sys.setCreatedAt(OffsetDateTime.now());
        messageMapper.insert(sys);

        // 此刻签发新的短期令牌（不落库、不写日志）
        String userToken = jwtService.generateShortLived(cu, SHORT_TOKEN_MINUTES);
        String dispatch = buildFinalizeDispatch(session, wantPid, userToken);
        hookService.dispatch(sessionKey(sessionId), dispatch);

        session.setUpdatedAt(OffsetDateTime.now());
        sessionMapper.updateById(session);
        log.info("AI 造题 finalize 已派发 session={} wantPid={}", sessionId, wantPid.isEmpty() ? "(默认T)" : "指定");
        return toVO(session);
    }

    /**
     * agent 回填回复（内部接口）：写入一条 assistant 消息；若带上题号则更新会话成果。
     */
    public AiMakerMessageVO replyFromAgent(InternalAiMakerReplyRequest req) {
        if (req == null || req.sessionId() == null) {
            throw new IllegalArgumentException("sessionId 必填");
        }
        String content = req.content() == null ? "" : req.content().trim();
        if (content.isEmpty()) {
            throw new IllegalArgumentException("content 不能为空");
        }
        AiMakerSession session = sessionMapper.selectById(req.sessionId());
        if (session == null) {
            throw new ResourceNotFoundException("会话不存在: " + req.sessionId());
        }
        AiMakerMessage msg = new AiMakerMessage();
        msg.setSessionId(req.sessionId());
        msg.setRole("assistant");
        msg.setContent(content);
        msg.setCreatedAt(OffsetDateTime.now());
        messageMapper.insert(msg);

        if (req.problemId() != null) {
            session.setProblemId(req.problemId());
        }
        if (req.problemPid() != null && !req.problemPid().isBlank()) {
            session.setProblemPid(req.problemPid().trim());
        }
        // agent 回复了 → 重置重试计数并解除 stuck（长耗时造题跑完后能自己恢复）
        session.setRetryCount(0);
        if ("stuck".equals(session.getStatus())) {
            session.setStatus("active");
        }
        session.setUpdatedAt(OffsetDateTime.now());
        sessionMapper.updateById(session);

        log.info("AI 造题 agent 回话入库 session={} msg={} pid={}", req.sessionId(), msg.getId(), session.getProblemPid());
        return toVO(msg);
    }

    // ------------------------------------------------------------------ watchdog 重试

    /**
     * watchdog 重试派发：重新构建最后一条用户消息的派发指令并发给 agent。
     *
     * <p>用于 agent 漏接消息 / 忘记调用 reply 接口时的兜底重试。
     * 复用 {@link #buildChatDispatch} 的逻辑，带上历史对话。</p>
     *
     * @return true 表示成功派发，false 表示无有效用户消息可重试
     */
    public boolean retryDispatch(long sessionId) {
        AiMakerSession session = sessionMapper.selectById(sessionId);
        if (session == null) {
            return false;
        }
        // 找最后一条 user 消息
        LambdaQueryWrapper<AiMakerMessage> w = new LambdaQueryWrapper<>();
        w.eq(AiMakerMessage::getSessionId, sessionId)
                .eq(AiMakerMessage::getRole, "user")
                .orderByDesc(AiMakerMessage::getId)
                .last("LIMIT 1");
        AiMakerMessage lastUser = messageMapper.selectOne(w);
        if (lastUser == null || lastUser.getContent() == null || lastUser.getContent().isBlank()) {
            return false;
        }
        List<Long> attIds = parseIds(lastUser.getAttachmentIds());
        List<FileObject> atts = loadAttachments(attIds);
        String dispatch = buildChatDispatch(session, lastUser.getContent(), atts);
        hookService.dispatch(sessionKey(sessionId), dispatch);

        // 重试计数 +1
        session.setRetryCount((session.getRetryCount() == null ? 0 : session.getRetryCount()) + 1);
        session.setUpdatedAt(OffsetDateTime.now());
        sessionMapper.updateById(session);

        log.info("AI 造题 watchdog 重试派发 session={} 第{}次", sessionId, session.getRetryCount());
        return true;
    }

    // ------------------------------------------------------------------ 辅助

    private AiMakerSession requireVisible(CurrentUser cu, long sessionId) {
        AiMakerSession s = sessionMapper.selectById(sessionId);
        if (s == null) {
            throw new ResourceNotFoundException("会话不存在");
        }
        if (!isAdmin(cu) && !Objects.equals(s.getUserId(), cu.id())) {
            throw new AccessDeniedException("无权访问该会话");
        }
        return s;
    }

    private List<AiMakerMessageVO> listMessages(long sessionId) {
        LambdaQueryWrapper<AiMakerMessage> w = new LambdaQueryWrapper<>();
        w.eq(AiMakerMessage::getSessionId, sessionId).orderByAsc(AiMakerMessage::getId);
        List<AiMakerMessage> rows = messageMapper.selectList(w);
        List<AiMakerMessageVO> out = new ArrayList<>(rows.size());
        for (AiMakerMessage m : rows) {
            out.add(toVO(m));
        }
        return out;
    }

    private List<Long> normalizeAttachmentIds(List<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return List.of();
        }
        List<Long> out = new ArrayList<>();
        for (Long id : ids) {
            if (id != null && id > 0 && !out.contains(id)) {
                out.add(id);
            }
        }
        return out;
    }

    private List<FileObject> loadAttachments(List<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return List.of();
        }
        try {
            Collection<FileObject> found = fileObjectMapper.selectBatchIds(ids);
            return new ArrayList<>(found);
        } catch (Exception e) {
            log.warn("加载附件失败(忽略): {}", e.getMessage());
            return List.of();
        }
    }

    private static String sessionKey(long sessionId) {
        return "hook:aimaker:" + sessionId;
    }

    private static boolean isDefaultTitle(String t) {
        return t == null || t.isBlank() || "新对话".equals(t);
    }

    private static String summarize(String text) {
        String oneLine = text.replaceAll("\\s+", " ").trim();
        return oneLine.length() > 40 ? oneLine.substring(0, 40) + "…" : oneLine;
    }

    private String buildChatDispatch(AiMakerSession s, String userText, List<FileObject> atts) {
        StringBuilder sb = new StringBuilder();
        sb.append("【AI 造题 · 对话 #").append(s.getId()).append("】\n");
        sb.append("提出人：").append(s.getUsername()).append("（userId=").append(s.getUserId()).append("）\n\n");
        sb.append("⚠️ 这是**普通对话**，不是上传指令。请只与老师讨论需求、给方案/提纲/草稿、回答提问，\n");
        sb.append("**绝对不要建题、不要调用任何建题/上传数据接口**——除非你收到另一条带「【AI 造题 · 确认上传】」的指令。\n\n");
        // 带上历史对话（去重：去掉刚入库的这条 user 消息，它会在下面单独作为「老师说」）
        String history = buildHistoryText(s.getId(), userText);
        if (!history.isEmpty()) {
            sb.append("===== 历史对话（供你参考上下文，务必结合前面的讨论）=====\n");
            sb.append(history);
            sb.append("===== 历史对话结束 =====\n\n");
        }
        sb.append("老师说：\n").append(userText).append("\n");
        if (atts != null && !atts.isEmpty()) {
            sb.append("\n附件（仅对话参考，不入题库）：\n");
            int i = 1;
            for (FileObject f : atts) {
                String url = FILE_BASE + "/api/files/" + f.getId();
                boolean image = f.getMime() != null && f.getMime().toLowerCase(Locale.ROOT).startsWith("image/");
                sb.append(i++).append(". ").append(image ? "[图片]" : "[文件]")
                        .append(" ").append(url)
                        .append(image ? "  ← 用 image 工具查看图片" : "  ← 用 web_fetch 读取内容").append("\n");
            }
        }
        sb.append("\n回话请调用 POST ").append(FILE_BASE).append("/api/internal/ai-maker-reply\n");
        sb.append("body: {\"secret\":\"<从 .qq-reply-secret 读取>\",\"sessionId\":").append(s.getId())
                .append(",\"content\":\"<你的回复，Markdown>\"}\n");
        sb.append("（secret 不要硬编码，从 /vol1/@apphome/trim.openclaw/data/workspace/.qq-reply-secret 读取。）");
        return sb.toString();
    }

    /**
     * 拼装该会话的历史对话文本（正序），用于在派发消息里补齐上下文，
     * 避免 agent 侧会话上下文丢失时「忘记之前说过的话」。
     *
     * <p>为避免消息过大：从最近往前取，累计字符上限 {@link #HISTORY_MAX}，超出则丢弃更早的消息
     * （并在开头标注「更早的对话已省略」）。跳过 system 角色消息。</p>
     *
     * @param sessionId    会话 id
     * @param currentText  当前这条 user 消息（已入库），需从历史里剔除避免重复
     */
    private String buildHistoryText(long sessionId, String currentText) {
        LambdaQueryWrapper<AiMakerMessage> w = new LambdaQueryWrapper<>();
        w.eq(AiMakerMessage::getSessionId, sessionId).orderByAsc(AiMakerMessage::getId);
        List<AiMakerMessage> rows = messageMapper.selectList(w);
        // 剔除最后一条与当前文本相同的 user 消息
        if (!rows.isEmpty()) {
            AiMakerMessage last = rows.get(rows.size() - 1);
            if ("user".equals(last.getRole()) && currentText != null
                    && currentText.equals(last.getContent())) {
                rows = rows.subList(0, rows.size() - 1);
            }
        }
        // 从后往前收集，控制总长度
        List<String> picked = new ArrayList<>();
        int total = 0;
        boolean truncated = false;
        for (int i = rows.size() - 1; i >= 0; i--) {
            AiMakerMessage m = rows.get(i);
            if (!"user".equals(m.getRole()) && !"assistant".equals(m.getRole())) {
                continue;
            }
            String who = "user".equals(m.getRole()) ? "老师" : "AI";
            String content = m.getContent() == null ? "" : m.getContent().trim();
            if (content.isEmpty()) {
                continue;
            }
            String line = who + "：" + content + "\n\n";
            if (total + line.length() > HISTORY_MAX) {
                truncated = true;
                break;
            }
            picked.add(line);
            total += line.length();
        }
        if (picked.isEmpty()) {
            return "";
        }
        StringBuilder hb = new StringBuilder();
        if (truncated) {
            hb.append("（更早的对话已省略）\n\n");
        }
        for (int i = picked.size() - 1; i >= 0; i--) {
            hb.append(picked.get(i));
        }
        return hb.toString();
    }

    private String buildFinalizeDispatch(AiMakerSession s, String wantPid, String userToken) {
        String pidLine = wantPid.isEmpty()
                ? "未指定 → 请自动取 T 系列下一个空号（查 problem 表现有 T 编号取 max 数字 +1，如 T0063）。"
                : "老师指定：" + wantPid + "（若已占用请回报冲突，不要强行覆盖）。";
        StringBuilder sb = new StringBuilder();
        sb.append("【AI 造题 · 确认上传 #").append(s.getId()).append("】\n");
        sb.append("⚠️ 老师已**明确确认上传**，这是唯一允许建题的时机，请立即执行建题。\n");
        sb.append("提出人：").append(s.getUsername()).append("（userId=").append(s.getUserId()).append("）\n");
        sb.append("题号：").append(pidLine).append("\n\n");
        // 带上历史对话（确认上传时用户可能没重复需求，建题需要完整上下文）
        String history = buildHistoryText(s.getId(), null);
        if (!history.isEmpty()) {
            sb.append("===== 历史对话（本次建题需求依据，务必结合前面的讨论定稿）=====\n");
            sb.append(history);
            sb.append("===== 历史对话结束 =====\n\n");
        }
        sb.append("你调用 OJTime 建题/上传接口时，请使用如下 Authorization 头（该提出人的短期令牌，约 30 分钟内有效，仅限本次建题；"
                + "**不得写入题面/日志/报告**）：\n"
                + "Authorization: Bearer ").append(userToken).append("\n\n"
                + "请按标准流程：题面（老师给了就用老师的，否则原创包装）→ 写 std → 写 gen → 暴力对拍≥300组零差异 → "
                + "全量复核 → 打包 → 用该令牌 POST /api/problems 建题 + POST /api/problems/{id}/data 上传数据。\n\n"
                + "题面格式要求：样例输入/输出必须用带编号的代码块，第一组用 ```input1 和 ```output1，第二组用 ```input2 和 ```output2，以此类推。"
                + " 前端会按编号自动配对渲染，不要用无标记的 ``` 或 ```text。\n\n"
                + "建成后请用 reply 接口回报**实际使用的题号**：\n"
                + "POST " + FILE_BASE + "/api/internal/ai-maker-reply\n"
                + "body: {\"secret\":\"<从 .qq-reply-secret 读取>\",\"sessionId\":").append(s.getId())
                .append(",\"content\":\"已建题，题号=T0063，...\",\"problemId\":<内部id>,\"problemPid\":\"T0063\"}");
        return sb.toString();
    }

    private boolean isAdmin(CurrentUser cu) {
        return cu != null && cu.hasPermission(PermKeys.IDENTITY_ADMIN);
    }

    private int intSetting(String key, int def) {
        try {
            String v = settingService.getRaw(key);
            if (v == null || v.isBlank()) {
                return def;
            }
            return Integer.parseInt(v.trim());
        } catch (Exception e) {
            return def;
        }
    }

    private static String joinIds(List<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return null;
        }
        StringBuilder sb = new StringBuilder();
        for (Long id : ids) {
            if (sb.length() > 0) {
                sb.append(',');
            }
            sb.append(id);
        }
        return sb.toString();
    }

    private static List<Long> parseIds(String s) {
        List<Long> out = new ArrayList<>();
        if (s == null || s.isBlank()) {
            return out;
        }
        for (String part : s.split(",")) {
            String t = part.trim();
            if (t.isEmpty()) {
                continue;
            }
            try {
                out.add(Long.parseLong(t));
            } catch (NumberFormatException ignore) {
                // 跳过非法
            }
        }
        return out;
    }

    private static AiMakerSessionVO toVO(AiMakerSession s) {
        AiMakerSessionVO vo = new AiMakerSessionVO();
        vo.setId(s.getId());
        vo.setUserId(s.getUserId());
        vo.setUsername(s.getUsername());
        vo.setTitle(s.getTitle());
        vo.setStatus(s.getStatus());
        vo.setProblemId(s.getProblemId());
        vo.setProblemPid(s.getProblemPid());
        vo.setCreatedAt(s.getCreatedAt());
        vo.setUpdatedAt(s.getUpdatedAt());
        return vo;
    }

    private static AiMakerMessageVO toVO(AiMakerMessage m) {
        AiMakerMessageVO vo = new AiMakerMessageVO();
        vo.setId(m.getId());
        vo.setRole(m.getRole());
        vo.setContent(m.getContent());
        vo.setAttachmentIds(parseIds(m.getAttachmentIds()));
        vo.setCreatedAt(m.getCreatedAt());
        return vo;
    }
}
