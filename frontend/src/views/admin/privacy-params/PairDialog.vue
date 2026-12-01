<script setup lang="ts">
/* 两项一起改（PV-134、PRD 07 PG-O11）：一张变更单同时调大格子阈值 k 和最小回补批量，照常复核，两项同时生效。
 * “最小回补批量不得小于 k”的约束保留；只用于调大；k_价不在一起改里。提交前照原型的写法校验，后端再查一遍作兜底。 */
import { ElButton, ElDatePicker, ElDialog, ElForm, ElFormItem, ElInput, ElInputNumber, ElMessage, ElRadio, ElRadioGroup, ElSwitch, ElTag } from 'element-plus'
import { computed, reactive, ref, watch } from 'vue'
import { submitParamPairChange, type ParamItem } from '@/api/sdp-biz-api'
import { checkPair, effectiveOf, newCommonForm, noticeDate, withUnit, type CommonForm, type NoticeModel } from './model'
import { BATCH_CODE, K_CODE, NO_DATA, PAIR_ITEM_NAME, WAITING } from './text'

const props = defineProps<{ modelValue: boolean; items: ParamItem[]; today: string }>()
const emit = defineEmits<{ 'update:modelValue': [open: boolean]; submitted: []; preview: [model: NoticeModel] }>()

const open = computed({ get: () => props.modelValue, set: (v) => emit('update:modelValue', v) })
const kItem = computed(() => props.items.find((i) => i.code === K_CODE) ?? null)
const batchItem = computed(() => props.items.find((i) => i.code === BATCH_CODE) ?? null)
const kNow = computed(() => Number(kItem.value?.value ?? 0))
const batchNow = computed(() => Number(batchItem.value?.value ?? 0))

const k = ref(0)
const batch = ref(0)
const form = reactive<CommonForm>(newCommonForm(props.today))
const submitting = ref(false)

watch(
  () => props.modelValue,
  (shown) => {
    if (!shown) return
    k.value = kNow.value
    batch.value = batchNow.value
    Object.assign(form, newCommonForm(props.today))
  },
)
watch(
  () => form.notice,
  (notice) => {
    if (notice) form.effMode = 'date'
  },
)

const max = (item: ParamItem | null): number | undefined => (item?.max === undefined ? undefined : Number(item.max))

function draft(): NoticeModel {
  const line = (item: ParamItem | null, value: number): NoticeModel['items'][number] => ({ name: PAIR_ITEM_NAME[item?.code ?? ''] ?? '', from: item?.valueLabel ?? NO_DATA, to: withUnit(String(value), item?.unit) })
  return { items: [line(kItem.value, k.value), line(batchItem.value, batch.value)], dir: '收紧', reason: form.reason || '（未填写）', effMode: form.effMode, eff: form.eff, notice: form.notice, days: form.days }
}

async function submit(): Promise<void> {
  if (submitting.value) return
  const problem = checkPair(k.value, batch.value, form, props.items, props.today)
  if (problem) {
    ElMessage({ message: problem, type: 'warning' })
    return
  }
  submitting.value = true
  try {
    await submitParamPairChange({ kValue: String(k.value), minBackfillBatchValue: String(batch.value), reason: form.reason.trim(), ...effectiveOf(form) })
    open.value = false
    emit('submitted')
  } catch {
    /* 后端不收：提示已经由请求层弹出来了，弹窗留着让人改 */
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <ElDialog v-model="open" title="两项一起改：格子阈值 k 和最小回补批量" width="660px">
    <div class="tip-box blue small mb12">
      一张变更单同时调大格子阈值 k 和最小回补批量，照常由另一人复核，<b>两项同时生效</b>，不会出现只生效一项的中间状态。<br>
      <b>“最小回补批量不得小于 k”的约束保留</b>：生效后的结果仍要满足，新的最小回补批量小于新的 k 时不能提交。<br>
      只用于调大。k 调小、最小回补批量调小，或只改其中一项，仍在参数表里各走各的变更单。
    </div>
    <table class="plain-table mb12" data-table="pair">
      <thead><tr><th>参数</th><th style="width:110px">当前值</th><th style="width:230px">新值</th><th style="width:90px">变化方向</th></tr></thead>
      <tbody>
        <tr><td><b>单元格最小贡献企业数</b><span class="small muted">　k</span></td><td>{{ kItem?.valueLabel ?? NO_DATA }}</td>
          <td><ElInputNumber v-model="k" data-role="k" :min="kNow" :max="max(kItem)" style="width:150px" /> {{ kItem?.unit }}</td>
          <td><ElTag v-if="k > kNow" size="small" type="success" disable-transitions>收紧</ElTag><span v-else class="muted small">没有调大</span></td></tr>
        <tr><td><b>最小回补批量</b><span class="small muted">　归一回补门槛</span></td><td>{{ batchItem?.valueLabel ?? NO_DATA }}</td>
          <td><ElInputNumber v-model="batch" data-role="batch" :min="batchNow" :max="max(batchItem)" style="width:150px" /> {{ batchItem?.unit }}</td>
          <td><ElTag v-if="batch > batchNow" size="small" type="success" disable-transitions>收紧</ElTag><span v-else class="muted small">没有调大</span></td></tr>
      </tbody>
    </table>
    <div v-if="batch < k" class="tip-box red small mb12">新的最小回补批量（{{ batch }} 家）小于新的 k（{{ k }} 家），不满足“最小回补批量不得小于 k”，不能提交。</div>
    <ElForm label-width="110px">
      <ElFormItem label="变更原因" required><ElInput v-model="form.reason" type="textarea" :rows="2" placeholder="请说明变更依据，如法务意见、业务方决策编号、监管要求等" /></ElFormItem>
      <ElFormItem label="提前公告">
        <ElSwitch v-model="form.notice" />
        <span style="margin:0 8px 0 12px">向全部下游企业提前</span>
        <ElInputNumber v-model="form.days" data-role="days" :min="1" :max="60" :disabled="!form.notice" size="small" style="width:110px" />
        <span style="margin-left:8px">天公告</span>
      </ElFormItem>
      <ElFormItem label="生效时间" required>
        <ElRadioGroup v-model="form.effMode">
          <ElRadio value="date">指定日期</ElRadio>
          <ElRadio value="now" :disabled="form.notice">复核通过后的下一发布批次</ElRadio>
        </ElRadioGroup>
        <ElDatePicker v-if="form.effMode === 'date'" v-model="form.eff" type="date" value-format="YYYY-MM-DD" :clearable="false" style="width:160px;margin-left:12px" />
        <div class="small muted" style="width:100%">两项用同一个生效时间。</div>
      </ElFormItem>
    </ElForm>
    <div v-if="!form.notice" class="tip-box orange small">下游端公示的披露规则要求“参数调整前通知全部下游”。仅在监管要求或紧急收紧时可不提前公告，生效后系统仍会补发通知。</div>
    <div v-else class="tip-box blue small">提交后进入“待复核变更”列表，是一张变更单，须由<b>另一位</b>平台人员复核通过后才会生效；系统将于 {{ noticeDate(form, today) }} 向全部 <span :title="WAITING.downstreamCount">{{ NO_DATA }}</span> 家下游企业发送公告。</div>
    <template #footer>
      <ElButton @click="open = false">取消</ElButton>
      <ElButton :disabled="!form.notice" @click="emit('preview', draft())">预览公告</ElButton>
      <ElButton type="primary" :loading="submitting" @click="submit">提交复核</ElButton>
    </template>
  </ElDialog>
</template>

<style scoped src="./privacy-params.css"></style>
