<script setup lang="ts">
/* “统计维度模板、计量单位与分段字典”卡片：统计维度模板、品名归属与计量单位（含型材的第二维度）、分段字典三个页签，
 * 以及标准取值表、品名披露粒度、规格归一三个页签（各是一个组件，第一次点开才挂上去、才取数）。
 * 模板的版本、分段的上一版本现在没有接口，写“—”。 */
import { ElButton, ElOption, ElOptionGroup, ElSelect, ElTabPane, ElTabs, ElTag, vLoading } from 'element-plus'
import { computed, reactive, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import type { Category, CategoryDim2Type, CategoryKgBasis, CategoryProduct, CategoryProductDetail, DimensionProduct, DimensionProductDim } from '@/api/sdp-biz-api'
import NormTab from './NormTab.vue'
import { useMasterCategory } from './store'
import {
  BAND_KIND_NAMES,
  DIM2_FIELDS,
  DIM2_NAMES,
  bandDimName,
  KG_BASIS_NAMES,
  MEASURE_NAMES,
  NO_DATA,
  OPEN_DEPTH,
  WAITING,
  conversionText,
  dimMetaText,
  kgRangeText,
  rollupHasBranch,
  rollupNote,
  rollupText,
} from './text'

const store = useMasterCategory()
const router = useRouter()

/** 后三个页签点开过没有：没点开过的不挂、不取数 */
const visited = reactive<Record<string, boolean>>({})
watch(
  () => store.dimTab.value,
  (tab) => (visited[tab] = true),
  { immediate: true },
)

type Loaded<T> = { state: 'loading' } | { state: 'failed' } | { state: 'ok'; data: T }

/** 按品名取的统计维度（分段、理论重量）和品名详情（可换算的上传单位）；页签里用到哪个品名才取哪个 */
const dimInfo = reactive(new Map<string, Loaded<DimensionProduct>>())
const detailInfo = reactive(new Map<string, Loaded<CategoryProductDetail>>())

function ensure<T>(cache: Map<string, Loaded<T>>, productId: string, run: (id: string) => Promise<T>, force = false): void {
  const hit = cache.get(productId)
  if (hit && !(force && hit.state === 'failed')) return
  cache.set(productId, { state: 'loading' })
  run(productId).then(
    (data) => cache.set(productId, { state: 'ok', data }),
    () => cache.set(productId, { state: 'failed' }),
  )
}

const dimOf = (productId: string): DimensionProduct | null => {
  const hit = dimInfo.get(productId)
  return hit && hit.state === 'ok' ? hit.data : null
}

/* ---- 统计维度模板 ---- */

const templateRows = computed(() =>
  store.dimTemplates.value.map((t) => {
    const cat = store.templateOf(t.templateCode)
    return {
      code: t.templateCode,
      name: t.name,
      dims: cat ? cat.dims : [],
      path: rollupText(t.rollup),
      both: rollupHasBranch(t.rollup),
      note: rollupNote(cat ? cat.dims : [], t.dims),
      categories: store.categories.value.filter((c) => c.templateCodes.includes(t.templateCode)).map((c) => c.name),
      measureTypes: cat ? cat.measureTypes : [],
    }
  }),
)

/* ---- 品名归属与计量单位 ---- */

const realProducts = (c: Category): CategoryProduct[] => c.products.filter((p) => !p.longTail)

const unitRows = computed(() =>
  store.categories.value.map((c) => ({
    category: c,
    products: realProducts(c).map((p) => p.name).join('、'),
    template: c.templateCodes.map((code) => store.templateOf(code)?.name ?? code).join('、') || NO_DATA,
  })),
)

const quantityProducts = computed(() => store.categories.value.filter((c) => c.measureType === 'quantity').flatMap(realProducts))

const firstQuantityCategory = computed(() => store.categories.value.find((c) => c.measureType === 'quantity') ?? null)

function conversionOf(productId: string): string {
  const hit = detailInfo.get(productId)
  if (!hit || hit.state === 'loading') return '加载中'
  return hit.state === 'failed' ? '加载失败' : conversionText(hit.data.unitConversions)
}

/** 第二维度按品名配置的模板（型材）：模板里有一个维度的取值来源是“按品名配置的公斤段或负差段” */
const dim2TemplateCodes = computed(() => store.dimTemplates.value.filter((t) => t.dims.some((d) => d.valueSource === 'product_dim2')).map((t) => t.templateCode))

const sectionProducts = computed(() => store.categories.value.flatMap(realProducts).filter((p) => dim2TemplateCodes.value.includes(p.templateCode)))

function dim2Of(productId: string): DimensionProductDim | null {
  return dimOf(productId)?.dims.find((d) => d.def.valueSource === 'product_dim2') ?? null
}

/** 公斤段的例子：拿理论重量表的第一个型号，把各段的比值换成每米公斤数 */
function kgExample(p: CategoryProduct): string {
  const info = dimOf(p.productId)
  const dim2 = dim2Of(p.productId)
  if (!info || !dim2 || !info.theoryWeights.length) return ''
  const w = info.theoryWeights[0]
  const ranges = kgRangeText(dim2.bands, w.kgPerMeter)
  return `例：${w.modelCode} 理重 ${w.kgPerMeter} kg/m${ranges.length ? `，${ranges.length === 4 ? '四' : ranges.length}段为 ${ranges.join('、')} kg/m` : ''}`
}

function changeDim2(p: CategoryProduct, value: CategoryDim2Type): void {
  if (value !== p.dim2Type) store.openEditor({ kind: 'sec', productId: p.productId, dim2Type: value, kgBasis: p.kgBasis })
}

function changeBasis(p: CategoryProduct, value: CategoryKgBasis): void {
  if (value !== p.kgBasis) store.openEditor({ kind: 'sec', productId: p.productId, dim2Type: p.dim2Type, kgBasis: value })
}

/* ---- 分段字典 ---- */

const bandProductId = ref('')

const bandHit = computed(() => (bandProductId.value ? store.findProduct(bandProductId.value) : null))

const bandState = computed(() => (bandProductId.value ? (dimInfo.get(bandProductId.value)?.state ?? 'loading') : 'loading'))

const bandInfo = computed(() => {
  const hit = bandHit.value
  const info = hit ? dimOf(hit.product.productId) : null
  if (!hit || !info) return null
  const [d1, d2] = info.dims
  const flat = info.dims.length > 0 && info.dims.every((d) => d.def.discloseMode === 'actual')
  const open = hit.category.depth !== null && hit.category.depth >= OPEN_DEPTH
  const base = { templateName: info.templateName, steel: hit.category.steel, unit: hit.product.quantityUnit ?? '吨', open }
  if (flat) {
    const enabled = (d: DimensionProductDim | undefined) => (d ? d.values.filter((v) => v.status === 'enabled').map((v) => v.displayName) : [])
    const extra = (d: DimensionProductDim | undefined) => (d ? [d.def.otherLabel, d.def.blankLabel].filter((x): x is string => !!x) : [])
    return { ...base, flat: true as const, d1: d1.def.name, d2: d2 ? d2.def.name : '', specs: enabled(d1), specExtra: extra(d1), vals: enabled(d2), valExtra: extra(d2) }
  }
  const dim2Name = d2 ? bandDimName(d2.def, hit.product.dim2Type) : ''
  const rows = info.dims
    .filter((d) => d.bands.length > 0)
    .map((d) => {
      const first = d.def.seq === 1
      const fine = d.values.filter((v) => v.status === 'enabled').length
      return {
        seq: d.def.seq,
        dim: bandDimName(d.def, hit.product.dim2Type),
        level: first ? `第一维度${fine ? '（单规格之上的一层）' : ''}` : '第二维度',
        type: d.bandKind ? BAND_KIND_NAMES[d.bandKind] : NO_DATA,
        bands: d.bands.map((b) => b.name),
        note: first
          ? fine
            ? `已配置单规格 ${fine} 个，单规格不足阈值时上卷到这一层`
            : '未配置单规格，第一维度以这一层为最细'
          : `缺少该维度的数据归入“${d.def.blankLabel ?? '未分段'}”，只参与更粗层级的聚合${d.def.valueSource === 'product_dim2' ? `；该品名固定用${dim2Name}，在“品名归属与计量单位”页签里配置` : ''}`,
        versionNo: d.bandVersionNo,
        effectiveDate: d.bandEffectiveDate,
      }
    })
  return { ...base, flat: false as const, rows }
})

const bandVersion = computed(() => {
  const info = bandInfo.value
  const row = info && !info.flat ? info.rows[0] : undefined
  return row && row.versionNo !== null ? { no: `V${row.versionNo}`, date: row.effectiveDate } : null
})

function loadDim(productId: string, force = false): void {
  ensure(dimInfo, productId, store.dimProduct, force)
}

watch(
  () => store.categories.value,
  (list) => {
    dimInfo.clear()
    detailInfo.clear()
    const all = list.flatMap(realProducts)
    if (!all.some((p) => p.productId === bandProductId.value)) bandProductId.value = all.length ? all[0].productId : ''
  },
  { immediate: true },
)

/* 页签里要用的按品名的数据，到了那个页签才取 */
watch(
  [() => store.dimTab.value, sectionProducts, quantityProducts, bandProductId],
  ([tab]) => {
    if (tab === 'unit') {
      sectionProducts.value.forEach((p) => loadDim(p.productId))
      quantityProducts.value.forEach((p) => ensure(detailInfo, p.productId, store.productDetail))
    } else if (tab === 'band' && bandProductId.value) {
      loadDim(bandProductId.value)
    }
  },
  { immediate: true },
)

defineExpose({ bandProductId })
</script>

<template>
  <div id="dim" class="card" data-block="dim">
    <div class="card-title">
      <span>统计维度模板、计量单位与分段字典<small>决定各品类的销量、库存按什么维度统计、用什么单位；对上游的筛选项和表格列随之变化</small></span>
      <span class="right"><span class="ex-tag">分段数值为示例参数，须经品类业务人员评审</span><ElButton size="small" :disabled="!store.canOpen('grain-monitor')" :title="store.canOpen('grain-monitor') ? '' : '当前角色不能进入“上传粒度监控”'" @click="router.push('/admin/grain-monitor')">格子达标与上卷率监控</ElButton></span>
    </div>
    <ElTabs v-model="store.dimTab.value">
      <ElTabPane name="tpl" label="统计维度模板">
        <table v-loading="store.loading.value" class="plain-table" data-table="tpl">
          <thead><tr><th style="width:92px">模板</th><th>维度定义（名称 · 取值类型 · 单位 · 接口字段）</th><th>披露层级路径（最细 → 最粗，格子不足时依次上卷）</th><th style="width:210px">归属的大类</th><th style="width:96px">计量类型</th><th style="width:108px">版本</th><th v-if="store.canEdit.value" style="width:64px">操作</th></tr></thead>
          <tbody>
            <tr v-for="t in templateRows" :key="t.code">
              <td><b>{{ t.name }}</b></td>
              <td><div v-for="d in t.dims" :key="d.dimCode" style="line-height:1.8"><span class="dim-chip">{{ d.seq === 1 ? '第一维度' : '第二维度' }}</span> {{ d.name }}<span class="muted small">{{ dimMetaText(d).before }}<span class="code">{{ dimMetaText(d).field }}</span>{{ dimMetaText(d).after }}</span></div></td>
              <td>{{ t.path }}<div v-if="t.both" class="small" style="margin-top:3px"><ElTag size="small" effect="plain">并存层级</ElTag> <span class="muted">【】内的两层并存，各自判定、各自披露（PV-113）。</span></div><div v-else-if="t.note" class="small muted" style="margin-top:3px">{{ t.note }}</div></td>
              <td class="small">{{ t.categories.join('、') }}</td>
              <td><template v-for="(m, i) in t.measureTypes" :key="m"><template v-if="i > 0">&nbsp;</template><span class="unit-pill" :class="{ ns: m === 'quantity' }">{{ MEASURE_NAMES[m] }}</span></template></td>
              <td class="small"><span class="muted" :title="WAITING.templateVersion">{{ NO_DATA }}</span></td>
              <td v-if="store.canEdit.value"><ElButton link type="primary" @click="store.openEditor({ kind: 'tpl', templateCode: t.code })">编辑</ElButton></td>
            </tr>
            <tr v-if="!templateRows.length && !store.loading.value"><td :colspan="store.canEdit.value ? 7 : 6" class="muted" style="text-align:center"><template v-if="store.failed.value">加载失败　<ElButton link type="primary" @click="store.load()">重试</ElButton></template><template v-else>还没有统计维度模板</template></td></tr>
          </tbody>
        </table>
        <div class="tip-box small mt12">模板决定三件事：下游接口按品名<b>必填哪些维度</b>（缺第一维度进待映射，缺第二维度归入“未分段”）；上游选定品类后<b>出现哪些筛选项和表格列</b>；格子不足时<b>按什么顺序上卷</b>。路径只能从系统列出的合法路径中选，每一步只把一个维度变粗；板材和型材的并存层级由系统给出，可以选用，不能自行配置其他互相交叉的层级。接口字段的键名和取值类型发布后不能改。型材的第二维度按品名固定为公斤段或负差段之一，在“品名归属与计量单位”页签里逐个品名配置。哪些品名开放到实际取值在“品名披露粒度”页签配置。不锈钢、优特钢暂归“其他品类”，是否按形态改归板材、管材模板<b>待业务方确定</b>。</div>
        <div class="small muted mt8" data-role="wait-note">{{ WAITING.templateVersion }}</div>
      </ElTabPane>

      <ElTabPane name="unit" label="品名归属与计量单位">
        <div class="grid c-3-2" style="margin-bottom:0">
          <div>
            <table class="plain-table" data-table="unit">
              <thead><tr><th>大类</th><th>品名</th><th style="width:110px">统计维度模板</th><th style="width:90px">计量类型</th><th style="width:120px">数量单位</th><th v-if="store.canEdit.value" style="width:56px">操作</th></tr></thead>
              <tbody>
                <tr v-for="r in unitRows" :key="r.category.categoryId">
                  <td><b>{{ r.category.name }}</b><ElTag v-if="!r.category.steel" size="small" type="warning" effect="plain" style="margin-left:6px">非钢材</ElTag></td>
                  <td class="small">{{ r.products }}</td>
                  <td><b>{{ r.template }}</b></td>
                  <td><span class="unit-pill" :class="{ ns: r.category.measureType === 'quantity' }">{{ MEASURE_NAMES[r.category.measureType] }}</span></td>
                  <td><span v-if="r.category.measureType === 'tonnage'" class="muted">—</span><span v-else class="small">按品名设置，见右侧</span></td>
                  <td v-if="store.canEdit.value"><ElButton link type="primary" @click="store.openEditor({ kind: 'unit', categoryId: r.category.categoryId })">编辑</ElButton></td>
                </tr>
              </tbody>
            </table>
            <div class="small muted mt8">每个品名归属一个模板，并有确定的计量类型。<b>计量类型由主数据决定，不由上传方选择。</b>品名已有数据后计量类型不能改，要改须新建品名并迁移映射。改归模板须双人复核，提交前检查新模板的必备维度在历史数据中的可得率；<b>改归后默认不重算</b>：生效日之后的数据按新模板展示，之前的按原模板展示，趋势图标注口径变更。</div>
          </div>
          <div>
            <div class="row between mb8"><span class="small muted">非钢材品名的标准数量单位</span><ElButton v-if="store.canEdit.value && firstQuantityCategory" size="small" link type="primary" @click="store.openEditor({ kind: 'unit', categoryId: firstQuantityCategory.categoryId })">编辑数量单位</ElButton></div>
            <table class="plain-table" data-table="ns-unit">
              <thead><tr><th>品名</th><th style="width:110px">标准数量单位</th><th>可换算的上传单位</th></tr></thead>
              <tbody>
                <tr v-for="p in quantityProducts" :key="p.productId"><td>{{ p.name }}</td><td><span class="unit-pill ns">{{ p.quantityUnit ?? NO_DATA }}</span></td><td class="small muted">{{ conversionOf(p.productId) }}</td></tr>
                <tr v-if="!quantityProducts.length"><td colspan="3" class="muted" style="text-align:center">还没有按数量计量的品名</td></tr>
              </tbody>
            </table>
            <div class="tip-box orange small mt12"><b>吨位与数量分列存储，不互相换算，不合并相加。</b>不同数量单位的品名之间也不合计。上传单位与标准单位不同，且没有维护固定换算关系的，拒收（UNIT_MISMATCH）。非钢材一期不接收价格。</div>
          </div>
        </div>
        <div class="card-title" style="margin:4px 0 8px"><span>型材的第二维度<small>按品名固定：逐个品名配置用公斤段还是负差段，二者取一（业务方 2026-11-25 确认）</small></span><span class="ex-tag">各品名取哪一种为示例，待主数据评审确定</span></div>
        <table class="plain-table" data-table="sec">
          <thead><tr><th style="width:76px">品名</th><th style="width:118px">第二维度</th><th style="width:118px">公斤数口径</th><th>分段（示例参数）</th><th style="width:126px">下游必填字段</th><th style="width:118px">配置版本</th></tr></thead>
          <tbody>
            <tr v-for="p in sectionProducts" :key="p.productId">
              <template v-if="p.dim2Type">
                <td><b>{{ p.name }}</b></td>
                <td>
                  <ElSelect v-if="store.canEdit.value" :model-value="p.dim2Type" size="small" style="width:100px" @change="(v: CategoryDim2Type) => changeDim2(p, v)"><ElOption label="公斤段" value="kg" /><ElOption label="负差段" value="neg_tolerance" /></ElSelect>
                  <b v-else>{{ DIM2_NAMES[p.dim2Type] }}段</b>
                </td>
                <td>
                  <template v-if="p.dim2Type === 'kg' && p.kgBasis">
                    <ElSelect v-if="store.canEdit.value" :model-value="p.kgBasis" size="small" style="width:100px" @change="(v: CategoryKgBasis) => changeBasis(p, v)"><ElOption label="每米重量" value="per_meter" /><ElOption label="单支重量" value="per_piece" /></ElSelect>
                    <span v-else>{{ KG_BASIS_NAMES[p.kgBasis] }}重量</span>
                  </template>
                  <span v-else class="muted">—</span>
                </td>
                <td>
                  <template v-if="dimInfo.get(p.productId)?.state === 'failed'"><span class="small muted">加载失败</span>　<ElButton link type="primary" size="small" @click="loadDim(p.productId, true)">重试</ElButton></template>
                  <template v-else-if="dim2Of(p.productId)">
                    <ElTag v-for="b in dim2Of(p.productId)?.bands" :key="b.bandId" size="small" effect="plain" style="margin:2px 4px 2px 0">{{ b.name }}</ElTag>
                    <div v-if="p.dim2Type === 'kg' && kgExample(p)" class="small muted">{{ kgExample(p) }}</div>
                  </template>
                </td>
                <td class="small"><span class="code">{{ DIM2_FIELDS[p.dim2Type] }}</span></td>
                <td class="small">
                  <template v-if="dim2Of(p.productId) && dim2Of(p.productId)?.bandVersionNo !== null"><span class="num">V{{ dim2Of(p.productId)?.bandVersionNo }}</span><div class="muted">{{ dim2Of(p.productId)?.bandEffectiveDate }} 生效</div></template>
                  <span v-else class="muted">{{ NO_DATA }}</span>
                </td>
              </template>
              <template v-else>
                <td><b>{{ p.name }}</b></td>
                <td><ElTag size="small" type="info" effect="plain">尚未配置</ElTag></td>
                <td><span class="muted">—</span></td>
                <td class="small muted">不开放第二维度，只披露到规格</td>
                <td class="small"><span class="code">sectionModel</span></td>
                <td><ElButton v-if="store.canEdit.value" size="small" link type="primary" @click="store.openEditor({ kind: 'sec', productId: p.productId })">去配置</ElButton></td>
              </template>
            </tr>
            <tr v-if="!sectionProducts.length"><td colspan="6" class="muted" style="text-align:center">还没有第二维度按品名配置的品名</td></tr>
          </tbody>
        </table>
        <div class="small muted mt8" style="line-height:1.8">一个品名只用一种，上游查询、看板、导出按这里的配置出列，不提供切换；一次查询同时选了公斤段品名和负差段品名时，第二维度按品名分别展示，不合并。配置为公斤段的品名同时配置公斤数口径；单支重量须同时有长度才能比较。公斤段按“实际重量 ÷ 理论重量”归段，各型号的公斤数区间由理论重量表换算（示例参数）。下游只传了另一种时，平台按理论重量表换算并标记“换算值”；不能换算的归入“未分段”。<br>配置带版本和生效日期，修改须<b>双人复核</b>，并通过字典接口下发。<b>改第二维度类型视同分段字典变更：公斤段与负差段互不嵌套，历史数据一律不按新类型重算</b>，生效日之前的数据仍按原类型展示，趋势图标注口径变更。</div>
      </ElTabPane>

      <ElTabPane name="band" label="分段字典">
        <div class="row between mb12">
          <div class="row">
            <span class="small muted">品名</span>
            <ElSelect v-model="bandProductId" size="small" style="width:170px" filterable data-role="band-product">
              <ElOptionGroup v-for="c in store.categories.value" :key="c.categoryId" :label="c.name"><ElOption v-for="p in realProducts(c)" :key="p.productId" :label="p.name" :value="p.productId" /></ElOptionGroup>
            </ElSelect>
            <span v-if="bandInfo" class="small">模板 <b>{{ bandInfo.templateName }}</b>　计量 <span class="unit-pill" :class="{ ns: !bandInfo.steel }">{{ bandInfo.unit }}</span></span>
          </div>
          <span class="small muted">当前版本 <span class="code">{{ bandVersion ? bandVersion.no : NO_DATA }}</span><template v-if="bandVersion">（{{ bandVersion.date }} 生效）</template>　上一版本 <span class="code" :title="WAITING.bandHistory">{{ NO_DATA }}</span>　已失效的版本保留着用于历史数据回看</span>
        </div>
        <div v-if="bandState === 'failed'" class="empty-block">加载失败　<ElButton link type="primary" @click="loadDim(bandProductId, true)">重试</ElButton></div>
        <div v-else-if="!bandInfo" v-loading="true" class="empty-block">&nbsp;</div>
        <div v-else-if="bandInfo.flat" class="tip-box blue" style="line-height:1.8" data-role="band-flat">
          <b>{{ bandHit?.product.name }}不分段。</b>厂家看到的是单一{{ bandInfo.d1 }} × 实际{{ bandInfo.d2 }}，没有{{ bandInfo.d1 }}段、{{ bandInfo.d2 }}段，这里没有分段点可以维护。
          <div class="mt8"><span class="small muted" style="display:inline-block;width:92px">{{ bandInfo.d1 }}（{{ bandInfo.specs.length + bandInfo.specExtra.length }} 项）</span><ElTag v-for="x in bandInfo.specs" :key="x" size="small" effect="plain" type="primary" style="margin:2px 4px 2px 0">{{ x }}</ElTag><ElTag v-for="x in bandInfo.specExtra" :key="x" size="small" effect="plain" type="info" style="margin:2px 4px 2px 0">{{ x }}</ElTag></div>
          <div><span class="small muted" style="display:inline-block;width:92px">{{ bandInfo.d2 }}（{{ bandInfo.vals.length + bandInfo.valExtra.length }} 项）</span><ElTag v-for="x in bandInfo.vals" :key="x" size="small" effect="plain" type="primary" style="margin:2px 4px 2px 0">{{ x }}</ElTag><ElTag v-for="x in bandInfo.valExtra" :key="x" size="small" effect="plain" type="info" style="margin:2px 4px 2px 0">{{ x }}</ElTag></div>
          <div class="mt8"><ElButton size="small" type="primary" plain @click="store.dimTab.value = 'norm'">到“规格归一”维护标准规格和合并组</ElButton><ElButton size="small" @click="store.dimTab.value = 'val'">到“标准取值表”维护{{ bandInfo.d2 }}取值</ElButton></div>
        </div>
        <table v-else class="plain-table" data-table="band">
          <thead><tr><th style="width:150px">维度</th><th style="width:90px">分段类型</th><th>分段（左闭右开）</th><th style="width:150px">对上游的开放状态</th><th v-if="store.canEdit.value" style="width:110px">操作</th></tr></thead>
          <tbody>
            <tr v-for="b in bandInfo.rows" :key="b.seq">
              <td><b>{{ b.dim }}</b><div class="small muted">{{ b.level }}</div></td>
              <td>{{ b.type }}</td>
              <td><ElTag v-for="x in b.bands" :key="x" effect="plain" :type="bandInfo.open ? 'primary' : 'info'" style="margin:2px 6px 2px 0">{{ x }}</ElTag><div v-if="b.note" class="small muted" style="margin-top:2px">{{ b.note }}</div></td>
              <td><span v-if="bandInfo.open"><span class="dot ok"></span>已开放</span><span v-else class="muted"><span class="dot"></span>未达 L4，暂不披露</span></td>
              <td v-if="store.canEdit.value"><ElButton link type="primary" @click="store.openEditor({ kind: 'band', productId: bandProductId, seq: b.seq })">编辑分段点</ElButton></td>
            </tr>
            <tr v-if="!bandInfo.rows.length"><td :colspan="store.canEdit.value ? 5 : 4" class="muted" style="text-align:center">这个品名还没有分段</td></tr>
          </tbody>
        </table>
        <div class="tip-box small mt12">管材、板材不分段，分段字典只对型材、建材和其他品类起作用。“规格段方案”是分段字典里第一维度的部分，下方“品类字典维护”里的“编辑分段点”打开的是同一个编辑器。分段由平台统一定义，<b>上游不能自定义分段，也不能自选边界</b>：允许自选边界等于提供了差分工具，两次查询的边界相差一点就能切出单家。分段变更须<b>双人复核</b>，变更前给出影响评估。变更默认不重算历史：历史数据按业务日期当时生效的版本展示，趋势图标注口径变更；只合并相邻段或在既有边界内细分时，才可申请重算。按分段字典归段上传的日汇总企业须重新拉取字典。同一版本内同一维度的段互不重叠且覆盖全部取值。</div>
      </ElTabPane>

      <ElTabPane name="val">
        <template #label>标准取值表<span class="ex-tag" style="margin-left:6px">V0.8</span></template>
        <div class="tip-box blue small" style="margin-top:0" data-role="waiting-val">{{ WAITING.valueTable }}</div>
      </ElTabPane>

      <ElTabPane name="open">
        <template #label>品名披露粒度<span class="ex-tag" style="margin-left:6px">V0.8</span></template>
        <div class="tip-box blue small" style="margin-top:0" data-role="waiting-open">{{ WAITING.openGrain }}</div>
      </ElTabPane>

      <ElTabPane name="norm">
        <template #label>规格归一<span class="ex-tag" style="margin-left:6px">新</span></template>
        <NormTab v-if="visited.norm" />
      </ElTabPane>
    </ElTabs>
  </div>
</template>

<style scoped src="./master-category.css"></style>
