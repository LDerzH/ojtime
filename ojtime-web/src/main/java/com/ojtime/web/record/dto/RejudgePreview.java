package com.ojtime.web.record.dto;

import java.util.List;

public record RejudgePreview(Integer currentVersion, List<Integer> versions,
                             int affected, int skipped, int accepted, String previewToken) {}
