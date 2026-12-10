<script setup lang="ts">
/**
 * 「当前用户在某题的提交状态」展示：AC → 绿色标签；有分未 AC → 最高分数字；无提交 → 「—」。
 *
 * 仅用于已登录场景（后端已按当前登录用户下发 myStatus，未登录为 null）。
 *
 * 可选传入 problemId：传入后整块可点击，点击跳转到「我的提交」并按本题筛选。
 * 跳转带 uid=<本人>（对齐 /records 列表的 URL 短名），确保只看自己的记录
 * （即使教师/管理员也不会变成全站记录）。
 * 可选传 ppid/ptitle（题号/题名）：一并放进 URL，供提交记录页顶部提示显示题名。
 * 用真 <a>（RLink）：支持右键/中键新标签打开，且点击区域更大、不依赖事件冒泡。
 */
import RLink from '@/components/RLink.vue'
import { useUserStore } from '@/stores/user'

const props = defineProps<{
  status?: string | null
  /** 题目内部 id；传入后可点击跳转 /records?uid=<me>&pid= */
  problemId?: number | null
  /** 题号（展示用，如 CCF0192），可选；传入后提交记录页可显示题名 */
  ppid?: string | null
  /** 题目标题，可选；传入后提交记录页可显示题名 */
  ptitle?: string | null
}>()

const userStore = useUserStore()
</script>

<template>
  <RLink
    v-if="problemId != null && userStore.isLoggedIn"
    :to="{ path: '/records', query: { uid: String(userStore.userInfo?.id ?? ''), pid: String(problemId), ppid: props.ppid || undefined, ptitle: props.ptitle || undefined } }"
    class="mst-wrap mst-clickable"
    :title="'查看我在这题的提交记录'"
    stop
  >
    <el-tag v-if="status === 'AC'" size="small" type="success" effect="dark" class="mst mst-ac">
      AC
    </el-tag>
    <span v-else-if="status !== null && status !== undefined && status !== ''" class="mst mst-score">
      {{ status }}
    </span>
    <span v-else class="mst mst-none">—</span>
  </RLink>
  <span v-else class="mst-wrap">
    <el-tag v-if="status === 'AC'" size="small" type="success" effect="dark" class="mst mst-ac">
      AC
    </el-tag>
    <span v-else-if="status !== null && status !== undefined && status !== ''" class="mst mst-score">
      {{ status }}
    </span>
    <span v-else class="mst mst-none">—</span>
  </span>
</template>

<style scoped>
.mst-wrap {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  min-width: 40px;
  min-height: 24px;
  padding: 2px 8px;
  border-radius: 4px;
}
.mst-clickable {
  cursor: pointer;
}
.mst-clickable:hover {
  background-color: var(--el-fill-color-light, rgba(0, 0, 0, 0.04));
}
.mst-clickable:hover .mst-none,
.mst-clickable:hover .mst-score {
  text-decoration: underline;
}
.mst {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  min-width: 26px;
  line-height: 1;
}
.mst-ac {
  font-weight: 700;
  letter-spacing: 0.5px;
}
.mst-score {
  font-weight: 700;
  color: var(--oj-accent, #d97706);
}
.mst-none {
  color: var(--oj-text-muted);
}
</style>
