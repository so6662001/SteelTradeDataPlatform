<script setup lang="ts">
/* 无权限页。三种情况到这里：
 *   页面属于另一个端，或者当前角色不能进入；
 *   接口返回 1102（带上请求追踪号，便于找运营或研发查）；
 *   已经登录，但这个账号没有开通本板块的任何身份（会话接口返回 1102）：这时没有首页可回，给的去向是换一个账号登录。 */
import { ElButton, ElMessage, ElResult } from 'element-plus'
import { computed } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { getSessionSource } from '@/session/source'
import { useSessionStore } from '@/session/store'

const route = useRoute()
const router = useRouter()
const session = useSessionStore()
const denied = computed(() => session.denied)
const rid = computed(() => denied.value?.requestId ?? (typeof route.query.rid === 'string' ? route.query.rid : ''))
const subTitle = computed(() =>
  denied.value
    ? `${denied.value.message.replace(/[。.]$/, '')}。需要使用的话，请联系企业管理员或平台运营开通；也可以换一个账号登录。`
    : '当前身份不能访问这个页面。需要使用的话，请联系企业管理员开通相应的角色，或切换到对应的身份。',
)

function home(): void {
  void router.push('/')
}

function relogin(): void {
  if (!getSessionSource().login('/')) {
    ElMessage({ message: '登录由货袋子平台统一提供，登录入口尚未接入。', type: 'info', duration: 4500, showClose: true })
  }
}
</script>

<template>
  <div class="stp-system-page" style="min-height:100vh;display:flex;align-items:center;justify-content:center">
    <ElResult icon="error" title="没有权限" :sub-title="subTitle">
      <template #extra>
        <p v-if="rid" class="muted small stp-request-id" style="margin:0 0 14px">请求追踪号：{{ rid }}</p>
        <ElButton v-if="denied" type="primary" @click="relogin">换一个账号登录</ElButton>
        <ElButton v-else type="primary" @click="home">回到首页</ElButton>
      </template>
    </ElResult>
  </div>
</template>
