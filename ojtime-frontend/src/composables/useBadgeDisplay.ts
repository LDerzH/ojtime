import { ref } from 'vue'
import { ElMessage } from 'element-plus'
import { setDisplayedBadges } from '@/api/badge'
import { useBadgeStore } from '@/stores/badges'
import { useUserStore } from '@/stores/user'
import type { BadgeVO } from '@/types/api'

/** 名字旁最多佩戴的徽章数（与后端 MAX_DISPLAYED 一致） */
export const MAX_DISPLAYED = 3

/**
 * 徽章佩戴逻辑（152：从「哇点中心」迁移到个人主页徽章墙）。
 *
 * <p>点击已获得的徽章即可佩戴 / 取消佩戴，最多 {@link MAX_DISPLAYED} 枚；
 * 调 {@code PUT /api/badges/displayed} 成功后写回 badge store，
 * 供名字旁（{@link import('@/components/UserName.vue')}）实时刷新。</p>
 */
export function useBadgeDisplay() {
  const userStore = useUserStore()
  const badgeStore = useBadgeStore()
  /** 佩戴请求进行中（用于按钮 loading / 防重复点击） */
  const savingDisplay = ref(false)

  /**
   * 切换某枚徽章的佩戴状态。
   *
   * @param target  被点击的徽章（需含 obtained / displayed）
   * @param current 当前全量徽章定义（含各自 displayed，用于计算目标集合）
   * @returns 成功返回后端最新全量定义；未获得 / 超限 / 失败返回 null
   */
  async function toggleDisplayed(
    target: BadgeVO,
    current: BadgeVO[],
  ): Promise<BadgeVO[] | null> {
    if (!target.obtained) {
      ElMessage.info('先获得这枚徽章才能佩戴哦')
      return null
    }
    const keys = new Set(current.filter((x) => x.displayed).map((x) => x.key))
    if (keys.has(target.key)) {
      keys.delete(target.key)
    } else {
      if (keys.size >= MAX_DISPLAYED) {
        ElMessage.warning(`最多佩戴 ${MAX_DISPLAYED} 枚徽章，请先取消一枚`)
        return null
      }
      keys.add(target.key)
    }
    savingDisplay.value = true
    try {
      const updated = await setDisplayedBadges([...keys])
      const uid = userStore.userInfo?.id
      if (uid) badgeStore.setLocal(uid, updated)
      ElMessage.success('已更新佩戴徽章')
      return updated
    } catch {
      // 错误提示由 request 拦截器统一弹出
      return null
    } finally {
      savingDisplay.value = false
    }
  }

  return { savingDisplay, toggleDisplayed, MAX_DISPLAYED }
}
