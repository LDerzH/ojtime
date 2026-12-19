package com.ojtime.web.record.service;

import com.ojtime.web.record.dto.RejudgePreview;
import com.ojtime.web.record.dto.RejudgeSelection;
import com.ojtime.web.record.entity.Record;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/** An optimistic confirmation check. Permission and eligibility are checked anew on every request. */
record RejudgePlan(List<Record> targets, RejudgePreview preview) {
    private static final Set<String> EXCLUDED = Set.of("CANCELED", "WAITING", "COMPILING", "JUDGING");

    static boolean eligible(Record record) {
        return !Boolean.TRUE.equals(record.getCanceled()) && record.getStatus() != null
                && !EXCLUDED.contains(record.getStatus());
    }

    static RejudgePlan select(long problemId, Integer currentVersion, RejudgeSelection selection, List<Record> rows) {
        var versions = new TreeSet<Integer>();
        var targets = new ArrayList<Record>();
        int accepted = 0;
        int skipped = 0;
        var stamp = new StringBuilder().append(problemId).append('/').append(currentVersion)
                .append('/').append(selection.dataVersion()).append('/').append(selection.from()).append('/').append(selection.until());
        for (var row : rows) {
            int version = row.getDataVersion() == null ? 0 : row.getDataVersion();
            versions.add(version);
            if (selection.dataVersion() != null && selection.dataVersion() != version) continue;
            if (selection.from() != null && row.getCreatedAt().isBefore(selection.from())) continue;
            if (selection.until() != null && !row.getCreatedAt().isBefore(selection.until())) continue;
            if (!eligible(row)) {
                skipped++;
                continue;
            }
            targets.add(row);
            if ("AC".equals(row.getStatus())) accepted++;
            stamp.append('|').append(row.getId()).append('/').append(row.getRejudgeCount())
                    .append('/').append(version).append('/').append(row.getStatus()).append('/').append(row.getScore());
        }
        String token;
        try {
            token = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(stamp.toString().getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
        return new RejudgePlan(targets, new RejudgePreview(currentVersion, List.copyOf(versions),
                targets.size(), skipped, accepted, token));
    }

    void requireConfirmation(RejudgeSelection selection) {
        if (!preview.previewToken().equals(selection.previewToken())) {
            throw new IllegalArgumentException("提交范围、成绩或测试数据已变化，请重新预览后确认");
        }
        if (targets.isEmpty()) throw new IllegalArgumentException("没有可重测的提交");
    }
}
