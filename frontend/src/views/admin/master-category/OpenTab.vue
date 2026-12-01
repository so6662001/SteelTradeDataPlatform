<script setup lang="ts">
/* “品名披露粒度”页签（MD-28）：各品名各维度最细披露到段还是实际取值。只读：
 * - 管材、板材不分段，各维度固定到实际取值（模板的定义）；别的品名只列已经到单规格的。
 * - 设了第二维度条件时可以组合到多细的地区和时间，就是“分品类披露粒度”（T-M4-03）里品名以下的两项；没有查看权限时写“没有权限查看”。
 * - “配置”（开放到实际取值或收回）现在没有可以提交的接口，按钮不可点并说明。按实际取值设条件的组合粒度也没有接口，写“—”。 */
import { ElButton, ElTag } from 'element-plus'
import { computed } from 'vue'
import { RouterLink } from 'vue-router'
import type { DimensionDef } from '@/api/sdp-biz-api'
import { GRAIN_FORBIDDEN } from './grain'
import { useMasterCategory } from './store'
import { DIM2_NAMES, LEVELS, NO_DATA, WAITING, rollupText } from './text'

const store = useMasterCategory()

interface OpenRow {
  productId: string
  productName: string
  categoryName: string
  categoryCode: string
  templateName: string
  flat: boolean
  dims: { dim: string; to: '实际取值' | '段'; why: string }[]
  path: string
}

const FLAT_WHY: Partial<Record<DimensionDef['valueSource'], string>> = { value_table: '不分段，按标准取值表', spec_list: '不分段，按标准规格（见“规格归一”）' }
const SEC_NAMES = { kg: '公斤数', neg_tolerance: '负差率' } as const

const rows = computed<OpenRow[]>(() => {
  const out: OpenRow[] = []
  for (const c of store.categories.value) {
    for (const p of c.products) {
      if (p.longTail) continue
      const template = store.dimTemplates.value.find((t) => t.templateCode === p.templateCode)
      const defaults = (template?.dims.filter((d) => d.productId === null) ?? []).sort((a, b) => a.seq - b.seq)
      if (!template || !defaults.length) continue
      const base = { productId: p.productId, productName: p.name, categoryName: c.name, categoryCode: c.categoryCode, templateName: p.templateName, path: rollupText(template.rollup) }
      if (defaults.every((d) => d.discloseMode === 'actual')) {
        out.push({ ...base, flat: true, dims: defaults.map((d) => ({ dim: d.name, to: '实际取值', why: FLAT_WHY[d.valueSource] ?? '不分段' })) })
        continue
      }
      /* 别的品名：只列已经到单规格的（第一维度是离散的规格，开放到了具体规格） */
      if (p.depth < LEVELS.length) continue
      const dims: OpenRow['dims'] = [{ dim: defaults[0].name, to: '实际取值', why: '规格是离散取值，已配置单规格（L5）' }]
      if (p.dim2Type) dims.push({ dim: SEC_NAMES[p.dim2Type], to: '段', why: `${DIM2_NAMES.kg}数、${DIM2_NAMES.neg_tolerance}率不开放取值` })
      out.push({ ...base, flat: false, dims })
    }
  }
  return out
})

const label = (options: { value: string; label: string }[], value: string): string => options.find((o) => o.value === value)?.label ?? value

/** 设了第二维度条件时可以组合到的最细地区和时间；披露粒度的接口里没有这个大类时是空串 */
function combo(categoryCode: string): string {
  const list = store.disclosure.value
  const item = store.disclosureOf(categoryCode)
  if (!list || !item) return ''
  return `地区到${label(list.options.subProductRegion, item.effective.subProductRegion)}、时间到${label(list.options.wholePeriod, item.effective.wholePeriod)}`
}
</script>

<template>
  <div data-block="open">
    <div class="tip-box blue small mb12"><b>管材、板材不分段</b>：各维度固定披露到实际取值（单一规格 × 实际壁厚、实际厚度 × 实际宽度），这里不需要配置。型材、建材、其他品类逐个品名配置最细披露到<b>段</b>还是<b>单规格</b>（MD-28）；公斤数、负差率不开放取值。</div>
    <table class="plain-table" data-table="open">
      <thead><tr><th style="width:120px">品名</th><th style="width:80px">模板</th><th>各维度最细披露到</th><th>披露层级路径</th><th style="width:150px">可组合的最细粒度</th><th v-if="store.canEdit.value" style="width:80px">操作</th></tr></thead>
      <tbody>
        <tr v-for="o in rows" :key="o.productId">
          <td><b>{{ o.productName }}</b><div class="small muted">{{ o.categoryName }}</div></td><td>{{ o.templateName }}</td>
          <td><div v-for="x in o.dims" :key="x.dim" style="line-height:1.9">{{ x.dim }}：<ElTag size="small" :type="x.to === '实际取值' ? 'success' : 'info'" effect="plain">{{ x.to }}</ElTag><span v-if="x.why" class="small muted" style="margin-left:6px">{{ x.why }}</span></div></td>
          <td class="small">{{ o.path }}</td>
          <td class="small">
            <template v-if="!o.flat"><span class="muted" :title="WAITING.openCombo">{{ NO_DATA }}</span><div class="muted">取值层级</div></template>
            <span v-else-if="store.disclosureState.value === 'forbidden'" class="muted" data-role="grain-forbidden" :title="GRAIN_FORBIDDEN">没有权限查看</span>
            <span v-else-if="store.disclosureState.value === 'failed'" class="muted">加载失败　<ElButton link type="primary" @click="store.loadDisclosure()">重试</ElButton></span>
            <span v-else-if="store.disclosureState.value === 'loading'" class="muted">&nbsp;</span>
            <template v-else>{{ combo(o.categoryCode) || NO_DATA }}<div class="muted">设了{{ o.dims[o.dims.length - 1].dim }}条件时</div></template>
          </td>
          <td v-if="store.canEdit.value"><span v-if="o.flat" class="small muted">不分段</span><ElButton v-else link type="primary" disabled :title="WAITING.openEdit">配置</ElButton></td>
        </tr>
        <tr v-if="!rows.length"><td :colspan="store.canEdit.value ? 6 : 5" class="muted" style="text-align:center">{{ store.loading.value ? '&nbsp;' : '还没有品名' }}</td></tr>
      </tbody>
    </table>
    <div class="small muted mt8">只列出管材、板材（不分段），以及已到单规格的其他品名；其余品名各维度都只到段。开放和收回都会改变上游看到的层级，生效前向上游公告，并在下游的披露规则公示里同步（DN-52）。各品名在取值层级的可披露比例见<RouterLink v-if="store.canOpen('grain-monitor')" to="/admin/grain-monitor">上传粒度监控 › 实际取值层级监控</RouterLink><template v-else>上传粒度监控 › 实际取值层级监控</template>。</div>
    <div class="small muted mt8" data-role="wait-note">{{ WAITING.openEdit }}{{ WAITING.openCombo }}</div>
  </div>
</template>

<style scoped src="./master-category.css"></style>
