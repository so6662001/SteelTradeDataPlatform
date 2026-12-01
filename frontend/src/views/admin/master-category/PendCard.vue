<script setup lang="ts">
/* 草稿与待复核的变更（SM-25）：还没有生效的变更单，从新到旧。
 * 起草人可以继续编辑、放弃自己的草稿，撤回自己提交的；别人提交的由另一个人复核通过或驳回，提交人自己的“复核”按钮不可点并说明。
 * 已驳回、已撤回的由起草人退回草稿接着改（原型没有画这两种状态的按钮，照 SM-25 的转换做）。
 * 到生效日期由后端的定时任务生效，页面上没有“生效”的操作。 */
import { ElButton, ElMessage, ElMessageBox, ElTag, ElTooltip, vLoading } from 'element-plus'
import { onMounted, ref } from 'vue'
import {
  approveMasterChange,
  discardMasterChange,
  rejectMasterChange,
  reopenMasterChange,
  reviseMasterChange,
  withdrawMasterChange,
  type MasterChangeSummary,
} from '@/api/sdp-biz-api'
import { STATUS_NAMES, statusTagType } from './changes'
import { CHANGE_PAGE_SIZE, useMasterCategory } from './store'
import { timeText } from './text'

const store = useMasterCategory()

/** 正在处理哪一张（按钮转圈，不让连点） */
const busy = ref('')

const isDraft = (p: MasterChangeSummary): boolean => p.status === 'draft' || p.status === 'assessing'
const reopenable = (p: MasterChangeSummary): boolean => p.status === 'rejected' || p.status === 'withdrawn'

async function run(p: MasterChangeSummary, work: () => Promise<unknown>, done: string): Promise<void> {
  if (busy.value) return
  busy.value = p.changeId
  try {
    await work()
    ElMessage.success(done)
  } catch {
    /* 失败的原因由请求层统一提示；下面重新取一遍，单子可能已经被别人处理过 */
  } finally {
    busy.value = ''
    await store.loadChanges()
  }
}

async function confirmed(message: string, title: string, confirmButtonText: string): Promise<boolean> {
  try {
    await ElMessageBox.confirm(message, title, { confirmButtonText, cancelButtonText: '再想想', type: 'warning' })
    return true
  } catch {
    return false
  }
}

function resume(p: MasterChangeSummary): void {
  store.openEditor({ kind: 'change', changeId: p.changeId, view: false })
}

function view(p: MasterChangeSummary): void {
  store.openEditor({ kind: 'change', changeId: p.changeId, view: true })
}

/** 已驳回、已撤回的先退回草稿再打开 */
async function reopen(p: MasterChangeSummary): Promise<void> {
  if (busy.value) return
  busy.value = p.changeId
  try {
    await reopenMasterChange({ changeId: p.changeId })
  } catch {
    busy.value = ''
    await store.loadChanges()
    return
  }
  busy.value = ''
  void store.loadChanges()
  resume(p)
}

async function drop(p: MasterChangeSummary): Promise<void> {
  if (!(await confirmed('放弃后草稿不保留。', '放弃这份草稿？', '放弃草稿'))) return
  await run(
    p,
    async () => {
      /* 只有草稿能放弃：在影响评估的先返回修改，已驳回、已撤回的先退回草稿 */
      if (p.status === 'assessing') await reviseMasterChange({ changeId: p.changeId })
      else if (reopenable(p)) await reopenMasterChange({ changeId: p.changeId })
      await discardMasterChange({ changeId: p.changeId })
    },
    `已放弃草稿（${p.changeNo}）`,
  )
}

async function approve(p: MasterChangeSummary): Promise<void> {
  if (!(await confirmed(`${p.target}：${p.content}`, `复核通过 ${p.changeNo}？`, '复核通过'))) return
  await run(p, () => approveMasterChange({ changeId: p.changeId }, {}), `复核通过，将在 ${p.effectiveDate ?? ''} 生效并通过字典接口下发`)
}

async function reject(p: MasterChangeSummary): Promise<void> {
  let comment = ''
  try {
    const r = await ElMessageBox.prompt('驳回意见会告诉提交人，必填。', `驳回 ${p.changeNo}？`, {
      confirmButtonText: '驳回',
      cancelButtonText: '再想想',
      inputType: 'textarea',
      inputPlaceholder: '驳回意见',
      inputValidator: (v) => (v && v.trim() ? true : '请填写驳回意见'),
    })
    comment = r.value.trim()
  } catch {
    return
  }
  await run(p, () => rejectMasterChange({ changeId: p.changeId }, { comment }), `已驳回（${p.changeNo}）`)
}

async function recall(p: MasterChangeSummary): Promise<void> {
  if (!(await confirmed('撤回后变更单退回草稿，可以继续修改。', `撤回 ${p.changeNo}？`, '撤回'))) return
  await run(
    p,
    async () => {
      await withdrawMasterChange({ changeId: p.changeId })
      await reopenMasterChange({ changeId: p.changeId })
    },
    '已撤回，变更单退回草稿，可以继续修改',
  )
}

onMounted(() => void store.loadChanges())
</script>

<template>
  <div id="pend" class="card" data-block="pend">
    <div class="card-title"><span>草稿与待复核的变更<small>保存草稿 → 影响评估 → 提交 → 另一人复核 → 到生效日期生效；提交前可修改和放弃，复核前可撤回</small></span></div>
    <div v-if="store.changesState.value === 'failed'" class="empty-block" data-role="pend-failed">加载失败　<ElButton link type="primary" @click="store.loadChanges()">重试</ElButton></div>
    <div v-else-if="store.changesState.value === 'loading' && !store.changes.value.length" v-loading="true" class="empty-block">&nbsp;</div>
    <div v-else-if="!store.changes.value.length" class="empty-block">暂无待复核的变更</div>
    <div v-for="p in store.changesState.value === 'failed' ? [] : store.changes.value" :key="p.changeId" class="pend-item" :data-change="p.changeId">
      <ElTag size="small" :type="statusTagType(p.status)">{{ STATUS_NAMES[p.status] }}</ElTag>
      <div class="bd">
        <b>{{ p.target }}</b>　{{ p.content }}<span>{{ p.changeNo }} · {{ isDraft(p) ? '起草人' : '提交人' }} {{ p.submitterName }} · {{ timeText(p.submittedAt ?? p.createdAt) }}<template v-if="p.effectiveDate"> · 生效日期 {{ p.effectiveDate }}</template><template v-if="p.reviewerName"> · 复核人 {{ p.reviewerName }}</template><template v-if="!isDraft(p)"> · <a href="javascript:;" @click="view(p)">查看影响评估</a></template></span>
      </div>
      <template v-if="store.canEdit.value">
        <template v-if="isDraft(p) && p.mine">
          <ElButton size="small" type="primary" plain @click="resume(p)">继续编辑</ElButton>
          <ElButton size="small" :loading="busy === p.changeId" @click="drop(p)">放弃</ElButton>
        </template>
        <template v-else-if="reopenable(p) && p.mine">
          <ElButton size="small" type="primary" plain :loading="busy === p.changeId" @click="reopen(p)">继续编辑</ElButton>
          <ElButton size="small" @click="drop(p)">放弃</ElButton>
        </template>
        <template v-else-if="p.status === 'in_review'">
          <template v-if="!p.mine">
            <ElButton size="small" type="primary" plain :loading="busy === p.changeId" @click="approve(p)">复核通过</ElButton>
            <ElButton size="small" @click="reject(p)">驳回</ElButton>
          </template>
          <template v-else>
            <ElTooltip content="提交人不可复核本人提交的变更" placement="top"><span><ElButton size="small" disabled>复核</ElButton></span></ElTooltip>
            <ElButton size="small" :loading="busy === p.changeId" @click="recall(p)">撤回</ElButton>
          </template>
        </template>
      </template>
    </div>
    <div v-if="store.changesMore.value && store.changesState.value === 'ok'" class="small muted mt8" data-role="pend-more">每种状态只列出最近 {{ CHANGE_PAGE_SIZE }} 张，更早的没有列在这里。</div>
  </div>
</template>

<style scoped src="./master-category.css"></style>
