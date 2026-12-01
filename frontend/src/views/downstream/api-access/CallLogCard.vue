<script setup lang="ts">
/* 接口调用日志：本企业在一个环境里近若干天的调用，新的在前；按来源系统、成功失败筛选；一页一页往下取（键集分页）。
 * 只有调用的技术信息（时间、接口、批次号、条数、处理结果、提示码、耗时），没有吨位、金额等业务数值。
 * 原型里点批次号能打开“批次处理结果”；批次结果现在没有接口，批次号只显示，不能点。 */
import { Refresh } from '@element-plus/icons-vue'
import { ElButton, ElIcon, ElOption, ElSelect, ElTable, ElTableColumn, ElTag, ElTooltip, vLoading } from 'element-plus'
import { computed, onMounted, ref, watch } from 'vue'
import { listDownstreamAccessCallLogs, type AccessApp, type AccessCallLog, type AccessEnv } from '@/api/sdp-downstream-api'
import { fmt } from '@/utils/format'
import { NO_DATA, WAITING, hintTip, resultText, timeText } from './text'

const PAGE_SIZE = 20

const props = defineProps<{
  env: AccessEnv
  envName: string
  /** 这个环境里的应用，筛选里的来源系统从它来；null 是没有取到 */
  apps: AccessApp[] | null
  /** 调用日志能看近多少天的；没有取到是 null */
  retentionDays: number | null
}>()

const source = ref('all')
const result = ref<'all' | 'ok' | 'fail'>('all')
const rows = ref<AccessCallLog[]>([])
const nextCursor = ref<string | undefined>()
const loading = ref(false)
const failed = ref(false)
let seq = 0

const sources = computed(() => [...new Set((props.apps ?? []).map((a) => a.sourceSystem))])

async function load(more: boolean): Promise<void> {
  const mine = ++seq
  loading.value = true
  failed.value = false
  try {
    const page = await listDownstreamAccessCallLogs({
      env: props.env,
      sourceSystem: source.value === 'all' ? undefined : source.value,
      success: result.value === 'all' ? undefined : result.value === 'ok',
      cursor: more ? nextCursor.value : undefined,
      pageSize: PAGE_SIZE,
    })
    if (mine !== seq) return
    rows.value = more ? [...rows.value, ...page.items] : page.items
    nextCursor.value = page.nextCursor
  } catch {
    if (mine !== seq) return
    if (!more) rows.value = []
    failed.value = true
  } finally {
    if (mine === seq) loading.value = false
  }
}

const reload = (): Promise<void> => load(false)

/* 换了环境：来源系统的筛选回到全部（两个环境的来源系统不一定一样），重新取。
 * 筛选本来不是“全部”时，改回全部会让下面那个 watch 去取，这里不再取一遍 */
watch(
  () => props.env,
  () => {
    if (source.value !== 'all') source.value = 'all'
    else void reload()
  },
)
watch([source, result], () => void reload())
onMounted(() => void reload())

defineExpose({ reload })

const log = (row: unknown): AccessCallLog => row as AccessCallLog
</script>

<template>
  <div class="card" data-block="logs">
    <div class="card-title">
      <span>接口调用日志<small>{{ envName }} · 保留近 {{ retentionDays ?? NO_DATA }} 天</small></span>
      <span class="right">
        <ElSelect v-model="source" size="small" style="width:150px" data-role="log-source"><ElOption label="全部来源系统" value="all" /><ElOption v-for="s in sources" :key="s" :label="s" :value="s" /></ElSelect>
        <ElSelect v-model="result" size="small" style="width:120px" data-role="log-result"><ElOption label="全部结果" value="all" /><ElOption label="成功" value="ok" /><ElOption label="失败" value="fail" /></ElSelect>
        <ElButton size="small" :loading="loading" @click="reload"><ElIcon><Refresh /></ElIcon>刷新</ElButton>
      </span>
    </div>
    <ElTable v-loading="loading" :data="rows" border size="small" :empty-text="failed || loading ? ' ' : '暂无数据'">
      <ElTableColumn label="调用时间" width="150"><template #default="{ row }"><span class="num">{{ timeText(log(row).calledAt) }}</span></template></ElTableColumn>
      <ElTableColumn label="来源系统" width="88"><template #default="{ row }"><span class="code">{{ log(row).sourceSystem }}</span></template></ElTableColumn>
      <ElTableColumn label="接口" min-width="186"><template #default="{ row }"><span class="mono">{{ log(row).api }}</span></template></ElTableColumn>
      <ElTableColumn label="批次号" min-width="168">
        <template #default="{ row }"><span v-if="log(row).batchNo" class="mono" :title="WAITING.batch">{{ log(row).batchNo }}</span><span v-else class="muted">{{ NO_DATA }}</span></template>
      </ElTableColumn>
      <ElTableColumn label="条数" width="64" align="right"><template #default="{ row }"><span class="num">{{ log(row).rowCount == null ? NO_DATA : fmt(log(row).rowCount) }}</span></template></ElTableColumn>
      <ElTableColumn label="结果" min-width="230"><template #default="{ row }"><span class="dot" :class="log(row).success ? 'ok' : 'err'"></span>{{ resultText(log(row)) }}</template></ElTableColumn>
      <ElTableColumn label="提示" width="130">
        <template #default="{ row }">
          <template v-if="log(row).hintCodes.length">
            <ElTooltip v-for="code in log(row).hintCodes" :key="code" :content="hintTip(code)" placement="top"><ElTag size="small" type="warning" effect="plain">{{ code }}</ElTag></ElTooltip>
          </template>
          <span v-else class="muted">{{ NO_DATA }}</span>
        </template>
      </ElTableColumn>
      <ElTableColumn label="耗时" width="74" align="right"><template #default="{ row }"><span class="num">{{ fmt(log(row).durationMs) }} ms</span></template></ElTableColumn>
    </ElTable>
    <div v-if="failed" class="empty-block" data-role="logs-failed">调用日志没有取到。<ElButton link type="primary" @click="reload">重新加载</ElButton></div>
    <div v-else-if="!rows.length && !loading" class="empty-block" data-role="logs-empty">当前筛选条件下没有调用记录</div>
    <div v-if="nextCursor && !failed" class="more"><ElButton size="small" :loading="loading" @click="load(true)">加载更多</ElButton></div>
    <div class="tbl-foot"><span>{{ nextCursor ? '已显示' : '共' }} {{ rows.length }} 条<template v-if="nextCursor">，还有更早的</template> · <span :title="WAITING.batch">批次的逐行处理结果还没有接口，批次号暂时不能点开</span></span><span>日志只记录调用元数据与处理状态，不含吨位等业务数值</span></div>
  </div>
</template>

<style scoped>
/* “加载更多”那一行（原型把示例日志一次全列出来，没有这一行） */
.more { margin-top: 12px; text-align: center; }
</style>
