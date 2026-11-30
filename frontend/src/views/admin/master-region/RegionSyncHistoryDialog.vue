<script setup lang="ts">
/* 区划变更记录：历次行政区划同步的批次，点开一批看里面逐条的变化（撤并、更名等）。只读。 */
import { ElButton, ElDialog, ElTable, ElTableColumn, ElTag, vLoading } from 'element-plus'
import { computed, reactive, ref, watch } from 'vue'
import { listRegionSyncChanges, listRegionSyncs, type RegionSyncBatch, type RegionSyncChange } from '@/api/sdp-biz-api'
import { LEVEL_NAMES, SYNC_CHANGE_NAMES, SYNC_ORIGIN_NAMES, timeText } from './text'

const PAGE_SIZE = 20

interface Changes {
  items: RegionSyncChange[]
  nextCursor: string | null
  loading: boolean
  failed: boolean
}

const props = defineProps<{ modelValue: boolean }>()
const emit = defineEmits<{ 'update:modelValue': [open: boolean] }>()

const open = computed({ get: () => props.modelValue, set: (v: boolean) => emit('update:modelValue', v) })

const batches = ref<RegionSyncBatch[]>([])
const nextCursor = ref<string | null>(null)
const loading = ref(false)
const failed = ref(false)
const changes = reactive<Record<string, Changes>>({})

async function loadBatches(more = false): Promise<void> {
  if (loading.value) return
  loading.value = true
  failed.value = false
  try {
    const page = await listRegionSyncs({ pageSize: PAGE_SIZE, ...(more && nextCursor.value ? { cursor: nextCursor.value } : {}) })
    batches.value = more ? [...batches.value, ...page.items] : page.items
    nextCursor.value = page.nextCursor
  } catch {
    failed.value = true
  } finally {
    loading.value = false
  }
}

async function loadChanges(syncId: string, more = false): Promise<void> {
  /* 要从 changes 里取回来再改：直接改刚放进去的那个对象，画面不会跟着变 */
  changes[syncId] ??= { items: [], nextCursor: null, loading: false, failed: false }
  const state = changes[syncId]
  if (state.loading) return
  state.loading = true
  state.failed = false
  try {
    const page = await listRegionSyncChanges({ syncId, pageSize: PAGE_SIZE, ...(more && state.nextCursor ? { cursor: state.nextCursor } : {}) })
    state.items = more ? [...state.items, ...page.items] : page.items
    state.nextCursor = page.nextCursor
  } catch {
    state.failed = true
  } finally {
    state.loading = false
  }
}

watch(
  () => props.modelValue,
  (now) => {
    if (!now) return
    batches.value = []
    nextCursor.value = null
    for (const key of Object.keys(changes)) delete changes[key]
    void loadBatches()
  },
)

/* 表格给的第二个参数：按 row-key 展开时是展开着的行的列表 */
function onExpand(row: RegionSyncBatch, expandedRows: RegionSyncBatch[] | boolean): void {
  const opened = Array.isArray(expandedRows) ? expandedRows.some((r) => r.syncId === row.syncId) : expandedRows
  if (opened && !changes[row.syncId]) void loadChanges(row.syncId)
}

const names = (c: RegionSyncChange): string => {
  if (c.changeType === 'added') return c.newName ?? ''
  if (c.changeType === 'renamed') return `${c.oldName ?? ''} → ${c.newName ?? ''}`
  return c.oldName ?? c.newName ?? ''
}

const parents = (c: RegionSyncChange): string => {
  if (c.changeType === 'moved') return `${c.oldParentCode ?? '—'} → ${c.newParentCode ?? '—'}`
  if (c.changeType === 'added') return c.newParentCode ?? '—'
  return c.oldParentCode ?? '—'
}
</script>

<template>
  <ElDialog v-model="open" title="区划变更记录" width="960px" destroy-on-close>
    <div class="op-desc">历次行政区划调整（撤并、更名）。代码只停用不删除，历史代码保留它并入了哪个代码。</div>
    <ElTable v-loading="loading" :data="batches" size="small" border row-key="syncId" max-height="480" @expand-change="onExpand">
      <ElTableColumn type="expand">
        <template #default="{ row }">
          <div v-loading="changes[row.syncId]?.loading" class="sync-changes">
            <div v-if="changes[row.syncId]?.failed" class="small muted">逐条的变化没有取到。<ElButton link type="primary" size="small" @click="loadChanges(row.syncId)">重试</ElButton></div>
            <div v-else-if="changes[row.syncId] && !changes[row.syncId].loading && !changes[row.syncId].items.length" class="small muted">{{ row.origin === 'seed' ? '初始数据这一批没有逐条的记录。' : '这一批没有逐条的记录。' }}</div>
            <table v-else-if="changes[row.syncId]?.items.length" class="plain-table">
              <thead><tr><th>代码</th><th>变化</th><th>层级</th><th>名称</th><th>上级</th><th>并入</th></tr></thead>
              <tbody>
                <tr v-for="c in changes[row.syncId].items" :key="c.regionCode + c.changeType">
                  <td><span class="code">{{ c.regionCode }}</span></td>
                  <td>{{ SYNC_CHANGE_NAMES[c.changeType] }}</td>
                  <td>{{ LEVEL_NAMES[c.level] }}</td>
                  <td>{{ names(c) }}</td>
                  <td>{{ parents(c) }}</td>
                  <td>{{ c.successorCode ?? '—' }}</td>
                </tr>
              </tbody>
            </table>
            <div v-if="changes[row.syncId]?.nextCursor" class="mt8"><ElButton link type="primary" size="small" :loading="changes[row.syncId].loading" @click="loadChanges(row.syncId, true)">加载更多</ElButton></div>
          </div>
        </template>
      </ElTableColumn>
      <ElTableColumn label="生效时间" width="140"><template #default="{ row }">{{ timeText(row.appliedAt) }}</template></ElTableColumn>
      <ElTableColumn prop="version" label="版本" width="70" />
      <ElTableColumn label="来历" min-width="200">
        <template #default="{ row }"><ElTag size="small" :type="row.origin === 'seed' ? 'warning' : 'success'" effect="plain">{{ SYNC_ORIGIN_NAMES[row.origin as RegionSyncBatch['origin']] }}</ElTag><div class="small muted" style="margin-top:2px">{{ row.sourceNote }}</div></template>
      </ElTableColumn>
      <ElTableColumn prop="addedCount" label="新增" width="60" align="right" />
      <ElTableColumn prop="renamedCount" label="更名" width="60" align="right" />
      <ElTableColumn prop="movedCount" label="调整上级" width="76" align="right" />
      <ElTableColumn prop="disabledCount" label="停用" width="60" align="right" />
      <ElTableColumn prop="reenabledCount" label="重新启用" width="76" align="right" />
      <ElTableColumn prop="operatorName" label="操作人" width="80" />
      <template #empty>
        <div v-if="loading" class="empty-block">&nbsp;</div>
        <div v-else class="empty-block">{{ failed ? '区划变更记录没有取到' : '还没有同步过行政区划' }}<template v-if="failed"><br><ElButton class="mt8" size="small" @click="loadBatches()">重试</ElButton></template></div>
      </template>
    </ElTable>
    <div v-if="nextCursor" class="tbl-foot"><span></span><ElButton link type="primary" :loading="loading" @click="loadBatches(true)">加载更多</ElButton></div>
    <template #footer><ElButton @click="open = false">关闭</ElButton></template>
  </ElDialog>
</template>

<style scoped>
.sync-changes { padding: 4px 12px 8px 48px; min-height: 28px; }
</style>
