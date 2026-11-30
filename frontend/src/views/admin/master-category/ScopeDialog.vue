<script setup lang="ts">
/* 维护品类受理范围：受理和不受理各一栏（一行一条）、生效日期、调整原因。
 * 两栏的初始内容是品类树里受理和不受理的大类；提交要走变更流程（T-M1-05），现在停在“提交复核”前面。 */
import { ElButton, ElDatePicker, ElDialog, ElForm, ElFormItem, ElInput } from 'element-plus'
import { computed, reactive, watch } from 'vue'
import { useMasterCategory } from './store'
import { EFFECT_LEAD_DAYS, WAITING, beforeDate, dateAfter } from './text'

const store = useMasterCategory()

const form = reactive({ yes: '', no: '', eff: '', reason: '' })
const base = reactive({ yes: '', no: '' })
const effMin = computed(() => (store.scope.open ? dateAfter(EFFECT_LEAD_DAYS) : ''))

const lines = (s: string): string => s.split('\n').map((x) => x.trim()).filter(Boolean).join('\n')

const changed = computed(() => lines(form.yes) !== base.yes || lines(form.no) !== base.no)

const block = computed(() => {
  if (!changed.value) return '还没有修改'
  if (!form.reason.trim()) return '请填写调整原因'
  return ''
})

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
    <div class="tip-box orange small mt8" data-role="waiting">{{ WAITING.submit }}</div>
    <template #footer><span class="small wait-note" data-role="block">{{ block }}</span><ElButton @click="store.scope.open = false">取消</ElButton><ElButton type="primary" disabled>提交复核</ElButton></template>
  </ElDialog>
</template>

<style scoped src="./master-category.css"></style>
