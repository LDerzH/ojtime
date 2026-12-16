<script setup lang="ts">
import { onBeforeUnmount, onMounted, ref, watch } from 'vue'
import request from '@/api/request'
import { submitCode } from '@/api/record'
import { useUserStore } from '@/stores/user'
import CodeEditor from '@/components/CodeEditor.vue'

interface Draft { code: string; language: string; revision: number }
const props = defineProps<{ matchId: number; problemId: number; practice: boolean; locked: boolean }>()
const emit = defineEmits<{ submitted: [] }>()
const userId = useUserStore().userInfo?.id
const key = userId ? 'ojtime:duel:' + userId + ':' + props.matchId : undefined
const path = '/duels/' + props.matchId
const code = ref('')
const language = ref('cpp')
const ready = ref(false)
const submitting = ref(false)
const practiceRecord = ref<number>()
const message = ref('正在恢复草稿…')
const conflict = ref<Draft>()
const unsynced = ref(false)
let revision = 0
let saving = false
let dirty = false
let disposed = false
let timer = 0

function snapshot(): Draft {
  return { language: language.value, code: code.value, revision }
}

function cache() {
  if (!key) return false
  try {
    localStorage.setItem(key, JSON.stringify(snapshot()))
    return true
  } catch {
    return false
  }
}

function same(a: Draft, b: Draft) {
  return a.language === b.language && a.code === b.code
}

async function restore() {
  let local: Draft | undefined
  try {
    if (key) local = JSON.parse(localStorage.getItem(key) || 'null')
  } catch { /* 浏览器禁用本地存储时使用云端。 */ }
  let cloud: Draft | undefined
  try {
    cloud = await request.get<unknown, Draft>(path + '/draft')
  } catch {
    if (!local) {
      message.value = '草稿加载失败'
      unsynced.value = true
      return
    }
  }
  if (disposed) return
  const draft = local || cloud!
  code.value = draft.code
  language.value = draft.language
  revision = draft.revision
  ready.value = true
  unsynced.value = false
  if (cloud && same(draft, cloud)) {
    revision = cloud.revision
    message.value = cloud.revision ? '草稿已同步' : cloud.code ? '已恢复上次提交' : '自动保存已开启'
    clearPending()
  } else if (cloud && cloud.revision !== revision) {
    conflict.value = cloud
  } else {
    changed()
  }
}

function clearPending() {
  if (!key) return
  try {
    const pending = JSON.parse(localStorage.getItem(key) || 'null')
    if (pending && same(pending, snapshot())) localStorage.removeItem(key)
  } catch { /* 云端已保存。 */ }
}

function changed() {
  if (!ready.value) return
  dirty = true
  message.value = cache() ? '已保存到本机' : '等待同步，请勿关闭页面'
  window.clearTimeout(timer)
  timer = window.setTimeout(sync, 700)
}

async function sync() {
  if (!dirty || saving || conflict.value) return
  const sent = snapshot()
  saving = true
  dirty = false
  try {
    const next = await request.put<unknown, number>(path + '/draft', sent)
    if (!next) {
      const cloud = await request.get<unknown, Draft>(path + '/draft')
      if (!same(cloud, sent) && !same(cloud, snapshot())) {
        conflict.value = cloud
        return
      }
      revision = cloud.revision
    } else {
      revision = next
    }
    unsynced.value = false
    if (dirty) cache()
    else {
      clearPending()
      message.value = '草稿已同步'
    }
  } catch {
    dirty = true
    unsynced.value = true
    message.value = cache() ? '仅保存在本机' : '未保存，请复制代码备份'
  } finally {
    saving = false
    if (dirty && !unsynced.value && !conflict.value) void sync()
  }
}

function resolveConflict(useCloud: boolean) {
  const cloud = conflict.value!
  revision = cloud.revision
  conflict.value = undefined
  if (useCloud) {
    clearPending()
    ready.value = false
    language.value = cloud.language
    code.value = cloud.code
    ready.value = true
    dirty = false
    message.value = '已恢复云端版本'
  } else changed()
}

async function submit() {
  if (submitting.value || props.locked || !code.value.trim()) return
  submitting.value = true
  void sync()
  try {
    const payload = { code: code.value, language: language.value }
    if (props.practice) {
      practiceRecord.value = (await submitCode({ ...payload, problemId: props.problemId })).id
    } else {
      await request.post(path + '/submissions', payload)
      emit('submitted')
    }
  } catch { /* 请求层显示错误。 */ }
  finally { submitting.value = false }
}

watch([code, language], changed, { flush: 'sync' })
onMounted(() => {
  void restore()
  window.addEventListener('pagehide', sync)
})
onBeforeUnmount(() => {
  disposed = true
  window.removeEventListener('pagehide', sync)
  window.clearTimeout(timer)
  void sync()
})
</script>

<template>
  <header>
    <strong>{{ practice ? '赛后练习' : '对战代码' }}</strong>
    <el-select v-model="language" :disabled="!ready" aria-label="编程语言" style="width: 115px">
      <el-option label="C++" value="cpp" /><el-option label="Python" value="python" /><el-option label="Java" value="java" />
    </el-select>
  </header>
  <div v-if="conflict" class="conflict">
    云端有另一份草稿。当前显示本机代码。
    <el-button size="small" @click="resolveConflict(false)">用本机覆盖云端</el-button>
    <el-button size="small" @click="resolveConflict(true)">采用云端版本</el-button>
  </div>
  <CodeEditor v-if="ready" v-model="code" :language="language" height="380px" aria-label="对战代码" placeholder="在这里编写你的代码" />
  <footer>
    <div>
      <small role="status">{{ message }}</small>
      <el-button v-if="unsynced" link type="primary" @click="ready ? sync() : restore()">重试</el-button>
      <small v-if="practice">练习提交不影响对战结果和天梯分</small>
      <router-link v-if="practiceRecord" :to="'/records/' + practiceRecord" target="_blank">查看练习结果 #{{ practiceRecord }}</router-link>
    </div>
    <el-button type="primary" :disabled="locked || !ready || !code.trim()" :loading="submitting" @click="submit">
      {{ practice ? '提交练习' : locked ? '等待评测或结算' : '提交评测' }}
    </el-button>
  </footer>
</template>

<style scoped>
header, footer { display:flex; align-items:center; justify-content:space-between; gap:12px; padding:14px 18px; flex-wrap:wrap; }
header { border-bottom:1px solid var(--el-border-color); }
small { display:block; color:var(--el-text-color-secondary); line-height:1.7; }
a { color:var(--el-color-primary); font-size:14px; }
.conflict { padding:12px; background:var(--el-color-warning-light-9); line-height:2; }
</style>
