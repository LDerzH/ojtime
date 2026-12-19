<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ArrowDown, Grid } from '@element-plus/icons-vue'
import { adminNavigation, type AdminLink } from '@/constants/adminNavigation'
import { useUserStore } from '@/stores/user'
import { useSettingsStore } from '@/stores/settings'
import RLink from '@/components/RLink.vue'

const route = useRoute()
const router = useRouter()
const user = useUserStore()
const settings = useSettingsStore()
const open = ref(false)
const expanded = ref<string>()

defineProps<{ workspaceTabs?: boolean }>()

function resolveLink(link: AdminLink) {
  const target = router.resolve(link.to)
  if (typeof target.meta.siteModule === 'string' && !settings.moduleEnabled(target.meta.siteModule)) return null
  const permission = link.permission ?? (target.meta.perm as string | string[] | undefined)
  if (!target.matched.length || (permission && !user.can(permission))
    || (target.meta.ownerOnly === true && user.userInfo?.isOwner !== true)) return null
  return {
    to: link.to,
    label: link.label,
    path: target.path,
    active: target.name ? target.name === route.name : target.path === route.path,
  }
}

const groups = computed(() => adminNavigation.map(group => ({
  label: group.label,
  links: group.links.flatMap(link => {
    const tabs = link.tabs?.map(resolveLink).filter(tab => tab !== null) ?? []
    const target = link.tabs ? tabs[0] : resolveLink(link)
    return target ? [{ ...target, label: link.label, tabs, active: target.active || tabs.some(tab => tab.active) }] : []
  }),
})).filter(group => group.links.length))

const activeGroup = computed(() =>
  groups.value.find(group => group.links.some(link => link.active)),
)
const activeWorkspace = computed(() => activeGroup.value?.links.find(link => link.active && link.tabs.length))
const activeLabel = computed(() => activeGroup.value?.label)

watch([() => route.path, activeLabel], () => { expanded.value = activeLabel.value }, { immediate: true })
watch(() => route.fullPath, () => { open.value = false })

function toggleGroup(label: string) {
  expanded.value = expanded.value === label ? undefined : label
}
</script>

<template>
  <template v-if="workspaceTabs">
    <nav v-if="activeWorkspace && activeWorkspace.tabs.length > 1" class="workspace-tabs" :aria-label="activeWorkspace.label">
      <RLink v-for="tab in activeWorkspace.tabs" :key="tab.path" :to="tab.to"
        :class="{ current: tab.active }" :aria-current="tab.active ? 'page' : undefined">
        {{ tab.label }}
      </RLink>
    </nav>
  </template>
  <aside v-else class="admin-sidebar">
    <button class="mobile-toggle" type="button" :aria-expanded="open" aria-controls="admin-menu" @click="open = !open">
      <span>{{ route.path === '/admin' ? '管理菜单' : activeWorkspace?.label || route.meta.title || '管理菜单' }}</span>
      <el-icon><ArrowDown /></el-icon>
    </button>
    <nav id="admin-menu" class="admin-menu" :class="{ open }" aria-label="管理菜单">
      <RLink to="/admin" class="menu-home" :class="{ current: route.path === '/admin' }"
        :aria-current="route.path === '/admin' ? 'page' : undefined">
        <el-icon><Grid /></el-icon> 管理首页
      </RLink>
      <div v-for="(group, index) in groups" :key="group.label" class="menu-group">
        <button
          type="button"
          class="group-toggle"
          :class="{ 'group-current': activeLabel === group.label }"
          :aria-expanded="expanded === group.label"
          :aria-controls="`admin-group-${index}`"
          @click="toggleGroup(group.label)"
        >
          <span>{{ group.label }}</span>
          <el-icon><ArrowDown /></el-icon>
        </button>
        <div v-show="expanded === group.label" :id="`admin-group-${index}`" class="group-links">
          <RLink
            v-for="link in group.links"
            :key="link.path"
            :to="link.to"
            :class="{ current: link.active }"
            :aria-current="link.active ? 'page' : undefined"
          >{{ link.label }}</RLink>
        </div>
      </div>
    </nav>
  </aside>
</template>

<style scoped>
.workspace-tabs {
  display: flex; flex-wrap: wrap; gap: 4px; margin-bottom: 16px; padding: 5px;
  border: 1px solid var(--el-border-color); border-radius: 10px; background: var(--el-bg-color);
}
.workspace-tabs a {
  padding: 7px 11px; border-radius: 6px; color: var(--oj-text); text-decoration: none; font-size: 14px;
}
.workspace-tabs a:hover, .workspace-tabs a:focus-visible { background: var(--el-fill-color-light); }
.workspace-tabs a.current { background: var(--el-color-primary-light-9); color: var(--el-color-primary); font-weight: 650; }

.admin-sidebar { position: sticky; top: 12px; min-width: 0; max-height: calc(100dvh - 90px); overflow: auto; }
.admin-menu { padding: 10px; border: 1px solid var(--el-border-color); border-radius: 12px; background: var(--el-bg-color); }
.admin-menu a { display: flex; align-items: center; gap: 8px; border-radius: 7px; padding: 7px 10px; color: var(--oj-text); text-decoration: none; font-size: 14px; line-height: 1.45; }
.admin-menu a:hover, .admin-menu a:focus-visible { background: var(--el-fill-color-light); }
.admin-menu a.current { background: var(--el-color-primary-light-9); color: var(--el-color-primary); font-weight: 650; }
.menu-group { margin-top: 3px; }
.group-toggle {
  display: flex; align-items: center; justify-content: space-between; width: 100%;
  padding: 8px 10px; border: 0; border-radius: 7px; background: none;
  color: var(--oj-text); font: inherit; font-size: 14px; font-weight: 600; text-align: left; cursor: pointer;
}
.group-toggle:hover, .group-toggle:focus-visible { background: var(--el-fill-color-light); }
.group-toggle.group-current { color: var(--el-color-primary); }
.group-toggle .el-icon { color: var(--oj-text-secondary); }
.group-toggle[aria-expanded='true'] .el-icon { transform: rotate(180deg); }
.group-links { padding: 2px 0 5px 8px; }
.menu-home { font-weight: 650; }
.mobile-toggle { display: none; }
@media (max-width: 960px) {
  .admin-sidebar { position: static; max-height: none; }
  .mobile-toggle {
    display: flex; align-items: center; justify-content: space-between; width: 100%; padding: 11px 14px;
    border: 1px solid var(--el-border-color); border-radius: 9px; background: var(--el-bg-color);
    color: var(--oj-text); font: inherit; cursor: pointer;
  }
  .admin-menu { display: none; margin-top: 8px; max-height: 56dvh; overflow: auto; }
  .admin-menu.open { display: block; }
}
</style>
