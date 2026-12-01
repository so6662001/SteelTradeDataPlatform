<script setup lang="ts">
/* 页面最下面的“操作记录”卡片，照原型四列。记录是接口给的审核与资格状态的记录，新的在前，按游标往后翻。 */
import { ElButton, ElTable, ElTableColumn, vLoading } from 'element-plus'
import { onMounted, ref } from 'vue'
import { listAdminQualificationRecords, type QualificationRecord } from '@/api/sdp-biz-api'
import { recordObject, recordOperator, recordWhat, timeText } from './text'

const PAGE_SIZE = 20

const record = (row: unknown): QualificationRecord => row as QualificationRecord

const rows = ref<QualificationRecord[]>([])
const nextCursor = ref<string | undefined>(undefined)
const loading = ref(false)
const loadingMore = ref(false)
const failed = ref(false)
let seq = 0

async function load(more = false): Promise<void> {
  const mine = ++seq
  if (more) loadingMore.value = true
  else loading.value = true
  failed.value = false
  try {
    const page = await listAdminQualificationRecords({ cursor: more ? nextCursor.value : undefined, pageSize: PAGE_SIZE })
    if (mine !== seq) return
    rows.value = more ? [...rows.value, ...page.items] : page.items
    nextCursor.value = page.nextCursor
  } catch {
    if (mine !== seq) return
    failed.value = true
    if (!more) {
      rows.value = []
      nextCursor.value = undefined
    }
  } finally {
    if (mine === seq) {
      loading.value = false
      loadingMore.value = false
    }
  }
}

onMounted(() => void load())
defineExpose({ reload: () => load() })
</script>

<template>
  <div class="card" data-role="records">
    <div class="card-title"><span>操作记录<small>审核结论和依据留痕</small></span></div>
    <ElTable v-loading="loading" :data="rows" size="small">
      <ElTableColumn label="时间" width="150">
        <template #default="{ row }"><span class="num">{{ timeText(record(row).createdAt) }}</span></template>
      </ElTableColumn>
      <ElTableColumn label="操作人" width="90">
        <template #default="{ row }">{{ recordOperator(record(row)) }}</template>
      </ElTableColumn>
      <ElTableColumn label="对象" min-width="200">
        <template #default="{ row }">{{ recordObject(record(row)) }}</template>
      </ElTableColumn>
      <ElTableColumn label="操作与依据" min-width="420">
        <template #default="{ row }">{{ recordWhat(record(row)) }}</template>
      </ElTableColumn>
      <template #empty>
        <div v-if="loading">&nbsp;</div>
        <div v-else-if="failed">操作记录没有取到，请稍后重试。<ElButton link type="primary" @click="load()">重新加载</ElButton></div>
        <div v-else>还没有操作记录</div>
      </template>
    </ElTable>
    <div v-if="nextCursor" class="more-row"><ElButton size="small" :loading="loadingMore" @click="load(true)">加载更多</ElButton></div>
  </div>
</template>

<style scoped src="./qualification-review.css"></style>
