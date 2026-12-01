<script setup lang="ts">
/* 暂停、撤销厂家资格的弹窗，照原型：厂家和当前状态、原因、依据、一段后果的说明。
 * 暂停立即生效；撤销只是提出，另一人确认以后才生效（后端把提出记在资格上，状态不变）。 */
import { ElButton, ElDescriptions, ElDescriptionsItem, ElDialog, ElForm, ElFormItem, ElInput, ElMessage, ElOption, ElSelect } from 'element-plus'
import { computed, reactive, ref, watch } from 'vue'
import { proposeAdminQualificationRevoke, suspendAdminQualification, type QualificationListItem, type QualificationSuspendReason } from '@/api/sdp-biz-api'
import { MAX_BASIS } from './ops'
import { QUAL_STATE_TEXT, SUSPEND_REASON_OPTIONS, dateText, qualState } from './text'

export type StatusAct = '暂停' | '撤销'

const props = defineProps<{ modelValue: boolean; row: QualificationListItem | null; act: StatusAct }>()
const emit = defineEmits<{ 'update:modelValue': [open: boolean]; changed: [] }>()

const open = computed({ get: () => props.modelValue, set: (v: boolean) => emit('update:modelValue', v) })

const form = reactive<{ reason: QualificationSuspendReason; basis: string }>({ reason: SUSPEND_REASON_OPTIONS[0].value, basis: '' })
const saving = ref(false)

watch(
  () => props.modelValue,
  (now) => {
    if (!now) return
    form.reason = SUSPEND_REASON_OPTIONS[0].value
    form.basis = ''
    saving.value = false
  },
)

const stateText = computed(() => {
  if (!props.row) return ''
  const q = props.row.qualification
  return `${QUAL_STATE_TEXT[qualState(props.row)]}${q.validTo ? ` · 有效期至 ${dateText(q.validTo)}` : ''}`
})

async function submit(): Promise<void> {
  const basis = form.basis.trim()
  if (!props.row || !basis || saving.value) return
  saving.value = true
  try {
    const params = { qualificationId: props.row.qualification.qualificationId }
    const body = { reason: form.reason, basis }
    if (props.act === '暂停') await suspendAdminQualification(params, body)
    else await proposeAdminQualificationRevoke(params, body)
    ElMessage.success(props.act === '暂停' ? '资格已暂停，并通知企业' : '已提交撤销，须另一人复核后生效')
    emit('changed')
    open.value = false
  } catch {
    /* 失败的提示由请求层统一给出，弹窗留着 */
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <ElDialog v-model="open" :title="act + '厂家资格'" width="520px" append-to-body>
    <template v-if="row">
      <ElDescriptions :column="1" border size="small">
        <ElDescriptionsItem label="厂家">{{ row.qualification.enterpriseName }}</ElDescriptionsItem>
        <ElDescriptionsItem label="当前状态">{{ stateText }}</ElDescriptionsItem>
      </ElDescriptions>
      <ElForm label-width="70px" style="margin-top:12px" @submit.prevent>
        <ElFormItem label="原因">
          <ElSelect v-model="form.reason" style="width:100%"><ElOption v-for="w in SUSPEND_REASON_OPTIONS" :key="w.value" :label="w.label" :value="w.value" /></ElSelect>
        </ElFormItem>
        <ElFormItem label="依据"><ElInput v-model="form.basis" type="textarea" :rows="2" :maxlength="MAX_BASIS" placeholder="写明依据（必填），留痕" /></ElFormItem>
      </ElForm>
      <div class="tip-box orange small">{{ act === '暂停' ? '暂停后该厂家不能浏览名录、下单和查看聚合数据，可以恢复。' : '撤销后停止访问数据，须重新申请资格；撤销须另一人复核后生效，已付费用的处理按退款规则另行确定。' }}</div>
    </template>
    <template #footer>
      <ElButton @click="open = false">取消</ElButton>
      <ElButton type="danger" :disabled="!form.basis.trim()" :loading="saving" @click="submit">确认{{ act }}</ElButton>
    </template>
  </ElDialog>
</template>
