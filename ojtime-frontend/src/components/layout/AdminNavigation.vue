<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ArrowDown, Grid } from '@element-plus/icons-vue'
import { adminNavigation } from '@/constants/adminNavigation'
import { useUserStore } from '@/stores/user'
import RLink from '@/components/RLink.vue'

const route = useRoute()
const router = useRouter()
const user = useUserStore()
const open = ref(false)

const groups = computed(() => adminNavigation.map(group => ({
  label: group.label,
  links: group.links.filter(link => {
    const { meta, matched } = router.resolve(link.to)
    const permission = link.permission ?? meta.perm as string | string[] | undefined
    return matched.length && (!permission || user.can(permission))
      && (meta.ownerOnly !== true || user.userInfo?.isOwner === true)
  }),
})).filter(group => group.links.length))

watch(() => route.fullPath, () => { open.value = false })
</script>

<template>
  <aside class="admin-sidebar">
    <button class="mobile-toggle" type="button" :aria-expanded="open" aria-controls="admin-menu" @click="open = !open">
      <span>{{ route.path === '/admin' ? '管理菜单' : route.meta.title || '管理菜单' }}</span>
      <el-icon><ArrowDown /></el-icon>
    </button>
    <nav id="admin-menu" class="admin-menu" :class="{ open }" aria-label="管理菜单">
      <RLink to="/admin" class="menu-home" :class="{ current: route.path === '/admin' }"
        :aria-current="route.path === '/admin' ? 'page' : undefined">
        <el-icon><Grid /></el-icon> 管理首页
      </RLink>
      <div v-for="group in groups" :key="group.label" class="menu-group">
        <h2>{{ group.label }}</h2>
        <RLink
          v-for="link in group.links"
          :key="router.resolve(link.to).fullPath"
          :to="link.to"
          :class="{ current: route.path === router.resolve(link.to).path }"
          :aria-current="route.path === router.resolve(link.to).path ? 'page' : undefined"
        >{{ link.label }}</RLink>
      </div>
    </nav>
  </aside>
</template>

<style scoped>
.admin-sidebar { position: sticky; top: 12px; min-width: 0; max-height: calc(100dvh - 90px); overflow: auto; }
.admin-menu { padding: 10px; border: 1px solid var(--el-border-color); border-radius: 12px; background: var(--el-bg-color); }
.admin-menu a { display: flex; align-items: center; gap: 8px; border-radius: 7px; padding: 7px 10px; color: var(--oj-text); text-decoration: none; font-size: 14px; line-height: 1.45; }
.admin-menu a:hover, .admin-menu a:focus-visible { background: var(--el-fill-color-light); }
.admin-menu a.current { background: var(--el-color-primary-light-9); color: var(--el-color-primary); font-weight: 650; }
.menu-group { margin-top: 14px; padding-top: 10px; border-top: 1px solid var(--el-border-color-lighter); }
.menu-group h2 { margin: 0 0 4px; padding: 0 10px; color: var(--oj-text-secondary); font-size: 12px; font-weight: 600; }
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
