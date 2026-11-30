<script setup lang="ts">
/* 新增、编辑标准仓库的弹窗。保存即生效，后端留痕。
 * 所在地区：新增时至少选到地级，区县选填，所以每一级都可以停下来选（级联面板里每一项前面有单选圆点）；
 * 编辑时不能改（改了会改变历史数据的地区口径），只显示。区县点开一个地级时才取。 */
import { ElButton, ElCascader, ElDialog, ElForm, ElFormItem, ElInput, ElMessage, ElRadio, ElRadioGroup, ElTag, type CascaderOption, type CascaderProps } from 'element-plus'
import { computed, reactive, ref, watch } from 'vue'
import { createWarehouse, listRegions, updateWarehouse, type Region, type Warehouse, type WarehouseEditableStatus } from '@/api/sdp-biz-api'

/** 契约 WarehouseCreateRequest、WarehouseUpdateRequest 里的上限 */
const MAX_NAME = 64
const MAX_ADDRESS = 200
const MAX_ALIASES = 50

const props = defineProps<{
  modelValue: boolean
  /** 要编辑的仓库；新增时是 null */
  warehouse: Warehouse | null
  /** 省级和地级的全部 */
  regions: Region[]
}>()

const emit = defineEmits<{ 'update:modelValue': [open: boolean]; saved: [warehouse: Warehouse, created: boolean] }>()

const open = computed({ get: () => props.modelValue, set: (v: boolean) => emit('update:modelValue', v) })

const form = reactive({ name: '', region: [] as string[], address: '', aliases: [] as string[], newAlias: '', status: 'enabled' as WarehouseEditableStatus })
const saving = ref(false)
const editing = computed(() => props.warehouse !== null)

watch(
  () => props.modelValue,
  (now) => {
    if (!now) return
    const w = props.warehouse
    form.name = w ? w.name : ''
    form.region = w ? [w.provinceCode, w.cityCode, ...(w.districtCode ? [w.districtCode] : [])] : []
    form.address = w ? w.address : ''
    form.aliases = w ? [...w.aliases] : []
    form.newAlias = ''
    form.status = w && w.status === 'disabled' ? 'disabled' : 'enabled'
    saving.value = false
  },
)

/* 新增时只能选启用的地区（停用的后端不收，3602） */
const usable = computed(() => props.regions.filter((r) => r.status === 'enabled'))

const CASCADER_PROPS: CascaderProps = {
  lazy: true,
  checkStrictly: true,
  lazyLoad(node, resolve, reject): void {
    if (node.level === 0) {
      return resolve(usable.value.filter((r) => r.level === 'province').map((r) => ({ value: r.regionCode, label: r.name, disabled: !usable.value.some((c) => c.parentCode === r.regionCode) })))
    }
    if (node.level === 1) {
      return resolve(usable.value.filter((r) => r.level === 'city' && r.parentCode === node.value).map((r) => ({ value: r.regionCode, label: r.name })))
    }
    listRegions({ parentCode: String(node.value) }).then(
      (list) => resolve(list.items.filter((r) => r.status === 'enabled').map((r) => ({ value: r.regionCode, label: r.name, leaf: true }))),
      () => reject(),
    )
  },
}

/* 编辑时所在地区只显示：选项就是这个仓库自己的省、市、区县 */
const fixedOptions = computed<CascaderOption[]>(() => {
  const w = props.warehouse
  if (!w) return []
  const cityName = props.regions.find((r) => r.regionCode === w.cityCode)?.name ?? w.cityName
  const district: CascaderOption[] | undefined = w.districtCode ? [{ value: w.districtCode, label: w.districtName ?? w.districtCode }] : undefined
  return [{ value: w.provinceCode, label: w.provinceName, children: [{ value: w.cityCode, label: cityName, children: district }] }]
})

const normalize = (text: string): string => text.replace(/\s+/g, '').toLowerCase()

function addAlias(): void {
  const alias = form.newAlias.trim()
  form.newAlias = ''
  if (!alias) return
  if (form.aliases.length >= MAX_ALIASES) {
    ElMessage.warning(`一个仓库最多 ${MAX_ALIASES} 个别名`)
    return
  }
  /* 和后端比较的办法一样：忽略空白和大小写。和名称一样的、已经有的不重复加 */
  const key = normalize(alias)
  if (key === normalize(form.name) || form.aliases.some((a) => normalize(a) === key)) return
  form.aliases.push(alias)
}

const removeAlias = (alias: string): void => void form.aliases.splice(form.aliases.indexOf(alias), 1)

const canSave = computed(() => !!form.name.trim() && form.region.length >= 2)

async function save(): Promise<void> {
  if (!canSave.value || saving.value) return
  /* 输入框里还没回车的那个别名一起带上，免得白填 */
  addAlias()
  saving.value = true
  try {
    const w = props.warehouse
    const saved = w
      ? await updateWarehouse({ warehouseId: w.warehouseId }, { name: form.name.trim(), address: form.address.trim(), aliases: form.aliases, status: form.status })
      : await createWarehouse({
          name: form.name.trim(),
          cityCode: form.region[1],
          ...(form.region[2] ? { districtCode: form.region[2] } : {}),
          address: form.address.trim(),
          aliases: form.aliases,
          status: form.status,
        })
    emit('saved', saved, !w)
    open.value = false
  } catch {
    /* 重名、所在地区不能用、状态被别人改了等，请求层已经按后端的提示语提示过；弹窗留着让人改 */
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <ElDialog v-model="open" :title="warehouse ? '编辑标准仓库 · ' + warehouse.warehouseCode : '新增标准仓库'" width="560px" destroy-on-close>
    <ElForm label-width="96px" @submit.prevent>
      <ElFormItem label="仓库名称"><ElInput v-model="form.name" placeholder="如：苏州望亭库" :maxlength="MAX_NAME" /></ElFormItem>
      <ElFormItem label="所在地区">
        <ElCascader v-if="editing" :model-value="form.region" :options="fixedOptions" style="width:100%" placeholder="省 / 市 / 区县" disabled />
        <ElCascader v-else v-model="form.region" :props="CASCADER_PROPS" style="width:100%" placeholder="省 / 市 / 区县" />
        <div v-if="!editing && form.region.length === 1" class="small" style="color:#b26a00;line-height:1.6;width:100%">至少要选到地级（市），区县可以不选。</div>
      </ElFormItem>
      <ElFormItem label="详细地址"><ElInput v-model="form.address" placeholder="街道、门牌" :maxlength="MAX_ADDRESS" /></ElFormItem>
      <ElFormItem label="别名">
        <ElTag v-for="a in form.aliases" :key="a" closable type="info" style="margin:0 6px 6px 0" @close="removeAlias(a)">{{ a }}</ElTag>
        <ElInput v-model="form.newAlias" size="small" style="width:150px" placeholder="输入后回车添加" :maxlength="MAX_NAME" @keyup.enter="addAlias" />
      </ElFormItem>
      <ElFormItem label="状态"><ElRadioGroup v-model="form.status"><ElRadio value="enabled">启用</ElRadio><ElRadio value="disabled">停用</ElRadio></ElRadioGroup></ElFormItem>
    </ElForm>
    <div class="tip-box small">{{ warehouse ? '已有数据的仓库不可修改所在市（会改变历史地区口径）；确需调整请走“合并”或新建。' : '新增前请先搜索是否已存在同一仓库，避免重复建档。' }}</div>
    <template #footer><ElButton @click="open = false">取消</ElButton><ElButton type="primary" :disabled="!canSave" :loading="saving" @click="save">保存</ElButton></template>
  </ElDialog>
</template>
