<script setup lang="ts">
/* 在线调试（沙箱）。现在没有接口（OQ-188）：调试请求要由平台用沙箱密钥签名后发出，浏览器里没有密钥，
 * 页面自己发不了。区块照原型画出来：能选接口和调用的沙箱应用，看到请求地址和要带的请求头；
 * “发送请求”“恢复示例报文”点不了，示例报文和返回结果的位置说明等什么。原型里的示例报文和模拟的返回是演示数据，不搬。 */
import { Promotion } from '@element-plus/icons-vue'
import { ElButton, ElForm, ElFormItem, ElIcon, ElInput, ElOption, ElSelect } from 'element-plus'
import { computed, ref, watch } from 'vue'
import type { AccessApp } from '@/api/sdp-downstream-api'
import { NO_DATA, OPEN_APIS, WAITING, grainText, type GrainMap } from './text'

const props = defineProps<{
  /** 沙箱环境里的应用；null 是没有取到 */
  apps: AccessApp[] | null
  grains: GrainMap
}>()

const api = ref('sales')
const appId = ref('')
const body = ref('')

const curApi = computed(() => OPEN_APIS.find((a) => a.k === api.value) ?? OPEN_APIS[0])
const curApp = computed(() => props.apps?.find((a) => a.appId === appId.value) ?? null)

/* 应用取到以后默认选第一个；选中的应用不在了（比如刚被换了一批）也回到第一个 */
watch(
  () => props.apps,
  (apps) => {
    if (!apps?.some((a) => a.appId === appId.value)) appId.value = apps?.[0]?.appId ?? ''
  },
  { immediate: true },
)
</script>

<template>
  <div class="grid c2" style="margin-bottom:0" data-block="debug">
    <div>
      <ElForm label-width="76px" size="small">
        <ElFormItem label="接口">
          <ElSelect v-model="api" style="width:100%">
            <ElOption v-for="a in OPEN_APIS" :key="a.k" :label="a.m + ' ' + a.p + '　' + a.t" :value="a.k" />
          </ElSelect>
        </ElFormItem>
        <ElFormItem label="调用应用">
          <ElSelect v-model="appId" style="width:100%" placeholder="沙箱环境里还没有应用" no-data-text="沙箱环境里还没有应用">
            <ElOption v-for="a in apps ?? []" :key="a.appId" :label="a.name + '（' + a.sourceSystem + ' · ' + grainText(grains, a.sourceSystem) + '）'" :value="a.appId" />
          </ElSelect>
        </ElFormItem>
      </ElForm>
      <table class="plain-table hdr-table mb8">
        <tbody>
          <tr><th style="width:140px">请求地址</th><td class="mono">{{ curApi.m }} <span :title="WAITING.address">{{ NO_DATA }}</span>{{ curApi.p }}</td></tr>
          <tr><th>X-App-Key</th><td class="mono">{{ curApp ? curApp.appKey : NO_DATA }}</td></tr>
          <tr><th>X-Timestamp / X-Nonce</th><td class="mono">发送时生成</td></tr>
          <tr><th>X-Signature</th><td class="mono">由沙箱密钥自动计算</td></tr>
          <tr v-if="curApi.m === 'POST'"><th>X-Idempotency-Key</th><td class="mono">发送时生成</td></tr>
        </tbody>
      </table>
      <template v-if="curApi.m === 'POST'">
        <div class="small muted mb8">示例请求报文（可修改后发送）</div>
        <ElInput v-model="body" type="textarea" :rows="14" class="mono-input" spellcheck="false" disabled placeholder="示例报文还没有接口" />
      </template>
      <div v-else class="tip-box small">该接口为 GET 请求，无请求体。</div>
      <div class="row mt12">
        <ElButton type="primary" disabled :title="WAITING.debug"><ElIcon><Promotion /></ElIcon>发送请求</ElButton>
        <ElButton disabled :title="WAITING.debug">恢复示例报文</ElButton>
        <span class="small muted">沙箱数据不进入正式库</span>
      </div>
    </div>
    <div>
      <div class="resp-head"><b>返回结果</b></div>
      <div class="empty-block" style="border:1px dashed var(--stp-border);border-radius:6px"><div class="big"><ElIcon><Promotion /></ElIcon></div>点击“发送请求”查看沙箱返回</div>
      <div class="tip-box small mt12" data-role="waiting">{{ WAITING.debug }}</div>
    </div>
  </div>
</template>
