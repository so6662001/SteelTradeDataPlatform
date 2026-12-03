<script setup lang="ts">
/* 一条在途的变更（待复核、待生效或撤销待复核）：规模档的调整、申报核对阈值的调整都用它。
 * 原型上是一句话加“撤回”；复核原型只有一个演示用的链接（“原型：模拟赵启明复核通过”），这里接上真的：
 * 别人提交的可以复核通过或驳回，自己提交的可以撤回，已经复核通过、还没到生效时间的可以撤销。
 * 须复核的变更撤销只是申请：进入“撤销待复核”，申请人以外的另一人复核通过才算撤销，驳回就回到待生效；
 * 复核以前仍按原定时间生效，这句话写在页面上，免得申请的人以为已经撤掉了。不须复核的变更一个人就能撤销。
 * 能做什么按接口给的 canApprove、canWithdraw、canCancel、canReviewCancel 显示（再加上当前角色能不能操作这一页），真正拦的是后端。 */
import { ElMessage } from 'element-plus'
import { computed, ref, watch } from 'vue'
import { getParamChange, withdrawParamChange, type ParamChangeDetail, type ParamInFlight } from '@/api/sdp-biz-api'
import { openApproveCancel, openApproveChange, openCancelChange, openRejectCancel, openRejectChange } from './ops'
import { BAND_TYPE, CHANGE_STATUS_TEXT, bandsLine, dateText } from './text'

const props = defineProps<{
  flight: ParamInFlight
  /** 这条变更是哪一类的：规模档的写成各档，参数的写接口给的写法 */
  paramType: string
  /** 变更的是什么，写在最前面（例如“连续月数”）；规模档不用写 */
  what?: string
  canOperate: boolean
}>()

const emit = defineEmits<{ changed: [] }>()

const detail = ref<ParamChangeDetail | null>(null)
const busy = ref(false)
let seq = 0

async function load(): Promise<void> {
  const mine = ++seq
  detail.value = null
  try {
    const d = await getParamChange({ changeId: props.flight.changeId }, { silent: true })
    if (mine === seq) detail.value = d
  } catch {
    /* 取不到详情时只显示在途的内容，不给操作 */
  }
}

watch(() => [props.flight.changeId, props.flight.status], () => void load(), { immediate: true })

const change = computed(() => detail.value?.change ?? null)
const after = computed(() => (props.paramType === BAND_TYPE ? bandsLine(props.flight.afterValue, props.flight.afterLabel) : props.flight.afterLabel))
const who = computed(() => {
  const c = change.value
  if (!c) return ''
  return c.reviewerName ? `提交人 ${c.submitterName}，复核人 ${c.reviewerName}` : `提交人 ${c.submitterName}`
})
/* 撤销申请的去向。详情取不到时不知道是谁申请的，“复核以前仍按原定时间生效”照样要写 */
const cancelNote = computed(() => {
  const c = change.value
  if (props.flight.status === 'CANCEL_REVIEW') return `${c?.cancelApplicantName ? `${c.cancelApplicantName} ` : ''}已申请撤销，等另一人复核；复核以前仍按原定时间生效。`
  if (c?.status === 'PENDING_EFFECTIVE' && c.cancelStatus === 'REJECTED') return `撤销申请已被${c.cancelReviewerName ? ` ${c.cancelReviewerName} ` : ''}驳回，仍按原定时间生效。`
  return ''
})
/* 整句拼成一段文字再放进页面：分成几段的话，“生效”和后面的括号之间字距会和原型差一点 */
const line = computed(() => {
  const f = props.flight
  const eff = f.effectiveAt ? `，${dateText(f.effectiveAt)} 生效` : ''
  return `${CHANGE_STATUS_TEXT[f.status]}的调整：${props.what ? `${props.what} ` : ''}${after.value}${eff}${who.value ? `（${who.value}）` : ''}。${cancelNote.value}`
})

async function withdraw(): Promise<void> {
  if (busy.value) return
  busy.value = true
  try {
    await withdrawParamChange({ changeId: props.flight.changeId })
    ElMessage.success(props.paramType === BAND_TYPE ? '已撤回档位调整' : '已撤回参数调整')
    emit('changed')
  } catch {
    /* 失败的提示由请求层统一给出 */
  } finally {
    busy.value = false
  }
}

const done = (): void => emit('changed')
</script>

<template>
  <span data-role="pending-change">
    {{ line }}
    <template v-if="change && canOperate">
      <template v-if="change.canApprove"><a href="javascript:;" @click="openApproveChange(change, detail?.afterValue, done)">复核通过</a>　<a href="javascript:;" @click="openRejectChange(change, detail?.afterValue, done)">驳回</a></template>
      <a v-if="change.canWithdraw" href="javascript:;" @click="withdraw">撤回</a>
      <a v-if="change.canCancel" href="javascript:;" @click="openCancelChange(change, detail?.afterValue, done)">{{ change.reviewRequired ? '申请撤销' : '生效前撤销' }}</a>
      <template v-if="change.canReviewCancel"><a href="javascript:;" @click="openApproveCancel(change, detail?.afterValue, done)">复核通过撤销</a>　<a href="javascript:;" @click="openRejectCancel(change, detail?.afterValue, done)">驳回撤销</a></template>
    </template>
  </span>
</template>
