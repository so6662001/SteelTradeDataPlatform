/* 参数中心与双人复核的 mock（T-M0-12）。
 * 示例数据是原型的“防反推参数”页（docs/prototype/admin/privacy-params.html）用的那些：页面里的参数清单、待复核的变更、变更记录。
 * 那一页的数据写在页面自己的脚本里，不在 mock.js、app.js 里；读原型文件只许经过 src/mock/prototype.ts（tests/devtools 里有检查），
 * 它现在只读 mock.js 和 app.js，所以这几样是照页面的脚本原样转写在下面的（PROTO_ 开头的常量），一个字段都没有改。
 * tests/mock/params.test.ts 每次都读原型的那一页逐项比对：原型改了，那个测试失败，回来照着改这里。
 * 和原型不一样的地方：
 * - 参数编码是后端登记的编码（PlatformParams），原型没有编码，按名称一一对应；
 * - 原型的“最细规格粒度”是分品类的配置，PRD 08 第 7.1 节没有把它列成一个全局参数，后端没有登记，这里也不返回；
 * - 原型的“品名以下查询的整周期”（V0.13）：后端登记了它的全平台默认值（disclosure.wholePeriod，T-M4-25），这里能提交、复核、
 *   生效、查变更和版本。提交时受影响的大类（已单独设、比新默认值更细的）由披露粒度的 mock（disclosure.ts）算出来放在变更单的
 *   impact 上，没有受影响的是空清单；生效时把披露粒度的 mock 里的默认值改过去，那些大类随着变粗。
 *   原型的选项只有旬、月、季三档（后端还有年），这里照原型，提交年是 2530。
 *   参数列表（listParams）暂时不返回它（后端返回）：防反推参数页的那一行现在还是按各大类汇总着显示的，页面的测试要求
 *   列表里的参数和页面上有编码的行一一对应，等页面接这个参数时把 UNLISTED 里的这一项去掉；
 *   “最小回补批量”原型取的是 mock.js 里的 M.BACKFILL.minBatch，转写时写成它的值 5；“品名以下查询的整周期”“回补生效周期”的取值原型是由 M.DIM_OPT、M.BACKFILL 算出来的，转写时写成算出来的文字；
 * - 原型变更记录里的“初始参数集上线”“价格类参数首次配置”“新增三项量指标参数”是一次配置很多项，后端一条变更只改一个对象，这两条不返回；
 * - 原型里的示例身份是运营主管，能提交也能复核；真实的权限以后端按权限矩阵判断的为准。
 * “两项一起改”（submitParamPairChange，OQ-206）原型的这一页还没有对应的示例数据，规则照后端的写：一张变更单是连在一起的
 * 两条变更（主的一条是格子阈值 k，另一条是最小回补批量），复核、驳回、撤回、撤销对哪一条做都是两条一起；
 * 复核通过后即生效的变更（单项的和两项一起改的）在复核通过时就生效：后端是生效任务在半分钟以内做这一步，mock 没有定时任务，并在复核这一步里。
 * 指定了生效时间的停在待生效，mock 里不会自己生效。
 * 单项提交的检查照后端的先后和提示（T-M4-15 补的，OQ-287）：取值范围、方向、生效时间、提前公告的天数、在途互斥、参数之间的约束；
 * 复核时“离生效时间不够公告天数”（3534）mock 不查：原型示例里那条待复核的变更生效日期是写死的，查了它就永远复核不了。 */
import type {
  DisclosureWholePeriod,
  ParamChange,
  ParamChangeDetail,
  ParamChangeDirection,
  ParamChangeStatus,
  ParamChangeType,
  ParamGroup,
  ParamInFlight,
  ParamItem,
  ParamObject,
  ParamPairInfo,
  ParamPairSubmitRequest,
  ParamValueType,
  ParamVersion,
} from '@/api/sdp-biz-api'
import type { OperationTypes } from '@/api/operations'
import { proto } from '../prototype'
import { mockError, type MockRegistry } from '../registry'
import { readMockSession, writeMockSession } from '../session-state'
import { mockWholePeriodImpact, setMockWholePeriodDefault } from './disclosure'

const PARAM_TYPE = 'PLATFORM_PARAM'
const PARAM_TYPE_NAME = '平台参数'
/* “品名以下查询的整周期”的全平台默认值（T-M4-25）：它的变更单带着受影响的大类，生效时那些大类随着变粗 */
const WHOLE_PERIOD_CODE = 'disclosure.wholePeriod'
/* 登记了、能提交，但参数列表暂时不返回的（原型的参数标识）：见文件开头的说明 */
const UNLISTED = new Set(['whole'])

interface ProtoParam {
  id: string
  g: 'vol' | 'price'
  name: string
  type: 'num' | 'select' | 'text'
  v: number | string
  def: number | string
  unit?: string
  min?: number
  max?: number
  loose?: 'up' | 'down'
  opts?: string[]
  last?: { t: string; by: string; rv: string } | null
  /* 下面四个是原型页面自己展示用的，mock 不用，转写时照样留着 */
  code?: string
  desc?: string
  step?: number
  legal?: boolean
}

interface ProtoChange {
  id: string
  pid?: string
  name: string
  from: string
  to: string
  dir?: string
  reason: string
  rejectReason?: string
  effMode: string
  eff: string
  notice: boolean
  days: number
  by: string
  t: string
  rv?: string
  rvT?: string
  status?: string
  /* 原型页面自己用的，mock 不用 */
  raw?: string
}

/** 原型的参数对应后端登记的哪个参数；选项和区间在后端的取值是什么（顺序和原型的选项一致） */
const REGISTERED: Record<string, { code: string; group: ParamGroup; type: ParamValueType; choices?: string[]; list?: (label: string) => string }> = {
  nMin: { code: 'disclosure.nMin', group: 'DISCLOSURE', type: 'INTEGER' },
  k: { code: 'disclosure.k', group: 'DISCLOSURE', type: 'INTEGER' },
  dom1: { code: 'disclosure.dominance1', group: 'DISCLOSURE', type: 'INTEGER' },
  dom2: { code: 'disclosure.dominance2', group: 'DISCLOSURE', type: 'INTEGER' },
  time: { code: 'disclosure.finestTime', group: 'DISCLOSURE', type: 'CHOICE', choices: ['DAY_T1', 'DAY_T3', 'WEEK', 'TEN_DAY', 'MONTH'] },
  geo: { code: 'disclosure.finestRegion', group: 'DISCLOSURE', type: 'CHOICE', choices: ['CITY', 'PROVINCE'] },
  roundTon: { code: 'disclosure.tonnageRounding', group: 'DISCLOSURE', type: 'CHOICE', choices: ['1', '10', '100'] },
  bands: { code: 'disclosure.contributorBands', group: 'DISCLOSURE', type: 'INT_LIST', list: (label) => label.split('、').map((s) => parseInt(s, 10)).join(',') },
  freq: { code: 'disclosure.poolChangeFrequency', group: 'DISCLOSURE', type: 'CHOICE', choices: ['MONTHLY', 'QUARTERLY'] },
  replace: { code: 'trade.replaceRatioMax', group: 'TRADE', type: 'INTEGER' },
  batch: { code: 'disclosure.minChangeBatch', group: 'DISCLOSURE', type: 'INTEGER' },
  whole: { code: WHOLE_PERIOD_CODE, group: 'DISCLOSURE', type: 'CHOICE', choices: ['TEN_DAY', 'MONTH', 'QUARTER'] },
  bfCycle: { code: 'disclosure.backfillFrequency', group: 'DISCLOSURE', type: 'CHOICE', choices: ['TEN_DAY', 'MONTHLY', 'QUARTERLY'] },
  bfBatch: { code: 'disclosure.minBackfillBatch', group: 'DISCLOSURE', type: 'INTEGER' },
  kPrice: { code: 'price.kPrice', group: 'PRICE', type: 'INTEGER' },
  pDom1: { code: 'price.dominance1', group: 'PRICE', type: 'INTEGER' },
  pDom2: { code: 'price.dominance2', group: 'PRICE', type: 'INTEGER' },
  obN: { code: 'price.otherBrandMinBrands', group: 'PRICE', type: 'INTEGER' },
  obDom: { code: 'price.otherBrandMaxShare', group: 'PRICE', type: 'INTEGER' },
  pTime: { code: 'price.finestTime', group: 'PRICE', type: 'CHOICE', choices: ['DAY_T1', 'DAY_T3', 'WEEK', 'TEN_DAY'] },
  roundPrice: { code: 'price.rounding', group: 'PRICE', type: 'CHOICE', choices: ['10', '50', '100'] },
  cover: { code: 'price.coverageBands', group: 'PRICE', type: 'INT_LIST', list: (label) => Array.from(new Set(label.match(/\d+/g) ?? [])).join(',') },
}

const GROUP_NAME: Record<ParamGroup, string> = {
  DISCLOSURE: '披露参数',
  PRICE: '价格参数',
  COMPLIANCE: '报送达标参数',
  NO_INVENTORY: '无库存经营标记的参数',
  INGEST: '接入与数据质量参数',
  TRADE: '交易参数',
  OTHER: '其他参数',
}

/** 原型变更记录里只写了名称的，对应哪个参数 */
const HISTORY_PARAM: Record<string, string> = { '价格单元格最小有价企业数（k_价）': 'kPrice', 替换比例上限: 'replace', '优势度 2': 'dom2' }
const STATUS_FROM_PROTO: Record<string, ParamChangeStatus> = { 已生效: 'EFFECTIVE', 已驳回: 'REJECTED', 已撤回: 'WITHDRAWN' }
const DIRECTION_FROM_PROTO: Record<string, ParamChangeDirection> = { 放宽: 'LOOSEN', 收紧: 'TIGHTEN', 调整: 'ADJUST' }

/** 原型页面脚本里的参数清单（PARAMS 里的每一个 P({...})），原样转写 */
export const PROTO_PARAMS: ProtoParam[] = [
  { id: 'nMin', g: 'vol', name: '最小数据池企业数', code: 'N_min', type: 'num', v: 20, def: 20, unit: ' 家', min: 5, max: 200, loose: 'down', desc: '上游数据池的有效企业数低于该值时，不提供任何聚合数据（PV-01）。也是首次购买的最小名额数。' },
  { id: 'k', g: 'vol', name: '单元格最小贡献企业数', code: 'k', type: 'num', v: 5, def: 5, unit: ' 家', min: 3, max: 50, loose: 'down', desc: '单元格贡献企业数低于 k 时屏蔽（PV-02）。销量与库存分别判定。不得高于最小回补批量；要调大到超过它，用“两项一起改”。' },
  { id: 'dom1', g: 'vol', name: '优势度 1', code: '最大一家占比上限', type: 'num', v: 50, def: 50, unit: '%', min: 20, max: 90, step: 5, loose: 'up', desc: '单元格内最大一家企业的占比超过该值时屏蔽（PV-03）。库存按库存吨位计算。' },
  { id: 'dom2', g: 'vol', name: '优势度 2', code: '前两家合计占比上限', type: 'num', v: 80, def: 80, unit: '%', min: 30, max: 95, step: 5, loose: 'up', desc: '单元格内前两家企业合计占比超过该值时屏蔽（PV-03）。' },
  { id: 'time', g: 'vol', name: '最细时间粒度', code: '量指标', type: 'select', v: '日（T+1）', def: '日（T+1）', opts: ['日（T+1）', '日（T+3）', '周', '旬', '月'], desc: '上游可查询的最细时间。日粒度本身须满足披露条件，否则该日只并入更长周期展示（PV-24）。' },
  { id: 'geo', g: 'vol', name: '最细地区粒度', code: '量指标', type: 'select', v: '地级市', def: '地级市', opts: ['地级市', '省'], desc: '上游可查询的最细地区层级。各品类可在此基础上单独调粗。' },
  { id: 'spec', g: 'vol', name: '最细规格粒度', code: '量指标', type: 'select', v: '规格段', def: '规格段', opts: ['规格段', '材质', '品名'], desc: '上游可查询的最细规格层级。满足门槛时可到单规格；与品类标准化深度挂钩。' },
  { id: 'roundTon', g: 'vol', name: '吨位取整', code: '数值修约', type: 'select', v: '取整到 1 吨', def: '取整到 1 吨', opts: ['取整到 1 吨', '取整到 10 吨', '取整到 100 吨'], desc: '展示与导出的吨位精度，降低用多次查询做精确差分的可行性（PV-25）。' },
  { id: 'bands', g: 'vol', name: '企业数展示区间', code: '贡献企业数', type: 'text', v: '5–9、10–19、20–49、50+', def: '5–9、10–19、20–49、50+', desc: '单元格贡献企业数只以区间展示，不展示精确家数与企业名称。' },
  { id: 'freq', g: 'vol', name: '池变更频率', code: '数据池调整', type: 'select', v: '每自然月 1 次，下一周期生效', def: '每自然月 1 次，下一周期生效', opts: ['每自然月 1 次，下一周期生效', '每季度 1 次，下一周期生效'], desc: '数据池调整按周期集中生效，周期内不可反复调整（PV-35）；成员按日期版本化，变更不重算历史。' },
  { id: 'replace', g: 'vol', name: '替换比例上限', code: '每周期，占在用名额', type: 'num', v: 20, def: 20, unit: '%', min: 5, max: 50, step: 5, loose: 'up', desc: '防止用“轮换”方式低成本遍历全部企业。冻结名额的免费替换不占额度（D-16）。', last: { t: '2026-09-22 16:40', by: '林若彤', rv: '吴靖' } },
  { id: 'batch', g: 'vol', name: '最小变更批量', code: '历史重算门槛', type: 'num', v: 10, def: 10, unit: ' 家', min: 5, max: 50, loose: 'down', desc: '新旧成员差集企业数不低于该值且差集整体满足优势度门槛时，才允许按新成员重算历史（PV-33）。' },
  { id: 'whole', g: 'vol', name: '品名以下查询的整周期', code: '按大类配置', type: 'select', v: '全部大类旬', def: '全部大类旬', opts: ['全部大类旬', '全部大类月', '全部大类季'], desc: '品名以下（规格级）的查询、看板、导出、定时发送和拉取接口，时间范围的起止只能选整周期（PV-133）。当前所有大类都按旬：起止落在整旬的边界上，也可以选整月、整季、整年；不能配到日，也不提供周。各大类的取值见下方“分品类披露粒度”。当期没有结束的周期不能选，跨多个周期的范围逐个周期判定。', last: { t: '2026-11-17 15:46', by: '吴靖', rv: '林若彤' } },
  { id: 'bfCycle', g: 'vol', name: '回补生效周期', code: '归一回补', type: 'select', v: '每旬 1 次，每旬首日（1 日、11 日、21 日）', def: '每旬 1 次，每旬首日（1 日、11 日、21 日）', opts: ['每旬 1 次，每旬首日（1 日、11 日、21 日）', '每自然月 1 次，每月 1 日', '每季度 1 次，每季度首月 1 日'], desc: '规格归一引起的历史回补不是处理一条回补一条，在回补生效日集中生效（PV-134）。生效日取整周期的首日：每旬 1 次时是每月 1 日、11 日、21 日。批次在全品类主数据工作台的“归一回补批次”里查看，没有提前回补、强制回补的入口。', last: { t: '2026-11-17 15:46', by: '吴靖', rv: '林若彤' } },
  { id: 'bfBatch', g: 'vol', name: '最小回补批量', code: '归一回补门槛', type: 'num', v: 5, def: 5, unit: ' 家', min: 3, max: 50, loose: 'down', desc: '一个历史格子里，本次待回补的数据涉及的企业数不少于该值，并且这部分数据整体满足优势度门槛，才回补；没达到的留到以后的回补生效日（PV-134）。当前等于格子阈值 k，不得小于 k：改成小于 k 的值提交时会被拦住。可以和 k 在一张变更单里一起调大（“两项一起改”），约束不变。', last: { t: '2026-11-17 15:46', by: '吴靖', rv: '林若彤' } },
  { id: 'kPrice', g: 'price', name: '价格单元格最小有价企业数', code: 'k_价', type: 'num', v: 8, def: 8, unit: ' 家', min: 3, max: 50, loose: 'down', desc: '只统计上传了价格且同意参与披露的企业，有价企业数低于 k_价时价格屏蔽（PV-50）。不得低于 k。', last: { t: '2026-10-13 17:05', by: '吴靖', rv: '林若彤' } },
  { id: 'pDom1', g: 'price', name: '价格优势度 1', code: '按有价销量，最大一家', type: 'num', v: 50, def: 50, unit: '%', min: 20, max: 90, step: 5, loose: 'up', desc: '按有价销量计算，最大一家占比超过该值时价格屏蔽（PV-51）。可比量指标单独收紧。' },
  { id: 'pDom2', g: 'price', name: '价格优势度 2', code: '按有价销量，前两家合计', type: 'num', v: 80, def: 80, unit: '%', min: 30, max: 95, step: 5, loose: 'up', desc: '按有价销量计算，前两家合计占比超过该值时价格屏蔽（PV-51）。' },
  { id: 'obN', g: 'price', name: '“其他品牌”最少品牌数', code: '其他品牌构成', type: 'num', v: 3, def: 3, unit: ' 个', min: 2, max: 10, loose: 'down', desc: '“其他品牌”合并均价至少由该数量的品牌构成，否则屏蔽（PV-57），避免合并项实际就是某一家竞品。' },
  { id: 'obDom', g: 'price', name: '“其他品牌”单一品牌占比上限', code: '其他品牌构成', type: 'num', v: 50, def: 50, unit: '%', min: 20, max: 80, step: 5, loose: 'up', desc: '“其他品牌”内任一品牌的有价销量占比超过该值时屏蔽（PV-57）。' },
  { id: 'pTime', g: 'price', name: '价格最细时间粒度与延迟', code: '价格指标', type: 'select', v: '日，T+1', def: '日，T+1', opts: ['日，T+1', '日，T+3', '周', '旬'], legal: true, desc: '备选为 T+3 或只到周、旬，以法务意见为准。不得比量指标更细、更早（PV-56）。' },
  { id: 'roundPrice', g: 'price', name: '均价取整', code: '价格修约', type: 'select', v: '取整到 10 元/吨', def: '取整到 10 元/吨', opts: ['取整到 10 元/吨', '取整到 50 元/吨', '取整到 100 元/吨'], desc: '加权均价的展示精度；涨跌幅保留一位小数（PV-55）。' },
  { id: 'cover', g: 'price', name: '价格覆盖率区间', code: '有价销量 ÷ 全部销量', type: 'text', v: '低于 30%、30%–60%、高于 60%', def: '低于 30%、30%–60%、高于 60%', desc: '覆盖率只以区间展示；不披露有价样本的精确销量与金额合计（PV-52），防止差分出“未上传价格的企业”。' },
]

/** 原型页面脚本里待复核的变更（data 的 pending），原样转写 */
export const PROTO_PENDING: ProtoChange[] = [
  { id: 'CHG-20261123-01', pid: 'pTime', name: '价格最细时间粒度与延迟', from: '日，T+1', to: '日，T+3', raw: '日，T+3', dir: '收紧', reason: '法务初步意见：成交价格的发布延迟不宜少于 3 天，以降低即时价格信息交换的风险。', effMode: 'date', eff: '2026-12-01', notice: true, days: 7, by: '吴靖', t: '2026-11-23 16:42' },
]

/** 原型页面脚本里的变更记录（data 的 history），原样转写 */
export const PROTO_HISTORY: ProtoChange[] = [
  { id: 'CHG-20261117-01', name: '新增三项量指标参数（整周期、回补生效周期、最小回补批量）', from: '', to: '品名以下查询的整周期：全部大类旬；回补生效周期：每旬 1 次，每旬首日（1 日、11 日、21 日）；最小回补批量：5 家（等于 k）', reason: '管材、板材不分段以后，补上跨地区层级、任意起止时间、历史回补前后三处相减的途径；取值已由业务方确认。属于收紧。', by: '吴靖', t: '2026-11-17 10:20', rv: '林若彤', rvT: '2026-11-17 15:46', effMode: 'date', eff: '2026-11-24', notice: true, days: 7, status: '已生效' },
  { id: 'CHG-20261013-01', name: '价格单元格最小有价企业数（k_价）', from: '6 家', to: '8 家', reason: '与待确认事项 N-03 的建议值对齐，在价格功能联调前收紧。', by: '吴靖', t: '2026-10-13 15:20', rv: '林若彤', rvT: '2026-10-13 17:05', effMode: 'date', eff: '2026-10-21', notice: true, days: 7, status: '已生效' },
  { id: 'CHG-20260922-01', name: '替换比例上限', from: '25%', to: '20%', reason: '按 D-16 建议值执行，降低通过轮换遍历企业的可行性。', by: '林若彤', t: '2026-09-22 14:10', rv: '吴靖', rvT: '2026-09-22 16:40', effMode: 'date', eff: '2026-10-01', notice: true, days: 7, status: '已生效' },
  { id: 'CHG-20260918-02', name: '优势度 2', from: '80%', to: '85%', reason: '部分上游反馈管材品类屏蔽率偏高，申请放宽。', rejectReason: '放宽优势度会降低对头部企业的保护；屏蔽率应通过扩大样本或调粗披露粒度解决。', by: '林若彤', t: '2026-09-18 10:26', rv: '吴靖', rvT: '2026-09-18 11:52', effMode: 'date', eff: '—', notice: true, days: 7, status: '已驳回' },
  { id: 'CHG-20260520-01', name: '价格类参数首次配置', from: '', to: '新增 8 项价格类参数，按待确认事项 N-03 的建议值配置（其中 k_价初始为 6 家）', reason: '下游价格上传功能上线前配置；上游价格功能闸口保持关闭。', by: '吴靖', t: '2026-05-20 10:00', rv: '唐蕾', rvT: '2026-05-21 15:30', effMode: 'date', eff: '2026-06-01', notice: true, days: 7, status: '已生效' },
  { id: 'CHG-20250620-01', name: '初始参数集上线', from: '', to: '12 项量指标参数按需求文档建议默认值配置（其中替换比例上限初始为 25%）', reason: '板块一期上线初始配置。', by: '吴靖', t: '2025-06-20 10:00', rv: '林若彤', rvT: '2025-06-20 16:10', effMode: 'date', eff: '2025-07-01', notice: false, days: 0, status: '已生效' },
]

/** 原型页面脚本里的当前操作人（data 的 me）和参数版本（data 的 ver） */
export const PROTO_ME = '林若彤'
export const PROTO_VERSION = 3

const at = (text: string): string => (text.length === 10 ? `${text}T00:00:00+08:00` : `${text.replace(' ', 'T')}:00+08:00`)

function valueOf(p: ProtoParam, shown: number | string): string {
  const reg = REGISTERED[p.id]
  if (reg.choices) return reg.choices[(p.opts ?? []).indexOf(String(shown))] ?? reg.choices[0]
  if (reg.list) return reg.list(String(shown))
  return String(shown)
}

const labelOf = (p: ProtoParam, shown: number | string): string => (p.type === 'num' ? `${shown}${p.unit ?? ''}` : String(shown))

function directionOf(p: ProtoParam, c: ProtoChange): ParamChangeDirection {
  if (c.dir) return DIRECTION_FROM_PROTO[c.dir] ?? 'ADJUST'
  if (!p.loose) return 'ADJUST'
  const up = parseFloat(c.to) > parseFloat(c.from)
  return up === (p.loose === 'up') ? 'LOOSEN' : 'TIGHTEN'
}

interface MockState {
  me: string
  params: ProtoParam[]
  changes: ParamChangeDetail[]
  seq: number
  /** 这一轮里生效了几条变更：修订号跟着变大（后端的修订号是各参数版本号之和） */
  activated: number
}

let state: MockState | null = null

function toChange(c: ProtoChange, params: ProtoParam[], me: string, index: number): ParamChangeDetail | null {
  const p = params.find((x) => x.id === (c.pid ?? HISTORY_PARAM[c.name]))
  if (!p || !REGISTERED[p.id]) return null
  const status: ParamChangeStatus = c.status ? (STATUS_FROM_PROTO[c.status] ?? 'EFFECTIVE') : 'IN_REVIEW'
  const change: ParamChange = {
    changeId: String(7410000000000000000n + BigInt(index)),
    changeNo: c.id,
    paramType: PARAM_TYPE,
    paramTypeName: PARAM_TYPE_NAME,
    objectKey: REGISTERED[p.id].code,
    objectName: p.name,
    status,
    direction: directionOf(p, c),
    afterLabel: c.to,
    reason: c.reason,
    effectiveMode: c.effMode === 'date' ? 'AT_TIME' : 'ON_APPROVAL',
    announceDays: c.notice ? c.days : 0,
    reviewRequired: true,
    submitterName: c.by,
    submittedAt: at(c.t),
    submittedByMe: c.by === me,
    canApprove: false,
    canWithdraw: false,
    canCancel: false,
  }
  if (c.from) change.beforeLabel = c.from
  if (/^\d{4}-/.test(c.eff)) change.effectiveAt = at(c.eff)
  if (c.rv) change.reviewerName = c.rv
  if (c.rvT) change.reviewedAt = at(c.rvT)
  if (c.rejectReason) change.reviewComment = c.rejectReason
  if (status === 'EFFECTIVE') {
    change.activatedAt = change.effectiveAt
    change.versionNo = 1
  }
  const detail: ParamChangeDetail = { change, afterValue: valueOf(p, c.pid ? c.to : parseFloat(c.to)) }
  if (c.from) detail.beforeValue = valueOf(p, c.pid ? c.from : parseFloat(c.from))
  return refresh(detail, me)
}

/** 按状态和是不是自己提交的，重算三个“能不能” */
function refresh(detail: ParamChangeDetail, me: string): ParamChangeDetail {
  const c = detail.change
  c.submittedByMe = c.submitterName === me
  c.canApprove = c.status === 'IN_REVIEW' && !c.submittedByMe
  c.canWithdraw = c.status === 'IN_REVIEW' && c.submittedByMe
  c.canCancel = c.status === 'PENDING_EFFECTIVE'
  return detail
}

function load(): MockState {
  if (state) return state
  const params = PROTO_PARAMS.map((p) => ({ ...p }))
  const me = PROTO_ME
  const changes = [...PROTO_PENDING, ...PROTO_HISTORY].map((c, i) => toChange(c, params, me, i + 1)).filter((c): c is ParamChangeDetail => c !== null)
  state = { me, params, changes, seq: changes.length, activated: 0 }
  return state
}

/** 回到原型的初始数据。给示例和测试用 */
export function resetParamMocks(): void {
  state = null
}

/** 把一条变更所在的变更单的提交人改成另一个人。mock 里登录的人只有一个，示例和测试用它演示“提交人和复核人不是同一个人” */
export function setParamMockSubmitter(changeId: string, name: string): void {
  const st = load()
  membersOf(st, changeOf(st, changeId)).forEach((d) => (d.change.submitterName = name))
}

function requireAdmin(): MockState {
  const s = readMockSession()
  if (!s.loggedIn) throw mockError(1101, '未登录或登录已失效，请重新登录')
  if (s.portal !== 'admin') throw mockError(1102, '没有权限执行这个操作')
  const st = load()
  st.me = proto<string>('STP.PORTALS.admin.user')
  st.changes.forEach((c) => refresh(c, st.me))
  return st
}

function inFlightOf(st: MockState, code: string): ParamInFlight | undefined {
  const d = st.changes.find((x) => x.change.objectKey === code && (x.change.status === 'IN_REVIEW' || x.change.status === 'PENDING_EFFECTIVE'))
  if (!d) return undefined
  const f: ParamInFlight = { changeId: d.change.changeId, changeNo: d.change.changeNo, status: d.change.status, afterValue: d.afterValue, afterLabel: d.change.afterLabel, submittedByMe: d.change.submittedByMe }
  if (d.change.effectiveAt) f.effectiveAt = d.change.effectiveAt
  if (d.change.pair) f.pair = d.change.pair
  return f
}

function toItem(st: MockState, p: ProtoParam): ParamItem {
  const reg = REGISTERED[p.id]
  const effective = st.changes.filter((c) => c.change.objectKey === reg.code && c.change.status === 'EFFECTIVE')
  const item: ParamItem = {
    code: reg.code,
    group: reg.group,
    groupName: GROUP_NAME[reg.group],
    name: p.name,
    valueType: reg.type,
    value: valueOf(p, p.v),
    valueLabel: labelOf(p, p.v),
    defaultValue: valueOf(p, p.def),
    reviewRequired: true,
    announceBeforeEffective: true,
    effect: 'NEXT_PUBLISH_BATCH',
    tentative: true,
    usingDefault: effective.length === 0,
    versionNo: effective.length,
    canSubmit: true,
  }
  if (p.unit) item.unit = p.unit.trim()
  if (p.min !== undefined) item.min = String(p.min)
  if (p.max !== undefined) item.max = String(p.max)
  if (reg.choices && p.opts) item.options = p.opts.map((label, i) => ({ value: reg.choices![i], label }))
  if (effective.length > 0 && effective[0].change.activatedAt) item.effectiveFrom = effective[0].change.activatedAt
  const flight = inFlightOf(st, reg.code)
  if (flight) item.inFlight = flight
  return item
}

const registeredParams = (st: MockState): ProtoParam[] => st.params.filter((p) => REGISTERED[p.id])

function paramOf(st: MockState, paramType: string, objectKey: string): ProtoParam {
  const p = paramType === PARAM_TYPE ? registeredParams(st).find((x) => REGISTERED[x.id].code === objectKey) : undefined
  if (!p) throw mockError(3530, '没有这个变更类型或对象', 404)
  return p
}

function changeOf(st: MockState, changeId: string): ParamChangeDetail {
  const d = st.changes.find((x) => x.change.changeId === changeId)
  if (!d) throw mockError(3101, '数据不存在')
  return d
}

function requireStatus(d: ParamChangeDetail, status: ParamChangeStatus, action: string): void {
  if (d.change.status !== status) throw mockError(3102, `这条变更现在不能${action}`)
}

const now = (): string => {
  const d = new Date(Date.now() + 8 * 3600 * 1000)
  return `${d.toISOString().slice(0, 19)}+08:00`
}

/* ---------- 单项提交时和后端一样的几条检查（OQ-287：mock 的规则向后端靠拢，不比后端松） ---------- */

/** 放宽披露的、说不清方向的变更至少提前公告的天数（后端 PlatformParams.LOOSEN_ANNOUNCE_MIN_DAYS） */
const LOOSEN_ANNOUNCE_MIN_DAYS = 7
const ANNOUNCE_MAX_DAYS = 90
const MAX_EFFECTIVE_AHEAD_DAYS = 366
const DAY_MS = 24 * 3600 * 1000

/** 参数之间的约束：前一个不能大于后一个（后端 PlatformParams.CONSTRAINTS，先后和提示都照它） */
const CONSTRAINTS: [string, string, string][] = [
  ['k', 'nMin', 'k 不能大于最小数据池企业数 N_min'],
  ['k', 'kPrice', '价格的最小有价企业数 k_价不能低于 k'],
  ['k', 'bfBatch', '最小回补批量不能小于 k'],
  ['dom1', 'dom2', '优势度 1 不能大于优势度 2'],
  ['pDom1', 'pDom2', '价格优势度 1 不能大于价格优势度 2'],
]
const PAIR_CONSTRAINT_MESSAGE = '最小回补批量不能小于 k'
const SINGLE_K_HINT = '。可以用“两项一起改”，在一张变更单里同时调大 k 和最小回补批量'

/** 这次变更是放宽还是收紧：整数看这个参数“改大是放宽还是改小是放宽”，选项越靠前越宽，一组整数说不清方向 */
function submitDirection(p: ProtoParam, value: string): ParamChangeDirection {
  const reg = REGISTERED[p.id]
  if (reg.choices) return reg.choices.indexOf(value) < reg.choices.indexOf(valueOf(p, p.v)) ? 'LOOSEN' : 'TIGHTEN'
  if (reg.type !== 'INTEGER' || !p.loose) return 'ADJUST'
  return Number(value) > Number(p.v) === (p.loose === 'up') ? 'LOOSEN' : 'TIGHTEN'
}

/** 生效时间：指定时间的必填、要晚于现在、最晚 366 天以后；复核通过后即生效的不填 */
function submitEffectiveAt(mode: ParamChange['effectiveMode'], effectiveAt: string | undefined): number | null {
  if (mode === 'ON_APPROVAL') {
    if (effectiveAt) throw mockError(2531, '复核通过后即生效的变更不填生效时间')
    return null
  }
  if (!effectiveAt) throw mockError(2531, '请填写生效时间')
  const at = Date.parse(effectiveAt)
  if (Number.isNaN(at) || at <= Date.now()) throw mockError(2531, '生效时间要晚于现在')
  if (at > Date.now() + MAX_EFFECTIVE_AHEAD_DAYS * DAY_MS) throw mockError(2531, `生效时间最晚是 ${MAX_EFFECTIVE_AHEAD_DAYS} 天以后`)
  return at
}

/** 提前公告的天数：不是收紧的至少 7 天；填了天数就要指定生效时间，并且生效时间不早于现在加这么多天 */
function submitAnnounceDays(direction: ParamChangeDirection, asked: number | undefined, effectiveAt: number | null): number {
  const min = direction === 'TIGHTEN' ? 0 : LOOSEN_ANNOUNCE_MIN_DAYS
  const days = asked ?? min
  if (days < 0 || days > ANNOUNCE_MAX_DAYS) throw mockError(2003, `提前公告的天数要在 0 到 ${ANNOUNCE_MAX_DAYS} 之间`)
  if (days < min) throw mockError(2532, `这条变更至少要提前 ${min} 天公告`)
  if (days > 0) {
    if (effectiveAt === null) throw mockError(2531, '要提前公告的变更须指定生效时间')
    if (effectiveAt < Date.now() + days * DAY_MS) throw mockError(2531, `生效时间不能早于现在加提前公告的 ${days} 天`)
  }
  return days
}

/** 新值要同时满足相关参数现行的值和在途的值；k 被“最小回补批量不能小于 k”拦住、而最小回补批量没有在途的变更时，提示里接一句可以用两项一起改 */
function checkConstraints(st: MockState, p: ProtoParam, value: number): void {
  const params = registeredParams(st)
  for (const [lower, upper, message] of CONSTRAINTS) {
    if (p.id !== lower && p.id !== upper) continue
    const other = params.find((x) => x.id === (p.id === lower ? upper : lower))!
    const flight = inFlightOf(st, REGISTERED[other.id].code)
    const against = [Number(other.v), ...(flight ? [Number(flight.afterValue)] : [])]
    const broken = against.some((v) => (p.id === lower ? value > v : value < v))
    if (!broken) continue
    const hint = p.id === PAIR_LEAD && message === PAIR_CONSTRAINT_MESSAGE && !inFlightOf(st, REGISTERED[PAIR_COMPANION].code)
    throw mockError(3533, hint ? message + SINGLE_K_HINT : message, 409)
  }
}

/** 北京时间今天之后第几天的 0 时，写成接口要的时刻。例子里的生效时间都相对今天算，免得日子一过例子就不成立 */
export function mockDayAfter(days: number): string {
  const d = new Date(Date.now() + 8 * 3600 * 1000 + days * DAY_MS)
  return `${d.toISOString().slice(0, 10)}T00:00:00+08:00`
}

/* ---------- 两项一起改：一张变更单是连在一起的两条变更，主的一条（格子阈值 k）在前 ---------- */

const PAIR_LEAD = 'k'
const PAIR_COMPANION = 'bfBatch'
/** k 的新值还要满足的别的约束：对方现行的值、在途的值都不能比 k 的新值小（和后端 PlatformParams 的约束一样） */
const PAIR_K_LIMITS: [string, string][] = [
  ['nMin', 'k 不能大于最小数据池企业数 N_min'],
  ['kPrice', '价格的最小有价企业数 k_价不能低于 k'],
]

/** 这条变更所在的变更单的全部变更（主的一条在前）；单项变更就是它自己 */
function membersOf(st: MockState, d: ParamChangeDetail): ParamChangeDetail[] {
  const pairId = d.change.pair?.pairId
  if (!pairId) return [d]
  return st.changes.filter((x) => x.change.pair?.pairId === pairId).sort((a, b) => Number(b.change.pair!.lead) - Number(a.change.pair!.lead))
}

/** 两条变更各自带的“另一条”是一份副本，状态变了以后重写一遍 */
function relink(members: ParamChangeDetail[]): void {
  if (members.length !== 2) return
  const [lead, companion] = members
  const info = (self: ParamChangeDetail, other: ParamChangeDetail): ParamPairInfo => {
    const partner: ParamPairInfo['partner'] = { changeId: other.change.changeId, changeNo: other.change.changeNo, objectKey: other.change.objectKey, objectName: other.change.objectName, status: other.change.status, afterLabel: other.change.afterLabel }
    if (other.change.beforeLabel) partner.beforeLabel = other.change.beforeLabel
    if (other.change.versionNo !== undefined) partner.versionNo = other.change.versionNo
    return { pairId: lead.change.changeId, pairNo: lead.change.changeNo, lead: self === lead, partner }
  }
  lead.change.pair = info(lead, companion)
  companion.change.pair = info(companion, lead)
}

/** 把这条变更所在的变更单的每一条都改成同样的状态（单项变更就是它自己） */
function moveAll(st: MockState, d: ParamChangeDetail, patch: Partial<ParamChange>): ParamChangeDetail {
  const members = membersOf(st, d)
  members.forEach((m) => refresh(Object.assign(m, { change: Object.assign(m.change, patch) }), st.me))
  relink(members)
  return d
}

/** 生效：原来生效的那一条被取代，这一条得到版本号，参数的现行值换成新值 */
function activate(st: MockState, d: ParamChangeDetail): void {
  const sameObject = st.changes.filter((x) => x !== d && x.change.objectKey === d.change.objectKey)
  const at = d.change.effectiveAt ?? now()
  sameObject.filter((x) => x.change.status === 'EFFECTIVE').forEach((x) => Object.assign(x.change, { status: 'SUPERSEDED', supersededAt: at }))
  const versions = sameObject.filter((x) => x.change.status === 'SUPERSEDED').length
  Object.assign(d.change, { status: 'EFFECTIVE', activatedAt: at, versionNo: versions + 1 })
  st.activated++
  const p = registeredParams(st).find((x) => REGISTERED[x.id].code === d.change.objectKey)
  if (p) p.v = p.type === 'num' ? Number(d.afterValue) : d.change.afterLabel
  if (d.change.objectKey === WHOLE_PERIOD_CODE) {
    setMockWholePeriodDefault(d.afterValue as DisclosureWholePeriod, { changeId: d.change.changeId, changeNo: d.change.changeNo })
  }
}

function pairInteger(p: ProtoParam, raw: string | undefined, missing: string): number {
  if (!raw?.trim()) throw mockError(2002, missing)
  const value = Number(raw.trim())
  if (!/^\d+$/.test(raw.trim()) || (p.min !== undefined && value < p.min) || (p.max !== undefined && value > p.max)) {
    throw mockError(2530, `${p.name}要填 ${p.min} 到 ${p.max} 之间的整数`)
  }
  return value
}

/** 提交一张两项一起改的变更单。规则和先后照后端：必填、取值范围、只用于收紧、生效时间、在途互斥、参数之间的约束 */
function submitPair(st: MockState, body: ParamPairSubmitRequest): ParamChangeDetail {
  const params = registeredParams(st)
  const byId = (id: string): ProtoParam => params.find((x) => x.id === id)!
  const k = byId(PAIR_LEAD)
  const batch = byId(PAIR_COMPANION)
  if (!body.reason?.trim()) throw mockError(2002, '请填写变更原因')
  const newK = pairInteger(k, body.kValue, '请填写格子阈值 k 的新值')
  const newBatch = pairInteger(batch, body.minBackfillBatchValue, '请填写最小回补批量的新值')
  if (newK <= Number(k.v)) throw mockError(3535, '两项一起改只用于调大格子阈值 k：k 的新值要大于现行的值。调小 k 请提交 k 的单项变更', 409)
  if (newBatch === Number(batch.v)) throw mockError(3532, '最小回补批量的新值和现行的值一样：只调大 k 请提交 k 的单项变更', 409)
  if (newBatch < Number(batch.v)) throw mockError(3535, '两项一起改里最小回补批量的新值不能小于现行的值。调小最小回补批量请提交它的单项变更', 409)
  const announceDays = submitAnnounceDays('TIGHTEN', body.announceDays, submitEffectiveAt(body.effectiveMode, body.effectiveAt))
  if (inFlightOf(st, REGISTERED[PAIR_LEAD].code) || inFlightOf(st, REGISTERED[PAIR_COMPANION].code)) {
    throw mockError(3531, '格子阈值 k 或最小回补批量已经有一条在途的变更，要等它生效、被驳回或者撤回以后才能提交两项一起改', 409)
  }
  for (const [id, message] of PAIR_K_LIMITS) {
    const other = byId(id)
    const flight = inFlightOf(st, REGISTERED[id].code)
    if (newK > Number(other.v) || (flight && newK > Number(flight.afterValue))) throw mockError(3533, message, 409)
  }
  if (newBatch < newK) throw mockError(3533, '最小回补批量不能小于 k', 409)

  const submittedAt = now()
  const draft = (p: ProtoParam, value: number): ParamChangeDetail => {
    st.seq += 1
    const change: ParamChange = {
      changeId: String(7410000000000000000n + BigInt(st.seq)),
      changeNo: `CHG-${submittedAt.slice(0, 10).replaceAll('-', '')}-${String(st.seq).padStart(2, '0')}`,
      paramType: PARAM_TYPE,
      paramTypeName: PARAM_TYPE_NAME,
      objectKey: REGISTERED[p.id].code,
      objectName: p.name,
      status: 'IN_REVIEW',
      direction: 'TIGHTEN',
      beforeLabel: labelOf(p, p.v),
      afterLabel: labelOf(p, value),
      reason: body.reason,
      effectiveMode: body.effectiveMode,
      announceDays,
      reviewRequired: true,
      submitterName: st.me,
      submittedAt,
      submittedByMe: true,
      canApprove: false,
      canWithdraw: true,
      canCancel: false,
    }
    if (body.effectiveAt) change.effectiveAt = body.effectiveAt
    return { change, beforeValue: valueOf(p, p.v), afterValue: String(value) }
  }
  const lead = draft(k, newK)
  const companion = draft(batch, newBatch)
  relink([lead, companion])
  st.changes.unshift(companion)
  st.changes.unshift(lead)
  return lead
}

const FIRST_PENDING_ID = '7410000000000000001'
const KNOWN_PARAM = { paramType: PARAM_TYPE, objectKey: 'price.kPrice' }
const asAdmin = (): void => {
  resetParamMocks()
  writeMockSession({ loggedIn: true, portal: 'admin' })
}
/** 原型里那条待复核的变更是别人提交的。要演示撤回，先让它变成自己提交的 */
const asSubmitter = (): void => {
  asAdmin()
  const st = load()
  st.changes[0].change.submitterName = proto<string>('STP.PORTALS.admin.user')
}
const afterApproval = (): void => {
  asAdmin()
  load().changes[0].change.status = 'PENDING_EFFECTIVE'
}
const PAIR_BODY: ParamPairSubmitRequest = { kValue: '8', minBackfillBatchValue: '8', reason: '样本增加以后收紧格子阈值，最小回补批量同步调大。', effectiveMode: 'ON_APPROVAL' }
/** 原型的示例数据里有 4 条变更，之后提交的第一张变更单：主的一条是第 5 条，另一条是第 6 条 */
const PAIR_LEAD_ID = '7410000000000000005'
const PAIR_COMPANION_ID = '7410000000000000006'
/** 已经有一张自己提交的、待复核的两项一起改 */
const withOwnPair = (body: ParamPairSubmitRequest = PAIR_BODY): void => {
  asAdmin()
  const st = load()
  st.me = proto<string>('STP.PORTALS.admin.user')
  submitPair(st, body)
}
/** 已经有一张别人提交的、待复核的两项一起改 */
const withOthersPair = (body: ParamPairSubmitRequest = PAIR_BODY): void => {
  withOwnPair(body)
  setParamMockSubmitter(PAIR_LEAD_ID, '吴靖')
}

export function paramsMocks(mocks: MockRegistry<OperationTypes>): void {
  mocks.define('listParamChangeTypes', {
    handler() {
      requireAdmin()
      const types: ParamChangeType[] = [{ paramType: PARAM_TYPE, name: PARAM_TYPE_NAME, kind: 'KEY_VALUE', canSubmit: true, canReview: true }]
      return types
    },
    examples: [
      { name: '运营后台的人', before: asAdmin },
      { name: '没有登录', before: () => writeMockSession({ loggedIn: false }), error: 1101 },
      { name: '不是运营后台的人', before: () => writeMockSession({ loggedIn: true, portal: 'upstream' }), error: 1102 },
    ],
  })

  mocks.define('listParams', {
    handler({ params }) {
      const st = requireAdmin()
      const items = registeredParams(st).filter((p) => !UNLISTED.has(p.id)).map((p) => toItem(st, p)).filter((i) => !params.group || i.group === params.group)
      return { revision: PROTO_VERSION + st.activated, items }
    },
    examples: [
      { name: '全部参数', before: asAdmin },
      { name: '只看价格参数', params: { group: 'PRICE' }, before: asAdmin },
      { name: '没有登录', before: () => writeMockSession({ loggedIn: false }), error: 1101 },
    ],
  })

  mocks.define('getParamObject', {
    handler({ params }) {
      const st = requireAdmin()
      const item = toItem(st, paramOf(st, params.paramType, params.objectKey))
      const object: ParamObject = { paramType: PARAM_TYPE, objectKey: item.code, objectName: item.name, versionNo: item.versionNo, value: item.value, valueLabel: item.valueLabel }
      if (item.effectiveFrom) object.effectiveFrom = item.effectiveFrom
      if (item.inFlight) object.inFlight = item.inFlight
      return object
    },
    examples: [
      { name: '改过的参数', params: KNOWN_PARAM, before: asAdmin },
      { name: '有待复核变更的参数', params: { paramType: PARAM_TYPE, objectKey: 'price.finestTime' }, before: asAdmin },
      { name: '没有这个参数', params: { paramType: PARAM_TYPE, objectKey: 'no.such' }, before: asAdmin, error: 3530 },
    ],
  })

  mocks.define('listParamVersions', {
    handler({ params }) {
      const st = requireAdmin()
      const code = REGISTERED[paramOf(st, params.paramType, params.objectKey).id].code
      return st.changes
        .filter((d) => d.change.objectKey === code && (d.change.status === 'EFFECTIVE' || d.change.status === 'SUPERSEDED'))
        .map((d): ParamVersion => ({ versionNo: d.change.versionNo ?? 1, value: d.afterValue, valueLabel: d.change.afterLabel, status: d.change.status, effectiveFrom: d.change.activatedAt ?? d.change.submittedAt, changeId: d.change.changeId, changeNo: d.change.changeNo, ...(d.change.supersededAt ? { supersededAt: d.change.supersededAt } : {}), ...(d.change.pair ? { pair: d.change.pair } : {}), ...(d.change.impact ? { impact: d.change.impact } : {}) }))
    },
    examples: [
      { name: '生效过一次的参数', params: KNOWN_PARAM, before: asAdmin },
      { name: '没有改过的参数', params: { paramType: PARAM_TYPE, objectKey: 'disclosure.k' }, before: asAdmin },
      {
        name: '两项一起改生效以后的最小回补批量',
        params: { paramType: PARAM_TYPE, objectKey: 'disclosure.minBackfillBatch' },
        before: () => {
          withOthersPair()
          const st = load()
          st.changes.filter((d) => d.change.pair).forEach((d) => activate(st, d))
          relink(membersOf(st, changeOf(st, PAIR_LEAD_ID)))
        },
      },
    ],
  })

  mocks.define('listParamChanges', {
    handler({ params }) {
      const st = requireAdmin()
      const items = st.changes
        .map((d) => d.change)
        .filter((c) => !params.paramType || c.paramType === params.paramType)
        .filter((c) => !params.objectKey || c.objectKey === params.objectKey)
        .filter((c) => !params.status || c.status === params.status)
        .filter((c) => params.scope !== 'TO_REVIEW' || c.canApprove)
        .filter((c) => params.scope !== 'MINE' || c.submittedByMe)
      return { items }
    },
    examples: [
      { name: '全部变更记录', before: asAdmin },
      { name: '待我复核', params: { scope: 'TO_REVIEW' }, before: asAdmin },
      { name: '我提交的、已驳回的', params: { scope: 'MINE', status: 'REJECTED' }, before: asAdmin },
    ],
  })

  mocks.define('getParamChange', {
    handler({ params }) {
      return changeOf(requireAdmin(), params.changeId)
    },
    examples: [
      { name: '待复核的变更', params: { changeId: FIRST_PENDING_ID }, before: asAdmin },
      { name: '没有这条变更', params: { changeId: '1' }, before: asAdmin, error: 3101 },
    ],
  })

  mocks.define('submitParamChange', {
    handler({ body }) {
      const st = requireAdmin()
      const p = paramOf(st, body.paramType, body.objectKey)
      /* 检查的先后照后端（ParamChangeService.submit）：原因、取值、和现行值相同、生效时间、公告天数、在途互斥、参数之间的约束 */
      if (!body.reason?.trim()) throw mockError(2002, '请填写变更原因')
      const reg = REGISTERED[p.id]
      if (reg.type === 'INTEGER') {
        const value = Number(body.value)
        if (!/^\d+$/.test(body.value) || (p.min !== undefined && value < p.min) || (p.max !== undefined && value > p.max)) throw mockError(2530, `${p.name}要填 ${p.min} 到 ${p.max} 之间的整数`)
      }
      const shown = reg.choices ? (p.opts ?? [])[reg.choices.indexOf(body.value)] : body.value
      if (shown === undefined) throw mockError(2530, '取值不在可选的范围内')
      if (body.value === valueOf(p, p.v)) throw mockError(3532, '新的取值和现行的取值相同', 409)
      const direction = submitDirection(p, body.value)
      const effectiveAt = submitEffectiveAt(body.effectiveMode, body.effectiveAt)
      const announceDays = submitAnnounceDays(direction, body.announceDays, effectiveAt)
      if (inFlightOf(st, body.objectKey)) throw mockError(3531, '这个参数已有一条在途的变更，请先处理完再提交新的', 409)
      checkConstraints(st, p, Number(body.value))
      st.seq += 1
      const change: ParamChange = {
        changeId: String(7410000000000000000n + BigInt(st.seq)),
        changeNo: `CHG-${now().slice(0, 10).replaceAll('-', '')}-${String(st.seq).padStart(2, '0')}`,
        paramType: PARAM_TYPE,
        paramTypeName: PARAM_TYPE_NAME,
        objectKey: reg.code,
        objectName: p.name,
        status: 'IN_REVIEW',
        direction,
        beforeLabel: labelOf(p, p.v),
        afterLabel: labelOf(p, shown),
        reason: body.reason,
        effectiveMode: body.effectiveMode,
        announceDays,
        reviewRequired: true,
        submitterName: st.me,
        submittedAt: now(),
        submittedByMe: true,
        canApprove: false,
        canWithdraw: true,
        canCancel: false,
      }
      if (body.effectiveAt) change.effectiveAt = body.effectiveAt
      if (reg.code === WHOLE_PERIOD_CODE) change.impact = mockWholePeriodImpact(body.value as DisclosureWholePeriod)
      const detail: ParamChangeDetail = { change, beforeValue: valueOf(p, p.v), afterValue: body.value }
      st.changes.unshift(detail)
      return detail
    },
    examples: [
      { name: '收紧 k_价', body: { ...KNOWN_PARAM, value: '9', reason: '按法务意见收紧', effectiveMode: 'AT_TIME', effectiveAt: mockDayAfter(14), announceDays: 7 }, before: asAdmin },
      { name: '整周期的全平台默认值由旬改粗到月：变更单带着受影响的大类（示例数据里没有单独设的大类，是空清单）', body: { paramType: PARAM_TYPE, objectKey: WHOLE_PERIOD_CODE, value: 'MONTH', reason: '品名以下的查询先收到整月', effectiveMode: 'AT_TIME', effectiveAt: mockDayAfter(14), announceDays: 7 }, before: asAdmin },
      { name: '单独调大 k 被最小回补批量拦住，提示可以用两项一起改', body: { paramType: PARAM_TYPE, objectKey: 'disclosure.k', value: '6', reason: '按法务意见收紧', effectiveMode: 'ON_APPROVAL' }, before: asAdmin, error: 3533 },
      { name: '放宽的没有提前 7 天公告', body: { ...KNOWN_PARAM, value: '7', reason: '样本不足，申请放宽', effectiveMode: 'ON_APPROVAL', announceDays: 0 }, before: asAdmin, error: 2532 },
      { name: '生效时间已经过了', body: { ...KNOWN_PARAM, value: '9', reason: '按法务意见收紧', effectiveMode: 'AT_TIME', effectiveAt: mockDayAfter(-1) }, before: asAdmin, error: 2531 },
      { name: '取值超出范围', body: { ...KNOWN_PARAM, value: '51', reason: '按法务意见收紧', effectiveMode: 'ON_APPROVAL' }, before: asAdmin, error: 2530 },
      { name: '这个参数已有在途的变更', body: { paramType: PARAM_TYPE, objectKey: 'price.finestTime', value: 'WEEK', reason: '再收紧一档', effectiveMode: 'ON_APPROVAL' }, before: asAdmin, error: 3531 },
      { name: '没有填原因', body: { ...KNOWN_PARAM, value: '9', reason: ' ', effectiveMode: 'ON_APPROVAL' }, before: asAdmin, error: 2002 },
    ],
  })

  mocks.define('submitParamPairChange', {
    handler({ body }) {
      return submitPair(requireAdmin(), body)
    },
    examples: [
      { name: '默认值上把 k 和最小回补批量一起调到 8', body: PAIR_BODY, before: asAdmin },
      { name: '指定生效时间', body: { ...PAIR_BODY, kValue: '6', minBackfillBatchValue: '10', effectiveMode: 'AT_TIME', effectiveAt: mockDayAfter(14), announceDays: 7 }, before: asAdmin },
      { name: 'k 没有调大', body: { ...PAIR_BODY, kValue: '5' }, before: asAdmin, error: 3535 },
      { name: '最小回补批量没有变', body: { ...PAIR_BODY, kValue: '6', minBackfillBatchValue: '5' }, before: asAdmin, error: 3532 },
      { name: '最小回补批量调小了', body: { ...PAIR_BODY, kValue: '6', minBackfillBatchValue: '4' }, before: asAdmin, error: 3535 },
      { name: '最小回补批量小于新的 k', body: { ...PAIR_BODY, minBackfillBatchValue: '6' }, before: asAdmin, error: 3533 },
      { name: 'k 超过了 k_价', body: { ...PAIR_BODY, kValue: '9', minBackfillBatchValue: '9' }, before: asAdmin, error: 3533 },
      { name: '已经有一张在途的', body: { ...PAIR_BODY, kValue: '7', minBackfillBatchValue: '7' }, before: () => withOwnPair(), error: 3531 },
      { name: '没有填原因', body: { ...PAIR_BODY, reason: ' ' }, before: asAdmin, error: 2002 },
    ],
  })

  mocks.define('approveParamChange', {
    handler({ params, body }) {
      const st = requireAdmin()
      const d = changeOf(st, params.changeId)
      if (d.change.submittedByMe) throw mockError(1530, '提交人不能复核自己提交的变更', 403)
      requireStatus(d, 'IN_REVIEW', '复核')
      const members = membersOf(st, d)
      const reviewedAt = now()
      for (const m of members) {
        Object.assign(m.change, { status: 'PENDING_EFFECTIVE', reviewerName: st.me, reviewedAt })
        if (body?.comment) m.change.reviewComment = body.comment
        if (!m.change.effectiveAt) m.change.effectiveAt = reviewedAt
      }
      /* 复核通过后即生效的：在这一刻生效。两项一起改的两条一起（先最小回补批量、再 k），各留一个版本 */
      if (d.change.effectiveMode === 'ON_APPROVAL') [...members].reverse().forEach((m) => activate(st, m))
      members.forEach((m) => refresh(m, st.me))
      relink(members)
      return refresh(d, st.me)
    },
    examples: [
      { name: '复核通过别人提交的变更', params: { changeId: FIRST_PENDING_ID }, body: {}, before: asAdmin },
      { name: '复核自己提交的变更', params: { changeId: FIRST_PENDING_ID }, body: {}, before: asSubmitter, error: 1530 },
      { name: '复核通过别人提交的两项一起改，两条一起生效', params: { changeId: PAIR_LEAD_ID }, body: { comment: '同意' }, before: () => withOthersPair() },
      { name: '复核自己提交的两项一起改', params: { changeId: PAIR_COMPANION_ID }, body: {}, before: () => withOwnPair(), error: 1530 },
    ],
  })

  mocks.define('rejectParamChange', {
    handler({ params, body }) {
      const st = requireAdmin()
      const d = changeOf(st, params.changeId)
      if (!body.comment?.trim()) throw mockError(2002, '请填写驳回的意见')
      if (d.change.submittedByMe) throw mockError(1530, '提交人不能复核自己提交的变更', 403)
      requireStatus(d, 'IN_REVIEW', '复核')
      return moveAll(st, d, { status: 'REJECTED', reviewerName: st.me, reviewedAt: now(), reviewComment: body.comment })
    },
    examples: [
      { name: '驳回', params: { changeId: FIRST_PENDING_ID }, body: { comment: '延迟 3 天的依据不充分，请补充法务的书面意见。' }, before: asAdmin },
      { name: '没有填意见', params: { changeId: FIRST_PENDING_ID }, body: { comment: '' }, before: asAdmin, error: 2002 },
      { name: '驳回别人提交的两项一起改，两条一起驳回', params: { changeId: PAIR_COMPANION_ID }, body: { comment: '先不调。' }, before: () => withOthersPair() },
    ],
  })

  mocks.define('withdrawParamChange', {
    handler({ params }) {
      const st = requireAdmin()
      const d = changeOf(st, params.changeId)
      if (!d.change.submittedByMe) throw mockError(1102, '只有提交人能撤回')
      requireStatus(d, 'IN_REVIEW', '撤回')
      return moveAll(st, d, { status: 'WITHDRAWN', withdrawnByName: st.me, withdrawnAt: now() })
    },
    examples: [
      { name: '提交人撤回', params: { changeId: FIRST_PENDING_ID }, before: asSubmitter },
      { name: '不是提交人', params: { changeId: FIRST_PENDING_ID }, before: asAdmin, error: 1102 },
      { name: '提交人撤回两项一起改，两条一起撤回', params: { changeId: PAIR_LEAD_ID }, before: () => withOwnPair() },
    ],
  })

  mocks.define('cancelParamChange', {
    handler({ params, body }) {
      const st = requireAdmin()
      const d = changeOf(st, params.changeId)
      if (!body.reason?.trim()) throw mockError(2002, '请填写撤销的原因')
      requireStatus(d, 'PENDING_EFFECTIVE', '撤销')
      return moveAll(st, d, { status: 'WITHDRAWN', withdrawnByName: st.me, withdrawnAt: now(), withdrawReason: body.reason })
    },
    examples: [
      { name: '生效前撤销', params: { changeId: FIRST_PENDING_ID }, body: { reason: '法务意见有调整，先撤销。' }, before: afterApproval },
      { name: '还在待复核的不能撤销', params: { changeId: FIRST_PENDING_ID }, body: { reason: '先撤销' }, before: asAdmin, error: 3102 },
      {
        name: '生效前撤销两项一起改，两条一起撤销',
        params: { changeId: PAIR_COMPANION_ID },
        body: { reason: '样本的口径还要再核一遍，先撤销。' },
        before: () => {
          withOwnPair({ ...PAIR_BODY, effectiveMode: 'AT_TIME', effectiveAt: mockDayAfter(14) })
          load().changes.filter((d) => d.change.pair).forEach((d) => (d.change.status = 'PENDING_EFFECTIVE'))
        },
      },
    ],
  })
}
