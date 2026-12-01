<script setup lang="ts">
/* “规格归一”页签（MD-20）：试一试、方矩管的标准规格和规格合并组、焊管和镀锌管的公称口径与外径对照、板材的拆法、
 * 待归一的规格写法、归一回补批次。
 * 规则取只读接口；“试一试”让后端按现在生效的规则把一种写法归一一遍。新增标准规格、合并组、对照表的修改走主数据变更流程。
 * 现在没有接口的：待归一的规格写法（队列）；外径匹配容差是平台参数，不在主数据变更流程里，这里只显示现值。 */
import { Plus } from '@element-plus/icons-vue'
import { ElButton, ElIcon, ElInput, ElOption, ElSelect, ElTag, vLoading } from 'element-plus'
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { tryDimensionNorm, type DimensionSpecNorm } from '@/api/sdp-biz-api'
import { isApiError } from '@/request'
import BackfillSection from './BackfillSection.vue'
import { SQUARE, TRY_EXAMPLES, dnExample, dnRows, flipped, sqBase, sqRows, squareGroups, trialView, type TrialView } from './norm'
import { useMasterCategory } from './store'
import { WAITING } from './text'

const store = useMasterCategory()

/* ---- 哪些品名不分段、各按什么归一 ---- */

interface FlatProduct {
  productId: string
  name: string
  /** 第一维度按什么归一 */
  norm: DimensionSpecNorm
}

/** 不分段的品名（模板的各维度都按实际取值披露）：管材、板材 */
const flatProducts = computed<FlatProduct[]>(() => {
  const out: FlatProduct[] = []
  for (const c of store.categories.value) {
    for (const p of c.products) {
      if (p.longTail) continue
      const template = store.dimTemplates.value.find((t) => t.templateCode === p.templateCode)
      const defaults = template?.dims.filter((d) => d.productId === null) ?? []
      if (!template || !defaults.length || !defaults.every((d) => d.discloseMode === 'actual')) continue
      const own = template.dims.find((d) => d.productId === p.productId && d.seq === 1)
      out.push({ productId: p.productId, name: p.name, norm: (own ?? defaults.find((d) => d.seq === 1))?.specNorm ?? 'none' })
    }
  }
  return out
})

const squareProducts = computed(() => flatProducts.value.filter((p) => p.norm === SQUARE))

/* ---- 试一试 ---- */

const tryForm = reactive({ productId: '', text: '' })
const tryResult = ref<TrialView | null>(null)
const tryError = ref('')
let trySeq = 0
let tryTimer: ReturnType<typeof setTimeout> | undefined

const tryExamples = computed(() => TRY_EXAMPLES[flatProducts.value.find((p) => p.productId === tryForm.productId)?.norm ?? 'none'] ?? [])

function pickProduct(): void {
  tryForm.text = tryExamples.value[0] ?? ''
}

/** 品类树出来以后默认选一个按边长归一的品名（原型默认是方矩管），填上第一个例子 */
watch(
  flatProducts,
  (list) => {
    if (tryForm.productId && list.some((p) => p.productId === tryForm.productId)) return
    const square = squareProducts.value[0]
    tryForm.productId = (square ?? list[0])?.productId ?? ''
    pickProduct()
    /* 原型一打开填的是大边在前的那个例子（100*50*2.75），正好演示“小边在前” */
    if (square) tryForm.text = TRY_EXAMPLES.square_tube?.[1] ?? tryForm.text
  },
  { immediate: true },
)

async function runTry(): Promise<void> {
  const mine = ++trySeq
  const spec = tryForm.text.trim()
  if (!tryForm.productId || !spec) {
    tryResult.value = null
    tryError.value = ''
    return
  }
  try {
    const trial = await tryDimensionNorm({ productId: tryForm.productId, spec }, { silent: true })
    if (mine !== trySeq) return
    tryResult.value = trialView(trial)
    tryError.value = ''
  } catch (err) {
    if (mine !== trySeq) return
    tryResult.value = null
    tryError.value = isApiError(err) && err.kind === 'biz' ? err.message : '试算没有取到结果'
  }
}

/* 打字时停一下再算；选品名、点例子马上算 */
watch(
  () => [tryForm.productId, tryForm.text],
  ([productId], [was]) => {
    clearTimeout(tryTimer)
    tryTimer = setTimeout(() => void runTry(), productId === was ? 300 : 0)
  },
)

/* ---- 方矩管 ---- */

/** 各个按边长归一的品名已启用的标准规格 */
const squareSpecs = ref<{ productId: string; name: string; dimId: string; specs: string[] }[]>([])
const squareState = ref<'loading' | 'failed' | 'ok'>('loading')
let squareSeq = 0

async function loadSquare(): Promise<void> {
  const mine = ++squareSeq
  squareState.value = 'loading'
  try {
    const list = await Promise.all(squareProducts.value.map((p) => store.dimProduct(p.productId)))
    if (mine !== squareSeq) return
    squareSpecs.value = list.map((info, i) => {
      const dim = info.dims.find((d) => d.def.seq === 1)
      return { productId: info.productId, name: squareProducts.value[i].name, dimId: dim?.def.dimId ?? '', specs: dim ? dim.values.filter((v) => v.status === 'enabled').map((v) => v.code) : [] }
    })
    squareState.value = 'ok'
  } catch {
    if (mine === squareSeq) squareState.value = 'failed'
  }
}

const squareRows = computed(() => sqRows(sqBase(squareSpecs.value), squareGroups(store.normRules.value), squareSpecs.value))

/* ---- 公称口径与外径对照 ---- */

const dnList = computed(() => dnRows(store.normRules.value?.dnEntries ?? []))

function load(): void {
  void store.loadNorm()
  void loadSquare()
}

watch(squareProducts, () => void loadSquare())
onMounted(() => {
  load()
  void runTry()
})

defineExpose({ squareSpecs, tryForm })
</script>

<template>
  <div data-block="norm">
    <div class="tip-box blue small mb12" style="margin-top:0">管材、板材不分段，厂家看到的是<b>单一规格 × 实际壁厚</b>（板材为实际厚度 × 实际宽度）。各家企业上传的规格写法不一样，平台在入库时把它拆成模板的两个维度，再对到标准规格上（MD-20）。这里维护：方矩管的标准规格和规格合并组、焊管和镀锌管的公称口径与外径对照。变更须提交，由另一人复核，到生效日期生效。<span class="ex-tag">清单和对照值为示例，首批内容由品类业务人员给出</span></div>

    <div class="card-title" style="margin:4px 0 8px"><span>试一试<small>输入企业上传的规格写法，看平台怎么拆、怎么归一</small></span></div>
    <div class="row" style="gap:8px;flex-wrap:wrap" data-role="try">
      <ElSelect v-model="tryForm.productId" size="small" style="width:150px" data-role="try-product" @change="pickProduct"><ElOption v-for="p in flatProducts" :key="p.productId" :label="p.name" :value="p.productId" /></ElSelect>
      <ElInput v-model="tryForm.text" size="small" style="width:220px" placeholder="如 100*50*2.75" clearable data-role="try-text" />
      <span class="small muted">例：</span><ElButton v-for="e in tryExamples" :key="e" size="small" @click="tryForm.text = e">{{ e }}</ElButton>
    </div>
    <div v-if="tryError" class="norm-res bad" data-role="try-result">{{ tryError }}</div>
    <div v-else-if="tryResult" class="norm-res" :class="{ bad: !!tryResult.fail, warn: tryResult.warn }" data-role="try-result">
      <template v-if="!tryResult.fail">
        <div class="row" style="gap:18px;flex-wrap:wrap"><span><span class="muted small">{{ tryResult.d1Name }}</span> <b class="norm-big">{{ tryResult.d1 }}</b></span><span v-if="tryResult.d2Name"><span class="muted small">{{ tryResult.d2Name }}</span> <b class="norm-big">{{ tryResult.d2 }}</b></span><span v-if="tryResult.extra" class="small muted">长度：{{ tryResult.extra }}（不参与统计维度）</span><ElTag size="small" :type="tryResult.warn ? 'warning' : 'success'" effect="plain">{{ tryResult.warn ? '已入库，有一项不在清单内' : '自动归一' }}</ElTag></div>
      </template>
      <div v-else><ElTag size="small" type="danger" effect="plain">没有自动归一</ElTag> {{ tryResult.fail }}</div>
      <ol v-if="tryResult.steps.length" class="norm-steps"><li v-for="(s, i) in tryResult.steps" :key="i">{{ s }}</li></ol>
    </div>

    <div class="card-title" style="margin:20px 0 8px"><span>方矩管：边长归一与规格合并组<small>适用品名：{{ squareProducts.map((p) => p.name).join('、') }}</small></span><span v-if="store.canEdit.value" class="right"><ElButton size="small" :disabled="squareState !== 'ok'" @click="store.sqSpec.open = true"><ElIcon><Plus /></ElIcon>新增标准规格</ElButton><ElButton size="small" type="primary" plain :disabled="squareState !== 'ok' || store.normState.value !== 'ok'" @click="Object.assign(store.sqGroup, { open: true, groupId: '', drop: false, seed: '' })"><ElIcon><Plus /></ElIcon>新建合并组</ElButton></span></div>
    <ul class="small" style="margin:0 0 8px 18px;line-height:1.8;color:#4a5568">
      <li>规格写法是“边长*边长*壁厚”。<b>50*100*2.75</b> 拆成规格 <b>50*100</b>、壁厚 <b>2.75</b>。</li>
      <li><b>100*50*2.75</b> 与 <b>50*100*2.75</b> 是同一个物料：边长统一写成小边在前，两种写法归到同一个规格。</li>
      <li>几个规格可以设成一个<b>规格合并组</b>，如 40*80 和 60*60 设为“40*80/60*60”：厂家端合为一行，壁厚仍按实际数值（40*80*2.75 和 60*60*2.75 都计入“40*80/60*60 × 2.75”）。</li>
    </ul>
    <table v-loading="squareState === 'loading' || store.normState.value === 'loading'" class="plain-table" data-table="sq">
      <thead><tr><th style="width:170px">厂家端显示为</th><th>包含的规格（含两种边长写法）</th><th style="width:100px">类型</th><th>在哪些品名里有</th><th v-if="store.canEdit.value" style="width:150px">操作</th></tr></thead>
      <tbody>
        <template v-if="squareState === 'ok' && store.normState.value === 'ok'">
          <tr v-for="r in squareRows" :key="r.name">
            <td><b>{{ r.name }}</b></td>
            <td><span v-for="m in r.members" :key="m" style="margin-right:12px">{{ m }}<span v-if="flipped(m)" class="muted small">（= {{ flipped(m) }}）</span></span></td>
            <td><ElTag size="small" effect="plain" :type="r.groupId ? 'warning' : 'info'">{{ r.groupId ? '合并组' : '单独规格' }}</ElTag></td>
            <td class="small">{{ r.products.join('、') }}</td>
            <td v-if="store.canEdit.value"><template v-if="r.groupId"><ElButton link type="primary" @click="Object.assign(store.sqGroup, { open: true, groupId: r.groupId, drop: false, seed: '' })">编辑成员</ElButton><ElButton link type="danger" @click="Object.assign(store.sqGroup, { open: true, groupId: r.groupId, drop: true, seed: '' })">解散</ElButton></template><ElButton v-else link type="primary" @click="Object.assign(store.sqGroup, { open: true, groupId: '', drop: false, seed: r.name })">与其他规格合并</ElButton></td>
          </tr>
          <tr v-if="!squareRows.length"><td :colspan="store.canEdit.value ? 5 : 4" class="muted" style="text-align:center">还没有按边长归一的标准规格</td></tr>
        </template>
        <tr v-else-if="squareState === 'failed' || store.normState.value === 'failed'"><td :colspan="store.canEdit.value ? 5 : 4" class="muted" style="text-align:center" data-role="sq-failed">加载失败　<ElButton link type="primary" @click="load">重试</ElButton></td></tr>
      </tbody>
    </table>

    <div class="card-title" style="margin:20px 0 8px"><span>焊管、镀锌管：公称口径（内径）与外径对照<small>标准是公称口径；企业报外径、英制或俗称的，按这张表归到公称口径</small></span><span class="right small" data-role="tolerance">外径匹配容差 <b>±{{ store.normRules.value ? store.normRules.value.toleranceMm : '—' }} mm</b><span class="ex-tag" style="margin:0 8px 0 6px">示例参数</span><ElButton v-if="store.canEdit.value" size="small" disabled :title="WAITING.tolerance">调整容差</ElButton></span></div>
    <table v-loading="store.normState.value === 'loading'" class="plain-table" data-table="dn">
      <thead><tr><th style="width:130px">公称口径（内径）</th><th style="width:120px" class="r">标准外径（mm）</th><th>企业常报的外径写法（mm）</th><th>英制、俗称</th><th style="width:150px">归一示例</th><th v-if="store.canEdit.value" style="width:70px">操作</th></tr></thead>
      <tbody>
        <template v-if="store.normState.value === 'ok'">
          <tr v-for="x in dnList" :key="x.dn">
            <td><b>{{ x.dn }}</b></td><td class="r num">{{ x.std ?? '—' }}</td>
            <td><ElTag v-for="o in x.ods" :key="o.mapId" size="small" effect="plain" style="margin:1px 4px 1px 0">{{ o.text }}</ElTag><span v-if="!x.ods.length" class="muted small">—</span></td>
            <td><ElTag v-for="n in x.names" :key="n.mapId" size="small" type="info" effect="plain" style="margin:1px 4px 1px 0">{{ n.text }}</ElTag></td>
            <td class="small muted">{{ dnExample(x) }}</td>
            <td v-if="store.canEdit.value"><ElButton link type="primary" @click="Object.assign(store.dnEdit, { open: true, dn: x.dn })">编辑</ElButton></td>
          </tr>
          <tr v-if="!dnList.length"><td :colspan="store.canEdit.value ? 6 : 5" class="muted" style="text-align:center">对照表里还没有公称口径</td></tr>
        </template>
        <tr v-else-if="store.normState.value === 'failed'"><td :colspan="store.canEdit.value ? 6 : 5" class="muted" style="text-align:center" data-role="dn-failed">加载失败　<ElButton link type="primary" @click="load">重试</ElButton></td></tr>
      </tbody>
    </table>
    <div class="small muted mt8">匹配顺序：写了 DN 的直接对照；写英制、俗称的查这张表；只写数值的，先看是不是表里的外径（容差内），再看是不是公称口径的数值。一个数值两边都对得上时（如 20：可能是 DN20，也可能是 DN15 的外径）不自动归一，进入下面的待归一队列。企业可以在“上传设置”里声明本企业的焊管、镀锌管规格报的是公称口径还是外径，声明之后上传的数据按声明处理。无缝管按外径，不用这张表。</div>
    <div v-if="store.canEdit.value" class="small wait-note mt8" data-role="wait-note">{{ WAITING.tolerance }}</div>

    <div class="card-title" style="margin:20px 0 8px"><span>板材：厚度*宽度*长度<small>适用：热轧板卷、中厚板、冷轧及涂镀各品名</small></span></div>
    <ul class="small" style="margin:0 0 4px 18px;line-height:1.8;color:#4a5568">
      <li><b>2.0*1250*C</b> 拆成厚度 <b>2.0</b>、宽度 <b>1250</b>；最后一段是长度，<b>C</b> 表示卷（不定尺），写数字的是定尺长度（如 20*2200*8000）。长度不参与统计维度。</li>
      <li>厚度、宽度各自与“标准取值表”精确匹配，不做就近归并；表外的数值归“其他厚度”“其他宽度”，并进入候选取值清单。没有写宽度的归“未填宽度”。</li>
      <li>厂家端按<b>实际厚度 × 实际宽度</b>展示，不分厚度段、宽度段。</li>
    </ul>

    <div class="card-title" style="margin:20px 0 8px"><span>待归一的规格写法<small>没有自动对上的写法，示例。处理并生效后，生效日及以后的同样写法自动归一；历史数据不立即回补，进入下面的归一回补批次</small></span></div>
    <table class="plain-table" data-table="norm-queue">
      <thead><tr><th style="width:110px">品名</th><th style="width:130px">企业上传的写法</th><th style="width:90px" class="r">涉及企业</th><th>现在的处理结果</th><th style="width:300px">操作</th></tr></thead>
      <tbody><tr><td colspan="5" class="small wait-note" style="text-align:center;line-height:1.7;padding:14px 12px" data-role="waiting-queue-norm">{{ WAITING.normQueue }}</td></tr></tbody>
    </table>

    <BackfillSection />
  </div>
</template>

<style scoped src="./master-category.css"></style>
