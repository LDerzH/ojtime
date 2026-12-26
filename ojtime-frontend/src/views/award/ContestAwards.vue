<script setup lang="ts">
import UserName from '@/components/UserName.vue'
import { moderationReasons } from '@/constants/moderationReasons'
import { moderationPrompt } from '@/utils/moderationPrompt'
import { computed, reactive, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  awardStatuses, competitions, correctAward, downloadAwardProof, getAwardQueue, getMyAwards,
  reviewAward, setAwardDisplayed, setAwardScoreDisplayed,
  getOierAwardRecords, submitOierAwards,
  getEditableCampusOierSchools, updateCampusOierSchools,
  type CampusOierSchoolsItem, type OierAwardRecord, type OierSyncStatus,
  type AwardApplication, type AwardStatus,
} from '@/api/contestAwards'
import { useUserStore } from '@/stores/user'

const props = defineProps<{ reviewing?: boolean }>()
const user = useUserStore()
const year = new Date().getFullYear()
const form = reactive({ competition: '', year, score: '', certificateNumber: '', prize: '', proofUrl: '' })
const rows = ref<AwardApplication[]>([])
const status = ref<AwardStatus>('pending')
const page = ref(1)
const hasMore = ref(false)
const loading = ref(false)
const saving = ref(false)
const correctionOpen = ref(false)
const correction = ref<AwardApplication>()
const failed = ref(false)
const syncStatus = ref<OierSyncStatus>()
const campusSchoolsList = ref<CampusOierSchoolsItem[]>([])
const schoolsDialogOpen = ref(false)
const schoolsSaving = ref(false)
const selectedCampusId = ref<number>()
const schoolsDraft = ref('')

async function loadCampusSchools() {
  if (!props.reviewing) return
  try {
    campusSchoolsList.value = await getEditableCampusOierSchools()
  } catch {
    campusSchoolsList.value = []
  }
}

function openSchoolsDialog() {
  const list = campusSchoolsList.value
  if (!list.length) return
  const current = list.find(item => item.campusId === selectedCampusId.value) ?? list[0]
  selectedCampusId.value = current.campusId
  schoolsDraft.value = current.oierSchools
  schoolsDialogOpen.value = true
}

function onSelectSchoolsCampus(id: number) {
  selectedCampusId.value = id
  const found = campusSchoolsList.value.find(item => item.campusId === id)
  schoolsDraft.value = found?.oierSchools ?? ''
}

async function saveCampusSchools() {
  if (selectedCampusId.value == null || schoolsSaving.value) return
  schoolsSaving.value = true
  try {
    const updated = await updateCampusOierSchools(selectedCampusId.value, schoolsDraft.value)
    const idx = campusSchoolsList.value.findIndex(item => item.campusId === updated.campusId)
    if (idx >= 0) campusSchoolsList.value[idx] = updated
    else campusSchoolsList.value.push(updated)
    schoolsDraft.value = updated.oierSchools
    schoolsDialogOpen.value = false
    ElMessage.success('已保存匹配校名，正在后台刷新 OIerDb 获奖数据')
  } catch {
    // 请求拦截器负责显示错误。
  } finally {
    schoolsSaving.value = false
  }
}
const syncLabel = computed(() => {
  const value = syncStatus.value
  if (!value) return ''
  const format = (time: string) => new Date(time).toLocaleString('zh-CN', { hour12: false })
  const last = value.lastSuccessAt ? `上次同步成功于 ${format(value.lastSuccessAt)}` : '本次启动后尚未同步成功'
  return value.failureSince ? `自 ${format(value.failureSince)} 起同步失败。 ${last}。` : `OIerDb · ${last}`
})
const lookupRecords = ref<OierAwardRecord[]>([])
const checkedRecords = ref<number[]>([])
const lookupBusy = ref(false)
const lookupFailed = ref(false)
const submittingLookup = ref(false)
let lookupVersion = 0

async function loadLookup() {
  const version = ++lookupVersion
  lookupBusy.value = true
  lookupFailed.value = false
  lookupRecords.value = []
  checkedRecords.value = []
  try {
    const records = await getOierAwardRecords()
    if (version === lookupVersion) lookupRecords.value = records
  } catch {
    if (version === lookupVersion) lookupFailed.value = true
  } finally {
    if (version === lookupVersion) lookupBusy.value = false
  }
}

function existingApplication(record: OierAwardRecord) {
  return rows.value.find(row => (row.status === 'pending' || row.status === 'approved')
    && row.competition === record.competition && row.year === record.year
    && row.score === record.score && row.prize === record.prize)
}

async function submitLookup() {
  if (!checkedRecords.value.length || submittingLookup.value) return
  const ids = [...checkedRecords.value]
  submittingLookup.value = true
  try {
    await ElMessageBox.confirm(`请核对学校、成绩和奖次，确认这 ${ids.length} 条记录属于你本人。`, '提交奖项认证')
    const count = await submitOierAwards(ids)
    checkedRecords.value = []
    await load()
    ElMessage.success(count ? `已提交 ${count} 条申请，等待审核` : '所选奖项已有待审核或已通过的申请')
  } catch {
    // 请求拦截器负责显示错误。
  } finally {
    submittingLookup.value = false
  }
}

watch(() => !props.reviewing && user.realnameStatus === 2, (enabled) => {
  if (enabled) void loadLookup()
  else {
    lookupVersion++
    lookupRecords.value = []
    checkedRecords.value = []
  }
}, { immediate: true })

let loadVersion = 0

async function load(nextPage = 1) {
  const version = ++loadVersion
  loading.value = true
  failed.value = false
  try {
    if (props.reviewing) {
      const result = await getAwardQueue(status.value, nextPage)
      if (version !== loadVersion) return
      syncStatus.value = result.syncStatus
      rows.value = result.items
      hasMore.value = result.hasMore
      page.value = nextPage
    } else {
      const items = await getMyAwards()
      if (version === loadVersion) rows.value = items
    }
  } catch {
    if (version === loadVersion) failed.value = true
  } finally {
    if (version === loadVersion) loading.value = false
  }
}

function openCorrection(award: AwardApplication) {
  correction.value = award
  Object.assign(form, {
    competition: award.competition,
    year: award.year,
    score: award.score == null ? '' : String(award.score),
    certificateNumber: award.certificateNumber ?? '',
    prize: award.prize,
    proofUrl: award.proofUrl ?? '',
  })
  correctionOpen.value = true
}

async function saveCorrection() {
  const award = correction.value
  if (!award || saving.value) return
  if (!form.competition || !form.year || !form.score.trim() || !form.certificateNumber.trim() || !form.prize.trim()) {
    ElMessage.warning('请填写赛事、年份、成绩分数、奖项和证书编号')
    return
  }
  if (!award.proofKind && !form.proofUrl.trim()) {
    ElMessage.warning('请保留至少一项证明材料')
    return
  }
  saving.value = true
  try {
    const fields = new URLSearchParams()
    for (const [key, value] of Object.entries(form)) fields.set(key, String(value).trim())
    await correctAward(award.id, fields)
    correctionOpen.value = false
    ElMessage.success('已保存更正，仍待审核')
    await load(page.value)
  } catch {
    // 请求拦截器负责显示错误。
  } finally {
    saving.value = false
  }
}

async function decide(award: AwardApplication, decision: Exclude<AwardStatus, 'pending'>) {
  saving.value = true
  try {
    const label = { approved: '通过', rejected: '驳回', revoked: '撤销' }[decision]
    let reason: string | undefined
    if (decision === 'approved') {
      await ElMessageBox.confirm(`确认 ${award.applicantName} 的 ${award.competition} ${award.prize} 与证明材料一致？`, '通过认证')
    } else {
      reason = await moderationPrompt(`${label}认证`, '申请人将看到此原因。',
        decision === 'revoked' ? moderationReasons.awardRevoke : moderationReasons.awardReject,
        { maxLength: 500 })
    }
    await reviewAward(award.id, decision, reason)
    ElMessage.success(`已${label}认证`)
    await load(page.value)
    if (!rows.value.length && page.value > 1) await load(page.value - 1)
  } catch {
    // 取消对话框无需提示，请求错误由拦截器处理。
  } finally {
    saving.value = false
  }
}

async function toggleDisplay(award: AwardApplication) {
  saving.value = true
  try {
    await setAwardDisplayed(award.id, !award.displayed)
    await load()
  } catch {
    // 请求拦截器负责显示错误。
  } finally {
    saving.value = false
  }
}

async function toggleScore(award: AwardApplication, displayed: boolean) {
  saving.value = true
  try {
    await setAwardScoreDisplayed(award.id, displayed)
    award.scoreDisplayed = displayed
    ElMessage.success(displayed ? '主页将显示分数' : '主页分数已隐藏')
  } catch {
    // 请求拦截器负责显示错误。
  } finally {
    saving.value = false
  }
}

function download(award: AwardApplication) {
  void downloadAwardProof(award, !!props.reviewing).catch(() => ElMessage.error('证书下载失败'))
}

watch(() => props.reviewing, (isReviewing) => {
  rows.value = []
  void load()
  if (isReviewing) void loadCampusSchools()
  else campusSchoolsList.value = []
}, { immediate: true })
</script>

<template>
  <div class="award-page">
    <header class="award-row award-page-heading">
      <h1>{{ reviewing ? '竞赛奖项审核' : '竞赛奖项认证' }}</h1>
      <el-button v-if="reviewing && campusSchoolsList.length" plain @click="openSchoolsDialog">配置匹配校名</el-button>
    </header>
    <el-alert v-if="reviewing && syncLabel" :title="syncLabel"
      :type="syncStatus?.failureSince ? 'warning' : 'info'" :closable="false" show-icon />
    <el-alert
      v-if="!reviewing && user.realnameStatus !== 2"
      type="info"
      :closable="false"
      title="提交前请先完成实名认证"
    >
      <router-link to="/realname">前往实名认证</router-link>
    </el-alert>

    <el-card v-if="!reviewing && user.realnameStatus === 2" v-loading="lookupBusy" shadow="never">
      <template #header>
        <div class="award-row">
          <strong>按实名查询到的获奖记录</strong>
          <a href="https://github.com/OIerDb-ng/OIerDb/blob/master/data/raw.txt" target="_blank" rel="noopener noreferrer">数据来源 · OIerDb 原项目</a>
        </div>
      </template>
      <el-alert v-if="lookupFailed" type="warning" title="查询暂时不可用" :closable="false">
        <el-button text :disabled="lookupBusy" @click="loadLookup()">重试</el-button>
      </el-alert>
      <template v-else>
        <el-checkbox-group v-if="lookupRecords.length" v-model="checkedRecords" :max="40" :disabled="submittingLookup">
          <div v-for="record in lookupRecords" :key="record.id" class="lookup-record">
            <el-checkbox :value="record.id" :disabled="!record.competition || record.score == null || !!existingApplication(record)">
              {{ record.contestName }} · <template v-if="record.score != null">{{ record.score }} 分 · </template>{{ record.prize }}
            </el-checkbox>
            <small v-if="record.school">{{ [record.school, record.grade].filter(Boolean).join(' · ') }}</small>
            <small v-if="existingApplication(record)">{{ awardStatuses[existingApplication(record)!.status] }}</small>
            <small v-else-if="!record.competition || record.score == null">暂不支持认证</small>
          </div>
        </el-checkbox-group>
        <p v-else-if="!lookupBusy" class="award-hint">
          选手数据库暂未查到获奖记录。
        </p>
        <el-button v-if="lookupRecords.length" type="primary" :loading="submittingLookup"
          :disabled="!checkedRecords.length" @click="submitLookup">提交所选奖项（{{ checkedRecords.length }}）</el-button>
      </template>
    </el-card>

    <el-dialog
      v-if="reviewing"
      v-model="correctionOpen"
      title="更正奖项申请"
      @closed="correction = undefined"
      width="min(560px, calc(100vw - 24px))"
      :close-on-click-modal="false"
      :close-on-press-escape="!saving"
      :show-close="!saving"
    >
      <el-form label-position="top" @submit.prevent="saveCorrection">
        <div class="award-fields">
          <el-form-item label="赛事" required>
            <el-select v-model="form.competition" placeholder="选择赛事">
              <el-option v-for="item in competitions" :key="item" :label="item" :value="item" />
            </el-select>
          </el-form-item>
          <el-form-item label="获奖年份" required>
            <el-input-number v-model="form.year" :min="1984" :max="year" :precision="0" />
          </el-form-item>
          <el-form-item label="成绩分数" required>
            <el-input v-model="form.score" inputmode="decimal" maxlength="12" placeholder="按证书或公示填写" />
          </el-form-item>
          <el-form-item label="奖项" required>
            <el-input v-model="form.prize" maxlength="80" placeholder="如一等奖、金牌" />
          </el-form-item>
        </div>
        <el-form-item label="证书编号" required>
          <el-input v-model="form.certificateNumber" maxlength="80" placeholder="按证书填写" />
        </el-form-item>
        <el-form-item label="官方公示链接">
          <el-input v-model="form.proofUrl" maxlength="1500" placeholder="https://" />
        </el-form-item>
        <p class="award-hint">请按证明材料更正。保存后仍需审核，原证书附件会保留。</p>
        <div class="award-actions dialog-actions">
          <el-button :disabled="saving" @click="correctionOpen = false">取消</el-button>
          <el-button type="primary" native-type="submit" :loading="saving">保存更正</el-button>
        </div>
      </el-form>
    </el-dialog>

    <el-dialog
      v-if="reviewing"
      v-model="schoolsDialogOpen"
      title="配置 OIerDb 匹配校名"
      width="min(520px, calc(100vw - 24px))"
      :close-on-click-modal="false"
      :close-on-press-escape="!schoolsSaving"
      :show-close="!schoolsSaving"
    >
      <el-form label-position="top" @submit.prevent="saveCampusSchools">
        <el-form-item label="所属校区">
          <el-select v-if="campusSchoolsList.length > 1" :model-value="selectedCampusId"
            style="width: 100%" :disabled="schoolsSaving" @change="onSelectSchoolsCampus">
            <el-option v-for="item in campusSchoolsList" :key="item.campusId"
              :label="item.campusName" :value="item.campusId" />
          </el-select>
          <span v-else>{{ campusSchoolsList[0]?.campusName }}</span>
        </el-form-item>
        <el-form-item label="匹配校名">
          <el-input v-model="schoolsDraft" type="textarea" :rows="5" maxlength="2000"
            placeholder="每行填写一个 OIerDb 中的学校全称（也支持逗号或分号分隔）" />
        </el-form-item>
        <p class="award-hint">保存后自动触发 OIerDb 获奖数据刷新。</p>
        <div class="award-actions dialog-actions">
          <el-button :disabled="schoolsSaving" @click="schoolsDialogOpen = false">取消</el-button>
          <el-button type="primary" native-type="submit" :loading="schoolsSaving">保存</el-button>
        </div>
      </el-form>
    </el-dialog>

    <el-card v-loading="loading" shadow="never">
      <template #header>
        <div class="award-row">
          <span>{{ reviewing ? '奖项申请' : '我的申请' }}</span>
          <el-select v-if="reviewing" v-model="status" style="width: 130px" :disabled="loading || saving" @change="load()">
            <el-option v-for="(label, key) in awardStatuses" :key="key" :label="label" :value="key" />
          </el-select>
        </div>
      </template>
      <el-alert v-if="failed" type="error" title="申请列表加载失败" :closable="false">
        <el-button text @click="load(page)">重试</el-button>
      </el-alert>
      <el-empty v-else-if="!loading && !rows.length" :description="reviewing ? '该状态下暂无申请' : '你还没有提交过奖项申请'" :image-size="72" />
      <article v-for="award in rows" v-else :key="award.id" class="award-entry">
        <div class="award-row">
          <strong>{{ award.year }} {{ award.competition }}<template v-if="award.score != null"> · {{ award.score }} 分</template> · {{ award.prize }}</strong>
          <el-tag :type="award.status === 'approved' ? 'success' : award.status === 'pending' ? 'warning' : 'info'">
            {{ awardStatuses[award.status] }}
          </el-tag>
        </div>
        <p v-if="reviewing">实名 <UserName :user-id="award.userId" :name="award.applicantName" plain /> · 用户编号 {{ award.userId }}</p>
        <p v-if="award.certificateNumber">证书编号：{{ award.certificateNumber }}</p>
        <p v-if="award.reviewReason">审核原因：{{ award.reviewReason }}</p>
        <div class="award-actions">
          <el-button v-if="award.proofKind" text type="primary" @click="download(award)">下载证书</el-button>
          <template v-if="reviewing && award.status === 'pending'">
            <el-button :disabled="saving || award.userId === user.userInfo?.id" @click="openCorrection(award)">修改信息</el-button>
            <el-button type="success" plain :disabled="saving || award.userId === user.userInfo?.id" @click="decide(award, 'approved')">通过</el-button>
            <el-button type="danger" plain :disabled="saving || award.userId === user.userInfo?.id" @click="decide(award, 'rejected')">驳回</el-button>
          </template>
          <el-button v-if="reviewing && award.status === 'approved'" type="warning" plain :disabled="saving || award.userId === user.userInfo?.id" @click="decide(award, 'revoked')">撤销认证</el-button>
          <el-switch v-if="!reviewing && award.status === 'approved' && award.score != null"
            :model-value="award.scoreDisplayed" :disabled="saving"
            active-text="主页显示分数" aria-label="主页显示分数"
            @change="toggleScore(award, $event === true)" />
          <el-button v-if="!reviewing && award.status === 'approved'" plain :disabled="saving" @click="toggleDisplay(award)">
            {{ award.displayed ? '从主页隐藏' : '在主页展示' }}
          </el-button>
        </div>
      </article>
      <div v-if="reviewing && (page > 1 || hasMore)" class="award-actions pagination">
        <el-button :disabled="loading || saving || page === 1" @click="load(page - 1)">上一页</el-button>
        <span>第 {{ page }} 页</span>
        <el-button :disabled="loading || saving || !hasMore" @click="load(page + 1)">下一页</el-button>
      </div>
    </el-card>
  </div>
</template>

<style scoped>
.lookup-record { display: flex; flex-wrap: wrap; align-items: center; gap: 0 12px; padding: 6px 0; }
.lookup-record :deep(.el-checkbox) { height: auto; margin: 0; white-space: normal; }
.lookup-record small { color: var(--el-text-color-secondary); }
.lookup-record:last-child { margin-bottom: 12px; }
.award-page { display: grid; gap: 16px; }
.award-page-heading { min-width: 0; }
.award-page h1 { margin: 0; font-size: 23px; }
.award-fields { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 0 16px; }
.award-hint { color: var(--el-text-color-secondary); font-size: 13px; }
.award-row, .award-actions { display: flex; align-items: center; flex-wrap: wrap; gap: 8px; }
.award-row { justify-content: space-between; }
.award-actions :deep(.el-button) { margin-left: 0; }
.dialog-actions { justify-content: flex-end; margin-top: 16px; }
.award-entry { padding: 12px 0; overflow-wrap: anywhere; }
.award-entry + .award-entry { border-top: 1px solid var(--el-border-color-lighter); }
.award-entry p { margin: 8px 0; }
.award-entry .award-actions { margin-top: 8px; }
.pagination { margin-top: 12px; }
@media (max-width: 560px) {
  .award-fields { grid-template-columns: 1fr; }
}
</style>
