<script setup lang="ts">
/* 生效前撤销：对一张待生效的变更单提出撤销申请，原因必填；整张变更单一起撤销。
 * 提交的只是申请：要申请人以外的另一人复核通过才算撤销，复核前变更仍按原定时间生效。
 * 公告发没发出用接口给的值，两种情形的提示不一样（已发出的撤销后通知下游原公告作废，没发出的不通知）。 */
import { ElButton, ElDescriptions, ElDescriptionsItem, ElDialog, ElForm, ElFormItem, ElInput, ElMessage } from 'element-plus'
import { computed, ref, watch } from 'vue'
import { cancelParamChange } from '@/api/sdp-biz-api'
import type { ChangeRow } from './model'
import { NO_DATA, OPERATORS, WAITING, dateText } from './text'

const props = defineProps<{ modelValue: boolean; row: ChangeRow | null }>()
const emit = defineEmits<{ 'update:modelValue': [open: boolean]; submitted: [] }>()

const open = computed({ get: () => props.modelValue, set: (v) => emit('update:modelValue', v) })
const reason = ref('')
const submitting = ref(false)

watch(
  () => props.modelValue,
  (shown) => {
    if (shown) reason.value = ''
  },
)

/** 公告实际发出的那一天；接口没给发出的时刻时用排定的发出日 */
const sentDate = computed(() => (props.row?.change.announcedAt ? dateText(props.row.change.announcedAt) : (props.row?.noticeDate ?? NO_DATA)))

async function submit(): Promise<void> {
  const row = props.row
  if (!row || submitting.value) return
  if (!reason.value.trim()) {
    ElMessage({ message: '请填写撤销原因', type: 'warning' })
    return
  }
  submitting.value = true
  try {
    await cancelParamChange({ changeId: row.change.changeId }, { reason: reason.value.trim() })
    open.value = false
    emit('submitted')
  } catch {
    /* 后端不收：提示已经由请求层弹出来了，弹窗留着 */
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <ElDialog v-model="open" title="生效前撤销" width="620px">
    <template v-if="row">
      <ElDescriptions :column="2" border size="small" class="mb12">
        <ElDescriptionsItem label="申请编号">{{ row.no }}</ElDescriptionsItem>
        <ElDescriptionsItem label="原定生效时间">{{ dateText(row.change.effectiveAt) }}</ElDescriptionsItem>
        <ElDescriptionsItem label="变更内容" :span="2">
          <b>{{ row.name }}</b>
          <div v-for="it in row.items" :key="it.key" class="small"><span v-if="row.pair" class="muted">{{ it.name }}　</span>{{ it.from }} → {{ it.to }}</div>
        </ElDescriptionsItem>
      </ElDescriptions>
      <div v-if="row.pair" class="tip-box small mb12">这是一张一起改的变更单，<b>只能整单撤销</b>：{{ row.items.length }} 项一起撤销，不能只撤其中一项。</div>
      <ElForm label-width="110px">
        <ElFormItem label="撤销原因" required><ElInput v-model="reason" type="textarea" :rows="2" placeholder="请说明为什么在生效前撤销" /></ElFormItem>
      </ElForm>
      <div class="tip-box blue small mb12">撤销须由<b>另一位</b>有这项权限的人（{{ OPERATORS }}，申请撤销的人以外）复核通过才算撤销；<b>复核前变更仍按原定时间生效</b>；到了生效时间还没复核的，变更照常生效，这张撤销申请自动关闭并记入审计，不通知下游。撤销后，变更涉及的参数保持现行值，这张变更单记为“已撤回”；之后可以重新提交新的变更，照常走提交、复核、公告。</div>
      <div v-if="row.noticeSent" class="tip-box small" data-role="notice-sent">这张变更单的公告已于 {{ sentDate }} 发出。撤销后，系统通知全部 <span :title="WAITING.downstreamCount">{{ NO_DATA }}</span> 家下游企业，说明<b>原公告作废</b>。</div>
      <div v-else class="tip-box small" data-role="notice-unsent">这张变更单<b>还没有发过公告</b><template v-if="row.notice">（公告到生效日减提前天数那天，即 {{ row.noticeDate }} 才发出）</template>，撤销后不通知下游<template v-if="row.notice">，原定的公告不再发出</template>。</div>
    </template>
    <template #footer>
      <ElButton @click="open = false">取消</ElButton>
      <ElButton type="primary" :loading="submitting" @click="submit">提交撤销申请</ElButton>
    </template>
  </ElDialog>
</template>

<style scoped src="./privacy-params.css"></style>
