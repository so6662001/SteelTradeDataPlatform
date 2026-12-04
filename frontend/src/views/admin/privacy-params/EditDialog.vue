<script setup lang="ts">
/* 修改一项参数（提交复核）。提交前照原型的写法校验和提示；后端再查一遍，它的提示由请求层统一弹出来作兜底。
 * 提前公告：收紧类默认 7 天，可以关闭，关闭必须填原因；放宽的、既不算收紧也不算放宽的变更至少提前 7 天公告、不能关闭
 * （后者业务方 2026-12-03 15:56 UTC 确认按放宽类，OQ-465），这两种情形公告开关是锁住的（原型的 strictNotice）。 */
import { ElButton, ElDatePicker, ElDescriptions, ElDescriptionsItem, ElDialog, ElForm, ElFormItem, ElInput, ElInputNumber, ElMessage, ElOption, ElRadio, ElRadioGroup, ElSelect, ElSwitch, ElTag } from 'element-plus'
import { computed, reactive, ref, watch } from 'vue'
import { submitParamChange, type ParamItem } from '@/api/sdp-biz-api'
import { DIR_TAG, LOOSEN_MIN_DAYS, checkSingle, dirOf, earliestDate, effHint, effectiveOf, isCode, newCommonForm, noticeDate, noticeOfForm, syncEff, withUnit, type CommonForm, type NoticeModel, type ParamRow } from './model'
import { BATCH_CODE, K_CODE, K_PRICE_CODE, NO_DATA, OPERATORS, PLATFORM_PARAM, WAITING, cellDate } from './text'

const props = defineProps<{ modelValue: boolean; row: ParamRow | null; items: ParamItem[]; today: string }>()
const emit = defineEmits<{ 'update:modelValue': [open: boolean]; submitted: []; preview: [model: NoticeModel]; both: [] }>()

const open = computed({ get: () => props.modelValue, set: (v) => emit('update:modelValue', v) })
const item = computed(() => props.row?.item ?? null)
const numeric = computed(() => item.value?.valueType === 'INTEGER' || item.value?.valueType === 'DECIMAL')

/* 数值用数字输入框，选项和别的类型用文字；提交时都写成接口要的原文 */
const num = ref<number | undefined>(undefined)
const text = ref('')
const form = reactive<CommonForm>(newCommonForm(props.today))
const submitting = ref(false)

watch(
  () => [props.modelValue, props.row] as const,
  ([shown, row]) => {
    if (!shown || !row?.item) return
    num.value = numeric.value ? Number(row.item.value) : undefined
    text.value = row.item.value
    Object.assign(form, newCommonForm(props.today))
  },
)

const valueText = computed(() => (numeric.value ? (num.value === undefined || num.value === null ? '' : String(num.value)) : text.value))
const dir = computed(() => (props.row ? dirOf(props.row, valueText.value) : ''))
/** 放宽的、既不算收紧也不算放宽的：必须提前公告，开关锁在开着 */
const mustAnnounce = computed(() => dir.value === '放宽' || dir.value === '调整')

watch(mustAnnounce, (must) => {
  if (!must) return
  form.notice = true
  form.noNoticeReason = ''
  if ((form.days ?? LOOSEN_MIN_DAYS) < LOOSEN_MIN_DAYS) form.days = LOOSEN_MIN_DAYS
  if (form.effMode === 'now') form.effMode = 'date'
})
const pairable = computed(() => [K_CODE, BATCH_CODE, K_PRICE_CODE].includes(item.value?.code ?? ''))
const daysHint = computed(() => (dir.value === '放宽' ? '放宽类最少 7 天，不能关闭' : dir.value === '调整' ? '既不算收紧也不算放宽的变更按放宽类：最少 7 天，不能关闭' : '默认 7 天，天数由运营填写，最少 1 天，不填按 7 天'))
/* 开着提前公告就只能指定日期。提前天数、公告开关变了以后生效日期跟着走：没手选过的跟着默认值变，手选过但不够早的改回默认值
 * （业务方 2026-12-04 13:46 UTC，照后端；关掉提前公告时提前天数按 0 算。OQ-325） */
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

function label(v: string): string {
  const it = item.value
  if (!it) return v
  if (it.valueType === 'CHOICE') return it.options?.find((o) => o.value === v)?.label ?? v
  return numeric.value ? withUnit(v, it.unit) : v
}

function draft(): NoticeModel {
  const row = props.row!
  const name = row.copy.name + (isCode(row.copy.sub) ? `（${row.copy.sub}）` : '')
  return { items: [{ name, from: row.valueText, to: label(valueText.value) }], dir: dir.value || '调整', ...noticeOfForm(form) }
}

async function submit(): Promise<void> {
  const row = props.row
  if (!row?.item || submitting.value) return
  const problem = checkSingle(row, valueText.value, form, props.items, props.today)
  if (problem) {
    ElMessage({ message: problem, type: 'warning' })
    return
  }
  submitting.value = true
  try {
    await submitParamChange({ paramType: PLATFORM_PARAM, objectKey: row.item.code, value: valueText.value, reason: form.reason.trim(), ...effectiveOf(form) })
    open.value = false
    emit('submitted')
  } catch {
    /* 后端不收：提示已经由请求层弹出来了，弹窗留着让人改 */
  } finally {
    submitting.value = false
  }
}

function toBoth(): void {
  open.value = false
  emit('both')
}
</script>

<template>
  <ElDialog v-model="open" :title="'修改参数：' + (row ? row.copy.name : '')" width="640px">
    <template v-if="row && item">
      <ElDescriptions :column="2" border size="small" class="mb12">
        <ElDescriptionsItem label="当前值"><b>{{ row.valueText }}</b></ElDescriptionsItem>
        <ElDescriptionsItem label="建议默认值">{{ row.defaultText }}</ElDescriptionsItem>
        <ElDescriptionsItem label="说明" :span="2">{{ row.copy.desc }}</ElDescriptionsItem>
      </ElDescriptions>
      <div v-if="pairable" class="tip-box small mb12">k 不得高于 k_价，最小回补批量不得小于 k。要把 k 调大到越过这两条约束，用 <a href="javascript:;" @click="toBoth">一起改</a>：一张变更单把 k 和 k_价、最小回补批量一起调大，照常由另一人复核，同时生效。</div>
      <ElForm label-width="110px">
        <ElFormItem label="新值" required>
          <template v-if="numeric">
            <ElInputNumber v-model="num" data-role="value" :min="item.min === undefined ? undefined : Number(item.min)" :max="item.max === undefined ? undefined : Number(item.max)" :step="row.copy.step || 1" style="width:160px" />
            <span style="margin-left:8px">{{ item.unit }}</span>
          </template>
          <ElSelect v-else-if="item.valueType === 'CHOICE'" v-model="text" style="width:340px"><ElOption v-for="o in item.options ?? []" :key="o.value" :label="o.label" :value="o.value" /></ElSelect>
          <ElInput v-else v-model="text" style="width:340px" />
          <ElTag v-if="dir" data-role="dir" disable-transitions :type="DIR_TAG[dir]" style="margin-left:10px">{{ dir }}</ElTag>
        </ElFormItem>
        <ElFormItem label="变更原因" required><ElInput v-model="form.reason" type="textarea" :rows="2" placeholder="请说明变更依据，如法务意见、业务方决策编号、监管要求等" /></ElFormItem>
        <ElFormItem label="提前公告">
          <ElSwitch v-model="form.notice" :disabled="mustAnnounce" />
          <span style="margin:0 8px 0 12px">向全部下游企业提前</span>
          <ElInputNumber v-model="form.days" data-role="days" :min="mustAnnounce ? LOOSEN_MIN_DAYS : 1" :max="60" :disabled="!form.notice" size="small" style="width:110px" />
          <span style="margin-left:8px">天公告</span>
          <div class="small muted" style="width:100%" data-role="days-hint">{{ daysHint }}，最多 60 天。</div>
        </ElFormItem>
        <ElFormItem v-if="!form.notice" label="不公告的原因" required data-role="no-notice-reason"><ElInput v-model="form.noNoticeReason" placeholder="关闭提前公告须填写原因，如监管要求、紧急收紧" /><div class="small muted" style="width:100%">只要求非空。有没有字数或固定选项的要求，待确认。</div></ElFormItem>
        <ElFormItem label="生效时间" required>
          <ElRadioGroup v-model="form.effMode">
            <ElRadio value="date">指定日期</ElRadio>
            <ElRadio value="now" :disabled="form.notice">复核通过后的下一发布批次</ElRadio>
          </ElRadioGroup>
          <ElDatePicker v-if="form.effMode === 'date'" v-model="form.eff" type="date" value-format="YYYY-MM-DD" :clearable="false" :disabled-date="effOff" style="width:160px;margin-left:12px" @change="form.effPicked = true" />
          <div v-if="form.effMode === 'date'" class="small muted" style="width:100%;line-height:1.6" data-role="eff-hint">{{ effHint(form, today) }}</div>
        </ElFormItem>
      </ElForm>
      <div v-if="dir === '放宽'" class="tip-box red small">本次为<b>放宽</b>类变更，会降低对下游企业数据的保护强度：必须提前不少于 7 天公告全部下游企业，下游可在生效前暂停上传或退出。</div>
      <div v-else-if="dir === '调整'" class="tip-box red small" data-role="adjust-tip">本次变更<b>既不算收紧也不算放宽</b>。提前公告<b>按放宽类</b>：必须提前不少于 7 天公告全部下游企业，不能关闭公告（业务方 2026-12-03 15:56 UTC）。</div>
      <div v-else-if="!form.notice" class="tip-box orange small">下游端公示的披露规则要求“参数调整前通知全部下游”。收紧类变更默认在生效前提前 7 天公告并通知全部下游；可以关闭，<b>关闭时必须填写原因</b>，没填不能提交，原因随变更单给复核人看并留痕。关闭后不提前公告，<b>生效时照常通知全部下游</b>。</div>
      <div v-else class="tip-box blue small">提交后进入“待复核变更”列表，须由<b>另一位</b>有这项权限的人（{{ OPERATORS }}）复核通过后才会生效；系统将于 {{ noticeDate(noticeOfForm(form), today) }} 向全部 <span :title="WAITING.downstreamCount">{{ NO_DATA }}</span> 家下游企业发送公告。</div>
    </template>
    <template #footer>
      <ElButton @click="open = false">取消</ElButton>
      <ElButton :disabled="!form.notice" @click="emit('preview', draft())">预览公告</ElButton>
      <ElButton type="primary" :loading="submitting" @click="submit">提交复核</ElButton>
    </template>
  </ElDialog>
</template>

<style scoped src="./privacy-params.css"></style>
