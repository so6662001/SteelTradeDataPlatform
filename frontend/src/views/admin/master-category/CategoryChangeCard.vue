<script setup lang="ts">
/* 大类变更：每个大类的计量和品名数，以及四种变更的入口（品名调到另一个大类、拆分、合并、新增）。
 * 各大类关联的厂家数、下游企业数、导出文件数、定时任务数和待生效的变更现在没有接口，写“—”。 */
import { Plus, Sort } from '@element-plus/icons-vue'
import { ElButton, ElIcon, vLoading } from 'element-plus'
import { useMasterCategory, type CategoryChangeType } from './store'
import { NO_DATA, WAITING, categoryUnit } from './text'

const store = useMasterCategory()

function open(type: CategoryChangeType): void {
  store.categoryChange.type = type
  store.categoryChange.open = true
}
</script>

<template>
  <div id="catchg" class="card" data-block="catchg">
    <div class="card-title">
      <span>大类变更<small>大类是权限边界：厂家只能查看资格品类所在大类的数据，改大类就是改可见范围</small></span>
      <span v-if="store.canEdit.value" class="right"><ElButton size="small" type="primary" plain @click="open('move')"><ElIcon><Sort /></ElIcon>品名调到另一个大类</ElButton><ElButton size="small" @click="open('split')">拆分大类</ElButton><ElButton size="small" @click="open('merge')">合并大类</ElButton><ElButton size="small" @click="open('add')"><ElIcon><Plus /></ElIcon>新增大类</ElButton></span>
    </div>
    <div class="tip-box orange small" style="margin-bottom:10px;line-height:1.8">
      新增、合并、拆分大类，或者把品名从一个大类调到另一个大类，都会改变厂家能看什么。所以这四类变更必须先做<b>权限影响评估</b>：列出受影响的厂家和它们的资格大类、受影响的下游企业和它们的申报、受影响的导出文件和定时任务；经另一人复核、设生效日期，并提前通知受影响的厂家和下游企业。厂家的资格大类按登记的<b>自产品名</b>迁移。非钢材大类按产品族划分，不把不相关的产品放进同一个大类。
    </div>
    <table v-loading="store.loading.value" class="plain-table" data-table="catchg">
      <thead><tr><th style="width:150px">大类</th><th class="c" style="width:70px">计量</th><th class="r" style="width:80px">品名数</th><th class="r" style="width:150px">以它为资格大类的厂家</th><th class="r" style="width:150px">申报经营它的下游企业</th><th class="r" style="width:130px">在用的导出文件</th><th class="r" style="width:110px">定时任务</th><th>待生效的变更</th></tr></thead>
      <tbody>
        <tr v-for="c in store.categories.value" :key="c.categoryId">
          <td><b>{{ c.name }}</b></td>
          <td class="c"><span class="unit-pill" :class="{ ns: !c.steel }">{{ categoryUnit(c) }}</span></td>
          <td class="r num">{{ c.products.filter((p) => !p.longTail).length }}</td>
          <td class="r num muted">{{ NO_DATA }}</td>
          <td class="r num muted">{{ NO_DATA }}</td>
          <td class="r num muted">{{ NO_DATA }}</td>
          <td class="r num muted">{{ NO_DATA }}</td>
          <td class="small"><span class="muted">—</span></td>
        </tr>
        <tr v-if="!store.categories.value.length && !store.loading.value"><td colspan="8" class="muted" style="text-align:center"><template v-if="store.failed.value">加载失败　<ElButton link type="primary" @click="store.load()">重试</ElButton></template><template v-else>还没有大类</template></td></tr>
      </tbody>
    </table>
    <div class="small muted mt8">{{ WAITING.categoryStats }}提交的大类变更出现在下面的“草稿与待复核的变更”里。</div>
  </div>
</template>

<style scoped src="./master-category.css"></style>
