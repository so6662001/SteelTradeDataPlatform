<script setup lang="ts">
/* 主数据编辑器（MD-29）：统计维度模板、品名归属与计量单位、型材第二维度、分段字典、生产厂家与品牌共用一个弹窗，
 * 三步：编辑 → 影响评估 → 填写原因和生效日期，提交。走主数据变更流程（SM-25）的接口：
 * - “保存草稿”建一张草稿或者改它（改的时候带修订号）；“下一步：影响评估”先保存，再让后端把操作试做一遍给出影响评估；
 *   从影响评估回到第一步改了内容再保存时，先把变更单“返回修改”；
 * - 第三步填原因和生效日期提交，进入待复核，由另一个人在“草稿与待复核的变更”里复核；
 * - 从“草稿与待复核的变更”点“继续编辑”打开一张已有的草稿：操作清单能填回表单的填回去，填不回去的（不是在这里填的）
 *   第一步只列出变更内容，可以接着评估、提交或者放弃；点“查看影响评估”是只读的。
 * 表单的初始内容都从只读接口来。表单怎么拼成操作、操作怎么填回表单在 changes.ts。
 * 生效日期：不早于提交后第 7 日（原型的口径，生效前要向上游公告；后端只要求不早于今天），大类变更还要留出公示期（影响评估里给了最早哪一天）。 */
import { Close, Lock } from '@element-plus/icons-vue'
import {
  ElButton,
  ElCheckbox,
  ElDatePicker,
  ElDialog,
  ElForm,
  ElFormItem,
  ElIcon,
  ElInput,
  ElInputNumber,
  ElMessage,
  ElMessageBox,
  ElOption,
  ElRadio,
  ElRadioGroup,
  ElSelect,
  ElStep,
  ElSteps,
  ElSwitch,
  ElTag,
  ElTooltip,
  vLoading,
} from 'element-plus'
import { computed, reactive, ref, watch } from 'vue'
import {
  assessMasterChange,
  createMasterChange,
  discardMasterChange,
  getMasterChange,
  listMillBrands,
  reviseMasterChange,
  submitMasterChange,
  updateMasterChange,
  type CategoryDim2Type,
  type MasterChangeDetail,
  type MillBrand,
} from '@/api/sdp-biz-api'
import { useSessionStore } from '@/session/store'
import BandEditor from './BandEditor.vue'
import { bandChanged, bandResult, buildBandForm } from './bands'
import {
  KIND_NAMES,
  STATUS_NAMES,
  applyOps,
  contentLines,
  editorDiff,
  editorDraft,
  editorOps,
  historyTagType,
  restoreSource,
  unsupported,
  type EditorForm,
  type OpsContext,
} from './changes'
import PermissionImpact from './PermissionImpact.vue'
import { useMasterCategory, type EditorSource } from './store'
import ValPanel from './ValPanel.vue'
import { addValues, aliasToNearest, buildValForm, valChecks } from './values'
import { DIM2_FIELDS, EFFECT_LEAD_DAYS, NO_DATA, VALUE_KIND_NAMES, WAITING, bandDimName, beforeDate, dateAfter, rollupHasBranch, rollupText } from './text'

const store = useMasterCategory()
const session = useSessionStore()

/** 非钢材品名可选的标准数量单位（照原型） */
const QUANTITY_UNITS = ['个', '套', '片', '件', '米', '张']

type FormSource = Exclude<EditorSource, { kind: 'change' }>

const state = ref<'loading' | 'failed' | 'ok'>('loading')
const form = ref<EditorForm | null>(null)
/** 打开时的内容（现行的主数据），用来判断有没有改动 */
const base = ref<EditorForm | null>(null)
/** 品牌重名校验用的全部品牌；取不到时不在页面上校验，由后端把关 */
const allBrands = ref<MillBrand[]>([])
/** 型材第二维度：两种分段各有哪几段（从已经配置了这一种的品名取） */
const secBands = ref<Partial<Record<CategoryDim2Type, string[]>>>({})
const aliasInput = ref('')
let seq = 0

/** 第几步：0 编辑，1 影响评估，2 填写原因和生效日期 */
const step = ref(0)
/** 后端的这张变更单；还没有保存过草稿时是 null */
const change = ref<MasterChangeDetail | null>(null)
/** 只看，不改 */
const view = ref(false)
/** 这张单的操作填不回表单：第一步只列出变更内容 */
const listOnly = ref(false)
/** 最近一次保存到后端的内容，用来判断要不要再保存 */
let savedKey = ''
const savedAt = ref('')
/** 正在做哪一件事（按钮转圈，不让连点） */
const working = ref<'' | 'save' | 'assess' | 'submit' | 'drop'>('')
const submitForm = reactive({ reason: '', eff: '', recalc: false, ack: false })

const title = computed(() => {
  const source = store.editor.source
  if (!source) return ''
  if (form.value) return `${view.value ? '查看' : '编辑'}${KIND_NAMES[form.value.kind]} · ${form.value.target}`
  if (source.kind === 'change') return change.value ? `${view.value ? '查看' : '编辑'}变更单 · ${change.value.target}` : '变更单'
  return `编辑${KIND_NAMES[source.kind]}`
})

async function loadAllBrands(): Promise<MillBrand[]> {
  const out: MillBrand[] = []
  let cursor: string | undefined
  for (let page = 0; page < 10; page++) {
    const r = await listMillBrands({ cursor, pageSize: 100 }, { silent: true })
    out.push(...r.items)
    if (!r.nextCursor) break
    cursor = r.nextCursor
  }
  return out
}

/** 一种第二维度现在用的是哪几段：找一个已经配了这一种的品名，取它第二维度的分段 */
async function loadSecBands(type: CategoryDim2Type, preferId: string): Promise<string[]> {
  const products = store.categories.value.flatMap((c) => c.products).filter((p) => p.dim2Type === type)
  const pick = products.find((p) => p.productId === preferId) ?? products[0]
  if (!pick) return []
  const info = await store.dimProduct(pick.productId)
  return (info.dims.find((d) => d.def.seq === 2)?.bands ?? []).map((b) => b.name)
}

async function build(source: FormSource): Promise<EditorForm | null> {
  if (source.kind === 'tpl') {
    const t = store.templateOf(source.templateCode)
    if (!t) return null
    const rollup = store.dimTemplates.value.find((x) => x.templateCode === t.templateCode)?.rollup ?? []
    return {
      kind: 'tpl',
      target: t.name,
      code: t.templateCode,
      name: t.name,
      dims: t.dims.map((d) => ({ seq: d.seq, name: d.name, valueKind: VALUE_KIND_NAMES[d.valueKind], unit: d.unit ?? '', apiField: d.apiField, required: d.required, note: d.note ?? '' })),
      path: rollup.length ? rollupText(rollup) : NO_DATA,
      branch: rollupHasBranch(rollup),
      categoryIds: store.categories.value.filter((c) => c.templateCodes.includes(t.templateCode)).map((c) => c.categoryId),
    }
  }
  if (source.kind === 'unit') {
    const c = store.categories.value.find((x) => x.categoryId === source.categoryId)
    if (!c) return null
    const steel = c.measureType === 'tonnage'
    const products = c.products.filter((p) => !p.longTail)
    const details = steel ? [] : await Promise.all(products.map((p) => store.productDetail(p.productId)))
    return {
      kind: 'unit',
      target: c.name,
      categoryId: c.categoryId,
      categoryName: c.name,
      products: products.map((p) => p.name).join('、'),
      steel,
      templateCode: c.templateCodes[0] ?? '',
      was: c.templateCodes[0] ?? '',
      units: details.map((d) => ({ productId: d.product.productId, name: d.product.name, unit: d.product.quantityUnit ?? '', convs: d.unitConversions.map((x) => ({ from: x.uploadUnit, k: x.factor })) })),
    }
  }
  if (source.kind === 'sec') {
    const hit = store.findProduct(source.productId)
    if (!hit) return null
    const [kg, neg] = await Promise.all([loadSecBands('kg', source.productId), loadSecBands('neg_tolerance', source.productId)])
    secBands.value = { kg, neg_tolerance: neg }
    return { kind: 'sec', target: hit.product.name, productId: hit.product.productId, dim: hit.product.dim2Type ?? '', basis: hit.product.kgBasis ?? 'per_meter' }
  }
  if (source.kind === 'band') {
    const hit = store.findProduct(source.productId)
    if (!hit) return null
    const info = await store.dimProduct(source.productId)
    const dim = info.dims.find((d) => d.def.seq === source.seq)
    if (!dim) return null
    const dimName = bandDimName(dim.def, hit.product.dim2Type)
    return {
      kind: 'band',
      target: `${hit.product.name} · ${dimName}`,
      productId: hit.product.productId,
      dimId: dim.def.dimId,
      bandKind: dim.bandKind,
      productName: hit.product.name,
      dimName,
      second: dim.def.seq !== 1,
      blankLabel: dim.def.blankLabel ?? '未分段',
      versionNo: dim.bandVersionNo,
      current: dim.bands.map((b) => b.name),
      bands: buildBandForm(dim),
    }
  }
  if (source.kind === 'val') {
    const info = await store.dimProduct(source.productId)
    const dim = info.dims.find((d) => d.def.dimId === source.dimId)
    return dim ? buildValForm(info, dim) : null
  }
  const b = source.brand
  /* 品牌重名的校验、厂家名对到哪个厂家都要看全部品牌；取不到不拦着编辑 */
  allBrands.value = await loadAllBrands().catch(() => [])
  if (!b) {
    return { kind: 'brand', target: '新增品牌', id: '', fixed: false, millId: '', mill: '', groupName: '', brand: '', aliases: [], categoryCodes: source.categoryCode ? [source.categoryCode] : [], ownerEnterpriseId: '', ownerName: '', basis: '' }
  }
  return {
    kind: 'brand',
    target: b.standardValue ? b.name : `${b.millName ?? NO_DATA} · ${b.name}`,
    id: b.brandId,
    fixed: b.standardValue,
    millId: b.millId ?? '',
    mill: b.millName ?? '',
    groupName: b.groupName ?? '',
    brand: b.name,
    aliases: [...b.aliases],
    categoryCodes: [...b.categoryCodes],
    ownerEnterpriseId: b.ownerEnterpriseId ?? '',
    ownerName: b.ownerEnterpriseId ? (b.ownerName ?? `企业 ${b.ownerEnterpriseId}`) : '',
    basis: '',
  }
}

const clone = <T,>(x: T): T => JSON.parse(JSON.stringify(x)) as T

/** 一张已有的变更单是在哪一种表单里填的；认不出来、或者要用的主数据已经不在了，返回 null */
async function sourceOfChange(detail: MasterChangeDetail): Promise<FormSource | null> {
  const hit = restoreSource(detail.ops, store.categories.value)
  if (!hit) return null
  if (hit.kind === 'unit') return { kind: 'unit', categoryId: hit.categoryId }
  if (hit.kind === 'sec') return { kind: 'sec', productId: hit.productId }
  if (hit.kind === 'band') {
    const info = await store.dimProduct(hit.productId)
    const dim = info.dims.find((d) => d.def.dimId === hit.dimId)
    return dim ? { kind: 'band', productId: hit.productId, seq: dim.def.seq } : null
  }
  if (hit.kind === 'brand-new') return { kind: 'brand', brand: null }
  const brand = (await loadAllBrands()).find((b) => b.brandId === hit.brandId)
  return brand ? { kind: 'brand', brand } : null
}

function resetFlow(): void {
  step.value = 0
  change.value = null
  view.value = false
  listOnly.value = false
  savedKey = ''
  savedAt.value = ''
  working.value = ''
  Object.assign(submitForm, { reason: '', eff: '', recalc: false, ack: false })
}

async function open(): Promise<void> {
  const source = store.editor.source
  if (!source) return
  const mine = ++seq
  state.value = 'loading'
  form.value = null
  base.value = null
  aliasInput.value = ''
  resetFlow()
  try {
    if (source.kind === 'change') {
      const detail = await getMasterChange({ changeId: source.changeId })
      if (mine !== seq) return
      /* 只有起草人能改自己的草稿；别的情况一律只看 */
      const editable = !source.view && detail.mine && (detail.status === 'draft' || detail.status === 'assessing')
      let built: EditorForm | null = null
      let origin: EditorForm | null = null
      if (editable) {
        const formSource = await sourceOfChange(detail).catch(() => null)
        built = formSource ? await build(formSource) : null
        if (mine !== seq) return
        origin = built ? clone(built) : null
        if (built && origin && !applyOps(built, origin, detail.ops)) built = origin = null
        if (built?.kind === 'brand' && !built.id) {
          const millId = built.millId
          built.mill = allBrands.value.find((b) => b.millId === millId)?.millName ?? ''
        }
      }
      change.value = detail
      view.value = !editable
      listOnly.value = !built
      base.value = origin
      form.value = built
      savedKey = built ? draftKey() : ''
      Object.assign(submitForm, { reason: detail.reason ?? '', eff: detail.effectiveDate ?? '', recalc: detail.recalcRequested, ack: detail.impactAcked })
      step.value = detail.impact && (view.value || detail.status === 'assessing') ? 1 : 0
      state.value = 'ok'
      return
    }
    const built = await build(source)
    if (mine !== seq) return
    if (!built) {
      state.value = 'failed'
      return
    }
    /* 型材第二维度：从表里的下拉框改了再进来的，表单里已经是改过的值，和现行的不一样 */
    base.value = clone(built)
    if (built.kind === 'sec' && source.kind === 'sec') {
      if (source.dim2Type !== undefined) built.dim = source.dim2Type ?? ''
      if (source.kgBasis) built.basis = source.kgBasis
    }
    /* 标准取值表：从候选取值清单进来的，带着要纳入的数值，或者要登记成等价写法的写法 */
    if (built.kind === 'val' && source.kind === 'val') {
      if (source.add) addValues(built, [source.add])
      if (source.aliasOf) {
        const near = aliasToNearest(built, source.aliasOf)
        ElMessage.info(near ? `已把 ${source.aliasOf} 填入最接近的取值 ${near.code} 的等价写法，可在表里改到别的取值上` : `${built.productName} 的${built.dimName}还没有取值表，先增加取值`)
      }
    }
    form.value = built
    state.value = 'ok'
  } catch {
    /* 失败的提示由请求层统一给出 */
    if (mine === seq) state.value = 'failed'
  }
}

watch(
  () => store.editor.open,
  (isOpen) => {
    if (isOpen) {
      void open()
      return
    }
    seq++
    /* 关掉时这张单可能刚建、刚改过状态：让“草稿与待复核的变更”跟上 */
    if (change.value && !view.value) void store.loadChanges()
  },
)

/* 新增品牌：填的厂家名对得上已经登记的厂家，就记下它的标识（接口按厂家的标识新增品牌） */
watch(
  () => (form.value?.kind === 'brand' && !form.value.id ? form.value.mill.trim() : null),
  (name) => {
    const f = form.value
    if (name === null || f?.kind !== 'brand') return
    f.millId = allBrands.value.find((b) => b.millName === name)?.millId ?? ''
  },
)

const changed = computed(() => {
  const f = form.value
  const o = base.value
  if (!f || !o) return false
  if (f.kind === 'band' && o.kind === 'band') return !!f.bands && !!o.bands && bandChanged(f.bands, o.bands)
  if (f.kind === 'sec' && o.kind === 'sec') return f.dim !== o.dim || (f.dim === 'kg' && f.basis !== o.basis)
  return JSON.stringify(f) !== JSON.stringify(o)
})

const categoryName = (code: string): string => store.categories.value.find((c) => c.categoryCode === code)?.name ?? code

const opsContext = computed<OpsContext>(() => ({
  categories: store.categories.value,
  otherTemplateCode: store.catTemplates.value.find((t) => t.name.startsWith('其他'))?.templateCode ?? '',
}))

/** 表单现在拼出来的操作 */
const ops = computed(() => (form.value && base.value ? editorOps(form.value, base.value, opsContext.value) : []))

/** 本次修改，一条一条的。表单填不回去的单子用它存下来的内容摘要 */
const diff = computed(() => {
  if (form.value && base.value) {
    return editorDiff(form.value, base.value, {
      categoryName: (id) => store.categories.value.find((c) => c.categoryId === id)?.name ?? id,
      categoryNameByCode: categoryName,
      templateName: (code) => store.templateOf(code)?.name ?? code,
    })
  }
  return change.value ? contentLines(change.value.content) : []
})

/** 不能进入下一步的原因（照原型的顺序）；表单本身没有问题时是空串 */
const invalid = computed(() => {
  const f = form.value
  const o = base.value
  if (!f || !o) return ''
  if (f.kind === 'band') {
    if (!f.bands || o.kind !== 'band' || !o.bands) return '这个维度没有可以编辑的分段'
    const bad = bandResult(f.bands, o.bands).checks.find((c) => !c.ok)
    if (bad) return `校验未通过：${bad.t}`
  }
  if (f.kind === 'tpl' && (!f.name.trim() || f.dims.some((d) => !d.name.trim()))) return '模板名称和维度名称不能为空'
  if (f.kind === 'brand') {
    const name = f.brand.trim()
    if (!name || (!f.fixed && !f.mill.trim())) return '生产厂家和品牌名称不能为空'
    if (!f.categoryCodes.length) return '至少选择一个适用的大类'
    const dup = allBrands.value.find((b) => b.brandId !== f.id && b.name === name && b.categoryCodes.some((c) => f.categoryCodes.includes(c)))
    if (dup) return `“${dup.categoryCodes.filter((c) => f.categoryCodes.includes(c)).map(categoryName).join('、')}”大类里已有同名品牌（${dup.millName ?? NO_DATA}），同一大类内品牌不能重名`
  }
  if (f.kind === 'val') {
    const bad = valChecks(f).find((c) => !c.ok)
    if (bad) return `校验未通过：${bad.t}`
  }
  if (f.kind === 'unit' && f.units.some((u) => u.convs.some((c) => !c.from.trim() || !(c.k !== null && c.k > 0)))) return '换算关系要填写上传写法和大于 0 的换算比例'
  if (!changed.value) return '还没有修改'
  return ''
})

/** 表单填得没有问题，但这样的修改接口现在表达不了：说明是哪一项，不让往下走 */
const gap = computed(() => {
  const f = form.value
  const o = base.value
  if (!f || !o || invalid.value) return ''
  const why = unsupported(f, o)
  if (why) return `${why}，这一项现在提交不了`
  return ops.value.length ? '' : '这些修改现在没有可以提交的接口'
})

/** 第一步不能保存、不能往下走的原因 */
const stop = computed(() => invalid.value || gap.value)

function addAlias(): void {
  const f = form.value
  const v = aliasInput.value.trim()
  if (f?.kind === 'brand' && v && !f.aliases.includes(v)) f.aliases.push(v)
  aliasInput.value = ''
}

/* ---- 保存草稿、影响评估、提交 ---- */

function draftKey(): string {
  const f = form.value
  return f ? JSON.stringify(editorDraft(f, ops.value, diff.value, opsContext.value)) : ''
}

const hhmm = (): string => dateTimeNow().slice(11, 16)
const dateTimeNow = (): string => new Date(Date.now() + 8 * 3600_000).toISOString().replace('T', ' ')

/** 把表单现在的内容存到后端的草稿里。表单填不回去的单子没有可存的，原样留着 */
async function persist(): Promise<void> {
  const f = form.value
  if (!f || listOnly.value) return
  const key = draftKey()
  if (change.value && key === savedKey) return
  const request = editorDraft(f, ops.value, diff.value, opsContext.value)
  if (!change.value) {
    change.value = await createMasterChange(request)
  } else {
    if (change.value.status === 'assessing') change.value = await reviseMasterChange({ changeId: change.value.changeId })
    change.value = await updateMasterChange({ changeId: change.value.changeId }, { revision: change.value.revision, ...request })
  }
  savedKey = key
  savedAt.value = hhmm()
}

async function saveDraft(): Promise<void> {
  if (working.value || stop.value) return
  working.value = 'save'
  try {
    await persist()
    if (change.value) ElMessage.success(`草稿已保存（${change.value.changeNo}），可以稍后在“草稿与待复核的变更”里继续编辑`)
  } catch {
    /* 失败的原因由请求层统一提示，弹窗留着 */
  } finally {
    working.value = ''
  }
}

async function toImpact(): Promise<void> {
  if (working.value || stop.value) return
  working.value = 'assess'
  try {
    await persist()
    if (change.value && change.value.status === 'draft') change.value = await assessMasterChange({ changeId: change.value.changeId })
    if (change.value?.impact) step.value = 1
  } catch {
    /* 同上 */
  } finally {
    working.value = ''
  }
}

const impact = computed(() => change.value?.impact ?? null)
const lead = computed(() => (store.editor.open ? dateAfter(EFFECT_LEAD_DAYS) : ''))
/** 最早可以填的生效日期：提交后第 7 日；大类变更要留出公示期，影响评估里给了最早哪一天，取晚的那个 */
const effMin = computed(() => {
  const notice = impact.value?.permission?.earliestEffectiveDate
  return notice && notice > lead.value ? notice : lead.value
})
const canRecalc = computed(() => impact.value?.history.treatment === 'recalc_on_request')

function toSubmit(): void {
  if (!view.value && !submitForm.eff) {
    submitForm.eff = effMin.value
  }
  step.value = 2
}

/** 第三步不能提交的原因 */
const submitBlock = computed(() => {
  const im = impact.value
  if (!im) return '还没有影响评估'
  if (im.permission?.losses.length) return '有厂家会失去范围，不能提交'
  if (!submitForm.reason.trim()) return '请填写变更原因'
  if (!submitForm.eff || submitForm.eff < effMin.value) return im.permission ? '生效日期要留出提前通知期' : `生效日期不能早于提交后第 ${EFFECT_LEAD_DAYS} 日`
  if (im.permission && !submitForm.ack) return '请核对权限影响评估并勾选确认'
  return ''
})

async function submit(): Promise<void> {
  const c = change.value
  if (working.value || !c || submitBlock.value) return
  try {
    await ElMessageBox.confirm(`${diff.value.join('；')}。生效日期 ${submitForm.eff}。提交后须由另一人复核，复核前可以撤回。`, '提交复核？', { confirmButtonText: '提交复核', cancelButtonText: '再想想', type: 'warning' })
  } catch {
    return
  }
  working.value = 'submit'
  try {
    const done = await submitMasterChange(
      { changeId: c.changeId },
      { reason: submitForm.reason.trim(), effectiveDate: submitForm.eff, ...(canRecalc.value ? { recalcRequested: submitForm.recalc } : {}), ...(impact.value?.permission ? { impactAcked: submitForm.ack } : {}) },
    )
    change.value = done
    ElMessage.success(`已提交复核（${done.changeNo}），须由另一人复核；复核前可以撤回`)
    store.editor.open = false
  } catch {
    /* 同上 */
  } finally {
    working.value = ''
  }
}

async function drop(): Promise<void> {
  const c = change.value
  if (c) {
    try {
      await ElMessageBox.confirm('放弃后草稿不保留。', '放弃这份草稿？', { confirmButtonText: '放弃草稿', cancelButtonText: '再想想', type: 'warning' })
    } catch {
      return
    }
    working.value = 'drop'
    try {
      if (c.status === 'assessing') await reviseMasterChange({ changeId: c.changeId })
      await discardMasterChange({ changeId: c.changeId })
      ElMessage.success(`已放弃草稿（${c.changeNo}）`)
      store.editor.open = false
    } catch {
      /* 同上 */
    } finally {
      working.value = ''
    }
    return
  }
  if (changed.value) {
    try {
      await ElMessageBox.confirm('修改尚未保存。', '放弃本次修改？', { confirmButtonText: '放弃', cancelButtonText: '再想想', type: 'warning' })
    } catch {
      return
    }
  }
  store.editor.open = false
}

const secDimBands = computed(() => (form.value?.kind === 'sec' && form.value.dim ? (secBands.value[form.value.dim] ?? []) : []))

defineExpose({ form, base, changed, invalid, gap, ops, diff, step, change })
</script>

<template>
  <ElDialog v-model="store.editor.open" :title="title" width="940px" top="5vh" :close-on-click-modal="false" data-dialog="editor">
    <ElSteps :active="step" simple style="margin-bottom:14px"><ElStep title="编辑" /><ElStep title="影响评估" /><ElStep :title="view ? '原因、生效日期与复核' : '填写原因和生效日期，提交'" /></ElSteps>
    <div v-if="view && change" class="tip-box small" style="margin-top:0" data-role="view-note">这是已提交的变更单（{{ change.changeNo }}），内容只读。评估结果随复核单保存。</div>
    <div v-if="state === 'loading'" v-loading="true" class="empty-block">&nbsp;</div>
    <div v-else-if="state === 'failed'" class="empty-block">加载失败　<ElButton link type="primary" @click="open">重试</ElButton></div>

    <!-- 第一步：这张单的操作填不回表单（不是在这个编辑器里填的），或者只看：列出变更内容 -->
    <div v-else-if="step === 0 && !form" data-role="list-only">
      <div class="row between mb8"><span><b>变更内容</b></span><span v-if="change" class="small muted">{{ change.changeNo }} · {{ STATUS_NAMES[change.status] }}</span></div>
      <ul class="rule-ul" style="margin:0 0 12px"><li v-for="x in diff" :key="x">{{ x }}</li></ul>
      <div v-if="!view" class="tip-box small">这张草稿不是在这个编辑器里填的，内容在这里改不了：可以接着做影响评估并提交，或者放弃后重新填。</div>
    </div>

    <fieldset v-else-if="step === 0 && form" style="border:0;padding:0;margin:0;min-width:0">

      <!-- 统计维度模板 -->
      <template v-if="form.kind === 'tpl'">
        <ElForm label-width="104px">
          <ElFormItem label="模板名称"><ElInput v-model="form.name" style="width:200px" maxlength="12" data-role="tpl-name" /><span class="small muted" style="margin-left:10px">模板键名 <span class="code">{{ form.code }}</span> 发布后不能改</span></ElFormItem>
          <ElFormItem label="维度定义">
            <table class="plain-table ed-table" data-table="tpl-dims">
              <thead><tr><th style="width:76px">维度</th><th style="width:150px">名称</th><th style="width:84px">取值类型</th><th style="width:110px">单位</th><th style="width:170px">接口字段</th><th style="width:60px">必填</th><th>说明</th></tr></thead>
              <tbody>
                <tr v-for="d in form.dims" :key="d.seq">
                  <td>{{ d.seq === 1 ? '第一维度' : '第二维度' }}</td>
                  <td><ElInput v-model="d.name" size="small" /></td>
                  <td><ElTooltip content="取值类型发布后不能改，要改须新建模板" placement="top"><span class="lock-val"><ElIcon><Lock /></ElIcon>{{ d.valueKind }}</span></ElTooltip></td>
                  <td><ElInput v-model="d.unit" size="small" placeholder="无" /></td>
                  <td><ElTooltip content="接口字段的键名发布后不能改" placement="top"><span class="lock-val code"><ElIcon><Lock /></ElIcon>{{ d.apiField }}</span></ElTooltip></td>
                  <td><ElSwitch v-model="d.required" size="small" /></td>
                  <td><ElInput v-model="d.note" size="small" placeholder="选填" /></td>
                </tr>
              </tbody>
            </table>
            <div class="small muted" style="line-height:1.6">有品名在用的模板不能删除维度。第一维度改为选填后，缺少它的行仍进入待映射队列；第二维度缺失的归入“未分段”。</div>
          </ElFormItem>
          <ElFormItem label="披露层级路径">
            <ElRadioGroup :model-value="0" class="path-radio">
              <ElRadio :value="0"><b>{{ form.path }}</b><ElTag v-if="form.branch" size="small" effect="plain" style="margin-left:6px">并存层级，系统给出</ElTag><div class="small muted">现在用的路径</div></ElRadio>
            </ElRadioGroup>
            <div class="small muted" style="line-height:1.6">只能从系统列出的合法路径中选：每一步只把一个维度变粗。并存层级（【】内的两层）由系统给出，可以选用，不能自行配置出其他互相交叉的层级。</div>
            <div class="small wait-note" style="line-height:1.6" data-role="wait-note">{{ WAITING.paths }}</div>
          </ElFormItem>
          <ElFormItem label="归属的大类">
            <ElSelect v-model="form.categoryIds" multiple style="width:100%" data-role="tpl-categories"><ElOption v-for="c in store.categories.value" :key="c.categoryId" :label="c.name + (c.steel ? '' : '（非钢材）')" :value="c.categoryId" /></ElSelect>
            <div class="small muted" style="line-height:1.6">加入一个大类，等于把它的品名改归到这个模板；从这里移出的大类回到“其他品类”模板。</div>
          </ElFormItem>
        </ElForm>
      </template>

      <!-- 品名归属与计量单位 -->
      <template v-else-if="form.kind === 'unit'">
        <ElForm label-width="120px">
          <ElFormItem label="大类"><b>{{ form.categoryName }}</b><span class="small muted" style="margin-left:10px">{{ form.products }}</span></ElFormItem>
          <ElFormItem label="统计维度模板">
            <ElSelect v-model="form.templateCode" style="width:180px" data-role="unit-template"><ElOption v-for="t in store.catTemplates.value" :key="t.templateCode" :label="t.name + '（' + t.dims.map((x) => x.name).join(' + ') + '）'" :value="t.templateCode" /></ElSelect>
            <div v-if="form.templateCode !== form.was" class="small" style="line-height:1.7;color:#9a6400" data-role="unit-avail">新模板的必备维度在近 90 天历史数据中的可得率：{{ NO_DATA }}。可得率低的维度，改归后大量数据会归入“未分段”或进入待映射。<span class="muted">（{{ WAITING.avail }}）</span></div>
          </ElFormItem>
          <ElFormItem label="计量类型"><span class="unit-pill" :class="{ ns: !form.steel }">{{ form.steel ? '吨位' : '数量' }}</span><span class="lock-val" style="margin-left:10px"><ElIcon><Lock /></ElIcon>该大类的品名已有数据，计量类型不能改；要改须新建品名并迁移映射</span></ElFormItem>
          <ElFormItem v-if="!form.steel" label="数量单位">
            <table class="plain-table ed-table" data-table="unit-convs">
              <thead><tr><th style="width:130px">品名</th><th style="width:110px">标准数量单位</th><th>可换算的上传单位（写法 = 换算成多少个标准单位）</th></tr></thead>
              <tbody>
                <tr v-for="u in form.units" :key="u.productId">
                  <td>{{ u.name }}</td>
                  <td><ElSelect v-model="u.unit" size="small" style="width:84px"><ElOption v-for="x in QUANTITY_UNITS.includes(u.unit) || !u.unit ? QUANTITY_UNITS : [u.unit, ...QUANTITY_UNITS]" :key="x" :label="x" :value="x" /></ElSelect></td>
                  <td><span v-for="(c, i) in u.convs" :key="i" class="conv-item"><ElInput v-model="c.from" size="small" style="width:64px" placeholder="写法" /> = <ElInputNumber v-model="c.k" size="small" :min="0.001" :step="1" :controls="false" style="width:64px" /> {{ u.unit }}<ElIcon class="x" @click="u.convs.splice(i, 1)"><Close /></ElIcon></span><ElButton size="small" link type="primary" data-role="add-conv" @click="u.convs.push({ from: '', k: 1 })">+ 换算关系</ElButton></td>
                </tr>
              </tbody>
            </table>
            <div class="small muted" style="line-height:1.6">上传单位与标准单位不同、且这里没有换算关系的，拒收（UNIT_MISMATCH）。吨位与数量不互相换算。</div>
          </ElFormItem>
        </ElForm>
      </template>

      <!-- 型材的第二维度 -->
      <template v-else-if="form.kind === 'sec'">
        <ElForm label-width="120px">
          <ElFormItem label="品名"><b>{{ form.target }}</b></ElFormItem>
          <ElFormItem label="第二维度"><ElRadioGroup v-model="form.dim" data-role="sec-dim"><ElRadio value="kg">公斤段</ElRadio><ElRadio value="neg_tolerance">负差段</ElRadio><ElRadio value="">暂不配置（只披露到规格）</ElRadio></ElRadioGroup></ElFormItem>
          <ElFormItem v-if="form.dim === 'kg'" label="公斤数口径"><ElRadioGroup v-model="form.basis"><ElRadio value="per_meter">每米重量</ElRadio><ElRadio value="per_piece">单支重量（须同时有长度）</ElRadio></ElRadioGroup></ElFormItem>
          <ElFormItem v-if="form.dim" label="采用的分段"><ElTag v-for="b in secDimBands" :key="b" effect="plain" style="margin-right:6px">{{ b }}</ElTag><span v-if="!secDimBands.length" class="muted">{{ NO_DATA }}</span><div class="small muted">分段点在“分段字典”里维护，这里只选用哪一种</div></ElFormItem>
          <ElFormItem v-if="form.dim" label="下游必填字段"><span class="code">{{ form.dim === 'kg' ? DIM2_FIELDS.kg + '、unitWeightBasis' : DIM2_FIELDS.neg_tolerance }}</span></ElFormItem>
        </ElForm>
        <div class="tip-box small">一个品名只用一种，上游查询、看板、导出按这里的配置出列，不提供切换。公斤段与负差段互不嵌套：已有数据的品名改类型后，历史数据不按新类型重算。</div>
      </template>

      <!-- 分段字典、规格段方案：同一个编辑器 -->
      <template v-else-if="form.kind === 'band'">
        <BandEditor
          v-if="form.bands && base && base.kind === 'band' && base.bands"
          v-model="form.bands"
          :base="base.bands"
          :product-name="form.productName"
          :dim-name="form.dimName"
          :second="form.second"
          :blank-label="form.blankLabel"
          :version-no="form.versionNo"
          :current="form.current"
        />
        <div v-else class="empty-block">这个维度没有可以编辑的分段</div>
      </template>

      <!-- 标准取值表 -->
      <ValPanel v-else-if="form.kind === 'val'" :form="form" />

      <!-- 生产厂家与品牌（MD-31） -->
      <template v-else>
        <ElForm label-width="124px">
          <ElFormItem label="所属的生产厂家"><ElInput v-if="!form.fixed" v-model="form.mill" style="width:300px" placeholder="生产厂家的标准名" data-role="brand-mill" /><span v-else class="muted">标准值“无品牌”不对应具体厂家</span></ElFormItem>
          <ElFormItem label="品牌名称"><ElInput v-model="form.brand" :disabled="form.fixed || !!form.id" style="width:200px" data-role="brand-name" /><span v-if="form.id" class="small muted" style="margin-left:8px">已启用的品牌不能改名；改名请新增品牌并把旧名登记为别名</span></ElFormItem>
          <ElFormItem label="简称、别名">
            <span class="alias-tags"><ElTag v-for="a in form.aliases" :key="a" size="small" type="info" closable @close="form.aliases.splice(form.aliases.indexOf(a), 1)">{{ a }}</ElTag></span>
            <ElInput v-model="aliasInput" size="small" style="width:150px;margin-left:6px" placeholder="输入后回车" data-role="brand-alias" @keyup.enter="addAlias" /><ElButton size="small" style="margin-left:6px" @click="addAlias">加入</ElButton>
          </ElFormItem>
          <ElFormItem label="适用的大类">
            <ElSelect v-model="form.categoryCodes" multiple style="width:100%" data-role="brand-categories"><ElOption v-for="c in store.categories.value" :key="c.categoryCode" :label="c.steel ? c.name : c.name + '（非钢材）'" :value="c.categoryCode" /></ElSelect>
            <div class="small muted" style="line-height:1.6">品牌只在这些大类内识别和匹配；别的大类里同名的品牌是另一条记录。</div>
          </ElFormItem>
          <ElFormItem v-if="!form.fixed" label="关联的购买主体">
            <ElSelect :model-value="form.ownerName" disabled placeholder="不关联" style="width:320px" :title="WAITING.owner"><ElOption v-if="form.ownerName" :label="form.ownerName" :value="form.ownerName" /></ElSelect>
            <div class="small muted" style="line-height:1.6">关联后，该购买主体在上游厂家端把这个品牌看作“本厂品牌”。只能关联到已取得厂家资格的购买主体。</div>
            <div class="small wait-note" style="line-height:1.6" data-role="wait-note">{{ WAITING.owner }}</div>
          </ElFormItem>
          <ElFormItem v-if="!form.fixed" label="归属依据"><ElInput v-model="form.basis" style="width:100%" placeholder="商标注册号或授权文件，如 商标注册证 第 1234567 号（示例）" /></ElFormItem>
        </ElForm>
        <div v-if="form.fixed" class="tip-box small">“无品牌”是标准值：非钢材的货物没有品牌、或 ERP 里没有记录时映射到这里，在上游厂家端计入“其他品牌”，不单列。这里可以维护它的别名（下游常见的写法）和适用的大类。</div>
        <div v-else class="tip-box orange small">品牌与购买主体的关联错误，会让一家厂家把别家的品牌看成本厂，属于披露事故。修改关联须核对商标注册或授权文件，并由另一人复核。</div>
      </template>
    </fieldset>

    <!-- 影响评估（MD-30） -->
    <template v-else-if="step === 1 && impact">
      <div class="row between mb8"><span><b>本次修改</b></span></div>
      <ul class="rule-ul" style="margin:0 0 12px" data-role="diff"><li v-for="x in diff" :key="x">{{ x }}</li><li v-if="!diff.length" class="muted">没有修改</li></ul>
      <table class="plain-table" data-table="impact">
        <thead><tr><th style="width:250px">评估项</th><th class="r" style="width:150px">变更前</th><th class="r" style="width:150px">变更后</th><th>说明</th></tr></thead>
        <tbody>
          <tr v-for="(r, i) in impact.rows" :key="i"><td>{{ r.item }}</td><td class="r num">{{ r.before }}</td><td class="r num">{{ r.after }}</td><td class="small muted">{{ r.note }}</td></tr>
          <tr v-if="!impact.rows.length"><td colspan="4" class="muted" style="text-align:center">这张变更没有逐项的评估</td></tr>
        </tbody>
      </table>
      <dl class="kv mt12" style="grid-template-columns:150px 1fr" data-role="impact-kv">
        <dt>历史数据</dt><dd><ElTag size="small" :type="historyTagType(impact.history.treatment)" effect="plain">{{ impact.history.label }}</ElTag> {{ impact.history.detail }}</dd>
        <dt>下游</dt><dd>{{ impact.downstream }}</dd>
        <dt>版本</dt><dd>{{ impact.version }}</dd>
      </dl>
      <div v-for="w in impact.warnings" :key="w" class="tip-box orange small mt12" data-role="impact-warning">{{ w }}</div>
      <template v-if="impact.permission">
        <div class="row between mb8 mt12"><span><b>权限影响评估</b></span></div>
        <PermissionImpact :permission="impact.permission" />
      </template>
    </template>

    <!-- 提交 -->
    <template v-else-if="step === 2 && impact">
      <ElForm label-width="104px">
        <ElFormItem label="变更内容"><div style="line-height:1.7"><div v-for="x in diff" :key="x">{{ x }}</div></div></ElFormItem>
        <ElFormItem label="变更原因"><ElInput v-model="submitForm.reason" type="textarea" :rows="2" :disabled="view" placeholder="必填，例如：DN65–150 一段长期不足阈值，上卷率偏高；品类业务人员建议按 DN100 拆开" data-role="reason" /></ElFormItem>
        <ElFormItem label="生效日期">
          <ElDatePicker v-model="submitForm.eff" type="date" value-format="YYYY-MM-DD" style="width:170px" :clearable="false" :disabled="view" :disabled-date="beforeDate(effMin)" data-role="eff" />
          <span v-if="!view" class="small muted" style="margin-left:10px">{{ impact.permission ? `不早于 ${effMin}（大类变更要留出 ${impact.permission.noticeDays} 天公示期）` : `不早于提交后第 ${EFFECT_LEAD_DAYS} 日（${effMin}）` }}，生效前向上游公告；到生效日期自动生效并通过字典接口下发</span>
        </ElFormItem>
        <ElFormItem label="历史数据"><ElCheckbox v-model="submitForm.recalc" :disabled="view || !canRecalc">申请按新方案重算历史数据</ElCheckbox><span class="small muted" style="margin-left:8px">{{ canRecalc ? '本次是嵌套的变更，可以申请' : `本次变更${impact.history.label}，不能申请` }}</span></ElFormItem>
        <ElFormItem v-if="impact.permission" label="权限影响"><ElCheckbox v-model="submitForm.ack" :disabled="view" data-role="ack">我已核对权限影响评估，受影响的名单随复核单保存</ElCheckbox></ElFormItem>
        <ElFormItem label="复核">
          <span v-if="!view">提交人 <b>{{ session.userName }}</b>；须由<b>另一人</b>复核，提交人不能复核本人的变更。复核前可以撤回。</span>
          <span v-else-if="change">提交人 <b>{{ change.submitterName }}</b>　状态 <ElTag size="small">{{ STATUS_NAMES[change.status] }}</ElTag><template v-if="change.reviewerName">　复核人 <b>{{ change.reviewerName }}</b></template><template v-if="change.reviewComment">　复核意见：{{ change.reviewComment }}</template><div v-if="change.applyError" class="small" style="color:#d03050">到生效日期没能生效：{{ change.applyError }}（系统会过一会儿再试）</div></span>
        </ElFormItem>
      </ElForm>
    </template>
    <div v-else-if="state === 'ok'" class="empty-block" data-role="no-impact">这张变更单还没有做影响评估</div>

    <div v-if="state === 'ok' && step === 0 && form && form.kind === 'tpl'" class="tip-box orange small mt12" data-role="waiting">{{ WAITING.template }}</div>

    <template #footer>
      <div class="row between">
        <span class="small muted" data-role="saved">{{ view ? '' : change ? `草稿已保存${savedAt ? ' ' + savedAt : ''}（${change.changeNo}）` : '尚未保存草稿' }}</span>
        <span>
          <span v-if="state === 'ok' && !view && step === 0 && form" class="small wait-note" data-role="block">{{ invalid }}</span>
          <span v-if="state === 'ok' && !view && step === 0 && form && gap" class="small wait-note" data-role="gap">{{ gap }}</span>
          <span v-if="state === 'ok' && !view && step === 2" class="small wait-note" data-role="block">{{ submitBlock }}</span>
          <ElButton v-if="!view" :loading="working === 'drop'" @click="drop">放弃</ElButton>
          <ElButton v-if="!view" :disabled="state !== 'ok' || (step === 0 && (!!stop || !form))" :loading="working === 'save'" @click="saveDraft">保存草稿</ElButton>
          <ElButton v-if="step > 0 && state === 'ok'" @click="step--">上一步</ElButton>
          <ElTooltip v-if="step === 0 && !view" :disabled="!stop" :content="stop" placement="top"><span style="margin-left:12px"><ElButton type="primary" :disabled="state !== 'ok' || !!stop" :loading="working === 'assess'" @click="toImpact">下一步：影响评估</ElButton></span></ElTooltip>
          <ElButton v-if="state === 'ok' && ((view && step === 0) || step === 1) && impact" type="primary" @click="step === 1 ? toSubmit() : step++">下一步</ElButton>
          <ElButton v-if="step === 2 && !view" type="primary" :disabled="!!submitBlock" :loading="working === 'submit'" @click="submit">提交复核</ElButton>
          <ElButton v-if="view" @click="store.editor.open = false">关闭</ElButton>
        </span>
      </div>
    </template>
  </ElDialog>
</template>

<style scoped src="./master-category.css"></style>
