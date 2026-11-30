<script setup lang="ts">
/* “下游企业”页签：筛选栏、列表、表下说明，照原型。
 *
 * 列表接口只有企业资料、板块状态、入驻来源、关联集团；能筛的只有关键字（名称的开头，或企业编号）、板块状态、入驻来源。
 * 原型里的所在地、上架方式、匿名编号、接入进度、上传粒度、价格上传、质量评级现在没有接口：列照画、单元格写“—”，
 * 对应的筛选框照画但不可用，表下面说明各自等哪个任务。接入进度在企业详情里（后端每查一家留一条审计，列表不逐行去取）。
 * 列表是键集翻页，没有总数，所以不是原型的页码，是“加载更多”；一页可能不满甚至是空的，只要还有游标就能继续。 */
import { ArrowDown, Search } from '@element-plus/icons-vue'
import { ElButton, ElDropdown, ElDropdownItem, ElDropdownMenu, ElIcon, ElInput, ElMessage, ElOption, ElSelect, ElTable, ElTableColumn, vLoading } from 'element-plus'
import { onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { getEnterpriseOpsPanel, listAdminEnterprises, type EnterpriseListItem, type EnterpriseOpsStatusAction, type EnterpriseSectorStatus, type EnterpriseSource } from '@/api/sdp-biz-api'
import { openStatusOp } from './ops'
import { NO_DATA, SOURCE_OPTIONS, SOURCE_TEXT, STATUS_ACTIONS, STATUS_DOT, STATUS_OPTIONS, STATUS_TEXT, WAITING, dateText, sourceColor, whyNotAvailable } from './text'

const PAGE_SIZE = 20
const KEYWORD_DELAY_MS = 300

defineProps<{ canOperate: boolean }>()
const emit = defineEmits<{ open: [row: EnterpriseListItem] }>()

const router = useRouter()

/** 表格插槽里的行没有类型，这里认回来 */
const item = (row: unknown): EnterpriseListItem => row as EnterpriseListItem

const f = reactive({ kw: '', status: '' as EnterpriseSectorStatus | '', source: '' as EnterpriseSource | '' })
/** 现在没有接口的几个筛选框绑的值，一直是空的 */
const none = ref('')

const rows = ref<EnterpriseListItem[]>([])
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
    const page = await listAdminEnterprises({
      keyword: f.kw.trim() || undefined,
      status: f.status || undefined,
      source: f.source || undefined,
      cursor: more ? nextCursor.value : undefined,
      pageSize: PAGE_SIZE,
    })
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

let timer: ReturnType<typeof setTimeout> | undefined
watch(
  () => f.kw,
  () => {
    clearTimeout(timer)
    timer = setTimeout(() => void load(), KEYWORD_DELAY_MS)
  },
)
watch(
  () => [f.status, f.source],
  () => {
    clearTimeout(timer)
    void load()
  },
)

function resetFilter(): void {
  f.kw = ''
  f.status = ''
  f.source = ''
}

onMounted(() => void load())
onBeforeUnmount(() => clearTimeout(timer))

defineExpose({ reload: () => load() })

/** “更多”里的状态操作：列表里没有“运营现在能做什么”，先取这家企业的操作面板，能做才打开填依据的弹窗 */
async function rowCommand(command: string, row: EnterpriseListItem): Promise<void> {
  if (command === 'ticket') {
    void router.push('/admin/audit')
    return
  }
  const action = command as EnterpriseOpsStatusAction
  let status
  try {
    status = (await getEnterpriseOpsPanel({ enterpriseId: row.enterpriseId })).status
  } catch {
    return
  }
  /* 列表上的状态可能已经旧了 */
  row.sectorStatus = status.sectorStatus
  const why = whyNotAvailable(status, action)
  if (why) {
    ElMessage.warning(`现在不能${STATUS_ACTIONS[action].button}：${why}`)
    return
  }
  openStatusOp({ enterpriseId: row.enterpriseId, name: row.name }, action, (next) => {
    row.sectorStatus = next.sectorStatus
    row.statusChangedAt = next.statusChangedAt
  })
}
</script>

<template>
  <div>
    <div class="filter-bar">
      <ElInput v-model="f.kw" placeholder="企业名称 / 企业编号" clearable style="width:240px"><template #prefix><ElIcon><Search /></ElIcon></template></ElInput>
      <ElSelect v-model="none" placeholder="所在省份" clearable disabled style="width:120px" title="按所在省份筛选现在没有接口" />
      <ElSelect v-model="none" placeholder="上架方式" clearable disabled style="width:160px" title="按上架方式筛选现在没有接口" />
      <ElSelect v-model="f.status" placeholder="板块状态" clearable style="width:110px"><ElOption v-for="p in STATUS_OPTIONS" :key="p.value" :label="p.label" :value="p.value" /></ElSelect>
      <ElSelect v-model="none" placeholder="质量评级" clearable disabled style="width:110px" title="按质量评级筛选现在没有接口" />
      <ElSelect v-model="none" placeholder="上传粒度" clearable disabled style="width:120px" title="按上传粒度筛选现在没有接口" />
      <ElSelect v-model="none" placeholder="价格上传" clearable disabled style="width:120px" title="按价格上传筛选现在没有接口" />
      <ElSelect v-model="f.source" placeholder="入驻来源" clearable style="width:140px"><ElOption v-for="p in SOURCE_OPTIONS" :key="p.value" :label="p.label" :value="p.value" /></ElSelect>
      <ElButton @click="resetFilter">重置</ElButton>
    </div>
    <ElTable v-loading="loading" :data="rows" size="small" border>
      <ElTableColumn label="企业" min-width="200">
        <template #default="{ row }">
          <div class="ent-name"><a href="javascript:;" @click="emit('open', item(row))"><b>{{ row.name }}</b></a><span>{{ row.enterpriseId }} · 编号 {{ NO_DATA }}</span></div>
        </template>
      </ElTableColumn>
      <ElTableColumn label="所在地" width="96"><template #default><span class="muted">{{ NO_DATA }}</span></template></ElTableColumn>
      <ElTableColumn label="上架方式" width="124"><template #default><span class="muted">{{ NO_DATA }}</span></template></ElTableColumn>
      <ElTableColumn label="板块状态" width="76">
        <template #default="{ row }"><span class="dot" :class="STATUS_DOT[item(row).sectorStatus]"></span>{{ STATUS_TEXT[item(row).sectorStatus] }}</template>
      </ElTableColumn>
      <ElTableColumn label="接入进度" width="100"><template #default><span class="muted">{{ NO_DATA }}</span></template></ElTableColumn>
      <ElTableColumn label="上传粒度" width="72"><template #default><span class="muted">{{ NO_DATA }}</span></template></ElTableColumn>
      <ElTableColumn label="价格上传" width="72"><template #default><span class="muted">{{ NO_DATA }}</span></template></ElTableColumn>
      <ElTableColumn label="质量评级" width="72" align="center"><template #default><span class="muted">{{ NO_DATA }}</span></template></ElTableColumn>
      <ElTableColumn label="关联集团" width="104">
        <template #default="{ row }"><span v-if="row.group">{{ row.group.name }}</span><span v-else class="muted">—</span></template>
      </ElTableColumn>
      <ElTableColumn label="入驻时间与来源" width="132">
        <template #default="{ row }">
          <span class="num">{{ dateText(row.joinedAt) }}</span>
          <div class="small" :style="{ color: sourceColor(row.source) }">{{ row.source ? SOURCE_TEXT[item(row).source!] : NO_DATA }}</div>
        </template>
      </ElTableColumn>
      <ElTableColumn label="操作" width="104" align="center">
        <template #default="{ row }">
          <ElButton link type="primary" @click="emit('open', item(row))">详情</ElButton>
          <ElDropdown trigger="click" @command="(c: string) => rowCommand(c, item(row))">
            <ElButton link type="primary">更多<ElIcon><ArrowDown /></ElIcon></ElButton>
            <template #dropdown>
              <ElDropdownMenu>
                <ElDropdownItem v-if="canOperate && row.sectorStatus === 'NORMAL'" command="PAUSE">暂停板块服务</ElDropdownItem>
                <ElDropdownItem v-if="canOperate && row.sectorStatus === 'PAUSED'" command="RESUME">恢复为正常</ElDropdownItem>
                <ElDropdownItem command="delist" disabled :title="WAITING.delist">从名录下架</ElDropdownItem>
                <ElDropdownItem command="ticket" divided>发起明细访问工单</ElDropdownItem>
              </ElDropdownMenu>
            </template>
          </ElDropdown>
        </template>
      </ElTableColumn>
      <template #empty>
        <div v-if="loading" class="empty-block">&nbsp;</div>
        <div v-else-if="failed" class="empty-block">企业列表没有取到，请稍后重试。<ElButton link type="primary" @click="load()">重新加载</ElButton></div>
        <div v-else-if="nextCursor" class="empty-block">这一批里没有符合条件的企业，点下面的“加载更多”继续找</div>
        <div v-else class="empty-block">没有符合条件的企业，请调整筛选条件</div>
      </template>
    </ElTable>
    <div class="tbl-foot">
      <span>已列出 {{ rows.length }} 家{{ nextCursor ? '，后面还有' : '' }}；企业名称按开头匹配。{{ WAITING.downstreamColumns }}列表只含状态、入驻来源与质量评级，不含任何销量、库存、价格数值。</span>
      <ElButton v-if="nextCursor" size="small" :loading="loadingMore" style="margin-left:12px;flex-shrink:0" @click="load(true)">加载更多</ElButton>
    </div>
  </div>
</template>

<style scoped src="./enterprises.css"></style>
