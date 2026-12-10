package com.ojtime.web.sensitive.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/** 敏感词分页结果。 */
@Data
public class SensitiveWordPageVO {

    private long total;

    private long page;

    private long size;

    private List<SensitiveWordVO> items = new ArrayList<>();
}
