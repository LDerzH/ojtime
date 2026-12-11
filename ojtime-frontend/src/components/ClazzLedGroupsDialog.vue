<script setup lang="ts">
import UserName from '@/components/UserName.vue'
import { ref } from 'vue'
import { updateLedClazzGroupMember } from '@/api/clazz'
import type { LedClazzGroup } from '@/api/clazz'

defineProps<{ groups: LedClazzGroup[]; loading: boolean; failed: boolean }>()
const emit = defineEmits<{ close: []; retry: []; update: [group: LedClazzGroup] }>()
const busy = ref(false)
const candidate = ref<Record<number, number | undefined>>({})

function studentLabel(username: string, realname?: string | null) {
  const name = realname?.trim()
  return name && name !== username ? `${name}（${username}）` : username
}

async function changeMember(group: LedClazzGroup, userId: number | undefined, add: boolean) {
  if (userId == null) return
  busy.value = true
  try {
    const updated = await updateLedClazzGroupMember(group, userId, add)
    emit('update', updated)
    if (add) candidate.value[group.id] = undefined
  } catch {
    // 接口拦截器展示错误。
  } finally {
    busy.value = false
  }
}
</script>

<template>
  <el-dialog :model-value="true" title="我的小组" width="600px" @close="emit('close')">
    <p v-if="loading" role="status">正在加载小组…</p>
    <el-empty v-else-if="failed" description="小组信息加载失败">
      <el-button @click="emit('retry')">重试</el-button>
    </el-empty>
    <el-empty v-else-if="!groups.length" description="当前账号没有被任命为组长" />
    <section v-for="group in groups" :key="group.id" v-loading="busy" class="led-group">
      <h3>{{ group.clazzName }} · {{ group.name }}</h3>
      <div class="led-group-actions">
        <el-select v-model="candidate[group.id]" filterable placeholder="选择本班未分组的学生">
          <el-option v-for="student in group.students.filter((item) => !item.inGroup)"
            :key="student.userId" :value="student.userId" :label="studentLabel(student.username, student.realname)" />
        </el-select>
        <el-button type="primary" :disabled="busy || candidate[group.id] == null"
          @click="changeMember(group, candidate[group.id], true)">添加组员</el-button>
      </div>
      <el-table :data="group.students.filter((student) => student.inGroup)" size="small">
        <el-table-column label="组员">
          <template #default="{ row }"><UserName :user-id="row.userId" :name="studentLabel(row.username, row.realname)" plain /></template>
        </el-table-column>
        <el-table-column label="操作" width="110">
          <template #default="{ row }">
            <el-tag v-if="row.leader" size="small">组长</el-tag>
            <el-button v-else text type="danger" :disabled="busy"
              @click="changeMember(group, row.userId, false)">移出小组</el-button>
          </template>
        </el-table-column>
      </el-table>
    </section>
  </el-dialog>
</template>

<style scoped>
.led-group + .led-group {
  margin-top: 20px;
}
.led-group-actions {
  display: flex;
  gap: 8px;
  margin-bottom: 12px;
}
</style>
