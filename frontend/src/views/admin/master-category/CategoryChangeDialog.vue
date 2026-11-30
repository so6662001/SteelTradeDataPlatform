<script setup lang="ts">
/* 大类变更（MD-32）：品名调到另一个大类、拆分、合并、新增大类。左边填变更内容，右边是权限影响评估。
 * 这里做了左边的表单和它的校验；权限影响评估和提交要等变更流程的接口（T-M1-05），右边那一块的页面归 T-M1-14。 */
import { ElButton, ElCascader, ElCheckbox, ElCheckboxGroup, ElDatePicker, ElDialog, ElForm, ElFormItem, ElInput, ElOption, ElRadio, ElRadioGroup, ElSelect } from 'element-plus'
import { computed, reactive, watch } from 'vue'
import { useMasterCategory, type CategoryChangeType } from './store'
import { CATEGORY_CHANGE_LEAD_DAYS, WAITING, dateAfter } from './text'

const store = useMasterCategory()

const TYPE_NAMES: Record<CategoryChangeType, string> = { move: '品名调到另一个大类', split: '拆分大类', merge: '合并大类', add: '新增大类' }

const blank = () => ({
  /** 要调整的品名：[大类标识, 品名标识] */
  prod: [] as string[],
  to: '',
  from: '',
  prods: [] as string[],
  name: '',
  srcs: [] as string[],
  steel: false,
  first: '',
  eff: '',
  notify: ['受影响的厂家', '受影响的下游企业'],
  why: '',
})

const form = reactive(blank())
const effMin = computed(() => (store.categoryChange.open ? dateAfter(CATEGORY_CHANGE_LEAD_DAYS) : ''))

const type = computed(() => store.categoryChange.type)
const categories = computed(() => store.categories.value)

const productOptions = computed(() =>
  categories.value.map((c) => ({ value: c.categoryId, label: c.name, children: c.products.filter((p) => !p.longTail).map((p) => ({ value: p.productId, label: p.name })) })),
)

const productsOf = (categoryId: string) => categories.value.find((c) => c.categoryId === categoryId)?.products.filter((p) => !p.longTail) ?? []

const effBad = computed(() => !form.eff || form.eff < effMin.value)

const ready = computed(() => {
  if (type.value === 'move') return form.prod.length === 2 && !!form.to
  if (type.value === 'split') return !!form.from && form.prods.length > 0 && form.prods.length < productsOf(form.from).length && !!form.name.trim()
  if (type.value === 'merge') return form.srcs.length === 2 && !!form.name.trim()
  return !!form.name.trim()
})

const block = computed(() => {
  if (!ready.value) return type.value === 'split' && form.from && form.prods.length > 0 && form.prods.length === productsOf(form.from).length ? '不能把全部品名都拆出去' : '请填好变更内容'
  if (effBad.value) return '生效日期要留出提前通知期'
  if (!form.why.trim()) return '请填写变更原因'
  return WAITING.categoryImpact
})

watch(
  () => store.categoryChange.open,
  (open) => {
    if (open) Object.assign(form, blank(), { eff: dateAfter(CATEGORY_CHANGE_LEAD_DAYS) })
  },
)
</script>

<template>
  <ElDialog v-model="store.categoryChange.open" :title="'大类变更 · ' + TYPE_NAMES[type]" width="900px" top="5vh" :close-on-click-modal="false" data-dialog="category-change">
    <div class="cc-grid">
      <div>
        <div class="sec-title" style="margin-top:0">变更内容</div>
        <ElForm label-width="96px" size="small">
          <template v-if="type === 'move'">
            <ElFormItem label="品名" required><ElCascader v-model="form.prod" :options="productOptions" placeholder="选择要调整的品名" style="width:100%" data-role="cc-product" /></ElFormItem>
            <ElFormItem label="调到大类" required><ElSelect v-model="form.to" placeholder="选择目标大类" style="width:100%" data-role="cc-to"><ElOption v-for="c in categories.filter((x) => x.categoryId !== form.prod[0])" :key="c.categoryId" :label="c.name" :value="c.categoryId" /></ElSelect></ElFormItem>
          </template>
          <template v-else-if="type === 'split'">
            <ElFormItem label="拆分大类" required><ElSelect v-model="form.from" style="width:100%" data-role="cc-from" @change="form.prods = []"><ElOption v-for="c in categories" :key="c.categoryId" :label="c.name" :value="c.categoryId" /></ElSelect></ElFormItem>
            <ElFormItem label="拆出的品名" required><ElSelect v-model="form.prods" multiple placeholder="这些品名归到新大类" style="width:100%" data-role="cc-prods"><ElOption v-for="p in productsOf(form.from)" :key="p.productId" :label="p.name" :value="p.productId" /></ElSelect></ElFormItem>
            <ElFormItem label="新大类名称" required><ElInput v-model="form.name" placeholder="如：紧固连接件" /></ElFormItem>
          </template>
          <template v-else-if="type === 'merge'">
            <ElFormItem label="合并的大类" required><ElSelect v-model="form.srcs" multiple :multiple-limit="2" placeholder="选两个大类" style="width:100%" data-role="cc-srcs"><ElOption v-for="c in categories" :key="c.categoryId" :label="c.name" :value="c.categoryId" /></ElSelect></ElFormItem>
            <ElFormItem label="合并后名称" required><ElInput v-model="form.name" placeholder="如：板材" /></ElFormItem>
          </template>
          <template v-else>
            <ElFormItem label="大类名称" required><ElInput v-model="form.name" placeholder="如：建筑五金" /></ElFormItem>
            <ElFormItem label="计量"><ElRadioGroup v-model="form.steel"><ElRadio :value="true">钢材 · 按吨位</ElRadio><ElRadio :value="false">非钢材 · 按数量</ElRadio></ElRadioGroup></ElFormItem>
            <ElFormItem label="首批品名"><ElInput v-model="form.first" placeholder="如：化学锚栓、止水螺杆（可后补）" /></ElFormItem>
          </template>
          <ElFormItem label="生效日期" required><ElDatePicker v-model="form.eff" type="date" value-format="YYYY-MM-DD" :clearable="false" style="width:160px" /><span class="small" :style="{ marginLeft: '8px', color: effBad ? '#d03050' : '#8a94a3' }">{{ effBad ? `须在 ${effMin} 或之后（提前通知 ${CATEGORY_CHANGE_LEAD_DAYS} 天，示例）` : `已留出 ${CATEGORY_CHANGE_LEAD_DAYS} 天通知期` }}</span></ElFormItem>
          <ElFormItem label="提前通知"><ElCheckboxGroup v-model="form.notify"><ElCheckbox value="受影响的厂家" disabled>受影响的厂家</ElCheckbox><ElCheckbox value="受影响的下游企业" disabled>受影响的下游企业</ElCheckbox><ElCheckbox value="全部厂家公告">全部厂家公告</ElCheckbox></ElCheckboxGroup></ElFormItem>
          <ElFormItem label="变更原因" required><ElInput v-model="form.why" type="textarea" :rows="2" placeholder="为什么要改大类" /></ElFormItem>
        </ElForm>
        <div class="tip-box small blue" style="line-height:1.8">
          <b>迁移规则：</b>厂家的资格大类按登记的<b>自产品名</b>迁移。自产品名里有被调整品名的厂家，资格大类随品名走；自产品名里没有的，资格大类不变。下游企业申报的经营大类由平台按上传数据给出建议，由企业确认，平台不代改。
        </div>
      </div>
      <div>
        <div class="sec-title" style="margin-top:0">权限影响评估<small>{{ ready ? '按当前填写的内容计算' : '填好变更内容后给出' }}</small></div>
        <div v-if="!ready" class="empty-block" style="border:1px dashed var(--stp-border);border-radius:6px;padding:40px 0">先在左边填好变更内容</div>
        <div v-else class="tip-box orange small" style="margin-top:0" data-role="waiting">{{ WAITING.categoryImpact }}评估出来以前不能提交：受影响的厂家、下游企业、导出文件和定时任务要先列出来，由提交人核对。</div>
      </div>
    </div>
    <template #footer>
      <span class="small wait-note" data-role="block">{{ block }}</span>
      <ElButton @click="store.categoryChange.open = false">取消</ElButton>
      <ElButton type="primary" disabled>提交复核</ElButton>
    </template>
  </ElDialog>
</template>

<style scoped src="./master-category.css"></style>
