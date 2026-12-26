<script setup lang="ts">
import { listEnabledCampuses } from '@/api/campus'
import UserName from '@/components/UserName.vue'
import AdminTextPreview from '@/components/admin/AdminTextPreview.vue'
import { useUserStore } from '@/stores/user'
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { BellFilled, Refresh } from '@element-plus/icons-vue'
import {
  createForceNotice,
  listForceNotices,
  listForceNoticeClasses,
  type ForceNoticeVO,
} from '@/api/forceNotice'
import { searchUsers } from '@/api/message'
import type { UserSearchVO } from '@/types/api'

/**
 * 强制弹窗消息管理（教师/管理员）。
 *
 * 发送后，命中范围的用户下次轮询（≤20 秒）会收到**不可关闭**的弹窗，
 * 必须点「我已知晓」才能关。用于赛时修正说明、重要群发通知。
 */

const userStore = useUserStore()
const canSendAll = computed(() => userStore.can('force.notice.all'))

const form = reactive({
  title: '',
  content: '',
  targetType: (canSendAll.value ? 'all' : 'clazz') as 'all' | 'clazz' | 'user' | 'campus',
  targetIds: [] as number[],
  level: 'normal' as 'normal' | 'urgent',
})

const sending = ref(false)

// ---------------- 班级选项 ----------------
const clazzOptions = ref<{ id: number; name: string }[]>([])
const clazzLoading = ref(false)

async function loadClazzes() {
  clazzLoading.value = true
  try {
    clazzOptions.value = await listForceNoticeClasses()
  } catch {
    /* ignore */
  } finally {
    clazzLoading.value = false
  }
}

// ---------------- 校区选项（多校区改造 R6） ----------------
const campuses = ref<{ id: number; name: string }[]>([])
const campusOptions = computed(() => canSendAll.value
  ? campuses.value
  : campuses.value.filter(campus => campus.id === userStore.userInfo?.campusId))

async function loadCampuses() {
  try {
    campuses.value = await listEnabledCampuses()
  } catch {
    campuses.value = []
  }
}

// ---------------- 用户搜索 ----------------
const userOptions = ref<UserSearchVO[]>([])
const userSearching = ref(false)

async function onSearchUser(kw: string) {
  if (!kw || !kw.trim()) {
    userOptions.value = []
    return
  }
  userSearching.value = true
  try {
    userOptions.value = await searchUsers(kw.trim())
  } catch {
    userOptions.value = []
  } finally {
    userSearching.value = false
  }
}

function userLabel(u: UserSearchVO) {
  return u.realname ? `${u.realname}（${u.username}）` : u.username
}

// ---------------- 发送 ----------------
const canSend = computed(
  () =>
    form.title.trim().length > 0 &&
    form.content.trim().length > 0 &&
    (form.targetType === 'all' ? canSendAll.value : form.targetIds.length > 0),
)

function onTargetTypeChange() {
  form.targetIds = []
  userOptions.value = []
}

async function send() {
  if (!canSend.value || sending.value) return
  sending.value = true
  try {
    await createForceNotice({
      title: form.title.trim(),
      content: form.content.trim(),
      targetType: form.targetType,
      targetIds: form.targetType === 'all' ? undefined : form.targetIds,
      level: form.level,
    })
    ElMessage.success('已发送，命中用户会在 20 秒内收到强制弹窗')
    form.title = ''
    form.content = ''
    form.targetIds = []
    await loadRecords()
  } catch (e: any) {
    ElMessage.error(e?.message || '发送失败')
  } finally {
    sending.value = false
  }
}

// ---------------- 历史记录 ----------------
const records = ref<ForceNoticeVO[]>([])
const loadingRecords = ref(false)

async function loadRecords() {
  loadingRecords.value = true
  try {
    records.value = await listForceNotices()
  } catch {
    records.value = []
  } finally {
    loadingRecords.value = false
  }
}

function targetText(r: ForceNoticeVO) {
  if (r.targetType === 'all') return '全体用户'
  const n = r.targetIds?.length ?? 0
  if (r.targetType === 'campus') return `${n} 个校区`
  return r.targetType === 'clazz' ? `${n} 个班级` : `${n} 个用户`
}

function levelText(r: ForceNoticeVO) {
  return r.level === 'urgent' ? '重要' : '普通'
}

onMounted(() => {
  void loadCampuses()
  void loadClazzes()
  void loadRecords()
})
</script>

<template>
  <div class="fn-page">
    <div class="fn-card">
      <h2 class="fn-page-title">
        <el-icon><BellFilled /></el-icon>
        强制弹窗通知
      </h2>
      <p class="fn-tip">
        发送后，命中的用户在 <b>20 秒内</b> 会收到一个<b>不可关闭</b>的弹窗，必须点「我已知晓」才能继续操作。
        适用于赛时修正说明、重要通知。
      </p>

      <el-form label-width="90px" class="fn-form">
        <el-form-item label="标题" required>
          <el-input
            v-model="form.title"
            maxlength="200"
            show-word-limit
            placeholder="例如：比赛规则修正说明"
          />
        </el-form-item>

        <el-form-item label="内容" required>
          <el-input
            v-model="form.content"
            type="textarea"
            :rows="8"
            maxlength="5000"
            show-word-limit
            placeholder="支持 Markdown 语法"
          />
        </el-form-item>

        <el-form-item label="重要程度">
          <el-radio-group v-model="form.level">
            <el-radio value="normal">普通</el-radio>
            <el-radio value="urgent">重要（红色强调）</el-radio>
          </el-radio-group>
        </el-form-item>

        <el-form-item label="发送范围">
          <el-radio-group v-model="form.targetType" @change="onTargetTypeChange">
            <el-radio v-if="canSendAll" value="all">全体用户</el-radio>
            <el-radio value="campus">指定校区</el-radio>
            <el-radio value="clazz">指定班级</el-radio>
            <el-radio value="user">指定用户</el-radio>
          </el-radio-group>
        </el-form-item>

        <el-form-item v-if="form.targetType === 'campus'" label="选择校区">
          <el-select
            v-model="form.targetIds"
            multiple
            :loading="false"
            placeholder="选择校区（校区级账号只能选本校区）"
            style="width: 100%"
          >
            <el-option v-for="c in campusOptions" :key="c.id" :label="c.name" :value="c.id" />
          </el-select>
        </el-form-item>

        <el-form-item v-if="form.targetType === 'clazz'" label="选择班级">
          <el-select
            v-model="form.targetIds"
            multiple
            filterable
            collapse-tags
            collapse-tags-tooltip
            :loading="clazzLoading"
            placeholder="选择班级（可多选）"
            style="width: 100%"
          >
            <el-option
              v-for="c in clazzOptions"
              :key="c.id"
              :label="c.name"
              :value="c.id"
            />
          </el-select>
        </el-form-item>

        <el-form-item v-if="form.targetType === 'user'" label="选择用户">
          <el-select
            v-model="form.targetIds"
            multiple
            filterable
            remote
            clearable
            collapse-tags
            collapse-tags-tooltip
            :remote-method="onSearchUser"
            :loading="userSearching"
            placeholder="输入用户名或姓名搜索"
            value-key="id"
            style="width: 100%"
          >
            <el-option
              v-for="u in userOptions"
              :key="u.id"
              :label="userLabel(u)"
              :value="u.id"
            />
          </el-select>
        </el-form-item>

        <el-form-item>
          <el-button
            type="primary"
            :icon="BellFilled"
            :loading="sending"
            :disabled="!canSend"
            @click="send"
          >
            发送强制通知
          </el-button>
        </el-form-item>
      </el-form>
    </div>

    <div class="fn-card">
      <div class="fn-rec-head">
        <h3>最近发送记录</h3>
        <el-button :icon="Refresh" text size="small" @click="loadRecords">刷新</el-button>
      </div>

      <el-table v-loading="loadingRecords" :data="records" size="small" stripe>
        <el-table-column label="标题" min-width="180">
          <template #default="{ row }">
            <div>{{ row.title }}</div>
            <AdminTextPreview :title="row.title" :text="row.content" />
          </template>
        </el-table-column>
        <!-- @vue-generic {ForceNoticeVO} -->
        <el-table-column label="范围" width="110">
          <template #default="{ row }">{{ targetText(row) }}</template>
        </el-table-column>
        <!-- @vue-generic {ForceNoticeVO} -->
        <el-table-column label="级别" width="90">
          <template #default="{ row }">
            <el-tag :type="row.level === 'urgent' ? 'danger' : 'info'" size="small">
              {{ levelText(row) }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="senderName" label="发送人" width="120">
          <template #default="{ row }"><UserName :user-id="row.senderId" :name="row.senderName" fallback="系统" plain /></template>
        </el-table-column>
        <el-table-column label="时间" width="170">
          <template #default="{ row }">
            {{ new Date(row.createdAt).toLocaleString('zh-CN') }}
          </template>
        </el-table-column>
      </el-table>
    </div>
  </div>
</template>

<style scoped>
.fn-page {
  display: flex;
  flex-direction: column;
  gap: 16px;
  padding: 16px;
}

.fn-card {
  padding: 20px;
  background-color: var(--oj-card-bg, #fff);
  border: 1px solid var(--oj-border);
  border-radius: 8px;
}

.fn-page-title {
  display: flex;
  align-items: center;
  gap: 8px;
  margin: 0 0 8px;
  font-size: 18px;
  color: var(--oj-text);
}

.fn-tip {
  margin: 0 0 18px;
  padding: 10px 12px;
  font-size: 13px;
  line-height: 1.6;
  color: var(--oj-text-secondary);
  background-color: var(--oj-bg-secondary, rgba(64, 158, 255, 0.06));
  border-left: 3px solid var(--oj-accent);
  border-radius: 4px;
}

.fn-form {
  max-width: 760px;
}

.fn-rec-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 12px;
}

.fn-rec-head h3 {
  margin: 0;
  font-size: 15px;
  color: var(--oj-text);
}
</style>
