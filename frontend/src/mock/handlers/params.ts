/* 参数中心与双人复核的 mock（T-M0-12；T-M4-15 第二步跟上了后端 2026-12-03 的流程：生效前撤销要另一人复核）。
 * 示例数据是原型的“防反推参数”页（docs/prototype/admin/privacy-params.html）用的那些：页面里的参数清单、待复核的变更、变更记录、示例人员。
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
 * - 原型变更记录里的“初始参数集上线”“价格类参数首次配置”“新增三项量指标参数”是一次配置很多项，后端一条变更只改一个对象，这三条不返回；
 * - 谁在操作：原型右上角可以切换“当前操作人”（林若彤 运营主管，只读；吴靖 安全审计员、周明轩 超级管理员，能操作；财务、法务没有权限）。
 *   这里按开发会话里选的运营后台角色对到这三个人（运营是林若彤，安全审计员是吴靖，超级管理员是周明轩，别的角色没有防反推参数的权限），
 *   和后端一样按权限表回答 canSubmit、canApprove、canWithdraw、canCancel、canReviewCancel，没有权限的操作 1102；
 * - 时间：原型把“今天”写死成 2026-11-24，这里用真实的今天。那条待复核的示例变更的提交时间、生效时间换成离今天同样远的日子，
 *   生效时间再往后挪 3 天留给复核：不挪的话公告发出日就是今天 0 时，和后端一样会因为过了公告发出日而复核不了（3534）；
 * - 改过的数据存在 sessionStorage 里：刷新页面还在，在开发会话面板里换一个角色就是换一个人来复核；关掉标签页（或调 resetParamMocks）回到示例数据。
 * 规则照后端的写（backend/README.md“参数中心与双人复核”），先后和提示也照它：
 * - 提前公告：收紧类默认 7 天、可以关闭、关闭必须填原因（2533）；放宽类和说不清方向的至少 7 天、不能关闭（2532）；天数 1 到 60，填 0 是 2003；
 *   公告排在“生效时间减提前天数”那天发出，到了那天才算发出（announced）；复核拖过了这一天的不能通过（3534）；
 * - 在途互斥（3531）：待复核、待生效、撤销待复核都算在途，提示按在途那一条的状态说该怎么办；
 * - 生效前撤销是“申请撤销（撤销待复核）→ 申请人以外的另一人复核通过（已撤回）或驳回（回到待生效）”，申请人复核自己的申请 1530；
 * - 一起改（submitParamPairChange）：k 加 k_价、最小回补批量中的一项或两项，一张变更单一个申请编号，是连在一起的两条或三条变更，
 *   复核、驳回、撤回、申请撤销、复核撤销对哪一条做都是整张单一起；
 * - 复核通过后即生效的变更在复核通过时就生效（后端是生效任务在半分钟以内做这一步）；指定了生效时间的，到了时间以后的下一次请求里生效，
 *   撤销待复核的到了生效时间照常生效、撤销申请随之关闭。 */
import type {
  DisclosureNoticeItem,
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
  { id: 'k', g: 'vol', name: '单元格最小贡献企业数', code: 'k', type: 'num', v: 5, def: 5, unit: ' 家', min: 3, max: 50, loose: 'down', desc: '单元格贡献企业数低于 k 时屏蔽（PV-02）。销量与库存分别判定。不得高于 k_价和最小回补批量；要调大到越过它们，用“一起改”。' },
  { id: 'dom1', g: 'vol', name: '优势度 1', code: '最大一家占比上限', type: 'num', v: 50, def: 50, unit: '%', min: 20, max: 90, step: 5, loose: 'up', desc: '单元格内最大一家企业的占比超过该值时屏蔽（PV-03）。库存按库存吨位计算。' },
  { id: 'dom2', g: 'vol', name: '优势度 2', code: '前两家合计占比上限', type: 'num', v: 80, def: 80, unit: '%', min: 30, max: 95, step: 5, loose: 'up', desc: '单元格内前两家企业合计占比超过该值时屏蔽（PV-03）。' },
  { id: 'time', g: 'vol', name: '最细时间粒度', code: '量指标', type: 'select', v: '日（T+1）', def: '日（T+1）', opts: ['日（T+1）', '日（T+3）', '周', '旬', '月'], desc: '上游可查询的最细时间。日粒度本身须满足披露条件，否则该日只并入更长周期展示（PV-24）。' },
  { id: 'geo', g: 'vol', name: '最细地区粒度', code: '量指标', type: 'select', v: '地级市', def: '地级市', opts: ['地级市', '省'], desc: '上游可查询的最细地区层级。各品类可在此基础上单独调粗。' },
  { id: 'spec', g: 'vol', name: '最细规格粒度', code: '量指标', type: 'select', v: '规格段', def: '规格段', opts: ['规格段', '材质', '品名'], desc: '上游可查询的最细规格层级。满足门槛时可到单规格；与品类标准化深度挂钩。' },
  { id: 'roundTon', g: 'vol', name: '吨位取整', code: '数值修约', type: 'select', v: '取整到 1 吨', def: '取整到 1 吨', opts: ['取整到 1 吨', '取整到 10 吨', '取整到 100 吨'], desc: '展示与导出的吨位精度，降低用多次查询做精确差分的可行性（PV-25）。' },
  { id: 'bands', g: 'vol', name: '企业数展示区间', code: '贡献企业数', type: 'text', v: '5–9、10–19、20–49、50+', def: '5–9、10–19、20–49、50+', desc: '单元格贡献企业数只以区间展示，不展示精确家数与企业名称。' },
  { id: 'freq', g: 'vol', name: '池变更频率', code: '数据池调整', type: 'select', v: '每自然月 1 次，下一周期生效', def: '每自然月 1 次，下一周期生效', opts: ['每自然月 1 次，下一周期生效', '每季度 1 次，下一周期生效'], desc: '数据池调整按周期集中生效，周期内不可反复调整（PV-35）；成员按日期版本化，变更不重算历史。' },
  { id: 'replace', g: 'vol', name: '替换比例上限', code: '每周期，占在用名额', type: 'num', v: 20, def: 20, unit: '%', min: 5, max: 50, step: 5, loose: 'up', desc: '防止用“轮换”方式低成本遍历全部企业。冻结名额的免费替换不占额度（D-16）。', last: { t: '2026-09-22 16:40', by: '周明轩', rv: '吴靖' } },
  { id: 'batch', g: 'vol', name: '最小变更批量', code: '历史重算门槛', type: 'num', v: 10, def: 10, unit: ' 家', min: 5, max: 50, loose: 'down', desc: '新旧成员差集企业数不低于该值且差集整体满足优势度门槛时，才允许按新成员重算历史（PV-33）。' },
  { id: 'whole', g: 'vol', name: '品名以下查询的整周期', code: '按大类配置', type: 'select', v: '全部大类旬', def: '全部大类旬', opts: ['全部大类旬', '全部大类月', '全部大类季'], desc: '品名以下（规格级）的查询、看板、导出、定时发送和拉取接口，时间范围的起止只能选整周期（PV-133）。当前所有大类都按旬：起止落在整旬的边界上，也可以选整月、整季、整年；不能配到日，也不提供周。各大类的取值见下方“分品类披露粒度”。当期没有结束的周期不能选，跨多个周期的范围逐个周期判定。', last: { t: '2026-11-17 15:46', by: '吴靖', rv: '周明轩' } },
  { id: 'bfCycle', g: 'vol', name: '回补生效周期', code: '归一回补', type: 'select', v: '每旬 1 次，每旬首日（1 日、11 日、21 日）', def: '每旬 1 次，每旬首日（1 日、11 日、21 日）', opts: ['每旬 1 次，每旬首日（1 日、11 日、21 日）', '每自然月 1 次，每月 1 日', '每季度 1 次，每季度首月 1 日'], desc: '规格归一引起的历史回补不是处理一条回补一条，在回补生效日集中生效（PV-134）。生效日取整周期的首日：每旬 1 次时是每月 1 日、11 日、21 日。批次在全品类主数据工作台的“归一回补批次”里查看，没有提前回补、强制回补的入口。', last: { t: '2026-11-17 15:46', by: '吴靖', rv: '周明轩' } },
  { id: 'bfBatch', g: 'vol', name: '最小回补批量', code: '归一回补门槛', type: 'num', v: 5, def: 5, unit: ' 家', min: 5, max: 50, loose: 'down', desc: '一个历史格子里，本次待回补的数据涉及的企业数不少于该值，并且这部分数据整体满足优势度门槛，才回补；没达到的留到以后的回补生效日（PV-134）。当前等于格子阈值 k，不得小于 k：取值下限是 5，改成小于 k 的值提交时会被拦住。可以和 k 在一张变更单里一起调大（“一起改”），约束不变。', last: { t: '2026-11-17 15:46', by: '吴靖', rv: '周明轩' } },
  { id: 'kPrice', g: 'price', name: '价格单元格最小有价企业数', code: 'k_价', type: 'num', v: 8, def: 8, unit: ' 家', min: 3, max: 50, loose: 'down', desc: '只统计上传了价格且同意参与披露的企业，有价企业数低于 k_价时价格屏蔽（PV-50）。不得低于 k。可以和 k 在一张变更单里一起调大（“一起改”），约束不变。', last: { t: '2026-10-13 17:05', by: '吴靖', rv: '周明轩' } },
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
  { id: 'CHG-20261117-01', name: '新增三项量指标参数（整周期、回补生效周期、最小回补批量）', from: '', to: '品名以下查询的整周期：全部大类旬；回补生效周期：每旬 1 次，每旬首日（1 日、11 日、21 日）；最小回补批量：5 家（等于 k）', reason: '管材、板材不分段以后，补上跨地区层级、任意起止时间、历史回补前后三处相减的途径；取值已由业务方确认。属于收紧。', by: '吴靖', t: '2026-11-17 10:20', rv: '周明轩', rvT: '2026-11-17 15:46', effMode: 'date', eff: '2026-11-24', notice: true, days: 7, status: '已生效' },
  { id: 'CHG-20261013-01', name: '价格单元格最小有价企业数（k_价）', from: '6 家', to: '8 家', reason: '与待确认事项 N-03 的建议值对齐，在价格功能联调前收紧。', by: '吴靖', t: '2026-10-13 15:20', rv: '周明轩', rvT: '2026-10-13 17:05', effMode: 'date', eff: '2026-10-21', notice: true, days: 7, status: '已生效' },
  { id: 'CHG-20260922-01', name: '替换比例上限', from: '25%', to: '20%', reason: '按 D-16 建议值执行，降低通过轮换遍历企业的可行性。', by: '周明轩', t: '2026-09-22 14:10', rv: '吴靖', rvT: '2026-09-22 16:40', effMode: 'date', eff: '2026-10-01', notice: true, days: 7, status: '已生效' },
  { id: 'CHG-20260918-02', name: '优势度 2', from: '80%', to: '85%', reason: '部分上游反馈管材品类屏蔽率偏高，申请放宽。', rejectReason: '放宽优势度会降低对头部企业的保护；屏蔽率应通过扩大样本或调粗披露粒度解决。', by: '周明轩', t: '2026-09-18 10:26', rv: '吴靖', rvT: '2026-09-18 11:52', effMode: 'date', eff: '—', notice: true, days: 7, status: '已驳回' },
  { id: 'CHG-20260520-01', name: '价格类参数首次配置', from: '', to: '新增 8 项价格类参数，按待确认事项 N-03 的建议值配置（其中 k_价初始为 6 家）', reason: '下游价格上传功能上线前配置；上游价格功能闸口保持关闭。', by: '吴靖', t: '2026-05-20 10:00', rv: '周明轩', rvT: '2026-05-21 15:30', effMode: 'date', eff: '2026-06-01', notice: true, days: 7, status: '已生效' },
  { id: 'CHG-20250620-01', name: '初始参数集上线', from: '', to: '12 项量指标参数按需求文档建议默认值配置（其中替换比例上限初始为 25%）', reason: '板块一期上线初始配置。', by: '吴靖', t: '2025-06-20 10:00', rv: '周明轩', rvT: '2025-06-20 16:10', effMode: 'date', eff: '2025-07-01', notice: false, days: 0, status: '已生效' },
]

/** 原型页面脚本里的示例人员（STAFF）：谁能操作（op）、谁只读（ro）、谁没有权限（none），原样转写 */
export const PROTO_STAFF: { n: string; r: string; perm: 'op' | 'ro' | 'none'; note?: string }[] = [
  { n: '林若彤', r: '运营主管', perm: 'ro' },
  { n: '吴靖', r: '安全审计员', perm: 'op' },
  { n: '周明轩', r: '超级管理员', perm: 'op' },
  { n: '何志远', r: '财务', perm: 'none', note: '权限表里财务对防反推参数没有权限，正式系统里看不到这个页面。' },
  { n: '唐蕾', r: '法务', perm: 'none', note: '平台运营后台的权限表里没有“法务”这个角色，也就没有防反推参数的权限。' },
]

/** 原型页面脚本里的当前操作人（data 的 me）和参数版本（data 的 ver） */
export const PROTO_ME = '林若彤'
export const PROTO_VERSION = 3

const DAY_MS = 24 * 3600 * 1000
const BEIJING_MS = 8 * 3600 * 1000

/** 一个时刻写成接口里的样子（北京时间） */
const iso = (ms: number): string => `${new Date(ms + BEIJING_MS).toISOString().slice(0, 19)}+08:00`
const now = (): string => iso(Date.now())
const at = (text: string): string => (text.length === 10 ? `${text}T00:00:00+08:00` : `${text.replace(' ', 'T')}:00+08:00`)

/** 北京时间今天之后第几天的 0 时，写成接口要的时刻。例子里的生效时间都相对今天算，免得日子一过例子就不成立 */
export function mockDayAfter(days: number): string {
  return `${iso(Date.now() + days * DAY_MS).slice(0, 10)}T00:00:00+08:00`
}

/** 那条待复核的示例变更的生效时间比原型再晚这么多天：留给复核的时间。不留的话公告发出日就是今天 0 时，和后端一样复核不了（3534） */
export const MOCK_REVIEW_MARGIN_DAYS = 3

/** 原型里写死的日子（原型的“今天”是 M.TODAY）换成离真实的今天同样远的那一天；时分照原样 */
function shifted(text: string, extraDays: number): string {
  const days = Math.round((Date.parse(`${text.slice(0, 10)}T00:00:00Z`) - Date.parse(`${proto<string>('M.TODAY')}T00:00:00Z`)) / DAY_MS) + extraDays
  return `${mockDayAfter(days).slice(0, 10)}T${text.length === 10 ? '00:00' : text.slice(11)}:00+08:00`
}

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

/* ---------- 谁在操作 ---------- */

type Perm = 'op' | 'ro' | 'none'

interface Operator {
  name: string
  perm: Perm
}

/** 开发会话存在 localStorage 里的键和它默认的运营后台角色（src/session/dev/dev-source.ts 的 DEV_SESSION_KEY、DEV_STATE_DEFAULT） */
const DEV_SESSION_KEY = 'stp-dev-session'
const DEV_DEFAULT_ROLE = 'OP_OPERATOR'
/** 运营后台的角色对到原型的哪个示例人员：原型的“运营主管”按权限表的“运营”，只读 */
const ROLE_STAFF: Record<string, string> = { OP_OPERATOR: '林若彤', OP_AUDITOR: '吴靖', OP_SUPER: '周明轩' }

let operatorOverride: string | null = null

/** 指定现在是原型的哪个示例人员在操作（示例和测试用）；给 null 回到“按开发会话的角色” */
export function setParamMockOperator(name: string | null): void {
  operatorOverride = name
}

function operator(): Operator {
  let name = operatorOverride
  if (name === null) {
    let role = DEV_DEFAULT_ROLE
    try {
      const dev = JSON.parse(window.localStorage.getItem(DEV_SESSION_KEY) ?? 'null') as { role?: { admin?: unknown } } | null
      if (typeof dev?.role?.admin === 'string') role = dev.role.admin
    } catch {
      /* 存的东西读不出来：按默认的角色 */
    }
    name = ROLE_STAFF[role] ?? ''
  }
  return { name, perm: PROTO_STAFF.find((s) => s.n === name)?.perm ?? 'none' }
}

/* ---------- 数据 ---------- */

interface MockState {
  params: ProtoParam[]
  changes: ParamChangeDetail[]
  /** 变更标识用到第几个 */
  seq: number
  /** 这一轮里生效了几条变更：修订号跟着变大（后端的修订号是各参数版本号之和） */
  activated: number
}

interface Ctx {
  st: MockState
  who: Operator
}

/** 改过的数据存在 sessionStorage 里的键 */
export const PARAM_MOCK_STORE_KEY = 'stp-mock-params'
const ID_BASE = 7410000000000000000n
const IN_FLIGHT: ParamChangeStatus[] = ['IN_REVIEW', 'PENDING_EFFECTIVE', 'CANCEL_REVIEW']
const CANCEL_CLOSED_NOTE = '变更已按原定时间生效，撤销申请关闭'

let state: MockState | null = null

function toChange(c: ProtoChange, params: ProtoParam[], index: number): ParamChangeDetail | null {
  const p = params.find((x) => x.id === (c.pid ?? HISTORY_PARAM[c.name]))
  if (!p || !REGISTERED[p.id]) return null
  const status: ParamChangeStatus = c.status ? (STATUS_FROM_PROTO[c.status] ?? 'EFFECTIVE') : 'IN_REVIEW'
  const waiting = status === 'IN_REVIEW'
  const change: ParamChange = {
    changeId: String(ID_BASE + BigInt(index)),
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
    submittedAt: waiting ? shifted(c.t, 0) : at(c.t),
    submittedByMe: false,
    canApprove: false,
    canWithdraw: false,
    canCancel: false,
    announceOff: false,
    canReviewCancel: false,
  }
  if (c.from) change.beforeLabel = c.from
  if (/^\d{4}-/.test(c.eff)) change.effectiveAt = waiting ? shifted(c.eff, MOCK_REVIEW_MARGIN_DAYS) : at(c.eff)
  if (c.rv) change.reviewerName = c.rv
  if (c.rvT) change.reviewedAt = at(c.rvT)
  if (c.rejectReason) change.reviewComment = c.rejectReason
  if (change.announceDays > 0 && change.effectiveAt) {
    change.announcePlannedAt = iso(Date.parse(change.effectiveAt) - change.announceDays * DAY_MS)
    change.announced = status === 'EFFECTIVE'
    if (change.announced) change.announcedAt = change.announcePlannedAt
  }
  if (status === 'EFFECTIVE') {
    change.activatedAt = change.effectiveAt
    change.versionNo = 1
  }
  const detail: ParamChangeDetail = { change, afterValue: valueOf(p, c.pid ? c.to : parseFloat(c.to)) }
  if (c.from) detail.beforeValue = valueOf(p, c.pid ? c.from : parseFloat(c.from))
  return detail
}

/** 按状态和是谁在看，重算“是不是我提交的”和四个“能不能” */
function refresh(detail: ParamChangeDetail, who: Operator): ParamChangeDetail {
  const c = detail.change
  const op = who.perm === 'op'
  c.submittedByMe = c.submitterName === who.name
  c.canApprove = op && c.status === 'IN_REVIEW' && !c.submittedByMe
  c.canWithdraw = op && c.status === 'IN_REVIEW' && c.submittedByMe
  c.canCancel = op && c.status === 'PENDING_EFFECTIVE'
  c.canReviewCancel = op && c.status === 'CANCEL_REVIEW' && c.cancelApplicantName !== who.name
  return detail
}

function load(): MockState {
  if (state) return state
  try {
    const kept = window.sessionStorage.getItem(PARAM_MOCK_STORE_KEY)
    if (kept) {
      state = JSON.parse(kept) as MockState
      return state
    }
  } catch {
    /* 存的东西读不出来：回到示例数据 */
  }
  const params = PROTO_PARAMS.map((p) => ({ ...p }))
  const changes = [...PROTO_PENDING, ...PROTO_HISTORY].map((c, i) => toChange(c, params, i + 1)).filter((c): c is ParamChangeDetail => c !== null)
  state = { params, changes, seq: changes.length, activated: 0 }
  return state
}

function save(st: MockState): void {
  try {
    window.sessionStorage.setItem(PARAM_MOCK_STORE_KEY, JSON.stringify(st))
  } catch {
    /* 存不进去不影响这一次的回答 */
  }
}

/** 回到原型的初始数据，操作人回到“按开发会话的角色”。给示例和测试用 */
export function resetParamMocks(): void {
  state = null
  operatorOverride = null
  try {
    window.sessionStorage.removeItem(PARAM_MOCK_STORE_KEY)
  } catch {
    /* 没有可清的 */
  }
}

/** 把一条变更所在的变更单的提交人改成另一个人（示例和测试用） */
export function setParamMockSubmitter(changeId: string, name: string): void {
  const st = load()
  membersOf(st, changeOf(st, changeId)).forEach((d) => (d.change.submitterName = name))
  save(st)
}

/** 进一个接口：登录没有、是不是运营后台的人、对防反推参数有没有要的权限；顺手把到了时间的事办掉。
 * read：列表类的，不拒绝（别的页面也经这几个接口）；object：看一个对象或一条变更；operate：提交、复核、撤回、撤销。
 * 参数列表照后端按参数所属的功能过滤：这里登记的参数都属于“防反推参数”这一项功能，没有这项权限的人（主数据管理员、
 * 数据质量专员、财务）一项也拿不到（业务方 2026-12-03 确认，OQ-466）；地区与仓库页面写 k 的数值不经这里，
 * 经 getDisclosureNotice（已向下游公示的当前值，业务方 2026-12-04 修订 OQ-466）。
 * 后端在一项也看不到时回 1102；这里回空列表，因为别的页面的 mock 经这个接口加自己的参数。变更记录对没有权限的人是空的。
 * 按变更标识进来的（changeId）：照后端的次序，先找这条变更（没有就是 3101），再判权限——权限是按变更的对象判的。
 * 非钢材下游准入页的 mock 把不是它的变更交回这里，不认识的标识要回 3101。 */
function enter(need: 'read' | 'object' | 'operate', changeId?: string): Ctx {
  const s = readMockSession()
  if (!s.loggedIn) throw mockError(1101, '未登录或登录已失效，请重新登录')
  if (s.portal !== 'admin') throw mockError(1102, '没有权限执行这个操作')
  const who = operator()
  const st = load()
  if (changeId !== undefined) changeOf(st, changeId)
  if ((need === 'object' && who.perm === 'none') || (need === 'operate' && who.perm !== 'op')) throw mockError(1102, '没有权限执行这个操作')
  settle(st)
  st.changes.forEach((c) => refresh(c, who))
  return { st, who }
}

/** 出一个接口：重算各条变更的“能不能”，把数据存下来 */
function leave<T>(ctx: Ctx, result: T): T {
  ctx.st.changes.forEach((c) => refresh(c, ctx.who))
  save(ctx.st)
  return result
}

function inFlightChange(st: MockState, code: string): ParamChangeDetail | undefined {
  return st.changes.find((x) => x.change.objectKey === code && IN_FLIGHT.includes(x.change.status))
}

function inFlightOf(st: MockState, code: string): ParamInFlight | undefined {
  const d = inFlightChange(st, code)
  if (!d) return undefined
  const f: ParamInFlight = { changeId: d.change.changeId, changeNo: d.change.changeNo, status: d.change.status, afterValue: d.afterValue, afterLabel: d.change.afterLabel, submittedByMe: d.change.submittedByMe }
  if (d.change.effectiveAt) f.effectiveAt = d.change.effectiveAt
  if (d.change.pair) f.pair = d.change.pair
  return f
}

/** 这个对象已有在途的变更时给提交的人看的话（后端 ParamChangeService.inFlightMessage）：待复核的等它处理完；待生效的要先撤销；撤销待复核的等撤销复核通过 */
function inFlightMessage(existing: ParamChange, name: string | null): string {
  const subject = name === null ? '这个对象' : `“${name}”`
  if (existing.status === 'PENDING_EFFECTIVE') return `${subject}已有一条复核通过、还没有生效的变更，要先撤销待生效的变更再重新提交`
  if (existing.status === 'CANCEL_REVIEW') return `${subject}已有一条复核通过、还没有生效的变更，它的撤销申请正在等另一人复核，撤销复核通过以后才能重新提交`
  return `${subject}已有一条待复核的变更，要等它复核通过并生效、被驳回或者撤回以后才能提交新的`
}

function toItem(ctx: Ctx, p: ProtoParam): ParamItem {
  const { st, who } = ctx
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
    canSubmit: who.perm === 'op',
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

/** 需求 DN-52 向下游公示的几项，次序照公示页；和后端 PublishedDisclosureParams 一致 */
/** 已向下游公示的二十项（需求 DN-52，V0.28 修订：透明账本“披露规则公示”画着的参数项都算，OQ-481），按账本的次序；和后端 PublishedDisclosureParams 一致。 */
const PUBLISHED = ['disclosure.nMin', 'disclosure.k', 'disclosure.dominance1', 'disclosure.dominance2',
  'disclosure.contributorBands', 'disclosure.tonnageRounding', 'disclosure.finestRegion', 'disclosure.finestTime', 'disclosure.poolChangeFrequency', 'trade.replaceRatioMax',
  'disclosure.backfillFrequency', 'disclosure.minBackfillBatch',
  'price.kPrice', 'price.dominance1', 'price.dominance2', 'price.otherBrandMinBrands', 'price.otherBrandMaxShare', 'price.rounding', 'price.coverageBands', 'price.finestTime']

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

function requireStatus(d: ParamChangeDetail, status: ParamChangeStatus): void {
  if (d.change.status !== status) throw mockError(3102, '当前状态不允许这个操作')
}

/* ---------- 提交时和后端一样的几条检查（OQ-287：mock 的规则向后端靠拢，不比后端松） ---------- */

/** 放宽披露的、说不清方向的变更至少提前公告的天数；收紧类默认的天数；天数的范围（后端 PlatformParams 里的同名常量） */
const LOOSEN_ANNOUNCE_MIN_DAYS = 7
const TIGHTEN_ANNOUNCE_DEFAULT_DAYS = 7
const ANNOUNCE_MIN_DAYS = 1
const ANNOUNCE_MAX_DAYS = 60
const MAX_EFFECTIVE_AHEAD_DAYS = 366

/** 参数之间的约束：前一个不能大于后一个（后端 PlatformParams.CONSTRAINTS，先后和提示都照它） */
const CONSTRAINTS: [string, string, string][] = [
  ['k', 'nMin', 'k 不能大于最小数据池企业数 N_min'],
  ['k', 'kPrice', '价格的最小有价企业数 k_价不能低于 k'],
  ['k', 'bfBatch', '最小回补批量不能小于 k'],
  ['dom1', 'dom2', '优势度 1 不能大于优势度 2'],
  ['pDom1', 'pDom2', '价格优势度 1 不能大于价格优势度 2'],
]
/** k 的单项变更被 k_价、最小回补批量拦住时，提示后面接的一句（后端 ParamPairChanges.SINGLE_K_HINT） */
const SINGLE_K_HINT = '。可以用“一起改”，在一张变更单里把 k 和 k_价、最小回补批量一起调大'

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
  const time = Date.parse(effectiveAt)
  if (Number.isNaN(time) || time <= Date.now()) throw mockError(2531, '生效时间要晚于现在')
  if (time > Date.now() + MAX_EFFECTIVE_AHEAD_DAYS * DAY_MS) throw mockError(2531, `生效时间最晚是 ${MAX_EFFECTIVE_AHEAD_DAYS} 天以后`)
  return time
}

interface Announce {
  days: number
  /** 关闭提前公告的原因；没有关闭的没有 */
  offReason?: string
  /** 公告的发出日：生效时间减提前天数 */
  plannedAt?: string
}

/** 提前公告（后端 ParamChangeService.announce，先后和提示都照它）：收紧类默认 7 天、可以关闭、关闭要填原因；
 * 放宽类和说不清方向的至少 7 天、不能关闭；天数 1 到 60，没有“填 0 当作关闭”；开着公告要指定生效时间，并且离现在不少于这么多天 */
function submitAnnounce(direction: ParamChangeDirection, body: { announceDays?: number; announceOff?: boolean; announceOffReason?: string }, effectiveAt: number | null): Announce {
  const required = direction === 'TIGHTEN' ? 0 : LOOSEN_ANNOUNCE_MIN_DAYS
  const reasonGiven = !!body.announceOffReason?.trim()
  if (body.announceOff === true) {
    if (required > 0) throw mockError(2532, `只有收紧类的变更可以关闭提前公告，这条变更至少要提前 ${required} 天公告`)
    if (body.announceDays !== undefined && body.announceDays !== null) throw mockError(2003, '关闭了提前公告，公告天数不用填')
    if (!reasonGiven) throw mockError(2533, '关闭提前公告要填写原因')
    return { days: 0, offReason: body.announceOffReason!.trim() }
  }
  const days = body.announceDays ?? (required > 0 ? required : TIGHTEN_ANNOUNCE_DEFAULT_DAYS)
  if (!Number.isInteger(days) || days < ANNOUNCE_MIN_DAYS || days > ANNOUNCE_MAX_DAYS) {
    throw mockError(2003, `提前公告的天数要在 ${ANNOUNCE_MIN_DAYS} 到 ${ANNOUNCE_MAX_DAYS} 之间；不提前公告的要关闭提前公告并填写原因，不是把天数填成 0`)
  }
  if (reasonGiven) throw mockError(2003, '提前公告没有关闭，关闭公告的原因不用填')
  if (days < required) throw mockError(2532, `这条变更至少要提前 ${required} 天公告`)
  if (effectiveAt === null) throw mockError(2531, '要提前公告的变更须指定生效时间')
  if (effectiveAt < Date.now() + days * DAY_MS) throw mockError(2531, `生效时间要在 ${days} 天的公告期之后`)
  return { days, plannedAt: iso(effectiveAt - days * DAY_MS) }
}

/** 一组新值（参数的原型标识 → 新值）是不是满足参数之间的约束：单上有的用单上的新值，没有的用它现行的值和在途的值，哪个都要满足。
 * hint：k 的单项变更被 k_价、最小回补批量拦住、而对方没有在途的变更时，提示后面接一句可以用一起改 */
function checkConstraints(st: MockState, values: Record<string, number>, hint: boolean): void {
  const params = registeredParams(st)
  const side = (id: string): number[] => {
    if (values[id] !== undefined) return [values[id]]
    const flight = inFlightChange(st, REGISTERED[id].code)
    return [Number(params.find((x) => x.id === id)!.v), ...(flight ? [Number(flight.afterValue)] : [])]
  }
  for (const [lower, upper, message] of CONSTRAINTS) {
    if (values[lower] === undefined && values[upper] === undefined) continue
    const uppers = side(upper)
    if (!side(lower).some((l) => uppers.some((u) => l > u))) continue
    const pairable = hint && lower === PAIR_LEAD && PAIR_COMPANIONS.includes(upper) && !inFlightChange(st, REGISTERED[upper].code)
    throw mockError(3533, pairable ? message + SINGLE_K_HINT : message, 409)
  }
}

/** 申请编号：前缀-日期-当日序号，序号是当日已经用掉的编号个数加一（一张一起改的变更单只占一个） */
function nextChangeNo(st: MockState, submittedAt: string): string {
  const prefix = `CHG-${submittedAt.slice(0, 10).replaceAll('-', '')}-`
  const used = new Set(st.changes.map((d) => d.change.changeNo).filter((no) => no.startsWith(prefix)))
  let n = used.size + 1
  while (used.has(prefix + String(n).padStart(2, '0'))) n++
  return prefix + String(n).padStart(2, '0')
}

interface SubmitCommon {
  reason: string
  effectiveMode: ParamChange['effectiveMode']
  effectiveAt?: string
}

function draft(ctx: Ctx, p: ProtoParam, value: string, shown: number | string, direction: ParamChangeDirection, common: SubmitCommon, announce: Announce, changeNo: string, submittedAt: string): ParamChangeDetail {
  ctx.st.seq += 1
  const change: ParamChange = {
    changeId: String(ID_BASE + BigInt(ctx.st.seq)),
    changeNo,
    paramType: PARAM_TYPE,
    paramTypeName: PARAM_TYPE_NAME,
    objectKey: REGISTERED[p.id].code,
    objectName: p.name,
    status: 'IN_REVIEW',
    direction,
    beforeLabel: labelOf(p, p.v),
    afterLabel: labelOf(p, shown),
    reason: common.reason,
    effectiveMode: common.effectiveMode,
    announceDays: announce.days,
    reviewRequired: true,
    submitterName: ctx.who.name,
    submittedAt,
    submittedByMe: true,
    canApprove: false,
    canWithdraw: true,
    canCancel: false,
    announceOff: announce.offReason !== undefined,
    canReviewCancel: false,
  }
  if (common.effectiveAt) change.effectiveAt = common.effectiveAt
  if (announce.offReason !== undefined) change.announceOffReason = announce.offReason
  if (announce.plannedAt) Object.assign(change, { announcePlannedAt: announce.plannedAt, announced: false })
  return { change, beforeValue: valueOf(p, p.v), afterValue: value }
}

/* ---------- 一起改：一张变更单是连在一起的两条或三条变更，一个申请编号；主的一条（格子阈值 k）在前，其余按 k_价、最小回补批量的顺序 ---------- */

const PAIR_LEAD = 'k'
const PAIR_COMPANIONS = ['kPrice', 'bfBatch']
const PAIR_ORDER = [PAIR_LEAD, ...PAIR_COMPANIONS].map((id) => REGISTERED[id].code)
const PAIR_ITEM_NAME: Record<string, string> = { k: '格子阈值 k', kPrice: 'k_价', bfBatch: '最小回补批量' }

/** 这条变更所在的变更单的全部变更（主的一条在前）；单项变更就是它自己 */
function membersOf(st: MockState, d: ParamChangeDetail): ParamChangeDetail[] {
  const pairId = d.change.pair?.pairId
  if (!pairId) return [d]
  return st.changes.filter((x) => x.change.pair?.pairId === pairId).sort((a, b) => PAIR_ORDER.indexOf(a.change.objectKey) - PAIR_ORDER.indexOf(b.change.objectKey))
}

/** 各条变更带的“别的各条”是一份副本，状态变了以后重写一遍 */
function relink(members: ParamChangeDetail[]): void {
  if (members.length < 2) return
  const lead = members[0]
  const partnerOf = (other: ParamChangeDetail): ParamPairInfo['partner'] => {
    const partner: ParamPairInfo['partner'] = { changeId: other.change.changeId, changeNo: other.change.changeNo, objectKey: other.change.objectKey, objectName: other.change.objectName, status: other.change.status, afterLabel: other.change.afterLabel }
    if (other.change.beforeLabel) partner.beforeLabel = other.change.beforeLabel
    if (other.change.versionNo !== undefined) partner.versionNo = other.change.versionNo
    return partner
  }
  for (const self of members) {
    const partners = members.filter((m) => m !== self).map(partnerOf)
    self.change.pair = { pairId: lead.change.changeId, pairNo: lead.change.changeNo, lead: self === lead, partner: partners[0], partners }
  }
}

/** 把这条变更所在的变更单的每一条都改成同样的状态（单项变更就是它自己） */
function moveAll(st: MockState, d: ParamChangeDetail, patch: Partial<ParamChange>, drop: ('cancelReviewerName' | 'cancelReviewedAt' | 'cancelReviewComment')[] = []): ParamChangeDetail {
  const members = membersOf(st, d)
  for (const m of members) {
    Object.assign(m.change, patch)
    drop.forEach((key) => delete m.change[key])
  }
  relink(members)
  return d
}

/** 生效：原来生效的那一条被取代，这一条得到版本号，参数的现行值换成新值 */
function activate(st: MockState, d: ParamChangeDetail): void {
  const sameObject = st.changes.filter((x) => x !== d && x.change.objectKey === d.change.objectKey)
  const time = d.change.effectiveAt ?? now()
  sameObject.filter((x) => x.change.status === 'EFFECTIVE').forEach((x) => Object.assign(x.change, { status: 'SUPERSEDED', supersededAt: time }))
  const versions = sameObject.filter((x) => x.change.status === 'SUPERSEDED').length
  Object.assign(d.change, { status: 'EFFECTIVE', activatedAt: time, versionNo: versions + 1 })
  st.activated++
  const p = registeredParams(st).find((x) => REGISTERED[x.id].code === d.change.objectKey)
  if (p) p.v = p.type === 'num' ? Number(d.afterValue) : d.change.afterLabel
  if (d.change.objectKey === WHOLE_PERIOD_CODE) {
    setMockWholePeriodDefault(d.afterValue as DisclosureWholePeriod, { changeId: d.change.changeId, changeNo: d.change.changeNo })
  }
}

/** 到了时间的事（后端是定时任务做的，mock 在每次请求进来时办）：公告到了发出日就算发出了；
 * 待生效、撤销待复核的到了生效时间照常生效，一张变更单的各条一起（随行的在前、k 在后），撤销申请随之关闭 */
function settle(st: MockState): void {
  const time = Date.now()
  const waiting = st.changes.filter((d) => d.change.status === 'PENDING_EFFECTIVE' || d.change.status === 'CANCEL_REVIEW')
  for (const { change } of waiting) {
    if (change.announcePlannedAt && !change.announced && Date.parse(change.announcePlannedAt) <= time) Object.assign(change, { announced: true, announcedAt: change.announcePlannedAt })
  }
  for (const d of waiting) {
    if (!d.change.effectiveAt || Date.parse(d.change.effectiveAt) > time || (d.change.pair && !d.change.pair.lead)) continue
    const members = membersOf(st, d)
    for (const m of [...members].reverse()) {
      if (m.change.status === 'CANCEL_REVIEW') Object.assign(m.change, { cancelStatus: 'CLOSED', cancelReviewedAt: m.change.effectiveAt, cancelReviewComment: CANCEL_CLOSED_NOTE })
      activate(st, m)
    }
    relink(members)
  }
}

function pairInteger(p: ProtoParam, raw: string, name: string): number {
  if (!raw.trim()) throw mockError(2002, `请填写${name}的新值`)
  const value = Number(raw.trim())
  if (!/^\d+$/.test(raw.trim()) || (p.min !== undefined && value < p.min) || (p.max !== undefined && value > p.max)) {
    throw mockError(2530, `${p.name}要填 ${p.min} 到 ${p.max} 之间的整数`)
  }
  return value
}

/** 提交一张一起改的变更单。规则和先后照后端（ParamPairChanges.submit）：原因、至少放进一项、取值范围、只用于调大、生效时间和公告、在途互斥、参数之间的约束 */
function submitPair(ctx: Ctx, body: ParamPairSubmitRequest): ParamChangeDetail {
  const { st } = ctx
  const byId = (id: string): ProtoParam => registeredParams(st).find((x) => x.id === id)!
  if (!body.reason?.trim()) throw mockError(2002, '请填写变更原因')
  const raw: [string, string | undefined][] = [[PAIR_LEAD, body.kValue], ['kPrice', body.kPriceValue], ['bfBatch', body.minBackfillBatchValue]]
  const given = raw.filter((entry): entry is [string, string] => entry[0] === PAIR_LEAD || (entry[1] !== undefined && entry[1] !== null))
  if (given.length < 2) {
    if (!body.kValue?.trim()) throw mockError(2002, '请填写格子阈值 k 的新值')
    throw mockError(2002, '一起改除了格子阈值 k，还要放进 k_价、最小回补批量里的至少一项；只调大 k 请提交 k 的单项变更')
  }
  if (!body.effectiveMode) throw mockError(2002, '请选择生效方式')
  const values: Record<string, number> = {}
  for (const [id, text] of given) values[id] = pairInteger(byId(id), text ?? '', PAIR_ITEM_NAME[id])
  for (const [id] of given) {
    const current = Number(byId(id).v)
    const name = PAIR_ITEM_NAME[id]
    if (values[id] > current) continue
    if (id === PAIR_LEAD) throw mockError(3535, '一起改只用于调大格子阈值 k：k 的新值要大于现行的值。调小 k 请提交 k 的单项变更', 409)
    if (values[id] === current) throw mockError(3532, `${name}的新值和现行的值一样：放进一起改的每一项都要调大，不调的这一项不要放进变更单`, 409)
    throw mockError(3535, `一起改里${name}的新值不能小于现行的值。调小${name}请提交它的单项变更`, 409)
  }
  const announce = submitAnnounce('TIGHTEN', body, submitEffectiveAt(body.effectiveMode, body.effectiveAt))
  for (const [id] of given) {
    const flight = inFlightChange(st, REGISTERED[id].code)
    if (flight) throw mockError(3531, inFlightMessage(flight.change, flight.change.objectName), 409)
  }
  checkConstraints(st, values, false)

  const submittedAt = now()
  const changeNo = nextChangeNo(st, submittedAt)
  const members = given.map(([id]) => draft(ctx, byId(id), String(values[id]), values[id], 'TIGHTEN', body, announce, changeNo, submittedAt))
  relink(members)
  st.changes.unshift(...members)
  return members[0]
}

function submitSingle(ctx: Ctx, body: OperationTypes['submitParamChange']['body']): ParamChangeDetail {
  const { st } = ctx
  const p = paramOf(st, body.paramType, body.objectKey)
  /* 检查的先后照后端（ParamChangeService.submit）：原因、取值、和现行值相同、生效时间、提前公告、在途互斥、参数之间的约束 */
  if (!body.reason?.trim()) throw mockError(2002, '请填写变更原因')
  const reg = REGISTERED[p.id]
  if (reg.type === 'INTEGER') {
    const value = Number(body.value)
    if (!/^\d+$/.test(body.value) || (p.min !== undefined && value < p.min) || (p.max !== undefined && value > p.max)) throw mockError(2530, `${p.name}要填 ${p.min} 到 ${p.max} 之间的整数`)
  }
  const shown = reg.choices ? (p.opts ?? [])[reg.choices.indexOf(body.value)] : body.value
  if (shown === undefined) throw mockError(2530, '取值不在可选的范围内')
  if (body.value === valueOf(p, p.v)) throw mockError(3532, '新的内容和现行的内容相同', 409)
  const direction = submitDirection(p, body.value)
  const announce = submitAnnounce(direction, body, submitEffectiveAt(body.effectiveMode, body.effectiveAt))
  const flight = inFlightChange(st, reg.code)
  if (flight) throw mockError(3531, inFlightMessage(flight.change, null), 409)
  if (reg.type === 'INTEGER') checkConstraints(st, { [p.id]: Number(body.value) }, p.id === PAIR_LEAD)
  const submittedAt = now()
  const detail = draft(ctx, p, body.value, shown, direction, body, announce, nextChangeNo(st, submittedAt), submittedAt)
  if (reg.code === WHOLE_PERIOD_CODE) detail.change.impact = mockWholePeriodImpact(body.value as DisclosureWholePeriod)
  st.changes.unshift(detail)
  return detail
}

/** 复核通过：提交人自己不行（1530）；过了生效时间、过了公告发出日的不能通过（3534）；约束再查一遍；复核通过后即生效的在这一刻生效 */
function approve(ctx: Ctx, changeId: string, comment?: string): ParamChangeDetail {
  const { st, who } = ctx
  const d = changeOf(st, changeId)
  if (d.change.submittedByMe) throw mockError(1530, '提交人不能复核自己提交的变更', 403)
  requireStatus(d, 'IN_REVIEW')
  const members = membersOf(st, d)
  if (d.change.effectiveMode === 'AT_TIME') {
    const planned = d.change.announcePlannedAt ? Date.parse(d.change.announcePlannedAt) : null
    if (Date.parse(d.change.effectiveAt!) <= Date.now() || (planned !== null && Date.now() > planned)) throw mockError(3534, '生效时间已过或者不够提前公告的天数，请驳回后重新提交', 409)
  }
  const values: Record<string, number> = {}
  for (const m of members) {
    const p = registeredParams(st).find((x) => REGISTERED[x.id].code === m.change.objectKey)
    if (p && REGISTERED[p.id].type === 'INTEGER') values[p.id] = Number(m.afterValue)
  }
  checkConstraints(st, values, false)
  const reviewedAt = now()
  for (const m of members) {
    Object.assign(m.change, { status: 'PENDING_EFFECTIVE', reviewerName: who.name, reviewedAt })
    if (comment) m.change.reviewComment = comment
    if (!m.change.effectiveAt) m.change.effectiveAt = reviewedAt
  }
  /* 复核通过后即生效的：在这一刻生效（后端是生效任务在半分钟以内做）。一起改的各条一起（随行的在前、k 在后），各留一个版本 */
  if (d.change.effectiveMode === 'ON_APPROVAL') [...members].reverse().forEach((m) => activate(st, m))
  relink(members)
  return d
}

/** 申请生效前撤销：变更进入撤销待复核，记下谁、什么时候、为什么；上一次申请的复核结果清掉（只留最近一次） */
function applyCancel(ctx: Ctx, changeId: string, reason: string | undefined): ParamChangeDetail {
  const d = changeOf(ctx.st, changeId)
  if (!reason?.trim()) throw mockError(2002, '请填写撤销的原因')
  requireStatus(d, 'PENDING_EFFECTIVE')
  return moveAll(ctx.st, d, { status: 'CANCEL_REVIEW', cancelStatus: 'APPLIED', cancelApplicantName: ctx.who.name, cancelAppliedAt: now(), cancelReason: reason.trim() }, ['cancelReviewerName', 'cancelReviewedAt', 'cancelReviewComment'])
}

/** 复核撤销申请的前提（后端 requireCancelReviewer 的先后）：现在是撤销待复核；不是申请撤销的人自己 */
function cancelToReview(ctx: Ctx, changeId: string): ParamChangeDetail {
  const d = changeOf(ctx.st, changeId)
  requireStatus(d, 'CANCEL_REVIEW')
  if (d.change.cancelApplicantName === ctx.who.name) throw mockError(1530, '申请撤销的人不能复核自己提出的撤销申请，要由另一人复核', 403)
  return d
}

function approveCancel(ctx: Ctx, changeId: string, comment?: string): ParamChangeDetail {
  const d = cancelToReview(ctx, changeId)
  const reviewedAt = now()
  const patch: Partial<ParamChange> = { status: 'WITHDRAWN', cancelStatus: 'APPROVED', cancelReviewerName: ctx.who.name, cancelReviewedAt: reviewedAt, withdrawnByName: d.change.cancelApplicantName, withdrawnAt: reviewedAt, withdrawReason: d.change.cancelReason }
  if (comment?.trim()) patch.cancelReviewComment = comment.trim()
  return moveAll(ctx.st, d, patch)
}

function rejectCancel(ctx: Ctx, changeId: string, comment: string | undefined): ParamChangeDetail {
  const d = cancelToReview(ctx, changeId)
  if (!comment?.trim()) throw mockError(2002, '请填写驳回撤销的意见')
  return moveAll(ctx.st, d, { status: 'PENDING_EFFECTIVE', cancelStatus: 'REJECTED', cancelReviewerName: ctx.who.name, cancelReviewedAt: now(), cancelReviewComment: comment.trim() })
}

/* ---------- 示例请求用的 ---------- */

const SUPER = '周明轩'
const AUDITOR = '吴靖'
const READER = '林若彤'
const FIRST_PENDING_ID = '7410000000000000001'
const KNOWN_PARAM = { paramType: PARAM_TYPE, objectKey: 'price.kPrice' }

/** 回到示例数据，由超级管理员周明轩来操作。原型里那条待复核的变更是吴靖提交的 */
const asAdmin = (): void => {
  resetParamMocks()
  writeMockSession({ loggedIn: true, portal: 'admin' })
  setParamMockOperator(SUPER)
}
/** 换一个人来操作，数据不动 */
const actAs = (name: string): Ctx => {
  setParamMockOperator(name)
  return enter('read')
}
/** 由那条待复核的变更的提交人吴靖来操作 */
const asSubmitter = (): void => {
  asAdmin()
  setParamMockOperator(AUDITOR)
}
const asReader = (): void => {
  asAdmin()
  setParamMockOperator(READER)
}

const asOutsider = (): void => {
  asAdmin()
  setParamMockOperator('何志远')
}
/** 那条待复核的变更已经由周明轩复核通过，还没有生效 */
const afterApproval = (): void => {
  asAdmin()
  const ctx = actAs(SUPER)
  leave(ctx, approve(ctx, FIRST_PENDING_ID))
}
/** 那条待生效的变更已经由周明轩申请撤销；by 是接下来操作的人 */
const afterCancelApplied = (by: string): void => {
  afterApproval()
  const ctx = actAs(SUPER)
  leave(ctx, applyCancel(ctx, FIRST_PENDING_ID, '法务意见有调整，先撤销。'))
  setParamMockOperator(by)
}

const PAIR_BODY: ParamPairSubmitRequest = { kValue: '8', minBackfillBatchValue: '8', reason: '样本增加以后收紧格子阈值，最小回补批量同步调大。', effectiveMode: 'AT_TIME', effectiveAt: mockDayAfter(14), announceDays: 7 }
/** 关闭了提前公告的可以复核通过后即生效 */
const PAIR_INSTANT: ParamPairSubmitRequest = { kValue: '8', minBackfillBatchValue: '8', reason: '监管要求，紧急收紧。', effectiveMode: 'ON_APPROVAL', announceOff: true, announceOffReason: '监管要求，紧急收紧，来不及提前公告。' }
/** 原型的示例数据里有 4 条变更，之后提交的第一张变更单：主的一条是第 5 条，随行的从第 6 条起 */
const PAIR_LEAD_ID = '7410000000000000005'
const PAIR_COMPANION_ID = '7410000000000000006'
/** 已经有一张周明轩提交的、待复核的一起改；by 是接下来操作的人 */
const withPair = (by: string, body: ParamPairSubmitRequest = PAIR_BODY): void => {
  asAdmin()
  const ctx = actAs(SUPER)
  leave(ctx, submitPair(ctx, body))
  setParamMockOperator(by)
}
/** 那张一起改已经由吴靖复核通过（待生效），再由周明轩申请撤销；by 是接下来操作的人 */
const withPairCancelApplied = (by: string): void => {
  withPair(AUDITOR)
  const reviewer = actAs(AUDITOR)
  leave(reviewer, approve(reviewer, PAIR_LEAD_ID))
  const applicant = actAs(SUPER)
  leave(applicant, applyCancel(applicant, PAIR_COMPANION_ID, '样本的口径还要再核一遍，先撤销。'))
  setParamMockOperator(by)
}

export function paramsMocks(mocks: MockRegistry<OperationTypes>): void {
  mocks.define('listParamChangeTypes', {
    handler() {
      const ctx = enter('read')
      const op = ctx.who.perm === 'op'
      const types: ParamChangeType[] = [{ paramType: PARAM_TYPE, name: PARAM_TYPE_NAME, kind: 'KEY_VALUE', canSubmit: op, canReview: op }]
      return leave(ctx, types)
    },
    examples: [
      { name: '能操作的人（超级管理员）', before: asAdmin },
      { name: '只读的人（运营）', before: asReader },
      { name: '没有登录', before: () => writeMockSession({ loggedIn: false }), error: 1101 },
      { name: '不是运营后台的人', before: () => writeMockSession({ loggedIn: true, portal: 'upstream' }), error: 1102 },
    ],
  })

  mocks.define('listParams', {
    handler({ params }) {
      const ctx = enter('read')
      const items = ctx.who.perm === 'none' ? [] : registeredParams(ctx.st).filter((p) => !UNLISTED.has(p.id)).map((p) => toItem(ctx, p)).filter((i) => !params.group || i.group === params.group)
      return leave(ctx, { revision: PROTO_VERSION + ctx.st.activated, items })
    },
    examples: [
      { name: '全部参数', before: asAdmin },
      { name: '只看价格参数', params: { group: 'PRICE' }, before: asAdmin },
      { name: '只读的人（运营）：看得到，各项都不能提交', before: asReader },
      { name: '没有防反推参数权限的人（财务）：一项也拿不到', before: asOutsider },
      { name: '没有登录', before: () => writeMockSession({ loggedIn: false }), error: 1101 },
    ],
  })

  /* 已向下游公示的二十项（需求 DN-52，V0.28 修订：量类十项、回补两项、价格类八项）的当前值，运营后台里登录的人都能读
   * （业务方 2026-12-04 确认，修订 OQ-466：已公示的当前值不算秘密；14:39、14:55 UTC：范围以透明账本为准，价格类现在就公示；OQ-481：账本上画着的参数项都算）。
   * 照后端只给当前生效的值，不给在途变更、范围、默认值；清单以外的参数（最小变更批量等）不经这里出去。
   * 别的页面要写门槛数值的从这里取（地区与仓库页的“k = 5”）。 */
  mocks.define('getDisclosureNotice', {
    handler() {
      const ctx = enter('read')
      const items: DisclosureNoticeItem[] = PUBLISHED.map((code) => {
        const item = toItem(ctx, paramOf(ctx.st, PARAM_TYPE, code))
        const out: DisclosureNoticeItem = { code: item.code, name: item.name, value: item.value, valueLabel: item.valueLabel }
        if (item.unit) out.unit = item.unit
        if (item.effectiveFrom) out.effectiveFrom = item.effectiveFrom
        return out
      })
      return leave(ctx, { items })
    },
    examples: [
      { name: '有防反推参数权限的人（安全审计员）', before: asAdmin },
      { name: '没有防反推参数权限的人（财务）：公示的各项照样看得到', before: asOutsider },
      { name: '没有登录', before: () => writeMockSession({ loggedIn: false }), error: 1101 },
    ],
  })

  mocks.define('getParamObject', {
    handler({ params }) {
      const ctx = enter('object')
      const item = toItem(ctx, paramOf(ctx.st, params.paramType, params.objectKey))
      const object: ParamObject = { paramType: PARAM_TYPE, objectKey: item.code, objectName: item.name, versionNo: item.versionNo, value: item.value, valueLabel: item.valueLabel }
      if (item.effectiveFrom) object.effectiveFrom = item.effectiveFrom
      if (item.inFlight) object.inFlight = item.inFlight
      return leave(ctx, object)
    },
    examples: [
      { name: '改过的参数', params: KNOWN_PARAM, before: asAdmin },
      { name: '有待复核变更的参数', params: { paramType: PARAM_TYPE, objectKey: 'price.finestTime' }, before: asAdmin },
      { name: '没有这个参数', params: { paramType: PARAM_TYPE, objectKey: 'no.such' }, before: asAdmin, error: 3530 },
    ],
  })

  mocks.define('listParamVersions', {
    handler({ params }) {
      const ctx = enter('object')
      const code = REGISTERED[paramOf(ctx.st, params.paramType, params.objectKey).id].code
      return leave(
        ctx,
        ctx.st.changes
          .filter((d) => d.change.objectKey === code && (d.change.status === 'EFFECTIVE' || d.change.status === 'SUPERSEDED'))
          .map((d): ParamVersion => ({ versionNo: d.change.versionNo ?? 1, value: d.afterValue, valueLabel: d.change.afterLabel, status: d.change.status, effectiveFrom: d.change.activatedAt ?? d.change.submittedAt, changeId: d.change.changeId, changeNo: d.change.changeNo, ...(d.change.supersededAt ? { supersededAt: d.change.supersededAt } : {}), ...(d.change.pair ? { pair: d.change.pair } : {}), ...(d.change.impact ? { impact: d.change.impact } : {}) })),
      )
    },
    examples: [
      { name: '生效过一次的参数', params: KNOWN_PARAM, before: asAdmin },
      { name: '没有改过的参数', params: { paramType: PARAM_TYPE, objectKey: 'disclosure.k' }, before: asAdmin },
      {
        name: '一起改生效以后的最小回补批量',
        params: { paramType: PARAM_TYPE, objectKey: 'disclosure.minBackfillBatch' },
        before: () => {
          withPair(AUDITOR, PAIR_INSTANT)
          const ctx = actAs(AUDITOR)
          leave(ctx, approve(ctx, PAIR_LEAD_ID))
        },
      },
    ],
  })

  mocks.define('listParamChanges', {
    handler({ params }) {
      const ctx = enter('read')
      /* 按“待生效”筛的时候把撤销待复核的一起带出来（它们仍排在待生效的变更里），按“撤销待复核”筛只出它自己（后端一样） */
      const wanted = (status: ParamChangeStatus): boolean => !params.status || status === params.status || (params.status === 'PENDING_EFFECTIVE' && status === 'CANCEL_REVIEW')
      const items = ctx.st.changes
        .map((d) => d.change)
        .filter(() => ctx.who.perm !== 'none')
        .filter((c) => !params.paramType || c.paramType === params.paramType)
        .filter((c) => !params.objectKey || c.objectKey === params.objectKey)
        .filter((c) => wanted(c.status))
        .filter((c) => params.scope !== 'TO_REVIEW' || c.canApprove || c.canReviewCancel)
        .filter((c) => params.scope !== 'MINE' || c.submittedByMe)
      return leave(ctx, { items })
    },
    examples: [
      { name: '全部变更记录', before: asAdmin },
      { name: '待我复核', params: { scope: 'TO_REVIEW' }, before: asAdmin },
      { name: '我提交的、已驳回的', params: { scope: 'MINE', status: 'REJECTED' }, before: asAdmin },
      { name: '待生效的：撤销待复核的一起带出来', params: { status: 'PENDING_EFFECTIVE' }, before: () => afterCancelApplied(AUDITOR) },
      { name: '待我复核：别人提出的撤销申请也在里面', params: { scope: 'TO_REVIEW' }, before: () => afterCancelApplied(AUDITOR) },
    ],
  })

  mocks.define('getParamChange', {
    handler({ params }) {
      const ctx = enter('object', params.changeId)
      return leave(ctx, changeOf(ctx.st, params.changeId))
    },
    examples: [
      { name: '待复核的变更', params: { changeId: FIRST_PENDING_ID }, before: asAdmin },
      { name: '撤销待复核的变更', params: { changeId: FIRST_PENDING_ID }, before: () => afterCancelApplied(AUDITOR) },
      { name: '没有这条变更', params: { changeId: '1' }, before: asAdmin, error: 3101 },
    ],
  })

  mocks.define('submitParamChange', {
    handler({ body }) {
      const ctx = enter('operate')
      return leave(ctx, submitSingle(ctx, body))
    },
    examples: [
      { name: '收紧 k_价，提前 7 天公告', body: { ...KNOWN_PARAM, value: '9', reason: '按法务意见收紧', effectiveMode: 'AT_TIME', effectiveAt: mockDayAfter(14), announceDays: 7 }, before: asAdmin },
      { name: '收紧 k_价，关闭提前公告并填原因，复核通过后即生效', body: { ...KNOWN_PARAM, value: '9', reason: '监管要求', effectiveMode: 'ON_APPROVAL', announceOff: true, announceOffReason: '监管要求，紧急收紧。' }, before: asAdmin },
      { name: '整周期的全平台默认值由旬改粗到月：变更单带着受影响的大类（示例数据里没有单独设的大类，是空清单）', body: { paramType: PARAM_TYPE, objectKey: WHOLE_PERIOD_CODE, value: 'MONTH', reason: '品名以下的查询先收到整月', effectiveMode: 'AT_TIME', effectiveAt: mockDayAfter(14), announceDays: 7 }, before: asAdmin },
      { name: '关闭提前公告没有填原因', body: { ...KNOWN_PARAM, value: '9', reason: '监管要求', effectiveMode: 'ON_APPROVAL', announceOff: true }, before: asAdmin, error: 2533 },
      { name: '天数填 0 不是关闭提前公告的填法', body: { ...KNOWN_PARAM, value: '9', reason: '按法务意见收紧', effectiveMode: 'AT_TIME', effectiveAt: mockDayAfter(14), announceDays: 0 }, before: asAdmin, error: 2003 },
      { name: '单独调大 k 被最小回补批量拦住，提示可以用一起改', body: { paramType: PARAM_TYPE, objectKey: 'disclosure.k', value: '6', reason: '按法务意见收紧', effectiveMode: 'AT_TIME', effectiveAt: mockDayAfter(14) }, before: asAdmin, error: 3533 },
      { name: '放宽的不能关闭提前公告', body: { ...KNOWN_PARAM, value: '7', reason: '样本不足，申请放宽', effectiveMode: 'ON_APPROVAL', announceOff: true, announceOffReason: '来不及' }, before: asAdmin, error: 2532 },
      { name: '生效时间已经过了', body: { ...KNOWN_PARAM, value: '9', reason: '按法务意见收紧', effectiveMode: 'AT_TIME', effectiveAt: mockDayAfter(-1) }, before: asAdmin, error: 2531 },
      { name: '取值超出范围', body: { ...KNOWN_PARAM, value: '51', reason: '按法务意见收紧', effectiveMode: 'AT_TIME', effectiveAt: mockDayAfter(14) }, before: asAdmin, error: 2530 },
      { name: '这个参数已有在途的变更', body: { paramType: PARAM_TYPE, objectKey: 'price.finestTime', value: 'WEEK', reason: '再收紧一档', effectiveMode: 'AT_TIME', effectiveAt: mockDayAfter(14) }, before: asAdmin, error: 3531 },
      { name: '没有填原因', body: { ...KNOWN_PARAM, value: '9', reason: ' ', effectiveMode: 'AT_TIME', effectiveAt: mockDayAfter(14) }, before: asAdmin, error: 2002 },
      { name: '只读的人（运营）不能提交', body: { ...KNOWN_PARAM, value: '9', reason: '按法务意见收紧', effectiveMode: 'AT_TIME', effectiveAt: mockDayAfter(14) }, before: asReader, error: 1102 },
    ],
  })

  mocks.define('submitParamPairChange', {
    handler({ body }) {
      const ctx = enter('operate')
      return leave(ctx, submitPair(ctx, body))
    },
    examples: [
      { name: '默认值上把 k 和最小回补批量一起调到 8', body: PAIR_BODY, before: asAdmin },
      { name: '三项一起调大：k 9、k_价 10、最小回补批量 9', body: { ...PAIR_BODY, kValue: '9', kPriceValue: '10', minBackfillBatchValue: '9' }, before: asAdmin },
      { name: '关闭提前公告并填原因，复核通过后即生效', body: PAIR_INSTANT, before: asAdmin },
      { name: 'k 没有调大', body: { ...PAIR_BODY, kValue: '5' }, before: asAdmin, error: 3535 },
      { name: '最小回补批量没有变', body: { ...PAIR_BODY, kValue: '6', minBackfillBatchValue: '5' }, before: asAdmin, error: 3532 },
      { name: 'k_价调小了', body: { ...PAIR_BODY, kValue: '6', kPriceValue: '7', minBackfillBatchValue: '6' }, before: asAdmin, error: 3535 },
      { name: '最小回补批量小于新的 k', body: { ...PAIR_BODY, minBackfillBatchValue: '6' }, before: asAdmin, error: 3533 },
      { name: 'k 超过了没放进变更单的 k_价', body: { ...PAIR_BODY, kValue: '9', minBackfillBatchValue: '9' }, before: asAdmin, error: 3533 },
      { name: 'k_价和最小回补批量一项都没放进', body: { kValue: '6', reason: PAIR_BODY.reason, effectiveMode: 'AT_TIME', effectiveAt: mockDayAfter(14) }, before: asAdmin, error: 2002 },
      { name: '已经有一张在途的', body: { ...PAIR_BODY, kValue: '7', minBackfillBatchValue: '7' }, before: () => withPair(SUPER), error: 3531 },
      { name: '没有填原因', body: { ...PAIR_BODY, reason: ' ' }, before: asAdmin, error: 2002 },
    ],
  })

  mocks.define('approveParamChange', {
    handler({ params, body }) {
      const ctx = enter('operate', params.changeId)
      return leave(ctx, approve(ctx, params.changeId, body?.comment))
    },
    examples: [
      { name: '复核通过别人提交的变更', params: { changeId: FIRST_PENDING_ID }, body: {}, before: asAdmin },
      { name: '复核自己提交的变更', params: { changeId: FIRST_PENDING_ID }, body: {}, before: asSubmitter, error: 1530 },
      { name: '只读的人（运营）不能复核', params: { changeId: FIRST_PENDING_ID }, body: {}, before: asReader, error: 1102 },
      { name: '复核通过别人提交的一起改，整张单一起待生效', params: { changeId: PAIR_LEAD_ID }, body: { comment: '同意' }, before: () => withPair(AUDITOR) },
      { name: '复核通过别人提交的、复核通过后即生效的一起改，各条一起生效', params: { changeId: PAIR_COMPANION_ID }, body: {}, before: () => withPair(AUDITOR, PAIR_INSTANT) },
      { name: '复核自己提交的一起改', params: { changeId: PAIR_COMPANION_ID }, body: {}, before: () => withPair(SUPER), error: 1530 },
    ],
  })

  mocks.define('rejectParamChange', {
    handler({ params, body }) {
      const ctx = enter('operate', params.changeId)
      const d = changeOf(ctx.st, params.changeId)
      if (d.change.submittedByMe) throw mockError(1530, '提交人不能复核自己提交的变更', 403)
      if (!body.comment?.trim()) throw mockError(2002, '请填写驳回的意见')
      requireStatus(d, 'IN_REVIEW')
      return leave(ctx, moveAll(ctx.st, d, { status: 'REJECTED', reviewerName: ctx.who.name, reviewedAt: now(), reviewComment: body.comment }))
    },
    examples: [
      { name: '驳回', params: { changeId: FIRST_PENDING_ID }, body: { comment: '延迟 3 天的依据不充分，请补充法务的书面意见。' }, before: asAdmin },
      { name: '没有填意见', params: { changeId: FIRST_PENDING_ID }, body: { comment: '' }, before: asAdmin, error: 2002 },
      { name: '驳回别人提交的一起改，整张单一起驳回', params: { changeId: PAIR_COMPANION_ID }, body: { comment: '先不调。' }, before: () => withPair(AUDITOR) },
    ],
  })

  mocks.define('withdrawParamChange', {
    handler({ params }) {
      const ctx = enter('operate', params.changeId)
      const d = changeOf(ctx.st, params.changeId)
      if (!d.change.submittedByMe) throw mockError(1102, '只有提交人可以撤回')
      requireStatus(d, 'IN_REVIEW')
      return leave(ctx, moveAll(ctx.st, d, { status: 'WITHDRAWN', withdrawnByName: ctx.who.name, withdrawnAt: now() }))
    },
    examples: [
      { name: '提交人撤回', params: { changeId: FIRST_PENDING_ID }, before: asSubmitter },
      { name: '不是提交人', params: { changeId: FIRST_PENDING_ID }, before: asAdmin, error: 1102 },
      { name: '提交人撤回一起改，整张单一起撤回', params: { changeId: PAIR_LEAD_ID }, before: () => withPair(SUPER) },
    ],
  })

  mocks.define('cancelParamChange', {
    handler({ params, body }) {
      const ctx = enter('operate', params.changeId)
      return leave(ctx, applyCancel(ctx, params.changeId, body.reason))
    },
    examples: [
      { name: '申请生效前撤销：变更进入撤销待复核', params: { changeId: FIRST_PENDING_ID }, body: { reason: '法务意见有调整，先撤销。' }, before: afterApproval },
      { name: '还在待复核的不能申请撤销', params: { changeId: FIRST_PENDING_ID }, body: { reason: '先撤销' }, before: asAdmin, error: 3102 },
      { name: '已经有撤销申请在等复核的不能再申请', params: { changeId: FIRST_PENDING_ID }, body: { reason: '再申请一次' }, before: () => afterCancelApplied(AUDITOR), error: 3102 },
      { name: '没有填原因', params: { changeId: FIRST_PENDING_ID }, body: { reason: ' ' }, before: afterApproval, error: 2002 },
      {
        name: '申请撤销一起改，整张单一起进入撤销待复核',
        params: { changeId: PAIR_COMPANION_ID },
        body: { reason: '样本的口径还要再核一遍，先撤销。' },
        before: () => {
          withPair(AUDITOR)
          const ctx = actAs(AUDITOR)
          leave(ctx, approve(ctx, PAIR_LEAD_ID))
        },
      },
    ],
  })

  mocks.define('approveParamChangeCancel', {
    handler({ params, body }) {
      const ctx = enter('operate', params.changeId)
      return leave(ctx, approveCancel(ctx, params.changeId, body?.comment))
    },
    examples: [
      { name: '另一人复核通过撤销申请：变更记为已撤回', params: { changeId: FIRST_PENDING_ID }, body: { comment: '同意撤销' }, before: () => afterCancelApplied(AUDITOR) },
      { name: '申请撤销的人复核自己的撤销申请', params: { changeId: FIRST_PENDING_ID }, body: {}, before: () => afterCancelApplied(SUPER), error: 1530 },
      { name: '没有撤销申请在等复核', params: { changeId: FIRST_PENDING_ID }, body: {}, before: afterApproval, error: 3102 },
      { name: '只读的人（运营）不能复核撤销', params: { changeId: FIRST_PENDING_ID }, body: {}, before: () => afterCancelApplied(READER), error: 1102 },
      { name: '复核通过一起改的撤销申请，整张单一起撤销', params: { changeId: PAIR_LEAD_ID }, body: {}, before: () => withPairCancelApplied(AUDITOR) },
    ],
  })

  mocks.define('rejectParamChangeCancel', {
    handler({ params, body }) {
      const ctx = enter('operate', params.changeId)
      return leave(ctx, rejectCancel(ctx, params.changeId, body.comment))
    },
    examples: [
      { name: '另一人驳回撤销申请：变更回到待生效', params: { changeId: FIRST_PENDING_ID }, body: { comment: '法务已经确认，按原定时间生效。' }, before: () => afterCancelApplied(AUDITOR) },
      { name: '申请撤销的人驳回自己的撤销申请', params: { changeId: FIRST_PENDING_ID }, body: { comment: '不撤了' }, before: () => afterCancelApplied(SUPER), error: 1530 },
      { name: '没有填意见', params: { changeId: FIRST_PENDING_ID }, body: { comment: ' ' }, before: () => afterCancelApplied(AUDITOR), error: 2002 },
      { name: '驳回一起改的撤销申请，整张单一起回到待生效', params: { changeId: PAIR_COMPANION_ID }, body: { comment: '口径已经核过。' }, before: () => withPairCancelApplied(AUDITOR) },
    ],
  })
}
