<script setup lang="ts">
import UserName from '@/components/UserName.vue'
/**
 * 自助修改用户名弹窗（145）。
 *
 * 供 AppHeader 用户下拉与个人主页（UserProfile）共用。
 * 展示当前用户名、本次费用（免费 / N 哇点）、当前余额、冷却提示；
 * 冷却中（nextRenameAt 在未来）禁止提交。提交成功后刷新 store 用户信息。
 */
import { computed, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import type { FormInstance, FormRules } from 'element-plus'
import { renameUsername } from '@/api/auth'
import { useUserStore } from '@/stores/user'

const emit = defineEmits<{ (e: 'success'): void }>()

const userStore = useUserStore()

const visible = ref(false)
const saving = ref(false)
const formRef = ref<FormInstance>()
const form = reactive({ newUsername: '' })

const info = computed(() => userStore.userInfo)
const currentUsername = computed(() => info.value?.username ?? '')
const free = computed(
  () => info.value?.renameFree === true || (info.value?.renameCount ?? 0) === 0,
)
const cost = computed(() => info.value?.renameCost ?? 0)
const balance = computed(() => info.value?.coinBalance ?? 0)
const cooldownDays = computed(() => info.value?.renameCooldownDays ?? 7)
const nextRenameAt = computed(() => info.value?.nextRenameAt ?? null)

/** 是否处于冷却期（下次可改名时间在未来） */
const inCooldown = computed(() => {
  const t = nextRenameAt.value
  return !!t && new Date(t).getTime() > Date.now()
})

/** 冷却到期文案（到某日某时刻） */
const nextRenameText = computed(() => {
  const t = nextRenameAt.value
  if (!t) return ''
  const d = new Date(t)
  if (Number.isNaN(d.getTime())) return t
  const pad = (n: number) => String(n).padStart(2, '0')
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())} ${pad(d.getHours())}:${pad(d.getMinutes())}`
})

/** 费用文案 */
const costText = computed(() => {
  if (free.value) return '免费（终身首次改名）'
  if (cost.value <= 0) return '免费'
  return `${cost.value} 哇点`
})

/** 余额是否足够（仅收费时判断） */
const enough = computed(() => free.value || cost.value <= 0 || balance.value >= cost.value)

const rules: FormRules = {
  newUsername: [
    { required: true, message: '请输入新用户名', trigger: 'blur' },
    {
      pattern: /^(?=.*[A-Za-z_])[A-Za-z0-9_]{3,32}$/,
      message: '用户名需为 3-32 位字母、数字或下划线，且不能为纯数字',
      trigger: 'blur',
    },
  ],
}

/** 由父组件调用：打开弹窗（每次读取最新 store 信息） */
function open() {
  form.newUsername = ''
  formRef.value?.clearValidate()
  visible.value = true
  // 打开时刷新一次用户信息，确保费用/余额/冷却为最新
  void userStore.fetchMe().catch(() => {})
}

async function submit() {
  const el = formRef.value
  if (!el) return
  try {
    await el.validate()
  } catch {
    return
  }
  if (inCooldown.value) {
    ElMessage.warning(`改名冷却中，请于 ${nextRenameText.value} 后再试`)
    return
  }
  if (!enough.value) {
    ElMessage.warning('哇点不足')
    return
  }
  saving.value = true
  try {
    const updated = await renameUsername({ newUsername: form.newUsername.trim() })
    if (userStore.userInfo) Object.assign(userStore.userInfo, updated)
    // 兜底再拉一次 /me（token 内用户名可能滞后，以服务端为准）
    void userStore.fetchMe().catch(() => {})
    ElMessage.success('用户名修改成功')
    visible.value = false
    emit('success')
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    saving.value = false
  }
}

defineExpose({ open })
</script>

<template>
  <el-dialog
    v-model="visible"
    title="修改用户名"
    width="460px"
    append-to-body
    destroy-on-close
  >
    <div class="rename-info">
      <p class="line">
        当前用户名：<b class="oj-mono"><UserName :user-id="userStore.userInfo?.id" :name="currentUsername" plain /></b>
      </p>
      <p class="line">
        本次费用：<b :class="free ? 'is-free' : 'is-cost'">{{ costText }}</b>
        <span class="sep">·</span>
        当前余额：<b class="oj-num">{{ balance }}</b> 哇点
      </p>
      <el-alert
        v-if="inCooldown"
        type="warning"
        :closable="false"
        show-icon
        class="cd-alert"
        :title="`改名冷却中：${cooldownDays} 天内只能修改一次，请于 ${nextRenameText} 之后再试`"
      />
      <p v-else class="hint">
        {{ cooldownDays }} 天内只能修改一次用户名；旧用户名不保留，站点各处将展示新名。
      </p>
    </div>

    <el-form
      ref="formRef"
      :model="form"
      :rules="rules"
      label-width="88px"
      @submit.prevent
    >
      <el-form-item label="新用户名" prop="newUsername">
        <el-input
          v-model="form.newUsername"
          placeholder="3-32 位字母、数字或下划线（不能为纯数字）"
          maxlength="32"
          :disabled="inCooldown"
          @keyup.enter="submit"
        />
      </el-form-item>
    </el-form>

    <template #footer>
      <el-button @click="visible = false">取消</el-button>
      <el-button
        type="primary"
        :loading="saving"
        :disabled="inCooldown || !enough"
        @click="submit"
      >确定修改</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.rename-info {
  margin-bottom: 12px;
}

.rename-info .line {
  margin: 0 0 6px;
  font-size: 14px;
  color: var(--oj-text-secondary);
}

.rename-info .sep {
  margin: 0 6px;
  color: var(--oj-text-muted);
}

.is-free {
  color: var(--el-color-success);
}

.is-cost {
  color: var(--el-color-warning);
}

.cd-alert {
  margin: 8px 0 0;
}

.hint {
  margin: 8px 0 0;
  font-size: 12px;
  color: var(--oj-text-muted);
  line-height: 1.6;
}

.oj-mono {
  font-family: var(--oj-font-mono, monospace);
}
</style>
