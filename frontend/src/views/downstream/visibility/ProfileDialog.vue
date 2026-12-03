<script setup lang="ts">
/* “确认并重新上架”：逐项列出画像改了什么，去掉和增加的经营大类各说明什么时候生效，勾选确认以后才能提交。照原型的结构和文字。 */
import { ElButton, ElCheckbox, ElDialog } from 'element-plus'
import { ref, watch } from 'vue'
import type { Change } from './model'
import { NO_DATA } from './text'

defineProps<{
  changes: Change[]
  /** 去掉的经营大类的名称 */
  catCut: string[]
  /** 增加的经营大类的名称 */
  catAdd: string[]
  /** 还缺哪几项没有填 */
  missing: string[]
  busy: boolean
}>()

const open = defineModel<boolean>({ required: true })
const emit = defineEmits<{ submit: [] }>()

const ok = ref(false)
watch(open, (v) => {
  if (v) ok.value = false
})
</script>

<template>
  <ElDialog v-model="open" title="确认并重新上架" width="620px">
    <p style="margin:0 0 10px;line-height:1.8">以下画像信息由本企业自主申报，确认后在企业名录中对厂家展示。请核对修改内容：</p>
    <table class="plain-table chg">
      <thead><tr><th style="width:120px">项目</th><th>修改前</th><th>修改后</th></tr></thead>
      <tbody><tr v-for="c in changes" :key="c.k"><td>{{ c.k }}</td><td class="old">{{ c.a }}</td><td><b>{{ c.b }}</b></td></tr></tbody>
    </table>
    <div class="tip-box blue small mt12">确认后名录立即按新画像展示；已订阅你的厂家在其名单中同步看到新画像。画像只含申报的区间与文字说明，不含任何由上传数据计算出的数值。</div>
    <div v-if="catCut.length" class="tip-box orange small mt8" data-role="cat-cut"><b>去掉了经营大类 {{ catCut.join('、') }}：</b>自下一个数据池调整周期（{{ NO_DATA }}）起生效。届时只因{{ catCut.length > 1 ? '这些' : '这个' }}大类把你选入数据池的厂家，会把你移出它的数据池。经营大类不是数据范围的开关：在那之前和之后，你上传的{{ catCut.join('、') }}数据是否进入聚合，都由上传条件规则决定。</div>
    <div v-if="catAdd.length" class="tip-box green small mt8" data-role="cat-add"><b>增加了经营大类 {{ catAdd.join('、') }}：</b>确认后立即生效，生产{{ catAdd.length > 1 ? '这些' : '这个' }}大类的厂家可以在名录里看到并选入你。</div>
    <div v-if="missing.length" class="tip-box red small mt8" data-role="missing">还有没有填的：{{ missing.join('、') }}。填好以后才能确认。</div>
    <ElCheckbox v-model="ok" class="mt12">我确认以上信息真实、与实际上传范围一致</ElCheckbox>
    <template #footer><ElButton @click="open = false">取消</ElButton><ElButton type="primary" :disabled="!ok || missing.length > 0" :loading="busy" @click="emit('submit')">确认并重新上架</ElButton></template>
  </ElDialog>
</template>
