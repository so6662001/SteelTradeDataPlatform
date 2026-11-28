<script setup lang="ts">
/* 未登录页：没有登录或登录已失效（接口返回 1101）时到这里。登录由货袋子平台统一提供，点“去登录”交给会话来源处理。 */
import { ElButton, ElMessage, ElResult } from 'element-plus'
import { computed } from 'vue'
import { useRoute } from 'vue-router'
import { getSessionSource } from '@/session/source'
import { safeRedirect } from '@/utils/navigate'

const route = useRoute()
const redirect = computed(() => safeRedirect(route.query.redirect) ?? '/')

function login(): void {
  if (!getSessionSource().login(redirect.value)) {
    ElMessage({ message: '登录由货袋子平台统一提供，登录入口尚未接入。', type: 'info', duration: 4500, showClose: true })
  }
}
</script>

<template>
  <div class="stp-system-page" style="min-height:100vh;display:flex;align-items:center;justify-content:center">
    <ElResult icon="warning" title="尚未登录或登录已失效" sub-title="请重新登录后继续使用钢贸上下游数据平台。">
      <template #extra>
        <ElButton type="primary" @click="login">去登录</ElButton>
      </template>
    </ElResult>
  </div>
</template>
