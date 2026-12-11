<script setup lang="ts">
import UserName from '@/components/UserName.vue'
import { computed, onMounted, ref } from 'vue'
import { ElMessageBox } from 'element-plus'
import { assignClazzGroup, deleteClazzGroup, getClazzGroups, saveClazzGroup, setClazzGroupLeader } from '@/api/clazz'
import type { ClazzGroups } from '@/api/clazz'
import type { ClazzMemberVO } from '@/types/api'

const props = defineProps<{ clazzId: number; members: ClazzMemberVO[] }>()
const emit = defineEmits<{ close: [] }>()
const data = ref<ClazzGroups | null>(null)
const busy = ref(false)
const selectedStudents = ref<number[]>([])
const targetGroup = ref<number>(0)
const groupName = ref('')
const memberships = computed(() => new Map(data.value?.memberships.map(member => [member.userId, member])))
const groupNames = computed(() => new Map(data.value?.groups.map(group => [group.id, group.name])))
const students = computed(() => props.members.filter(member => !member.teacher))
const studentRows = computed(() => students.value.map(student => {
  const membership = memberships.value.get(student.userId)
  return {
    ...student,
    groupName: membership ? groupNames.value.get(membership.groupId) : '未分组',
    leader: membership?.leader,
  }
}))

async function save(task: () => Promise<ClazzGroups>) {
  busy.value = true
  try {
    data.value = await task()
    return true
  } catch {
    return false
  } finally {
    busy.value = false
  }
}

onMounted(() => save(() => getClazzGroups(props.clazzId)))

async function create() {
  if (await save(() => saveClazzGroup(props.clazzId, groupName.value.trim()))) groupName.value = ''
}

async function rename(groupId: number, name: string) {
  const result = await ElMessageBox.prompt('请输入小组名称', '重命名', {
    inputValue: name,
    inputValidator: (value) => Boolean(value?.trim()) || '请输入小组名称',
  }).catch(() => null)
  if (result) await save(() => saveClazzGroup(props.clazzId, result.value, groupId))
}

async function remove(groupId: number, name: string) {
  const confirmed = await ElMessageBox.confirm(
    `删除「${name}」后，组员会回到未分组，仍保留在教学班。`, '删除小组', { type: 'warning' },
  ).then(() => true, () => false)
  if (confirmed && await save(() => deleteClazzGroup(props.clazzId, groupId)) && targetGroup.value === groupId) {
    targetGroup.value = 0
  }
}

async function assign() {
  if (await save(() => assignClazzGroup(props.clazzId, targetGroup.value || null, selectedStudents.value))) {
    selectedStudents.value = []
  }
}

function groupStudents(groupId: number) {
  return students.value.filter(student => memberships.value.get(student.userId)?.groupId === groupId)
}

function leaderId(groupId: number) {
  return data.value?.memberships.find(member => member.groupId === groupId && member.leader)?.userId ?? 0
}

function setLeader(groupId: number, userId: number) {
  return save(() => setClazzGroupLeader(props.clazzId, groupId, userId || null))
}
</script>

<template>
  <el-dialog :model-value="true" title="小组管理" width="720px" append-to-body @close="emit('close')">
    <div v-loading="busy">
      <template v-if="data">
        <div class="group-tools">
          <el-input v-model="groupName" placeholder="小组名称" maxlength="40" @keyup.enter="!busy && groupName.trim() && create()" />
          <el-button :disabled="busy || !groupName.trim()" type="primary" @click="create">新建小组</el-button>
        </div>
        <el-table :data="data.groups" size="small" empty-text="暂无小组">
          <el-table-column prop="name" label="小组" min-width="130" show-overflow-tooltip />
          <el-table-column label="组长" min-width="185">
            <template #default="{ row }">
              <el-select :model-value="leaderId(row.id)" :disabled="busy" filterable @change="setLeader(row.id, $event)">
                <el-option :value="0" label="未任命" />
                <el-option v-for="student in groupStudents(row.id)" :key="student.userId"
                  :value="student.userId" :label="student.realname || student.username" />
              </el-select>
            </template>
          </el-table-column>
          <el-table-column label="操作" width="135">
            <template #default="{ row }">
              <el-button text :disabled="busy" @click="rename(row.id, row.name)">改名</el-button>
              <el-button text type="danger" :disabled="busy" @click="remove(row.id, row.name)">删除</el-button>
            </template>
          </el-table-column>
        </el-table>

        <div class="group-tools assignment">
          <el-select v-model="selectedStudents" multiple filterable collapse-tags placeholder="选择学生">
            <el-option v-for="student in studentRows" :key="student.userId" :value="student.userId"
              :label="`${student.realname || student.username}（${student.groupName}）`" />
          </el-select>
          <el-select v-model="targetGroup" aria-label="目标小组">
            <el-option :value="0" label="未分组" />
            <el-option v-for="group in data.groups" :key="group.id" :value="group.id" :label="group.name" />
          </el-select>
          <el-button type="primary" :disabled="busy || !selectedStudents.length" @click="assign">批量调组</el-button>
        </div>
        <el-table :data="studentRows" size="small" max-height="280" empty-text="暂无学生">
          <el-table-column prop="username" label="用户名" min-width="125">
          <template #default="{ row }"><UserName :user-id="row.userId" :name="row.username" fallback="—" plain /></template>
        </el-table-column>
          <el-table-column prop="realname" label="姓名" min-width="100">
          <template #default="{ row }"><UserName :user-id="row.userId" :name="row.realname" fallback="—" plain /></template>
        </el-table-column>
          <el-table-column prop="groupName" label="小组" min-width="125" />
          <el-table-column label="组内角色" width="100">
            <template #default="{ row }">{{ row.leader ? '组长' : '—' }}</template>
          </el-table-column>
        </el-table>
      </template>
      <el-button v-else-if="!busy" @click="save(() => getClazzGroups(clazzId))">重新加载</el-button>
    </div>
  </el-dialog>
</template>

<style scoped>
.group-tools {
  display: flex;
  gap: 8px;
  margin-bottom: 12px;
}
.assignment {
  margin-top: 16px;
}
</style>
