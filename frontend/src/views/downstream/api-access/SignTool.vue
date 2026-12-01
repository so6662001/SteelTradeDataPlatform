<script setup lang="ts">
/* 签名校验工具：把 ERP 端的签名串和签名同平台的算法逐项比。全部在浏览器本地算，不发请求。
 * 填进来的密钥只留在这个组件的内存里参与计算：不发给平台，不写进任何存储，不打进控制台；离开页面就没有了。
 * 原型里预先填好的时间戳、随机串、请求体和一把演示密钥是示例数据，这里不预填，只保留请求路径的默认值。 */
import { ElButton, ElForm, ElFormItem, ElInput, ElRadioButton, ElRadioGroup } from 'element-plus'
import { computed, reactive, shallowRef } from 'vue'
import { sign, signingPreview, type SignResult } from './sign'
import { SIGN_DEFAULT_PATH } from './text'

const form = reactive({ method: 'POST', path: SIGN_DEFAULT_PATH, ts: '', nonce: '', body: '', secret: '', mine: '' })
const out = shallowRef<SignResult | null>(null)

const preview = computed(() => signingPreview({ method: form.method, path: form.path, timestamp: form.ts, nonce: form.nonce }))

function calc(): void {
  out.value = sign({ method: form.method, path: form.path, timestamp: form.ts, nonce: form.nonce, body: form.body }, form.secret, form.mine)
}
</script>

<template>
  <div class="grid c2" style="margin-bottom:0" data-block="sign">
    <ElForm label-width="96px" size="small">
      <ElFormItem label="请求方法"><ElRadioGroup v-model="form.method"><ElRadioButton value="POST">POST</ElRadioButton><ElRadioButton value="GET">GET</ElRadioButton></ElRadioGroup></ElFormItem>
      <ElFormItem label="请求路径"><ElInput v-model="form.path" class="mono-input" /></ElFormItem>
      <ElFormItem label="X-Timestamp"><ElInput v-model="form.ts" class="mono-input" placeholder="毫秒时间戳，例如 1795501800000" /></ElFormItem>
      <ElFormItem label="X-Nonce"><ElInput v-model="form.nonce" class="mono-input" placeholder="随机串" /></ElFormItem>
      <ElFormItem label="请求体"><ElInput v-model="form.body" type="textarea" :rows="4" class="mono-input" placeholder="GET 请求留空" /></ElFormItem>
      <ElFormItem label="密钥"><ElInput v-model="form.secret" class="mono-input" placeholder="建议只使用沙箱密钥" autocomplete="off" /><div class="small muted">只在浏览器本地计算，不会发送到平台。请不要在此粘贴正式环境密钥。</div></ElFormItem>
      <ElFormItem label="ERP 端签名"><ElInput v-model="form.mine" class="mono-input" placeholder="粘贴 ERP 端算出的 X-Signature，用于比对（可选）" /></ElFormItem>
      <ElFormItem><ElButton type="primary" @click="calc">计算签名</ElButton></ElFormItem>
    </ElForm>
    <div>
      <div class="small muted mb8">签名串 = 请求方法 + 换行 + 路径 + 换行 + 时间戳 + 换行 + 随机串 + 换行 + 请求体摘要（SHA-256，十六进制小写）</div>
      <pre class="codeblock" data-role="sign-string">{{ out ? out.str : preview }}</pre>
      <template v-if="out">
        <div class="small muted mt12 mb8">X-Signature = HMAC-SHA256(密钥, 签名串)，十六进制小写</div>
        <pre class="codeblock" data-role="signature">{{ out.sig }}</pre>
        <div v-if="form.mine" class="tip-box small mt12" :class="out.match ? 'green' : 'red'" data-role="sign-match">
          <template v-if="out.match"><b>一致</b>：ERP 端签名与平台算法结果相同。</template>
          <template v-else><b>不一致</b>：请逐项核对签名串的拼接顺序、换行符、请求体是否与实际发送的字节完全相同（空格、换行、字段顺序），以及时间戳是否为毫秒。</template>
        </div>
      </template>
      <div v-else class="tip-box small mt12">填写左侧各项后点击“计算签名”。把这里的签名串与 ERP 端日志中的签名串逐行比对，可以快速定位 1002 签名错误的原因。</div>
    </div>
  </div>
</template>
