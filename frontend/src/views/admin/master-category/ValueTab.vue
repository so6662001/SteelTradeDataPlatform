<script setup lang="ts">
/* “标准取值表”页签（MD-27）：管材、板材等按标准取值表取值的维度各一张表，下面是候选取值清单。
 * 取值、候选、等价写法都来自各品名的统计维度（只读接口）；修改走主数据编辑器（“标准取值表”一种）和变更流程。
 * 取值表的版本、候选取值的企业数、占比、建议、纳入门槛接口里没有，写“—”。第一次点开这个页签才取数。 */
import { Plus } from '@element-plus/icons-vue'
import { ElButton, ElDialog, ElForm, ElFormItem, ElIcon, ElMessage, ElMessageBox, ElOption, ElSelect, ElTag, vLoading } from 'element-plus'
import { computed, onMounted, reactive, ref } from 'vue'
import { submitDirect } from './flow'
import { useMasterCategory } from './store'
import { EFFECT_LEAD_DAYS, NO_DATA, WAITING, dateAfter } from './text'
import { valTableRows, type ValTableRow } from './values'

const store = useMasterCategory()

const state = ref<'loading' | 'failed' | 'ok'>('loading')
const all = ref<ValTableRow[]>([])
let seq = 0

/** 模板里有按标准取值表取值的维度的品名，按品类树的顺序 */
const products = computed(() =>
  store.categories.value.flatMap((c) =>
    c.products.filter((p) => !p.longTail && store.dimTemplates.value.find((t) => t.templateCode === p.templateCode)?.dims.some((d) => d.valueSource === 'value_table' && (d.productId === null || d.productId === p.productId))),
  ),
)

async function load(): Promise<void> {
  const mine = ++seq
  state.value = 'loading'
  try {
    const list = await Promise.all(products.value.map((p) => store.dimProduct(p.productId)))
    if (mine !== seq) return
    all.value = list.flatMap(valTableRows)
    state.value = 'ok'
  } catch {
    if (mine === seq) state.value = 'failed'
  }
}

onMounted(() => void load())

const hasValues = (r: ValTableRow): boolean => r.groups.some((g) => g.vals.length > 0)
const tables = computed(() => all.value.filter(hasValues))
/** 还没有建取值表的品名和维度 */
const fresh = computed(() => all.value.filter((r) => !hasValues(r)))
const candidates = computed(() => all.value.flatMap((r) => r.candidates.map((c) => ({ ...c, row: r }))))

const templateName = (productId: string): string => store.findProduct(productId)?.product.templateName ?? ''

/* ---- 为其他品名新建取值表 ---- */

const fresher = reactive({ open: false, productId: '', dimId: '' })
const freshProducts = computed(() => [...new Map(fresh.value.map((r) => [r.productId, r])).values()])
const freshDims = computed(() => fresh.value.filter((r) => r.productId === fresher.productId))

function openFresh(): void {
  Object.assign(fresher, { open: true, productId: '', dimId: '' })
}

function startFresh(): void {
  fresher.open = false
  store.openEditor({ kind: 'val', productId: fresher.productId, dimId: fresher.dimId })
}

/* ---- 候选取值 ---- */

const busy = ref('')

async function ignore(c: (typeof candidates.value)[number]): Promise<void> {
  let reason: string
  try {
    const answer = await ElMessageBox.prompt(`忽略以后 ${c.code} 继续归入“其他取值”，不再出现在候选取值清单里。提交后须由另一人复核，生效日期 ${dateAfter(EFFECT_LEAD_DAYS)}。`, `忽略候选取值 · ${c.row.productName} ${c.row.dimName} ${c.code}`, {
      confirmButtonText: '提交复核',
      cancelButtonText: '取消',
      inputPlaceholder: '原因（必填）',
      inputValidator: (v) => !!v?.trim() || '请填写原因',
    })
    reason = (answer.value ?? '').trim()
  } catch {
    return
  }
  busy.value = c.valueId
  try {
    const categoryCode = store.findProduct(c.row.productId)?.category.categoryCode
    const done = await submitDirect(
      { ...(categoryCode ? { categoryCode } : {}), target: `候选取值 · ${c.row.productName} ${c.row.dimName}`, content: `忽略候选取值 ${c.code}`, ops: [{ kind: 'candidate_drop', body: { valueId: c.valueId } }] },
      { reason, effectiveDate: dateAfter(EFFECT_LEAD_DAYS) },
    )
    ElMessage.success(`已提交复核（${done.changeNo}），须由另一人复核后生效`)
    void store.loadChanges()
  } catch {
    /* 请求层已经提示过 */
  } finally {
    busy.value = ''
  }
}
</script>

<template>
  <div data-block="val">
    <div class="tip-box blue small mb12">上游要按<b>具体数值</b>查看（如壁厚 3.25、厚度 5.75），靠的是这张表：平台为品名的每个开放维度列出行业通行的取值，上传的数值修约后与它精确匹配，匹配不上的归“其他壁厚”“其他厚度”“其他宽度”。管材、板材不分段：这张表里的每个取值在厂家端就是一列（或一行）；某个取值的样本不足时合并披露，门槛不放宽。</div>
    <div v-if="state === 'failed'" class="empty-block" data-role="val-failed">加载失败　<ElButton link type="primary" @click="load()">重试</ElButton></div>
    <div v-else-if="state === 'loading'" v-loading="true" class="empty-block">&nbsp;</div>
    <template v-else>
      <table class="plain-table" data-table="val">
        <thead><tr><th style="width:110px">品名</th><th style="width:70px">维度</th><th>取值</th><th style="width:150px">版本</th><th style="width:150px">对上游</th><th v-if="store.canEdit.value" style="width:90px">操作</th></tr></thead>
        <tbody>
          <tr v-for="v in tables" :key="v.productId + v.dimId">
            <td><b>{{ v.productName }}</b></td><td>{{ v.dimName }}<div v-if="v.unit" class="small muted">{{ v.unit }}</div></td>
            <td><div v-for="g in v.groups" :key="g.seg" style="line-height:1.9"><span v-if="g.seg" class="small muted" style="display:inline-block;min-width:104px">{{ g.seg }}</span><ElTag v-for="x in g.vals" :key="x.code" size="small" effect="plain" :type="x.on ? 'primary' : 'info'" style="margin:1px 4px 1px 0">{{ x.code }}<template v-if="!x.on">（停用）</template></ElTag><span v-if="!g.vals.length" class="small muted">暂无取值</span></div></td>
            <td class="small"><span class="code muted" :title="WAITING.valueVersion">{{ NO_DATA }}</span><div class="muted">共 {{ v.count }} 个取值</div></td>
            <td class="small"><span v-if="v.flat"><span class="dot ok"></span>不分段，按实际取值展示</span><span v-else-if="v.opened"><span class="dot ok"></span>已开放到实际取值</span><span v-else class="muted"><span class="dot"></span>取值表已建，尚未开放</span></td>
            <td v-if="store.canEdit.value"><ElButton link type="primary" @click="store.openEditor({ kind: 'val', productId: v.productId, dimId: v.dimId })">编辑取值表</ElButton></td>
          </tr>
          <tr v-if="!tables.length"><td :colspan="store.canEdit.value ? 6 : 5" class="muted" style="text-align:center">还没有标准取值表</td></tr>
        </tbody>
      </table>
      <div class="row mt12"><ElButton v-if="store.canEdit.value && fresh.length" size="small" @click="openFresh"><ElIcon><Plus /></ElIcon>为其他品名新建取值表</ElButton><span class="small muted">管材、板材的品名都已建表：管材一张（壁厚），板材两张（厚度、宽度）。新增品名时随品名一起建表。</span></div>
      <div class="small muted mt8" data-role="wait-note">{{ WAITING.valueVersion }}</div>

      <div class="card-title" style="margin:18px 0 8px" data-role="cands-title"><span>候选取值清单<small>上传数据中出现、取值表里没有的数值；只在运营后台可见（MD-27）。</small></span></div>
      <table class="plain-table" data-table="cands">
        <thead><tr><th style="width:110px">品名</th><th style="width:70px">维度</th><th style="width:90px" class="r">数值{{ '（mm）' }}</th><th style="width:120px" class="r">上传过它的企业</th><th style="width:130px" class="r">占该维度量的比例</th><th>建议</th><th v-if="store.canEdit.value" style="width:250px">操作</th></tr></thead>
        <tbody>
          <tr v-for="c in candidates" :key="c.valueId">
            <td>{{ c.row.productName }}</td><td>{{ c.row.dimName }}</td><td class="r num"><b>{{ c.code }}</b></td>
            <td class="r"><span class="muted" :title="WAITING.candidateTips">{{ NO_DATA }}</span></td>
            <td class="r num"><span class="muted" :title="WAITING.candidateTips">{{ NO_DATA }}</span></td>
            <td class="small"><span class="muted" :title="WAITING.candidateTips">{{ NO_DATA }}</span></td>
            <td v-if="store.canEdit.value">
              <!-- 原型里这个按钮外面有一层（放提示用），后面两个按钮的间距是跟着这一层算的；照样包一层，三个按钮才排得成一行 -->
              <span><ElButton link type="primary" @click="store.openEditor({ kind: 'val', productId: c.row.productId, dimId: c.row.dimId, add: c.code })">纳入取值表</ElButton></span>
              <ElButton link type="primary" @click="store.openEditor({ kind: 'val', productId: c.row.productId, dimId: c.row.dimId, aliasOf: c.code })">登记为等价写法</ElButton>
              <ElButton link :loading="busy === c.valueId" @click="ignore(c)">忽略</ElButton>
            </td>
          </tr>
          <tr v-if="!candidates.length"><td :colspan="store.canEdit.value ? 7 : 6" class="muted" style="text-align:center">现在没有候选取值</td></tr>
        </tbody>
      </table>
      <div class="small muted mt8">“纳入取值表”和“登记为等价写法”会打开取值表编辑器并带入这个数值，仍须保存、评估、提交、复核后才生效。匹配不上的行照常入库，参与段及以上层级的聚合（DIM_VALUE_UNLISTED，不拒收）。</div>
      <div class="small muted mt8" data-role="wait-note">{{ WAITING.candidateTips }}{{ WAITING.valueStats }}</div>
    </template>

    <ElDialog v-model="fresher.open" title="新建标准取值表" width="460px" data-dialog="new-val">
      <ElForm label-width="80px">
        <ElFormItem label="品名"><ElSelect v-model="fresher.productId" filterable style="width:100%" data-role="nv-product" @change="fresher.dimId = ''"><ElOption v-for="x in freshProducts" :key="x.productId" :label="x.productName + '（' + templateName(x.productId) + '）'" :value="x.productId" /></ElSelect></ElFormItem>
        <ElFormItem label="维度"><ElSelect v-model="fresher.dimId" style="width:100%" data-role="nv-dim"><ElOption v-for="x in freshDims" :key="x.dimId" :label="x.dimName" :value="x.dimId" /></ElSelect><div class="small muted" style="line-height:1.6">公斤数、负差率不开放取值，不建取值表。离散的规格本身就是取值，在规格字典里维护。</div></ElFormItem>
      </ElForm>
      <template #footer><ElButton @click="fresher.open = false">取消</ElButton><ElButton type="primary" :disabled="!fresher.productId || !fresher.dimId" @click="startFresh">开始编辑</ElButton></template>
    </ElDialog>
  </div>
</template>

<style scoped src="./master-category.css"></style>
