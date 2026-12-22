<script setup lang="ts">
import UserName from '@/components/UserName.vue'
import { computed, defineAsyncComponent, onMounted, ref, watchEffect } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { ArrowLeft, CopyDocument, Delete, Edit, Plus } from '@element-plus/icons-vue'
import MarkdownView from '@/components/MarkdownView.vue'
import { createPaste, deletePaste, fullPasteUrl, getPaste, updatePaste } from '@/api/paste'
import { useUserStore } from '@/stores/user'
import { formatDateTime } from '@/utils/format'
import type { PasteVO } from '@/types/api'
import RLink from '@/components/RLink.vue'
import { useGoBack } from '@/composables/useGoBack'

/**
 * 云剪贴板 详情 / 新建 / 编辑（157，仿洛谷 Luogu Paste）。
 *
 * 一个组件三种形态：
 * - 路由 name=paste-new        → 新建（需登录）
 * - 路由 /paste/:shortId       → 查看（public 匿名可读；private 仅本人，否则提示不存在）
 * - 查看时带 ?edit=1 且本人    → 编辑
 *
 * 公开条目匿名可读：不依赖登录态即可渲染内容（GET /api/pastes/{shortId} permitAll）。
 */

const MarkdownEditor = defineAsyncComponent(() => import('@/components/MarkdownEditor.vue'))

const route = useRoute()
const router = useRouter()
const userStore = useUserStore()

/** 返回按钮兜底：登录态走云剪贴板列表，游客走首页 */
const backFallback = computed(() => (userStore.isLoggedIn ? '/paste' : '/dashboard'))
const { goBack } = useGoBack(backFallback.value)

/** 单条内容上限（字节，与后端 PasteService.MAX_CONTENT_BYTES 一致） */
const MAX_CONTENT_BYTES = 100 * 1024

const isNew = computed(() => route.name === 'paste-new')
const shortId = computed(() => String(route.params.shortId || ''))

type Mode = 'view' | 'edit' | 'create'
const mode = ref<Mode>('view')

const loading = ref(false)
const saving = ref(false)
const notFound = ref(false)
const paste = ref<PasteVO | null>(null)

// 表单（新建 / 编辑共用）
const form = ref<{ title: string; content: string; visibility: 'private' | 'public' }>({
  title: '',
  content: '',
  visibility: 'private',
})

const canManage = computed(() => !!paste.value?.owner)

async function load() {
  if (isNew.value) {
    mode.value = 'create'
    form.value = { title: '', content: '', visibility: 'private' }
    return
  }
  loading.value = true
  notFound.value = false
  try {
    const vo = await getPaste(shortId.value)
    paste.value = vo
    form.value = { title: vo.title || '', content: vo.content, visibility: vo.visibility }
    mode.value = vo.owner && route.query.edit === '1' ? 'edit' : 'view'
  } catch {
    // 404（不存在 / 私有且非本人）由拦截器已静默；这里给友好展示
    notFound.value = true
    paste.value = null
  } finally {
    loading.value = false
  }
}

function byteLen(s: string): number {
  return new TextEncoder().encode(s).length
}

async function save() {
  const content = form.value.content
  if (!content || content.trim() === '') {
    ElMessage.warning('内容不能为空')
    return
  }
  if (byteLen(content) > MAX_CONTENT_BYTES) {
    ElMessage.error('内容过长（上限 100KB）')
    return
  }
  saving.value = true
  try {
    if (mode.value === 'create') {
      const created = await createPaste({
        title: form.value.title || undefined,
        content,
        visibility: form.value.visibility,
      })
      ElMessage.success('已创建，链接：' + fullPasteUrl(created.shortId))
      await router.replace(`/paste/${created.shortId}`)
      await load()
    } else {
      const vo = await updatePaste(shortId.value, {
        title: form.value.title || undefined,
        content,
        visibility: form.value.visibility,
      })
      paste.value = vo
      form.value = { title: vo.title || '', content: vo.content, visibility: vo.visibility }
      mode.value = 'view'
      ElMessage.success('已保存')
    }
  } catch {
    // 拦截器提示
  } finally {
    saving.value = false
  }
}

function startEdit() {
  if (!paste.value) return
  form.value = {
    title: paste.value.title || '',
    content: paste.value.content,
    visibility: paste.value.visibility,
  }
  mode.value = 'edit'
}

function cancelEdit() {
  if (mode.value === 'create') {
    router.push('/paste')
    return
  }
  mode.value = 'view'
}

async function handleDelete() {
  if (!paste.value) return
  try {
    await ElMessageBox.confirm('确定删除该剪贴板吗？删除后链接立即失效。', '提示', {
      confirmButtonText: '删除',
      cancelButtonText: '取消',
      type: 'warning',
    })
  } catch {
    return
  }
  try {
    await deletePaste(shortId.value)
    ElMessage.success('已删除')
    router.push('/paste')
  } catch {
    // 拦截器提示
  }
}

async function copyLink() {
  const link = fullPasteUrl(shortId.value)
  const ok = await copyText(link)
  if (ok) {
    ElMessage.success('链接已复制到剪贴板')
  } else {
    ElMessage.warning('复制失败，请手动复制：' + link)
  }
}

/**
 * 复制整篇内容到剪贴板（无需手动选择）。
 * 优先用 Clipboard API（需 HTTPS/安全上下文）；站点走 HTTP 时会不可用，
 * 因此用 textarea + execCommand('copy') 作为兜底，保证一键复制整篇。
 */
async function copyText(text: string): Promise<boolean> {
  if (window.isSecureContext && navigator.clipboard?.writeText) {
    try {
      await navigator.clipboard.writeText(text)
      return true
    } catch {
      /* 落到兜底方案 */
    }
  }
  try {
    const ta = document.createElement('textarea')
    ta.value = text
    ta.setAttribute('readonly', '')
    ta.style.position = 'fixed'
    ta.style.top = '-9999px'
    ta.style.opacity = '0'
    document.body.appendChild(ta)
    ta.focus()
    ta.select()
    const ok = document.execCommand('copy')
    document.body.removeChild(ta)
    return ok
  } catch {
    return false
  }
}

async function copyContent() {
  const text = paste.value?.content ?? ''
  if (!text) {
    ElMessage.warning('没有可复制的内容')
    return
  }
  const ok = await copyText(text)
  if (ok) {
    ElMessage.success('已复制整篇内容到剪贴板')
  } else {
    ElMessage.warning('复制失败，请手动选择复制')
  }
}

onMounted(load)

// 动态页面标题
watchEffect(() => {
  const p = paste.value
  if (p) {
    document.title = `${p.title || '无标题'} · 云剪贴板 · OJTime`
  }
})
</script>

<template>
  <div class="paste-detail">
    <!-- 顶部操作条 -->
    <div class="top-bar">
      <div class="top-left">
        <el-button class="back-link" text :icon="ArrowLeft" @click="goBack">
          {{ userStore.isLoggedIn ? '我的剪贴板' : '返回首页' }}
        </el-button>
      </div>
      <div class="top-right">
        <el-button
          v-if="mode === 'view' && canManage"
          type="primary"
          plain
          :icon="Edit"
          @click="startEdit"
        >
          编辑
        </el-button>
        <el-button v-if="mode === 'view' && shortId" :icon="CopyDocument" @click="copyLink">
          复制链接
        </el-button>
        <el-button
          v-if="mode === 'view' && paste && !notFound"
          type="primary"
          plain
          :icon="CopyDocument"
          @click="copyContent"
        >
          复制内容
        </el-button>
        <el-button
          v-if="mode === 'view' && canManage"
          type="danger"
          plain
          :icon="Delete"
          @click="handleDelete"
        >
          删除
        </el-button>
        <RLink v-if="userStore.isLoggedIn" to="/paste/new" class="nav-btn">
          <el-button type="primary" :icon="Plus">新建</el-button>
        </RLink>
      </div>
    </div>

    <!-- 新建 / 编辑 表单 -->
    <el-card v-if="mode === 'create' || mode === 'edit'" shadow="never" class="edit-card">
      <template #header>
        <span class="card-title">{{ mode === 'create' ? '新建剪贴板' : '编辑剪贴板' }}</span>
      </template>
      <el-form label-position="top">
        <el-form-item label="标题（可空）">
          <el-input v-model="form.title" maxlength="200" show-word-limit placeholder="给这条剪贴板起个名字" />
        </el-form-item>
        <el-form-item label="可见性">
          <el-radio-group v-model="form.visibility">
            <el-radio value="private">私有（仅自己可见）</el-radio>
            <el-radio value="public">公开（任何人拿到链接即可访问）</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="内容（支持 Markdown）">
          <MarkdownEditor v-model="form.content" placeholder="在此粘贴/编辑内容…" :rows="16" />
        </el-form-item>
      </el-form>
      <div class="edit-actions">
        <el-button @click="cancelEdit">取消</el-button>
        <el-button type="primary" :loading="saving" @click="save">
          {{ mode === 'create' ? '创建' : '保存' }}
        </el-button>
      </div>
    </el-card>

    <!-- 查看 -->
    <template v-else>
      <el-card v-loading="loading" shadow="never" class="view-card">
        <template #header>
          <div class="card-head">
            <div class="head-left">
              <span class="card-title">{{ paste?.title || '（无标题）' }}</span>
              <el-tag
                v-if="paste"
                size="small"
                :type="paste.visibility === 'public' ? 'success' : 'info'"
              >
                {{ paste.visibility === 'public' ? '公开' : '私有' }}
              </el-tag>
            </div>
            <div class="head-right mono" v-if="paste">/paste/{{ paste.shortId }}</div>
          </div>
        </template>

        <el-empty v-if="notFound" description="剪贴板不存在、已删除，或为私有且你无权查看" />
        <template v-else-if="paste">
          <div class="meta">
            <span v-if="paste.ownerName">作者：<UserName :user-id="paste.ownerId" :name="paste.ownerName" plain /></span>
            <span>创建：{{ formatDateTime(paste.createdAt) }}</span>
            <span>更新：{{ formatDateTime(paste.updatedAt) }}</span>
          </div>
          <div class="content">
            <MarkdownView :content="paste.content" />
          </div>
        </template>
      </el-card>
    </template>
  </div>
</template>

<style scoped>
.paste-detail {
  max-width: 960px;
  margin: 0 auto;
}

.top-bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 12px;
  flex-wrap: wrap;
}

.back-link {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  color: var(--el-text-color-regular);
  font-size: 14px;
}
.back-link:hover {
  color: var(--el-color-primary);
}

.nav-btn {
  display: inline-flex;
  text-decoration: none;
}
.nav-btn :deep(.el-button) {
  margin: 0;
}

.top-right {
  display: flex;
  gap: 8px;
  flex-wrap: wrap;
}

.card-title {
  font-size: 16px;
  font-weight: 600;
}

.card-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}

.head-left {
  display: flex;
  align-items: center;
  gap: 10px;
  min-width: 0;
}

.head-right {
  font-size: 13px;
  color: var(--oj-text-muted);
}

.mono {
  font-family: var(--oj-font-mono);
}

.meta {
  display: flex;
  gap: 18px;
  flex-wrap: wrap;
  font-size: 13px;
  color: var(--oj-text-muted);
  padding-bottom: 12px;
  margin-bottom: 12px;
  border-bottom: 1px solid var(--oj-border);
}

.content {
  font-size: 14px;
}

.edit-actions {
  display: flex;
  justify-content: flex-end;
  gap: 8px;
  margin-top: 8px;
}
</style>
