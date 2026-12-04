<script setup lang="ts">
/* 一起改（PV-134、PRD 07 PG-O11 的 V1.5 至 V1.7）：一张变更单把格子阈值 k 和 k_价、最小回补批量一起调大。
 * 变更单里含 k，再加上 k_价、最小回补批量中的一项或两项；一个申请编号，整单一起复核、撤回、驳回、生效前撤销，各项同时生效。
 * 既有约束都保留，只用于调大。提交前照原型的写法校验，后端再查一遍作兜底。 */
import { ElButton, ElCheckbox, ElDatePicker, ElDialog, ElForm, ElFormItem, ElInput, ElInputNumber, ElMessage, ElRadio, ElRadioGroup, ElSwitch, ElTag } from 'element-plus'
import { computed, reactive, ref, watch } from 'vue'
import { submitParamPairChange, type ParamItem } from '@/api/sdp-biz-api'
import { busyNote, checkPair, checkPairItems, earliestDate, effHint, effectiveOf, newCommonForm, newPairInput, noticeDate, noticeOfForm, pairCodes, syncEff, withUnit, type CommonForm, type NoticeModel, type PairInput } from './model'
import { BATCH_CODE, K_CODE, K_PRICE_CODE, NO_DATA, OPERATORS, PAIR_ITEM_NAME, WAITING, cellDate } from './text'

const props = defineProps<{ modelValue: boolean; items: ParamItem[]; today: string }>()
const emit = defineEmits<{ 'update:modelValue': [open: boolean]; submitted: [count: number]; preview: [model: NoticeModel] }>()

const open = computed({ get: () => props.modelValue, set: (v) => emit('update:modelValue', v) })
const itemOf = (code: string): ParamItem | null => props.items.find((i) => i.code === code) ?? null
const kItem = computed(() => itemOf(K_CODE))
const priceItem = computed(() => itemOf(K_PRICE_CODE))
const batchItem = computed(() => itemOf(BATCH_CODE))
const now = (item: ParamItem | null): number => Number(item?.value ?? 0)
const max = (item: ParamItem | null): number | undefined => (item?.max === undefined ? undefined : Number(item.max))

const input = reactive<PairInput>({ k: 0, p: 0, b: 0, incP: false, incB: false })
const form = reactive<CommonForm>(newCommonForm(props.today))
const submitting = ref(false)

watch(
  () => props.modelValue,
  (shown) => {
    if (!shown) return
    Object.assign(input, newPairInput(props.items))
    Object.assign(form, newCommonForm(props.today))
  },
)
/* 生效日期跟着提前天数、公告开关走，和“修改参数”弹窗一样（原型两个弹窗用的是同一份表单） */
watch(
  () => form.notice,
  (notice) => {
    if (notice) form.effMode = 'date'
    syncEff(form, props.today)
  },
)
watch(
  () => form.days,
  () => syncEff(form, props.today),
)
const effOff = (d: Date): boolean => cellDate(d) < earliestDate(form, props.today)

/** 不放进变更单的那一项，新值回到现行值 */
function toggle(which: 'p' | 'b'): void {
  if (which === 'p' && !input.incP) input.p = now(priceItem.value)
  if (which === 'b' && !input.incB) input.b = now(batchItem.value)
}

/** 随填随显的红色提示：只在 k 已经调大以后显示约束类的问题 */
const ruleErrors = computed(() => (open.value && input.k > now(kItem.value) ? checkPairItems(input, props.items).rule : []))

function draft(): NoticeModel {
  const value: Record<string, number> = { [K_CODE]: input.k, [K_PRICE_CODE]: input.p, [BATCH_CODE]: input.b }
  const items = pairCodes(input).map((code) => {
    const item = itemOf(code)
    return { name: PAIR_ITEM_NAME[code], from: item?.valueLabel ?? NO_DATA, to: withUnit(String(value[code]), item?.unit) }
  })
  return { items, dir: '收紧', ...noticeOfForm(form) }
}

async function submit(): Promise<void> {
  if (submitting.value) return
  const problem = checkPair(input, form, props.items, props.today)
  if (problem) {
    ElMessage({ message: problem, type: 'warning' })
    return
  }
  submitting.value = true
  try {
    await submitParamPairChange({
      kValue: String(input.k),
      ...(input.incP ? { kPriceValue: String(input.p) } : {}),
      ...(input.incB ? { minBackfillBatchValue: String(input.b) } : {}),
      reason: form.reason.trim(),
      ...effectiveOf(form),
    })
    open.value = false
    emit('submitted', pairCodes(input).length)
  } catch {
    /* 后端不收：提示已经由请求层弹出来了，弹窗留着让人改 */
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <ElDialog v-model="open" title="一起改：格子阈值 k、k_价、最小回补批量" width="720px">
    <div class="tip-box blue small mb12">
      一张变更单把格子阈值 k 和 k_价、最小回补批量一起调大：变更单里含 k，再加上 k_价、最小回补批量中的一项或两项。照常由另一人复核，放进变更单的各项<b>同时生效</b>，不会出现只生效一部分的中间状态。一张变更单是<b>一个申请编号</b>，整单一起复核、一起撤回，驳回和生效前撤销也都是整单，不能只对其中一项做。<br>
      <b>既有约束都保留</b>：k 不得高于 k_价，最小回补批量不得小于 k，k 不得高于最小数据池企业数。提交后的组合要全部满足，不满足的不能提交。<br>
      只用于调大：放进变更单的每一项都必须比现行值大。调小，或只改一项，仍在参数表里各走各的变更单。
    </div>
    <table class="plain-table mb12" data-table="pair">
      <thead><tr><th style="width:110px">放进变更单</th><th>参数</th><th style="width:90px">当前值</th><th style="width:200px">新值</th><th style="width:90px">变化方向</th></tr></thead>
      <tbody>
        <tr data-item="k"><td><ElCheckbox :model-value="true" disabled>必含</ElCheckbox></td>
          <td><b>单元格最小贡献企业数</b><span class="small muted">　k</span></td><td>{{ kItem?.valueLabel ?? NO_DATA }}</td>
          <td><ElInputNumber v-model="input.k" data-role="k" :min="now(kItem)" :max="max(kItem)" style="width:140px" /> {{ kItem?.unit }}</td>
          <td><ElTag v-if="input.k > now(kItem)" size="small" type="success" disable-transitions>收紧</ElTag><span v-else class="muted small">没有调大</span></td></tr>
        <tr data-item="kPrice"><td><ElCheckbox v-model="input.incP" data-role="inc-p" :disabled="!!busyNote(priceItem)" @change="toggle('p')">放进</ElCheckbox></td>
          <td><b>价格单元格最小有价企业数</b><span class="small muted">　k_价</span><div v-if="busyNote(priceItem)" class="small muted">{{ busyNote(priceItem) }}</div></td><td>{{ priceItem?.valueLabel ?? NO_DATA }}</td>
          <td><ElInputNumber v-model="input.p" data-role="k-price" :min="now(priceItem)" :max="max(priceItem)" :disabled="!input.incP" style="width:140px" /> {{ priceItem?.unit }}</td>
          <td><template v-if="input.incP"><ElTag v-if="input.p > now(priceItem)" size="small" type="success" disable-transitions>收紧</ElTag><span v-else class="muted small">没有调大</span></template><span v-else class="muted small">不改</span></td></tr>
        <tr data-item="bfBatch"><td><ElCheckbox v-model="input.incB" data-role="inc-b" :disabled="!!busyNote(batchItem)" @change="toggle('b')">放进</ElCheckbox></td>
          <td><b>最小回补批量</b><span class="small muted">　归一回补门槛</span><div v-if="busyNote(batchItem)" class="small muted">{{ busyNote(batchItem) }}</div></td><td>{{ batchItem?.valueLabel ?? NO_DATA }}</td>
          <td><ElInputNumber v-model="input.b" data-role="batch" :min="now(batchItem)" :max="max(batchItem)" :disabled="!input.incB" style="width:140px" /> {{ batchItem?.unit }}</td>
          <td><template v-if="input.incB"><ElTag v-if="input.b > now(batchItem)" size="small" type="success" disable-transitions>收紧</ElTag><span v-else class="muted small">没有调大</span></template><span v-else class="muted small">不改</span></td></tr>
      </tbody>
    </table>
    <div v-if="ruleErrors.length" class="tip-box red small mb12" data-role="rule-errors"><div v-for="e in ruleErrors" :key="e">{{ e }}</div><div>不能提交。</div></div>
    <ElForm label-width="110px">
      <ElFormItem label="变更原因" required><ElInput v-model="form.reason" type="textarea" :rows="2" placeholder="请说明变更依据，如法务意见、业务方决策编号、监管要求等" /></ElFormItem>
      <ElFormItem label="提前公告">
        <ElSwitch v-model="form.notice" />
        <span style="margin:0 8px 0 12px">向全部下游企业提前</span>
        <ElInputNumber v-model="form.days" data-role="days" :min="1" :max="60" :disabled="!form.notice" size="small" style="width:110px" />
        <span style="margin-left:8px">天公告</span>
        <div class="small muted" style="width:100%">默认 7 天，天数由运营填写，最少 1 天，不填按 7 天，最多 60 天。</div>
      </ElFormItem>
      <ElFormItem v-if="!form.notice" label="不公告的原因" required data-role="no-notice-reason"><ElInput v-model="form.noNoticeReason" placeholder="关闭提前公告须填写原因，如监管要求、紧急收紧" /><div class="small muted" style="width:100%">只要求非空。有没有字数或固定选项的要求，待确认。</div></ElFormItem>
      <ElFormItem label="生效时间" required>
        <ElRadioGroup v-model="form.effMode">
          <ElRadio value="date">指定日期</ElRadio>
          <ElRadio value="now" :disabled="form.notice">复核通过后的下一发布批次</ElRadio>
        </ElRadioGroup>
        <ElDatePicker v-if="form.effMode === 'date'" v-model="form.eff" type="date" value-format="YYYY-MM-DD" :clearable="false" :disabled-date="effOff" style="width:160px;margin-left:12px" @change="form.effPicked = true" />
        <div class="small muted" style="width:100%;line-height:1.6" data-role="eff-hint">放进变更单的各项用同一个生效时间。<template v-if="form.effMode === 'date'">{{ effHint(form, today) }}</template></div>
      </ElFormItem>
    </ElForm>
    <div v-if="!form.notice" class="tip-box orange small">下游端公示的披露规则要求“参数调整前通知全部下游”。收紧类变更默认在生效前提前 7 天公告并通知全部下游；可以关闭，<b>关闭时必须填写原因</b>，没填不能提交，原因随变更单给复核人看并留痕。关闭后不提前公告，<b>生效时照常通知全部下游</b>。</div>
    <div v-else class="tip-box blue small">提交后进入“待复核变更”列表，是一张变更单，须由<b>另一位</b>有这项权限的人（{{ OPERATORS }}）复核通过后才会生效；系统将于 {{ noticeDate(noticeOfForm(form), today) }} 向全部 <span :title="WAITING.downstreamCount">{{ NO_DATA }}</span> 家下游企业发送公告。</div>
    <template #footer>
      <ElButton @click="open = false">取消</ElButton>
      <ElButton :disabled="!form.notice" @click="emit('preview', draft())">预览公告</ElButton>
      <ElButton type="primary" :loading="submitting" @click="submit">提交复核</ElButton>
    </template>
  </ElDialog>
</template>

<style scoped src="./privacy-params.css"></style>
