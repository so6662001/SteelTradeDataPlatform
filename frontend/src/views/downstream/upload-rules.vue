<script setup lang="ts">
/* PG-D04 上传条件规则。原型见 docs/prototype/downstream/upload-rules.html，页面规格见 docs/prd/07-page-specs.md。
 *
 * 由经销企业自己决定哪些数据上传：销售、库存各一份规则，改了先存成草稿，试算以后才能保存成新版本（SM-09）。
 * 能进这一页的是企业管理员、数据管理员、接口对接员；能改的只有前两个（PRD 01 第 3.4 节“上传条件规则”一行），
 * 接口对接员只看。按钮按登录态里的角色显示，这只是体验，真正拦的是后端。
 *
 * 规则放在后端：添加、删除、套用模板、放弃修改都是把整份条件交给“存草稿”的接口，再把这种数据类型现在的样子取回来。
 * 没有“放弃草稿”的接口，放弃修改是把草稿换回现在执行的条件。
 *
 * 和原型不一样、照后端做的（都还在等业务方确认）：
 *   - 销售、库存各排各的版本号（OQ-332），所以“当前生效版本”和版本历史跟着页签换；
 *   - 有待生效的版本时要先撤销它才能再改（OQ-333），不自动顶掉；撤销以后它的内容回到草稿；
 *   - 回滚是按那个版本的内容生成草稿，试算、保存以后才是新版本（SM-09）；
 *   - 品名、材质没有可选项的来源（OQ-337），自己填编码；仓库是企业自己的编码，也自己填。
 * 契约里现在没有的：来源系统每天大约上传多少、昨日被规则过滤的条数、上传样例文件试算。位置留着，写“—”或点不了。 */
import { CircleCheckFilled, DataAnalysis, Files, Plus } from '@element-plus/icons-vue'
import { ElAlert, ElButton, ElIcon, ElMessage, ElMessageBox, ElRadioButton, ElRadioGroup } from 'element-plus'
import { computed, onMounted, reactive, ref } from 'vue'
import {
  cancelDownstreamUploadRuleVersion,
  getDownstreamUploadRule,
  listDownstreamUploadRuleDimensions,
  listDownstreamUploadRuleVersions,
  listDownstreamUploadSettingGrains,
  putDownstreamUploadRuleDraft,
  rollbackDownstreamUploadRuleVersion,
  type UploadRuleCondition,
  type UploadRuleConditionInput,
  type UploadRuleDataType,
  type UploadRuleDimensions,
  type UploadRuleOverview,
  type UploadRuleVersion,
} from '@/api/sdp-downstream-api'
import AppLayout from '@/components/AppLayout.vue'
import { ROLE } from '@/config/roles'
import { useSessionStore } from '@/session/store'
import AddDialog, { type AddPreset } from './upload-rules/AddDialog.vue'
import HistoryCard from './upload-rules/HistoryCard.vue'
import { NO_OPTIONS, loadRuleOptions, type RuleOptions } from './upload-rules/options'
import PageLink from './upload-rules/PageLink.vue'
import RuleCard, { type SourceView } from './upload-rules/RuleCard.vue'
import SideCards from './upload-rules/SideCards.vue'
import TemplateCard, { type RuleTemplate } from './upload-rules/TemplateCard.vue'
import { COVER_ALERT_PCT, DATA_TYPES, GRAIN_NAME, NO_DATA, TYPE_NAME, conditionKey, diffText, dimMapOf, inputOf, slotKey, timeText, versionName } from './upload-rules/text'
import TrialDialog from './upload-rules/TrialDialog.vue'
import './upload-rules/upload-rules.css'

const session = useSessionStore()
const canOperate = computed(() => session.hasAnyRole([ROLE.DN_ADMIN, ROLE.DN_DATA]))

const VERSION_PAGE_SIZE = 20

// ---------------------------------------------------------------- 两种数据类型各自的规则、能用的条件、版本历史

interface TypeState {
  overview: UploadRuleOverview | null
  loading: boolean
  failed: boolean
  dimensions: UploadRuleDimensions | null
  versions: UploadRuleVersion[]
  nextCursor: string | undefined
  versionsLoading: boolean
  versionsFailed: boolean
}

const blank = (): TypeState => ({ overview: null, loading: false, failed: false, dimensions: null, versions: [], nextCursor: undefined, versionsLoading: false, versionsFailed: false })
const state = reactive<Record<UploadRuleDataType, TypeState>>({ SALES: blank(), INVENTORY: blank() })
const seq: Record<UploadRuleDataType, { overview: number; versions: number }> = { SALES: { overview: 0, versions: 0 }, INVENTORY: { overview: 0, versions: 0 } }

const dtype = ref<UploadRuleDataType>('SALES')
const cur = computed(() => state[dtype.value])

async function loadOverview(t: UploadRuleDataType): Promise<void> {
  const mine = ++seq[t].overview
  const s = state[t]
  s.loading = true
  s.failed = false
  try {
    /* 没有权限（1102）照统一的办法转到无权限页；别的错误由请求层提示，卡片里写“没有取到”并给重新加载 */
    const got = await getDownstreamUploadRule({ dataType: t })
    if (mine !== seq[t].overview) return
    s.overview = got
  } catch {
    if (mine !== seq[t].overview) return
    s.overview = null
    s.failed = true
  } finally {
    if (mine === seq[t].overview) s.loading = false
  }
}

async function loadDimensions(t: UploadRuleDataType): Promise<void> {
  try {
    state[t].dimensions = await listDownstreamUploadRuleDimensions({ dataType: t }, { silent: true })
  } catch {
    /* 取不到时条件照样读得出来（名称用页面自己记的），只是添加不了条件 */
    state[t].dimensions = null
  }
}

async function loadVersions(t: UploadRuleDataType, more = false): Promise<void> {
  const mine = ++seq[t].versions
  const s = state[t]
  s.versionsLoading = true
  s.versionsFailed = false
  try {
    const page = await listDownstreamUploadRuleVersions({ dataType: t, pageSize: VERSION_PAGE_SIZE, cursor: more ? s.nextCursor : undefined }, { silent: true })
    if (mine !== seq[t].versions) return
    s.versions = more ? [...s.versions, ...page.items] : page.items
    s.nextCursor = page.nextCursor
  } catch {
    if (mine !== seq[t].versions) return
    if (!more) s.versions = []
    s.versionsFailed = true
  } finally {
    if (mine === seq[t].versions) s.versionsLoading = false
  }
}

const reload = (t: UploadRuleDataType): Promise<void[]> => Promise.all([loadOverview(t), loadVersions(t)])

// ---------------------------------------------------------------- 来源系统、可选项

const sources = ref<SourceView[]>([])
const src = ref('')
const options = ref<RuleOptions>(NO_OPTIONS)

async function loadSources(): Promise<void> {
  try {
    /* 上传粒度是“上传设置”的数据，这里只用它说明每个条件在哪里执行；取不到就不列来源系统，不单独提示 */
    const list = await listDownstreamUploadSettingGrains({ env: 'PROD' }, { silent: true })
    sources.value = list.items.map((g) => ({
      code: g.sourceSystem,
      name: g.sourceSystemName,
      grainName: GRAIN_NAME[g.grain],
      daily: g.grain === 'DAILY_SUMMARY',
      since: g.grain === 'DAILY_SUMMARY' ? g.grainEffectiveFrom : '',
    }))
  } catch {
    sources.value = []
  }
  if (!sources.value.some((s) => s.code === src.value)) src.value = sources.value[0]?.code ?? ''
}

onMounted(() => {
  for (const t of DATA_TYPES) {
    void reload(t)
    void loadDimensions(t)
  }
  void loadSources()
  /* 可选项只有添加条件、套用模板时用，只看的角色不取（接口对接员也没有那几个接口的权限） */
  if (canOperate.value) void loadRuleOptions().then((got) => (options.value = got))
})

const curSource = computed(() => sources.value.find((s) => s.code === src.value) ?? null)
const dailySources = computed(() => sources.value.filter((s) => s.daily).map((s) => s.code))

// ---------------------------------------------------------------- 现在页面上的规则

const overview = computed(() => cur.value.overview)
const effective = computed(() => overview.value?.effective ?? null)
const pending = computed(() => overview.value?.pending ?? null)
const dims = computed(() => dimMapOf(cur.value.dimensions?.items))
const nonSteelOnly = computed(() => cur.value.dimensions?.nonSteelOnly === true)

/** 页面上列的条件：草稿，没有草稿是待生效的版本，再没有是现在执行的版本 */
const listOf = (o: UploadRuleOverview | null): UploadRuleCondition[] => o?.draft?.conditions ?? o?.pending?.conditions ?? o?.effective?.conditions ?? []
const list = computed(() => listOf(overview.value))

const changed = (t: UploadRuleDataType): { added: number; removed: number } => ({ added: state[t].overview?.draftAdded.length ?? 0, removed: state[t].overview?.draftRemoved.length ?? 0 })
const typeDirty = (t: UploadRuleDataType): boolean => changed(t).added + changed(t).removed > 0
const dirty = computed(() => DATA_TYPES.some(typeDirty))
const dirtyText = computed(() => DATA_TYPES.filter(typeDirty).map((t) => `${TYPE_NAME[t]}规则${diffText(changed(t).added, changed(t).removed)}`).join('；'))

/** 有待生效的版本时改不了（后端 3965）：说明原因和怎么办 */
const locked = computed(() => {
  const p = pending.value
  if (!p) return ''
  return `${versionName(p)} 待生效，将于 ${timeText(p.effectiveAt)} 生效，在此之前${effective.value ? `仍按 ${versionName(effective.value)} 执行` : '仍是全量上传'}。要再修改${TYPE_NAME[dtype.value]}规则，先在版本历史里撤销它。`
})
const editBlocked = computed(() => locked.value || (cur.value.failed || !overview.value ? `${TYPE_NAME[dtype.value]}规则没有取到` : ''))

const busy = ref(false)

/** 把整份条件存成草稿，再取回这种数据类型现在的样子。存不了（后端的提示由请求层统一给）返回 false */
async function putDraft(t: UploadRuleDataType, conditions: UploadRuleConditionInput[]): Promise<boolean> {
  busy.value = true
  try {
    await putDownstreamUploadRuleDraft({ dataType: t, conditions })
    await loadOverview(t)
    return true
  } catch {
    /* 多半是别处已经改过（比如刚保存出一个待生效的版本）：重新取一遍 */
    void loadOverview(t)
    return false
  } finally {
    busy.value = false
  }
}

// ---------------------------------------------------------------- 添加、删除、放弃修改

const addOpen = ref(false)
const addPreset = ref<AddPreset | null>(null)

function openAdd(preset: AddPreset | null = null): void {
  addPreset.value = preset
  addOpen.value = true
}

async function onAdd(condition: UploadRuleConditionInput, replaceAll: boolean): Promise<void> {
  const t = dtype.value
  const replaced = !replaceAll && list.value.some((c) => slotKey(c) === slotKey(condition))
  /* 替换的留在原来的位置 */
  const next = replaceAll ? [condition] : replaced ? list.value.map((c) => (slotKey(c) === slotKey(condition) ? condition : inputOf(c))) : [...list.value.map(inputOf), condition]
  if (!(await putDraft(t, next))) return
  addOpen.value = false
  ElMessage({ message: replaceAll ? '已套用模板，请试算后保存' : replaced ? '条件已替换，保存前需试算' : '条件已添加到规则草稿，保存前需试算', type: 'success' })
}

async function remove(condition: UploadRuleCondition): Promise<void> {
  await putDraft(dtype.value, list.value.filter((c) => conditionKey(c) !== conditionKey(condition)).map(inputOf))
}

/** 放弃修改：没有“放弃草稿”的接口，把改过的那种（或两种）草稿换回现在执行的条件 */
async function discard(): Promise<void> {
  let ok = true
  for (const t of DATA_TYPES.filter(typeDirty)) ok = (await putDraft(t, (state[t].overview?.effective?.conditions ?? []).map(inputOf))) && ok
  if (ok) ElMessage({ message: '已放弃未保存的修改', type: 'info' })
}

// ---------------------------------------------------------------- 规则模板

const BUILD_CATEGORY = 'CONSTRUCTION_STEEL'

const templates = computed<RuleTemplate[]>(() => {
  const brands = options.value.profileBrands ?? []
  const out: RuleTemplate[] = [{ key: 'all', title: '全量上传', desc: '不设任何条件，全部销售与库存数据上传。数据最完整，可获得的行业对标数据范围最大。' }]
  /* 只经营非钢材的企业没有建筑钢材 */
  if (!nonSteelOnly.value) out.push({ key: 'build', title: '仅建材', desc: '只上传大类为建筑钢材的数据（螺纹钢、盘螺、高线）。' })
  out.push({
    key: 'brand',
    title: '仅指定品牌',
    desc: brands.length ? `只上传指定品牌的数据。套用后默认为本企业代理品牌：${brands.map((b) => b.label).join('、')}。` : '只上传指定品牌的数据。套用时选择品牌。',
  })
  out.push({ key: 'wh', title: '仅指定仓库', desc: '只上传指定仓库的数据。套用时填写仓库编码，可再调整。' })
  return out
})

function tplScroll(): void {
  document.getElementById('tpl-card')?.scrollIntoView?.({ behavior: 'smooth', block: 'center' })
}

async function applyTemplate(t: RuleTemplate): Promise<void> {
  const type = dtype.value
  try {
    await ElMessageBox.confirm(`套用模板“${t.title}”将替换当前${TYPE_NAME[type]}规则草稿中的全部条件。套用后不会立即生效，仍需试算并保存。`, '套用规则模板', { confirmButtonText: '套用', cancelButtonText: '取消', type: 'warning' })
  } catch {
    return
  }
  const brands = options.value.profileBrands ?? []
  let conditions: UploadRuleConditionInput[]
  if (t.key === 'all') conditions = []
  else if (t.key === 'build') conditions = [{ mode: 'INCLUDE', dim: 'CATEGORY', op: 'IN', values: [BUILD_CATEGORY], labels: [options.value.categories?.find((c) => c.value === BUILD_CATEGORY)?.label ?? '建筑钢材'] }]
  else if (t.key === 'brand' && brands.length) conditions = [{ mode: 'INCLUDE', dim: 'MILL', op: 'IN', values: brands.map((b) => b.value), labels: brands.map((b) => b.label) }]
  else {
    /* 仓库是企业自己的编码，没有清单可以默认；画像里没有代理品牌时品牌也一样：打开添加条件的窗口填，确认后整份替换 */
    openAdd({ title: `套用模板：${t.title}`, mode: 'INCLUDE', dim: t.key === 'brand' ? 'MILL' : 'WAREHOUSE', replaceAll: true })
    return
  }
  if (await putDraft(type, conditions)) ElMessage({ message: `已套用模板“${t.title}”，请试算后保存`, type: 'success' })
}

// ---------------------------------------------------------------- 试算并保存

const trialOpen = ref(false)
const coverAlert = ref(false)

function openTrial(): void {
  if (!dirty.value) {
    ElMessage({ message: '规则没有修改，无需保存', type: 'info' })
    return
  }
  /* 改的是另一种数据类型的规则：换到那个页签上去试算 */
  if (!typeDirty(dtype.value)) dtype.value = DATA_TYPES.find(typeDirty) as UploadRuleDataType
  trialOpen.value = true
}

function onSaved(version: UploadRuleVersion, pct: number | null): void {
  void reload(version.dataType)
  if (pct !== null && pct >= COVER_ALERT_PCT) coverAlert.value = true
}

// ---------------------------------------------------------------- 回滚、撤销待生效的版本

async function rollback(v: UploadRuleVersion): Promise<void> {
  const name = versionName(v)
  try {
    await ElMessageBox.confirm(
      `将以 ${name} 的规则内容生成${TYPE_NAME[v.dataType]}规则的草稿${typeDirty(v.dataType) ? '，现在没有保存的修改会被替换' : ''}。草稿试算并保存以后才生成新版本、才会生效。回滚只影响生效后上传的数据，已上传的历史数据不变。`,
      `回滚到 ${name}`,
      { confirmButtonText: '确认回滚', cancelButtonText: '取消', type: 'warning' },
    )
  } catch {
    return
  }
  busy.value = true
  try {
    await rollbackDownstreamUploadRuleVersion({ versionId: v.versionId })
    await loadOverview(v.dataType)
    ElMessage({ message: `已按 ${name} 的内容生成草稿，请试算后保存`, type: 'success' })
  } catch {
    void reload(v.dataType)
  } finally {
    busy.value = false
  }
}

async function cancelPending(v: UploadRuleVersion): Promise<void> {
  const name = versionName(v)
  const active = state[v.dataType].overview?.effective
  try {
    await ElMessageBox.confirm(`撤销后 ${name} 不会生效，${active ? `继续按 ${versionName(active)} 执行` : '继续全量上传'}。它的内容会留在草稿里，可以接着改，也可以放弃修改。`, '撤销待生效版本', { confirmButtonText: '确认撤销', cancelButtonText: '取消', type: 'warning' })
  } catch {
    return
  }
  busy.value = true
  try {
    await cancelDownstreamUploadRuleVersion({ versionId: v.versionId })
    coverAlert.value = false
    await reload(v.dataType)
    ElMessage({ message: `${name} 已撤销`, type: 'success' })
  } catch {
    /* 多半是刚好到了生效时间（3966）或者已经被别人撤销：重新取一遍 */
    void reload(v.dataType)
  } finally {
    busy.value = false
  }
}
</script>

<template>
  <AppLayout desc="由本企业决定哪些数据上传。规则在 ERP 端和平台入口各执行一次：不符合规则的数据不落盘，平台只记录被过滤的条数。每次修改都要先试算，再生成新版本。">
    <template v-if="canOperate" #actions>
      <ElButton @click="tplScroll"><ElIcon><Files /></ElIcon>规则模板</ElButton>
      <ElButton :disabled="!!editBlocked || busy" :title="editBlocked" @click="openAdd()"><ElIcon><Plus /></ElIcon>添加条件</ElButton>
      <ElButton type="primary" :disabled="!dirty || busy" @click="openTrial"><ElIcon><DataAnalysis /></ElIcon>试算并保存</ElButton>
    </template>

    <div class="card" data-block="overview">
      <div class="row" style="align-items:stretch;flex-wrap:nowrap;gap:16px">
        <div class="src-pick">
          <div v-for="s in sources" :key="s.code" class="option-card" :class="{ on: src === s.code }" :data-source="s.code" @click="src = s.code">
            <b><span class="code">{{ s.code }}</span> {{ s.name }}</b>
            <span>{{ s.grainName }}{{ s.since ? `（自 ${s.since} 业务日期起）` : '' }}</span>
            <ElIcon v-if="src === s.code" class="check"><CircleCheckFilled /></ElIcon>
          </div>
          <div v-if="!sources.length" class="small muted" data-role="no-sources" style="align-self:center">还没有来源系统（或上传粒度没有取到）。在“ERP 接口接入”创建应用以后，这里可以按来源系统看每个条件在哪里执行。</div>
        </div>
        <div class="ver-box" data-role="version">
          <div>当前生效版本 <span class="v num">{{ versionName(effective) }}</span></div>
          <div v-if="effective" class="muted small">生效时间 {{ timeText(effective.effectiveAt) }} · 修改人 {{ effective.editedByName ?? NO_DATA }}</div>
          <div v-else-if="overview" class="muted small">{{ TYPE_NAME[dtype] }}规则还没有保存过，现在是全量上传</div>
          <div v-if="pending" class="small" style="color:#d48806" data-role="pending">{{ versionName(pending) }} 待生效，将于 {{ timeText(pending.effectiveAt) }} 生效</div>
        </div>
      </div>
      <div class="row between mt12">
        <ElRadioGroup v-model="dtype">
          <ElRadioButton value="SALES">销售数据规则</ElRadioButton>
          <ElRadioButton value="INVENTORY">库存数据规则</ElRadioButton>
        </ElRadioGroup>
        <span class="small muted">规则按数据类型分别配置，对本企业全部来源系统统一生效；选择来源系统可查看该粒度下每个条件在哪里执行。</span>
      </div>
    </div>

    <ElAlert v-if="coverAlert" type="warning" show-icon data-role="cover-alert" @close="coverAlert = false">
      <template #title>本次规则变更使上传覆盖范围明显变化。厂家在名录中看到的“数据覆盖声明”应与实际一致，请同步更新。<PageLink page="visibility">去更新覆盖声明 ›</PageLink></template>
    </ElAlert>

    <div class="grid c-2-1">
      <RuleCard
        :data-type="dtype"
        :source="curSource"
        :list="list"
        :added="overview?.draftAdded ?? []"
        :dims="dims"
        :dirty="dirty"
        :dirty-text="dirtyText"
        :can-operate="canOperate"
        :locked="locked"
        :loading="cur.loading && !overview"
        :failed="cur.failed"
        :busy="busy"
        @add="openAdd()"
        @trial="openTrial"
        @discard="discard"
        @remove="remove"
        @reload="reload(dtype)"
      />
      <SideCards />
    </div>

    <TemplateCard v-if="canOperate" :data-type="dtype" :templates="templates" :locked="editBlocked" :busy="busy" @apply="applyTemplate" />

    <HistoryCard
      :data-type="dtype"
      :versions="cur.versions"
      :loading="cur.versionsLoading"
      :failed="cur.versionsFailed"
      :has-more="!!cur.nextCursor"
      :can-operate="canOperate"
      :locked="locked"
      :busy="busy"
      @rollback="rollback"
      @cancel="cancelPending"
      @more="loadVersions(dtype, true)"
      @reload="loadVersions(dtype)"
    />

    <AddDialog v-model="addOpen" :data-type="dtype" :dimensions="cur.dimensions" :list="list" :options="options" :daily-source="curSource?.daily ? curSource.code : ''" :preset="addPreset" :saving="busy" @submit="onAdd" />
    <TrialDialog v-model="trialOpen" :data-type="dtype" :effective="effective" :dims="dims" :daily-sources="dailySources" @saved="onSaved" />
  </AppLayout>
</template>
