<script setup lang="ts">
import { ref } from 'vue'
import { ElMessage } from 'element-plus'
import { copyTeachPlan } from '@/api/teachPlan'
import type { TeachPlanVO } from '@/types/api'

/**
 * 教学计划复制弹窗（157 Slice3）：从已有计划复制出一份新计划（含全部阶段）。
 * 可指定新标题 / 学期 / 范围（默认 teacher 个人）。
 */
const emit = defineEmits<{ (e: 'success', plan: TeachPlanVO): void }>()

const visible = ref(false)
const loading = ref(false)
const source = ref<TeachPlanVO | null>(null)
const title = ref('')
const term = ref('')
const scope = ref<'site' | 'teacher'>('teacher')

function open(plan: TeachPlanVO) {
  source.value = plan
  title.value = `${plan.title}（副本）`
  term.value = plan.term || ''
  scope.value = 'teacher'
  visible.value = true
}

async function submit() {
  if (!source.value) return
  if (!title.value.trim()) {
    ElMessage.warning('标题不能为空')
    return
  }
  loading.value = true
  try {
    const np = await copyTeachPlan(source.value.id, {
      title: title.value.trim(),
      term: term.value || null,
      scope: scope.value,
    })
    ElMessage.success('已复制')
    visible.value = false
    emit('success', np)
  } catch {
    // 拦截器已提示
  } finally {
    loading.value = false
  }
}

defineExpose({ open })
</script>

<template>
  <el-dialog v-model="visible" title="复制教学计划" width="520px" destroy-on-close>
    <el-form label-width="90px">
      <el-form-item label="源计划">
        <span>{{ source?.title }}</span>
        <el-tag size="small" effect="plain" class="ml">{{ source?.stageCount }} 阶段</el-tag>
      </el-form-item>
      <el-form-item label="新标题">
        <el-input v-model="title" maxlength="200" />
      </el-form-item>
      <el-form-item label="学期">
        <el-input v-model="term" placeholder="如：2026-秋（留空沿用源）" maxlength="32" />
      </el-form-item>
      <el-form-item label="共享范围">
        <el-radio-group v-model="scope">
          <el-radio-button value="teacher">仅个人</el-radio-button>
          <el-radio-button value="site">站点共享</el-radio-button>
        </el-radio-group>
      </el-form-item>
      <el-form-item>
        <span class="muted">复制的是一份独立新计划，包含全部阶段；修改副本不影响源计划。</span>
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="visible = false">取消</el-button>
      <el-button type="primary" :loading="loading" @click="submit">复制</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.muted {
  color: var(--oj-text-muted);
  font-size: 12px;
}
.ml {
  margin-left: 8px;
}
</style>
