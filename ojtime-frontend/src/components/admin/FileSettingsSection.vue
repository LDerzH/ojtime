<script setup lang="ts">
/**
 * 系统设置 —— 文件上传分区（file.*，135）。
 *
 * 纯展示子组件：数据由父组件通过 v-model 持有并统一保存。
 * 配置项与后端 SettingDefaults 一一对应（白名单可写）：
 * uploadEnabled / maxSizeMb / allowedExt / ratePerMinute /
 * quotaPerUserMb / publicRead / minFreeMb / maxPixels。
 */
const uploadEnabled = defineModel<boolean>('uploadEnabled', { required: true })
const maxSizeMb = defineModel<number>('maxSizeMb', { required: true })
const allowedExt = defineModel<string>('allowedExt', { required: true })
const ratePerMinute = defineModel<number>('ratePerMinute', { required: true })
const quotaPerUserMb = defineModel<number>('quotaPerUserMb', { required: true })
const publicRead = defineModel<boolean>('publicRead', { required: true })
const minFreeMb = defineModel<number>('minFreeMb', { required: true })
const maxPixels = defineModel<number>('maxPixels', { required: true })
</script>

<template>
  <el-divider id="sec-file" content-position="left">文件上传</el-divider>

  <el-form-item label="允许上传">
    <el-switch v-model="uploadEnabled" />
    <span class="switch-hint">关闭后所有上传返回 400；已上传的图片仍可正常访问</span>
  </el-form-item>

  <el-form-item label="单文件上限">
    <el-input-number v-model="maxSizeMb" :min="1" :max="1024" :step="1" />
    <span class="switch-hint">MB；超过将被拒绝（400）</span>
  </el-form-item>

  <el-form-item label="允许的类型">
    <el-input v-model="allowedExt" class="ext-input" placeholder="png,jpg,jpeg,gif,webp" />
    <el-tooltip
      content="逗号分隔的扩展名白名单。后端会按文件真实内容（魔数）复核并重新编码，伪造扩展名也会被拒。"
      placement="top"
    >
      <span class="hint-icon">?</span>
    </el-tooltip>
  </el-form-item>

  <el-form-item label="每分钟次数上限">
    <el-input-number v-model="ratePerMinute" :min="0" :max="100000" :step="1" />
    <span class="switch-hint">每个用户每分钟最多上传次数；0 = 不限</span>
  </el-form-item>

  <el-form-item label="每用户配额">
    <el-input-number v-model="quotaPerUserMb" :min="0" :max="10000000" :step="10" />
    <span class="switch-hint">MB；超配额拒绝上传；0 = 不限</span>
  </el-form-item>

  <el-form-item label="图片公开可读">
    <el-switch v-model="publicRead" />
    <span class="switch-hint">
      开启：任何人（含未登录）可读取 /api/files/{id}；关闭：需登录
    </span>
  </el-form-item>

  <el-form-item label="磁盘最低剩余">
    <el-input-number v-model="minFreeMb" :min="0" :max="10000000" :step="64" />
    <span class="switch-hint">MB；磁盘剩余低于此值时拒绝上传（防写满）；0 = 不检查</span>
  </el-form-item>

  <el-form-item label="最大像素数">
    <el-input-number v-model="maxPixels" :min="1" :max="4000000000" :step="1000000" />
    <span class="switch-hint">宽 × 高 上限，防「解码炸弹」；默认 40000000（≈ 6325×6325）</span>
  </el-form-item>
</template>

<style scoped>
.switch-hint {
  margin-left: 12px;
  font-size: 12px;
  color: var(--oj-text-muted);
}

.ext-input {
  width: 320px;
}

.hint-icon {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 16px;
  height: 16px;
  margin-left: 8px;
  border: 1px solid var(--oj-border-strong);
  border-radius: 50%;
  font-size: 11px;
  color: var(--oj-text-muted);
  cursor: help;
}
</style>
