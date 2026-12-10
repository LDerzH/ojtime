package com.ojtime.web.plan.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.auth.perm.PermissionService;
import com.ojtime.web.clazz.entity.Clazz;
import com.ojtime.web.clazz.mapper.ClazzMapper;
import com.ojtime.web.plan.dto.BoardStudentRow;
import com.ojtime.web.plan.dto.BoardVO;
import com.ojtime.web.plan.entity.Kp;
import com.ojtime.web.plan.entity.StudentKp;
import com.ojtime.web.plan.enums.KpState;
import com.ojtime.web.plan.mapper.KpMapper;
import com.ojtime.web.plan.mapper.PlanBoardMapper;
import com.ojtime.web.plan.mapper.StudentKpMapper;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 教练掌握表（看板第 3 块）数据服务 —— B3 出数据接口，B6 前端渲染。
 *
 * <p>行为学生（分页）、列为知识点（全量不分页，40~60 个）；无 student_kp 行的
 * 格子合成 unlearned 零值。列统计基于全班学生（不受分页影响）。
 * attention / gaps 第一步留空，第二、三步再填。</p>
 */
@Service
public class PlanBoardService {

    private final ClazzMapper clazzMapper;
    private final KpMapper kpMapper;
    private final PlanBoardMapper boardMapper;
    private final StudentKpMapper studentKpMapper;

    public PlanBoardService(ClazzMapper clazzMapper,
                            KpMapper kpMapper,
                            PlanBoardMapper boardMapper,
                            StudentKpMapper studentKpMapper) {
        this.clazzMapper = clazzMapper;
        this.kpMapper = kpMapper;
        this.boardMapper = boardMapper;
        this.studentKpMapper = studentKpMapper;
    }

    /** 掌握表 JSON（学生分页；列与列统计全量）。 */
    public BoardVO board(Long classId, List<Long> kpIdFilter, String keyword, int page, int size) {
        PermissionService.require(PermKeys.PLAN_BOARD_VIEW);
        Clazz clazz = requireClazz(classId);
        int p = Math.max(1, page);
        int s = size <= 0 ? 20 : Math.min(size, 200);

        List<Kp> kps = kpMapper.selectList(new LambdaQueryWrapper<Kp>()
                .eq(Kp::getDeleted, false)
                .orderByAsc(Kp::getSortOrder)
                .orderByAsc(Kp::getId));
        if (kpIdFilter != null && !kpIdFilter.isEmpty()) {
            kps.removeIf(k -> !kpIdFilter.contains(k.getId()));
        }
        List<Long> kpIds = kps.stream().map(Kp::getId).toList();

        long total = boardMapper.countClassStudents(classId, keyword);
        List<BoardStudentRow> rows = boardMapper.listClassStudents(classId, keyword, s, (p - 1) * s);
        List<Long> pageStudentIds = rows.stream().map(BoardStudentRow::getUserId).toList();

        // 当前页格子
        Map<Long, Map<Long, StudentKp>> rowMap = new HashMap<>();
        if (!pageStudentIds.isEmpty() && !kpIds.isEmpty()) {
            for (StudentKp sk : studentKpMapper.listForBoard(pageStudentIds, kpIds)) {
                rowMap.computeIfAbsent(sk.getStudentId(), k -> new HashMap<>()).put(sk.getKpId(), sk);
            }
        }
        List<BoardVO.StudentRow> students = new ArrayList<>();
        for (BoardStudentRow r : rows) {
            BoardVO.StudentRow sr = new BoardVO.StudentRow();
            sr.setUserId(r.getUserId());
            sr.setUsername(r.getUsername());
            sr.setRealname(r.getRealname());
            sr.setStatus(r.getStatus());
            List<BoardVO.Cell> cells = new ArrayList<>(kpIds.size());
            Map<Long, StudentKp> own = rowMap.getOrDefault(r.getUserId(), Map.of());
            for (Long kpId : kpIds) {
                StudentKp sk = own.get(kpId);
                if (sk == null) {
                    cells.add(new BoardVO.Cell(kpId, KpState.UNLEARNED, 0, 0, 0));
                } else {
                    cells.add(new BoardVO.Cell(kpId, sk.getState(), sk.getSolved(),
                            sk.getSolvedAdv(), sk.getFailStreak()));
                }
            }
            sr.setCells(cells);
            students.add(sr);
        }

        BoardVO vo = new BoardVO();
        vo.setClazz(new BoardVO.ClassBrief(clazz.getId(), clazz.getName()));
        vo.setKps(kps.stream()
                .map(k -> new BoardVO.KpBrief(k.getId(), k.getName(), k.getSortOrder())).toList());
        vo.setStudents(students);
        vo.setColumnStats(buildColumnStats(classId, kpIds));
        vo.setTotal(total);
        vo.setPage(p);
        vo.setSize(s);
        return vo;
    }

    /** CSV 全量导出（UTF-8 BOM，Excel 直开；状态用英文码，与接口 JSON 一致）。 */
    public byte[] boardCsv(Long classId) {
        PermissionService.require(PermKeys.PLAN_BOARD_VIEW);
        requireClazz(classId);
        // 全量：size 给一个足够大的上限，内部再截到 200，故直接走单次全量拼装
        List<Kp> kps = kpMapper.selectList(new LambdaQueryWrapper<Kp>()
                .eq(Kp::getDeleted, false)
                .orderByAsc(Kp::getSortOrder)
                .orderByAsc(Kp::getId));
        List<Long> kpIds = kps.stream().map(Kp::getId).toList();
        List<Long> studentIds = boardMapper.allClassStudentIds(classId);

        Map<Long, Map<Long, StudentKp>> rowMap = new HashMap<>();
        if (!studentIds.isEmpty() && !kpIds.isEmpty()) {
            for (StudentKp sk : studentKpMapper.listForBoard(studentIds, kpIds)) {
                rowMap.computeIfAbsent(sk.getStudentId(), k -> new HashMap<>()).put(sk.getKpId(), sk);
            }
        }
        List<BoardStudentRow> students = boardMapper.listClassStudents(classId, null,
                Math.max(1, studentIds.size()), 0);

        StringBuilder sb = new StringBuilder("﻿"); // UTF-8 BOM
        sb.append("userId,username,realname");
        for (Kp k : kps) {
            sb.append(',').append(csvEscape(k.getName()));
        }
        sb.append('\n');
        for (BoardStudentRow r : students) {
            sb.append(r.getUserId()).append(',').append(csvEscape(r.getUsername()))
                    .append(',').append(csvEscape(r.getRealname()));
            Map<Long, StudentKp> own = rowMap.getOrDefault(r.getUserId(), Map.of());
            for (Long kpId : kpIds) {
                StudentKp sk = own.get(kpId);
                sb.append(',').append(sk == null ? KpState.UNLEARNED : sk.getState());
            }
            sb.append('\n');
        }
        return sb.toString().getBytes(StandardCharsets.UTF_8);
    }

    /** 列统计：基于全班学生（不分页），分母=全班 role=0 成员数。 */
    private List<BoardVO.ColumnStat> buildColumnStats(Long classId, List<Long> kpIds) {
        List<Long> allStudentIds = boardMapper.allClassStudentIds(classId);
        int total = allStudentIds.size();
        Map<Long, long[]> counters = new HashMap<>(); // kpId -> [mastered, learning, retest, unlearned]
        for (Long kpId : kpIds) {
            counters.put(kpId, new long[4]);
        }
        if (!allStudentIds.isEmpty() && !kpIds.isEmpty()) {
            for (StudentKp sk : studentKpMapper.listByClass(classId)) {
                long[] c = counters.get(sk.getKpId());
                if (c == null) {
                    continue;
                }
                switch (sk.getState() == null ? KpState.UNLEARNED : sk.getState()) {
                    case KpState.MASTERED -> c[0]++;
                    case KpState.LEARNING -> c[1]++;
                    case KpState.RETEST -> c[2]++;
                    default -> c[3]++;
                }
            }
        }
        // 无行 = 未学：按列用全班总数减去三态计数（学生可能只在部分知识点有行）
        List<BoardVO.ColumnStat> stats = new ArrayList<>(kpIds.size());
        for (Long kpId : kpIds) {
            long[] c = counters.get(kpId);
            long unlearned = Math.max(0, total - c[0] - c[1] - c[2]);
            BoardVO.ColumnStat stat = new BoardVO.ColumnStat();
            stat.setKpId(kpId);
            stat.setTotal(total);
            stat.setMasteredCount((int) c[0]);
            stat.setLearningCount((int) c[1]);
            stat.setRetestCount((int) c[2]);
            stat.setUnlearnedCount((int) unlearned);
            stat.setMasteredRatio(total == 0 ? BigDecimal.ZERO
                    : BigDecimal.valueOf(c[0]).divide(BigDecimal.valueOf(total), 4, RoundingMode.HALF_UP));
            stats.add(stat);
        }
        return stats;
    }

    private static String csvEscape(String raw) {
        if (raw == null) {
            return "";
        }
        if (raw.contains(",") || raw.contains("\"") || raw.contains("\n")) {
            return '"' + raw.replace("\"", "\"\"") + '"';
        }
        return raw;
    }

    private Clazz requireClazz(Long classId) {
        if (classId == null) {
            throw new IllegalArgumentException("班级 id 不能为空");
        }
        Clazz clazz = clazzMapper.selectById(classId);
        if (clazz == null || Boolean.TRUE.equals(clazz.getDeleted())) {
            throw new IllegalArgumentException("班级不存在或已删除：" + classId);
        }
        return clazz;
    }
}
