<script setup lang="ts">
/* 主数据维护：左边品类树，右边是选中品名的材质（牌号）与别名库、规格属性模板与规格段方案、兼容性规则、
 * 计量单位与理论重量换算、分品类质量规则集五个页签。
 * 规格属性模板、换算规则的文字、质量规则集现在没有接口：表头照原型画，表是空的并说明等什么。
 * 别名的增加和去掉要走变更流程，现在只做到填写那一步。 */
import { Edit, Plus, Search } from '@element-plus/icons-vue'
import { ElButton, ElIcon, ElInput, ElMessage, ElMessageBox, ElTabPane, ElTable, ElTableColumn, ElTabs, ElTag, ElTree, vLoading } from 'element-plus'
import { computed, nextTick, ref, watch } from 'vue'
import { RouterLink } from 'vue-router'
import type { Category, CategoryProduct, CategoryProductDetail, DimensionProduct, MaterialGrade } from '@/api/sdp-biz-api'
import { useMasterCategory } from './store'
import { HANDLING_TEXT, NO_DATA, OPEN_DEPTH, VERDICT_NAMES, WAITING } from './text'

const store = useMasterCategory()

interface TreeNode {
  id: string
  label: string
  categoryId: string
  productId?: string
  depth?: number | null
  other?: boolean
  children?: TreeNode[]
}

const tree = ref<InstanceType<typeof ElTree>>()
const keyword = ref('')
const tab = ref('material')
const selectedId = store.selectedProductId

const nodes = computed<TreeNode[]>(() =>
  store.categories.value.map((c) => ({
    id: `c${c.categoryId}`,
    label: c.name,
    categoryId: c.categoryId,
    depth: c.depth,
    children: c.products.map((p) => ({ id: p.productId, label: p.name, categoryId: c.categoryId, productId: p.productId, other: p.longTail })),
  })),
)

const selected = computed(() => (selectedId.value ? store.findProduct(selectedId.value) : null))

const firstProduct = (c: Category): CategoryProduct | undefined => c.products.find((p) => !p.longTail)

function select(productId: string): void {
  selectedId.value = productId
  void nextTick(() => tree.value?.setCurrentKey(productId))
}

function pick(node: TreeNode): void {
  const category = store.categories.value.find((c) => c.categoryId === node.categoryId)
  if (!category) return
  if (node.other) {
    /* 点归口项不是选中它，是去拆分它（照原型） */
    if (store.canEdit.value) {
      store.split.category = category
      store.split.open = true
    }
    void nextTick(() => tree.value?.setCurrentKey(selectedId.value))
    return
  }
  const product = node.productId ? node.productId : firstProduct(category)?.productId
  if (product) select(product)
  else void nextTick(() => tree.value?.setCurrentKey(selectedId.value))
}

const filterNode = (value: string, data: Record<string, unknown>): boolean => !value || String(data.label).includes(value)

watch(keyword, (v) => tree.value?.filter(v))

watch(
  () => store.categories.value,
  (list) => {
    if (selectedId.value && store.findProduct(selectedId.value)) return
    const first = list.map(firstProduct).find((p) => p !== undefined)
    selectedId.value = first ? first.productId : ''
    if (first) void nextTick(() => tree.value?.setCurrentKey(first.productId))
  },
  { immediate: true },
)

/* ---- 选中品名的三样数据：牌号、品名详情（兼容性规则）、统计维度（规格段方案、理论重量） ---- */

type Loaded<T> = { state: 'loading' } | { state: 'failed' } | { state: 'ok'; data: T }

function useProductData<T>(run: (productId: string) => Promise<T>) {
  const value = ref<Loaded<T>>({ state: 'loading' }) as { value: Loaded<T> }
  let seq = 0
  function load(): void {
    const id = selectedId.value
    const mine = ++seq
    value.value = { state: 'loading' }
    if (!id) return
    run(id).then(
      (data) => {
        if (mine === seq) value.value = { state: 'ok', data }
      },
      () => {
        if (mine === seq) value.value = { state: 'failed' }
      },
    )
  }
  return { value, load }
}

const grades = useProductData<MaterialGrade[]>(store.productGrades)
const detail = useProductData<CategoryProductDetail>(store.productDetail)
const dims = useProductData<DimensionProduct>(store.dimProduct)

/* 页签里用到哪样才取哪样；换了品名、品类树重新取过以后重新取 */
watch(
  [selectedId, tab, () => store.categories.value],
  ([id]) => {
    if (!id) return
    if (tab.value === 'material') grades.load()
    else if (tab.value === 'compat') detail.load()
    else if (tab.value === 'spec' || tab.value === 'unit') dims.load()
  },
  { immediate: true },
)

const ok = <T,>(x: Loaded<T>): T | null => (x.state === 'ok' ? x.data : null)

const firstDim = computed(() => ok(dims.value.value)?.dims.find((d) => d.def.seq === 1) ?? null)

const opened = computed(() => {
  const depth = selected.value?.category.depth
  return depth !== null && depth !== undefined && depth >= OPEN_DEPTH
})

const unitRows = computed(() =>
  selected.value
    ? selected.value.category.products
        .filter((p) => !p.longTail)
        .map((p) => ({ productId: p.productId, name: p.name, unit: p.quantityUnit ?? (p.measureType === 'tonnage' ? '吨' : NO_DATA) }))
    : [],
)

const theoryText = computed(() => {
  const info = ok(dims.value.value)
  return info && info.theoryWeights.length ? info.theoryWeights.map((w) => `${w.modelCode} ${w.kgPerMeter} kg/m`).join('、') : ''
})

function addAlias(row: MaterialGrade): void {
  ElMessageBox.prompt(`为标准牌号 ${row.code} 添加别名`, '添加别名', { confirmButtonText: '添加', cancelButtonText: '取消', inputPlaceholder: '企业 ERP 中的写法' })
    .then(({ value }) => {
      const text = (value ?? '').trim()
      if (!text) return
      if (row.aliases.includes(text) || text === row.code) ElMessage.warning(`“${text}”已经是 ${row.code} 的写法了`)
      else ElMessage.warning(`${WAITING.alias}，“${text}”没有保存`)
    })
    .catch(() => {
      /* 点了取消 */
    })
}

function removeAlias(row: MaterialGrade, alias: string): void {
  ElMessage.warning(`${WAITING.alias}，${row.code} 的别名“${alias}”没有去掉`)
}

defineExpose({ select, tab })
</script>

<template>
  <div class="card" data-block="maintain">
    <div class="card-title">
      <span>主数据维护<small v-if="selected">当前：{{ selected.category.name }} › {{ selected.product.name }}（{{ selected.category.name }}当前深度 {{ selected.category.depth === null ? NO_DATA : 'L' + selected.category.depth }}）</small></span>
      <span v-if="store.canEdit.value" class="right"><ElButton size="small" @click="store.newProduct.open = true"><ElIcon><Plus /></ElIcon>新增品名</ElButton></span>
    </div>
    <div class="md-wrap">
      <div>
        <ElInput v-model="keyword" size="small" placeholder="搜索品名" clearable class="mb8"><template #prefix><ElIcon><Search /></ElIcon></template></ElInput>
        <div v-loading="store.loading.value" class="md-tree">
          <ElTree ref="tree" :data="nodes" node-key="id" :default-expanded-keys="nodes.length ? [nodes[0].id] : []" :current-node-key="selectedId" highlight-current :filter-node-method="filterNode" @node-click="pick">
            <template #default="{ data }">
              <span class="node"><span :class="{ other: data.other }">{{ data.label }}</span><span v-if="data.children && data.depth !== null" class="level-tag">L{{ data.depth }}</span><span v-else-if="data.other" class="muted small">长尾归口</span></span>
            </template>
            <template #empty><span class="small muted"><template v-if="store.failed.value">加载失败　<ElButton link type="primary" size="small" @click="store.load()">重试</ElButton></template><template v-else-if="!store.loading.value">还没有品名</template></span></template>
          </ElTree>
        </div>
      </div>
      <div>
        <ElTabs v-model="tab">
          <ElTabPane name="material" label="材质（牌号）与别名库">
            <ElTable v-loading="grades.value.value.state === 'loading' && !!selectedId" :data="ok(grades.value.value) ?? []" size="small" border data-table="material">
              <template #empty>
                <template v-if="!selectedId">还没有品名</template>
                <template v-else-if="grades.value.value.state === 'loading'">&nbsp;</template>
                <template v-else-if="grades.value.value.state === 'failed'">加载失败　<ElButton link type="primary" @click="grades.load()">重试</ElButton></template>
                <template v-else>这个品名还没有登记材质</template>
              </template>
              <ElTableColumn label="标准牌号" width="110"><template #default="{ row }"><b>{{ row.code }}</b></template></ElTableColumn>
              <ElTableColumn label="钢种（归并）" width="160"><template #default="{ row }">{{ row.steelFamily ?? NO_DATA }}</template></ElTableColumn>
              <ElTableColumn label="别名（用于自动匹配）" min-width="230">
                <template #default="{ row }">
                  <span class="alias-tags"><ElTag v-for="a in row.aliases" :key="a" size="small" type="info" :closable="store.canEdit.value" @close="removeAlias(row as MaterialGrade, a)">{{ a }}</ElTag></span>
                  <ElButton v-if="store.canEdit.value" link type="primary" size="small" @click="addAlias(row as MaterialGrade)"><ElIcon><Plus /></ElIcon>别名</ElButton>
                </template>
              </ElTableColumn>
              <ElTableColumn label="国标" width="116"><template #default="{ row }">{{ row.gbGrade ?? NO_DATA }}</template></ElTableColumn>
              <ElTableColumn label="美标" width="100"><template #default="{ row }">{{ row.astmGrade ?? NO_DATA }}</template></ElTableColumn>
              <ElTableColumn label="日标" width="88"><template #default="{ row }">{{ row.jisGrade ?? NO_DATA }}</template></ElTableColumn>
              <ElTableColumn label="欧标" width="96"><template #default="{ row }">{{ row.enGrade ?? NO_DATA }}</template></ElTableColumn>
            </ElTable>
            <div class="tip-box small mt12">多标准牌号对照用于把国标、美标、日标、欧标的不同写法归并到统一钢种，为近似对应关系，以主数据评审为准。“—”表示无直接对应牌号。经确认的映射自动写入别名库。</div>
          </ElTabPane>

          <ElTabPane name="spec" label="规格属性模板与规格段方案">
            <div class="grid c-3-2" style="margin-bottom:0">
              <div>
                <div class="row between mb8"><span class="small muted">规格属性模板（{{ selected?.product.name ?? NO_DATA }}）：接口优先采用结构化规格属性，否则从规格文本解析</span><ElButton v-if="store.canEdit.value" size="small" disabled :title="WAITING.attrs"><ElIcon><Edit /></ElIcon>编辑属性模板</ElButton></div>
                <ElTable :data="[]" size="small" border class="note-table" data-table="attrs">
                  <template #empty>{{ WAITING.attrs }}</template>
                  <ElTableColumn label="属性" width="90" />
                  <ElTableColumn label="单位" width="70" />
                  <ElTableColumn label="取值范围" min-width="150" />
                  <ElTableColumn label="必填" width="60" align="center" />
                  <ElTableColumn label="文本解析示例" min-width="150" />
                </ElTable>
              </div>
              <div>
                <div class="small muted mb8">规格段方案：聚合披露的默认规格粒度</div>
                <div v-loading="dims.value.value.state === 'loading' && !!selectedId" class="card tight" style="margin-bottom:0" data-role="scheme">
                  <div v-if="dims.value.value.state === 'failed'" class="small muted">加载失败　<ElButton link type="primary" size="small" @click="dims.load()">重试</ElButton></div>
                  <template v-else>
                    <div class="row"><ElTag v-for="b in firstDim?.bands ?? []" :key="b.bandId" :type="opened ? 'primary' : 'info'" effect="plain">{{ b.name }}</ElTag><span v-if="firstDim && !firstDim.bands.length" class="small muted">{{ firstDim.def.discloseMode === 'actual' ? '这个品名不分段，没有规格段方案' : '还没有规格段方案' }}</span></div>
                    <div class="kv mt12">
                      <dt>方案版本</dt><dd>{{ firstDim && firstDim.bandVersionNo !== null ? `V${firstDim.bandVersionNo}（${firstDim.bandEffectiveDate} 生效）` : NO_DATA }}</dd>
                      <dt>评审状态</dt><dd><span class="muted" :title="WAITING.scheme">{{ NO_DATA }}</span></dd>
                      <dt>下钻开放</dt><dd>{{ opened ? '已对上游开放规格段下钻' : `不开放：该大类当前深度 ${selected?.category.depth === null || !selected ? NO_DATA : 'L' + selected.category.depth}` }}</dd>
                    </div>
                    <div class="row mt12"><ElButton v-if="store.canEdit.value" size="small" :disabled="!firstDim || !firstDim.bands.length" @click="store.openEditor({ kind: 'band', productId: selectedId, seq: 1 })"><ElIcon><Edit /></ElIcon>编辑分段点</ElButton><span class="small muted">与“分段字典”页签是同一个编辑器</span></div>
                  </template>
                </div>
              </div>
            </div>
          </ElTabPane>

          <ElTabPane name="compat" label="兼容性规则">
            <ElTable v-loading="detail.value.value.state === 'loading' && !!selectedId" :data="ok(detail.value.value)?.compatRules ?? []" size="small" border data-table="compat">
              <template #empty>
                <template v-if="!selectedId">还没有品名</template>
                <template v-else-if="detail.value.value.state === 'loading'">&nbsp;</template>
                <template v-else-if="detail.value.value.state === 'failed'">加载失败　<ElButton link type="primary" @click="detail.load()">重试</ElButton></template>
                <template v-else>这个品名还没有兼容性规则</template>
              </template>
              <ElTableColumn label="品名" width="130"><template #default>{{ selected?.product.name }}</template></ElTableColumn>
              <ElTableColumn prop="materialCode" label="材质" width="130" />
              <ElTableColumn label="规格取值范围" min-width="220"><template #default="{ row }">{{ row.specRange ?? '任意' }}</template></ElTableColumn>
              <ElTableColumn label="判定" width="120"><template #default="{ row }"><ElTag size="small" :type="row.verdict === 'legal' ? 'success' : 'danger'">{{ VERDICT_NAMES[row.verdict as 'legal' | 'illegal'] }}</ElTag></template></ElTableColumn>
              <ElTableColumn label="不符合时的处理" min-width="200"><template #default="{ row }">{{ HANDLING_TEXT[row.handling as keyof typeof HANDLING_TEXT] }}</template></ElTableColumn>
            </ElTable>
            <div class="tip-box small mt12">兼容性规则维护品名、材质、规格属性之间的合法组合，用于映射推荐（缩小候选范围）和质量校验（不兼容的行标记失败或进入待映射队列）。</div>
          </ElTabPane>

          <ElTabPane name="unit" label="计量单位与理论重量换算">
            <ElTable :data="unitRows" size="small" border data-table="unit-formula">
              <ElTableColumn prop="name" label="品名" width="140" />
              <ElTableColumn prop="unit" label="常用计量单位" width="130" />
              <ElTableColumn label="理论重量换算规则" min-width="340"><template #default><span class="muted">{{ NO_DATA }}</span></template></ElTableColumn>
              <ElTableColumn label="换算启用" width="110"><template #default><ElTag size="small" type="info">一期未启用</ElTag></template></ElTableColumn>
            </ElTable>
            <div class="small muted mt8" data-role="wait-note">{{ WAITING.formula }}<template v-if="theoryText">{{ selected?.product.name }}的理论重量表：{{ theoryText }}。</template></div>
            <div class="tip-box orange small mt12">钢材聚合统一用吨；非钢材按数量聚合，不换算为吨（见上方“品名归属与计量单位”）。一期要求下游上传钢材重量；二期起对只有支数、米数、张数的数据按理论重量换算，并在明细中标记“换算重量”。是否允许平台换算<b>待业务方确定</b>。</div>
          </ElTabPane>

          <ElTabPane name="rules" label="分品类质量规则集">
            <ElTable :data="[]" size="small" border class="note-table" data-table="rules">
              <template #empty>{{ WAITING.rules }}</template>
              <ElTableColumn label="规则" min-width="190" />
              <ElTableColumn :label="(selected?.category.name ?? '大类') + '默认值'" min-width="170" />
              <ElTableColumn :label="(selected?.product.name ?? '品名') + '取值'" min-width="170" />
              <ElTableColumn label="不通过的处理" width="150" />
            </ElTable>
            <div class="small muted mt8">未单独配置的品名继承大类规则。阈值、启停与严重级别在 <RouterLink to="/admin/quality">数据质量监控 › 校验规则配置</RouterLink> 中维护；价格合理区间在 <RouterLink to="/admin/price-control">价格数据管控</RouterLink> 中维护。</div>
          </ElTabPane>
        </ElTabs>
      </div>
    </div>
  </div>
</template>

<style scoped src="./master-category.css"></style>
