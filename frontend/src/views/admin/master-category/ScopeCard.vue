<script setup lang="ts">
/* 品类受理范围：品类树里每个大类在不在受理范围内。
 * 原型里“不受理”一栏写的钢坯、有色金属这些不在品类树里的东西，以及范围外拒收的行数和企业数，现在没有接口。 */
import { CircleCheck, CircleClose } from '@element-plus/icons-vue'
import { ElButton, ElIcon, ElTag } from 'element-plus'
import { computed } from 'vue'
import type { Category } from '@/api/sdp-biz-api'
import { useMasterCategory } from './store'
import { WAITING } from './text'

const store = useMasterCategory()

function line(c: Category): string {
  const names = c.products.filter((p) => !p.longTail).map((p) => p.name)
  return `${c.name}${c.steel ? '' : '（非钢材，按数量统计，不折算吨位）'}${names.length ? `：${names.join('、')}` : ''}`
}

const accepted = computed(() => store.categories.value.filter((c) => c.accepted).map(line))
const rejected = computed(() => store.categories.value.filter((c) => !c.accepted).map(line))
</script>

<template>
  <div class="card" data-block="scope">
    <div class="card-title"><span>品类受理范围</span><span class="right"><ElTag type="warning" size="small" effect="plain">边界待确认</ElTag><ElButton v-if="store.canEdit.value" size="small" @click="store.scope.open = true">维护范围</ElButton></span></div>
    <div class="grid c2" style="margin-bottom:10px">
      <div class="scope-col">
        <h4><ElIcon style="color:#18a058"><CircleCheck /></ElIcon>受理</h4>
        <ul>
          <li v-for="t in accepted" :key="t">{{ t }}</li>
          <li v-if="accepted.length">暂时无法归类的钢材成品归入各大类“其他品名”</li>
          <li v-if="!accepted.length" class="muted">{{ store.failed.value ? '加载失败' : store.loading.value ? '加载中' : '还没有受理的大类' }}</li>
        </ul>
      </div>
      <div class="scope-col">
        <h4><ElIcon style="color:#e5484d"><CircleClose /></ElIcon>不受理</h4>
        <ul>
          <li v-for="t in rejected" :key="t">{{ t }}</li>
          <li v-if="!rejected.length" class="muted">品类树里没有不受理的大类</li>
        </ul>
      </div>
    </div>
    <div class="tip-box orange small">范围外商品<b>拒收</b>并提示：逐行返回 REJECTED，批次返回业务状态类错误码“商品不在受理范围内”。受理边界为建议方案，<b>待业务方确认</b>。</div>
    <div class="small muted mt8" data-role="wait-note">{{ WAITING.scope }}</div>
  </div>
</template>

<style scoped src="./master-category.css"></style>
