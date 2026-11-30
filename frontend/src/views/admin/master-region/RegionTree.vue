<script setup lang="ts">
/* 行政区划树（省 → 市 → 区县）和它上面的搜索框。
 * 省级、地级由页面一次取回传进来；区县点开一个地级时才取（一个地级一次请求）。
 * 搜索走接口的 keyword（名称里包含的字，或者代码的开头几位），结果连同它们的上级画成一棵展开的树。 */
import { Search } from '@element-plus/icons-vue'
import { ElButton, ElIcon, ElInput, ElTree, vLoading, type LoadFunction } from 'element-plus'
import { computed, nextTick, onBeforeUnmount, ref, watch } from 'vue'
import { listRegions, type Region } from '@/api/sdp-biz-api'

interface TreeNodeData {
  code: string
  name: string
  region: Region
  leaf: boolean
  children?: TreeNodeData[]
}

/** 接口按关键字查找最多返回这么多条（契约 listRegions 的说明） */
const SEARCH_LIMIT = 200
const SEARCH_DELAY_MS = 300

const props = defineProps<{
  /** 省级和地级的全部，按代码升序 */
  regions: Region[]
  loading: boolean
  failed: boolean
  /** 当前选中的行政区划代码 */
  current: string
}>()

const emit = defineEmits<{ select: [region: Region]; retry: [] }>()

const keyword = ref('')
const searching = ref(false)
const searchFailed = ref(false)
const hits = ref<Region[] | null>(null)
const tree = ref<InstanceType<typeof ElTree> | null>(null)

const TREE_PROPS = { label: 'name', children: 'children', isLeaf: 'leaf' } as const

const toNode = (region: Region): TreeNodeData => ({ code: region.regionCode, name: region.name, region, leaf: region.level === 'district' })

const byCode = computed(() => new Map(props.regions.map((r) => [r.regionCode, r])))
const provinces = computed(() => props.regions.filter((r) => r.level === 'province').map(toNode))
const citiesOf = (provinceCode: string): TreeNodeData[] => props.regions.filter((r) => r.level === 'city' && r.parentCode === provinceCode).map(toNode)

/* 字典重新取回以后（比如同步生效了）整棵树重画 */
const version = ref(0)
watch(
  () => props.regions,
  () => {
    version.value++
    if (keyword.value.trim()) void search()
  },
)

/* 页面一开始选中第一个省级并展开它 */
const expanded = computed(() => (props.regions.length ? [props.regions.find((r) => r.level === 'province')?.regionCode ?? ''] : []))

const load: LoadFunction = (node, resolve, reject) => {
  if (node.level === 0) return resolve(provinces.value)
  const region = (node.data as TreeNodeData).region
  if (region.level === 'province') return resolve(citiesOf(region.regionCode))
  listRegions({ parentCode: region.regionCode }).then(
    (list) => resolve(list.items.map(toNode)),
    () => reject(),
  )
}

/* 搜索结果画成树：命中的代码和它们的上级。上级都在省级、地级里（区县的上级是地级） */
const searchTree = computed<TreeNodeData[]>(() => {
  if (!hits.value) return []
  const nodes = new Map<string, TreeNodeData>()
  const roots: TreeNodeData[] = []
  const ensure = (region: Region): TreeNodeData => {
    const existing = nodes.get(region.regionCode)
    if (existing) return existing
    const node: TreeNodeData = { ...toNode(region), leaf: true, children: [] }
    nodes.set(region.regionCode, node)
    const parent = region.parentCode === null ? undefined : byCode.value.get(region.parentCode)
    if (parent) {
      const parentNode = ensure(parent)
      parentNode.leaf = false
      parentNode.children!.push(node)
    } else roots.push(node)
    return node
  }
  for (const hit of hits.value) ensure(hit)
  const sort = (list: TreeNodeData[]): void => {
    list.sort((a, b) => a.code.localeCompare(b.code))
    for (const n of list) sort(n.children ?? [])
  }
  sort(roots)
  return roots
})

let timer: ReturnType<typeof setTimeout> | undefined
let searchSeq = 0

async function search(): Promise<void> {
  const word = keyword.value.trim()
  const seq = ++searchSeq
  if (!word) {
    hits.value = null
    searching.value = false
    searchFailed.value = false
    return
  }
  searching.value = true
  searchFailed.value = false
  try {
    const list = await listRegions({ keyword: word, maxLevel: 3 })
    if (seq !== searchSeq) return
    hits.value = list.items
  } catch {
    if (seq !== searchSeq) return
    hits.value = []
    searchFailed.value = true
  } finally {
    if (seq === searchSeq) searching.value = false
  }
}

watch(keyword, () => {
  clearTimeout(timer)
  timer = setTimeout(() => void search(), keyword.value.trim() ? SEARCH_DELAY_MS : 0)
})
onBeforeUnmount(() => clearTimeout(timer))

/* 回到整棵树时把选中的那一项重新标出来（它可能还没有画出来，标不上就算了） */
watch(hits, async (now) => {
  if (now !== null) return
  await nextTick()
  tree.value?.setCurrentKey(props.current)
})
watch(
  () => props.current,
  (code) => tree.value?.setCurrentKey(code),
)

const onNodeClick = (data: TreeNodeData): void => emit('select', data.region)
</script>

<template>
  <div>
    <div class="card-title" style="margin-bottom:8px"><span>行政区划<small>省 → 市 → 区县</small></span></div>
    <ElInput v-model="keyword" size="small" placeholder="搜索名称或代码" clearable class="mb8" maxlength="32"><template #prefix><ElIcon><Search /></ElIcon></template></ElInput>
    <div v-loading="loading || searching" class="rg-tree">
      <div v-if="failed" class="empty-block">行政区划没有取到<br><ElButton class="mt8" size="small" @click="emit('retry')">重试</ElButton></div>
      <ElTree
        v-else-if="hits !== null"
        key="search"
        :data="searchTree"
        :props="TREE_PROPS"
        node-key="code"
        default-expand-all
        highlight-current
        :current-node-key="current"
        :empty-text="searchFailed ? '查找失败，请稍后再试' : searching ? ' ' : '没有名称或代码对得上的地区'"
        @node-click="onNodeClick"
      >
        <template #default="{ data }"><span class="node" :class="{ off: data.region.status === 'disabled' }"><span>{{ data.name }}<small v-if="data.region.status === 'disabled'">停用</small></span><span class="cd">{{ data.code }}</span></span></template>
      </ElTree>
      <ElTree
        v-else-if="regions.length"
        ref="tree"
        :key="'all-' + version"
        lazy
        :load="load"
        :props="TREE_PROPS"
        node-key="code"
        :default-expanded-keys="expanded"
        highlight-current
        :current-node-key="current"
        @node-click="onNodeClick"
      >
        <template #default="{ data }"><span class="node" :class="{ off: data.region.status === 'disabled' }"><span>{{ data.name }}<small v-if="data.region.status === 'disabled'">停用</small></span><span class="cd">{{ data.code }}</span></span></template>
      </ElTree>
      <div v-else-if="!loading" class="empty-block">行政区划字典里还没有数据</div>
    </div>
    <div v-if="hits !== null && hits.length >= SEARCH_LIMIT" class="small muted mt8">对得上的地区较多，只列出前 {{ SEARCH_LIMIT }} 个，请把关键字写得更具体。</div>
  </div>
</template>

<style scoped>
.rg-tree { border: 1px solid var(--stp-border); border-radius: 6px; padding: 8px 6px; height: 640px; overflow: auto; }
.rg-tree :deep(.el-tree-node__content) { height: 30px; }
.rg-tree .node { display: flex; align-items: center; justify-content: space-between; flex: 1; min-width: 0; font-size: 13px; padding-right: 6px; }
.rg-tree .node .cd { color: var(--stp-sub); font-size: 12px; font-family: "SFMono-Regular", Consolas, Menlo, monospace; }
.rg-tree .node.off > span:first-child { color: var(--stp-sub); }
.rg-tree .node small { margin-left: 6px; font-size: 12px; color: var(--stp-sub); }
</style>
