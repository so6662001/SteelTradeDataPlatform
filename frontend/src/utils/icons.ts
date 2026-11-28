/* 按名称取 Element Plus 图标。原型里图标是全局注册的，指标卡用名称指定图标（icon="Tickets"）；
 * 工程里不做全局注册，名称在这里换成图标组件。
 * 这里只登记原型的指标卡用到的图标，不把整套图标（约 300 个）都打进产物。
 * tests/components/basic.test.ts 会读原型，检查原型里用到的名称这里都有。
 * 页面要用这里没有的图标：直接把图标组件传给 icon 属性，或者在这里加一个。 */
import {
  Box,
  Calendar,
  CircleCheck,
  CircleClose,
  Clock,
  Coin,
  Collection,
  CollectionTag,
  Connection,
  DataAnalysis,
  DataLine,
  Document,
  Files,
  Filter,
  House,
  Link,
  List,
  Lock,
  MapLocation,
  Medal,
  Money,
  OfficeBuilding,
  Present,
  Promotion,
  Refresh,
  Sell,
  Share,
  Stamp,
  Switch,
  SwitchButton,
  Tickets,
  Timer,
  TrendCharts,
  Upload,
  Warning,
} from '@element-plus/icons-vue'
import type { Component } from 'vue'

export const ICONS: Record<string, Component> = {
  Box,
  Calendar,
  CircleCheck,
  CircleClose,
  Clock,
  Coin,
  Collection,
  CollectionTag,
  Connection,
  DataAnalysis,
  DataLine,
  Document,
  Files,
  Filter,
  House,
  Link,
  List,
  Lock,
  MapLocation,
  Medal,
  Money,
  OfficeBuilding,
  Present,
  Promotion,
  Refresh,
  Sell,
  Share,
  Stamp,
  Switch,
  SwitchButton,
  Tickets,
  Timer,
  TrendCharts,
  Upload,
  Warning,
}

export function resolveIcon(icon: string | Component | undefined): Component | undefined {
  if (!icon) return undefined
  if (typeof icon !== 'string') return icon
  return ICONS[icon]
}
