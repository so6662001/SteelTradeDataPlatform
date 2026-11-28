/* 全部页面的登记表：39 个业务页面，每个对应原型的一个 HTML 和 PRD 07 的一个页面编号。
 * 路由由这张表生成（src/router/routes.ts）；页面标题、是否带水印照原型各页 app-layout 的写法；
 * 可进入的角色照 PRD 01 第 3.4 节的权限矩阵（可操作或只读的角色都能进入页面）。
 * 这里的角色只决定菜单和页面入口显不显示，是体验上的处理；数据权限由服务端判定。 */
import { ROLE, type Portal, type RoleCode } from './roles'

export interface PageDef {
  portal: Portal
  /** 页面标识，与原型文件名（不含 .html）一致，也是路由路径的最后一段 */
  key: string
  /** PRD 07 的页面编号 */
  pageId: string
  /** 页面标题（原型 app-layout 的 title） */
  title: string
  /** 能进入这个页面的角色 */
  roles: readonly RoleCode[]
  /** 页面带水印 */
  watermark?: boolean
}

const R = ROLE
const UP_ALL = [R.UP_ADMIN, R.UP_ANALYST, R.UP_READONLY, R.UP_FINANCE, R.UP_CHANNEL] as const
const UP_DATA = [R.UP_ADMIN, R.UP_ANALYST, R.UP_READONLY] as const
const DN_ALL = [R.DN_ADMIN, R.DN_DATA, R.DN_INTEGRATOR, R.DN_READONLY] as const
const OP_ALL = [R.OP_OPERATOR, R.OP_MASTER, R.OP_QUALITY, R.OP_FINANCE, R.OP_AUDITOR, R.OP_SUPER] as const

export const PAGES: readonly PageDef[] = [
  /* 上游厂家端（11 页） */
  { portal: 'upstream', key: 'dashboard', pageId: 'PG-U01', title: '聚合看板', roles: UP_DATA, watermark: true },
  { portal: 'upstream', key: 'query', pageId: 'PG-U02', title: '多维查询', roles: UP_DATA, watermark: true },
  { portal: 'upstream', key: 'price', pageId: 'PG-U03', title: '量价视图', roles: UP_DATA, watermark: true },
  { portal: 'upstream', key: 'export', pageId: 'PG-U04', title: '导出中心', roles: [R.UP_ADMIN, R.UP_ANALYST], watermark: true },
  { portal: 'upstream', key: 'pool', pageId: 'PG-U05', title: '数据来源企业名单', roles: UP_DATA, watermark: true },
  { portal: 'upstream', key: 'directory', pageId: 'PG-U06', title: '企业名录选购', roles: [R.UP_ADMIN, R.UP_ANALYST, R.UP_FINANCE], watermark: true },
  { portal: 'upstream', key: 'quota-package', pageId: 'PG-U07', title: '批量购买名额包', roles: [R.UP_ADMIN, R.UP_FINANCE], watermark: true },
  { portal: 'upstream', key: 'dealer-invite', pageId: 'PG-U08', title: '协议户邀请与接入', roles: [R.UP_ADMIN, R.UP_CHANNEL] },
  { portal: 'upstream', key: 'orders', pageId: 'PG-U09', title: '订单与订阅', roles: [R.UP_ADMIN, R.UP_FINANCE], watermark: true },
  { portal: 'upstream', key: 'qualification', pageId: 'PG-U10', title: '厂家资格认证', roles: UP_ALL },
  { portal: 'upstream', key: 'demo', pageId: 'PG-U11', title: '模拟数据演示看板', roles: UP_ALL },

  /* 下游钢贸端（13 页） */
  { portal: 'downstream', key: 'home', pageId: 'PG-D01', title: '工作台', roles: DN_ALL },
  { portal: 'downstream', key: 'api-access', pageId: 'PG-D02', title: 'ERP 接口接入', roles: [R.DN_ADMIN, R.DN_DATA, R.DN_INTEGRATOR] },
  { portal: 'downstream', key: 'api-docs', pageId: 'PG-D03', title: '接口文档中心', roles: DN_ALL },
  { portal: 'downstream', key: 'upload-rules', pageId: 'PG-D04', title: '上传条件规则', roles: [R.DN_ADMIN, R.DN_DATA, R.DN_INTEGRATOR] },
  { portal: 'downstream', key: 'upload-settings', pageId: 'PG-D05', title: '上传设置', roles: [R.DN_ADMIN, R.DN_DATA, R.DN_INTEGRATOR] },
  { portal: 'downstream', key: 'daily-summary', pageId: 'PG-D06', title: '每日上传汇总', roles: [R.DN_ADMIN, R.DN_DATA, R.DN_READONLY] },
  { portal: 'downstream', key: 'data-check', pageId: 'PG-D07', title: '已上传数据自查', roles: [R.DN_ADMIN, R.DN_DATA] },
  { portal: 'downstream', key: 'visibility', pageId: 'PG-D08', title: '名称可见性设置', roles: [R.DN_ADMIN, R.DN_DATA] },
  { portal: 'downstream', key: 'ledger', pageId: 'PG-D09', title: '数据使用透明账本', roles: [R.DN_ADMIN, R.DN_DATA] },
  { portal: 'downstream', key: 'pause-exit', pageId: 'PG-D10', title: '暂停与退出', roles: [R.DN_ADMIN] },
  { portal: 'downstream', key: 'benchmark', pageId: 'PG-D11', title: '行业对标数据', roles: [R.DN_ADMIN, R.DN_DATA, R.DN_READONLY] },
  { portal: 'downstream', key: 'mill-relations', pageId: 'PG-D12', title: '带动关系与报送达标', roles: [R.DN_ADMIN, R.DN_DATA] },
  { portal: 'downstream', key: 'invite', pageId: 'PG-D13', title: '邀请下级经销商', roles: [R.DN_ADMIN] },

  /* 平台运营后台（15 页） */
  { portal: 'admin', key: 'workbench', pageId: 'PG-O01', title: '运营工作台', roles: OP_ALL },
  { portal: 'admin', key: 'enterprises', pageId: 'PG-O02', title: '企业管理', roles: [R.OP_OPERATOR, R.OP_SUPER] },
  { portal: 'admin', key: 'qualification-review', pageId: 'PG-O03', title: '厂家资格审核', roles: [R.OP_OPERATOR, R.OP_SUPER] },
  { portal: 'admin', key: 'scope', pageId: 'PG-O04', title: '可见范围管理', roles: [R.OP_OPERATOR, R.OP_AUDITOR, R.OP_SUPER] },
  { portal: 'admin', key: 'ns-downstream', pageId: 'PG-O05', title: '非钢材下游准入与申报核对', roles: [R.OP_OPERATOR, R.OP_MASTER, R.OP_QUALITY, R.OP_SUPER] },
  { portal: 'admin', key: 'pools', pageId: 'PG-O06', title: '数据池管理', roles: [R.OP_OPERATOR, R.OP_FINANCE, R.OP_SUPER] },
  { portal: 'admin', key: 'master-category', pageId: 'PG-O07', title: '全品类主数据工作台', roles: [R.OP_OPERATOR, R.OP_MASTER, R.OP_SUPER] },
  { portal: 'admin', key: 'master-region', pageId: 'PG-O08', title: '地区与仓库', roles: [R.OP_OPERATOR, R.OP_MASTER, R.OP_SUPER] },
  { portal: 'admin', key: 'quality', pageId: 'PG-O09', title: '数据质量监控', roles: [R.OP_OPERATOR, R.OP_QUALITY, R.OP_SUPER] },
  { portal: 'admin', key: 'grain-monitor', pageId: 'PG-O10', title: '上传粒度监控', roles: [R.OP_OPERATOR, R.OP_QUALITY, R.OP_SUPER] },
  { portal: 'admin', key: 'privacy-params', pageId: 'PG-O11', title: '防反推参数', roles: [R.OP_OPERATOR, R.OP_AUDITOR, R.OP_SUPER] },
  { portal: 'admin', key: 'price-control', pageId: 'PG-O12', title: '价格数据管控', roles: [R.OP_OPERATOR, R.OP_QUALITY, R.OP_AUDITOR, R.OP_SUPER] },
  { portal: 'admin', key: 'billing', pageId: 'PG-O13', title: '订单与计费', roles: [R.OP_OPERATOR, R.OP_FINANCE, R.OP_SUPER] },
  { portal: 'admin', key: 'referral-rewards', pageId: 'PG-O14', title: '带动奖励规则', roles: [R.OP_OPERATOR, R.OP_FINANCE, R.OP_SUPER] },
  { portal: 'admin', key: 'audit', pageId: 'PG-O15', title: '审计日志', roles: [R.OP_OPERATOR, R.OP_AUDITOR, R.OP_SUPER] },
]

export function findPage(portal: Portal, key: string): PageDef | undefined {
  return PAGES.find((p) => p.portal === portal && p.key === key)
}

/** 页面对应的原型文件，相对 docs/prototype/ */
export function protoFile(page: Pick<PageDef, 'portal' | 'key'>): string {
  return `${page.portal}/${page.key}.html`
}

/** 页面的路由名 */
export function routeName(portal: Portal, key: string): string {
  return `${portal}-${key}`
}

/** 页面的路由路径 */
export function routePath(portal: Portal, key: string): string {
  return `/${portal}/${key}`
}
