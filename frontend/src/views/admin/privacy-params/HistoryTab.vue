<script setup lang="ts">
/* “变更历史”页签：复核过、撤回了的变更。已复核、还没到生效时间的也列在这里，生效前撤销在“待生效变更”页签做。 */
import { Lock } from '@element-plus/icons-vue'
import { ElButton, ElIcon, ElTable, ElTableColumn, ElTag } from 'element-plus'
import { RouterLink } from 'vue-router'
import { historyNotes, historyNotice, statusNote, statusTag, type ChangeRow, type HistoryNote } from './model'
import { dateText, timeText } from './text'

defineProps<{
  rows: ChangeRow[]
  /** 没取到时的说明；取到了是空串 */
  note: string
  hasMore: boolean
  loadingMore: boolean
}>()

defineEmits<{ more: [] }>()

function effectiveText(row: ChangeRow): string {
  const c = row.change
  if (c.status === 'REJECTED' || c.status === 'WITHDRAWN') return '—'
  return c.effectiveMode === 'ON_APPROVAL' ? '下一发布批次' : dateText(c.effectiveAt)
}

const NOTE_STYLE: Record<HistoryNote['kind'], string> = { reject: 'color:#e5484d', 'no-notice': '', revoked: 'color:#b26a00', closed: 'color:#8a5a00', 'withdraw-reason': '' }
const muted = (kind: HistoryNote['kind']): boolean => NOTE_STYLE[kind] === ''
</script>

<template>
  <ElTable :data="rows" border size="small" row-key="key" data-table="history" :empty-text="note || '暂无变更记录'">
    <ElTableColumn prop="no" label="申请编号" width="146" />
    <ElTableColumn label="变更内容" min-width="210">
      <template #default="{ row }"><b>{{ row.name }}</b><div v-if="row.from" class="small"><span class="muted">{{ row.from }}</span> → {{ row.to }}</div><div v-else class="small muted">{{ row.to }}</div></template>
    </ElTableColumn>
    <ElTableColumn label="原因 / 复核意见" min-width="220">
      <!-- 原因后面紧跟着下一行，中间不留空白：留了会多出一个空格 -->
      <template #default="{ row }">{{ row.change.reason }}<div v-for="n in historyNotes(row.change)" :key="n.kind" class="small" :class="{ muted: muted(n.kind) }" :style="NOTE_STYLE[n.kind]" :data-note="n.kind">{{ n.text }}</div></template>
    </ElTableColumn>
    <ElTableColumn label="提交" width="126"><template #default="{ row }">{{ row.change.submitterName }}<div class="small muted num">{{ timeText(row.change.submittedAt) }}</div></template></ElTableColumn>
    <ElTableColumn label="复核" width="126"><template #default="{ row }"><template v-if="row.change.reviewerName">{{ row.change.reviewerName }}<div class="small muted num">{{ timeText(row.change.reviewedAt) }}</div></template><span v-else class="muted">—</span></template></ElTableColumn>
    <ElTableColumn label="生效时间" width="110"><template #default="{ row }">{{ effectiveText(row as ChangeRow) }}</template></ElTableColumn>
    <ElTableColumn label="公告" width="86"><template #default="{ row }"><span :class="{ muted: historyNotice(row.change).muted }">{{ historyNotice(row.change).text }}</span></template></ElTableColumn>
    <ElTableColumn label="状态" width="110" align="center">
      <template #default="{ row }">
        <ElTag size="small" :type="statusTag(row.change.status).type">{{ statusTag(row.change.status).text }}</ElTag>
        <div v-if="statusNote(row.change)" class="small" :class="{ muted: statusNote(row.change)!.tone === 'muted' }" :style="statusNote(row.change)!.tone === 'danger' ? 'color:#e5484d' : ''" data-role="status-note">{{ statusNote(row.change)!.text }}</div>
      </template>
    </ElTableColumn>
  </ElTable>
  <div v-if="hasMore" class="more-row"><ElButton :loading="loadingMore" @click="$emit('more')">加载更多</ElButton></div>
  <div class="small muted mt8" data-role="closed-note">撤销申请还在待复核时到了生效时间的，变更记为“已生效”，下面加一行“撤销申请已自动关闭”，原因一栏写明申请人、申请时间和撤销原因。</div>
  <div class="small muted mt8"><ElIcon style="vertical-align:-2px"><Lock /></ElIcon> 变更记录不可修改、不可删除，同步写入<RouterLink to="/admin/audit">审计日志</RouterLink>“后台参数变更”分类。</div>
</template>

<style scoped src="./privacy-params.css"></style>
