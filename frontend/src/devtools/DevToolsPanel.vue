<script setup lang="ts">
/* 仅开发用：页面左下角的“开发设置”面板。选会话从哪里来、mock 开不开、对哪些页面开、要不要模拟出错。
 * 改了以后重新加载页面，让会话和页面数据按新的设置重新取。它不是产品功能，生产构建里没有它。 */
import { computed, reactive, ref } from 'vue'
import type { Router } from 'vue-router'
import { PORTALS } from '@/config/menus'
import { PORTAL_KEYS, type Portal } from '@/config/roles'
import { mocks } from '@/mock/handlers'
import { readMockSession, resetMockSession, writeMockSession, type MockSessionState } from '@/mock/session-state'
import { FAULTS, type FaultCode, type MockSettingsStore } from '@/mock/settings'
import { formatMockSwitch, mockApplies, parseMockSwitch, SESSION_ITEM, SESSION_TAG, type MockSwitch } from '@/mock/switch'
import { goExternal, reloadPage } from '@/utils/navigate'
import type { DevSettingsStore, SessionSourceKind } from './settings'

const props = defineProps<{ dev: DevSettingsStore; mock: MockSettingsStore; router: Router; pageNames: string[] }>()

const open = ref(false)
const source = ref<SessionSourceKind>(props.dev.sessionSource())
const sw = reactive<MockSwitch>(props.mock.effectiveSwitch())
const pagesText = ref(sw.pages.join(','))
const fault = reactive({ code: props.mock.get().fault?.code ?? 0, operationId: props.mock.get().fault?.operationId ?? '' })
const delay = ref(props.mock.get().delay)
const session = reactive(readMockSession())

const currentPage = computed(() => {
  const name = props.router.currentRoute.value.name
  return typeof name === 'string' ? name : ''
})
const pageOn = computed(() => currentPage.value !== '' && sw.pages.includes(currentPage.value))
const wrongPages = computed(() => sw.pages.filter((p) => !props.pageNames.includes(p)))
/* 会话接口现在是不是由 mock 回：会话来源选了后端会话，并且开关包含会话接口 */
const sessionMocked = computed(() => source.value === 'api' && mockApplies(sw, undefined, [SESSION_TAG]))
const operationIds = mocks.ids()

const PORTAL_LABEL: Record<Portal, string> = { upstream: '示例厂家', downstream: '示例经销企业', admin: '运营人员' }

/* 会话有关的改动：原来的地址多半进不去了，回到入口由路由守卫重新安排 */
const restart = (): void => goExternal(import.meta.env.BASE_URL)

function setSource(kind: SessionSourceKind): void {
  props.dev.setSessionSource(kind)
  restart()
}

function saveSwitch(next: Partial<MockSwitch>): void {
  Object.assign(sw, next)
  props.mock.update({ switch: formatMockSwitch(sw) })
  /* 写回去再读一遍：清单空了就等于关掉 */
  Object.assign(sw, props.mock.effectiveSwitch())
  pagesText.value = sw.pages.join(',')
  reloadPage()
}

function setMode(mode: MockSwitch['mode']): void {
  if (mode === 'pages') saveSwitch({ mode, pages: currentPage.value ? [currentPage.value] : [], session: source.value === 'api' })
  else saveSwitch(parseMockSwitch(mode))
}

function setPages(text: string): void {
  const pages = text
    .split(',')
    .map((x) => x.trim())
    .filter((x) => x && x !== SESSION_ITEM)
  saveSwitch({ pages: Array.from(new Set(pages)) })
}

function togglePage(): void {
  saveSwitch({ pages: pageOn.value ? sw.pages.filter((p) => p !== currentPage.value) : [...sw.pages, currentPage.value] })
}

function setFault(): void {
  const code = Number(fault.code)
  props.mock.update({ fault: code ? { code: code as FaultCode, ...(fault.operationId ? { operationId: fault.operationId } : {}) } : null })
  reloadPage()
}

function setDelay(): void {
  delay.value = props.mock.update({ delay: Number(delay.value) }).delay
}

function setSession(patch: Partial<MockSessionState>): void {
  Object.assign(session, writeMockSession(patch))
  restart()
}

function reset(): void {
  props.dev.reset()
  props.mock.reset()
  resetMockSession()
  restart()
}
</script>

<template>
  <div class="stp-devtools-panel" :class="{ open }">
    <button type="button" class="stp-devtools-toggle" @click="open = !open">开发设置{{ sw.mode === 'off' ? '' : ' · mock' }}{{ open ? ' ▾' : ' ▴' }}</button>
    <div v-if="open" class="stp-devtools-body">
      <p class="stp-devtools-tip">仅开发模式可见。改了以后页面会重新加载。</p>
      <label>
        会话来源
        <select :value="source" data-devtools="sessionSource" @change="setSource(($event.target as HTMLSelectElement).value as SessionSourceKind)">
          <option value="dev">本地开发会话</option>
          <option value="api">后端会话</option>
        </select>
      </label>
      <label>
        mock
        <select :value="sw.mode" data-devtools="mockMode" @change="setMode(($event.target as HTMLSelectElement).value as MockSwitch['mode'])">
          <option value="off">关（请求发给后端）</option>
          <option value="all">全部走 mock</option>
          <option value="pages">只对下面的页面</option>
        </select>
      </label>
      <template v-if="sw.mode === 'pages'">
        <label class="stp-devtools-wide">
          页面（路由名，逗号分隔）
          <input :value="pagesText" data-devtools="mockPages" @change="setPages(($event.target as HTMLInputElement).value)" />
        </label>
        <p v-if="wrongPages.length" class="stp-devtools-warn">工程里没有这些页面：{{ wrongPages.join('、') }}</p>
        <label v-if="currentPage">
          当前页面 {{ currentPage }}
          <button type="button" data-devtools="togglePage" @click="togglePage">{{ pageOn ? '关掉' : '打开' }}</button>
        </label>
        <label>
          会话接口
          <select :value="sw.session ? '1' : '0'" data-devtools="mockSession" @change="saveSwitch({ session: ($event.target as HTMLSelectElement).value === '1' })">
            <option value="0">发给后端</option>
            <option value="1">走 mock</option>
          </select>
        </label>
      </template>
      <template v-if="sessionMocked">
        <label>
          mock 登录状态
          <select :value="session.loggedIn ? '1' : '0'" data-devtools="sessionLoggedIn" @change="setSession({ loggedIn: ($event.target as HTMLSelectElement).value === '1' })">
            <option value="1">已登录</option>
            <option value="0">未登录</option>
          </select>
        </label>
        <label>
          mock 身份
          <select :value="session.portal" data-devtools="sessionPortal" @change="setSession({ portal: ($event.target as HTMLSelectElement).value as Portal })">
            <option v-for="p in PORTAL_KEYS" :key="p" :value="p">{{ PORTAL_LABEL[p] }}（{{ PORTALS[p].name }}）</option>
          </select>
        </label>
      </template>
      <template v-if="sw.mode !== 'off'">
        <label>
          模拟出错
          <select v-model="fault.code" data-devtools="faultCode" @change="setFault">
            <option :value="0">不出错</option>
            <option v-for="f in FAULTS" :key="f.code" :value="f.code">{{ f.label }}</option>
          </select>
        </label>
        <label v-if="fault.code">
          出错的接口
          <select v-model="fault.operationId" data-devtools="faultOperation" @change="setFault">
            <option value="">全部页面接口</option>
            <option v-for="id in operationIds" :key="id" :value="id">{{ id }}</option>
          </select>
        </label>
        <label>
          延迟（毫秒）
          <input v-model="delay" type="number" min="0" max="10000" step="100" data-devtools="delay" @change="setDelay" />
        </label>
      </template>
      <button type="button" class="stp-devtools-reset" @click="reset">恢复默认</button>
    </div>
  </div>
</template>

<style>
.stp-devtools-panel { position: fixed; left: 12px; bottom: 12px; z-index: 3000; font-size: 12px; color: #3d4b5c; }
.stp-devtools-toggle { display: block; padding: 4px 10px; border: 1px dashed #c8d0db; border-radius: 14px; background: #fafbfc; color: #6b7787; cursor: pointer; font-size: 12px; }
.stp-devtools-body { margin-top: 6px; padding: 10px 12px; width: 300px; background: #fff; border: 1px dashed #c8d0db; border-radius: 6px; box-shadow: 0 6px 18px rgba(20, 40, 80, .12); }
.stp-devtools-body label { display: flex; align-items: center; justify-content: space-between; gap: 8px; margin-bottom: 6px; }
.stp-devtools-body label.stp-devtools-wide { display: block; }
.stp-devtools-body label.stp-devtools-wide input { display: block; width: 100%; margin-top: 4px; box-sizing: border-box; }
.stp-devtools-body select, .stp-devtools-body input { width: 160px; font-size: 12px; }
.stp-devtools-tip { margin: 0 0 8px; color: #8a94a3; line-height: 1.5; }
.stp-devtools-warn { margin: 0 0 6px; color: #c45656; line-height: 1.5; }
.stp-devtools-reset { font-size: 12px; cursor: pointer; }
</style>
