/* “地区与仓库”页面内容和原型不一样的地方，一条一条登记在这里。办法和外壳比对一样（../known-differences.ts）：
 * 先原样量一遍两边，得到全部差异；然后按下面的顺序一条一条“抹平”（只改浏览器里的画面），每抹平一条重新量一遍，
 * 这一步里消失的差异记在这一条名下。全部抹平以后还剩下的，是没有解释的差异，必须是 OPEN_DIFFERENCES 里登记的那些，
 * 否则比对不通过。不能为了让比对通过往这里加东西：每一条都要写清楚为什么不算缺陷、依据是什么。 */
import type { Page } from '@playwright/test'

export type Scope = 'page' | 'dialog-new' | 'dialog-edit' | 'dialog-merge'

export interface KnownDifference {
  id: string
  /** 在哪里用：页面本身，还是某个弹窗 */
  scopes: Scope[]
  title: string
  /** 为什么不算缺陷 */
  reason: string
  /** 依据 */
  ref: string
  apply(proto: Page, project: Page): Promise<void>
}

/** 内容区里按标题找一张卡片，把它的表格收成只剩表头（两边都做），并去掉原型表里的示例行 */
async function headerOnly(proto: Page, project: Page, cardTitle: string): Promise<void> {
  const strip = (title: string): void => {
    const card = Array.from(document.querySelectorAll<HTMLElement>('.stp-content .card')).find((c) => (c.querySelector('.card-title > span')?.textContent || '').trim().startsWith(title))
    if (!card) return
    card.querySelectorAll('.el-table__body tr.el-table__row').forEach((tr) => tr.remove())
    const body = card.querySelector<HTMLElement>('.el-table__body-wrapper')
    if (body) body.style.display = 'none'
    /* 表格的高度是组件按内容算好写在元素上的，收起表体以后让它跟着内容走 */
    for (const el of [card.querySelector<HTMLElement>('.el-table'), card.querySelector<HTMLElement>('.el-table__inner-wrapper')]) {
      if (el) el.style.height = 'auto'
    }
  }
  await proto.evaluate(strip, cardTitle)
  await project.evaluate(strip, cardTitle)
}

export const KNOWN_DIFFERENCES: KnownDifference[] = [
  {
    id: 'demo-notes',
    scopes: ['page'],
    title: '原型里说明“这是示例”的两句话：行政区划树下面的“原型展示 18 个省级行政区；区县只展开部分城市。”、指标卡“仓库映射待确认”脚注的“原型展示 8 项示例”',
    reason: '这两句是原型对自己的示例数据的说明，工程不做。树下面少了这一行，主卡片矮 22 像素，后面的区块跟着上移；指标卡的脚注工程写的是“企业的仓库映射上线后才有”（这个数现在没有接口）。',
    ref: 'AGENTS.md“原型里带‘原型’‘演示’‘模拟’字样的是演示用的，不实现”；.cursor/rules/30-frontend-vue.mdc',
    async apply(proto, project) {
      await proto.evaluate(() => {
        document.querySelectorAll('.rg-wrap > div:first-child > .small.muted').forEach((el) => {
          if ((el.textContent || '').includes('原型展示')) el.remove()
        })
      })
      const sameFoot = (): void => {
        const stat = Array.from(document.querySelectorAll('.stp-content > .grid.c5 > .stat')).find((s) => (s.querySelector('.label')?.textContent || '').includes('仓库映射待确认'))
        stat?.querySelectorAll('.foot > span').forEach((el) => el.remove())
      }
      await proto.evaluate(sameFoot)
      await project.evaluate(sameFoot)
    },
  },
  {
    id: 'queue-no-api',
    scopes: ['page'],
    title: '仓库映射待确认队列：原型有 8 行示例和每行的“确认、新建标准仓库、改选”，工程的表是空的，写着“企业的仓库映射还没有上线……”',
    reason: '企业的仓库映射（企业上传的仓库原文怎么对到标准仓库）由 T-M2-09 做，现在没有接口，也没有数据。区块、表头、表下面的说明照原型画出来了，行和行上的操作等接口。表里没有行，这张卡片比原型矮，后面的区块跟着上移。',
    ref: 'contracts/openapi/sdp-biz-api.yaml 里 WarehouseSummary.pendingMappingCount 的说明（“这一批没有，给 null”）；backend/README.md“地区与标准仓库”；T-M1-15 汇报“做不了的操作”',
    async apply(proto, project) {
      await headerOnly(proto, project, '仓库映射待确认队列')
    },
  },
  {
    id: 'zones-no-api',
    scopes: ['page'],
    title: '上游自定义销售大区：原型有 6 行示例，工程的表是空的，写着“上游的自定义销售大区还没有上线……”',
    reason: '销售大区由各上游在上游厂家端维护，那边的任务还没有做，现在没有接口。区块、表头、说明照原型画出来了。两张并排的卡片一样高，所以右边的“地区口径说明”也跟着矮。',
    ref: 'docs/prototype/admin/master-region.html“由各上游维护，平台只读”；T-M1-15 汇报“做不了的操作”',
    async apply(proto, project) {
      await headerOnly(proto, project, '上游自定义销售大区')
    },
  },
  {
    id: 'region-warehouse-count',
    scopes: ['page'],
    title: '地区详情里的“标准仓库数”：原型苏州市写 202 个，工程是 4 个',
    reason: '原型这个数是按企业数估出来的示例数，和它自己下面列出的仓库个数（4 个）对不上；工程显示接口给的这个地区实际的标准仓库个数，mock 里是按示例仓库数出来的。',
    ref: 'AGENTS.md“原型里的企业名、数字、日期是示例数据，不要写死在代码里”；contracts 里 RegionDetail.warehouseCount',
    async apply(proto, project) {
      const read = (): string => {
        const label = Array.from(document.querySelectorAll('.rg-wrap .el-descriptions__label')).find((l) => (l.textContent || '').trim() === '标准仓库数')
        return label?.nextElementSibling?.innerHTML ?? ''
      }
      const html = await proto.evaluate(read)
      await project.evaluate((h) => {
        const label = Array.from(document.querySelectorAll('.rg-wrap .el-descriptions__label')).find((l) => (l.textContent || '').trim() === '标准仓库数')
        const value = label?.nextElementSibling
        if (value) value.innerHTML = h
      }, html)
    },
  },
  {
    id: 'merge-null-counts',
    scopes: ['dialog-merge'],
    title: '合并弹窗的影响评估：原型“企业侧映射 11 条”“历史数据量 414 万行”，工程写“暂无”',
    reason: '这两个数要等企业的仓库映射和历史数据的统计做出来才有，接口现在给 null；页面写“暂无”，不写 0，也不编一个数。',
    ref: 'OQ-078；contracts 里 WarehouseMergePreview.mappingCount、historyRowCount 的说明',
    async apply(proto, project) {
      const read = (): Record<string, string> =>
        Object.fromEntries(Array.from(document.querySelectorAll('.el-dialog .impact > div')).map((c) => [(c.querySelector('span')?.textContent || '').trim(), c.querySelector('b')?.textContent || '']))
      const values = await proto.evaluate(read)
      await project.evaluate((v) => {
        document.querySelectorAll('.el-dialog .impact > div').forEach((c) => {
          const label = (c.querySelector('span')?.textContent || '').trim()
          const b = c.querySelector('b')
          if (b && (label === '企业侧映射' || label === '历史数据量') && v[label] !== undefined) b.textContent = v[label]
        })
      }, values)
    },
  },
  {
    id: 'merge-no-notice',
    scopes: ['dialog-merge'],
    title: '合并弹窗“企业侧可见变化”一行：原型是“企业自查页中仓库标准名称变更，已通知相关企业”，工程没有后半句',
    reason: '合并现在不给企业发通知（通知等消息中心和企业的仓库映射做出来以后再接），页面不写没有做的事。',
    ref: 'OQ-075；backend/README.md“地区与标准仓库”',
    async apply(proto, project) {
      const text = await project.evaluate(() => document.querySelector('.el-dialog .plain-table tr:nth-child(3) td:nth-child(2)')?.textContent ?? '')
      await proto.evaluate((t) => {
        const cell = document.querySelector('.el-dialog .plain-table tr:nth-child(3) td:nth-child(2)')
        if (cell) cell.textContent = t
      }, text)
    },
  },
]

/** 已经报上去、还没有结论的差异。多一条、少一条比对都不通过 */
export interface OpenDifference {
  /** 页面，或者弹窗的名字 */
  where: string
  key: string
  prop: string
  note: string
}

export const OPEN_DIFFERENCES: OpenDifference[] = []

/* 量不出来、或者没有放进比对的不同，写在清单里备查 */
export const NOT_MEASURED: { title: string; ref: string }[] = [
  {
    title: '示例数据的多少：原型的指标卡写的是示例数（34 个省级、3,862 个仓库、14,920 个别名），工程是接口给的数（mock 里是按示例数据数出来的：18、17、77）。指标卡的数值和脚注里的数只比样式，不比数字',
    ref: 'AGENTS.md“原型里的数字是示例数据”',
  },
  {
    title: '接口现在给不出的数显示“暂无”或“—”：仓库映射率、仓库映射待确认的项数、销售大区的个数和它的两个脚注（原型是 98.1%、164、1,286、297、38）',
    ref: 'OQ-078；contracts 里 WarehouseSummary 的说明',
  },
  {
    title: '行政区划树的顺序：原型按销量占比排（江苏在最前面），工程按行政区划代码排（接口的顺序）。原型打开时选中苏州市，工程打开时选中第一个省级；比对前在工程页面上点开江苏省、选中苏州市，两边才是同一个状态。工程的树是点开才向接口取下一级，没点开过的地级市前面都有展开箭头；原型里没有放区县示例的城市没有箭头',
    ref: 'contracts 里 listRegions“按代码升序”；T-M1-15 汇报“自行决定的事项”',
  },
  {
    title: '标准仓库库里行的顺序：原型把疑似重复的仓库排在它像的那个仓库下面，工程按仓库编码排（接口的顺序）。比对按仓库名称对应每一行',
    ref: 'contracts 里 listWarehouses 的排序说明',
  },
  {
    title: '新增仓库弹窗里“所在地区”的下拉面板：工程每一项前面有单选圆点（区县选填，要能停在地级市上），原型只能选到最末一级。面板收起来的时候两边一样',
    ref: 'contracts 里 WarehouseCreateRequest.districtCode“选填”；T-M1-15 汇报“已知差异”',
  },
  {
    title: '“同步行政区划”“区划变更记录”两个弹窗：原型只有一句提示（$file），没有画弹窗，工程是自己设计的，没有可以对照的原型',
    ref: 'docs/prototype/admin/master-region.html 里两个按钮的 @click；T-M1-15 汇报“自行决定的事项”',
  },
  {
    title: '只读角色（运营专员）看不到改数据的按钮和“操作”一列。原型没有角色的概念；比对用的是超级管理员，两边一样',
    ref: 'docs/prd/01 第 3.4 节权限矩阵',
  },
  {
    title: '只在开发模式出现的两个面板（右下角“开发会话”、左下角“开发设置”）截图和比对时隐藏了',
    ref: 'frontend/README.md“会话从哪里来”',
  },
]
