<script setup lang="ts">
/* PG-O05 非钢材下游准入与申报核对。原型见 docs/prototype/admin/ns-downstream.html，页面规格见 docs/prd/07-page-specs.md。
 *
 * 五张指标卡、五个页签（准入审核、意向登记、申报核对、按大类统计、非钢材规模档）。
 * 能进这一页的有运营、超级管理员、主数据管理员、数据质量专员；后两个只能看（OQ-113）。
 * 按钮按登录态里的角色显示只是体验，真正拦的是后端。
 *
 * 准入申请整份取下来（最多 500 份）：指标卡、页签上的数、意向登记都从这一份里算，后端没有单独的统计接口。
 * 契约里现在没有的数据（经营非钢材的下游企业数、待映射积压、按大类统计、各档的申报企业数、运营手工登记意向）：
 * 位置照原型留着，写“—”或者把按钮灰掉，并说明等什么（文字集中在 ./ns-downstream/text.ts 的 WAITING）。 */
import { Bell, Files, Plus } from '@element-plus/icons-vue'
import { ElBadge, ElButton, ElIcon, ElTabPane, ElTabs } from 'element-plus'
import { computed, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import type { AdmissionListItem, ListingCheck } from '@/api/sdp-biz-api'
import AppLayout from '@/components/AppLayout.vue'
import StatCard from '@/components/StatCard.vue'
import { ROLE } from '@/config/roles'
import { useSessionStore } from '@/session/store'
import AdmissionTab from './ns-downstream/AdmissionTab.vue'
import BandTab from './ns-downstream/BandTab.vue'
import CheckTab from './ns-downstream/CheckTab.vue'
import { loadAdmissions, loadChecks, loadRegionNames, type RegionNames } from './ns-downstream/data'
import IntentTab from './ns-downstream/IntentTab.vue'
import StatTab from './ns-downstream/StatTab.vue'
import { NO_DATA, WAITING, intentWaiting } from './ns-downstream/text'

const TABS = ['app', 'intent', 'mis', 'stat', 'band'] as const
type TabName = (typeof TABS)[number]

const route = useRoute()
const router = useRouter()
const session = useSessionStore()
const canOperate = computed(() => session.hasAnyRole([ROLE.OP_OPERATOR, ROLE.OP_SUPER]))

/** 别的页面可以带 ?tab= 直接到某个页签；不认识的回到第一个 */
const initialTab = (): TabName => TABS.find((t) => t === route.query.tab) ?? 'app'
const tab = ref<TabName>(initialTab())

// ---------------------------------------------------------------- 准入申请（准入审核、意向登记、两张指标卡都用）

const admissions = ref<AdmissionListItem[]>([])
const admissionsLoading = ref(false)
const admissionsFailed = ref(false)
const admissionsTruncated = ref(false)
/** 取到过：没取到时指标卡写“—” */
const admissionsReady = ref(false)
let admissionSeq = 0

async function reloadAdmissions(): Promise<void> {
  const mine = ++admissionSeq
  admissionsLoading.value = true
  try {
    const loaded = await loadAdmissions()
    if (mine !== admissionSeq) return
    admissions.value = loaded.items
    admissionsTruncated.value = loaded.truncated
    admissionsFailed.value = false
    admissionsReady.value = true
  } catch {
    if (mine !== admissionSeq) return
    admissions.value = []
    admissionsTruncated.value = false
    admissionsFailed.value = true
    admissionsReady.value = false
  } finally {
    if (mine === admissionSeq) admissionsLoading.value = false
  }
}

const pending = computed(() => admissions.value.filter((a) => a.status === 'PENDING').length)
const intents = computed(() => admissions.value.filter((a) => a.status === 'INTENT'))
const intentWaitingCount = computed(() => intents.value.filter(intentWaiting).length)

// ---------------------------------------------------------------- 申报核对

const checks = ref<ListingCheck[]>([])
const checksLoading = ref(false)
const checksFailed = ref(false)
const checksReady = ref(false)
let checkSeq = 0

async function reloadChecks(): Promise<void> {
  const mine = ++checkSeq
  checksLoading.value = true
  try {
    const loaded = await loadChecks()
    if (mine !== checkSeq) return
    checks.value = loaded.items
    checksFailed.value = false
    checksReady.value = true
  } catch {
    if (mine !== checkSeq) return
    checks.value = []
    checksFailed.value = true
    checksReady.value = false
  } finally {
    if (mine === checkSeq) checksLoading.value = false
  }
}

const followUp = computed(() => checks.value.filter((c) => c.status === 'FOLLOW_UP').length)
const reminded = computed(() => checks.value.filter((c) => c.status === 'REMINDED').length)

// ---------------------------------------------------------------- 所在地

const regions = ref<RegionNames>(new Map())

/** 指标卡的数：没取到时给空串，卡片上显示“—” */
const num = (ready: boolean, n: number): number | '' => (ready ? n : '')
const text = (ready: boolean, n: number): string => (ready ? String(n) : NO_DATA)

onMounted(() => {
  void reloadAdmissions()
  void reloadChecks()
  void loadRegionNames().then((names) => (regions.value = names))
})
</script>

<template>
  <AppLayout desc="下游准入已扩大到非钢材品类的经销商。这里审核它们的准入，登记暂时不能接入的意向，跟进经营大类申报与上传数据不符的企业，按大类看申报、在传和待映射的情况，并配置非钢材的规模档。">
    <template #actions>
      <ElButton @click="router.push('/admin/master-category')"><ElIcon><Files /></ElIcon>品类受理范围</ElButton>
      <ElButton type="primary" disabled :title="WAITING.addIntent"><ElIcon><Plus /></ElIcon>登记意向</ElButton>
    </template>

    <div class="grid c5" data-role="stats">
      <StatCard label="经营非钢材的下游企业" value="" unit="家" icon="Box" :tip="WAITING.nsEnterprises"><span>只经营非钢材 <b>{{ NO_DATA }}</b></span><span>两类都经营 <b>{{ NO_DATA }}</b></span></StatCard>
      <StatCard label="待审核的准入申请" :value="num(admissionsReady, pending)" unit="家" icon="Stamp" :tip="admissionsTruncated ? '申请太多，只按最近的一部分算' : undefined">
        <span>全部申请 <b>{{ text(admissionsReady, admissions.length) }}</b> 份</span>
      </StatCard>
      <StatCard label="登记意向" :value="num(admissionsReady, intentWaitingCount)" unit="家" :icon="Bell" tip="经营大类全部不在受理范围内，暂不接入。受理范围扩大后通知（推断，待确认 N-82）">
        <span>已通知 <b>{{ text(admissionsReady, intents.length - intentWaitingCount) }}</b></span>
      </StatCard>
      <StatCard label="申报与上传不符" :value="num(checksReady, followUp + reminded)" unit="家" icon="Warning" tip="连续若干个月上传了没有申报的大类，或申报的大类没有任何数据。只在平台内部使用，不向厂家展示">
        <span>待跟进 <b>{{ text(checksReady, followUp) }}</b></span><span>已提醒 <b>{{ text(checksReady, reminded) }}</b></span>
      </StatCard>
      <StatCard label="非钢材待映射积压" value="" unit="万行" icon="Files" :tip="WAITING.backlog"><span>等数据接入以后才有</span></StatCard>
    </div>

    <div class="card">
      <ElTabs v-model="tab">
        <ElTabPane name="app">
          <template #label>准入审核<ElBadge v-if="pending" :value="pending" style="margin-left:6px" /></template>
          <AdmissionTab :rows="admissions" :loading="admissionsLoading" :failed="admissionsFailed" :truncated="admissionsTruncated" :regions="regions" :can-operate="canOperate" @changed="reloadAdmissions" @retry="reloadAdmissions" />
        </ElTabPane>
        <ElTabPane name="intent" label="意向登记">
          <IntentTab :rows="intents" :loading="admissionsLoading" :failed="admissionsFailed" :regions="regions" :can-operate="canOperate" @changed="reloadAdmissions" @retry="reloadAdmissions" />
        </ElTabPane>
        <ElTabPane name="mis">
          <template #label>申报核对<ElBadge v-if="followUp" :value="followUp" style="margin-left:6px" /></template>
          <CheckTab :rows="checks" :loading="checksLoading" :failed="checksFailed" :can-operate="canOperate" @changed="reloadChecks" @retry="reloadChecks" />
        </ElTabPane>
        <ElTabPane name="stat" label="按大类统计" lazy>
          <StatTab />
        </ElTabPane>
        <ElTabPane name="band" label="非钢材规模档" lazy>
          <BandTab :can-operate="canOperate" />
        </ElTabPane>
      </ElTabs>
    </div>
  </AppLayout>
</template>

<style scoped src="./ns-downstream/ns-downstream.css"></style>
