<script setup lang="ts">
/* 一次性展示密钥：创建、轮换成功以后打开，勾了“我已复制并保存密钥”才能关。
 * 完整的密钥只在后端那一次返回里有，这里只拿来显示和复制：不写进 localStorage、sessionStorage、状态库、地址，
 * 不打进控制台。关窗时页面把它丢掉，之后只能看到掩码，丢了只能轮换。 */
import { CopyDocument } from '@element-plus/icons-vue'
import { ElAlert, ElButton, ElCheckbox, ElDialog, ElIcon, ElMessage } from 'element-plus'
import { ref, watch } from 'vue'
import type { AccessAppIssued } from '@/api/sdp-downstream-api'
import { copyText } from './clipboard'

export interface IssuedSecret {
  /** 是创建出来的还是轮换出来的 */
  kind: 'created' | 'rotated'
  issued: AccessAppIssued
  /** 轮换时选的并行期天数 */
  parallelDays?: number
}

const props = defineProps<{
  /** 有值就开着 */
  secret: IssuedSecret | null
}>()

const emit = defineEmits<{ done: [] }>()

const saved = ref(false)

watch(
  () => props.secret,
  () => {
    saved.value = false
  },
)

async function copy(): Promise<void> {
  if (!props.secret) return
  const done = await copyText(props.secret.issued.secret)
  ElMessage(done ? { message: '已复制到剪贴板', type: 'success' } : { message: '没有复制成功，请手动选中密钥复制', type: 'warning' })
}
</script>

<template>
  <ElDialog :model-value="!!secret" :title="secret?.kind === 'rotated' ? '密钥已轮换 · 请保存新密钥' : '应用已创建 · 请保存密钥'" width="600px" :close-on-click-modal="false" :close-on-press-escape="false" :show-close="false">
    <template v-if="secret">
      <ElAlert type="warning" show-icon :closable="false" title="请立即复制并妥善保存。关闭本窗口后，完整密钥不会再次展示。" />
      <dl class="kv" style="grid-template-columns:120px 1fr">
        <dt>应用</dt><dd>{{ secret.issued.app.name }}（{{ secret.issued.app.sourceSystem }}）</dd>
        <dt>应用标识 AppKey</dt><dd class="mono">{{ secret.issued.app.appKey }}</dd>
      </dl>
      <div class="small muted mt12 mb8">密钥 AppSecret</div>
      <div class="secret-box"><span class="mono" data-role="secret-full">{{ secret.issued.secret }}</span><ElButton type="primary" size="small" @click="copy"><ElIcon><CopyDocument /></ElIcon>复制</ElButton></div>
      <div v-if="secret.kind === 'rotated' && secret.issued.app.parallelUntil" class="tip-box blue small mt12">旧密钥继续有效至 <b>{{ secret.issued.app.parallelUntil }} 24:00</b><template v-if="secret.parallelDays">（新旧并行 {{ secret.parallelDays }} 天）</template>，之后自动失效。</div>
      <ElCheckbox v-model="saved" class="mt12">我已复制并保存密钥</ElCheckbox>
    </template>
    <template #footer><ElButton type="primary" :disabled="!saved" @click="emit('done')">完成</ElButton></template>
  </ElDialog>
</template>
