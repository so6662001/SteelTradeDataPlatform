<script setup lang="ts">
/* “待复核变更”页签。一张一起改的变更单是一行，各项的前后值各列一行。
 * 没有操作权限的人只看得到“只读”；有权限的按接口给的 submittedByMe、canApprove、canWithdraw 显示：
 * 提交人自己的那一条“通过”是灰的并说明原因。 */
import { ArrowRight, Right } from '@element-plus/icons-vue'
import { ElButton, ElEmpty, ElIcon, ElTable, ElTableColumn, ElTag, ElTooltip } from 'element-plus'
import { DIR_TAG, type ChangeRow } from './model'
import { dateText, timeText } from './text'

defineProps<{
  rows: ChangeRow[]
  /** 没取到时的说明；取到了是空串 */
  note: string
  me: string
  role: string
  /** 当前的人能不能操作防反推参数（安全审计员、超级管理员）；不能的只读 */
  canOp: boolean
  /** 正在办的那一行的标识：这一行的按钮先不让再点 */
  busy: string
}>()

defineEmits<{ notice: [row: ChangeRow]; approve: [row: ChangeRow]; reject: [row: ChangeRow]; withdraw: [row: ChangeRow] }>()
</script>

<template>
  <div class="row between mb12">
    <div class="flow-mini"><span>1 提交变更</span><ElIcon><ArrowRight /></ElIcon><span>2 另一人复核</span><ElIcon><ArrowRight /></ElIcon><span>3 按生效时间生效</span><ElIcon><ArrowRight /></ElIcon><span>4 写入变更历史并触发用例回归</span></div>
    <span class="small muted" data-role="operator">当前操作人：<b style="color:#1f2d3d">{{ me }}</b>（{{ role }}）。提交和复核须是安全审计员、超级管理员里不同的两个人。</span>
  </div>
  <ElTable :data="rows" border size="small" row-key="key" data-table="pending">
    <template #empty><ElEmpty :description="note || '暂无待复核的参数变更'" :image-size="70" /></template>
    <ElTableColumn prop="no" label="申请编号" width="150" />
    <ElTableColumn label="变更内容" min-width="220">
      <template #default="{ row }">
        <b>{{ row.name }}</b><ElTag size="small" :type="DIR_TAG[row.dir as ChangeRow['dir']]" style="margin-left:6px">{{ row.dir }}</ElTag>
        <ElTag v-if="row.pair" size="small" type="info" effect="plain" style="margin-left:6px">一张变更单，{{ row.items.length }} 项同时生效</ElTag>
        <div v-for="it in row.items" :key="it.key" class="mt8"><span v-if="row.pair" class="small muted">{{ it.name }}　</span><span class="code">{{ it.from }}</span> <ElIcon style="vertical-align:-2px"><Right /></ElIcon> <span class="code" style="color:#2b5d9b;background:#eef4fb">{{ it.to }}</span></div>
      </template>
    </ElTableColumn>
    <ElTableColumn label="变更原因" min-width="200"><template #default="{ row }">{{ row.change.reason }}</template></ElTableColumn>
    <ElTableColumn label="生效时间" width="130"><template #default="{ row }">{{ row.change.effectiveMode === 'ON_APPROVAL' ? '复核后下一发布批次' : dateText(row.change.effectiveAt) }}</template></ElTableColumn>
    <ElTableColumn label="提前公告" width="110"><template #default="{ row }"><span v-if="row.notice">全部下游<br><span class="small muted">提前 {{ row.change.announceDays }} 天</span></span><template v-else><span class="muted">不提前公告，生效时通知</span><div v-if="row.change.announceOffReason" class="small muted">原因：{{ row.change.announceOffReason }}</div></template></template></ElTableColumn>
    <ElTableColumn label="提交人" width="130"><template #default="{ row }">{{ row.change.submitterName }}<div class="small muted num">{{ timeText(row.change.submittedAt) }}</div></template></ElTableColumn>
    <ElTableColumn label="操作" width="200" align="center">
      <template #default="{ row }">
        <ElButton link type="primary" @click="$emit('notice', row as ChangeRow)">公告预览</ElButton>
        <span v-if="!canOp" class="small muted" style="margin-left:8px">只读</span>
        <template v-else-if="row.change.submittedByMe">
          <ElTooltip content="提交人不能复核自己的申请，须由另一位有这项权限的人（安全审计员或超级管理员）复核" placement="top"><span><ElButton link type="primary" disabled>通过</ElButton></span></ElTooltip>
          <ElButton v-if="row.change.canWithdraw" link type="info" :disabled="busy === row.key" @click="$emit('withdraw', row as ChangeRow)">撤回</ElButton>
        </template>
        <template v-else-if="row.change.canApprove">
          <ElButton link type="success" :disabled="busy === row.key" @click="$emit('approve', row as ChangeRow)">通过</ElButton>
          <ElButton link type="danger" :disabled="busy === row.key" @click="$emit('reject', row as ChangeRow)">驳回</ElButton>
        </template>
      </template>
    </ElTableColumn>
  </ElTable>
  <div class="tip-box blue small mt12">复核通过后，变更按设定的生效时间进入聚合引擎的下一发布批次；需要提前公告的变更，系统在“生效日减提前天数”那天向全部下游企业发送通知，并更新下游端“披露规则公示”。复核通过的时刻如果已经过了公告发出时间（生效日 0 点减提前天数），<b>不让复核通过</b>，只能驳回，或由提交人撤回后重新提交；公告期不缩短。<b>按时刻比，不按日期比</b>，发出日当天也算已过；所以提交时生效日期最早可选今天加提前公告天数再加 1 天，默认再加 3 天，给复核留出时间（业务方 2026-12-04 13:46 UTC，照后端）。复核通过即视为参数发生变更，<b>须重新执行反推测试用例集并全部通过</b>。复核通过、还没到生效时间的变更列在“待生效变更”里，可以做生效前撤销。</div>
</template>

<style scoped src="./privacy-params.css"></style>
