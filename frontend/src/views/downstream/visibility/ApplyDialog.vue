<script setup lang="ts">
/* “申请上架”：未上架、已下架的企业选好上架方式、填好画像以后提交，由平台运营审核（SM-05 的“未上架 → 待审核”“已下架 → 待审核”）。
 * 原型没有画这个弹窗（原型只画了已上架的企业）。结构跟“确认切换上架方式”“确认并重新上架”两个弹窗一样，
 * 两句勾选的话是契约里写明的那两句；别的说明照后端的规则写：待审核期间不能改、不能撤回。 */
import { ElButton, ElCheckbox, ElDescriptions, ElDescriptionsItem, ElDialog } from 'element-plus'
import { ref, watch } from 'vue'
import type { ModeOption } from './text'

defineProps<{
  /** 申请的上架方式，例如“只对指定厂家可见（东岳钢铁、金江钢铁）” */
  modeText: string
  /** 申请的上架方式的说明（页面上那张卡片的内容）；没有选三种方式之一时没有 */
  option: ModeOption | undefined
  /** 申报的画像，逐项 */
  rows: { k: string; v: string }[]
  /** 还缺哪几项没有填 */
  missing: string[]
  busy: boolean
}>()

const open = defineModel<boolean>({ required: true })
const emit = defineEmits<{ submit: [] }>()

const acknowledged = ref(false)
const confirmed = ref(false)
watch(open, (v) => {
  if (!v) return
  acknowledged.value = false
  confirmed.value = false
})
</script>

<template>
  <ElDialog v-model="open" title="申请上架" width="620px">
    <ElDescriptions :column="1" border size="small">
      <ElDescriptionsItem label="申请的上架方式"><b>{{ modeText }}</b></ElDescriptionsItem>
      <ElDescriptionsItem label="审核">提交后由平台运营审核，审核通过以后才在名录中上架。审核期间不能修改上架方式和企业画像，也不能撤回申请</ElDescriptionsItem>
    </ElDescriptions>
    <div v-if="option" class="tip-box orange small mt12" data-role="impacts">
      <b>{{ option.title }}</b>
      <div>{{ option.desc }}</div>
      <div v-for="(t, i) in option.points" :key="i">{{ i + 1 }}. {{ t }}</div>
    </div>
    <p style="margin:12px 0 10px;line-height:1.8">以下画像信息由本企业自主申报，审核通过后在企业名录中对厂家展示。请核对：</p>
    <table class="plain-table chg">
      <thead><tr><th style="width:120px">项目</th><th>申报内容</th></tr></thead>
      <tbody><tr v-for="r in rows" :key="r.k"><td>{{ r.k }}</td><td><b>{{ r.v }}</b></td></tr></tbody>
    </table>
    <div class="tip-box green small mt8">无论哪种方式，厂家都只能看到聚合数据，看不到你的销量、库存和价格。画像只含申报的区间与文字说明，不含任何由上传数据计算出的数值。</div>
    <div v-if="missing.length" class="tip-box red small mt8" data-role="missing">还有没有填的：{{ missing.join('、') }}。填好以后才能提交。</div>
    <div class="mt12"><ElCheckbox v-model="acknowledged">我已了解以上影响</ElCheckbox></div>
    <div><ElCheckbox v-model="confirmed">我确认以上信息真实、与实际上传范围一致</ElCheckbox></div>
    <template #footer><ElButton @click="open = false">取消</ElButton><ElButton type="primary" :disabled="!acknowledged || !confirmed || missing.length > 0" :loading="busy" @click="emit('submit')">提交申请</ElButton></template>
  </ElDialog>
</template>
