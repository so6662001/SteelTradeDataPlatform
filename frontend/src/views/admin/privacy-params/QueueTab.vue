<script setup lang="ts">
/* “待生效变更”页签（PRD 04 的 SM-26“待生效”“撤销待复核”）：已经复核通过、还没到生效时间的变更。
 * 生效前撤销是“申请撤销 → 申请人以外的另一人复核”：能申请的看接口给的 canCancel，能复核撤销的看 canReviewCancel；
 * 有操作权限、却不能复核这张撤销申请的，就是申请撤销的人自己，“通过撤销”是灰的并说明原因。
 * 公告排在哪天、发没发出用接口给的值，不按日期自己算。 */
import { Right } from '@element-plus/icons-vue'
import { ElButton, ElEmpty, ElIcon, ElTable, ElTableColumn, ElTag, ElTooltip } from 'element-plus'
import { DIR_TAG, rejectedCancelNote, type ChangeRow } from './model'
import { dateText, timeText } from './text'

defineProps<{
  rows: ChangeRow[]
  /** 没取到时的说明；取到了是空串 */
  note: string
  me: string
  role: string
  canOp: boolean
  busy: string
}>()

defineEmits<{ revoke: [row: ChangeRow]; 'approve-revoke': [row: ChangeRow]; 'reject-revoke': [row: ChangeRow] }>()
</script>

<template>
  <div class="tip-box blue small mb12">
    这里是已经复核通过、还没到生效时间的变更。<b>待生效期间，变更涉及的参数不能再提交新变更</b>，单项修改和一起改都会拦住；要改，先做<b>生效前撤销</b>，撤销后再重新提交。<br>
    一起改的变更单是一个申请编号，<b>只能整单撤销</b>，不能只撤其中一项。撤销后参数保持现行值，变更记为“已撤回”，写入变更历史。<br>
    生效前撤销由<b>有参数修改权限的人</b>发起，就是安全审计员和超级管理员，“运营”只读；须填写原因，并由<b>申请撤销的人以外的另一人</b>复核通过才算撤销。复核人同样要有这项权限，此外只要不是申请撤销的人本人即可，没有别的限制。复核前变更仍按原定时间生效。<br>
    撤销申请还在待复核时到了生效时间：变更照常生效，这张撤销申请<b>自动关闭并记入审计，不通知下游</b>。<br>
    提前公告到“生效日减提前天数”那天才发出，在此之前撤销的算没发过公告。撤销后，<b>已经发过公告的</b>通知全部下游，说明原公告作废；<b>没发过公告的不通知</b>。
  </div>
  <div class="tip-box orange small mb12">
    <ElTag size="small" type="warning" style="margin-right:6px">待确认</ElTag>撤销申请被驳回以后怎样、申请人能不能撤回撤销申请，业务方尚未确认（需求 N-95）。页面照文档记的现在的做法画，不当成定稿：驳回后变更回到待生效、可以再次申请，不提供撤回。
  </div>
  <ElTable :data="rows" border size="small" row-key="key" data-table="queue">
    <template #empty><ElEmpty :description="note || '暂无待生效的参数变更'" :image-size="70" /></template>
    <ElTableColumn prop="no" label="申请编号" width="150" />
    <ElTableColumn label="变更内容" min-width="230">
      <template #default="{ row }">
        <b>{{ row.name }}</b><ElTag size="small" :type="DIR_TAG[row.dir as ChangeRow['dir']]" style="margin-left:6px">{{ row.dir }}</ElTag>
        <ElTag v-if="row.pair" size="small" type="info" effect="plain" style="margin-left:6px">一张变更单，{{ row.items.length }} 项同时生效</ElTag>
        <div v-for="it in row.items" :key="it.key" class="mt8"><span v-if="row.pair" class="small muted">{{ it.name }}　</span><span class="code">{{ it.from }}</span> <ElIcon style="vertical-align:-2px"><Right /></ElIcon> <span class="code" style="color:#2b5d9b;background:#eef4fb">{{ it.to }}</span></div>
      </template>
    </ElTableColumn>
    <ElTableColumn label="生效时间" width="110"><template #default="{ row }">{{ row.change.effectiveMode === 'ON_APPROVAL' ? '下一发布批次' : dateText(row.change.effectiveAt) }}</template></ElTableColumn>
    <ElTableColumn label="提前公告" width="150"><template #default="{ row }"><span v-if="row.notice" data-role="notice">全部下游<br><span class="small muted">提前 {{ row.change.announceDays }} 天，{{ row.noticeDate }} {{ row.noticeSent ? '已发出' : '发出' }}</span></span><template v-else><span class="muted">不提前公告，生效时通知</span><div v-if="row.change.announceOffReason" class="small muted">原因：{{ row.change.announceOffReason }}</div></template></template></ElTableColumn>
    <ElTableColumn label="提交 / 复核" width="150"><template #default="{ row }">{{ row.change.submitterName }} 提交<div class="small muted num">{{ timeText(row.change.submittedAt) }}</div>{{ row.change.reviewerName }} 复核<div class="small muted num">{{ timeText(row.change.reviewedAt) }}</div></template></ElTableColumn>
    <ElTableColumn label="状态" min-width="190">
      <template #default="{ row }">
        <ElTag size="small" type="warning">待生效</ElTag>
        <template v-if="row.change.status === 'CANCEL_REVIEW'">
          <ElTag size="small" type="danger" effect="plain" style="margin-left:6px">撤销待复核</ElTag>
          <div class="small mt8">{{ row.change.cancelApplicantName }} 申请撤销<span class="muted num">　{{ timeText(row.change.cancelAppliedAt) }}</span></div>
          <div class="small muted">撤销原因：{{ row.change.cancelReason }}</div>
        </template>
        <div v-else-if="rejectedCancelNote(row.change)" class="small muted mt8" data-role="revoke-note">{{ rejectedCancelNote(row.change) }}</div>
      </template>
    </ElTableColumn>
    <ElTableColumn label="操作" width="190" align="center">
      <template #default="{ row }">
        <span v-if="!canOp" class="small muted">只读</span>
        <template v-else-if="row.change.status !== 'CANCEL_REVIEW'">
          <ElButton v-if="row.change.canCancel" link type="danger" :disabled="busy === row.key" @click="$emit('revoke', row as ChangeRow)">生效前撤销</ElButton>
        </template>
        <template v-else-if="row.change.canReviewCancel">
          <ElButton link type="success" :disabled="busy === row.key" @click="$emit('approve-revoke', row as ChangeRow)">通过撤销</ElButton>
          <ElButton link type="danger" :disabled="busy === row.key" @click="$emit('reject-revoke', row as ChangeRow)">驳回撤销</ElButton>
        </template>
        <template v-else>
          <ElTooltip content="申请撤销的人不能复核自己的撤销申请，须由另一位有这项权限的人（安全审计员或超级管理员）复核" placement="top"><span><ElButton link type="primary" disabled>通过撤销</ElButton></span></ElTooltip>
        </template>
      </template>
    </ElTableColumn>
  </ElTable>
  <div class="small muted mt8" data-role="operator">当前操作人：<b style="color:#1f2d3d">{{ me }}</b>（{{ role }}）。到了生效时间，变更自动生效并移出这个列表；撤销申请还在待复核的，自动关闭并记入审计，不通知下游。防反推参数只有安全审计员和超级管理员能改：提交变更、复核、发起和复核生效前撤销都是这两个角色，“运营”只读。</div>
</template>

<style scoped src="./privacy-params.css"></style>
