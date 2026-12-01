<script setup lang="ts">
/* 大类变更（MD-32）：品名调到另一个大类、拆分、合并、新增大类。左边填变更内容，右边是权限影响评估。
 * “品名调到另一个大类”接了主数据变更流程：左边填好以后，页面建一张草稿让后端评估（把变更试做一遍，列出受影响的对象、
 * 按自产品名迁移以后各厂家的资格大类怎么变），改了内容就重新评估；核对并勾选以后提交，由另一人复核。
 * 没有提交就关掉弹窗的，把这张草稿放弃掉。公示期和最早的生效日期用评估结果里后端给的；评估出来以前先按原型的 30 天提示。
 * 拆分、合并、新增大类：接口新建大类要大类编码等原型表单里没有的字段，现在提交不了，右边说明（见汇报）。 */
import { ElButton, ElCascader, ElCheckbox, ElCheckboxGroup, ElDatePicker, ElDialog, ElForm, ElFormItem, ElInput, ElMessage, ElMessageBox, ElOption, ElRadio, ElRadioGroup, ElSelect, vLoading } from 'element-plus'
import { computed, reactive, ref, watch } from 'vue'
import { assessMasterChange, createMasterChange, reviseMasterChange, submitMasterChange, updateMasterChange, type MasterChangeDetail, type MasterChangeDraftRequest } from '@/api/sdp-biz-api'
import { isApiError } from '@/request'
import { abandonChange } from './flow'
import PermissionImpact from './PermissionImpact.vue'
import { useMasterCategory, type CategoryChangeType } from './store'
import { CATEGORY_CHANGE_LEAD_DAYS, WAITING, dateAfter } from './text'

const store = useMasterCategory()

const TYPE_NAMES: Record<CategoryChangeType, string> = { move: '品名调到另一个大类', split: '拆分大类', merge: '合并大类', add: '新增大类' }

/** 填好以后停多久再去评估（毫秒），免得每改一下都发请求 */
const ASSESS_DELAY = 400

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
  ack: false,
})

const form = reactive(blank())

const type = computed(() => store.categoryChange.type)
const categories = computed(() => store.categories.value)

const productOptions = computed(() =>
  categories.value.map((c) => ({ value: c.categoryId, label: c.name, children: c.products.filter((p) => !p.longTail).map((p) => ({ value: p.productId, label: p.name })) })),
)

const productsOf = (categoryId: string) => categories.value.find((c) => c.categoryId === categoryId)?.products.filter((p) => !p.longTail) ?? []

const ready = computed(() => {
  if (type.value === 'move') return form.prod.length === 2 && !!form.to
  if (type.value === 'split') return !!form.from && form.prods.length > 0 && form.prods.length < productsOf(form.from).length && !!form.name.trim()
  if (type.value === 'merge') return form.srcs.length === 2 && !!form.name.trim()
  return !!form.name.trim()
})

/* ---- 权限影响评估：一张草稿，内容变了就重新评估 ---- */

/** 后端的这张草稿；还没有建时是 null */
const change = ref<MasterChangeDetail | null>(null)
const assess = reactive({ state: 'idle' as 'idle' | 'loading' | 'failed' | 'ok', error: '', key: '' })
const working = ref(false)
let timer: ReturnType<typeof setTimeout> | undefined
let seq = 0
/** 评估的请求一个接一个做，免得两次改动同时去动同一张草稿 */
let chain: Promise<void> = Promise.resolve()

const draft = computed<MasterChangeDraftRequest | null>(() => {
  if (type.value !== 'move' || !ready.value) return null
  const from = categories.value.find((c) => c.categoryId === form.prod[0])
  const product = from?.products.find((p) => p.productId === form.prod[1])
  const to = categories.value.find((c) => c.categoryId === form.to)
  if (!from || !product || !to) return null
  return {
    categoryCode: from.categoryCode,
    target: `大类变更 · ${TYPE_NAMES.move}`,
    content: `${product.name}：${from.name} → ${to.name}`,
    ops: [{ kind: 'product_move', body: { productId: product.productId, targetCategoryId: to.categoryId } }],
  }
})

const permission = computed(() => (assess.state === 'ok' ? (change.value?.impact?.permission ?? null) : null))
const noticeDays = computed(() => permission.value?.noticeDays ?? CATEGORY_CHANGE_LEAD_DAYS)
const effMin = computed(() => permission.value?.earliestEffectiveDate ?? (store.categoryChange.open ? dateAfter(CATEGORY_CHANGE_LEAD_DAYS) : ''))
const effBad = computed(() => !form.eff || form.eff < effMin.value)

async function runAssess(request: MasterChangeDraftRequest, key: string, mine: number): Promise<void> {
  try {
    let c = change.value
    if (!c) {
      c = await createMasterChange(request, { silent: true })
    } else {
      if (c.status === 'assessing') c = await reviseMasterChange({ changeId: c.changeId }, { silent: true })
      change.value = c
      c = await updateMasterChange({ changeId: c.changeId }, { revision: c.revision, ...request }, { silent: true })
    }
    change.value = c
    c = await assessMasterChange({ changeId: c.changeId }, { silent: true })
    change.value = c
    if (mine !== seq) return
    Object.assign(assess, { state: 'ok', error: '', key })
  } catch (err) {
    if (mine !== seq) return
    Object.assign(assess, { state: 'failed', error: isApiError(err) && err.kind === 'biz' ? err.message : '', key: '' })
  }
}

function schedule(now = false): void {
  clearTimeout(timer)
  const request = draft.value
  if (!request) {
    seq++
    Object.assign(assess, { state: 'idle', error: '', key: '' })
    return
  }
  const key = JSON.stringify(request)
  if (key === assess.key && assess.state === 'ok') return
  const mine = ++seq
  form.ack = false
  Object.assign(assess, { state: 'loading', error: '' })
  timer = setTimeout(() => {
    chain = chain.then(() => (mine === seq ? runAssess(request, key, mine) : undefined))
  }, now ? 0 : ASSESS_DELAY)
}

watch(draft, () => schedule())

const block = computed(() => {
  if (!ready.value) return type.value === 'split' && form.from && form.prods.length > 0 && form.prods.length === productsOf(form.from).length ? '不能把全部品名都拆出去' : '请填好变更内容'
  if (effBad.value) return '生效日期要留出提前通知期'
  if (!form.why.trim()) return '请填写变更原因'
  if (type.value !== 'move') return '这种大类变更现在提交不了，见右边的说明'
  if (assess.state === 'loading') return '权限影响评估还没有出来'
  if (assess.state !== 'ok' || !permission.value) return '权限影响评估没有通过'
  if (permission.value.losses.length) return '有厂家会失去范围，不能提交'
  if (!form.ack) return '请核对权限影响评估并勾选确认'
  return ''
})

async function submit(): Promise<void> {
  const c = change.value
  const request = draft.value
  if (working.value || block.value || !c || !request) return
  try {
    await ElMessageBox.confirm(`${request.content}。生效日期 ${form.eff}。提交后须由另一人复核，并提前通知受影响的厂家和下游企业。`, '提交复核？', { confirmButtonText: '提交复核', cancelButtonText: '再想想', type: 'warning' })
  } catch {
    return
  }
  working.value = true
  try {
    const done = await submitMasterChange({ changeId: c.changeId }, { reason: form.why.trim(), effectiveDate: form.eff, impactAcked: true })
    change.value = null
    ElMessage.success(`大类变更已提交复核（${done.changeNo}），权限影响评估随复核单保存`)
    store.categoryChange.open = false
    document.getElementById('pend')?.scrollIntoView({ block: 'center' })
  } catch {
    /* 失败的原因由请求层统一提示，弹窗留着 */
  } finally {
    working.value = false
  }
}

watch(
  () => store.categoryChange.open,
  (open) => {
    clearTimeout(timer)
    seq++
    if (open) {
      change.value = null
      Object.assign(assess, { state: 'idle', error: '', key: '' })
      Object.assign(form, blank(), { eff: dateAfter(CATEGORY_CHANGE_LEAD_DAYS) })
      return
    }
    /* 没有提交就关掉：评估用的草稿不留着。等正在做的评估做完再放弃 */
    const left = chain
    chain = left.then(async () => {
      const c = change.value
      change.value = null
      if (c) await abandonChange(c)
      await store.loadChanges()
    })
  },
)

defineExpose({ form, assess, change })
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
          <ElFormItem label="生效日期" required><ElDatePicker v-model="form.eff" type="date" value-format="YYYY-MM-DD" :clearable="false" style="width:160px" /><span class="small" :style="{ marginLeft: '8px', color: effBad ? '#d03050' : '#8a94a3' }">{{ effBad ? `须在 ${effMin} 或之后（提前通知 ${noticeDays} 天${permission ? '' : '，示例'}）` : `已留出 ${noticeDays} 天通知期` }}</span></ElFormItem>
          <ElFormItem label="提前通知"><ElCheckboxGroup v-model="form.notify"><ElCheckbox value="受影响的厂家" disabled>受影响的厂家</ElCheckbox><ElCheckbox value="受影响的下游企业" disabled>受影响的下游企业</ElCheckbox><ElCheckbox value="全部厂家公告" disabled :title="WAITING.notifyAll">全部厂家公告</ElCheckbox></ElCheckboxGroup></ElFormItem>
          <ElFormItem label="变更原因" required><ElInput v-model="form.why" type="textarea" :rows="2" placeholder="为什么要改大类" /></ElFormItem>
        </ElForm>
        <div class="tip-box small blue" style="line-height:1.8">
          <b>迁移规则：</b>厂家的资格大类按登记的<b>自产品名</b>迁移。自产品名里有被调整品名的厂家，资格大类随品名走；自产品名里没有的，资格大类不变。下游企业申报的经营大类由平台按上传数据给出建议，由企业确认，平台不代改。
        </div>
      </div>
      <div>
        <div class="sec-title" style="margin-top:0">权限影响评估<small>{{ ready ? '按当前填写的内容计算' : '填好变更内容后给出' }}</small></div>
        <div v-if="!ready" class="empty-block" style="border:1px dashed var(--stp-border);border-radius:6px;padding:40px 0">先在左边填好变更内容</div>
        <div v-else-if="type !== 'move'" class="tip-box orange small" style="margin-top:0" data-role="waiting">{{ WAITING.categoryOps }}</div>
        <div v-else-if="assess.state === 'failed'" class="empty-block" style="border:1px dashed var(--stp-border);border-radius:6px;padding:40px 12px" data-role="assess-failed">{{ assess.error ? `评估没有通过：${assess.error}` : '权限影响评估没有取到' }}　<ElButton link type="primary" @click="schedule(true)">重试</ElButton></div>
        <div v-else-if="!permission" v-loading="true" class="empty-block" style="padding:40px 0">&nbsp;</div>
        <template v-else>
          <PermissionImpact :permission="permission" />
          <div v-for="w in change?.impact?.warnings ?? []" :key="w" class="tip-box orange small mt8">{{ w }}</div>
          <ElCheckbox v-model="form.ack" class="mt8" data-role="ack">我已核对权限影响评估，受影响的名单随复核单保存</ElCheckbox>
        </template>
      </div>
    </div>
    <template #footer>
      <span class="small wait-note" data-role="block">{{ block }}</span>
      <ElButton @click="store.categoryChange.open = false">取消</ElButton>
      <ElButton type="primary" :disabled="!!block" :loading="working" @click="submit">提交复核</ElButton>
    </template>
  </ElDialog>
</template>

<style scoped src="./master-category.css"></style>
