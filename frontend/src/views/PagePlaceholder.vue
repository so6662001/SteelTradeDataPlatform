<script setup lang="ts">
/* 统一的占位视图：页面还没开发时先用它。显示页面名称、“页面待开发”，以及由哪个页面编号实现。
 * 做某个页面时，把 src/views/<端>/<页面标识>.vue 里的 <PagePlaceholder /> 换成真正的页面内容。 */
import { ElEmpty } from 'element-plus'
import { useRoute } from 'vue-router'
import AppLayout from '@/components/AppLayout.vue'

const route = useRoute()
</script>

<template>
  <AppLayout>
    <div class="card stp-placeholder" style="text-align:center;padding:40px 24px">
      <ElEmpty :image-size="88" description=" ">
        <template #description>
          <h3 style="margin:0 0 6px">{{ route.meta.title }}</h3>
          <p class="muted" style="margin:0">页面待开发</p>
          <p class="muted small" style="margin:8px 0 0">
            由 <b class="stp-placeholder-id">{{ route.meta.pageId }}</b> 实现，原型见 docs/prototype/{{ route.meta.proto }}
          </p>
        </template>
      </ElEmpty>
    </div>
  </AppLayout>
</template>
