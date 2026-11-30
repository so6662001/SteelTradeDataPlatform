<script setup lang="ts">
/* 主数据变更日志：品类树、统计维度、材质与品牌三份变更日志合成一张表。
 * 三个接口里都只有已经生效的变更，所以“状态”一列都是“已生效”；字典版本现在没有接口，写“—”。 */
import { ElButton, ElTable, ElTableColumn, ElTag, vLoading } from 'element-plus'
import { computed, onMounted, reactive, ref } from 'vue'
import { listCategoryChangeLogs, listDimensionChangeLogs, listMaterialChangeLogs } from '@/api/sdp-biz-api'
import { categoryLogRow, dimensionLogRow, materialLogRow, mergeLogs, type LogRow, type LogSource } from './logs'
import { NO_DATA, WAITING, timeText } from './text'

const PAGE_SIZE = 20

interface Feed {
  rows: LogRow[]
  cursor: string | null
  more: boolean
  failed: boolean
}

const FETCH: Record<LogSource, (cursor: string | undefined) => Promise<{ rows: LogRow[]; nextCursor: string | null }>> = {
  category: (cursor) => listCategoryChangeLogs({ cursor, pageSize: PAGE_SIZE }, { silent: true }).then((p) => ({ rows: p.items.map(categoryLogRow), nextCursor: p.nextCursor })),
  dimension: (cursor) => listDimensionChangeLogs({ cursor, pageSize: PAGE_SIZE }, { silent: true }).then((p) => ({ rows: p.items.map(dimensionLogRow), nextCursor: p.nextCursor })),
  material: (cursor) => listMaterialChangeLogs({ cursor, pageSize: PAGE_SIZE }, { silent: true }).then((p) => ({ rows: p.items.map(materialLogRow), nextCursor: p.nextCursor })),
}

const SOURCES: LogSource[] = ['category', 'dimension', 'material']
const SOURCE_NAMES: Record<LogSource, string> = { category: '品类树', dimension: '统计维度与分段', material: '材质与品牌' }

const empty = (): Feed => ({ rows: [], cursor: null, more: true, failed: false })
const feeds = reactive<Record<LogSource, Feed>>({ category: empty(), dimension: empty(), material: empty() })
const loading = ref(false)
let seq = 0

const merged = computed(() => mergeLogs(SOURCES.map((s) => ({ rows: feeds[s].rows, more: feeds[s].more && !feeds[s].failed }))))
const failedNames = computed(() => SOURCES.filter((s) => feeds[s].failed).map((s) => SOURCE_NAMES[s]))

/** 取各份的下一页。只取还有下一页的；上次取失败的这次重新取 */
async function loadMore(): Promise<void> {
  const mine = ++seq
  loading.value = true
  await Promise.all(
    SOURCES.filter((s) => feeds[s].more).map(async (s) => {
      try {
        const page = await FETCH[s](feeds[s].cursor ?? undefined)
        if (mine !== seq) return
        feeds[s].rows = [...feeds[s].rows, ...page.rows]
        feeds[s].cursor = page.nextCursor
        feeds[s].more = page.nextCursor !== null
        feeds[s].failed = false
      } catch {
        if (mine === seq) feeds[s].failed = true
      }
    }),
  )
  if (mine === seq) loading.value = false
}

function reload(): Promise<void> {
  SOURCES.forEach((s) => Object.assign(feeds[s], empty()))
  return loadMore()
}

onMounted(() => void reload())

defineExpose({ reload })
</script>

<template>
  <div class="card" data-block="logs">
    <div class="card-title"><span>主数据变更日志<small>增删改、启停、版本号、生效时间全部留痕</small></span></div>
    <ElTable v-loading="loading" :data="merged.rows" size="small" border data-table="logs">
      <template #empty>
        <template v-if="loading">&nbsp;</template>
        <template v-else-if="failedNames.length === SOURCES.length">加载失败　<ElButton link type="primary" @click="reload()">重试</ElButton></template>
        <template v-else>还没有变更记录</template>
      </template>
      <ElTableColumn label="时间" width="140"><template #default="{ row }">{{ timeText(row.occurredAt) }}</template></ElTableColumn>
      <ElTableColumn prop="operatorName" label="操作人" width="90" />
      <ElTableColumn prop="object" label="对象" width="190" />
      <ElTableColumn prop="content" label="变更内容" min-width="300" />
      <ElTableColumn label="影响评估" min-width="200"><template #default="{ row }">{{ row.impact ?? NO_DATA }}</template></ElTableColumn>
      <ElTableColumn label="字典版本" width="120"><template #default><span class="muted">{{ NO_DATA }}</span></template></ElTableColumn>
      <ElTableColumn label="状态" width="90"><template #default><ElTag size="small" type="success">已生效</ElTag></template></ElTableColumn>
    </ElTable>
    <div v-if="failedNames.length && failedNames.length < SOURCES.length" class="small mt8" style="color:#b26a00" data-role="log-failed">{{ failedNames.join('、') }}的变更日志加载失败，表里暂时没有这部分。<ElButton link type="primary" size="small" @click="loadMore()">重试</ElButton></div>
    <div v-if="merged.more" class="more-row"><ElButton size="small" :loading="loading" @click="loadMore()">加载更多</ElButton></div>
    <div class="small muted mt8" data-role="wait-note">{{ WAITING.logColumns }}</div>
  </div>
</template>

<style scoped src="./master-category.css"></style>
