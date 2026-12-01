<script setup lang="ts">
/* 联调状态清单。联调项和各来源系统（沙箱环境里的应用）照实列出来；
 * 每一项通过没有、什么时候通过的现在没有接口（OQ-188），数据位写“—”，下面说明等什么。
 * 原型里“未联调”后面的“去调试”也就没有：不知道哪一项没通过。 */
import { ElTable, ElTableColumn } from 'element-plus'
import type { AccessApp } from '@/api/sdp-downstream-api'
import { CHECK_ITEMS, NO_DATA, WAITING, grainText, type GrainMap } from './text'

defineProps<{
  /** 沙箱环境里的应用，一个来源系统一列；null 是没有取到 */
  apps: AccessApp[] | null
  grains: GrainMap
}>()

const item = (row: unknown): (typeof CHECK_ITEMS)[number] => row as (typeof CHECK_ITEMS)[number]
</script>

<template>
  <div class="card" data-block="checklist">
    <div class="card-title"><span>联调状态清单<small>在沙箱环境逐项验证，全部通过后再切换到正式环境</small></span><span class="right small muted" :title="WAITING.checklist">已通过 {{ NO_DATA }} / {{ NO_DATA }} 项</span></div>
    <ElTable :data="CHECK_ITEMS" border size="small">
      <ElTableColumn label="联调项" min-width="150"><template #default="{ row }">{{ item(row).name }}</template></ElTableColumn>
      <ElTableColumn label="接口" min-width="210"><template #default="{ row }"><span class="mono">{{ item(row).path }}</span></template></ElTableColumn>
      <ElTableColumn v-for="a in apps ?? []" :key="a.appId" :label="`${a.sourceSystem}（${grainText(grains, a.sourceSystem)}）`" min-width="186">
        <template #default><span class="muted" :title="WAITING.checklist">{{ NO_DATA }}</span></template>
      </ElTableColumn>
    </ElTable>
    <div v-if="apps && !apps.length" class="small muted mt8" data-role="checklist-no-apps">沙箱环境里还没有应用。先切到沙箱环境创建应用，再用 ERP 逐项联调。</div>
    <div class="tip-box small mt12" data-role="waiting">{{ WAITING.checklist }}</div>
  </div>
</template>
