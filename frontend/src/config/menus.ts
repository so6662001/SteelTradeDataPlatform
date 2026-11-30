/* 三端的侧栏菜单，照原型 assets/js/app.js 的 PORTALS 搬运：分组、名称、顺序、图标、标记一一对应。
 * tests/prototype/menus.test.ts 会读原型，逐项比对这里的内容；原型没有的不能加，原型有的不能少。 */
import {
  Box,
  Calendar,
  Coin,
  Connection,
  DataBoard,
  DataLine,
  Document,
  Download,
  Files,
  Filter,
  Grid,
  Histogram,
  HomeFilled,
  Link,
  Lock,
  MapLocation,
  Medal,
  Memo,
  Monitor,
  Notebook,
  Odometer,
  OfficeBuilding,
  Operation,
  Present,
  PriceTag,
  Promotion,
  Search,
  SetUp,
  Share,
  ShoppingCart,
  Stamp,
  SwitchButton,
  Tickets,
  TrendCharts,
  View,
} from '@element-plus/icons-vue'
import type { Component } from 'vue'
import type { Portal } from './roles'

export interface MenuItem {
  /** 页面标识，与原型文件名（不含 .html）一致 */
  key: string
  /** 菜单上的名称 */
  title: string
  icon: Component
  /** 受上游价格功能闸口控制：闸口关闭时不显示 */
  gate?: boolean
  /** 没有取得厂家资格也能用 */
  free?: boolean
  /** 分期角标，例如“二期” */
  phase?: string
}

export interface MenuGroup {
  group: string
  items: MenuItem[]
}

export interface PortalDef {
  name: string
  color: string
  /** 端的首页（页面标识） */
  home: string
  menu: MenuGroup[]
}

export const PORTALS: Record<Portal, PortalDef> = {
  upstream: {
    name: '上游厂家端',
    color: '#409eff',
    home: 'dashboard',
    menu: [
      {
        group: '数据洞察',
        items: [
          { key: 'dashboard', title: '聚合看板', icon: DataBoard },
          { key: 'query', title: '多维查询', icon: Grid },
          { key: 'price', title: '量价视图', icon: TrendCharts, gate: true },
          { key: 'export', title: '导出中心', icon: Download },
        ],
      },
      {
        group: '数据池与选购',
        items: [
          { key: 'pool', title: '数据来源企业名单', icon: OfficeBuilding },
          { key: 'directory', title: '企业名录选购', icon: ShoppingCart },
          { key: 'quota-package', title: '批量购买名额包', icon: Box },
        ],
      },
      {
        group: '协议户带动',
        items: [{ key: 'dealer-invite', title: '协议户邀请与接入', icon: Promotion }],
      },
      {
        group: '订单与账务',
        items: [{ key: 'orders', title: '订单与订阅', icon: Tickets }],
      },
      {
        group: '资格与试用',
        items: [
          { key: 'qualification', title: '厂家资格认证', icon: Medal, free: true },
          { key: 'demo', title: '模拟数据演示看板', icon: Monitor, free: true },
        ],
      },
    ],
  },
  downstream: {
    name: '下游经销端',
    color: '#18a058',
    home: 'home',
    menu: [
      {
        group: '总览',
        items: [{ key: 'home', title: '工作台', icon: HomeFilled }],
      },
      {
        group: '数据接入',
        items: [
          { key: 'api-access', title: 'ERP 接口接入', icon: Connection },
          { key: 'api-docs', title: '接口文档中心', icon: Document },
          { key: 'upload-rules', title: '上传条件规则', icon: Filter },
          { key: 'upload-settings', title: '上传设置', icon: SetUp },
        ],
      },
      {
        group: '数据自查',
        items: [
          { key: 'daily-summary', title: '每日上传汇总', icon: Calendar },
          { key: 'data-check', title: '已上传数据自查', icon: Search },
        ],
      },
      {
        group: '数据安全中心',
        items: [
          { key: 'visibility', title: '名称可见性设置', icon: View },
          { key: 'ledger', title: '数据使用透明账本', icon: Notebook },
          { key: 'pause-exit', title: '暂停与退出', icon: SwitchButton },
        ],
      },
      {
        group: '权益与带动',
        items: [
          { key: 'benchmark', title: '行业对标数据', icon: Histogram },
          { key: 'mill-relations', title: '带动关系与报送达标', icon: Link },
          { key: 'invite', title: '邀请下级经销商', icon: Share, phase: '二期' },
        ],
      },
    ],
  },
  admin: {
    name: '平台运营后台',
    color: '#f0a020',
    home: 'workbench',
    menu: [
      {
        group: '总览',
        items: [{ key: 'workbench', title: '运营工作台', icon: Odometer }],
      },
      {
        group: '企业与数据池',
        items: [
          { key: 'enterprises', title: '企业管理', icon: OfficeBuilding },
          { key: 'qualification-review', title: '厂家资格审核', icon: Stamp },
          { key: 'scope', title: '可见范围管理', icon: View },
          { key: 'ns-downstream', title: '非钢材下游准入与核对', icon: Box },
          { key: 'pools', title: '数据池管理', icon: Coin },
        ],
      },
      {
        group: '主数据',
        items: [
          { key: 'master-category', title: '全品类主数据工作台', icon: Files },
          { key: 'master-region', title: '地区与仓库', icon: MapLocation },
        ],
      },
      {
        group: '数据治理',
        items: [
          { key: 'quality', title: '数据质量监控', icon: DataLine },
          { key: 'grain-monitor', title: '上传粒度监控', icon: Operation },
          { key: 'privacy-params', title: '防反推参数', icon: Lock },
          { key: 'price-control', title: '价格数据管控', icon: PriceTag },
        ],
      },
      {
        group: '交易与奖励',
        items: [
          { key: 'billing', title: '订单与计费', icon: Tickets },
          { key: 'referral-rewards', title: '带动奖励规则', icon: Present },
        ],
      },
      {
        group: '安全审计',
        items: [{ key: 'audit', title: '审计日志', icon: Memo }],
      },
    ],
  },
}

/** 某个端的全部菜单项，按菜单顺序 */
export function menuItems(portal: Portal): MenuItem[] {
  return PORTALS[portal].menu.flatMap((g) => g.items)
}

export function findMenuItem(portal: Portal, key: string): MenuItem | undefined {
  return menuItems(portal).find((m) => m.key === key)
}
