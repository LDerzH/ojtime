<script setup lang="ts">
import UserName from '@/components/UserName.vue'
import { computed, nextTick, onMounted, onBeforeUnmount, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { ChatDotRound, Promotion, Search, Picture, Bell, Paperclip, Warning, UserFilled, Plus, CirclePlus, SwitchButton } from '@element-plus/icons-vue'
import { createReport } from '@/api/report'
import {
  addGroupMembers,
  createGroup,
  dissolveGroup,
  getConversation,
  getConversationMessages,
  getMessagesWith,
  leaveGroup,
  listConversations,
  removeGroupMember,
  searchUsers,
  sendMessage,
} from '@/api/message'
import { uploadFile } from '@/api/file'
import { uploadMyFile, myFileDownloadBlob } from '@/api/myfile'
import FilePreviewDialog, { type PreviewFile } from '@/components/myfile/FilePreviewDialog.vue'
import type {
  ConversationDetailVO,
  ConversationVO,
  MessageVO,
  UserSearchVO,
} from '@/types/api'
import { useUserStore } from '@/stores/user'
import { formatDateTime } from '@/utils/format'
import {
  EMOJI_GROUPS,
  RECENT_GROUP_KEY,
  loadRecentEmoji,
  pushRecentEmoji,
  searchEmoji,
  type EmojiItem,
} from '@/constants/emojis'
import { limitOf } from '@/composables/useContentLimits'
import { formatUnread } from '@/composables/usePmUnread'
import {
  desktopEnabled,
  setDesktopEnabled,
  setSoundEnabled,
  soundEnabled,
  notificationSupported,
  notificationPermission,
  ensurePermission,
  playSound,
  getAudioElement,
  isAudioUnlocked,
} from '@/composables/usePmNotifier'
import MarkdownView from '@/components/MarkdownView.vue'

const route = useRoute()
const router = useRouter()
const userStore = useUserStore()

/** 会话混排列表（direct 单聊 + group 群聊，按 lastAt 倒序） */
const conversations = ref<ConversationVO[]>([])
const threadsLoading = ref(false)

const activeUserId = ref<number | null>(null)
/** 群聊模式下的当前会话 id（与 activeUserId 互斥） */
const activeConvId = ref<number | null>(null)
/** 当前激活模式：direct=旧单聊路由，group=群聊会话路由 */
const activeMode = computed<'direct' | 'group'>(() => (activeConvId.value ? 'group' : 'direct'))

// ---------------- 群聊会话状态 ----------------
/** 当前群聊详情（群名/成员/我的角色） */
const groupDetail = ref<ConversationDetailVO | null>(null)
/** keyset 游标：本页最早一条消息 id，null 表示没有更早的页 */
const groupCursor = ref<number | null>(null)
const groupHasMore = ref(false)
const loadingHistory = ref(false)
/** 群成员 id → 展示名（真名优先），用于气泡发送者解析 */
const memberNameMap = computed<Map<number, string>>(() => {
  const m = new Map<number, string>()
  for (const mem of groupDetail.value?.members ?? []) {
    m.set(mem.userId, mem.realname || mem.username)
  }
  return m
})
/** 站长硬身份判定：与后端同口径，id===2 且 isOwner===true，不读权限点 */
const isSiteOwner = computed(
  () => myId.value === 2 && userStore.userInfo?.isOwner === true,
)
const isGroupOwner = computed(
  () => activeMode.value === 'group' && groupDetail.value?.myRole === 'owner',
)
/** 直接进入 /messages/:userId 时的名字兜底（来自 query.name） */
const nameOverride = ref('')
const messages = ref<MessageVO[]>([])
const msgLoading = ref(false)
const input = ref('')
const sending = ref(false)

// 字数限制（阶段143）：私信正文
const pmMax = computed(() => limitOf('limit.pm.content'))
const pmOver = computed(() => input.value.length > pmMax.value)

// ---------------- 新消息提醒开关（提示音 / 桌面通知） ----------------
/** 浏览器是否支持系统通知 */
const notifySupported = notificationSupported()

/** 切换提示音开关 */
function toggleSound(v: boolean) {
  setSoundEnabled(v)
}

/** 切换桌面通知开关（开启时引导授权） */
async function toggleDesktop(v: boolean) {
  if (!v) {
    setDesktopEnabled(false)
    return
  }
  if (!notifySupported) {
    ElMessage.warning('当前浏览器不支持系统通知，已保留提示音')
    return
  }
  if (notificationPermission() === 'denied') {
    ElMessage.warning('浏览器已拒绝通知权限，请在地址栏左侧的网站设置里恢复')
    return
  }
  setDesktopEnabled(true)
  const ok = await ensurePermission()
  if (!ok) {
    ElMessage.warning('未获得通知权限，仅在页面后台时才能弹出系统通知')
  }
}

/** 测试提醒：立即响一声 + 弹一条系统通知（用于自检） */
async function testNotify() {
  // 先报告音频状态
  const a = getAudioElement()
  console.log('[PM] 音频元素:', a, 'src=', a?.src, 'unlocked=', isAudioUnlocked())
  playSound()
  const perm = notificationPermission()
  console.log('[PM] 通知权限:', perm, 'supported=', notificationSupported(), 'hidden=', document.hidden, 'focus=', document.hasFocus())
  ElMessage.info(`音频=${
    a ? '已加载' : '未创建'
  } / 解锁=${isAudioUnlocked() ? '是' : '否'} / 通知权限=${perm}`)
  if (perm === 'unsupported') {
    ElMessage.warning('当前浏览器不支持系统通知（提示音已播放）')
    return
  }
  if (perm === 'default') {
    const ok = await ensurePermission()
    if (!ok) {
      ElMessage.warning('未获得通知权限（提示音已播放）')
      return
    }
  }
  if (perm === 'denied') {
    ElMessage.warning('浏览器已拒绝通知权限，请在地址栏左侧的网站设置里恢复（提示音已播放）')
    return
  }
  if (!notificationSupported()) return
  try {
    new Notification('测试通知', {
      body: '如果你看到这条，说明桌面通知可以正常工作 🎉',
      icon: '/favicon.ico',
      tag: 'ojtime-pm-test',
      silent: true,
    })
    ElMessage.success('已发送测试提醒')
  } catch (e) {
    ElMessage.warning('通知发送失败：' + (e as Error).message)
  }
}

// ---------------- 表情面板 + 图片上传 ----------------
const emojiVisible = ref(false)
/** 表情面板当前分类（recent / smile / gesture / heart / symbol / study） */
const emojiTab = ref<string>(RECENT_GROUP_KEY)
/** 表情搜索关键词 */
const emojiKeyword = ref('')
/** 最近使用（localStorage，跨会话保留） */
const recentEmojis = ref<string[]>(loadRecentEmoji())

/** 当前面板要显示的表情列表：有关键词走搜索，否则按分类。 */
const emojiList = computed<EmojiItem[]>(() => {
  if (emojiKeyword.value.trim()) return searchEmoji(emojiKeyword.value)
  if (emojiTab.value === RECENT_GROUP_KEY) {
    return recentEmojis.value.map((c) => ({ char: c, name: c }))
  }
  const g = EMOJI_GROUPS.find((x) => x.key === emojiTab.value)
  return g ? g.items : []
})

/** 面板分类条（常用 + 各分类） */
const emojiTabs = computed(() => [
  { key: RECENT_GROUP_KEY, label: '常用' },
  ...EMOJI_GROUPS.map((g) => ({ key: g.key, label: g.label })),
])

/** 清空「常用」记录（本地 localStorage），清空后面板显示空态提示 */
function clearRecentEmoji() {
  recentEmojis.value = []
  try {
    localStorage.removeItem('oj.pm.recentEmoji')
  } catch {
    /* 隐私模式下删除失败，忽略 */
  }
  ElMessage.success('常用表情已清空')
}

/** 切换分类（清空搜索词） */
function switchEmojiTab(key: string) {
  emojiKeyword.value = ''
  emojiTab.value = key
}
const uploadingImg = ref(false)
/** 待发送图片（缩略图块）：发送时每张独占一行 */
const pendingImgs = ref<string[]>([])
/** 放大预览（点击缩略图） */
const previewUrl = ref('')
const previewVisible = ref(false)

/** 附件预览弹窗（私信里的文件点击「预览」打开） */
const previewDialog = ref(false)
const previewTarget = ref<PreviewFile | null>(null)

/** 可在弹窗里预览的扩展名；其余仍走下载 */
const PREVIEWABLE_EXTS = new Set([
  'pdf', 'png', 'jpg', 'jpeg', 'gif', 'webp', 'bmp', 'svg',
  'txt', 'md', 'markdown', 'csv', 'log',
  'docx', 'xlsx', 'xls', 'pptx',
  'c', 'h', 'cpp', 'cc', 'cxx', 'hpp', 'hh', 'hxx',
  'java', 'py', 'pas', 'pp', 'js', 'mjs', 'cjs', 'ts',
  'sh', 'bash', 'json', 'xml', 'html', 'htm', 'in', 'out', 'ans',
])

function extOf(name?: string | null): string {
  if (!name) return ''
  const i = name.lastIndexOf('.')
  return i >= 0 ? name.slice(i + 1).toLowerCase() : ''
}

function canPreviewFile(name?: string | null): boolean {
  return PREVIEWABLE_EXTS.has(extOf(name))
}

function openFilePreview(fileId: number, fileName?: string | null) {
  previewTarget.value = {
    id: fileId,
    fileName: fileName || `附件-${fileId}`,
    ext: extOf(fileName),
  }
  previewDialog.value = true
}

/** 待发送文件（附件）：一条消息一个文件 */
const pendingFile = ref<{ id: number; fileName: string; sizeBytes: number } | null>(null)
const uploadingFile = ref(false)

function insertEmoji(e: string) {
  input.value += e
  recentEmojis.value = pushRecentEmoji(e)
}

function openPreview(url: string) {
  previewUrl.value = url
  previewVisible.value = true
}

/** 气泡内图片点击放大（事件委托：MarkdownView 渲染的 <img> 无法直接绑事件）。 */
function onBodyClick(evt: MouseEvent) {
  const el = evt.target as HTMLElement
  if (el && el.tagName === 'IMG') {
    const src = (el as HTMLImageElement).getAttribute('src')
    if (src) openPreview(src)
  }
}

/** 举报一条私信（2026-10-27 反馈建议：消息中心加举报入口）。 */
async function reportMessage(m: MessageVO) {
  let reason = ''
  try {
    const res = await ElMessageBox.prompt('请简要说明举报原因（会提交给老师/管理员处理）', '举报私信', {
      confirmButtonText: '提交举报',
      cancelButtonText: '取消',
      inputPlaceholder: '例如：发送垃圾广告、辱骂他人',
      inputValidator: (v: string) => (v && v.trim().length >= 2 ? true : '请至少填写 2 个字'),
    })
    reason = res.value.trim()
  } catch {
    return
  }
  try {
    const vo = await createReport({ targetType: 'pm', targetId: m.id, reason })
    if (vo?.duplicated) ElMessage.info('您已举报过这条私信，我们会尽快处理')
    else ElMessage.success('举报已提交，感谢反馈')
  } catch {
    /* 拦截器已提示 */
  }
}

async function onPickFile(evt: Event) {
  const inp = evt.target as HTMLInputElement
  const f = inp.files?.[0]
  inp.value = ''
  if (!f) return
  await uploadAndAttachFile(f)
}

/** 上传文件到「我的文件」→ 加入待发送附件。 */
async function uploadAndAttachFile(f: File) {
  uploadingFile.value = true
  try {
    const vo = await uploadMyFile(f)
    pendingFile.value = {
      id: vo.id,
      fileName: vo.fileName,
      sizeBytes: vo.sizeBytes,
    }
  } catch { /* 拦截器提示 */ } finally {
    uploadingFile.value = false
  }
}

function removeFile() {
  pendingFile.value = null
}

async function onPickImage(evt: Event) {
  const inp = evt.target as HTMLInputElement
  const f = inp.files?.[0]
  inp.value = ''
  if (!f) return
  await uploadAndInsert(f)
}

/** 上传单张图片 → 加入待发送图片列表。 */
async function uploadAndInsert(f: File) {
  if (!f.type.startsWith('image/')) { ElMessage.warning('仅支持图片'); return }
  uploadingImg.value = true
  try {
    const vo = await uploadFile(f, 'common')
    pendingImgs.value.push(vo.url)
  } catch { /* 拦截器提示 */ } finally {
    uploadingImg.value = false
  }
}

/** 粘贴：若剪贴板里有图片则上传，否则默认粘贴文本。 */
async function onPaste(evt: ClipboardEvent) {
  const items = evt.clipboardData?.items
  if (!items) return
  for (const it of items) {
    if (it.type.startsWith('image/')) {
      const f = it.getAsFile()
      if (f) {
        evt.preventDefault()
        await uploadAndInsert(f)
        return
      }
    }
  }
}

/** 组装发送内容：图片在上、文字在下（图在先，每张独占一行）。 */
function composeContent(): string {
  const parts: string[] = []
  for (const url of pendingImgs.value) parts.push(`![](${url})`)
  const txt = input.value.trim()
  if (txt) parts.push(txt)
  return parts.join('\n')
}
/** 待发送的题目引用（从题目页「向老师提问」带入） */
const pendingProblemId = ref<number | null>(null)
const pendingProblemPid = ref<string | null>(null)

const bodyRef = ref<HTMLElement>()

const myId = computed(() => userStore.userInfo?.id ?? 0)

/** 当前单聊对端展示名：优先会话列表，其次 query.name，最后「用户 #id」 */
const activeName = computed(() => {
  if (!activeUserId.value) return ''
  const t = conversations.value.find((x) => x.otherUserId === activeUserId.value)
  if (t) return t.otherRealname || t.otherUsername || ''
  return nameOverride.value || `用户 #${activeUserId.value}`
})

const activeThread = computed(() =>
  conversations.value.find((x) => x.otherUserId === activeUserId.value),
)

/** 当前群聊在左侧列表中的行（未读/摘要用） */
const activeConversation = computed(() =>
  activeConvId.value
    ? conversations.value.find((x) => x.id === activeConvId.value) ?? null
    : null,
)

/** 群聊头部展示名 */
const groupTitle = computed(
  () => groupDetail.value?.title || activeConversation.value?.title || '群聊',
)

/** 解析消息发送者展示名（群聊气泡用），查不到时兜底「用户 #id」 */
function senderName(m: MessageVO): string {
  if (m.fromId === myId.value) return '我'
  return memberNameMap.value.get(m.fromId) || `用户 #${m.fromId}`
}

// ---- 发起私信：搜索用户 ----
const searchOptions = ref<UserSearchVO[]>([])
const searching = ref(false)
async function onSearchUser(kw: string) {
  if (!kw || !kw.trim()) {
    searchOptions.value = []
    return
  }
  searching.value = true
  try {
    searchOptions.value = await searchUsers(kw.trim())
  } catch {
    searchOptions.value = []
  } finally {
    searching.value = false
  }
}

function userLabel(u: UserSearchVO): string {
  return u.realname ? `${u.realname}（${u.username}）` : u.username
}

/** 选择搜索结果后新开 / 跳转会话 */
function startChat(uid: number, name?: string) {
  if (uid === myId.value) {
    ElMessage.warning('不能给自己发私信')
    return
  }
  router.push({ path: `/messages/${uid}`, query: name ? { name } : {} })
}

function onPickSearched(uid: unknown) {
  const id = Number(uid)
  if (!id) return
  const u = searchOptions.value.find((x) => x.id === id)
  searchOptions.value = []
  startChat(id, u ? u.realname || u.username : undefined)
}

// ---- 加载 ----
async function loadConversations(silent = false) {
  if (!silent) threadsLoading.value = true
  try {
    conversations.value = await listConversations()
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    if (!silent) threadsLoading.value = false
  }
}

async function loadMessages() {
  if (activeMode.value === 'group') {
    await loadGroupMessages(true)
    return
  }
  const uid = activeUserId.value
  if (!uid) {
    messages.value = []
    return
  }
  msgLoading.value = true
  try {
    const data = await getMessagesWith(uid, 1, 200)
    messages.value = data.items
    await scrollToBottom()
  } catch {
    messages.value = []
  } finally {
    msgLoading.value = false
  }
}

// ---------------- 群聊：历史消息（keyset 游标） ----------------
/** 首屏加载群消息：取第一页（倒序）后反转为时间升序，游标存本页最早 id */
async function loadGroupMessages(markLoading: boolean) {
  const cid = activeConvId.value
  if (!cid) return
  if (markLoading) msgLoading.value = true
  try {
    const [page, detail] = await Promise.allSettled([
      getConversationMessages(cid, null, 50),
      groupDetail.value ? Promise.resolve(groupDetail.value) : getConversation(cid),
    ])
    if (page.status === 'fulfilled') {
      const asc = [...page.value.items].sort((a, b) => a.id - b.id)
      messages.value = asc
      groupCursor.value = page.value.nextCursor
      groupHasMore.value = page.value.hasMore && !!page.value.nextCursor
      await scrollToBottom()
    } else {
      messages.value = []
      groupHasMore.value = false
    }
    if (detail.status === 'fulfilled') {
      groupDetail.value = detail.value as ConversationDetailVO
    }
    // 拉历史即自动已读（后端在 GET 内完成），刷新左侧未读红点
    await loadConversations()
  } finally {
    msgLoading.value = false
  }
}

/** 上拉加载更早的历史：游标分页，禁止 offset 深分页；加载后保持滚动位置 */
async function loadMoreHistory() {
  const cid = activeConvId.value
  if (!cid || loadingHistory.value || !groupHasMore.value || groupCursor.value == null) return
  loadingHistory.value = true
  const el = bodyRef.value
  const prevHeight = el?.scrollHeight ?? 0
  try {
    const page = await getConversationMessages(cid, groupCursor.value, 50)
    const olderAsc = [...page.items].sort((a, b) => a.id - b.id)
    const exist = new Set(messages.value.map((m) => m.id))
    messages.value = [...olderAsc.filter((m) => !exist.has(m.id)), ...messages.value]
    groupCursor.value = page.nextCursor
    groupHasMore.value = page.hasMore && !!page.nextCursor
    await nextTick()
    if (el) el.scrollTop = el.scrollHeight - prevHeight
  } catch {
    groupHasMore.value = false
  } finally {
    loadingHistory.value = false
  }
}

/** 群聊轮询：只拉第一页并按 id 合并新消息，保留已加载的更早历史 */
async function pollGroupMessages() {
  const cid = activeConvId.value
  if (!cid) return
  try {
    const page = await getConversationMessages(cid, null, 50)
    const exist = new Set(messages.value.map((m) => m.id))
    const arrived = page.items.filter((m) => !exist.has(m.id))
    if (arrived.length) {
      messages.value = [...messages.value, ...arrived].sort((a, b) => a.id - b.id)
      await scrollToBottom()
      await loadConversations(true)
    }
  } catch { /* 静默 */ }
}

/** 静默刷新当前会话消息（轮询用；不显示 loading、无新消息不滚动） */
async function pollMessages() {
  if (activeMode.value === 'group') {
    await pollGroupMessages()
    return
  }
  const uid = activeUserId.value
  if (!uid) return
  try {
    const data = await getMessagesWith(uid, 1, 200)
    if (uid !== activeUserId.value || activeMode.value !== 'direct') return
    // 轮询静默合并：无新消息不替换数组，避免整列表重绘造成闪烁
    const exist = new Set(messages.value.map((m) => m.id))
    const arrived = data.items.filter((m) => !exist.has(m.id))
    if (arrived.length) {
      messages.value = [...messages.value, ...arrived].sort((a, b) => a.id - b.id)
      await scrollToBottom()
    }
  } catch { /* 静默 */ }
}

// ---------------- 轮询准实时（5s） ----------------
let pollTimer: ReturnType<typeof setInterval> | null = null
function startPolling() {
  stopPolling()
  pollTimer = setInterval(async () => {
    await pollMessages()
    try { await loadConversations(true) } catch { /* 静默 */ }
  }, 5000)
}
function stopPolling() {
  if (pollTimer) { clearInterval(pollTimer); pollTimer = null }
}

async function scrollToBottom() {
  await nextTick()
  const el = bodyRef.value
  if (el) el.scrollTop = el.scrollHeight
}

/** 依据路由打开会话（并读取 query 中的题目引用 / 预填内容） */
async function syncFromRoute() {
  // 群聊路由：/messages/conv/:convId
  const convRaw = route.params.convId
  const cid = convRaw != null ? Number(convRaw) : NaN
  if (Number.isInteger(cid) && cid > 0) {
    if (cid !== activeConvId.value) {
      activeUserId.value = null
      activeConvId.value = cid
      groupDetail.value = null
      groupCursor.value = null
      groupHasMore.value = false
      messages.value = []
      pendingProblemId.value = null
      pendingProblemPid.value = null
      input.value = ''
      await loadGroupMessages(true)
    }
    return
  }

  // 单聊路由：/messages/:userId（旧行为完全兼容）
  const raw = route.params.userId
  const uid = raw != null ? Number(raw) : NaN
  if (Number.isInteger(uid) && uid > 0) {
    nameOverride.value = typeof route.query.name === 'string' ? route.query.name : ''
    const pid = Number(route.query.problemId)
    pendingProblemId.value = Number.isInteger(pid) && pid > 0 ? pid : null
    pendingProblemPid.value = typeof route.query.pid === 'string' ? route.query.pid : null
    const preset = typeof route.query.content === 'string' ? route.query.content : ''
    if (uid !== activeUserId.value) {
      activeConvId.value = null
      groupDetail.value = null
      activeUserId.value = uid
      input.value = preset || (pendingProblemId.value ? buildProblemPrefix() : '')
      await loadMessages()
      // 读取后刷新会话列表（未读角标 / 摘要）
      await loadConversations()
    }
  } else {
    activeUserId.value = null
    activeConvId.value = null
    groupDetail.value = null
    messages.value = []
    pendingProblemId.value = null
    pendingProblemPid.value = null
  }
}

function buildProblemPrefix(): string {
  const label = pendingProblemPid.value || (pendingProblemId.value ? `#${pendingProblemId.value}` : '')
  return label ? `关于题目 ${label}：` : ''
}

function openThread(t: ConversationVO) {
  if (t.type === 'group') {
    if (t.id === activeConvId.value) return
    router.push(`/messages/conv/${t.id}`)
    return
  }
  const uid = t.otherUserId
  if (!uid || uid === activeUserId.value) return
  router.push(`/messages/${uid}`)
}

// ---- 发送 ----
async function doSend() {
  const content = composeContent()
  const hasFile = pendingFile.value != null
  if (!content && !hasFile) {
    ElMessage.warning('请输入消息内容或选择文件')
    return
  }
  if (content.length > pmMax.value) {
    ElMessage.warning('消息内容超出字数上限，请删减后再发送')
    return
  }
  if (uploadingImg.value || uploadingFile.value) {
    ElMessage.warning('上传中，请稍候')
    return
  }
  sending.value = true
  try {
    // 群聊走 conversationId；单聊走 toUserId（二选一，后端同审核链路）
    const payload = activeMode.value === 'group'
      ? {
          conversationId: activeConvId.value,
          content,
          problemId: pendingProblemId.value ?? undefined,
          fileId: pendingFile.value?.id,
        }
      : {
          toUserId: activeUserId.value,
          content,
          problemId: pendingProblemId.value ?? undefined,
          fileId: pendingFile.value?.id,
        }
    const sent = await sendMessage(payload)
    if (sent && (sent as MessageVO).pendingReview) {
      ElMessage({
        type: 'warning',
        duration: 8000,
        showClose: true,
        message: '私信正在等待审核，审核通过后送达。请勿重复发送。',
        offset: 60,
      })
    }
    input.value = ''
    pendingImgs.value = []
    pendingFile.value = null
    pendingProblemId.value = null
    pendingProblemPid.value = null
    if (activeMode.value === 'group') {
      await pollGroupMessages()
    } else {
      await loadMessages()
    }
    await loadConversations()
  } catch {
    // 错误提示由 request 拦截器统一弹出
  } finally {
    sending.value = false
  }
}

function problemLink(m: MessageVO): string {
  if (m.problemPid) return `/problems/${m.problemPid}`
  if (m.problemId) return `/problems?keyword=${m.problemId}`
  return '/problems'
}
function problemLabel(m: MessageVO): string {
  return m.problemPid ? `题目 ${m.problemPid}` : `题目 #${m.problemId}`
}

function fileSizeStr(bytes: number): string {
  if (bytes < 1024) return bytes + 'B'
  if (bytes < 1024 * 1024) return (bytes / 1024).toFixed(1) + 'KB'
  if (bytes < 1024 * 1024 * 1024) return (bytes / 1024 / 1024).toFixed(1) + 'MB'
  return (bytes / 1024 / 1024 / 1024).toFixed(2) + 'GB'
}

/** 带鉴权下载文件（Blob 方式，避免 401）。 */
async function downloadFile(fileId: number, fileName?: string | null) {
  try {
    const blob = await myFileDownloadBlob(fileId)
    const url = URL.createObjectURL(blob)
    const a = document.createElement('a')
    a.href = url
    a.download = fileName || 'file'
    document.body.appendChild(a)
    a.click()
    document.body.removeChild(a)
    URL.revokeObjectURL(url)
  } catch {
    ElMessage.error('文件下载失败')
  }
}

function shortTime(s: string): string {
  const t = new Date(s)
  if (Number.isNaN(t.getTime())) return ''
  return `${t.getMonth() + 1}/${t.getDate()} ${String(t.getHours()).padStart(2, '0')}:${String(
    t.getMinutes(),
  ).padStart(2, '0')}`
}

/** 删除待发送图片（模板曾引用但缺失，补齐避免运行时报错） */
function removeImg(i: number) {
  pendingImgs.value.splice(i, 1)
}

// ---------------- 群管理（仅站长硬身份渲染入口，后端二次校验） ----------------
/** 建群弹窗 */
const createGroupVisible = ref(false)
const newGroupTitle = ref('')
const newGroupMembers = ref<number[]>([])
const groupUserOptions = ref<UserSearchVO[]>([])
const groupUserLoading = ref(false)
const creatingGroup = ref(false)

/** 群成员管理弹窗 */
const manageVisible = ref(false)
const addMemberIds = ref<number[]>([])
const savingMembers = ref(false)

async function searchGroupUsers(kw: string) {
  if (!kw || !kw.trim()) return
  groupUserLoading.value = true
  try {
    const rows = await searchUsers(kw.trim())
    // 去重合并，避免翻页/重复搜索丢选项
    const map = new Map(groupUserOptions.value.map((u) => [u.id, u]))
    for (const u of rows) map.set(u.id, u)
    groupUserOptions.value = [...map.values()]
  } catch {
    /* 拦截器提示 */
  } finally {
    groupUserLoading.value = false
  }
}

function openCreateGroup() {
  newGroupTitle.value = ''
  newGroupMembers.value = []
  groupUserOptions.value = []
  createGroupVisible.value = true
}

async function submitCreateGroup() {
  const title = newGroupTitle.value.trim()
  if (!title) {
    ElMessage.warning('请输入群名')
    return
  }
  if (title.length > 50) {
    ElMessage.warning('群名不能超过 50 字')
    return
  }
  creatingGroup.value = true
  try {
    const detail = await createGroup(title, newGroupMembers.value)
    ElMessage.success('群聊已创建')
    createGroupVisible.value = false
    await loadConversations()
    router.push(`/messages/conv/${detail.id}`)
  } catch {
    /* 拦截器提示 */
  } finally {
    creatingGroup.value = false
  }
}

function openManageMembers() {
  addMemberIds.value = []
  manageVisible.value = true
}

async function submitAddMembers() {
  const cid = activeConvId.value
  if (!cid || addMemberIds.value.length === 0) {
    ElMessage.warning('请先选择要拉入的成员')
    return
  }
  savingMembers.value = true
  try {
    const detail = await addGroupMembers(cid, addMemberIds.value)
    groupDetail.value = detail
    ElMessage.success('成员已更新')
    addMemberIds.value = []
    await loadConversations()
  } catch {
    /* 拦截器提示 */
  } finally {
    savingMembers.value = false
  }
}

async function kickMember(userId: number) {
  const cid = activeConvId.value
  if (!cid) return
  try {
    await ElMessageBox.confirm('确定把该成员移出本群吗？', '移出成员', {
      confirmButtonText: '移出',
      cancelButtonText: '取消',
      type: 'warning',
    })
  } catch {
    return
  }
  try {
    await removeGroupMember(cid, userId)
    ElMessage.success('已移出')
    if (groupDetail.value) {
      groupDetail.value.members = groupDetail.value.members.filter((m) => m.userId !== userId)
    }
    await loadConversations()
  } catch {
    /* 拦截器提示 */
  }
}

async function onLeaveGroup() {
  const cid = activeConvId.value
  if (!cid) return
  try {
    await ElMessageBox.confirm('退出后将不再接收本群消息，确定退群吗？', '退出群聊', {
      confirmButtonText: '退群',
      cancelButtonText: '取消',
      type: 'warning',
    })
  } catch {
    return
  }
  try {
    await leaveGroup(cid)
    ElMessage.success('已退出群聊')
    manageVisible.value = false
    await loadConversations()
    router.push('/messages')
  } catch {
    /* 拦截器提示 */
  }
}

async function onDissolveGroup() {
  const cid = activeConvId.value
  if (!cid) return
  try {
    await ElMessageBox.confirm(
      '解散后该群将从所有成员的会话列表消失，且不能再收发消息（成员与聊天记录仍保留在后台，可由管理员恢复）。确定解散本群吗？',
      '解散群聊',
      {
        confirmButtonText: '解散',
        cancelButtonText: '取消',
        type: 'error',
        confirmButtonClass: 'el-button--danger',
      },
    )
  } catch {
    return
  }
  try {
    await dissolveGroup(cid)
    ElMessage.success('群聊已解散')
    manageVisible.value = false
    await loadConversations()
    router.push('/messages')
  } catch {
    /* 拦截器提示 */
  }
}

// ---- 主题：会话列表时间线 ----
onMounted(async () => {
  await loadConversations()
  await syncFromRoute()
  startPolling()
})

onBeforeUnmount(() => {
  stopPolling()
})

watch(
  () => route.fullPath,
  () => {
    syncFromRoute()
  },
)
</script>

<template>
  <div class="messages-page">
    <div class="msg-layout">
      <!-- 左：会话列表 -->
      <aside class="msg-side">
        <div class="side-head">
          <div class="side-title-row">
            <span class="side-title">
              <el-icon><ChatDotRound /></el-icon>
              私信
            </span>
            <span class="side-notify">
            <el-tooltip content="新消息提示音" placement="bottom" :show-after="400">
              <el-switch
                v-model="soundEnabled"
                size="small"
                inline-prompt
                active-text="音"
                inactive-text="静"
                @change="(v: any) => toggleSound(!!v)"
              />
            </el-tooltip>
            <el-tooltip
              :content="notifySupported ? '页面在后台时弹出系统通知' : '当前浏览器不支持系统通知'"
              placement="bottom"
              :show-after="400"
            >
              <el-switch
                v-model="desktopEnabled"
                size="small"
                inline-prompt
                active-text="通知"
                inactive-text="关"
                :disabled="!notifySupported"
                @change="(v: any) => toggleDesktop(!!v)"
              />
            </el-tooltip>
            <el-tooltip content="测试提醒（响一声 + 弹通知）" placement="bottom" :show-after="400">
              <el-button size="small" text circle @click="testNotify">
                <el-icon><Bell /></el-icon>
              </el-button>
            </el-tooltip>
            </span>
          </div>
          <el-select
            class="side-search"
            filterable
            remote
            clearable
            :remote-method="onSearchUser"
            :loading="searching"
            placeholder="搜索用户开聊…"
            :prefix-icon="Search"
            value-key="id"
            @change="onPickSearched"
          >
            <el-option
              v-for="u in searchOptions"
              :key="u.id"
              :label="userLabel(u)"
              :value="u.id"
            />
          </el-select>
          <el-button
            v-if="isSiteOwner"
            class="side-create-group"
            size="small"
            type="primary"
            plain
            @click="openCreateGroup"
          >
            <el-icon><CirclePlus /></el-icon>
            发起群聊
          </el-button>
        </div>

        <div v-loading="threadsLoading" class="thread-list">
          <div
            v-for="c in conversations"
            :key="c.type + '-' + c.id"
            class="thread-item"
            :class="{
              'is-active':
                (c.type === 'group' && c.id === activeConvId) ||
                (c.type !== 'group' && c.otherUserId === activeUserId),
            }"
            @click="openThread(c)"
          >
            <div class="thread-top">
              <span class="thread-name-wrap">
                <el-icon v-if="c.type === 'group'" class="thread-group-icon" title="群聊"><UserFilled /></el-icon>
                <span v-if="c.type === 'group'" class="thread-name">{{ c.title }}</span>
                <UserName v-else :user-id="c.otherUserId" :name="c.otherRealname || c.otherUsername"
                  class="thread-name" plain no-profile />
                <el-tag v-if="c.type === 'group'" size="small" type="success" effect="plain" class="thread-group-tag">
                  群·{{ c.memberCount }}人
                </el-tag>
                <!-- 未读气泡（红底白字）：点开会话后由列表重拉而清除 -->
                <span v-if="c.unread > 0" class="thread-unread">{{ formatUnread(c.unread) }}</span>
              </span>
              <span class="thread-time">{{ shortTime(c.lastAt || '') }}</span>
            </div>
            <div class="thread-bottom">
              <span class="thread-last">{{ c.lastContent }}</span>
            </div>
          </div>
          <div v-if="!threadsLoading && conversations.length === 0" class="thread-empty">
            还没有会话。<br />搜索用户或从题目页「向老师提问」开始吧～
          </div>
        </div>
      </aside>

      <!-- 右：对话 -->
      <section class="msg-main">
        <template v-if="activeUserId || activeConvId">
          <!-- 单聊头部 -->
          <div v-if="activeMode === 'direct'" class="main-head">
            <UserName :user-id="activeUserId" :name="activeName" class="main-name main-name-link" plain />
            <span v-if="activeThread" class="main-sub">
              与 <UserName :user-id="activeThread.otherUserId" :name="activeThread.otherUsername" plain /> 的私信
            </span>
          </div>
          <!-- 群聊头部 -->
          <div v-else class="main-head group-head">
            <div class="group-head-left">
              <el-icon class="group-head-icon"><UserFilled /></el-icon>
              <span class="main-name">{{ groupTitle }}</span>
              <el-tag size="small" type="success" effect="plain">群聊</el-tag>
              <span class="main-sub">
                {{ groupDetail?.members.length ?? activeConversation?.memberCount ?? '-' }} 名成员 ·
                {{ groupDetail?.myRole === 'owner' ? '我是群主' : '我是成员' }}
              </span>
            </div>
            <div class="group-head-actions">
              <el-button
                v-if="isSiteOwner && isGroupOwner"
                size="small"
                text
                type="primary"
                @click="openManageMembers"
              >
                <el-icon><Plus /></el-icon>成员管理
              </el-button>
              <el-button
                v-if="isSiteOwner && isGroupOwner"
                size="small"
                text
                type="danger"
                @click="onDissolveGroup"
              >
                <el-icon><Warning /></el-icon>解散群聊
              </el-button>
              <el-button
                v-if="!isGroupOwner"
                size="small"
                text
                type="danger"
                @click="onLeaveGroup"
              >
                <el-icon><SwitchButton /></el-icon>退群
              </el-button>
            </div>
          </div>

          <div ref="bodyRef" v-loading="msgLoading" class="dialog-body" @click="onBodyClick">
            <!-- 群聊上拉加载更早历史（游标分页） -->
            <div v-if="activeMode === 'group'" class="history-more">
              <el-button
                v-if="groupHasMore"
                size="small"
                text
                :loading="loadingHistory"
                @click="loadMoreHistory"
              >加载更早的消息</el-button>
              <span v-else-if="messages.length" class="history-end">没有更早的消息了</span>
            </div>
            <div v-if="!msgLoading && messages.length === 0" class="dialog-empty">
              暂无消息，发送第一条吧～
            </div>
            <div
              v-for="m in messages"
              :key="m.id"
              class="bubble-row"
              :class="{ 'is-mine': m.fromId === myId }"
            >
              <div class="bubble">
                <!-- 群聊：气泡上方显示发送者真名（自己的消息不重复显示） -->
                <div v-if="activeMode === 'group' && m.fromId !== myId" class="bubble-sender">
                  <UserName :user-id="m.fromId" :name="senderName(m)" plain />
                </div>
                <div v-if="m.problemId" class="bubble-ref">
                  <router-link :to="problemLink(m)" class="bubble-ref-link">
                    <el-icon><Promotion /></el-icon>
                    {{ problemLabel(m) }}
                  </router-link>
                </div>
                <div v-if="m.content" class="bubble-text">
                  <MarkdownView :content="m.content" :pm-message-id="m.id" />
                </div>
                <div v-if="m.fileId" class="bubble-file">
                  <a class="bubble-file-link" @click.prevent="downloadFile(m.fileId, m.fileName)" href="#">
                    <span class="bubble-file-icon">📎</span>
                    <span class="bubble-file-name">{{ m.fileName }}</span>
                    <span class="bubble-file-size">{{ fileSizeStr(m.fileSize ?? 0) }}</span>
                  </a>
                  <button
                    v-if="canPreviewFile(m.fileName)"
                    type="button"
                    class="bubble-file-preview"
                    @click.prevent.stop="openFilePreview(m.fileId!, m.fileName ?? '')"
                  >预览</button>
                </div>
                <div class="bubble-time">
                  <el-tag
                    v-if="m.reviewStatus === 'pending'"
                    type="warning"
                    size="small"
                    class="bubble-review-tag"
                  >审核中·对方暂不可见</el-tag>
                  <span v-else-if="m.reviewStatus === 'rejected' && m.fromId === myId" class="bubble-review-reason">
                    审核驳回：{{ m.reviewReason || '未记录具体原因' }}
                  </span>
                  <span class="bubble-actions">
                    <button
                      v-if="m.fromId !== myId && !m.pendingReview"
                      type="button"
                      class="bubble-report"
                      title="举报这条私信"
                      @click.stop="reportMessage(m)"
                    >
                      <el-icon><Warning /></el-icon>举报
                    </button>
                  </span>
                  {{ formatDateTime(m.createdAt) }}
                </div>
              </div>
            </div>
          </div>

          <div class="composer">
            <div v-if="pendingProblemId" class="composer-ref">
              引用题目：
              <router-link
                v-if="pendingProblemPid"
                :to="`/problems/${pendingProblemPid}`"
                class="composer-ref-link"
              >
                {{ pendingProblemPid }}
              </router-link>
              <span v-else>#{{ pendingProblemId }}</span>
              <el-button
                text
                size="small"
                type="info"
                @click="
                  () => {
                    pendingProblemId = null
                    pendingProblemPid = null
                  }
                "
              >
                取消引用
              </el-button>
            </div>
            <!-- 待发送图片缩略图（点开放大，右上角×删除） -->
            <div v-if="pendingImgs.length" class="img-strip">
              <div v-for="(url, i) in pendingImgs" :key="i" class="img-thumb">
                <img :src="url" alt="图片" @click="openPreview(url)" />
                <button class="img-del" type="button" title="删除" @click="removeImg(i)">×</button>
              </div>
            </div>
            <!-- 待发送附件（一条消息一个文件） -->
            <div v-if="pendingFile" class="file-strip">
              <div class="file-chip">
                <span class="file-chip-icon">📎</span>
                <span class="file-chip-name">{{ pendingFile.fileName }}</span>
                <span class="file-chip-size">{{ fileSizeStr(pendingFile.sizeBytes) }}</span>
                <button class="file-chip-del" type="button" title="删除" @click="removeFile">×</button>
              </div>
            </div>
            <div class="composer-tools">
              <el-popover v-model:visible="emojiVisible" placement="top-start" :width="360" trigger="click">
                <template #reference>
                  <button class="ctool" type="button" title="表情">😀</button>
                </template>
                <div class="emoji-panel">
                  <el-input
                    v-model="emojiKeyword"
                    size="small"
                    clearable
                    placeholder="搜索表情，如「笑哭」「点赞」「代码」"
                    class="emoji-search"
                  />
                  <div v-if="!emojiKeyword.trim()" class="emoji-tabs">
                    <button
                      v-for="t in emojiTabs"
                      :key="t.key"
                      type="button"
                      class="emoji-tab"
                      :class="{ active: emojiTab === t.key }"
                      @click="switchEmojiTab(t.key)"
                    >{{ t.label }}</button>
                    <button
                      v-if="emojiTab === RECENT_GROUP_KEY && recentEmojis.length > 0"
                      type="button"
                      class="emoji-tab emoji-tab-clear"
                      title="清空最近使用记录"
                      @click="clearRecentEmoji"
                    >清空常用</button>
                  </div>
                  <div v-if="emojiList.length === 0" class="emoji-empty">
                    {{ emojiKeyword.trim() ? '没找到匹配的表情' : '还没用过表情，先挑一个试试' }}
                  </div>
                  <div v-else class="emoji-grid">
                    <button
                      v-for="(e, i) in emojiList"
                      :key="e.char + '-' + i"
                      class="emoji-item"
                      type="button"
                      :title="e.name"
                      @click="insertEmoji(e.char)"
                    >{{ e.char }}</button>
                  </div>
                </div>
              </el-popover>
              <label class="ctool" :class="{ disabled: uploadingImg }" title="发送图片">
                <el-icon><Picture /></el-icon>
                <input type="file" accept="image/*" hidden @change="onPickImage" />
              </label>
              <label class="ctool" :class="{ disabled: uploadingFile }" title="发送附件">
                <el-icon><Paperclip /></el-icon>
                <input type="file" hidden @change="onPickFile" />
              </label>
              <span v-if="uploadingImg" class="ctool-tip">图片上传中…</span>
              <span v-if="uploadingFile" class="ctool-tip">文件上传中…</span>
            </div>
            <el-input
              v-model="input"
              type="textarea"
              :rows="3"
              resize="none"
              :maxlength="pmMax"
              show-word-limit
              placeholder="输入消息，Enter 发送，Shift+Enter 换行；支持表情、图片、Markdown"
              @keydown.enter.exact.prevent="doSend"
              @paste="onPaste"
            />
            <div class="composer-actions">
              <el-button type="primary" :loading="sending" :disabled="pmOver" @click="doSend">发送</el-button>
            </div>
          </div>
        </template>

        <div v-else class="main-empty">
          <el-icon class="main-empty-icon"><ChatDotRound /></el-icon>
          <p>选择左侧会话，或搜索用户发起私信</p>
        </div>
      </section>
    </div>

    <!-- 图片放大预览（宽度按图片实际大小自适应，不撑宽） -->
    <el-dialog
      v-model="previewVisible"
      width="fit-content"
      top="5vh"
      append-to-body
      class="img-preview-dialog"
      :show-close="false"
      align-center
    >
      <img :src="previewUrl" class="img-preview" alt="预览" @click="previewVisible = false" />
    </el-dialog>

    <!-- 私信附件在线预览（PDF / Office / 图片 / 文本 / 代码等，本地渲染） -->
    <FilePreviewDialog v-model="previewDialog" :file="previewTarget" />

    <!-- 建群弹窗（仅站长入口可见） -->
    <el-dialog v-model="createGroupVisible" title="发起群聊" width="460px" append-to-body>
      <el-form label-position="top">
        <el-form-item label="群名（不超过 50 字）">
          <el-input v-model="newGroupTitle" maxlength="50" show-word-limit placeholder="例如：信奥竞赛通知群" />
        </el-form-item>
        <el-form-item label="初始成员（站长本人自动入群，无需勾选）">
          <el-select
            v-model="newGroupMembers"
            multiple
            filterable
            remote
            :remote-method="searchGroupUsers"
            :loading="groupUserLoading"
            placeholder="搜索用户名 / 真名，可多选"
            class="group-member-select"
            value-key="id"
          >
            <el-option
              v-for="u in groupUserOptions"
              :key="u.id"
              :label="userLabel(u)"
              :value="u.id"
            />
          </el-select>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="createGroupVisible = false">取消</el-button>
        <el-button type="primary" :loading="creatingGroup" @click="submitCreateGroup">创建</el-button>
      </template>
    </el-dialog>

    <!-- 群成员管理弹窗（仅站长） -->
    <el-dialog v-model="manageVisible" :title="`成员管理 · ${groupTitle}`" width="500px" append-to-body>
      <div v-if="groupDetail" class="manage-member-list">
        <div v-for="m in groupDetail.members" :key="m.userId" class="manage-member-row">
          <span class="manage-member-name">
            <UserName :user-id="m.userId" :name="m.realname || m.username" plain />
            <span class="manage-member-username">（@<UserName :user-id="m.userId" :name="m.username" plain />）</span>
          </span>
          <el-tag v-if="m.role === 'owner'" size="small" type="warning">群主</el-tag>
          <el-button
            v-else-if="isSiteOwner"
            size="small"
            text
            type="danger"
            @click="kickMember(m.userId)"
          >移出</el-button>
        </div>
      </div>
      <el-divider v-if="isSiteOwner" content-position="left">拉入新成员</el-divider>
      <el-select
        v-if="isSiteOwner"
        v-model="addMemberIds"
        multiple
        filterable
        remote
        :remote-method="searchGroupUsers"
        :loading="groupUserLoading"
        placeholder="搜索用户名 / 真名，可多选"
        class="group-member-select"
        value-key="id"
      >
        <el-option
          v-for="u in groupUserOptions"
          :key="u.id"
          :label="userLabel(u)"
          :value="u.id"
        />
      </el-select>
      <template #footer>
        <el-button @click="manageVisible = false">关闭</el-button>
        <el-button
          v-if="isSiteOwner"
          type="primary"
          :loading="savingMembers"
          :disabled="addMemberIds.length === 0"
          @click="submitAddMembers"
        >拉入所选成员</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.bubble-review-reason {
  color: var(--el-color-danger);
  overflow-wrap: anywhere;
}

.bubble-review-tag {
  margin-right: 6px;
}
.messages-page {
  max-width: 1180px;
  margin: 0 auto;
}

.msg-layout {
  display: flex;
  gap: 16px;
  height: calc(100vh - 64px - 120px);
  min-height: 480px;
}

/* ===== 左栏 ===== */
.msg-side {
  flex-shrink: 0;
  width: 300px;
  display: flex;
  flex-direction: column;
  background-color: var(--oj-surface, var(--oj-bg));
  border: 1px solid var(--oj-border);
  border-radius: 4px;
  overflow: hidden;
}

.side-head {
  padding: 12px 14px;
  border-bottom: 1px solid var(--oj-border);
}

/* 标题行：标题 + 提醒开关 */
.side-title-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  margin-bottom: 10px;
}

.side-notify {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  flex-shrink: 0;
}

.side-notify :deep(.el-switch__core) {
  --el-switch-on-color: var(--oj-accent);
}

.side-title {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 15px;
  font-weight: 600;
  color: var(--oj-text);
  margin-bottom: 0;
}

.side-search {
  width: 100%;
}

.thread-list {
  flex: 1;
  overflow-y: auto;
}

.thread-item {
  padding: 11px 14px;
  border-bottom: 1px dashed var(--oj-border);
  cursor: pointer;
  transition: background-color 0.12s;
}

.thread-item:hover {
  background-color: var(--el-fill-color-light);
}

.thread-item.is-active {
  background-color: var(--el-color-primary-light-9);
}

.thread-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.thread-name-wrap {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  min-width: 0;
}

.thread-name {
  min-width: 0;
  font-size: 14px;
  font-weight: 600;
  color: var(--oj-text);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.thread-name :deep(.user-name-text) {
  overflow: hidden;
  text-overflow: ellipsis;
}

/* 未读气泡：红底白字 */
.thread-unread {
  flex-shrink: 0;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  min-width: 17px;
  height: 17px;
  padding: 0 5px;
  font-size: 11px;
  font-weight: 700;
  line-height: 1;
  color: #fff;
  background-color: #f56c6c;
  border-radius: 999px;
}

.thread-time {
  flex-shrink: 0;
  font-size: 11.5px;
  color: var(--oj-text-muted);
}

.thread-bottom {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-top: 3px;
}

.thread-last {
  flex: 1;
  min-width: 0;
  font-size: 12.5px;
  color: var(--oj-text-secondary);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.thread-badge {
  flex-shrink: 0;
}

.thread-empty {
  padding: 40px 20px;
  text-align: center;
  color: var(--oj-text-muted);
  font-size: 13px;
  line-height: 1.9;
}

/* ===== 右栏 ===== */
.msg-main {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  background-color: var(--oj-surface, var(--oj-bg));
  border: 1px solid var(--oj-border);
  border-radius: 4px;
  overflow: hidden;
}

.main-head {
  flex-shrink: 0;
  padding: 13px 18px;
  border-bottom: 1px solid var(--oj-border);
  display: flex;
  align-items: baseline;
  gap: 10px;
}

.main-name {
  font-size: 15px;
  font-weight: 600;
  color: var(--oj-text);
}
.main-name-link {
  cursor: pointer;
}
.main-name-link:hover {
  color: var(--oj-accent);
  text-decoration: underline;
  text-underline-offset: 2px;
}

.main-sub {
  font-size: 12.5px;
  color: var(--oj-text-muted);
}

.dialog-body {
  flex: 1;
  overflow-y: auto;
  padding: 18px;
}

.dialog-empty {
  padding: 60px 0;
  text-align: center;
  color: var(--oj-text-muted);
  font-size: 13px;
}

.bubble-row {
  display: flex;
  margin-bottom: 14px;
}

.bubble-row.is-mine {
  justify-content: flex-end;
}

.bubble {
  max-width: 72%;
  padding: 8px 12px;
  border: 1px solid var(--oj-border);
  border-radius: 8px;
  background-color: var(--el-fill-color-light);
  color: var(--oj-text);
}

.bubble-row.is-mine .bubble {
  background-color: var(--el-color-primary-light-9);
  border-color: var(--el-color-primary-light-7);
}

.bubble-ref {
  margin-bottom: 6px;
}

.bubble-ref-link {
  display: inline-flex;
  align-items: center;
  gap: 3px;
  padding: 1px 8px;
  font-size: 12px;
  color: var(--oj-accent);
  background-color: var(--el-color-primary-light-8);
  border: 1px solid var(--el-color-primary-light-6);
  border-radius: 999px;
  text-decoration: none;
}

.bubble-text {
  font-size: 14px;
  line-height: 1.6;
  word-break: break-word;
}

/* 气泡内 Markdown：收紧段落/图片间距，避免图片上下多余空行 */
.bubble-text :deep(.markdown-body) {
  font-size: 14px;
  line-height: 1.6;
}
.bubble-text :deep(.markdown-body p) {
  margin: 0;
}
.bubble-text :deep(.markdown-body p + p),
.bubble-text :deep(.markdown-body p + .md-codeblock),
.bubble-text :deep(.markdown-body .md-codeblock + p) {
  margin-top: 6px;
}
.bubble-text :deep(.markdown-body > :first-child) {
  margin-top: 0;
}
.bubble-text :deep(.markdown-body > :last-child) {
  margin-bottom: 0;
}
.bubble-text :deep(.markdown-body img) {
  display: block;
  max-width: 100%;
  height: auto;
  margin: 4px 0;
  border-radius: 4px;
  cursor: zoom-in;
}

/* 图片消息：单张图时给个上限尺寸，避免 flex 容器把图片压成 0 宽/0 高 */
.bubble-row {
  align-items: flex-start;
}
.bubble {
  min-width: 0;
}
.bubble-text :deep(.markdown-body p:only-child > img:only-child) {
  max-height: 320px;
  width: auto;
  object-fit: contain;
}

.bubble-time {
  margin-top: 4px;
  font-size: 11px;
  color: var(--oj-text-muted);
  text-align: right;
}

/* 气泡举报入口：默认淡显，悬浮气泡时清楚（不占位置，不打扰阅读） */
.bubble-actions {
  display: inline-block;
  margin-right: 8px;
  vertical-align: middle;
}
.bubble-report {
  display: inline-flex;
  align-items: center;
  gap: 2px;
  padding: 0 4px;
  font-size: 11px;
  color: var(--oj-text-muted);
  background: transparent;
  border: none;
  border-radius: 3px;
  cursor: pointer;
  opacity: 0.55;
  transition: opacity 0.15s ease, color 0.15s ease;
}
.bubble-row:hover .bubble-report {
  opacity: 1;
}
.bubble-report:hover {
  color: var(--el-color-danger);
}

/* ===== 文件卡片 ===== */
.bubble-file {
  margin-top: 6px;
}

.bubble-file-link {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  padding: 8px 12px;
  background-color: var(--oj-bg);
  border: 1px solid var(--oj-border);
  border-radius: 6px;
  text-decoration: none;
  color: var(--oj-text);
  font-size: 13px;
  transition: all 0.15s ease;
  max-width: 100%;
}

.bubble-file-link:hover {
  border-color: var(--oj-accent);
  color: var(--oj-accent);
}

.bubble-file-icon {
  font-size: 18px;
  flex-shrink: 0;
}

.bubble-file-preview {
  margin-left: 8px;
  padding: 2px 10px;
  font-size: 12px;
  line-height: 20px;
  color: var(--oj-accent);
  background: transparent;
  border: 1px solid var(--oj-accent);
  border-radius: 10px;
  cursor: pointer;
  transition: all 0.15s ease;
  vertical-align: middle;
}

.bubble-file-preview:hover {
  color: #fff;
  background-color: var(--oj-accent);
}

.bubble-file-name {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  max-width: 200px;
  font-weight: 500;
}

.bubble-file-size {
  flex-shrink: 0;
  color: var(--oj-text-muted);
  font-size: 12px;
}

/* ===== 输入区 ===== */
.composer {
  position: relative;
  flex-shrink: 0;
  padding: 12px 18px 16px;
  border-top: 1px solid var(--oj-border);
}

.composer-tools {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-bottom: 8px;
}

.ctool {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 30px;
  height: 30px;
  font-size: 18px;
  line-height: 1;
  color: var(--oj-text-muted);
  background: var(--oj-bg);
  border: 1px solid var(--oj-border);
  border-radius: 6px;
  cursor: pointer;
  transition: all 0.15s ease;
}

.ctool:hover {
  color: var(--oj-accent);
  border-color: var(--oj-accent);
}

.ctool.disabled {
  opacity: 0.5;
  pointer-events: none;
}

.ctool-tip {
  font-size: 12px;
  color: var(--oj-text-muted);
}

.img-strip {
  position: absolute;
  left: 0;
  bottom: 100%;
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  padding: 8px;
  margin-bottom: 6px;
  background: var(--oj-card-bg);
  border: 1px solid var(--oj-border);
  border-radius: 8px;
  box-shadow: 0 4px 16px rgba(0, 0, 0, 0.14);
  z-index: 5;
  max-width: 100%;
}

.composer-tools {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-bottom: 8px;
}

.img-thumb {
  position: relative;
  width: 72px;
  height: 72px;
  border: 1px solid var(--oj-border);
  border-radius: 6px;
  overflow: hidden;
}

.img-thumb img {
  width: 100%;
  height: 100%;
  object-fit: cover;
  cursor: zoom-in;
}

.img-del {
  position: absolute;
  top: 0;
  right: 0;
  width: 18px;
  height: 18px;
  padding: 0;
  font-size: 14px;
  line-height: 1;
  color: #fff;
  background: rgba(0, 0, 0, 0.55);
  border: none;
  border-radius: 0 0 0 6px;
  cursor: pointer;
}

.img-del:hover {
  background: var(--oj-accent);
}

/* ===== 待发送附件条 ===== */
.file-strip {
  position: absolute;
  left: 0;
  bottom: 100%;
  padding: 8px;
  margin-bottom: 6px;
  background: var(--oj-card-bg);
  border: 1px solid var(--oj-border);
  border-radius: 8px;
  box-shadow: 0 4px 16px rgba(0, 0, 0, 0.14);
  z-index: 5;
  max-width: 100%;
}

.file-chip {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  padding: 6px 10px;
  background-color: var(--oj-bg);
  border: 1px solid var(--oj-border);
  border-radius: 6px;
  font-size: 13px;
  color: var(--oj-text);
  position: relative;
}

.file-chip-icon {
  font-size: 16px;
}

.file-chip-name {
  max-width: 200px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-weight: 500;
}

.file-chip-size {
  color: var(--oj-text-muted);
  font-size: 12px;
}

.file-chip-del {
  margin-left: 4px;
  width: 18px;
  height: 18px;
  padding: 0;
  font-size: 14px;
  line-height: 1;
  color: #fff;
  background: rgba(0, 0, 0, 0.55);
  border: none;
  border-radius: 50%;
  cursor: pointer;
  display: inline-flex;
  align-items: center;
  justify-content: center;
}

.file-chip-del:hover {
  background: var(--oj-accent);
}

.img-preview-dialog :deep(.el-dialog) {
  width: auto;
  max-width: 92vw;
  background: transparent;
  box-shadow: none;
}

.img-preview-dialog :deep(.el-dialog__header) {
  display: none;
}

.img-preview-dialog :deep(.el-dialog__body) {
  padding: 0;
}

.img-preview {
  display: block;
  max-width: 82vw;
  max-height: 82vh;
  cursor: zoom-out;
}

.emoji-panel {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.emoji-search {
  margin-bottom: 2px;
}

.emoji-tabs {
  display: flex;
  flex-wrap: wrap;
  gap: 4px;
}

.emoji-tab {
  padding: 3px 9px;
  font-size: 12.5px;
  line-height: 1.4;
  color: var(--oj-text-secondary);
  background: var(--oj-bg);
  border: 1px solid transparent;
  border-radius: 999px;
  cursor: pointer;
  transition: all 0.15s ease;
}

.emoji-tab:hover {
  border-color: var(--oj-border);
}

.emoji-tab-clear {
  margin-left: auto;
  color: var(--oj-text-muted);
}

.emoji-tab-clear:hover {
  color: var(--el-color-danger);
  border-color: var(--el-color-danger);
}

.emoji-tab.active {
  color: var(--oj-accent);
  border-color: var(--oj-accent);
  background: color-mix(in srgb, var(--oj-accent) 10%, transparent);
  font-weight: 600;
}

.emoji-empty {
  padding: 18px 0;
  text-align: center;
  font-size: 13px;
  color: var(--oj-text-muted);
}

.emoji-grid {
  display: grid;
  grid-template-columns: repeat(9, 1fr);
  gap: 2px;
  max-height: 260px;
  overflow-y: auto;
  overflow-x: hidden;
}

.emoji-item {
  font-size: 18px;
  line-height: 1;
  padding: 4px;
  background: transparent;
  border: none;
  border-radius: 4px;
  cursor: pointer;
}

.emoji-item:hover {
  background: var(--oj-bg);
}

.composer-ref {
  display: flex;
  align-items: center;
  gap: 6px;
  margin-bottom: 8px;
  font-size: 12.5px;
  color: var(--oj-text-secondary);
}

.composer-ref-link {
  color: var(--oj-accent);
  text-decoration: none;
}

.composer-actions {
  margin-top: 10px;
  display: flex;
  justify-content: flex-end;
}

/* ===== 空态 ===== */
.main-empty {
  flex: 1;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 12px;
  color: var(--oj-text-muted);
  font-size: 14px;
}

.main-empty-icon {
  font-size: 40px;
  color: var(--oj-border);
}

@media (max-width: 768px) {
  .msg-layout {
    flex-direction: column;
    height: auto;
  }
  .msg-side {
    width: 100%;
  }
  .dialog-body {
    min-height: 320px;
  }
}

/* ===== 群聊增量样式 ===== */
.side-create-group {
  width: 100%;
  margin-top: 8px;
}

.thread-group-icon {
  color: var(--el-color-success);
  flex-shrink: 0;
}

.thread-group-tag {
  flex-shrink: 0;
  transform: scale(0.92);
  transform-origin: left center;
}

.group-head {
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
}

.group-head-left {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  min-width: 0;
}

.group-head-icon {
  color: var(--el-color-success);
  font-size: 18px;
}

.group-head-actions {
  flex-shrink: 0;
  display: inline-flex;
  align-items: center;
  gap: 4px;
}

.history-more {
  text-align: center;
  margin-bottom: 10px;
}

.history-end {
  font-size: 12px;
  color: var(--oj-text-muted);
}

.bubble-sender {
  font-size: 12px;
  font-weight: 600;
  color: var(--oj-text-secondary);
  margin-bottom: 3px;
}

.group-member-select {
  width: 100%;
}

.manage-member-list {
  max-height: 260px;
  overflow-y: auto;
  border: 1px solid var(--oj-border);
  border-radius: 6px;
}

.manage-member-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  padding: 8px 12px;
  border-bottom: 1px dashed var(--oj-border);
}

.manage-member-row:last-child {
  border-bottom: none;
}

.manage-member-name {
  font-size: 13.5px;
  color: var(--oj-text);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.manage-member-username {
  color: var(--oj-text-muted);
  font-weight: 400;
}
</style>
