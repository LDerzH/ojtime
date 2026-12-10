package com.ojtime.web.aitask;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.ojtime.web.aitask.dto.AiMakerTaskPageVO;
import com.ojtime.web.aitask.dto.AiMakerTaskVO;
import com.ojtime.web.aitask.dto.InternalAiMakerTaskUpdateRequest;
import com.ojtime.web.aitask.entity.AiMakerTask;
import com.ojtime.web.aitask.mapper.AiMakerTaskMapper;
import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.auth.JwtService;
import com.ojtime.web.common.ResourceNotFoundException;
import com.ojtime.web.common.TooManyRequestsException;
import com.ojtime.web.setting.SystemSettingService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;
import java.util.Set;

/**
 * AI 造题任务服务（172）。
 *
 * <p>职责：建任务（含频次限制）→ 异步触发 OpenClaw 造题 agent → 供 agent 回填进度/结果 →
 * 供前端查询。</p>
 */
@Service
public class AiMakerTaskService {

    private static final Logger log = LoggerFactory.getLogger(AiMakerTaskService.class);

    /** 需求文本长度上限（字符）。 */
    private static final int PROMPT_MAX = 2000;

    /** 合法状态集合。 */
    private static final Set<String> VALID_STATUS = Set.of("queued", "running", "done", "failed");

    /** 172b：给造题 agent 的提出人短期令牌有效期（分钟）。 */
    private static final long SHORT_TOKEN_MINUTES = 30L;

    private final AiMakerTaskMapper mapper;
    private final AiMakerHookService hookService;
    private final SystemSettingService settingService;
    private final JwtService jwtService;

    public AiMakerTaskService(AiMakerTaskMapper mapper,
                              AiMakerHookService hookService,
                              SystemSettingService settingService,
                              JwtService jwtService) {
        this.mapper = mapper;
        this.hookService = hookService;
        this.settingService = settingService;
        this.jwtService = jwtService;
    }

    // ------------------------------------------------------------------ 写

    /**
     * 建任务 + 异步触发 agent。
     *
     * @param cu     当前登录用户（教师 / 管理员，由 controller 已校验）
     * @param prompt 造题需求
     * @return 新建任务的视图（status=queued）
     */
    public AiMakerTaskVO create(CurrentUser cu, String prompt) {
        String text = prompt == null ? "" : prompt.trim();
        if (text.isEmpty()) {
            throw new IllegalArgumentException("请填写造题需求");
        }
        if (text.length() > PROMPT_MAX) {
            throw new IllegalArgumentException("造题需求不能超过 " + PROMPT_MAX + " 字");
        }
        // 频次限制：同一用户最近 N 分钟提交数上限
        int windowMin = intSetting("aitask.rateWindowMinutes", 10);
        int max = intSetting("aitask.rateMax", 5);
        if (windowMin > 0 && max > 0) {
            long recent = mapper.countRecent(cu.id(), windowMin);
            if (recent >= max) {
                throw new TooManyRequestsException(
                        "提交过于频繁：每 " + windowMin + " 分钟最多 " + max + " 次，请稍后再试");
            }
        }
        AiMakerTask task = new AiMakerTask();
        task.setUserId(cu.id());
        task.setUsername(cu.username());
        task.setPrompt(text);
        task.setStatus("queued");
        OffsetDateTime now = OffsetDateTime.now();
        task.setCreatedAt(now);
        task.setUpdatedAt(now);
        mapper.insert(task);

        // 异步触发造题 agent（失败仅记日志，不影响建任务）
        // 172b：为提出人签发短期 JWT，随 hook 消息传给 agent，使 agent 以「提出人身份」建题
        //       → 题目 owner = 提出人；token 不落库、不写日志。
        String userToken = jwtService.generateShortLived(cu, SHORT_TOKEN_MINUTES);
        hookService.trigger(task.getId(), cu.username(), cu.id(), userToken, text);

        return toVO(task);
    }

    /**
     * agent 回填（内部接口）：只更新给定字段。
     *
     * @throws ResourceNotFoundException 任务不存在
     */
    public AiMakerTaskVO updateFromAgent(InternalAiMakerTaskUpdateRequest req) {
        if (req == null || req.taskId() == null) {
            throw new IllegalArgumentException("taskId 必填");
        }
        AiMakerTask task = mapper.selectById(req.taskId());
        if (task == null) {
            throw new ResourceNotFoundException("任务不存在: " + req.taskId());
        }
        if (req.status() != null) {
            String st = req.status().trim();
            if (!st.isEmpty()) {
                if (!VALID_STATUS.contains(st)) {
                    throw new IllegalArgumentException("非法状态: " + st);
                }
                task.setStatus(st);
            }
        }
        if (req.result() != null) {
            task.setResult(req.result());
        }
        if (req.problemId() != null) {
            task.setProblemId(req.problemId());
        }
        if (req.problemPid() != null) {
            task.setProblemPid(req.problemPid());
        }
        if (req.error() != null) {
            task.setError(req.error());
        }
        task.setUpdatedAt(OffsetDateTime.now());
        mapper.updateById(task);
        log.info("AI 造题任务回填 task={} status={}", task.getId(), task.getStatus());
        return toVO(task);
    }

    // ------------------------------------------------------------------ 读

    /** 单条：本人或管理员可见。 */
    public AiMakerTaskVO get(CurrentUser cu, long id) {
        AiMakerTask task = mapper.selectById(id);
        if (task == null) {
            throw new ResourceNotFoundException("任务不存在");
        }
        boolean admin = isAdmin(cu);
        if (!admin && !task.getUserId().equals(cu.id())) {
            throw new AccessDeniedException("无权查看该任务");
        }
        return toVO(task);
    }

    /**
     * 列表（倒序分页）。
     *
     * @param all 仅管理员有效：true 看全部，false 只看自己
     */
    public AiMakerTaskPageVO page(CurrentUser cu, long page, long size, boolean all) {
        long p = Math.max(1, page);
        long s = Math.min(Math.max(1, size <= 0 ? 20 : size), 100);
        LambdaQueryWrapper<AiMakerTask> w = new LambdaQueryWrapper<>();
        if (!(all && isAdmin(cu))) {
            w.eq(AiMakerTask::getUserId, cu.id());
        }
        w.orderByDesc(AiMakerTask::getCreatedAt).orderByDesc(AiMakerTask::getId);
        Page<AiMakerTask> result = mapper.selectPage(new Page<>(p, s), w);

        AiMakerTaskPageVO vo = new AiMakerTaskPageVO();
        vo.setTotal(result.getTotal());
        vo.setPage(p);
        vo.setSize(s);
        for (AiMakerTask row : result.getRecords()) {
            vo.getItems().add(toVO(row));
        }
        return vo;
    }

    // ------------------------------------------------------------------ 辅助

    private boolean isAdmin(CurrentUser cu) {
        return cu != null && cu.hasPermission(com.ojtime.web.auth.perm.PermKeys.IDENTITY_ADMIN);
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

    private static AiMakerTaskVO toVO(AiMakerTask t) {
        AiMakerTaskVO vo = new AiMakerTaskVO();
        vo.setId(t.getId());
        vo.setUserId(t.getUserId());
        vo.setUsername(t.getUsername());
        vo.setPrompt(t.getPrompt());
        vo.setStatus(t.getStatus());
        vo.setResult(t.getResult());
        vo.setProblemId(t.getProblemId());
        vo.setProblemPid(t.getProblemPid());
        vo.setError(t.getError());
        vo.setCreatedAt(t.getCreatedAt());
        vo.setUpdatedAt(t.getUpdatedAt());
        return vo;
    }
}
