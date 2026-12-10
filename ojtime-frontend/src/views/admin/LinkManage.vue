<script setup lang="ts">
import { onMounted, ref } from 'vue'
import FriendLinkManageDialog from '@/components/admin/FriendLinkManageDialog.vue'

/**
 * 友链管理页（阶段56 精简）：内容已抽到 {@link FriendLinkManageDialog}，供「友链」页
 * 复用。本页仍保留（`/admin/links` 路由），进入即弹出管理弹窗。
 */
const dialogRef = ref<InstanceType<typeof FriendLinkManageDialog> | null>(null)

onMounted(() => {
  dialogRef.value?.open()
})
</script>

<template>
  <div class="link-manage">
    <FriendLinkManageDialog ref="dialogRef" />
  </div>
</template>
