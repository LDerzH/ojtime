package com.ojtime.web.contest;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.ojtime.web.auth.AuthUtils;
import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.contest.dto.ContestMySubmissionVO;
import com.ojtime.web.contest.dto.ContestMySubmissionsVO;
import com.ojtime.web.contest.entity.Contest;
import com.ojtime.web.contest.entity.ContestProblem;
import com.ojtime.web.contest.mapper.ContestProblemMapper;
import com.ojtime.web.record.entity.Record;
import com.ojtime.web.record.mapper.RecordMapper;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 「我的提交状态」服务（阶段180）。
 *
 * <p>返回当前用户在某场比赛中<b>每题的代表提交</b>，供比赛题目列表的「我的提交状态」列使用。
 * 按赛制差异化聚合：</p>
 * <ul>
 *   <li><b>ACM</b>：首次 AC 那条；无 AC 则最后一次提交。已 AC → ac（AC · Xmin），未 AC → attempts（-N）。</li>
 *   <li><b>OI</b>：进行中 → blind（只给次数 + 取代码用 recordId，status/score 置 null，盲测保护）；
 *       结束后 → score（最高分那次的分数）。</li>
 *   <li><b>IOI / LEDO</b>：score（最高分那次）。</li>
 * </ul>
 *
 * <p>仅统计终态提交（AC/WA/TLE/MLE/RE/CE/SE），与榜单口径一致。</p>
 */
@Service
public class ContestMySubmissionService {

    private static final Set<String> FINAL_STATUSES =
            Set.of("AC", "WA", "TLE", "MLE", "RE", "CE", "SE");

    private final ContestService contestService;
    private final ContestProblemMapper contestProblemMapper;
    private final RecordMapper recordMapper;

    public ContestMySubmissionService(ContestService contestService,
                                      ContestProblemMapper contestProblemMapper,
                                      RecordMapper recordMapper) {
        this.contestService = contestService;
        this.contestProblemMapper = contestProblemMapper;
        this.recordMapper = recordMapper;
    }

    /** 当前用户在本比赛每题的代表提交（需登录；比赛需对当前用户可见）。 */
    public ContestMySubmissionsVO mySubmissions(Long contestId) {
        CurrentUser cu = AuthUtils.requireUser();
        Contest contest = contestService.requireVisible(contestId);
        String rule = contest.getRule() == null || contest.getRule().isBlank()
                ? "ACM" : contest.getRule().toUpperCase(Locale.ROOT);

        OffsetDateTime now = OffsetDateTime.now();
        boolean ended = contest.getEndAt() != null && !now.isBefore(contest.getEndAt());

        List<ContestProblem> cps = contestProblemMapper.selectList(
                new LambdaQueryWrapper<ContestProblem>()
                        .eq(ContestProblem::getContestId, contestId)
                        .orderByAsc(ContestProblem::getDisplayOrder));

        List<Record> myRecords = recordMapper.selectList(
                new LambdaQueryWrapper<Record>()
                        .eq(Record::getContestId, contestId)
                        .eq(Record::getUserId, cu.id())
                        .orderByAsc(Record::getCreatedAt));

        Map<Long, List<Record>> byProblem = new HashMap<>();
        for (Record r : myRecords) {
            if (r.getStatus() == null || FINAL_STATUSES.contains(r.getStatus())) {
                byProblem.computeIfAbsent(r.getProblemId(), k -> new ArrayList<>()).add(r);
            }
        }

        OffsetDateTime base = resolveBase(contest, myRecords, now);

        ContestMySubmissionsVO out = new ContestMySubmissionsVO();
        out.setRule(rule);
        out.setEnded(ended);
        for (ContestProblem cp : cps) {
            List<Record> rs = byProblem.getOrDefault(cp.getProblemId(), List.of());
            out.getItems().add(buildItem(cp.getProblemId(), rs, rule, ended, base));
        }
        return out;
    }

    /** 单题代表提交聚合。 */
    private ContestMySubmissionVO buildItem(Long problemId, List<Record> rs, String rule,
                                            boolean ended, OffsetDateTime base) {
        ContestMySubmissionVO vo = new ContestMySubmissionVO();
        vo.setProblemId(problemId);
        if (rs == null || rs.isEmpty()) {
            vo.setAttempts(0);
            return vo;
        }
        vo.setAttempts(rs.size());

        if ("ACM".equals(rule)) {
            Record firstAc = null;
            for (Record r : rs) {
                if ("AC".equals(r.getStatus())) {
                    firstAc = r;
                    break;
                }
            }
            if (firstAc != null) {
                vo.setDisplayMode("ac");
                vo.setRecordId(firstAc.getId());
                vo.setStatus("AC");
                vo.setScore(firstAc.getScore());
                vo.setSolvedMinutes(minutesBetween(base, firstAc.getCreatedAt()));
            } else {
                Record last = rs.get(rs.size() - 1);
                vo.setDisplayMode("attempts");
                vo.setRecordId(last.getId());
                vo.setStatus(last.getStatus());
                vo.setScore(last.getScore());
            }
            return vo;
        }

        if ("OI".equals(rule) && !ended) {
            // OI 进行中：盲测——只给次数 + 取代码用 recordId（最后一次提交），status/score 置 null
            Record last = rs.get(rs.size() - 1);
            vo.setDisplayMode("blind");
            vo.setRecordId(last.getId());
            return vo;
        }

        // OI 结束后 / IOI / LEDO：取最高分那条（同分取最后一次）
        Record best = pickBest(rs);
        vo.setDisplayMode("score");
        vo.setRecordId(best.getId());
        vo.setStatus(best.getStatus());
        vo.setScore(best.getScore() == null ? 0 : best.getScore());
        return vo;
    }

    /** 取得分最高的一条；同分取最后一次（后出现者覆盖）。 */
    private static Record pickBest(List<Record> rs) {
        Record best = rs.get(0);
        int bestScore = best.getScore() == null ? 0 : best.getScore();
        for (Record r : rs) {
            int sc = r.getScore() == null ? 0 : r.getScore();
            if (sc >= bestScore) {
                bestScore = sc;
                best = r;
            }
        }
        return best;
    }

    /** 用时基准：优先 beginAt，其次 createdAt，再次最早记录时间，最后 now。 */
    private static OffsetDateTime resolveBase(Contest contest, List<Record> records, OffsetDateTime now) {
        if (contest.getBeginAt() != null) {
            return contest.getBeginAt();
        }
        if (contest.getCreatedAt() != null) {
            return contest.getCreatedAt();
        }
        if (records != null && !records.isEmpty()) {
            return records.get(0).getCreatedAt();
        }
        return now;
    }

    private static Integer minutesBetween(OffsetDateTime base, OffsetDateTime t) {
        if (base == null || t == null) {
            return null;
        }
        long sec = Duration.between(base, t).getSeconds();
        if (sec < 0) {
            sec = 0;
        }
        return (int) (sec / 60);
    }
}
