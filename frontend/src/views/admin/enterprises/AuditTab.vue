<script setup lang="ts">
/* “待审核”页签：审核类型的切换、待审核列表、表下说明，照原型。
 * 四种审核里现在只有准入审核有接口（待审核的准入申请）；身份类型认定、画像审核、上架审核的切换照画，个数写“—”，
 * 选中时表是空的并说明等哪个任务。数据由页面取好传进来（标题区的按钮、指标卡、页签上的角标用的是同一份）。 */
import { ElButton, ElRadioButton, ElRadioGroup, ElTable, ElTableColumn, ElTag, vLoading } from 'element-plus'
import { computed, ref } from 'vue'
import type { AdmissionListItem } from '@/api/sdp-biz-api'
import { AUDIT_KINDS, NO_DATA, SOURCE_TEXT, WAITING, admissionSummary, sourceTag, timeText, waitHours, type AuditKind } from './text'

const props = defineProps<{
  /** 待审核的准入申请 */
  items: AdmissionListItem[]
  /** 是不是全部取完了；没取完时个数后面带“+” */
  complete: boolean
  loading: boolean
  failed: boolean
  /** 个数现在不知道（没取到，或者第一次还没回来）：写“—” */
  unknown: boolean
  canOperate: boolean
}>()

const emit = defineEmits<{ review: [row: AdmissionListItem]; reload: [] }>()

const kind = ref<AuditKind | ''>('')

/** 表格插槽里的行没有类型，这里认回来 */
const item = (row: unknown): AdmissionListItem => row as AdmissionListItem

const countText = computed(() => (props.unknown ? NO_DATA : `${props.items.length}${props.complete ? '' : '+'}`))
const countOf = (k: AuditKind): string => (k === '准入审核' ? countText.value : NO_DATA)

const rows = computed(() => (kind.value === '' || kind.value === '准入审核' ? props.items : []))
/** 选中的是还没有接口的那三种时，表里写的说明 */
const waiting = computed(() => (kind.value !== '' && kind.value !== '准入审核' ? WAITING.auditKinds[kind.value] : ''))
</script>

<template>
  <div>
    <div class="filter-bar">
      <ElRadioGroup v-model="kind">
        <ElRadioButton value="" :label="'全部（' + countText + '）'" />
        <ElRadioButton v-for="t in AUDIT_KINDS" :key="t" :value="t" :label="t + '（' + countOf(t) + '）'" />
      </ElRadioGroup>
    </div>
    <ElTable v-loading="loading" :data="rows" size="small" border :class="{ 'note-table': !!waiting }">
      <ElTableColumn label="审核类型" width="130"><template #default><ElTag size="small" type="primary">准入审核</ElTag></template></ElTableColumn>
      <ElTableColumn label="企业" min-width="190"><template #default="{ row }"><b>{{ row.enterpriseName }}</b></template></ElTableColumn>
      <ElTableColumn label="身份" width="80"><template #default>下游</template></ElTableColumn>
      <ElTableColumn label="申请内容" min-width="200"><template #default="{ row }">{{ admissionSummary(item(row)) }}</template></ElTableColumn>
      <ElTableColumn label="入驻来源" width="160">
        <template #default="{ row }"><ElTag size="small" :type="sourceTag(row.source)" effect="plain">{{ SOURCE_TEXT[item(row).source] }}</ElTag></template>
      </ElTableColumn>
      <ElTableColumn label="提交时间" width="140"><template #default="{ row }">{{ timeText(row.submittedAt) }}</template></ElTableColumn>
      <ElTableColumn label="等待时长" width="86">
        <template #default="{ row }"><span :style="{ color: waitHours(row.submittedAt) > 24 ? '#e5484d' : '' }">{{ waitHours(row.submittedAt) }} 小时</span></template>
      </ElTableColumn>
      <ElTableColumn label="操作" width="80" align="center">
        <template #default="{ row }"><ElButton type="primary" size="small" plain @click="emit('review', item(row))">{{ canOperate ? '审核' : '查看' }}</ElButton></template>
      </ElTableColumn>
      <template #empty>
        <template v-if="waiting">{{ waiting }}</template>
        <div v-else-if="loading" class="empty-block">&nbsp;</div>
        <div v-else-if="failed" class="empty-block">待审核的申请没有取到，请稍后重试。<ElButton link type="primary" @click="emit('reload')">重新加载</ElButton></div>
        <div v-else class="empty-block">当前没有待审核事项</div>
      </template>
    </ElTable>
    <div class="tbl-foot">
      <span>审核时限：准入与身份认定 1 个工作日，画像与上架 2 个工作日。审核结论与意见全部留痕，并通知企业；厂家带动、一级代理带动来源的企业，准入结果不单独通知邀请它的厂家或代理：对方确认带动关系前，厂家看到的邀请状态一律是“已发送”。<template v-if="!complete && !failed">待审核的申请很多，这里只列出最早取到的 {{ items.length }} 份，处理完再刷新。</template></span>
    </div>
  </div>
</template>

<style scoped src="./enterprises.css"></style>
