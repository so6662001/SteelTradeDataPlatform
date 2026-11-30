<script setup lang="ts">
/* “上游企业”页签：说明、购买主体列表，照原型。
 * 接口现在只有购买主体的名称、类型、归并的企业数；资格品类、已购名额、数据池家数、订阅到期、状态没有接口，列照画、写“—”。
 * “数据池”“订单”和原型一样是去那两个页面。列表是键集翻页，“加载更多”。 */
import { ElAlert, ElButton, ElTable, ElTableColumn, vLoading } from 'element-plus'
import { onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { listAdminBuyers, type BuyerListItem } from '@/api/sdp-biz-api'
import { BUYER_TYPE_TEXT, NO_DATA, WAITING } from './text'

const PAGE_SIZE = 20

const emit = defineEmits<{ open: [row: BuyerListItem] }>()

const router = useRouter()

/** 表格插槽里的行没有类型，这里认回来 */
const item = (row: unknown): BuyerListItem => row as BuyerListItem

const rows = ref<BuyerListItem[]>([])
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
    const page = await listAdminBuyers({ cursor: more ? nextCursor.value : undefined, pageSize: PAGE_SIZE })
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

onMounted(() => void load())

defineExpose({ reload: () => load() })
</script>

<template>
  <div>
    <ElAlert
      type="info"
      show-icon
      :closable="false"
      title="具备购买资格的是经平台认证的生产厂家，钢材和非钢材品类都可以；资格在“厂家资格审核”里认定，并登记资格品类。同一集团的关联企业归并为一个购买主体（集团内的钢材厂家和非钢材厂家同样归并）：同一时间只有一个生效数据池，名额与替换额度按购买主体合并计算。"
    />
    <ElTable v-loading="loading" :data="rows" size="small" border>
      <ElTableColumn label="购买主体" min-width="230">
        <template #default="{ row }">
          <div class="ent-name"><a href="javascript:;" @click="emit('open', item(row))"><b>{{ row.name }}</b></a><span>{{ row.buyerId }} · {{ BUYER_TYPE_TEXT[item(row).buyerType] }}</span></div>
        </template>
      </ElTableColumn>
      <ElTableColumn label="资格品类" min-width="170"><template #default><span class="muted">{{ NO_DATA }}</span></template></ElTableColumn>
      <ElTableColumn label="集团归并的关联企业数" width="160" align="right">
        <template #default="{ row }"><a href="javascript:;" @click="emit('open', item(row))">{{ row.enterpriseCount }} 家</a></template>
      </ElTableColumn>
      <ElTableColumn label="已购名额" width="100" align="right"><template #default><span class="num">{{ NO_DATA }}</span></template></ElTableColumn>
      <ElTableColumn label="数据池家数" width="190" align="right"><template #default><span class="num">{{ NO_DATA }}</span></template></ElTableColumn>
      <ElTableColumn label="订阅到期" width="120"><template #default>{{ NO_DATA }}</template></ElTableColumn>
      <ElTableColumn label="状态" width="120"><template #default><span class="muted">{{ NO_DATA }}</span></template></ElTableColumn>
      <ElTableColumn label="操作" width="190" align="center">
        <template #default="{ row }">
          <ElButton link type="primary" @click="emit('open', item(row))">详情</ElButton>
          <ElButton link type="primary" @click="router.push('/admin/pools')">数据池</ElButton>
          <ElButton link type="primary" @click="router.push('/admin/billing')">订单</ElButton>
        </template>
      </ElTableColumn>
      <template #empty>
        <div v-if="loading" class="empty-block">&nbsp;</div>
        <div v-else-if="failed" class="empty-block">购买主体列表没有取到，请稍后重试。<ElButton link type="primary" @click="load()">重新加载</ElButton></div>
        <div v-else class="empty-block">还没有上游购买主体</div>
      </template>
    </ElTable>
    <div class="tbl-foot">
      <span>已列出 {{ rows.length }} 个购买主体{{ nextCursor ? '，后面还有' : '' }}。{{ WAITING.upstreamColumns }}</span>
      <ElButton v-if="nextCursor" size="small" :loading="loadingMore" style="margin-left:12px;flex-shrink:0" @click="load(true)">加载更多</ElButton>
    </div>
  </div>
</template>

<style scoped src="./enterprises.css"></style>
