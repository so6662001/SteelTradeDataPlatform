<script setup lang="ts">
/* 试算预览与保存：三步——试算预览、选生效时间、生成新版本。保存前必须试算（DN-24），所以这个窗口一打开就调试算接口。
 *
 * 试算有两项，各自可能“现在算不了”（available 是 false）：近几日已上传的数据里有多少不再上传；此规则下有多少天没有可报送的数据。
 * 算不了时写明算不了和原因，不显示数、不显示 0；算得出来才画指标和明细表。后端现在两项都算不了（已上传数据的来源还没有接上）。
 * 企业已标记无库存经营时后端让第二项不显示（hidden），这里整块不画。
 *
 * 原型的“上传样例文件试算”是在浏览器里拿示例数算的，这里没有做（等格式和算法定下来），入口写出来但点不了。 */
import { ElButton, ElDatePicker, ElDialog, ElForm, ElFormItem, ElInput, ElRadio, ElRadioGroup, ElResult, ElStep, ElSteps, vLoading } from 'element-plus'
import { computed, reactive, ref, watch } from 'vue'
import {
  saveDownstreamUploadRuleDraft,
  trialDownstreamUploadRuleDraft,
  type UploadRuleDataType,
  type UploadRuleSaveRequest,
  type UploadRuleSaveTiming,
  type UploadRuleTrial,
  type UploadRuleVersion,
} from '@/api/sdp-downstream-api'
import { fmt } from '@/utils/format'
import PageLink from './PageLink.vue'
import { COVER_ALERT_PCT, EFFECTIVE_MAX_DAYS, NOTE_MAX, NO_DATA_UNAVAILABLE, TRIAL_UNAVAILABLE, TYPE_NAME, WAITING, conditionLine, dayAfter, impactTotals, timeText, toOffsetTime, versionName, type DimMap } from './text'

const props = defineProps<{
  modelValue: boolean
  dataType: UploadRuleDataType
  /** 现在执行的版本；从来没有保存过规则时没有 */
  effective: UploadRuleVersion | null
  dims: DimMap
  /** 日汇总模式的来源系统的编码 */
  dailySources: string[]
}>()

const emit = defineEmits<{
  'update:modelValue': [open: boolean]
  /** 存成了新版本。pct：试算算出来的上传量减少的百分比，算不了是 null */
  saved: [version: UploadRuleVersion, pct: number | null]
}>()

const open = computed({ get: () => props.modelValue, set: (v: boolean) => emit('update:modelValue', v) })

const step = ref(0)
const trial = ref<UploadRuleTrial | null>(null)
const trialState = ref<'loading' | 'ok' | 'failed'>('loading')
const saving = ref(false)
const created = ref<UploadRuleVersion | null>(null)
const eff = reactive({ mode: 'NEXT_DAY' as UploadRuleSaveTiming, at: '', note: '' })
let seq = 0

async function runTrial(): Promise<void> {
  const mine = ++seq
  trialState.value = 'loading'
  try {
    const got = await trialDownstreamUploadRuleDraft({ dataType: props.dataType })
    if (mine !== seq) return
    trial.value = got
    trialState.value = 'ok'
  } catch {
    if (mine !== seq) return
    trial.value = null
    trialState.value = 'failed'
  }
}

watch(
  () => props.modelValue,
  (now) => {
    if (!now) return
    step.value = 0
    created.value = null
    saving.value = false
    eff.mode = 'NEXT_DAY'
    eff.at = `${dayAfter(2)} 00:00`
    eff.note = ''
    void runTrial()
  },
)

const sales = computed(() => props.dataType === 'SALES')
const typeName = computed(() => TYPE_NAME[props.dataType])
const impact = computed(() => trial.value?.impact ?? null)
const totals = computed(() => impactTotals(impact.value))
const steel = computed(() => (totals.value ? (impact.value?.steel ?? []) : []))
const nonSteel = computed(() => (totals.value ? (impact.value?.nonSteel ?? []) : []))
const noData = computed(() => trial.value?.noData ?? null)
const red = (n: number): string => (n ? '#e5484d' : '')
const redOrGrey = (n: number): string => (n ? '#e5484d' : '#8a94a3')

/** 这次新增的条件里，有没有销售按日汇总上传时只在 ERP 端执行的 */
const erpOnlyAdded = computed(() => sales.value && props.dailySources.length > 0 && (trial.value?.added ?? []).some((c) => props.dims[c.dim]?.erpOnlyInDailySummary))
const noDataTone = computed(() => {
  const n = noData.value
  if (!n || !n.available) return ''
  return n.bothDays ? 'orange' : n.salesDays || n.inventoryDays ? 'blue' : 'green'
})

const tomorrow = computed(() => `${dayAfter(1)} 00:00`)
const atOutOfRange = (d: Date): boolean => d.getTime() < Date.now() - 86_400_000 || d.getTime() > Date.now() + EFFECTIVE_MAX_DAYS * 86_400_000

async function save(): Promise<void> {
  const body: UploadRuleSaveRequest = { dataType: props.dataType, timing: eff.mode }
  if (eff.mode === 'AT') body.effectiveAt = toOffsetTime(eff.at)
  if (eff.note.trim()) body.note = eff.note.trim()
  saving.value = true
  try {
    const version = await saveDownstreamUploadRuleDraft(body)
    created.value = version
    step.value = 2
    emit('saved', version, totals.value?.pct ?? null)
  } catch {
    /* 出错的提示由请求层统一给（3964 要重新试算、3965 有待生效的版本、3967 生效时间不对、3968 规则没有修改），窗口留着 */
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <ElDialog v-model="open" title="试算预览与保存" width="780px" :close-on-click-modal="false">
    <ElSteps :active="step" finish-status="success" simple style="margin-bottom:14px">
      <ElStep title="试算预览" /><ElStep title="生效时间" /><ElStep title="生成新版本" />
    </ElSteps>

    <template v-if="step === 0">
      <div v-if="trialState === 'loading'" v-loading="true" class="empty-block" data-role="trial-loading">正在试算…</div>
      <div v-else-if="trialState === 'failed' || !trial" class="empty-block" data-role="trial-failed">试算没有成功。<ElButton link type="primary" @click="runTrial">重新试算</ElButton></div>
      <template v-else>
        <div class="tip-box small mb12" data-role="changes">
          <b>本次修改（{{ typeName }}规则）</b>
          <div v-for="c in trial.added" :key="'a' + c.text">＋ 新增条件：{{ conditionLine(c, dims) }}</div>
          <div v-for="c in trial.removed" :key="'r' + c.text">－ 移除条件：{{ conditionLine(c, dims) }}</div>
        </div>

        <div v-if="!totals" class="tip-box orange small" data-role="impact-unavailable"><b>近 {{ trial.impact.lookbackDays }} 日已上传{{ sales ? '数据' : '的库存快照' }}里有多少不再上传：</b>{{ TRIAL_UNAVAILABLE }}</div>
        <template v-else>
          <div class="grid" :class="steel.length ? 'c3' : 'c2'" style="margin-bottom:12px" data-role="impact-stats">
            <div class="stat"><div class="label">将不再上传的条数</div><div class="big-num num" :style="{ color: red(steel.length ? totals.droppedRows : totals.nonSteelDroppedRows) }">{{ fmt(steel.length ? totals.droppedRows : totals.nonSteelDroppedRows) }}<small>条</small></div></div>
            <div v-if="steel.length" class="stat"><div class="label">{{ sales ? '将不再上传的吨位' : '将不再上传的日均库存' }}</div><div class="big-num num" :style="{ color: red(totals.droppedTons) }">{{ fmt(totals.droppedTons) }}<small>吨</small></div></div>
            <div class="stat"><div class="label">占近 {{ trial.impact.lookbackDays }} 日已上传</div><div class="big-num num">{{ totals.pct === null ? '—' : totals.pct }}<small>%</small></div></div>
          </div>
          <p style="margin:0 0 10px;font-size:14px" data-role="impact-text">按新规则，近 {{ trial.impact.lookbackDays }} 日（{{ trial.impact.from }} 至 {{ trial.impact.to }}）已上传{{ sales ? '数据' : '的库存快照' }}中：<template v-if="steel.length"><span class="unit-pill">钢材 · 吨</span> 将有 <b style="color:#e5484d">{{ fmt(totals.droppedRows) }}</b> 条、<b style="color:#e5484d">{{ fmt(totals.droppedTons) }}</b> 吨不再上传<template v-if="nonSteel.length">；</template><template v-else>。</template></template><template v-if="nonSteel.length"><span class="unit-pill ns">非钢材 · 数量</span> 将有 <b style="color:#e5484d">{{ fmt(totals.nonSteelDroppedRows) }}</b> 条<template v-for="n in nonSteel" :key="n.productName">、<b style="color:#e5484d">{{ fmt(n.droppedQuantity) }}</b> {{ n.unit }}</template>不再上传。</template><template v-if="steel.length && nonSteel.length">两者分列，不合并。</template></p>
          <table v-if="steel.length" class="plain-table" data-role="steel-table">
            <thead><tr><th>大类</th><th>品名</th><th class="r">近 {{ trial.impact.lookbackDays }} 日已上传（条）</th><th class="r">{{ sales ? `近 ${trial.impact.lookbackDays} 日已上传（吨）` : '日均库存（吨）' }}</th><th class="r">不再上传（条）</th><th class="r">不再上传（吨）</th></tr></thead>
            <tbody>
              <tr v-for="p in steel" :key="p.productName"><td>{{ p.categoryName }}</td><td>{{ p.productName }}</td><td class="r num">{{ fmt(p.uploadedRows) }}</td><td class="r num">{{ fmt(p.uploadedTons) }}</td><td class="r num" :style="{ color: redOrGrey(p.droppedRows) }">{{ fmt(p.droppedRows) }}</td><td class="r num" :style="{ color: redOrGrey(p.droppedTons) }">{{ fmt(p.droppedTons) }}</td></tr>
              <tr class="total"><td colspan="2">钢材合计</td><td class="r num">{{ fmt(totals.uploadedRows) }}</td><td class="r num">{{ fmt(totals.uploadedTons) }}</td><td class="r num">{{ fmt(totals.droppedRows) }}</td><td class="r num">{{ fmt(totals.droppedTons) }}</td></tr>
            </tbody>
          </table>
          <table v-if="nonSteel.length" class="plain-table mt8" data-role="non-steel-table">
            <thead><tr><th>非钢材（按数量）</th><th>品名</th><th>单位</th><th class="r">近 {{ trial.impact.lookbackDays }} 日已上传（条）</th><th class="r">{{ sales ? `近 ${trial.impact.lookbackDays} 日已上传（数量）` : '日均库存（数量）' }}</th><th class="r">不再上传（条）</th><th class="r">不再上传（数量）</th></tr></thead>
            <tbody><tr v-for="n in nonSteel" :key="n.productName + n.unit"><td>{{ n.categoryName }}</td><td>{{ n.productName }}</td><td><span class="unit-pill ns">{{ n.unit }}</span></td><td class="r num">{{ fmt(n.uploadedRows) }}</td><td class="r num">{{ fmt(n.uploadedQuantity) }}</td><td class="r num" :style="{ color: redOrGrey(n.droppedRows) }">{{ fmt(n.droppedRows) }}</td><td class="r num" :style="{ color: redOrGrey(n.droppedQuantity) }">{{ fmt(n.droppedQuantity) }}</td></tr></tbody>
          </table>
          <div class="small muted mt8">非钢材不与吨位合计，不同数量单位之间也不合计。针对某一类品类统计维度的条件（如壁厚范围、厚度范围）只影响对应模板的品名。</div>
        </template>

        <!-- DN-119：此规则下有多少天没有可报送的数据。企业已标记无库存经营时不显示 -->
        <template v-if="noData && !noData.hidden">
          <div v-if="!noData.available" class="tip-box small mt12" style="line-height:1.9" data-role="no-data-unavailable">
            <b>对报送达标的影响：此规则下有多少天没有可报送的数据</b>　<span class="muted">只有本企业可见</span><br>{{ NO_DATA_UNAVAILABLE }}
          </div>
          <div v-else class="tip-box small mt12" :class="noDataTone" style="line-height:1.9" data-role="no-data">
            <b>对报送达标的影响：此规则下有多少天没有可报送的数据</b><span class="ex-tag" style="margin-left:6px">估算</span>　<span class="muted">只有本企业可见</span><br>
            按新规则估算，近 {{ noData.windowDays }} 日（{{ noData.from }} 至 {{ noData.to }}）中：没有可报送的销售数据 <b class="num" :style="{ color: noData.salesDays ? '#b25e00' : '' }">{{ noData.salesDays }}</b> 天；没有可报送的库存快照 <b class="num" :style="{ color: noData.inventoryDays ? '#b25e00' : '' }">{{ noData.inventoryDays }}</b> 天；<b>两者都没有的有 <span class="num" :style="{ color: noData.bothDays ? '#e5484d' : '#18a058' }">{{ noData.bothDays }}</span> 天<template v-if="noData.bothDays">，其中约 <span class="num" style="color:#e5484d">{{ noData.bothDueDays }}</span> 天是应报送日、将计为缺报</template></b>。<span class="muted">这 {{ noData.windowDays }} 日里有 {{ noData.dueDays }} 个应报送日。</span>
            <template v-if="noData.bothDays"><br><b style="color:#b83a3e">可能影响报送达标。</b>当日有实际数据才算报送，被上传条件全部过滤掉的日子计为缺报，不能用申报代替。与你有带动关系的厂家只看到达标或未达标，看不到原因，也看不到你设了什么条件。</template>
            <template v-else-if="noData.salesDays || noData.inventoryDays"><br>另一类数据每天仍有可报送的内容，这些日子仍算报送（库存快照或销售数据任一即可）。</template>
            <template v-else><br>每天都有可报送的数据，本次修改不影响报送达标。</template>
          </div>
        </template>
        <div v-if="trial.removed.length" class="tip-box blue small mt12" data-role="removed-tip">移除条件会放宽上传范围：原先被过滤的数据平台没有留存，无法试算将新增多少，生效后可在每日汇总中查看实际变化。</div>
        <div v-if="erpOnlyAdded" class="tip-box orange small mt12" data-role="erp-only-tip">本次新增的条件中有“仅 ERP 端执行”的条件（日汇总模式的 {{ dailySources.join('、') }}）。试算按平台已入库数据估算，实际效果取决于 ERP 端是否在汇总前执行。</div>
        <div class="small muted mt8">试算只读取本企业已上传的数据，不改变任何数据。也可以 <span data-role="file-trial" :title="WAITING.fileTrial" style="cursor:not-allowed">上传样例文件试算</span>。</div>
      </template>
    </template>

    <template v-else-if="step === 1">
      <ElForm label-width="96px">
        <ElFormItem label="生效时间">
          <ElRadioGroup v-model="eff.mode" style="display:flex;flex-direction:column;align-items:flex-start">
            <ElRadio value="NEXT_DAY">次日 00:00 生效（{{ tomorrow }}，推荐）</ElRadio>
            <ElRadio value="NOW">立即生效</ElRadio>
            <ElRadio value="AT">指定时间　<ElDatePicker v-model="eff.at" type="datetime" value-format="YYYY-MM-DD HH:mm" format="YYYY-MM-DD HH:mm" :disabled="eff.mode !== 'AT'" :disabled-date="atOutOfRange" :clearable="false" size="small" style="width:190px" /></ElRadio>
          </ElRadioGroup>
        </ElFormItem>
        <ElFormItem label="变更说明"><ElInput v-model="eff.note" type="textarea" :rows="2" :maxlength="NOTE_MAX" show-word-limit placeholder="选填。增减了哪些条件由平台自动记进变更摘要，这里写原因" /></ElFormItem>
      </ElForm>
      <div class="tip-box blue small">
        生效后 ERP 下次调用规则拉取接口即可获得新版本，平台入口同时按新版本过滤。<b>规则变更只影响生效后上传的数据</b>，已上传的历史数据保持不变；是否清理历史数据由企业单独操作。变更写入审计日志并通知企业管理员。
      </div>
      <div v-if="totals && totals.pct !== null && totals.pct >= COVER_ALERT_PCT" class="tip-box orange small mt8" data-role="cover-tip">本次变更将使上传量减少约 {{ totals.pct }}%，覆盖范围明显变化。保存后请同步更新名录中的“数据覆盖声明”，让厂家知情。<PageLink page="visibility">名称可见性设置 ›</PageLink></div>
    </template>

    <template v-else-if="created">
      <ElResult icon="success" :title="`已生成新版本 ${versionName(created)}`" :sub-title="created.status === 'ACTIVE' ? '新版本已立即生效' : `新版本将于 ${timeText(created.effectiveAt)} 生效，在此之前${effective ? `仍按 ${versionName(effective)} 执行` : '仍是全量上传'}`">
        <template #extra><ElButton type="primary" @click="open = false">完成</ElButton></template>
      </ElResult>
    </template>

    <template v-if="step < 2" #footer>
      <ElButton @click="open = false">取消</ElButton>
      <ElButton v-if="step === 1" @click="step = 0">上一步</ElButton>
      <ElButton v-if="step === 0" type="primary" :disabled="trialState !== 'ok'" @click="step = 1">下一步：选择生效时间</ElButton>
      <ElButton v-if="step === 1" type="primary" :loading="saving" @click="save">确认并生成新版本</ElButton>
    </template>
  </ElDialog>
</template>
