<script setup lang="ts">
/* “画像与上架方式变更记录”：新的在前，一页一页往下取。变更内容是后端写好的一句话，原样显示。
 * 原型的“对厂家生效”是一句话（“确认后立即”“上架后”），接口给的是生效的时间；类型比原型多一种“上架状态”（申请、审核、下架）。 */
import { ElButton, ElTable, ElTableColumn, ElTag, vLoading } from 'element-plus'
import { onMounted, ref } from 'vue'
import { listDownstreamListingChanges, type ListingChange } from '@/api/sdp-downstream-api'
import { CHANGE_TYPE_NAME, actorText, effectText, minuteText } from './text'

const PAGE_SIZE = 20

const rows = ref<ListingChange[]>([])
const nextCursor = ref<string | undefined>()
const loading = ref(false)
const failed = ref(false)
let seq = 0

async function load(more: boolean): Promise<void> {
  const mine = ++seq
  loading.value = true
  failed.value = false
  try {
    /* 取不到时卡片里自己说明并给“重新加载”，不再弹一次提示（上架情况那一个请求出错时已经提示过） */
    const page = await listDownstreamListingChanges({ cursor: more ? nextCursor.value : undefined, pageSize: PAGE_SIZE }, { silent: true })
    if (mine !== seq) return
    rows.value = more ? [...rows.value, ...page.items] : page.items
    nextCursor.value = page.nextCursor
  } catch {
    if (mine !== seq) return
    /* 重新取没有取到：原来那几条和它的游标已经对不上现在的状态，清掉 */
    if (!more) {
      rows.value = []
      nextCursor.value = undefined
    }
    failed.value = true
  } finally {
    if (mine === seq) loading.value = false
  }
}

const reload = (): Promise<void> => load(false)
onMounted(() => void reload())
defineExpose({ reload })

const change = (row: unknown): ListingChange => row as ListingChange
</script>

<template>
  <div class="card vis" data-block="changes">
    <div class="card-title"><span>画像与上架方式变更记录</span><span class="right small muted">每次变更写入审计日志</span></div>
    <ElTable v-loading="loading" :data="rows" border size="small" :empty-text="failed || loading ? ' ' : '还没有变更记录'">
      <ElTableColumn label="时间" width="150"><template #default="{ row }"><span class="num">{{ minuteText(change(row).occurredAt) }}</span></template></ElTableColumn>
      <ElTableColumn label="类型" width="110"><template #default="{ row }"><ElTag size="small" effect="plain" :type="change(row).changeType === 'MODE' ? 'primary' : 'info'" disable-transitions>{{ CHANGE_TYPE_NAME[change(row).changeType] }}</ElTag></template></ElTableColumn>
      <ElTableColumn label="变更内容" min-width="420" prop="summary" />
      <ElTableColumn label="对厂家生效" width="200"><template #default="{ row }">{{ effectText(change(row)) }}</template></ElTableColumn>
      <ElTableColumn label="操作人" width="170"><template #default="{ row }">{{ actorText(change(row)) }}</template></ElTableColumn>
    </ElTable>
    <div v-if="failed" class="empty-block" data-role="changes-failed">变更记录没有取到。<ElButton link type="primary" @click="load(rows.length > 0)">重新加载</ElButton></div>
    <div v-if="nextCursor && !failed" class="more"><ElButton size="small" :loading="loading" data-role="changes-more" @click="load(true)">加载更多</ElButton></div>
  </div>
</template>

<style scoped>
/* “加载更多”那一行（原型把示例记录一次全列出来，没有这一行） */
.more { margin-top: 12px; text-align: center; }
</style>
