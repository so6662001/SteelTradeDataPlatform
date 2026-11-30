<script setup lang="ts">
/* 同步行政区划的弹窗。两步：先拿官方清单和字典比对、列出差异（不改数据），确认以后才生效。
 * 清单从本机的文件读（写法见 sync-file.ts）。比对以后字典被别人更新过的，后端拒绝生效（3609），要重新比对。 */
import { Document, Upload } from '@element-plus/icons-vue'
import { ElButton, ElCheckbox, ElDialog, ElForm, ElFormItem, ElIcon, ElInput, ElMessage, ElTable, ElTableColumn, ElTag } from 'element-plus'
import { computed, reactive, ref, watch } from 'vue'
import { applyRegionSync, previewRegionSync, type RegionSyncBatch, type RegionSyncChange, type RegionSyncDiff, type RegionSyncRequest } from '@/api/sdp-biz-api'
import { parseSyncFile, SyncFileError, type SyncList } from './sync-file'
import { LEVEL_NAMES, SYNC_CHANGE_NAMES } from './text'

/** 契约 RegionSyncRequest 里的上限 */
const MAX_VERSION = 32
const MAX_SOURCE_NOTE = 200

const props = defineProps<{ modelValue: boolean }>()
const emit = defineEmits<{ 'update:modelValue': [open: boolean]; applied: [batch: RegionSyncBatch] }>()

const open = computed({ get: () => props.modelValue, set: (v: boolean) => emit('update:modelValue', v) })

const form = reactive({ version: '', sourceNote: '', full: false })
const fileName = ref('')
const fileError = ref('')
const list = ref<SyncList | null>(null)
const diff = ref<RegionSyncDiff | null>(null)
/** 比对时用的那份请求，生效时原样带上 */
const compared = ref<RegionSyncRequest | null>(null)
const busy = ref(false)
const fileInput = ref<HTMLInputElement | null>(null)

watch(
  () => props.modelValue,
  (now) => {
    if (!now) return
    form.version = ''
    form.sourceNote = ''
    form.full = false
    fileName.value = ''
    fileError.value = ''
    list.value = null
    diff.value = null
    compared.value = null
    busy.value = false
  },
)

async function onFile(e: Event): Promise<void> {
  const input = e.target as HTMLInputElement
  const file = input.files && input.files[0]
  input.value = ''
  if (!file) return
  fileName.value = file.name
  fileError.value = ''
  list.value = null
  try {
    list.value = parseSyncFile(await file.text(), file.name)
  } catch (err) {
    fileError.value = err instanceof SyncFileError ? err.message : '文件读不出来'
  }
}

function removeFile(): void {
  fileName.value = ''
  fileError.value = ''
  list.value = null
}

const canCompare = computed(() => !!form.version.trim() && !!form.sourceNote.trim() && list.value !== null)

const miss = computed(() => {
  const names = [!form.version.trim() && '版本', !form.sourceNote.trim() && '数据来源', list.value === null && '清单文件'].filter(Boolean)
  return names.join('、')
})

async function compare(): Promise<void> {
  if (!canCompare.value || !list.value || busy.value) return
  const request: RegionSyncRequest = {
    version: form.version.trim(),
    sourceNote: form.sourceNote.trim(),
    full: form.full,
    items: list.value.items,
    ...(list.value.retired.length ? { retired: list.value.retired } : {}),
  }
  busy.value = true
  try {
    diff.value = await previewRegionSync(request)
    compared.value = request
  } catch {
    /* 清单不合法（2601）等，请求层已经按后端的提示语提示过 */
  } finally {
    busy.value = false
  }
}

function back(): void {
  diff.value = null
  compared.value = null
}

async function apply(): Promise<void> {
  if (!diff.value || !compared.value || busy.value) return
  busy.value = true
  try {
    const batch = await applyRegionSync({ ...compared.value, baseSyncId: diff.value.baseSyncId })
    ElMessage.success(`行政区划已同步到版本 ${batch.version}`)
    emit('applied', batch)
    open.value = false
  } catch {
    /* 比对以后字典被别人更新过（3609）等，请求层已经提示；回到上一步重新比对 */
    back()
  } finally {
    busy.value = false
  }
}

const names = (c: RegionSyncChange): string => {
  if (c.changeType === 'added') return c.newName ?? ''
  if (c.changeType === 'renamed') return `${c.oldName ?? ''} → ${c.newName ?? ''}`
  return c.oldName ?? c.newName ?? ''
}

const parents = (c: RegionSyncChange): string => {
  if (c.changeType === 'moved') return `${c.oldParentCode ?? '—'} → ${c.newParentCode ?? '—'}`
  if (c.changeType === 'added') return c.newParentCode ?? '—'
  return c.oldParentCode ?? '—'
}

const changeTagType = (c: RegionSyncChange): 'success' | 'warning' | 'danger' | 'info' => (c.changeType === 'disabled' ? 'danger' : c.changeType === 'added' || c.changeType === 'reenabled' ? 'success' : 'warning')
</script>

<template>
  <ElDialog v-model="open" title="同步行政区划" :width="diff ? '860px' : '600px'" destroy-on-close>
    <template v-if="!diff">
      <div class="op-desc">与国家标准的最新版本比对，有撤并或更名的列出差异，确认后生效。</div>
      <ElForm label-width="96px" @submit.prevent>
        <ElFormItem label="版本" required><ElInput v-model="form.version" placeholder="如：2025" :maxlength="MAX_VERSION" style="width:200px" /></ElFormItem>
        <ElFormItem label="数据来源" required><ElInput v-model="form.sourceNote" placeholder="官方文件的名称和发布日期" :maxlength="MAX_SOURCE_NOTE" /></ElFormItem>
        <ElFormItem label="清单文件" required>
          <div class="op-file">
            <input ref="fileInput" type="file" hidden accept=".json,.csv,.txt,application/json,text/csv,text/plain" @change="onFile">
            <ElButton size="small" @click="fileInput?.click()"><ElIcon><Upload /></ElIcon>{{ fileName ? '重新选择' : '选择文件' }}</ElButton>
            <span v-if="fileName" class="nm"><ElIcon><Document /></ElIcon>{{ fileName }}<a href="#" @click.prevent="removeFile">移除</a></span>
            <span v-else class="small muted">尚未选择</span>
          </div>
          <div v-if="fileError" class="small" style="color:#e5484d;line-height:1.6;width:100%">{{ fileError }}</div>
          <div v-else-if="list" class="small muted" style="line-height:1.6;width:100%">读到 {{ list.items.length }} 个代码<template v-if="list.retired.length">，另有 {{ list.retired.length }} 个要停用的代码</template>。</div>
          <div v-else class="small muted" style="line-height:1.6;width:100%">JSON，或者一行一个“代码,名称”的文本（.csv、.txt）。层级和上级没写的按代码推出来。</div>
        </ElFormItem>
        <ElFormItem label="清单范围">
          <ElCheckbox v-model="form.full">清单是完整的</ElCheckbox>
          <div class="small muted" style="line-height:1.6;width:100%">勾上以后：清单里出现了的上级下面，字典里启用而清单里没有的下级会被停用。省级不会因为清单里没有而停用。</div>
        </ElFormItem>
      </ElForm>
      <div class="tip-box blue small">代码只增不删：撤并的代码只停用，保留它并入了哪个代码；有标准仓库的地区被停用以后，仓库仍然指着原来的代码。这一步只比对，不改任何数据。</div>
    </template>

    <template v-else>
      <div class="op-desc">版本 {{ compared?.version }} 和字典比对的结果。还没有生效，确认以后才写进字典。</div>
      <div class="sync-counts">
        <div><span>新增</span><b class="num">{{ diff.addedCount }}</b></div>
        <div><span>更名</span><b class="num">{{ diff.renamedCount }}</b></div>
        <div><span>调整上级</span><b class="num">{{ diff.movedCount }}</b></div>
        <div><span>停用</span><b class="num">{{ diff.disabledCount }}</b></div>
        <div><span>重新启用</span><b class="num">{{ diff.reenabledCount }}</b></div>
      </div>
      <ElTable :data="diff.changes" size="small" border max-height="360">
        <ElTableColumn label="代码" width="84"><template #default="{ row }"><span class="code">{{ row.regionCode }}</span></template></ElTableColumn>
        <ElTableColumn label="变化" width="92"><template #default="{ row }"><ElTag size="small" :type="changeTagType(row as RegionSyncChange)">{{ SYNC_CHANGE_NAMES[row.changeType as RegionSyncChange['changeType']] }}</ElTag></template></ElTableColumn>
        <ElTableColumn label="层级" width="64"><template #default="{ row }">{{ LEVEL_NAMES[row.level as RegionSyncChange['level']] }}</template></ElTableColumn>
        <ElTableColumn label="名称" min-width="170"><template #default="{ row }">{{ names(row as RegionSyncChange) }}</template></ElTableColumn>
        <ElTableColumn label="上级" min-width="130"><template #default="{ row }"><span class="code">{{ parents(row as RegionSyncChange) }}</span></template></ElTableColumn>
        <ElTableColumn label="并入" width="84"><template #default="{ row }"><span v-if="row.successorCode" class="code">{{ row.successorCode }}</span><span v-else class="muted">—</span></template></ElTableColumn>
        <ElTableColumn label="该地区的标准仓库" width="130" align="right"><template #default="{ row }"><span v-if="row.warehouseCount !== null" class="num">{{ row.warehouseCount }} 个</span><span v-else class="muted">—</span></template></ElTableColumn>
        <template #empty><div class="empty-block">清单和字典一致，没有需要生效的变化</div></template>
      </ElTable>
      <div v-if="diff.truncated" class="small muted mt8">变化一共 {{ diff.changeCount }} 条，这里只列出前 {{ diff.changes.length }} 条；生效时全部写入。</div>
      <div class="tip-box orange small mt12">生效以后立即作用于全平台的地区字典，留痕。停用的地区里已有的标准仓库不动。</div>
    </template>

    <template #footer>
      <template v-if="!diff">
        <span v-if="miss" class="small" style="color:#b26a00;margin-right:12px">请填写：{{ miss }}</span>
        <ElButton @click="open = false">取消</ElButton>
        <ElButton type="primary" :disabled="!canCompare" :loading="busy" @click="compare">比对</ElButton>
      </template>
      <template v-else>
        <ElButton :disabled="busy" @click="back">返回修改</ElButton>
        <ElButton @click="open = false">取消</ElButton>
        <ElButton type="primary" :disabled="diff.changeCount === 0" :loading="busy" @click="apply">确认生效</ElButton>
      </template>
    </template>
  </ElDialog>
</template>

<style scoped>
.sync-counts { display: grid; grid-template-columns: repeat(5, minmax(0, 1fr)); gap: 10px; margin: 0 0 12px; }
.sync-counts div { border: 1px solid var(--stp-border); border-radius: 6px; padding: 10px 12px; }
.sync-counts span { font-size: 12px; color: var(--stp-sub); }
.sync-counts b { display: block; font-size: 17px; margin-top: 4px; }
</style>
