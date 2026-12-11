package com.ojtime.web.badge.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 某用户「佩戴中」的徽章（批量接口返回项）。
 */
@Data
public class UserDisplayedBadgesVO {

    private Long userId;
    private java.time.OffsetDateTime cheaterUntil;

    private List<BadgeLiteVO> badges = new ArrayList<>();
}
