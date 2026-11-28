<script setup lang="ts">
/* 仅开发用：页面右下角的会话切换面板。切换后重新加载页面，让路由守卫按新的身份重新判断。
 * 它不是产品功能，生产构建里没有它。 */
import { reactive, ref } from 'vue'
import { PORTAL_ROLES, ROLE_NAMES, type Portal, type RoleCode } from '@/config/roles'
import { goExternal, reloadPage } from '@/utils/navigate'
import type { QualStatus } from '../types'
import { DEV_PORTAL_OPTIONS, QUAL_STATUS_NAMES, type DevSessionSource, type DevState } from './dev-source'

const props = defineProps<{ source: DevSessionSource }>()

const open = ref(false)
const s = reactive<DevState>(props.source.state())

function apply(patch: Partial<DevState>): void {
  props.source.update(patch)
  /* 换了端或登录状态，原来的地址多半进不去了，回到入口由路由守卫重新安排 */
  if (patch.portal !== undefined || patch.loggedIn !== undefined) goExternal(import.meta.env.BASE_URL)
  else reloadPage()
}

function setRole(role: RoleCode): void {
  apply({ role: { ...s.role, [s.portal]: role } })
}

function reset(): void {
  props.source.reset()
  goExternal(import.meta.env.BASE_URL)
}
</script>

<template>
  <div class="stp-dev-panel" :class="{ open }">
    <button type="button" class="stp-dev-toggle" @click="open = !open">开发会话{{ open ? ' ▾' : ' ▴' }}</button>
    <div v-if="open" class="stp-dev-body">
      <p class="stp-dev-tip">仅开发模式可见，不连后端。切换后页面会重新加载。</p>
      <label>
        登录状态
        <select :value="s.loggedIn ? '1' : '0'" data-dev="loggedIn" @change="apply({ loggedIn: ($event.target as HTMLSelectElement).value === '1' })">
          <option value="1">已登录</option>
          <option value="0">未登录</option>
        </select>
      </label>
      <label>
        所在端
        <select :value="s.portal" data-dev="portal" @change="apply({ portal: ($event.target as HTMLSelectElement).value as Portal })">
          <option v-for="p in DEV_PORTAL_OPTIONS" :key="p.value" :value="p.value">{{ p.label }}</option>
        </select>
      </label>
      <label>
        角色
        <select :value="s.role[s.portal]" data-dev="role" @change="setRole(($event.target as HTMLSelectElement).value as RoleCode)">
          <option v-for="r in PORTAL_ROLES[s.portal]" :key="r" :value="r">{{ ROLE_NAMES[r] }}</option>
        </select>
      </label>
      <template v-if="s.portal === 'upstream'">
        <label>
          厂家资格
          <select :value="s.qualStatus" data-dev="qualStatus" @change="apply({ qualStatus: ($event.target as HTMLSelectElement).value as QualStatus })">
            <option v-for="(t, k) in QUAL_STATUS_NAMES" :key="k" :value="k">{{ t }}</option>
          </select>
        </label>
        <label>
          价格闸口
          <select :value="s.priceGateOpen ? '1' : '0'" data-dev="priceGateOpen" @change="apply({ priceGateOpen: ($event.target as HTMLSelectElement).value === '1' })">
            <option value="0">未开放</option>
            <option value="1">已开放</option>
          </select>
        </label>
        <label>
          资格大类
          <select :value="s.hasSteelQual ? '1' : '0'" data-dev="hasSteelQual" @change="apply({ hasSteelQual: ($event.target as HTMLSelectElement).value === '1' })">
            <option value="1">有钢材</option>
            <option value="0">只有非钢材</option>
          </select>
        </label>
      </template>
      <button type="button" class="stp-dev-reset" @click="reset">恢复默认</button>
    </div>
  </div>
</template>

<style>
.stp-dev-panel { position: fixed; right: 12px; bottom: 12px; z-index: 3000; font-size: 12px; color: #3d4b5c; }
.stp-dev-toggle { display: block; margin-left: auto; padding: 4px 10px; border: 1px dashed #c8d0db; border-radius: 14px; background: #fafbfc; color: #6b7787; cursor: pointer; font-size: 12px; }
.stp-dev-body { margin-top: 6px; padding: 10px 12px; width: 232px; background: #fff; border: 1px dashed #c8d0db; border-radius: 6px; box-shadow: 0 6px 18px rgba(20, 40, 80, .12); }
.stp-dev-body label { display: flex; align-items: center; justify-content: space-between; gap: 8px; margin-bottom: 6px; }
.stp-dev-body select { width: 132px; font-size: 12px; }
.stp-dev-tip { margin: 0 0 8px; color: #8a94a3; line-height: 1.5; }
.stp-dev-reset { font-size: 12px; cursor: pointer; }
</style>
