/* “ERP 接口接入”页面内容和原型不一样的地方，一条一条登记在这里。办法和外壳比对一样（../known-differences.ts）：
 * 先原样量一遍两边，得到全部差异；然后按下面的顺序一条一条“抹平”（只改浏览器里的画面），每抹平一条重新量一遍，
 * 这一步里消失的差异记在这一条名下。全部抹平以后还剩下的，是没有解释的差异，必须是 OPEN_DIFFERENCES 里登记的那些，
 * 否则比对不通过。不能为了让比对通过往这里加东西：每一条都要写清楚为什么不算缺陷、依据是什么。 */
import type { Page } from '@playwright/test'

export type Scope = 'page' | 'sign' | 'sandbox' | 'dialog-create' | 'dialog-rotate' | 'dialog-secret' | 'dialog-whitelist'

export interface KnownDifference {
  id: string
  /** 在哪里用：页面本身、页面的另外两个状态，还是某个弹窗 */
  scopes: Scope[]
  title: string
  /** 为什么不算缺陷 */
  reason: string
  /** 依据 */
  ref: string
  apply(proto: Page, project: Page): Promise<void>
}

/** 把工程页面上点不了的按钮改成能点的样子（只改画面）。which：按钮上的字里包含它 */
async function enable(project: Page, scope: string, which: string): Promise<void> {
  await project.evaluate(
    ([sel, text]) => {
      for (const b of Array.from(document.querySelectorAll<HTMLButtonElement>(`${sel} button`))) {
        if (!(b.textContent || '').includes(text)) continue
        b.removeAttribute('disabled')
        b.removeAttribute('aria-disabled')
        b.classList.remove('is-disabled')
      }
    },
    [scope, which] as const,
  )
}

export const KNOWN_DIFFERENCES: KnownDifference[] = [
  {
    id: 'handover-no-api',
    scopes: ['page'],
    title: '标题区的“转交给接口对接员”：原型点开是一个弹窗（选成员、转交范围、留言），工程的按钮点不了，鼠标停上去说明在等什么',
    reason: '转交要有“本企业成员”的清单和“转交”的接口，现在都没有（成员与角色管理是另一个页面的任务，转交写不写审计、通不通知也还没有定）。按钮照原型画出来，点不了，不做一个点了没有效果的弹窗。',
    ref: 'RULES-BATCH7“页面需要的数据接口没有的，写‘—’加说明、按钮点不了并写明在等什么”；T-M2-20 汇报“等接口的”；OQ（T-M2-20.oq.md）',
    async apply(_proto, project) {
      await enable(project, '.stp-page-head .actions', '转交给接口对接员')
    },
  },
  {
    id: 'address-no-api',
    scopes: ['page', 'sandbox'],
    title: '环境条：原型写着接口地址（正式、沙箱各一个示例域名）和“当前接口版本 v1.1”，工程两处都写“—”，“复制”点不了',
    reason: '开放接口的对外地址是部署时才定的，现在没有接口把它给页面（开放接入网关 T-M2-06 以后才有对外地址）；原型的域名是示例。接口版本同样没有来源。写“—”，不把示例域名写进页面。',
    ref: 'AGENTS.md“原型里的企业名、数字、日期是示例数据，不要写死在代码里”；OQ-188；T-M2-20 汇报“等接口的”',
    async apply(proto, project) {
      const read = (): { addr: string; version: string } => ({
        addr: document.querySelector('.env-bar .addr .code')?.textContent ?? '',
        version: document.querySelector('.env-bar > .muted')?.textContent ?? '',
      })
      const v = await proto.evaluate(read)
      await project.evaluate((x) => {
        const addr = document.querySelector('.env-bar .addr .code')
        if (addr) addr.textContent = x.addr
        const version = document.querySelector('.env-bar > .muted')
        if (version) version.textContent = x.version
      }, v)
      await enable(project, '.env-bar', '复制')
    },
  },
  {
    id: 'grain-from-upload-setting',
    scopes: ['page', 'sandbox'],
    title: '沙箱环境里来源系统 SRC-WX 的上传粒度：原型写“日汇总模式”，工程写“行级模式”（联调状态清单的列头、沙箱环境应用管理里“无锡分公司联调”名字下面那一行）',
    reason: '上传粒度不是这个页面的数据，是“上传设置”的接口给的（listDownstreamUploadSettingGrains）。它的 mock 是照“上传设置”原型做的，那里沙箱环境的两个来源系统都是行级；这个页面的原型在这一处和“上传设置”的原型不一致。工程显示接口给的。',
    ref: 'contracts 里 listDownstreamUploadSettingGrains；frontend/src/mock/handlers/upload-setting.ts；docs/prototype/downstream/upload-settings.html',
    async apply(proto, project) {
      const read = (): { head: string; row: string } => {
        const cards = Array.from(document.querySelectorAll<HTMLElement>('.stp-content .card'))
        const check = cards.find((c) => (c.querySelector('.card-title > span')?.textContent || '').trim().startsWith('联调状态清单'))
        const apps = cards.find((c) => (c.querySelector('.card-title > span')?.textContent || '').trim().startsWith('应用管理'))
        const tr = Array.from(apps?.querySelectorAll('.el-table__body tr.el-table__row') ?? []).find((r) => (r.querySelector('td b')?.textContent || '').trim() === '无锡分公司联调')
        return { head: check?.querySelector('.el-table__header th:nth-child(4) .cell')?.textContent ?? '', row: tr?.querySelector('td .small.muted')?.innerHTML ?? '' }
      }
      const v = await proto.evaluate(read)
      await project.evaluate((x) => {
        const cards = Array.from(document.querySelectorAll<HTMLElement>('.stp-content .card'))
        const check = cards.find((c) => (c.querySelector('.card-title > span')?.textContent || '').trim().startsWith('联调状态清单'))
        const apps = cards.find((c) => (c.querySelector('.card-title > span')?.textContent || '').trim().startsWith('应用管理'))
        const head = check?.querySelector('.el-table__header th:nth-child(4) .cell')
        if (head && x.head) head.textContent = x.head
        const tr = Array.from(apps?.querySelectorAll('.el-table__body tr.el-table__row') ?? []).find((r) => (r.querySelector('td b')?.textContent || '').trim() === '无锡分公司联调')
        const sub = tr?.querySelector('td .small.muted')
        if (sub && x.row) sub.innerHTML = x.row
      }, v)
    },
  },
  {
    id: 'quota-per-minute',
    scopes: ['page', 'sandbox'],
    title: '应用管理的“限流”一栏：原型每个应用写“20 次/秒”，栏宽 82；工程写“1,200 次/分钟”，栏宽 110，“应用 / 来源系统”一栏最窄让到 166（原型 180）',
    reason: '后端的限流配额是按企业、按分钟定的（AccessQuota.ratePerMinute，运营后台改的也是这个数），不是按应用、按秒。页面显示接口给的数和单位，和运营后台“企业名录与入驻”里写的一致；折成“次/秒”会出现小数，也和超限时返回的口径对不上。字比原型长，这一栏加宽 28，前面两栏各窄 7，后面两栏右移 14。',
    ref: 'contracts 里 AccessQuota、AccessAppList.quota；backend/README.md“接入应用、密钥与沙箱”；T-M2-20 汇报“和原型不同、照后端的”',
    async apply(proto, project) {
      const read = (): { cols: (string | null)[]; text: string } => {
        const card = Array.from(document.querySelectorAll<HTMLElement>('.stp-content .card')).find((c) => (c.querySelector('.card-title > span')?.textContent || '').trim().startsWith('应用管理'))
        return {
          cols: Array.from(card?.querySelectorAll('.el-table__header colgroup col') ?? []).map((c) => c.getAttribute('width')),
          text: card?.querySelector('.el-table__body tr.el-table__row td:nth-child(6) .cell')?.textContent ?? '',
        }
      }
      const v = await proto.evaluate(read)
      await project.evaluate((x) => {
        const card = Array.from(document.querySelectorAll<HTMLElement>('.stp-content .card')).find((c) => (c.querySelector('.card-title > span')?.textContent || '').trim().startsWith('应用管理'))
        for (const group of Array.from(card?.querySelectorAll('.el-table colgroup') ?? [])) {
          Array.from(group.querySelectorAll('col')).forEach((c, i) => {
            const w = x.cols[i]
            if (w) c.setAttribute('width', w)
          })
        }
        card?.querySelectorAll('.el-table__body tr.el-table__row td:nth-child(6) .cell').forEach((c) => (c.textContent = x.text))
      }, v)
    },
  },
  {
    id: 'rotating-no-rotate',
    scopes: ['page'],
    title: '正在轮换的应用（“无锡分公司上传”，新旧并行至 2026-11-27）：原型的“轮换密钥”能点，工程点不了，鼠标停上去说明“并行期结束后才能再次轮换”',
    reason: '后端规定并行期内不能再轮换（SM-06：只有“启用”状态能轮换，轮换中再轮换返回 3841）。按钮先拦住，不让人点了才看到报错。',
    ref: 'docs/prd/04 的 SM-06；backend/README.md“接入应用、密钥与沙箱”；错误码 3841',
    async apply(_proto, project) {
      await enable(project, '.stp-content .el-table__body', '轮换密钥')
    },
  },
  {
    id: 'checklist-no-api',
    scopes: ['page'],
    title: '联调状态清单：原型每一格写“通过 + 时间”“不适用”“未联调 去调试”，右上角“已通过 17 / 18 项”，下面是橙色的提示；工程每一格写“—”，右上角“已通过 — / — 项”，下面是灰色的说明“联调状态还没有接口……”',
    reason: '哪一项联调通过了，要由开放接入网关按沙箱环境的调用结果记下来再给页面，现在没有这个接口，也没有数据。清单的十个联调项、每个来源系统一列照原型画出来了，通过没有写“—”，不编一个状态。',
    ref: 'OQ-188；RULES-BATCH7“页面需要的数据接口没有的，写‘—’加说明”；T-M2-20 汇报“等接口的”',
    async apply(proto, project) {
      const read = (): { passed: string; cells: string[][]; tipClass: string; tip: string } => {
        const card = Array.from(document.querySelectorAll<HTMLElement>('.stp-content .card')).find((c) => (c.querySelector('.card-title > span')?.textContent || '').trim().startsWith('联调状态清单'))
        return {
          passed: card?.querySelector('.card-title .right')?.textContent ?? '',
          cells: Array.from(card?.querySelectorAll('.el-table__body tr.el-table__row') ?? []).map((tr) => [3, 4].map((n) => tr.querySelector(`td:nth-child(${n}) .cell`)?.innerHTML ?? '')),
          tipClass: card?.querySelector('.tip-box')?.className ?? '',
          tip: card?.querySelector('.tip-box')?.innerHTML ?? '',
        }
      }
      const v = await proto.evaluate(read)
      await project.evaluate((x) => {
        const card = Array.from(document.querySelectorAll<HTMLElement>('.stp-content .card')).find((c) => (c.querySelector('.card-title > span')?.textContent || '').trim().startsWith('联调状态清单'))
        const passed = card?.querySelector('.card-title .right')
        if (passed) passed.textContent = x.passed
        Array.from(card?.querySelectorAll('.el-table__body tr.el-table__row') ?? []).forEach((tr, r) => {
          ;[3, 4].forEach((n, i) => {
            const cell = tr.querySelector(`td:nth-child(${n}) .cell`)
            if (cell && x.cells[r]) cell.innerHTML = x.cells[r][i]
          })
        })
        const tip = card?.querySelector('.tip-box')
        if (tip) {
          tip.className = x.tipClass
          tip.innerHTML = x.tip
        }
      }, v)
    },
  },
  {
    id: 'docs-version-no-api',
    scopes: ['page'],
    title: '接口文档中心卡片：原型写“最近更新 v1.1（2026-09-15）”，工程写“最近更新 —”',
    reason: '文档的版本和更新日期由接口文档中心（PG-D03，T-M2-21）给，现在没有来源；原型的是示例。',
    ref: 'T-M2-21；AGENTS.md“原型里的数字、日期是示例数据”',
    async apply(proto, project) {
      const text = await proto.evaluate(() => document.querySelector('.doc-card .row > .small.muted')?.textContent ?? '')
      await project.evaluate((t) => {
        const el = document.querySelector('.doc-card .row > .small.muted')
        if (el) el.textContent = t
      }, text)
    },
  },
  {
    id: 'debug-no-api',
    scopes: ['page', 'sandbox'],
    title: '在线调试（沙箱）：原型的请求地址带示例域名、时间戳和幂等键是写好的示例值、请求报文框里是示例报文、“发送请求”“恢复示例报文”能点；工程请求地址的域名写“—”、时间戳和幂等键写“发送时生成”、报文框空着不能改、两个按钮点不了，右边多一段说明“在线调试还没有接口……”',
    reason: '在线调试要平台拿沙箱密钥替人签名再把请求发出去（平台不存密钥明文，这件事怎么做还没有定，OQ-188），上传接口本身从 T-M2-06 起才有；示例报文里是原型的示例数据，不能写进页面。接口和调用应用两个下拉、请求头的表照原型画出来了，能看每个接口要带哪些请求头。区块比原型矮 12 像素（请求地址短了，不折行），后面的“接口调用日志”跟着上移。',
    ref: 'OQ-188；T-M2-06、T-M2-14；frontend/scripts/check-dist.mjs（示例数据不许进产物）；T-M2-20 汇报“等接口的”',
    async apply(proto, project) {
      const read = (): { headers: string[]; body: string } => ({
        headers: Array.from(document.querySelectorAll('#debug-card .hdr-table tr td')).map((td) => td.textContent ?? ''),
        body: document.querySelector<HTMLTextAreaElement>('#debug-card .el-tab-pane textarea')?.value ?? '',
      })
      const v = await proto.evaluate(read)
      await project.evaluate((x) => {
        Array.from(document.querySelectorAll('#debug-card .hdr-table tr td')).forEach((td, i) => {
          if (x.headers[i] !== undefined) td.textContent = x.headers[i]
        })
        const pane = document.querySelector('#debug-card .el-tab-pane')
        const box = pane?.querySelector('.el-textarea')
        const area = pane?.querySelector<HTMLTextAreaElement>('textarea')
        if (box && area) {
          box.classList.remove('is-disabled')
          area.removeAttribute('disabled')
          area.removeAttribute('placeholder')
          area.value = x.body
        }
        pane?.querySelector('[data-role="waiting"]')?.remove()
      }, v)
      await enable(project, '#debug-card .el-tab-pane', '发送请求')
      await enable(project, '#debug-card .el-tab-pane', '恢复示例报文')
    },
  },
  {
    id: 'batch-no-api',
    scopes: ['page', 'sandbox'],
    title: '接口调用日志的批次号：原型里处理完成的批次是链接，点开是“批次处理结果”抽屉；工程的批次号是普通的字，表下面写“批次的逐行处理结果还没有接口，批次号暂时不能点开”（原型写“点击批次号查看逐行处理结果统计”）',
    reason: '批次的逐行处理结果（受理多少行、拒收多少行、各是什么原因）是上传批次的接口给的，从 T-M2-06、T-M2-14 起才有；调用日志的接口只有批次号。抽屉没有做，不做一个点开是空的抽屉。',
    ref: 'contracts 里 AccessCallLog（只有 batchNo）；T-M2-06、T-M2-14；T-M2-20 汇报“等接口的”',
    async apply(proto, project) {
      const foot = await project.evaluate(() => {
        const card = Array.from(document.querySelectorAll<HTMLElement>('.stp-content .card')).find((c) => (c.querySelector('.card-title > span')?.textContent || '').trim().startsWith('接口调用日志'))
        return card?.querySelector('.tbl-foot > span')?.innerHTML ?? ''
      })
      await proto.evaluate((html) => {
        const card = Array.from(document.querySelectorAll<HTMLElement>('.stp-content .card')).find((c) => (c.querySelector('.card-title > span')?.textContent || '').trim().startsWith('接口调用日志'))
        card?.querySelectorAll('.el-table__body td:nth-child(4) a').forEach((a) => {
          const span = document.createElement('span')
          span.className = 'mono'
          span.textContent = a.textContent
          a.replaceWith(span)
        })
        const first = card?.querySelector('.tbl-foot > span')
        if (first) first.innerHTML = html
      }, foot)
    },
  },
  {
    id: 'sign-no-prefill',
    scopes: ['sign'],
    title: '签名校验工具：原型打开时各项已经填好一组示例值（时间戳、随机串、请求体、一个写着 demo 的密钥），工程打开时除了请求路径都是空的，X-Timestamp、X-Nonce 两个输入框里多了提示语',
    reason: '预填的是示例数据，其中一项是密钥的样子，不写进页面（OQ-201 的做法是密钥样子的字符串不进代码）。不预填以后，这两个输入框空着看不出该填什么，加了提示语。比对时由脚本把原型的那一组值填进工程，两边算出来的签名串和签名一个字不差。',
    ref: 'OQ-201；frontend/scripts/check-dist.mjs；T-M2-20 汇报“自行决定的事项”',
    async apply(_proto, project) {
      await project.evaluate(() => {
        for (const item of Array.from(document.querySelectorAll('#debug-card .el-form-item'))) {
          const label = (item.querySelector('.el-form-item__label')?.textContent || '').trim()
          if (label === 'X-Timestamp' || label === 'X-Nonce') item.querySelector('input')?.setAttribute('placeholder', '')
        }
      })
    },
  },
  {
    id: 'create-source-real',
    scopes: ['dialog-create'],
    title: '创建应用弹窗的“来源系统”：原型的下拉里是写死的三项（SRC-HQ、SRC-WX、“登记新的来源系统 SRC-SH 上海分公司 ERP”），默认选 SRC-HQ；工程的下拉是“另一个环境里已经登记、这个环境里还没有应用的来源系统”加“登记新的来源系统”，选“登记新的”时下面多一行，填来源系统的编码和名称',
    reason: '一个环境里一个来源系统只能有一个应用（后端 3846），原型默认选中的 SRC-HQ 在正式环境里已经有应用，照做会一点就报错；“登记新的来源系统”在原型里是一个写死的示例，真的登记要让人填编码和名称（接口要这两项）。多出来的一行让弹窗高 40 像素，下面的各项跟着下移；这一项里有三个输入控件，标签就不再和某一个输入框绑在一起，鼠标停在标签上的样子跟着不同。',
    ref: 'contracts 里 AccessAppCreateRequest（sourceSystem、sourceSystemName 必填）；错误码 3845、3846；T-M2-20 汇报“和原型不同、照后端的”',
    async apply(proto, project) {
      const text = await proto.evaluate(() => {
        const overlays = Array.from(document.querySelectorAll<HTMLElement>('.el-overlay')).filter((o) => getComputedStyle(o).display !== 'none')
        return overlays[overlays.length - 1]?.querySelector('.el-dialog .el-select .el-select__placeholder')?.textContent ?? ''
      })
      await project.evaluate((t) => {
        const overlays = Array.from(document.querySelectorAll<HTMLElement>('.el-overlay')).filter((o) => getComputedStyle(o).display !== 'none')
        const dlg = overlays[overlays.length - 1]?.querySelector('.el-dialog')
        dlg?.querySelector('[data-role="new-source"]')?.remove()
        const shown = dlg?.querySelector('.el-select .el-select__placeholder')
        if (shown) shown.textContent = t
        for (const item of Array.from(dlg?.querySelectorAll('.el-form-item') ?? [])) {
          const label = item.querySelector<HTMLElement>('.el-form-item__label')
          if (label && (label.textContent || '').trim() === '来源系统') label.style.cursor = 'default'
        }
      }, text)
    },
  },
  {
    id: 'secret-generated',
    scopes: ['dialog-secret'],
    title: '“请保存密钥”窗口里完整的密钥：两边都是现生成的一串，每次都不一样',
    reason: '密钥是随机生成的，本来就对不上。比对不量它的文字（只量它占多大、什么样子），截图里盖住；按像素比之前两边换成同一串圆点。',
    ref: 'RULES-BATCH7 的底线“密钥明文不落任何存储、日志、快照、截图、汇报”',
    async apply(proto, project) {
      for (const p of [proto, project]) {
        await p.evaluate(() => {
          const el = document.querySelector('.secret-box .mono')
          if (el) el.textContent = 'sk_live_' + '•'.repeat(32)
        })
      }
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
    title: '“转交给接口对接员”弹窗、“批次处理结果”抽屉：原型画了，工程没有做（没有接口，见清单一的 handover-no-api、batch-no-api），没有可以比的',
    ref: 'T-M2-20 汇报“等接口的”',
  },
  {
    title: '“非钢材接入引导”区块：原型里只经营非钢材的企业才显示（原型默认的企业经营钢材，不显示，比对的两边都没有这一块）。工程现在不画这一块：会话和接口里没有“这家企业只经营非钢材”的标志，引导里的示例报文也是原型的示例数据',
    ref: 'docs/prd/07 PG-D02“非钢材接入引导：只经营非钢材的企业显示”；T-M2-20 汇报“等接口的”；OQ（T-M2-20.oq.md）',
  },
  {
    title: '在线调试点“发送请求”以后的样子（返回结果、耗时、下一步的提示）：工程发不了请求，没有可以比的',
    ref: '清单一的 debug-no-api',
  },
  {
    title: '下拉点开以后的选项：创建应用的“来源系统”原型是写死的三项，工程是真的来源系统；调用日志的“来源系统”筛选原型写死 SRC-HQ、SRC-WX，工程取这个环境里的应用登记的来源系统。收起来的样子比了',
    ref: '清单一的 create-source-real；contracts 里 listDownstreamAccessCallLogs',
  },
  {
    title: '创建应用成功以后的“应用已创建 · 请保存密钥”窗口：和“密钥已轮换”是同一个窗口，只少一段“旧密钥继续有效至……”的提示；比的是轮换以后的那一个。创建出来的应用标识两边都是现生成的',
    ref: 'frontend/src/views/downstream/api-access/SecretDialog.vue',
  },
  {
    title: '停用、启用的确认框：两边都是组件库的确认框，标题和正文的文字在端到端用例里逐字核对过，没有放进这里量',
    ref: 'e2e/tests/api-access.spec.ts“停用和启用”',
  },
  {
    title: '提示码 PRICE_DROPPED 鼠标停上去的说明：原型按“价格上传开关关着”和“超出上传范围”写了两种说明，工程只有一种（“价格字段未接收。销量照常入库”）——调用日志的接口只给提示码，不给是哪一种原因',
    ref: 'contracts 里 AccessCallLog.hintCodes',
  },
  {
    title: '调用日志超过 20 条时表下面出现“加载更多”（接口是一页一页给的）；原型的示例只有 13 条，没有翻页。比对的状态里两边都没有这个按钮',
    ref: 'contracts 里 listDownstreamAccessCallLogs（cursor、pageSize）',
  },
  {
    title: '平台停用的应用，“启用”点不了并说明“须由平台重新启用”；数据管理员只能看，没有创建应用的按钮，操作一栏写“—”。原型没有这两种情况；比对用的是企业管理员、示例数据里没有平台停用的应用',
    ref: '错误码 3854；docs/prd/01 第 3.4 节权限矩阵',
  },
  {
    title: 'IP 白名单添加时工程也认 IPv6 地址和网段（后端认），写错时的提示是“请输入正确的 IP 地址或 CIDR 网段”，原型是“……IPv4 地址或 CIDR 网段”',
    ref: 'backend/README.md“接入应用、密钥与沙箱”（白名单认 IPv4、IPv6、CIDR）',
  },
  {
    title: '只在开发模式出现的两个面板（右下角“开发会话”、左下角“开发设置”）截图和比对时隐藏了',
    ref: 'frontend/README.md“会话从哪里来”',
  },
]
