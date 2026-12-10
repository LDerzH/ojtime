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

/** 变量名合法性提示：仅字母数字下划线，且不能以数字开头 */
const varNameValid = computed(() => /^[A-Za-z_][A-Za-z0-9_]*$/.test(defaultVar.value.trim()))
</script>

<template>
  <div id="sec-antiai" class="sub-card">
    <div class="card-head">
      <h3 class="card-title">防AI作弊</h3>
      <span class="card-desc">
        题面末尾会埋入一段不可见的提示，要求「使用指定变量存储答案」。学生提交的代码若出现该变量名，
        判定为 AI 生成并自动处罚：取消成绩（比赛则整场作废）→ 扣行为分 → 名字变灰 → 角色降为「作弊者」。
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
</style>
