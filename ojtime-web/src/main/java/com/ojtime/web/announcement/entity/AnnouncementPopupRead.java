package com.ojtime.web.announcement.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 公告弹窗已读记录（阶段176）：user_id + announcement_id 唯一。
 *
 * <p>用户进站被弹某条公告并关闭后写入，跨设备只弹一次。</p>
 */
@Data
@TableName("announcement_popup_read")
public class AnnouncementPopupRead {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long userId;

    private Long announcementId;

    private OffsetDateTime createdAt;
}
