<script setup lang="ts">
/* 调整限流配额的弹窗，照原型。取值范围和平台默认值是接口给的（原型写死的 600 是示例）；
 * 调整原因后端要求必须写（3665），不写不发请求。保存即生效，后端留痕。 */
import { ElButton, ElDialog, ElForm, ElFormItem, ElInput, ElInputNumber, ElMessage } from 'element-plus'
import { computed, reactive, ref, watch } from 'vue'
import { adjustEnterpriseOpsQuota, type EnterpriseOpsQuota } from '@/api/sdp-biz-api'
import { fmt } from '@/utils/format'

/** 契约 EnterpriseOpsQuotaRequest.reason 的上限 */
const MAX_REASON = 500

const props = defineProps<{
  modelValue: boolean
  enterprise: { enterpriseId: string; name: string } | null
  quota: EnterpriseOpsQuota | null
}>()

const emit = defineEmits<{ 'update:modelValue': [open: boolean]; saved: [quota: EnterpriseOpsQuota] }>()

const open = computed({ get: () => props.modelValue, set: (v: boolean) => emit('update:modelValue', v) })

const form = reactive({ rate: 0, batch: 0, reason: '' })
const saving = ref(false)

watch(
  () => props.modelValue,
  (now) => {
    if (!now || !props.quota) return
    form.rate = props.quota.ratePerMinute
    form.batch = props.quota.batchMaxRows
    form.reason = ''
    saving.value = false
  },
)

async function save(): Promise<void> {
  if (!props.enterprise || !props.quota || saving.value) return
  const reason = form.reason.trim()
  if (!reason) {
    ElMessage.warning('请填写调整原因')
    return
  }
  if (reason.length > MAX_REASON) {
    ElMessage.warning(`调整原因最长 ${MAX_REASON} 个字符`)
    return
  }
  /* 输入框清空以后取值是空的 */
  if (!Number.isInteger(form.rate) || !Number.isInteger(form.batch)) {
    ElMessage.warning('每分钟调用上限和单批最大行数都要填整数')
    return
  }
  if (form.rate === props.quota.ratePerMinute && form.batch === props.quota.batchMaxRows) {
    ElMessage.warning('限流配额和现在的取值一样，没有变化')
    return
  }
  saving.value = true
  try {
    const quota = await adjustEnterpriseOpsQuota({ enterpriseId: props.enterprise.enterpriseId }, { ratePerMinute: form.rate, batchMaxRows: form.batch, reason })
    ElMessage.success('限流配额已调整，立即生效并留痕')
    emit('saved', quota)
    open.value = false
  } catch {
    /* 失败的提示由请求层统一给出，弹窗留着 */
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <ElDialog v-model="open" title="调整限流配额" width="480px" append-to-body>
    <ElForm v-if="enterprise && quota" label-width="120px" @submit.prevent>
      <ElFormItem label="企业">{{ enterprise.name }}</ElFormItem>
      <ElFormItem label="每分钟调用上限">
        <ElInputNumber v-model="form.rate" :min="quota.minRatePerMinute" :max="quota.maxRatePerMinute" :step="60" />
        <span class="muted small" style="margin-left:8px">次/分钟，默认 {{ fmt(quota.defaultRatePerMinute) }}</span>
      </ElFormItem>
      <ElFormItem label="单批最大行数">
        <ElInputNumber v-model="form.batch" :min="quota.minBatchMaxRows" :max="quota.maxBatchMaxRows" :step="500" />
        <span class="muted small" style="margin-left:8px">行</span>
      </ElFormItem>
      <ElFormItem label="调整原因"><ElInput v-model="form.reason" type="textarea" :rows="2" placeholder="如：历史数据集中补传" /></ElFormItem>
    </ElForm>
    <template #footer>
      <ElButton @click="open = false">取消</ElButton>
      <ElButton type="primary" :loading="saving" @click="save">保存</ElButton>
    </template>
  </ElDialog>
</template>
