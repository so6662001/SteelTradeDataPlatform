/* 运营后台“地区与仓库”页面的 mock（行政区划 8 个操作、标准仓库 7 个操作）。
 *
 * 示例数据是原型页面 docs/prototype/admin/master-region.html 用的那些：
 * - 省、市的名单和各自的销量占比取自原型的 mock.js（M.provinces），用 proto() 取，不抄。
 * - 行政区划代码、七个市的区县、17 个示例仓库、五条变更日志写在那个页面自己的脚本里，不在 mock.js 里；
 *   读原型文件只许经过 src/mock/prototype.ts（tests/devtools 里有检查），它现在只读 mock.js 和 app.js，
 *   所以这几样是照页面的脚本原样转写在下面的（PROTO_ 开头的常量），算企业数的式子也照页面的写。
 *   原型那一页改了，这里要跟着改。
 *
 * 和后端现在的行为对齐的地方：
 * - 原型里的“使用企业数”照原型给；这里新建出来的仓库给 null（后端在企业的仓库映射做出来以前一律给 null，页面两种都要能显示）。
 * - 仓库映射率、待确认的映射数给 null：原型里这两个数写在模板里，后端这一批没有。
 * - 行政区划只读，只能用“同步行政区划”改；仓库的新增、修改、停用、合并直接生效并记变更日志。
 * - 改过的数据放在内存里，刷新页面就回到原型的样子。 */
import type {
  Region,
  RegionChangeAction,
  RegionChangeLog,
  RegionDetail,
  RegionLevel,
  RegionSyncBatch,
  RegionSyncChange,
  RegionSyncDiff,
  RegionSyncRequest,
  Warehouse,
} from '@/api/sdp-biz-api'
import type { OperationTypes } from '@/api/operations'
import { proto } from '../prototype'
import { mockError, type MockRegistry } from '../registry'

interface ProtoNode {
  code: string
  name: string
  full: string
  level: 1 | 2 | 3
  ents: number
  children?: ProtoNode[]
}

interface ProtoWarehouse {
  code: string
  name: string
  prov: string
  city: string
  dist: string
  addr: string
  alias: string[]
  ents: number
  status: string
}

interface ProtoLog {
  time: string
  by: string
  obj: string
  what: string
  impact: string
}

interface ProtoPage {
  tree: ProtoNode[]
  whs: ProtoWarehouse[]
  logs: ProtoLog[]
}

/** 原型 mock.js 里的一个省：名称不带“省”“市”，cities 的每一项是 [市名, 在本省的占比, 企业数] */
interface ProtoProvince {
  name: string
  muni?: boolean
  share: number
  cities: [string, number, number][]
}

/* ---- 以下到 PROTO_VERSION 为止，照原型页面的脚本转写 ---- */

const PROTO_PCODE: Record<string, string> = { 江苏: '320000', 浙江: '330000', 上海: '310000', 山东: '370000', 广东: '440000', 河北: '130000', 安徽: '340000', 河南: '410000', 天津: '120000', 湖北: '420000', 福建: '350000', 四川: '510000', 湖南: '430000', 陕西: '610000', 辽宁: '210000', 江西: '360000', 重庆: '500000', 甘肃: '620000' }
const PROTO_CCODE: Record<string, string> = { 苏州市: '320500', 无锡市: '320200', 南京市: '320100', 常州市: '320400', 徐州市: '320300', 南通市: '320600', 扬州市: '321000', 连云港市: '320700', 宿迁市: '321300', 杭州市: '330100', 宁波市: '330200', 绍兴市: '330600', 温州市: '330300', 嘉兴市: '330400', 金华市: '330700', 上海市: '310100', 济南市: '370100', 青岛市: '370200', 临沂市: '371300', 潍坊市: '370700', 淄博市: '370300', 佛山市: '440600', 广州市: '440100', 东莞市: '441900', 深圳市: '440300', 唐山市: '130200', 石家庄市: '130100', 邯郸市: '130400', 合肥市: '340100', 马鞍山市: '340500', 芜湖市: '340200', 郑州市: '410100', 洛阳市: '410300', 天津市: '120100', 武汉市: '420100', 福州市: '350100', 厦门市: '350200', 成都市: '510100', 长沙市: '430100', 西安市: '610100', 沈阳市: '210100', 大连市: '210200', 南昌市: '360100', 重庆市: '500100', 兰州市: '620100' }
const PROTO_DIST: Record<string, [string, string][]> = {
  苏州市: [['虎丘区', '320505'], ['吴中区', '320506'], ['相城区', '320507'], ['姑苏区', '320508'], ['吴江区', '320509'], ['常熟市', '320581'], ['张家港市', '320582'], ['昆山市', '320583'], ['太仓市', '320585']],
  无锡市: [['锡山区', '320205'], ['惠山区', '320206'], ['滨湖区', '320211'], ['梁溪区', '320213'], ['新吴区', '320214'], ['江阴市', '320281'], ['宜兴市', '320282']],
  上海市: [['黄浦区', '310101'], ['闵行区', '310112'], ['宝山区', '310113'], ['嘉定区', '310114'], ['浦东新区', '310115'], ['松江区', '310117'], ['青浦区', '310118']],
  杭州市: [['上城区', '330102'], ['拱墅区', '330105'], ['萧山区', '330109'], ['余杭区', '330110'], ['临平区', '330113']],
  唐山市: [['路北区', '130203'], ['丰南区', '130207'], ['丰润区', '130208'], ['曹妃甸区', '130209'], ['迁安市', '130283']],
  佛山市: [['禅城区', '440604'], ['南海区', '440605'], ['顺德区', '440606'], ['三水区', '440607']],
  天津市: [['东丽区', '120110'], ['北辰区', '120113'], ['滨海新区', '120116'], ['静海区', '120118']],
}

const W = (code: string, name: string, prov: string, city: string, dist: string, addr: string, alias: string[], ents: number, status?: string): ProtoWarehouse => ({ code, name, prov, city, dist, addr, alias, ents, status: status || '启用' })

const PROTO_WAREHOUSES: ProtoWarehouse[] = [
  W('WH-320500-001', '苏州望亭库', '江苏省', '苏州市', '相城区', '相城区望亭镇迎湖路 88 号', ['望亭库', '望亭钢材库', '苏州望亭', '望亭 1 号库', '望亭物流库', '望亭仓'], 84),
  W('WH-320500-004', '苏州望亭物流园库', '江苏省', '苏州市', '相城区', '相城区望亭镇迎湖路 88 号东门', ['望亭物流园', '望亭园区库'], 9, '疑似重复'),
  W('WH-320500-002', '苏州浒关钢材库', '江苏省', '苏州市', '虎丘区', '虎丘区浒墅关镇兴贤路 16 号', ['浒关库', '浒墅关库', '新区浒关', '浒关钢材市场库', '浒关仓'], 61),
  W('WH-320500-003', '张家港金港物流 3 号库', '江苏省', '苏州市', '张家港市', '张家港市金港街道港华路 5 号', ['金港 3 号库', '张家港保税库', '港华路库'], 37),
  W('WH-320200-001', '无锡惠山库', '江苏省', '无锡市', '惠山区', '惠山区钱桥街道盛岸西路 210 号', ['惠山库', '钱桥库', '无锡钱桥', '惠山钢材库', '盛岸库', '惠山 A 库', '钱桥钢材市场'], 126),
  W('WH-320200-002', '无锡锡山东港库', '江苏省', '无锡市', '锡山区', '锡山区东港镇东湖塘路 36 号', ['东港库', '锡山东港', '东湖塘库', '东港钢材库'], 73),
  W('WH-320200-003', '江阴滨江钢材库', '江苏省', '无锡市', '江阴市', '江阴市滨江西路 128 号', ['滨江库', '江阴滨江', '江阴港库'], 48),
  W('WH-310100-001', '上海宝山库', '上海市', '上海市', '宝山区', '宝山区蕴川路 1500 号', ['宝山库', '蕴川路库', '上海宝山钢材库', '宝山 1 库', '蕴川库', '宝山仓', '月浦库', '宝山物流库'], 152),
  W('WH-310100-002', '上海蕴川钢材库', '上海市', '上海市', '宝山区', '宝山区蕴川路 2666 号', ['蕴川钢材库', '罗泾库', '宝山罗泾', '蕴川 2 库', '罗泾钢材库'], 96),
  W('WH-310100-003', '上海松江九亭库', '上海市', '上海市', '松江区', '松江区九亭镇久富路 300 号', ['九亭库', '松江九亭'], 34),
  W('WH-330100-001', '杭州临平港区库', '浙江省', '杭州市', '临平区', '临平区崇贤街道运河路 9 号', ['崇贤库', '临平港库', '崇贤港', '杭州崇贤', '运河库', '崇贤钢材库'], 88),
  W('WH-330100-002', '杭州半山钢材库', '浙江省', '杭州市', '拱墅区', '拱墅区半山街道石塘路 45 号', ['半山库', '石塘库', '杭州半山'], 42),
  W('WH-130200-001', '唐山丰润物流园库', '河北省', '唐山市', '丰润区', '丰润区林荫南路 77 号', ['丰润库', '丰润物流园', '唐山丰润', '林荫路库'], 67),
  W('WH-130200-002', '唐山曹妃甸港储库', '河北省', '唐山市', '曹妃甸区', '曹妃甸区通港大道 12 号', ['曹妃甸库', '港储库'], 29),
  W('WH-440600-001', '佛山乐从钢材物流库', '广东省', '佛山市', '顺德区', '顺德区乐从镇兴乐路 168 号', ['乐从库', '乐从钢材库', '顺德乐从', '乐从一期', '乐从物流', '乐从仓', '兴乐路库', '乐从 A 区', '乐从钢材市场库'], 174),
  W('WH-440600-002', '佛山南海里水库', '广东省', '佛山市', '南海区', '南海区里水镇和顺大道 58 号', ['里水库', '南海里水', '和顺库'], 51),
  W('WH-120100-001', '天津北辰陆路港库', '天津市', '天津市', '北辰区', '北辰区陆路港物流园九纬路 6 号', ['北辰库', '陆路港库', '天津陆港', '北辰陆港', '九纬路库'], 92),
]

const PROTO_LOGS: ProtoLog[] = [
  { time: '2026-11-23 15:40', by: '赵启明', obj: '仓库 · 无锡惠山库', what: '新增别名“钱桥钢材市场”', impact: '7 家企业的待映射数据自动回补' },
  { time: '2026-11-20 10:12', by: '赵启明', obj: '仓库 · 上海宝山库', what: '合并“上海月浦钢材库”到“上海宝山库”（同属上海市）', impact: '23 家企业，省、市层级聚合不变' },
  { time: '2026-11-17 09:30', by: '赵启明', obj: '仓库 · 佛山南海里水库', what: '新增标准仓库', impact: '来自仓库映射待确认队列，51 家企业' },
  { time: '2026-11-12 14:05', by: '系统', obj: '行政区划', what: '与国家标准 2025 版比对，无新增、撤并', impact: '无' },
  { time: '2026-11-05 11:20', by: '林若彤', obj: '仓库 · 唐山丰润物流园库', what: '地址更正：林荫路 → 林荫南路 77 号', impact: '所在市未变，不影响聚合' },
]

/* 原型页面顶上写的“版本 2025” */
const PROTO_VERSION = '2025'

interface RegionRow extends Region {
  successorCode: string | null
  /** 原型里这个地区的企业数；同步时新增的地区没有 */
  enterpriseCount: number | null
}

interface State {
  regions: RegionRow[]
  warehouses: Warehouse[]
  logs: RegionChangeLog[]
  syncs: RegionSyncBatch[]
  syncChanges: Record<string, RegionSyncChange[]>
  version: string
  nextId: number
}

const LEVELS: Record<1 | 2 | 3, RegionLevel> = { 1: 'province', 2: 'city', 3: 'district' }
const DEFAULT_PAGE_SIZE = 20
const MAX_PAGE_SIZE = 100
const MAX_DIFF_ROWS = 500
/* 原型的仓库没有“最后一次变更的时间”：变更日志里提到它的用那一条的时间，没提到的用这个 */
const PROTO_BASE_TIME = '2026-11-01T09:00:00+08:00'

/* 照原型页面的脚本搭出它的行政区划树：省、市来自 M.provinces，代码和区县来自上面的常量 */
function loadPage(): ProtoPage {
  const tree: ProtoNode[] = proto<ProtoProvince[]>('M.provinces').map((p) => {
    const pe = Math.round(p.share * 26000)
    const provinceName = p.name + (p.muni ? '市' : '省')
    return {
      code: PROTO_PCODE[p.name],
      name: provinceName,
      full: provinceName,
      level: 1,
      ents: pe,
      children: p.cities.map((c): ProtoNode => {
        const ce = Math.round(pe * c[1] * (p.cities.length > 1 ? 1.08 : 1))
        const full = p.muni ? `${c[0]}（市辖区）` : `${p.name}省 · ${c[0]}`
        return {
          code: PROTO_CCODE[c[0]],
          name: p.muni ? '市辖区' : c[0],
          full,
          level: 2,
          ents: ce,
          children: (PROTO_DIST[c[0]] ?? []).map((d, i): ProtoNode => {
            const w = [0.22, 0.18, 0.16, 0.13, 0.1, 0.08, 0.06, 0.04, 0.03][i] || 0.03
            return { code: d[1], name: d[0], full: `${full} · ${d[0]}`, level: 3, ents: Math.round(ce * w * 1.2) }
          }),
        }
      }),
    }
  })
  const missing = tree.flatMap((p) => [p, ...(p.children ?? [])]).filter((n) => !n.code)
  if (missing.length) throw new Error(`原型的省、市名单里有这里没有代码的：${missing.map((n) => n.full).join('、')}。原型改了，这个文件要跟着改`)
  return { tree, whs: PROTO_WAREHOUSES.map((w) => ({ ...w, alias: [...w.alias] })), logs: PROTO_LOGS }
}

/** 原型写的是“2026-11-23 15:40”，接口里是带时区的时间 */
function protoTime(text: string): string {
  return `${text.replace(' ', 'T')}:00+08:00`
}

function nowText(): string {
  return `${new Date(Date.now() + 8 * 3600 * 1000).toISOString().slice(0, 19)}+08:00`
}

function operatorName(): string {
  return proto<Record<string, { user: string }>>('STP.PORTALS').admin.user
}

function normalize(text: string): string {
  return text.replace(/\s+/g, '').toLowerCase()
}

function actionOf(log: ProtoLog): RegionChangeAction {
  if (!log.obj.startsWith('仓库')) return 'sync'
  if (log.what.startsWith('合并')) return 'merge'
  if (log.what.startsWith('新增标准仓库')) return 'create'
  return 'update'
}

function initialState(): State {
  const page = loadPage()
  const regions: RegionRow[] = []
  const walk = (node: ProtoNode, parent: ProtoNode | null): void => {
    regions.push({
      regionCode: node.code,
      name: node.name,
      fullName: node.full,
      level: LEVELS[node.level],
      parentCode: parent ? parent.code : null,
      status: 'enabled',
      successorCode: null,
      enterpriseCount: node.ents,
    })
    for (const child of node.children ?? []) walk(child, node)
  }
  for (const province of page.tree) walk(province, null)
  /* 原型的树按销量占比排；接口按代码排 */
  regions.sort((a, b) => a.regionCode.localeCompare(b.regionCode))

  const provinceOf = (name: string): ProtoNode => {
    const found = page.tree.find((p) => p.name === name)
    if (!found) throw new Error(`原型的示例仓库在“${name}”，行政区划里没有这个省级`)
    return found
  }
  /* 原型里直辖市的地级节点叫“市辖区”，示例仓库的所在市写的是直辖市自己的名字 */
  const cityOf = (province: ProtoNode, name: string): ProtoNode => {
    const found = (province.children ?? []).find((c) => c.name === name || (c.name === '市辖区' && province.name === name))
    if (!found) throw new Error(`原型的示例仓库在“${name}”，行政区划里没有这个地级`)
    return found
  }

  const warehouses: Warehouse[] = page.whs.map((w, index) => {
    const province = provinceOf(w.prov)
    const city = cityOf(province, w.city)
    const district = (city.children ?? []).find((d) => d.name === w.dist)
    const mentioned = page.logs.find((log) => log.obj === `仓库 · ${w.name}`)
    return {
      warehouseId: String(1001 + index),
      warehouseCode: w.code,
      name: w.name,
      address: w.addr,
      provinceCode: province.code,
      provinceName: province.name,
      cityCode: city.code,
      cityName: w.city,
      districtCode: district ? district.code : null,
      districtName: district ? district.name : null,
      regionName: [province.name, w.city === w.prov ? null : w.city, district?.name].filter(Boolean).join(' · '),
      aliases: [...w.alias],
      aliasCount: w.alias.length,
      enterpriseCount: w.ents,
      status: w.status === '停用' ? 'disabled' : 'enabled',
      suspectedDuplicate: w.status === '疑似重复',
      duplicateOfId: null,
      mergedIntoId: null,
      updatedAt: mentioned ? protoTime(mentioned.time) : PROTO_BASE_TIME,
    }
  })
  for (const w of warehouses) {
    if (w.suspectedDuplicate) w.duplicateOfId = similarOf(warehouses, w)?.warehouseId ?? null
  }

  const version = PROTO_VERSION
  const logs: RegionChangeLog[] = page.logs.map((log, index) => {
    const isWarehouse = log.obj.startsWith('仓库')
    const name = isWarehouse ? log.obj.replace(/^仓库 · /, '') : log.obj
    return {
      logId: String(9000 + page.logs.length - index),
      occurredAt: protoTime(log.time),
      operatorName: log.by,
      objectType: isWarehouse ? 'warehouse' : 'region',
      objectId: isWarehouse ? (warehouses.find((w) => w.name === name)?.warehouseId ?? '0') : '1',
      objectName: name,
      action: actionOf(log),
      content: log.what,
      impact: log.impact === '无' ? null : log.impact,
    }
  })
  const regionLog = page.logs.find((log) => !log.obj.startsWith('仓库'))
  const syncs: RegionSyncBatch[] = [
    {
      syncId: '1',
      version,
      origin: 'seed',
      sourceNote: '原型的示例数据，只有原型页面上出现的省、市、区县',
      addedCount: regions.length,
      renamedCount: 0,
      movedCount: 0,
      disabledCount: 0,
      reenabledCount: 0,
      operatorName: regionLog?.by ?? '系统',
      appliedAt: regionLog ? protoTime(regionLog.time) : PROTO_BASE_TIME,
    },
  ]
  return { regions, warehouses, logs, syncs, syncChanges: { '1': [] }, version, nextId: 2001 }
}

let current: State | null = null

function state(): State {
  return (current ??= initialState())
}

/** 把改过的示例数据放回原型的样子。给测试和“开发设置”用 */
export function resetMasterRegionMock(): void {
  current = null
}

// ---------------------------------------------------------------- 行政区划

function regionOf(code: string): RegionRow | undefined {
  return state().regions.find((r) => r.regionCode === code)
}

function requireRegion(code: string): RegionRow {
  const found = regionOf(code)
  if (!found) throw mockError(3601, '行政区划代码不存在', 404)
  return found
}

function publicRegion(r: RegionRow): Region {
  return { regionCode: r.regionCode, name: r.name, fullName: r.fullName, level: r.level, parentCode: r.parentCode, status: r.status }
}

function levelNo(level: RegionLevel): number {
  return level === 'province' ? 1 : level === 'city' ? 2 : 3
}

function inRegion(w: Warehouse, r: RegionRow): boolean {
  if (r.level === 'province') return w.provinceCode === r.regionCode
  if (r.level === 'city') return w.cityCode === r.regionCode
  return w.districtCode === r.regionCode
}

function warehouseCountOf(r: RegionRow): number {
  return state().warehouses.filter((w) => w.status !== 'merged' && inRegion(w, r)).length
}

function fullNameOf(name: string, parent: RegionRow | undefined): string {
  return parent ? `${parent.fullName} · ${name}` : name
}

function pageSizeOf(value: number | undefined): number {
  if (value === undefined) return DEFAULT_PAGE_SIZE
  if (!Number.isInteger(value) || value < 1 || value > MAX_PAGE_SIZE) throw mockError(2003, '请求参数格式不正确：pageSize')
  return value
}

/* 游标在 mock 里就是“从第几条开始”；后端的游标是不透明的字符串，页面不要去解它 */
function slice<T>(all: T[], cursor: string | undefined, pageSize: number | undefined): { items: T[]; nextCursor: string | null } {
  const size = pageSizeOf(pageSize)
  if (cursor !== undefined && !/^[0-9]{1,9}$/.test(cursor)) throw mockError(2003, '请求参数格式不正确：cursor')
  const from = cursor === undefined ? 0 : Number(cursor)
  const items = all.slice(from, from + size)
  return { items, nextCursor: from + size < all.length ? String(from + size) : null }
}

function latestSync(): RegionSyncBatch {
  return state().syncs[0]
}

function diffOf(body: RegionSyncRequest): RegionSyncChange[] {
  if (!body || typeof body.version !== 'string' || !body.version.trim() || typeof body.sourceNote !== 'string' || !Array.isArray(body.items) || typeof body.full !== 'boolean') {
    throw mockError(2002, '请求参数不正确：version、sourceNote、full、items 都要给')
  }
  const changes: RegionSyncChange[] = []
  const listed = new Set<string>()
  for (const item of body.items) {
    if (!/^[0-9]{6}$/.test(item.regionCode ?? '') || !item.name?.trim() || !['province', 'city', 'district'].includes(item.level)) {
      throw mockError(2601, `行政区划清单不合法：${String(item.regionCode)}`)
    }
    if (listed.has(item.regionCode)) throw mockError(2601, `行政区划清单不合法：${item.regionCode} 出现了两次`)
    listed.add(item.regionCode)
    const parentCode = item.parentCode ?? null
    if ((item.level === 'province') !== (parentCode === null)) throw mockError(2601, `行政区划清单不合法：${item.regionCode} 的上级不对`)
    const old = regionOf(item.regionCode)
    const base = { regionCode: item.regionCode, level: item.level, successorCode: null, warehouseCount: null }
    if (!old) {
      changes.push({ ...base, changeType: 'added', oldName: null, newName: item.name, oldParentCode: null, newParentCode: parentCode })
      continue
    }
    if (old.level !== item.level) throw mockError(2601, `行政区划清单不合法：${item.regionCode} 的层级和字典里的不一样`)
    if (old.status === 'disabled') changes.push({ ...base, changeType: 'reenabled', oldName: old.name, newName: item.name, oldParentCode: old.parentCode, newParentCode: parentCode })
    if (old.name !== item.name) changes.push({ ...base, changeType: 'renamed', oldName: old.name, newName: item.name, oldParentCode: old.parentCode, newParentCode: parentCode })
    if (old.parentCode !== parentCode) changes.push({ ...base, changeType: 'moved', oldName: old.name, newName: item.name, oldParentCode: old.parentCode, newParentCode: parentCode })
  }
  const retire = (r: RegionRow, successorCode: string | null): void => {
    if (r.status === 'disabled' || changes.some((c) => c.regionCode === r.regionCode && c.changeType === 'disabled')) return
    changes.push({ regionCode: r.regionCode, changeType: 'disabled', level: r.level, oldName: r.name, newName: null, oldParentCode: r.parentCode, newParentCode: null, successorCode, warehouseCount: warehouseCountOf(r) })
  }
  for (const item of body.retired ?? []) {
    const old = regionOf(item.regionCode)
    if (!old || listed.has(item.regionCode)) throw mockError(2601, `行政区划清单不合法：${String(item.regionCode)} 不能停用`)
    retire(old, item.successorCode ?? null)
  }
  if (body.full) {
    /* 完整清单：清单里出现了的上级下面，字典里启用而清单里没有的下级停用。省级只能明确写在 retired 里 */
    for (const r of state().regions) {
      if (r.parentCode !== null && listed.has(r.parentCode) && !listed.has(r.regionCode)) retire(r, null)
    }
  }
  return changes
}

function count(changes: RegionSyncChange[], type: RegionSyncChange['changeType']): number {
  return changes.filter((c) => c.changeType === type).length
}

function previewSync(body: RegionSyncRequest): RegionSyncDiff {
  const changes = diffOf(body)
  return {
    baseSyncId: latestSync().syncId,
    addedCount: count(changes, 'added'),
    renamedCount: count(changes, 'renamed'),
    movedCount: count(changes, 'moved'),
    disabledCount: count(changes, 'disabled'),
    reenabledCount: count(changes, 'reenabled'),
    changeCount: changes.length,
    changes: changes.slice(0, MAX_DIFF_ROWS),
    truncated: changes.length > MAX_DIFF_ROWS,
  }
}

function applySync(body: RegionSyncRequest): RegionSyncBatch {
  const changes = diffOf(body)
  if (typeof body.baseSyncId !== 'string' || !body.baseSyncId) throw mockError(2002, '请求参数不正确：baseSyncId')
  if (body.baseSyncId !== latestSync().syncId) throw mockError(3609, '行政区划已经被更新过，请重新比对', 409)
  if (!changes.length) throw mockError(3610, '清单和字典一致，没有需要生效的变化', 409)
  const s = state()
  for (const c of changes) {
    const old = regionOf(c.regionCode)
    if (c.changeType === 'added') {
      s.regions.push({ regionCode: c.regionCode, name: c.newName ?? '', fullName: '', level: c.level, parentCode: c.newParentCode, status: 'enabled', successorCode: null, enterpriseCount: null })
    } else if (old && c.changeType === 'disabled') {
      old.status = 'disabled'
      old.successorCode = c.successorCode
    } else if (old) {
      old.status = 'enabled'
      old.successorCode = null
      old.name = c.newName ?? old.name
      old.parentCode = c.newParentCode
    }
  }
  /* 全称从省级往下算：上级的全称要先有 */
  for (const r of [...s.regions].sort((a, b) => levelNo(a.level) - levelNo(b.level))) r.fullName = fullNameOf(r.name, r.parentCode === null ? undefined : regionOf(r.parentCode))
  s.regions.sort((a, b) => a.regionCode.localeCompare(b.regionCode))
  const batch: RegionSyncBatch = {
    syncId: String(s.syncs.length + 1),
    version: body.version.trim(),
    origin: 'import',
    sourceNote: body.sourceNote,
    addedCount: count(changes, 'added'),
    renamedCount: count(changes, 'renamed'),
    movedCount: count(changes, 'moved'),
    disabledCount: count(changes, 'disabled'),
    reenabledCount: count(changes, 'reenabled'),
    operatorName: operatorName(),
    appliedAt: nowText(),
  }
  s.syncs.unshift(batch)
  s.syncChanges[batch.syncId] = changes
  s.version = batch.version
  addLog('region', batch.syncId, '行政区划', 'sync', `同步行政区划（${batch.version}）：新增 ${batch.addedCount}、更名 ${batch.renamedCount}、调整上级 ${batch.movedCount}、停用 ${batch.disabledCount}、重新启用 ${batch.reenabledCount}`, null)
  return batch
}

// ---------------------------------------------------------------- 标准仓库

function addLog(objectType: RegionChangeLog['objectType'], objectId: string, objectName: string, action: RegionChangeAction, content: string, impact: string | null): void {
  const s = state()
  s.logs.unshift({ logId: String(s.nextId++ + 10000), occurredAt: nowText(), operatorName: operatorName(), objectType, objectId, objectName, action, content, impact })
}

function requireWarehouse(id: string): Warehouse {
  const found = state().warehouses.find((w) => w.warehouseId === id)
  if (!found) throw mockError(3604, '标准仓库不存在', 404)
  return found
}

/* 原型判断“疑似重复”的办法：同一个市，地址的前 8 个字一样。后端的规则比这个细，mock 只求页面上看得到这个状态 */
function similarOf(all: Warehouse[], w: Warehouse): Warehouse | undefined {
  if (w.address.length < 8) return undefined
  return all.find((x) => x.warehouseId !== w.warehouseId && x.status === 'enabled' && x.cityCode === w.cityCode && x.address.slice(0, 8) === w.address.slice(0, 8))
}

function wordsOf(w: Warehouse): string[] {
  return [w.name, ...w.aliases].map(normalize)
}

function cleanAliases(name: string, aliases: unknown): string[] {
  if (aliases === undefined) return []
  if (!Array.isArray(aliases) || aliases.some((a) => typeof a !== 'string' || !a.trim())) throw mockError(2002, '请求参数不正确：aliases')
  const seen = new Set([normalize(name)])
  const result: string[] = []
  for (const alias of aliases as string[]) {
    const key = normalize(alias)
    if (seen.has(key)) continue
    seen.add(key)
    result.push(alias.trim())
  }
  return result
}

function rejectConflicts(cityCode: string, words: string[], selfId: string | null): void {
  for (const other of state().warehouses) {
    if (other.cityCode !== cityCode || other.warehouseId === selfId || other.status === 'merged') continue
    const taken = wordsOf(other)
    if (words.some((word) => taken.includes(word))) throw mockError(3603, `同一个地级市里已经有同名的标准仓库或别名：${other.name}`, 409)
  }
}

function requireName(name: unknown): string {
  if (typeof name !== 'string' || !name.trim()) throw mockError(2002, '请求参数不正确：name')
  if (name.trim().length > 64) throw mockError(2003, '请求参数格式不正确：name')
  return name.trim()
}

function refreshSuspected(cityCode: string): void {
  const all = state().warehouses
  for (const w of all) {
    if (w.cityCode !== cityCode || w.status !== 'enabled') continue
    /* 原型里标着“疑似重复”的保持原样；这里只给地址变了以后新撞上的补标记，目标没了的摘标记 */
    const target = all.find((x) => x.warehouseId === w.duplicateOfId && x.status === 'enabled')
    if (w.suspectedDuplicate && !target) {
      w.suspectedDuplicate = false
      w.duplicateOfId = null
    }
  }
}

function createWarehouse(body: OperationTypes['createWarehouse']['body']): Warehouse {
  const name = requireName(body?.name)
  if (typeof body.cityCode !== 'string' || !body.cityCode) throw mockError(2002, '请求参数不正确：cityCode')
  if (!/^[0-9]{6}$/.test(body.cityCode)) throw mockError(2003, '请求参数格式不正确：cityCode')
  const city = regionOf(body.cityCode)
  const district = body.districtCode ? regionOf(body.districtCode) : undefined
  const notUsable = '所在地区不能用：要选到启用的地级，区县要是所选地级的下级'
  if (!city || city.level !== 'city' || city.status !== 'enabled' || city.parentCode === null) throw mockError(3602, notUsable, 409)
  if (body.districtCode && (!district || district.parentCode !== city.regionCode || district.status !== 'enabled')) throw mockError(3602, notUsable, 409)
  const aliases = cleanAliases(name, body.aliases)
  rejectConflicts(city.regionCode, [name, ...aliases].map(normalize), null)
  const s = state()
  const province = requireRegion(city.parentCode)
  const seq = Math.max(0, ...s.warehouses.filter((w) => w.cityCode === city.regionCode).map((w) => Number(w.warehouseCode.slice(-3)))) + 1
  const cityName = city.name === '市辖区' ? province.name : city.name
  const created: Warehouse = {
    warehouseId: String(s.nextId++),
    warehouseCode: `WH-${city.regionCode}-${String(seq).padStart(3, '0')}`,
    name,
    address: (body.address ?? '').trim(),
    provinceCode: province.regionCode,
    provinceName: province.name,
    cityCode: city.regionCode,
    cityName,
    districtCode: district ? district.regionCode : null,
    districtName: district ? district.name : null,
    regionName: [province.name, cityName === province.name ? null : cityName, district?.name].filter(Boolean).join(' · '),
    aliases,
    aliasCount: aliases.length,
    enterpriseCount: null,
    status: body.status === 'disabled' ? 'disabled' : 'enabled',
    suspectedDuplicate: false,
    duplicateOfId: null,
    mergedIntoId: null,
    updatedAt: nowText(),
  }
  const similar = created.status === 'enabled' ? similarOf(s.warehouses, created) : undefined
  if (similar) {
    created.suspectedDuplicate = true
    created.duplicateOfId = similar.warehouseId
  }
  s.warehouses.push(created)
  addLog('warehouse', created.warehouseId, name, 'create', `新增标准仓库（${created.warehouseCode}，${created.regionName}）`, null)
  return created
}

function updateWarehouse(id: string, body: OperationTypes['updateWarehouse']['body']): Warehouse {
  const w = requireWarehouse(id)
  if (w.status === 'merged') throw mockError(3605, '仓库已经合并到别的仓库，不能再操作', 409)
  const name = requireName(body?.name)
  if (typeof body.address !== 'string' || !Array.isArray(body.aliases) || !['enabled', 'disabled'].includes(body.status)) {
    throw mockError(2002, '请求参数不正确：name、address、aliases、status 都要给')
  }
  const aliases = cleanAliases(name, body.aliases)
  /* 改名：旧名称留作别名，企业以前按旧名称报上来的还对得上 */
  if (normalize(w.name) !== normalize(name) && !aliases.some((a) => normalize(a) === normalize(w.name))) aliases.push(w.name)
  rejectConflicts(w.cityCode, [name, ...aliases].map(normalize), id)
  const changed: string[] = []
  if (w.name !== name) changed.push(`名称由“${w.name}”改为“${name}”`)
  if (w.address !== body.address.trim()) changed.push('改了地址')
  if (w.aliases.join('\n') !== aliases.join('\n')) changed.push(`别名由 ${w.aliases.length} 个改为 ${aliases.length} 个`)
  const statusChanged = w.status !== body.status
  const action: RegionChangeAction = statusChanged && !changed.length ? (body.status === 'enabled' ? 'enable' : 'disable') : 'update'
  if (statusChanged) changed.push(body.status === 'enabled' ? '重新启用' : '停用')
  w.name = name
  w.address = body.address.trim()
  w.aliases = aliases
  w.aliasCount = aliases.length
  w.status = body.status
  w.updatedAt = nowText()
  if (w.status === 'disabled') {
    w.suspectedDuplicate = false
    w.duplicateOfId = null
  }
  refreshSuspected(w.cityCode)
  const impact = !statusChanged ? null : body.status === 'disabled' ? '不再作为自动匹配的候选，不能作为合并的目标；名称和别名仍然占着' : '重新作为自动匹配的候选'
  addLog('warehouse', id, name, action, changed.length ? changed.join('；') : '保存，内容没有变化', impact)
  return w
}

function mergePair(sourceId: string, targetId: unknown): { source: Warehouse; target: Warehouse } {
  const source = requireWarehouse(sourceId)
  if (typeof targetId !== 'string' || !targetId) throw mockError(2002, '请求参数不正确：targetId')
  if (source.status === 'merged') throw mockError(3605, '仓库已经合并到别的仓库，不能再操作', 409)
  const unavailable = '合并的目标要是另一个启用的仓库'
  if (sourceId === targetId) throw mockError(3607, unavailable, 409)
  const target = requireWarehouse(targetId)
  if (target.cityCode !== source.cityCode) throw mockError(3606, '只能合并同一个地级市里的仓库', 409)
  if (target.status !== 'enabled') throw mockError(3607, unavailable, 409)
  return { source, target }
}

function mergeWarehouse(sourceId: string, targetId: unknown): Warehouse {
  const { source, target } = mergePair(sourceId, targetId)
  const moved = [source.name, ...source.aliases]
  target.aliases = [...target.aliases, ...moved]
  target.aliasCount = target.aliases.length
  if (source.enterpriseCount !== null && target.enterpriseCount !== null) target.enterpriseCount += source.enterpriseCount
  target.updatedAt = nowText()
  if (target.duplicateOfId === source.warehouseId) {
    target.suspectedDuplicate = false
    target.duplicateOfId = null
  }
  source.aliases = []
  source.aliasCount = 0
  source.status = 'merged'
  source.mergedIntoId = target.warehouseId
  source.suspectedDuplicate = false
  source.duplicateOfId = null
  source.updatedAt = target.updatedAt
  for (const w of state().warehouses) {
    if (w.mergedIntoId === source.warehouseId) w.mergedIntoId = target.warehouseId
  }
  refreshSuspected(target.cityCode)
  addLog('warehouse', target.warehouseId, target.name, 'merge', `合并“${source.name}”到“${target.name}”（同属${target.cityName}）`, `别名迁移 ${moved.length} 个；省、市层级聚合不变`)
  return target
}

function listWarehouses(params: NonNullable<OperationTypes['listWarehouses']['params']>): OperationTypes['listWarehouses']['data'] {
  if (params.status !== undefined && !['enabled', 'disabled', 'merged'].includes(params.status)) throw mockError(2003, '请求参数格式不正确：status')
  const region = params.regionCode ? requireRegion(params.regionCode) : undefined
  const keyword = params.keyword ? normalize(params.keyword) : ''
  const rows = state()
    .warehouses.filter((w) => !region || inRegion(w, region))
    /* 和后端一样：不给状态时是启用和停用的，不含已合并的 */
    .filter((w) => (params.status === undefined ? w.status !== 'merged' : w.status === params.status))
    .filter((w) => !params.suspectedOnly || w.suspectedDuplicate)
    .filter((w) => !keyword || normalize(w.name + w.warehouseCode + w.aliases.join('')).includes(keyword))
    .sort((a, b) => a.warehouseCode.localeCompare(b.warehouseCode))
  return { ...slice(rows, params.cursor, params.pageSize), keywordTruncated: false }
}

const SYNC_EXAMPLE: RegionSyncRequest = {
  version: '2026',
  sourceNote: '示例：民政部公布的县级以上行政区划代码',
  full: false,
  items: [
    { regionCode: '320500', name: '苏州市', level: 'city', parentCode: '320000' },
    { regionCode: '320571', name: '苏州工业园区', level: 'district', parentCode: '320500' },
  ],
}

export function masterRegionMocks(mocks: MockRegistry<OperationTypes>): void {
  mocks.define('listRegions', {
    handler({ params }) {
      if (params.maxLevel !== undefined && ![1, 2, 3].includes(params.maxLevel)) throw mockError(2003, '请求参数格式不正确：maxLevel')
      if (params.parentCode !== undefined && !/^[0-9]{6}$/.test(params.parentCode)) throw mockError(2003, '请求参数格式不正确：parentCode')
      const keyword = params.keyword?.trim() ?? ''
      const items = state()
        .regions.filter((r) => params.parentCode === undefined || r.parentCode === params.parentCode)
        .filter((r) => params.maxLevel === undefined || levelNo(r.level) <= params.maxLevel)
        .filter((r) => !keyword || r.name.includes(keyword) || r.regionCode.startsWith(keyword))
        /* 不给上级也不给关键字时，和后端一样只到地级：区县要点开一个地级再取 */
        .filter((r) => params.parentCode !== undefined || keyword !== '' || params.maxLevel !== undefined || r.level !== 'district')
        .map(publicRegion)
      return { items }
    },
    examples: [
      { name: '省级和地级的全部', before: resetMasterRegionMock },
      { name: '一个地级下面的区县（苏州市）', params: { parentCode: '320500' } },
      { name: '按名称找', params: { keyword: '苏州' } },
      { name: '只要省级', params: { maxLevel: 1 } },
      { name: '上级代码的格式不对', params: { parentCode: '32' }, error: 2003 },
    ],
  })

  mocks.define('getRegion', {
    handler({ params }) {
      const r = requireRegion(params.regionCode)
      const parent = r.parentCode === null ? undefined : regionOf(r.parentCode)
      const detail: RegionDetail = {
        ...publicRegion(r),
        parentName: parent ? parent.name : null,
        successorCode: r.successorCode,
        disclosure: r.level === 'province' ? 'disclosed' : r.level === 'city' ? 'finest' : 'hidden',
        warehouseCount: warehouseCountOf(r),
        enterpriseCount: r.enterpriseCount,
      }
      return detail
    },
    examples: [
      { name: '地级（苏州市，原型默认选中的）', params: { regionCode: '320500' } },
      { name: '省级', params: { regionCode: '320000' } },
      { name: '区县', params: { regionCode: '320507' } },
      { name: '代码不存在', params: { regionCode: '999999' }, error: 3601 },
    ],
  })

  mocks.define('getRegionSummary', {
    handler() {
      const s = state()
      const enabled = s.regions.filter((r) => r.status === 'enabled')
      const latest = latestSync()
      return {
        provinceCount: enabled.filter((r) => r.level === 'province').length,
        cityCount: enabled.filter((r) => r.level === 'city').length,
        districtCount: enabled.filter((r) => r.level === 'district').length,
        version: s.version,
        sourceNote: latest.sourceNote,
        verified: latest.origin === 'import',
        syncedAt: latest.appliedAt,
      }
    },
    examples: [{ name: '原型的示例数据' }],
  })

  mocks.define('previewRegionSync', {
    handler: ({ body }) => previewSync(body),
    examples: [
      { name: '新增一个区县', body: SYNC_EXAMPLE, before: resetMasterRegionMock },
      { name: '撤并：停用一个区县并写明并到哪里', body: { ...SYNC_EXAMPLE, items: [], retired: [{ regionCode: '320505', successorCode: '320506' }] } },
      { name: '和字典一致，没有差异', body: { ...SYNC_EXAMPLE, items: [SYNC_EXAMPLE.items[0]] } },
      { name: '清单不合法', body: { ...SYNC_EXAMPLE, items: [{ regionCode: '3205', name: '苏州市', level: 'city', parentCode: '320000' }] }, error: 2601 },
    ],
  })

  mocks.define('applyRegionSync', {
    handler: ({ body }) => applySync(body),
    examples: [
      { name: '比对以后生效', body: { ...SYNC_EXAMPLE, baseSyncId: '1' }, before: resetMasterRegionMock },
      { name: '比对以后字典被别人更新过', body: { ...SYNC_EXAMPLE, items: [{ regionCode: '320572', name: '示例区', level: 'district', parentCode: '320500' }], baseSyncId: '1' }, error: 3609 },
      { name: '没有需要生效的变化', body: { ...SYNC_EXAMPLE, baseSyncId: '2' }, error: 3610 },
      { name: '没有带比对时的批次', body: SYNC_EXAMPLE, error: 2002 },
    ],
  })

  mocks.define('listRegionSyncs', {
    handler: ({ params }) => slice(state().syncs, params.cursor, params.pageSize),
    examples: [
      { name: '只有初始数据这一批', before: resetMasterRegionMock },
      { name: '一页的条数不对', params: { pageSize: 0 }, error: 2003 },
    ],
  })

  mocks.define('listRegionSyncChanges', {
    handler({ params }) {
      const changes = state().syncChanges[params.syncId]
      if (!changes) return { items: [], nextCursor: null }
      return slice(changes, params.cursor, params.pageSize)
    },
    examples: [
      { name: '初始数据这一批没有逐条记录', params: { syncId: '1' }, before: resetMasterRegionMock },
      {
        name: '生效过的一批',
        params: { syncId: '2' },
        before: () => {
          resetMasterRegionMock()
          applySync({ ...SYNC_EXAMPLE, baseSyncId: '1' })
        },
      },
    ],
  })

  mocks.define('listRegionChangeLogs', {
    handler: ({ params }) => slice(state().logs, params.cursor, params.pageSize),
    examples: [
      { name: '原型的五条变更日志', before: resetMasterRegionMock },
      { name: '一页两条', params: { pageSize: 2 } },
      { name: '翻到下一页', params: { pageSize: 2, cursor: '2' } },
    ],
  })

  mocks.define('getWarehouseSummary', {
    handler() {
      const all = state().warehouses
      const enabledCount = all.filter((w) => w.status === 'enabled').length
      const disabledCount = all.filter((w) => w.status === 'disabled').length
      return {
        total: enabledCount + disabledCount,
        enabledCount,
        suspectedCount: all.filter((w) => w.suspectedDuplicate).length,
        disabledCount,
        mergedCount: all.filter((w) => w.status === 'merged').length,
        aliasCount: all.reduce((sum, w) => sum + w.aliasCount, 0),
        mappingRate: null,
        pendingMappingCount: null,
      }
    },
    examples: [{ name: '原型的 17 个示例仓库', before: resetMasterRegionMock }],
  })

  mocks.define('listWarehouses', {
    handler: ({ params }) => listWarehouses(params),
    examples: [
      { name: '全部', before: resetMasterRegionMock },
      { name: '一个地级里的（苏州市）', params: { regionCode: '320500' } },
      { name: '按名称、编码、别名找', params: { keyword: '望亭' } },
      { name: '只看疑似重复的', params: { suspectedOnly: true } },
      { name: '一页五个', params: { pageSize: 5 } },
      { name: '地区不存在', params: { regionCode: '999999' }, error: 3601 },
    ],
  })

  mocks.define('createWarehouse', {
    handler: ({ body }) => createWarehouse(body),
    examples: [
      { name: '新增', body: { name: '苏州示例新库', cityCode: '320500', districtCode: '320507', address: '相城区示例路 1 号', aliases: ['示例新库'] }, before: resetMasterRegionMock },
      { name: '同一个市里重名', body: { name: '望亭库', cityCode: '320500' }, error: 3603 },
      { name: '所在地区没有选到地级', body: { name: '江苏示例库', cityCode: '320000' }, error: 3602 },
      { name: '没有名称', body: { name: ' ', cityCode: '320500' }, error: 2002 },
    ],
  })

  mocks.define('getWarehouse', {
    handler: ({ params }) => requireWarehouse(params.warehouseId),
    examples: [
      { name: '苏州望亭库', params: { warehouseId: '1001' }, before: resetMasterRegionMock },
      { name: '疑似重复的（苏州望亭物流园库）', params: { warehouseId: '1002' } },
      { name: '不存在', params: { warehouseId: '404' }, error: 3604 },
    ],
  })

  mocks.define('updateWarehouse', {
    handler: ({ params, body }) => updateWarehouse(params.warehouseId, body),
    examples: [
      { name: '加一个别名', params: { warehouseId: '1005' }, body: { name: '无锡惠山库', address: '惠山区钱桥街道盛岸西路 210 号', aliases: ['惠山库', '钱桥库', '盛岸西路库'], status: 'enabled' }, before: resetMasterRegionMock },
      { name: '停用', params: { warehouseId: '1005' }, body: { name: '无锡惠山库', address: '惠山区钱桥街道盛岸西路 210 号', aliases: ['惠山库', '钱桥库', '盛岸西路库'], status: 'disabled' } },
      { name: '别名和同市别的仓库重了', params: { warehouseId: '1006' }, body: { name: '无锡锡山东港库', address: '', aliases: ['惠山库'], status: 'enabled' }, error: 3603 },
      { name: '不存在', params: { warehouseId: '404' }, body: { name: '示例', address: '', aliases: [], status: 'enabled' }, error: 3604 },
    ],
  })

  mocks.define('previewWarehouseMerge', {
    handler({ params }) {
      const { source, target } = mergePair(params.warehouseId, params.targetId)
      /* 受影响的企业数原型有；企业侧映射条数、历史数据量后端这一批没有 */
      return { source, target, aliasMoveCount: source.aliases.length + 1, enterpriseCount: source.enterpriseCount, mappingCount: null, historyRowCount: null }
    },
    examples: [
      { name: '疑似重复的并到苏州望亭库', params: { warehouseId: '1002', targetId: '1001' }, before: resetMasterRegionMock },
      { name: '不是同一个市', params: { warehouseId: '1002', targetId: '1008' }, error: 3606 },
      { name: '合并到自己', params: { warehouseId: '1002', targetId: '1002' }, error: 3607 },
    ],
  })

  mocks.define('mergeWarehouse', {
    handler: ({ params, body }) => mergeWarehouse(params.warehouseId, body?.targetId),
    examples: [
      { name: '疑似重复的并到苏州望亭库', params: { warehouseId: '1002' }, body: { targetId: '1001' }, before: resetMasterRegionMock },
      { name: '已经合并的不能再合并', params: { warehouseId: '1002' }, body: { targetId: '1003' }, error: 3605 },
      { name: '不是同一个市', params: { warehouseId: '1003' }, body: { targetId: '1008' }, error: 3606 },
      { name: '目标不存在', params: { warehouseId: '1003' }, body: { targetId: '404' }, error: 3604, before: resetMasterRegionMock },
    ],
  })
}
