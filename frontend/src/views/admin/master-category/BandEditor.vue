<script setup lang="ts">
/* 主数据编辑器里“分段字典”那一种的表单：左边改分段点（或各段的规格），右边实时列出修改后的各段、校验和变更类型。
 * 计算都在 bands.ts 里。 */
import { CircleCheck, CircleClose, Plus } from '@element-plus/icons-vue'
import { ElButton, ElIcon, ElInput, ElInputNumber, ElOption, ElSelect, ElTag, ElTooltip } from 'element-plus'
import { computed } from 'vue'
import { FIRST_ID, NEST_TEXT, bandResult, dropGroup, nextCut, takeMembers, type BandForm, type BandGroup } from './bands'
import { NO_DATA } from './text'

const props = defineProps<{
  /** 打开编辑器时的内容，即现行版本 */
  base: BandForm
  productName: string
  dimName: string
  /** 是不是第二维度（第二维度固定多一个“未分段”） */
  second: boolean
  blankLabel: string
  versionNo: number | null
  /** 现行各段的名称，按接口给的顺序 */
  current: string[]
}>()

const form = defineModel<BandForm>({ required: true })

const result = computed(() => bandResult(form.value, props.base))

let added = 0

function addCut(): void {
  const f = form.value
  if (f.mode === 'cut') f.cuts.push({ id: `n${++added}`, v: nextCut(f) })
}

function sortCuts(): void {
  const f = form.value
  if (f.mode === 'cut') f.cuts.sort((a, b) => (a.v ?? Number.POSITIVE_INFINITY) - (b.v ?? Number.POSITIVE_INFINITY))
}

function reset(): void {
  form.value = JSON.parse(JSON.stringify(props.base)) as BandForm
}

function addGroup(): void {
  const f = form.value
  if (f.mode === 'group') f.groups.push({ id: `n${++added}`, name: '', members: [] })
}

function onMembers(group: BandGroup, picked: string[]): void {
  const f = form.value
  if (f.mode === 'group') takeMembers(f, group, picked)
}

function removeGroup(index: number): void {
  const f = form.value
  if (f.mode === 'group') dropGroup(f, index)
}
</script>

<template>
  <div data-role="band-editor">
    <div class="row" style="gap:16px;margin-bottom:10px;flex-wrap:wrap">
      <span>品名 <b>{{ productName }}</b></span><span>维度 <b>{{ dimName }}</b><span class="small muted">（{{ second ? '第二维度' : '第一维度，即规格段方案' }}）</span></span>
      <span class="small muted">当前版本 <span class="code">{{ versionNo === null ? NO_DATA : 'V' + versionNo }}</span>：<ElTag v-for="x in current" :key="x" size="small" type="info" effect="plain" style="margin-right:4px">{{ x }}</ElTag></span>
    </div>
    <div class="grid" style="grid-template-columns:minmax(0,1.15fr) minmax(0,1fr);gap:16px;margin-bottom:0">
      <div v-if="form.mode === 'cut'">
        <table class="plain-table ed-table" data-table="cuts">
          <thead><tr><th style="width:44px">序号</th><th style="width:170px">分段点{{ form.unit ? '（' + form.unit + '）' : '' }}</th><th>从这个点起的一段，显示名称</th><th style="width:60px">操作</th></tr></thead>
          <tbody>
            <tr>
              <td class="muted">首段</td>
              <td><template v-if="form.first !== null"><span class="small muted">起点 </span><ElInputNumber v-model="form.first" size="small" :step="form.step" :precision="form.dec" :min="0" :controls="false" :value-on-clear="0" style="width:86px" /></template><span v-else class="small muted">不设起点（开口）</span></td>
              <td><ElInput v-model="form.names[FIRST_ID]" size="small" :placeholder="result.segs[0] ? result.segs[0].auto : ''" /></td><td></td>
            </tr>
            <tr v-for="(c, i) in form.cuts" :key="c.id" :class="{ bad: result.bad[i] }">
              <td class="muted">{{ i + 1 }}</td>
              <td><ElInputNumber v-model="c.v" size="small" :step="form.step" :precision="form.dec" :min="0" style="width:130px" /></td>
              <td><ElInput v-model="form.names[c.id]" size="small" :placeholder="result.auto[c.id] || ''" /></td>
              <td><ElTooltip content="删除这个分段点：它两侧的两段合并" placement="top"><ElButton size="small" link type="danger" :disabled="form.cuts.length <= 1" @click="form.cuts.splice(i, 1)">删除</ElButton></ElTooltip></td>
            </tr>
          </tbody>
        </table>
        <div class="row mt8"><ElButton size="small" type="primary" plain data-role="add-cut" @click="addCut"><ElIcon><Plus /></ElIcon>新增分段点</ElButton><ElButton size="small" @click="sortCuts">按数值排序</ElButton><ElButton size="small" link @click="reset">恢复为当前版本</ElButton></div>
        <div class="small muted mt8" style="line-height:1.6">一行一个分段点。新增分段点是把一段拆成两段，删除分段点是把相邻两段合并；直接改数值是移动边界。显示名称留空时按分段点自动生成。</div>
      </div>
      <div v-else>
        <table class="plain-table ed-table" data-table="groups">
          <thead><tr><th style="width:44px">序号</th><th style="width:170px">段的显示名称</th><th>包含的规格</th><th style="width:60px">操作</th></tr></thead>
          <tbody>
            <tr v-for="(g, i) in form.groups" :key="g.id" :class="{ bad: result.bad[i] }">
              <td class="muted">{{ i + 1 }}</td><td><ElInput v-model="g.name" size="small" /></td>
              <td><ElSelect v-if="form.all.length" v-model="g.members" multiple size="small" collapse-tags :max-collapse-tags="3" style="width:100%" @change="(v: string[]) => onMembers(g, v)"><ElOption v-for="s in form.all" :key="s" :label="s" :value="s" /></ElSelect><span v-else class="small muted">该品名尚未配置单规格，按上传的规格文本归组</span></td>
              <td><ElButton size="small" link type="danger" :disabled="form.groups.length <= 1" @click="removeGroup(i)">删除</ElButton></td>
            </tr>
          </tbody>
        </table>
        <div class="row mt8"><ElButton size="small" type="primary" plain data-role="add-group" @click="addGroup"><ElIcon><Plus /></ElIcon>新增一段</ElButton><ElButton size="small" link @click="reset">恢复为当前版本</ElButton></div>
        <div class="small muted mt8" style="line-height:1.6">这个维度按系列归组，没有数值边界：每一段是一组规格。把规格选进另一段时自动从原来的段移出；删除一段时它的规格并入上一段。</div>
      </div>
      <div data-role="band-result">
        <div class="side-panel-title" style="margin-top:0">修改后的各段（实时）</div>
        <div v-for="(s, i) in result.segs" :key="i" class="seg-line" :class="{ chg: s.chg }">
          <span class="no">{{ i + 1 }}</span><b>{{ s.label }}</b><span class="small muted">{{ s.range }}</span><ElTag v-if="s.chg" size="small" type="warning" effect="plain">有变化</ElTag>
        </div>
        <div v-if="second" class="seg-line"><span class="no">—</span><b>{{ blankLabel }}</b><span class="small muted">缺少该维度的数据，系统固定保留</span></div>
        <div class="side-panel-title">校验</div>
        <div v-for="c in result.checks" :key="c.t" class="chk-line" :class="{ ok: c.ok }"><ElIcon><component :is="c.ok ? CircleCheck : CircleClose" /></ElIcon>{{ c.t }}<span v-if="!c.ok && c.why" class="small">：{{ c.why }}</span></div>
        <div class="small" style="margin-top:8px;line-height:1.6" :style="{ color: result.nest === 'none' ? '#9a6400' : '#3d6b3d' }" data-role="nest">变更类型：<b>{{ NEST_TEXT[result.nest] }}</b></div>
      </div>
    </div>
  </div>
</template>

<style scoped src="./master-category.css"></style>
