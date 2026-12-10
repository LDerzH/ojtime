package com.ojtime.web.objective.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ojtime.web.common.ResourceNotFoundException;
import com.ojtime.web.objective.dto.ObjectiveDraftVO;
import com.ojtime.web.objective.entity.ObjectiveDraft;
import com.ojtime.web.objective.mapper.ObjectiveDraftMapper;
import com.ojtime.web.problem.entity.Problem;
import com.ojtime.web.problem.mapper.ProblemMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 客观题作答草稿服务（阶段67）：跨设备同步的读写与清理。
 *
 * <p>语义：</p>
 * <ul>
 *   <li>{@link #get} —— 取本人该题草稿；无则返回空 answers / null updatedAt。</li>
 *   <li>{@link #save} —— 保存（原子 upsert）；answers 为 null / 空对象视为<b>清空</b>（删行）。</li>
 *   <li>{@link #clear} —— 删除本人该题草稿（提交成功 / 重置作答时调用）。</li>
 * </ul>
 *
 * <p>并发/覆盖策略：表上有 {@code (user_id, problem_id)} 唯一约束，写入走
 * {@code INSERT ... ON CONFLICT DO UPDATE} 原子 upsert，天然「本人唯一、后写覆盖前写」。
 * 未登录不落库（接口走登录闸门，前端未登录降级 localStorage）。</p>
 */
@Service
public class ObjectiveDraftService {

    private static final Logger log = LoggerFactory.getLogger(ObjectiveDraftService.class);

    /** 草稿 JSON 序列化后的字节上限（256KB），防超大载荷。 */
    public static final int MAX_BYTES = 256 * 1024;

    /** 草稿最多题数（防恶意海量键）。 */
    public static final int MAX_ENTRIES = 5000;

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final ObjectiveDraftMapper draftMapper;
    private final ProblemMapper problemMapper;

    public ObjectiveDraftService(ObjectiveDraftMapper draftMapper, ProblemMapper problemMapper) {
        this.draftMapper = draftMapper;
        this.problemMapper = problemMapper;
    }

    /** 取本人该题草稿（无草稿 → 空 answers / null updatedAt）。 */
    public ObjectiveDraftVO get(Long userId, Long problemId) {
        requireProblem(problemId);
        ObjectiveDraft draft = draftMapper.selectOne(new LambdaQueryWrapper<ObjectiveDraft>()
                .eq(ObjectiveDraft::getUserId, userId)
                .eq(ObjectiveDraft::getProblemId, problemId)
                .last("LIMIT 1"));
        ObjectiveDraftVO vo = new ObjectiveDraftVO();
        if (draft != null) {
            vo.setAnswers(parse(draft.getAnswers()));
            vo.setUpdatedAt(draft.getUpdatedAt());
        }
        return vo;
    }

    /** 保存草稿；answers 为 null / 空对象 → 清空（删行）并返回空草稿。 */
    @Transactional
    public ObjectiveDraftVO save(Long userId, Long problemId, Map<String, Object> answers) {
        requireProblem(problemId);
        if (answers == null || answers.isEmpty()) {
            clear(userId, problemId);
            return new ObjectiveDraftVO();
        }
        String json = validateAndSerialize(answers);
        draftMapper.upsert(userId, problemId, json);
        // 打日志便于排障；草稿保存频繁，不打完整内容
        log.debug("客观题草稿已保存 user={} problem={} entries={}", userId, problemId, answers.size());
        return get(userId, problemId);
    }

    /** 删除本人该题草稿（幂等）。 */
    @Transactional
    public void clear(Long userId, Long problemId) {
        requireProblem(problemId);
        draftMapper.delete(new LambdaQueryWrapper<ObjectiveDraft>()
                .eq(ObjectiveDraft::getUserId, userId)
                .eq(ObjectiveDraft::getProblemId, problemId));
    }

    /**
     * 删除本人该题草稿（不校验题目存在、不抛异常）—— 提交成功后由 {@code RecordService} 调用，
     * 任何失败都不能影响提交主流程。
     */
    public void clearQuietly(Long userId, Long problemId) {
        if (userId == null || problemId == null) {
            return;
        }
        try {
            draftMapper.delete(new LambdaQueryWrapper<ObjectiveDraft>()
                    .eq(ObjectiveDraft::getUserId, userId)
                    .eq(ObjectiveDraft::getProblemId, problemId));
        } catch (Exception e) {
            log.warn("清除客观题草稿失败（不影响提交） user={} problem={} err={}",
                    userId, problemId, e.getMessage());
        }
    }

    // ------------------------------------------------------------------
    // 内部
    // ------------------------------------------------------------------

    private void requireProblem(Long problemId) {
        if (problemId == null) {
            throw new IllegalArgumentException("需提供 problemId");
        }
        Problem p = problemMapper.selectById(problemId);
        if (p == null || Boolean.TRUE.equals(p.getDeleted())) {
            throw new ResourceNotFoundException("题目不存在: id=" + problemId);
        }
    }

    /**
     * 校验并规范化草稿，序列化为 JSON 文本。
     *
     * <p>规则：题号非空白；每个答案值必须是字符串或「字符串列表」（列表内元素统一转字符串）；
     * 条目数不超过 {@link #MAX_ENTRIES}；序列化后不超过 {@link #MAX_BYTES}。</p>
     */
    static String validateAndSerialize(Map<String, Object> answers) {
        if (answers.size() > MAX_ENTRIES) {
            throw new IllegalArgumentException("草稿题数过多（上限 " + MAX_ENTRIES + "）");
        }
        Map<String, Object> normalized = new LinkedHashMap<>();
        for (Map.Entry<String, Object> e : answers.entrySet()) {
            String key = e.getKey() == null ? "" : e.getKey().trim();
            if (key.isEmpty()) {
                throw new IllegalArgumentException("草稿题号不能为空");
            }
            Object v = e.getValue();
            if (v == null) {
                normalized.put(key, "");
            } else if (v instanceof Collection<?> col) {
                java.util.List<String> list = new java.util.ArrayList<>(col.size());
                for (Object item : col) {
                    list.add(item == null ? "" : String.valueOf(item));
                }
                normalized.put(key, list);
            } else {
                normalized.put(key, String.valueOf(v));
            }
        }
        String json;
        try {
            json = MAPPER.writeValueAsString(normalized);
        } catch (Exception ex) {
            throw new IllegalArgumentException("草稿序列化失败: " + ex.getMessage());
        }
        if (json.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > MAX_BYTES) {
            throw new IllegalArgumentException("草稿体积过大（上限 " + (MAX_BYTES / 1024) + "KB）");
        }
        return json;
    }

    /** 解析存储的草稿 JSON；null / 非法 → 空映射（不抛异常）。 */
    static Map<String, Object> parse(String json) {
        if (json == null || json.isBlank()) {
            return new LinkedHashMap<>();
        }
        try {
            Map<String, Object> parsed = MAPPER.readValue(json, new TypeReference<Map<String, Object>>() {
            });
            return parsed == null ? new LinkedHashMap<>() : parsed;
        } catch (Exception e) {
            log.warn("客观题草稿解析失败，按空处理: {}", json);
            return new LinkedHashMap<>();
        }
    }
}
