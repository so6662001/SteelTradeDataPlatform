/* “防反推参数”页面上的文字：参数的名称、副标题、说明（照原型页面脚本里的 PARAMS 转写，按后端的参数编码对应），
 * 反推测试用例集的清单，现在没有接口的数据位各自等什么，以及把接口的时间写成页面文字的几个函数。
 * tests/views/privacy-params.units.test.ts 每次读原型的那一页逐项比对：原型改了，那个测试失败，回来照着改这里。 */

/** 现在没有接口的数在页面上的写法，不写成 0 */
export const NO_DATA = '—'

/** 参数中心里“平台参数”“分品类披露粒度”两种变更类型的编码（后端 PlatformParams.CHANGE_TYPE、DisclosureGranularityChangeType.CODE） */
export const PLATFORM_PARAM = 'PLATFORM_PARAM'
export const GRANULARITY_TYPE = 'DISCLOSURE_GRANULARITY'

export const K_CODE = 'disclosure.k'
export const BATCH_CODE = 'disclosure.minBackfillBatch'
export const K_PRICE_CODE = 'price.kPrice'
export const N_MIN_CODE = 'disclosure.nMin'

export type GroupKey = 'vol' | 'price'

export interface ParamCopy {
  /** 原型里这一行的标识 */
  id: string
  /** 后端登记的参数编码；后端没有登记成全局参数的两行（最细规格粒度、品名以下查询的整周期）是 null，取值从分品类披露粒度汇总 */
  code: string | null
  g: GroupKey
  name: string
  /** 名称下面那一行小字（原型里叫 code） */
  sub: string
  /** 数值输入框的步长 */
  step?: number
  /** 改小是放宽（down）还是改大是放宽（up）。接口的参数定义里没有这一项，提交以后变更的方向以后端算的为准 */
  loose?: 'down' | 'up'
  /** 取值以法务意见为准 */
  legal?: boolean
  desc: string
}

export interface TestCase {
  cat: string
  ex: string
  exp: string
  tag?: string
  /** 需求文档附录 C 后来增补的（V0.21 的 4 类、V0.24 的 1 类、V0.25 的 5 类、V0.26 的 6 类），新增后还没有执行过（原型的“新增，未执行”） */
  fresh?: boolean
  /** 期望结果照附录 C 后来的修订改过、改了以后还没有执行过（原型的“期望已改，未执行”，V0.26 修订的“分组差分”） */
  revised?: boolean
}

/** 两组参数的标题；“共 N 项”按页面上实际列出的行数写 */
export const GROUPS: { k: GroupKey; t: string; d: (n: number) => string }[] = [
  { k: 'vol', t: '量指标参数', d: (n) => `适用于销量、库存及其派生指标，共 ${n} 项` },
  { k: 'price', t: '价格类参数', d: (n) => `价格单元格独立判定，量指标被屏蔽的单元格价格一并屏蔽；取值以法务意见为准，共 ${n} 项` },
]

/* 原型页面脚本里的 PARAMS：顺序、名称、副标题、步长、方向、说明原样转写；取值、默认值、范围、选项用接口的，不在这里 */
export const PARAM_COPY: ParamCopy[] = [
  { id: 'nMin', code: 'disclosure.nMin', g: 'vol', name: '最小数据池企业数', sub: 'N_min', loose: 'down', desc: '上游数据池的有效企业数低于该值时，不提供任何聚合数据（PV-01）。也是首次购买的最小名额数。' },
  { id: 'k', code: 'disclosure.k', g: 'vol', name: '单元格最小贡献企业数', sub: 'k', loose: 'down', desc: '单元格贡献企业数低于 k 时屏蔽（PV-02）。销量与库存分别判定。不得高于 k_价和最小回补批量；要调大到越过它们，用“一起改”。' },
  { id: 'dom1', code: 'disclosure.dominance1', g: 'vol', name: '优势度 1', sub: '最大一家占比上限', step: 5, loose: 'up', desc: '单元格内最大一家企业的占比超过该值时屏蔽（PV-03）。库存按库存吨位计算。' },
  { id: 'dom2', code: 'disclosure.dominance2', g: 'vol', name: '优势度 2', sub: '前两家合计占比上限', step: 5, loose: 'up', desc: '单元格内前两家企业合计占比超过该值时屏蔽（PV-03）。' },
  { id: 'time', code: 'disclosure.finestTime', g: 'vol', name: '最细时间粒度', sub: '量指标', desc: '上游可查询的最细时间。日粒度本身须满足披露条件，否则该日只并入更长周期展示（PV-24）。' },
  { id: 'geo', code: 'disclosure.finestRegion', g: 'vol', name: '最细地区粒度', sub: '量指标', desc: '上游可查询的最细地区层级。各品类可在此基础上单独调粗。' },
  { id: 'spec', code: null, g: 'vol', name: '最细规格粒度', sub: '量指标', desc: '上游可查询的最细规格层级。满足门槛时可到单规格；与品类标准化深度挂钩。' },
  { id: 'roundTon', code: 'disclosure.tonnageRounding', g: 'vol', name: '吨位取整', sub: '数值修约', desc: '展示与导出的吨位精度，降低用多次查询做精确差分的可行性（PV-25）。' },
  { id: 'bands', code: 'disclosure.contributorBands', g: 'vol', name: '企业数展示区间', sub: '贡献企业数', desc: '单元格贡献企业数只以区间展示，不展示精确家数与企业名称。' },
  { id: 'freq', code: 'disclosure.poolChangeFrequency', g: 'vol', name: '池变更频率', sub: '数据池调整', desc: '数据池调整按周期集中生效，周期内不可反复调整（PV-35）；成员按日期版本化，变更不重算历史。' },
  { id: 'replace', code: 'trade.replaceRatioMax', g: 'vol', name: '替换比例上限', sub: '每周期，占在用名额', step: 5, loose: 'up', desc: '防止用“轮换”方式低成本遍历全部企业。冻结名额的免费替换不占额度（D-16）。' },
  { id: 'batch', code: 'disclosure.minChangeBatch', g: 'vol', name: '最小变更批量', sub: '历史重算门槛', loose: 'down', desc: '新旧成员差集企业数不低于该值且差集整体满足优势度门槛时，才允许按新成员重算历史（PV-33）。' },
  { id: 'whole', code: null, g: 'vol', name: '品名以下查询的整周期', sub: '按大类配置', desc: '品名以下（规格级）的查询、看板、导出、定时发送和拉取接口，时间范围的起止只能选整周期（PV-133）。当前所有大类都按旬：起止落在整旬的边界上，也可以选整月、整季、整年；不能配到日，也不提供周。各大类的取值见下方“分品类披露粒度”。当期没有结束的周期不能选，跨多个周期的范围逐个周期判定。' },
  { id: 'bfCycle', code: 'disclosure.backfillFrequency', g: 'vol', name: '回补生效周期', sub: '归一回补', desc: '规格归一引起的历史回补不是处理一条回补一条，在回补生效日集中生效（PV-134）。生效日取整周期的首日：每旬 1 次时是每月 1 日、11 日、21 日。批次在全品类主数据工作台的“归一回补批次”里查看，没有提前回补、强制回补的入口。' },
  { id: 'bfBatch', code: 'disclosure.minBackfillBatch', g: 'vol', name: '最小回补批量', sub: '归一回补门槛', loose: 'down', desc: '一个历史格子里，本次待回补的数据涉及的企业数不少于该值，并且这部分数据整体满足优势度门槛，才回补；没达到的留到以后的回补生效日（PV-134）。当前等于格子阈值 k，不得小于 k：取值下限是 5，改成小于 k 的值提交时会被拦住。可以和 k 在一张变更单里一起调大（“一起改”），约束不变。' },
  { id: 'kPrice', code: 'price.kPrice', g: 'price', name: '价格单元格最小有价企业数', sub: 'k_价', loose: 'down', desc: '只统计上传了价格且同意参与披露的企业，有价企业数低于 k_价时价格屏蔽（PV-50）。不得低于 k。可以和 k 在一张变更单里一起调大（“一起改”），约束不变。' },
  { id: 'pDom1', code: 'price.dominance1', g: 'price', name: '价格优势度 1', sub: '按有价销量，最大一家', step: 5, loose: 'up', desc: '按有价销量计算，最大一家占比超过该值时价格屏蔽（PV-51）。可比量指标单独收紧。' },
  { id: 'pDom2', code: 'price.dominance2', g: 'price', name: '价格优势度 2', sub: '按有价销量，前两家合计', step: 5, loose: 'up', desc: '按有价销量计算，前两家合计占比超过该值时价格屏蔽（PV-51）。' },
  { id: 'obN', code: 'price.otherBrandMinBrands', g: 'price', name: '“其他品牌”最少品牌数', sub: '其他品牌构成', loose: 'down', desc: '“其他品牌”合并均价至少由该数量的品牌构成，否则屏蔽（PV-57），避免合并项实际就是某一家竞品。' },
  { id: 'obDom', code: 'price.otherBrandMaxShare', g: 'price', name: '“其他品牌”单一品牌占比上限', sub: '其他品牌构成', step: 5, loose: 'up', desc: '“其他品牌”内任一品牌的有价销量占比超过该值时屏蔽（PV-57）。' },
  { id: 'pTime', code: 'price.finestTime', g: 'price', name: '价格最细时间粒度与延迟', sub: '价格指标', legal: true, desc: '备选为 T+3 或只到周、旬，以法务意见为准。不得比量指标更细、更早（PV-56）。' },
  { id: 'roundPrice', code: 'price.rounding', g: 'price', name: '均价取整', sub: '价格修约', desc: '加权均价的展示精度；涨跌幅保留一位小数（PV-55）。' },
  { id: 'cover', code: 'price.coverageBands', g: 'price', name: '价格覆盖率区间', sub: '有价销量 ÷ 全部销量', desc: '覆盖率只以区间展示；不披露有价样本的精确销量与金额合计（PV-52），防止差分出“未上传价格的企业”。' },
]

/* 原型页面脚本里的 TESTS：类别、典型用例、期望结果（需求文档反推测试用例集的清单）。用例数、执行时间、结果是执行数据，不在这里 */
export const TEST_CASES: TestCase[] = [
  { cat: '小池', ex: '数据池只有 19 家', exp: '不提供任何聚合数据' },
  { cat: '单维穷举', ex: '筛选到只有 3 家企业有数据的城市', exp: '该单元格屏蔽' },
  { cat: '优势度', ex: '某单元格 6 家贡献，其中 1 家占 70%', exp: '屏蔽' },
  { cat: '合计倒推', ex: '某省下 10 个市仅 1 个市被屏蔽', exp: '被屏蔽市与最小可见市合并为“其他（合并披露）”' },
  { cat: '多选差分', ex: '先查“苏州 + 无锡”，再查“无锡”，苏州自身不满足披露条件', exp: '第一次查询结果不含苏州并提示' },
  { cat: '时间差分', ex: '查“1–20 日”与“1–19 日”，20 日当天不满足披露条件', exp: '两次区间结果不能差出 20 日的值' },
  { cat: '池变更差分', ex: '替换 1 家企业后重新导出历史', exp: '变更日前的历史数据与替换前完全一致' },
  { cat: '分组差分', ex: '创建两个只相差 1 个市的自定义大区，该市不满足披露条件', exp: '两个大区都能保存，没有“第二个分组不可用”；出数时逐格检查，见“分组差分：出数时逐格检查”。V0.26（21.26）修订，原来的期望是“第二个分组不可用”。这是新建大区的情形；同一个大区改划分的情形见“分组差分：改划分”', tag: 'V0.26 修订', revised: true },
  { cat: '出口一致', ex: '同一查询分别在页面、导出、定时邮件获取', exp: '三者结果、屏蔽、修约完全一致' },
  { cat: '比率屏蔽', ex: '库存可披露但销量被屏蔽的单元格查看可销天数', exp: '可销天数屏蔽' },
  { cat: '价格小样本', ex: '某单元格 20 家有销量，其中只有 6 家上传了价格', exp: '销量披露，价格屏蔽', tag: 'V0.2' },
  { cat: '价格优势度', ex: '某单元格 10 家有价，其中 1 家占有价销量的 70%', exp: '价格屏蔽', tag: 'V0.2' },
  { cat: '有价销量反推', ex: '尝试从页面、导出、接口获取有价样本的精确销量或金额合计', exp: '任何出口都得不到；覆盖率只有区间', tag: 'V0.2' },
  { cat: '其他品牌单一', ex: '某城市除本厂外只有 1 个品牌在流通，查看“其他品牌”均价', exp: '屏蔽', tag: 'V0.2' },
  { cat: '价格开关差分', ex: '某下游关闭价格上传并清除历史价格后，上游重新导出历史价格', exp: '历史价格聚合与此前导出的完全一致', tag: 'V0.2' },
  { cat: '闸口', ex: '运营后台关闭上游价格功能', exp: '上游侧页面、导出、定时发送、接口均不出现任何价格内容', tag: 'V0.2' },
  { cat: '粒度筛选', ex: '尝试按上传粒度筛选或分组', exp: '不提供该维度', tag: 'V0.2' },
  { cat: '多粒度一致', ex: '同一份数据分别以行级和日汇总上传', exp: '聚合结果和披露判定完全一致', tag: 'V0.2' },
  { cat: '粒度重复', ex: '同一来源系统同一业务日期先后以两种粒度上传', exp: '与当前设置不符的一方被拒收，销量不翻倍', tag: 'V0.2' },
  { cat: '品类粒度', ex: '对只开放到省、到旬的品类下钻到市、到日', exp: '不提供，并提示原因', tag: 'V0.2' },
  { cat: '跨地区层级', ex: '焊管 DN50 × 3.5 在全国范围可见；分省查看，有货的省里只有一个省不可见。用全国的数减去其余各省的数', exp: '这个格子在数值最小的可见省里也不单独显示，相减只能得到两个省的合计，合计仍不满足披露条件的继续隐藏；下钻到市、四个出口的结果一致，标识不区分是样本不足还是追加隐藏。V0.21：规则保留；分地区不出品名以下的数期间，厂家端这样的请求被拒绝，用不上', tag: 'V0.13' },
  { cat: '整周期', ex: '规格级查询先查“11 月 1 日至 23 日”，再查“11 月 1 日至 22 日”，两次相减；或把时间选到没有结束的本旬、按周选', exp: '不能这样查：起止只能选整周期，没有按日的日历，当期未结束的周期不能选，不提供周；拉取接口按参数不合法拒绝。跨周期的范围逐个周期判定', tag: 'V0.13' },
  { cat: '归一回补', ex: '只有 1 家企业使用的一种规格写法经运营处理后归入某个规格。厂家对比回补前后的两次导出', exp: '历史数据不回补，两次导出相同。任何格子回补前后的差或者是零，或者满足最小回补批量和优势度；回补生效日之前历史数据不变，后台没有提前回补、强制回补的入口', tag: 'V0.13' },
  /* 需求文档 V0.21 附录 C 增补的 4 类 6 条（21.21） */
  { cat: '分地区只到品名', ex: '厂家查河北的焊管，再按规格或壁厚展开；把规格筛成 DN50，再以省为行维度；查全国的焊管 DN50 各壁厚', exp: '前两种不提供：河北只显示焊管这一级的数，设了品名以下的条件时地区只能是全国，请求被拒绝，五个出口都一样。全国的规格明细照常提供，合并、上卷、补充屏蔽的规则不变', tag: 'V0.21', fresh: true },
  { cat: '销售大区只到品名', ex: '厂家把江苏、山东划成“华东”，查华东的焊管 DN50 壁厚 3.5', exp: '不提供；华东只显示焊管这一级的数。以后放开分省的规格明细，大区仍然只到品名', tag: 'V0.21', fresh: true },
  { cat: '两个方向联立', ex: '河北的两个壁厚各只有 3 家（同样 3 家），山西其中一个壁厚 3 家，江苏、山东都满足门槛；厂家想用全国的两个壁厚减各省、再减山西的“其他”得到河北两个壁厚的合计', exp: '算不出：分省不出壁厚的数，厂家拿不到各省的数和山西的“其他”', tag: 'V0.21', fresh: true },
  { cat: '上卷保留成员数取 3', ex: 'DN50 下面六个壁厚，两个不满足门槛，并进“其他”时带走一个最小的可见壁厚，还剩三个能单独显示；另一个规格并完以后只剩两个', exp: '第一个规格保留明细，显示三个壁厚和“其他”；第二个规格整组上卷，只显示规格合计', tag: 'V0.21', fresh: true },
  /* 需求文档 V0.24 附录 C 增补的 1 条（21.24）；V0.26（21.26）修订了期望结果：“这次改动不能保存”作废 */
  { cat: '分组差分：改划分', ex: '厂家已有大区“苏南”（苏州、无锡、常州），想改成再加上镇江，镇江单独不满足披露条件；或者改之后的划分和本厂另一个大区只相差一个不满足披露条件的市', exp: '改动能保存（V0.26 修订，原来的“这次改动不能保存，大区保持原来的划分”作废）。按销售大区的出数规则，镇江在某个品名、某个周期上不单独显示时，改之后的大区这一格不出数；出数时逐格做差集检查，通不过的格不出数；用改之前和改之后的数相减，或者用两个大区的数相减，仍然得不到那个市的数', tag: 'V0.26 修订', fresh: true },
  /* 需求文档 V0.25 附录 C 增补的 5 条（21.25） */
  { cat: '整张表联立：品名 × 省、市', ex: '3 个省 × 3 个品名的表，6 个各 3 家企业的格子排成一圈，各省合计、各品名的全国合计都可见（21.24 的反例一）；另把同样的构造放到“省 × 大类”上', exp: '整张表联立检查以后，把表上发布的数任意加减，得不到不满足 PV-02、PV-03 的合计；判定按从严口径（假定厂家知道哪些格子本来就没有数据）。联立检查没有实现、没有通过本用例以前，这两类表不出数', tag: 'V0.25', fresh: true },
  { cat: '整张表联立：全国带时间的表', ex: '全国的“品名 × 时间”“大类 × 时间”，若干个“品名 × 周期”的格子不够门槛、排成一圈，各品名的时间范围合计、各周期的合计都可见', exp: '把表上发布的数任意加减，得不到不满足 PV-02、PV-03 的合计。上线门槛：本用例没有通过以前，上游任何出数功能不得上线', tag: 'V0.25', fresh: true },
  { cat: '只凭合计能算出', ex: '从严口径：某个省在一张表里只有一个品名有数据，厂家知道其余各格本来就是空的；这个省的合计可见，那一格不够门槛', exp: '这个省的合计不显示（或按 N-105（1）定下来的办法处理）；用发布的数算不出那一格。N-105（1）没有设计出来以前，这类表不出数', tag: 'V0.25', fresh: true },
  { cat: '分地区的品名查询只能选整周期', ex: '“品名 × 省、市”放开以后，按省看某个品名，时间范围选“11 月 1 日至 23 日”；另一次选全国、同一个品名、同一个时间范围', exp: '第一种请求被拒绝，提示只能选整周期，五个出口一样；第二种照常出数。两次分地区的整周期查询相减，得不到某几天的数', tag: 'V0.25', fresh: true },
  { cat: '联立检查不少于逐对追加屏蔽', ex: '一张分省的规格明细表，逐对追加屏蔽隐藏了若干格子；整张表联立检查又多隐藏一个格子，同一行的“其他”因此变大，原来并进去的某个格子单独看已经够门槛', exp: '逐对追加屏蔽隐藏的格子一律保持隐藏，不因为联立检查而放出来；联立检查以后显示的格子是逐对追加屏蔽以后显示的格子的子集', tag: 'V0.25', fresh: true },
  /* 需求文档 V0.26 附录 C 增补的 6 条（21.26）。“分组差分：出数时逐格检查”的期望里有 N-106（1）（3）的暂取，原文就写明待确认 */
  { cat: '销售大区：成员不单独显示时不出数', ex: '大区 = H 省 + V 省。某个品名、某个周期上 H 省只有 3 家企业、不单独显示，V 省单独显示，大区合计 9 家。另三种情形：H 省的合计看得到，但这个品名不单独显示；H 省这一格自己够门槛，但陪别的格子一起隐藏，或者被整张表联立检查多隐藏；建大区时 H 省这一格看得到，这个周期看不到', exp: '四种情形大区这一格都不出数（按原来的分组整体判定会出，减去 V 省就是 H 省）。五个出口一样', tag: 'V0.26', fresh: true },
  { cat: '销售大区：没有数据的成员', ex: '大区含三个省，其中一个省在这个品名、这个周期上没有数据，另两个省单独显示', exp: '大区这一格出数，等于两个省的数之和。本用例以从严口径为前提；口径若改，这一条要重新评估', tag: 'V0.26', fresh: true },
  { cat: '销售大区的数等于成员显示的数之和', ex: '任取能出数的大区格子；同一个厂家建几个互相重叠的大区；把大区的数和全国的数、各省各市显示的数放在一起任意加减', exp: '每个大区格子都等于它各个成员显示的数之和，和成员的数出自同一次计算；任意加减得不到没有单独显示的数', tag: 'V0.26', fresh: true },
  { cat: '销售大区不出企业数区间和价格', ex: '在看板、多维查询、导出、定时发送、拉取接口按销售大区要贡献企业数区间、价格、量价', exp: '五个出口都不给：大区的格子不带贡献企业数区间；按销售大区的价格、量价不出', tag: 'V0.26', fresh: true },
  { cat: '分组差分：出数时逐格检查', ex: '同一个厂家的两个大区只相差 1 个市（新建的，或者改划分改成这样的）；某个品名、某个周期上这个市不满足披露条件，另一个品名上满足', exp: '两个大区都能保存，保存时不提示够不够门槛。出数时，差集不满足门槛的那一格不出数，满足的格子照出；不出的格子和其他不显示的格子显示得一样。不出的是哪一个大区的格子、差集里的成员都没有数据时怎么算，待确认（N-106（1）（3）），答复以前按后创建的不出、按不通过', tag: 'V0.26', fresh: true },
  { cat: '改划分以后的历史', ex: '大区“苏南”（苏州、无锡、常州）查过 11 月上旬并导出；之后改成再加上镇江；再查 11 月上旬', exp: '11 月上旬按新划分重算，和以前查到的可以不同；已导出的文件不变。新旧两个数相减，得到的只能是镇江在这一格单独显示的数（镇江不单独显示时新划分这一格不出数），得不到没有单独显示的数', tag: 'V0.26', fresh: true },
]

/** 一起改的变更单上各项的先后：k 在前，其余 k_价、最小回补批量（接口的 pair.partners 也是这个顺序） */
export const PAIR_ORDER = [K_CODE, K_PRICE_CODE, BATCH_CODE]
/** 一起改的变更单上各项的名称（原型 bothItems） */
export const PAIR_ITEM_NAME: Record<string, string> = { [K_CODE]: '单元格最小贡献企业数（k）', [K_PRICE_CODE]: '价格单元格最小有价企业数（k_价）', [BATCH_CODE]: '最小回补批量' }
/** 各项的前后值合成一句时各自的叫法，变更单在列表里的名称也用它 */
export const PAIR_ITEM_SHORT: Record<string, string> = { [K_CODE]: 'k', [K_PRICE_CODE]: 'k_价', [BATCH_CODE]: '最小回补批量' }
/** 一起改的变更单在列表里的名称（原型 bothDraft）：“一起改：k、最小回补批量” */
export const pairName = (codes: string[]): string => `一起改：${codes.map((c) => PAIR_ITEM_SHORT[c] ?? c).join('、')}`
/** 能操作这一页的两个角色，页面上几处说明都这样写（权限表“防反推参数”一行） */
export const OPERATORS = '安全审计员或超级管理员'

/** “品名以下查询的整周期”业务方确认的取值：所有大类都是旬（需求文档 V0.14，PRD 07 PG-O11） */
export const WHOLE_DEFAULT = '全部大类旬'

/* 页面照原型画出来、但现在契约里没有的数据，各自等什么。页面上的说明都从这里取 */
export const WAITING = {
  stats: '指标卡里显示“—”的数现在没有接口：反推测试用例集的通过数和上次执行时间等“反推测试用例集”（T-M4-13）；全平台屏蔽率还没有统计接口。',
  run: '执行反推测试用例集还没有接口，等“反推测试用例集”（T-M4-13）',
  tests: '用例数、上次执行时间、结果和执行记录现在没有接口，显示“—”：等“反推测试用例集”（T-M4-13）、“多粒度一致性回归”（T-M4-14）。类别、典型用例、期望结果是需求文档里用例集的清单。',
  runLog: '执行记录还没有接口，等“反推测试用例集”（T-M4-13）。',
  gate: '价格闸口的状态在“价格数据管控”页看（T-M4-16）',
  mask: '屏蔽率的统计（按大类、按周的趋势、按“地区 × 大类”）还没有接口，也还没有任务认领；有了以后这里按原型画两张图和一张表。',
  maskColumn: '近 30 日量指标屏蔽率还没有统计接口，显示“—”。',
  downstreamCount: '入驻下游企业的家数还没有汇总接口，公告里写“—”',
  noSpecParam: '后端没有把“最细规格粒度”登记成全局参数：规格层级按大类配置，这里写的是下方“分品类披露粒度”的汇总，去全品类主数据工作台修改',
  wholeByCategory: '整周期按大类配置，这里写的是下方“分品类披露粒度”的汇总，去全品类主数据工作台修改',
  noParam: '接口没有返回这项参数',
  readonly: '当前角色只能查看（修改和复核要安全审计员或超级管理员）',
  inReview: '这项参数有变更待复核，复核完成后才能再提交',
  granularityForbidden: '没有权限查看分品类披露粒度',
  granularityFailed: '分品类披露粒度没有取到',
} as const

// ---------------------------------------------------------------- 时间

const TIME_FORMAT = new Intl.DateTimeFormat('en-CA', {
  timeZone: 'Asia/Shanghai',
  year: 'numeric',
  month: '2-digit',
  day: '2-digit',
  hour: '2-digit',
  minute: '2-digit',
  hourCycle: 'h23',
})

function parts(t: Date): Record<string, string> | null {
  if (Number.isNaN(t.getTime())) return null
  return Object.fromEntries(TIME_FORMAT.formatToParts(t).map((x) => [x.type, x.value]))
}

/** 接口里带时区的时间写成“2026-11-23 15:40”，一律按北京时间 */
export function timeText(iso: string | undefined): string {
  if (!iso) return NO_DATA
  const p = parts(new Date(iso))
  return p ? `${p.year}-${p.month}-${p.day} ${p.hour}:${p.minute}` : iso
}

/** 只要日期：“2026-11-23”，按北京时间 */
export function dateText(iso: string | undefined): string {
  if (!iso) return NO_DATA
  const p = parts(new Date(iso))
  return p ? `${p.year}-${p.month}-${p.day}` : iso
}

/** 北京时间的今天 */
export function today(now: Date = new Date()): string {
  const p = parts(now)!
  return `${p.year}-${p.month}-${p.day}`
}

/** 某一天往后（或往前）几天，照原型的 STP.addDays */
export function addDays(date: string, days: number): string {
  const [y, m, d] = date.split('-').map(Number)
  return new Date(Date.UTC(y, m - 1, d + days)).toISOString().slice(0, 10)
}

/** 日期选择里的一格是哪一天（“2026-11-23”）：格子是浏览器本地时区的那一天，照原型的 STP.dateStr 按本地的年月日写 */
export function cellDate(d: Date): string {
  const two = (n: number): string => String(n).padStart(2, '0')
  return `${d.getFullYear()}-${two(d.getMonth() + 1)}-${two(d.getDate())}`
}

/** 北京时间某日 0 时，写成接口要的时刻 */
export const startOfDay = (date: string): string => `${date}T00:00:00+08:00`
