<script setup lang="ts">
import { ref, watch } from 'vue'
import { CircleCheck, Right, Trophy } from '@element-plus/icons-vue'
import { displayAwardDivision, getPublicAwards, type PublicAward } from '@/api/contestAwards'

const props = defineProps<{ userId: number; isSelf: boolean }>()
const awards = ref<PublicAward[]>([])
const loading = ref(false)
const failed = ref(false)

watch(() => props.userId, async (userId, _, onCleanup) => {
  let current = true
  onCleanup(() => { current = false })
  awards.value = []
  loading.value = true
  failed.value = false
  try {
    const result = await getPublicAwards(userId)
    if (current) awards.value = result
  } catch {
    if (current) failed.value = true
  } finally {
    if (current) loading.value = false
  }
}, { immediate: true })
</script>

<template>
  <el-card v-if="isSelf || awards.length" v-loading="loading" class="award-showcase" shadow="never">
    <template #header>
      <div class="heading">
        <h2>竞赛奖项</h2>
        <router-link v-if="isSelf" class="manage" to="/contest-awards">
          管理奖项认证 <el-icon aria-hidden="true"><Right /></el-icon>
        </router-link>
      </div>
    </template>
    <ul v-if="awards.length" class="awards">
      <li v-for="award in awards" :key="award.id" class="award">
        <div class="emblem" aria-hidden="true"><el-icon><Trophy /></el-icon></div>
        <div class="award-content">
          <h3>{{ award.prize }}</h3>
          <span class="competition">{{ award.competition }}</span>
          <p class="metadata">
            <span>{{ award.year }} 年</span>
            <span v-if="displayAwardDivision(award.division)">{{ displayAwardDivision(award.division) }}</span>
          </p>
        </div>
        <span class="verified"><el-icon aria-hidden="true"><CircleCheck /></el-icon>已认证</span>
      </li>
    </ul>
    <p v-else-if="!loading" class="empty">{{ failed ? '奖项暂时无法加载' : '暂无展示的奖项' }}</p>
  </el-card>
</template>

<style scoped>
.heading {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 8px 16px;
}
.heading h2 { margin: 0; font-size: 1rem; }
.manage {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  color: var(--el-color-primary);
  font-size: .875rem;
}
.manage:hover { text-decoration: underline; }
.awards {
  display: grid;
  grid-template-columns: 1fr;
  gap: 12px;
  margin: 0;
  padding: 0;
  list-style: none;
}
.award {
  display: grid;
  grid-template-columns: auto minmax(0, 1fr) auto;
  align-items: center;
  gap: 8px 10px;
  padding: 8px 10px;
  border: 1px solid var(--el-border-color-light);
  border-radius: 12px;
  background: linear-gradient(130deg, var(--el-color-warning-light-9), var(--el-bg-color) 60%);
}
.emblem {
  display: grid;
  place-items: center;
  width: 32px;
  height: 32px;
  border: 1px solid var(--el-color-warning-light-5);
  border-radius: 12px;
  color: var(--el-color-warning-dark-2);
  background: var(--el-color-warning-light-8);
  font-size: 17px;
}
.award-content {
  display: flex;
  flex-wrap: wrap;
  align-items: baseline;
  gap: 2px 10px;
  overflow-wrap: anywhere;
}
.competition, .metadata, .empty {
  margin: 0;
  color: var(--el-text-color-secondary);
  font-size: .8125rem;
}
.award h3 {
  margin: 0;
  color: var(--el-text-color-primary);
  font-size: .9375rem;
  line-height: 1.35;
}
.metadata { display: flex; flex-wrap: wrap; gap: 2px 12px; }
.verified {
  white-space: nowrap;
  display: inline-flex;
  gap: 4px;
  align-items: center;
  padding: 3px 7px;
  border-radius: 6px;
  color: var(--el-color-success-dark-2);
  background: var(--el-color-success-light-9);
  font-size: .75rem;
}
</style>
