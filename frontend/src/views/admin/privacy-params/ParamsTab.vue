<script setup lang="ts">
/* “参数配置”页签：量指标、价格类两组参数表，和只读的分品类披露粒度表。 */
import { Connection } from '@element-plus/icons-vue'
import { ElButton, ElIcon, ElTable, ElTableColumn, ElTag } from 'element-plus'
import { computed } from 'vue'
import { RouterLink } from 'vue-router'
import type { DisclosureGranularityItem, DisclosureGranularityList } from '@/api/sdp-biz-api'
import type { ParamRow } from './model'
import { GROUPS, NO_DATA, WAITING, type GroupKey } from './text'

const props = defineProps<{
  rows: ParamRow[]
  /** 能不能提交变更（按接口给的 canSubmit）；不能的话“一起改”的入口点不了 */
  canSubmit: boolean
  granularity: DisclosureGranularityList | null
  /** 分品类披露粒度没取到时的说明；取到了是空串 */
  granularityNote: string
}>()

defineEmits<{ edit: [row: ParamRow]; both: []; queue: [] }>()

const rowsOf = (g: GroupKey): ParamRow[] => props.rows.filter((r) => r.g === g)

const label = (options: { value: string; label: string }[], value: string): string => options.find((o) => o.value === value)?.label ?? value

interface GrainRow {
  code: string
  name: string
  depth: string
  depthName: string
  depthTag: 'success' | 'primary' | 'info'
  geo: string
  time: string
  day: boolean
  whole: string
  drill: boolean
  finest: boolean
}

const grainRows = computed<GrainRow[]>(() => {
  const list = props.granularity
  if (!list) return []
  /* 三项都是最细的那一档（选项从细到粗，第一个最细）时，没有“未开放的层级” */
  const first = (key: 'finestRegion' | 'finestTime' | 'specLevel'): string => list.options[key][0]?.value ?? ''
  return list.items.map((i: DisclosureGranularityItem): GrainRow => {
    const v = i.value
    return {
      code: i.categoryCode,
      name: i.categoryName,
      depth: i.depth ? `L${i.depth}` : NO_DATA,
      depthName: i.depthName ?? NO_DATA,
      depthTag: (i.depth ?? 0) >= 4 ? 'success' : i.depth === 3 ? 'primary' : 'info',
      geo: label(list.options.finestRegion, v.finestRegion),
      time: label(list.options.finestTime, v.finestTime),
      day: v.finestTime === 'DAY',
      whole: label(list.options.wholePeriod, v.wholePeriod),
      drill: i.specBandDrillOpen,
      finest: v.finestRegion === first('finestRegion') && v.finestTime === first('finestTime') && i.specBandDrillOpen,
    }
  })
})
</script>

<template>
  <div class="tip-box orange small mb12">
    以下取值均为需求文档建议默认值，<b>示例参数，待业务方确定</b>（量指标参数对应待拍板事项 D-09、D-16，价格类参数对应 N-03）。其中“品名以下查询的整周期”“回补生效周期”“最小回补批量”三项的取值已由业务方确认。放宽类变更（降低门槛、细化粒度）必须提前公告全部下游；<b>既不算收紧也不算放宽的变更，提前公告按放宽类</b>：至少提前 7 天，不能关闭公告（业务方 2026-12-03 15:56 UTC）。已披露的历史聚合结果不因参数调整而回溯修改。
  </div>
  <template v-for="g in GROUPS" :key="g.k">
    <div class="grp-title" :data-group="g.k"><i></i>{{ g.t }}<small>{{ g.d(rowsOf(g.k).length) }}</small>
      <template v-if="g.k === 'vol'"><span style="flex:1"></span><ElButton size="small" :disabled="!canSubmit" :title="canSubmit ? '' : WAITING.readonly" @click="$emit('both')"><ElIcon><Connection /></ElIcon>一起改：k、k_价、最小回补批量</ElButton></template>
    </div>
    <ElTable :data="rowsOf(g.k)" border size="small" row-key="id" :data-table="g.k">
      <ElTableColumn label="参数" width="200">
        <template #default="{ row }"><div class="p-name"><b>{{ row.copy.name }}</b><span>{{ row.copy.sub }}</span></div></template>
      </ElTableColumn>
      <ElTableColumn label="当前值" width="210">
        <template #default="{ row }">
          <span class="p-val">{{ row.valueText }}</span>
          <ElTag v-if="row.off" size="small" type="warning" style="margin-left:6px">偏离建议值</ElTag>
          <ElTag v-if="row.copy.legal" size="small" type="info" style="margin-left:6px">待法务意见</ElTag>
          <div v-if="row.nextText" class="small" style="color:#b26a00">{{ row.nextText }}　<a href="javascript:;" @click="$emit('queue')">待生效</a></div>
          <div v-if="row.pending" class="small" style="color:#409eff">有 1 项变更待复核</div>
        </template>
      </ElTableColumn>
      <ElTableColumn label="建议默认值" width="150"><template #default="{ row }">{{ row.defaultText }}</template></ElTableColumn>
      <ElTableColumn label="说明" min-width="300"><template #default="{ row }"><span style="color:#4a5568">{{ row.copy.desc }}</span></template></ElTableColumn>
      <ElTableColumn label="最近修改" width="176">
        <template #default="{ row }">
          <template v-if="row.last"><div class="num">{{ row.last.t }}</div><div v-if="row.last.by" class="small muted">{{ row.last.by }} 提交 · {{ row.last.rv }} 复核</div></template>
          <span v-else-if="row.item" class="muted">初始配置</span>
          <span v-else class="muted">{{ NO_DATA }}</span>
        </template>
      </ElTableColumn>
      <ElTableColumn label="操作" width="76" align="center">
        <template #default="{ row }"><ElButton link type="primary" :disabled="!row.canEdit" :title="row.editTip" @click="$emit('edit', row as ParamRow)">修改</ElButton></template>
      </ElTableColumn>
    </ElTable>
  </template>

  <div class="grp-title" data-group="grain"><i></i>分品类披露粒度<small>各品类最细可查的地区、时间、规格层级可单独配置，样本稀疏的品类默认更粗（PV-61）；规格层级的开放与标准化深度挂钩（PV-63）</small>
    <span style="flex:1"></span><RouterLink to="/admin/master-category" style="font-weight:400;font-size:13px">去全品类主数据工作台配置 ›</RouterLink></div>
  <ElTable :data="grainRows" border size="small" row-key="code" data-table="grain" class="note-table" :empty-text="granularityNote || '暂无数据'">
    <ElTableColumn prop="name" label="大类" min-width="120" />
    <ElTableColumn label="标准化深度" width="150"><template #default="{ row }"><ElTag size="small" :type="row.depthTag">{{ row.depth }} · {{ row.depthName }}</ElTag></template></ElTableColumn>
    <ElTableColumn label="最细地区粒度" width="130"><template #default="{ row }">{{ row.geo }}</template></ElTableColumn>
    <ElTableColumn label="最细时间粒度" width="130"><template #default="{ row }">{{ row.time }}<span v-if="row.day">（T+1）</span></template></ElTableColumn>
    <ElTableColumn width="150"><template #header>品名以下的整周期<span class="level-tag">V0.13</span></template><template #default="{ row }">整{{ row.whole }}<span class="small muted">，不能配到日</span></template></ElTableColumn>
    <ElTableColumn label="规格段下钻" width="130"><template #default="{ row }"><span v-if="row.drill"><span class="dot ok"></span>已开放</span><span v-else class="muted"><span class="dot"></span>未开放</span></template></ElTableColumn>
    <ElTableColumn label="上游下钻到未开放层级时" min-width="260"><template #default="{ row }"><span class="muted">{{ row.finest ? '—' : '提示“该品类暂不提供此粒度”，不返回任何数值' }}</span></template></ElTableColumn>
    <ElTableColumn label="近 30 日量指标屏蔽率" width="170" align="right"><template #default><span class="num" :title="WAITING.maskColumn">{{ NO_DATA }}</span></template></ElTableColumn>
  </ElTable>
  <div class="small muted mt8">“最细地区粒度”是品名这一级的。<b>品名以下的层级地区只有全国</b>：规格明细只提供全国的，分省、分市、销售大区只到品名（需求 21.21；省、市是临时限制，销售大区是定稿）。销售大区恢复出数以后怎么出，业务方 2026-12-03 15:55 UTC 已定（需求 21.26），见<RouterLink to="/admin/master-region">地区与仓库</RouterLink>。</div>
  <div class="tip-box orange small mt8" style="line-height:1.75" data-role="geo-hold"><b>“最细地区粒度”这一列现在用不上：在平台的整张表联立检查做完并通过反推测试以前，分省、分市、销售大区的数暂不向上游提供</b>（需求 21.24 第三部分）。品名这一级分地区的数和全国的数、各地区的合计放在一起加减，能算出样本不足、本该不显示的数，现有的屏蔽规则挡不住；所以“品名 × 省、市、销售大区”和品名以下一样不出数，“省 × 大类”这类两个方向都有合计的表也不打开，看板、多维查询、导出、定时发送、拉取接口五个出口都一样。各大类配的最细地区粒度保留，不改不删。披露门槛不变。<br>现在的限制是临时的。补法已定为整张表联立检查（从严口径：假定厂家知道哪些格子本来就没有数据），还没有实现；实现并通过反推测试、结果报业务方确认后才放开；放开后分地区的品名查询只能选整周期（业务方 2026-12-03 14:50、14:58 UTC 确认，需求 21.25）。“省 × 大类”这类表和“品名 × 省、市”用同一种补法，补法落地并通过反推测试以前不打开。联立检查在逐对追加屏蔽的结果上只再多隐藏，不把已经隐藏的格子放出来。<br><ElTag size="small" type="warning" style="margin-right:6px">待确认</ElTag>（1）只按省、市、销售大区、不分品类的合计出不出，业务方没有单独说到，原型按最保守也不出；补法落地以后是否一并放开待确认（需求 N-103（3），OQ-448）。（2）全国的“品名 × 时间”“大类 × 时间”同样受影响，现在不拦，登记为上线门槛（上游出数功能上线前必须有补法并通过反推测试），用哪一种补法还没有定（需求 N-105（3），OQ-454）。（3）从严口径下少数表只凭两个方向的合计就能算出不够门槛的数，要连某些合计也不显示，这一步还没有设计（需求 N-105（1），OQ-452）。</div>
  <div class="small muted mt8">上传粒度（单据行级 / 按日汇总）不是披露参数，也不作为上游可见的维度或筛选条件（PV-60）；两种粒度的数据在企业日粒度事实层合并后统一判定（PV-62）。</div>
  <div class="small muted mt8" data-role="grain-wait">{{ WAITING.maskColumn }}“最细规格粒度”“品名以下查询的整周期”两行按大类配置，取值是这张表的汇总，在全品类主数据工作台修改。</div>
</template>

<style scoped src="./privacy-params.css"></style>
