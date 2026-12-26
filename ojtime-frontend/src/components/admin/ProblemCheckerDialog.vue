<script setup lang="ts">
import { computed, ref } from 'vue'
import { ElMessage } from 'element-plus'
import type { UploadFile } from 'element-plus'
import { Upload } from '@element-plus/icons-vue'
import { getProblemChecker, getProblemGrader, getProblemInteractor, getProblemScorer, uploadProblemChecker, uploadProblemGrader, uploadProblemInteractor, uploadProblemScorer } from '@/api/problem'
import type { ProblemCheckerVO, ProblemListItemVO } from '@/types/api'
import { useUserStore } from '@/stores/user'
import { formatDateTime } from '@/utils/format'
import { canWriteProblem } from '@/utils/perm'

const props = defineProps<{
  /** checker（SPJ）/ interactor（进程交互题）/ grader（函数式交互题）/ scorer（外部评分器） */
  kind: 'checker' | 'interactor' | 'grader' | 'scorer'
}>()

const userStore = useUserStore()

const dialogVisible = ref(false)
const problemId = ref<number | null>(null)
const ownerId = ref<number | null>(null)
const campusId = ref<number | null>(null)
const info = ref<ProblemCheckerVO | null>(null)
const file = ref<File | null>(null)
const uploading = ref(false)
const progress = ref(0)

/** 是否可编辑该题的 checker/交互器：需 problem.checker 且可写本题（任意 / 本校区 / 本人）. */
const canEdit = computed(
  () =>
    userStore.can('problem.checker') &&
    canWriteProblem(
      userStore.permissions,
      ownerId.value,
      userStore.userInfo?.id,
      userStore.userInfo?.campusId,
      campusId.value,
    ),
)

const title = computed(() =>
  props.kind === 'checker' ? 'SPJ checker 管理' : props.kind === 'interactor' ? '交互器管理' : props.kind === 'grader' ? 'grader（函数式交互题）管理' : 'scorer（外部评分器）管理'
)
const emptyText = computed(() =>
  props.kind === 'checker' ? '未配置 checker' : props.kind === 'interactor' ? '未配置交互器' : props.kind === 'grader' ? '未配置 grader' : '未配置 scorer'
)
const typeLabel = computed(() => (props.kind === 'checker' ? '校验' : '类型'))
const acceptExt = computed(() => (props.kind === 'grader' ? '.zip' : '.cpp,.cc,.cxx'))

function open(row: ProblemListItemVO) {
  problemId.value = row.id
  ownerId.value = row.ownerId ?? null
  campusId.value = row.campusId ?? null
  info.value = null
  file.value = null
  uploading.value = false
  progress.value = 0
  dialogVisible.value = true
  loadInfo()
}

async function loadInfo() {
  if (problemId.value == null) return
  try {
    info.value =
      props.kind === 'checker'
        ? await getProblemChecker(problemId.value)
        : props.kind === 'interactor'
          ? await getProblemInteractor(problemId.value)
          : props.kind === 'grader'
            ? await getProblemGrader(problemId.value)
            : await getProblemScorer(problemId.value)
  } catch {
    info.value = null
  }
}

function onFileChange(f: UploadFile) {
  file.value = (f.raw as File) ?? null
}

function onFileRemove() {
  file.value = null
}

async function doUpload() {
  if (problemId.value == null || !file.value) return
  uploading.value = true
  progress.value = 0
  try {
    const onProgress = (p: number) => {
      progress.value = p
    }
    const res =
      props.kind === 'checker'
        ? await uploadProblemChecker(problemId.value, file.value, onProgress)
        : props.kind === 'interactor'
          ? await uploadProblemInteractor(problemId.value, file.value, onProgress)
          : props.kind === 'grader'
            ? await uploadProblemGrader(problemId.value, file.value, onProgress)
            : await uploadProblemScorer(problemId.value, file.value, onProgress)
    ElMessage.success(
      props.kind === 'checker'
        ? 'checker 上传并编译验证通过'
        : props.kind === 'interactor'
          ? '交互器上传并编译验证通过'
          : props.kind === 'grader'
            ? 'grader 上传并编译验证通过'
            : 'scorer 上传并编译验证通过',
    )
    info.value = res
    file.value = null
  } catch {
    // 编译失败等错误由 request 拦截器统一弹出
  } finally {
    uploading.value = false
  }
}

defineExpose({ open })
</script>

<template>
  <el-dialog v-model="dialogVisible" :title="title" width="620px" destroy-on-close>
    <template v-if="info">
      <el-descriptions :column="3" border size="small">
        <el-descriptions-item label="状态">
          <el-tag size="small" :type="info.configured ? 'success' : 'info'">
            {{ info.configured ? '已配置' : '未配置' }}
          </el-tag>
        </el-descriptions-item>
        <el-descriptions-item :label="typeLabel">{{ info.checkerType }}</el-descriptions-item>
        <el-descriptions-item label="大小">
          {{ info.sizeBytes ? `${(info.sizeBytes / 1024).toFixed(1)} KB` : '-' }}
        </el-descriptions-item>
        <el-descriptions-item label="更新时间">
          {{ formatDateTime(info.updatedAt) }}
        </el-descriptions-item>
      </el-descriptions>
    </template>
    <el-empty v-else :description="emptyText" :image-size="80" />

    <el-divider />

    <div v-if="canEdit" class="upload-row">
      <el-upload
        :auto-upload="false"
        :limit="1"
        :accept="acceptExt"
        :on-change="onFileChange"
        :on-remove="onFileRemove"
      >
        <el-button :icon="Upload">{{ kind === 'grader' ? '选择 .zip 包' : '选择 .cpp 文件' }}</el-button>
      </el-upload>
      <el-button
        type="primary"
        :loading="uploading"
        :disabled="!file"
        @click="doUpload"
      >
        上传并编译验证
      </el-button>
    </div>
    <el-progress v-if="uploading" :percentage="progress" class="upload-progress" />
    <div v-if="kind === 'checker'" class="hint">上传 checker 源码（.cpp），服务端会自动编译验证，编译失败会回传错误信息。</div>
    <div v-else-if="kind === 'grader'" class="hint">
      上传 grader 包（.zip），内含 <code>*_grader.cpp</code>（含 main 的评测器）和 <code>*.h</code> 头文件。
      判题时选手代码与 grader 一起编译链接，逐测试点运行。仅支持选手提交 C++（实现头文件中的函数，不含 main）。
    </div>
    <div v-else-if="kind === 'scorer'" class="hint">
      上传 scorer 源码（.cpp）——外部评分器，与 grader 配合使用。grader 负责运行选手代码产出输出，
      scorer 负责读 in/out/ans 计算得分（写 <code>/tmp/_eval.score</code>，第二行为 score×10）。
      题目须先配置 grader，再配置 scorer。仅支持 C++。
    </div>
    <div v-else class="hint">
      上传交互器源码（.cpp）。约定：以 <code>interactor &lt;input_file&gt;</code> 运行，问题输入从 argv[1] 读，
      与选手通过 stdin/stdout 交互（输出行需以换行结束并 flush）；退出码 0=通过、1=答案错误、3=题目配置错误。
    </div>
  </el-dialog>
</template>

<style scoped>
.upload-row {
  display: flex;
  gap: 12px;
  align-items: center;
}

.upload-progress {
  margin-top: 12px;
}

.hint {
  color: #909399;
  font-size: 13px;
  margin-left: 8px;
}
</style>
