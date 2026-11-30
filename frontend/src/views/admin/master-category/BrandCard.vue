<script setup lang="ts">
/* 生产厂家与品牌（MD-31）：每个品牌所属的生产厂家、别名、适用的大类、关联的购买主体。
 * 列表按大类筛选、一页一页往后取。标准值“无品牌”排在已取到的行的最后（照原型）。 */
import { Plus } from '@element-plus/icons-vue'
import { ElButton, ElIcon, ElOption, ElSelect, ElTable, ElTableColumn, ElTag, vLoading } from 'element-plus'
import { computed, onMounted, ref, watch } from 'vue'
import { RouterLink } from 'vue-router'
import { listMillBrands, type MillBrand } from '@/api/sdp-biz-api'
import { useMasterCategory } from './store'
import { NO_DATA } from './text'

const store = useMasterCategory()

const PAGE_SIZE = 50

const categoryCode = ref('')
const items = ref<MillBrand[]>([])
const nextCursor = ref<string | null>(null)
const loading = ref(false)
const failed = ref(false)
let seq = 0

const rows = computed(() => [...items.value.filter((b) => !b.standardValue), ...items.value.filter((b) => b.standardValue)])

async function load(more = false): Promise<void> {
  const mine = ++seq
  loading.value = true
  failed.value = false
  try {
    const page = await listMillBrands({ categoryCode: categoryCode.value || undefined, cursor: more ? (nextCursor.value ?? undefined) : undefined, pageSize: PAGE_SIZE })
    if (mine !== seq) return
    items.value = more ? [...items.value, ...page.items] : page.items
    nextCursor.value = page.nextCursor
  } catch {
    /* 失败的提示由请求层统一给出 */
    if (mine === seq) {
      failed.value = true
      if (!more) items.value = []
    }
  } finally {
    if (mine === seq) loading.value = false
  }
}

function categoryOf(code: string) {
  return store.categories.value.find((c) => c.categoryCode === code)
}

watch(categoryCode, () => void load())
onMounted(() => void load())

defineExpose({ reload: () => load(), categoryCode })
</script>

<template>
  <div class="card" data-block="brand">
    <div class="card-title">
      <span>生产厂家与品牌<small>货物的生产厂家和品牌，用于识别各厂家的“本厂品牌”；已扩展到非钢材品类的生产厂家和品牌</small></span>
      <span class="right">
        <ElSelect v-model="categoryCode" size="small" clearable placeholder="全部大类" style="width:150px" data-role="brand-category"><ElOption v-for="c in store.categories.value" :key="c.categoryCode" :label="c.steel ? c.name : c.name + '（非钢材）'" :value="c.categoryCode" /></ElSelect>
        <ElButton v-if="store.canEdit.value" size="small" type="primary" plain @click="store.openEditor({ kind: 'brand', brand: null, categoryCode: categoryCode || undefined })"><ElIcon><Plus /></ElIcon>新增品牌</ElButton>
      </span>
    </div>
    <ElTable v-loading="loading" :data="rows" size="small" border data-table="brand">
      <template #empty>
        <template v-if="loading">&nbsp;</template>
        <template v-else-if="failed">加载失败　<ElButton link type="primary" @click="load()">重试</ElButton></template>
        <template v-else>{{ categoryCode ? '这个大类还没有登记品牌' : '还没有登记品牌' }}</template>
      </template>
      <ElTableColumn label="所属的生产厂家" min-width="170"><template #default="{ row }"><b v-if="!row.standardValue">{{ row.millName ?? NO_DATA }}</b><span v-else class="muted">不对应具体厂家</span></template></ElTableColumn>
      <ElTableColumn label="品牌" width="120"><template #default="{ row }"><b>{{ row.name }}</b><ElTag v-if="row.standardValue" size="small" type="info" effect="plain" style="margin-left:6px">标准值</ElTag><ElTag v-if="row.status === 'disabled'" size="small" type="info" style="margin-left:6px">停用</ElTag></template></ElTableColumn>
      <ElTableColumn label="简称、别名（用于自动匹配）" min-width="200"><template #default="{ row }"><span class="alias-tags"><ElTag v-for="a in row.aliases" :key="a" size="small" type="info">{{ a }}</ElTag></span></template></ElTableColumn>
      <ElTableColumn label="适用的大类" min-width="190"><template #default="{ row }"><span v-for="c in row.categoryCodes" :key="c" class="unit-pill" :class="{ ns: categoryOf(c)?.steel === false }" style="margin:0 4px 2px 0">{{ categoryOf(c)?.name ?? c }}</span></template></ElTableColumn>
      <ElTableColumn label="关联的购买主体" min-width="220">
        <template #default="{ row }">
          <template v-if="row.ownerEnterpriseId"><span class="dot ok"></span>{{ row.ownerName ?? `企业 ${row.ownerEnterpriseId}（企业档案里没有名称）` }}</template>
          <span v-else-if="row.standardValue" class="muted">不关联，计入“其他品牌”</span>
          <span v-else class="muted"><span class="dot"></span>未关联{{ row.linkNote ? '（' + row.linkNote + '）' : '' }}</span>
        </template>
      </ElTableColumn>
      <ElTableColumn label="版本" width="110"><template #default="{ row }"><span class="num">{{ row.version ?? NO_DATA }}</span></template></ElTableColumn>
      <ElTableColumn v-if="store.canEdit.value" label="操作" width="70"><template #default="{ row }"><ElButton link type="primary" @click="store.openEditor({ kind: 'brand', brand: row as MillBrand })">编辑</ElButton></template></ElTableColumn>
    </ElTable>
    <div v-if="nextCursor" class="more-row"><ElButton size="small" :loading="loading" @click="load(true)">加载更多</ElButton></div>
    <div class="small muted mt8" style="line-height:1.8">“本厂品牌”指登记在该购买主体名下的品牌，含归并的关联企业；一个厂家有多个品牌的都算本厂，合并展示。归属按品牌的所有权认定，以商标注册或授权文件为准，委托加工的货物归品牌方。品牌的识别和别名匹配<b>在大类内进行</b>，不同大类的同名品牌互不相干。品牌与购买主体的关联在<RouterLink to="/admin/qualification-review">厂家资格审核</RouterLink>时建立，变更须另一人复核。非钢材的货物没有品牌或 ERP 里没有记录的，映射到标准值“无品牌”，计入“其他品牌”。<span class="ex-tag" style="margin-left:4px">口径待业务方确认</span></div>
  </div>
</template>

<style scoped src="./master-category.css"></style>
