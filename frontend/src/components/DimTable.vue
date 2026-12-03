<script setup lang="ts">
/* 分品类统计维度表：按统计维度模板的固定路径展示某个品名的披露结果。
 * 披露层级、上卷、合并都由服务端判定，结果从 tree 传进来，看板、查询、导出预览与运营后台共用；这里只展示，不做判定。
 * segOnly：只看某一个规格段之下的单规格；drill：规格段可点击下钻，触发 drill 事件。
 * segFilter、d2Filter、v1Filter、v2Filter 只收窄展示的行和列，不改变判定结果，合计不随筛选变化。
 * 模板照原型 assets/js/app.js 的 DimTable 搬运，结构和类名与原型一致。
 * 表格下方的说明里“放宽地区”三个字只在 GEO.open 时出现；它是写死的 false（见 geo.ts），现在只写“放宽时间范围”。 */
import { Top } from '@element-plus/icons-vue'
import { ElIcon, ElTooltip } from 'element-plus'
import { computed } from 'vue'
import { band, fmt } from '@/utils/format'
import ContribTag from './ContribTag.vue'
import type { DimAxis, DimCount, DimGroup, DimSpec, DimTree, Filled } from './dim-table'
import { GEO } from './geo'

const props = withDefaults(
  defineProps<{
    /** 品名 */
    name: string
    /** 指标名称 */
    metric?: string
    /** 这个品名的统计维度 */
    dims: DimSpec
    /** 服务端给出的披露结果 */
    tree: DimTree
    segFilter?: string[]
    d2Filter?: string[]
    /** 是否显示表格下方的说明 */
    note?: boolean
    compact?: boolean
    segOnly?: string
    drill?: boolean
    /** 按具体数值设的条件（UP-108）：第一维度的取值（板材的具体厚度） */
    v1Filter?: string[]
    /** 第二维度的取值（管材的具体壁厚、板材的具体宽度） */
    v2Filter?: string[]
  }>(),
  { metric: '销量', segFilter: () => [], d2Filter: () => [], note: true, segOnly: '', v1Filter: () => [], v2Filter: () => [] },
)

const emit = defineEmits<{ drill: [name: string] }>()

type Group = Filled<DimGroup>
/* 第二维度在用到它的分支里一定有，模板里按“有”来写 */
type SpecView = Omit<Filled<DimSpec>, 'd2'> & { d2: Filled<DimAxis> }

const d = computed(() => props.dims as SpecView)
const t = computed(() => props.tree as Filled<DimTree>)

/** 贡献企业数的区间：服务端给了区间就用区间，否则把家数换成区间 */
const nb = (x: DimCount | null | undefined): string | null => (x ? x.band || band(x.n) : null)

const grouped = computed(() => t.value.groups.some((g) => g.seg))
/* 实际取值层级的三种表：sv 管材“规格段 × 壁厚”，pxv 管材“规格 × 壁厚”（一次看一个规格段），bxv 板材“厚度 × 宽度”（一次看一个宽度段） */
const kind = computed(() => (t.value.prodRolled ? '' : t.value.kind || ''))
const d2Name = computed(() => (d.value.d2 ? d.value.d2.name : ''))
const hd = computed(() =>
  Object.assign({ grp: d.value.d1.segName, row: grouped.value ? d.value.d1.name : d.value.d1.segName, col: d2Name.value }, props.tree.hd || {}) as Filled<NonNullable<DimTree['hd']>>,
)
const cols = computed(() => {
  const vf = kind.value === 'bxv' && props.v2Filter.some((v) => t.value.cols.indexOf(v) >= 0) ? props.v2Filter : null
  return t.value.cols
    .map((c, i) => ({ name: c, label: c, i }))
    .filter((c) => (vf ? vf.indexOf(c.name) >= 0 : kind.value || !props.d2Filter.length || props.d2Filter.indexOf(c.name) >= 0))
})
const svCols = computed(() => {
  const keep = (nm: string) => (props.segOnly ? nm === props.segOnly : !props.segFilter.length || props.segFilter.indexOf(nm) >= 0)
  return (t.value.prow || []).map((r, i) => ({ i, name: r.name, merged: r.merged, r })).filter((c) => keep(c.name))
})
const flatHead = computed(() => !!d.value.flat && !kind.value && t.value.cols.length > 0 && !grouped.value)
/* 取值条件对行的收窄：管材的行是壁厚取值（按 v2Filter），板材的行是具体厚度（按 v1Filter）。没有所选取值的段不显示 */
const rowVals = computed(() => (d.value.pipeVal ? props.v2Filter : d.value.d1.valOpen ? props.v1Filter : []))

function narrow(gs: Group[], bands: string[], vals: (string[] | null | undefined)[] | null): Group[] {
  const vf = rowVals.value
  if (!vf.length) return gs
  return gs
    .filter((g) => {
      const m = vals ? vals[bands.indexOf(g.seg)] : null
      return g.whole || (m && m.some((v) => vf.indexOf(v) >= 0))
    })
    .map((g) => Object.assign({}, g, { rows: (g.rows || []).filter((r) => r.merged || vf.indexOf(r.name) >= 0) }))
}

const groupsBase = computed(() => {
  const keep = (nm: string) => (props.segOnly && kind.value !== 'pxv' ? nm === props.segOnly : !props.segFilter.length || props.segFilter.indexOf(nm) >= 0)
  return t.value.groups
    .filter((g) => !g.seg || keep(g.seg))
    .map((g) => Object.assign({}, g, { rows: (g.rows || []).filter((r) => g.seg || r.kind !== 'seg' || keep(r.name)) }))
})
const svGroups = computed(() =>
  narrow(
    t.value.groups.filter((g) => !props.d2Filter.length || props.d2Filter.indexOf(g.seg) >= 0),
    d.value.d2.bands,
    d.value.d2.vals,
  ),
)
const groups = computed(() => {
  if (kind.value === 'pxv') {
    return narrow(
      t.value.groups.filter((g) => g.whole || g.merged || !props.d2Filter.length || props.d2Filter.indexOf(g.seg) >= 0),
      d.value.d2.bands,
      d.value.d2.vals,
    )
  }
  if (rowVals.value.length && d.value.d1.valOpen && grouped.value) return narrow(groupsBase.value, d.value.d1.bands, d.value.d1.fine)
  return groupsBase.value
})
/* “其他（合并披露）”列：只看一个规格段时，只在该规格段确有合并项时出现 */
const otherCol = computed(() => (t.value.colwise ? groups.value.some((g) => g.parent && g.parent.other) : !!t.value.hasOther))
const span = computed(() => cols.value.length + (otherCol.value ? 1 : 0))
const pathText = computed(() => d.value.pathText)
const filtered = computed(() => props.segFilter.length > 0 || props.d2Filter.length > 0 || props.v1Filter.length > 0 || props.v2Filter.length > 0)
const segPlain = computed(() => d.value.levels.find((l) => l.k === 'seg')?.t ?? '')
const canDrill = computed(() => props.drill && !!d.value.specLevel)
/* 只看一个规格段时，合计行给出该规格段的合计 */
const foot = computed<{ label: string; v: number; n: number | null; band: string | null; seg?: boolean }>(() => {
  const tt = t.value
  if (hd.value.foot) return { label: hd.value.foot, v: tt.total, n: tt.n, band: tt.band, seg: true }
  const g = props.segOnly ? tt.groups.find((x) => x.seg === props.segOnly) : null
  return g ? { label: g.seg + ' 合计', v: g.total, n: g.n, band: g.band, seg: true } : { label: props.name + '合计', v: tt.total, n: tt.n, band: tt.band }
})

const memberText = (ms: string[]): string => ms.join('、')
const hasOthers = (g: Group): boolean => (g.others || []).some((x) => x)
</script>

<template>
  <div class="dim-table">
    <div class="dim-cap">指标：<b>{{ metric }}</b>　单位：<span class="unit-pill" :class="{ns: !d.steel}">{{ t.unit }}</span>　披露层级：<b>{{ t.prodRolled ? '品名' : t.levelName }}</b><template v-if="segOnly">　范围：<b>{{ segOnly }}</b></template></div>
    <table v-if="t.colwise && !t.prodRolled" class="plain-table cross" :class="{compact}">
      <thead><tr>
        <th v-if="!segOnly">{{ d.d1.segName }}</th><th>{{ d.d1.name }}</th>
        <th v-for="c in cols" :key="c.name" class="r">{{ c.label }}</th>
        <th v-if="otherCol" class="r"><ElTooltip placement="top" :content="'同一' + d.d1.segName + '下不满足披露条件的' + d2Name + '段，与最小的可见段合并为一项披露'"><span>其他<br>（合并披露）</span></ElTooltip></th>
        <th class="r nowrap">{{ d.d1.segName }}合计</th>
        <th class="c">贡献企业数</th>
      </tr></thead>
      <tbody>
        <template v-for="g in groups" :key="g.seg">
          <tr v-if="g.rolled" class="roll-row">
            <td v-if="!segOnly" class="nowrap seg-cell"><template v-if="g.merged"><ElTooltip placement="top" :content="'合并成员：' + g.members.join('、')"><span>其他<span class="merged-row-tag">合并披露</span></span></ElTooltip></template><template v-else>{{ g.seg }}</template></td>
            <td :colspan="1 + span" class="roll-cell"><ElTooltip placement="top" content="样本不足，已合并到上一级"><span><ElIcon><Top /></ElIcon>{{ segPlain }}<span class="roll-tag">已上卷</span></span></ElTooltip></td>
            <td class="r"><b class="num">{{ fmt(g.total) }}</b></td><td class="c"><ContribTag :n="g.n" :band="g.band" /></td>
          </tr>
          <template v-else>
            <tr v-for="(r, ri) in g.rows" :key="g.seg + r.name">
              <td v-if="ri === 0 && !segOnly" :rowspan="g.rows.length + (hasOthers(g) ? 2 : 1)" class="nowrap seg-cell">{{ g.seg }}</td>
              <td class="nowrap">{{ r.name }}</td>
              <td v-for="c in cols" :key="c.name" class="r">
                <ElTooltip v-if="r.cells[c.i].state === 'ok'" placement="top" :content="'贡献企业数：' + nb(r.cells[c.i]) + ' 家'"><span class="num">{{ fmt(r.cells[c.i].v) }}</span></ElTooltip>
                <ElTooltip v-else-if="r.cells[c.i].state === 'merged'" placement="top" content="已并入本规格段、本列的“其他（合并披露）”"><span class="merge-mark">已合并</span></ElTooltip>
                <ElTooltip v-else placement="top" :content="'这一列样本不足，已上卷到本规格段的“' + t.upName + '”，见小计行'"><span class="up-mark"><ElIcon><Top /></ElIcon></span></ElTooltip>
              </td>
              <td v-if="otherCol" class="r"><span class="muted">—</span></td>
              <td v-if="ri === 0" :rowspan="g.rows.length + (hasOthers(g) ? 1 : 0)" colspan="2" class="c na-cell">不提供<br>“{{ d.d1.name }}（不分{{ d2Name }}）”</td>
            </tr>
            <tr v-if="hasOthers(g)" class="merged">
              <td class="nowrap"><span>其他<span class="merged-row-tag">合并披露</span></span></td>
              <td v-for="c in cols" :key="c.name" class="r"><ElTooltip v-if="g.others[c.i]" placement="top" :content="'合并成员：' + memberText(g.others[c.i]!.members) + '；贡献企业数：' + nb(g.others[c.i]) + ' 家'"><span class="num">{{ fmt(g.others[c.i]!.v) }}</span></ElTooltip><span v-else class="muted">—</span></td>
              <td v-if="otherCol" class="r"><span class="muted">—</span></td>
            </tr>
            <tr class="sub-row">
              <td class="nowrap"><b>{{ segOnly ? g.seg + ' ' : '' }}小计</b><div class="small muted">{{ t.upName }}</div></td>
              <td v-for="c in cols" :key="c.name" class="r">
                <template v-if="g.parent.cells[c.i].state === 'ok'"><ElTooltip placement="top" :content="(g.colState[c.i] === 'rolled' ? '本列的各规格样本不足，已上卷到这一格；' : '') + '贡献企业数：' + nb(g.parent.cells[c.i]) + ' 家'"><span><b class="num">{{ fmt(g.parent.cells[c.i].v) }}</b><span v-if="g.colState[c.i] === 'rolled'" class="roll-tag">已上卷</span></span></ElTooltip></template>
                <ElTooltip v-else placement="top" content="已并入本行的“其他（合并披露）”"><span class="merge-mark">已合并</span></ElTooltip>
              </td>
              <td v-if="otherCol" class="r"><ElTooltip v-if="g.parent.other" placement="top" :content="'合并成员：' + memberText(g.parent.other.members) + '；贡献企业数：' + nb(g.parent.other) + ' 家'"><span class="num">{{ fmt(g.parent.other.v) }}</span></ElTooltip><span v-else class="muted">—</span></td>
              <td class="r"><b class="num">{{ fmt(g.total) }}</b></td><td class="c"><ContribTag :n="g.n" :band="g.band" /></td>
            </tr>
          </template>
        </template>
        <tr v-if="!segOnly" class="total"><td :colspan="2 + span">{{ name }}合计<span v-if="filtered" class="muted small">（全部{{ d.d1.name }}、全部{{ d2Name }}，不随筛选变化）</span></td><td class="r"><b class="num">{{ fmt(t.total) }}</b></td><td class="c"><ContribTag :n="t.n" :band="t.band" /></td></tr>
      </tbody>
    </table>
    <table v-else-if="kind === 'sv'" class="plain-table cross" :class="{compact}">
      <thead><tr>
        <th>{{ d.d2.segName }}</th><th>{{ d.d2.name }}<span class="muted small">（{{ d.tpl.dims[1].unit }}）</span></th>
        <th v-for="c in svCols" :key="c.i" class="r">{{ c.name }}</th>
      </tr></thead>
      <tbody>
        <template v-for="g in svGroups" :key="g.seg">
          <tr v-if="g.plain" class="sub-row">
            <td class="nowrap seg-cell">{{ g.seg }}</td><td class="small muted">{{ g.noVal ? '表内没有取值，按段' : '按段' }}</td>
            <td v-for="c in svCols" :key="c.i" class="r">
              <ElTooltip v-if="g.parent.cells[c.i].state === 'ok'" placement="top" :content="'贡献企业数：' + nb(g.parent.cells[c.i]) + ' 家'"><b class="num">{{ fmt(g.parent.cells[c.i].v) }}</b></ElTooltip>
              <ElTooltip v-else-if="g.parent.cells[c.i].state === 'merged'" placement="top" :content="'已并入本列的“其他' + d.d2.segName + '（合并披露）”'"><span class="merge-mark">已合并</span></ElTooltip>
              <span v-else class="muted">—</span>
            </td>
          </tr>
          <template v-else>
            <tr v-for="(r, ri) in g.rows" :key="g.seg + r.name">
              <td v-if="ri === 0" :rowspan="g.rows.length + (hasOthers(g) ? 2 : 1)" class="nowrap seg-cell">{{ g.seg }}</td>
              <td class="nowrap"><ElTooltip v-if="r.name === '其他取值'" placement="top" content="不在标准取值表内的数值，以及按段上传、没有具体数值的数据"><span>{{ r.name }}</span></ElTooltip><b v-else class="num">{{ r.name }}</b></td>
              <td v-for="c in svCols" :key="c.i" class="r">
                <ElTooltip v-if="r.cells[c.i].state === 'ok'" placement="top" :content="'贡献企业数：' + nb(r.cells[c.i]) + ' 家'"><span class="num">{{ fmt(r.cells[c.i].v) }}</span></ElTooltip>
                <ElTooltip v-else-if="r.cells[c.i].state === 'merged'" placement="top" content="已并入本段、本列的“其他（合并披露）”"><span class="merge-mark">已合并</span></ElTooltip>
                <ElTooltip v-else placement="top" :content="'这一列样本不足，已退回“' + t.upName + '”，见小计行'"><span class="up-mark"><ElIcon><Top /></ElIcon></span></ElTooltip>
              </td>
            </tr>
            <tr v-if="hasOthers(g)" class="merged">
              <td class="nowrap"><span>其他<span class="merged-row-tag">合并披露</span></span></td>
              <td v-for="c in svCols" :key="c.i" class="r"><ElTooltip v-if="g.others[c.i]" placement="top" :content="'合并成员：' + memberText(g.others[c.i]!.members) + '；贡献企业数：' + nb(g.others[c.i]) + ' 家'"><span class="num">{{ fmt(g.others[c.i]!.v) }}</span></ElTooltip><span v-else class="muted">—</span></td>
            </tr>
            <tr class="sub-row">
              <td class="nowrap"><b>小计</b><span class="small muted">　{{ t.upName }}</span></td>
              <td v-for="c in svCols" :key="c.i" class="r">
                <ElTooltip v-if="g.parent.cells[c.i].state === 'ok'" placement="top" :content="(g.colState[c.i] === 'rolled' ? '本段的各取值样本不足，已退回这一格；' : '') + '贡献企业数：' + nb(g.parent.cells[c.i]) + ' 家'"><span><b class="num">{{ fmt(g.parent.cells[c.i].v) }}</b><span v-if="g.colState[c.i] === 'rolled'" class="roll-tag">已上卷</span></span></ElTooltip>
                <ElTooltip v-else-if="g.parent.cells[c.i].state === 'merged'" placement="top" :content="'已并入本列的“其他' + d.d2.segName + '（合并披露）”'"><span class="merge-mark">已合并</span></ElTooltip>
                <span v-else class="muted">—</span>
              </td>
            </tr>
          </template>
        </template>
        <tr v-if="svCols.some((c) => c.r.other)" class="merged">
          <td colspan="2">其他{{ d.d2.segName }}<span class="merged-row-tag">合并披露</span></td>
          <td v-for="c in svCols" :key="c.i" class="r"><ElTooltip v-if="c.r.other" placement="top" :content="'合并成员：' + memberText(c.r.other.members) + '；贡献企业数：' + nb(c.r.other) + ' 家'"><span class="num">{{ fmt(c.r.other.v) }}</span></ElTooltip><span v-else class="muted">—</span></td>
        </tr>
        <tr class="total"><td colspan="2">{{ segPlain }}合计</td>
          <td v-for="c in svCols" :key="c.i" class="r"><b class="num">{{ fmt(c.r.total) }}</b><ElTooltip v-if="c.r.state === 'rolled'" placement="top" content="样本不足，已合并到上一级"><span class="roll-tag">已上卷</span></ElTooltip></td></tr>
        <tr class="total"><td colspan="2">贡献企业数</td><td v-for="c in svCols" :key="c.i" class="r"><ContribTag :n="c.r.n" :band="c.r.band" /></td></tr>
      </tbody>
    </table>
    <table v-else class="plain-table cross" :class="{compact, 'flat-x': flatHead}">
      <thead v-if="flatHead">
        <tr>
          <th rowspan="2">{{ hd.row }}<span v-if="d.tplKey === '板材'" class="muted small">（{{ d.d1.unit }}）</span></th>
          <th :colspan="cols.length" class="c flat-top">{{ d2Name }}<span class="muted small">（{{ d.d2.unit }}）</span></th>
          <th v-if="otherCol" rowspan="2" class="r"><ElTooltip placement="top" :content="'同一' + hd.row + '下样本不足的' + d2Name + '，与最小的可见项合并为一项披露'"><span>其他<br>（合并披露）</span></ElTooltip></th>
          <th rowspan="2" class="r nowrap">{{ hd.rowTotal || hd.row + '合计' }}（{{ t.unit }}）</th>
          <th rowspan="2" class="c">贡献企业数</th>
        </tr>
        <tr><th v-for="c in cols" :key="c.name" class="r nowrap">{{ c.label }}</th></tr>
      </thead>
      <thead v-else><tr>
        <th v-if="grouped">{{ hd.grp }}</th>
        <th>{{ hd.row }}</th>
        <th v-for="c in cols" :key="c.name" class="r">{{ c.label }}</th>
        <th v-if="t.cols.length && otherCol" class="r"><ElTooltip placement="top" :content="'同一' + hd.row + '下不满足披露条件的' + hd.col + (kind ? '' : '段') + '，与最小的可见项合并为一项披露' + (t.both ? '（与“' + d.side + '”上的合并一致）' : '')"><span>其他<br>（合并披露）</span></ElTooltip></th>
        <th class="r nowrap">{{ t.cols.length ? (hd.rowTotal || hd.row + '合计') : metric }}（{{ t.unit }}）</th>
        <th v-if="!t.cols.length" class="r">占比</th>
        <th class="c">贡献企业数</th>
      </tr></thead>
      <tbody>
        <tr v-if="t.prodRolled">
          <td :colspan="1 + (grouped ? 1 : 0) + span"><b>{{ name }}</b><ElTooltip placement="top" content="样本不足，已合并到上一级"><span class="roll-tag">已上卷</span></ElTooltip></td>
          <td class="r"><b class="num">{{ fmt(t.total) }}</b></td><td v-if="!t.cols.length" class="r">100%</td><td class="c"><ContribTag :n="t.n" :band="t.band" /></td>
        </tr>
        <template v-for="g in groups" :key="g.seg || 'all'">
          <tr v-if="g.rolled" class="roll-row">
            <td class="nowrap seg-cell">{{ g.seg }}</td>
            <td :colspan="1 + span" class="roll-cell"><template v-if="g.merged && kind === 'pxv'"><ElTooltip placement="top" :content="'合并成员：' + g.members.join('、')"><span><span class="merged-row-tag" style="margin-left:0">合并披露</span></span></ElTooltip></template><template v-else-if="g.plain"><span class="muted">{{ hd.grpUp }}，这一段按段展示</span></template><ElTooltip v-else placement="top" content="样本不足，已合并到上一级"><span><ElIcon><Top /></ElIcon>{{ g.whole ? hd.segUp : hd.grpUp || d.d1.segName }}<span class="roll-tag">已上卷</span></span></ElTooltip></td>
            <td class="r"><b class="num">{{ fmt(g.total) }}</b></td><td v-if="!t.cols.length" class="r"><span class="num">{{ (g.total / t.total * 100).toFixed(1) }}%</span></td><td class="c"><ContribTag :n="g.n" :band="g.band" /></td>
          </tr>
          <template v-else>
          <tr v-for="(r, ri) in g.rows" :key="g.seg + r.name" :class="{merged: r.merged}">
            <td v-if="grouped && ri === 0" :rowspan="g.rows.length" class="nowrap seg-cell">{{ g.seg }}</td>
            <td class="nowrap"><template v-if="r.merged"><ElTooltip placement="top" :content="'合并成员：' + r.members.join('、')"><span>其他<span class="merged-row-tag">合并披露</span></span></ElTooltip></template>
              <a v-else-if="canDrill && r.kind === 'seg'" class="drill-link" @click="emit('drill', r.name)">{{ r.name }} ›</a><template v-else>{{ r.name }}</template></td>
            <template v-if="t.cols.length">
              <td v-if="r.state === 'closed'" :colspan="span" class="roll-cell"><span class="closed-tag">{{ d.closedText }}</span></td>
              <td v-else-if="r.na" :colspan="span" class="roll-cell"><ElTooltip placement="top" :content="'这一格在“' + hd.rowUp + '”上没有单独显示，不再往下展开'"><span class="merge-mark">已合并</span></ElTooltip></td>
              <td v-else-if="r.state === 'rolled'" :colspan="span" class="roll-cell"><ElTooltip placement="top" content="样本不足，已合并到上一级"><span><ElIcon><Top /></ElIcon>{{ kind && !r.up2 ? (r.merged ? hd.grpUp : hd.rowUp) : r.merged ? '不分' + d2Name : (r.kind === 'seg' ? d.d1.segName : d.d1.name) + '（不分' + d2Name + '）' }}<span class="roll-tag">已上卷</span></span></ElTooltip></td>
              <template v-else>
                <td v-for="c in cols" :key="c.name" class="r">
                  <ElTooltip v-if="r.cells[c.i].state === 'ok'" placement="top" :content="'贡献企业数：' + nb(r.cells[c.i]) + ' 家'"><span class="num">{{ fmt(r.cells[c.i].v) }}</span></ElTooltip>
                  <ElTooltip v-else placement="top" content="已并入本行的“其他（合并披露）”"><span class="merge-mark">已合并</span></ElTooltip>
                </td>
                <td v-if="otherCol" class="r"><ElTooltip v-if="r.other" placement="top" :content="'合并成员：' + memberText(r.other.members) + '；贡献企业数：' + nb(r.other) + ' 家'"><span class="num">{{ fmt(r.other.v) }}</span></ElTooltip><span v-else class="muted">—</span></td>
              </template>
            </template>
            <td class="r"><span v-if="r.na || (kind === 'bxv' && r.state === 'closed')" class="muted">—</span><b v-else class="num">{{ fmt(r.total) }}</b></td>
            <td v-if="!t.cols.length" class="r"><span class="num">{{ (r.total / foot.v * 100).toFixed(1) }}%</span></td>
            <td class="c"><span v-if="r.na || (kind === 'bxv' && r.state === 'closed')" class="muted">—</span><ContribTag v-else :n="r.n" :band="r.band" /></td>
          </tr>
          </template>
        </template>
        <tr v-if="!hd.noFoot" class="total"><td :colspan="1 + (grouped ? 1 : 0) + span">{{ foot.label }}<span v-if="filtered && !foot.seg" class="muted small">（全部{{ d.d1.name }}{{ d.d2 ? '、全部' + d2Name : '' }}，不随筛选变化）</span></td><td class="r"><b class="num">{{ fmt(foot.v) }}</b></td><td v-if="!t.cols.length" class="r">100%</td><td class="c"><ContribTag :n="foot.n" :band="foot.band" /></td></tr>
      </tbody>
    </table>
    <div v-if="note && kind" class="tip-box orange small mt8">
      按具体数值展示的是标准取值表内的取值，表外的数值合在“其他取值”一项。某个取值样本不足时，与同组最小的可见取值合并为“其他（合并披露）”，或整组退回上一级并标<span class="roll-tag" style="margin:0 4px">已上卷</span>；披露门槛与按段查看相同，不因为看的是具体数值而放宽。
      <template v-if="kind === 'bxv'">具体规格只在已展开的“{{ hd.rowUp }}”格子之下提供；标<span class="closed-tag" style="margin:0 4px">{{ d.closedText }}</span>的行不往下展开。</template>层级固定为 <b>{{ pathText }}</b>，由平台统一判定。<template v-if="kind === 'sv'">不提供按{{ d.d2.name }}的行合计（品名 × {{ d.d2.name }}不在路径上）。</template><template v-else>各行的合并方式不同，不提供按{{ hd.col }}的列合计。</template>扩大数据池，或放宽{{ GEO.open ? '地区、' : '' }}时间范围，可以看到更多具体取值。
    </div>
    <div v-else-if="note && (t.anyRolled || t.prodRolled || t.hasOther || t.both)" class="tip-box orange small mt8">
      <template v-if="t.both">标<span class="closed-tag" style="margin:0 4px">{{ d.closedText }}</span>的行只显示合计。</template><template v-if="t.anyRolled || t.prodRolled">带<span class="roll-tag" style="margin:0 4px">已上卷</span>的{{ t.colwise ? '格子或行' : '行' }}：样本不足，已合并到上一级。</template><template v-else-if="t.hasOther">标“已合并”的格子样本不足，并入同一行的“其他（合并披露）”。</template>上卷顺序固定为 <b>{{ pathText }}</b>，由平台统一判定，{{ d.flat ? '不能自选方向' : '不能自选方向或自定分段边界' }}；同一查询范围在看板、查询、导出中的划分完全相同。<template v-if="t.colwise">各{{ d.d1.name }}先合并到{{ d.d1.segName }}、保留{{ d2Name }}，再去掉{{ d2Name }}；不提供“{{ d.d1.name }}（不分{{ d2Name }}）”，也不提供按{{ d2Name }}段的列合计。</template><template v-else-if="t.both">“{{ d.d1.name }}（不分{{ d2Name }}）”与“{{ d.side }}”是并存的两个层级，各自判定、各自披露；本表是两者共同的下一级，按整行展开或不展开，不做行内合并。</template><template v-else-if="t.cols.length">各行的合并方式不同，不提供按{{ d.d2.segName }}的列合计（品名 × {{ d.d2.segName }}不在路径上）。</template>扩大数据池，或放宽{{ GEO.open ? '地区、' : '' }}时间范围，{{ d.flat ? '可以看到更多单独列出的格子。' : '可以看到更细的层级。' }}
    </div>
    <div v-else-if="note" class="small muted mt8">本次查询范围内各行均满足披露条件，按“{{ t.levelName }}”完整展示。<template v-if="t.cols.length">不提供按{{ d.d2 ? d.d2.segName : d2Name }}的列合计。</template>鼠标悬停数值可看贡献企业数区间。</div>
  </div>
</template>
