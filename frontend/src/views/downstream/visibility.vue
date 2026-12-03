<script setup lang="ts">
/* PG-D08 名称可见性设置。原型见 docs/prototype/downstream/visibility.html，页面规格见 docs/prd/07-page-specs.md。
 *
 * 由企业决定在厂家的企业名录里以什么身份出现。能进这一页的是企业管理员和数据管理员；能改的只有企业管理员
 * （PRD 01 第 3.4 节“上架方式、企业画像、经营大类”一行，数据管理员只读）。按钮按登录态里的角色显示，这只是体验，真正拦的是后端。
 *
 * 状态照 PRD 04 的 SM-05 和后端的规则，状态机里不允许的转换页面上不给入口：
 *   - 已上架：换上架方式、改白名单（确认后立即生效）；改为不上架就是下架；改画像后“确认并重新上架”（立即生效）。
 *   - 未上架、已下架：只能“申请上架”（选方式、填画像，提交后待审核）。不能直接换方式、不能单独改画像。
 *   - 待审核：什么都不能改，也不能撤回。
 * 后端拒绝时：状态已经变了（3771）或者别人先改了（3772），关掉弹窗重新取；别的错误弹窗留着。提示由请求层统一给。
 *
 * 原型只画了已上架的样子；另外三种状态和只读的样子、“申请上架”的弹窗是照上面的规则补的（文字在 ./visibility/text.ts 的 stateBanner）。
 * 契约里现在没有的数据位写“—”并说明（./visibility/text.ts 的 WAITING）：被订阅家数、下一个数据池调整周期的日期、
 * 上传条件规则现行的内容、是否提供价格数据（后端现在不返回）、接入时长、质量评级、活跃等级。价格开关不在这一页做。 */
import { Check, Lock, View } from '@element-plus/icons-vue'
import { ElAlert, ElButton, ElIcon, ElMessage, ElTag, vLoading } from 'element-plus'
import { computed, onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import {
  applyDownstreamListing,
  changeDownstreamListingMode,
  confirmDownstreamListingProfile,
  getDownstreamListing,
  getDownstreamListingOptions,
  listDownstreamListingRegions,
  listDownstreamListingTargetOptions,
  type ListingMine,
  type ListingMode,
  type ListingModeRequest,
  type ListingOptions,
  type ListingProfile,
  type ListingRegionOption,
  type ListingTargetOption,
} from '@/api/sdp-downstream-api'
import AppLayout from '@/components/AppLayout.vue'
import { ROLE } from '@/config/roles'
import { isApiError } from '@/request'
import { useSessionStore } from '@/session/store'
import ApplyDialog from './visibility/ApplyDialog.vue'
import ChangeLogCard from './visibility/ChangeLogCard.vue'
import ModeCard from './visibility/ModeCard.vue'
import { blankForm, categoryName, changesOf, cloneForm, formOf, inputOf, missingOf, namesOf, rowsOf, sameTargets, type ProfileForm } from './visibility/model'
import PreviewCard from './visibility/PreviewCard.vue'
import ProfileCard from './visibility/ProfileCard.vue'
import ProfileDialog from './visibility/ProfileDialog.vue'
import SwitchDialog from './visibility/SwitchDialog.vue'
import { MODE_NAME, MODE_OPTIONS, NO_DATA, READONLY_TIP, STATUS_NAME, WAITING, WAITING_NOTE, dayText, impactsOf, stateBanner } from './visibility/text'
import './visibility/visibility.css'

const session = useSessionStore()
const router = useRouter()
const canOperate = computed(() => session.hasAnyRole([ROLE.DN_ADMIN]))

// ---------------------------------------------------------------- 上架情况、可选项、所在地

const mine = ref<ListingMine | null>(null)
const options = ref<ListingOptions | null>(null)
const provinces = ref<ListingRegionOption[]>([])
/** 交给所在地选择框的、已经取到的各省下面的市；只在取完上架情况、保存以后更新（选择框开着时不换它的选项） */
const presetCities = reactive<Record<string, ListingRegionOption[]>>({})
const cityCache = new Map<string, ListingRegionOption[]>()
const loading = ref(true)
const failed = ref(false)

const pick = ref<ListingMode>('NONE')
const white = ref<string[]>([])
const viewer = ref<'in' | 'out'>('in')
/** pub：后端现在的画像；form：页面上正在改的 */
const pub = ref<ProfileForm>(blankForm())
const form = ref<ProfileForm>(blankForm())

/** 页面上显示哪一版画像：待审核时是随申请等审核的那一版，别的时候是现行的 */
const shownProfile = (m: ListingMine): ListingProfile | undefined => (m.status === 'PENDING' ? (m.pendingProfile ?? m.profile) : m.profile)

async function citiesOf(provinceCode: string, silent: boolean): Promise<ListingRegionOption[]> {
  const hit = cityCache.get(provinceCode)
  if (hit) return hit
  const list = (await listDownstreamListingRegions({ provinceCode }, { silent })).items
  cityCache.set(provinceCode, list)
  return list
}

function regionName(code: string): string {
  const province = provinces.value.find((p) => p.regionCode === code)
  if (province) return province.name
  for (const list of cityCache.values()) {
    const city = list.find((c) => c.regionCode === code)
    if (city) return city.name
  }
  for (const p of [mine.value?.profile, mine.value?.pendingProfile]) {
    if (p?.region.provinceCode === code) return p.region.provinceName
    if (p?.region.cityCode === code) return p.region.cityName
  }
  return code
}

/** 后端返回了上架情况：页面跟着它走。keepForm：画像上没有确认的修改留着；keepPick：选了还没有确认的上架方式留着 */
function apply(m: ListingMine, keep: { form?: boolean; pick?: boolean } = {}): void {
  mine.value = m
  if (!keep.pick) {
    pick.value = m.status === 'PENDING' ? (m.requestedMode ?? m.mode) : m.mode
    white.value = m.targets.map((t) => t.buyerId)
    viewer.value = 'in'
  }
  pub.value = formOf(shownProfile(m))
  if (!keep.form) form.value = cloneForm(pub.value)
  for (const [code, list] of cityCache) presetCities[code] = list
}

async function load(): Promise<void> {
  loading.value = true
  failed.value = false
  try {
    /* 三个都要有页面才画得出来。出错的提示只给一次（上架情况那一个），另外两个不再各弹一次 */
    const [m, o, p] = await Promise.all([getDownstreamListing(), getDownstreamListingOptions({ silent: true }), listDownstreamListingRegions({}, { silent: true })])
    options.value = o
    provinces.value = p.items
    const current = shownProfile(m)
    /* 现在这个省下面的市先取来，所在地的选择框才显示得出“江苏 / 苏州市”；取不到不拦页面，点开时会再取 */
    if (current) await citiesOf(current.region.provinceCode, true).catch(() => undefined)
    apply(m)
  } catch {
    failed.value = true
  } finally {
    loading.value = false
  }
}

// ---------------------------------------------------------------- 白名单可以选的厂家

const TARGET_PAGE = 100
const TARGET_MAX_PAGES = 30
const fetchedTargets = ref<ListingTargetOption[]>([])
const targetsFailed = ref(false)
const targetsTruncated = ref(false)
let targetSeq = 0

async function loadTargets(): Promise<void> {
  const seq = ++targetSeq
  targetsFailed.value = false
  try {
    const all: ListingTargetOption[] = []
    let cursor: string | undefined
    let pages = 0
    do {
      const page = await listDownstreamListingTargetOptions({ cursor, pageSize: TARGET_PAGE }, { silent: true })
      all.push(...page.items)
      cursor = page.nextCursor
      pages++
    } while (cursor && pages < TARGET_MAX_PAGES)
    if (seq !== targetSeq) return
    fetchedTargets.value = all
    targetsTruncated.value = Boolean(cursor)
  } catch {
    if (seq === targetSeq) targetsFailed.value = true
  }
}

/** 已经在名单里、可选的厂家里没有的（没有取到，或者这家厂家现在不能选了）也列出来，不然只显示标识 */
const targetOptions = computed<ListingTargetOption[]>(() => {
  const list = [...fetchedTargets.value]
  for (const t of mine.value?.targets ?? []) if (!list.some((x) => x.buyerId === t.buyerId)) list.push({ buyerId: t.buyerId, name: t.name })
  return list
})
const targetName = (id: string): string => targetOptions.value.find((t) => t.buyerId === id)?.name ?? id

onMounted(() => {
  void load()
  void loadTargets()
})

// ---------------------------------------------------------------- 现在能做什么

const status = computed(() => mine.value?.status ?? 'NOT_LISTED')
/** 未上架、已下架：要上架只能走“申请上架” */
const applying = computed(() => status.value === 'NOT_LISTED' || status.value === 'DELISTED')
const locked = computed(() => {
  const m = mine.value
  if (!m || !canOperate.value || m.status === 'PENDING') return true
  return m.status === 'LISTED' ? !m.canChange : !m.canApply
})
const modeDirty = computed(() => {
  const m = mine.value
  if (!m || m.status === 'PENDING') return false
  return pick.value !== m.mode || (m.mode === 'DESIGNATED' && !sameTargets(white.value, m.targets))
})

const names = computed(() => namesOf(options.value, [mine.value?.profile, mine.value?.pendingProfile]))
const changes = computed(() => changesOf(pub.value, form.value, names.value, regionName))
const profileDirty = computed(() => changes.value.length > 0)
const missing = computed(() => missingOf(form.value, names.value))
const catCut = computed(() => pub.value.cats.filter((c) => !form.value.cats.includes(c)).map((c) => categoryName(names.value, c)))
const catAdd = computed(() => form.value.cats.filter((c) => !pub.value.cats.includes(c)).map((c) => categoryName(names.value, c)))

const confirmLabel = computed(() => (mine.value && status.value !== 'LISTED' ? '申请上架' : '确认并重新上架'))
/** 页头和画像卡片上那个主按钮点不了的时候 */
const confirmDisabled = computed(() => {
  if (locked.value) return true
  if (applying.value) return pick.value === 'NONE' || (pick.value === 'DESIGNATED' && !white.value.length)
  return !profileDirty.value
})

const shown = computed(() => (mine.value ? shownProfile(mine.value) : undefined))
const anon = computed(() => mine.value?.anonymousCode ?? NO_DATA)
/** 预览里匿名上架时的编号：接口只给打码的“大区·主营大类简称·*****”。所在地改了大区跟着省走；主营大类改了简称还不知道，写“—” */
const previewAnon = computed(() => {
  const code = mine.value?.anonymousCode
  if (!code) return '审核通过后生成编号'
  const [area, abbreviation, ...tail] = code.split('·')
  const province = provinces.value.find((p) => p.regionCode === form.value.loc[0])
  return [province?.area ?? area, form.value.main === pub.value.main ? abbreviation : NO_DATA, ...tail].join('·')
})
const previewState = computed(() => (status.value === 'PENDING' ? 'pending' : modeDirty.value || profileDirty.value ? 'preview' : 'same'))
const banner = computed(() => (mine.value ? stateBanner(mine.value) : null))
const staleNsBand = computed(() => (shown.value?.nonSteelScaleBand && !shown.value.nonSteelScaleBand.current ? shown.value.nonSteelScaleBand : null))

// ---------------------------------------------------------------- 三个弹窗和提交

const switchOpen = ref(false)
const profileOpen = ref(false)
const applyOpen = ref(false)
const busy = ref(false)
const changeLog = ref<InstanceType<typeof ChangeLogCard> | null>(null)

const withTargets = (mode: ListingMode, namesOfTargets: string[]): string => (mode === 'DESIGNATED' ? `（${namesOfTargets.join('、')}）` : '')
const fromText = computed(() => (mine.value ? MODE_NAME[mine.value.mode] + withTargets(mine.value.mode, mine.value.targets.map((t) => t.name)) : ''))
const toExtra = computed(() => withTargets(pick.value, white.value.map(targetName)))
const impacts = computed(() => impactsOf(pick.value, white.value.length, anon.value))

function confirmMode(): void {
  if (applying.value) applyOpen.value = true
  else switchOpen.value = true
}

function cancelMode(): void {
  if (!mine.value) return
  pick.value = mine.value.mode
  white.value = mine.value.targets.map((t) => t.buyerId)
}

function confirmProfile(): void {
  if (applying.value) applyOpen.value = true
  else profileOpen.value = true
}

/** 写成功以后：变更记录多了一条；画像改了以后各厂家和本企业的经营大类有没有重合也可能变 */
function afterWrite(): void {
  void changeLog.value?.reload()
  void loadTargets()
}

/** 状态已经不是页面上显示的那个（3771），或者别人先改了（3772） */
const STALE = [3771, 3772]
/** 换上架方式时多一个 3774（上架方式不对）：页面只在已上架时发这个请求，发的都是后端认识的方式；
 * 后端还说不对，是企业已经不是已上架了（比如刚被运营下架：没有上架的企业只能选“不上架”） */
const STALE_ON_SWITCH = [...STALE, 3774]

/** 后端拒绝了。页面上的状态过时了的那几种：关掉弹窗，重新取。别的错误弹窗留着，改了可以再提交 */
function rejected(e: unknown, stale: number[] = STALE): void {
  if (!isApiError(e) || e.code === undefined || !stale.includes(e.code)) return
  switchOpen.value = false
  profileOpen.value = false
  applyOpen.value = false
  void load()
  afterWrite()
}

const targetsOfPick = (): Pick<ListingModeRequest, 'targetBuyerIds'> => (pick.value === 'DESIGNATED' ? { targetBuyerIds: [...white.value] } : {})

async function submitSwitch(): Promise<void> {
  busy.value = true
  try {
    const to = pick.value
    const m = await changeDownstreamListingMode({ mode: to, ...targetsOfPick(), acknowledged: true })
    switchOpen.value = false
    ElMessage({ message: `上架方式已切换为“${MODE_NAME[to]}”`, type: 'success' })
    apply(m, { form: true })
    afterWrite()
  } catch (e) {
    rejected(e, STALE_ON_SWITCH)
  } finally {
    busy.value = false
  }
}

async function submitProfile(): Promise<void> {
  busy.value = true
  try {
    const keepPick = modeDirty.value
    const m = await confirmDownstreamListingProfile({ profile: inputOf(form.value, names.value), confirmed: true })
    profileOpen.value = false
    ElMessage({ message: '画像已确认并重新上架，名录展示已更新', type: 'success' })
    apply(m, { pick: keepPick })
    afterWrite()
  } catch (e) {
    rejected(e)
  } finally {
    busy.value = false
  }
}

async function submitApply(): Promise<void> {
  busy.value = true
  try {
    const m = await applyDownstreamListing({ mode: pick.value, ...targetsOfPick(), profile: inputOf(form.value, names.value), acknowledged: true, confirmed: true })
    applyOpen.value = false
    ElMessage({ message: '上架申请已提交，等待平台运营审核', type: 'success' })
    apply(m)
    afterWrite()
  } catch (e) {
    rejected(e)
  } finally {
    busy.value = false
  }
}
</script>

<template>
  <AppLayout desc="由本企业决定在厂家的企业名录里以什么身份出现：实名、匿名编号，或只让指定的厂家看到。无论哪种方式，厂家都看不到本企业的销量、库存和价格。">
    <template #actions>
      <ElButton @click="router.push('/downstream/ledger')"><ElIcon><View /></ElIcon>上游视角预览</ElButton>
      <ElButton v-if="canOperate" type="primary" data-role="head-confirm" :disabled="!mine || failed || confirmDisabled" @click="confirmProfile"><ElIcon><Check /></ElIcon>{{ confirmLabel }}</ElButton>
    </template>

    <template v-if="mine && !failed">
      <div class="status-line" data-block="status">
        <span><span class="dot" :class="status === 'LISTED' ? 'ok' : 'warn'"></span>当前上架方式 <b>{{ MODE_NAME[mine.mode] }}</b><ElTag v-if="status !== 'LISTED'" data-role="status-tag" size="small" type="warning" effect="plain" disable-transitions style="margin-left:8px">{{ STATUS_NAME[status] }}</ElTag></span>
        <span>匿名编号 <span v-if="mine.anonymousCode" class="anon-name">{{ mine.anonymousCode }}</span><span v-else class="muted" title="已上架才有匿名编号">{{ NO_DATA }}</span></span>
        <span>当前被 <b data-role="subscribers" :title="WAITING.subscribers">{{ NO_DATA }}</b> 家厂家订阅<span class="muted small">（只显示家数，不显示厂家名称）</span></span>
        <span>画像最近确认 <b>{{ dayText(shown?.confirmedAt) }}</b></span>
        <span style="margin-left:auto" class="muted small" :title="canOperate ? undefined : READONLY_TIP"><ElIcon style="vertical-align:-2px"><Lock /></ElIcon> 仅企业管理员可修改</span>
      </div>

      <ElAlert type="info" show-icon :closable="false" style="margin-bottom:12px" data-block="who">
        <template #title><b>名录对谁可见：</b>平台认证的生产厂家，包括非钢材品类的生产厂家。只做贸易的企业、资讯机构不能购买，看不到名录。<b>厂家只能看到经营其自产大类的企业，也只能查看其自产大类的聚合数据</b>：你申报的经营大类与某家厂家的资格大类有重合，它才能在名录里看到并选入你；你某个大类的数据，只进入“生产该大类、并且选了你”的厂家的聚合结果。购买方范围再有变化时，平台会提前通知你，你可以调整上架方式或退出。</template>
      </ElAlert>

      <div v-if="banner" class="tip-box orange small vis-state" style="margin-bottom:12px" data-block="state">
        <b>{{ banner.title }}</b>
        <div class="lines"><div v-for="line in banner.lines" :key="line">{{ line }}</div></div>
      </div>

      <ModeCard
        v-model:pick="pick"
        v-model:white="white"
        :mode="mine.mode"
        :requested-mode="status === 'PENDING' ? mine.requestedMode : undefined"
        :org-name="session.orgName"
        :anon="anon"
        :target-options="targetOptions"
        :targets-failed="targetsFailed"
        :targets-truncated="targetsTruncated"
        :max-targets="options?.maxTargets ?? 0"
        :locked="locked"
        :applying="applying"
        :dirty="modeDirty"
        @confirm="confirmMode"
        @cancel="cancelMode"
        @reload-targets="loadTargets"
      />

      <div class="grid c-3-2">
        <ProfileCard
          v-model:form="form"
          :options="options"
          :names="names"
          :provinces="provinces"
          :cities="presetCities"
          :load-cities="(code: string) => citiesOf(code, false)"
          :dirty="profileDirty"
          :change-count="changes.length"
          :locked="locked"
          :can-operate="canOperate"
          :applying="applying"
          :confirm-label="confirmLabel"
          :confirm-disabled="confirmDisabled"
          :provides-price="shown?.providesPrice"
          :retiring="mine.retiringCategories"
          :stale-ns-band="staleNsBand"
          @reset="form = cloneForm(pub)"
          @confirm="confirmProfile"
        />
        <PreviewCard v-model:viewer="viewer" :pick="pick" :org-name="session.orgName" :anon="previewAnon" :form="form" :names="names" :region-name="regionName" :state="previewState" :provides-price="shown?.providesPrice" />
      </div>

      <ChangeLogCard ref="changeLog" />

      <div class="small muted vis-waiting" data-block="waiting">{{ WAITING_NOTE }}</div>

      <SwitchDialog v-model="switchOpen" :saving="pick === mine.mode" :from-text="fromText" :to-name="MODE_NAME[pick]" :to-extra="toExtra" :impacts="impacts" :busy="busy" @submit="submitSwitch" />
      <ProfileDialog v-model="profileOpen" :changes="changes" :cat-cut="catCut" :cat-add="catAdd" :missing="missing" :busy="busy" @submit="submitProfile" />
      <ApplyDialog v-model="applyOpen" :mode-text="MODE_NAME[pick] + toExtra" :option="MODE_OPTIONS.find((o) => o.mode === pick)" :rows="rowsOf(form, names, regionName)" :missing="missing" :busy="busy" @submit="submitApply" />
    </template>
    <div v-else-if="loading" v-loading="true" class="card" style="min-height:180px" data-block="loading"></div>
    <div v-else class="card" data-block="failed">
      <div class="empty-block" data-role="load-failed">上架情况没有取到。<ElButton link type="primary" @click="load">重新加载</ElButton></div>
    </div>
  </AppLayout>
</template>
