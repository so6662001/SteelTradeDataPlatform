<script setup lang="ts">
/* “变更历史”页签：复核过、撤回了的变更。已复核、还没到生效时间的可以在这里做“生效前撤销”
 * （PRD 04 的 SM-26 有这一步，原型没有画入口，放在状态下面）。 */
import { Lock } from '@element-plus/icons-vue'
import { ElButton, ElIcon, ElTable, ElTableColumn, ElTag } from 'element-plus'
import { RouterLink } from 'vue-router'
import { statusTag, type ChangeRow } from './model'
import { dateText, timeText } from './text'

defineProps<{
  rows: ChangeRow[]
  /** 没取到时的说明；取到了是空串 */
  note: string
  hasMore: boolean
  loadingMore: boolean
  busy: string
}>()

defineEmits<{ more: []; cancel: [row: ChangeRow] }>()

/** 公告：复核通过、没有撤销的变更才发 */
function announced(row: ChangeRow): boolean {
  const c = row.change
  return c.announceDays > 0 && (c.status === 'PENDING_EFFECTIVE' || c.status === 'EFFECTIVE' || c.status === 'SUPERSEDED')
}

function effectiveText(row: ChangeRow): string {
  const c = row.change
  if (c.status === 'REJECTED' || c.status === 'WITHDRAWN') return '—'
  return c.effectiveMode === 'ON_APPROVAL' ? '下一发布批次' : dateText(c.effectiveAt)
}
</script>

<template>
  <ElTable :data="rows" border size="small" row-key="key" data-table="history" :empty-text="note || '暂无变更记录'">
    <ElTableColumn prop="no" label="申请编号" width="146" />
    <ElTableColumn label="变更内容" min-width="210">
      <template #default="{ row }"><b>{{ row.name }}</b><div v-if="row.from" class="small"><span class="muted">{{ row.from }}</span> → {{ row.to }}</div><div v-else class="small muted">{{ row.to }}</div></template>
    </ElTableColumn>
    <ElTableColumn label="原因 / 复核意见" min-width="220">
      <!-- 原因后面紧跟着下一行，中间不留空白：留了会多出一个空格 -->
      <template #default="{ row }">{{ row.change.reason }}<div v-if="row.change.status === 'REJECTED' && row.change.reviewComment" class="small" style="color:#e5484d">驳回意见：{{ row.change.reviewComment }}</div><div v-if="row.change.withdrawReason" class="small muted">撤销原因：{{ row.change.withdrawReason }}</div></template>
    </ElTableColumn>
    <ElTableColumn label="提交" width="126"><template #default="{ row }">{{ row.change.submitterName }}<div class="small muted num">{{ timeText(row.change.submittedAt) }}</div></template></ElTableColumn>
    <ElTableColumn label="复核" width="126"><template #default="{ row }"><template v-if="row.change.reviewerName">{{ row.change.reviewerName }}<div class="small muted num">{{ timeText(row.change.reviewedAt) }}</div></template><span v-else class="muted">—</span></template></ElTableColumn>
    <ElTableColumn label="生效时间" width="110"><template #default="{ row }">{{ effectiveText(row as ChangeRow) }}</template></ElTableColumn>
    <ElTableColumn label="公告" width="86"><template #default="{ row }"><span v-if="announced(row as ChangeRow)">提前 {{ row.change.announceDays }} 天</span><span v-else class="muted">—</span></template></ElTableColumn>
    <ElTableColumn label="状态" width="110" align="center">
      <template #default="{ row }">
        <ElTag size="small" :type="statusTag(row.change.status).type">{{ statusTag(row.change.status).text }}</ElTag>
        <div v-if="row.change.canCancel"><ElButton link type="danger" size="small" :disabled="busy === row.key" @click="$emit('cancel', row as ChangeRow)">生效前撤销</ElButton></div>
      </template>
    </ElTableColumn>
  </ElTable>
  <div v-if="hasMore" class="more-row"><ElButton :loading="loadingMore" @click="$emit('more')">加载更多</ElButton></div>
  <div class="small muted mt8"><ElIcon style="vertical-align:-2px"><Lock /></ElIcon> 变更记录不可修改、不可删除，同步写入<RouterLink to="/admin/audit">审计日志</RouterLink>“后台参数变更”分类。</div>
</template>

<style scoped src="./privacy-params.css"></style>
