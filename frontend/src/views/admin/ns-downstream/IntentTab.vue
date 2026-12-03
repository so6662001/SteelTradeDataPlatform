<script setup lang="ts">
/* “意向登记”页签：登记了意向的企业、意向里出现最多的货物，照原型。
 * 意向就是准入申请里结论是“登记意向”的那些（状态 INTENT），由页面取好了传进来。
 * 和原型不一样的地方（都是因为接口）：
 * - “经营的货物（企业自己填的）”：接口只有企业申报的经营大类，没有自己填的货物名称，这里显示申报的大类；
 * - “来源”：后端只有“准入申请转入”这一条路（运营手工登记没有做），所以这一列都是它；企业是怎么来的写在下面一行小字里；
 * - “联系人”：接口只有姓名，没有手机号；
 * - “登记日期”是下“登记意向”结论的日期；
 * - “意向里出现最多的货物”原型的家数是示例，这里按列表里还在等的意向实际数出来。 */
import { ElButton, ElTable, ElTableColumn, ElTag, vLoading } from 'element-plus'
import { computed } from 'vue'
import type { AdmissionListItem } from '@/api/sdp-biz-api'
import { regionText, type RegionNames } from './data'
import { openNotifyBatch, openNotifyOne } from './ops'
import { ENTERPRISE_SOURCE_TEXT, WAITING, dateText, goodsRank, intentWaiting } from './text'

const props = defineProps<{
  rows: AdmissionListItem[]
  loading: boolean
  failed: boolean
  regions: RegionNames
  canOperate: boolean
}>()

const emit = defineEmits<{ changed: []; retry: [] }>()

const item = (row: unknown): AdmissionListItem => row as AdmissionListItem

const rank = computed(() => goodsRank(props.rows))
const changed = (): void => emit('changed')
</script>

<template>
  <div class="row between mb12">
    <span class="small muted">经营大类全部不在受理范围内的企业暂不接入，在这里登记。受理范围扩大后，从这里通知它们来接入。</span>
    <ElButton size="small" type="primary" plain :disabled="!canOperate" :title="canOperate ? '' : WAITING.readonly" @click="openNotifyBatch(rows, changed)">受理范围扩大后批量通知</ElButton>
  </div>
  <ElTable v-loading="loading" :data="rows" size="small" border :empty-text="loading ? ' ' : failed ? '意向没有取到' : '还没有登记意向的企业'">
    <ElTableColumn label="企业" min-width="220">
      <template #default="{ row }"><div class="ent-name"><b>{{ item(row).enterpriseName }}</b><span>{{ regionText(item(row).regionCode, regions) }}</span></div></template>
    </ElTableColumn>
    <ElTableColumn label="经营的货物（企业自己填的）" min-width="240">
      <template #default="{ row }"><span v-for="c in item(row).categories" :key="c.categoryCode" class="c-tag" :class="{ no: !c.accepted, ns: c.accepted && !c.steel }">{{ c.name }}</span></template>
    </ElTableColumn>
    <ElTableColumn label="来源" width="150">
      <template #default="{ row }">准入申请转入<div class="small muted">企业来源：{{ ENTERPRISE_SOURCE_TEXT[item(row).source] }}</div></template>
    </ElTableColumn>
    <ElTableColumn label="登记日期" width="110">
      <template #default="{ row }"><span class="num">{{ dateText(item(row).reviewedAt ?? item(row).submittedAt) }}</span></template>
    </ElTableColumn>
    <ElTableColumn label="联系人" width="150">
      <template #default="{ row }">{{ item(row).contactName || '—' }}</template>
    </ElTableColumn>
    <ElTableColumn label="状态" width="190">
      <template #default="{ row }">
        <ElTag size="small" :type="intentWaiting(item(row)) ? 'info' : 'success'" effect="plain">{{ intentWaiting(item(row)) ? '等待受理范围扩大' : '已通知' }}</ElTag>
        <div v-if="!intentWaiting(item(row))" class="small muted">{{ dateText(item(row).scopeNoticedAt) }} 通知可以接入，等企业重新提交</div>
      </template>
    </ElTableColumn>
    <ElTableColumn label="操作" width="130">
      <template #default="{ row }">
        <ElButton v-if="intentWaiting(item(row)) && canOperate" link type="primary" @click="openNotifyOne(item(row), changed)">通知可以接入</ElButton>
        <span v-else class="muted">—</span>
      </template>
    </ElTableColumn>
  </ElTable>
  <div v-if="failed" class="small muted more-note">意向没有取到，请稍后重试。<ElButton link type="primary" @click="emit('retry')">重新加载</ElButton></div>
  <div class="sub-h">意向里出现最多的货物<small>受理范围要不要扩大，可以参考这里；受理范围在“全品类主数据工作台”维护</small></div>
  <table class="plain-table" style="max-width:720px" data-role="goods-rank">
    <thead><tr><th>货物</th><th class="r" style="width:120px">登记意向的企业</th><th style="width:300px">现在的处理</th></tr></thead>
    <tbody>
      <tr v-for="g in rank" :key="g.code"><td>{{ g.name }}</td><td class="r num">{{ g.count }} 家</td><td class="small muted">{{ g.accepted ? '已在受理范围内，可以通知企业接入' : '不在受理范围内，不接收' }}</td></tr>
      <tr v-if="!rank.length"><td colspan="3" class="small muted">没有等待受理范围扩大的意向</td></tr>
    </tbody>
  </table>
</template>

<style scoped src="./ns-downstream.css"></style>
