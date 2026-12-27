<script setup lang="ts">
import UserName from '@/components/UserName.vue'
import AccountReviewHistory from '@/components/AccountReviewHistory.vue'
import { computed, onMounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import type { FormInstance, FormRules } from 'element-plus'
import { getMyRealname, submitRealname } from '@/api/realname'
import { listEnabledGrades, listClassesByGrade } from '@/api/grade'
import { listEnabledCampuses } from '@/api/campus'
import { useUserStore } from '@/stores/user'
import type { CampusVO, ClazzBriefVO, GradeVO, RealnameMeVO, RealnameStatusCode } from '@/types/api'
import { formatDateTime } from '@/utils/format'
import { limitOf } from '@/composables/useContentLimits'

/**
 * 实名认证（用户侧）。
 *
 * 读 `GET /api/realname/me` 展示我的实名状态：
 * - 未提交(0) / 已拒绝(3)：显示表单（真实姓名 + 年级 + 班级），提交 `POST /api/realname/submit`
 * - 待审核(1)：显示「审核中」
 * - 已通过(2)：显示通过信息
 * 豁免用户（站点所有者 / 管理岗）无需实名，仅提示。
 */
const route = useRoute()
const router = useRouter()
const userStore = useUserStore()

const loading = ref(false)
const me = ref<RealnameMeVO | null>(null)

// 校区（多校区改造 R5）：校区 → 年级 → 班级 三级联动
const campuses = ref<CampusVO[]>([])
const grades = ref<GradeVO[]>([])
const classes = ref<ClazzBriefVO[]>([])

const submitting = ref(false)
const formRef = ref<FormInstance>()

const form = reactive({
  realname: '',
  campusId: undefined as number | undefined,
  gradeId: undefined as number | undefined,
  clazzId: undefined as number | undefined,
  cultureClass: '',
})

const rules: FormRules = {
  realname: [{ required: true, message: '请填写真实姓名', trigger: 'blur' }],
  campusId: [{ required: true, message: '请选择校区', trigger: 'change' }],
  gradeId: [{ required: true, message: '请选择年级', trigger: 'change' }],
}

// 字数限制（阶段143）
const realnameMax = computed(() => limitOf('limit.realname.name'))

/** 状态：0 未提交 1 待审核 2 已通过 3 已拒绝 */
const reviewHistory = ref<InstanceType<typeof AccountReviewHistory>>()
const status = computed<RealnameStatusCode>(() => (me.value?.status ?? 0))
const isExempt = computed(() => me.value?.exempt === true)
const canEdit = computed(() => status.value === 0 || status.value === 3)

/** 选了年级后，只显示该年级的教学班 */
const filteredClasses = computed(() => {
  const gid = form.gradeId
  if (gid == null) return []
  return classes.value.filter((c) => c.gradeId === gid)
})

async function loadMe() {
  loading.value = true
  try {
    const data = await getMyRealname()
    me.value = data
    // 缓存进 user store（路由守卫豁免判定优先用它）
    userStore.setRealnameMe(data)
    if (data.status === 0 || data.status === 3) {
      form.realname = data.realname ?? ''
      form.gradeId = data.gradeId ?? undefined
      form.clazzId = data.clazzId ?? undefined
      form.cultureClass = data.cultureClass ?? ''
    }
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    loading.value = false
  }
}

async function loadCampuses() {
  try {
    campuses.value = await listEnabledCampuses()
  } catch {
    campuses.value = []
  }
}

/** 年级下拉：按已选校区过滤（多校区改造 R5） */
async function loadGrades() {
  try {
    grades.value = await listEnabledGrades(form.campusId)
  } catch {
    grades.value = []
  }
}

/** 换校区：清空年级 / 班级并重新加载年级 */
function onCampusChange() {
  form.gradeId = undefined
  form.clazzId = undefined
  classes.value = []
  void loadGrades()
}

/**
 * 班级下拉：读白名单接口 `/api/grades/{id}/classes`（后端已放行未实名用户），
 * 选年级后联动加载该年级下的教学班。
 */
async function loadClassesForGrade(gradeId: number | undefined) {
  if (gradeId == null) {
    classes.value = []
    return
  }
  try {
    classes.value = await listClassesByGrade(gradeId)
  } catch {
    classes.value = []
  }
}

function onGradeChange() {
  form.clazzId = undefined
  void loadClassesForGrade(form.gradeId)
}

async function handleSubmit() {
  if (!formRef.value) return
  try {
    await formRef.value.validate()
  } catch {
    return
  }
  if (form.gradeId == null) {
    ElMessage.warning('请选择年级')
    return
  }
  submitting.value = true
  try {
    const data = await submitRealname({
      realname: form.realname.trim(),
      campusId: form.campusId,
      gradeId: form.gradeId,
      clazzId: form.clazzId ?? null,
      cultureClass: form.cultureClass.trim(),
    })
    me.value = data
    userStore.setRealnameMe(data)
    ElMessage.success('已提交，请等待管理员审核')
    // 同步 userInfo 的 realnameStatus（否则守卫仍按旧状态拦截）
    await refreshUserStatus()
    // 若因实名门禁被弹来此页，提交后回原目标页
    const redirect = route.query.redirect as string | undefined
    if (redirect && redirect !== '/realname') {
      router.push(redirect)
    }
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    submitting.value = false
  }
}

async function refreshUserStatus() {
  // 提交/通过后同步 /auth/me 的 realnameStatus，供守卫使用
  try {
    await userStore.fetchMe()
  } catch {
    // 忽略：失败不影响当前页展示
  }
}

onMounted(async () => {
  await Promise.all([loadMe(), loadCampuses()])
  // 只有一个校区时自动选中（与单校区时代的体验一致）
  if (form.campusId == null && campuses.value.length === 1) {
    form.campusId = campuses.value[0].id
  }
  await loadGrades()
  // 回填年级时联动加载该年级的教学班
  await loadClassesForGrade(form.gradeId)
})
</script>

<template>
  <div class="realname-page" v-loading="loading">
    <div class="page-head">
      <div class="oj-eyebrow">account.verify</div>
      <h1 class="page-title">实名认证</h1>
      <el-button text type="primary" @click="reviewHistory?.open()">审核记录</el-button>
      <AccountReviewHistory ref="reviewHistory" kind="realname" />
      <p class="page-sub">完成实名后即可解锁完整的做题、讨论与私信功能。</p>
    </div>

    <!-- 豁免用户 -->
    <el-card v-if="isExempt" shadow="never" class="rn-card">
      <el-result icon="success" title="你无需实名认证" sub-title="你是站点所有者或管理岗成员，不受实名门禁限制。" />
    </el-card>

    <!-- 已通过 -->
    <el-card v-else-if="status === 2" shadow="never" class="rn-card">
      <el-result icon="success" title="实名认证已通过">
        <template #extra>
          <div class="passed-info">
            <div class="info-row"><span class="info-label">真实姓名</span><span class="info-value"><UserName :user-id="me?.userId" :name="me?.realname" fallback="-" plain /></span></div>
            <div class="info-row"><span class="info-label">年级</span><span class="info-value">{{ me?.gradeName || '-' }}</span></div>
            <div class="info-row"><span class="info-label">教学班（奥赛）</span><span class="info-value">{{ me?.clazzName || '未分班' }}</span></div>
            <div class="info-row"><span class="info-label">文化课班级</span><span class="info-value">{{ me?.cultureClass || '-' }}</span></div>
            <div class="info-row"><span class="info-label">通过时间</span><span class="info-value">{{ formatDateTime(me?.reviewAt) }}</span></div>
          </div>
        </template>
      </el-result>
    </el-card>

    <!-- 待审核 -->
    <el-card v-else-if="status === 1" shadow="never" class="rn-card">
      <el-result icon="info" title="审核中" :sub-title="`真实姓名：${me?.realname || '-'} · 年级：${me?.gradeName || '-'} · 教学班：${me?.clazzName || '未分班'}${me?.cultureClass ? ' · 文化课班级：' + me.cultureClass : ''}`">
        <template #extra>
          <p class="hint">提交时间：{{ formatDateTime(me?.submitAt) }}</p>
          <p class="hint">审核通过前仅可浏览题目、做题与查看公告，请耐心等待。</p>
        </template>
      </el-result>
    </el-card>

    <!-- 未提交 / 已拒绝：表单 -->
    <el-card v-else-if="canEdit" shadow="never" class="rn-card">
      <el-alert
        v-if="status === 3"
        type="error"
        :closable="false"
        show-icon
        class="reject-alert"
        title="上次提交被拒绝"
        :description="me?.rejectReason || '未填写拒绝理由，请修改后重新提交'"
      />

      <el-form
        ref="formRef"
        :model="form"
        :rules="rules"
        label-width="96px"
        class="rn-form"
        @submit.prevent
      >
        <el-form-item label="真实姓名" prop="realname">
          <el-input v-model="form.realname" placeholder="请输入真实姓名" :maxlength="realnameMax" show-word-limit />
        </el-form-item>
        <el-form-item label="校区" prop="campusId">
          <el-select
            v-model="form.campusId"
            placeholder="请选择校区"
            class="w-full"
            @change="onCampusChange"
          >
            <el-option v-for="c in campuses" :key="c.id" :label="c.name" :value="c.id" />
          </el-select>
          <div v-if="!campuses.length" class="field-hint">暂无可选校区，请联系管理员配置。</div>
        </el-form-item>
        <el-form-item label="年级" prop="gradeId">
          <el-select
            v-model="form.gradeId"
            placeholder="请选择年级"
            class="w-full"
            :disabled="form.campusId == null"
            @change="onGradeChange"
          >
            <el-option v-for="g in grades" :key="g.id" :label="g.name" :value="g.id" />
          </el-select>
          <div v-if="!grades.length" class="field-hint">暂无可选年级，请联系管理员配置年级字典。</div>
        </el-form-item>
        <el-form-item label="教学班（奥赛）">
          <el-select
            v-model="form.clazzId"
            placeholder="请选择班级（可选）"
            class="w-full"
            clearable
            :disabled="form.gradeId == null || !filteredClasses.length"
          >
            <el-option v-for="c in filteredClasses" :key="c.id" :label="c.name" :value="c.id" />
          </el-select>
          <div v-if="form.gradeId != null && !filteredClasses.length" class="field-hint">
            该年级下暂无可选班级
          </div>
        </el-form-item>
        <el-form-item label="文化课班级">
          <el-input v-model="form.cultureClass" placeholder="选填，如 高一3班" maxlength="32" show-word-limit />
        </el-form-item>
        <el-form-item>
          <el-button type="primary" :loading="submitting" @click="handleSubmit">
            {{ status === 3 ? '重新提交' : '提交认证' }}
          </el-button>
        </el-form-item>
      </el-form>
    </el-card>
  </div>
</template>

<style scoped>
.realname-page {
  max-width: 640px;
  margin: 0 auto;
}

.page-head {
  margin-bottom: 20px;
}

.page-title {
  margin: 4px 0 0;
  font-family: var(--oj-font-serif);
  font-size: 26px;
  color: var(--oj-text);
}

.page-sub {
  margin: 8px 0 0;
  font-size: 14px;
  color: var(--oj-text-muted);
}

.rn-card {
  border: 1px solid var(--oj-border);
  border-radius: 3px;
  background-color: var(--oj-card-bg);
}

.reject-alert {
  margin-bottom: 18px;
}

.rn-form {
  max-width: 460px;
}

.w-full {
  width: 100%;
}

.field-hint {
  margin-top: 4px;
  font-size: 12px;
  line-height: 1.5;
  color: var(--oj-text-muted);
}

.passed-info {
  display: flex;
  flex-direction: column;
  gap: 8px;
  text-align: left;
  max-width: 360px;
  margin: 0 auto;
}

.info-row {
  display: flex;
  justify-content: space-between;
  font-size: 14px;
}

.info-label {
  color: var(--oj-text-muted);
}

.info-value {
  color: var(--oj-text);
  font-weight: 600;
}

.hint {
  margin: 4px 0;
  font-size: 13px;
  color: var(--oj-text-muted);
}
</style>
