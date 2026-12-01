/* “全品类主数据工作台”页面上几块卡片和弹窗共用的数据和状态：品类树、两套模板、按品名取的详情（带缓存）、
 * 还没有生效的变更单、哪个弹窗开着。页面建一份，用 provide 交给各个组件。
 * 主数据都是只读接口取的；改动一律走主数据变更流程（SM-25）：各个弹窗建变更单、提交，由另一人复核，到生效日期才生效，
 * 所以提交以后这里的主数据不变，变的是“草稿与待复核的变更”那张单子。 */
import { computed, inject, reactive, ref, type ComputedRef, type InjectionKey, type Ref } from 'vue'
import {
  getCategoryProduct,
  getDimensionNormRules,
  getDimensionProduct,
  getNormBackfillOverview,
  listCategories,
  listCategoryTemplates,
  listDimensionTemplates,
  listDisclosureGranularity,
  listMasterChanges,
  listProductMaterialGrades,
  type Category,
  type CategoryDim2Type,
  type CategoryKgBasis,
  type CategoryProduct,
  type CategoryProductDetail,
  type DisclosureGranularityItem,
  type DisclosureGranularityList,
  type CategoryTemplate,
  type DimensionNormRules,
  type DimensionProduct,
  type DimensionTemplate,
  type MasterChangeSummary,
  type MaterialGrade,
  type MillBrand,
  type NormBackfillOverview,
} from '@/api/sdp-biz-api'
import { ROLE } from '@/config/roles'
import { isApiError } from '@/request'
import { roleAllowed } from '@/router/access'
import { useSessionStore } from '@/session/store'
import { OPEN_STATUSES, type EditorKind } from './changes'

export type { EditorKind }

/** “草稿与待复核的变更”每种状态最多列多少张 */
export const CHANGE_PAGE_SIZE = 50

/** 打开主数据编辑器时带的东西，按编辑的对象不同；change 是打开一张已有的变更单（继续编辑，或者只看） */
export type EditorSource =
  | { kind: 'tpl'; templateCode: string }
  | { kind: 'unit'; categoryId: string }
  | { kind: 'sec'; productId: string; dim2Type?: CategoryDim2Type | null; kgBasis?: CategoryKgBasis | null }
  | { kind: 'band'; productId: string; seq: number }
  /* add：打开时先加进去的数值（从候选纳入）；aliasOf：打开时填进最接近的取值的等价写法里的写法 */
  | { kind: 'val'; productId: string; dimId: string; add?: string; aliasOf?: string }
  | { kind: 'brand'; brand: MillBrand | null; categoryCode?: string }
  | { kind: 'change'; changeId: string; view: boolean }

export type CategoryChangeType = 'move' | 'split' | 'merge' | 'add'

export interface ProductHit {
  category: Category
  product: CategoryProduct
}

export interface MasterCategoryStore {
  /** 能不能改主数据：主数据管理员和超级管理员；运营专员只读（PRD 01 第 3.4 节） */
  canEdit: ComputedRef<boolean>
  /** 当前角色进不进得去运营后台的另一个页面（页面上跳过去的按钮和链接用；进不去的不给点） */
  canOpen: (pageKey: string) => boolean
  categories: Ref<Category[]>
  catTemplates: Ref<CategoryTemplate[]>
  dimTemplates: Ref<DimensionTemplate[]>
  loading: Ref<boolean>
  failed: Ref<boolean>
  load: () => Promise<void>
  findProduct: (productId: string) => ProductHit | null
  templateOf: (code: string) => CategoryTemplate | undefined
  dimProduct: (productId: string) => Promise<DimensionProduct>
  productDetail: (productId: string) => Promise<CategoryProductDetail>
  productGrades: (productId: string) => Promise<MaterialGrade[]>
  /** 还没有生效的变更单（草稿、影响评估、待复核、待生效、已驳回、已撤回），从新到旧 */
  changes: Ref<MasterChangeSummary[]>
  changesState: Ref<'loading' | 'failed' | 'ok'>
  /** 有哪一种状态的变更单多于一页，没有列全 */
  changesMore: Ref<boolean>
  loadChanges: () => Promise<void>
  /** 规格归一的规则（容差、公称口径与外径对照表、规格合并组）。打开“规格归一”页签时才取 */
  normRules: Ref<DimensionNormRules | null>
  normState: Ref<'idle' | 'loading' | 'failed' | 'ok'>
  loadNorm: () => Promise<void>
  /** 归一回补的总览（下一个回补生效日、周期、最小回补批量）。规格归一页签和几个弹窗的说明里用 */
  backfill: Ref<NormBackfillOverview | null>
  backfillState: Ref<'idle' | 'loading' | 'failed' | 'ok'>
  loadBackfill: () => Promise<void>
  /** 各大类的披露粒度（T-M4-03）；没有查看权限时是 null，状态是 forbidden */
  disclosure: Ref<DisclosureGranularityList | null>
  disclosureState: Ref<'loading' | 'ok' | 'forbidden' | 'failed'>
  loadDisclosure: () => Promise<void>
  disclosureOf: (categoryCode: string) => DisclosureGranularityItem | null
  /** 规格归一的几个弹窗：新增标准规格、规格合并组（新建、编辑、解散）、公称口径对照 */
  sqSpec: { open: boolean }
  sqGroup: { open: boolean; groupId: string; drop: boolean; seed: string }
  dnEdit: { open: boolean; dn: string }
  /** “主数据维护”里选中的品名 */
  selectedProductId: Ref<string>
  /** “统计维度模板、计量单位与分段字典”卡片当前的页签 */
  dimTab: Ref<string>
  editor: { open: boolean; source: EditorSource | null }
  openEditor: (source: EditorSource) => void
  grain: { open: boolean; category: Category | null }
  depth: { open: boolean; category: Category | null }
  split: { open: boolean; category: Category | null }
  newProduct: { open: boolean }
  scope: { open: boolean }
  categoryChange: { open: boolean; type: CategoryChangeType }
}

const KEY: InjectionKey<MasterCategoryStore> = Symbol('master-category')

export { KEY as MASTER_CATEGORY_KEY }

export function createMasterCategoryStore(): MasterCategoryStore {
  const session = useSessionStore()
  const categories = ref<Category[]>([])
  const catTemplates = ref<CategoryTemplate[]>([])
  const dimTemplates = ref<DimensionTemplate[]>([])
  const loading = ref(false)
  const failed = ref(false)
  let seq = 0

  const dimProducts = new Map<string, Promise<DimensionProduct>>()
  const details = new Map<string, Promise<CategoryProductDetail>>()
  const grades = new Map<string, Promise<MaterialGrade[]>>()

  /** 同一个品名的详情只取一次；取失败的不留在缓存里，下次再取 */
  function cached<T>(cache: Map<string, Promise<T>>, key: string, run: () => Promise<T>): Promise<T> {
    let hit = cache.get(key)
    if (!hit) {
      hit = run()
      cache.set(key, hit)
      hit.catch(() => cache.delete(key))
    }
    return hit
  }

  async function load(): Promise<void> {
    const mine = ++seq
    loading.value = true
    failed.value = false
    dimProducts.clear()
    details.clear()
    grades.clear()
    try {
      const [tree, cat, dim] = await Promise.all([listCategories(), listCategoryTemplates(), listDimensionTemplates()])
      if (mine !== seq) return
      categories.value = tree.categories
      catTemplates.value = cat.templates
      dimTemplates.value = dim.templates
    } catch {
      /* 失败的提示由请求层统一给出；页面上各块显示“加载失败”和“重试” */
      if (mine === seq) failed.value = true
    } finally {
      if (mine === seq) loading.value = false
    }
  }

  const changes = ref<MasterChangeSummary[]>([])
  const changesState = ref<'loading' | 'failed' | 'ok'>('loading')
  const changesMore = ref(false)
  let changeSeq = 0

  /* 接口一次只能按一种状态筛，已生效的会越积越多，所以六种没生效的状态各取一页再合起来 */
  async function loadChanges(): Promise<void> {
    const mine = ++changeSeq
    changesState.value = 'loading'
    try {
      const pages = await Promise.all(OPEN_STATUSES.map((status) => listMasterChanges({ status, pageSize: CHANGE_PAGE_SIZE }, { silent: true })))
      if (mine !== changeSeq) return
      changes.value = pages
        .flatMap((p) => p.items)
        .sort((a, b) => Date.parse(b.createdAt) - Date.parse(a.createdAt) || Number(b.changeId) - Number(a.changeId))
      changesMore.value = pages.some((p) => p.nextCursor !== null)
      changesState.value = 'ok'
    } catch {
      if (mine === changeSeq) changesState.value = 'failed'
    }
  }

  const normRules = ref<DimensionNormRules | null>(null)
  const normState = ref<'idle' | 'loading' | 'failed' | 'ok'>('idle')
  let normSeq = 0

  async function loadNorm(): Promise<void> {
    const mine = ++normSeq
    normState.value = 'loading'
    try {
      const rules = await getDimensionNormRules({ silent: true })
      if (mine !== normSeq) return
      normRules.value = rules
      normState.value = 'ok'
    } catch {
      if (mine === normSeq) normState.value = 'failed'
    }
  }

  const backfill = ref<NormBackfillOverview | null>(null)
  const backfillState = ref<'idle' | 'loading' | 'failed' | 'ok'>('idle')
  let backfillSeq = 0

  const disclosure = ref<DisclosureGranularityList | null>(null)
  const disclosureState = ref<'loading' | 'ok' | 'forbidden' | 'failed'>('loading')
  let disclosureSeq = 0

  /* 披露粒度要“防反推参数”的查看权限，主数据管理员没有（OQ-202）：1102 不是出错，页面写“没有权限查看” */
  async function loadDisclosure(): Promise<void> {
    const mine = ++disclosureSeq
    disclosureState.value = 'loading'
    try {
      const list = await listDisclosureGranularity({ silent: true })
      if (mine !== disclosureSeq) return
      disclosure.value = list
      disclosureState.value = 'ok'
    } catch (err) {
      if (mine !== disclosureSeq) return
      disclosure.value = null
      disclosureState.value = isApiError(err) && err.kind === 'forbidden' ? 'forbidden' : 'failed'
    }
  }

  async function loadBackfill(): Promise<void> {
    const mine = ++backfillSeq
    backfillState.value = 'loading'
    try {
      const overview = await getNormBackfillOverview({ silent: true })
      if (mine !== backfillSeq) return
      backfill.value = overview
      backfillState.value = 'ok'
    } catch {
      if (mine === backfillSeq) backfillState.value = 'failed'
    }
  }

  const editor = reactive<MasterCategoryStore['editor']>({ open: false, source: null })

  return {
    canEdit: computed(() => session.hasAnyRole([ROLE.OP_MASTER, ROLE.OP_SUPER])),
    canOpen: (pageKey) => roleAllowed('admin', pageKey, session.roles),
    categories,
    catTemplates,
    dimTemplates,
    loading,
    failed,
    load,
    findProduct(productId) {
      for (const category of categories.value) {
        const product = category.products.find((p) => p.productId === productId)
        if (product) return { category, product }
      }
      return null
    },
    templateOf: (code) => catTemplates.value.find((t) => t.templateCode === code),
    dimProduct: (productId) => cached(dimProducts, productId, () => getDimensionProduct({ productId })),
    productDetail: (productId) => cached(details, productId, () => getCategoryProduct({ productId })),
    productGrades: (productId) => cached(grades, productId, () => listProductMaterialGrades({ productId }).then((r) => r.items)),
    changes,
    changesState,
    changesMore,
    loadChanges,
    normRules,
    normState,
    loadNorm,
    backfill,
    backfillState,
    loadBackfill,
    disclosure,
    disclosureState,
    loadDisclosure,
    disclosureOf: (categoryCode) => disclosure.value?.items.find((i) => i.categoryCode === categoryCode) ?? null,
    sqSpec: reactive({ open: false }),
    sqGroup: reactive({ open: false, groupId: '', drop: false, seed: '' }),
    dnEdit: reactive({ open: false, dn: '' }),
    selectedProductId: ref(''),
    dimTab: ref('tpl'),
    editor,
    openEditor(source) {
      editor.source = source
      editor.open = true
    },
    grain: reactive({ open: false, category: null }),
    depth: reactive({ open: false, category: null }),
    split: reactive({ open: false, category: null }),
    newProduct: reactive({ open: false }),
    scope: reactive({ open: false }),
    categoryChange: reactive({ open: false, type: 'move' }),
  }
}

export function useMasterCategory(): MasterCategoryStore {
  const store = inject(KEY)
  if (!store) throw new Error('全品类主数据工作台的组件要放在页面里用')
  return store
}
