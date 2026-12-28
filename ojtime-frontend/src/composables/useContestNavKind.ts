import { ref } from 'vue'

/**
 * 当前详情页/榜单页所属的真实类型（homework / contest）。
 * 用于在访问旧的 /contests/:id 或 /contests/:id/ranking 链接时，
 * 顶部导航仍能准确高亮「作业」或「比赛」。
 */
export const activeContestNavKind = ref<'contest' | 'homework' | null>(null)
