<script setup lang="ts">
/* 地址不对应任何页面时到这里。 */
import { ElButton, ElResult } from 'element-plus'
import { useRouter } from 'vue-router'

const router = useRouter()

function home(): void {
  void router.push('/')
}
</script>

<template>
  <div class="stp-system-page" style="min-height:100vh;display:flex;align-items:center;justify-content:center">
    <ElResult icon="info" title="页面不存在" sub-title="地址可能写错了，或者页面已经移走。">
      <template #extra>
        <ElButton type="primary" @click="home">回到首页</ElButton>
      </template>
    </ElResult>
  </div>
</template>
