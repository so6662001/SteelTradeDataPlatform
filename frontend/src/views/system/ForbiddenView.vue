<script setup lang="ts">
/* 无权限页：页面属于另一个端、角色不能进入，或接口返回 1102 时到这里。
 * 是接口返回的，带上请求追踪号，便于找运营或研发查。 */
import { ElButton, ElResult } from 'element-plus'
import { computed } from 'vue'
import { useRoute, useRouter } from 'vue-router'

const route = useRoute()
const router = useRouter()
const rid = computed(() => (typeof route.query.rid === 'string' ? route.query.rid : ''))

function home(): void {
  void router.push('/')
}
</script>

<template>
  <div class="stp-system-page" style="min-height:100vh;display:flex;align-items:center;justify-content:center">
    <ElResult icon="error" title="没有权限" sub-title="当前身份不能访问这个页面。需要使用的话，请联系企业管理员开通相应的角色，或切换到对应的身份。">
      <template #extra>
        <p v-if="rid" class="muted small stp-request-id" style="margin:0 0 14px">请求追踪号：{{ rid }}</p>
        <ElButton type="primary" @click="home">回到首页</ElButton>
      </template>
    </ElResult>
  </div>
</template>
