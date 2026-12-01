<script setup lang="ts">
/* 应用管理：一个环境里的应用，和每个应用现行密钥能给人看的部分。
 * 密钥这一栏只有“开头 + 圆点 + 末四位”，接口也只给这些；完整的密钥只在创建、轮换的那一次返回里有，不经过这个组件。
 * 限流是按企业定的（不是按应用），每一行写的是同一个数，单位照后端是“次/分钟”。 */
import { Lock, Plus, QuestionFilled } from '@element-plus/icons-vue'
import { ElButton, ElIcon, ElTable, ElTableColumn, ElTag, ElTooltip, vLoading } from 'element-plus'
import { computed } from 'vue'
import type { AccessApp, AccessAppList } from '@/api/sdp-downstream-api'
import { fmt } from '@/utils/format'
import { NO_DATA, enableBlocked, grainText, rotateBlocked, secretMask, statusText, timeText, type GrainMap } from './text'

const props = defineProps<{
  envName: string
  list: AccessAppList | null
  grains: GrainMap
  loading: boolean
  failed: boolean
  /** 当前角色能不能操作（企业管理员、接口对接员）；数据管理员只能看 */
  canOperate: boolean
}>()

const emit = defineEmits<{ create: []; rotate: [app: AccessApp]; whitelist: [app: AccessApp]; toggle: [app: AccessApp]; reload: [] }>()

const items = computed(() => props.list?.items ?? [])
const parallelDays = computed(() => (props.list ? String(props.list.defaultParallelDays) : NO_DATA))
const app = (row: unknown): AccessApp => row as AccessApp
</script>

<template>
  <div class="card" data-block="apps">
    <div class="card-title">
      <span>应用管理<small>{{ envName }} · 一个应用对应一个来源系统，按来源系统区分幂等键</small></span>
      <span class="right"><ElButton v-if="canOperate" size="small" @click="emit('create')"><ElIcon><Plus /></ElIcon>创建应用</ElButton></span>
    </div>
    <ElTable v-loading="loading" :data="items" border>
      <!-- “限流”一栏比原型宽 28（“1,200 次/分钟”比“20 次/秒”长），从这一栏的最小宽度里让出 14，1440 宽的窗口里表格正好不用横向滚动 -->
      <ElTableColumn label="应用 / 来源系统" min-width="166">
        <template #default="{ row }"><b>{{ app(row).name }}</b><div class="small muted"><span class="code">{{ app(row).sourceSystem }}</span> {{ app(row).sourceSystemName }} · {{ grainText(grains, app(row).sourceSystem) }}</div></template>
      </ElTableColumn>
      <ElTableColumn label="应用标识 AppKey" width="150"><template #default="{ row }"><span class="mono">{{ app(row).appKey }}</span></template></ElTableColumn>
      <ElTableColumn min-width="190">
        <template #header>密钥 <ElTooltip content="密钥只在创建或轮换时完整展示一次，平台不保存明文，之后只显示掩码" placement="top"><ElIcon style="vertical-align:-2px"><QuestionFilled /></ElIcon></ElTooltip></template>
        <template #default="{ row }">
          <span class="mono">{{ secretMask(app(row)) }}</span>
          <div class="small muted">到期 {{ app(row).secretExpiresOn }}<ElTag v-if="app(row).parallelUntil" size="small" type="warning" effect="plain" disable-transitions style="margin-left:6px">新旧并行至 {{ app(row).parallelUntil }}</ElTag></div>
        </template>
      </ElTableColumn>
      <ElTableColumn label="状态" width="72" align="center"><template #default="{ row }"><ElTag :type="app(row).status === 'DISABLED' ? 'info' : 'success'" size="small">{{ statusText(app(row)) }}</ElTag></template></ElTableColumn>
      <ElTableColumn label="IP 白名单" width="122"><template #default="{ row }"><template v-if="app(row).whitelistEnabled"><span class="dot ok"></span>已开启 · {{ app(row).whitelist.length }} 个</template><template v-else><span class="dot"></span>未开启</template></template></ElTableColumn>
      <ElTableColumn label="限流" width="110" align="center"><template #default>{{ list ? fmt(list.quota.ratePerMinute) : NO_DATA }} 次/分钟</template></ElTableColumn>
      <ElTableColumn label="最近调用时间" width="156"><template #default="{ row }"><span class="num">{{ app(row).lastCalledAt ? timeText(app(row).lastCalledAt!) : '尚未调用' }}</span></template></ElTableColumn>
      <ElTableColumn label="操作" width="180">
        <template #default="{ row }">
          <template v-if="canOperate">
            <ElButton link type="primary" size="small" :disabled="!!rotateBlocked(app(row))" :title="rotateBlocked(app(row))" @click="emit('rotate', app(row))">轮换密钥</ElButton>
            <ElButton link type="primary" size="small" @click="emit('whitelist', app(row))">白名单</ElButton>
            <ElButton link :type="app(row).status === 'DISABLED' ? 'success' : 'danger'" size="small" :disabled="!!enableBlocked(app(row))" :title="enableBlocked(app(row))" @click="emit('toggle', app(row))">{{ app(row).status === 'DISABLED' ? '启用' : '停用' }}</ElButton>
          </template>
          <span v-else class="muted" title="当前角色只能查看，创建应用、轮换密钥、维护白名单、停用和启用由企业管理员或接口对接员操作">{{ NO_DATA }}</span>
        </template>
      </ElTableColumn>
      <template #empty>
        <div v-if="failed" class="empty-block" data-role="apps-failed">应用列表没有取到。<ElButton link type="primary" @click="emit('reload')">重新加载</ElButton></div>
        <div v-else-if="!loading" class="empty-block" data-role="apps-empty">{{ envName }}里还没有应用。{{ canOperate ? '点“创建应用”为一个来源系统建立应用并生成密钥。' : '由企业管理员或接口对接员创建。' }}</div>
      </template>
    </ElTable>
    <div class="tbl-foot"><span><ElIcon style="vertical-align:-2px"><Lock /></ElIcon> 密钥<b>只在创建或轮换时完整展示一次</b>，之后仅以掩码显示；遗失请轮换。轮换后新旧密钥并行 {{ parallelDays }} 天（可配置），期间两个密钥都可用。</span><span>超限返回 429 并带 Retry-After；限流可联系平台按企业调整</span></div>
  </div>
</template>
