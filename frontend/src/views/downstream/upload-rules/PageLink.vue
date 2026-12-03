<script setup lang="ts">
/* 通到下游经销端另一个页面的链接。当前角色进不了那一页时只写字，不给链接（点了也是无权限页）。 */
import { computed } from 'vue'
import { RouterLink } from 'vue-router'
import { findPage, routePath } from '@/config/pages'
import { roleAllowed } from '@/router/access'
import { useSessionStore } from '@/session/store'

const props = defineProps<{
  /** 页面标识，例如 data-check */
  page: string
}>()

const session = useSessionStore()
const allowed = computed(() => roleAllowed('downstream', props.page, session.roles))
const title = computed(() => findPage('downstream', props.page)?.title ?? props.page)
</script>

<template>
  <RouterLink v-if="allowed" :to="routePath('downstream', page)"><slot /></RouterLink>
  <span v-else class="muted" :title="`当前角色不能进入“${title}”`"><slot /></span>
</template>
