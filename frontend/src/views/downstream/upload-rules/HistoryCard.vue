<script setup lang="ts">
/* 版本历史：一种数据类型保存过的版本，版本号大的在前（草稿不在里面）。销售、库存各有各的版本号（OQ-332），所以这张表跟着页签换。
 * 已失效的版本可以回滚（后端是按它的内容生成草稿，再试算、保存才成新版本，SM-09）；待生效的版本可以撤销（变回草稿）。
 * 有待生效的版本时后端不让回滚（先撤销它）。接口一页一页给，没有取完时表下面有“加载更多”。 */
import { ElButton, ElTable, ElTableColumn, ElTag, vLoading } from 'element-plus'
import type { UploadRuleDataType, UploadRuleVersion } from '@/api/sdp-downstream-api'
import { NO_DATA, READONLY_TIP, STATUS_NAME, TYPE_NAME, editorRole, statusTag, summaryOf, timeText, versionName } from './text'

defineProps<{
  dataType: UploadRuleDataType
  versions: UploadRuleVersion[]
  loading: boolean
  failed: boolean
  hasMore: boolean
  canOperate: boolean
  /** 现在不能回滚的原因（有待生效的版本）；能回滚是空串 */
  locked: string
  busy: boolean
}>()

const emit = defineEmits<{ rollback: [version: UploadRuleVersion]; cancel: [version: UploadRuleVersion]; more: []; reload: [] }>()

const ver = (row: unknown): UploadRuleVersion => row as UploadRuleVersion
</script>

<template>
  <div class="card" data-block="history">
    <div class="card-title"><span>版本历史<small>每次修改生成新版本，可查、可回滚</small></span></div>
    <ElTable v-loading="loading" :data="versions" border size="small">
      <ElTableColumn label="版本" width="70"><template #default="{ row }"><b>{{ versionName(ver(row)) }}</b></template></ElTableColumn>
      <ElTableColumn label="修改人" width="150"><template #default="{ row }">{{ ver(row).editedByName ?? NO_DATA }}<span class="muted small">　{{ editorRole(ver(row)) }}</span></template></ElTableColumn>
      <ElTableColumn label="修改时间" width="146"><template #default="{ row }"><span class="num">{{ timeText(ver(row).editedAt) }}</span></template></ElTableColumn>
      <ElTableColumn label="生效时间" width="146"><template #default="{ row }"><span class="num">{{ timeText(ver(row).effectiveAt) }}</span></template></ElTableColumn>
      <ElTableColumn label="变更摘要" min-width="300"><template #default="{ row }">{{ summaryOf(ver(row)) }}</template></ElTableColumn>
      <ElTableColumn label="状态" width="92" align="center"><template #default="{ row }"><ElTag size="small" :type="statusTag(ver(row).status)" disable-transitions>{{ STATUS_NAME[ver(row).status] }}</ElTag></template></ElTableColumn>
      <ElTableColumn label="操作" width="120" align="center">
        <template #default="{ row }">
          <span v-if="!canOperate" class="muted" :title="READONLY_TIP">{{ NO_DATA }}</span>
          <ElButton v-else-if="ver(row).canRollback" link type="primary" size="small" :disabled="!!locked || busy" :title="locked" @click="emit('rollback', ver(row))">回滚到此版本</ElButton>
          <ElButton v-else-if="ver(row).cancellable" link type="danger" size="small" :disabled="busy" @click="emit('cancel', ver(row))">撤销</ElButton>
          <span v-else class="muted">{{ NO_DATA }}</span>
        </template>
      </ElTableColumn>
      <template #empty>
        <div v-if="failed" class="empty-block" data-role="history-failed">版本历史没有取到。<ElButton link type="primary" @click="emit('reload')">重新加载</ElButton></div>
        <div v-else-if="!loading" class="empty-block" data-role="history-empty">{{ TYPE_NAME[dataType] }}规则还没有保存过版本：没有设过规则时全量上传。</div>
      </template>
    </ElTable>
    <div v-if="hasMore" class="mt8" style="text-align:center"><ElButton link type="primary" :loading="loading" data-role="history-more" @click="emit('more')">加载更多</ElButton></div>
  </div>
</template>
