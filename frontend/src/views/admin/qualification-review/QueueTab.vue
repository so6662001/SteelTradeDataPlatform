<script setup lang="ts">
/* “资格申请”页签：四个筛选、申请列表、表下面的认定口径，照原型。
 * 筛选交给接口做（状态、种类、钢材非钢材、企业名称）；列表是键集翻页，“加载更多”。
 * 原型筛选条右边的“原型展示 N 项示例”是原型对自己示例数据的说明，不做。
 * “资格变更”的申请（增加资格大类，随可见范围变更单来的）只带要增加的大类，没有品牌。 */
import { WarningFilled } from '@element-plus/icons-vue'
import { ElButton, ElIcon, ElInput, ElOption, ElSelect, ElTable, ElTableColumn, ElTag, vLoading } from 'element-plus'
import { onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { listAdminQualificationApplications, type QualificationApplicationListItem, type QualificationApplicationStatus, type QualificationApplicationType } from '@/api/sdp-biz-api'
import { APP_STATUS_OPTIONS, APP_STATUS_TAG, APP_STATUS_TEXT, APP_TYPE_OPTIONS, APP_TYPE_TEXT, actionText, brandNames, reviewersText, timeText, waitText } from './text'

const PAGE_SIZE = 20
const KEYWORD_DELAY_MS = 300

defineProps<{ canOperate: boolean }>()
const emit = defineEmits<{ open: [row: QualificationApplicationListItem] }>()

/** 表格插槽里的行没有类型，这里认回来 */
const item = (row: unknown): QualificationApplicationListItem => row as QualificationApplicationListItem

const f = reactive<{ status: QualificationApplicationStatus | ''; type: QualificationApplicationType | ''; kind: 'steel' | 'ns' | ''; kw: string }>({ status: '', type: '', kind: '', kw: '' })

const rows = ref<QualificationApplicationListItem[]>([])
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
    const page = await listAdminQualificationApplications({
      status: f.status || undefined,
      type: f.type || undefined,
      /* 点清除按钮以后下拉框给的是 undefined，不是空串 */
      steel: f.kind ? f.kind === 'steel' : undefined,
      keyword: f.kw.trim() || undefined,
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
  () => [f.status, f.type, f.kind],
  () => {
    clearTimeout(timer)
    void load()
  },
)

onMounted(() => void load())
onBeforeUnmount(() => clearTimeout(timer))

defineExpose({ reload: () => load() })
</script>

<template>
  <div>
    <div class="filter-bar">
      <ElSelect v-model="f.status" clearable placeholder="全部状态" style="width:130px"><ElOption v-for="s in APP_STATUS_OPTIONS" :key="s.value" :label="s.label" :value="s.value" /></ElSelect>
      <ElSelect v-model="f.type" clearable placeholder="全部类型" style="width:130px"><ElOption v-for="s in APP_TYPE_OPTIONS" :key="s.value" :label="s.label" :value="s.value" /></ElSelect>
      <ElSelect v-model="f.kind" clearable placeholder="钢材 / 非钢材" style="width:140px"><ElOption label="钢材" value="steel" /><ElOption label="非钢材" value="ns" /></ElSelect>
      <ElInput v-model="f.kw" placeholder="企业名称" clearable style="width:200px" />
    </div>
    <ElTable v-loading="loading" :data="rows" size="default">
      <ElTableColumn label="申请企业" min-width="230">
        <template #default="{ row }"><b style="font-weight:500">{{ item(row).application.enterpriseName }}</b><div class="small muted num">{{ item(row).application.applicationNo }} · {{ APP_TYPE_TEXT[item(row).application.type] }}</div></template>
      </ElTableColumn>
      <ElTableColumn label="申报的资格品类" min-width="180">
        <template #default="{ row }">
          <span v-for="c in item(row).application.categories" :key="c.categoryCode" class="unit-pill" :class="{ ns: !c.steel }" style="margin:0 4px 2px 0">{{ c.name }}</span>
          <div v-if="item(row).application.type === 'CHANGE'" class="small muted">在已登记的资格大类之外，申请增加</div>
        </template>
      </ElTableColumn>
      <ElTableColumn label="申报的品牌" width="130"><template #default="{ row }">{{ brandNames(item(row).application.brands) }}</template></ElTableColumn>
      <ElTableColumn label="提交时间" width="140">
        <template #default="{ row }"><span class="num">{{ timeText(item(row).application.submittedAt) }}</span><div class="small muted">{{ waitText(item(row).application) }}</div></template>
      </ElTableColumn>
      <ElTableColumn label="系统提示" min-width="200">
        <template #default="{ row }">
          <div v-for="h in item(row).hints" :key="h" class="flag"><ElIcon style="vertical-align:-2px"><WarningFilled /></ElIcon> {{ h }}</div>
          <span v-if="!item(row).hints.length" class="muted">—</span>
        </template>
      </ElTableColumn>
      <ElTableColumn label="状态" width="150">
        <template #default="{ row }">
          <ElTag size="small" :type="APP_STATUS_TAG[item(row).application.status]" effect="plain" disable-transitions>{{ APP_STATUS_TEXT[item(row).application.status] }}</ElTag>
          <div v-if="reviewersText(item(row).application)" class="small muted">{{ reviewersText(item(row).application) }}</div>
        </template>
      </ElTableColumn>
      <ElTableColumn label="操作" width="90">
        <template #default="{ row }"><ElButton link type="primary" @click="emit('open', item(row))">{{ canOperate ? actionText(item(row).application) : '查看' }}</ElButton></template>
      </ElTableColumn>
      <template #empty>
        <div v-if="loading">&nbsp;</div>
        <div v-else-if="failed">申请列表没有取到，请稍后重试。<ElButton link type="primary" @click="load()">重新加载</ElButton></div>
        <div v-else-if="nextCursor">这一批里没有符合条件的申请，点下面的“加载更多”继续找</div>
        <div v-else>{{ f.status || f.type || f.kind || f.kw.trim() ? '没有符合条件的申请，请调整筛选条件' : '还没有厂家资格申请' }}</div>
      </template>
    </ElTable>
    <div v-if="nextCursor" class="more-row"><ElButton size="small" :loading="loadingMore" @click="load(true)">加载更多</ElButton></div>
    <div class="small muted mt8">只做贸易的企业、资讯机构不具备购买资格；委托他人生产、自己没有生产场所的品牌方一期不纳入。生产兼做贸易的按生产主体认定，贸易业务走下游身份。<span class="ex-tag" style="margin-left:4px">认定口径待业务方确认</span></div>
  </div>
</template>

<style scoped src="./qualification-review.css"></style>
