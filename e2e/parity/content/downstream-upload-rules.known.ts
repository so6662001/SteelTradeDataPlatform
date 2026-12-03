/* “上传条件规则”页面内容和原型不一样的地方，一条一条登记在这里。办法和外壳比对一样（../known-differences.ts）：
 * 先原样量一遍两边，得到全部差异；然后按下面的顺序一条一条“抹平”（只改浏览器里的画面），每抹平一条重新量一遍，
 * 这一步里消失的差异记在这一条名下。全部抹平以后还剩下的，是没有解释的差异，必须是 OPEN_DIFFERENCES 里登记的那些，
 * 否则比对不通过。不能为了让比对通过往这里加东西：每一条都要写清楚为什么不算缺陷、依据是什么。
 *
 * 抹平的办法大多是把原型上的字抄到工程的画面上；只有第一条（原型多出来的一个二期条件）是在原型的画面上把它拿掉，
 * 用的是原型页面自己的数据（window.__APP__），不改原型的文件。 */
import type { Page } from '@playwright/test'

export type Scope = 'page' | 'stock' | 'daily' | 'dirty' | 'pending' | 'dialog-add' | 'dialog-trial' | 'dialog-effective' | 'dialog-done'

const PAGE_SCOPES: Scope[] = ['page', 'stock', 'daily', 'dirty', 'pending']
const ALL_SCOPES: Scope[] = [...PAGE_SCOPES, 'dialog-add', 'dialog-trial', 'dialog-effective', 'dialog-done']

export interface KnownDifference {
  id: string
  /** 在哪里用：页面的哪个状态，还是某个弹窗 */
  scopes: Scope[]
  title: string
  /** 为什么不算缺陷 */
  reason: string
  /** 依据 */
  ref: string
  apply(proto: Page, project: Page): Promise<void>
}

/** 把原型上这些元素的字，按先后抄到工程的同样的元素上 */
async function copyText(proto: Page, project: Page, selector: string): Promise<void> {
  const texts = await proto.evaluate((sel) => Array.from(document.querySelectorAll(sel)).map((e) => e.textContent ?? ''), selector)
  await project.evaluate(
    ([sel, list]) => {
      Array.from(document.querySelectorAll(sel)).forEach((e, i) => {
        if (list[i] !== undefined) e.textContent = list[i]
      })
    },
    [selector, texts] as const,
  )
}

/** 同上，连里面的加粗、链接一起抄 */
async function copyHtml(proto: Page, project: Page, selector: string): Promise<void> {
  const html = await proto.evaluate((sel) => Array.from(document.querySelectorAll(sel)).map((e) => e.innerHTML), selector)
  await project.evaluate(
    ([sel, list]) => {
      Array.from(document.querySelectorAll(sel)).forEach((e, i) => {
        if (list[i] !== undefined) e.innerHTML = list[i]
      })
    },
    [selector, html] as const,
  )
}

/** 把工程页面上点不了的按钮改成能点的样子（只改画面） */
async function enable(project: Page, selector: string): Promise<void> {
  await project.evaluate((sel) => {
    for (const b of Array.from(document.querySelectorAll<HTMLButtonElement>(sel))) {
      b.removeAttribute('disabled')
      b.removeAttribute('aria-disabled')
      b.removeAttribute('title')
      b.classList.remove('is-disabled')
    }
  }, selector)
}

const HISTORY_ROW = '.stp-content .el-table__body tr.el-table__row'
const OPEN_DIALOG = '.el-overlay:not([style*="display: none"]) .el-dialog'

export const KNOWN_DIFFERENCES: KnownDifference[] = [
  {
    id: 'code-exclusion-phase2',
    scopes: ALL_SCOPES,
    title:
      '原型的销售规则多一个条件“排除 ERP 客户编码 命中清单 3 个编码”，版本历史多一行（原型的 v6“新增按 ERP 客户编码排除”），添加条件的维度里多一项“按 ERP 内部编码排除”；工程没有这个条件，销售规则是 5 个条件、6 个版本。日汇总模式下的说明里，原型写“‘单笔吨位上下限’‘按内部编码排除’标为仅 ERP 端执行”，工程写的是后端给的两个只在 ERP 端执行的条件“单笔吨位上下限”“单笔数量上下限（非钢材）”',
    reason:
      '按 ERP 内部编码（客户、部门、业务员）排除是需求 DN-23（P1，PRD 01 的功能清单标为二期）。后端（T-M2-04）的 18 个条件维度里没有它：listDownstreamUploadRuleDimensions 不给，存草稿时也不认。页面这条线不改后端和契约，不画一个存不了的条件。抹平的办法：在原型的画面上把这个条件和它那一行版本历史拿掉（改的是原型页面在浏览器里的数据，不改原型文件），日汇总的那段说明把原型的字抄到工程上。',
    ref: 'docs/prd/01-product-overview.md 的功能清单（DN-23、DN-27、DN-28：P1、二期）；docs/dev/tasks/M2.md T-M2-04 的记录（维度 18 个）；contracts 里 UploadRuleDim；T-M2-22.oq.md',
    async apply(proto, project) {
      await proto.evaluate(async () => {
        const app = (window as unknown as { __APP__: { rules: { sales: { dim: string }[] }; saved: string; history: { sum: string }[]; $nextTick(): Promise<void> } }).__APP__
        const isCode = (r: { dim: string }): boolean => r.dim === 'ERP 客户编码'
        const saved = JSON.parse(app.saved) as { sales: { dim: string }[]; stock: unknown[] }
        saved.sales = saved.sales.filter((r) => !isCode(r))
        app.saved = JSON.stringify(saved)
        app.rules.sales = app.rules.sales.filter((r) => !isCode(r))
        const at = app.history.findIndex((h) => h.sum.includes('按 ERP 客户编码排除'))
        if (at >= 0) app.history.splice(at, 1)
        await app.$nextTick()
      })
      const daily = '.stp-content .grid.c-2-1 > .card > .tip-box.orange.mt12'
      if (await proto.locator(daily).count()) await copyHtml(proto, project, daily)
    },
  },
  {
    id: 'version-per-type',
    scopes: ALL_SCOPES,
    title:
      '版本号：原型销售、库存共用一串版本号（当前 v7，两个页签看到的是同一个版本、同一张版本历史）；工程销售规则、库存规则各排各的（销售当前 v6，库存当前 v4，版本历史只列当前页签这一种规则的版本）。所以“当前生效版本”、版本历史第一列、保存以后“已生成新版本 vN”“在此之前仍按 vN 执行”里的版本号都和原型差着；库存页签上生效时间、修改人也是库存规则自己那一版的',
    reason:
      '后端的版本是按“企业 + 数据类型”排的（OQ-332）：销售规则和库存规则分别存草稿、分别试算、分别保存，各有各的版本号和生效时间，回滚、撤销也只动一种。页面显示接口给的版本号。抹平的办法：把原型上的版本号、生效时间和修改人抄到工程的画面上。',
    ref: 'OQ-332；docs/dev/tasks/M2.md T-M2-04 的记录；contracts 里 UploadRuleVersion.versionNo（“同一企业同一数据类型内从 1 递增”）',
    async apply(proto, project) {
      await copyText(proto, project, '.ver-box .v')
      await copyText(proto, project, '.ver-box > div.muted')
      await copyText(proto, project, '.ver-box > div.small:not(.muted)')
      await copyText(proto, project, `${HISTORY_ROW} td:nth-child(1) b`)
      await copyText(proto, project, `${OPEN_DIALOG} .el-result__title p`)
      await copyText(proto, project, `${OPEN_DIALOG} .el-result__subtitle p`)
    },
  },
  {
    id: 'summary-generated',
    scopes: ['page', 'dirty', 'pending'],
    title:
      '版本历史的“变更摘要”：原型是人写的话（“销售：新增排除……”“销售、库存：限定仓库为……（不含常州新北库）；销售：业务日期不早于 2025-10-01”“入驻时套用模板‘全量上传’”），工程是后端按两版条件的增减自动生成的（“新增排除‘单笔吨位 大于 500 吨’”“新增只上传‘仓库 属于 ……’；新增只上传‘业务日期 不早于 2025-10-01’”），不带“销售：”的开头',
    reason:
      '变更摘要由后端在保存时按条件的增减生成，页面不能改；保存时填的“变更说明”接在摘要后面（“（说明：……）”）。版本历史只列一种规则的版本，所以不用“销售：”“库存：”区分。抹平的办法：把原型的摘要抄到工程的画面上。',
    ref: 'docs/dev/tasks/M2.md T-M2-04 的记录（changeSummary 由后端生成）；contracts 里 UploadRuleVersion.changeSummary',
    async apply(proto, project) {
      await copyText(proto, project, `${HISTORY_ROW} td:nth-child(5) .cell`)
    },
  },
  {
    id: 'source-volume-no-api',
    scopes: PAGE_SCOPES,
    title: '来源系统卡片的第二行：原型写“行级模式 · 日约 260 行”“日汇总模式（自 2026-10-01 业务日期起） · 日约 40 条汇总记录”，工程只写粒度，没有“日约 N”',
    reason: '每个来源系统每天大约上传多少，没有接口给（上传粒度的接口 listDownstreamUploadSettingGrains 只给粒度和起始日期）。不编一个数。抹平的办法：把原型的这一行字抄到工程的画面上。',
    ref: 'contracts 里 UploadSettingGrainSource；RULES-BATCH7 第 7 节；T-M2-22.oq.md',
    async apply(proto, project) {
      await copyText(proto, project, '.src-pick .option-card > span')
    },
  },
  {
    id: 'filtered-no-api',
    /* 这一段比原型短一行，右边一栏矮了，左边的“上传条件”卡片跟着矮：所以页面的每个状态都要抹平它 */
    scopes: PAGE_SCOPES,
    title: '双层执行下面的说明：原型写“昨日（2026-11-23）规则过滤 31 条”，工程写“昨日规则过滤 — 条”，鼠标停在“—”上说明在等什么',
    reason: '被规则过滤的条数要开放接入网关在入口过滤时记下来、再由每日汇总的接口给页面，现在都还没有。写“—”，不编一个数，也不写日期。抹平的办法：把原型的这一段抄到工程的画面上。',
    ref: 'docs/dev/tasks/M2.md T-M2-22 的 12-01 记录；T-M2-22.oq.md',
    async apply(proto, project) {
      await copyHtml(proto, project, '.stp-content .flow + .tip-box')
    },
  },
  {
    id: 'values-sorted',
    scopes: ALL_SCOPES,
    title: '一个条件里多个取值的先后：原型“大类 属于 建筑钢材 热轧板卷 配套辅材”，工程“大类 属于 配套辅材 建筑钢材 热轧板卷”',
    reason: '后端保存时把一组取值按编码排好（选的先后不一样、内容一样的两份规则算同一份），页面照接口给的先后显示。抹平的办法：把原型上每个小方块的字抄到工程的画面上。',
    ref: 'backend/sdp-access 的 UploadRuleConditions.normalize（“一组编码按编码排好”）；docs/dev/tasks/M2.md T-M2-04 的记录',
    async apply(proto, project) {
      await copyText(proto, project, '.stp-content .natural-rule .body .chip')
    },
  },
  {
    id: 'template-defaults',
    scopes: ['page', 'dirty', 'pending'],
    title: '规则模板“仅指定仓库”的说明：原型写“套用后默认为苏州望亭库，可再调整”，工程写“套用时填写仓库编码，可再调整”',
    reason:
      '仓库是企业 ERP 自己的编码，平台没有“本企业有哪些仓库”的清单可以取（OQ-337：品名、材质、仓库这三种条件的可选项从哪里来还没有定），所以没有可以默认的仓库：套用时打开窗口让人填编码。“仅指定品牌”的默认品牌两边一样，取的是企业画像里的代理品牌。抹平的办法：把原型的说明抄到工程的画面上。',
    ref: 'OQ-337；T-M2-22.oq.md',
    async apply(proto, project) {
      await copyText(proto, project, '#tpl-card .option-card p')
    },
  },
  {
    id: 'pending-blocks-edit',
    scopes: ['pending'],
    title:
      '有待生效的版本时：原型照样能添加条件、删除条件、套用模板、回滚；工程这些入口点不了（鼠标停上去有说明），条件上面多一条橙色的说明“vN 待生效……要再修改销售规则，先在版本历史里撤销它”',
    reason: '后端规定一种规则同时只能有一个待生效的版本，有待生效的版本时不能再存草稿（返回 3965），要先撤销它（OQ-333）。页面先拦住，不让人点了才看到报错。抹平的办法：在工程的画面上把这些按钮改成能点的样子，把那条说明拿掉。',
    ref: 'OQ-333；docs/prd/04 的 SM-09；错误码 3965；docs/dev/tasks/M2.md T-M2-04 的记录',
    async apply(_proto, project) {
      await enable(project, '.stp-page-head .actions button:not(.el-button--primary), [data-block="rules"] .card-title .right button:not(.el-button--primary), [data-block="rules"] .natural-rule .side button, #tpl-card button, [data-block="history"] button')
      await project.evaluate(() => document.querySelector('[data-role="locked-tip"]')?.remove())
    },
  },
  {
    id: 'no-data-std-no-api',
    scopes: ['dialog-trial'],
    title: '试算窗口里“对报送达标的影响”那一段的最后：原型写“这 30 日里有 22 个应报送日（每日）”，工程写“这 30 日里有 22 个应报送日”，没有括号里的应报送日类型',
    reason: '应报送日是哪一种（每日、工作日……）是平台的达标参数，试算的接口不给，下游经销端也没有读达标参数的接口。不把原型的示例参数写进页面。抹平的办法：把原型的这一句抄到工程的画面上。',
    ref: 'contracts 里 UploadRuleTrialNoData；T-M2-22.oq.md',
    async apply(proto, project) {
      await copyText(proto, project, `${OPEN_DIALOG} .el-dialog__body > .tip-box[style*="line-height"] > span.muted:last-of-type`)
    },
  },
  {
    id: 'file-trial-no-api',
    scopes: ['dialog-trial'],
    title: '试算窗口最下面的“上传样例文件试算”：原型是一个链接（点了在浏览器里拿样例文件试算），工程是点不了的字，鼠标停上去说明还没有做',
    reason: '样例文件试算要在浏览器里解析上传模板的文件、按草稿的条件逐行判断，文件的格式和判断的口径要和后端入库时一致，这一块还没有定（T-M2-22.oq.md）。先写出来、点不了，不做一个结果对不上的工具。抹平的办法：在工程的画面上把这几个字换成和原型一样的链接。',
    ref: 'docs/dev/tasks/M2.md T-M2-22 的 12-01 记录；T-M2-22.oq.md',
    async apply(_proto, project) {
      await project.evaluate(() => {
        const span = document.querySelector('[data-role="file-trial"]')
        if (!span) return
        const a = document.createElement('a')
        a.href = 'javascript:;'
        a.textContent = span.textContent
        a.dataset.role = 'file-trial'
        span.replaceWith(a)
      })
    },
  },
  {
    id: 'no-notify',
    scopes: ['dialog-effective'],
    title: '选生效时间那一步下面蓝色的说明，最后一句：原型是“变更写入审计日志并通知企业管理员。”，工程是“变更写入审计日志。”',
    reason:
      '后端现在保存规则只留痕、不发通知：PRD 08 第 8 节没有上传条件规则的通知事件，要不要发还没有答复（OQ-338）。页面不写实际不会发生的事，所以去掉“并通知企业管理员”；答复要发通知、后端做了以后再把这半句加回来。抹平的办法：把原型上这段说明抄到工程的画面上。',
    ref: 'OQ-338；docs/prd/08 第 8 节；backend/README.md“上传条件规则”的“不发通知”',
    async apply(proto, project) {
      await copyHtml(proto, project, `${OPEN_DIALOG} .tip-box.blue`)
    },
  },
  {
    id: 'note-not-prefilled',
    scopes: ['dialog-effective'],
    title:
      '选生效时间那一步的“变更说明”：原型的输入框里预先填好了一句摘要（“新增排除‘大类 为 热轧板卷’”）；工程的输入框是空的，里面有提示语“选填。增减了哪些条件由平台自动记进变更摘要，这里写原因”，右下角有字数“0 / 200”',
    reason:
      '增减了哪些条件由后端在保存时自动写进变更摘要，变更说明是接在摘要后面的（“（说明：……）”）：页面再预填一遍同样的话，版本历史里会重复。所以留空，只让人写原因，并加了一句提示语。后端规定变更说明最多 200 个字（超了按请求格式不对拒绝），页面先限住并显示字数。抹平的办法：在工程的画面上把原型预填的那句话填进去（只改显示），把提示语和字数拿掉。',
    ref: 'contracts 里 UploadRuleSaveRequest.note（maxLength 200）、UploadRuleVersion.changeSummary；docs/dev/tasks/M2.md T-M2-04 的记录；T-M2-22.oq.md',
    async apply(proto, project) {
      const value = await proto.locator(`${OPEN_DIALOG} textarea`).inputValue()
      await project.evaluate((v) => {
        const dialogs = Array.from(document.querySelectorAll<HTMLElement>('.el-overlay')).filter((o) => getComputedStyle(o).display !== 'none')
        const dlg = dialogs[dialogs.length - 1]
        const box = dlg?.querySelector('textarea')
        if (box) {
          box.removeAttribute('placeholder')
          box.value = v
        }
        dlg?.querySelector('.el-textarea .el-input__count')?.remove()
      }, value)
    },
  },
]

/** 全部抹平以后还剩下的差异：每一条都要有说明。现在没有 */
export interface OpenDifference {
  /** 哪一部分（和清单里“在哪里”一栏的字一样） */
  where: string
  key: string
  prop: string
  note: string
}

export const OPEN_DIFFERENCES: OpenDifference[] = []

/* 量不出来、或者没有放进比对的不同，写在清单里备查 */
export const NOT_MEASURED: { title: string; ref: string }[] = [
  {
    title: '库存数据规则页签上的版本历史：原型还是那一张销售、库存共用的表（v7 到 v1），工程换成库存规则自己的四个版本（v4 到 v1）。两张表的行数、每一行的内容都不一样，没有逐格去比；库存页签只比了概览、上传条件和模板的标题',
    ref: '清单一的 version-per-type（OQ-332）；frontend/tests/views/upload-rules.test.ts“切到库存数据规则”',
  },
  {
    title: '撤销待生效的版本：原型点“撤销”直接把那一版删掉，回到上一版的条件；工程先弹确认框，撤销以后那一版的内容留在草稿里（有未保存的修改），可以接着改或者放弃修改',
    ref: 'docs/prd/04 的 SM-09；docs/dev/tasks/M2.md T-M2-04 的记录（撤销后回到草稿）；e2e/tests/upload-rules.spec.ts',
  },
  {
    title: '回滚：原型点“回滚到此版本”确认以后直接生成一个次日生效的新版本；工程确认以后是按那一版的内容生成草稿，试算并保存以后才生成新版本',
    ref: 'docs/prd/04 的 SM-09；docs/dev/tasks/M2.md T-M2-04 的记录；e2e/tests/upload-rules.spec.ts“回滚”',
  },
  {
    title: '添加条件窗口刚打开的样子：原型是空的；工程选到规则里已经有的那一格（默认的“只上传 · 大类”就是）时带出原来的取值，下面多一条蓝色的说明，按钮写“替换原条件”——后端规定同一种条件类型下同一个维度的同一种运算只能有一条，原型可以重复加。比的是两边都选“排除 · 大类 · 热轧板卷”以后的样子',
    ref: 'backend/sdp-access 的 UploadRuleConditions.normalize；frontend/tests/views/upload-rules.test.ts“选到规则里已经有的那一格”',
  },
  {
    title: '添加条件窗口里维度的下拉点开以后：原型有“规格范围”（再选直径、厚度、宽度）和“按 ERP 内部编码排除”；工程是后端给的 18 个维度，直径、厚度、宽度各是一项（“直径范围（建材）”等），没有内部编码。品名、材质、仓库的取值原型是下拉里选，工程是自己填编码（OQ-337）；流向地原型是一个下拉，工程先选省再选市。收起来的样子比了',
    ref: 'OQ-337；contracts 里 UploadRuleDimension；frontend/tests/views/upload-rules.test.ts“改条件”',
  },
  {
    title: '库存规则的试算：原型算得出数；工程照后端现在的样子写“现在算不了”和原因，不显示数（后端还没有接上已上传数据的来源，试算接口返回 available=false）。销售规则的试算在 mock 里是算得出来的样子，比的是这一种',
    ref: 'docs/dev/tasks/M2.md T-M2-04 的记录；frontend/tests/views/upload-rules.test.ts“库存规则（后端现在真实的样子）”',
  },
  {
    title: '试算结果里“两者都没有的有 N 天”大于 0 时：原型接着写“按示例参数（应报送日为每日、及时率不低于 95%……）估算，这样的月份将评为未达标”；工程只写“可能影响报送达标……”，没有按示例参数估算的那一句（达标参数没有接口给）。比对的状态里这个数是 0，两边都没有这一段',
    ref: '清单一的 no-data-std-no-api；T-M2-22.oq.md',
  },
  {
    title: '样例文件试算的结果框：原型画了，工程没有做（见清单一的 file-trial-no-api）',
    ref: 'T-M2-22.oq.md',
  },
  {
    title: '规则模板套用以后的样子、“仅指定仓库”打开的窗口：原型套用后直接是苏州望亭库，工程打开窗口让人填仓库编码（见清单一的 template-defaults）。确认框的文字在端到端用例里逐字核对过',
    ref: 'OQ-337；e2e/tests/upload-rules.spec.ts“规则模板”',
  },
  {
    title: '只读的接口对接员看到的样子（没有添加、试算、删除、模板、回滚的入口，条件上面有一条说明）、加载中、出错、从来没有设过规则：原型没有画这几种，在视图测试和端到端用例里核对',
    ref: 'docs/prd/01 第 3.4 节权限矩阵；frontend/tests/views/upload-rules.test.ts；e2e/tests/upload-rules.spec.ts',
  },
  {
    title: '工程的浏览器时间固定在 mock 的“今天”（2026-11-24 10:00，北京时间），和原型写死的日期是同一天：“次日 00:00 生效（2026-11-25 00:00，推荐）”、指定时间默认的 2026-11-26 00:00 才对得上。实际使用时这两个日期跟着当天走',
    ref: 'frontend/src/mock/data.ts 的 TODAY；e2e/parity/content/admin-qualification-review.spec.ts 同样的做法',
  },
  {
    title: '只在开发模式出现的两个面板（右下角“开发会话”、左下角“开发设置”）截图和比对时隐藏了；操作以后顶上弹出来的提示（“条件已添加到规则草稿……”）在截图和比对之前拿掉了',
    ref: 'frontend/README.md“会话从哪里来”',
  },
]
