<script setup lang="ts">
import { computed } from 'vue'

/**
 * 系统设置 —— 防AI作弊分区（antiai.*）。
 *
 * 纯展示子组件：参数由父组件通过 v-model 持有并随「保存设置」统一提交。
 *
 * 配置项：
 * - antiai.enabled          总开关
 * - antiai.defaultVar       全局默认蜜罐变量名（题目未单独设置时使用）
 * - antiai.behaviorPenalty  每次命中扣除的行为分
 * - antiai.punishEnabled    命中后是否自动执行处罚
 */
const enabled = defineModel<boolean>('enabled', { required: true })
const defaultVar = defineModel<string>('defaultVar', { required: true })
const behaviorPenalty = defineModel<number>('behaviorPenalty', { required: true })
const punishEnabled = defineModel<boolean>('punishEnabled', { required: true })

// ---- 命中自动升级阶梯（antiai.escalation.*）----
const escalationEnabled = defineModel<boolean>('escalationEnabled', { required: true })
const escShortDays = defineModel<number>('escShortDays', { required: true })
const escL2 = defineModel<number>('escL2', { required: true })
const escL3 = defineModel<number>('escL3', { required: true })
const escL4 = defineModel<number>('escL4', { required: true })
const escDaysL2 = defineModel<number>('escDaysL2', { required: true })
const escDaysL3 = defineModel<number>('escDaysL3', { required: true })
const escCoalesce = defineModel<number>('escCoalesce', { required: true })
const askTeacher = defineModel<boolean>('askTeacher', { required: true })
const broadcastExpireDays = defineModel<number>('broadcastExpireDays', { required: true })

/** 变量名合法性提示：仅字母数字下划线，且不能以数字开头 */
const varNameValid = computed(() => /^[A-Za-z_][A-Za-z0-9_]*$/.test(defaultVar.value.trim()))
</script>

<template>
  <div id="sec-antiai" class="sub-card">
    <div class="card-head">
      <h3 class="card-title">防AI作弊</h3>
      <span class="card-desc">
        学生提交命中检测规则时会收到强制提醒，并被标记为作弊者一周。教师和管理员豁免自动检测及手动标记。
      </span>
    </div>

    <el-form-item label="启用防AI检测">
      <el-switch v-model="enabled" />
      <span class="hint">关闭后，所有检测逻辑跳过，不再埋蜜罐也不再判罚</span>
    </el-form-item>

    <el-form-item label="默认蜜罐变量名">
      <el-input
        v-model="defaultVar"
        placeholder="answer_buffer"
        clearable
        style="max-width: 320px"
      />
      <span class="hint">
        题目未单独设置时使用此变量名。建议选看起来像正常业务变量的名字（如 answer_buffer），
        AI 更容易照做，也不容易让学生起疑
      </span>
      <div v-if="!varNameValid" class="warn">
        ⚠ 变量名不合法：只能包含字母、数字、下划线，且不能以数字开头
      </div>
    </el-form-item>

    <el-form-item label="每次扣行为分">
      <el-input-number v-model="behaviorPenalty" :min="0" :max="200" :step="5" />
      <span class="hint">命中一次扣除的行为分（最低扣到 0，不为负）</span>
    </el-form-item>

    <el-form-item label="自动执行处罚">
      <el-switch v-model="punishEnabled" />
      <span class="hint">
        开启：命中即自动取消成绩、扣分、标灰、降角色。<br />
        关闭：只记录违规（可在「AI作弊记录」查看），由老师人工处理
      </span>
    </el-form-item>

    <el-form-item label="命中自动升级">
      <el-switch v-model="escalationEnabled" />
      <span class="hint">
        开启后按窗口内有效命中次数升级：L1 灰名7天（原行为）· L2 灰名14天+通知班主任 ·
        L3 灰名30天+（先问班主任再全班通报）· L4 转人工（取消本场提交+通知站长）
      </span>
    </el-form-item>

    <template v-if="escalationEnabled">
      <el-form-item label="窗口与阈值">
        <div class="ladder-grid">
          <label>短窗口（天）<el-input-number v-model="escShortDays" :min="1" :max="90" size="small" /></label>
          <label>L2 阈值<el-input-number v-model="escL2" :min="2" :max="100" size="small" /></label>
          <label>L3 阈值<el-input-number v-model="escL3" :min="2" :max="100" size="small" /></label>
          <label>L4 阈值<el-input-number v-model="escL4" :min="2" :max="100" size="small" /></label>
          <label>同题连击合并（分钟）<el-input-number v-model="escCoalesce" :min="0" :max="1440" size="small" /></label>
        </div>
        <span class="hint">
          短窗口内有效命中数达到阈值即升对应级别；同一题 N 分钟内的连续命中只计 1 次（0 = 不合并）
        </span>
      </el-form-item>

      <el-form-item label="灰名天数">
        <div class="ladder-grid">
          <label>L2（天）<el-input-number v-model="escDaysL2" :min="1" :max="365" size="small" /></label>
          <label>L3/L4（天）<el-input-number v-model="escDaysL3" :min="1" :max="365" size="small" /></label>
        </div>
        <span class="hint">L1 固定 7 天（原行为）</span>
      </el-form-item>

      <el-form-item label="全班通报先问班主任">
        <el-switch v-model="askTeacher" />
        <span class="hint">
          开启：L3 不直接通报，发待确认给班主任（在「AI 通报确认」页），由老师决定是否通报 / 是否点名。<br />
          关闭：回到旧行为（自动匿名通报，不点名）
        </span>
      </el-form-item>

      <el-form-item label="待确认有效期">
        <el-input-number v-model="broadcastExpireDays" :min="1" :max="60" />
        <span class="hint">超过此天数班主任未处理，则自动作废（不通报）</span>
      </el-form-item>
    </template>
  </div>
</template>

<style scoped>
.sub-card {
  margin-bottom: 8px;
  scroll-margin-top: 20px;
}
.card-head {
  margin-bottom: 16px;
}
.card-title {
  margin: 0 0 6px;
  font-size: 15px;
  font-weight: 600;
}
.card-desc {
  display: block;
  font-size: 12px;
  line-height: 1.6;
  color: var(--oj-text-muted);
}
.hint {
  margin-left: 10px;
  font-size: 12px;
  color: var(--oj-text-muted);
  line-height: 1.6;
}
.warn {
  margin-top: 4px;
  font-size: 12px;
  color: var(--oj-danger);
}
.ladder-grid {
  display: flex;
  flex-wrap: wrap;
  gap: 10px 18px;
  font-size: 12px;
  color: var(--oj-text-muted);
}
.ladder-grid label {
  display: inline-flex;
  align-items: center;
  gap: 6px;
}
</style>
