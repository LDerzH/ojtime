import type { LocationQueryRaw } from 'vue-router'

export const adminReviewLinks = {
  reply: { label: '讨论回复', to: '/admin/reply-reviews' },
  pm: { label: '私信复审', to: '/admin/pm-reviews' },
  report: { label: '举报处理', to: '/admin/reports' },
  realname: { label: '实名审核', to: '/admin/realname' },
  contestAwards: { label: '竞赛奖项审核', to: '/admin/contest-awards', permission: 'award.review' },
  solution: { label: '题解审核', to: '/admin/solution-reviews' },
  avatar: { label: '头像检查', to: '/admin/avatars' },
} as const

export interface AdminLink {
  label: string
  to: string | { path: string; query: LocationQueryRaw }
  permission?: string
  tabs?: AdminLink[]
}

export const adminNavigation: { label: string; links: AdminLink[] }[] = [
  {
    label: '审核',
    links: [
      { label: '内容审核', to: adminReviewLinks.reply.to, tabs: [
        adminReviewLinks.reply,
        adminReviewLinks.pm,
        adminReviewLinks.report,
        adminReviewLinks.solution,
        adminReviewLinks.avatar,
        { label: '规则设置', to: '/admin/content-rules' },
        { label: '敏感词与限流', to: '/admin/sensitive' },
        { label: '字数限制', to: '/admin/content-limits' },
      ] },
      adminReviewLinks.realname,
      adminReviewLinks.contestAwards,
    ],
  },
  {
    label: '教学',
    links: [
      { label: '学习进度', to: '/admin/stats' },
      { label: 'AI 学情助手', to: '/admin/teach-assistant' },
      { label: '校区管理', to: '/admin/campuses', permission: 'campus.manage' },
      { label: '年级与教学班', to: '/admin/grade-clazz' },
      { label: '作业与比赛', to: '/admin/homeworks', tabs: [
        { label: '作业管理', to: '/admin/homeworks' },
        { label: '比赛管理', to: '/admin/contests' },
      ] },
      { label: '题库管理', to: '/admin/problems', tabs: [
        { label: '题目', to: '/admin/problems' },
        { label: '标签', to: '/admin/tags' },
      ] },
      { label: '训练管理', to: '/admin/training', tabs: [
        { label: '普通题单', to: '/admin/training' },
        { label: '闯关训练', to: '/admin/specialty-training' },
      ] },
      { label: '比赛模式', to: '/admin/contest-mode' },
    ],
  },
  {
    label: '用户与风控',
    links: [
      { label: '用户名册', to: '/admin/users' },
      { label: '角色权限', to: '/admin/roles' },
      { label: '禁言管理', to: '/admin/mute' },
      { label: 'AI 作弊记录', to: '/admin/anti-ai' },
      { label: 'AI 通报确认', to: '/admin/anti-ai-broadcasts', permission: 'antiai.broadcast' },
      { label: '私信记录', to: '/admin/pm' },
      { label: 'AI 对话记录', to: '/admin/ai-conversations' },
      { label: 'OJ 积分', to: '/admin/oj-rating' },
      { label: '天梯管理', to: '/admin/ladder', permission: 'ladder.manage' },
    ],
  },
  {
    label: '运营与工具',
    links: [
      { label: '通知发布', to: '/admin/announcements', tabs: [
        { label: '公告', to: '/admin/announcements' },
        { label: '强制通知', to: '/admin/force-notice' },
        { label: '首页横幅', to: '/admin/banners' },
      ] },
      { label: '徽章管理', to: '/admin/badges' },
      { label: '商城商品', to: '/admin/goods' },
      { label: '友链管理', to: '/admin/links' },
      { label: '文件管理', to: '/admin/files' },
      { label: '云剪贴板', to: '/admin/pastes' },
      { label: 'AI 管理', to: '/admin/ai-hub' },
      { label: '我的 AI 配置', to: '/admin/my-ai' },
    ],
  },
  {
    label: '系统',
    links: [
      { label: '站点设置', to: '/admin/settings', tabs: [
        { label: '系统设置', to: '/admin/settings' },
        { label: '功能总览', to: '/admin/features' },
      ] },
      { label: '运行监控', to: '/admin/monitor' },
      { label: '操作审计', to: '/admin/audit' },
      { label: '备份与恢复', to: '/admin/backup' },
      { label: '测评配置', to: '/admin/judge-config' },
    ],
  },
]
