import { shallowRef } from 'vue'
import { createRouter, createWebHistory } from 'vue-router'
import type { RouteLocationNormalized, RouteRecordRaw } from 'vue-router'
import { useUserStore } from '@/stores/user'
import { useSettingsStore } from '@/stores/settings'
import { useFeaturesStore } from '@/stores/features'

import { USER_DIRECTORY_PERMISSIONS, AI_MANAGEMENT_PERMISSIONS } from '@/constants/adminPermissions'

function redirectAdminTab(destinations: Readonly<Record<string, string>>) {
  return ({ query: { tab, ...query }, hash }: Pick<RouteLocationNormalized, 'query' | 'hash'>) => ({
    path: typeof tab === 'string' && Object.hasOwn(destinations, tab) ? destinations[tab] : '/admin',
    query,
    hash,
  })
}

const routes: RouteRecordRaw[] = [
  {
    path: '/login',
    name: 'login',
    component: () => import('@/views/Login.vue'),
    meta: { title: '登录', public: true },
  },
  {
    // 邮件重置密码页（公开；带 ?token=xxx）
    path: '/reset-password',
    name: 'reset-password',
    component: () => import('@/views/ResetPassword.vue'),
    meta: { title: '重置密码', public: true },
  },
  {
    // 151 邮箱修改验证结果页（公开；带 ?token=xxx，用户可能未登录/换设备点邮件链接）
    path: '/verify-email',
    name: 'verify-email',
    component: () => import('@/views/VerifyEmail.vue'),
    meta: { title: '邮箱验证', public: true },
  },
  {
    // 136 文件分享下载页（公开；无需登录）。路由守卫按 meta.public 直接放行。
    path: '/s/:token',
    name: 'share-download',
    component: () => import('@/views/ShareDownload.vue'),
    meta: { title: '文件分享', public: true },
  },
  {
    path: '/contests/:id/arena',
    name: 'contest-arena',
    component: () => import('@/views/contest/ContestArena.vue'),
    meta: { title: '竞赛工作区' },
  },
  {
    path: '/',
    component: () => import('@/layouts/Layout.vue'),
    redirect: '/dashboard',
    children: [
      {
        path: 'dashboard',
        name: 'dashboard',
        component: () => import('@/views/Dashboard.vue'),
        // 146：首页对未登录游客开放浏览（守卫按 meta.public 直接放行）
        meta: { title: '首页', public: true, guestOpen: true },
      },
      {
        path: 'attendance',
        name: 'clazz-attendance',
        component: () => import('@/views/ClazzAttendance.vue'),
        // 考勤管理仅教师/管理员可见；学生只在教师发起签到时通过强制弹窗签到
        meta: { title: '班级考勤', perm: ['identity.teacher', 'identity.admin'] },
      },
      // ---- 题库 ----
      {
        path: 'problems',
        name: 'problem-list',
        component: () => import('@/views/problem/ProblemList.vue'),
        // 146：题库列表对游客开放
        meta: { title: '题库', public: true, guestOpen: true },
      },
      {
        path: 'problems/:pid',
        name: 'problem-detail',
        component: () => import('@/views/problem/ProblemDetail.vue'),
        // 146：题面对游客开放（提交页 problems/:pid/submit 不放开）
        meta: { title: '题目详情', public: true, guestOpen: true },
      },
      {
        // 题目附件在线预览（Markdown 公式在线渲染 / 图片直显），与题面一样对游客开放
        path: 'problems/:pid/attachment/:aid',
        name: 'problem-attachment-preview',
        component: () => import('@/views/problem/AttachmentPreview.vue'),
        meta: { title: '附件预览', public: true, guestOpen: true },
      },
      {
        path: 'problems/:pid/submit',
        name: 'problem-submit',
        component: () => import('@/views/problem/Submit.vue'),
        // 146：提交页不放开，游客点「提交」由页面内跳登录
        meta: { title: '提交代码' },
      },
      // ---- 提交记录 ----
      {
        path: 'records',
        name: 'record-list',
        component: () => import('@/views/record/MyRecords.vue'),
        meta: { title: '我的提交' },
      },
      {
        // 136 「我的文件」私人文件柜（登录即可，学生可见）
        path: 'my-files',
        name: 'my-files',
        component: () => import('@/views/myfiles/MyFiles.vue'),
        meta: { title: '我的文件' },
      },
      {
        path: 'my-files/:id(\\d+)',
        name: 'my-file-reference',
        component: () => import('@/views/myfiles/MyFileReference.vue'),
        meta: { title: '文件预览', public: true },
      },
      // ---- 云剪贴板（157，仿洛谷 Luogu Paste）----
      {
        path: 'paste',
        name: 'paste-list',
        component: () => import('@/views/paste/PasteList.vue'),
        meta: { title: '云剪贴板' },
      },
      {
        // 新建（需登录）；必须放在 /paste/:shortId 之前，避免被参数路由吞掉
        path: 'paste/new',
        name: 'paste-new',
        component: () => import('@/views/paste/PasteDetail.vue'),
        meta: { title: '新建剪贴板' },
      },
      {
        // 查看单条：public 匿名可读（meta.public 守卫直接放行；私有由后端判定 404）
        path: 'paste/:shortId',
        name: 'paste-detail',
        component: () => import('@/views/paste/PasteDetail.vue'),
        meta: { title: '云剪贴板', public: true },
      },
      {
        path: 'records/:id',
        name: 'record-detail',
        component: () => import('@/views/record/SubmitResult.vue'),
        meta: { title: '提交详情' },
      },
      // ---- 比赛/作业 ----
      {
        path: 'homework',
        name: 'homework-list',
        component: () => import('@/views/contest/ContestList.vue'),
        meta: { title: '作业', kind: 'homework' },
      },
      {
        path: 'homework/:id/ranking',
        name: 'homework-ranking',
        component: () => import('@/views/contest/ContestRanking.vue'),
        meta: { title: '作业榜单', kind: 'homework' },
      },
      {
        path: 'homework/:id',
        name: 'homework-detail',
        component: () => import('@/views/contest/ContestDetail.vue'),
        meta: { title: '作业详情', kind: 'homework' },
      },
      { path: 'homeworks', redirect: '/homework' },
      { path: 'homeworks/:id/ranking', redirect: (to) => `/homework/${to.params.id}/ranking` },
      { path: 'homeworks/:id', redirect: (to) => `/homework/${to.params.id}` },
      {
        path: 'contests',
        name: 'contest-list',
        component: () => import('@/views/contest/ContestList.vue'),
        meta: { title: '比赛', kind: 'contest' },
      },
      {
        path: 'contests/:id/ranking',
        name: 'contest-ranking',
        component: () => import('@/views/contest/ContestRanking.vue'),
        meta: { title: '比赛榜单' },
      },
      {
        path: 'contests/:id',
        name: 'contest-detail',
        component: () => import('@/views/contest/ContestDetail.vue'),
        meta: { title: '比赛详情' },
      },
      // 测试站专用：个人训练入口开启（生产站仍保持隐藏）
      { path: 'journey', name: 'personal-journey', component: () => import('@/views/Journey.vue'), meta: { title: '个人训练', requiresAuth: true } },
      // ---- 题单（旧 training，仅对外文案改叫「题单」）----
      {
        path: 'specialty-training/:id(\\d+)?',
        name: 'specialty-training',
        component: () => import('@/views/training/SpecialtyTraining.vue'),
        meta: { title: '专项训练', siteModule: 'specialtyTraining.enabled' },
      },
      {
        path: 'admin/specialty-training/:id(\\d+)?',
        name: 'admin-specialty-training',
        component: () => import('@/views/training/SpecialtyTraining.vue'),
        meta: { title: '专项训练管理', perm: 'training.create', siteModule: 'specialtyTraining.enabled' },
      },
      {
        path: 'training',
        name: 'training-list',
        component: () => import('@/views/training/TrainingList.vue'),
        meta: { title: '题单' },
      },
      {
        path: 'training/:id',
        name: 'training-detail',
        component: () => import('@/views/training/TrainingDetail.vue'),
        meta: { title: '题单详情' },
      },
      // ---- 公告 ----
      {
        path: 'announcements',
        name: 'announcement-list',
        component: () => import('@/views/announcement/AnnouncementList.vue'),
        // 146：公告列表对游客开放
        meta: { title: '公告', public: true, guestOpen: true },
      },
      {
        path: 'announcements/:id',
        name: 'announcement-detail',
        component: () => import('@/views/announcement/AnnouncementDetail.vue'),
        // 146：公告详情对游客开放
        meta: { title: '公告详情', public: true, guestOpen: true },
      },
      // ---- 讨论区 ----
      {
        path: 'discussions',
        name: 'discussion-list',
        component: () => import('@/views/discussion/DiscussionList.vue'),
        meta: { title: '讨论' },
      },
      {
        path: 'discussions/:id',
        name: 'discussion-detail',
        component: () => import('@/views/discussion/DiscussionDetail.vue'),
        meta: { title: '讨论详情' },
      },
      // ---- 题解（独立模块） ----
      {
        path: 'solutions',
        name: 'solution-list',
        component: () => import('@/views/solution/SolutionList.vue'),
        meta: { title: '题解' },
      },
      {
        path: 'solutions/:id',
        name: 'solution-detail',
        component: () => import('@/views/solution/SolutionDetail.vue'),
        meta: { title: '题解详情' },
      },
      {
        path: 'ranking',
        name: 'ranking',
        component: () => import('@/views/Ranking.vue'),
        meta: { title: '排行榜' },
      },
      {
        path: 'duels',
        component: () => import('@/layouts/DuelLayout.vue'),
        children: [
          {
            path: '/ladder',
            name: 'ladder',
            component: () => import('@/views/Ladder.vue'),
            meta: { title: '天梯' },
          },
          {
            path: '',
            name: 'duels',
            component: () => import('@/views/Duels.vue'),
            meta: { title: '双人对战' },
          },
          {
            path: 'history',
            name: 'duel-history',
            component: () => import('@/views/Duels.vue'),
            meta: { title: '对战记录' },
          },
        ],
      },
      // ---- 状态页（入口在页脚） ----
      {
        path: 'status',
        name: 'status',
        component: () => import('@/views/Status.vue'),
        meta: { title: '状态' },
      },
      // ---- 友链（公开可读，入口在页脚） ----
      {
        path: 'links',
        name: 'friend-links',
        component: () => import('@/views/FriendLinks.vue'),
        meta: { title: '友链', public: true },
      },
      // ---- 个人主页 ----
      {
        path: 'user/:id',
        name: 'user-profile',
        component: () => import('@/views/user/UserProfile.vue'),
        meta: { title: '个人主页' },
      },
      // ---- 修改个人资料（151，登录可见）----
      {
        path: 'settings/profile',
        name: 'profile-settings',
        component: () => import('@/views/settings/ProfileSettings.vue'),
        meta: { title: '修改个人资料' },
      },
      {
        path: 'contest-awards',
        name: 'contest-awards',
        component: () => import('@/views/award/ContestAwards.vue'),
        meta: { title: '竞赛奖项认证', siteModule: 'contestAward.enabled' },
      },
      // ---- 实名认证（用户侧）----
      {
        path: 'realname',
        name: 'realname',
        component: () => import('@/views/realname/RealnameApply.vue'),
        meta: { title: '实名认证' },
      },
      // ---- 私信 / 答疑 ----
      {
        path: 'messages',
        name: 'message-center',
        component: () => import('@/views/message/Messages.vue'),
        meta: { title: '消息', perm: 'message.send' },
      },
      {
        path: 'messages/:userId',
        name: 'message-thread',
        component: () => import('@/views/message/Messages.vue'),
        meta: { title: '消息', perm: 'message.send' },
      },
      {
        path: 'messages/conv/:convId',
        name: 'message-conversation',
        component: () => import('@/views/message/Messages.vue'),
        meta: { title: '消息', perm: 'message.send' },
      },
      // ---- AI 答疑 ----
      {
        path: 'ai',
        name: 'ai-chat',
        component: () => import('@/views/ai/AiChat.vue'),
        meta: { title: 'AI 答疑', perm: 'ai.use' },
      },
      // ---- 个性化学习规划（学生端，权限点 plan.use）----
      // 2026-11-18 模块未上线，路由同步摘除（视图保留 src/views/plan），后端部署齐后恢复
      // {
      //   path: 'plan/today',
      //   name: 'plan-today',
      //   component: () => import('@/views/plan/PlanToday.vue'),
      //   meta: { title: '今日任务', perm: 'plan.use' },
      // },
      // {
      //   path: 'plan/my-map',
      //   name: 'plan-my-map',
      //   component: () => import('@/views/plan/MyMap.vue'),
      //   meta: { title: '我的知识点地图', perm: 'plan.use' },
      // },
      // ---- 哇点 / 商城 ----
      {
        path: 'coin',
        name: 'coin-center',
        component: () => import('@/views/coin/CoinCenter.vue'),
        // 153：哇点中心入口/页面随班级商城开关联动；禁用班级学生访问将被守卫挡回首页
        meta: { title: '哇点中心', feature: 'shop' },
      },
      {
        path: 'shop',
        name: 'shop',
        component: () => import('@/views/shop/Shop.vue'),
        // 阶段68：依赖班级功能开关 shop；禁用班级的学生看不到入口，直接访问也会被守卫挡回
        meta: { title: '商城', feature: 'shop' },
      },
      // ---- 管理（仅教师/管理员） ----
      {
        // 管理控制台：任一管理权限即可进入（守卫特判 __any_admin__）
        path: 'admin',
        name: 'admin-home',
        component: () => import('@/views/admin/AdminHome.vue'),
        meta: { title: '管理', perm: '__any_admin__' },
      },
      {
        path: 'admin/problems',
        name: 'admin-problems',
        component: () => import('@/views/admin/ProblemManage.vue'),
        meta: { title: '题目管理', perm: ['problem.create', 'problem.contribute.campus', 'problem.data.campus'] },
      },
      { path: 'admin/problem-360/:id', redirect: '/admin/problems' },
      {
        path: 'admin/homework',
        name: 'admin-homeworks',
        component: () => import('@/views/admin/ContestManage.vue'),
        meta: { title: '作业管理', perm: 'contest.create', kind: 'homework' },
      },
      { path: 'admin/homeworks', redirect: '/admin/homework' },
      {
        path: 'admin/contests',
        name: 'admin-contests',
        component: () => import('@/views/admin/ContestManage.vue'),
        meta: { title: '比赛管理', perm: 'contest.create', kind: 'contest' },
      },
      {
        path: 'admin/clazz',
        name: 'admin-clazz',
        component: () => import('@/views/admin/ClazzManage.vue'),
        meta: { title: '班级管理', perm: 'clazz.create' },
      },
      {
        path: 'admin/training',
        name: 'admin-training',
        component: () => import('@/views/admin/TrainingManage.vue'),
        meta: { title: '题单管理', perm: 'training.create' },
      },
      {
        path: 'admin/stats',
        name: 'admin-stats',
        component: () => import('@/views/admin/StatsBoard.vue'),
        meta: { title: '进度看板', perm: 'stats.view' },
      },
      {
        // 数据健康（P1 数据地基 D11）：知识点/难度/题解覆盖率 + 自动化门禁
        path: 'admin/data-health',
        name: 'admin-data-health',
        component: () => import('@/views/admin/DataHealth.vue'),
        meta: { title: '数据健康', perm: 'stats.view' },
      },
      {
        // 兼容旧书签：原只读「标签库」页已并入「标签管理」，旧链接重定向过去。
        path: 'admin/tag-library',
        redirect: '/admin/tags',
      },
      {
        // 标签管理：规范标签库四维度浏览 + 增删改标签 / 别名 / 挂题 / 导入导出（管理员可写，教师只读）。
        // （原只读页 TagLibrary.vue / /admin/tag-library 已删除，功能被本页完全覆盖）
        path: 'admin/tags',
        name: 'admin-tags',
        component: () => import('@/views/admin/TagManage.vue'),
        meta: { title: '标签管理', perm: 'problem.tag' },
      },
      {
        path: 'admin/users',
        name: 'admin-users',
        component: () => import('@/views/admin/UserManage.vue'),
        meta: { title: '用户名册', perm: USER_DIRECTORY_PERMISSIONS },
      },
      {
        path: 'admin/contest-mode',
        name: 'admin-contest-mode',
        component: () => import('@/views/admin/ContestModeManage.vue'),
        meta: { title: '比赛模式', perm: 'user.manage' },
      },
      {
        path: 'admin/contest-awards',
        name: 'admin-contest-awards',
        component: () => import('@/views/award/ContestAwards.vue'),
        props: { reviewing: true },
        meta: { title: '竞赛奖项审核', perm: 'award.review', siteModule: 'contestAward.enabled' },
      },
      {
        path: 'admin/realname',
        name: 'admin-realname',
        component: () => import('@/views/admin/RealnameReview.vue'),
        meta: { title: '实名审核', perm: 'realname.review' },
      },
      {
        path: 'admin/grades',
        name: 'admin-grades',
        component: () => import('@/views/admin/GradeManage.vue'),
        meta: { title: '年级管理', perm: 'grade.manage' },
      },
      {
        // 多校区（P1）：校区设置（新增/编辑/停用/删除）
        path: 'admin/campuses',
        name: 'admin-campuses',
        component: () => import('@/views/admin/CampusManage.vue'),
        meta: { title: '校区管理', perm: 'campus.manage' },
      },
      {
        // 「年级班级」合并页：年级字典 + 教学班 Tab。
        // perm 用数组：持有 grade.manage 或 clazz.create 任一即可进入（两个 Tab 各自按权限显隐按钮）。
        path: 'admin/grade-clazz',
        name: 'admin-grade-clazz',
        component: () => import('@/views/admin/GradeClazzManage.vue'),
        meta: { title: '年级班级', perm: ['grade.manage', 'clazz.create'] },
      },
      {
        path: 'admin/roles',
        name: 'admin-roles',
        component: () => import('@/views/admin/RoleManage.vue'),
        meta: { title: '角色管理', perm: 'role.manage' },
      },
      {
        path: 'admin/announcements',
        name: 'admin-announcements',
        component: () => import('@/views/admin/AnnouncementManage.vue'),
        meta: { title: '公告管理', perm: 'announcement.manage' },
      },
      {
        path: 'admin/banners',
        name: 'admin-banners',
        component: () => import('@/views/admin/BannerManage.vue'),
        meta: { title: '横幅管理', perm: 'banner.manage' },
      },
      {
        // 137 拆分：图床文件（file_object）+ 用户文件（user_file）合并为「文件管理」页
        path: 'admin/files',
        name: 'admin-files',
        component: () => import('@/views/admin/FileHub.vue'),
        meta: { title: '文件管理', perm: 'file.manage' },
      },
      // ---- 个性化学习规划（教练端）----
      // 2026-11-18 plan 模块未整体上线，管理后台三个入口与路由同步摘除（视图保留 src/views/admin/plan），后端部署齐后恢复
      // {
      //   // 知识点维护：持 kp.manage 可写；仅持 board.view 也允许进入只读查看
      //   path: 'admin/plan/kps',
      //   name: 'admin-plan-kps',
      //   component: () => import('@/views/admin/plan/KpManage.vue'),
      //   meta: { title: '知识点维护', perm: ['plan.kp.manage', 'plan.board.view'] },
      // },
      // {
      //   path: 'admin/plan/label',
      //   name: 'admin-plan-label',
      //   component: () => import('@/views/admin/plan/ProblemLabel.vue'),
      //   meta: { title: '题目标注', perm: 'plan.label.manage' },
      // },
      // {
      //   path: 'admin/plan/board',
      //   name: 'admin-plan-board',
      //   component: () => import('@/views/admin/plan/CoachBoard.vue'),
      //   meta: { title: '班级掌握看板', perm: 'plan.board.view' },
      // },
      {
        // 阶段211 内容复审：回复命中审核后隐藏，AI 复审 + 人工确认
        path: 'admin/reply-reviews',
        name: 'admin-reply-reviews',
        component: () => import('@/views/admin/ReplyReview.vue'),
        meta: { title: '讨论回复复审', perm: ['discuss.moderate', 'discuss.review.campus'] },
      },
      {
        // 阶段212 私信复审：按年级送审的私信命中后拦截，AI 复审 + 人工确认
        path: 'admin/pm-reviews',
        name: 'admin-pm-reviews',
        component: () => import('@/views/admin/PmReview.vue'),
        meta: { title: '私信复审', perm: 'discuss.moderate' },
      },
      {
        path: 'admin/solution-reviews',
        name: 'admin-solution-reviews',
        component: () => import('@/views/solution/SolutionReview.vue'),
        props: { inline: true },
        meta: { title: '题解审核', perm: ['solution.moderate', 'solution.review.campus'] },
      },
      {
        // 阶段207 头像审核（被动）：上传即展示，管理员事后主动检查、不合格下架
        path: 'admin/avatars',
        name: 'admin-avatars',
        component: () => import('@/views/admin/AvatarAudit.vue'),
        meta: { title: '头像审核', perm: 'user.view' },
      },
      {
        // 旧「用户文件」入口重定向到合并页（保留书签兼容）
        path: 'admin/user-files',
        redirect: '/admin/files',
      },
      {
        path: 'admin/links',
        name: 'admin-links',
        component: () => import('@/views/admin/LinkManage.vue'),
        meta: { title: '友链管理', perm: 'link.manage' },
      },
      {
        path: 'admin/reports',
        name: 'admin-reports',
        component: () => import('@/views/admin/ReportManage.vue'),
        meta: { title: '举报处理', perm: ['content.moderate', 'content.review.campus'] },
      },
      {
        path: 'admin/goods',
        name: 'admin-goods',
        component: () => import('@/views/admin/GoodsManage.vue'),
        meta: { title: '商品管理', perm: 'coin.manage' },
      },
      {
        path: 'admin/badges',
        name: 'admin-badges',
        component: () => import('@/views/admin/BadgeManage.vue'),
        meta: { title: '徽章管理', perm: 'badge.manage' },
      },
      {
        path: 'admin/settings',
        name: 'admin-settings',
        component: () => import('@/views/admin/SettingManage.vue'),
        meta: { title: '系统设置', perm: 'system.setting' },
      },
      {
        // 站长设置：仅站点所有者（is_owner）可进入，不入权限表、不进后台菜单
        path: 'admin/owner-settings',
        name: 'admin-owner-settings',
        component: () => import('@/views/admin/OwnerSettings.vue'),
        meta: { title: '站长设置', ownerOnly: true },
      },
      {
        // 测评配置：判题器运行参数（仅站点所有者，与系统工具同区）
        path: 'admin/judge-config',
        name: 'admin-judge-config',
        component: () => import('@/views/admin/JudgeConfig.vue'),
        meta: { title: '测评配置', ownerOnly: true },
      },
      {
        path: 'admin/ladder',
        name: 'admin-ladder',
        component: () => import('@/views/admin/LadderManage.vue'),
        meta: { title: '天梯管理', perm: 'ladder.manage' },
      },
      {
        path: 'admin/oj-rating',
        name: 'admin-oj-rating',
        component: () => import('@/views/admin/OjRatingManage.vue'),
        meta: { title: 'OJ 积分', perm: 'system.setting' },
      },
      {
        // 2026-11-20：教师个人 AI 配置独立页（不再共享站点 AI）
        path: 'admin/my-ai',
        name: 'admin-my-ai',
        component: () => import('@/views/admin/MyAiConfigPage.vue'),
        meta: { title: '我的 AI 配置', perm: ['identity.teacher', 'identity.admin'] },
      },
      {
        // 2026-12-24：教师 AI 学情助手（用教师自己的 AI 配置只读查看名下学生提交）
        path: 'admin/teach-assistant',
        name: 'admin-teach-assistant',
        component: () => import('@/views/admin/TeacherAssistant.vue'),
        meta: { title: 'AI 学情助手', perm: ['identity.teacher', 'identity.admin'] },
      },
      {
        // AI 造题（172）已于 2026-12-26 下线：旧链接重定向到首页（保留书签兼容）
        path: 'admin/ai-maker',
        redirect: '/dashboard',
      },
      {
        // 审计日志 + 审计告警 合并为「审计」页
        path: 'admin/audit',
        name: 'admin-audit',
        component: () => import('@/views/admin/AuditHub.vue'),
        meta: { title: '审计', perm: 'system.audit' },
      },
      {
        // 旧「审计日志」入口重定向到合并页（保留书签兼容）
        path: 'admin/audit-logs',
        redirect: '/admin/audit',
      },
      {
        // 旧「审计告警」入口重定向到合并页（保留书签兼容）
        path: 'admin/audit-alerts',
        redirect: '/admin/audit',
      },
      {
        // 阶段100：备份 / 恢复（数据库全量备份的查看、下载、删除、恢复）
        path: 'admin/backup',
        name: 'admin-backup',
        component: () => import('@/views/admin/BackupManage.vue'),
        meta: { title: '备份 / 恢复', perm: 'system.backup' },
      },
      {
        // 阶段100：运行监控（JVM / CPU / 内存 / 磁盘 / 连接池 / 在线）
        path: 'admin/monitor',
        name: 'admin-monitor',
        component: () => import('@/views/admin/Monitor.vue'),
        meta: { title: '运行监控', perm: 'system.monitor' },
      },
      {
        path: 'admin/user-risk',
        redirect: redirectAdminTab({ pm: '/admin/pm', mute: '/admin/mute', ai: '/admin/ai-conversations' }),
      },
      {
        // 强制弹窗通知（教师/管理员群发，用户必须确认）
        path: 'admin/force-notice',
        name: 'admin-force-notice',
        component: () => import('@/views/admin/ForceNoticeManage.vue'),
        meta: { title: '强制通知', perm: 'force.notice.send' },
      },
      {
        path: 'admin/pm',
        name: 'admin-pm',
        component: () => import('@/views/admin/PmManage.vue'),
        meta: { title: '私信记录', perm: 'pm.view' },
      },
      {
        path: 'admin/mute',
        name: 'admin-mute',
        component: () => import('@/views/admin/MuteManage.vue'),
        meta: { title: '禁言管理', perm: ['mute.view', 'mute.apply', 'mute.lift'] },
      },
      {
        path: 'admin/ai-conversations',
        name: 'admin-ai-conversations',
        component: () => import('@/views/admin/AiManage.vue'),
        meta: { title: 'AI 对话记录', perm: 'ai.manage' },
      },
      {
        // 敏感词过滤 + 自动禁言（词库 / 豁免词 / 命中日志 / 统计 / 策略）
        path: 'admin/sensitive',
        name: 'admin-sensitive',
        component: () => import('@/views/admin/SensitiveManage.vue'),
        meta: { title: '敏感词管理', perm: 'system.sensitive' },
      },
      {
        path: 'admin/anti-ai',
        name: 'admin-anti-ai',
        component: () => import('@/views/admin/AntiAiManage.vue'),
        meta: { title: 'AI作弊记录', perm: 'antiai.view' },
      },
      {
        path: 'admin/anti-ai-broadcasts',
        name: 'admin-anti-ai-broadcasts',
        component: () => import('@/views/admin/AntiAiBroadcastManage.vue'),
        meta: { title: 'AI通报确认', perm: 'antiai.broadcast' },
      },
      {
        path: 'admin/review-todo',
        redirect: redirectAdminTab({
          reply: '/admin/reply-reviews', pm: '/admin/pm-reviews',
          avatar: '/admin/avatars', report: '/admin/reports',
        }),
      },
      { path: 'admin/user-360/:id', redirect: '/admin/users' },
      // —— 三大合并入口（Tab 聚合页） ——
      {
        // AI 管理：AI 答疑配置（AI 造题已于 2026-12-26 下线）
        path: 'admin/ai-hub',
        name: 'admin-ai-hub',
        component: () => import('@/views/admin/AiHub.vue'),
        meta: { title: 'AI 管理', perm: AI_MANAGEMENT_PERMISSIONS },
      },
      {
        path: 'admin/audit-center',
        redirect: redirectAdminTab({
          report: '/admin/reports', risk: '/admin/user-risk', sensitive: '/admin/sensitive',
          paste: '/admin/pastes', antiai: '/admin/anti-ai', limit: '/admin/content-limits',
        }),
      },
      {
        path: 'admin/content-rules',
        name: 'admin-content-rules',
        component: () => import('@/views/admin/ContentRules.vue'),
        meta: { title: '自动审核配置', perm: 'system.setting' },
      },
      {
        path: 'admin/content-limits',
        name: 'admin-content-limits',
        component: () => import('@/views/admin/ContentLimits.vue'),
        meta: { title: '字数限制', perm: 'system.setting' },
      },
      {
        path: 'admin/pastes',
        name: 'admin-pastes',
        component: () => import('@/views/admin/PasteManage.vue'),
        meta: { title: '云剪贴板', perm: 'paste.manage' },
      },
      {
        path: 'admin/system-tools',
        redirect: redirectAdminTab({
          monitor: '/admin/monitor', audit: '/admin/audit', backup: '/admin/backup', features: '/admin/features',
        }),
      },
      {
        path: 'admin/features',
        name: 'admin-features',
        component: () => import('@/components/admin/FeaturesPanel.vue'),
        meta: { title: '功能总览', ownerOnly: true },
      },
    ],
  },
  // 未匹配路由兜底跳首页
  {
    path: '/:pathMatch(.*)*',
    redirect: '/dashboard',
  },
]

/** sessionStorage 里保存「各页面返回时要还原的滚动位置」的 key 前缀 */
const RESTORE_KEY = 'oj:restore-scroll:'

// 页面刷新不触发路由守卫。只保留本标签页最近一次离开的列表位置。
const reloadKey = RESTORE_KEY + 'reload'
window.addEventListener('pagehide', () => {
  const el = document.querySelector<HTMLElement>('.layout-main')
  try {
    if (el?.querySelector('.list-pager-top')) {
      sessionStorage.setItem(reloadKey, JSON.stringify({ path: location.pathname, top: el.scrollTop }))
    } else {
      sessionStorage.removeItem(reloadKey)
    }
  } catch { /* 浏览器禁用存储时仍可按 URL 恢复页码 */ }
})

function takeReloadPosition() {
  try {
    const saved = sessionStorage.getItem(reloadKey)
    sessionStorage.removeItem(reloadKey)
    const navigation = performance.getEntriesByType('navigation')[0] as PerformanceNavigationTiming | undefined
    if (saved && navigation?.type === 'reload') {
      const { path, top } = JSON.parse(saved)
      if (path === location.pathname && Number.isFinite(top)) return Number(top)
    }
  } catch { /* 无可用记录 */ }
}

const router = createRouter({
  history: createWebHistory(),
  routes,
  /**
   * 滚动行为：浏览器前进/后退时还原到原滚动位置，新导航滚到顶部。
   *
   * 注意：本项目的滚动容器是 Layout.vue 里的 .layout-main（声明了 overflow:auto），
   * 不是 window。vue-router 的 scrollBehavior 默认操作 window，这里改回操作该容器。
   *
   * 双保险：除了 vue-router 给的 savedPosition，我们自己也在 sessionStorage 里
   * 按 path 存一份滚动位置（见 saveScrollNow / RESTORE_KEY），因为：
   * - 某些浏览器/场景下 savedPosition 不可靠（会早于数据渲染、或被 0 覆盖）
   * - 组件内没有 KeepAlive，返回时列表会重建，高度需要等数据回来
   */
  scrollBehavior(to, from, savedPosition) {
    const reloadTop = !from.matched.length ? takeReloadPosition() : undefined
    if (to.path === from.path && reloadTop == null) return false
    if (!savedPosition && reloadTop == null) return { left: 0, top: 0 }

    let target = reloadTop ?? savedPosition?.top ?? 0
    if (reloadTop == null) {
      try {
        const saved = sessionStorage.getItem(RESTORE_KEY + to.path)
        if (saved != null && Number.isFinite(Number(saved))) target = Number(saved)
      } catch { /* 使用浏览器提供的位置 */ }
    }

    // 列表数据可能晚于页面框架加载。用户已经开始滚动时，不再强制跳回原位。
    return new Promise((resolve) => {
      const deadline = performance.now() + (reloadTop != null ? 8000 : 1500)
      const events = new AbortController()
      function finish() {
        events.abort()
        resolve(false)
      }
      for (const event of ['wheel', 'touchmove']) {
        window.addEventListener(event, finish, { passive: true, signal: events.signal })
      }
      const attempt = () => {
        if (events.signal.aborted || router.currentRoute.value.fullPath !== to.fullPath) {
          finish()
          return
        }
        const el = document.querySelector<HTMLElement>('.layout-main')
        const ready = el && (reloadTop == null || el.querySelector('.list-pager-top'))
        if (ready && el.scrollHeight - el.clientHeight >= target - 1) {
          el.scrollTop = target
          finish()
        } else if (performance.now() < deadline) {
          setTimeout(attempt, 50)
        } else {
          if (el) el.scrollTop = target
          finish()
        }
      }
      requestAnimationFrame(attempt)
    })
  },
})

/** 免登录白名单 */
const WHITE_LIST = ['/login']

/** 待审核(1) 用户允许访问的「做题相关」路径前缀（对齐后端 RealnameGateFilter 白名单）。 */
const PENDING_ALLOWED_PATHS = ['/problems', '/records', '/announcements', '/realname']

/** path 等于某前缀，或以「前缀/」开头。 */
function underAnyPath(path: string, prefixes: string[]): boolean {
  return prefixes.some((p) => path === p || path.startsWith(p + '/'))
}

// 注：「管理控制台」是否可进入改为按 userStore.hasAnyManagement（任意管理类权限点）判定，
// 不再维护写死的 ADMIN_PERMS 清单（与后端 /api/admin/** URL 闸门一致）。

// 全局前置守卫：无 token 跳登录；教师/管理员路由校验角色

/** 带超时的 Promise 包装（防止后端挂掉/重启时导航无限挂起） */
function withTimeout<T>(p: Promise<T>, ms: number): Promise<T> {
  return Promise.race([
    p,
    new Promise<T>((_, reject) => {
      setTimeout(() => reject(new Error('__route_guard_timeout__')), ms)
    }),
  ])
}

/**
 * 离开页面前保存当前滚动位置（供返回时还原）。
 *
 * 用 beforeEach 而不是 beforeunload：SPA 内部跳转不会触发 beforeunload。
 * 仅当「离开的页面」不是「要去的页面」（path 不同）才保存，
 * 避免同页翻页时把旧位置误存到新查询上。
 */
router.beforeEach((to, from) => {
  if (!from.path || from.path === to.path) return
  const el = document.querySelector<HTMLElement>('.layout-main')
  if (!el) return
  try {
    sessionStorage.setItem(RESTORE_KEY + from.path, String(el.scrollTop))
  } catch {
    // sessionStorage 不可用（隐私模式等）：忽硅
  }
})

export const navigationNotice = shallowRef<{
  status: 'loading' | 'slow' | 'failed'
  title: string
  href: string
} | null>(null)

let pendingRoute: RouteLocationNormalized | undefined
let noticeTimer: ReturnType<typeof setTimeout> | undefined

function clearNavigationNotice() {
  clearTimeout(noticeTimer)
  noticeTimer = undefined
  navigationNotice.value = null
}

function showNavigationNotice(status: 'loading' | 'slow' | 'failed', to: RouteLocationNormalized) {
  navigationNotice.value = {
    status,
    title: String(to.meta.title || '目标页面'),
    href: router.resolve(to.fullPath).href,
  }
}

router.beforeEach(to => {
  pendingRoute = to
  clearNavigationNotice()
  noticeTimer = setTimeout(() => {
    if (pendingRoute !== to) return
    showNavigationNotice('loading', to)
    noticeTimer = setTimeout(() => {
      if (pendingRoute === to) showNavigationNotice('slow', to)
    }, 7500)
  }, 500)
})

router.afterEach((to, _from, failure) => {
  if (pendingRoute === to) {
    pendingRoute = undefined
    clearNavigationNotice()
  }
  if (!failure) {
    const siteName = useSettingsStore().siteName || 'OJTime'
    document.title = to.meta.title ? `${String(to.meta.title)} · ${siteName}` : siteName
  }
})

router.beforeEach(async (to, _from, next) => {
  const userStore = useUserStore()
  const settingsStore = useSettingsStore()
  const featuresStore = useFeaturesStore()

  // 防御：任何未预料异常都不得让导航静默卡住（现象：标题变了但页面不跳）
  let navigated = false
  const done = (v?: unknown) => {
    if (navigated) return
    navigated = true
    next(v as never)
  }

  try {
  if (WHITE_LIST.includes(to.path)) {
    // 已登录访问登录页 → 跳首页
    if (userStore.isLoggedIn) {
      return done('/dashboard')
    }
    return done()
  }

  // 公开可读页面：未登录游客直接放行（不拉用户信息、不走实名/权限/功能门禁）。
  // 146：标记 meta.guestOpen 的页面（首页/题库/公告等）仅对「未登录游客」除门禁；
  // 已登录用户仍继续走常规流程（实时/权限/功能门禁），保证登录态行为不变。
  if (to.meta.public) {
    if (!userStore.isLoggedIn || !to.meta.guestOpen) {
      return done()
    }
  }

  if (!userStore.isLoggedIn) {
    return done({ path: '/login', query: { redirect: to.fullPath } })
  }

  // 登录后：userInfo 为空时先拉取（实名门禁与权限点校验都需要它）
  if (!userStore.userInfo) {
    try {
      // 加超时：后端重启/网络异常时不无限干等（否则会出现“标题变了但页面不跳”）
      await withTimeout(userStore.fetchMe(), 6000)
    } catch {
      // 拉取失败或超时：不静默卡住导航（token 失效由拦截器跳登录；其余放行）
      return done()
    }
  }

  // ---- 实名门禁（对齐后端 RealnameGateFilter）----
  // 已登录、非豁免、且实名状态不是「已通过(2)」时：
  //   * 未提交(0) / 已拒绝(3) → 强制去实名页（只能看实名页）
  //   * 待审核(1) → 仅允许「做题相关」路由（题目/记录/公告/实名页），其余导航重定向到题库
  // 状态未知（userInfo 缺失等）时放行，避免误伤；后端仍会做硬闸门兜底。
  if (to.name !== 'realname') {
    const status = userStore.realnameStatus
    const needGate = status !== null && status !== 2 && !userStore.isRealnameExempt
    if (needGate) {
      if (status === 1) {
        // 待审核：放行做题相关；其余一律导向题库
        if (!underAnyPath(to.path, PENDING_ALLOWED_PATHS)) {
          return done({ path: '/problems' })
        }
      } else {
        return done({ path: '/realname', query: { redirect: to.fullPath } })
      }
    }
  }

  // 需要权限点的路由：再校验权限点
  const needPerm = to.meta.perm as string | readonly string[] | undefined
  if (needPerm) {
    // 特判：任一管理权限即可放行管理控制台
    if (needPerm === '__any_admin__') {
      if (!userStore.hasAnyManagement) {
        return done('/dashboard')
      }
    } else if (!userStore.can(needPerm)) {
      return done('/dashboard')
    }
  }

  // 仅站点所有者可进入的路由（站长设置；不入权限表）
  if (to.meta.ownerOnly === true && userStore.userInfo?.isOwner !== true) {
    return done('/dashboard')
  }

  const siteModule = to.meta.siteModule
  if (typeof siteModule === 'string') {
    await withTimeout(settingsStore.refreshModule(siteModule), 3000).catch(() => undefined)
    if (!settingsStore.moduleEnabled(siteModule)) return done('/dashboard')
  }

  // ---- 班级功能开关门禁（阶段68）----
  // 非阻塞：不在守卫里 await 网络（避免标签页长时间闲置/冻结后导航卡住）。
  // 功能开关后端有硬校验，这里先用当前已知值判定；未加载完成时按默认（可用）放行。
  void featuresStore.load()
  const needFeature = to.meta.feature as string | undefined
  if (needFeature && featuresStore.loaded && !featuresStore.isEnabled(needFeature)) {
    return done('/dashboard')
  }

  // 守卫正常放行
  done()
  } catch (e) {
    // 守卫内任何异常：兜底放行，避免"标题变了但不跳"
    console.error('[router] guard error, fallback navigate:', e)
    done()
  }
})

const assetLoadFailure = /failed to fetch dynamically imported module|error loading dynamically imported module|importing a module script failed|unable to preload css|loading (?:css )?chunk .* failed/i
const recoveryKey = 'ojtime_route_asset_recovery'

function recoverAssetLoad(to: RouteLocationNormalized): boolean {
  try {
    const previous = Number(sessionStorage.getItem(recoveryKey))
    const now = Date.now()
    // 近期已尝试过整页恢复，保留提示和手动入口，避免重复刷新。
    if (previous && now - previous < 30_000) return false
    sessionStorage.setItem(recoveryKey, String(now))
  } catch {
    return false
  }
  const target = new URL(router.resolve(to.fullPath).href, window.location.href)
  if (target.href === window.location.href) window.location.reload()
  else window.location.assign(target.href)
  return true
}

router.onError((err, to) => {
  console.error('[router] navigation error:', err)
  if (pendingRoute !== to) return
  pendingRoute = undefined
  clearNavigationNotice()
  if (assetLoadFailure.test(String(err?.message ?? err)) && recoverAssetLoad(to)) return
  showNavigationNotice('failed', to)
})

export default router
