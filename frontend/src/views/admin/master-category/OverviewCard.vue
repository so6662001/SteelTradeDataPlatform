<script setup lang="ts">
/* 全品类总览：每个大类一行，深度、模板和计量、目标深度、映射率、“其他品名”占比，以及披露粒度、提升深度、拆分归口三个操作。
 * 最细披露粒度取“分品类披露粒度”（T-M4-03）实际起作用的那一份；它要“防反推参数”的查看权限，主数据管理员没有（OQ-202），
 * 没有权限时写“没有权限查看”，不当成出错。上线门槛现在没有接口，写“—”；映射率、积压、“其他品名”占比接口给 null 时也写“—”，不写 0。 */
import { ElButton, ElProgress, ElTable, ElTableColumn, ElTag, vLoading } from 'element-plus'
import { onMounted } from 'vue'
import type { Category, DisclosureGranularityItem } from '@/api/sdp-biz-api'
import { GRAIN_FORBIDDEN, grainText, inFlightTag } from './grain'
import { useMasterCategory } from './store'
import { LEVELS, NO_DATA, OPEN_DEPTH, WAITING, categoryUnit, countText, levelName, percentText } from './text'

const store = useMasterCategory()

const emit = defineEmits<{ queue: [category: Category] }>()

/** “其他品名”占比到这个数就标成橙色（原型的示例口径） */
const OTHER_WARN = 5

function templates(c: Category) {
  return c.templateCodes.map((code) => store.templateOf(code)).filter((t) => t !== undefined)
}

function templateNames(c: Category): string {
  const list = templates(c)
  return list.length ? list.map((t) => t.name).join('、') : NO_DATA
}

function dimNames(c: Category): string {
  const list = templates(c)
  return list.length ? list[0].dims.map((d) => d.name).join(' + ') : ''
}

const grainOf = (c: Category): DisclosureGranularityItem | null => store.disclosureOf(c.categoryCode)

onMounted(() => void store.loadDisclosure())

function openGrain(c: Category): void {
  store.grain.category = c
  store.grain.open = true
}

function openDepth(c: Category): void {
  store.depth.category = c
  store.depth.open = true
}

function openSplit(c: Category): void {
  store.split.category = c
  store.split.open = true
}
</script>

<template>
  <div class="card" data-block="overview">
    <div class="card-title">
      <span>全品类总览<small>每个大类一行；深度分级：L1 大类、L2 品名、L3 材质、L4 规格段、L5 单规格</small></span>
      <span class="right muted small"><span class="level-tag" style="margin-left:0">L3</span> 已达到　<span class="level-tag lock" style="margin-left:0">L4</span> 未达到，不开放下钻</span>
    </div>
    <ElTable v-loading="store.loading.value" :data="store.categories.value" size="small" border>
      <template #empty>
        <template v-if="store.loading.value">&nbsp;</template>
        <template v-else-if="store.failed.value">加载失败　<ElButton link type="primary" @click="store.load()">重试</ElButton></template>
        <template v-else>还没有大类</template>
      </template>
      <ElTableColumn label="大类" width="92"><template #default="{ row }"><b>{{ row.name }}</b></template></ElTableColumn>
      <ElTableColumn label="当前标准化深度" width="170">
        <template #default="{ row }">
          <div class="lv-row"><span v-for="(l, i) in LEVELS" :key="l.k" class="level-tag" :class="{ lock: row.depth === null || i + 1 > row.depth }">{{ l.k }}</span></div>
          <div class="small muted" style="margin-top:3px">{{ row.depth === null ? '还没有启用的品名' : '到' + levelName(row.depth) }}</div>
        </template>
      </ElTableColumn>
      <ElTableColumn label="统计维度模板 / 计量" width="150">
        <template #default="{ row }">
          <b>{{ templateNames(row as Category) }}</b><span class="unit-pill" :class="{ ns: !row.steel }" style="margin-left:6px">{{ categoryUnit(row as Category) }}</span>
          <div class="small muted" style="margin-top:2px">{{ dimNames(row as Category) }}<span v-if="row.depth !== null && row.depth < OPEN_DEPTH" style="color:#b26a00"> · 采集中，未披露</span></div>
        </template>
      </ElTableColumn>
      <ElTableColumn label="目标深度" width="62" align="center"><template #default="{ row }"><span class="level-tag" style="margin-left:0">L{{ row.targetDepth }}</span></template></ElTableColumn>
      <ElTableColumn label="最细披露粒度（地区 / 时间 / 规格）" min-width="160">
        <template #default="{ row }">
          <span v-if="store.disclosureState.value === 'loading'" class="muted">&nbsp;</span>
          <span v-else-if="store.disclosureState.value === 'forbidden'" class="muted" data-role="grain-forbidden" :title="GRAIN_FORBIDDEN">没有权限查看</span>
          <span v-else-if="store.disclosureState.value === 'failed'" class="muted" data-role="grain-failed">加载失败　<ElButton link type="primary" @click="store.loadDisclosure()">重试</ElButton></span>
          <template v-else-if="grainOf(row as Category)">
            <span :title="grainOf(row as Category)!.valueLabel">{{ grainText(store.disclosure.value!, grainOf(row as Category)!.effective) }}</span>
            <ElTag v-if="grainOf(row as Category)!.inFlight" size="small" type="warning" style="margin-left:4px" :title="grainOf(row as Category)!.inFlight!.changeNo + '：' + grainOf(row as Category)!.inFlight!.valueLabel">{{ inFlightTag(grainOf(row as Category)!) }}</ElTag>
          </template>
          <span v-else class="muted" title="披露粒度的接口里没有这个大类">{{ NO_DATA }}</span>
        </template>
      </ElTableColumn>
      <ElTableColumn label="映射率" width="120">
        <template #default="{ row }">
          <ElProgress v-if="row.mappingRate !== null" :percentage="row.mappingRate" :stroke-width="6" :format="(p: number) => p.toFixed(1) + '%'" />
          <span v-else class="muted">{{ NO_DATA }}</span>
        </template>
      </ElTableColumn>
      <ElTableColumn label="待映射积压" width="84" align="right">
        <template #default="{ row }">
          <template v-if="row.mappingBacklog !== null"><a href="javascript:;" class="num" @click="emit('queue', row as Category)">{{ countText(row.mappingBacklog) }}</a> 项</template>
          <span v-else class="muted">{{ NO_DATA }}</span>
        </template>
      </ElTableColumn>
      <ElTableColumn label="“其他品名”占比" width="96" align="right">
        <template #default="{ row }">
          <span v-if="row.otherShare !== null" class="num" :style="{ color: row.otherShare >= OTHER_WARN ? '#b26a00' : '' }">{{ percentText(row.otherShare) }}</span>
          <span v-else class="muted">{{ NO_DATA }}</span>
        </template>
      </ElTableColumn>
      <ElTableColumn label="上线门槛" width="104">
        <template #default><span class="muted" title="上线门槛还没有定参数，也没有接口">{{ NO_DATA }}</span></template>
      </ElTableColumn>
      <ElTableColumn v-if="store.canEdit.value" label="操作" width="232" align="center">
        <template #default="{ row }">
          <ElButton link type="primary" @click="openGrain(row as Category)">披露粒度</ElButton>
          <ElButton link type="primary" :disabled="row.depth === null || row.depth >= LEVELS.length" @click="openDepth(row as Category)">提升深度</ElButton>
          <ElButton link type="primary" @click="openSplit(row as Category)">拆分归口</ElButton>
        </template>
      </ElTableColumn>
    </ElTable>
    <div class="tbl-foot">
      <span>规格层级的开放与该品类的标准化深度挂钩：未完成规格段标准化的品类不开放规格段下钻；上游下钻到未开放层级时提示“该品类暂不提供此粒度”。各大类上线时的深度为初步判断，以主数据评审为准。模板第二维度的段在该品类达到 L4 后开放；接口从上线起就按模板采集维度，未达 L4 的先采集、暂不披露，达到后自动回补。</span>
    </div>
    <div class="small muted mt8" data-role="wait-note">{{ WAITING.overview }}</div>
  </div>
</template>

<style scoped src="./master-category.css"></style>
