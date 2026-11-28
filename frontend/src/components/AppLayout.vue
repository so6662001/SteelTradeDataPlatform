<script setup lang="ts">
/* 页面布局：侧栏菜单、页头、页面标题区、水印、资格前置拦截、页脚。照原型 assets/js/app.js 的 AppLayout 搬运。
 * 每个页面用它包住自己的内容：<AppLayout desc="…"><template #actions>…</template>页面内容</AppLayout>。
 * portal、active、title、watermark 不传时取当前路由的登记（src/config/pages.ts）；user、role 不传时取会话。
 * 原型里带“原型”“演示”字样的开关（价格闸口、示例厂家、示例企业、原型导航、返回原型入口）是演示用的，这里没有。 */
import { ArrowDown, Bell, Lock, Switch } from '@element-plus/icons-vue'
import {
  ElAvatar,
  ElBadge,
  ElBreadcrumb,
  ElBreadcrumbItem,
  ElButton,
  ElDropdown,
  ElDropdownItem,
  ElDropdownMenu,
  ElIcon,
  ElMessage,
} from 'element-plus'
import { computed, defineAsyncComponent, ref, watch } from 'vue'
import { RouterLink, useRoute, useRouter } from 'vue-router'
import { PORTALS, type MenuItem } from '@/config/menus'
import { routeName } from '@/config/pages'
import { LOCK_TEXT } from '@/config/qual-lock'
import { PORTAL_KEYS, type Portal } from '@/config/roles'
import { homeRoute, lockKind, menuVisible } from '@/router/access'
import { useSessionStore } from '@/session/store'
import { goExternal } from '@/utils/navigate'
import { watermarkStyle } from '@/utils/watermark'
import { op } from './op-dialog'

const props = withDefaults(
  defineProps<{
    portal?: Portal
    /** 当前页面的标识，侧栏里对应的菜单项高亮 */
    active?: string
    title?: string
    desc?: string
    watermark?: boolean
    user?: string
    role?: string
  }>(),
  { watermark: undefined },
)

/* 操作弹窗第一次用到时才加载 */
const OpDialog = defineAsyncComponent(() => import('./OpDialog.vue'))
const opUsed = ref(false)
watch(
  () => op.cfg,
  (cfg) => {
    if (cfg) opUsed.value = true
  },
  { immediate: true },
)

const route = useRoute()
const router = useRouter()
const session = useSessionStore()

const portalKey = computed<Portal>(() => props.portal ?? route.meta.portal ?? session.portal ?? 'upstream')
const P = computed(() => PORTALS[portalKey.value])
const activeKey = computed(() => props.active ?? route.meta.key ?? '')
const pageTitle = computed(() => props.title ?? route.meta.title ?? '')
const userName = computed(() => props.user || session.userName)
const roleName = computed(() => props.role || session.roleName)
const org = computed(() => session.orgName)

/* 菜单按会话显示：当前角色能进的页面才列出；量价视图还要闸口已开放、资格大类里有钢材 */
const show = (m: MenuItem): boolean => !!session.info && menuVisible(portalKey.value, m, session.info)
const menu = computed(() => P.value.menu.map((g) => ({ group: g.group, items: g.items.filter(show) })).filter((g) => g.items.length > 0))

/* 厂家资格通过前，上游只能看演示看板和资格认证页（AUTH-12、UP-113） */
const noQual = computed(() => portalKey.value === 'upstream' && session.noQual)
const locked = computed(() => noQual.value && !P.value.menu.some((g) => g.items.some((m) => m.key === activeKey.value && m.free)))
const lock = computed(() => {
  const kind = session.qualStatus ? lockKind(session.qualStatus) : null
  return kind ? LOCK_TEXT[kind] : null
})

const wm = computed(() => {
  const on = props.watermark ?? route.meta.watermark ?? false
  return on && session.watermarkText ? watermarkStyle(session.watermarkText) : null
})

const portals = computed(() => PORTAL_KEYS.filter((k) => session.portals.includes(k)))
const pageTo = (key: string) => ({ name: routeName(portalKey.value, key) })
const homeTo = computed(() => (session.info && session.info.portal === portalKey.value ? homeRoute(session.info) : { path: '/' }))

/* 消息中心、成员与角色、企业认证信息复用货袋子平台现有的功能，不是数据板块的页面 */
const EXTERNAL: Record<string, { name: string; url: string | undefined }> = {
  msg: { name: '消息中心', url: import.meta.env.VITE_HDZ_MSG_URL },
  member: { name: '成员与角色', url: import.meta.env.VITE_HDZ_MEMBER_URL },
  profile: { name: '企业认证信息', url: import.meta.env.VITE_HDZ_PROFILE_URL },
}

async function cmd(c: string): Promise<void> {
  if ((PORTAL_KEYS as readonly string[]).includes(c)) {
    const next = await session.switchPortal(c as Portal)
    await router.push(next ? homeRoute(next) : { name: 'login-required' })
  } else if (c === 'profile' && portalKey.value === 'upstream') {
    await router.push({ name: routeName('upstream', 'qualification') })
  } else {
    const ext = EXTERNAL[c]
    if (!ext) return
    if (ext.url) goExternal(ext.url)
    else ElMessage({ message: '“' + ext.name + '”由货袋子平台提供，入口尚未接入。', type: 'info', duration: 4500, showClose: true })
  }
}
</script>

<template>
  <div class="stp-shell">
    <aside class="stp-side">
      <RouterLink v-slot="{ href, navigate }" :to="homeTo" custom>
        <a class="stp-logo" :href="href" @click="navigate">
          <span class="stp-logo-mark">袋</span>
          <span class="stp-logo-text"><b>货袋子</b><span>钢贸上下游数据平台</span></span>
        </a>
      </RouterLink>
      <div class="stp-portal-badge"><i :style="{ background: P.color }"></i>{{ P.name }}</div>
      <template v-for="g in menu" :key="g.group">
        <div class="stp-menu-group">{{ g.group }}</div>
        <template v-for="m in g.items" :key="m.key">
          <RouterLink v-slot="{ href, navigate }" :to="pageTo(m.key)" custom>
            <a class="stp-menu-item" :class="{ active: m.key === activeKey }" :href="href" @click="navigate">
              <ElIcon><component :is="m.icon" /></ElIcon><span>{{ m.title }}</span><span v-if="m.phase" class="stp-menu-phase">{{ m.phase }}</span><ElIcon v-if="noQual && !m.free" style="margin-left:auto;font-size:13px;opacity:.6"><Lock /></ElIcon>
            </a>
          </RouterLink>
        </template>
      </template>
      <div style="height:24px"></div>
    </aside>
    <div class="stp-main">
      <header class="stp-header">
        <ElBreadcrumb separator="/">
          <ElBreadcrumbItem>货袋子</ElBreadcrumbItem>
          <ElBreadcrumbItem>数据板块</ElBreadcrumbItem>
          <ElBreadcrumbItem>{{ P.name }}</ElBreadcrumbItem>
          <ElBreadcrumbItem>{{ pageTitle }}</ElBreadcrumbItem>
        </ElBreadcrumb>
        <span class="spacer"></span>
        <ElDropdown @command="cmd">
          <span class="stp-header-tool"><ElIcon><Switch /></ElIcon>切换身份<ElIcon><ArrowDown /></ElIcon></span>
          <template #dropdown>
            <ElDropdownMenu>
              <ElDropdownItem v-for="k in portals" :key="k" :command="k" :disabled="k === portalKey">
                <span class="dot" :style="{ background: PORTALS[k].color }"></span>{{ PORTALS[k].name }}<span v-if="k === portalKey" class="muted small">（当前）</span>
              </ElDropdownItem>
            </ElDropdownMenu>
          </template>
        </ElDropdown>
        <ElBadge :value="session.unreadCount" :max="99" :hidden="!session.unreadCount"><ElIcon :size="18" style="color:#5b6778;cursor:pointer" @click="cmd('msg')"><Bell /></ElIcon></ElBadge>
        <ElDropdown @command="cmd">
          <span class="stp-user">
            <ElAvatar :size="30" :style="{ background: P.color }">{{ userName.slice(0, 1) }}</ElAvatar>
            <span class="meta"><b>{{ userName }} · {{ roleName }}</b><span>{{ org }}</span></span>
          </span>
          <template #dropdown>
            <ElDropdownMenu>
              <ElDropdownItem command="member">成员与角色</ElDropdownItem>
              <ElDropdownItem command="profile">{{ portalKey === 'upstream' ? '厂家资格认证' : '企业认证信息' }}</ElDropdownItem>
            </ElDropdownMenu>
          </template>
        </ElDropdown>
      </header>
      <main class="stp-content">
        <div v-if="wm" class="stp-watermark" :style="wm"></div>
        <div class="stp-page-head">
          <div><h1>{{ pageTitle }}</h1><p v-if="desc">{{ desc }}</p></div>
          <div v-if="!locked" class="actions"><slot name="actions"></slot></div>
        </div>
        <div v-if="locked" class="card" style="text-align:center;padding:56px 24px">
          <ElIcon :size="44" style="color:#c0c8d4"><Lock /></ElIcon>
          <h3 style="margin:14px 0 6px">{{ lock ? lock.text : '' }}，暂时不能使用“{{ pageTitle }}”</h3>
          <p class="muted" style="margin:0 auto 18px;max-width:560px">{{ lock ? lock.body : '' }}</p>
          <RouterLink v-slot="{ href, navigate }" :to="pageTo('qualification')" custom><a :href="href" @click="navigate"><ElButton type="primary">{{ lock ? lock.action : '' }}</ElButton></a></RouterLink>
          <RouterLink v-slot="{ href, navigate }" :to="pageTo('demo')" custom><a :href="href" style="margin-left:10px" @click="navigate"><ElButton>看演示看板</ElButton></a></RouterLink>
        </div>
        <template v-else>
          <slot></slot>
        </template>
      </main>
      <OpDialog v-if="opUsed" />
      <footer class="stp-footer">货袋子 · 钢贸上下游数据平台</footer>
    </div>
  </div>
</template>
