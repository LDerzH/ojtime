<script setup lang="ts">
/**
 * 违规时间线（信息架构重构一期，用户 360 档案专用）。
 *
 * 纯展示组件：把敏感词命中 / 禁言 / 举报核实三类事件归一化成统一结构，
 * 按时间倒序渲染成一条时间线。反 AI 作弊因独立核算、不并入 OJ 违规扣分，
 * 由 User360.vue 单独成区展示，不进入本组件。
 *
 * 配色全部走 --oj-* CSS 变量，深色模式自动适配，不写死 hex。
 */
import { computed } from 'vue'
import { formatDateTime } from '@/utils/format'
import RLink from '@/components/RLink.vue'

/** el-tag 支持的类型（primary 在 Element Plus 新版可用，做兜底 unknown 时转 info） */
export type ViolationTagType = 'danger' | 'warning' | 'info' | 'success' | 'primary'

/** 归一化后的单条违规事件 */
export interface ViolationEvent {
  /** 唯一键（来源前缀 + 原 id） */
  key: string
  /** 事件时间（ISO 字符串） */
  time: string
  /** 类型标签，如「敏感词·图片」「禁言」「举报·回复」 */
  typeLabel: string
  /** 标签配色 */
  tagType: ViolationTagType
  /** 发生场景，如敏感词 scope、禁言范围、举报对象类型 */
  scene?: string | null
  /** 主文案：命中词 / 禁言原因 / 举报理由等 */
  content: string
  /** 补充细节：处置动作、操作人、起止时间等 */
  detail?: string | null
  /** 角标文案，如「生效中」「已解除」「已处理」 */
  badge?: string | null
  /** 角标配色 */
  badgeType?: ViolationTagType
  /** 站内原始内容跳转路径（无则不展示链接） */
  link?: string | null
  /** 跳转链接文案 */
  linkText?: string | null
  /**
   * 规则/处置管理页跳转路径（二期：规则↔事件双向跳转）。
   * 敏感词事件 → 敏感词管理对应词条；禁言事件 → 用户风控禁言 Tab；举报无规则实体，留空。
   */
  ruleLink?: string | null
  /** 规则跳转文案，默认「查看规则」 */
  ruleLinkText?: string | null
  /** 衰减后的当前扣分（仅 system.setting 权限用户由 User360 注入；无权限不下发、不渲染） */
  currentPenalty?: number | null
  /** 原始单次扣分单价（随 currentPenalty 一起注入，可选展示） */
  originalPenalty?: number | null
}

const props = withDefaults(defineProps<{
  events: ViolationEvent[]
  loading?: boolean
  /** 无数据时的说明文案 */
  emptyText?: string
}>(), {
  loading: false,
  emptyText: '暂无违规记录',
})

/** 防御性再排一次：时间倒序（同时间按 key 稳定） */
const sorted = computed<ViolationEvent[]>(() =>
  [...props.events].sort((a, b) => {
    const t = new Date(b.time).getTime() - new Date(a.time).getTime()
    return t !== 0 ? t : a.key.localeCompare(b.key)
  }),
)
</script>

<template>
  <div v-loading="loading" class="violation-timeline">
    <el-empty v-if="!loading && !sorted.length" :description="emptyText" :image-size="80" />
    <el-timeline v-else>
      <el-timeline-item
        v-for="ev in sorted"
        :key="ev.key"
        :timestamp="formatDateTime(ev.time)"
        placement="top"
        class="tl-item"
      >
        <div class="tl-card">
          <div class="tl-head">
            <el-tag :type="ev.tagType" size="small" effect="dark" class="tl-type">{{ ev.typeLabel }}</el-tag>
            <el-tag v-if="ev.badge" :type="ev.badgeType ?? 'info'" size="small" effect="plain">{{ ev.badge }}</el-tag>
            <span v-if="ev.scene" class="tl-scene">{{ ev.scene }}</span>
          </div>
          <div class="tl-content">{{ ev.content }}</div>
          <div v-if="ev.detail" class="tl-detail">{{ ev.detail }}</div>
          <div v-if="ev.currentPenalty != null" class="tl-penalty">
            <span class="penalty-current">当前扣分：−{{ ev.currentPenalty }}</span>
            <span v-if="ev.originalPenalty != null" class="penalty-original">原始单价 {{ ev.originalPenalty }}</span>
          </div>
          <div v-if="ev.link || ev.ruleLink" class="tl-links">
            <RLink v-if="ev.ruleLink" :to="ev.ruleLink" class="tl-link tl-rule-link">
              {{ ev.ruleLinkText || '查看规则' }} →
            </RLink>
            <RLink v-if="ev.link" :to="ev.link" class="tl-link">
              {{ ev.linkText || '查看原始内容' }} →
            </RLink>
          </div>
        </div>
      </el-timeline-item>
    </el-timeline>
  </div>
</template>

<style scoped>
.violation-timeline {
  min-height: 60px;
}

.tl-item {
  padding-bottom: 4px;
}

.tl-card {
  border: 1px solid var(--oj-border);
  border-radius: 6px;
  background-color: var(--oj-card-bg);
  padding: 10px 14px;
}

.tl-head {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.tl-type {
  flex-shrink: 0;
}

.tl-scene {
  font-size: 12px;
  color: var(--oj-text-muted);
}

.tl-content {
  margin-top: 8px;
  font-size: 14px;
  color: var(--oj-text);
  line-height: 1.6;
  word-break: break-all;
}

.tl-detail {
  margin-top: 6px;
  font-size: 12px;
  color: var(--oj-text-muted);
  line-height: 1.6;
  word-break: break-all;
}

.tl-links {
  margin-top: 8px;
  display: flex;
  gap: 16px;
  flex-wrap: wrap;
}

.tl-link {
  display: inline-block;
  font-size: 13px;
  color: var(--oj-accent);
}

/* 规则跳转：加粗描边小药丸，与普通内容链接区分 */
.tl-rule-link {
  font-weight: 700;
}

.tl-link:hover {
  text-decoration: underline;
  text-underline-offset: 2px;
}

.tl-penalty {
  margin-top: 6px;
  display: flex;
  gap: 12px;
  flex-wrap: wrap;
  font-size: 12px;
}

.penalty-current {
  color: var(--oj-danger, var(--oj-text));
  font-weight: 700;
}

.penalty-original {
  color: var(--oj-text-muted);
}
</style>
