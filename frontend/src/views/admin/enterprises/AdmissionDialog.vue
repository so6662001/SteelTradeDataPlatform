<script setup lang="ts">
/* 待审核页签里“准入审核”的弹窗，照原型：申请信息、准入核对项、审核意见、驳回和审核通过两个按钮。
 *
 * 后端的结论有四种（通过、退回补充、登记意向、暂缓）。原型这个弹窗只有“审核通过”“驳回”：
 * - 审核通过：核对项全部勾上，而且后端说现在可以通过（allowedConclusions 里有 APPROVE），才能点；
 * - 驳回：SM-03 里没有“驳回”这个终态，对应的是“退回补充”，补充内容记“其他（写在说明里）”，审核意见就是说明，企业补充后可以重新提交；
 * - 只能登记意向或暂缓的申请（经营大类都不在受理范围内、企业类型没有纳入），这里说明原因，到“非钢材下游准入与申报核对”页去办。
 * 核对项是给审核人自己逐项核对用的，不传给后端；能不能通过最后由后端判断。 */
import { ElButton, ElCheckbox, ElCheckboxGroup, ElDescriptions, ElDescriptionsItem, ElDialog, ElForm, ElFormItem, ElInput, ElMessage, vLoading } from 'element-plus'
import { computed, reactive, ref, watch } from 'vue'
import { RouterLink } from 'vue-router'
import { getAdminAdmission, reviewAdminAdmission, type AdmissionDetail, type AdmissionListItem } from '@/api/sdp-biz-api'
import { BLOCKER_TEXT, CERTIFICATION_TEXT, SOURCE_TEXT, admissionSummary, timeText } from './text'

/** 契约 AdmissionReviewRequest.note 的上限 */
const MAX_NOTE = 500

const props = defineProps<{
  modelValue: boolean
  application: AdmissionListItem | null
  canOperate: boolean
}>()

const emit = defineEmits<{ 'update:modelValue': [open: boolean]; reviewed: [detail: AdmissionDetail] }>()

const open = computed({ get: () => props.modelValue, set: (v: boolean) => emit('update:modelValue', v) })

const detail = ref<AdmissionDetail | null>(null)
const loading = ref(false)
const failed = ref(false)
const saving = ref(false)
const rv = reactive({ checks: [] as string[], note: '' })
let seq = 0

async function load(): Promise<void> {
  const target = props.application
  if (!target) return
  const mine = ++seq
  loading.value = true
  failed.value = false
  try {
    const d = await getAdminAdmission({ applicationId: target.applicationId })
    if (mine === seq) detail.value = d
  } catch {
    if (mine === seq) failed.value = true
  } finally {
    if (mine === seq) loading.value = false
  }
}

watch(
  () => [props.modelValue, props.application?.applicationId] as const,
  ([now]) => {
    if (!now) return
    detail.value = null
    rv.checks = []
    rv.note = ''
    saving.value = false
    void load()
  },
)

const name = computed(() => detail.value?.enterpriseName ?? props.application?.enterpriseName ?? '')
/** 经厂家或一级代理带动来的 */
const referred = computed(() => detail.value?.source === 'MILL_REFERRAL' || detail.value?.source === 'AGENT_REFERRAL')

const checkItems = computed(() => {
  const d = detail.value
  if (!d) return []
  const items = [
    /* 原型写的是“经营范围含钢材销售”；只经营非钢材的经销商也能接入（AUTH-12），这一项对它们写成申报的大类 */
    { value: 'a', text: d.nonSteelOnly ? '企业主体认证有效，经营范围含所申报大类的销售' : '企业主体认证有效，经营范围含钢材销售' },
    { value: 'b', text: '已签署《数据授权协议》《板块服务协议》' },
    { value: 'c', text: '企业管理员已实名并完成二次验证绑定' },
    { value: 'd', text: '不在平台风险名单内' },
  ]
  if (referred.value) items.push({ value: 'e', text: `入驻来源已记录：${SOURCE_TEXT[d.source]}。带动关系不在准入时认定，由该企业的企业管理员自行确认` })
  return items
})

const pending = computed(() => detail.value?.status === 'PENDING')
const approvable = computed(() => !!detail.value && detail.value.allowedConclusions.includes('APPROVE'))
const returnable = computed(() => !!detail.value && detail.value.allowedConclusions.includes('RETURN'))
const canPass = computed(() => props.canOperate && approvable.value && rv.checks.length === checkItems.value.length)
const canReject = computed(() => props.canOperate && returnable.value && !!rv.note.trim())

/** 现在不能通过的时候，另外能下什么结论、到哪里办 */
const elsewhere = computed(() => {
  const allowed = detail.value?.allowedConclusions ?? []
  if (allowed.includes('REGISTER_INTENT')) return '这份申请只能登记意向（暂不接入）或驳回。登记意向在'
  if (allowed.includes('DEFER')) return '这份申请只能暂缓（等业务方确定是否纳入）或驳回。暂缓在'
  return ''
})

async function submit(pass: boolean): Promise<void> {
  const d = detail.value
  if (!d || saving.value || !(pass ? canPass.value : canReject.value)) return
  const note = rv.note.trim()
  if (note.length > MAX_NOTE) {
    ElMessage.warning(`审核意见最长 ${MAX_NOTE} 个字符`)
    return
  }
  saving.value = true
  try {
    const result = await reviewAdminAdmission(
      { applicationId: d.applicationId },
      pass ? { conclusion: 'APPROVE', ...(note ? { note } : {}) } : { conclusion: 'RETURN', supplementItems: ['OTHER'], note },
    )
    ElMessage.success(pass ? `准入审核已通过：${d.enterpriseName}` : `已驳回并通知企业：${d.enterpriseName}`)
    emit('reviewed', result)
    open.value = false
  } catch {
    /* 失败的提示由请求层统一给出，弹窗留着 */
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <ElDialog v-model="open" :title="application ? `准入审核 · ${name}` : ''" width="640px">
    <div v-loading="loading" class="admission-body">
      <div v-if="failed" class="empty-block">申请的详情没有取到，请稍后重试。<ElButton link type="primary" @click="load">重新加载</ElButton></div>
      <template v-else-if="detail">
        <ElDescriptions :column="2" border size="small">
          <ElDescriptionsItem label="企业">{{ detail.enterpriseName }}</ElDescriptionsItem>
          <ElDescriptionsItem label="板块身份">下游</ElDescriptionsItem>
          <ElDescriptionsItem label="提交时间">{{ timeText(detail.submittedAt) }}<template v-if="detail.submitCount > 1">（第 {{ detail.submitCount }} 次提交）</template></ElDescriptionsItem>
          <ElDescriptionsItem label="货袋子企业认证">{{ CERTIFICATION_TEXT[detail.certificationStatus] }}</ElDescriptionsItem>
          <ElDescriptionsItem label="申请内容" :span="2">{{ admissionSummary(detail) }}</ElDescriptionsItem>
        </ElDescriptions>

        <div class="sec-title"><span>准入核对项</span></div>
        <ElCheckboxGroup v-model="rv.checks" :disabled="!canOperate || !pending" style="display:grid;gap:2px">
          <ElCheckbox v-for="c in checkItems" :key="c.value" :value="c.value">{{ c.text }}</ElCheckbox>
        </ElCheckboxGroup>
        <div v-if="!pending" class="tip-box orange small mt8">这份申请已经不在待审核，不能再下结论。请关闭后刷新列表。</div>
        <div v-else-if="!approvable" class="tip-box orange small mt8">
          现在不能通过：{{ detail.approveBlockers.map((b) => BLOCKER_TEXT[b]).join('；') || '后端没有给出原因' }}。<template v-if="elsewhere">{{ elsewhere }}<RouterLink to="/admin/ns-downstream">非钢材下游准入与申报核对 ›</RouterLink> 里办。</template>
        </div>
        <div v-else-if="referred" class="tip-box small mt8">准入审核标准不因来源不同而放宽。平台运营不能代企业确认带动关系；企业管理员确认之前，邀请它的厂家看到的状态一律是“已发送”，不会得知它是否已入驻、是否通过准入。确认并接入后，考核期内 2 个周期达标才计为有效带动户。</div>

        <ElForm label-width="80px" class="mt16" @submit.prevent>
          <ElFormItem label="审核意见"><ElInput v-model="rv.note" type="textarea" :rows="2" :disabled="!canOperate || !pending" placeholder="通过可不填；驳回须填写原因，将通知企业" /></ElFormItem>
        </ElForm>
      </template>
    </div>
    <template #footer>
      <ElButton @click="open = false">取消</ElButton>
      <ElButton type="danger" plain :disabled="!canReject" :loading="saving" @click="submit(false)">驳回</ElButton>
      <ElButton type="primary" :disabled="!canPass" :loading="saving" @click="submit(true)">审核通过</ElButton>
    </template>
  </ElDialog>
</template>

<style scoped src="./enterprises.css"></style>
