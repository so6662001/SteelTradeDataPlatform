<script setup lang="ts">
/* 规格归一的三个弹窗：新增标准规格（方矩管）、规格合并组（新建、编辑成员、解散）、编辑公称口径对照。
 * 表单、校验、说明照原型；提交走主数据变更流程（建变更单、评估、提交连着做），由另一人复核，到生效日期生效。
 * 生效日期不早于提交后第 7 日（原型的口径；后端只要求不早于今天）。
 * 原型里从“待归一的规格写法”带着一种写法打开这几个弹窗的入口，等队列有接口以后再接。 */
import { ElButton, ElCheckbox, ElCheckboxGroup, ElDatePicker, ElDialog, ElForm, ElFormItem, ElInput, ElInputNumber, ElMessage, ElOption, ElSelect, ElTag } from 'element-plus'
import { computed, reactive, ref, watch } from 'vue'
import type { MasterChangeOp } from '@/api/sdp-biz-api'
import { confirmSubmit } from './flow'
import { SQUARE, dnDiff, dnOdProblem, dnOps, dnRows, sqBase, sqName, squareGroups } from './norm'
import { useMasterCategory } from './store'
import { EFFECT_LEAD_DAYS, beforeDate, dateAfter } from './text'

const store = useMasterCategory()

const working = ref(false)
const effMin = computed(() => (store.sqSpec.open || store.sqGroup.open || store.dnEdit.open ? dateAfter(EFFECT_LEAD_DAYS) : ''))
const nextBackfill = computed(() => store.backfill.value?.nextEffectiveDate ?? '—')

/* ---- 按边长归一的品名和它们的标准规格（打开弹窗时取，带缓存） ---- */

interface SquareProduct {
  productId: string
  name: string
  categoryCode: string
  dimId: string
  specs: string[]
}

const squareProducts = ref<SquareProduct[]>([])

async function loadSquare(): Promise<void> {
  const found: { productId: string; name: string; categoryCode: string }[] = []
  for (const c of store.categories.value) {
    for (const p of c.products) {
      if (p.longTail) continue
      const template = store.dimTemplates.value.find((t) => t.templateCode === p.templateCode)
      const def = template?.dims.find((d) => d.productId === p.productId && d.seq === 1) ?? template?.dims.find((d) => d.productId === null && d.seq === 1)
      if (def?.specNorm === SQUARE) found.push({ productId: p.productId, name: p.name, categoryCode: c.categoryCode })
    }
  }
  try {
    const infos = await Promise.all(found.map((p) => store.dimProduct(p.productId)))
    squareProducts.value = found.map((p, i) => {
      const dim = infos[i].dims.find((d) => d.def.seq === 1)
      return { ...p, dimId: dim?.def.dimId ?? '', specs: dim ? dim.values.filter((v) => v.status === 'enabled').map((v) => v.code) : [] }
    })
  } catch {
    squareProducts.value = []
  }
}

const squareNames = computed(() => squareProducts.value.map((p) => p.name).join('、'))
const base = computed(() => sqBase(squareProducts.value))
const groups = computed(() => squareGroups(store.normRules.value))

async function done(close: () => void, draft: { categoryCode?: string; target: string; content: string; ops: MasterChangeOp[] }, reason: string, eff: string): Promise<void> {
  if (working.value) return
  working.value = true
  try {
    const change = await confirmSubmit(draft, { reason, effectiveDate: eff })
    if (!change) return
    close()
    void store.loadChanges()
  } finally {
    working.value = false
  }
}

/* ---- 新增标准规格（方矩管） ---- */

const ss = reactive({ a: 70 as number | undefined, b: 70 as number | undefined, productIds: [] as string[], eff: '', reason: '' })
const ssName = computed(() => sqName(ss.a, ss.b))
/** 所选品名里都已经有这个规格 */
const ssDup = computed(() => ss.productIds.length > 0 && ss.productIds.every((id) => squareProducts.value.find((p) => p.productId === id)?.specs.includes(ssName.value)))
const ssBlock = computed(() => {
  if (!ss.a || !ss.b) return '请填写边长'
  if (!ss.productIds.length) return '请选择适用品名'
  if (ssDup.value) return '所选品名里已有这个规格'
  if (!ss.eff || ss.eff < effMin.value) return `生效日期不能早于 ${effMin.value}`
  if (!ss.reason.trim()) return '请填写新增原因'
  return ''
})

watch(
  () => store.sqSpec.open,
  async (open) => {
    if (!open) return
    Object.assign(ss, { a: 70, b: 70, productIds: [], eff: dateAfter(EFFECT_LEAD_DAYS), reason: '' })
    void store.loadBackfill()
    await loadSquare()
    ss.productIds = squareProducts.value.map((p) => p.productId)
  },
)

function submitSpec(): void {
  if (ssBlock.value) return
  /* 已经有这个规格的品名不重复加 */
  const picked = squareProducts.value.filter((p) => ss.productIds.includes(p.productId) && !p.specs.includes(ssName.value))
  void done(
    () => (store.sqSpec.open = false),
    {
      categoryCode: picked[0]?.categoryCode,
      target: '方矩管 · 标准规格清单',
      content: `新增方矩管标准规格“${ssName.value}”（适用：${picked.map((p) => p.name).join('、')}）`,
      ops: picked.map((p) => ({ kind: 'std_value_add', body: { productId: p.productId, dimId: p.dimId, value: ssName.value } })),
    },
    ss.reason.trim(),
    ss.eff,
  )
}

/* ---- 规格合并组 ---- */

const sg = reactive({ members: [] as string[], eff: '', reason: '' })
const sgOld = computed(() => groups.value.find((g) => g.groupId === store.sqGroup.groupId)?.members ?? [])
/** 这个规格已经在别的哪个合并组里；不在是空串 */
const sgTaken = (spec: string): string => groups.value.find((g) => g.groupId !== store.sqGroup.groupId && g.members.includes(spec))?.name ?? ''
/** 组内规格按边长排 */
const sgMembers = computed(() => base.value.filter((s) => sg.members.includes(s)))
const sgName = computed(() => sgMembers.value.join('/'))
const sgBlock = computed(() => {
  if (!store.sqGroup.drop) {
    if (sg.members.length < 2) return '至少选两个规格'
    if ([...sg.members].sort().join() === [...sgOld.value].sort().join()) return '还没有修改'
  }
  if (!sg.eff || sg.eff < effMin.value) return `生效日期不能早于 ${effMin.value}`
  if (!sg.reason.trim()) return '请填写调整原因'
  return ''
})

watch(
  () => store.sqGroup.open,
  async (open) => {
    if (!open) return
    Object.assign(sg, { members: [], eff: dateAfter(EFFECT_LEAD_DAYS), reason: '' })
    if (store.normState.value !== 'ok') void store.loadNorm()
    await loadSquare()
    sg.members = store.sqGroup.groupId ? [...sgOld.value] : store.sqGroup.seed ? [store.sqGroup.seed] : []
  },
)

function submitGroup(): void {
  if (sgBlock.value) return
  const { groupId, drop } = store.sqGroup
  const old = sgOld.value
  const content = drop ? `解散规格合并组“${old.join('/')}”，组内规格各自单独一行` : old.length ? `规格合并组“${old.join('/')}”改为“${sgName.value}”` : `新建规格合并组“${sgName.value}”`
  const op: MasterChangeOp = drop
    ? { kind: 'merge_group_dissolve', body: { family: SQUARE, groupId } }
    : { kind: 'merge_group_save', body: { family: SQUARE, ...(groupId ? { groupId } : {}), members: sgMembers.value } }
  void done(() => (store.sqGroup.open = false), { categoryCode: squareProducts.value[0]?.categoryCode, target: '方矩管 · 规格合并组', content, ops: [op] }, sg.reason.trim(), sg.eff)
}

/* ---- 编辑公称口径对照 ---- */

const de = reactive({ ods: [] as string[], names: [] as string[], addOd: undefined as number | undefined, addName: '', err: '', eff: '', reason: '' })
const dnList = computed(() => dnRows(store.normRules.value?.dnEntries ?? []))
const dnRow = computed(() => dnList.value.find((x) => x.dn === store.dnEdit.dn))
const tolerance = computed(() => store.normRules.value?.toleranceMm ?? 0)
const dnParts = computed(() => (dnRow.value ? dnDiff(dnRow.value, de) : []))
const dnBlock = computed(() => {
  if (!dnRow.value) return '请选择公称口径'
  if (!dnParts.value.length) return '还没有修改'
  if (!de.eff || de.eff < effMin.value) return `生效日期不能早于 ${effMin.value}`
  if (!de.reason.trim()) return '请填写调整原因'
  return ''
})

watch(
  () => store.dnEdit.open,
  (open) => {
    if (!open) return
    const row = dnRow.value
    Object.assign(de, { ods: row ? row.ods.map((o) => o.text) : [], names: row ? row.names.map((n) => n.text) : [], addOd: undefined, addName: '', err: '', eff: dateAfter(EFFECT_LEAD_DAYS), reason: '' })
    void store.loadBackfill()
  },
)

function addOd(): void {
  const row = dnRow.value
  if (!row || !de.addOd) return
  const value = +Number(de.addOd).toFixed(1)
  const current = [row.std, ...de.ods.map(Number)].filter((v): v is number => v !== null && Number.isFinite(v))
  const problem = dnOdProblem(value, row.dn, current, dnList.value, tolerance.value)
  if (problem) {
    de.err = problem
    return
  }
  de.ods.push(String(value))
  de.addOd = undefined
  de.err = ''
}

function addName(): void {
  const row = dnRow.value
  const value = de.addName.trim().replace(/\s+/g, '')
  de.addName = ''
  if (!row || !value) return
  if (de.names.includes(value) || dnList.value.some((x) => x.dn !== row.dn && x.names.some((n) => n.text === value))) {
    ElMessage.info(`“${value}”已登记在某个公称口径下`)
    return
  }
  de.names.push(value)
}

function submitDn(): void {
  const row = dnRow.value
  if (dnBlock.value || !row) return
  void done(
    () => (store.dnEdit.open = false),
    { target: '焊管、镀锌管 · 公称口径与外径对照表', content: `${row.dn}：${dnParts.value.join('；')}`, ops: dnOps(row, de) },
    de.reason.trim(),
    de.eff,
  )
}

defineExpose({ ss, sg, de })
</script>

<template>
  <ElDialog v-model="store.sqGroup.open" :title="store.sqGroup.drop ? '解散规格合并组' : store.sqGroup.groupId ? '编辑规格合并组' : '新建规格合并组'" width="640px" data-dialog="sq-group">
    <ElForm label-width="96px">
      <ElFormItem v-if="!store.sqGroup.drop" label="组内规格" required>
        <ElSelect v-model="sg.members" multiple filterable style="width:100%" placeholder="至少选两个规格" data-role="sg-members"><ElOption v-for="s in base" :key="s" :label="s + (sgTaken(s) ? '（已在“' + sgTaken(s) + '”组）' : '')" :value="s" :disabled="!!sgTaken(s)" /></ElSelect>
        <div class="small muted" style="line-height:1.6;margin-top:4px">一个规格只能在一个合并组里。常见的做法是把周长相同、用同一种带钢生产的规格设为一组，如 40*80 和 60*60。</div>
      </ElFormItem>
      <ElFormItem label="厂家端显示"><b v-if="store.sqGroup.drop">{{ sgOld.join('、') }}</b><b v-else-if="sg.members.length >= 2">{{ sgName }}</b><span v-else class="muted">至少选两个规格</span><span class="small muted" style="margin-left:8px">{{ store.sqGroup.drop ? '解散后各自单独一行' : '合为一行；壁厚仍按实际数值' }}</span></ElFormItem>
      <ElFormItem label="适用品名">{{ squareNames }}<span class="small muted" style="margin-left:8px">{{ squareProducts.length === 3 ? '三个品名共用同一套合并组' : '这些品名共用同一套合并组' }}</span></ElFormItem>
      <ElFormItem label="生效日期" required><ElDatePicker v-model="sg.eff" type="date" value-format="YYYY-MM-DD" :disabled-date="beforeDate(effMin)" :clearable="false" style="width:180px" /><span class="small muted" style="margin-left:10px">不早于 {{ effMin }}</span></ElFormItem>
      <ElFormItem label="调整原因" required><ElInput v-model="sg.reason" type="textarea" :rows="2" placeholder="如：两个规格用同一种带钢生产，厂家排产时合并看" /></ElFormItem>
    </ElForm>
    <div class="tip-box orange small">影响：{{ store.sqGroup.drop ? '这一组在厂家端拆成 ' + sgOld.length + ' 行，每行的企业数变少，可单独披露的格子可能减少。' : '所选规格在厂家端合为一行，企业数增加，可单独披露的格子增多。' }}历史数据默认不重算，生效日之前的按原来的行展示，趋势图标注口径变更；合并是嵌套的变更，可以申请重算。企业上传不需要调整。</div>
    <template #footer><span class="small wait-note" data-role="block">{{ sgBlock }}</span><ElButton @click="store.sqGroup.open = false">取消</ElButton><ElButton type="primary" :disabled="!!sgBlock" :loading="working" @click="submitGroup">提交复核</ElButton></template>
  </ElDialog>

  <ElDialog v-model="store.sqSpec.open" title="新增标准规格（方矩管）" width="600px" data-dialog="sq-spec">
    <ElForm label-width="96px">
      <ElFormItem label="边长" required><ElInputNumber v-model="ss.a" :min="10" :max="600" :step="10" controls-position="right" style="width:120px" data-role="ss-a" /><span style="margin:0 8px">*</span><ElInputNumber v-model="ss.b" :min="10" :max="600" :step="10" controls-position="right" style="width:120px" data-role="ss-b" /><span class="small muted" style="margin-left:10px">单位 mm</span></ElFormItem>
      <ElFormItem label="标准规格"><b>{{ ssName }}</b><span class="small muted" style="margin-left:8px">小边在前；{{ ss.a !== ss.b ? Math.max(ss.a ?? 0, ss.b ?? 0) + '*' + Math.min(ss.a ?? 0, ss.b ?? 0) + ' 的写法归到这个规格' : '方管' }}</span><ElTag v-if="ssDup" size="small" type="danger" effect="plain" style="margin-left:8px">所选品名里已有这个规格</ElTag></ElFormItem>
      <ElFormItem label="适用品名" required><ElCheckboxGroup v-model="ss.productIds"><ElCheckbox v-for="p in squareProducts" :key="p.productId" :value="p.productId">{{ p.name }}</ElCheckbox></ElCheckboxGroup></ElFormItem>
      <ElFormItem label="生效日期" required><ElDatePicker v-model="ss.eff" type="date" value-format="YYYY-MM-DD" :disabled-date="beforeDate(effMin)" :clearable="false" style="width:180px" /><span class="small muted" style="margin-left:10px">不早于 {{ effMin }}</span></ElFormItem>
      <ElFormItem label="新增原因" required><ElInput v-model="ss.reason" type="textarea" :rows="2" placeholder="如：待归一队列里有 6 家企业上传了这个规格" /></ElFormItem>
    </ElForm>
    <div class="tip-box orange small">新增后，厂家端多出一行“{{ ssName }}”。生效日及以后，同样写法的数据自动归到这个规格；历史数据不立即回补，复核通过后进入“归一回补批次”，在回补生效日（下一个 {{ nextBackfill }}）按最小回补批量逐个历史格子判定。新规格的企业数少时，它的格子多数会合并披露。</div>
    <template #footer><span class="small wait-note" data-role="block">{{ ssBlock }}</span><ElButton @click="store.sqSpec.open = false">取消</ElButton><ElButton type="primary" :disabled="!!ssBlock" :loading="working" @click="submitSpec">提交复核</ElButton></template>
  </ElDialog>

  <ElDialog v-model="store.dnEdit.open" :title="'编辑公称口径对照 · ' + (store.dnEdit.dn || '请选择公称口径')" width="640px" data-dialog="dn-edit">
    <ElForm label-width="110px">
      <ElFormItem label="公称口径" required><ElSelect :model-value="store.dnEdit.dn" style="width:160px" disabled><ElOption v-for="x in dnList" :key="x.dn" :label="x.dn" :value="x.dn" /></ElSelect></ElFormItem>
      <template v-if="dnRow">
        <ElFormItem label="标准外径"><b class="num">{{ dnRow.std ?? '—' }}</b> mm<span class="small muted" style="margin-left:8px">取自国家标准，不能在这里改</span></ElFormItem>
        <ElFormItem label="企业常报的外径">
          <ElTag v-for="o in de.ods" :key="o" closable effect="plain" style="margin:2px 6px 2px 0" data-role="de-od" @close="de.ods = de.ods.filter((y) => y !== o)">{{ o }}</ElTag>
          <ElInputNumber v-model="de.addOd" :min="5" :max="700" :step="0.5" :precision="1" controls-position="right" size="small" style="width:120px" data-role="de-add-od" /><ElButton size="small" style="margin-left:6px" :disabled="!de.addOd" data-role="de-add-od-btn" @click="addOd">加入</ElButton>
          <div v-if="de.err" class="small" style="color:#d9363e;line-height:1.6;width:100%" data-role="de-err">{{ de.err }}</div>
          <div class="small muted" style="line-height:1.6;width:100%">与这些外径相差 ±{{ tolerance }} mm 以内的写法，都归到 {{ dnRow.dn }}。</div>
        </ElFormItem>
        <ElFormItem label="英制、俗称">
          <ElTag v-for="n in de.names" :key="n" closable type="info" effect="plain" style="margin:2px 6px 2px 0" data-role="de-name" @close="de.names = de.names.filter((y) => y !== n)">{{ n }}</ElTag>
          <ElInput v-model="de.addName" size="small" style="width:120px" placeholder="如 2寸" data-role="de-add-name" @keyup.enter="addName" /><ElButton size="small" style="margin-left:6px" :disabled="!de.addName.trim()" data-role="de-add-name-btn" @click="addName">加入</ElButton>
        </ElFormItem>
        <ElFormItem label="生效日期" required><ElDatePicker v-model="de.eff" type="date" value-format="YYYY-MM-DD" :disabled-date="beforeDate(effMin)" :clearable="false" style="width:180px" /><span class="small muted" style="margin-left:10px">不早于 {{ effMin }}</span></ElFormItem>
        <ElFormItem label="调整原因" required><ElInput v-model="de.reason" type="textarea" :rows="2" /></ElFormItem>
      </template>
    </ElForm>
    <div class="tip-box orange small">适用品名：焊管、镀锌管。生效日及以后按新对照表归一，待归一队列里对得上的写法自动处理；历史数据不立即回补，复核通过后进入“归一回补批次”，在回补生效日（下一个 {{ nextBackfill }}）按最小回补批量逐个历史格子判定，一种写法改归另一个公称口径的，移出和移入两边都要达到。去掉一个外径写法后，这种写法的新数据进入待归一队列。</div>
    <template #footer><span class="small wait-note" data-role="block">{{ dnBlock }}</span><ElButton @click="store.dnEdit.open = false">取消</ElButton><ElButton type="primary" :disabled="!!dnBlock" :loading="working" @click="submitDn">提交复核</ElButton></template>
  </ElDialog>
</template>

<style scoped src="./master-category.css"></style>
