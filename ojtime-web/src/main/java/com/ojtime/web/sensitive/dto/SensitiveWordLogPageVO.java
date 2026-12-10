package com.ojtime.web.sensitive.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/** 敏感词改动留档分页结果。 */
@Data
public class SensitiveWordLogPageVO {

    private long total;

    private long page;

    private long size;

    private List<SensitiveWordLogVO> items = new ArrayList<>();
}
