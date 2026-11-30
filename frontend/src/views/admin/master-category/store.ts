/* “全品类主数据工作台”页面上几块卡片和弹窗共用的数据和状态：品类树、两套模板、按品名取的详情（带缓存）、
 * 哪个弹窗开着。页面建一份，用 provide 交给各个组件。
 * 数据都是只读接口取的；改动要走主数据变更流程（T-M1-05），这里没有改数据的方法。 */
import { computed, inject, reactive, ref, type ComputedRef, type InjectionKey, type Ref } from 'vue'
import {
  getCategoryProduct,
  getDimensionProduct,
  listCategories,
  listCategoryTemplates,
  listDimensionTemplates,
  listProductMaterialGrades,
  type Category,
  type CategoryDim2Type,
  type CategoryKgBasis,
  type CategoryProduct,
  type CategoryProductDetail,
  type CategoryTemplate,
  type DimensionProduct,
  type DimensionTemplate,
  type MaterialGrade,
  type MillBrand,
} from '@/api/sdp-biz-api'
import { ROLE } from '@/config/roles'
import { roleAllowed } from '@/router/access'
import { useSessionStore } from '@/session/store'

export type EditorKind = 'tpl' | 'unit' | 'sec' | 'band' | 'brand'

/** 打开主数据编辑器时带的东西，按编辑的对象不同 */
export type EditorSource =
  | { kind: 'tpl'; templateCode: string }
  | { kind: 'unit'; categoryId: string }
  | { kind: 'sec'; productId: string; dim2Type?: CategoryDim2Type | null; kgBasis?: CategoryKgBasis | null }
  | { kind: 'band'; productId: string; seq: number }
  | { kind: 'brand'; brand: MillBrand | null; categoryCode?: string }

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
