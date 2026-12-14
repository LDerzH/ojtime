<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { getPublicAwards, type PublicAward } from '@/api/contestAwards'

const props = defineProps<{ userId: number; isSelf: boolean }>()
const awards = ref<PublicAward[]>([])

onMounted(async () => {
  try {
    awards.value = await getPublicAwards(props.userId)
  } catch {
    // 主页其他内容仍可使用。
  }
})
</script>

<template>
  <el-card v-if="isSelf || awards.length" shadow="never">
    <template #header>
      <div class="heading">
        <strong>竞赛奖项</strong>
        <router-link v-if="isSelf" to="/contest-awards">管理奖项认证</router-link>
      </div>
    </template>
    <ul v-if="awards.length">
      <li v-for="award in awards" :key="award.id">
        {{ award.year }} {{ award.competition }} · {{ award.division }} · {{ award.prize }}
        <el-tag size="small" type="success">已认证</el-tag>
      </li>
    </ul>
    <p v-else>暂无展示的奖项</p>
  </el-card>
</template>

<style scoped>
.heading { display: flex; justify-content: space-between; gap: 12px; }
ul { margin: 0; padding: 0; list-style: none; }
li { padding: 4px 0; overflow-wrap: anywhere; }
p { margin: 0; color: var(--el-text-color-secondary); }
</style>
