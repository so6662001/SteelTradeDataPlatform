<script setup lang="ts">
/* 提升标准化深度（一个大类）：从当前深度提到下一级，列出影响和前置条件。
 * 受影响的企业数、回补的数据量、前置条件的检查结果现在没有接口，写“—”；提交这一批没有接上（见 WAITING.depth），不能提交。 */
import { Right } from '@element-plus/icons-vue'
import { ElButton, ElDialog, ElIcon } from 'element-plus'
import { computed } from 'vue'
import { useMasterCategory } from './store'
import { LEVELS, NO_DATA, WAITING, countText, percentText } from './text'

const store = useMasterCategory()

const current = computed(() => {
  const c = store.depth.category
  return c && c.depth !== null && c.depth < LEVELS.length ? { category: c, depth: c.depth, next: LEVELS[c.depth].t } : null
})

/** 前置条件照原型列出；接口里有的现值写出来，结果一列要等影响评估 */
const checks = computed(() => {
  const cur = current.value
  if (!cur) return []
  const c = cur.category
  return [
    { t: '映射率达到该大类门槛', v: c.mappingRate === null ? NO_DATA : percentText(c.mappingRate) },
    { t: `${cur.next}字典与方案已通过品类评审`, v: NO_DATA },
    { t: '兼容性规则已配置', v: NO_DATA },
    { t: '待映射积压不超过 200 项', v: c.mappingBacklog === null ? NO_DATA : `${countText(c.mappingBacklog)} 项` },
  ]
})
</script>

<template>
  <ElDialog v-model="store.depth.open" :title="'提升标准化深度 · ' + (store.depth.category ? store.depth.category.name : '')" width="620px" data-dialog="depth">
    <template v-if="current">
      <div class="row" style="justify-content:center;gap:16px;margin:4px 0 6px">
        <span class="level-tag" style="font-size:14px;line-height:26px;padding:0 12px;margin:0">L{{ current.depth }} {{ LEVELS[current.depth - 1].t }}</span>
        <ElIcon><Right /></ElIcon>
        <span class="level-tag" style="font-size:14px;line-height:26px;padding:0 12px;margin:0;background:#f0faf4;color:#1b7a47;border-color:#cfe9da">L{{ current.depth + 1 }} {{ current.next }}</span>
      </div>
      <div class="small muted" style="text-align:center">提升后，上游可在该大类下钻到{{ current.next }}（仍受披露粒度配置与披露门槛约束）</div>
      <div class="impact">
        <div><span>受影响企业数</span><b class="num">{{ NO_DATA }}</b></div>
        <div><span>需回补重算的历史数据量</span><b class="num">{{ NO_DATA }}</b></div>
        <div><span>预计回补重算时长</span><b class="num">{{ NO_DATA }}</b></div>
      </div>
      <table class="plain-table" data-table="depth-checks">
        <thead><tr><th>前置条件</th><th style="width:230px">当前情况</th><th class="c" style="width:80px">结果</th></tr></thead>
        <tbody>
          <tr v-for="c in checks" :key="c.t"><td>{{ c.t }}</td><td>{{ c.v }}</td><td class="c muted">{{ NO_DATA }}</td></tr>
        </tbody>
      </table>
      <div class="tip-box green small mt12">深度提升生效后，系统<b>自动对历史数据回补并重算</b>：按新的{{ current.next }}字典重新映射历史明细，重算企业日粒度事实层与聚合结果；回补期间该大类维持原深度对外提供，完成后一次切换。提交后须另一人复核。</div>
      <div class="tip-box orange small mt8" data-role="waiting">{{ WAITING.depth }}</div>
    </template>
    <template #footer><ElButton @click="store.depth.open = false">取消</ElButton><ElButton type="primary" disabled :title="WAITING.depth">提交复核</ElButton></template>
  </ElDialog>
</template>

<style scoped src="./master-category.css"></style>
