<script setup lang="ts">
/* “确认切换上架方式”（只改白名单时是“保存可见厂家白名单”）：列出切换的影响，勾选“我已了解以上影响”以后才能确认。
 * 照原型的结构和文字。原型里写着日期和家数的地方（下一周期、被订阅家数）现在没有接口，写“—”。 */
import { ElButton, ElCheckbox, ElDescriptions, ElDescriptionsItem, ElDialog } from 'element-plus'
import { ref, watch } from 'vue'
import { RouterLink } from 'vue-router'
import { NO_DATA } from './text'

defineProps<{
  /** 只是改白名单，上架方式没有变 */
  saving: boolean
  /** 当前方式，例如“只对指定厂家可见（东岳钢铁、金江钢铁）” */
  fromText: string
  /** 切换为的方式的名称 */
  toName: string
  /** 名称后面的括号，例如“（东岳钢铁、瀚阳钢铁）”；没有是空的 */
  toExtra: string
  impacts: string[]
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
  <ElDialog v-model="open" :title="saving ? '保存可见厂家白名单' : '确认切换上架方式'" width="620px">
    <ElDescriptions :column="1" border size="small">
      <ElDescriptionsItem label="当前方式">{{ fromText }}</ElDescriptionsItem>
      <ElDescriptionsItem label="切换为"><b>{{ toName }}</b>{{ toExtra }}</ElDescriptionsItem>
      <ElDescriptionsItem label="名录展示">确认后立即生效</ElDescriptionsItem>
      <ElDescriptionsItem label="已订阅你的厂家">下一周期（{{ NO_DATA }}）起，其“数据来源企业名单”中的展示随之变化</ElDescriptionsItem>
    </ElDescriptions>
    <div class="tip-box orange small mt12" data-role="impacts">
      <b>切换的影响</b>
      <div v-for="(t, i) in impacts" :key="i">{{ i + 1 }}. {{ t }}</div>
    </div>
    <div class="tip-box green small mt8">不变的是：无论哪种方式，厂家都只能看到聚合数据，看不到你的销量、库存和价格；你这里也只显示订阅的厂家家数。与你有带动关系的厂家另外能看到接入状态和各达标周期的结果，与这里的选择无关；你匿名上架时，平台不向它显示匿名编号与协议户身份的对应。<RouterLink to="/downstream/mill-relations">带动厂家能看到什么 ›</RouterLink></div>
    <div class="small muted mt8" data-role="waiting">写“—”的地方是被订阅的厂家家数和下一周期的日期，现在没有接口。</div>
    <ElCheckbox v-model="ok" class="mt12">我已了解以上影响</ElCheckbox>
    <template #footer><ElButton @click="open = false">取消</ElButton><ElButton type="primary" :disabled="!ok" :loading="busy" @click="emit('submit')">确认{{ saving ? '保存' : '切换' }}</ElButton></template>
  </ElDialog>
</template>
