<script setup lang="ts">
/* 上游购买主体的详情弹窗，照原型：基本信息、集团归并的关联企业、新增关联企业。
 *
 * 关联企业登记以后是“待复核”，另一个人复核通过才生效（后端的规则；原型只画了登记人自己的“撤回”）。
 * 待复核的那一条是不是自己登记的，购买主体的详情里没有，要到那家企业的操作面板里看（registeredBySelf）；
 * 面板取不到的（只有上游身份的关联生产企业没有下游的操作面板）就把复核和撤回都给出来，由后端来拒（3677）。
 * 已购名额、数据池家数、订阅到期、状态现在没有接口，写“—”。 */
import { Plus } from '@element-plus/icons-vue'
import { ElButton, ElDescriptions, ElDescriptionsItem, ElDialog, ElIcon, ElTable, ElTableColumn, ElTag, vLoading } from 'element-plus'
import { computed, ref, watch } from 'vue'
import { getAdminBuyer, getEnterpriseOpsPanel, type BuyerDetail, type BuyerMember } from '@/api/sdp-biz-api'
import { confirmAffiliation, openRegisterAffiliate, openRejectAffiliation, openRemoveAffiliation, withdrawAffiliation } from './ops'
import { BUYER_TYPE_TEXT, MEMBER_ROLE_TEXT, NO_DATA, WAITING, memberSideText } from './text'

const props = defineProps<{
  modelValue: boolean
  buyer: { buyerId: string; name: string } | null
  canOperate: boolean
}>()

const emit = defineEmits<{ 'update:modelValue': [open: boolean]; changed: [] }>()

const open = computed({ get: () => props.modelValue, set: (v: boolean) => emit('update:modelValue', v) })

const detail = ref<BuyerDetail | null>(null)
const loading = ref(false)
const failed = ref(false)
/** 待复核的登记是谁登记的：true 是自己，false 是别人，没有就是不知道。按关联关系的标识 */
const registeredBySelf = ref<Record<string, boolean>>({})
let seq = 0

async function load(): Promise<void> {
  const target = props.buyer
  if (!target) return
  const mine = ++seq
  loading.value = true
  failed.value = false
  try {
    const d = await getAdminBuyer({ buyerId: target.buyerId })
    if (mine !== seq) return
    detail.value = d
    void loadRegistrars(d, mine)
  } catch {
    if (mine !== seq) return
    failed.value = true
  } finally {
    if (mine === seq) loading.value = false
  }
}

async function loadRegistrars(d: BuyerDetail, mine: number): Promise<void> {
  const pending = d.members.filter((m) => m.status === 'PENDING_REVIEW' && m.memberId)
  const known: Record<string, boolean> = {}
  await Promise.all(
    pending.map(async (m) => {
      try {
        const panel = await getEnterpriseOpsPanel({ enterpriseId: m.enterpriseId }, { silent: true })
        if (panel.affiliation && panel.affiliation.memberId === m.memberId) known[m.memberId!] = panel.affiliation.registeredBySelf
      } catch {
        /* 取不到就是不知道 */
      }
    }),
  )
  if (mine === seq) registeredBySelf.value = { ...registeredBySelf.value, ...known }
}

watch(
  () => [props.modelValue, props.buyer?.buyerId] as const,
  ([now]) => {
    if (!now) return
    detail.value = null
    registeredBySelf.value = {}
    void load()
  },
)

const title = computed(() => detail.value?.name ?? props.buyer?.name ?? '')

/** 表格插槽里的行没有类型，这里认回来 */
const member = (row: unknown): BuyerMember => row as BuyerMember

function changed(): void {
  void load()
  emit('changed')
}

function addMember(): void {
  const d = detail.value
  if (!d) return
  openRegisterAffiliate({ buyerId: d.buyerId, name: d.name }, (a) => {
    registeredBySelf.value = { ...registeredBySelf.value, [a.memberId]: a.registeredBySelf }
    changed()
  })
}

const targetOf = (m: BuyerMember): { memberId: string; enterpriseName: string; buyerName: string } => ({ memberId: m.memberId ?? '', enterpriseName: m.name, buyerName: title.value })

/** 自己登记的不能复核；别人登记的不能撤回；不知道是谁登记的两样都给 */
const canReview = (m: BuyerMember): boolean => registeredBySelf.value[m.memberId ?? ''] !== true
const canWithdraw = (m: BuyerMember): boolean => registeredBySelf.value[m.memberId ?? ''] !== false
</script>

<template>
  <ElDialog v-model="open" :title="title" width="640px">
    <div v-loading="loading" class="buyer-body">
      <div v-if="failed" class="empty-block">购买主体的详情没有取到，请稍后重试。<ElButton link type="primary" @click="load">重新加载</ElButton></div>
      <template v-else-if="detail">
        <ElDescriptions :column="2" border size="small">
          <ElDescriptionsItem label="购买主体编号">{{ detail.buyerId }}</ElDescriptionsItem>
          <ElDescriptionsItem label="身份类型">上游（{{ BUYER_TYPE_TEXT[detail.buyerType] }}）</ElDescriptionsItem>
          <ElDescriptionsItem label="已购名额">{{ NO_DATA }}</ElDescriptionsItem>
          <ElDescriptionsItem label="数据池家数">{{ NO_DATA }}</ElDescriptionsItem>
          <ElDescriptionsItem label="订阅到期">{{ NO_DATA }}</ElDescriptionsItem>
          <ElDescriptionsItem label="状态">{{ NO_DATA }}</ElDescriptionsItem>
        </ElDescriptions>
        <div class="small muted mt8">{{ WAITING.upstreamColumns }}</div>
        <div class="sec-title">
          <span>集团归并的关联企业（{{ detail.enterpriseCount }} 家）</span>
          <ElButton v-if="canOperate" size="small" @click="addMember"><ElIcon><Plus /></ElIcon>新增关联企业</ElButton>
        </div>
        <ElTable :data="detail.members" size="small" border>
          <ElTableColumn prop="name" label="企业" min-width="200" />
          <ElTableColumn label="角色" width="150"><template #default="{ row }">{{ MEMBER_ROLE_TEXT[member(row).role] }}</template></ElTableColumn>
          <ElTableColumn label="板块身份" min-width="130"><template #default="{ row }">{{ memberSideText(member(row)) }}</template></ElTableColumn>
          <ElTableColumn label="状态" width="170">
            <template #default="{ row }">
              <template v-if="row.status === 'PENDING_REVIEW'">
                <ElTag size="small" type="warning" effect="plain">待复核</ElTag>
                <template v-if="canOperate && row.memberId">
                  <template v-if="canReview(member(row))">
                    　<a href="javascript:;" @click="confirmAffiliation(targetOf(member(row)), changed)">通过</a>
                    　<a href="javascript:;" @click="openRejectAffiliation(targetOf(member(row)), changed)">不通过</a>
                  </template>
                  <template v-if="canWithdraw(member(row))">　<a href="javascript:;" @click="withdrawAffiliation(row.memberId, changed)">撤回</a></template>
                </template>
              </template>
              <template v-else>
                <span class="muted">已生效</span>
                <template v-if="canOperate && row.memberId">　<a href="javascript:;" @click="openRemoveAffiliation(targetOf(member(row)), changed)">解除</a></template>
              </template>
            </template>
          </ElTableColumn>
        </ElTable>
        <div v-if="detail.members.some((m) => m.status === 'PENDING_REVIEW')" class="small muted mt8">待复核的登记须另一人复核，复核通过才归并；登记人不能复核自己登记的，只能撤回。</div>
        <div class="tip-box blue small mt12">关联企业共用一个数据池与一套替换额度，防止集团内多个法人分别购买不同数据池后互相差分。厂家关联的贸易公司在名录中标注“关联企业”。</div>
      </template>
    </div>
    <template #footer><ElButton @click="open = false">关闭</ElButton></template>
  </ElDialog>
</template>

<style scoped src="./enterprises.css"></style>
