package com.ojtime.web.judge;

import com.ojtime.web.record.entity.Record;
import com.ojtime.web.record.mapper.RecordCaseMapper;
import com.ojtime.web.record.mapper.RecordMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/** 同一次判题的成绩、数据版本和明细必须整体生效，过期的 worker 不得回写或触发奖励。 */
@Component
public class JudgeResultWriter {
    private static final Logger log = LoggerFactory.getLogger(JudgeResultWriter.class);

    private final RecordMapper records;
    private final RecordCaseMapper cases;
    private final TransactionTemplate transactions;
    private final ApplicationEventPublisher events;

    public JudgeResultWriter(RecordMapper records, RecordCaseMapper cases,
                             PlatformTransactionManager manager, ApplicationEventPublisher events) {
        this.records = records;
        this.cases = cases;
        this.transactions = new TransactionTemplate(manager);
        this.transactions.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.events = events;
    }

    /** 系统故障、校验失败等提前终止路径沿用原行为，只落库。 */
    public boolean publish(Record record, Runnable write) {
        return publish(record, null, write);
    }

    public boolean publish(Record record, String status, Runnable write) {
        Long id = record.getId();
        boolean saved = Boolean.TRUE.equals(transactions.execute(tx -> {
            if (records.lockAttempt(id, record.getJudgeAttempt()) == null) return false;
            cases.deleteByRecordId(id);
            records.updateSubtaskResults(id, null);
            records.setDataVersion(id, record.getDataVersion());
            write.run();
            return true;
        }));
        if (saved && status != null) {
            // 事务提交后再同步通知。监听器失败不能让调度器把本次判题误记为 SE。
            try {
                events.publishEvent(new JudgeCompleted(id, record.getProblemId(), record.getUserId(),
                        record.getContestId(), status));
            } catch (RuntimeException ex) {
                log.error("成绩已保存，发送判题完成事件失败 record={}", id, ex);
            }
        }
        return saved;
    }
}
