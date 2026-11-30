<script setup lang="ts">
/* 新增标准品名：所属大类、品名、别名、参照品名、生效日期和原因。
 * 校验照原型做（必填、不能和已有的标准品名重名）；提交要走变更流程（T-M1-05），现在停在“提交复核”前面。 */
import { ElButton, ElDatePicker, ElDialog, ElForm, ElFormItem, ElInput, ElOption, ElSelect } from 'element-plus'
import { computed, reactive, watch } from 'vue'
import { useMasterCategory } from './store'
import { EFFECT_LEAD_DAYS, NO_DATA, WAITING, beforeDate, dateAfter } from './text'

const store = useMasterCategory()

const form = reactive({ categoryId: '', name: '', alias: '', refId: '', eff: '', reason: '' })
const effMin = computed(() => (store.newProduct.open ? dateAfter(EFFECT_LEAD_DAYS) : ''))

const category = computed(() => store.categories.value.find((c) => c.categoryId === form.categoryId) ?? null)
const refs = computed(() => category.value?.products.filter((p) => !p.longTail) ?? [])

const templateName = computed(() => {
  const c = category.value
  if (!c) return NO_DATA
  return c.templateCodes.map((code) => store.templateOf(code)?.name ?? code).join('、') || NO_DATA
})

const unitText = computed(() => {
  const c = category.value
  if (!c) return NO_DATA
  if (c.measureType === 'tonnage') return '吨（钢材按重量统计）'
  const ref = refs.value.find((p) => p.productId === form.refId) ?? refs.value[0]
  return `数量，单位随参照品名（${ref?.quantityUnit ?? NO_DATA}），不折算吨位`
})

const duplicated = computed(() => {
  const name = form.name.trim()
  return !!name && store.categories.value.some((c) => c.products.some((p) => p.name === name))
})

const block = computed(() => {
  if (!form.categoryId) return '请选择所属大类'
  if (!form.name.trim()) return '请填写标准品名'
  if (duplicated.value) return '已有同名的标准品名'
  if (!form.refId) return '请选择参照品名'
  if (!form.reason.trim()) return '请填写新增原因'
  return ''
})

watch(
  () => store.newProduct.open,
  (open) => {
    if (!open) return
    const selected = store.selectedProductId.value ? store.findProduct(store.selectedProductId.value) : null
    Object.assign(form, { categoryId: selected ? selected.category.categoryId : '', name: '', alias: '', refId: '', eff: dateAfter(EFFECT_LEAD_DAYS), reason: '' })
  },
)
</script>

<template>
  <ElDialog v-model="store.newProduct.open" title="新增标准品名" width="600px" data-dialog="new-product">
    <ElForm label-width="110px">
      <ElFormItem label="所属大类" required><ElSelect v-model="form.categoryId" style="width:260px" data-role="np-category" @change="form.refId = ''"><ElOption v-for="c in store.categories.value" :key="c.categoryId" :label="c.name" :value="c.categoryId" /></ElSelect><span class="small muted" style="margin-left:10px">统计维度模板：{{ templateName }}</span></ElFormItem>
      <ElFormItem label="标准品名" required><ElInput v-model="form.name" style="width:260px" maxlength="20" placeholder="如 耐候卷板" /><div v-if="duplicated" class="small" style="color:#e5484d">已有同名的标准品名</div></ElFormItem>
      <ElFormItem label="别名"><ElInput v-model="form.alias" placeholder="选填，多个用顿号分隔；用于自动匹配企业 ERP 里的写法" /></ElFormItem>
      <ElFormItem label="参照品名" required><ElSelect v-model="form.refId" style="width:260px" placeholder="选择同大类的一个品名" data-role="np-ref"><ElOption v-for="r in refs" :key="r.productId" :label="r.name" :value="r.productId" /></ElSelect><div class="small muted">规格属性模板、分段方案先从参照品名复制，生效后可以在本页分别修改。</div></ElFormItem>
      <ElFormItem label="计量单位">{{ unitText }}</ElFormItem>
      <ElFormItem label="生效日期" required><ElDatePicker v-model="form.eff" type="date" value-format="YYYY-MM-DD" :disabled-date="beforeDate(effMin)" :clearable="false" style="width:180px" /><span class="small muted" style="margin-left:10px">不早于 {{ effMin }}，须提前经字典接口下发</span></ElFormItem>
      <ElFormItem label="新增原因" required><ElInput v-model="form.reason" type="textarea" :rows="2" placeholder="例如：待映射队列里该写法出现的企业数已超过拆分阈值" /></ElFormItem>
    </ElForm>
    <div class="tip-box small">新增的品名不开放实际取值，披露只到段；生效前接口不接收该品名，企业报送的相关货物仍归入“其他品名”。历史数据不重算。</div>
    <div class="tip-box orange small mt8" data-role="waiting">{{ WAITING.submit }}</div>
    <template #footer><span class="small wait-note" data-role="block">{{ block }}</span><ElButton @click="store.newProduct.open = false">取消</ElButton><ElButton type="primary" disabled>提交复核</ElButton></template>
  </ElDialog>
</template>

<style scoped src="./master-category.css"></style>
