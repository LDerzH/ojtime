package com.ojtime.web.sensitive.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/** 豁免词分页结果。 */
@Data
public class SensitiveAllowWordPageVO {

    private long total;

    private long page;

    private long size;

    private List<SensitiveAllowWordVO> items = new ArrayList<>();
}
