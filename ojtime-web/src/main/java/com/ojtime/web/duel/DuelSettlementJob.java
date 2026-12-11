package com.ojtime.web.duel;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class DuelSettlementJob {
    private static final Logger log = LoggerFactory.getLogger(DuelSettlementJob.class);
    private final JdbcTemplate jdbc;
    private final DuelMatchService duels;

    public DuelSettlementJob(JdbcTemplate jdbc, DuelMatchService duels) {
        this.jdbc = jdbc;
        this.duels = duels;
    }

    @Scheduled(fixedDelay = 3000)
    public void settleReadyMatches() {
        var ids = jdbc.queryForList("""
                SELECT m.id FROM duel_match m
                WHERE m.settled_at IS NULL AND (
                    m.ends_at <= now() OR EXISTS (
                        SELECT 1 FROM duel_submission d JOIN record r ON r.id = d.record_id
                        WHERE d.match_id = m.id AND r.status = 'AC' AND NOT coalesce(r.canceled, false)
                    )
                )
                ORDER BY m.id
                """, Long.class);
        for (long id : ids) {
            try {
                duels.settle(id);
            } catch (RuntimeException e) {
                log.error("对战 {} 结算失败", id, e);
            }
        }
    }
}
