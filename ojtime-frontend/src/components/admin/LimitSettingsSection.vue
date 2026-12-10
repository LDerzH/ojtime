<script setup lang="ts">
/**
 * 系统设置 —— 内容字数限制分区（阶段143，limit.*）。
 *
 * 自管理子组件（独立端点 GET/PUT /api/admin/limit/settings），不参与父表单的统一保存：
 * 每个场景一个上限（正整数），后端按原始字符数（含 Markdown 符号 / 代码块 / 空白）硬拦。
 */
import { onMounted, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { adminGetLimits, adminUpdateLimits, type LimitMap } from '@/api/limit'
import { LIMIT_DEFAULTS } from '@/composables/useContentLimits'

interface Item {
  key: string
  label: string
  /** 单位说明 */
  hint?: string
}

interface Group {
  label: string
  items: Item[]
}

/** 场景分组（顺序即页面展示顺序） */
const GROUPS: Group[] = [
  {
    label: '讨论区',
    items: [
      { key: 'limit.discussion.title', label: '帖子标题' },
      { key: 'limit.discussion.content', label: '帖子正文', hint: '含 Markdown / 代码块' },
      { key: 'limit.discussion.reply', label: '帖子回复' },
    ],
  },
  {
    label: '题解',
    items: [
      { key: 'limit.solution.title', label: '题解标题' },
      { key: 'limit.solution.content', label: '题解正文' },
    ],
  },
  { label: '私信', items: [{ key: 'limit.pm.content', label: '私信正文' }] },
  {
    label: '公告',
    items: [
      { key: 'limit.announcement.title', label: '公告标题' },
      { key: 'limit.announcement.content', label: '公告正文' },
    ],
  },
  { label: '举报', items: [{ key: 'limit.report.reason', label: '举报理由' }] },
  {
    label: '班级',
    items: [
      { key: 'limit.clazz.name', label: '班级名称' },
      { key: 'limit.clazz.description', label: '班级描述' },
    ],
  },
  {
    label: '训练题单',
    items: [
      { key: 'limit.training.title', label: '题单名称' },
      { key: 'limit.training.description', label: '题单描述' },
    ],
  },
  { label: '比赛', items: [{ key: 'limit.contest.title', label: '比赛标题' }] },
  {
    label: '题目',
    items: [
      { key: 'limit.problem.title', label: '题目标题' },
      { key: 'limit.problem.content', label: '题目题面' },
    ],
  },
  {
    label: '友链',
    items: [
      { key: 'limit.link.name', label: '友链名称' },
      { key: 'limit.link.description', label: '友链描述' },
    ],
  },
  { label: '首页横幅', items: [{ key: 'limit.banner.title', label: '横幅标题' }] },
  {
    label: '用户（预留）',
    items: [
      { key: 'limit.user.nickname', label: '用户昵称', hint: '当前站点无昵称入口（预留）' },
      { key: 'limit.user.signature', label: '用户签名', hint: '当前站点无签名入口（预留）' },
    ],
  },
  {
    label: '其他',
    items: [
      { key: 'limit.realname.name', label: '实名姓名' },
      { key: 'limit.file.name', label: '文件展示名' },
      { key: 'limit.record.code', label: '提交代码', hint: '单独配置；按字符数上限' },
    ],
  },
]

const loading = ref(false)
const saving = ref(false)
const values = ref<Record<string, number>>({})
const exemptStaff = ref(false)

function fillDefaults() {
  const v: Record<string, number> = {}
  for (const g of GROUPS) {
    for (const it of g.items) v[it.key] = LIMIT_DEFAULTS[it.key] ?? 1000
  }
  values.value = v
}

async function load() {
  loading.value = true
  fillDefaults()
  try {
    const data: LimitMap = await adminGetLimits()
    for (const g of GROUPS) {
      for (const it of g.items) {
        const n = Number(data[it.key])
        if (Number.isFinite(n) && n > 0) values.value[it.key] = n
      }
    }
    exemptStaff.value = data['limit.exemptStaff'] === 'true'
  } catch {
    // 错误提示由 request 拦截器统一处理
  } finally {
    loading.value = false
  }
}

async function save() {
  const payload: Record<string, string> = {}
  for (const g of GROUPS) {
    for (const it of g.items) {
      const n = Number(values.value[it.key])
      if (!Number.isFinite(n) || n < 1 || !Number.isInteger(n)) {
        ElMessage.warning(`${it.label} 必须是不小于 1 的整数`)
        return
      }
      payload[it.key] = String(n)
    }
  }
  payload['limit.exemptStaff'] = exemptStaff.value ? 'true' : 'false'
  saving.value = true
  try {
    await adminUpdateLimits(payload)
    ElMessage.success('字数限制已保存')
  } catch {
    // 错误提示由 request 拦截器统一处理
  } finally {
    saving.value = false
  }
}

onMounted(load)
</script>

<template>
  <el-divider id="sec-limit" content-position="left">字数限制</el-divider>

  <el-alert
    type="info"
    :closable="false"
    show-icon
    style="margin-bottom: 16px"
  >
    <template #title>
      按原始字符数统计（含 Markdown 符号、代码块、空白，图片不计）。空 / 未填放行；超出上限的发布将被后端拒绝（400）。
    </template>
  </el-alert>

  <div v-loading="loading">
    <template v-for="g in GROUPS" :key="g.label">
      <div class="limit-group-title">{{ g.label }}</div>
      <el-form-item v-for="it in g.items" :key="it.key" :label="it.label">
        <el-input-number v-model="values[it.key]" :min="1" :max="1000000" :step="10" />
        <span class="limit-hint">
          字；默认 {{ LIMIT_DEFAULTS[it.key] }}<span v-if="it.hint"> · {{ it.hint }}</span>
        </span>
      </el-form-item>
    </template>

    <el-form-item label="豁免教师/管理员">
      <el-switch v-model="exemptStaff" />
      <span class="limit-hint">默认关闭：字数限制对所有人一致（避免管理端粘贴超长内容撑爆库）</span>
    </el-form-item>

    <el-form-item>
      <el-button type="primary" :loading="saving" @click="save">保存字数限制</el-button>
      <el-button @click="load">重新加载</el-button>
    </el-form-item>
  </div>
</template>

<style scoped>
.limit-group-title {
  margin: 14px 0 6px;
  padding-left: 2px;
  font-size: 13px;
  font-weight: 600;
  color: var(--oj-text-muted);
}

.limit-hint {
  margin-left: 12px;
  font-size: 12px;
  color: var(--oj-text-muted);
}
</style>
