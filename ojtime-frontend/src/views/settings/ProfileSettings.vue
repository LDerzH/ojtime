<script setup lang="ts">
import AccountReviewHistory from '@/components/AccountReviewHistory.vue'
import MyMuteHistory from '@/components/MyMuteHistory.vue'
import UserName from '@/components/UserName.vue'
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import type { FormInstance, FormRules, UploadFile } from 'element-plus'
import { ArrowLeft, Edit, Lock } from '@element-plus/icons-vue'
import { changeEmailRequest, updateRecordsPublic, updateShowInRanking, updateSignature, updateSchool, updateCultureClass } from '@/api/auth'
import { clearAvatar, uploadAvatar } from '@/api/file'
import ChangePasswordDialog from '@/components/ChangePasswordDialog.vue'
import MarkdownEditor from '@/components/MarkdownEditor.vue'
import UserAvatar from '@/components/UserAvatar.vue'
import UserRenameDialog from '@/components/UserRenameDialog.vue'
import RLink from '@/components/RLink.vue'
import { useUserStore } from '@/stores/user'
import { shrinkImage } from '@/utils/image'

/**
 * 修改个人资料页 /settings/profile（151，需登录）。
 *
 * 区块：头像 / 用户名 / 个性签名 / 邮箱（带邮件验证） / 密码 / 实名状态。
 * 用户名与密码复用既有弹窗组件；邮箱换绑走「发验证邮件到新邮箱 → 点链接确认」。
 */
const router = useRouter()
const userStore = useUserStore()

const info = computed(() => userStore.userInfo)
const displayName = computed(() => userStore.displayName || info.value?.username || '用户')

onMounted(() => {
  if (userStore.isLoggedIn && !userStore.userInfo) {
    void userStore.fetchMe().catch(() => {})
  }
})

function goBack() {
  if (window.history.length > 1) router.back()
  else router.push(info.value?.id ? `/user/${info.value.id}` : '/dashboard')
}

// ---------------- 头像 ----------------
const avatarReviewHistory = ref<InstanceType<typeof AccountReviewHistory>>()
const muteHistory = ref<InstanceType<typeof MyMuteHistory>>()
const replyReviewHistory = ref<InstanceType<typeof AccountReviewHistory>>()
const pmReviewHistory = ref<InstanceType<typeof AccountReviewHistory>>()
const avatarUploading = ref(false)
const avatarUrl = computed(() => info.value?.avatarUrl ?? null)

async function onAvatarPick(upload: UploadFile) {
  const raw = upload?.raw
  if (!raw) return
  avatarUploading.value = true
  try {
    const shrunk = await shrinkImage(raw, 256)
    const res = await uploadAvatar(shrunk)
    if (userStore.userInfo) {
      userStore.userInfo.avatarUrl = res.avatarUrl
      userStore.userInfo.avatarRejectedAt = null
      userStore.userInfo.avatarRejectReason = null
    }
    ElMessage.success('头像已更新')
  } catch {
    // 失败原因由 request 拦截器统一弹出
  } finally {
    avatarUploading.value = false
  }
}

async function removeAvatar() {
  try {
    await ElMessageBox.confirm('确定移除当前头像吗？', '提示', {
      confirmButtonText: '移除',
      cancelButtonText: '取消',
      type: 'warning',
    })
  } catch {
    return
  }
  try {
    await clearAvatar()
    if (userStore.userInfo) userStore.userInfo.avatarUrl = null
    ElMessage.success('头像已移除')
  } catch {
    // 错误提示由 request 拦截器统一弹出
  }
}

// ---------------- 用户名（复用改名弹窗） ----------------
const renameDialogRef = ref<InstanceType<typeof UserRenameDialog>>()
function openRenameDialog() {
  renameDialogRef.value?.open()
}
async function onRenamed() {
  void userStore.fetchMe().catch(() => {})
}

const schoolDraft = ref('')
const schoolSaving = ref(false)
watch(() => info.value?.school, (value) => { schoolDraft.value = value ?? '' }, { immediate: true })

async function saveSchool() {
  if (schoolSaving.value) return
  schoolSaving.value = true
  try {
    const updated = await updateSchool(schoolDraft.value.trim())
    if (userStore.userInfo) Object.assign(userStore.userInfo, updated)
    schoolDraft.value = updated.school ?? ''
    ElMessage.success('学校已保存')
  } catch {
    // 请求拦截器负责显示错误。
  } finally {
    schoolSaving.value = false
  }
}

const cultureClassDraft = ref('')
const cultureClassSaving = ref(false)
watch(() => info.value?.cultureClass, (value) => { cultureClassDraft.value = value ?? '' }, { immediate: true })

async function saveCultureClass() {
  if (cultureClassSaving.value) return
  cultureClassSaving.value = true
  try {
    const updated = await updateCultureClass(cultureClassDraft.value.trim())
    if (userStore.userInfo) Object.assign(userStore.userInfo, updated)
    cultureClassDraft.value = updated.cultureClass ?? ''
    ElMessage.success('文化课班级已保存')
  } catch {
    // 请求拦截器负责显示错误。
  } finally {
    cultureClassSaving.value = false
  }
}

// ---------------- 个性签名 ----------------
const SIGNATURE_LIMIT = 1000
const signatureDraft = ref('')
const signatureSaving = ref(false)

watch(
  () => info.value?.signature,
  (v) => {
    signatureDraft.value = v ?? ''
  },
  { immediate: true },
)

const signatureLen = computed(() => signatureDraft.value.length)

async function saveSignature() {
  if (signatureLen.value > SIGNATURE_LIMIT) {
    ElMessage.warning(`个性签名不能超过 ${SIGNATURE_LIMIT} 字符`)
    return
  }
  signatureSaving.value = true
  try {
    const updated = await updateSignature({ signature: signatureDraft.value.trim() })
    if (userStore.userInfo) Object.assign(userStore.userInfo, updated)
    ElMessage.success('个性签名已保存')
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    signatureSaving.value = false
  }
}

// ---------------- 提交记录公开（172） ----------------
const recordsPublicDraft = ref(true)
const privacySaving = ref(false)

watch(
  () => info.value?.recordsPublic,
  (v) => {
    recordsPublicDraft.value = v ?? true
  },
  { immediate: true },
)

async function saveRecordsPublic(v: boolean | string | number) {
  const value = Boolean(v)
  privacySaving.value = true
  try {
    const updated = await updateRecordsPublic({ recordsPublic: value })
    if (userStore.userInfo) Object.assign(userStore.userInfo, updated)
    ElMessage.success(value ? '已开启：提交记录对所有登录用户可见' : '已关闭：提交记录仅你与教师可见')
  } catch {
    // 失败回滚开关状态，错误提示由 request 拦截器统一弹出
    recordsPublicDraft.value = !value
  } finally {
    privacySaving.value = false
  }
}

// ---------------- 排行榜显示我（阶段206，仅教师/管理员可见） ----------------
const showInRankingDraft = ref(false)
const showInRankingSaving = ref(false)

const isTeacherIdentity = computed(() => userStore.isTeacherIdentity)

watch(
  () => info.value?.showInRanking,
  (v) => {
    showInRankingDraft.value = v ?? false
  },
  { immediate: true },
)

async function saveShowInRanking(v: boolean | string | number) {
  const value = Boolean(v)
  showInRankingSaving.value = true
  try {
    const updated = await updateShowInRanking({ showInRanking: value })
    if (userStore.userInfo) Object.assign(userStore.userInfo, updated)
    ElMessage.success(value ? '已开启：你将出现在排行榜中' : '已关闭：你不会出现在排行榜中')
  } catch {
    // 失败回滚开关状态，错误提示由 request 拦截器统一弹出
    showInRankingDraft.value = !value
  } finally {
    showInRankingSaving.value = false
  }
}

// ---------------- 密码（复用改密弹窗） ----------------
const pwdDialogRef = ref<InstanceType<typeof ChangePasswordDialog>>()
function openPwdDialog() {
  pwdDialogRef.value?.open()
}

// ---------------- 邮箱（发验证邮件到新邮箱） ----------------
const emailDialog = ref(false)
const emailSaving = ref(false)
const emailFormRef = ref<FormInstance>()
const emailForm = reactive({ newEmail: '', password: '' })

const emailRules: FormRules = {
  newEmail: [
    { required: true, message: '请输入新邮箱', trigger: 'blur' },
    { type: 'email', message: '邮箱格式不正确', trigger: 'blur' },
  ],
  password: [{ required: true, message: '请输入当前密码', trigger: 'blur' }],
}

function openEmailDialog() {
  emailForm.newEmail = ''
  emailForm.password = ''
  emailFormRef.value?.clearValidate()
  emailDialog.value = true
}

async function submitEmail() {
  try {
    await emailFormRef.value?.validate()
  } catch {
    return
  }
  emailSaving.value = true
  try {
    const res = await changeEmailRequest({
      newEmail: emailForm.newEmail.trim(),
      password: emailForm.password,
    })
    ElMessage.success(res?.message || '验证邮件已发送到新邮箱，请及时点击链接完成修改')
    emailDialog.value = false
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    emailSaving.value = false
  }
}

// ---------------- 实名状态 ----------------
const realnameStatusText = computed(() => {
  switch (userStore.realnameStatus) {
    case 2:
      return '已认证'
    case 1:
      return '审核中'
    case 3:
      return '已拒绝'
    case 0:
      return '未认证'
    default:
      return '未知'
  }
})

const realnameTagType = computed(() => {
  switch (userStore.realnameStatus) {
    case 2:
      return 'success'
    case 1:
      return 'warning'
    case 3:
      return 'danger'
    default:
      return 'info'
  }
})

</script>

<template>
  <div class="profile-settings">
    <div class="ps-head">
      <el-button :icon="ArrowLeft" text class="back-btn" @click="goBack">返回</el-button>
      <h2 class="ps-title">修改个人资料</h2>
    </div>

    <!-- 头像 -->
    <el-card shadow="never" class="ps-card">
      <template #header>
        <span class="card-title">头像</span>
      </template>
      <div class="row avatar-row">
        <div class="row-label">当前头像</div>
        <div class="row-body avatar-body">
          <el-upload
            class="avatar-upload"
            :auto-upload="false"
            :show-file-list="false"
            accept="image/png,image/jpeg,image/gif,image/webp"
            :on-change="onAvatarPick"
          >
            <div v-loading="avatarUploading" class="avatar-wrap">
              <UserAvatar
                :avatar-url="avatarUrl"
                :name="displayName"
                :user-id="info?.id"
                :size="80"
              />
              <div class="avatar-mask">点击更换头像</div>
            </div>
          </el-upload>
          <div class="avatar-tips">
            <el-alert v-if="info?.avatarRejectedAt" type="warning" :closable="false" title="头像已下架"
              :description="info.avatarRejectReason || '未记录具体原因'" />
            <el-button size="small" text @click="avatarReviewHistory?.open()">头像审核记录</el-button>
            <el-button v-if="avatarUrl" size="small" plain type="danger" @click="removeAvatar">
              移除头像
            </el-button>
            <span class="tip">支持 PNG / JPG / GIF / WebP，建议 1:1 方图。</span>
          </div>
        </div>
      </div>
    </el-card>

    <el-space wrap>
      <el-button @click="muteHistory?.open()">我的禁言记录</el-button>
      <el-button @click="replyReviewHistory?.open()">回复审核记录</el-button>
      <el-button @click="pmReviewHistory?.open()">私信审核记录</el-button>
    </el-space>
    <AccountReviewHistory ref="replyReviewHistory" kind="reply" />
    <AccountReviewHistory ref="pmReviewHistory" kind="pm" />
    <AccountReviewHistory ref="avatarReviewHistory" kind="avatar" />
    <MyMuteHistory ref="muteHistory" />

    <!-- 账户 -->
    <el-card shadow="never" class="ps-card">
      <template #header>
        <span class="card-title">账户</span>
      </template>

      <div class="row">
        <div class="row-label">用户名</div>
        <div class="row-body">
          <span class="row-value oj-mono"><UserName :user-id="info?.id" :name="info?.username || '—'" plain /></span>
          <el-button size="small" :icon="Edit" @click="openRenameDialog">修改</el-button>
        </div>
      </div>

      <el-divider class="row-divider" />

      <div class="row">
        <div class="row-label">邮箱</div>
        <div class="row-body">
          <span class="row-value">{{ info?.email || '未绑定' }}</span>
          <el-button size="small" :icon="Edit" @click="openEmailDialog">修改</el-button>
        </div>
      </div>

      <el-divider class="row-divider" />

      <div class="row">
        <div class="row-label">学校</div>
        <form class="row-body" @submit.prevent="saveSchool">
          <el-input v-model="schoolDraft" aria-label="学校" maxlength="128" placeholder="填写学校名称" />
          <el-button size="small" native-type="submit" :loading="schoolSaving"
            :disabled="schoolDraft.trim() === (info?.school ?? '')">保存</el-button>
        </form>
      </div>

      <el-divider class="row-divider" />

      <div class="row">
        <div class="row-label">文化课班级</div>
        <form class="row-body" @submit.prevent="saveCultureClass">
          <el-input v-model="cultureClassDraft" aria-label="文化课班级" maxlength="32" placeholder="如 高一3班" />
          <el-button size="small" native-type="submit" :loading="cultureClassSaving"
            :disabled="cultureClassDraft.trim() === (info?.cultureClass ?? '')">保存</el-button>
        </form>
      </div>

      <el-divider class="row-divider" />

      <div class="row">
        <div class="row-label">密码</div>
        <div class="row-body">
          <span class="row-value muted">••••••••</span>
          <el-button size="small" :icon="Lock" @click="openPwdDialog">修改密码</el-button>
        </div>
      </div>
    </el-card>

    <!-- 个性签名 -->
    <el-card shadow="never" class="ps-card">
      <template #header>
        <span class="card-title">个性签名</span>
      </template>
      <div class="row">
        <div class="row-label">签名</div>
        <div class="row-body col">
          <MarkdownEditor
            v-model="signatureDraft"
            placeholder="支持 Markdown 与 $LaTeX$（可用 HTML），展示在个人主页，所有人可见"
            :rows="4"
            :maxlength="SIGNATURE_LIMIT"
          />
          <div class="sig-actions">
            <span class="tip">展示你的个人主页，所有人可见。</span>
            <el-button
              type="primary"
              size="small"
              :loading="signatureSaving"
              :disabled="signatureLen > SIGNATURE_LIMIT"
              @click="saveSignature"
            >保存</el-button>
          </div>
        </div>
      </div>
    </el-card>

    <!-- 隐私（172）：提交记录公开开关 -->
    <el-card shadow="never" class="ps-card">
      <template #header>
        <span class="card-title">隐私</span>
      </template>
      <div class="row">
        <div class="row-label">提交记录</div>
        <div class="row-body">
          <el-switch
            v-model="recordsPublicDraft"
            :loading="privacySaving"
            @change="saveRecordsPublic"
          />
          <span class="row-value">
            {{ recordsPublicDraft ? '公开' : '仅本人可见' }}
          </span>
        </div>
      </div>
      <p class="tip privacy-tip">
        开启后，任何登录用户都能在你的个人主页查看你的全部提交记录；
        关闭后仅你本人与教师/管理员可见。
      </p>
    </el-card>

    <!-- 排行榜显示（阶段206，仅教师/管理员可见） -->
    <el-card v-if="isTeacherIdentity" shadow="never" class="ps-card">
      <template #header>
        <span class="card-title">排行榜</span>
      </template>
      <div class="row">
        <div class="row-label">显示我</div>
        <div class="row-body">
          <el-switch
            v-model="showInRankingDraft"
            :loading="showInRankingSaving"
            @change="saveShowInRanking"
          />
          <span class="row-value">
            {{ showInRankingDraft ? '在排行榜中显示' : '不在排行榜中显示' }}
          </span>
        </div>
      </div>
      <p class="tip privacy-tip">
        开启后，你将出现在全站排行榜中；关闭后（默认）你的账号不会出现在任何排行榜上。
        学生账号始终显示，不受此开关影响。
      </p>
    </el-card>

    <!-- 实名认证 -->
    <el-card shadow="never" class="ps-card">
      <template #header>
        <span class="card-title">实名认证</span>
      </template>
      <div class="row">
        <div class="row-label">状态</div>
        <div class="row-body">
          <el-tag :type="realnameTagType" effect="plain">{{ realnameStatusText }}</el-tag>
          <span v-if="info?.realname" class="row-value muted">姓名：<UserName :user-id="info?.id" :name="info.realname" plain /></span>
          <el-button
            v-if="userStore.realnameStatus !== 2"
            size="small"
            type="primary"
            plain
          >
            <RLink to="/realname" class="btn-link-fill">去认证</RLink>
          </el-button>
        </div>
      </div>
    </el-card>

    <!-- 邮箱修改弹窗 -->
    <el-dialog
      v-model="emailDialog"
      title="修改邮箱"
      width="440px"
      append-to-body
      destroy-on-close
    >
      <el-alert
        type="info"
        :closable="false"
        show-icon
        class="email-alert"
        title="确认后将向新邮箱发送验证邮件，30 分钟内点击链接完成修改。"
      />
      <el-form
        ref="emailFormRef"
        :model="emailForm"
        :rules="emailRules"
        label-width="88px"
        @submit.prevent
      >
        <el-form-item label="新邮箱" prop="newEmail">
          <el-input v-model="emailForm.newEmail" placeholder="请输入新的邮箱地址" />
        </el-form-item>
        <el-form-item label="当前密码" prop="password">
          <el-input
            v-model="emailForm.password"
            type="password"
            show-password
            autocomplete="current-password"
            placeholder="请输入当前密码以确认"
            @keyup.enter="submitEmail"
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="emailDialog = false">取消</el-button>
        <el-button type="primary" :loading="emailSaving" @click="submitEmail">
          发送验证邮件
        </el-button>
      </template>
    </el-dialog>

    <!-- 复用弹窗 -->
    <UserRenameDialog ref="renameDialogRef" @success="onRenamed" />
    <ChangePasswordDialog ref="pwdDialogRef" />
  </div>
</template>

<style scoped>
.profile-settings {
  max-width: 760px;
  margin: 0 auto;
}

.ps-head {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 18px;
}

.back-btn {
  font-size: 14px;
  color: var(--oj-text-secondary);
}

/* 按钮内填充式链接：让 RLink 填满整个按钮区域 */
.btn-link-fill {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 100%;
  height: 100%;
  color: inherit;
  text-decoration: none;
}

.ps-title {
  margin: 0;
  font-family: var(--oj-font-serif, inherit);
  font-size: 22px;
  font-weight: 700;
  color: var(--oj-text);
}

.ps-card {
  border: 1px solid var(--oj-border);
  border-radius: 3px;
  background-color: var(--oj-card-bg);
  margin-bottom: 16px;
}

.card-title {
  font-weight: 600;
  color: var(--oj-text);
}

.row {
  display: flex;
  align-items: flex-start;
  gap: 16px;
  padding: 6px 0;
}

.row-label {
  flex: none;
  width: 84px;
  padding-top: 4px;
  font-size: 14px;
  color: var(--oj-text-muted);
}

.row-body {
  flex: 1;
  min-width: 0;
  display: flex;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
}

.row-body.col {
  flex-direction: column;
  align-items: stretch;
  gap: 8px;
}

.row-value {
  font-size: 14px;
  color: var(--oj-text);
}

.row-value.muted {
  color: var(--oj-text-muted);
}

.row-divider {
  margin: 12px 0;
}

.tip {
  font-size: 12px;
  color: var(--oj-text-muted);
  line-height: 1.6;
}

/* 头像 */
.avatar-body {
  align-items: center;
}

.avatar-wrap {
  position: relative;
  width: 80px;
  height: 80px;
  border-radius: 50%;
  overflow: hidden;
  cursor: pointer;
}

.avatar-mask {
  position: absolute;
  inset: 0;
  display: flex;
  align-items: center;
  justify-content: center;
  text-align: center;
  padding: 0 8px;
  font-size: 12px;
  color: #fff;
  background-color: rgba(0, 0, 0, 0.5);
  opacity: 0;
  transition: opacity 0.15s;
}

.avatar-wrap:hover .avatar-mask {
  opacity: 1;
}

.avatar-tips {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

/* 签名 */
.sig-actions {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}

.email-alert {
  margin-bottom: 14px;
}

.privacy-tip {
  margin: 10px 0 0 100px;
}

@media (max-width: 640px) {
  .privacy-tip {
    margin-left: 0;
  }
}

@media (max-width: 640px) {
  .row {
    flex-direction: column;
    gap: 6px;
  }
  .row-label {
    width: auto;
    padding-top: 0;
  }
}
</style>
