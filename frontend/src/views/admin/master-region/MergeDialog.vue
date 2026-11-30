<script setup lang="ts">
/* 合并重复仓库的弹窗：选同一个地级市里的目标仓库，看影响评估，确认以后合并（不能撤销）。
 * 目标只列启用的仓库。同市的仓库多于一页时，在下拉框里输入名称去找。 */
import { ElButton, ElDialog, ElForm, ElFormItem, ElMessage, ElOption, ElSelect, ElTag, vLoading } from 'element-plus'
import { computed, ref, watch } from 'vue'
import { getWarehouse, listWarehouses, mergeWarehouse, previewWarehouseMerge, type Warehouse, type WarehouseMergePreview } from '@/api/sdp-biz-api'
import { countText, rowCountText } from './text'

/** 一次列出多少个可选的目标（接口一页最多 100） */
const TARGET_PAGE = 100

const props = defineProps<{
  modelValue: boolean
  /** 被合并的仓库 */
  source: Warehouse | null
}>()

const emit = defineEmits<{ 'update:modelValue': [open: boolean]; merged: [target: Warehouse, source: Warehouse] }>()

const open = computed({ get: () => props.modelValue, set: (v: boolean) => emit('update:modelValue', v) })

const targets = ref<Warehouse[]>([])
const targetsLoading = ref(false)
const hasMoreTargets = ref(false)
const targetId = ref('')
const preview = ref<WarehouseMergePreview | null>(null)
const previewLoading = ref(false)
const merging = ref(false)
let seq = 0

async function loadTargets(keyword = ''): Promise<void> {
  const source = props.source
  if (!source) return
  const mine = ++seq
  targetsLoading.value = true
  try {
    const page = await listWarehouses({ regionCode: source.cityCode, status: 'enabled', pageSize: TARGET_PAGE, ...(keyword.trim() ? { keyword: keyword.trim() } : {}) })
    if (mine !== seq) return
    targets.value = page.items.filter((w) => w.warehouseId !== source.warehouseId)
    if (!keyword.trim()) hasMoreTargets.value = page.nextCursor !== null
  } catch {
    if (mine === seq) targets.value = []
  } finally {
    if (mine === seq) targetsLoading.value = false
  }
}

watch(
  () => props.modelValue,
  async (now) => {
    if (!now || !props.source) return
    const source = props.source
    targets.value = []
    targetId.value = ''
    preview.value = null
    hasMoreTargets.value = false
    merging.value = false
    await loadTargets()
    if (!props.modelValue || props.source !== source) return
    /* 标着疑似重复的，默认选它疑似重复的那一个 */
    if (source.suspectedDuplicate && source.duplicateOfId) {
      let dup = targets.value.find((w) => w.warehouseId === source.duplicateOfId)
      if (!dup) {
        const found = await getWarehouse({ warehouseId: source.duplicateOfId }, { silent: true }).catch(() => null)
        if (found && found.status === 'enabled' && found.cityCode === source.cityCode) {
          dup = found
          targets.value = [found, ...targets.value]
        }
      }
      if (dup && props.modelValue && props.source === source) targetId.value = dup.warehouseId
    }
  },
)

watch(targetId, async (id) => {
  preview.value = null
  const source = props.source
  if (!id || !source) return
  previewLoading.value = true
  try {
    const result = await previewWarehouseMerge({ warehouseId: source.warehouseId, targetId: id })
    if (targetId.value === id) preview.value = result
  } catch {
    /* 不能合并的（不同市、目标已停用、已经合并过）后端在这里就拒绝，请求层已经提示；把选择清掉 */
    if (targetId.value === id) targetId.value = ''
  } finally {
    previewLoading.value = false
  }
})

async function merge(): Promise<void> {
  const source = props.source
  if (!source || !targetId.value || merging.value) return
  merging.value = true
  try {
    const target = await mergeWarehouse({ warehouseId: source.warehouseId }, { targetId: targetId.value })
    ElMessage.success('已合并，别名已迁移')
    emit('merged', target, source)
    open.value = false
  } catch {
    /* 请求层已经提示 */
  } finally {
    merging.value = false
  }
}
</script>

<template>
  <ElDialog v-model="open" title="合并重复仓库" width="640px">
    <template v-if="source">
      <ElForm label-width="110px" @submit.prevent>
        <ElFormItem label="被合并仓库"><b>{{ source.name }}</b><span class="muted small" style="margin-left:8px">{{ source.warehouseCode }} · {{ source.address }}</span></ElFormItem>
        <ElFormItem label="合并到">
          <ElSelect v-model="targetId" placeholder="选择同一地级市内的标准仓库" style="width:100%" :loading="targetsLoading" :filterable="hasMoreTargets" :remote="hasMoreTargets" :remote-method="loadTargets" no-data-text="同一地级市内没有别的启用的标准仓库">
            <ElOption v-for="w in targets" :key="w.warehouseId" :label="w.name + '（' + w.warehouseCode + '）'" :value="w.warehouseId" />
          </ElSelect>
          <div v-if="hasMoreTargets" class="small muted" style="line-height:1.6;width:100%">同市的仓库较多，下拉框里只列出一部分；输入名称可以查找。</div>
        </ElFormItem>
      </ElForm>
      <div v-loading="previewLoading">
        <template v-if="preview">
          <div class="small muted">合并前影响评估</div>
          <div class="impact">
            <div><span>受影响企业数</span><b class="num">{{ preview.enterpriseCount === null ? countText(null) : countText(preview.enterpriseCount) + ' 家' }}</b></div>
            <div><span>企业侧映射</span><b class="num">{{ preview.mappingCount === null ? countText(null) : countText(preview.mappingCount) + ' 条' }}</b></div>
            <div><span>历史数据量</span><b class="num">{{ rowCountText(preview.historyRowCount) }}</b></div>
            <div><span>别名迁移</span><b class="num">{{ countText(preview.aliasMoveCount) }} 个</b></div>
          </div>
          <table class="plain-table">
            <tbody>
              <tr><td style="width:170px">地区口径是否变化</td><td><ElTag size="small" type="success">不变</ElTag>　两个仓库同属{{ preview.source.cityName }}，省、市层级聚合结果不受影响</td></tr>
              <tr><td>是否触发重算</td><td>仓库级自查汇总重算；对上游的省、市层级聚合无需重算</td></tr>
              <tr><td>企业侧可见变化</td><td>企业自查页中仓库标准名称变更</td></tr>
            </tbody>
          </table>
        </template>
      </div>
      <div class="tip-box orange small mt12">仅允许同一地级市内的仓库合并。跨市合并会改变历史数据的地区归属，不提供此操作。合并后被合并仓库的名称与别名全部迁入目标仓库的别名库，操作留痕且不可撤销。</div>
    </template>
    <template #footer><ElButton @click="open = false">取消</ElButton><ElButton type="primary" :disabled="!targetId || !preview" :loading="merging" @click="merge">确认合并</ElButton></template>
  </ElDialog>
</template>

<style scoped>
.impact { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 10px; margin: 12px 0; }
.impact div { border: 1px solid var(--stp-border); border-radius: 6px; padding: 10px 12px; }
.impact span { font-size: 12px; color: var(--stp-sub); }
.impact b { display: block; font-size: 17px; margin-top: 4px; }
</style>
