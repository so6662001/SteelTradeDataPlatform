<script setup lang="ts">
/* IP 白名单：整份保存，保存即生效。
 * 原型只认 IPv4；后端还认 IPv6 和网段，而且收得严（网段的主机位必须是零、不收放开全部的网段），
 * 这里添加时只拦明显写错的，其余交给后端（3850），后端的提示由请求层统一给。 */
import { Plus } from '@element-plus/icons-vue'
import { ElButton, ElDialog, ElIcon, ElInput, ElMessage, ElSwitch, ElTag } from 'element-plus'
import { computed, reactive, ref, watch } from 'vue'
import { updateDownstreamAccessWhitelist, type AccessApp } from '@/api/sdp-downstream-api'
import { looksLikeIp } from './text'

const props = defineProps<{
  modelValue: boolean
  app: AccessApp | null
  /** 一个应用的白名单最多多少条 */
  max: number
}>()

const emit = defineEmits<{ 'update:modelValue': [open: boolean]; saved: [app: AccessApp] }>()

const open = computed({ get: () => props.modelValue, set: (v: boolean) => emit('update:modelValue', v) })

const form = reactive({ on: false, ips: [] as string[], input: '' })
const saving = ref(false)

watch(
  () => props.modelValue,
  (now) => {
    if (!now || !props.app) return
    form.on = props.app.whitelistEnabled
    form.ips = [...props.app.whitelist]
    form.input = ''
    saving.value = false
  },
)

function add(): void {
  const v = form.input.trim()
  if (!looksLikeIp(v)) {
    ElMessage({ message: '请输入正确的 IP 地址或 CIDR 网段', type: 'info' })
    return
  }
  if (!form.ips.includes(v)) {
    if (form.ips.length >= props.max) {
      ElMessage({ message: `白名单最多 ${props.max} 条`, type: 'info' })
      return
    }
    form.ips.push(v)
  }
  form.input = ''
}

async function save(): Promise<void> {
  if (!props.app) return
  saving.value = true
  try {
    const app = await updateDownstreamAccessWhitelist({ appId: props.app.appId }, { enabled: form.on, entries: [...form.ips] })
    open.value = false
    ElMessage({ message: 'IP 白名单已保存，立即生效', type: 'success' })
    emit('saved', app)
  } catch {
    /* 出错的提示由请求层统一给，弹窗留着 */
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <ElDialog v-model="open" title="IP 白名单" width="540px">
    <template v-if="app">
      <div class="row between mb12"><span>应用：<b>{{ app.name }}</b>（{{ app.sourceSystem }}）</span><span>启用白名单 <ElSwitch v-model="form.on" /></span></div>
      <div class="small muted mb8">{{ form.on ? `只有下列 IP 发出的请求才能通过鉴权，其他来源返回 1005。支持单个 IP 或 CIDR 网段，最多 ${max} 条。` : '未启用时不限制来源 IP，只校验密钥与签名。建议正式环境开启。' }}</div>
      <div class="ip-list" :style="{ opacity: form.on ? 1 : .5 }">
        <ElTag v-for="ip in form.ips" :key="ip" closable :disable-transitions="true" @close="form.ips = form.ips.filter((x) => x !== ip)"><span class="mono">{{ ip }}</span></ElTag>
        <span v-if="!form.ips.length" class="muted small">暂无 IP</span>
      </div>
      <div class="row mt8" style="flex-wrap:nowrap">
        <ElInput v-model="form.input" :disabled="!form.on" placeholder="例如 58.210.36.20 或 58.210.36.0/28" class="mono-input" @keyup.enter="add" />
        <ElButton :disabled="!form.on" @click="add"><ElIcon><Plus /></ElIcon>添加</ElButton>
      </div>
    </template>
    <template #footer><ElButton @click="open = false">取消</ElButton><ElButton type="primary" :disabled="form.on && !form.ips.length" :loading="saving" @click="save">保存</ElButton></template>
  </ElDialog>
</template>
