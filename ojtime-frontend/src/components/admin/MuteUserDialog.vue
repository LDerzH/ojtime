<script setup lang="ts">
import UserName from '@/components/UserName.vue'
import { muteReasonPresets } from '@/constants/moderationReasons'
import ReasonPresets from '@/components/admin/ReasonPresets.vue'
import { computed, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { applyMute } from '@/api/mute'
import { searchUsers } from '@/api/message'
import type { MuteScopeKey, UserSearchVO } from '@/types/api'
import { useDialogDraft } from '@/composables/useDialogDraft'

/**
 * 禁言用户弹窗（阶段99）。
 *
 * 由父组件通过 ref 调用 `open(row?)`：
 * - 传 row（{id, username}）→ 锁定该用户（如用户名册行操作入口）；
 * - 不传 → 弹窗内可搜索选择用户（禁言管理页顶部「禁言用户」）。
 *
 * 提交走 POST /api/admin/mute（权限点 mute.apply）；永久禁言需二次确认。
 */
const emit = defineEmits<{ success: [] }>()

const visible = ref(false)
const submitting = ref(false)

/** 预设锁定用户（如从名册行进入） */
const presetUser = ref<{ id: number; username: string } | null>(null)

const form = reactive({
  uid: null as number | null,
  scope: ['post'] as MuteScopeKey[],
  /** 时长预设：秒数字符串 / 'forever' 永久 / 'custom' 自定义 */
  preset: '86400' as string,
  customValue: 1 as number,
  customUnit: 'day' as 'hour' | 'day',
  reason: '',
})

/** 禁言范围选项（与后端 MuteScope 一致） */
const SCOPE_OPTIONS: { value: MuteScopeKey; label: string }[] = [
  { value: 'post', label: '发帖 / 回复' },
  { value: 'solution', label: '发布题解' },
  { value: 'record', label: '提交评测' },
  { value: 'pm', label: '发送私信' },
]

// 草稿：区分锁定用户/自由选择（按 uid）
const draftKey = computed(() => (form.uid == null ? 'mute-new' : `mute-${form.uid}`))
const { clearDraft } = useDialogDraft({
  visible,
  form,
  key: draftKey,
  debounceMs: 500,
})

/** 时长预设 */
const DURATION_PRESETS: { value: string; label: string }[] = [
  { value: '3600', label: '1 小时' },
  { value: '86400', label: '1 天' },
  { value: '259200', label: '3 天' },
  { value: '604800', label: '7 天' },
  { value: '2592000', label: '30 天' },
  { value: 'forever', label: '永久' },
  { value: 'custom', label: '自定义' },
]

// ---------------------------------------------------------------------------
// 用户远程搜索（未锁定用户时）
// ---------------------------------------------------------------------------
const userOptions = ref<UserSearchVO[]>([])
const userSearching = ref(false)

function userLabel(u: UserSearchVO): string {
  return u.realname ? `${u.username}（${u.realname}）` : u.username
}

async function searchUsersRemote(keyword: string) {
  const kw = keyword.trim()
  if (!kw) {
    userOptions.value = []
    return
  }
  userSearching.value = true
  try {
    userOptions.value = await searchUsers(kw)
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    userSearching.value = false
  }
}

// ---------------------------------------------------------------------------
// 打开 / 提交
// ---------------------------------------------------------------------------

/** 解析最终时长（秒）；null=永久 */
function resolveDuration(): number | null {
  if (form.preset === 'forever') return null
  if (form.preset === 'custom') {
    const v = Math.max(1, Math.trunc(form.customValue || 0))
    return form.customUnit === 'day' ? v * 86400 : v * 3600
  }
  return Number(form.preset)
}

/** 由父组件调用 */
function open(row?: { id: number; username: string }) {
  presetUser.value = row ?? null
  form.uid = row?.id ?? null
  form.scope = ['post']
  form.preset = '86400'
  form.customValue = 1
  form.customUnit = 'day'
  form.reason = ''
  userOptions.value = []
  visible.value = true
}

function handleCancel() {
  clearDraft()
  visible.value = false
}

async function submit() {
  if (form.uid == null) {
    ElMessage.warning('请选择用户')
    return
  }
  if (!form.scope.length) {
    ElMessage.warning('请至少选择一个禁言范围')
    return
  }
  const durationSeconds = resolveDuration()
  if (durationSeconds === null) {
    try {
      await ElMessageBox.confirm(
        '将对该用户执行「永久禁言」，不会自动解除，确认继续？',
        '永久禁言确认',
        { type: 'warning', confirmButtonText: '确认永久禁言', cancelButtonText: '取消' },
      )
    } catch {
      return
    }
  }
  submitting.value = true
  try {
    await applyMute({
      uid: form.uid,
      scope: form.scope,
      durationSeconds,
      reason: form.reason.trim(),
    })
    ElMessage.success('已禁言')
    clearDraft()
    visible.value = false
    emit('success')
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    submitting.value = false
  }
}

defineExpose({ open })
</script>

<template>
  <el-dialog v-model="visible" title="禁言用户" width="520px" destroy-on-close>
    <el-form label-width="88px" @submit.prevent>
      <el-form-item label="用户" required>
        <template v-if="presetUser">
          <span class="locked-user">
            <b class="oj-num"><UserName :user-id="presetUser.id" :name="presetUser.username" plain /></b>
            <span class="muted">（#{{ presetUser.id }}）</span>
          </span>
        </template>
        <el-select
          v-else
          v-model="form.uid"
          class="w-full"
          filterable
          remote
          clearable
          reserve-keyword
          :remote-method="searchUsersRemote"
          :loading="userSearching"
          placeholder="输入用户名 / 真实姓名搜索"
        >
          <el-option v-for="u in userOptions" :key="u.id" :label="userLabel(u)" :value="u.id" />
        </el-select>
      </el-form-item>

      <el-form-item label="禁言范围" required>
        <el-checkbox-group v-model="form.scope">
          <el-checkbox v-for="s in SCOPE_OPTIONS" :key="s.value" :value="s.value">
            {{ s.label }}
          </el-checkbox>
        </el-checkbox-group>
      </el-form-item>

      <el-form-item label="时长" required>
        <el-select v-model="form.preset" class="w-full">
          <el-option v-for="p in DURATION_PRESETS" :key="p.value" :label="p.label" :value="p.value" />
        </el-select>
        <div v-if="form.preset === 'custom'" class="custom-duration">
          <el-input-number v-model="form.customValue" :min="1" :precision="0" :step="1" />
          <el-select v-model="form.customUnit" class="unit-select">
            <el-option label="小时" value="hour" />
            <el-option label="天" value="day" />
          </el-select>
        </div>
      </el-form-item>

      <el-form-item label="原因" required>
        <ReasonPresets :presets="muteReasonPresets(form.scope)" @select="form.reason = $event" />
        <el-input
          v-model="form.reason"
          type="textarea"
          :rows="3"
          maxlength="500"
          show-word-limit
          placeholder="填写具体原因，被禁言用户可查看"
        />
      </el-form-item>
    </el-form>

    <template #footer>
      <el-button @click="handleCancel">取消</el-button>
      <el-button type="primary" :loading="submitting" :disabled="!form.reason.trim()" @click="submit">确认禁言</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.w-full {
  width: 100%;
}

.locked-user {
  display: inline-flex;
  align-items: center;
  gap: 4px;
}

.muted {
  color: var(--oj-text-muted);
}

.custom-duration {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-top: 8px;
}

.unit-select {
  width: 100px;
}
</style>
