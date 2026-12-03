<script setup lang="ts">
/* “准入审核”页签：准入口径的说明、申请列表，照原型。列表的行由页面取好了传进来（指标卡和别的页签也用同一份）。
 * 和原型不一样的地方：
 * - “申请”一列原型是一个示例编号（NA-日期-序号），接口只有申请标识，这里显示标识；
 * - 规模档接口给的是档位编码：钢材的按契约 ListingSteelScaleBand 的五档写成文字，对不上的和非钢材的原样显示编码；
 * - 操作：待审核的是“审核”（只读角色是“查看”）；不在待审核的原型是“重新审核”，后端不能对它们再下结论，这里是“查看”；
 *   暂缓的多一个“放回待审核”（后端的 reopen，原型没有画）。 */
import { ElButton, ElTable, ElTableColumn, ElTag, ElTooltip, vLoading } from 'element-plus'
import { ref } from 'vue'
import { getAdminAdmission, type AdmissionListItem } from '@/api/sdp-biz-api'
import { MAX_PAGES, PAGE_SIZE, regionText, type RegionNames } from './data'
import { openReopen, openReview } from './ops'
import { STATUS_TEXT, acceptanceText, categoryTip, kindText, scaleLines, statusNote, statusTag, timeText } from './text'

const props = defineProps<{
  rows: AdmissionListItem[]
  loading: boolean
  failed: boolean
  truncated: boolean
  regions: RegionNames
  canOperate: boolean
}>()

const emit = defineEmits<{ changed: []; retry: [] }>()

/** 表格插槽里的行没有类型，这里认回来 */
const item = (row: unknown): AdmissionListItem => row as AdmissionListItem

/** 正在取详情的那一份申请 */
const opening = ref('')

/** 审核和查看都先取详情：能下哪些结论、现在的企业认证状态只有详情里有 */
async function open(a: AdmissionListItem): Promise<void> {
  if (opening.value) return
  opening.value = a.applicationId
  try {
    const detail = await getAdminAdmission({ applicationId: a.applicationId })
    openReview(detail, props.canOperate, () => emit('changed'))
  } catch {
    /* 失败的提示由请求层统一给出 */
  } finally {
    opening.value = ''
  }
}
</script>

<template>
  <div class="tip-box blue small mb12" style="line-height:1.8">
    <b>准入口径（AUTH-14）：</b>下游是经营平台受理品类的贸易、经销企业，钢材和非钢材都可以，只经营非钢材的经销商也可以接入。以下三点是推断，<b>待业务方确认（N-82）</b>：
    <ol class="rule-list">
      <li>准入条件与经营钢材的经销企业相同：通过货袋子企业认证并签署《数据授权协议》，不另加材料。</li>
      <li>申报的经营大类至少有一个在受理范围内。全部不在受理范围内的暂不接入，登记意向，受理范围扩大后通知。</li>
      <li>加工企业、终端用户能不能以下游身份接入，业务方没有说，这里先不通过，标为“暂缓”。</li>
    </ol>
  </div>
  <ElTable v-loading="loading" :data="rows" size="small" border :empty-text="loading ? ' ' : failed ? '准入申请没有取到' : '还没有准入申请'">
    <ElTableColumn label="申请" width="138">
      <template #default="{ row }"><span class="num">{{ item(row).applicationId }}</span><div class="small muted num">{{ timeText(item(row).submittedAt) }}</div></template>
    </ElTableColumn>
    <ElTableColumn label="企业" min-width="190">
      <template #default="{ row }"><div class="ent-name"><b>{{ item(row).enterpriseName }}</b><span>{{ regionText(item(row).regionCode, regions) }} · {{ kindText(item(row)) }}</span></div></template>
    </ElTableColumn>
    <ElTableColumn label="申报的经营大类" min-width="200">
      <template #default="{ row }">
        <ElTooltip v-for="c in item(row).categories" :key="c.categoryCode" placement="top" :content="categoryTip(c)"><span class="c-tag" :class="{ ns: c.accepted && !c.steel, no: !c.accepted, main: c.main }">{{ c.name }}</span></ElTooltip>
        <div class="small muted">{{ acceptanceText(item(row).categories) }}</div>
      </template>
    </ElTableColumn>
    <ElTableColumn label="规模档" width="136">
      <template #default="{ row }"><span class="small"><template v-for="(line, i) in scaleLines(item(row))" :key="line"><br v-if="i > 0">{{ line }}</template></span></template>
    </ElTableColumn>
    <ElTableColumn label="企业认证" width="82" align="center">
      <template #default="{ row }"><ElTag size="small" :type="item(row).certifiedAtSubmit ? 'success' : 'danger'" effect="plain">{{ item(row).certifiedAtSubmit ? '已通过' : '未通过' }}</ElTag></template>
    </ElTableColumn>
    <ElTableColumn label="授权协议" width="82" align="center">
      <template #default="{ row }"><ElTag size="small" :type="item(row).agreementConfirmed ? 'success' : 'warning'" effect="plain">{{ item(row).agreementConfirmed ? '已签署' : '未签署' }}</ElTag></template>
    </ElTableColumn>
    <ElTableColumn label="状态" width="150">
      <template #default="{ row }"><ElTag size="small" :type="statusTag(item(row).status)">{{ STATUS_TEXT[item(row).status] }}</ElTag><div v-if="statusNote(item(row))" class="small muted">{{ statusNote(item(row)) }}</div></template>
    </ElTableColumn>
    <ElTableColumn label="操作" width="88">
      <template #default="{ row }">
        <ElButton v-if="item(row).status === 'PENDING' && canOperate" link type="primary" :loading="opening === item(row).applicationId" @click="open(item(row))">审核</ElButton>
        <ElButton v-else link type="info" :loading="opening === item(row).applicationId" @click="open(item(row))">查看</ElButton>
        <ElButton v-if="item(row).status === 'DEFERRED' && canOperate" link type="primary" style="margin-left:0" @click="openReopen(item(row), () => emit('changed'))">放回待审核</ElButton>
      </template>
    </ElTableColumn>
  </ElTable>
  <div v-if="failed" class="small muted more-note">准入申请没有取到，请稍后重试。<ElButton link type="primary" @click="emit('retry')">重新加载</ElButton></div>
  <div v-else-if="truncated" class="small muted more-note">申请太多，这里只列出最近的 {{ MAX_PAGES * PAGE_SIZE }} 份；指标卡和页签上的数也只按这些算。</div>
</template>

<style scoped src="./ns-downstream.css"></style>
