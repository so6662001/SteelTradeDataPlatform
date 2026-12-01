<script setup lang="ts">
/* 轮换密钥。并行期能选的天数和默认天数来自应用列表接口（平台参数“密钥轮换的并行期”）。
 * 轮换成功后把后端那一次返回原样交给页面去开“请保存新密钥”的窗口，这个组件不留着它。 */
import { ElButton, ElDescriptions, ElDescriptionsItem, ElDialog, ElOption, ElSelect } from 'element-plus'
import { computed, ref, watch } from 'vue'
import { rotateDownstreamAccessSecret, type AccessApp, type AccessAppIssued, type AccessAppList } from '@/api/sdp-downstream-api'
import { parallelOptions, secretMask } from './text'

const props = defineProps<{
  modelValue: boolean
  app: AccessApp | null
  list: AccessAppList | null
}>()

const emit = defineEmits<{ 'update:modelValue': [open: boolean]; rotated: [issued: AccessAppIssued, parallelDays: number] }>()

const open = computed({ get: () => props.modelValue, set: (v: boolean) => emit('update:modelValue', v) })

const defaultDays = computed(() => props.list?.defaultParallelDays ?? 7)
const options = computed(() => parallelOptions(props.list?.minParallelDays ?? 1, props.list?.maxParallelDays ?? 14, defaultDays.value))
const parallel = ref(7)
const saving = ref(false)

watch(
  () => props.modelValue,
  (now) => {
    if (!now) return
    parallel.value = defaultDays.value
    saving.value = false
  },
)

async function submit(): Promise<void> {
  if (!props.app) return
  const days = parallel.value
  saving.value = true
  try {
    const issued = await rotateDownstreamAccessSecret({ appId: props.app.appId }, { parallelDays: days })
    open.value = false
    emit('rotated', issued, days)
  } catch {
    /* 出错的提示由请求层统一给（比如 3841 状态不允许），弹窗留着 */
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <ElDialog v-model="open" title="轮换密钥" width="540px">
    <template v-if="app">
      <ElDescriptions :column="1" border size="small">
        <ElDescriptionsItem label="应用">{{ app.name }}（{{ app.sourceSystem }}）</ElDescriptionsItem>
        <ElDescriptionsItem label="当前密钥"><span class="mono">{{ secretMask(app, 12) }}</span></ElDescriptionsItem>
        <ElDescriptionsItem label="新旧并行期">
          <ElSelect v-model="parallel" size="small" style="width:120px"><ElOption v-for="d in options" :key="d" :label="d + ' 天'" :value="d" /></ElSelect>
          <span class="small muted" style="margin-left:8px">默认 {{ defaultDays }} 天</span>
        </ElDescriptionsItem>
      </ElDescriptions>
      <div class="tip-box blue small mt12">轮换后立即生成新密钥。<b>新旧密钥并行 {{ parallel }} 天</b>：并行期内两个密钥都能通过鉴权，便于 ERP 端从容切换；并行期结束后旧密钥自动失效。轮换操作写入审计日志并通知企业管理员。</div>
    </template>
    <template #footer><ElButton @click="open = false">取消</ElButton><ElButton type="primary" :loading="saving" @click="submit">确认轮换</ElButton></template>
  </ElDialog>
</template>
