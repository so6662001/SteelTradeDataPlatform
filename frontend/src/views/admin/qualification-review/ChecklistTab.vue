<script setup lang="ts">
/* “材料清单配置”页签：照原型的一张清单，启用开关和“编辑”、右上角“增加材料”。
 * 清单的修改后端记在审计日志里，不进这一页下面的操作记录（那里只有审核和资格状态的记录），所以表下面的说明照实写。 */
import { Plus } from '@element-plus/icons-vue'
import { ElButton, ElIcon, ElMessage, ElSwitch, vLoading } from 'element-plus'
import { onMounted, ref } from 'vue'
import { listAdminQualificationMaterialItems, updateAdminQualificationMaterialItem, type QualificationMaterialItem } from '@/api/sdp-biz-api'
import ChecklistDialog from './ChecklistDialog.vue'
import { MATERIAL_REQUIREMENT_TEXT, MATERIAL_SCOPE_TEXT } from './text'

defineProps<{ canOperate: boolean }>()

const items = ref<QualificationMaterialItem[]>([])
const loading = ref(false)
const failed = ref(false)
let seq = 0

async function load(): Promise<void> {
  const mine = ++seq
  loading.value = true
  failed.value = false
  try {
    const list = await listAdminQualificationMaterialItems()
    if (mine !== seq) return
    items.value = list.items
  } catch {
    if (mine !== seq) return
    failed.value = true
    items.value = []
  } finally {
    if (mine === seq) loading.value = false
  }
}

onMounted(() => void load())
defineExpose({ reload: load })

const toggling = ref('')

/** 启用、停用：整项照原样送回去，只换启用。失败（比如这一类只剩这一项启用的，3768）时重新读一遍，开关回到原来的样子 */
async function toggle(item: QualificationMaterialItem, enabled: boolean): Promise<void> {
  if (toggling.value) return
  toggling.value = item.itemId
  try {
    await updateAdminQualificationMaterialItem(
      { itemId: item.itemId },
      { scope: item.scope, name: item.name, checkPoint: item.checkPoint, requirement: item.requirement, ...(item.groupName ? { groupName: item.groupName } : {}), enabled, sortNo: item.sortNo, rowVersion: item.rowVersion },
    )
    ElMessage.success(enabled ? `已启用“${item.name}”` : `已停用“${item.name}”，新提交的申请不再要求这项材料`)
  } catch {
    /* 失败的提示由请求层统一给出 */
  } finally {
    toggling.value = ''
    await load()
  }
}

const dialogOpen = ref(false)
const editing = ref<QualificationMaterialItem | null>(null)

function openItem(item: QualificationMaterialItem | null): void {
  editing.value = item
  dialogOpen.value = true
}
</script>

<template>
  <div>
    <div class="row between mb8">
      <span class="small muted">材料清单按品类配置，申请页按企业所选的资格品类显示对应的清单。<span class="ex-tag" style="margin-left:4px">清单内容为示例，待业务方确认</span></span>
      <ElButton v-if="canOperate" size="small" type="primary" plain @click="openItem(null)"><ElIcon><Plus /></ElIcon>增加材料</ElButton>
    </div>
    <div v-loading="loading" style="border:1px solid var(--stp-border);border-radius:6px;overflow:hidden">
      <div class="cfg-li hd"><span>适用品类</span><span>材料与核对要点</span><span>要求</span><span>启用</span><span>操作</span></div>
      <div v-for="c in items" :key="c.itemId" class="cfg-li" data-role="item">
        <span>{{ MATERIAL_SCOPE_TEXT[c.scope] }}</span>
        <span><b style="font-weight:500">{{ c.name }}</b><div class="small muted">{{ c.checkPoint }}</div></span>
        <span>{{ MATERIAL_REQUIREMENT_TEXT[c.requirement] }}<div v-if="c.groupName" class="small muted">{{ c.groupName }}</div></span>
        <span><ElSwitch :model-value="c.enabled" size="small" :disabled="!canOperate || !!toggling" :loading="toggling === c.itemId" @change="(v: string | number | boolean) => toggle(c, v === true)" /></span>
        <span><ElButton v-if="canOperate" link type="primary" @click="openItem(c)">编辑</ElButton><span v-else class="muted">—</span></span>
      </div>
      <div v-if="!items.length" class="cfg-li" data-role="empty">
        <span></span>
        <span class="muted">
          <template v-if="failed">材料清单没有取到，请稍后重试。<ElButton link type="primary" @click="load">重新加载</ElButton></template>
          <template v-else-if="loading">&nbsp;</template>
          <template v-else>还没有配置材料</template>
        </span>
      </div>
    </div>
    <div class="small muted mt8">停用后，新提交的申请不再要求这项材料；已提交的申请不受影响。修改记入审计日志。</div>

    <ChecklistDialog v-model="dialogOpen" :item="editing" :items="items" @saved="load" />
  </div>
</template>

<style scoped src="./qualification-review.css"></style>
