package com.ojtime.web.record.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.ojtime.web.record.entity.RecordCase;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Param;

/**
 * 逐测试点明细 Mapper。
 */
public interface RecordCaseMapper extends BaseMapper<RecordCase> {

    /** 按提交记录删除所有明细（重判时先清空，保证幂等）。 */
    @Delete("DELETE FROM record_case WHERE record_id = #{recordId}")
    int deleteByRecordId(@Param("recordId") Long recordId);

    /**
     * 整题重测：删除某题全部<b>非 JUDGING</b> 记录的逐点明细。
     *
     * <p>用于整题重测「先清明细、再重置状态」的第一步；跳过 JUDGING 记录，
     * 避免与正在进行的判题写明细冲突。子查询谓词与
     * {@link RecordMapper#resetForRejudgeByProblem(Long)} 保持一致。</p>
     *
     * @return 删除行数
     */
    @Delete("DELETE FROM record_case WHERE record_id IN " +
            "(SELECT id FROM record WHERE problem_id = #{problemId} AND status <> 'JUDGING')")
    int deleteByProblemIdExcludingJudging(@Param("problemId") Long problemId);

    /**
     * 整场重测：删除某场比赛全部<b>非 JUDGING</b> 记录的逐点明细（阶段179）。
     *
     * <p>谓词与 {@link RecordMapper#resetForRejudgeByContest(Long)} 保持一致。</p>
     *
     * @return 删除行数
     */
    @Delete("DELETE FROM record_case WHERE record_id IN " +
            "(SELECT id FROM record WHERE contest_id = #{contestId} AND status <> 'JUDGING')")
    int deleteByContestIdExcludingJudging(@Param("contestId") Long contestId);

    /**
     * 启动自愈：删除全部滞留 JUDGING 记录的逐点明细。
     *
     * <p>与 {@link RecordMapper#recoverJudgingToWaiting()} 配合使用：先清明细、再重置状态，
     * 谓词一致（均以 {@code status = 'JUDGING'} 为条件），保证故障恢复幂等、可复跑。</p>
     *
     * @return 删除行数
     */
    @Delete("DELETE FROM record_case WHERE record_id IN " +
            "(SELECT id FROM record WHERE status = 'JUDGING')")
    int deleteJudgingCaseDetails();

    /**
     * 运行期超时回收：删除抢单时刻早于「现在 - 阈值」的 JUDGING 记录的逐点明细。
     *
     * <p>与 {@link RecordMapper#recycleTimedOutJudging(long)} 配合使用：先清明细、再重置状态，
     * 谓词完全一致（{@code status='JUDGING' AND judging_at IS NOT NULL AND
     * judging_at < now() - timeout}），保证超时回收幂等、可复跑。</p>
     *
     * @param timeoutSeconds 判定超时的秒数（与 reset 侧保持一致）
     * @return 删除行数
     */
    @Delete("DELETE FROM record_case WHERE record_id IN " +
            "(SELECT id FROM record WHERE status = 'JUDGING' AND judging_at IS NOT NULL " +
            "AND judging_at < now() - make_interval(secs => #{timeoutSeconds}))")
    int deleteTimedOutJudgingCaseDetails(@Param("timeoutSeconds") long timeoutSeconds);
}
