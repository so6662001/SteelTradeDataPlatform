<script setup lang="ts">
/* PG-D02 ERP 接口接入。原型见 docs/prototype/downstream/api-access.html，页面规格见 docs/prd/07-page-specs.md。
 *
 * 管理应用密钥与 IP 白名单、看接口调用日志、核对签名。能进这一页的是企业管理员、接口对接员、数据管理员；
 * 创建应用、轮换密钥、维护白名单、停用和启用只有企业管理员和接口对接员能做（PRD 01 第 3.4 节“ERP 接口接入”一行），
 * 按钮按登录态里的角色显示，这只是体验，真正拦的是后端。本页只有接入的技术信息，不取、不显示销量、库存、价格。
 *
 * 密钥：完整的密钥只在创建、轮换的那一次返回里有。页面只把它放在内存里交给“请保存密钥”的窗口显示和复制，
 * 窗口一关就丢掉；不写进 localStorage、sessionStorage、状态库、地址，不打进控制台。
 *
 * 契约里现在没有的（文字集中在 ./api-access/text.ts 的 WAITING）：接口地址和接口版本、转交给接口对接员、
 * 联调状态、在线调试、批次处理结果。区块照原型画出来，数据位写“—”或按钮点不了，并说明等什么。
 * 非钢材接入引导只对只经营非钢材的企业显示，会话和接口里现在都没有这个标志，这一块没有画。 */
import { CopyDocument, Plus, UserFilled } from '@element-plus/icons-vue'
import { ElButton, ElIcon, ElMessage, ElMessageBox, ElRadioButton, ElRadioGroup, ElTabPane, ElTabs } from 'element-plus'
import { computed, onMounted, reactive, ref, shallowRef, watch } from 'vue'
import {
  disableDownstreamAccessApp,
  enableDownstreamAccessApp,
  listDownstreamAccessApps,
  listDownstreamUploadSettingGrains,
  type AccessApp,
  type AccessAppIssued,
  type AccessAppList,
  type AccessEnv,
} from '@/api/sdp-downstream-api'
import AppLayout from '@/components/AppLayout.vue'
import { ROLE } from '@/config/roles'
import { useSessionStore } from '@/session/store'
import './api-access/api-access.css'
import AppTable from './api-access/AppTable.vue'
import CallLogCard from './api-access/CallLogCard.vue'
import ChecklistCard from './api-access/ChecklistCard.vue'
import CreateDialog, { type SourceOption } from './api-access/CreateDialog.vue'
import DebugPanel from './api-access/DebugPanel.vue'
import ReferenceCards from './api-access/ReferenceCards.vue'
import RotateDialog from './api-access/RotateDialog.vue'
import SecretDialog, { type IssuedSecret } from './api-access/SecretDialog.vue'
import SignTool from './api-access/SignTool.vue'
import { ENVS, ENV_NAME, NO_DATA, WAITING, grainText, type GrainMap } from './api-access/text'
import WhitelistDialog from './api-access/WhitelistDialog.vue'

const session = useSessionStore()
const canOperate = computed(() => session.hasAnyRole([ROLE.DN_ADMIN, ROLE.DN_INTEGRATOR]))

// ---------------------------------------------------------------- 两个环境的应用和上传粒度

interface EnvState {
  list: AccessAppList | null
  grains: GrainMap
  loading: boolean
  failed: boolean
}

const blank = (): EnvState => ({ list: null, grains: null, loading: false, failed: false })
const state = reactive<Record<AccessEnv, EnvState>>({ PROD: blank(), SANDBOX: blank() })
const seq: Record<AccessEnv, number> = { PROD: 0, SANDBOX: 0 }

const env = ref<AccessEnv>('PROD')
const cur = computed(() => state[env.value])

/** 取一个环境的应用和各来源系统的上传粒度。background：不是正在看的环境，取不到不提示（切过去时会再取） */
async function loadEnv(e: AccessEnv, background = false): Promise<void> {
  const mine = ++seq[e]
  const s = state[e]
  s.loading = true
  s.failed = false
  const [apps, grains] = await Promise.allSettled([
    listDownstreamAccessApps({ env: e }, { silent: background }),
    /* 上传粒度只是应用名下面的一个词，取不到写“—”，不单独提示 */
    listDownstreamUploadSettingGrains({ env: e }, { silent: true }),
  ])
  if (mine !== seq[e]) return
  if (apps.status === 'fulfilled') s.list = apps.value
  else {
    s.list = null
    s.failed = true
  }
  s.grains = grains.status === 'fulfilled' ? Object.fromEntries(grains.value.items.map((g) => [g.sourceSystem, g.grain])) : null
  s.loading = false
}

onMounted(() => {
  void loadEnv('PROD')
  /* 联调状态清单和在线调试用的是沙箱环境的应用，在正式环境这一页上也要有 */
  void loadEnv('SANDBOX', true)
})
watch(env, (e) => void loadEnv(e))

const sandboxApps = computed(() => state.SANDBOX.list?.items ?? null)

/** 后端返回了改过的应用：换掉列表里的那一行 */
function replaceApp(app: AccessApp): void {
  const list = state[app.env].list
  if (!list) return
  const at = list.items.findIndex((a) => a.appId === app.appId)
  if (at >= 0) list.items.splice(at, 1, app)
}

// ---------------------------------------------------------------- 创建、轮换、一次性展示密钥

const createOpen = ref(false)

/** 另一个环境里已经登记、这个环境里还没有应用的来源系统 */
const createSources = computed<SourceOption[]>(() => {
  const here = new Set((cur.value.list?.items ?? []).map((a) => a.sourceSystem))
  const other = state[ENVS.find((e) => e !== env.value)!]
  return (other.list?.items ?? [])
    .filter((a) => !here.has(a.sourceSystem))
    .map((a) => ({ sourceSystem: a.sourceSystem, sourceSystemName: a.sourceSystemName, grain: grainText(other.grains, a.sourceSystem) }))
})

/** 刚创建或轮换出来、还没有被确认保存的密钥。只在内存里，窗口关掉就丢 */
const secret = shallowRef<IssuedSecret | null>(null)

function onCreated(issued: AccessAppIssued): void {
  secret.value = { kind: 'created', issued }
  void loadEnv(issued.app.env)
}

const rotateOpen = ref(false)
const current = ref<AccessApp | null>(null)

function openRotate(app: AccessApp): void {
  current.value = app
  rotateOpen.value = true
}

function onRotated(issued: AccessAppIssued, parallelDays: number): void {
  secret.value = { kind: 'rotated', issued, parallelDays }
  replaceApp(issued.app)
}

// ---------------------------------------------------------------- 白名单、停用和启用

const whitelistOpen = ref(false)

function openWhitelist(app: AccessApp): void {
  current.value = app
  whitelistOpen.value = true
}

async function toggle(app: AccessApp): Promise<void> {
  const stop = app.status !== 'DISABLED'
  try {
    await ElMessageBox.confirm(
      stop
        ? `停用后，该应用的密钥立即失效，来源系统 ${app.sourceSystem} 的上传请求将被拒绝（1001 密钥无效）。已上传的数据不受影响，可随时重新启用。`
        : '重新启用后，该应用可继续使用原密钥上传。',
      `${stop ? '停用' : '启用'}应用“${app.name}”`,
      { type: stop ? 'warning' : 'info', confirmButtonText: stop ? '确认停用' : '确认启用', cancelButtonText: '取消' },
    )
  } catch {
    return
  }
  try {
    replaceApp(await (stop ? disableDownstreamAccessApp : enableDownstreamAccessApp)({ appId: app.appId }))
    ElMessage({ message: `应用已${stop ? '停用' : '启用'}`, type: 'success' })
  } catch {
    /* 出错的提示由请求层统一给；状态可能已经被别人改了，重新取一遍 */
    void loadEnv(app.env)
  }
}

const tab = ref<'debug' | 'sign'>('debug')
</script>

<template>
  <AppLayout desc="管理应用密钥与 IP 白名单，在沙箱环境完成联调，查看接口调用日志。本页面向接口对接员，只涉及接入技术信息，不展示销量、库存等业务数值。">
    <template #actions>
      <ElButton disabled :title="WAITING.handover"><ElIcon><UserFilled /></ElIcon>转交给接口对接员</ElButton>
      <ElButton v-if="canOperate" type="primary" @click="createOpen = true"><ElIcon><Plus /></ElIcon>创建应用</ElButton>
    </template>

    <div class="card tight" data-block="env">
      <div class="env-bar">
        <ElRadioGroup v-model="env">
          <ElRadioButton value="PROD">正式环境</ElRadioButton>
          <ElRadioButton value="SANDBOX">沙箱环境</ElRadioButton>
        </ElRadioGroup>
        <span class="addr">接口地址 <span class="code" :title="WAITING.address">{{ NO_DATA }}</span></span>
        <ElButton size="small" link type="primary" disabled :title="WAITING.address"><ElIcon><CopyDocument /></ElIcon>复制</ElButton>
        <span class="muted small" style="margin-left:auto" :title="WAITING.address">TLS 1.2 及以上 · REST · JSON · UTF-8 · 当前接口版本 {{ NO_DATA }}</span>
      </div>
      <div class="tip-box small mt8" :class="env === 'SANDBOX' ? 'orange' : 'blue'">
        <template v-if="env === 'SANDBOX'"><b>沙箱环境</b>：地址与密钥独立于正式环境，上传的数据<b>不进入正式库</b>、不参与任何聚合，可放心用任意样例数据调试。沙箱密钥不能调用正式地址。</template>
        <template v-else><b>正式环境</b>：上传的数据经规则过滤与质量校验后入库。正式环境与沙箱环境的地址、密钥相互独立；调试请切换到沙箱环境。</template>
      </div>
    </div>

    <AppTable :env-name="ENV_NAME[env]" :list="cur.list" :grains="cur.grains" :loading="cur.loading" :failed="cur.failed" :can-operate="canOperate" @create="createOpen = true" @rotate="openRotate" @whitelist="openWhitelist" @toggle="toggle" @reload="loadEnv(env)" />

    <div class="grid c-2-1">
      <ChecklistCard :apps="sandboxApps" :grains="state.SANDBOX.grains" />
      <ReferenceCards :quota="cur.list?.quota ?? null" />
    </div>

    <div id="debug-card" class="card">
      <ElTabs v-model="tab">
        <ElTabPane label="在线调试（沙箱）" name="debug">
          <DebugPanel :apps="sandboxApps" :grains="state.SANDBOX.grains" />
        </ElTabPane>
        <ElTabPane label="签名校验工具" name="sign">
          <SignTool />
        </ElTabPane>
      </ElTabs>
    </div>

    <CallLogCard :env="env" :env-name="ENV_NAME[env]" :apps="cur.list?.items ?? null" :retention-days="cur.list?.logRetentionDays ?? null" />

    <CreateDialog v-model="createOpen" :env="env" :sources="createSources" @created="onCreated" />
    <RotateDialog v-model="rotateOpen" :app="current" :list="cur.list" @rotated="onRotated" />
    <SecretDialog :secret="secret" @done="secret = null" />
    <WhitelistDialog v-model="whitelistOpen" :app="current" :max="cur.list?.maxWhitelistEntries ?? 20" @saved="replaceApp" />
  </AppLayout>
</template>
