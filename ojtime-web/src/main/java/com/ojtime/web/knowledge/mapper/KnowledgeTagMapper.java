package com.ojtime.web.knowledge.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.ojtime.web.knowledge.entity.KnowledgeTag;
import org.apache.ibatis.annotations.Select;

/**
 * 知识点树节点 Mapper（表 {@code tag}，仅取 {@code dimension='knowledge'} 行）。
 *
 * <p>「整体替换」后知识点直接落在规范标签库 tag 表；主键保留原库 id（1–313），
 * 人工新建时用序列 {@code tag_id_seq} 取新 id（{@link #nextId()}）。</p>
 */
public interface KnowledgeTagMapper extends BaseMapper<KnowledgeTag> {

    /** 人工新建知识点节点用的下一个 id（序列自 400 起，避开标签库原始 id）。 */
    @Select("SELECT nextval('tag_id_seq')")
    Long nextId();
}
