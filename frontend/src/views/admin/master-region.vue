<script setup lang="ts">
/* PG-O08 地区与仓库。原型见 docs/prototype/admin/master-region.html，页面规格见 docs/prd/07-page-specs.md。
 *
 * 行政区划（省 → 市 → 区县）只读，只能用“同步行政区划”整批更新；标准仓库的新增、编辑、合并直接生效，后端留痕。
 * 能改数据的是主数据管理员和超级管理员，运营专员只读（PRD 01 第 3.4 节“全品类主数据、地区与仓库”一行）：
 * 只读的人看不到改数据的按钮。这只是体验，真正拦的是后端。
 *
 * 接口给 null 的数（使用企业数、仓库映射率、待确认的映射数等）要等企业的仓库映射做出来才有，页面写“暂无”，不写 0。
 * “仓库映射待确认队列”“上游自定义销售大区”两块现在没有接口，区块照原型画出来，表格是空的并说明原因。 */
import { Check, Plus, Refresh, Search, View } from '@element-plus/icons-vue'
import { ElButton, ElCheckbox, ElDescriptions, ElDescriptionsItem, ElIcon, ElInput, ElMessage, ElTable, ElTableColumn, ElTag, ElTooltip, vLoading } from 'element-plus'
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { RouterLink } from 'vue-router'
import {
  getDisclosureNotice,
  getRegion,
  getRegionSummary,
  getWarehouseSummary,
  listRegionChangeLogs,
  listRegions,
  listWarehouses,
  type Region,
  type RegionChangeLog,
  type RegionDetail,
  type RegionSummary,
  type Warehouse,
  type WarehouseSummary,
} from '@/api/sdp-biz-api'
import AppLayout from '@/components/AppLayout.vue'
import StatCard from '@/components/StatCard.vue'
import { ROLE } from '@/config/roles'
import { useSessionStore } from '@/session/store'
import { fmt } from '@/utils/format'
import MergeDialog from './master-region/MergeDialog.vue'
import RegionSyncDialog from './master-region/RegionSyncDialog.vue'
import RegionSyncHistoryDialog from './master-region/RegionSyncHistoryDialog.vue'
import RegionTree from './master-region/RegionTree.vue'
import { DISCLOSURE_TEXT, LEVEL_NAMES, NO_DATA, countText, logObjectText, rateText, timeText, warehouseStatusTag } from './master-region/text'
import WarehouseDialog from './master-region/WarehouseDialog.vue'

const WAREHOUSE_PAGE = 50
const LOG_PAGE = 20
const KEYWORD_DELAY_MS = 300
/** 最小贡献企业数在参数中心里的编码 */
const PARAM_K = 'disclosure.k'

const session = useSessionStore()
const canEdit = computed(() => session.hasAnyRole([ROLE.OP_MASTER, ROLE.OP_SUPER]))

// ---------------------------------------------------------------- 指标卡

const regionSummary = ref<RegionSummary | null>(null)
const warehouseSummary = ref<WarehouseSummary | null>(null)
const summaryFailed = ref(false)

async function loadSummary(): Promise<void> {
  summaryFailed.value = false
  const [r, w] = await Promise.allSettled([getRegionSummary(), getWarehouseSummary()])
  if (r.status === 'fulfilled') regionSummary.value = r.value
  if (w.status === 'fulfilled') warehouseSummary.value = w.value
  summaryFailed.value = r.status === 'rejected' || w.status === 'rejected'
}

/** 指标卡的数值：还没取到、或者接口给 null 的，写成“—”（StatCard 把 null 当成被屏蔽，这里不是屏蔽） */
const cardValue = (n: number | null | undefined): number | string => (n === null || n === undefined ? '' : n)

// ---------------------------------------------------------------- 行政区划

const regions = ref<Region[]>([])
const regionsLoading = ref(false)
const regionsFailed = ref(false)
const sel = ref<Region | null>(null)
const detail = ref<RegionDetail | null>(null)
const detailLoading = ref(false)
const detailFailed = ref(false)
let detailSeq = 0

async function loadRegions(): Promise<void> {
  regionsLoading.value = true
  regionsFailed.value = false
  try {
    regions.value = (await listRegions()).items
    /* 选中的地区还在就留着（区县不在这份列表里，也留着），否则选第一个省级 */
    const current = sel.value
    const kept = current && (current.level === 'district' ? current : regions.value.find((r) => r.regionCode === current.regionCode))
    sel.value = kept || regions.value.find((r) => r.level === 'province') || null
  } catch {
    regionsFailed.value = true
  } finally {
    regionsLoading.value = false
  }
}

async function loadDetail(): Promise<void> {
  const region = sel.value
  const seq = ++detailSeq
  if (!region) {
    detail.value = null
    return
  }
  detailLoading.value = true
  detailFailed.value = false
  try {
    const d = await getRegion({ regionCode: region.regionCode })
    if (seq === detailSeq) detail.value = d
  } catch {
    if (seq === detailSeq) {
      detail.value = null
      detailFailed.value = true
    }
  } finally {
    if (seq === detailSeq) detailLoading.value = false
  }
}

const onSelect = (region: Region): void => {
  sel.value = region
}

// ---------------------------------------------------------------- 标准仓库库

const onlySel = ref(true)
const whKw = ref('')
const keyword = ref('')
const whRows = ref<Warehouse[]>([])
const whNext = ref<string | null>(null)
const whTruncated = ref(false)
const whLoading = ref(false)
const whFailed = ref(false)
let whSeq = 0
let keywordTimer: ReturnType<typeof setTimeout> | undefined

async function loadWarehouses(more = false): Promise<void> {
  const seq = ++whSeq
  /* 只看所选地区、但地区还没有选出来时先不取 */
  if (onlySel.value && !sel.value) {
    whRows.value = []
    whNext.value = null
    return
  }
  whLoading.value = true
  whFailed.value = false
  try {
    const page = await listWarehouses({
      ...(onlySel.value && sel.value ? { regionCode: sel.value.regionCode } : {}),
      ...(keyword.value ? { keyword: keyword.value } : {}),
      ...(more && whNext.value ? { cursor: whNext.value } : {}),
      pageSize: WAREHOUSE_PAGE,
    })
    if (seq !== whSeq) return
    whRows.value = more ? [...whRows.value, ...page.items] : page.items
    whNext.value = page.nextCursor
    whTruncated.value = page.keywordTruncated
  } catch {
    if (seq !== whSeq) return
    if (!more) {
      whRows.value = []
      whNext.value = null
    }
    whFailed.value = true
  } finally {
    if (seq === whSeq) whLoading.value = false
  }
}

watch(whKw, (now) => {
  clearTimeout(keywordTimer)
  keywordTimer = setTimeout(() => (keyword.value = now.trim()), now.trim() ? KEYWORD_DELAY_MS : 0)
})
onBeforeUnmount(() => clearTimeout(keywordTimer))

watch(
  () => sel.value?.regionCode,
  () => {
    void loadDetail()
    if (onlySel.value) void loadWarehouses()
  },
)
watch([onlySel, keyword], () => void loadWarehouses())

const whEmptyText = computed(() => {
  if (whFailed.value) return '标准仓库没有取到'
  if (keyword.value) return '没有名称、编码或别名对得上的标准仓库'
  return onlySel.value ? '所选地区暂无标准仓库' : '还没有标准仓库'
})

// ---------------------------------------------------------------- 变更日志

const logs = ref<RegionChangeLog[]>([])
const logsNext = ref<string | null>(null)
const logsLoading = ref(false)
const logsFailed = ref(false)

async function loadLogs(more = false): Promise<void> {
  logsLoading.value = true
  logsFailed.value = false
  try {
    const page = await listRegionChangeLogs({ pageSize: LOG_PAGE, ...(more && logsNext.value ? { cursor: logsNext.value } : {}) })
    logs.value = more ? [...logs.value, ...page.items] : page.items
    logsNext.value = page.nextCursor
  } catch {
    logsFailed.value = true
  } finally {
    logsLoading.value = false
  }
}

// ---------------------------------------------------------------- 披露门槛 k（口径说明里用）

const k = ref<string | null>(null)

/* k 是已向下游公示的当前值（需求 DN-52），不算秘密，运营后台里任何登录的人都能看（业务方 2026-12-04 确认，修订 OQ-466）；
 * 从公示值接口取，不经参数列表——参数列表对没有防反推参数权限的角色是空的，参数页也照旧进不去 */
async function loadK(): Promise<void> {
  try {
    /* 取不到只是说明里少一个数，不打扰人 */
    const notice = await getDisclosureNotice({ silent: true })
    k.value = notice.items.find((p) => p.code === PARAM_K)?.value ?? null
  } catch {
    k.value = null
  }
}

// ---------------------------------------------------------------- 弹窗

const whDlg = ref(false)
const editing = ref<Warehouse | null>(null)
const mergeDlg = ref(false)
const mergeSource = ref<Warehouse | null>(null)
const syncDlg = ref(false)
const historyDlg = ref(false)

function openWh(row: Warehouse | null): void {
  editing.value = row
  whDlg.value = true
}

function openMerge(row: Warehouse): void {
  mergeSource.value = row
  mergeDlg.value = true
}

/** 仓库变了以后，受影响的几块一起重新取 */
function refreshAfterChange(): void {
  void loadSummary()
  void loadDetail()
  void loadWarehouses()
  void loadLogs()
}

function inSelected(w: Warehouse): boolean {
  const region = sel.value
  if (!region) return false
  return [w.provinceCode, w.cityCode, w.districtCode].includes(region.regionCode)
}

function onSaved(w: Warehouse, created: boolean): void {
  if (!created) ElMessage.success('标准仓库已更新')
  else if (w.suspectedDuplicate) ElMessage.warning('标准仓库已新增。它的地址和同市另一个仓库基本一样，已标成“疑似重复”，确实是同一个仓库的请合并')
  else ElMessage.success('标准仓库已新增')
  /* 新建的仓库不在所选地区里时，改成看全部，免得建完在表里找不到 */
  if (created && onlySel.value && !inSelected(w)) onlySel.value = false
  refreshAfterChange()
}

function onSynced(): void {
  void loadRegions().then(() => loadDetail())
  void loadSummary()
  void loadLogs()
}

onMounted(() => {
  void loadSummary()
  void loadRegions()
  void loadLogs()
  void loadK()
  if (!onlySel.value) void loadWarehouses()
})
</script>

<template>
  <AppLayout desc="地区采用国家行政区划代码（省 → 市 → 区县）；钢贸多用第三方仓库，多家企业共用同一仓库，因此维护平台级标准仓库库，并把企业上传的仓库原文映射到标准仓库。">
    <template v-if="canEdit" #actions>
      <ElButton @click="syncDlg = true"><ElIcon><Refresh /></ElIcon>同步行政区划</ElButton>
      <ElButton type="primary" @click="openWh(null)"><ElIcon><Plus /></ElIcon>新增标准仓库</ElButton>
    </template>

    <div class="grid c5">
      <div class="stat">
        <div class="label">行政区划（国家标准代码）</div>
        <div class="value num">{{ regionSummary ? fmt(regionSummary.provinceCount) : '—' }}<span class="unit">省级</span></div>
        <div class="foot"><span>地级 <b>{{ regionSummary ? fmt(regionSummary.cityCount) : '—' }}</b></span><span>县级 <b>{{ regionSummary ? fmt(regionSummary.districtCount) : '—' }}</b></span><span>版本 {{ regionSummary ? regionSummary.version : '—' }}</span></div>
      </div>
      <StatCard label="标准仓库" :value="cardValue(warehouseSummary?.total)" unit="个" icon="House" tip="平台级标准仓库库：名称、地址、所在市"><span>启用 <b>{{ countText(warehouseSummary?.enabledCount) }}</b></span><span>疑似重复 <b>{{ countText(warehouseSummary?.suspectedCount) }}</b></span><span>停用 <b>{{ countText(warehouseSummary?.disabledCount) }}</b></span></StatCard>
      <StatCard label="仓库别名" :value="cardValue(warehouseSummary?.aliasCount)" unit="个" icon="CollectionTag" tip="每个标准仓库可维护多个别名，用于自动匹配企业上传的仓库原文"><span>仓库映射率 <b>{{ rateText(warehouseSummary?.mappingRate) }}</b></span></StatCard>
      <StatCard label="仓库映射待确认" :value="cardValue(warehouseSummary?.pendingMappingCount)" unit="项" icon="List"><span v-if="warehouseSummary && warehouseSummary.pendingMappingCount === null">企业的仓库映射上线后才有</span></StatCard>
      <StatCard label="上游自定义销售大区" value="" unit="个" icon="MapLocation" tip="各厂家自定义的省市分组，由上游维护，平台只读"><span>涉及购买主体 <b>{{ NO_DATA }}</b></span><span>不可用 <b>{{ NO_DATA }}</b></span></StatCard>
    </div>
    <div v-if="summaryFailed" class="small muted mb12">上面有指标没有取到。<ElButton link type="primary" size="small" @click="loadSummary">重试</ElButton></div>

    <div class="card">
      <div class="rg-wrap">
        <!-- 左：行政区划树 -->
        <RegionTree :regions="regions" :loading="regionsLoading" :failed="regionsFailed" :current="sel ? sel.regionCode : ''" @select="onSelect" @retry="loadRegions" />

        <!-- 右：地区详情 + 标准仓库库 -->
        <div>
          <div class="card-title" style="margin-bottom:10px">
            <span>{{ detail ? detail.fullName : sel ? sel.fullName : '—' }}<small>所选地区详情</small></span>
            <span class="right"><ElTag v-if="detail" size="small" :type="detail.status === 'enabled' ? 'success' : 'info'">{{ detail.status === 'enabled' ? '启用' : '停用' }}</ElTag><ElButton size="small" @click="historyDlg = true">区划变更记录</ElButton></span>
          </div>
          <div v-loading="detailLoading">
            <ElDescriptions :column="3" border size="small">
              <ElDescriptionsItem label="行政区划代码"><span v-if="detail" class="code">{{ detail.regionCode }}</span><template v-else>—</template></ElDescriptionsItem>
              <ElDescriptionsItem label="层级">{{ detail ? LEVEL_NAMES[detail.level] : '—' }}</ElDescriptionsItem>
              <ElDescriptionsItem label="上级">{{ (detail && detail.parentName) || '—' }}</ElDescriptionsItem>
              <ElDescriptionsItem label="在该地区有仓库的企业数"><template v-if="detail && detail.enterpriseCount !== null"><b class="num">{{ fmt(detail.enterpriseCount) }}</b> 家</template><template v-else>{{ detail ? NO_DATA : '—' }}</template></ElDescriptionsItem>
              <ElDescriptionsItem label="标准仓库数"><template v-if="detail"><b class="num">{{ fmt(detail.warehouseCount) }}</b> 个</template><template v-else>—</template></ElDescriptionsItem>
              <ElDescriptionsItem label="对上游披露">{{ detail ? DISCLOSURE_TEXT[detail.disclosure] : '—' }}</ElDescriptionsItem>
            </ElDescriptions>
          </div>
          <div v-if="detailFailed" class="small muted mt8">所选地区的详情没有取到。<ElButton link type="primary" size="small" @click="loadDetail">重试</ElButton></div>

          <div class="sec-title">
            <span>标准仓库库<small class="muted" style="font-weight:400;margin-left:8px">{{ onlySel ? (sel ? sel.name : '') + '范围内' : '全部' }} {{ whNext ? '已显示 ' + whRows.length : whRows.length }} 个</small></span>
            <ElCheckbox v-model="onlySel" size="small">只看所选地区</ElCheckbox>
            <ElInput v-model="whKw" size="small" placeholder="仓库名称 / 编码 / 别名" clearable style="width:200px" maxlength="32"><template #prefix><ElIcon><Search /></ElIcon></template></ElInput>
            <ElButton v-if="canEdit" size="small" type="primary" plain @click="openWh(null)"><ElIcon><Plus /></ElIcon>新增</ElButton>
          </div>
          <ElTable v-loading="whLoading" :data="whRows" size="small" border max-height="420" row-key="warehouseId">
            <ElTableColumn label="仓库名称" min-width="190"><template #default="{ row }"><div class="wh-name"><b>{{ row.name }}</b><span>{{ row.warehouseCode }}</span></div></template></ElTableColumn>
            <ElTableColumn prop="address" label="地址" min-width="200" />
            <ElTableColumn prop="cityName" label="所在市" width="84" />
            <ElTableColumn label="别名数" width="74" align="right"><template #default="{ row }"><ElTooltip :content="row.aliases.join('、')" :disabled="!row.aliases.length" placement="top"><span class="num" style="cursor:help;border-bottom:1px dashed #b0b9c6">{{ row.aliasCount }}</span></ElTooltip></template></ElTableColumn>
            <ElTableColumn label="使用企业数" width="96" align="right"><template #default="{ row }"><template v-if="row.enterpriseCount !== null"><span class="num">{{ row.enterpriseCount }}</span> 家</template><span v-else class="muted">{{ NO_DATA }}</span></template></ElTableColumn>
            <ElTableColumn label="状态" width="96"><template #default="{ row }"><ElTag size="small" :type="warehouseStatusTag(row as Warehouse).type">{{ warehouseStatusTag(row as Warehouse).text }}</ElTag></template></ElTableColumn>
            <ElTableColumn v-if="canEdit" label="操作" width="112" align="center">
              <template #default="{ row }"><ElButton link type="primary" @click="openWh(row as Warehouse)">编辑</ElButton><ElButton link type="primary" @click="openMerge(row as Warehouse)">合并</ElButton></template>
            </ElTableColumn>
            <template #empty>
              <!-- 还在取的时候留空：不写的话表格会自己写上“暂无数据” -->
              <div v-if="whLoading" class="empty-block">&nbsp;</div>
              <div v-else class="empty-block">{{ whEmptyText }}<template v-if="whFailed"><br><ElButton class="mt8" size="small" @click="loadWarehouses()">重试</ElButton></template><template v-else-if="onlySel"><br><ElButton class="mt8" size="small" @click="onlySel = false">查看全部</ElButton></template></div>
            </template>
          </ElTable>
          <div v-if="whNext || whTruncated" class="tbl-foot"><span><template v-if="whTruncated">对得上的仓库太多，只在前一部分里查找；请把关键字写得更具体，或者勾上“只看所选地区”。</template></span><ElButton v-if="whNext" link type="primary" :loading="whLoading" @click="loadWarehouses(true)">加载更多</ElButton></div>
          <div class="small muted mt8">“使用企业数”为在该仓库有库存或出库记录的企业计数。后台不展示任何企业在各仓库的库存量、出库量。</div>
        </div>
      </div>
    </div>

    <!-- 仓库映射待确认 -->
    <div class="card">
      <div class="card-title">
        <span>仓库映射待确认队列<small>企业上传的仓库原文无法高置信度匹配到标准仓库；待确认期间该仓库的数据不参与聚合</small></span>
        <span v-if="canEdit" class="right"><ElButton size="small" type="primary" disabled><ElIcon><Check /></ElIcon>批量确认（0）</ElButton></span>
      </div>
      <ElTable :data="[]" size="small" border class="note-table">
        <ElTableColumn type="selection" width="42" />
        <ElTableColumn label="企业上传的仓库原文" min-width="200" />
        <ElTableColumn label="企业填报的所在市" width="140" />
        <ElTableColumn label="出现企业数" width="100" align="right" />
        <ElTableColumn label="推荐标准仓库" min-width="230" />
        <ElTableColumn label="置信度" width="90" align="right" />
        <ElTableColumn label="操作" width="200" align="center" />
        <template #empty><div class="empty-block">企业的仓库映射还没有上线。上线以后，匹配不上标准仓库的仓库原文会列在这里等待确认。</div></template>
      </ElTable>
      <div class="tbl-foot"><span>确认后原文写入该标准仓库的别名库，相关数据自动回补并参与聚合。日汇总模式的企业可只报仓库所在市、不报仓库名称，这类数据直接按行政区划代码归属，不进入本队列。</span></div>
    </div>

    <div class="grid c-3-2">
      <!-- 上游自定义销售大区 -->
      <div class="card">
        <div class="card-title"><span>上游自定义销售大区<small>由各上游维护，平台只读</small></span><span class="right"><ElTag size="small" type="info"><ElIcon style="vertical-align:-2px"><View /></ElIcon> 只读</ElTag></span></div>
        <ElTable :data="[]" size="small" border class="note-table">
          <ElTableColumn label="购买主体" width="110" />
          <ElTableColumn label="大区名称" width="150" />
          <ElTableColumn label="包含的省、市" min-width="190" />
          <ElTableColumn label="状态" min-width="150" />
          <template #empty><div class="empty-block">上游的自定义销售大区还没有上线。上线以后，各厂家建的大区会列在这里。</div></template>
        </ElTable>
        <div class="tip-box blue small mt12">各厂家的大区划分不同，自定义销售大区（省、市的分组）由上游自行创建和维护，平台不代为修改。<b>销售大区只出到品名，品名以下（规格、壁厚、材质等）不按大区出数；大区怎么划不加限制</b>，可以含整省，也可以含个别地级市，可以改（业务方 2026-12-01 定稿；以后放开分省、分市的规格明细，销售大区仍只到品名）。品名这一级：大区视为新的层级成员，<b>按分组整体做披露判定</b>：大区内贡献企业数仍受 {{ k ? 'k = ' + k + ' ' : '最小贡献企业数' }}门槛与优势度约束；同一上游的两个大区若只相差少量成员，差集须同样满足门槛，否则后创建的大区不可用。</div>
      </div>
      <!-- 地区口径 -->
      <div class="card">
        <div class="card-title"><span>地区口径说明</span></div>
        <ul class="cal-list">
          <li><b>销量</b>：默认按<b>出库仓库所在地</b>统计（必填、最可靠），上游可切换为按<b>流向地</b>统计（选填，填报率计入质量评分）。</li>
          <li><b>库存</b>：按<b>仓库所在地</b>统计。</li>
          <li><b>最细粒度</b>：对上游最细到<b>地级市</b>；区县只用于仓库地址归属。样本稀疏的品类可配置为到省，见 <RouterLink to="/admin/master-category">全品类主数据工作台</RouterLink>。</li>
          <li>企业注册地不作为统计口径，仅用于名录展示。</li>
          <li>行政区划采用国家标准代码；直辖市按“省级 + 市辖区”处理。</li>
        </ul>
        <div class="tip-box small mt12">仓库所在地反映渠道库存分布，流向地反映终端需求分布。钢材跨市、跨省销售普遍，两种口径的结果差异可能很大，上游厂家端页面固定显示当前口径。</div>
      </div>
    </div>

    <div class="card">
      <div class="card-title"><span>变更日志<small>地区与仓库主数据的增删改、合并、启停全部留痕</small></span></div>
      <ElTable v-loading="logsLoading" :data="logs" size="small" border row-key="logId">
        <ElTableColumn label="时间" width="140"><template #default="{ row }">{{ timeText(row.occurredAt) }}</template></ElTableColumn>
        <ElTableColumn prop="operatorName" label="操作人" width="90" />
        <ElTableColumn label="对象" width="200"><template #default="{ row }">{{ logObjectText(row as RegionChangeLog) }}</template></ElTableColumn>
        <ElTableColumn prop="content" label="变更内容" min-width="320" />
        <ElTableColumn label="影响评估" min-width="220"><template #default="{ row }">{{ row.impact ?? '无' }}</template></ElTableColumn>
        <template #empty>
          <div v-if="logsLoading" class="empty-block">&nbsp;</div>
          <div v-else class="empty-block">{{ logsFailed ? '变更日志没有取到' : '还没有变更记录' }}<template v-if="logsFailed"><br><ElButton class="mt8" size="small" @click="loadLogs()">重试</ElButton></template></div>
        </template>
      </ElTable>
      <div v-if="logsNext" class="tbl-foot"><span></span><ElButton link type="primary" :loading="logsLoading" @click="loadLogs(true)">加载更多</ElButton></div>
    </div>

    <WarehouseDialog v-model="whDlg" :warehouse="editing" :regions="regions" @saved="onSaved" />
    <MergeDialog v-model="mergeDlg" :source="mergeSource" @merged="refreshAfterChange" />
    <RegionSyncDialog v-model="syncDlg" @applied="onSynced" />
    <RegionSyncHistoryDialog v-model="historyDlg" />
  </AppLayout>
</template>

<style scoped>
.rg-wrap { display: grid; grid-template-columns: 272px minmax(0, 1fr); gap: 16px; align-items: start; }
.sec-title { font-size: 14px; font-weight: 600; margin: 18px 0 10px; display: flex; align-items: center; justify-content: space-between; gap: 10px; }
.sec-title::before { content: ""; width: 3px; height: 14px; background: var(--el-color-primary); border-radius: 2px; margin-right: 8px; }
.sec-title > span:first-child { flex: 1; }
.wh-name b { font-weight: 600; }
.wh-name span { display: block; font-size: 12px; color: var(--stp-sub); margin-top: 2px; }
/* 两张暂时没有数据的表：空状态里是一段说明，按正常的行距排，不要 Element Plus 给单行文字用的 60px 行高 */
.note-table :deep(.el-table__empty-text) { width: auto; max-width: 80%; line-height: 1.7; }
.cal-list { margin: 0; padding-left: 18px; font-size: 13px; line-height: 2; color: #4a5568; }
</style>
