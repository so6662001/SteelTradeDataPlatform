<script setup lang="ts">
/* 主数据编辑器（MD-29）：统计维度模板、品名归属与计量单位、型材第二维度、分段字典、生产厂家与品牌共用一个弹窗，
 * 三步：编辑 → 影响评估 → 填写原因和生效日期，提交。
 * 这里做了第一步（各种对象的表单和校验）。保存草稿、影响评估、提交要等主数据变更流程的接口（T-M1-05），
 * 后两步的页面归 T-M1-14；所以底部的按钮现在点不了，旁边写着为什么。
 * 表单的初始内容都从只读接口来，关掉弹窗不留任何东西。 */
import { Close, Lock } from '@element-plus/icons-vue'
import {
  ElButton,
  ElDialog,
  ElForm,
  ElFormItem,
  ElIcon,
  ElInput,
  ElInputNumber,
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
import { computed, ref, watch } from 'vue'
import { listMillBrands, type CategoryDim2Type, type CategoryKgBasis, type MillBrand } from '@/api/sdp-biz-api'
import BandEditor from './BandEditor.vue'
import { bandChanged, bandResult, buildBandForm, type BandForm } from './bands'
import { useMasterCategory, type EditorKind, type EditorSource } from './store'
import { DIM2_FIELDS, NO_DATA, VALUE_KIND_NAMES, WAITING, bandDimName, rollupHasBranch, rollupText } from './text'

const store = useMasterCategory()

const KIND_NAMES: Record<EditorKind, string> = { tpl: '统计维度模板', unit: '品名归属与计量单位', sec: '型材第二维度', band: '分段字典', brand: '生产厂家与品牌' }

/** 非钢材品名可选的标准数量单位（照原型） */
const QUANTITY_UNITS = ['个', '套', '片', '件', '米', '张']

interface TplForm {
  kind: 'tpl'
  target: string
  code: string
  name: string
  dims: { seq: number; name: string; valueKind: string; unit: string; apiField: string; required: boolean; note: string }[]
  path: string
  branch: boolean
  categoryIds: string[]
}

interface UnitForm {
  kind: 'unit'
  target: string
  categoryName: string
  products: string
  steel: boolean
  templateCode: string
  was: string
  units: { productId: string; name: string; unit: string; convs: { from: string; k: number | null }[] }[]
}

interface SecForm {
  kind: 'sec'
  target: string
  productId: string
  dim: CategoryDim2Type | ''
  basis: CategoryKgBasis
}

interface BandKindForm {
  kind: 'band'
  target: string
  productName: string
  dimName: string
  second: boolean
  blankLabel: string
  versionNo: number | null
  current: string[]
  /** 这个维度没有可以编辑的分段时是 null */
  bands: BandForm | null
}

interface BrandForm {
  kind: 'brand'
  target: string
  id: string
  fixed: boolean
  mill: string
  brand: string
  aliases: string[]
  categoryCodes: string[]
  ownerName: string
  basis: string
}

type EditorForm = TplForm | UnitForm | SecForm | BandKindForm | BrandForm

const state = ref<'loading' | 'failed' | 'ok'>('loading')
const form = ref<EditorForm | null>(null)
/** 打开时的内容，用来判断有没有改动 */
const base = ref<EditorForm | null>(null)
/** 品牌重名校验用的全部品牌；取不到时不在页面上校验，由后端把关 */
const allBrands = ref<MillBrand[]>([])
/** 型材第二维度：两种分段各有哪几段（从已经配置了这一种的品名取） */
const secBands = ref<Partial<Record<CategoryDim2Type, string[]>>>({})
const aliasInput = ref('')
let seq = 0

const title = computed(() => {
  const source = store.editor.source
  return source ? `编辑${KIND_NAMES[source.kind]}${form.value ? ` · ${form.value.target}` : ''}` : ''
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

async function build(source: EditorSource): Promise<EditorForm | null> {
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
      productName: hit.product.name,
      dimName,
      second: dim.def.seq !== 1,
      blankLabel: dim.def.blankLabel ?? '未分段',
      versionNo: dim.bandVersionNo,
      current: dim.bands.map((b) => b.name),
      bands: buildBandForm(dim),
    }
  }
  const b = source.brand
  /* 品牌重名的校验要看全部品牌；取不到不拦着编辑 */
  allBrands.value = await loadAllBrands().catch(() => [])
  if (!b) return { kind: 'brand', target: '新增品牌', id: '', fixed: false, mill: '', brand: '', aliases: [], categoryCodes: source.categoryCode ? [source.categoryCode] : [], ownerName: '', basis: '' }
  return {
    kind: 'brand',
    target: b.standardValue ? b.name : `${b.millName ?? NO_DATA} · ${b.name}`,
    id: b.brandId,
    fixed: b.standardValue,
    mill: b.millName ?? '',
    brand: b.name,
    aliases: [...b.aliases],
    categoryCodes: [...b.categoryCodes],
    ownerName: b.ownerEnterpriseId ? (b.ownerName ?? `企业 ${b.ownerEnterpriseId}`) : '',
    basis: '',
  }
}

const clone = <T,>(x: T): T => JSON.parse(JSON.stringify(x)) as T

async function open(): Promise<void> {
  const source = store.editor.source
  if (!source) return
  const mine = ++seq
  state.value = 'loading'
  form.value = null
  base.value = null
  aliasInput.value = ''
  try {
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
    if (isOpen) void open()
    else seq++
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
  if (f.kind === 'unit' && f.units.some((u) => u.convs.some((c) => !c.from.trim() || !(c.k !== null && c.k > 0)))) return '换算关系要填写上传写法和大于 0 的换算比例'
  return changed.value ? '' : '还没有修改'
})

function addAlias(): void {
  const f = form.value
  const v = aliasInput.value.trim()
  if (f?.kind === 'brand' && v && !f.aliases.includes(v)) f.aliases.push(v)
  aliasInput.value = ''
}

async function drop(): Promise<void> {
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

defineExpose({ form, base, changed, invalid })
</script>

<template>
  <ElDialog v-model="store.editor.open" :title="title" width="940px" top="5vh" :close-on-click-modal="false" data-dialog="editor">
    <ElSteps :active="0" simple style="margin-bottom:14px"><ElStep title="编辑" /><ElStep title="影响评估" /><ElStep title="填写原因和生效日期，提交" /></ElSteps>
    <!-- 和原型一样用 fieldset 包住第一步的表单：以后“查看”在途的变更时整块置为不可改（T-M1-14） -->
    <fieldset style="border:0;padding:0;margin:0;min-width:0">
      <div v-if="state === 'loading'" v-loading="true" class="empty-block">&nbsp;</div>
      <div v-else-if="state === 'failed' || !form" class="empty-block">加载失败　<ElButton link type="primary" @click="open">重试</ElButton></div>

      <!-- 统计维度模板 -->
      <template v-else-if="form.kind === 'tpl'">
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

      <!-- 生产厂家与品牌（MD-31） -->
      <template v-else>
        <ElForm label-width="124px">
          <ElFormItem label="所属的生产厂家"><ElInput v-if="!form.fixed" v-model="form.mill" style="width:300px" placeholder="生产厂家的标准名，如 华固连接件制造" data-role="brand-mill" /><span v-else class="muted">标准值“无品牌”不对应具体厂家</span></ElFormItem>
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

    <div v-if="state === 'ok'" class="tip-box orange small mt12" data-role="waiting">{{ WAITING.submit }}</div>

    <template #footer>
      <div class="row between">
        <span class="small muted">尚未保存草稿</span>
        <span>
          <span v-if="state === 'ok'" class="small wait-note" data-role="block">{{ invalid }}</span>
          <ElButton @click="drop">放弃</ElButton>
          <ElButton disabled :title="WAITING.submit">保存草稿</ElButton>
          <span style="margin-left:12px"><ElButton type="primary" disabled>下一步：影响评估</ElButton></span>
        </span>
      </div>
    </template>
  </ElDialog>
</template>

<style scoped src="./master-category.css"></style>
