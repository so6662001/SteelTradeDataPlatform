<script setup lang="ts">
/* 添加条件。能用哪些维度、每个维度能做哪种条件、能用哪些运算，都照后端给的维度清单（只经营非钢材的企业清单里没有钢材的规格维度和单笔吨位）。
 * 后端规定同一种条件类型、同一个维度、同一种运算只能有一条：选到规则里已经有的那一格时，把原来的取值带出来，确认就是替换它，
 * 改一个条件走的也是这里。原型可以重复添加同一个维度，这里不行。
 * 可选项：客户类型、计量类型用维度清单给的；大类、品牌、地区用企业画像的可选项（./options.ts）；品名、材质、仓库自己填编码。
 * 这个窗口只负责把条件填好交给页面，存草稿是页面的事。 */
import { ElButton, ElDatePicker, ElDialog, ElForm, ElFormItem, ElInputNumber, ElMessage, ElOption, ElRadio, ElRadioButton, ElRadioGroup, ElSelect } from 'element-plus'
import { computed, reactive, ref, watch } from 'vue'
import type { UploadRuleCondition, UploadRuleConditionInput, UploadRuleDataType, UploadRuleDim, UploadRuleDimension, UploadRuleDimensions, UploadRuleMode, UploadRuleOp } from '@/api/sdp-downstream-api'
import { loadProvinces, loadRegionsOf, type RuleOptions, type ValueOption } from './options'
import { FREE_ENTRY_HINT, MODE_NAME, RANGE_DEFAULT, SECTION_SECOND, TEMPLATE_NAME, THRESHOLD_DEFAULT, conditionLine, conditionView, dayAfter, dimMapOf, pickName, slotKey, sortDims } from './text'

/** 打开时预先定好的东西：套用“仅指定品牌”“仅指定仓库”模板时用 */
export interface AddPreset {
  title: string
  mode: UploadRuleMode
  dim: UploadRuleDim
  /** 确认以后是把整份草稿换成这一个条件，不是往里加 */
  replaceAll: boolean
}

const props = defineProps<{
  modelValue: boolean
  dataType: UploadRuleDataType
  dimensions: UploadRuleDimensions | null
  /** 现在页面上的条件 */
  list: UploadRuleCondition[]
  options: RuleOptions
  /** 日汇总模式的来源系统的编码；没有选中日汇总的来源系统时是空串 */
  dailySource: string
  preset: AddPreset | null
  saving: boolean
}>()

const emit = defineEmits<{ 'update:modelValue': [open: boolean]; submit: [condition: UploadRuleConditionInput, replaceAll: boolean] }>()

const open = computed({ get: () => props.modelValue, set: (v: boolean) => emit('update:modelValue', v) })

const OP_NAME: Record<UploadRuleOp, string> = { IN: '属于', GTE: '不早于', GT: '大于', LT: '小于', BETWEEN: '介于' }

const dims = computed(() => sortDims(props.dimensions?.items ?? []))
const dimMap = computed(() => dimMapOf(props.dimensions?.items))

const form = reactive({
  mode: 'INCLUDE' as UploadRuleMode,
  dim: 'CATEGORY' as UploadRuleDim,
  op: 'IN' as UploadRuleOp,
  vals: [] as string[],
  date: '',
  num: 300,
  lo: 0,
  hi: 0,
  province: '',
})

const def = computed<UploadRuleDimension | undefined>(() => dimMap.value[form.dim])
const replaceAll = computed(() => props.preset?.replaceAll === true)

// ---------------------------------------------------------------- 可选项

/** 见过的取值的名称：下拉里选过的、规则里已有的，标签上才写得出名称 */
const names = reactive(new Map<string, string>())
const provinces = ref<ValueOption[] | null>(null)
const provincesFailed = ref(false)
const regions = ref<ValueOption[]>([])

function remember(list: ValueOption[] | null | undefined): void {
  for (const o of list ?? []) names.set(o.value, o.label)
}

async function ensureProvinces(): Promise<void> {
  if (provinces.value) return
  const got = await loadProvinces()
  provinces.value = got
  provincesFailed.value = got === null
}

async function pickProvince(code: string): Promise<void> {
  const province = provinces.value?.find((p) => p.value === code)
  if (!province) return
  const got = await loadRegionsOf(province)
  if (form.province !== code) return
  regions.value = got ?? [province]
  remember(regions.value)
}

/** 这个维度的固定可选项；null 是没有可选项（自己填编码） */
const fixedOptions = computed<ValueOption[] | null>(() => {
  const d = def.value
  if (!d) return null
  if (d.options) return d.options
  if (d.dim === 'CATEGORY') return props.options.categories
  if (d.dim === 'MILL') return props.options.brands
  return null
})

const isRegion = computed(() => def.value?.kind === 'REGIONS')
const freeEntry = computed(() => def.value?.kind === 'VALUES' && fixedOptions.value === null)
const regionFreeEntry = computed(() => isRegion.value && provincesFailed.value)

/** 下拉里列出来的：这个维度的可选项，加上已经选了但不在里面的（换了省以后，前面选的市还要写得出名称） */
const shownOptions = computed<ValueOption[]>(() => {
  const base = isRegion.value ? regions.value : (fixedOptions.value ?? [])
  const have = new Set(base.map((o) => o.value))
  return [...base, ...form.vals.filter((v) => !have.has(v)).map((v) => ({ value: v, label: names.get(v) ?? v }))]
})

watch(
  () => [props.options.categories, props.options.brands, def.value?.options] as const,
  (lists) => lists.forEach((l) => remember(l)),
  { immediate: true },
)

// ---------------------------------------------------------------- 表单

/** 规则里已经有的同一格（条件类型、维度、运算都一样）的条件；整份替换时不看 */
const existing = computed(() => (replaceAll.value || !def.value ? undefined : props.list.find((c) => slotKey(c) === slotKey(form))))

/** 上一次从规则里带出来的取值。原样没有动过时，换到空着的一格要清掉：不把这一格的取值带到别的格里去 */
let prefilled = ''
const snapshot = (): string => JSON.stringify([form.vals, form.date, form.num, form.lo, form.hi])

function fill(c: UploadRuleCondition | undefined): void {
  const d = def.value
  if (!d) return
  prefilled = ''
  if (d.kind === 'VALUES' || d.kind === 'REGIONS') {
    form.vals = c ? [...c.values] : []
    c?.values.forEach((v, i) => c.labels?.[i] && names.set(v, c.labels[i]))
  } else if (d.kind === 'DATE') {
    form.date = c?.values[0] ?? `${dayAfter(0).slice(0, 4)}-01-01`
  } else if (d.kind === 'THRESHOLD') {
    form.num = c ? Number(c.values[0]) : (THRESHOLD_DEFAULT[d.dim]?.value ?? 1)
  } else {
    const preset = RANGE_DEFAULT[d.dim] ?? { lo: 0, hi: 1, step: 1 }
    form.lo = c ? Number(c.values[0]) : preset.lo
    form.hi = c ? Number(c.values[1]) : preset.hi
  }
  if (c) prefilled = snapshot()
}

/** 换了维度：运算回到第一种，条件类型按这个维度能用的定（阈值、范围默认做排除，照原型） */
function dimChange(): void {
  const d = def.value
  if (!d) return
  form.op = d.ops[0]
  form.province = ''
  regions.value = []
  if (d.kind === 'THRESHOLD' || d.kind === 'RANGE') form.mode = d.modes.includes('EXCLUDE') ? 'EXCLUDE' : d.modes[0]
  else if (!d.modes.includes(form.mode)) form.mode = d.modes[0]
  if (d.kind === 'REGIONS') void ensureProvinces()
  fill(existing.value)
}

watch(
  () => props.modelValue,
  (now) => {
    if (!now) return
    const first = props.preset ? dimMap.value[props.preset.dim] : dims.value[0]
    form.mode = props.preset?.mode ?? 'INCLUDE'
    form.dim = first?.dim ?? 'CATEGORY'
    dimChange()
    if (props.preset) form.mode = props.preset.mode
    fill(existing.value)
  },
)

/* 条件类型、运算换了，落到的那一格变了：那一格已经有条件时把它的取值带出来；没有就留着自己填的（带出来没动过的清掉） */
watch(
  () => [form.mode, form.op] as const,
  () => {
    if (!open.value) return
    if (existing.value) fill(existing.value)
    else if (prefilled && snapshot() === prefilled) fill(undefined)
  },
)

const maxValues = computed(() => props.dimensions?.maxValues ?? 200)
const maxValueLength = computed(() => props.dimensions?.maxValueLength ?? 64)
const maxConditions = computed(() => props.dimensions?.maxConditions ?? 50)
/** 规则已经到了条件数的上限，而这一次又不是替换 */
const full = computed(() => !replaceAll.value && !existing.value && props.list.length >= maxConditions.value)

/** 现在填的这个条件；没有填全是 null */
const draft = computed<UploadRuleConditionInput | null>(() => {
  const d = def.value
  if (!d) return null
  if (d.kind === 'VALUES' || d.kind === 'REGIONS') {
    const values = form.vals.map((v) => v.trim()).filter(Boolean)
    if (!values.length) return null
    const out: UploadRuleConditionInput = { mode: form.mode, dim: d.dim, op: 'IN', values }
    /* 自己填的编码没有名称，不带 labels */
    if (values.some((v) => names.has(v))) out.labels = values.map((v) => names.get(v) ?? v)
    return out
  }
  if (d.kind === 'DATE') return form.date ? { mode: 'INCLUDE', dim: d.dim, op: d.ops[0], values: [form.date] } : null
  if (d.kind === 'THRESHOLD') return form.num > 0 ? { mode: form.mode, dim: d.dim, op: form.op, values: [String(form.num)] } : null
  return form.lo >= 0 && form.hi > form.lo ? { mode: form.mode, dim: d.dim, op: 'BETWEEN', values: [String(form.lo), String(form.hi)] } : null
})

const preview = computed(() => (draft.value ? conditionView(draft.value, dimMap.value) : null))
const erpOnly = computed(() => !!props.dailySource && props.dataType === 'SALES' && def.value?.erpOnlyInDailySummary === true)
const range = computed(() => RANGE_DEFAULT[form.dim] ?? { lo: 0, hi: 1, step: 1 })
const threshold = computed(() => THRESHOLD_DEFAULT[form.dim] ?? { value: 1, step: 1, max: 1000000 })

function submit(): void {
  const c = draft.value
  if (!c) return
  if (c.values.some((v) => v.length > maxValueLength.value)) {
    ElMessage({ message: `一个取值最多 ${maxValueLength.value} 个字`, type: 'info' })
    return
  }
  emit('submit', c, replaceAll.value)
}
</script>

<template>
  <ElDialog v-model="open" :title="preset?.title ?? '添加条件'" width="600px">
    <ElForm v-if="def" label-width="88px">
      <ElFormItem label="条件类型">
        <ElRadioGroup v-model="form.mode">
          <ElRadioButton value="INCLUDE" :disabled="!def.modes.includes('INCLUDE')">只上传（白名单）</ElRadioButton>
          <ElRadioButton value="EXCLUDE" :disabled="!def.modes.includes('EXCLUDE')">排除（黑名单）</ElRadioButton>
        </ElRadioGroup>
      </ElFormItem>
      <ElFormItem label="维度">
        <ElSelect v-model="form.dim" style="width:100%" data-role="dim" @change="dimChange">
          <ElOption v-for="d in dims" :key="d.dim" :label="pickName(d)" :value="d.dim" />
        </ElSelect>
      </ElFormItem>
      <ElFormItem label="运算">
        <ElRadioGroup v-if="def.ops.length > 1" v-model="form.op"><ElRadio v-for="o in def.ops" :key="o" :value="o">{{ OP_NAME[o] }}</ElRadio></ElRadioGroup>
        <span v-else>{{ OP_NAME[def.ops[0]] }}</span>
      </ElFormItem>
      <ElFormItem label="取值">
        <template v-if="def.kind === 'REGIONS' && !regionFreeEntry">
          <ElSelect v-model="form.province" filterable placeholder="先选省" style="width:150px" data-role="province" @change="pickProvince">
            <ElOption v-for="p in provinces ?? []" :key="p.value" :label="p.label" :value="p.value" />
          </ElSelect>
          <ElSelect v-model="form.vals" multiple filterable :multiple-limit="maxValues" placeholder="可多选" style="flex:1;margin-left:8px" data-role="values">
            <ElOption v-for="o in shownOptions" :key="o.value" :label="o.label" :value="o.value" />
          </ElSelect>
          <div class="small muted" style="width:100%">选了省，省内所有的市都算；可以换一个省接着选。</div>
        </template>
        <template v-else-if="def.kind === 'VALUES' || def.kind === 'REGIONS'">
          <ElSelect v-model="form.vals" multiple filterable :allow-create="freeEntry || regionFreeEntry" :default-first-option="freeEntry || regionFreeEntry" :multiple-limit="maxValues" :placeholder="freeEntry || regionFreeEntry ? '输入编码后回车，可填多个' : '可多选'" style="width:100%" data-role="values">
            <ElOption v-for="o in shownOptions" :key="o.value" :label="o.label" :value="o.value" />
          </ElSelect>
          <div v-if="regionFreeEntry" class="small muted" data-role="free-entry">地区的可选项没有取到，可以直接填 6 位行政区划代码。</div>
          <div v-else-if="freeEntry" class="small muted" data-role="free-entry">{{ FREE_ENTRY_HINT[def.dim] ?? '这一项的可选项没有取到，可以直接填编码，输入后回车。' }}</div>
        </template>
        <ElDatePicker v-else-if="def.kind === 'DATE'" v-model="form.date" type="date" value-format="YYYY-MM-DD" :clearable="false" style="width:200px" />
        <template v-else-if="def.kind === 'THRESHOLD'">
          <ElInputNumber v-model="form.num" :min="1" :max="threshold.max" :step="threshold.step" controls-position="right" style="width:160px" />
          <template v-if="def.dim === 'LINE_QUANTITY'">
            <span style="margin-left:8px">（该品名的标准数量单位）</span>
            <div class="small muted" style="width:100%">对应钢材的“单笔吨位上下限”。不同数量单位的品名分别按各自的单位判断。</div>
          </template>
          <span v-else style="margin-left:8px">{{ def.unit }}</span>
        </template>
        <template v-else>
          <ElInputNumber v-model="form.lo" :min="0" :max="3000" :step="range.step" controls-position="right" style="width:130px" /><span style="margin:0 6px">至</span>
          <ElInputNumber v-model="form.hi" :min="0" :max="3000" :step="range.step" controls-position="right" style="width:130px" /><span style="margin-left:8px">{{ def.unit }}</span>
          <div class="small muted" style="width:100%">只对{{ TEMPLATE_NAME[def.template ?? ''] ?? def.template }}模板的品名生效，其他品类不受这个条件影响。按原始值判断（左闭右开），与平台的分段无关。<template v-if="SECTION_SECOND[def.dim]">型材的第二维度按品名固定，这个条件只对配置为{{ SECTION_SECOND[def.dim] }}段的品名生效。</template></div>
        </template>
      </ElFormItem>
    </ElForm>
    <div v-else class="empty-block" data-role="no-dims">能用的条件没有取到，关掉窗口后刷新页面再试。</div>
    <div class="small muted mb8">自然语言预览</div>
    <div class="preview-line" data-role="preview">
      <template v-if="draft && preview"><b :style="{ color: draft.mode === 'EXCLUDE' ? '#b83a3e' : '' }">{{ MODE_NAME[draft.mode] }}：</b>{{ preview.dim }} {{ preview.op }} {{ preview.vals.join('、') }}<span v-if="preview.note" class="muted">（{{ preview.note }}）</span></template>
      <span v-else class="muted">请选择取值</span>
    </div>
    <div v-if="existing" class="tip-box blue small mt12" data-role="replace-tip">规则里已经有一条“{{ conditionLine(existing, dimMap) }}”。同一种条件类型下，同一个维度的同一种运算只能有一条：这里带出了它的取值，确认后替换它。</div>
    <div v-else-if="full" class="tip-box orange small mt12" data-role="full-tip">一份规则最多 {{ maxConditions }} 个条件，现在已经满了，先删掉不用的再添加。</div>
    <div v-if="erpOnly" class="tip-box orange small mt12" data-role="erp-only-tip">{{ dailySource }} 为日汇总模式，该条件<b>仅 ERP 端执行</b>：汇总后没有单据信息，平台无法兜底，请确认 ERP 端在汇总之前已按此条件过滤。行级模式的来源系统仍为双重执行。</div>
    <template #footer>
      <ElButton @click="open = false">取消</ElButton>
      <ElButton type="primary" :disabled="!draft || full" :loading="saving" @click="submit">{{ replaceAll ? '套用' : existing ? '替换原条件' : '添加到规则' }}</ElButton>
    </template>
  </ElDialog>
</template>
