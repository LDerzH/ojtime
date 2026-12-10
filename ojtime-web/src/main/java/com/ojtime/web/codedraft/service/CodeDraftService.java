package com.ojtime.web.codedraft.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.ojtime.web.codedraft.dto.CodeDraftVO;
import com.ojtime.web.codedraft.entity.CodeDraft;
import com.ojtime.web.codedraft.mapper.CodeDraftMapper;
import com.ojtime.web.problem.entity.Problem;
import com.ojtime.web.problem.mapper.ProblemMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;

/**
 * 编程题代码草稿服务（跨设备同步）。
 *
 * <ul>
 *   <li>{@link #get} —— 取本人该题该语言草稿；无则空。</li>
 *   <li>{@link #save} —— 原子 upsert；空 code 视为<b>清空</b>（删行）。</li>
 * </ul>
 * 每 {@code (user_id, problem_id, language)} 一条，按语言分别保存。
 */
@Service
public class CodeDraftService {

    /** 代码上限（字符数），与提交上限一致，防超大载荷。 */
    public static final int MAX_CODE_CHARS = 200_000;

    private final CodeDraftMapper draftMapper;
    private final ProblemMapper problemMapper;

    public CodeDraftService(CodeDraftMapper draftMapper, ProblemMapper problemMapper) {
        this.draftMapper = draftMapper;
        this.problemMapper = problemMapper;
    }

    private static String normLang(String lang) {
        String l = lang == null || lang.isBlank() ? "cpp" : lang.trim().toLowerCase(Locale.ROOT);
        return l;
    }

    public CodeDraftVO get(Long userId, Long problemId, String language) {
        requireProblem(problemId);
        String lang = normLang(language);
        CodeDraft d = draftMapper.selectOne(new LambdaQueryWrapper<CodeDraft>()
                .eq(CodeDraft::getUserId, userId)
                .eq(CodeDraft::getProblemId, problemId)
                .eq(CodeDraft::getLanguage, lang)
                .last("LIMIT 1"));
        CodeDraftVO vo = new CodeDraftVO();
        vo.setLanguage(lang);
        if (d != null) {
            vo.setCode(d.getCode());
            vo.setUpdatedAt(d.getUpdatedAt());
        }
        return vo;
    }

    @Transactional
    public CodeDraftVO save(Long userId, Long problemId, String language, String code) {
        requireProblem(problemId);
        String lang = normLang(language);
        if (code == null || code.isEmpty()) {
            // 空 → 清空该语言草稿
            draftMapper.delete(new LambdaQueryWrapper<CodeDraft>()
                    .eq(CodeDraft::getUserId, userId)
                    .eq(CodeDraft::getProblemId, problemId)
                    .eq(CodeDraft::getLanguage, lang));
            CodeDraftVO vo = new CodeDraftVO();
            vo.setLanguage(lang);
            return vo;
        }
        if (code.length() > MAX_CODE_CHARS) {
            throw new IllegalArgumentException("代码过长（上限 " + MAX_CODE_CHARS + " 字符）");
        }
        draftMapper.upsert(userId, problemId, lang, code);
        return get(userId, problemId, lang);
    }

    private void requireProblem(Long problemId) {
        if (problemId == null) {
            throw new IllegalArgumentException("需提供 problemId");
        }
        Problem p = problemMapper.selectById(problemId);
        if (p == null || Boolean.TRUE.equals(p.getDeleted())) {
            throw new com.ojtime.web.common.ResourceNotFoundException("题目不存在: id=" + problemId);
        }
    }
}
