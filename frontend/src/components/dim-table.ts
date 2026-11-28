/* 分品类统计维度表的数据结构。
 * 表里的披露层级、上卷、合并、屏蔽都是服务端按统计维度模板的固定路径判定好的结果，
 * 前端只按结果展示，不做披露判定。结构与原型里维度表读取的字段一一对应（原型由 mock.js 的 dimsOf、dimTree 生成）；
 * 聚合查询的接口契约确定后（T-M0-08 及上游查询的任务），以契约为准调整这里。 */

/** 贡献企业数。正式接口只给区间 band；n 是家数，只在允许拿到家数的地方才有 */
export interface DimCount {
  n?: number | null
  band?: string | null
}

/** 一个格子。state：ok 单独披露；merged 已并入“其他（合并披露）”；其余为样本不足、已上卷 */
export interface DimCell extends DimCount {
  state: string
  v?: number | null
  name?: string
}

/** “其他（合并披露）”一项 */
export interface DimOther extends DimCount {
  v: number
  members: string[]
}

export interface DimRow extends DimCount {
  name: string
  /** seg 规格段，其余为单规格或取值 */
  kind?: string
  total?: number
  /** rolled 整行上卷；closed 不往下展开；cells 按格子展示 */
  state?: string
  cells?: DimCell[]
  other?: DimOther | null
  merged?: boolean
  members?: string[]
  /** 这一格在上一级没有单独显示，不再往下展开 */
  na?: boolean
  up2?: boolean
}

export interface DimParent {
  cells?: DimCell[]
  other?: DimOther | null
}

export interface DimGroup extends DimCount {
  /** 分组（规格段、壁厚段等）的名称；不分组时没有 */
  seg?: string
  /** 整组上卷 */
  rolled?: boolean
  merged?: boolean
  members?: string[]
  total?: number
  rows?: DimRow[]
  /** 各列的“其他（合并披露）” */
  others?: (DimOther | null | undefined)[]
  /** 小计行（上一级的格子） */
  parent?: DimParent
  /** 各列的状态，rolled 表示该列的各行已上卷到小计 */
  colState?: string[]
  /** 这一段按段展示 */
  plain?: boolean
  noVal?: boolean
  whole?: boolean
}

/** 实际取值表（sv）里的一列 */
export interface DimProw extends DimCount {
  name: string
  merged?: boolean
  other?: DimOther | null
  total?: number
  state?: string
}

/** 表头和合计行的叫法，不给的用默认 */
export interface DimHead {
  grp?: string
  row?: string
  col?: string
  foot?: string
  rowTotal?: string
  grpUp?: string
  segUp?: string
  rowUp?: string
  noFoot?: boolean
}

/** 一次查询在某个品名、某个层级上的披露结果 */
export interface DimTree extends DimCount {
  /** 计量单位：吨，或非钢材的数量单位 */
  unit: string
  /** 披露层级的名称 */
  levelName: string
  /** 品名合计 */
  total: number
  /** 第二维度的各列；没有第二维度时为空 */
  cols: string[]
  groups: DimGroup[]
  prow?: DimProw[]
  /** 实际取值层级的三种表：sv 规格段 × 壁厚，pxv 规格 × 壁厚，bxv 厚度 × 宽度 */
  kind?: string
  /** 按规格段分组、按第二维度逐列判定（管材的规格 × 壁厚段） */
  colwise?: boolean
  /** 整个品名上卷到品名一级 */
  prodRolled?: boolean
  hasOther?: boolean
  anyRolled?: boolean
  both?: boolean
  /** 上一级的名称 */
  upName?: string
  hd?: DimHead
}

export interface DimAxis {
  name: string
  segName: string
  unit?: string
  /** 各段的名称 */
  bands?: string[]
  /** 第一维度各段之下的取值 */
  fine?: (string[] | null | undefined)[] | null
  /** 第二维度各段之下的取值 */
  vals?: (string[] | null | undefined)[] | null
  /** 是否开放到实际取值 */
  valOpen?: boolean
}

/** 某个品名的统计维度（统计维度模板） */
export interface DimSpec {
  /** 钢材按吨；非钢材按数量 */
  steel: boolean
  /** 不分段的品名 */
  flat?: boolean
  /** 模板的名称，例如“板材” */
  tplKey?: string
  tpl?: { dims: { unit?: string }[] }
  d1: DimAxis
  d2?: DimAxis | null
  /** 披露层级，自细到粗 */
  levels: { k: string; t: string }[]
  /** 单规格层级；没有单规格的品名为 null */
  specLevel?: string | null
  pipeVal?: boolean
  /** 上卷路径的文字说明 */
  pathText: string
  /** 不能展开的行的标识，例如“未按宽度展开” */
  closedText?: string
  side?: string
}

/** 模板里按“字段都在”来写，取值时先确认该分支用到的字段确实有 */
export type Filled<T> = T extends (infer U)[]
  ? Filled<U>[]
  : T extends object
    ? { [K in keyof T]-?: Filled<Exclude<T[K], undefined>> }
    : T
