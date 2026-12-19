package com.ojtime.web.record.service;

import com.ojtime.web.record.dto.RejudgeSelection;
import com.ojtime.web.record.entity.Record;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class RejudgePlanTest {
    private final OffsetDateTime start = OffsetDateTime.parse("2026-12-01T00:00+08:00");

    private Record row(long id, String status, Integer version) {
        var row = new Record();
        row.setId(id);
        row.setStatus(status);
        row.setCreatedAt(start);
        row.setDataVersion(version);
        return row;
    }

    @Test
    void selectsHalfOpenIntervalAndKeepsUnknownVersionsSeparate() {
        var end = row(3, "WA", 1);
        end.setCreatedAt(start.plusDays(1));
        var cancelled = row(4, "AC", 1);
        cancelled.setCanceled(true);
        var rows = List.of(row(1, "AC", 1), row(2, "WA", null), end, cancelled,
                row(5, "JUDGING", 1), row(6, "WAITING", 1), row(7, "COMPILING", 1), row(8, "WA", 2));
        var selection = new RejudgeSelection(1, start, start.plusDays(1), null);
        var plan = RejudgePlan.select(9L, 2, selection, rows);
        assertEquals(List.of(rows.getFirst()), plan.targets());
        assertEquals(1, plan.preview().accepted());
        assertEquals(4, plan.preview().skipped());
        assertEquals(List.of(0, 1, 2), plan.preview().versions());
        var legacy = RejudgePlan.select(9L, 2, new RejudgeSelection(0, null, null, null), rows);
        assertEquals(List.of(rows.get(1)), legacy.targets());
    }

    @Test
    void confirmationBindsProblemVersionAndExactSetOfResults() {
        var selection = new RejudgeSelection(null, null, null, null);
        var rows = List.of(row(1, "WA", 1));
        var plan = RejudgePlan.select(9L, 2, selection, rows);
        var accepted = new RejudgeSelection(null, null, null, plan.preview().previewToken());
        assertThrows(IllegalArgumentException.class, () -> plan.requireConfirmation(selection));
        assertDoesNotThrow(() -> plan.requireConfirmation(accepted));
        assertThrows(IllegalArgumentException.class, () -> RejudgePlan.select(9L, 3, selection, rows).requireConfirmation(accepted));
        assertThrows(IllegalArgumentException.class, () -> RejudgePlan.select(9L, 2, selection,
                List.of(row(2, "WA", 1))).requireConfirmation(accepted));
        rows.getFirst().setRejudgeCount(1);
        assertThrows(IllegalArgumentException.class, () -> RejudgePlan.select(9L, 2, selection, rows).requireConfirmation(accepted));
        assertThrows(IllegalArgumentException.class, () -> new RejudgeSelection(null, start, start, null));
    }
}
