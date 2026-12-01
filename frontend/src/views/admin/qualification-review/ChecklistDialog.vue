<script setup lang="ts">
/* 增加、编辑材料清单的一项，照原型。比原型多一个“组名”：要求选“同组任选其一”时后端要知道它和谁一组（3768），
 * 可以选同一个适用范围里已有的组，也可以新写一个。修改时带上读到的行版本，别人改过了后端拒绝（3769）。 */
import { ElButton, ElDialog, ElForm, ElFormItem, ElInput, ElMessage, ElOption, ElRadio, ElRadioGroup, ElSelect } from 'element-plus'
import { computed, reactive, ref, watch } from 'vue'
import {
  createAdminQualificationMaterialItem,
  updateAdminQualificationMaterialItem,
  type QualificationMaterialItem,
  type QualificationMaterialRequirement,
  type QualificationMaterialScope,
} from '@/api/sdp-biz-api'
import { MATERIAL_REQUIREMENT_TEXT, MATERIAL_SCOPE_OPTIONS } from './text'

/* 后端 QualificationChecklistService 里这几项的上限，超了是 3768 */
const MAX_NAME = 100
const MAX_CHECK_POINT = 300
const MAX_GROUP = 60

const props = defineProps<{
  modelValue: boolean
  /** 编辑哪一项；null 是增加 */
  item: QualificationMaterialItem | null
  /** 现在的全部清单项，用来列出已有的组名 */
  items: QualificationMaterialItem[]
}>()
const emit = defineEmits<{ 'update:modelValue': [open: boolean]; saved: [] }>()

const open = computed({ get: () => props.modelValue, set: (v: boolean) => emit('update:modelValue', v) })

const form = reactive<{ scope: QualificationMaterialScope; name: string; checkPoint: string; requirement: QualificationMaterialRequirement; groupName: string }>({
  scope: 'ALL',
  name: '',
  checkPoint: '',
  requirement: 'REQUIRED',
  groupName: '',
})
const saving = ref(false)

watch(
  () => props.modelValue,
  (now) => {
    if (!now) return
    const i = props.item
    form.scope = i?.scope ?? 'ALL'
    form.name = i?.name ?? ''
    form.checkPoint = i?.checkPoint ?? ''
    form.requirement = i?.requirement ?? 'REQUIRED'
    form.groupName = i?.groupName ?? ''
    saving.value = false
  },
)

const groups = computed(() => [...new Set(props.items.filter((i) => i.scope === form.scope && i.groupName).map((i) => i.groupName as string))])
const grouped = computed(() => form.requirement === 'ANY_OF_GROUP')
const ready = computed(() => !!form.name.trim() && (!grouped.value || !!form.groupName.trim()))

async function save(): Promise<void> {
  if (!ready.value || saving.value) return
  if (grouped.value && form.groupName.trim().length > MAX_GROUP) {
    ElMessage.warning(`组名最长 ${MAX_GROUP} 个字符`)
    return
  }
  const body = {
    scope: form.scope,
    name: form.name.trim(),
    checkPoint: form.checkPoint.trim(),
    requirement: form.requirement,
    ...(grouped.value ? { groupName: form.groupName.trim() } : {}),
  }
  saving.value = true
  try {
    if (props.item) await updateAdminQualificationMaterialItem({ itemId: props.item.itemId }, { ...body, enabled: props.item.enabled, sortNo: props.item.sortNo, rowVersion: props.item.rowVersion })
    else await createAdminQualificationMaterialItem(body)
    ElMessage.success(props.item ? '材料已修改，对以后提交的申请生效' : '材料已增加，对以后提交的申请生效')
    emit('saved')
    open.value = false
  } catch {
    /* 失败的提示由请求层统一给出，弹窗留着；被别人改过的（3769）关掉重新打开就是新的 */
    emit('saved')
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <ElDialog v-model="open" :title="item ? '编辑材料' : '增加材料'" width="520px" append-to-body>
    <ElForm label-width="84px" @submit.prevent>
      <ElFormItem label="适用品类">
        <ElSelect v-model="form.scope" style="width:100%"><ElOption v-for="s in MATERIAL_SCOPE_OPTIONS" :key="s.value" :label="s.label" :value="s.value" /></ElSelect>
      </ElFormItem>
      <ElFormItem label="材料名称"><ElInput v-model="form.name" :maxlength="MAX_NAME" /></ElFormItem>
      <ElFormItem label="核对要点"><ElInput v-model="form.checkPoint" type="textarea" :rows="2" :maxlength="MAX_CHECK_POINT" /></ElFormItem>
      <ElFormItem label="要求">
        <ElRadioGroup v-model="form.requirement">
          <ElRadio value="REQUIRED">{{ MATERIAL_REQUIREMENT_TEXT.REQUIRED }}</ElRadio>
          <ElRadio value="ANY_OF_GROUP">{{ MATERIAL_REQUIREMENT_TEXT.ANY_OF_GROUP }}</ElRadio>
        </ElRadioGroup>
      </ElFormItem>
      <ElFormItem v-if="grouped" label="组名" data-role="group">
        <ElSelect v-model="form.groupName" filterable allow-create default-first-option style="width:100%" placeholder="同一组的材料交一份就行；选已有的组，或者写一个新的组名">
          <ElOption v-for="g in groups" :key="g" :label="g" :value="g" />
        </ElSelect>
      </ElFormItem>
    </ElForm>
    <template #footer>
      <ElButton @click="open = false">取消</ElButton>
      <ElButton type="primary" :disabled="!ready" :loading="saving" @click="save">保存</ElButton>
    </template>
  </ElDialog>
</template>
