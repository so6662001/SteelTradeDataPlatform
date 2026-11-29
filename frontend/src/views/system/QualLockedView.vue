<script setup lang="ts">
/* 资格前置拦截页（UP-113）：上游没有取得厂家资格时，进入需要资格的页面会被转到这里。
 * 页面的样子就是原型里的拦截卡片：布局照常，内容区换成说明和去向，由 AppLayout 按会话里的资格状态显示。
 * 水印跟着要去的那个页面走：那个页面登记了水印，拦截页也铺水印（原型里被拦截的页面水印还在），文字规则不变。 */
import { computed } from 'vue'
import { useRoute } from 'vue-router'
import AppLayout from '@/components/AppLayout.vue'
import { findPage } from '@/config/pages'

const route = useRoute()
const page = computed(() => findPage('upstream', String(route.params.page)))
</script>

<template>
  <AppLayout portal="upstream" :active="page?.key" :title="page?.title" :watermark="!!page?.watermark" />
</template>
