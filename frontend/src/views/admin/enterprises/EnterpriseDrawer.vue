<script setup lang="ts">
/* 下游企业详情抽屉，区块照原型：标签行、认证信息、协议签署记录、自主申报画像、接入应用与密钥状态、
 * 关联企业维护、状态管理、上传数据明细（不可见）。
 *
 * 数据来自三个接口：企业资料（getAdminEnterprise）、操作面板（getEnterpriseOpsPanel：现在的状态、运营现在能做的操作、
 * 限流配额、没结束的关联关系）、入驻进度和协议签署记录（getAdminEnterpriseOnboarding，每查看一次后端留一条审计）。
 * 板块状态、是谁暂停的一律以操作面板为准。
 * 契约里现在没有的数据（上架方式、画像、应用与密钥、质量评级、订阅家数、工单次数等）区块照画，数据位写“—”并说明等哪个任务。
 * 平台人员看不到企业上传的明细：这个抽屉不取、不显示任何销量、库存、价格。 */
import { Lock, Plus, Setting, Tickets } from '@element-plus/icons-vue'
import { ElButton, ElDescriptions, ElDescriptionsItem, ElDrawer, ElIcon, ElTable, ElTableColumn, ElTag, vLoading } from 'element-plus'
import { computed, ref, watch } from 'vue'
import { RouterLink, useRouter } from 'vue-router'
import {
  getAdminEnterprise,
  getAdminEnterpriseOnboarding,
  getEnterpriseOpsPanel,
  listEnterpriseOpsStatusChanges,
  type AdmissionOnboarding,
  type EnterpriseDetail,
  type EnterpriseOpsAffiliation,
  type EnterpriseOpsPanel,
  type EnterpriseOpsQuota,
  type EnterpriseOpsStatusAction,
  type EnterpriseOpsStatusChange,
} from '@/api/sdp-biz-api'
import { fmt } from '@/utils/format'
import { confirmAffiliation, openRegisterAffiliation, openRejectAffiliation, openRemoveAffiliation, openStatusOp, withdrawAffiliation } from './ops'
import QuotaDialog from './QuotaDialog.vue'
import {
  AFFILIATE_RELATION_TEXT,
  BASIS_TEXT,
  ENTERPRISE_TYPE_TEXT,
  NO_DATA,
  SOURCE_TEXT,
  STATUS_ACTIONS,
  STATUS_TAG,
  STATUS_TEXT,
  WAITING,
  dateText,
  identitiesText,
  statusChangeText,
  timeText,
  whyNotAvailable,
} from './text'

const props = defineProps<{
  modelValue: boolean
  /** 要看的企业；标题先用列表里的名称 */
  enterprise: { enterpriseId: string; name: string } | null
  /** 这个人能不能操作（暂停、恢复、办理退出、调配额、维护关联关系） */
  canOperate: boolean
}>()

const emit = defineEmits<{ 'update:modelValue': [open: boolean]; changed: [] }>()

const open = computed({ get: () => props.modelValue, set: (v: boolean) => emit('update:modelValue', v) })
const router = useRouter()

const detail = ref<EnterpriseDetail | null>(null)
const panel = ref<EnterpriseOpsPanel | null>(null)
const onboarding = ref<AdmissionOnboarding | null>(null)
const lastChange = ref<EnterpriseOpsStatusChange | null>(null)
const loading = ref(false)
/** 哪几块没取到：资料、操作面板、入驻进度 */
const failed = ref({ detail: false, panel: false, onboarding: false })
let seq = 0

async function load(): Promise<void> {
  const target = props.enterprise
  if (!target) return
  const mine = ++seq
  loading.value = true
  failed.value = { detail: false, panel: false, onboarding: false }
  const id = { enterpriseId: target.enterpriseId }
  const [d, p, o, c] = await Promise.allSettled([getAdminEnterprise(id), getEnterpriseOpsPanel(id), getAdminEnterpriseOnboarding(id), listEnterpriseOpsStatusChanges({ ...id, pageSize: 1 }, { silent: true })])
  if (mine !== seq) return
  detail.value = d.status === 'fulfilled' ? d.value : null
  panel.value = p.status === 'fulfilled' ? p.value : null
  onboarding.value = o.status === 'fulfilled' ? o.value : null
  lastChange.value = c.status === 'fulfilled' ? (c.value.items[0] ?? null) : null
  failed.value = { detail: d.status === 'rejected', panel: p.status === 'rejected', onboarding: o.status === 'rejected' }
  loading.value = false
}

/** 操作以后只重新取会变的两块：操作面板和最近一次状态变化 */
async function reloadPanel(): Promise<void> {
  const target = props.enterprise
  if (!target) return
  const mine = seq
  const id = { enterpriseId: target.enterpriseId }
  const [p, c] = await Promise.allSettled([getEnterpriseOpsPanel(id), listEnterpriseOpsStatusChanges({ ...id, pageSize: 1 }, { silent: true })])
  if (mine !== seq) return
  if (p.status === 'fulfilled') panel.value = p.value
  failed.value.panel = p.status === 'rejected'
  if (c.status === 'fulfilled') lastChange.value = c.value.items[0] ?? null
}

watch(
  () => [props.modelValue, props.enterprise?.enterpriseId] as const,
  ([now]) => {
    if (!now) return
    detail.value = null
    panel.value = null
    onboarding.value = null
    lastChange.value = null
    void load()
  },
)

const name = computed(() => detail.value?.name ?? panel.value?.name ?? props.enterprise?.name ?? '')
const status = computed(() => panel.value?.status ?? null)
const sectorStatus = computed(() => status.value?.sectorStatus ?? detail.value?.sectorStatus ?? null)
const affiliation = computed(() => panel.value?.affiliation ?? null)
const affiliationRows = computed(() => (affiliation.value ? [affiliation.value] : []))
/** 表格插槽里的行没有类型，这里认回来 */
const link = (row: unknown): EnterpriseOpsAffiliation => row as EnterpriseOpsAffiliation

// ---------------------------------------------------------------- 状态管理

const ACTIONS: EnterpriseOpsStatusAction[] = ['PAUSE', 'RESUME', 'COMPLETE_EXIT']

const available = (action: EnterpriseOpsStatusAction): boolean => props.canOperate && !!status.value && status.value.availableActions.includes(action)

/** 三个按钮里现在不能点的，各自的原因 */
const statusNotes = computed(() => {
  const s = status.value
  if (!s) return []
  return ACTIONS.filter((a) => !s.availableActions.includes(a)).map((a) => `${STATUS_ACTIONS[a].button}：${whyNotAvailable(s, a)}`)
})

function changeStatus(action: EnterpriseOpsStatusAction): void {
  const target = props.enterprise
  if (!target || !available(action)) return
  openStatusOp({ enterpriseId: target.enterpriseId, name: name.value }, action, () => {
    void reloadPanel()
    emit('changed')
  })
}

// ---------------------------------------------------------------- 限流配额

const quotaOpen = ref(false)

function onQuotaSaved(quota: EnterpriseOpsQuota): void {
  if (panel.value) panel.value = { ...panel.value, quota }
}

// ---------------------------------------------------------------- 关联企业

function affiliationChanged(): void {
  void reloadPanel()
  emit('changed')
}

function register(): void {
  const target = props.enterprise
  if (target) openRegisterAffiliation({ enterpriseId: target.enterpriseId, name: name.value }, affiliationChanged)
}

const affiliationTarget = computed(() => {
  const a = affiliation.value
  return a ? { memberId: a.memberId, enterpriseName: a.enterpriseName, buyerName: a.buyerName } : null
})

function toTicket(): void {
  void router.push('/admin/audit')
}
</script>

<template>
  <ElDrawer v-model="open" size="720px" :title="name">
    <div v-if="enterprise" v-loading="loading" class="ent-drawer">
      <div v-if="failed.detail && failed.panel" class="empty-block">
        企业详情没有取到，请稍后重试。<ElButton link type="primary" @click="load">重新加载</ElButton>
      </div>
      <template v-else-if="detail || panel">
        <div class="row mb12">
          <ElTag v-if="sectorStatus" :type="STATUS_TAG[sectorStatus]">板块状态：{{ STATUS_TEXT[sectorStatus] }}</ElTag>
          <ElTag type="info" effect="plain">上架方式 {{ NO_DATA }}</ElTag>
          <ElTag type="info">质量评级 {{ NO_DATA }}</ElTag>
          <ElTag v-if="affiliation && affiliation.status === 'ACTIVE'" type="warning" effect="plain">关联企业 · {{ affiliation.buyerName }}</ElTag>
          <span class="muted small">当前被 <b>{{ NO_DATA }}</b> 家厂家订阅</span>
        </div>

        <div class="sec-title"><span>认证信息</span><span class="muted small" style="font-weight:400">复用货袋子平台企业认证</span></div>
        <ElDescriptions v-if="detail" :column="2" border size="small">
          <ElDescriptionsItem label="企业编号">{{ detail.enterpriseId }}</ElDescriptionsItem>
          <ElDescriptionsItem label="统一社会信用代码">{{ detail.creditCodeMasked }}</ElDescriptionsItem>
          <ElDescriptionsItem label="所在地">{{ NO_DATA }}</ElDescriptionsItem>
          <ElDescriptionsItem label="企业认证">已认证（货袋子平台，{{ dateText(detail.certifiedAt) }}）</ElDescriptionsItem>
          <ElDescriptionsItem label="身份类型">{{ identitiesText(detail.identities) }}（{{ ENTERPRISE_TYPE_TEXT[detail.enterpriseType] }}）</ElDescriptionsItem>
          <ElDescriptionsItem label="入驻时间">{{ dateText(detail.joinedAt) }}</ElDescriptionsItem>
          <ElDescriptionsItem label="入驻来源">{{ detail.source ? SOURCE_TEXT[detail.source] : NO_DATA }}</ElDescriptionsItem>
          <ElDescriptionsItem label="带动方">{{ NO_DATA }}</ElDescriptionsItem>
          <ElDescriptionsItem label="匿名编号">{{ NO_DATA }}</ElDescriptionsItem>
          <ElDescriptionsItem label="企业管理员">{{ NO_DATA }}</ElDescriptionsItem>
        </ElDescriptions>
        <div v-else class="tip-box orange small">企业资料没有取到。<ElButton link type="primary" @click="load">重新加载</ElButton></div>
        <div class="small muted mt8">所在地、匿名编号等“上架、画像与经营大类”（T-M1-11）；带动方等“带动关系”（T-M6-03）；企业管理员和成员角色现在没有接口。</div>

        <div v-if="detail && (detail.source === 'MILL_REFERRAL' || detail.source === 'AGENT_REFERRAL')" class="tip-box blue small mt8">{{ detail.source === 'MILL_REFERRAL' ? '带动关系由该企业的企业管理员确认后成立。带动厂家只能看到该企业是否已接入（及报送中断、已暂停、已退出）和各达标周期是达标还是未达标，看不到及时率数值和任何经营数据，也看不到具体哪天报了。' : '一级代理邀请下级经销商为二期功能：代理只能看到对方是否已接入，厂家只能看到二级经销商的汇总户数。' }}是否计入带动奖励见 <RouterLink to="/admin/referral-rewards">带动奖励规则 › 带动关系与有效带动户</RouterLink>。</div>

        <div class="sec-title"><span>协议签署记录</span></div>
        <ElTable :data="onboarding ? onboarding.signings : []" size="small" border>
          <ElTableColumn label="协议" min-width="200"><template #default>《数据授权协议》</template></ElTableColumn>
          <ElTableColumn prop="agreementVersion" label="版本" width="80" />
          <ElTableColumn label="签署时间" width="150"><template #default="{ row }">{{ timeText(row.signedAt) }}</template></ElTableColumn>
          <ElTableColumn prop="signerName" label="签署人" width="110" />
          <ElTableColumn label="状态" width="90">
            <template #default="{ row }"><ElTag size="small" :type="row.current ? 'success' : 'info'">{{ row.current ? '已签署' : '旧版本' }}</ElTag></template>
          </ElTableColumn>
          <template #empty>
            <div class="empty-block">{{ failed.onboarding ? '协议签署记录没有取到，请稍后重试' : '这家企业还没有协议签署记录' }}</div>
          </template>
        </ElTable>

        <div class="sec-title">
          <span>接入进度</span>
          <span v-if="onboarding" class="muted small" style="font-weight:400">已完成 {{ onboarding.doneCount }} / {{ onboarding.totalCount }} 步</span>
        </div>
        <template v-if="onboarding">
          <div class="prog-steps"><i v-for="s in onboarding.steps" :key="s.stepCode" :class="{ on: s.status === 'DONE' }"></i></div>
          <div class="onboard-steps">
            <span v-for="s in onboarding.steps" :key="s.stepCode"><span class="dot" :class="s.status === 'DONE' ? 'ok' : s.status === 'DOING' ? 'warn' : ''"></span>{{ s.title }}{{ s.status === 'DOING' ? '（进行中）' : '' }}</span>
          </div>
        </template>
        <div v-else class="tip-box orange small">接入进度没有取到，请稍后重试。</div>

        <div class="sec-title"><span>自主申报画像</span><span class="muted small" style="font-weight:400">由企业自主申报，经画像审核后在名录展示</span></div>
        <ElDescriptions :column="2" border size="small">
          <ElDescriptionsItem label="经营大类">{{ NO_DATA }}</ElDescriptionsItem>
          <ElDescriptionsItem label="规模档（申报区间）">{{ NO_DATA }}</ElDescriptionsItem>
          <ElDescriptionsItem label="代理品牌">{{ NO_DATA }}</ElDescriptionsItem>
          <ElDescriptionsItem label="覆盖声明">{{ NO_DATA }}</ElDescriptionsItem>
          <ElDescriptionsItem label="价格上传">{{ NO_DATA }}</ElDescriptionsItem>
          <ElDescriptionsItem label="画像审核">{{ NO_DATA }}</ElDescriptionsItem>
          <ElDescriptionsItem label="无库存经营">{{ NO_DATA }}<span class="muted small">（企业一级的属性，由企业申报、运营核实；见“无库存经营”页签）</span></ElDescriptionsItem>
        </ElDescriptions>
        <div class="small muted mt8">{{ WAITING.profile }}</div>

        <div class="sec-title">
          <span>接入应用与密钥状态</span>
          <ElButton v-if="canOperate" size="small" :disabled="!panel" @click="quotaOpen = true"><ElIcon><Setting /></ElIcon>调整限流配额</ElButton>
        </div>
        <ElTable :data="[]" size="small" border class="note-table">
          <ElTableColumn label="来源系统" min-width="140" />
          <ElTableColumn label="应用标识" width="136" />
          <ElTableColumn label="上传粒度" width="80" />
          <ElTableColumn label="密钥状态" width="104" />
          <ElTableColumn label="最近调用" width="106" />
          <ElTableColumn label="操作" width="64" align="center" />
          <template #empty>{{ WAITING.apps }}</template>
        </ElTable>
        <div v-if="panel" class="small muted mt8 quota-line">
          限流配额：<b>{{ fmt(panel.quota.ratePerMinute) }}</b> 次/分钟，单批最多 <b>{{ fmt(panel.quota.batchMaxRows) }}</b> 行<template v-if="!panel.quota.rateCustomized && !panel.quota.batchCustomized">（跟随平台默认值）</template><template v-else-if="panel.quota.updatedAt">（{{ timeText(panel.quota.updatedAt) }} 调整过）</template>；{{ WAITING.gateway }}密钥明文仅企业可见，平台只能查看状态与停用。
        </div>
        <div v-else class="small muted mt8">限流配额没有取到，请稍后重试。</div>

        <div class="sec-title">
          <span>关联企业维护</span>
          <ElButton v-if="canOperate" size="small" :disabled="!panel || !!affiliation" :title="affiliation ? '这家企业已经登记在一个购买主体下，要先解除或撤回原来的关联关系' : ''" @click="register">
            <ElIcon><Plus /></ElIcon>登记关联关系
          </ElButton>
        </div>
        <template v-if="affiliation && affiliationTarget">
          <ElTable :data="affiliationRows" size="small" border>
            <ElTableColumn prop="buyerName" label="关联企业" min-width="200" />
            <ElTableColumn label="关系" width="140"><template #default="{ row }">{{ AFFILIATE_RELATION_TEXT[link(row).role] }}</template></ElTableColumn>
            <ElTableColumn label="来源" width="150">
              <template #default="{ row }">{{ BASIS_TEXT[link(row).basis] }}<ElTag v-if="row.status === 'PENDING_REVIEW'" size="small" type="warning" effect="plain" style="margin-left:4px">待复核</ElTag></template>
            </ElTableColumn>
            <ElTableColumn label="操作" width="132" align="center">
              <template #default="{ row }">
                <template v-if="!canOperate"><span class="muted">—</span></template>
                <ElButton v-else-if="row.status === 'ACTIVE'" link type="danger" @click="openRemoveAffiliation(affiliationTarget, affiliationChanged)">解除</ElButton>
                <template v-else-if="row.registeredBySelf">
                  <ElButton link type="primary" disabled title="登记人不能复核自己登记的关联关系，须另一人复核">复核</ElButton>
                  <ElButton link type="danger" @click="withdrawAffiliation(row.memberId, affiliationChanged)">撤回</ElButton>
                </template>
                <template v-else>
                  <ElButton link type="primary" @click="confirmAffiliation(affiliationTarget, affiliationChanged)">通过</ElButton>
                  <ElButton link type="danger" @click="openRejectAffiliation(affiliationTarget, affiliationChanged)">不通过</ElButton>
                </template>
              </template>
            </ElTableColumn>
          </ElTable>
          <div v-if="affiliation.status === 'PENDING_REVIEW'" class="small muted mt8">
            {{ timeText(affiliation.registeredAt) }} 登记，待另一人复核，复核通过才生效。<template v-if="affiliation.registeredBySelf">这条是你登记的，你不能复核，可以撤回。</template>
          </div>
        </template>
        <div v-else-if="panel" class="tip-box small">未登记关联企业。厂家关联的贸易公司在名录中标注“关联企业”；厂家的关联方企业不计入该厂家带动奖励的有效带动户（示例参数，待业务方确定）。</div>
        <div v-else class="tip-box orange small">关联关系没有取到，请稍后重试。</div>

        <div class="sec-title"><span>状态管理</span></div>
        <div class="row">
          <ElButton :disabled="!available('PAUSE')" @click="changeStatus('PAUSE')">暂停板块服务</ElButton>
          <ElButton :disabled="!available('RESUME')" type="success" plain @click="changeStatus('RESUME')">恢复为正常</ElButton>
          <ElButton :disabled="!available('COMPLETE_EXIT')" type="danger" plain @click="changeStatus('COMPLETE_EXIT')">办理退出</ElButton>
          <span class="muted small">暂停或退出后，订阅该企业的名额按补偿规则冻结或释放，见 <RouterLink to="/admin/pools">数据池管理</RouterLink></span>
        </div>
        <div v-if="status" class="small muted mt8 status-notes">
          <div v-for="n in statusNotes" :key="n">{{ n }}</div>
          <div v-if="lastChange">最近一次状态变化：{{ statusChangeText(lastChange) }}</div>
        </div>
        <div v-else class="small muted mt8">现在的状态和能做的操作没有取到，请稍后重试。</div>

        <div class="sec-title"><span>上传数据明细</span><ElTag size="small" type="info"><ElIcon style="vertical-align:-2px"><Lock /></ElIcon> 不可见</ElTag></div>
        <div class="lock-block">
          <div class="ic"><ElIcon><Lock /></ElIcon></div>
          <div>
            <h4>平台人员默认不可查看下游企业上传明细</h4>
            <p>销售出库明细、库存快照、价格与金额均不在后台展示。排障确需查看时，须发起明细访问工单：经<b>企业授权</b>后<b>限时</b>开放指定范围，访问全程<b>留痕</b>，并在企业侧“数据使用透明账本”中<b>对企业可见</b>。</p>
            <ElButton type="primary" @click="toTicket"><ElIcon><Tickets /></ElIcon>发起明细访问工单</ElButton>
            <span class="muted small" style="margin-left:10px">该企业近 90 天内工单 {{ NO_DATA }} 次</span>
          </div>
        </div>
      </template>
    </div>
    <QuotaDialog v-model="quotaOpen" :enterprise="enterprise ? { enterpriseId: enterprise.enterpriseId, name } : null" :quota="panel ? panel.quota : null" @saved="onQuotaSaved" />
  </ElDrawer>
</template>

<style scoped src="./enterprises.css"></style>
