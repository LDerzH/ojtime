package com.ojtime.web.paste.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.ojtime.web.paste.entity.Paste;

/**
 * 云剪贴板 Mapper（157）。
 *
 * <p>新建走 {@link BaseMapper#insert}：短码唯一索引 {@code uq_paste_short_id} 兜底防撞，
 * 撞码时由 Service 捕获 {@code DuplicateKeyException} 换码重试。</p>
 */
public interface PasteMapper extends BaseMapper<Paste> {
}
