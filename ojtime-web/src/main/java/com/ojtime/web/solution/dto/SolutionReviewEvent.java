package com.ojtime.web.solution.dto;

import java.time.OffsetDateTime;

public record SolutionReviewEvent(Long id, Integer round, String action, String status,
                                  String title, String content, Long problemId, String reason,
                                  OffsetDateTime occurredAt) {
}
