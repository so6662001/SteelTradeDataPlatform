<script setup lang="ts">
/* 参数变更公告预览（发给全部下游企业）。入驻下游企业的家数现在没有汇总接口，写“—”。 */
import { ElButton, ElDescriptions, ElDescriptionsItem, ElDialog } from 'element-plus'
import { computed } from 'vue'
import { NOTICE_DIR_TEXT, noticeDate, type NoticeModel } from './model'
import { NO_DATA, WAITING } from './text'

const props = defineProps<{ modelValue: boolean; model: NoticeModel | null; today: string }>()
const emit = defineEmits<{ 'update:modelValue': [open: boolean] }>()

const open = computed({ get: () => props.modelValue, set: (v) => emit('update:modelValue', v) })
const sendDate = computed(() => (props.model ? noticeDate(props.model, props.today) : ''))
</script>

<template>
  <ElDialog v-model="open" title="参数变更公告预览（发给全部下游企业）" width="700px">
    <template v-if="model">
      <ElDescriptions :column="2" border size="small" class="mb12">
        <ElDescriptionsItem label="发送对象">全部已入驻下游企业（<span :title="WAITING.downstreamCount">{{ NO_DATA }}</span> 家）的企业管理员</ElDescriptionsItem>
        <ElDescriptionsItem label="发送渠道">站内信、短信、邮件；下游端工作台置顶</ElDescriptionsItem>
        <ElDescriptionsItem label="发送时间">{{ model.notice ? sendDate + '（生效前 ' + model.days + ' 天）' : '不提前公告，生效时发送' }}</ElDescriptionsItem>
        <ElDescriptionsItem label="发送条件">变更经另一人复核通过后才会发送</ElDescriptionsItem>
      </ElDescriptions>
      <div class="notice-paper">
        <h3>关于调整数据披露规则参数的通知</h3>
        <div>各入驻企业：</div>
        <p>为持续保护贵司上传数据的安全，平台拟自 <b>{{ model.effMode === 'now' ? '下一发布批次' : model.eff }}</b> 起调整以下数据披露规则参数。披露规则决定厂家能看到什么：任何聚合数据都必须先满足这些门槛，才会对厂家展示。</p>
        <table class="plain-table" style="margin:8px 0">
          <thead><tr><th>参数</th><th>调整前</th><th>调整后</th><th>变化方向</th></tr></thead>
          <tbody><tr v-for="it in model.items" :key="it.name"><td>{{ it.name }}</td><td>{{ it.from }}</td><td><b>{{ it.to }}</b></td><td>{{ NOTICE_DIR_TEXT[model.dir] }}</td></tr></tbody>
        </table>
        <p>调整原因：{{ model.reason }}</p>
        <p v-if="model.dir === '放宽'">本次调整会放宽披露门槛。如贵司不同意，可在生效日前到“数据安全中心 → 暂停与退出”暂停上传或申请退出；暂停期间平台不再接收贵司数据。</p>
        <p v-else-if="model.dir === '调整'">本次调整改的是展示方式，既不算收紧也不算放宽披露门槛；平台按放宽类的要求提前公告。如贵司不同意，可在生效日前到“数据安全中心 → 暂停与退出”暂停上传或申请退出；暂停期间平台不再接收贵司数据。</p>
        <p v-else>本次调整不会降低对贵司数据的保护强度，贵司无需进行任何操作。</p>
        <p>无论参数如何调整，厂家在任何页面、导出文件和接口中都看不到单家企业的销量、库存和价格；已披露的历史聚合结果不回溯修改。当前生效的全部披露规则可随时在下游端“数据安全中心”查看。</p>
        <div class="sign">货袋子平台 · 数据板块<br>{{ model.notice ? sendDate : model.effMode === 'now' ? today : model.eff }}</div>
      </div>
    </template>
    <template #footer><ElButton type="primary" @click="open = false">关闭预览</ElButton></template>
  </ElDialog>
</template>

<style scoped src="./privacy-params.css"></style>
