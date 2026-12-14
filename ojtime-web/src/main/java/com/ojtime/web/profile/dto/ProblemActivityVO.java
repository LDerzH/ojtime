package com.ojtime.web.profile.dto;

import java.time.LocalDate;
import java.util.List;

public record ProblemActivityVO(LocalDate startDate, LocalDate endDate, List<Day> days) {

    public record Day(LocalDate date, long problemCount) {
    }
}
