<script setup lang="ts">
/* “到期复核与资格状态”页签：说明、资格列表、表下面的说明，照原型。
 * 原型把快到期的和已暂停的混在一张表里；接口按“看哪一部分”分页给，所以表上面多一排选择（默认看快到期的）。
 * 是否付费、在订名额现在没有接口，照原型的位置写“—”。
 * 操作：有效的可以发起复核、暂停；复核中的去复核、暂停；已暂停的恢复、撤销；别人提了撤销的由另一人确认或不同意；
 * 已到期的发起复核或去复核。 */
import { ElAlert, ElButton, ElMessage, ElRadioButton, ElRadioGroup, ElTable, ElTableColumn, ElTag, vLoading } from 'element-plus'
import { onMounted, ref, watch } from 'vue'
import { listAdminQualifications, startAdminQualificationRenewal, type QualificationListItem, type QualificationListScope } from '@/api/sdp-biz-api'
import { openResume, openRevokeDecision } from './ops'
import StatusDialog, { type StatusAct } from './StatusDialog.vue'
import { NO_DATA, QUAL_STATE_TAG, QUAL_STATE_TEXT, WAITING, dateText, qualState, qualStateNote, remainingColor, remainingText } from './text'

const PAGE_SIZE = 20

const SCOPES: { value: QualificationListScope; label: string }[] = [
  { value: 'EXPIRING', label: '快到期' },
  { value: 'GRANTED', label: '全部有效' },
  { value: 'SUSPENDED', label: '已暂停' },
  { value: 'EXPIRED', label: '已到期' },
  { value: 'REVOKED', label: '已撤销' },
]

defineProps<{ canOperate: boolean }>()
const emit = defineEmits<{
  /** 资格的状态变了，或者多了一份到期复核的申请 */
  changed: []
  /** 去复核：打开这份到期复核的申请 */
  review: [applicationId: string]
}>()

const item = (row: unknown): QualificationListItem => row as QualificationListItem

const scope = ref<QualificationListScope>('EXPIRING')
const rows = ref<QualificationListItem[]>([])
const nextCursor = ref<string | undefined>(undefined)
const loading = ref(false)
const loadingMore = ref(false)
const failed = ref(false)
let seq = 0

async function load(more = false): Promise<void> {
  const mine = ++seq
  if (more) loadingMore.value = true
  else loading.value = true
  failed.value = false
  try {
    const page = await listAdminQualifications({ scope: scope.value, cursor: more ? nextCursor.value : undefined, pageSize: PAGE_SIZE })
    if (mine !== seq) return
    rows.value = more ? [...rows.value, ...page.items] : page.items
    nextCursor.value = page.nextCursor
  } catch {
    if (mine !== seq) return
    failed.value = true
    if (!more) {
      rows.value = []
      nextCursor.value = undefined
    }
  } finally {
    if (mine === seq) {
      loading.value = false
      loadingMore.value = false
    }
  }
}

watch(scope, () => void load())
onMounted(() => void load())

defineExpose({ reload: () => load() })

function onChanged(): void {
  void load()
  emit('changed')
}

const starting = ref('')

async function startRecheck(row: QualificationListItem): Promise<void> {
  if (starting.value) return
  starting.value = row.qualification.qualificationId
  try {
    await startAdminQualificationRenewal({ qualificationId: row.qualification.qualificationId })
    ElMessage.success('已发起到期复核，申请进入“资格申请”列表')
    onChanged()
  } catch {
    /* 失败的提示由请求层统一给出 */
  } finally {
    starting.value = ''
  }
}

const statusOpen = ref(false)
const statusRow = ref<QualificationListItem | null>(null)
const statusAct = ref<StatusAct>('暂停')

function openStatus(row: QualificationListItem, act: StatusAct): void {
  statusRow.value = row
  statusAct.value = act
  statusOpen.value = true
}
</script>

<template>
  <div>
    <ElAlert type="info" show-icon :closable="false" style="margin-bottom:12px" title="资格设有效期，到期前复核。材料过期、停产或发现申报不实的，暂停或撤销资格；撤销后停止访问数据，已付费用的处理按退款规则另行确定。" />
    <div class="filter-bar" data-role="scope">
      <ElRadioGroup v-model="scope" size="small"><ElRadioButton v-for="s in SCOPES" :key="s.value" :value="s.value" :label="s.label" /></ElRadioGroup>
    </div>
    <ElTable v-loading="loading" :data="rows" size="default">
      <ElTableColumn label="厂家（购买主体）" min-width="220">
        <template #default="{ row }"><b style="font-weight:500">{{ item(row).qualification.enterpriseName }}</b><div class="small muted" :title="WAITING.paid">付费与在订名额 {{ NO_DATA }}</div></template>
      </ElTableColumn>
      <ElTableColumn label="资格品类" min-width="180">
        <template #default="{ row }">
          <span v-for="c in item(row).qualification.categories" :key="c.categoryCode" class="unit-pill" :class="{ ns: !c.steel }" style="margin:0 4px 2px 0">{{ c.name }}</span>
          <span v-if="!item(row).qualification.categories.length" class="muted">—</span>
        </template>
      </ElTableColumn>
      <ElTableColumn label="有效期至" width="150">
        <template #default="{ row }">
          <span class="num">{{ item(row).qualification.validTo ? dateText(item(row).qualification.validTo!) : NO_DATA }}</span>
          <div v-if="remainingText(item(row).qualification.remainingDays)" class="small" :style="{ color: remainingColor(item(row).qualification.remainingDays) }">{{ remainingText(item(row).qualification.remainingDays) }}</div>
        </template>
      </ElTableColumn>
      <ElTableColumn label="复核信号" min-width="220">
        <template #default="{ row }">
          <div v-for="s in item(row).signals" :key="s" class="flag">{{ s }}</div>
          <span v-if="!item(row).signals.length" class="muted">无异常</span>
        </template>
      </ElTableColumn>
      <ElTableColumn label="资格状态" width="120">
        <template #default="{ row }">
          <ElTag size="small" :type="QUAL_STATE_TAG[qualState(item(row))]" effect="plain" disable-transitions>{{ QUAL_STATE_TEXT[qualState(item(row))] }}</ElTag>
          <div v-if="qualStateNote(item(row).qualification)" class="small muted">{{ qualStateNote(item(row).qualification) }}</div>
        </template>
      </ElTableColumn>
      <ElTableColumn label="操作" width="190">
        <template #default="{ row }">
          <span v-if="!canOperate" class="muted">—</span>
          <template v-else-if="qualState(item(row)) === 'VALID'">
            <ElButton link type="primary" :loading="starting === item(row).qualification.qualificationId" @click="startRecheck(item(row))">发起复核</ElButton>
            <ElButton link type="danger" @click="openStatus(item(row), '暂停')">暂停资格</ElButton>
          </template>
          <template v-else-if="qualState(item(row)) === 'RENEWING'">
            <ElButton link type="primary" @click="emit('review', item(row).openRenewalId!)">去复核</ElButton>
            <ElButton link type="danger" @click="openStatus(item(row), '暂停')">暂停资格</ElButton>
          </template>
          <template v-else-if="qualState(item(row)) === 'SUSPENDED'">
            <ElButton link type="primary" @click="openResume(item(row).qualification, onChanged)">恢复</ElButton>
            <ElButton link type="danger" @click="openStatus(item(row), '撤销')">撤销资格</ElButton>
          </template>
          <template v-else-if="qualState(item(row)) === 'REVOKE_PENDING'">
            <ElButton link type="danger" @click="openRevokeDecision(item(row).qualification, true, onChanged)">确认撤销</ElButton>
            <ElButton link type="primary" @click="openRevokeDecision(item(row).qualification, false, onChanged)">不同意</ElButton>
          </template>
          <template v-else-if="qualState(item(row)) === 'EXPIRED'">
            <ElButton v-if="item(row).openRenewalId" link type="primary" @click="emit('review', item(row).openRenewalId!)">去复核</ElButton>
            <ElButton v-else link type="primary" :loading="starting === item(row).qualification.qualificationId" @click="startRecheck(item(row))">发起复核</ElButton>
          </template>
          <span v-else class="muted">—</span>
        </template>
      </ElTableColumn>
      <template #empty>
        <div v-if="loading">&nbsp;</div>
        <div v-else-if="failed">资格列表没有取到，请稍后重试。<ElButton link type="primary" @click="load()">重新加载</ElButton></div>
        <div v-else>{{ scope === 'EXPIRING' ? '没有快到期的资格' : '这一部分没有资格' }}</div>
      </template>
    </ElTable>
    <div v-if="nextCursor" class="more-row"><ElButton size="small" :loading="loadingMore" @click="load(true)">加载更多</ElButton></div>
    <div class="small muted mt8">暂停期间厂家不能浏览名录、下单和查看聚合数据，订阅天数是否顺延随退款与顺延规则确定。暂停、撤销须填写依据并留痕，撤销须另一人复核。</div>

    <StatusDialog v-model="statusOpen" :row="statusRow" :act="statusAct" @changed="onChanged" />
  </div>
</template>

<style scoped src="./qualification-review.css"></style>
