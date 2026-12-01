<script setup lang="ts">
/* PG-O03 厂家资格审核。原型见 docs/prototype/admin/qualification-review.html，页面规格见 docs/prd/07-page-specs.md。
 *
 * 五张指标卡、四个页签（资格申请、到期复核与资格状态、按资格品类统计、材料清单配置）和最下面的操作记录。
 * 能进这一页的只有运营和超级管理员，两个角色都能操作，没有只读的角色；按钮按登录态里的角色显示只是体验，真正拦的是后端。
 * 初审和复核须由两人完成、撤销须另一人确认，都由后端按账号判断（3763）。
 * 原型右上角的“当前操作人”是给原型演示两人审核用的，不做：操作人就是登录的人。
 *
 * 契约里现在没有的数据（是否付费与在订名额、营业执照经营范围、驳回的主要原因、按购买主体归并的厂家数）：
 * 位置照原型留着，写“—”并说明等什么（文字集中在 ./qualification-review/text.ts 的 WAITING）。 */
import { OfficeBuilding, View } from '@element-plus/icons-vue'
import { ElAlert, ElBadge, ElButton, ElIcon, ElTabPane, ElTabs } from 'element-plus'
import { computed, onMounted, ref } from 'vue'
import { RouterLink, useRouter } from 'vue-router'
import { getAdminQualificationOverview, type QualificationApplicationListItem, type QualificationOverview } from '@/api/sdp-biz-api'
import AppLayout from '@/components/AppLayout.vue'
import StatCard from '@/components/StatCard.vue'
import { ROLE } from '@/config/roles'
import { useSessionStore } from '@/session/store'
import ChecklistTab from './qualification-review/ChecklistTab.vue'
import ExpiryTab from './qualification-review/ExpiryTab.vue'
import QueueTab from './qualification-review/QueueTab.vue'
import RecordsCard from './qualification-review/RecordsCard.vue'
import ReviewDialog from './qualification-review/ReviewDialog.vue'
import StatsTab from './qualification-review/StatsTab.vue'
import { NO_DATA, WAITING, oldestWaitText } from './qualification-review/text'

type TabName = 'queue' | 'exp' | 'stat' | 'cfg'

const router = useRouter()
const session = useSessionStore()
const canOperate = computed(() => session.hasAnyRole([ROLE.OP_OPERATOR, ROLE.OP_SUPER]))

const tab = ref<TabName>('queue')

// ---------------------------------------------------------------- 指标卡

const overview = ref<QualificationOverview | null>(null)
let overviewSeq = 0

/** 取不到时五张卡都写“—”，失败的提示由请求层统一给出 */
async function loadOverview(): Promise<void> {
  const mine = ++overviewSeq
  try {
    const data = await getAdminQualificationOverview()
    if (mine === overviewSeq) overview.value = data
  } catch {
    if (mine === overviewSeq) overview.value = null
  }
}

/** 指标卡的数：没取到时给空串，卡片上显示“—” */
const num = (pick: (o: QualificationOverview) => number): number | '' => (overview.value ? pick(overview.value) : '')
const text = (pick: (o: QualificationOverview) => number | string): string => (overview.value ? String(pick(overview.value)) : NO_DATA)

const pending = computed(() => (overview.value ? overview.value.pendingFirst + overview.value.pendingSecond : 0))

/** 通过率：通过 ÷（通过 + 驳回）；这些天里还没有有结论的申请时写“—” */
const passRate = computed<number | ''>(() => {
  const o = overview.value
  if (!o) return ''
  const done = o.recentPassed + o.recentRejected
  return done ? (o.recentPassed / done) * 100 : ''
})

const averageHours = computed(() => {
  const h = overview.value?.averageReviewHours
  return h === undefined ? NO_DATA : String(Number.isInteger(h) ? h : h.toFixed(1))
})

// ---------------------------------------------------------------- 审核弹窗

const queue = ref<InstanceType<typeof QueueTab> | null>(null)
const expiry = ref<InstanceType<typeof ExpiryTab> | null>(null)
const stats = ref<InstanceType<typeof StatsTab> | null>(null)
const records = ref<InstanceType<typeof RecordsCard> | null>(null)

const reviewOpen = ref(false)
const reviewId = ref<string | null>(null)
const reviewName = ref('')

function openApplication(row: QualificationApplicationListItem): void {
  reviewId.value = row.application.applicationId
  reviewName.value = row.application.enterpriseName
  reviewOpen.value = true
}

/** 从“到期复核与资格状态”去复核：回到“资格申请”，打开那份到期复核的申请 */
function openRenewal(applicationId: string): void {
  tab.value = 'queue'
  reviewId.value = applicationId
  reviewName.value = ''
  reviewOpen.value = true
}

/** 审核有了结论：申请的状态变了，资格可能生效了，指标、统计、操作记录都跟着变 */
function onReviewed(): void {
  void loadOverview()
  void queue.value?.reload()
  void expiry.value?.reload()
  void stats.value?.reload()
  void records.value?.reload()
}

/** 资格的状态变了，或者发起了到期复核（多一份待初审的申请） */
function onQualificationChanged(): void {
  void loadOverview()
  void queue.value?.reload()
  void stats.value?.reload()
  void records.value?.reload()
}

onMounted(() => void loadOverview())
</script>

<template>
  <AppLayout desc="审核企业的厂家资格申请：逐个大类核实是否自产并记录自产的品名、品牌是否归其所有、是否有集团关联企业。初审和复核由两人完成；通过后登记资格品类、把品牌关联到购买主体，并设有效期。登记的资格品类就是这家厂家的可见范围。">
    <template #actions>
      <ElButton @click="router.push('/admin/scope')"><ElIcon><View /></ElIcon>可见范围管理</ElButton>
      <ElButton @click="router.push('/admin/enterprises')"><ElIcon><OfficeBuilding /></ElIcon>企业管理</ElButton>
    </template>

    <ElAlert type="warning" show-icon :closable="false" style="margin-bottom:12px">
      <template #title><b>登记的资格品类就是可见范围。</b>厂家只能查看资格品类所在大类的聚合数据，名录也只列经营这些大类的企业。所以要逐个大类核实自产证明、只登记材料能证明的大类，并记录每个大类自产的品名（品类树调整时按品名迁移）。同一集团的成员各自的资格大类合并为购买主体的可见范围。资格通过后的增加、减少、到期和撤销在 <RouterLink to="/admin/scope">可见范围管理</RouterLink> 里执行。</template>
    </ElAlert>

    <div class="grid c5" data-role="stats">
      <StatCard label="待初审" :value="num((o) => o.pendingFirst)" unit="项" icon="Document">
        <span>最早一项已等待 <b>{{ oldestWaitText(overview?.oldestPendingFirst) }}</b> 小时</span>
      </StatCard>
      <StatCard label="待复核" :value="num((o) => o.pendingSecond)" unit="项" icon="Stamp"><span>复核人须与初审人不同</span></StatCard>
      <StatCard :label="`${text((o) => o.expiringWindowDays)} 天内到期`" :value="num((o) => o.expiringSoon)" unit="家" icon="Timer" tip="资格有效期起步 1 年（示例），到期前须完成复核">
        <span>已发起复核 <b>{{ text((o) => o.renewalInProgress) }}</b></span>
      </StatCard>
      <StatCard label="已取得资格的厂家" :value="num((o) => o.grantedSteelOnly + o.grantedNonSteelOnly + o.grantedBoth)" unit="家" icon="Medal" :tip="WAITING.buyers">
        <span>钢材 <b>{{ text((o) => o.grantedSteelOnly) }}</b></span><span>非钢材 <b>{{ text((o) => o.grantedNonSteelOnly) }}</b></span><span>两类都有 <b>{{ text((o) => o.grantedBoth) }}</b></span>
      </StatCard>
      <StatCard :label="`近 ${text((o) => o.recentDays)} 天通过率`" :value="passRate" :d="1" unit="%" icon="DataLine" :tip="overview?.recentTruncated ? '申请太多，只按最近的一部分算' : undefined">
        <span>平均在审 <b>{{ averageHours }}</b> 小时</span>
      </StatCard>
    </div>

    <div class="card">
      <ElTabs v-model="tab">
        <ElTabPane name="queue">
          <template #label>资格申请 <ElBadge v-if="pending" :value="pending" type="warning" style="margin-left:2px" /></template>
          <QueueTab ref="queue" :can-operate="canOperate" @open="openApplication" />
        </ElTabPane>
        <ElTabPane name="exp" label="到期复核与资格状态" lazy>
          <ExpiryTab ref="expiry" :can-operate="canOperate" @changed="onQualificationChanged" @review="openRenewal" />
        </ElTabPane>
        <ElTabPane name="stat" label="按资格品类统计" lazy>
          <StatsTab ref="stats" />
        </ElTabPane>
        <ElTabPane name="cfg" label="材料清单配置" lazy>
          <ChecklistTab :can-operate="canOperate" />
        </ElTabPane>
      </ElTabs>
    </div>

    <RecordsCard ref="records" />

    <ReviewDialog v-model="reviewOpen" :application-id="reviewId" :enterprise-name="reviewName" :can-operate="canOperate" @changed="onReviewed" />
  </AppLayout>
</template>
