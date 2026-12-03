<script setup lang="ts">
/* “申报核对”页签：核对口径的说明（带两个阈值）、申报与上传不符的企业，照原型。
 * 核对结果由页面取好了传进来；两个阈值是平台参数（“其他参数”一组），这里自己取。
 * 阈值静默地取：取不到时说明里写“—”、不给“调整核对参数”，不影响下面的列表。
 * 和原型不一样的地方：
 * - 原型写“调整须另一人复核”，后端现在把这两个参数登记成不须复核的（提交以后直接待生效）。要不要复核是业务上的事，
 *   没有定以前取保守的做法：接口说不须复核时“调整核对参数”灰着、说明原因；接口说须复核时照原型提交复核；
 * - 原型两个阈值在一个弹窗里一起提交、一条待复核；后端一个参数一条变更，所以在途的变更按参数各写一句；
 * - “不符的地方”原型是一句写好的话（带品名），接口给的是标记和各大类的情况，这里拼成一句，没有品名；
 * - 申报的大类原型把非钢材的标成绿色，接口没有给一个大类是不是非钢材，这里不分颜色，只把连续没有数据的标红。 */
import { ElButton, ElTable, ElTableColumn, ElTag, vLoading } from 'element-plus'
import { computed, onMounted, ref } from 'vue'
import { listParams, type ListingCheck, type ParamItem } from '@/api/sdp-biz-api'
import { openEditCheck, openExplain, openRemind } from './ops'
import PendingChange from './PendingChange.vue'
import { CHECK_MONTHS_CODE, CHECK_SHARE_CODE, CHECK_STATUS_TEXT, NO_DATA, PLATFORM_PARAM, WAITING, checkOpen, checkTag, mismatchText, remindText } from './text'

const props = defineProps<{
  rows: ListingCheck[]
  loading: boolean
  failed: boolean
  canOperate: boolean
}>()

const emit = defineEmits<{ changed: []; retry: [] }>()

const item = (row: unknown): ListingCheck => row as ListingCheck

const months = ref<ParamItem | null>(null)
const share = ref<ParamItem | null>(null)
let seq = 0

async function loadParams(): Promise<void> {
  const mine = ++seq
  try {
    const list = await listParams({ group: 'OTHER' }, { silent: true })
    if (mine !== seq) return
    months.value = list.items.find((i) => i.code === CHECK_MONTHS_CODE) ?? null
    share.value = list.items.find((i) => i.code === CHECK_SHARE_CODE) ?? null
  } catch {
    if (mine !== seq) return
    months.value = null
    share.value = null
  }
}

const monthsText = computed(() => months.value?.value ?? NO_DATA)
const shareText = computed(() => share.value?.value ?? NO_DATA)

/** “调整核对参数”现在为什么不能点；能点时是空串。两个参数没取到时入口不出现 */
const editBlocked = computed(() => {
  const m = months.value
  const s = share.value
  if (!m || !s) return ''
  if (!props.canOperate || !m.canSubmit || !s.canSubmit) return WAITING.readonly
  if (!m.reviewRequired || !s.reviewRequired) return '原型要求调整须另一人复核，后端现在把这两个参数登记成不须复核（提交即生效）。要不要复核等业务方确认，确认以前这里不能调整'
  if (m.inFlight || s.inFlight) return '已有在途的调整，处理完才能再提交'
  return ''
})

function edit(): void {
  if (months.value && share.value && !editBlocked.value) openEditCheck(months.value, share.value, () => void loadParams())
}

const changed = (): void => emit('changed')

onMounted(() => void loadParams())

defineExpose({ reload: loadParams })
</script>

<template>
  <div class="tip-box orange small mb12" style="line-height:1.8" data-role="check-rule">
    平台按企业逐月比对<b>申报的经营大类</b>和<b>上传数据的大类分布</b>（DQ-28）。连续 <b class="num">{{ monthsText }}</b> 个月上传了没有申报的大类（占比不低于 <b class="num">{{ shareText }}%</b>），或申报的大类连续 <b class="num">{{ monthsText }}</b> 个月没有任何数据的，列在这里。
    核对结果<b>只在平台内部使用</b>：不向厂家展示，不改变聚合，也不作为达标或有效带动户的依据。<b>平台不代企业修改申报</b>，只提醒企业自己更正。月数和占比是参数，没有数据支持。
    <template v-if="months && share">
      <span v-if="editBlocked" class="link-off" :title="editBlocked" data-role="edit-check">调整核对参数</span>
      <a v-else href="javascript:;" data-role="edit-check" @click="edit">调整核对参数</a>
    </template>
    <template v-for="p in [months, share]" :key="p?.code">
      <span v-if="p?.inFlight" style="color:#b26a00">　<PendingChange :flight="p.inFlight" :param-type="PLATFORM_PARAM" :what="p.code === CHECK_MONTHS_CODE ? '连续月数' : '占比下限'" :can-operate="canOperate" @changed="loadParams" /></span>
    </template>
  </div>
  <ElTable v-loading="loading" :data="rows" size="small" border :empty-text="loading ? ' ' : failed ? '核对结果没有取到' : '没有申报与上传不符的企业。核对任务在有上传数据以后启用，启用以前这里是空的'">
    <ElTableColumn label="企业" min-width="184">
      <template #default="{ row }"><div class="ent-name"><b>{{ item(row).enterpriseName }}</b><span>{{ item(row).cityName || '—' }}</span></div></template>
    </ElTableColumn>
    <ElTableColumn label="申报的经营大类" min-width="160">
      <template #default="{ row }"><span v-for="c in item(row).declared" :key="c.categoryCode" class="c-tag" :class="{ bad: c.noData }">{{ c.name }}</span></template>
    </ElTableColumn>
    <ElTableColumn :label="`近 ${months ? monthsText : '几'} 个月上传数据的大类分布`" min-width="196">
      <template #default="{ row }">
        <span v-for="u in item(row).distribution" :key="u.categoryCode" class="small" style="margin-right:10px"><span :style="{ color: u.declared ? '' : '#c0392b' }">{{ u.name }}</span> <b class="num">{{ u.sharePercent }}%</b></span>
      </template>
    </ElTableColumn>
    <ElTableColumn label="不符的地方" min-width="190">
      <template #default="{ row }"><span class="small">{{ mismatchText(item(row)) }}</span></template>
    </ElTableColumn>
    <ElTableColumn label="提醒" width="104">
      <template #default="{ row }"><span class="small num">{{ remindText(item(row)) }}</span></template>
    </ElTableColumn>
    <ElTableColumn label="状态" width="124">
      <template #default="{ row }"><ElTag size="small" :type="checkTag(item(row).status)" effect="plain">{{ CHECK_STATUS_TEXT[item(row).status] }}</ElTag><div v-if="item(row).note" class="small muted">{{ item(row).note }}</div></template>
    </ElTableColumn>
    <ElTableColumn label="操作" width="150">
      <template #default="{ row }">
        <template v-if="checkOpen(item(row).status) && canOperate">
          <ElButton link type="primary" @click="openRemind(item(row), changed)">提醒企业</ElButton><ElButton link type="info" @click="openExplain(item(row), changed)">记录说明</ElButton>
        </template>
        <span v-else class="muted">—</span>
      </template>
    </ElTableColumn>
  </ElTable>
  <div v-if="failed" class="small muted more-note">核对结果没有取到，请稍后重试。<ElButton link type="primary" @click="emit('retry')">重新加载</ElButton></div>
</template>

<style scoped src="./ns-downstream.css"></style>
