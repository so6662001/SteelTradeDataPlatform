<script setup lang="ts">
/* 维护品类受理范围：受理和不受理各一栏（一行一个大类）、生效日期、调整原因。
 * 两栏的初始内容是品类树里受理和不受理的大类；把一个大类从一栏挪到另一栏就是“调整受理范围”，
 * 走主数据变更流程：填好提交，建变更单、评估、提交连着做，由另一人复核。
 * 接口只能调整品类树里已有的大类受理不受理；栏里写了品类树里没有的东西提交不了，页面上说明。 */
import { ElButton, ElDatePicker, ElDialog, ElForm, ElFormItem, ElInput, ElMessage, ElMessageBox } from 'element-plus'
import { computed, reactive, ref, watch } from 'vue'
import { submitDirect } from './flow'
import { useMasterCategory } from './store'
import { EFFECT_LEAD_DAYS, beforeDate, dateAfter } from './text'

const store = useMasterCategory()

const form = reactive({ yes: '', no: '', eff: '', reason: '' })
const base = reactive({ yes: '', no: '' })
const working = ref(false)
/** 生效日期不早于提交后第 7 日（原型的口径；后端只要求不早于今天） */
const effMin = computed(() => (store.scope.open ? dateAfter(EFFECT_LEAD_DAYS) : ''))

const list = (s: string): string[] => s.split('\n').map((x) => x.trim()).filter(Boolean)
const lines = (s: string): string => list(s).join('\n')

const changed = computed(() => lines(form.yes) !== base.yes || lines(form.no) !== base.no)

/** 两栏和品类树对一遍：哪些大类的受理不受理变了；栏里有什么对不上 */
const plan = computed(() => {
  const yes = list(form.yes)
  const no = list(form.no)
  const all = store.categories.value
  const unknown = [...yes, ...no].filter((n) => !all.some((c) => c.name === n))
  const both = yes.filter((n) => no.includes(n))
  const missing = all.filter((c) => !yes.includes(c.name) && !no.includes(c.name)).map((c) => c.name)
  const moved = all.filter((c) => (yes.includes(c.name) ? !c.accepted : c.accepted))
  return { unknown, both, missing, moved }
})

const block = computed(() => {
  if (!changed.value) return '还没有修改'
  const p = plan.value
  if (p.unknown.length) return `品类树里没有“${p.unknown[0]}”这个大类；新增大类请用“大类变更”`
  if (p.both.length) return `“${p.both[0]}”两栏里都有`
  if (p.missing.length) return `“${p.missing[0]}”没有写在任何一栏`
  if (!p.moved.length) return '还没有修改'
  if (!form.eff || form.eff < effMin.value) return `生效日期不能早于 ${effMin.value}`
  if (!form.reason.trim()) return '请填写调整原因'
  return ''
})

async function submit(): Promise<void> {
  if (working.value || block.value) return
  const moved = plan.value.moved
  const content = [
    moved.some((c) => !c.accepted) ? `纳入受理范围：${moved.filter((c) => !c.accepted).map((c) => c.name).join('、')}` : '',
    moved.some((c) => c.accepted) ? `移出受理范围：${moved.filter((c) => c.accepted).map((c) => c.name).join('、')}` : '',
  ].filter(Boolean).join('；')
  try {
    await ElMessageBox.confirm(`${content}。生效日期 ${form.eff}。提交后须由另一人复核。`, '提交复核？', { confirmButtonText: '提交复核', cancelButtonText: '再想想', type: 'warning' })
  } catch {
    return
  }
  working.value = true
  try {
    const done = await submitDirect(
      { target: '品类受理范围', content, ops: [{ kind: 'category_acceptance', body: { acceptance: moved.map((c) => ({ categoryCode: c.categoryCode, accepted: !c.accepted })) } }] },
      { reason: form.reason.trim(), effectiveDate: form.eff },
    )
    ElMessage.success(`已提交复核（${done.changeNo}），须由另一人复核后生效`)
    store.scope.open = false
    void store.loadChanges()
  } catch {
    /* 失败的原因由请求层统一提示，弹窗留着 */
  } finally {
    working.value = false
  }
}

watch(
  () => store.scope.open,
  (open) => {
    if (!open) return
    base.yes = store.categories.value.filter((c) => c.accepted).map((c) => c.name).join('\n')
    base.no = store.categories.value.filter((c) => !c.accepted).map((c) => c.name).join('\n')
    Object.assign(form, { yes: base.yes, no: base.no, eff: dateAfter(EFFECT_LEAD_DAYS), reason: '' })
  },
)
</script>

<template>
  <ElDialog v-model="store.scope.open" title="维护品类受理范围" width="760px" data-dialog="scope">
    <div class="grid c2" style="margin-bottom:10px">
      <div><div class="small muted mb8">受理（一行一条）</div><ElInput v-model="form.yes" type="textarea" :rows="7" data-role="scope-yes" /></div>
      <div><div class="small muted mb8">不受理（一行一条）</div><ElInput v-model="form.no" type="textarea" :rows="7" data-role="scope-no" /></div>
    </div>
    <ElForm label-width="96px">
      <ElFormItem label="生效日期" required><ElDatePicker v-model="form.eff" type="date" value-format="YYYY-MM-DD" :disabled-date="beforeDate(effMin)" :clearable="false" style="width:180px" /><span class="small muted" style="margin-left:10px">不早于 {{ effMin }}</span></ElFormItem>
      <ElFormItem label="调整原因" required><ElInput v-model="form.reason" type="textarea" :rows="2" /></ElFormItem>
    </ElForm>
    <div class="tip-box orange small">受理范围的调整须经主数据评审，并提前公告全部下游企业。缩小范围时，已入库的历史数据保留，不再接收新数据；扩大范围时，新品类须先配好统计维度模板和计量单位。</div>
    <template #footer><span class="small wait-note" data-role="block">{{ block }}</span><ElButton @click="store.scope.open = false">取消</ElButton><ElButton type="primary" :disabled="!!block" :loading="working" @click="submit">提交复核</ElButton></template>
  </ElDialog>
</template>

<style scoped src="./master-category.css"></style>
