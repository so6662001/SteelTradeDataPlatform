<script setup lang="ts">
/* PG-O02 企业管理（基础部分）。原型见 docs/prototype/admin/enterprises.html，页面规格见 docs/prd/07-page-specs.md。
 *
 * 四个页签：下游企业、上游企业、待审核、无库存经营。无库存经营的核实与复核由 T-M6-20 做，这里只有页签和一段说明。
 * 能进这一页的只有运营和超级管理员（PRD 01 第 3.4 节“企业管理、名录管理”一行，两个角色都能操作，没有只读的角色）；
 * 按钮按登录态里的角色显示，这只是体验，真正拦的是后端。
 * 平台人员默认看不到下游企业上传的明细：这一页不取、不显示任何销量、库存、价格。
 *
 * 契约里现在没有的数据（五张指标卡的汇总数、上架方式、画像、质量评级、应用与密钥、订阅情况、身份类型认定和画像、上架的审核等）：
 * 区块照原型画出来，数据位写“—”，并在页面上说明等哪个任务（文字集中在 ./enterprises/text.ts 的 WAITING）。 */
import { Download, Stamp } from '@element-plus/icons-vue'
import { ElBadge, ElButton, ElIcon, ElTabPane, ElTabs } from 'element-plus'
import { computed, onMounted, ref } from 'vue'
import { useRoute } from 'vue-router'
import { listAdminAdmissions, type AdmissionListItem, type BuyerListItem, type EnterpriseListItem } from '@/api/sdp-biz-api'
import AppLayout from '@/components/AppLayout.vue'
import StatCard from '@/components/StatCard.vue'
import { ROLE } from '@/config/roles'
import { useSessionStore } from '@/session/store'
import AdmissionDialog from './enterprises/AdmissionDialog.vue'
import AuditTab from './enterprises/AuditTab.vue'
import BuyerDialog from './enterprises/BuyerDialog.vue'
import DownstreamTab from './enterprises/DownstreamTab.vue'
import EnterpriseDrawer from './enterprises/EnterpriseDrawer.vue'
import { NO_DATA, WAITING } from './enterprises/text'
import UpstreamTab from './enterprises/UpstreamTab.vue'

type TabName = 'dn' | 'up' | 'audit' | 'ns'
const TABS: TabName[] = ['dn', 'up', 'audit', 'ns']

/* 待审核的准入申请一次取 100 份，最多取这么多次；再多就只显示“取到的个数 +” */
const ADMISSION_PAGE = 100
const ADMISSION_MAX_PAGES = 5

const session = useSessionStore()
const canOperate = computed(() => session.hasAnyRole([ROLE.OP_OPERATOR, ROLE.OP_SUPER]))

/* 和原型一样，地址里带 ?tab=ns 这样的参数时直接打开那个页签 */
const route = useRoute()
const fromQuery = String(route.query.tab ?? '')
const tab = ref<TabName>(TABS.includes(fromQuery as TabName) ? (fromQuery as TabName) : 'dn')

// ---------------------------------------------------------------- 待审核的准入申请

const admissions = ref<AdmissionListItem[]>([])
const admissionsComplete = ref(true)
const admissionsLoading = ref(false)
const admissionsFailed = ref(false)
/** 取到过一次没有；第一次还没回来以前个数写“—”，不写 0 */
const admissionsLoaded = ref(false)
let admissionSeq = 0

async function loadAdmissions(): Promise<void> {
  const mine = ++admissionSeq
  admissionsLoading.value = true
  admissionsFailed.value = false
  try {
    const all: AdmissionListItem[] = []
    let cursor: string | undefined
    let pages = 0
    do {
      const page = await listAdminAdmissions({ status: 'PENDING', cursor, pageSize: ADMISSION_PAGE })
      if (mine !== admissionSeq) return
      all.push(...page.items)
      cursor = page.nextCursor
      pages++
    } while (cursor && pages < ADMISSION_MAX_PAGES)
    admissions.value = all
    admissionsComplete.value = !cursor
    admissionsLoaded.value = true
  } catch {
    if (mine !== admissionSeq) return
    admissions.value = []
    admissionsComplete.value = true
    admissionsFailed.value = true
    admissionsLoaded.value = false
  } finally {
    if (mine === admissionSeq) admissionsLoading.value = false
  }
}

const admissionsUnknown = computed(() => admissionsFailed.value || !admissionsLoaded.value)
const auditCountText = computed(() => (admissionsUnknown.value ? NO_DATA : `${admissions.value.length}${admissionsComplete.value ? '' : '+'}`))
/** 指标卡上的数：取全了才写数，没取全或没取到写“—” */
const auditCardValue = computed<number | ''>(() => (admissionsUnknown.value || !admissionsComplete.value ? '' : admissions.value.length))

onMounted(() => void loadAdmissions())

// ---------------------------------------------------------------- 抽屉和弹窗

const downstream = ref<InstanceType<typeof DownstreamTab> | null>(null)
const upstream = ref<InstanceType<typeof UpstreamTab> | null>(null)

const drawerOpen = ref(false)
const currentEnterprise = ref<{ enterpriseId: string; name: string } | null>(null)

function openEnterprise(row: EnterpriseListItem): void {
  currentEnterprise.value = { enterpriseId: row.enterpriseId, name: row.name }
  drawerOpen.value = true
}

const buyerOpen = ref(false)
const currentBuyer = ref<{ buyerId: string; name: string } | null>(null)

function openBuyer(row: BuyerListItem): void {
  currentBuyer.value = { buyerId: row.buyerId, name: row.name }
  buyerOpen.value = true
}

/** 状态或者关联关系变了：两个列表都可能跟着变（板块状态、关联集团、归并的企业数） */
function onChanged(): void {
  void downstream.value?.reload()
  void upstream.value?.reload()
}

const admissionOpen = ref(false)
const currentAdmission = ref<AdmissionListItem | null>(null)

function openAdmission(row: AdmissionListItem): void {
  currentAdmission.value = row
  admissionOpen.value = true
}

/** 审核完：这一份不再是待审核；通过的企业进了板块，下游企业的列表里会多出它 */
function onReviewed(): void {
  void loadAdmissions()
  void downstream.value?.reload()
}
</script>

<template>
  <AppLayout desc="上游、下游企业的板块准入审核、身份类型认定、画像与上架审核、接入管理、关联企业维护与状态管理。平台人员默认不可查看下游企业上传明细。">
    <template #actions>
      <ElButton disabled :title="WAITING.export"><ElIcon><Download /></ElIcon>导出企业清单</ElButton>
      <ElButton type="primary" @click="tab = 'audit'"><ElIcon><Stamp /></ElIcon>待审核（{{ auditCountText }}）</ElButton>
    </template>

    <div class="grid c5">
      <StatCard label="下游入驻企业" value="" unit="家" icon="OfficeBuilding" tip="入驻来源的分布（厂家带动、一级代理带动、平台运营邀请、自主注册）和这张卡上的数现在没有接口">
        <span>已上架 <b>{{ NO_DATA }}</b></span><span>厂家带动 <b>{{ NO_DATA }}</b></span>
      </StatCard>
      <div class="stat">
        <div class="label">上架方式分布</div>
        <div class="value num" style="font-size:18px;line-height:1.7">实名 {{ NO_DATA }}<span class="unit">家</span></div>
        <div class="foot"><span>匿名带编号 <b>{{ NO_DATA }}</b></span><span>指定厂家可见 <b>{{ NO_DATA }}</b></span><span>不上架 <b>{{ NO_DATA }}</b></span></div>
      </div>
      <StatCard label="板块状态：暂停 / 退出" value="" unit="家暂停" icon="SwitchButton">
        <span>退出流程中 <b>{{ NO_DATA }}</b></span><span>本月已退出 <b>{{ NO_DATA }}</b></span>
      </StatCard>
      <StatCard label="上游购买主体" value="" unit="家" icon="Coin" tip="同一集团的关联企业归并为一个购买主体，共用一个数据池校验口径">
        <span>付费 <b>{{ NO_DATA }}</b></span><span>涉及法人 <b>{{ NO_DATA }}</b></span>
      </StatCard>
      <StatCard label="待审核" :value="auditCardValue" unit="项" icon="Stamp">
        <span>准入 <b>{{ auditCountText }}</b></span><span>身份 <b>{{ NO_DATA }}</b></span><span>画像 <b>{{ NO_DATA }}</b></span><span>上架 <b>{{ NO_DATA }}</b></span>
      </StatCard>
    </div>
    <div class="small muted stat-note">{{ WAITING.stats }}{{ WAITING.export }}。</div>

    <div class="card">
      <ElTabs v-model="tab">
        <ElTabPane name="dn" label="下游企业">
          <DownstreamTab ref="downstream" :can-operate="canOperate" @open="openEnterprise" />
        </ElTabPane>

        <ElTabPane name="up" label="上游企业" lazy>
          <UpstreamTab ref="upstream" @open="openBuyer" />
        </ElTabPane>

        <ElTabPane name="audit">
          <template #label>待审核 <ElBadge :value="auditCountText" type="danger" :hidden="!admissions.length" style="vertical-align:1px" /></template>
          <AuditTab :items="admissions" :complete="admissionsComplete" :loading="admissionsLoading" :failed="admissionsFailed" :unknown="admissionsUnknown" :can-operate="canOperate" @review="openAdmission" @reload="loadAdmissions" />
        </ElTabPane>

        <ElTabPane name="ns" label="无库存经营">
          <div class="tip-box blue small" style="margin-top:0">{{ WAITING.noStock }}</div>
        </ElTabPane>
      </ElTabs>
    </div>

    <EnterpriseDrawer v-model="drawerOpen" :enterprise="currentEnterprise" :can-operate="canOperate" @changed="onChanged" />
    <BuyerDialog v-model="buyerOpen" :buyer="currentBuyer" :can-operate="canOperate" @changed="onChanged" />
    <AdmissionDialog v-model="admissionOpen" :application="currentAdmission" :can-operate="canOperate" @reviewed="onReviewed" />
  </AppLayout>
</template>

<style scoped>
/* 指标卡下面那一行说明（原型没有）：说明哪些数现在没有接口 */
.stat-note { margin: -4px 0 12px; line-height: 1.7; }
</style>
