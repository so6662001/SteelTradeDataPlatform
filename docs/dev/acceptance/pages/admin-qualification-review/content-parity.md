# PG-O03 厂家资格审核：页面内容与原型的并排比对

这份清单由 `e2e/parity/content/admin-qualification-review.spec.ts` 生成，不要手改。重新生成：

```bash
cd e2e && PARITY_OUT=../docs/dev/acceptance/pages pnpm exec playwright test --project=parity-content admin-qualification-review
```

- 原型：`docs/prototype/admin/qualification-review.html`；工程：`/admin/qualification-review`（开发服务器，接口走前端的 mock）
- 浏览器：chromium 157.0.8103.50，视口 1440×900；工程用运营角色（能看到全部按钮），浏览器的钟定在 mock 示例数据的“今天”（2026-11-24 10:00）
- 位置和尺寸相差超过 0.02 像素算不同；位置是相对于所在区块（页签卡片、弹窗的一栏）左上角的
- 外壳（侧栏、页头、标题、页脚）不在这里比，见同目录上一级的 `shell-parity.md`

## 结论

| 比的部分 | 量到的元素（原型 / 工程） | 比了多少项 | 原样比不同的 | 已知差异解释掉的 | 没有解释的 |
| --- | --- | --- | --- | --- | --- |
| 页面：标题区、提醒条、指标卡、“资格申请”页签、操作记录 | 259 / 404 | 13993 | 342 | 342 | 0 |
| “到期复核与资格状态”页签 | 108 / 63 | 2208 | 107 | 107 | 0 |
| “按资格品类统计”页签 | 181 / 193 | 9221 | 266 | 266 | 0 |
| “材料清单配置”页签 | 123 / 128 | 6151 | 23 | 23 | 0 |
| 弹窗：初审 | 225 / 230 | 10242 | 103 | 103 | 0 |
| 弹窗：复核 | 261 / 234 | 10513 | 305 | 305 | 0 |
| 弹窗：暂停厂家资格 | 26 / 26 | 1334 | 2 | 2 | 0 |
| 弹窗：编辑材料 | 35 / 35 | 1653 | 0 | 0 | 0 |
| 合计 | | 55315 | 1148 | 1148 | 0 |

**没有解释的差异：0 条。** 原样比出来的每一条不同都归到了下面“清单一”的某一条已知差异名下；抹平以后按像素比，没有明显不同的像素。

## 逐区块截图对照

原样截的图，没有做任何抹平。左边原型，右边工程。

### 页面：标题区、提醒条、指标卡、“资格申请”页签、操作记录

怎么到这个状态：两边都是打开页面的样子（“资格申请”页签）。

**标题区**

| 原型 | 工程 |
| --- | --- |
| ![原型](screenshots/01-page-head.prototype.png) | ![工程](screenshots/01-page-head.project.png) |

**提醒条**

| 原型 | 工程 |
| --- | --- |
| ![原型](screenshots/02-alert.prototype.png) | ![工程](screenshots/02-alert.project.png) |

**指标卡**

| 原型 | 工程 |
| --- | --- |
| ![原型](screenshots/03-stat-cards.prototype.png) | ![工程](screenshots/03-stat-cards.project.png) |

**页签栏和“资格申请”页签**

| 原型 | 工程 |
| --- | --- |
| ![原型](screenshots/04-tab-queue.prototype.png) | ![工程](screenshots/04-tab-queue.project.png) |

**操作记录**

| 原型 | 工程 |
| --- | --- |
| ![原型](screenshots/05-records.prototype.png) | ![工程](screenshots/05-records.project.png) |

### “到期复核与资格状态”页签

怎么到这个状态：两边都点“到期复核与资格状态”页签。

| 原型 | 工程 |
| --- | --- |
| ![原型](screenshots/06-tab-expiry.prototype.png) | ![工程](screenshots/06-tab-expiry.project.png) |

### “按资格品类统计”页签

怎么到这个状态：两边都点“按资格品类统计”页签。

| 原型 | 工程 |
| --- | --- |
| ![原型](screenshots/07-tab-stats.prototype.png) | ![工程](screenshots/07-tab-stats.project.png) |

### “材料清单配置”页签

怎么到这个状态：两边都点“材料清单配置”页签。

| 原型 | 工程 |
| --- | --- |
| ![原型](screenshots/08-tab-checklist.prototype.png) | ![工程](screenshots/08-tab-checklist.project.png) |

### 弹窗：初审

怎么到这个状态：点一份非钢材的首次申请的“初审”（原型：冀南紧固件制造有限公司；工程：南京凯达供应链管理有限公司）。两边都是刚打开、什么都没填的样子。

| 原型 | 工程 |
| --- | --- |
| ![原型](screenshots/09-dialog-first-review.prototype.png) | ![工程](screenshots/09-dialog-first-review.project.png) |

### 弹窗：复核

怎么到这个状态：点一份别人初审通过的申请的“复核”（原型：太行钢铁集团有限公司；工程：苏州博远钢铁贸易有限公司）。

| 原型 | 工程 |
| --- | --- |
| ![原型](screenshots/10-dialog-second-review.prototype.png) | ![工程](screenshots/10-dialog-second-review.project.png) |

### 弹窗：暂停厂家资格

怎么到这个状态：点“到期复核与资格状态”页签，点第一行的“暂停资格”。

| 原型 | 工程 |
| --- | --- |
| ![原型](screenshots/11-dialog-suspend.prototype.png) | ![工程](screenshots/11-dialog-suspend.project.png) |

### 弹窗：编辑材料

怎么到这个状态：点“材料清单配置”页签，点第一项材料（营业执照）的“编辑”。

| 原型 | 工程 |
| --- | --- |
| ![原型](screenshots/12-dialog-checklist-item.prototype.png) | ![工程](screenshots/12-dialog-checklist-item.project.png) |

### 只截图留档的（不比）

**资格变更的申请（初审）：已登记的大类不能动，只核实新增的大类；没有品牌、关联企业、有效期的表单；结论没有“要求补充”**

![工程](screenshots/13-dialog-change.project.png)

**待补充的申请（只能看）：初审结论是“初审要求补充”，橙色。原型的初审只有通过、驳回**

![工程](screenshots/14-dialog-supplement-view.project.png)

**初审的结论多一项“要求补充”（PRD 的状态机有“待补充”）**

![工程](screenshots/15-dialog-first-supplement.project.png)

**“已暂停”的资格：接口按范围分页，页签里多一行范围的按钮**

![工程](screenshots/16-tab-expiry-suspended.project.png)

**恢复资格：要写依据（公共的操作弹窗）。原型点了直接恢复**

![工程](screenshots/17-dialog-resume.project.png)

**撤销厂家资格：和暂停是同一个弹窗，说明不同**

![工程](screenshots/18-dialog-revoke.project.png)

**撤销待复核：另一人“确认撤销”或“不同意”。原型这一行没有操作**

![工程](screenshots/19-tab-expiry-revoke-pending.project.png)

**不同意撤销：要写依据（公共的操作弹窗）**

![工程](screenshots/20-dialog-revoke-decline.project.png)

**增加材料：要求选“同组任选其一”时多一项“组名”（后端要求写）**

![工程](screenshots/21-dialog-checklist-group.project.png)

## 清单一：已知的差异

每一条是有意的，写明了原因和依据。“解释了几条”是把这一条抹平以后消失的不同的条数。

| 编号 | 差异 | 原因 | 依据 | 解释了几条 |
| --- | --- | --- | --- | --- |
| demo-operator | 标题区的“当前操作人”：原型有一组切换操作人的按钮，工程没有 | 原型自己写着“原型演示用：切换操作人，体验初审和复核须由两人完成”。工程里操作人就是登录的人，初审、复核是不是同一个人由后端判断。去掉以后标题下面那句说明的宽度两边一样。 | docs/prototype/admin/qualification-review.html 第 37–40 行的提示语；RULES-BATCH7“演示用的按钮不做” | 2 |
| stat-card-numbers | 五张指标卡上的数：原型是示例数（4 项、等待 5 小时、512 家、钢材 468……、86.8%、45 小时），工程是 mock 接口给的数（3 项、24 小时、3 家、50.0%、7.5 小时） | 数是总览接口算的，mock 的示例数据和原型不一样。原型第四张卡的脚注数字位数多，折成两行，五张卡跟着高了 28 像素，下面的区块位置也跟着变。抹平的办法是把原型的数值和脚注搬到工程的卡片上，卡片的名称、单位、图标、样式照样比。 | contracts 里 getAdminQualificationOverview；frontend/src/mock/handlers/qualification.ts；AGENTS.md“原型里的数字是示例数据” | 28 |
| badge-count | “资格申请”页签上的角标：原型 5，工程 4 | 角标是待初审加待复核的个数，两边的示例数据不一样（原型 4 + 1，mock 3 + 1）。 | frontend/src/mock/handlers/qualification.ts；AGENTS.md“原型里的数字是示例数据” | 4 |
| demo-sample-count | 筛选栏右边的小字“原型展示 7 项示例”：工程没有 | 这句话是原型对自己示例数据的说明。 | AGENTS.md“原型里带‘原型’字样的是演示用的” | 1 |
| queue-sample-rows | 资格申请列表的行：原型 7 份示例申请，mock 10 份，企业、品类、提交时间、系统提示、状态都不一样 | mock 的申请是后端任务按契约写的（frontend/src/mock/handlers/qualification.ts），和原型的示例对不上。两边第一行都是一份待初审的首次申请，结构一样：抹平的办法是两边只留第一行，再把原型这一行里的示例内容（企业和编号、品类、品牌、提交时间）搬到工程上；系统提示、状态、操作三格不搬，照样比。别的状态的行看截图和页面测试。 | AGENTS.md“原型里的企业名、数字、日期是示例数据”；T-M1-17 汇报“验证” | 192 |
| records-keyset | 操作记录下面：工程多一行“加载更多” | 操作记录的接口按游标翻页，每次取 20 条，还有更多的时候下面出“加载更多”；原型只有 5 条示例，全部列出。 | contracts 里 listAdminQualificationRecords 的 cursor、pageSize 和返回的 nextCursor；docs/dev/03 分页约定 | 3 |
| records-sample-rows | 操作记录的行：原型 5 条示例，mock 第一页 20 条，时间、操作人、对象、操作与依据都不一样；“对象”一格原型写“企业 · 首次申请”，工程写“企业 · 资格申请” | 记录是 mock 自己的示例。“对象”后半句：记录的接口只给对象的种类（申请、资格状态、到期复核），分不出是首次申请还是资格变更，写“资格申请”。抹平的办法是两边只留第一行，把原型这一行的内容搬到工程上；列宽、表头、行的样式照样比。 | contracts 里 QualificationRecord 的字段；AGENTS.md“原型里的企业名、日期是示例数据” | 118 |
| expiry-scope-row | 说明条下面：工程多一行范围的单选（快到期、全部有效、已暂停、已到期、已撤销） | 原型把 5 家示例（快到期的、复核中的、已暂停的）列在一张表里。资格列表的接口按范围分页取，一次只能取一个范围，所以加了这一行来选；默认是“快到期”，和指标卡“60 天内到期”是同一批。〔自行决定〕 | contracts 里 listAdminQualifications 的 scope 参数；T-M1-17 汇报“自行决定的事项” | 23 |
| expiry-paid-no-api | 厂家名称下面的小字：原型写“付费中 · 在订名额 120 个”或“未付费”，工程写“付费与在订名额 —” | 是否付费、在订名额现在没有接口（等 M3 的订单与名额）。位置照原型留着，取值写“—”，鼠标停上去说明等什么。 | contracts 里 AdminQualificationListItem 的字段；T-M1-17 汇报“等接口的数据位” | 0 |
| expiry-sample-rows | 资格列表的行：原型 5 家示例，mock 的“快到期”范围里 1 家；厂家、资格品类、有效期不一样（原型第一行还有 15 天，红字；mock 还有 35 天，橙字） | mock 的资格是后端任务按契约写的示例。两边第一行都是一家有效、没有异常信号的厂家，结构一样：抹平的办法是去掉原型后四行，把原型第一行的厂家、品类、有效期搬到工程上；复核信号、资格状态、操作三格照样比。剩余天数 30 天以内红字、以外橙字，两边规则一样（页面测试里有）。复核中、已暂停、撤销待确认的行看截图和页面测试。 | AGENTS.md“原型里的企业名、数字、日期是示例数据”；frontend/tests/views/qualification-review.tabs.test.ts | 82 |
| stat-sample-mark | 表上面那句话后面的“示例数据”标记：工程没有 | 原型的统计数是写死的示例，所以标了“示例数据”；工程的数是统计接口算的。 | contracts 里 getAdminQualificationStats；AGENTS.md“原型里的数字是示例数据” | 4 |
| stat-qualified-column | 统计表：工程在“驳回的主要原因”前面多一列“取得资格的厂家” | PRD 07 写这个页签的内容是“各大类取得资格的厂家数”，原型的表里没有这个数；接口有（qualifiedMills），所以加了一列，原型的九列一列没少。〔自行决定〕多了一列，前面八列跟着窄一点。 | docs/prd/07-page-specs.md PG-O03“按资格品类统计｜各大类取得资格的厂家数”；contracts 里 QualificationCategoryStat.qualifiedMills；T-M1-17 汇报“自行决定的事项” | 65 |
| stat-reject-reasons | 统计表“驳回的主要原因”一列：原型是示例的归类（“经营范围以销售为主”……），工程写“—” | 驳回的依据是审核人自由填写的，接口没有归类，这一列现在没有接口。列照原型画出来，取值写“—”，表下面说明。 | contracts 里 QualificationCategoryStat 的字段；T-M1-17 汇报“等接口的数据位” | 7 |
| stat-grand-total | 统计表最后一行“合计”：原型有数（按申请份数去重），工程每一格写“—” | 统计接口给每个大类一行和钢材、非钢材两行小计，没有全部申请去重以后的合计；不拿各大类的数相加（一份申请报几个大类的会重复算）。这一行照原型画出来，取值写“—”，表下面说明；近期的通过率和平均在审时长在上面的指标卡里有。 | contracts 里 QualificationStats（categories、steelTotal、nonSteelTotal）；T-M1-17 汇报“等接口的数据位” | 7 |
| stat-sample-numbers | 统计表里的数：原型是示例数，工程是 mock 接口给的数 | 申请量、通过、驳回、在审、通过率、平均在审时长都是统计接口算的，mock 的示例数据和原型不一样。抹平的办法是把原型这六列的数搬到工程上；行（九个大类、两行小计）、计量一列、样式照样比。 | contracts 里 getAdminQualificationStats；frontend/src/mock/handlers/qualification.ts | 178 |
| stat-foot-text | 统计表下面的那句话：原型后半句是“非钢材品类的驳回率偏高，多为只做贸易的企业或没有生产场所的品牌方申请。”，工程后半句说明“取得资格的厂家”是什么数、“驳回的主要原因”和“合计”现在没有接口 | 原型后半句是对它自己示例数的点评，数换成真的以后不一定成立；工程换成这张表里要说明的三件事。前半句（小计按申请份数去重）两边一样。工程的话长，折成两行。 | T-M1-17 汇报“等接口的数据位”“自行决定的事项” | 3 |
| checklist-group-name | 材料清单“要求”一格：“同组任选其一”下面工程多一行组名（“生产能力的证明”） | 接口里“同组任选其一”的材料带着组名，可以有不止一组；只写“同组任选其一”看不出哪几项是一组，所以把组名写在下面。原型只有一组，没有写。〔自行决定〕 | contracts 里 QualificationMaterialItem.groupName；T-M1-17 汇报“自行决定的事项” | 20 |
| checklist-foot-text | 材料清单下面的那句话：原型最后是“修改记入下方的操作记录。”，工程是“修改记入审计日志。” | 后端把材料清单的修改记在审计日志里（审计动作 QUALIFICATION_CHECKLIST_CHANGE），不进资格的审核与变更记录，所以页面下方的操作记录里看不到；照实写。 | backend/sdp-enterprise/…/qualification/QualificationChecklistService.java；contracts 里 listAdminQualificationRecords | 1 |
| demo-view-note | 证明材料下面的小字“原型里‘查看’只标记为已查看，不打开文件。”：工程没有 | 这句话是原型对自己的说明。工程里点“查看”向后端取这份材料的下载链接，在新窗口打开，再标记为已查看。去掉以后最后一项材料下面没有分隔线，两边一样。 | contracts 里 getAdminQualificationMaterialLink；AGENTS.md“原型里带‘原型’字样的是演示用的” | 8 |
| license-scope-no-api | 申报内容里“营业执照经营范围”：原型是示例文字，工程写“—”，后面说明现在没有接口 | 企业认证的资料在货袋子平台，营业执照的经营范围现在没有接口。这一行照原型留着，取值写“—”，后面一句小字请审核人到企业认证里核对。说明的话长，属性表的名称一列跟着窄了、有几行折成两行。 | contracts 里 QualificationApplicationDetail 的字段；T-M1-17 汇报“等接口的数据位” | 14 |
| certification-row | 申报内容最后工程多一行“企业认证” | 后端规定企业认证通过以后复核才能通过（首次申请、到期复核），详情接口带着认证状态；审核人在这里就能看到，不用等提交被拒。原型没有这一行。〔自行决定〕 | contracts 里 QualificationApplicationDetail.certificationStatus；backend/sdp-enterprise/…/QualificationReviewService.java 的 requireCertified；T-M1-17 汇报“自行决定的事项” | 16 |
| made-by-category | 申报内容里“自产的货物”：原型只列品名（“钢筋连接套筒、脚手架扣件”），工程前面带着大类（“配套辅材：钢筋连接套筒、脚手架扣件”） | 接口按大类给自产的品名，一份申请报几个大类的时候要看得出哪些品名是哪个大类的，所以前面带上大类，大类之间用分号隔开。〔自行决定〕 | contracts 里 QualificationApplicationCategory.products；T-M1-17 汇报“自行决定的事项” | 14 |
| review-sample-application | 审核弹窗里申请本身的示例内容：标题上的企业、申请编号和提交时间、申请企业、申报的资格品类、申报的品牌、申报的关联企业；复核时初审结论那一块的初审人、时间、依据 | 原型打开的是它自己的示例申请（初审：冀南紧固件；复核：太行钢铁），工程打开的是 mock 里状态一样的申请（初审：南京凯达；复核：苏州博远）。抹平的办法是把原型这几处的内容搬到工程上。 | frontend/src/mock/handlers/qualification.ts；AGENTS.md“原型里的企业名、日期是示例数据” | 29 |
| review-sample-materials | 证明材料每一项的名称和说明：品类专用的材料原型写“非钢材：产品检验报告或型式检验报告”，工程写“产品检验报告或型式检验报告（配套辅材）”；说明里的文件名、核对要点不一样 | 材料的名称和核对要点来自材料清单（后端预置的清单，和原型“材料清单配置”页签里的一样），原型审核弹窗里的示例写得短一些；品类专用的材料工程在后面带上是哪个大类的（一份申请报几个大类时每个大类各一份）。文件名是 mock 的示例。说明长的折成两行。抹平的办法是把原型每一项左边的名称和说明搬到工程上；“查看”和结论的单选照样比。 | deploy/migration/tidb/biz/V139__qualification_material_item_seed.sql；contracts 里 QualificationApplicationMaterial；frontend/src/mock/handlers/qualification.ts | 30 |
| second-review-readonly | 复核时初审填的内容（材料的结论、四项审核内容、逐个大类核实、关联品牌的开关、关联企业、有效期）：原型可以改，工程只读；自产证明下面原型有“已查看”的链接，工程没有 | 复核的接口只收结论和依据，初审登记的内容改不了；要改就“退回初审”。所以复核时这些内容只读，不让人以为改了会生效。材料仍然可以点“查看”打开。〔自行决定〕抹平的办法是把工程里这些控件的不可用状态去掉、原型的“已查看”链接去掉，控件的位置、大小、选中的样子照样比。 | contracts 里 QualificationSecondReviewRequest（只有 result、basis）；T-M1-17 汇报“自行决定的事项” | 51 |
| review-sample-categories | 逐个大类核实的行和下面那句“通过后的可见范围”：复核的示例原型申报两个大类，mock 申报一个；大类、自产证明的名称不一样 | 两边的示例申请不一样。抹平的办法是去掉原型多出来的行，把原型前两格（大类、自产证明）、已经选上的品名和“通过后的可见范围”那一块的内容搬到工程上；品名的下拉框、是否登记一格照样比。 | frontend/src/mock/handlers/qualification.ts；AGENTS.md“原型里的企业名、数字是示例数据” | 128 |
| brand-dictionary-text | 关联品牌表“品牌主数据”一格：原型写“没有记录，通过后新建”“已有记录，尚未关联”，工程写“复核通过时关联字典里的同名品牌”等 | 后端的做法和原型的演示不一样：复核通过时只把品牌关联到品牌字典里已有的同名品牌，字典里没有的不新建（要新建走主数据变更）。这一格照后端给的关联情况写。字多，折成两行，这一行跟着高。 | backend/sdp-biz-api/…/qualification/QualificationBrandLinker.java（OQ-130 暂定口径）；contracts 里 QualificationApplicationBrand.linkState | 99 |
| review-sample-registration | 通过后登记里的示例内容：品牌的名称和适用大类、已经选上的关联企业、有效期的日期；复核的示例原型有两个品牌，mock 一个 | 两边的示例申请不一样（原型复核的示例申报了一家关联企业、两个品牌）。有效期两边都是从提交初审那天起一年，示例申请的日期差一天。原型有两个品牌开关时“关联品牌”四个字不是可点的标签，工程一个开关时是（Element Plus 的表单项只有一个控件时把名称做成它的标签），鼠标的样子跟着不同。抹平的办法是把原型的品牌、大类、选上的关联企业搬到工程上，有效期和鼠标的样子改成和原型一样。 | frontend/src/mock/handlers/qualification.ts；AGENTS.md“原型里的企业名、日期是示例数据” | 7 |
| result-options | 结论的单选：初审工程多一项“要求补充”，复核工程多一项“驳回” | 原型初审只有“通过”“驳回”，复核只有“通过”“退回初审”。PRD 的状态机和接口里，初审还可以要求企业补充材料（资格变更除外），复核还可以直接驳回；页面不给这两项的话这两条路走不通。〔自行决定〕 | docs/prd/04-state-machines.md SM-01；contracts 里 QualificationFirstReviewRequest.result、QualificationSecondReviewRequest.result；T-M1-17 汇报“自行决定的事项” | 12 |
| status-sample-row | 暂停资格弹窗里的厂家和有效期：原型是“瀚阳钢铁集团有限公司”“2026-12-09”，工程是 mock 的“合肥盛达物贸有限公司”“2026-12-29” | 两边点的都是资格列表的第一行，示例数据不一样。 | frontend/src/mock/handlers/qualification.ts；AGENTS.md“原型里的企业名、日期是示例数据” | 2 |

<details><summary>页面：标题区、提醒条、指标卡、“资格申请”页签、操作记录：已知差异解释掉的 342 条（点开看）</summary>

| 元素 | 哪一项 | 原型 | 工程 | 归到 |
| --- | --- | --- | --- | --- |
| 标题区/说明 | 宽 | 702 | 900 | demo-operator |
| 标题区/当前操作人 | 存在 | 有 | 没有 | demo-operator |
| 指标卡 | 高 | 134.89 | 106.89 | stat-card-numbers |
| 指标卡1 | 高 | 134.89 | 106.89 | stat-card-numbers |
| 指标卡1/数值 | 文字 | 4项 | 3项 | stat-card-numbers |
| 指标卡1/脚注1 | 文字 | 最早一项已等待 48 小时 | 最早一项已等待 24 小时 | stat-card-numbers |
| 指标卡2 | 高 | 134.89 | 106.89 | stat-card-numbers |
| 指标卡3 | 高 | 134.89 | 106.89 | stat-card-numbers |
| 指标卡3/数值 | 文字 | 4家 | 1家 | stat-card-numbers |
| 指标卡4 | 高 | 134.89 | 106.89 | stat-card-numbers |
| 指标卡4/数值 | 文字 | 512家 | 3家 | stat-card-numbers |
| 指标卡4/单位 | 位置 x | 64.39 | 35.47 | stat-card-numbers |
| 指标卡4/脚注 | 高 | 42 | 14 | stat-card-numbers |
| 指标卡4/脚注1 | 文字 | 钢材 468 | 钢材 3 | stat-card-numbers |
| 指标卡4/脚注1 | 宽 | 46.95 | 33.73 | stat-card-numbers |
| 指标卡4/脚注2 | 文字 | 非钢材 31 | 非钢材 0 | stat-card-numbers |
| 指标卡4/脚注2 | 位置 x | 77.95 | 64.73 | stat-card-numbers |
| 指标卡4/脚注2 | 宽 | 52.34 | 45.73 | stat-card-numbers |
| 指标卡4/脚注3 | 文字 | 两类都有 13 | 两类都有 0 | stat-card-numbers |
| 指标卡4/脚注3 | 位置 x | 17 | 124.47 | stat-card-numbers |
| 指标卡4/脚注3 | 位置 y | 105.89 | 77.89 | stat-card-numbers |
| 指标卡4/脚注3 | 宽 | 64.34 | 57.73 | stat-card-numbers |
| 指标卡5 | 高 | 134.89 | 106.89 | stat-card-numbers |
| 指标卡5/数值 | 文字 | 86.8% | 50.0% | stat-card-numbers |
| 指标卡5/脚注1 | 文字 | 平均在审 45 小时 | 平均在审 7.5 小时 | stat-card-numbers |
| 指标卡5/脚注1 | 宽 | 91.47 | 94.69 | stat-card-numbers |
| 页签卡片 | 位置 y | 326.48 | 298.48 | stat-card-numbers |
| 页签卡片 | 高 | 721.67 | 883.09 | queue-sample-rows |
| 页签[资格申请]/角标 | 文字 | 5 | 4 | badge-count |
| 筛选栏/右边的小字 | 存在 | 有 | 没有 | demo-sample-count |
| 申请表 | 高 | 564.67 | 726.09 | queue-sample-rows |
| 申请表/表 | 高 | 564.67 | 726.09 | queue-sample-rows |
| 申请表/行数 | 文字 | 7 | 10 | queue-sample-rows |
| 申请表/第1行/第1格 | 文字 | 冀南紧固件制造有限公司QA-20261124-006 · 首次申请 | 佛山安信供应链管理有限公司QA202611240001 · 首次申请 | queue-sample-rows |
| 申请表/第1行/第2格 | 文字 | 配套辅材 | 建筑钢材热轧板卷 | queue-sample-rows |
| 申请表/第1行/第2格/品类[配套辅材] | 存在 | 有 | 没有 | queue-sample-rows |
| 申请表/第1行/第3格 | 文字 | 冀固 | 佛山 | queue-sample-rows |
| 申请表/第1行/第4格 | 文字 | 2026-11-24 09:12已等待 5 小时 | 2026-11-24 09:30已等待 0 小时 | queue-sample-rows |
| 申请表/第2行 | 高 | 129 | 81 | queue-sample-rows |
| 申请表/第2行/第1格 | 文字 | 东岳钢铁集团有限公司QA-20261124-003 · 资格变更 | 潍坊海纳钢铁贸易有限公司QA202611230010 · 资格变更 | queue-sample-rows |
| 申请表/第2行/第1格 | 高 | 129 | 81 | queue-sample-rows |
| 申请表/第2行/第2格 | 文字 | 建筑钢材热轧板卷中厚板管材型钢不锈钢配套辅材在原有六个钢材大类之外，增加“配套辅材” | 中厚板在已登记的资格大类之外，申请增加 | queue-sample-rows |
| 申请表/第2行/第2格 | 高 | 129 | 81 | queue-sample-rows |
| 申请表/第2行/第2格/品类[建筑钢材] | 存在 | 有 | 没有 | queue-sample-rows |
| 申请表/第2行/第2格/品类[热轧板卷] | 存在 | 有 | 没有 | queue-sample-rows |
| 申请表/第2行/第2格/品类[管材] | 存在 | 有 | 没有 | queue-sample-rows |
| 申请表/第2行/第2格/品类[型钢] | 存在 | 有 | 没有 | queue-sample-rows |
| 申请表/第2行/第2格/品类[不锈钢] | 存在 | 有 | 没有 | queue-sample-rows |
| 申请表/第2行/第2格/品类[配套辅材] | 存在 | 有 | 没有 | queue-sample-rows |
| 申请表/第2行/第3格 | 文字 | 东岳紧固 | — | queue-sample-rows |
| 申请表/第2行/第3格 | 高 | 129 | 81 | queue-sample-rows |
| 申请表/第2行/第4格 | 文字 | 2026-11-24 08:40已等待 6 小时 | 2026-11-23 11:20已等待 22 小时 | queue-sample-rows |
| 申请表/第2行/第4格 | 高 | 129 | 81 | queue-sample-rows |
| 申请表/第2行/第5格 | 文字 | 同一集团内既有钢材厂家又有非钢材厂家：归并为一个购买主体，共用一个数据池，不另建数据池 | — | queue-sample-rows |
| 申请表/第2行/第5格 | 高 | 129 | 81 | queue-sample-rows |
| 申请表/第2行/第5格/小字 | 存在 | 有 | 没有 | queue-sample-rows |
| 申请表/第2行/第6格 | 高 | 129 | 81 | queue-sample-rows |
| 申请表/第2行/第7格 | 高 | 129 | 81 | queue-sample-rows |
| 申请表/第3行 | 高 | 74.56 | 57 | queue-sample-rows |
| 申请表/第3行/第1格 | 文字 | 鲁中法兰制造有限公司QA-20261123-011 · 首次申请 | 南京凯达供应链管理有限公司QA202611230002 · 首次申请 | queue-sample-rows |
| 申请表/第3行/第1格 | 高 | 74.56 | 57 | queue-sample-rows |
| 申请表/第3行/第2格 | 高 | 74.56 | 57 | queue-sample-rows |
| 申请表/第3行/第3格 | 文字 | 鲁中 | 南京 | queue-sample-rows |
| 申请表/第3行/第3格 | 高 | 74.56 | 57 | queue-sample-rows |
| 申请表/第3行/第4格 | 文字 | 2026-11-23 15:30已等待 23 小时 | 2026-11-23 09:30已等待 24 小时 | queue-sample-rows |
| 申请表/第3行/第4格 | 高 | 74.56 | 57 | queue-sample-rows |
| 申请表/第3行/第5格 | 文字 | 品牌“鲁中”在“配套辅材”大类已关联到另一个购买主体，须先核实品牌归属 | — | queue-sample-rows |
| 申请表/第3行/第5格 | 高 | 74.56 | 57 | queue-sample-rows |
| 申请表/第3行/第5格/小字 | 存在 | 有 | 没有 | queue-sample-rows |
| 申请表/第3行/第6格 | 高 | 74.56 | 57 | queue-sample-rows |
| 申请表/第3行/第7格 | 高 | 74.56 | 57 | queue-sample-rows |
| 申请表/第4行 | 高 | 74.56 | 57.52 | queue-sample-rows |
| 申请表/第4行/第1格 | 文字 | 佛山万隆钢铁有限公司QA-20261122-007 · 首次申请 | 苏州博远钢铁贸易有限公司QA202611220003 · 首次申请 | queue-sample-rows |
| 申请表/第4行/第1格 | 高 | 74.56 | 57.52 | queue-sample-rows |
| 申请表/第4行/第2格 | 文字 | 建筑钢材 | 管材 | queue-sample-rows |
| 申请表/第4行/第2格 | 高 | 74.56 | 57.52 | queue-sample-rows |
| 申请表/第4行/第2格/品类[建筑钢材] | 存在 | 有 | 没有 | queue-sample-rows |
| 申请表/第4行/第3格 | 文字 | 万隆 | 苏州 | queue-sample-rows |
| 申请表/第4行/第3格 | 高 | 74.56 | 57.52 | queue-sample-rows |
| 申请表/第4行/第4格 | 文字 | 2026-11-22 14:30已等待 48 小时 | 2026-11-22 09:30已等待 48 小时 | queue-sample-rows |
| 申请表/第4行/第4格 | 高 | 74.56 | 57.52 | queue-sample-rows |
| 申请表/第4行/第5格 | 文字 | 营业执照的经营范围以销售为主，没有生产、制造 排污登记回执登记的是仓储场所 | — | queue-sample-rows |
| 申请表/第4行/第5格 | 高 | 74.56 | 57.52 | queue-sample-rows |
| 申请表/第4行/第5格/小字 | 存在 | 有 | 没有 | queue-sample-rows |
| 申请表/第4行/第5格/小字#2 | 存在 | 有 | 没有 | queue-sample-rows |
| 申请表/第4行/第6格 | 文字 | 待初审 | 待复核初审 赵启明 | queue-sample-rows |
| 申请表/第4行/第6格 | 高 | 74.56 | 57.52 | queue-sample-rows |
| 申请表/第4行/第6格/标签 | color | rgb(230, 162, 60) | rgb(64, 158, 255) | queue-sample-rows |
| 申请表/第4行/第6格/标签 | borderTopColor | rgb(243, 209, 158) | rgb(160, 207, 255) | queue-sample-rows |
| 申请表/第4行/第6格/标签 | borderRightColor | rgb(243, 209, 158) | rgb(160, 207, 255) | queue-sample-rows |
| 申请表/第4行/第6格/标签 | borderBottomColor | rgb(243, 209, 158) | rgb(160, 207, 255) | queue-sample-rows |
| 申请表/第4行/第6格/标签 | borderLeftColor | rgb(243, 209, 158) | rgb(160, 207, 255) | queue-sample-rows |
| 申请表/第4行/第7格 | 文字 | 初审 | 复核 | queue-sample-rows |
| 申请表/第4行/第7格 | 高 | 74.56 | 57.52 | queue-sample-rows |
| 申请表/第4行/第7格/按钮[初审] | 存在 | 有 | 没有 | queue-sample-rows |
| 申请表/第5行/第1格 | 文字 | 太行钢铁集团有限公司QA-20261122-002 · 首次申请 | 郑州金汇钢铁有限公司QA202611210004 · 首次申请 | queue-sample-rows |
| 申请表/第5行/第2格 | 文字 | 建筑钢材型钢 | 中厚板配套辅材 | queue-sample-rows |
| 申请表/第5行/第2格/品类[建筑钢材] | 存在 | 有 | 没有 | queue-sample-rows |
| 申请表/第5行/第2格/品类[型钢] | 存在 | 有 | 没有 | queue-sample-rows |
| 申请表/第5行/第3格 | 文字 | 太行 | 郑州 | queue-sample-rows |
| 申请表/第5行/第4格 | 文字 | 2026-11-22 10:20已等待 52 小时 | 2026-11-21 09:30已等待 72 小时 | queue-sample-rows |
| 申请表/第5行/第6格 | 文字 | 待复核初审 赵启明 | 待补充初审 赵启明 | queue-sample-rows |
| 申请表/第5行/第6格/标签 | color | rgb(64, 158, 255) | rgb(144, 147, 153) | queue-sample-rows |
| 申请表/第5行/第6格/标签 | borderTopColor | rgb(160, 207, 255) | rgb(200, 201, 204) | queue-sample-rows |
| 申请表/第5行/第6格/标签 | borderRightColor | rgb(160, 207, 255) | rgb(200, 201, 204) | queue-sample-rows |
| 申请表/第5行/第6格/标签 | borderBottomColor | rgb(160, 207, 255) | rgb(200, 201, 204) | queue-sample-rows |
| 申请表/第5行/第6格/标签 | borderLeftColor | rgb(160, 207, 255) | rgb(200, 201, 204) | queue-sample-rows |
| 申请表/第5行/第7格 | 文字 | 复核 | 查看 | queue-sample-rows |
| 申请表/第5行/第7格/按钮[复核] | 存在 | 有 | 没有 | queue-sample-rows |
| 申请表/第6行 | 高 | 77.52 | 57.52 | queue-sample-rows |
| 申请表/第6行/第1格 | 文字 | 华固连接件制造有限公司QA-20261116-004 · 首次申请 | 天津国联钢铁贸易有限公司QA202611150005 · 首次申请 | queue-sample-rows |
| 申请表/第6行/第1格 | 高 | 77.52 | 57.52 | queue-sample-rows |
| 申请表/第6行/第2格 | 文字 | 配套辅材 | 型钢 | queue-sample-rows |
| 申请表/第6行/第2格 | 高 | 77.52 | 57.52 | queue-sample-rows |
| 申请表/第6行/第2格/品类[配套辅材] | 存在 | 有 | 没有 | queue-sample-rows |
| 申请表/第6行/第3格 | 文字 | 华固、HG-LOCK | 天津 | queue-sample-rows |
| 申请表/第6行/第3格 | 高 | 77.52 | 57.52 | queue-sample-rows |
| 申请表/第6行/第4格 | 文字 | 2026-11-16 09:30用时 54 小时 | 2026-11-15 09:30用时 5 小时 | queue-sample-rows |
| 申请表/第6行/第4格 | 高 | 77.52 | 57.52 | queue-sample-rows |
| 申请表/第6行/第5格 | 高 | 77.52 | 57.52 | queue-sample-rows |
| 申请表/第6行/第6格 | 文字 | 已通过初审 赵启明 · 复核 林若彤 | 已驳回初审 赵启明 | queue-sample-rows |
| 申请表/第6行/第6格 | 高 | 77.52 | 57.52 | queue-sample-rows |
| 申请表/第6行/第6格/标签 | color | rgb(103, 194, 58) | rgb(245, 108, 108) | queue-sample-rows |
| 申请表/第6行/第6格/标签 | borderTopColor | rgb(179, 225, 157) | rgb(250, 182, 182) | queue-sample-rows |
| 申请表/第6行/第6格/标签 | borderRightColor | rgb(179, 225, 157) | rgb(250, 182, 182) | queue-sample-rows |
| 申请表/第6行/第6格/标签 | borderBottomColor | rgb(179, 225, 157) | rgb(250, 182, 182) | queue-sample-rows |
| 申请表/第6行/第6格/标签 | borderLeftColor | rgb(179, 225, 157) | rgb(250, 182, 182) | queue-sample-rows |
| 申请表/第6行/第7格 | 高 | 77.52 | 57.52 | queue-sample-rows |
| 申请表/第7行 | 高 | 57.52 | 89 | queue-sample-rows |
| 申请表/第7行/第1格 | 文字 | 浙东金属制品贸易有限公司QA-20261114-009 · 首次申请 | 东岳钢铁集团有限公司QA202609100008 · 首次申请 | queue-sample-rows |
| 申请表/第7行/第1格 | 高 | 57.52 | 89 | queue-sample-rows |
| 申请表/第7行/第2格 | 文字 | 配套辅材 | 建筑钢材热轧板卷中厚板管材型钢不锈钢 | queue-sample-rows |
| 申请表/第7行/第2格 | 高 | 57.52 | 89 | queue-sample-rows |
| 申请表/第7行/第2格/品类[配套辅材] | 存在 | 有 | 没有 | queue-sample-rows |
| 申请表/第7行/第3格 | 文字 | 浙东 | 东岳 | queue-sample-rows |
| 申请表/第7行/第3格 | 高 | 57.52 | 89 | queue-sample-rows |
| 申请表/第7行/第4格 | 文字 | 2026-11-14 16:10用时 41 小时 | 2026-09-10 09:30用时 53 小时 | queue-sample-rows |
| 申请表/第7行/第4格 | 高 | 57.52 | 89 | queue-sample-rows |
| 申请表/第7行/第5格 | 高 | 57.52 | 89 | queue-sample-rows |
| 申请表/第7行/第6格 | 文字 | 已驳回初审 林若彤 | 已通过初审 赵启明 · 复核 林若彤 | queue-sample-rows |
| 申请表/第7行/第6格 | 高 | 57.52 | 89 | queue-sample-rows |
| 申请表/第7行/第6格/标签 | color | rgb(245, 108, 108) | rgb(103, 194, 58) | queue-sample-rows |
| 申请表/第7行/第6格/标签 | borderTopColor | rgb(250, 182, 182) | rgb(179, 225, 157) | queue-sample-rows |
| 申请表/第7行/第6格/标签 | borderRightColor | rgb(250, 182, 182) | rgb(179, 225, 157) | queue-sample-rows |
| 申请表/第7行/第6格/标签 | borderBottomColor | rgb(250, 182, 182) | rgb(179, 225, 157) | queue-sample-rows |
| 申请表/第7行/第6格/标签 | borderLeftColor | rgb(250, 182, 182) | rgb(179, 225, 157) | queue-sample-rows |
| 申请表/第7行/第7格 | 高 | 57.52 | 89 | queue-sample-rows |
| 表下面的说明 | 位置 y | 684.67 | 846.09 | queue-sample-rows |
| 操作记录 | 位置 y | 1062.16 | 1195.58 | queue-sample-rows |
| 操作记录 | 高 | 258 | 729 | records-sample-rows |
| 操作记录/表的位置 | 高 | 194 | 629 | records-sample-rows |
| 操作记录/表 | 高 | 194 | 629 | records-sample-rows |
| 操作记录/行数 | 文字 | 5 | 20 | records-sample-rows |
| 操作记录/第1行/第1格 | 文字 | 2026-11-23 11:05 | 2026-11-24 09:30 | records-sample-rows |
| 操作记录/第1行/第2格 | 文字 | 赵启明 | 企业管理员 | records-sample-rows |
| 操作记录/第1行/第3格 | 文字 | 太行钢铁集团有限公司 · 首次申请 | 佛山安信供应链管理有限公司 · 资格申请 | records-sample-rows |
| 操作记录/第1行/第4格 | 文字 | 初审通过，转复核。依据：排污许可证登记的生产场所与申报一致；商标“太行”注册人为本企业 | 企业提交申请 | records-sample-rows |
| 操作记录/第2行/第1格 | 文字 | 2026-11-20 16:40 | 2026-11-23 11:20 | records-sample-rows |
| 操作记录/第2行/第2格 | 文字 | 林若彤 | 企业管理员 | records-sample-rows |
| 操作记录/第2行/第3格 | 文字 | 中州钢管制造有限公司 · 资格状态 | 潍坊海纳钢铁贸易有限公司 · 资格申请 | records-sample-rows |
| 操作记录/第2行/第4格 | 文字 | 暂停资格。依据：工商登记的经营范围已去掉“制造”，通知企业 10 个工作日内补充材料 | 企业提交申请 | records-sample-rows |
| 操作记录/第3行 | 高 | 49 | 29 | records-sample-rows |
| 操作记录/第3行/第1格 | 文字 | 2026-11-18 15:20 | 2026-11-23 09:30 | records-sample-rows |
| 操作记录/第3行/第1格 | 高 | 49 | 29 | records-sample-rows |
| 操作记录/第3行/第2格 | 文字 | 林若彤 | 企业管理员 | records-sample-rows |
| 操作记录/第3行/第2格 | 高 | 49 | 29 | records-sample-rows |
| 操作记录/第3行/第3格 | 文字 | 华固连接件制造有限公司 · 首次申请 | 南京凯达供应链管理有限公司 · 资格申请 | records-sample-rows |
| 操作记录/第3行/第3格 | 高 | 49 | 29 | records-sample-rows |
| 操作记录/第3行/第4格 | 文字 | 复核通过，资格生效。登记资格品类：配套辅材；关联品牌：华固、HG-LOCK（配套辅材）；有效期至 2027-11-17 | 企业提交申请 | records-sample-rows |
| 操作记录/第3行/第4格 | 高 | 49 | 29 | records-sample-rows |
| 操作记录/第4行/第1格 | 文字 | 2026-11-18 10:05 | 2026-11-22 15:00 | records-sample-rows |
| 操作记录/第4行/第3格 | 文字 | 华固连接件制造有限公司 · 首次申请 | 苏州博远钢铁贸易有限公司 · 资格申请 | records-sample-rows |
| 操作记录/第4行/第4格 | 文字 | 初审通过，转复核 | 初审通过，转复核。依据：排污许可证登记的生产场所与申报一致；商标注册人为本企业 | records-sample-rows |
| 操作记录/第5行/第1格 | 文字 | 2026-11-16 09:20 | 2026-11-22 09:30 | records-sample-rows |
| 操作记录/第5行/第2格 | 文字 | 林若彤 | 企业管理员 | records-sample-rows |
| 操作记录/第5行/第3格 | 文字 | 浙东金属制品贸易有限公司 · 首次申请 | 苏州博远钢铁贸易有限公司 · 资格申请 | records-sample-rows |
| 操作记录/第5行/第4格 | 文字 | 驳回。依据：只做贸易，没有生产场所；质量证明书厂名为其他企业 | 企业提交申请 | records-sample-rows |
| 申请表/第1行/第2格/品类[建筑钢材] | 存在 | 没有 | 有 | queue-sample-rows |
| 申请表/第1行/第2格/品类[热轧板卷] | 存在 | 没有 | 有 | queue-sample-rows |
| 申请表/第2行/第5格/灰字 | 存在 | 没有 | 有 | queue-sample-rows |
| 申请表/第3行/第5格/灰字 | 存在 | 没有 | 有 | queue-sample-rows |
| 申请表/第4行/第2格/品类[管材] | 存在 | 没有 | 有 | queue-sample-rows |
| 申请表/第4行/第5格/灰字 | 存在 | 没有 | 有 | queue-sample-rows |
| 申请表/第4行/第6格/小字 | 存在 | 没有 | 有 | queue-sample-rows |
| 申请表/第4行/第7格/按钮[复核] | 存在 | 没有 | 有 | queue-sample-rows |
| 申请表/第5行/第2格/品类[中厚板] | 存在 | 没有 | 有 | queue-sample-rows |
| 申请表/第5行/第2格/品类[配套辅材] | 存在 | 没有 | 有 | queue-sample-rows |
| 申请表/第5行/第7格/按钮[查看] | 存在 | 没有 | 有 | queue-sample-rows |
| 申请表/第6行/第2格/品类[型钢] | 存在 | 没有 | 有 | queue-sample-rows |
| 申请表/第7行/第2格/品类[建筑钢材] | 存在 | 没有 | 有 | queue-sample-rows |
| 申请表/第7行/第2格/品类[热轧板卷] | 存在 | 没有 | 有 | queue-sample-rows |
| 申请表/第7行/第2格/品类[中厚板] | 存在 | 没有 | 有 | queue-sample-rows |
| 申请表/第7行/第2格/品类[管材] | 存在 | 没有 | 有 | queue-sample-rows |
| 申请表/第7行/第2格/品类[型钢] | 存在 | 没有 | 有 | queue-sample-rows |
| 申请表/第7行/第2格/品类[不锈钢] | 存在 | 没有 | 有 | queue-sample-rows |
| 申请表/第8行 | 存在 | 没有 | 有 | queue-sample-rows |
| 申请表/第8行/第1格 | 存在 | 没有 | 有 | queue-sample-rows |
| 申请表/第8行/第1格/名称 | 存在 | 没有 | 有 | queue-sample-rows |
| 申请表/第8行/第1格/小字 | 存在 | 没有 | 有 | queue-sample-rows |
| 申请表/第8行/第1格/数字 | 存在 | 没有 | 有 | queue-sample-rows |
| 申请表/第8行/第2格 | 存在 | 没有 | 有 | queue-sample-rows |
| 申请表/第8行/第2格/品类[管材] | 存在 | 没有 | 有 | queue-sample-rows |
| 申请表/第8行/第3格 | 存在 | 没有 | 有 | queue-sample-rows |
| 申请表/第8行/第4格 | 存在 | 没有 | 有 | queue-sample-rows |
| 申请表/第8行/第4格/小字 | 存在 | 没有 | 有 | queue-sample-rows |
| 申请表/第8行/第4格/数字 | 存在 | 没有 | 有 | queue-sample-rows |
| 申请表/第8行/第5格 | 存在 | 没有 | 有 | queue-sample-rows |
| 申请表/第8行/第5格/灰字 | 存在 | 没有 | 有 | queue-sample-rows |
| 申请表/第8行/第6格 | 存在 | 没有 | 有 | queue-sample-rows |
| 申请表/第8行/第6格/小字 | 存在 | 没有 | 有 | queue-sample-rows |
| 申请表/第8行/第6格/标签 | 存在 | 没有 | 有 | queue-sample-rows |
| 申请表/第8行/第7格 | 存在 | 没有 | 有 | queue-sample-rows |
| 申请表/第8行/第7格/按钮[查看] | 存在 | 没有 | 有 | queue-sample-rows |
| 申请表/第9行 | 存在 | 没有 | 有 | queue-sample-rows |
| 申请表/第9行/第1格 | 存在 | 没有 | 有 | queue-sample-rows |
| 申请表/第9行/第1格/名称 | 存在 | 没有 | 有 | queue-sample-rows |
| 申请表/第9行/第1格/小字 | 存在 | 没有 | 有 | queue-sample-rows |
| 申请表/第9行/第1格/数字 | 存在 | 没有 | 有 | queue-sample-rows |
| 申请表/第9行/第2格 | 存在 | 没有 | 有 | queue-sample-rows |
| 申请表/第9行/第2格/品类[热轧板卷] | 存在 | 没有 | 有 | queue-sample-rows |
| 申请表/第9行/第3格 | 存在 | 没有 | 有 | queue-sample-rows |
| 申请表/第9行/第4格 | 存在 | 没有 | 有 | queue-sample-rows |
| 申请表/第9行/第4格/小字 | 存在 | 没有 | 有 | queue-sample-rows |
| 申请表/第9行/第4格/数字 | 存在 | 没有 | 有 | queue-sample-rows |
| 申请表/第9行/第5格 | 存在 | 没有 | 有 | queue-sample-rows |
| 申请表/第9行/第5格/灰字 | 存在 | 没有 | 有 | queue-sample-rows |
| 申请表/第9行/第6格 | 存在 | 没有 | 有 | queue-sample-rows |
| 申请表/第9行/第6格/小字 | 存在 | 没有 | 有 | queue-sample-rows |
| 申请表/第9行/第6格/标签 | 存在 | 没有 | 有 | queue-sample-rows |
| 申请表/第9行/第7格 | 存在 | 没有 | 有 | queue-sample-rows |
| 申请表/第9行/第7格/按钮[查看] | 存在 | 没有 | 有 | queue-sample-rows |
| 申请表/第10行 | 存在 | 没有 | 有 | queue-sample-rows |
| 申请表/第10行/第1格 | 存在 | 没有 | 有 | queue-sample-rows |
| 申请表/第10行/第1格/名称 | 存在 | 没有 | 有 | queue-sample-rows |
| 申请表/第10行/第1格/小字 | 存在 | 没有 | 有 | queue-sample-rows |
| 申请表/第10行/第1格/数字 | 存在 | 没有 | 有 | queue-sample-rows |
| 申请表/第10行/第2格 | 存在 | 没有 | 有 | queue-sample-rows |
| 申请表/第10行/第2格/品类[不锈钢] | 存在 | 没有 | 有 | queue-sample-rows |
| 申请表/第10行/第3格 | 存在 | 没有 | 有 | queue-sample-rows |
| 申请表/第10行/第4格 | 存在 | 没有 | 有 | queue-sample-rows |
| 申请表/第10行/第4格/小字 | 存在 | 没有 | 有 | queue-sample-rows |
| 申请表/第10行/第4格/数字 | 存在 | 没有 | 有 | queue-sample-rows |
| 申请表/第10行/第5格 | 存在 | 没有 | 有 | queue-sample-rows |
| 申请表/第10行/第5格/灰字 | 存在 | 没有 | 有 | queue-sample-rows |
| 申请表/第10行/第6格 | 存在 | 没有 | 有 | queue-sample-rows |
| 申请表/第10行/第6格/小字 | 存在 | 没有 | 有 | queue-sample-rows |
| 申请表/第10行/第6格/标签 | 存在 | 没有 | 有 | queue-sample-rows |
| 申请表/第10行/第7格 | 存在 | 没有 | 有 | queue-sample-rows |
| 申请表/第10行/第7格/按钮[查看] | 存在 | 没有 | 有 | queue-sample-rows |
| 操作记录/第6行 | 存在 | 没有 | 有 | records-sample-rows |
| 操作记录/第6行/第1格 | 存在 | 没有 | 有 | records-sample-rows |
| 操作记录/第6行/第1格/数字 | 存在 | 没有 | 有 | records-sample-rows |
| 操作记录/第6行/第2格 | 存在 | 没有 | 有 | records-sample-rows |
| 操作记录/第6行/第3格 | 存在 | 没有 | 有 | records-sample-rows |
| 操作记录/第6行/第4格 | 存在 | 没有 | 有 | records-sample-rows |
| 操作记录/第7行 | 存在 | 没有 | 有 | records-sample-rows |
| 操作记录/第7行/第1格 | 存在 | 没有 | 有 | records-sample-rows |
| 操作记录/第7行/第1格/数字 | 存在 | 没有 | 有 | records-sample-rows |
| 操作记录/第7行/第2格 | 存在 | 没有 | 有 | records-sample-rows |
| 操作记录/第7行/第3格 | 存在 | 没有 | 有 | records-sample-rows |
| 操作记录/第7行/第4格 | 存在 | 没有 | 有 | records-sample-rows |
| 操作记录/第8行 | 存在 | 没有 | 有 | records-sample-rows |
| 操作记录/第8行/第1格 | 存在 | 没有 | 有 | records-sample-rows |
| 操作记录/第8行/第1格/数字 | 存在 | 没有 | 有 | records-sample-rows |
| 操作记录/第8行/第2格 | 存在 | 没有 | 有 | records-sample-rows |
| 操作记录/第8行/第3格 | 存在 | 没有 | 有 | records-sample-rows |
| 操作记录/第8行/第4格 | 存在 | 没有 | 有 | records-sample-rows |
| 操作记录/第9行 | 存在 | 没有 | 有 | records-sample-rows |
| 操作记录/第9行/第1格 | 存在 | 没有 | 有 | records-sample-rows |
| 操作记录/第9行/第1格/数字 | 存在 | 没有 | 有 | records-sample-rows |
| 操作记录/第9行/第2格 | 存在 | 没有 | 有 | records-sample-rows |
| 操作记录/第9行/第3格 | 存在 | 没有 | 有 | records-sample-rows |
| 操作记录/第9行/第4格 | 存在 | 没有 | 有 | records-sample-rows |
| 操作记录/第10行 | 存在 | 没有 | 有 | records-sample-rows |
| 操作记录/第10行/第1格 | 存在 | 没有 | 有 | records-sample-rows |
| 操作记录/第10行/第1格/数字 | 存在 | 没有 | 有 | records-sample-rows |
| 操作记录/第10行/第2格 | 存在 | 没有 | 有 | records-sample-rows |
| 操作记录/第10行/第3格 | 存在 | 没有 | 有 | records-sample-rows |
| 操作记录/第10行/第4格 | 存在 | 没有 | 有 | records-sample-rows |
| 操作记录/第11行 | 存在 | 没有 | 有 | records-sample-rows |
| 操作记录/第11行/第1格 | 存在 | 没有 | 有 | records-sample-rows |
| 操作记录/第11行/第1格/数字 | 存在 | 没有 | 有 | records-sample-rows |
| 操作记录/第11行/第2格 | 存在 | 没有 | 有 | records-sample-rows |
| 操作记录/第11行/第3格 | 存在 | 没有 | 有 | records-sample-rows |
| 操作记录/第11行/第4格 | 存在 | 没有 | 有 | records-sample-rows |
| 操作记录/第12行 | 存在 | 没有 | 有 | records-sample-rows |
| 操作记录/第12行/第1格 | 存在 | 没有 | 有 | records-sample-rows |
| 操作记录/第12行/第1格/数字 | 存在 | 没有 | 有 | records-sample-rows |
| 操作记录/第12行/第2格 | 存在 | 没有 | 有 | records-sample-rows |
| 操作记录/第12行/第3格 | 存在 | 没有 | 有 | records-sample-rows |
| 操作记录/第12行/第4格 | 存在 | 没有 | 有 | records-sample-rows |
| 操作记录/第13行 | 存在 | 没有 | 有 | records-sample-rows |
| 操作记录/第13行/第1格 | 存在 | 没有 | 有 | records-sample-rows |
| 操作记录/第13行/第1格/数字 | 存在 | 没有 | 有 | records-sample-rows |
| 操作记录/第13行/第2格 | 存在 | 没有 | 有 | records-sample-rows |
| 操作记录/第13行/第3格 | 存在 | 没有 | 有 | records-sample-rows |
| 操作记录/第13行/第4格 | 存在 | 没有 | 有 | records-sample-rows |
| 操作记录/第14行 | 存在 | 没有 | 有 | records-sample-rows |
| 操作记录/第14行/第1格 | 存在 | 没有 | 有 | records-sample-rows |
| 操作记录/第14行/第1格/数字 | 存在 | 没有 | 有 | records-sample-rows |
| 操作记录/第14行/第2格 | 存在 | 没有 | 有 | records-sample-rows |
| 操作记录/第14行/第3格 | 存在 | 没有 | 有 | records-sample-rows |
| 操作记录/第14行/第4格 | 存在 | 没有 | 有 | records-sample-rows |
| 操作记录/第15行 | 存在 | 没有 | 有 | records-sample-rows |
| 操作记录/第15行/第1格 | 存在 | 没有 | 有 | records-sample-rows |
| 操作记录/第15行/第1格/数字 | 存在 | 没有 | 有 | records-sample-rows |
| 操作记录/第15行/第2格 | 存在 | 没有 | 有 | records-sample-rows |
| 操作记录/第15行/第3格 | 存在 | 没有 | 有 | records-sample-rows |
| 操作记录/第15行/第4格 | 存在 | 没有 | 有 | records-sample-rows |
| 操作记录/第16行 | 存在 | 没有 | 有 | records-sample-rows |
| 操作记录/第16行/第1格 | 存在 | 没有 | 有 | records-sample-rows |
| 操作记录/第16行/第1格/数字 | 存在 | 没有 | 有 | records-sample-rows |
| 操作记录/第16行/第2格 | 存在 | 没有 | 有 | records-sample-rows |
| 操作记录/第16行/第3格 | 存在 | 没有 | 有 | records-sample-rows |
| 操作记录/第16行/第4格 | 存在 | 没有 | 有 | records-sample-rows |
| 操作记录/第17行 | 存在 | 没有 | 有 | records-sample-rows |
| 操作记录/第17行/第1格 | 存在 | 没有 | 有 | records-sample-rows |
| 操作记录/第17行/第1格/数字 | 存在 | 没有 | 有 | records-sample-rows |
| 操作记录/第17行/第2格 | 存在 | 没有 | 有 | records-sample-rows |
| 操作记录/第17行/第3格 | 存在 | 没有 | 有 | records-sample-rows |
| 操作记录/第17行/第4格 | 存在 | 没有 | 有 | records-sample-rows |
| 操作记录/第18行 | 存在 | 没有 | 有 | records-sample-rows |
| 操作记录/第18行/第1格 | 存在 | 没有 | 有 | records-sample-rows |
| 操作记录/第18行/第1格/数字 | 存在 | 没有 | 有 | records-sample-rows |
| 操作记录/第18行/第2格 | 存在 | 没有 | 有 | records-sample-rows |
| 操作记录/第18行/第3格 | 存在 | 没有 | 有 | records-sample-rows |
| 操作记录/第18行/第4格 | 存在 | 没有 | 有 | records-sample-rows |
| 操作记录/第19行 | 存在 | 没有 | 有 | records-sample-rows |
| 操作记录/第19行/第1格 | 存在 | 没有 | 有 | records-sample-rows |
| 操作记录/第19行/第1格/数字 | 存在 | 没有 | 有 | records-sample-rows |
| 操作记录/第19行/第2格 | 存在 | 没有 | 有 | records-sample-rows |
| 操作记录/第19行/第3格 | 存在 | 没有 | 有 | records-sample-rows |
| 操作记录/第19行/第4格 | 存在 | 没有 | 有 | records-sample-rows |
| 操作记录/第20行 | 存在 | 没有 | 有 | records-sample-rows |
| 操作记录/第20行/第1格 | 存在 | 没有 | 有 | records-sample-rows |
| 操作记录/第20行/第1格/数字 | 存在 | 没有 | 有 | records-sample-rows |
| 操作记录/第20行/第2格 | 存在 | 没有 | 有 | records-sample-rows |
| 操作记录/第20行/第3格 | 存在 | 没有 | 有 | records-sample-rows |
| 操作记录/第20行/第4格 | 存在 | 没有 | 有 | records-sample-rows |
| 操作记录/加载更多一行 | 存在 | 没有 | 有 | records-keyset |
| 操作记录/加载更多 | 存在 | 没有 | 有 | records-keyset |
| 操作记录/加载更多/不可点 | 存在 | 没有 | 有 | records-keyset |

</details>

<details><summary>“到期复核与资格状态”页签：已知差异解释掉的 107 条（点开看）</summary>

| 元素 | 哪一项 | 原型 | 工程 | 归到 |
| --- | --- | --- | --- | --- |
| 页签卡片 | 位置 y | 326.48 | 298.48 | stat-card-numbers |
| 页签卡片 | 高 | 521.52 | 287 | expiry-sample-rows |
| 页签[资格申请]/角标 | 文字 | 5 | 4 | badge-count |
| 资格表 | 位置 y | 120 | 154 | expiry-scope-row |
| 资格表 | 高 | 362.52 | 94 | expiry-sample-rows |
| 资格表/表 | 高 | 362.52 | 94 | expiry-sample-rows |
| 资格表/行数 | 文字 | 5 | 1 | expiry-sample-rows |
| 资格表/第1行/第1格 | 文字 | 瀚阳钢铁集团有限公司付费中 · 在订名额 120 个 | 合肥盛达物贸有限公司付费与在订名额 — | expiry-sample-rows |
| 资格表/第1行/第2格 | 文字 | 建筑钢材热轧板卷 | 不锈钢 | expiry-sample-rows |
| 资格表/第1行/第2格/品类[建筑钢材] | 存在 | 有 | 没有 | expiry-sample-rows |
| 资格表/第1行/第2格/品类[热轧板卷] | 存在 | 有 | 没有 | expiry-sample-rows |
| 资格表/第1行/第3格 | 文字 | 2026-12-09还有 15 天 | 2026-12-29还有 35 天 | expiry-sample-rows |
| 资格表/第1行/第3格/小字 | color | rgb(208, 48, 80) | rgb(178, 94, 0) | expiry-sample-rows |
| 资格表/第1行/第3格/小字 | borderTopColor | rgb(208, 48, 80) | rgb(178, 94, 0) | expiry-sample-rows |
| 资格表/第1行/第3格/小字 | borderRightColor | rgb(208, 48, 80) | rgb(178, 94, 0) | expiry-sample-rows |
| 资格表/第1行/第3格/小字 | borderBottomColor | rgb(208, 48, 80) | rgb(178, 94, 0) | expiry-sample-rows |
| 资格表/第1行/第3格/小字 | borderLeftColor | rgb(208, 48, 80) | rgb(178, 94, 0) | expiry-sample-rows |
| 资格表/第2行 | 存在 | 有 | 没有 | expiry-sample-rows |
| 资格表/第2行/第1格 | 存在 | 有 | 没有 | expiry-sample-rows |
| 资格表/第2行/第1格/名称 | 存在 | 有 | 没有 | expiry-sample-rows |
| 资格表/第2行/第1格/小字 | 存在 | 有 | 没有 | expiry-sample-rows |
| 资格表/第2行/第2格 | 存在 | 有 | 没有 | expiry-sample-rows |
| 资格表/第2行/第2格/品类[中厚板] | 存在 | 有 | 没有 | expiry-sample-rows |
| 资格表/第2行/第2格/品类[型钢] | 存在 | 有 | 没有 | expiry-sample-rows |
| 资格表/第2行/第3格 | 存在 | 有 | 没有 | expiry-sample-rows |
| 资格表/第2行/第3格/小字 | 存在 | 有 | 没有 | expiry-sample-rows |
| 资格表/第2行/第3格/数字 | 存在 | 有 | 没有 | expiry-sample-rows |
| 资格表/第2行/第4格 | 存在 | 有 | 没有 | expiry-sample-rows |
| 资格表/第2行/第4格/小字 | 存在 | 有 | 没有 | expiry-sample-rows |
| 资格表/第2行/第5格 | 存在 | 有 | 没有 | expiry-sample-rows |
| 资格表/第2行/第5格/标签 | 存在 | 有 | 没有 | expiry-sample-rows |
| 资格表/第2行/第6格 | 存在 | 有 | 没有 | expiry-sample-rows |
| 资格表/第2行/第6格/按钮[发起复核] | 存在 | 有 | 没有 | expiry-sample-rows |
| 资格表/第2行/第6格/按钮[暂停资格] | 存在 | 有 | 没有 | expiry-sample-rows |
| 资格表/第3行 | 存在 | 有 | 没有 | expiry-sample-rows |
| 资格表/第3行/第1格 | 存在 | 有 | 没有 | expiry-sample-rows |
| 资格表/第3行/第1格/名称 | 存在 | 有 | 没有 | expiry-sample-rows |
| 资格表/第3行/第1格/小字 | 存在 | 有 | 没有 | expiry-sample-rows |
| 资格表/第3行/第2格 | 存在 | 有 | 没有 | expiry-sample-rows |
| 资格表/第3行/第2格/品类[配套辅材] | 存在 | 有 | 没有 | expiry-sample-rows |
| 资格表/第3行/第3格 | 存在 | 有 | 没有 | expiry-sample-rows |
| 资格表/第3行/第3格/小字 | 存在 | 有 | 没有 | expiry-sample-rows |
| 资格表/第3行/第3格/数字 | 存在 | 有 | 没有 | expiry-sample-rows |
| 资格表/第3行/第4格 | 存在 | 有 | 没有 | expiry-sample-rows |
| 资格表/第3行/第4格/小字 | 存在 | 有 | 没有 | expiry-sample-rows |
| 资格表/第3行/第5格 | 存在 | 有 | 没有 | expiry-sample-rows |
| 资格表/第3行/第5格/标签 | 存在 | 有 | 没有 | expiry-sample-rows |
| 资格表/第3行/第6格 | 存在 | 有 | 没有 | expiry-sample-rows |
| 资格表/第3行/第6格/按钮[发起复核] | 存在 | 有 | 没有 | expiry-sample-rows |
| 资格表/第3行/第6格/按钮[暂停资格] | 存在 | 有 | 没有 | expiry-sample-rows |
| 资格表/第4行 | 存在 | 有 | 没有 | expiry-sample-rows |
| 资格表/第4行/第1格 | 存在 | 有 | 没有 | expiry-sample-rows |
| 资格表/第4行/第1格/名称 | 存在 | 有 | 没有 | expiry-sample-rows |
| 资格表/第4行/第1格/小字 | 存在 | 有 | 没有 | expiry-sample-rows |
| 资格表/第4行/第2格 | 存在 | 有 | 没有 | expiry-sample-rows |
| 资格表/第4行/第2格/品类[建筑钢材] | 存在 | 有 | 没有 | expiry-sample-rows |
| 资格表/第4行/第3格 | 存在 | 有 | 没有 | expiry-sample-rows |
| 资格表/第4行/第3格/小字 | 存在 | 有 | 没有 | expiry-sample-rows |
| 资格表/第4行/第3格/数字 | 存在 | 有 | 没有 | expiry-sample-rows |
| 资格表/第4行/第4格 | 存在 | 有 | 没有 | expiry-sample-rows |
| 资格表/第4行/第4格/灰字 | 存在 | 有 | 没有 | expiry-sample-rows |
| 资格表/第4行/第5格 | 存在 | 有 | 没有 | expiry-sample-rows |
| 资格表/第4行/第5格/标签 | 存在 | 有 | 没有 | expiry-sample-rows |
| 资格表/第4行/第6格 | 存在 | 有 | 没有 | expiry-sample-rows |
| 资格表/第4行/第6格/按钮[发起复核] | 存在 | 有 | 没有 | expiry-sample-rows |
| 资格表/第4行/第6格/按钮[暂停资格] | 存在 | 有 | 没有 | expiry-sample-rows |
| 资格表/第5行 | 存在 | 有 | 没有 | expiry-sample-rows |
| 资格表/第5行/第1格 | 存在 | 有 | 没有 | expiry-sample-rows |
| 资格表/第5行/第1格/名称 | 存在 | 有 | 没有 | expiry-sample-rows |
| 资格表/第5行/第1格/小字 | 存在 | 有 | 没有 | expiry-sample-rows |
| 资格表/第5行/第2格 | 存在 | 有 | 没有 | expiry-sample-rows |
| 资格表/第5行/第2格/品类[管材] | 存在 | 有 | 没有 | expiry-sample-rows |
| 资格表/第5行/第3格 | 存在 | 有 | 没有 | expiry-sample-rows |
| 资格表/第5行/第3格/小字 | 存在 | 有 | 没有 | expiry-sample-rows |
| 资格表/第5行/第3格/数字 | 存在 | 有 | 没有 | expiry-sample-rows |
| 资格表/第5行/第4格 | 存在 | 有 | 没有 | expiry-sample-rows |
| 资格表/第5行/第4格/小字 | 存在 | 有 | 没有 | expiry-sample-rows |
| 资格表/第5行/第5格 | 存在 | 有 | 没有 | expiry-sample-rows |
| 资格表/第5行/第5格/小字 | 存在 | 有 | 没有 | expiry-sample-rows |
| 资格表/第5行/第5格/标签 | 存在 | 有 | 没有 | expiry-sample-rows |
| 资格表/第5行/第6格 | 存在 | 有 | 没有 | expiry-sample-rows |
| 资格表/第5行/第6格/按钮[恢复] | 存在 | 有 | 没有 | expiry-sample-rows |
| 资格表/第5行/第6格/按钮[撤销资格] | 存在 | 有 | 没有 | expiry-sample-rows |
| 表下面的说明 | 位置 y | 490.52 | 256 | expiry-sample-rows |
| 范围一行 | 存在 | 没有 | 有 | expiry-scope-row |
| 范围 | 存在 | 没有 | 有 | expiry-scope-row |
| 范围[快到期] | 存在 | 没有 | 有 | expiry-scope-row |
| 范围[快到期]/按钮面 | 存在 | 没有 | 有 | expiry-scope-row |
| 范围[快到期]/选中 | 存在 | 没有 | 有 | expiry-scope-row |
| 范围[快到期]/不可点 | 存在 | 没有 | 有 | expiry-scope-row |
| 范围[全部有效] | 存在 | 没有 | 有 | expiry-scope-row |
| 范围[全部有效]/按钮面 | 存在 | 没有 | 有 | expiry-scope-row |
| 范围[全部有效]/选中 | 存在 | 没有 | 有 | expiry-scope-row |
| 范围[全部有效]/不可点 | 存在 | 没有 | 有 | expiry-scope-row |
| 范围[已暂停] | 存在 | 没有 | 有 | expiry-scope-row |
| 范围[已暂停]/按钮面 | 存在 | 没有 | 有 | expiry-scope-row |
| 范围[已暂停]/选中 | 存在 | 没有 | 有 | expiry-scope-row |
| 范围[已暂停]/不可点 | 存在 | 没有 | 有 | expiry-scope-row |
| 范围[已到期] | 存在 | 没有 | 有 | expiry-scope-row |
| 范围[已到期]/按钮面 | 存在 | 没有 | 有 | expiry-scope-row |
| 范围[已到期]/选中 | 存在 | 没有 | 有 | expiry-scope-row |
| 范围[已到期]/不可点 | 存在 | 没有 | 有 | expiry-scope-row |
| 范围[已撤销] | 存在 | 没有 | 有 | expiry-scope-row |
| 范围[已撤销]/按钮面 | 存在 | 没有 | 有 | expiry-scope-row |
| 范围[已撤销]/选中 | 存在 | 没有 | 有 | expiry-scope-row |
| 范围[已撤销]/不可点 | 存在 | 没有 | 有 | expiry-scope-row |
| 资格表/第1行/第2格/品类[不锈钢] | 存在 | 没有 | 有 | expiry-sample-rows |

</details>

<details><summary>“按资格品类统计”页签：已知差异解释掉的 266 条（点开看）</summary>

| 元素 | 哪一项 | 原型 | 工程 | 归到 |
| --- | --- | --- | --- | --- |
| 页签卡片 | 位置 y | 326.48 | 298.48 | stat-card-numbers |
| 页签卡片 | 高 | 615 | 623 | stat-foot-text |
| 页签[资格申请]/角标 | 文字 | 5 | 4 | badge-count |
| 上面的说明 | 高 | 20 | 14 | stat-sample-mark |
| 上面的说明/示例数据的标记 | 存在 | 有 | 没有 | stat-sample-mark |
| 统计表 | 位置 y | 96 | 90 | stat-sample-mark |
| 统计表/表头[资格品类] | 宽 | 117.22 | 133.77 | stat-sample-numbers |
| 统计表/表头[计量] | 宽 | 83.14 | 94.88 | stat-sample-numbers |
| 统计表/表头[申请量] | 宽 | 81.78 | 93.33 | stat-sample-numbers |
| 统计表/表头[通过] | 宽 | 64.06 | 73.09 | stat-sample-numbers |
| 统计表/表头[驳回] | 宽 | 64.06 | 73.09 | stat-sample-numbers |
| 统计表/表头[在审] | 宽 | 64.06 | 73.09 | stat-sample-numbers |
| 统计表/表头[通过率] | 宽 | 81.78 | 101.25 | stat-sample-numbers |
| 统计表/表头[平均在审时长] | 宽 | 134.94 | 153.98 | stat-sample-numbers |
| 统计表/表头[驳回的主要原因] | 宽 | 453.95 | 174.31 | stat-sample-numbers |
| 统计表/第1行/第1格 | 宽 | 117.22 | 133.77 | stat-sample-numbers |
| 统计表/第1行/第2格 | 宽 | 83.14 | 94.88 | stat-sample-numbers |
| 统计表/第1行/第3格 | 文字 | 37 | 2 | stat-sample-numbers |
| 统计表/第1行/第3格 | 宽 | 81.78 | 93.33 | stat-sample-numbers |
| 统计表/第1行/第4格 | 文字 | 32 | 1 | stat-sample-numbers |
| 统计表/第1行/第4格 | 宽 | 64.06 | 73.09 | stat-sample-numbers |
| 统计表/第1行/第5格 | 文字 | 2 | 0 | stat-sample-numbers |
| 统计表/第1行/第5格 | 宽 | 64.06 | 73.09 | stat-sample-numbers |
| 统计表/第1行/第6格 | 文字 | 3 | 1 | stat-sample-numbers |
| 统计表/第1行/第6格 | 宽 | 64.06 | 73.09 | stat-sample-numbers |
| 统计表/第1行/第7格 | 文字 | 94.1% | 100.0% | stat-sample-numbers |
| 统计表/第1行/第7格 | 宽 | 81.78 | 101.25 | stat-sample-numbers |
| 统计表/第1行/第8格 | 文字 | 38 小时 | 7.5 小时 | stat-sample-numbers |
| 统计表/第1行/第8格 | 宽 | 134.94 | 153.98 | stat-sample-numbers |
| 统计表/第1行/第9格 | 文字 | 经营范围以销售为主 | 1 | stat-reject-reasons |
| 统计表/第1行/第9格 | 宽 | 453.95 | 174.2 | stat-sample-numbers |
| 统计表/第1行/第9格 | color | rgb(122, 134, 153) | rgb(31, 45, 61) | stat-qualified-column |
| 统计表/第1行/第9格 | fontFamily | "PingFang SC", "Microsoft YaHei", "Noto Sans CJK SC", "Sourc… | "DIN Alternate", "Helvetica Neue", Arial, "PingFang SC", "Mi… | stat-qualified-column |
| 统计表/第1行/第9格 | fontSize | 12px | 13px | stat-qualified-column |
| 统计表/第1行/第9格 | textAlign | left | right | stat-qualified-column |
| 统计表/第2行/第1格 | 宽 | 117.22 | 133.77 | stat-sample-numbers |
| 统计表/第2行/第2格 | 宽 | 83.14 | 94.88 | stat-sample-numbers |
| 统计表/第2行/第3格 | 文字 | 22 | 3 | stat-sample-numbers |
| 统计表/第2行/第3格 | 宽 | 81.78 | 93.33 | stat-sample-numbers |
| 统计表/第2行/第4格 | 文字 | 20 | 2 | stat-sample-numbers |
| 统计表/第2行/第4格 | 宽 | 64.06 | 73.09 | stat-sample-numbers |
| 统计表/第2行/第5格 | 文字 | 1 | 0 | stat-sample-numbers |
| 统计表/第2行/第5格 | 宽 | 64.06 | 73.09 | stat-sample-numbers |
| 统计表/第2行/第6格 | 宽 | 64.06 | 73.09 | stat-sample-numbers |
| 统计表/第2行/第7格 | 文字 | 95.2% | 100.0% | stat-sample-numbers |
| 统计表/第2行/第7格 | 宽 | 81.78 | 101.25 | stat-sample-numbers |
| 统计表/第2行/第8格 | 文字 | 41 小时 | 7.5 小时 | stat-sample-numbers |
| 统计表/第2行/第8格 | 宽 | 134.94 | 153.98 | stat-sample-numbers |
| 统计表/第2行/第9格 | 文字 | — | 2 | stat-qualified-column |
| 统计表/第2行/第9格 | 宽 | 453.95 | 174.2 | stat-sample-numbers |
| 统计表/第2行/第9格 | color | rgb(122, 134, 153) | rgb(31, 45, 61) | stat-qualified-column |
| 统计表/第2行/第9格 | fontFamily | "PingFang SC", "Microsoft YaHei", "Noto Sans CJK SC", "Sourc… | "DIN Alternate", "Helvetica Neue", Arial, "PingFang SC", "Mi… | stat-qualified-column |
| 统计表/第2行/第9格 | fontSize | 12px | 13px | stat-qualified-column |
| 统计表/第2行/第9格 | textAlign | left | right | stat-qualified-column |
| 统计表/第3行/第1格 | 宽 | 117.22 | 133.77 | stat-sample-numbers |
| 统计表/第3行/第2格 | 宽 | 83.14 | 94.88 | stat-sample-numbers |
| 统计表/第3行/第3格 | 文字 | 17 | 3 | stat-sample-numbers |
| 统计表/第3行/第3格 | 宽 | 81.78 | 93.33 | stat-sample-numbers |
| 统计表/第3行/第4格 | 文字 | 15 | 1 | stat-sample-numbers |
| 统计表/第3行/第4格 | 宽 | 64.06 | 73.09 | stat-sample-numbers |
| 统计表/第3行/第5格 | 文字 | 1 | 0 | stat-sample-numbers |
| 统计表/第3行/第5格 | 宽 | 64.06 | 73.09 | stat-sample-numbers |
| 统计表/第3行/第6格 | 文字 | 1 | 2 | stat-sample-numbers |
| 统计表/第3行/第6格 | 宽 | 64.06 | 73.09 | stat-sample-numbers |
| 统计表/第3行/第7格 | 文字 | 93.8% | 100.0% | stat-sample-numbers |
| 统计表/第3行/第7格 | 宽 | 81.78 | 101.25 | stat-sample-numbers |
| 统计表/第3行/第8格 | 文字 | 40 小时 | 7.5 小时 | stat-sample-numbers |
| 统计表/第3行/第8格 | 宽 | 134.94 | 153.98 | stat-sample-numbers |
| 统计表/第3行/第9格 | 文字 | — | 1 | stat-qualified-column |
| 统计表/第3行/第9格 | 宽 | 453.95 | 174.2 | stat-sample-numbers |
| 统计表/第3行/第9格 | color | rgb(122, 134, 153) | rgb(31, 45, 61) | stat-qualified-column |
| 统计表/第3行/第9格 | fontFamily | "PingFang SC", "Microsoft YaHei", "Noto Sans CJK SC", "Sourc… | "DIN Alternate", "Helvetica Neue", Arial, "PingFang SC", "Mi… | stat-qualified-column |
| 统计表/第3行/第9格 | fontSize | 12px | 13px | stat-qualified-column |
| 统计表/第3行/第9格 | textAlign | left | right | stat-qualified-column |
| 统计表/第4行/第1格 | 宽 | 117.22 | 133.77 | stat-sample-numbers |
| 统计表/第4行/第2格 | 宽 | 83.14 | 94.88 | stat-sample-numbers |
| 统计表/第4行/第3格 | 文字 | 12 | 0 | stat-sample-numbers |
| 统计表/第4行/第3格 | 宽 | 81.78 | 93.33 | stat-sample-numbers |
| 统计表/第4行/第4格 | 文字 | 11 | 0 | stat-sample-numbers |
| 统计表/第4行/第4格 | 宽 | 64.06 | 73.09 | stat-sample-numbers |
| 统计表/第4行/第5格 | 文字 | 1 | 0 | stat-sample-numbers |
| 统计表/第4行/第5格 | 宽 | 64.06 | 73.09 | stat-sample-numbers |
| 统计表/第4行/第6格 | 宽 | 64.06 | 73.09 | stat-sample-numbers |
| 统计表/第4行/第7格 | 文字 | 91.7% | — | stat-sample-numbers |
| 统计表/第4行/第7格 | 宽 | 81.78 | 101.25 | stat-sample-numbers |
| 统计表/第4行/第8格 | 文字 | 44 小时 | — | stat-sample-numbers |
| 统计表/第4行/第8格 | 宽 | 134.94 | 153.98 | stat-sample-numbers |
| 统计表/第4行/第9格 | 文字 | — | 0 | stat-qualified-column |
| 统计表/第4行/第9格 | 宽 | 453.95 | 174.2 | stat-sample-numbers |
| 统计表/第4行/第9格 | color | rgb(122, 134, 153) | rgb(31, 45, 61) | stat-qualified-column |
| 统计表/第4行/第9格 | fontFamily | "PingFang SC", "Microsoft YaHei", "Noto Sans CJK SC", "Sourc… | "DIN Alternate", "Helvetica Neue", Arial, "PingFang SC", "Mi… | stat-qualified-column |
| 统计表/第4行/第9格 | fontSize | 12px | 13px | stat-qualified-column |
| 统计表/第4行/第9格 | textAlign | left | right | stat-qualified-column |
| 统计表/第5行/第1格 | 宽 | 117.22 | 133.77 | stat-sample-numbers |
| 统计表/第5行/第2格 | 宽 | 83.14 | 94.88 | stat-sample-numbers |
| 统计表/第5行/第3格 | 文字 | 19 | 3 | stat-sample-numbers |
| 统计表/第5行/第3格 | 宽 | 81.78 | 93.33 | stat-sample-numbers |
| 统计表/第5行/第4格 | 文字 | 16 | 2 | stat-sample-numbers |
| 统计表/第5行/第4格 | 宽 | 64.06 | 73.09 | stat-sample-numbers |
| 统计表/第5行/第5格 | 文字 | 2 | 0 | stat-sample-numbers |
| 统计表/第5行/第5格 | 宽 | 64.06 | 73.09 | stat-sample-numbers |
| 统计表/第5行/第6格 | 宽 | 64.06 | 73.09 | stat-sample-numbers |
| 统计表/第5行/第7格 | 文字 | 88.9% | 100.0% | stat-sample-numbers |
| 统计表/第5行/第7格 | 宽 | 81.78 | 101.25 | stat-sample-numbers |
| 统计表/第5行/第8格 | 文字 | 46 小时 | 7.5 小时 | stat-sample-numbers |
| 统计表/第5行/第8格 | 宽 | 134.94 | 153.98 | stat-sample-numbers |
| 统计表/第5行/第9格 | 文字 | 加工配送企业，无生产场所 | 1 | stat-reject-reasons |
| 统计表/第5行/第9格 | 宽 | 453.95 | 174.2 | stat-sample-numbers |
| 统计表/第5行/第9格 | color | rgb(122, 134, 153) | rgb(31, 45, 61) | stat-qualified-column |
| 统计表/第5行/第9格 | fontFamily | "PingFang SC", "Microsoft YaHei", "Noto Sans CJK SC", "Sourc… | "DIN Alternate", "Helvetica Neue", Arial, "PingFang SC", "Mi… | stat-qualified-column |
| 统计表/第5行/第9格 | fontSize | 12px | 13px | stat-qualified-column |
| 统计表/第5行/第9格 | textAlign | left | right | stat-qualified-column |
| 统计表/第6行/第1格 | 宽 | 117.22 | 133.77 | stat-sample-numbers |
| 统计表/第6行/第2格 | 宽 | 83.14 | 94.88 | stat-sample-numbers |
| 统计表/第6行/第3格 | 文字 | 16 | 2 | stat-sample-numbers |
| 统计表/第6行/第3格 | 宽 | 81.78 | 93.33 | stat-sample-numbers |
| 统计表/第6行/第4格 | 文字 | 13 | 1 | stat-sample-numbers |
| 统计表/第6行/第4格 | 宽 | 64.06 | 73.09 | stat-sample-numbers |
| 统计表/第6行/第5格 | 宽 | 64.06 | 73.09 | stat-sample-numbers |
| 统计表/第6行/第6格 | 文字 | 2 | 0 | stat-sample-numbers |
| 统计表/第6行/第6格 | 宽 | 64.06 | 73.09 | stat-sample-numbers |
| 统计表/第6行/第7格 | 文字 | 92.9% | 50.0% | stat-sample-numbers |
| 统计表/第6行/第7格 | 宽 | 81.78 | 101.25 | stat-sample-numbers |
| 统计表/第6行/第8格 | 文字 | 43 小时 | 7.5 小时 | stat-sample-numbers |
| 统计表/第6行/第8格 | 宽 | 134.94 | 153.98 | stat-sample-numbers |
| 统计表/第6行/第9格 | 文字 | — | 1 | stat-qualified-column |
| 统计表/第6行/第9格 | 宽 | 453.95 | 174.2 | stat-sample-numbers |
| 统计表/第6行/第9格 | color | rgb(122, 134, 153) | rgb(31, 45, 61) | stat-qualified-column |
| 统计表/第6行/第9格 | fontFamily | "PingFang SC", "Microsoft YaHei", "Noto Sans CJK SC", "Sourc… | "DIN Alternate", "Helvetica Neue", Arial, "PingFang SC", "Mi… | stat-qualified-column |
| 统计表/第6行/第9格 | fontSize | 12px | 13px | stat-qualified-column |
| 统计表/第6行/第9格 | textAlign | left | right | stat-qualified-column |
| 统计表/第7行/第1格 | 宽 | 117.22 | 133.77 | stat-sample-numbers |
| 统计表/第7行/第2格 | 宽 | 83.14 | 94.88 | stat-sample-numbers |
| 统计表/第7行/第3格 | 文字 | 9 | 0 | stat-sample-numbers |
| 统计表/第7行/第3格 | 宽 | 81.78 | 93.33 | stat-sample-numbers |
| 统计表/第7行/第4格 | 文字 | 8 | 0 | stat-sample-numbers |
| 统计表/第7行/第4格 | 宽 | 64.06 | 73.09 | stat-sample-numbers |
| 统计表/第7行/第5格 | 文字 | 1 | 0 | stat-sample-numbers |
| 统计表/第7行/第5格 | 宽 | 64.06 | 73.09 | stat-sample-numbers |
| 统计表/第7行/第6格 | 宽 | 64.06 | 73.09 | stat-sample-numbers |
| 统计表/第7行/第7格 | 文字 | 88.9% | — | stat-sample-numbers |
| 统计表/第7行/第7格 | 宽 | 81.78 | 101.25 | stat-sample-numbers |
| 统计表/第7行/第8格 | 文字 | 52 小时 | — | stat-sample-numbers |
| 统计表/第7行/第8格 | 宽 | 134.94 | 153.98 | stat-sample-numbers |
| 统计表/第7行/第9格 | 文字 | 品牌归属材料不全 | 0 | stat-reject-reasons |
| 统计表/第7行/第9格 | 宽 | 453.95 | 174.2 | stat-sample-numbers |
| 统计表/第7行/第9格 | color | rgb(122, 134, 153) | rgb(31, 45, 61) | stat-qualified-column |
| 统计表/第7行/第9格 | fontFamily | "PingFang SC", "Microsoft YaHei", "Noto Sans CJK SC", "Sourc… | "DIN Alternate", "Helvetica Neue", Arial, "PingFang SC", "Mi… | stat-qualified-column |
| 统计表/第7行/第9格 | fontSize | 12px | 13px | stat-qualified-column |
| 统计表/第7行/第9格 | textAlign | left | right | stat-qualified-column |
| 统计表/第8行/第1格 | 宽 | 117.22 | 133.77 | stat-sample-numbers |
| 统计表/第8行/第2格 | 宽 | 83.14 | 94.88 | stat-sample-numbers |
| 统计表/第8行/第3格 | 文字 | 8 | 2 | stat-sample-numbers |
| 统计表/第8行/第3格 | 宽 | 81.78 | 93.33 | stat-sample-numbers |
| 统计表/第8行/第4格 | 文字 | 6 | 2 | stat-sample-numbers |
| 统计表/第8行/第4格 | 宽 | 64.06 | 73.09 | stat-sample-numbers |
| 统计表/第8行/第5格 | 文字 | 1 | 0 | stat-sample-numbers |
| 统计表/第8行/第5格 | 宽 | 64.06 | 73.09 | stat-sample-numbers |
| 统计表/第8行/第6格 | 文字 | 1 | 0 | stat-sample-numbers |
| 统计表/第8行/第6格 | 宽 | 64.06 | 73.09 | stat-sample-numbers |
| 统计表/第8行/第7格 | 文字 | 85.7% | 100.0% | stat-sample-numbers |
| 统计表/第8行/第7格 | 宽 | 81.78 | 101.25 | stat-sample-numbers |
| 统计表/第8行/第8格 | 文字 | 55 小时 | 7.5 小时 | stat-sample-numbers |
| 统计表/第8行/第8格 | 宽 | 134.94 | 153.98 | stat-sample-numbers |
| 统计表/第8行/第9格 | 文字 | 品牌归属材料不全 | 2 | stat-reject-reasons |
| 统计表/第8行/第9格 | 宽 | 453.95 | 174.2 | stat-sample-numbers |
| 统计表/第8行/第9格 | color | rgb(122, 134, 153) | rgb(31, 45, 61) | stat-qualified-column |
| 统计表/第8行/第9格 | fontFamily | "PingFang SC", "Microsoft YaHei", "Noto Sans CJK SC", "Sourc… | "DIN Alternate", "Helvetica Neue", Arial, "PingFang SC", "Mi… | stat-qualified-column |
| 统计表/第8行/第9格 | fontSize | 12px | 13px | stat-qualified-column |
| 统计表/第8行/第9格 | textAlign | left | right | stat-qualified-column |
| 统计表/第9行/第1格 | 宽 | 117.22 | 133.77 | stat-sample-numbers |
| 统计表/第9行/第2格 | 宽 | 83.14 | 94.88 | stat-sample-numbers |
| 统计表/第9行/第3格 | 文字 | 30 | 2 | stat-sample-numbers |
| 统计表/第9行/第3格 | 宽 | 81.78 | 93.33 | stat-sample-numbers |
| 统计表/第9行/第4格 | 文字 | 19 | 0 | stat-sample-numbers |
| 统计表/第9行/第4格 | 宽 | 64.06 | 73.09 | stat-sample-numbers |
| 统计表/第9行/第5格 | 文字 | 8 | 0 | stat-sample-numbers |
| 统计表/第9行/第5格 | 宽 | 64.06 | 73.09 | stat-sample-numbers |
| 统计表/第9行/第6格 | 文字 | 3 | 2 | stat-sample-numbers |
| 统计表/第9行/第6格 | 宽 | 64.06 | 73.09 | stat-sample-numbers |
| 统计表/第9行/第7格 | 文字 | 70.4% | — | stat-sample-numbers |
| 统计表/第9行/第7格 | 宽 | 81.78 | 101.25 | stat-sample-numbers |
| 统计表/第9行/第8格 | 文字 | 57 小时 | — | stat-sample-numbers |
| 统计表/第9行/第8格 | 宽 | 134.94 | 153.98 | stat-sample-numbers |
| 统计表/第9行/第9格 | 文字 | 只做贸易；没有生产场所的品牌方；品牌已关联到其他主体 | 0 | stat-reject-reasons |
| 统计表/第9行/第9格 | 宽 | 453.95 | 174.2 | stat-sample-numbers |
| 统计表/第9行/第9格 | color | rgb(122, 134, 153) | rgb(31, 45, 61) | stat-qualified-column |
| 统计表/第9行/第9格 | fontFamily | "PingFang SC", "Microsoft YaHei", "Noto Sans CJK SC", "Sourc… | "DIN Alternate", "Helvetica Neue", Arial, "PingFang SC", "Mi… | stat-qualified-column |
| 统计表/第9行/第9格 | fontSize | 12px | 13px | stat-qualified-column |
| 统计表/第9行/第9格 | textAlign | left | right | stat-qualified-column |
| 统计表/第10行/第1格 | 宽 | 117.22 | 133.77 | stat-sample-numbers |
| 统计表/第10行/第2格 | 宽 | 83.14 | 94.88 | stat-sample-numbers |
| 统计表/第10行/第3格 | 文字 | 99 | 9 | stat-sample-numbers |
| 统计表/第10行/第3格 | 宽 | 81.78 | 93.33 | stat-sample-numbers |
| 统计表/第10行/第4格 | 文字 | 88 | 4 | stat-sample-numbers |
| 统计表/第10行/第4格 | 宽 | 64.06 | 73.09 | stat-sample-numbers |
| 统计表/第10行/第5格 | 文字 | 8 | 1 | stat-sample-numbers |
| 统计表/第10行/第5格 | 宽 | 64.06 | 73.09 | stat-sample-numbers |
| 统计表/第10行/第6格 | 文字 | 3 | 4 | stat-sample-numbers |
| 统计表/第10行/第6格 | 宽 | 64.06 | 73.09 | stat-sample-numbers |
| 统计表/第10行/第7格 | 文字 | 91.7% | 80.0% | stat-sample-numbers |
| 统计表/第10行/第7格 | 宽 | 81.78 | 101.25 | stat-sample-numbers |
| 统计表/第10行/第8格 | 文字 | 42 小时 | 7.5 小时 | stat-sample-numbers |
| 统计表/第10行/第8格 | 宽 | 134.94 | 153.98 | stat-sample-numbers |
| 统计表/第10行/第9格 | 文字 | （空） | 3 | stat-reject-reasons |
| 统计表/第10行/第9格 | 宽 | 453.95 | 174.2 | stat-sample-numbers |
| 统计表/第10行/第9格 | color | rgb(122, 134, 153) | rgb(31, 45, 61) | stat-qualified-column |
| 统计表/第10行/第9格 | fontFamily | "PingFang SC", "Microsoft YaHei", "Noto Sans CJK SC", "Sourc… | "DIN Alternate", "Helvetica Neue", Arial, "PingFang SC", "Mi… | stat-qualified-column |
| 统计表/第10行/第9格 | fontSize | 12px | 13px | stat-qualified-column |
| 统计表/第10行/第9格 | textAlign | left | right | stat-qualified-column |
| 统计表/第11行/第1格 | 宽 | 117.22 | 133.77 | stat-sample-numbers |
| 统计表/第11行/第2格 | 宽 | 83.14 | 94.88 | stat-sample-numbers |
| 统计表/第11行/第3格 | 文字 | 30 | 2 | stat-sample-numbers |
| 统计表/第11行/第3格 | 宽 | 81.78 | 93.33 | stat-sample-numbers |
| 统计表/第11行/第4格 | 文字 | 19 | 0 | stat-sample-numbers |
| 统计表/第11行/第4格 | 宽 | 64.06 | 73.09 | stat-sample-numbers |
| 统计表/第11行/第5格 | 文字 | 8 | 0 | stat-sample-numbers |
| 统计表/第11行/第5格 | 宽 | 64.06 | 73.09 | stat-sample-numbers |
| 统计表/第11行/第6格 | 文字 | 3 | 2 | stat-sample-numbers |
| 统计表/第11行/第6格 | 宽 | 64.06 | 73.09 | stat-sample-numbers |
| 统计表/第11行/第7格 | 文字 | 70.4% | — | stat-sample-numbers |
| 统计表/第11行/第7格 | 宽 | 81.78 | 101.25 | stat-sample-numbers |
| 统计表/第11行/第8格 | 文字 | 57 小时 | — | stat-sample-numbers |
| 统计表/第11行/第8格 | 宽 | 134.94 | 153.98 | stat-sample-numbers |
| 统计表/第11行/第9格 | 文字 | （空） | 0 | stat-reject-reasons |
| 统计表/第11行/第9格 | 宽 | 453.95 | 174.2 | stat-sample-numbers |
| 统计表/第11行/第9格 | color | rgb(122, 134, 153) | rgb(31, 45, 61) | stat-qualified-column |
| 统计表/第11行/第9格 | fontFamily | "PingFang SC", "Microsoft YaHei", "Noto Sans CJK SC", "Sourc… | "DIN Alternate", "Helvetica Neue", Arial, "PingFang SC", "Mi… | stat-qualified-column |
| 统计表/第11行/第9格 | fontSize | 12px | 13px | stat-qualified-column |
| 统计表/第11行/第9格 | textAlign | left | right | stat-qualified-column |
| 统计表/第12行/第1格 | 宽 | 117.22 | 133.77 | stat-sample-numbers |
| 统计表/第12行/第2格 | 宽 | 83.14 | 94.88 | stat-sample-numbers |
| 统计表/第12行/第3格 | 文字 | 126 | — | stat-grand-total |
| 统计表/第12行/第3格 | 宽 | 81.78 | 93.33 | stat-sample-numbers |
| 统计表/第12行/第4格 | 文字 | 105 | — | stat-grand-total |
| 统计表/第12行/第4格 | 宽 | 64.06 | 73.09 | stat-sample-numbers |
| 统计表/第12行/第5格 | 文字 | 16 | — | stat-grand-total |
| 统计表/第12行/第5格 | 宽 | 64.06 | 73.09 | stat-sample-numbers |
| 统计表/第12行/第6格 | 文字 | 5 | — | stat-grand-total |
| 统计表/第12行/第6格 | 宽 | 64.06 | 73.09 | stat-sample-numbers |
| 统计表/第12行/第7格 | 文字 | 86.8% | — | stat-grand-total |
| 统计表/第12行/第7格 | 宽 | 81.78 | 101.25 | stat-sample-numbers |
| 统计表/第12行/第8格 | 文字 | 45 小时 | — | stat-grand-total |
| 统计表/第12行/第8格 | 宽 | 134.94 | 153.98 | stat-sample-numbers |
| 统计表/第12行/第9格 | 文字 | 按申请份数去重 | — | stat-grand-total |
| 统计表/第12行/第9格 | 宽 | 453.95 | 174.2 | stat-sample-numbers |
| 统计表/第12行/第9格 | color | rgb(122, 134, 153) | rgb(31, 45, 61) | stat-qualified-column |
| 统计表/第12行/第9格 | fontFamily | "PingFang SC", "Microsoft YaHei", "Noto Sans CJK SC", "Sourc… | "DIN Alternate", "Helvetica Neue", Arial, "PingFang SC", "Mi… | stat-qualified-column |
| 统计表/第12行/第9格 | fontSize | 12px | 13px | stat-qualified-column |
| 统计表/第12行/第9格 | textAlign | left | right | stat-qualified-column |
| 下面的说明 | 位置 y | 584 | 578 | stat-sample-mark |
| 下面的说明 | 高 | 14 | 28 | stat-foot-text |
| 下面的说明/文字 | 文字 | “钢材小计”“非钢材小计”按申请份数去重后统计，所以不等于各品类之和。非钢材品类的驳回率偏高，多为只做贸易的企业或没有生… | “钢材小计”“非钢材小计”按申请份数去重后统计，所以不等于各品类之和。“取得资格的厂家”是现在资格有效、登记了这个大类的… | stat-foot-text |
| 统计表/表头[取得资格的厂家] | 存在 | 没有 | 有 | stat-qualified-column |
| 统计表/第1行/第10格 | 存在 | 没有 | 有 | stat-qualified-column |
| 统计表/第2行/第10格 | 存在 | 没有 | 有 | stat-qualified-column |
| 统计表/第3行/第10格 | 存在 | 没有 | 有 | stat-qualified-column |
| 统计表/第4行/第10格 | 存在 | 没有 | 有 | stat-qualified-column |
| 统计表/第5行/第10格 | 存在 | 没有 | 有 | stat-qualified-column |
| 统计表/第6行/第10格 | 存在 | 没有 | 有 | stat-qualified-column |
| 统计表/第7行/第10格 | 存在 | 没有 | 有 | stat-qualified-column |
| 统计表/第8行/第10格 | 存在 | 没有 | 有 | stat-qualified-column |
| 统计表/第9行/第10格 | 存在 | 没有 | 有 | stat-qualified-column |
| 统计表/第10行/第10格 | 存在 | 没有 | 有 | stat-qualified-column |
| 统计表/第11行/第10格 | 存在 | 没有 | 有 | stat-qualified-column |
| 统计表/第12行/第10格 | 存在 | 没有 | 有 | stat-qualified-column |

</details>

<details><summary>“材料清单配置”页签：已知差异解释掉的 23 条（点开看）</summary>

| 元素 | 哪一项 | 原型 | 工程 | 归到 |
| --- | --- | --- | --- | --- |
| 页签卡片 | 位置 y | 326.48 | 298.48 | stat-card-numbers |
| 页签[资格申请]/角标 | 文字 | 5 | 4 | badge-count |
| 清单/第2行/第3格 | 文字 | 同组任选其一 | 同组任选其一生产能力的证明 | checklist-group-name |
| 清单/第2行/第3格 | 位置 y | 14 | 7 | checklist-group-name |
| 清单/第2行/第3格 | 高 | 15 | 29 | checklist-group-name |
| 清单/第3行/第3格 | 文字 | 同组任选其一 | 同组任选其一生产能力的证明 | checklist-group-name |
| 清单/第3行/第3格 | 位置 y | 14 | 7 | checklist-group-name |
| 清单/第3行/第3格 | 高 | 15 | 29 | checklist-group-name |
| 清单/第4行/第3格 | 文字 | 同组任选其一 | 同组任选其一生产能力的证明 | checklist-group-name |
| 清单/第4行/第3格 | 位置 y | 14 | 7 | checklist-group-name |
| 清单/第4行/第3格 | 高 | 15 | 29 | checklist-group-name |
| 清单/第5行/第3格 | 文字 | 同组任选其一 | 同组任选其一自有品牌的证明 | checklist-group-name |
| 清单/第5行/第3格 | 位置 y | 14 | 7 | checklist-group-name |
| 清单/第5行/第3格 | 高 | 15 | 29 | checklist-group-name |
| 清单/第6行/第3格 | 文字 | 同组任选其一 | 同组任选其一自有品牌的证明 | checklist-group-name |
| 清单/第6行/第3格 | 位置 y | 14 | 7 | checklist-group-name |
| 清单/第6行/第3格 | 高 | 15 | 29 | checklist-group-name |
| 下面的说明/文字 | 文字 | 停用后，新提交的申请不再要求这项材料；已提交的申请不受影响。修改记入下方的操作记录。 | 停用后，新提交的申请不再要求这项材料；已提交的申请不受影响。修改记入审计日志。 | checklist-foot-text |
| 清单/第2行/第3格/小字 | 存在 | 没有 | 有 | checklist-group-name |
| 清单/第3行/第3格/小字 | 存在 | 没有 | 有 | checklist-group-name |
| 清单/第4行/第3格/小字 | 存在 | 没有 | 有 | checklist-group-name |
| 清单/第5行/第3格/小字 | 存在 | 没有 | 有 | checklist-group-name |
| 清单/第6行/第3格/小字 | 存在 | 没有 | 有 | checklist-group-name |

</details>

<details><summary>弹窗：初审：已知差异解释掉的 103 条（点开看）</summary>

| 元素 | 哪一项 | 原型 | 工程 | 归到 |
| --- | --- | --- | --- | --- |
| 弹窗/水平居中 | 高 | 1035.34 | 1058.56 | brand-dictionary-text |
| 弹窗 | 高 | 1035.34 | 1058.56 | brand-dictionary-text |
| 弹窗/标题 | 文字 | 初审 · 冀南紧固件制造有限公司 | 初审 · 南京凯达供应链管理有限公司 | review-sample-application |
| 弹窗/标题 | 宽 | 248.19 | 284.19 | review-sample-application |
| 弹窗/内容 | 高 | 915.34 | 938.56 | brand-dictionary-text |
| 两栏 | 高 | 905.34 | 928.56 | brand-dictionary-text |
| 左栏 | 高 | 905.34 | 928.56 | brand-dictionary-text |
| 小节[申报内容]/小字 | 文字 | QA-20261124-006 · 首次申请 · 2026-11-24 09:12 提交 | QA202611230002 · 首次申请 · 2026-11-23 09:30 提交 | review-sample-application |
| 小节[申报内容]/小字 | 宽 | 284.02 | 282.89 | review-sample-application |
| 小节[申报内容]/属性表/位置 | 高 | 193 | 294 | certification-row |
| 小节[申报内容]/属性表 | 高 | 193 | 294 | certification-row |
| 小节[申报内容]/属性[申请企业]/名称 | 宽 | 203.31 | 93.89 | made-by-category |
| 小节[申报内容]/属性[申请企业]/取值 | 文字 | 冀南紧固件制造有限公司 | 南京凯达供应链管理有限公司 | review-sample-application |
| 小节[申报内容]/属性[申请企业]/取值 | 宽 | 335.2 | 444.63 | made-by-category |
| 小节[申报内容]/属性[申报的资格品类]/名称 | 宽 | 203.31 | 93.89 | made-by-category |
| 小节[申报内容]/属性[申报的资格品类]/名称 | 高 | 32 | 55 | license-scope-no-api |
| 小节[申报内容]/属性[申报的资格品类]/取值 | 宽 | 335.2 | 444.63 | made-by-category |
| 小节[申报内容]/属性[申报的资格品类]/取值 | 高 | 32 | 55 | license-scope-no-api |
| 小节[申报内容]/属性[自产的货物]/名称 | 宽 | 203.31 | 93.89 | made-by-category |
| 小节[申报内容]/属性[自产的货物]/取值 | 文字 | 钢筋连接套筒、脚手架扣件 | 配套辅材：钢筋连接套筒、脚手架扣件 | made-by-category |
| 小节[申报内容]/属性[自产的货物]/取值 | 宽 | 335.2 | 444.63 | made-by-category |
| 小节[申报内容]/属性[申报的品牌]/名称 | 宽 | 203.31 | 93.89 | made-by-category |
| 小节[申报内容]/属性[申报的品牌]/取值 | 文字 | 冀固（配套辅材） | 南京（配套辅材） | review-sample-application |
| 小节[申报内容]/属性[申报的品牌]/取值 | 宽 | 335.2 | 444.63 | made-by-category |
| 小节[申报内容]/属性[申报的关联企业]/名称 | 宽 | 203.31 | 93.89 | made-by-category |
| 小节[申报内容]/属性[申报的关联企业]/名称 | 高 | 32 | 55 | license-scope-no-api |
| 小节[申报内容]/属性[申报的关联企业]/取值 | 宽 | 335.2 | 444.63 | made-by-category |
| 小节[申报内容]/属性[申报的关联企业]/取值 | 高 | 32 | 55 | license-scope-no-api |
| 小节[申报内容]/属性[营业执照经营范围]/名称 | 宽 | 203.31 | 93.89 | made-by-category |
| 小节[申报内容]/属性[营业执照经营范围]/名称 | 高 | 32 | 55 | license-scope-no-api |
| 小节[申报内容]/属性[营业执照经营范围]/取值 | 文字 | 紧固件、建筑五金的制造与销售 | —营业执照经营范围现在没有接口（企业认证的资料在货袋子平台），审核时请在企业认证里核对 | license-scope-no-api |
| 小节[申报内容]/属性[营业执照经营范围]/取值 | 宽 | 335.2 | 444.63 | made-by-category |
| 小节[申报内容]/属性[营业执照经营范围]/取值 | 高 | 32 | 55 | license-scope-no-api |
| 小节[证明材料] | 位置 y | 233 | 334 | certification-row |
| 小节[证明材料]/小字 | 位置 y | 234 | 335 | certification-row |
| 小节[证明材料]/材料1 | 位置 y | 257 | 358 | certification-row |
| 小节[证明材料]/材料2 | 位置 y | 299 | 400 | certification-row |
| 小节[证明材料]/材料2 | 高 | 42 | 56 | review-sample-materials |
| 小节[证明材料]/材料2/说明 | 文字 | 排污许可证.pdf · 登记的生产经营场所与申报的品类相符 | 排污许可证.pdf · 生产能力的证明；登记的生产经营场所与申报的品类相符 | review-sample-materials |
| 小节[证明材料]/材料2/说明 | 高 | 14 | 28 | review-sample-materials |
| 小节[证明材料]/材料2/查看 | 位置 y | 11.5 | 18.5 | review-sample-materials |
| 小节[证明材料]/材料2/结论 | 位置 y | 9.5 | 16.5 | review-sample-materials |
| 小节[证明材料]/材料3 | 位置 y | 341 | 456 | review-sample-materials |
| 小节[证明材料]/材料3/说明 | 文字 | 商标注册证.pdf · 品牌归本企业所有或被授权使用 | 商标注册证.pdf · 自有品牌的证明；每个品牌一份 | review-sample-materials |
| 小节[证明材料]/材料4 | 位置 y | 383 | 498 | review-sample-materials |
| 小节[证明材料]/材料4 | 高 | 42 | 55 | review-sample-materials |
| 小节[证明材料]/材料4 | borderBottomWidth | 1px | 0px | demo-view-note |
| 小节[证明材料]/材料4 | borderBottomStyle | dashed | none | demo-view-note |
| 小节[证明材料]/材料4 | borderBottomColor | rgb(237, 240, 244) | rgb(96, 98, 102) | demo-view-note |
| 小节[证明材料]/材料4/名称 | 文字 | 非钢材：产品检验报告或型式检验报告 | 产品检验报告或型式检验报告（配套辅材） | review-sample-materials |
| 小节[证明材料]/材料4/名称 | 宽 | 221 | 247 | review-sample-materials |
| 小节[证明材料]/材料4/说明 | 文字 | 型式检验报告.pdf · 核对自产品类 | 配套辅材-检验报告.pdf · 每个申报的品名至少一份，核对自产品类 | review-sample-materials |
| 小节[证明材料]/材料4/说明 | 高 | 14 | 28 | review-sample-materials |
| 小节[证明材料]/材料4/查看 | 位置 y | 11.5 | 18.5 | review-sample-materials |
| 小节[证明材料]/材料4/结论 | 位置 y | 9.5 | 16.5 | review-sample-materials |
| 小节[证明材料]/第5块小字 | 存在 | 有 | 没有 | demo-view-note |
| 右栏 | 高 | 905.34 | 928.56 | brand-dictionary-text |
| 小节[通过后登记]/表单 | 高 | 225.34 | 248.56 | brand-dictionary-text |
| 小节[通过后登记]/表单[关联品牌] | 高 | 141.34 | 164.56 | brand-dictionary-text |
| 小节[通过后登记]/表单[关联品牌]/内容 | 高 | 141.34 | 164.56 | brand-dictionary-text |
| 小节[通过后登记]/表单[关联品牌]/下面的说明 | 位置 y | 83.78 | 107 | brand-dictionary-text |
| 小节[通过后登记]/表单[关联品牌]/品牌表/位置 | 高 | 83.78 | 107 | brand-dictionary-text |
| 小节[通过后登记]/表单[关联品牌]/品牌表/表 | 高 | 83.78 | 107 | brand-dictionary-text |
| 小节[通过后登记]/表单[关联品牌]/品牌表/表头[品牌] | 宽 | 51.39 | 45 | brand-dictionary-text |
| 小节[通过后登记]/表单[关联品牌]/品牌表/表头[适用大类] | 宽 | 78.8 | 69 | brand-dictionary-text |
| 小节[通过后登记]/表单[关联品牌]/品牌表/表头[品牌主数据] | 宽 | 161.05 | 190.48 | brand-dictionary-text |
| 小节[通过后登记]/表单[关联品牌]/品牌表/表头[关联到本主体] | 宽 | 106.25 | 93 | brand-dictionary-text |
| 小节[通过后登记]/表单[关联品牌]/品牌表/第1行 | 高 | 41.78 | 65 | brand-dictionary-text |
| 小节[通过后登记]/表单[关联品牌]/品牌表/第1行/第1格 | 文字 | 冀固 | 南京 | review-sample-registration |
| 小节[通过后登记]/表单[关联品牌]/品牌表/第1行/第1格 | 宽 | 51.39 | 45 | brand-dictionary-text |
| 小节[通过后登记]/表单[关联品牌]/品牌表/第1行/第1格 | 高 | 41.78 | 65 | brand-dictionary-text |
| 小节[通过后登记]/表单[关联品牌]/品牌表/第1行/第2格 | 宽 | 78.8 | 69 | brand-dictionary-text |
| 小节[通过后登记]/表单[关联品牌]/品牌表/第1行/第2格 | 高 | 41.78 | 65 | brand-dictionary-text |
| 小节[通过后登记]/表单[关联品牌]/品牌表/第1行/第3格 | 文字 | 没有记录，通过后新建 | 复核通过时关联字典里的同名品牌 | brand-dictionary-text |
| 小节[通过后登记]/表单[关联品牌]/品牌表/第1行/第3格 | 宽 | 161.05 | 190.48 | brand-dictionary-text |
| 小节[通过后登记]/表单[关联品牌]/品牌表/第1行/第3格 | 高 | 41.78 | 65 | brand-dictionary-text |
| 小节[通过后登记]/表单[关联品牌]/品牌表/第1行/第4格 | 宽 | 106.25 | 93 | brand-dictionary-text |
| 小节[通过后登记]/表单[关联品牌]/品牌表/第1行/第4格 | 高 | 41.78 | 65 | brand-dictionary-text |
| 小节[通过后登记]/表单[关联企业] | 位置 y | 159.34 | 182.56 | brand-dictionary-text |
| 小节[通过后登记]/表单[关联企业]/标签 | 位置 y | 159.34 | 182.56 | brand-dictionary-text |
| 小节[通过后登记]/表单[关联企业]/内容 | 位置 y | 159.34 | 182.56 | brand-dictionary-text |
| 小节[通过后登记]/表单[关联企业]/下拉 | 位置 y | 159.34 | 182.56 | brand-dictionary-text |
| 小节[通过后登记]/表单[有效期至] | 位置 y | 201.34 | 224.56 | brand-dictionary-text |
| 小节[通过后登记]/表单[有效期至]/标签 | 位置 y | 201.34 | 224.56 | brand-dictionary-text |
| 小节[通过后登记]/表单[有效期至]/内容 | 位置 y | 201.34 | 224.56 | brand-dictionary-text |
| 小节[通过后登记]/表单[有效期至]/输入框 | 位置 y | 201.34 | 224.56 | brand-dictionary-text |
| 小节[通过后登记]/表单[有效期至]/日期 | 位置 y | 201.34 | 224.56 | brand-dictionary-text |
| 小节[通过后登记]/表单[有效期至]/后面的小字 | 位置 y | 201.34 | 224.56 | brand-dictionary-text |
| 小节[结论] | 位置 y | 791.34 | 814.56 | brand-dictionary-text |
| 小节[结论]/结论 | 位置 y | 815.34 | 838.56 | brand-dictionary-text |
| 小节[结论]/结论 | 宽 | 256 | 364 | result-options |
| 小节[结论]/结论[驳回] | marginRight | 0px | 30px | result-options |
| 小节[结论]/依据 | 位置 y | 853.34 | 876.56 | brand-dictionary-text |
| 底栏 | 位置 y | 971.34 | 994.56 | brand-dictionary-text |
| 底栏/提示 | 位置 y | 996.09 | 1019.31 | brand-dictionary-text |
| 底栏/按钮[取消] | 位置 y | 987.34 | 1010.56 | brand-dictionary-text |
| 底栏/按钮[提交初审结论] | 位置 y | 987.34 | 1010.56 | brand-dictionary-text |
| 小节[申报内容]/属性[企业认证]/名称 | 存在 | 没有 | 有 | certification-row |
| 小节[申报内容]/属性[企业认证]/取值 | 存在 | 没有 | 有 | certification-row |
| 小节[结论]/结论[要求补充] | 存在 | 没有 | 有 | result-options |
| 小节[结论]/结论[要求补充]/按钮面 | 存在 | 没有 | 有 | result-options |
| 小节[结论]/结论[要求补充]/选中 | 存在 | 没有 | 有 | result-options |
| 小节[结论]/结论[要求补充]/不可点 | 存在 | 没有 | 有 | result-options |

</details>

<details><summary>弹窗：复核：已知差异解释掉的 305 条（点开看）</summary>

| 元素 | 哪一项 | 原型 | 工程 | 归到 |
| --- | --- | --- | --- | --- |
| 弹窗/水平居中 | 高 | 1302.5 | 1169.84 | brand-dictionary-text |
| 弹窗 | 高 | 1302.5 | 1169.84 | brand-dictionary-text |
| 弹窗/标题 | 文字 | 复核 · 太行钢铁集团有限公司 | 复核 · 苏州博远钢铁贸易有限公司 | review-sample-application |
| 弹窗/标题 | 宽 | 230.19 | 266.19 | review-sample-application |
| 弹窗/内容 | 高 | 1182.5 | 1049.84 | brand-dictionary-text |
| 两栏 | 高 | 1172.5 | 1039.84 | brand-dictionary-text |
| 左栏 | 高 | 1172.5 | 1039.84 | brand-dictionary-text |
| 小节[申报内容]/小字 | 文字 | QA-20261122-002 · 首次申请 · 2026-11-22 10:20 提交 | QA202611220003 · 首次申请 · 2026-11-22 09:30 提交 | review-sample-application |
| 小节[申报内容]/小字 | 宽 | 284.02 | 282.89 | review-sample-application |
| 小节[申报内容]/属性表/位置 | 高 | 193 | 294 | certification-row |
| 小节[申报内容]/属性表 | 高 | 193 | 294 | certification-row |
| 小节[申报内容]/属性[申请企业]/名称 | 宽 | 195.34 | 94.63 | review-sample-application |
| 小节[申报内容]/属性[申请企业]/取值 | 文字 | 太行钢铁集团有限公司 | 苏州博远钢铁贸易有限公司 | review-sample-application |
| 小节[申报内容]/属性[申请企业]/取值 | 宽 | 343.17 | 443.89 | review-sample-application |
| 小节[申报内容]/属性[申报的资格品类]/名称 | 宽 | 195.34 | 94.63 | review-sample-application |
| 小节[申报内容]/属性[申报的资格品类]/名称 | 高 | 32 | 55 | license-scope-no-api |
| 小节[申报内容]/属性[申报的资格品类]/取值 | 文字 | 建筑钢材型钢 | 管材 | review-sample-application |
| 小节[申报内容]/属性[申报的资格品类]/取值 | 宽 | 343.17 | 443.89 | review-sample-application |
| 小节[申报内容]/属性[申报的资格品类]/取值 | 高 | 32 | 55 | license-scope-no-api |
| 小节[申报内容]/属性[申报的资格品类]/取值/品类#2 | 存在 | 有 | 没有 | review-sample-application |
| 小节[申报内容]/属性[自产的货物]/名称 | 宽 | 195.34 | 94.63 | review-sample-application |
| 小节[申报内容]/属性[自产的货物]/取值 | 文字 | 螺纹钢、盘螺、H 型钢、工字钢 | 管材：焊管、镀锌管 | made-by-category |
| 小节[申报内容]/属性[自产的货物]/取值 | 宽 | 343.17 | 443.89 | review-sample-application |
| 小节[申报内容]/属性[申报的品牌]/名称 | 宽 | 195.34 | 94.63 | review-sample-application |
| 小节[申报内容]/属性[申报的品牌]/取值 | 文字 | 太行（建筑钢材）、太行（型钢） | 苏州（管材） | review-sample-application |
| 小节[申报内容]/属性[申报的品牌]/取值 | 宽 | 343.17 | 443.89 | review-sample-application |
| 小节[申报内容]/属性[申报的关联企业]/名称 | 宽 | 195.34 | 94.63 | review-sample-application |
| 小节[申报内容]/属性[申报的关联企业]/名称 | 高 | 32 | 55 | license-scope-no-api |
| 小节[申报内容]/属性[申报的关联企业]/取值 | 文字 | 太行钢铁国际贸易有限公司 | 未申报 | review-sample-application |
| 小节[申报内容]/属性[申报的关联企业]/取值 | 宽 | 343.17 | 443.89 | review-sample-application |
| 小节[申报内容]/属性[申报的关联企业]/取值 | 高 | 32 | 55 | license-scope-no-api |
| 小节[申报内容]/属性[营业执照经营范围]/名称 | 宽 | 195.34 | 94.63 | review-sample-application |
| 小节[申报内容]/属性[营业执照经营范围]/名称 | 高 | 32 | 55 | license-scope-no-api |
| 小节[申报内容]/属性[营业执照经营范围]/取值 | 文字 | 钢铁冶炼、钢压延加工 | —营业执照经营范围现在没有接口（企业认证的资料在货袋子平台），审核时请在企业认证里核对 | license-scope-no-api |
| 小节[申报内容]/属性[营业执照经营范围]/取值 | 宽 | 343.17 | 443.89 | review-sample-application |
| 小节[申报内容]/属性[营业执照经营范围]/取值 | 高 | 32 | 55 | license-scope-no-api |
| 小节[证明材料] | 位置 y | 233 | 334 | certification-row |
| 小节[证明材料]/小字 | 位置 y | 234 | 335 | certification-row |
| 小节[证明材料]/材料1 | 位置 y | 257 | 358 | certification-row |
| 小节[证明材料]/材料1/结论[相符]/按钮面 | color | rgb(255, 255, 255) | rgb(168, 171, 178) | review-sample-categories |
| 小节[证明材料]/材料1/结论[相符]/按钮面 | backgroundColor | rgb(64, 158, 255) | rgb(242, 246, 252) | review-sample-categories |
| 小节[证明材料]/材料1/结论[相符]/按钮面 | borderTopColor | rgb(64, 158, 255) | rgb(228, 231, 237) | review-sample-categories |
| 小节[证明材料]/材料1/结论[相符]/按钮面 | borderRightColor | rgb(64, 158, 255) | rgb(228, 231, 237) | review-sample-categories |
| 小节[证明材料]/材料1/结论[相符]/按钮面 | borderBottomColor | rgb(64, 158, 255) | rgb(228, 231, 237) | review-sample-categories |
| 小节[证明材料]/材料1/结论[相符]/按钮面 | borderLeftColor | rgb(64, 158, 255) | rgb(228, 231, 237) | review-sample-categories |
| 小节[证明材料]/材料1/结论[相符]/按钮面 | cursor | pointer | not-allowed | second-review-readonly |
| 小节[证明材料]/材料1/结论[相符]/不可点 | 文字 | false | true | second-review-readonly |
| 小节[证明材料]/材料1/结论[不符]/按钮面 | color | rgb(96, 98, 102) | rgb(168, 171, 178) | review-sample-categories |
| 小节[证明材料]/材料1/结论[不符]/按钮面 | borderTopColor | rgb(96, 98, 102) | rgb(228, 231, 237) | review-sample-categories |
| 小节[证明材料]/材料1/结论[不符]/按钮面 | borderRightColor | rgb(96, 98, 102) | rgb(228, 231, 237) | review-sample-categories |
| 小节[证明材料]/材料1/结论[不符]/按钮面 | borderBottomColor | rgb(96, 98, 102) | rgb(228, 231, 237) | review-sample-categories |
| 小节[证明材料]/材料1/结论[不符]/按钮面 | borderLeftColor | rgb(96, 98, 102) | rgb(228, 231, 237) | review-sample-categories |
| 小节[证明材料]/材料1/结论[不符]/按钮面 | cursor | pointer | not-allowed | second-review-readonly |
| 小节[证明材料]/材料1/结论[不符]/不可点 | 文字 | false | true | second-review-readonly |
| 小节[证明材料]/材料2 | 位置 y | 299 | 400 | certification-row |
| 小节[证明材料]/材料2 | 高 | 42 | 56 | review-sample-materials |
| 小节[证明材料]/材料2/说明 | 文字 | 排污许可证.pdf · 登记的生产经营场所与申报的品类相符 | 排污许可证.pdf · 生产能力的证明；登记的生产经营场所与申报的品类相符 | review-sample-materials |
| 小节[证明材料]/材料2/说明 | 高 | 14 | 28 | review-sample-materials |
| 小节[证明材料]/材料2/查看 | 位置 y | 11.5 | 18.5 | review-sample-materials |
| 小节[证明材料]/材料2/结论 | 位置 y | 9.5 | 16.5 | review-sample-materials |
| 小节[证明材料]/材料2/结论[相符]/按钮面 | color | rgb(255, 255, 255) | rgb(168, 171, 178) | review-sample-categories |
| 小节[证明材料]/材料2/结论[相符]/按钮面 | backgroundColor | rgb(64, 158, 255) | rgb(242, 246, 252) | review-sample-categories |
| 小节[证明材料]/材料2/结论[相符]/按钮面 | borderTopColor | rgb(64, 158, 255) | rgb(228, 231, 237) | review-sample-categories |
| 小节[证明材料]/材料2/结论[相符]/按钮面 | borderRightColor | rgb(64, 158, 255) | rgb(228, 231, 237) | review-sample-categories |
| 小节[证明材料]/材料2/结论[相符]/按钮面 | borderBottomColor | rgb(64, 158, 255) | rgb(228, 231, 237) | review-sample-categories |
| 小节[证明材料]/材料2/结论[相符]/按钮面 | borderLeftColor | rgb(64, 158, 255) | rgb(228, 231, 237) | review-sample-categories |
| 小节[证明材料]/材料2/结论[相符]/按钮面 | cursor | pointer | not-allowed | second-review-readonly |
| 小节[证明材料]/材料2/结论[相符]/不可点 | 文字 | false | true | second-review-readonly |
| 小节[证明材料]/材料2/结论[不符]/按钮面 | color | rgb(96, 98, 102) | rgb(168, 171, 178) | review-sample-categories |
| 小节[证明材料]/材料2/结论[不符]/按钮面 | borderTopColor | rgb(96, 98, 102) | rgb(228, 231, 237) | review-sample-categories |
| 小节[证明材料]/材料2/结论[不符]/按钮面 | borderRightColor | rgb(96, 98, 102) | rgb(228, 231, 237) | review-sample-categories |
| 小节[证明材料]/材料2/结论[不符]/按钮面 | borderBottomColor | rgb(96, 98, 102) | rgb(228, 231, 237) | review-sample-categories |
| 小节[证明材料]/材料2/结论[不符]/按钮面 | borderLeftColor | rgb(96, 98, 102) | rgb(228, 231, 237) | review-sample-categories |
| 小节[证明材料]/材料2/结论[不符]/按钮面 | cursor | pointer | not-allowed | second-review-readonly |
| 小节[证明材料]/材料2/结论[不符]/不可点 | 文字 | false | true | second-review-readonly |
| 小节[证明材料]/材料3 | 位置 y | 341 | 456 | review-sample-materials |
| 小节[证明材料]/材料3/说明 | 文字 | 商标注册证.pdf · 品牌归本企业所有或被授权使用 | 商标注册证.pdf · 自有品牌的证明；每个品牌一份 | review-sample-materials |
| 小节[证明材料]/材料3/结论[相符]/按钮面 | color | rgb(255, 255, 255) | rgb(168, 171, 178) | review-sample-categories |
| 小节[证明材料]/材料3/结论[相符]/按钮面 | backgroundColor | rgb(64, 158, 255) | rgb(242, 246, 252) | review-sample-categories |
| 小节[证明材料]/材料3/结论[相符]/按钮面 | borderTopColor | rgb(64, 158, 255) | rgb(228, 231, 237) | review-sample-categories |
| 小节[证明材料]/材料3/结论[相符]/按钮面 | borderRightColor | rgb(64, 158, 255) | rgb(228, 231, 237) | review-sample-categories |
| 小节[证明材料]/材料3/结论[相符]/按钮面 | borderBottomColor | rgb(64, 158, 255) | rgb(228, 231, 237) | review-sample-categories |
| 小节[证明材料]/材料3/结论[相符]/按钮面 | borderLeftColor | rgb(64, 158, 255) | rgb(228, 231, 237) | review-sample-categories |
| 小节[证明材料]/材料3/结论[相符]/按钮面 | cursor | pointer | not-allowed | second-review-readonly |
| 小节[证明材料]/材料3/结论[相符]/不可点 | 文字 | false | true | second-review-readonly |
| 小节[证明材料]/材料3/结论[不符]/按钮面 | color | rgb(96, 98, 102) | rgb(168, 171, 178) | review-sample-categories |
| 小节[证明材料]/材料3/结论[不符]/按钮面 | borderTopColor | rgb(96, 98, 102) | rgb(228, 231, 237) | review-sample-categories |
| 小节[证明材料]/材料3/结论[不符]/按钮面 | borderRightColor | rgb(96, 98, 102) | rgb(228, 231, 237) | review-sample-categories |
| 小节[证明材料]/材料3/结论[不符]/按钮面 | borderBottomColor | rgb(96, 98, 102) | rgb(228, 231, 237) | review-sample-categories |
| 小节[证明材料]/材料3/结论[不符]/按钮面 | borderLeftColor | rgb(96, 98, 102) | rgb(228, 231, 237) | review-sample-categories |
| 小节[证明材料]/材料3/结论[不符]/按钮面 | cursor | pointer | not-allowed | second-review-readonly |
| 小节[证明材料]/材料3/结论[不符]/不可点 | 文字 | false | true | second-review-readonly |
| 小节[证明材料]/材料4 | 位置 y | 383 | 498 | review-sample-materials |
| 小节[证明材料]/材料4 | 高 | 42 | 55 | review-sample-materials |
| 小节[证明材料]/材料4 | borderBottomWidth | 1px | 0px | demo-view-note |
| 小节[证明材料]/材料4 | borderBottomStyle | dashed | none | demo-view-note |
| 小节[证明材料]/材料4 | borderBottomColor | rgb(237, 240, 244) | rgb(96, 98, 102) | demo-view-note |
| 小节[证明材料]/材料4/名称 | 文字 | 钢材：近一年的产品质量证明书样本 | 近一年的产品质量证明书样本（管材） | review-sample-materials |
| 小节[证明材料]/材料4/名称 | 宽 | 208 | 221 | review-sample-materials |
| 小节[证明材料]/材料4/说明 | 文字 | 质保书样本_钢材.pdf · 核对自产品类 | 管材-质量证明书样本.pdf · 每个资格品类至少一份，核对自产品类 | review-sample-materials |
| 小节[证明材料]/材料4/说明 | 高 | 14 | 28 | review-sample-materials |
| 小节[证明材料]/材料4/查看 | 位置 y | 11.5 | 18.5 | review-sample-materials |
| 小节[证明材料]/材料4/结论 | 位置 y | 9.5 | 16.5 | review-sample-materials |
| 小节[证明材料]/材料4/结论[相符]/按钮面 | color | rgb(255, 255, 255) | rgb(168, 171, 178) | review-sample-categories |
| 小节[证明材料]/材料4/结论[相符]/按钮面 | backgroundColor | rgb(64, 158, 255) | rgb(242, 246, 252) | review-sample-categories |
| 小节[证明材料]/材料4/结论[相符]/按钮面 | borderTopColor | rgb(64, 158, 255) | rgb(228, 231, 237) | review-sample-categories |
| 小节[证明材料]/材料4/结论[相符]/按钮面 | borderRightColor | rgb(64, 158, 255) | rgb(228, 231, 237) | review-sample-categories |
| 小节[证明材料]/材料4/结论[相符]/按钮面 | borderBottomColor | rgb(64, 158, 255) | rgb(228, 231, 237) | review-sample-categories |
| 小节[证明材料]/材料4/结论[相符]/按钮面 | borderLeftColor | rgb(64, 158, 255) | rgb(228, 231, 237) | review-sample-categories |
| 小节[证明材料]/材料4/结论[相符]/按钮面 | cursor | pointer | not-allowed | second-review-readonly |
| 小节[证明材料]/材料4/结论[相符]/不可点 | 文字 | false | true | second-review-readonly |
| 小节[证明材料]/材料4/结论[不符]/按钮面 | color | rgb(96, 98, 102) | rgb(168, 171, 178) | review-sample-categories |
| 小节[证明材料]/材料4/结论[不符]/按钮面 | borderTopColor | rgb(96, 98, 102) | rgb(228, 231, 237) | review-sample-categories |
| 小节[证明材料]/材料4/结论[不符]/按钮面 | borderRightColor | rgb(96, 98, 102) | rgb(228, 231, 237) | review-sample-categories |
| 小节[证明材料]/材料4/结论[不符]/按钮面 | borderBottomColor | rgb(96, 98, 102) | rgb(228, 231, 237) | review-sample-categories |
| 小节[证明材料]/材料4/结论[不符]/按钮面 | borderLeftColor | rgb(96, 98, 102) | rgb(228, 231, 237) | review-sample-categories |
| 小节[证明材料]/材料4/结论[不符]/按钮面 | cursor | pointer | not-allowed | second-review-readonly |
| 小节[证明材料]/材料4/结论[不符]/不可点 | 文字 | false | true | second-review-readonly |
| 小节[证明材料]/第5块小字 | 存在 | 有 | 没有 | demo-view-note |
| 右栏 | 高 | 1172.5 | 1039.84 | brand-dictionary-text |
| 小节[审核内容]/第1项/结论[是]/按钮面 | color | rgb(255, 255, 255) | rgb(168, 171, 178) | review-sample-categories |
| 小节[审核内容]/第1项/结论[是]/按钮面 | backgroundColor | rgb(64, 158, 255) | rgb(242, 246, 252) | review-sample-categories |
| 小节[审核内容]/第1项/结论[是]/按钮面 | borderTopColor | rgb(64, 158, 255) | rgb(228, 231, 237) | review-sample-categories |
| 小节[审核内容]/第1项/结论[是]/按钮面 | borderRightColor | rgb(64, 158, 255) | rgb(228, 231, 237) | review-sample-categories |
| 小节[审核内容]/第1项/结论[是]/按钮面 | borderBottomColor | rgb(64, 158, 255) | rgb(228, 231, 237) | review-sample-categories |
| 小节[审核内容]/第1项/结论[是]/按钮面 | borderLeftColor | rgb(64, 158, 255) | rgb(228, 231, 237) | review-sample-categories |
| 小节[审核内容]/第1项/结论[是]/按钮面 | cursor | pointer | not-allowed | second-review-readonly |
| 小节[审核内容]/第1项/结论[是]/不可点 | 文字 | false | true | second-review-readonly |
| 小节[审核内容]/第1项/结论[否]/按钮面 | color | rgb(96, 98, 102) | rgb(168, 171, 178) | review-sample-categories |
| 小节[审核内容]/第1项/结论[否]/按钮面 | borderTopColor | rgb(96, 98, 102) | rgb(228, 231, 237) | review-sample-categories |
| 小节[审核内容]/第1项/结论[否]/按钮面 | borderRightColor | rgb(96, 98, 102) | rgb(228, 231, 237) | review-sample-categories |
| 小节[审核内容]/第1项/结论[否]/按钮面 | borderBottomColor | rgb(96, 98, 102) | rgb(228, 231, 237) | review-sample-categories |
| 小节[审核内容]/第1项/结论[否]/按钮面 | borderLeftColor | rgb(96, 98, 102) | rgb(228, 231, 237) | review-sample-categories |
| 小节[审核内容]/第1项/结论[否]/按钮面 | cursor | pointer | not-allowed | second-review-readonly |
| 小节[审核内容]/第1项/结论[否]/不可点 | 文字 | false | true | second-review-readonly |
| 小节[审核内容]/第2项/结论[在]/按钮面 | color | rgb(255, 255, 255) | rgb(168, 171, 178) | review-sample-categories |
| 小节[审核内容]/第2项/结论[在]/按钮面 | backgroundColor | rgb(64, 158, 255) | rgb(242, 246, 252) | review-sample-categories |
| 小节[审核内容]/第2项/结论[在]/按钮面 | borderTopColor | rgb(64, 158, 255) | rgb(228, 231, 237) | review-sample-categories |
| 小节[审核内容]/第2项/结论[在]/按钮面 | borderRightColor | rgb(64, 158, 255) | rgb(228, 231, 237) | review-sample-categories |
| 小节[审核内容]/第2项/结论[在]/按钮面 | borderBottomColor | rgb(64, 158, 255) | rgb(228, 231, 237) | review-sample-categories |
| 小节[审核内容]/第2项/结论[在]/按钮面 | borderLeftColor | rgb(64, 158, 255) | rgb(228, 231, 237) | review-sample-categories |
| 小节[审核内容]/第2项/结论[在]/按钮面 | cursor | pointer | not-allowed | second-review-readonly |
| 小节[审核内容]/第2项/结论[在]/不可点 | 文字 | false | true | second-review-readonly |
| 小节[审核内容]/第2项/结论[不在]/按钮面 | color | rgb(96, 98, 102) | rgb(168, 171, 178) | review-sample-categories |
| 小节[审核内容]/第2项/结论[不在]/按钮面 | borderTopColor | rgb(96, 98, 102) | rgb(228, 231, 237) | review-sample-categories |
| 小节[审核内容]/第2项/结论[不在]/按钮面 | borderRightColor | rgb(96, 98, 102) | rgb(228, 231, 237) | review-sample-categories |
| 小节[审核内容]/第2项/结论[不在]/按钮面 | borderBottomColor | rgb(96, 98, 102) | rgb(228, 231, 237) | review-sample-categories |
| 小节[审核内容]/第2项/结论[不在]/按钮面 | borderLeftColor | rgb(96, 98, 102) | rgb(228, 231, 237) | review-sample-categories |
| 小节[审核内容]/第2项/结论[不在]/按钮面 | cursor | pointer | not-allowed | second-review-readonly |
| 小节[审核内容]/第2项/结论[不在]/不可点 | 文字 | false | true | second-review-readonly |
| 小节[审核内容]/第3项/结论[是]/按钮面 | color | rgb(255, 255, 255) | rgb(168, 171, 178) | review-sample-categories |
| 小节[审核内容]/第3项/结论[是]/按钮面 | backgroundColor | rgb(64, 158, 255) | rgb(242, 246, 252) | review-sample-categories |
| 小节[审核内容]/第3项/结论[是]/按钮面 | borderTopColor | rgb(64, 158, 255) | rgb(228, 231, 237) | review-sample-categories |
| 小节[审核内容]/第3项/结论[是]/按钮面 | borderRightColor | rgb(64, 158, 255) | rgb(228, 231, 237) | review-sample-categories |
| 小节[审核内容]/第3项/结论[是]/按钮面 | borderBottomColor | rgb(64, 158, 255) | rgb(228, 231, 237) | review-sample-categories |
| 小节[审核内容]/第3项/结论[是]/按钮面 | borderLeftColor | rgb(64, 158, 255) | rgb(228, 231, 237) | review-sample-categories |
| 小节[审核内容]/第3项/结论[是]/按钮面 | cursor | pointer | not-allowed | second-review-readonly |
| 小节[审核内容]/第3项/结论[是]/不可点 | 文字 | false | true | second-review-readonly |
| 小节[审核内容]/第3项/结论[否]/按钮面 | color | rgb(96, 98, 102) | rgb(168, 171, 178) | review-sample-categories |
| 小节[审核内容]/第3项/结论[否]/按钮面 | borderTopColor | rgb(96, 98, 102) | rgb(228, 231, 237) | review-sample-categories |
| 小节[审核内容]/第3项/结论[否]/按钮面 | borderRightColor | rgb(96, 98, 102) | rgb(228, 231, 237) | review-sample-categories |
| 小节[审核内容]/第3项/结论[否]/按钮面 | borderBottomColor | rgb(96, 98, 102) | rgb(228, 231, 237) | review-sample-categories |
| 小节[审核内容]/第3项/结论[否]/按钮面 | borderLeftColor | rgb(96, 98, 102) | rgb(228, 231, 237) | review-sample-categories |
| 小节[审核内容]/第3项/结论[否]/按钮面 | cursor | pointer | not-allowed | second-review-readonly |
| 小节[审核内容]/第3项/结论[否]/不可点 | 文字 | false | true | second-review-readonly |
| 小节[审核内容]/第4项/结论[已核对]/按钮面 | color | rgb(255, 255, 255) | rgb(168, 171, 178) | review-sample-categories |
| 小节[审核内容]/第4项/结论[已核对]/按钮面 | backgroundColor | rgb(64, 158, 255) | rgb(242, 246, 252) | review-sample-categories |
| 小节[审核内容]/第4项/结论[已核对]/按钮面 | borderTopColor | rgb(64, 158, 255) | rgb(228, 231, 237) | review-sample-categories |
| 小节[审核内容]/第4项/结论[已核对]/按钮面 | borderRightColor | rgb(64, 158, 255) | rgb(228, 231, 237) | review-sample-categories |
| 小节[审核内容]/第4项/结论[已核对]/按钮面 | borderBottomColor | rgb(64, 158, 255) | rgb(228, 231, 237) | review-sample-categories |
| 小节[审核内容]/第4项/结论[已核对]/按钮面 | borderLeftColor | rgb(64, 158, 255) | rgb(228, 231, 237) | review-sample-categories |
| 小节[审核内容]/第4项/结论[已核对]/按钮面 | cursor | pointer | not-allowed | second-review-readonly |
| 小节[审核内容]/第4项/结论[已核对]/不可点 | 文字 | false | true | second-review-readonly |
| 小节[审核内容]/第4项/结论[有疑问]/按钮面 | color | rgb(96, 98, 102) | rgb(168, 171, 178) | review-sample-categories |
| 小节[审核内容]/第4项/结论[有疑问]/按钮面 | borderTopColor | rgb(96, 98, 102) | rgb(228, 231, 237) | review-sample-categories |
| 小节[审核内容]/第4项/结论[有疑问]/按钮面 | borderRightColor | rgb(96, 98, 102) | rgb(228, 231, 237) | review-sample-categories |
| 小节[审核内容]/第4项/结论[有疑问]/按钮面 | borderBottomColor | rgb(96, 98, 102) | rgb(228, 231, 237) | review-sample-categories |
| 小节[审核内容]/第4项/结论[有疑问]/按钮面 | borderLeftColor | rgb(96, 98, 102) | rgb(228, 231, 237) | review-sample-categories |
| 小节[审核内容]/第4项/结论[有疑问]/按钮面 | cursor | pointer | not-allowed | second-review-readonly |
| 小节[审核内容]/第4项/结论[有疑问]/不可点 | 文字 | false | true | second-review-readonly |
| 小节[逐个大类核实]/大类表/位置 | 高 | 187 | 95 | review-sample-categories |
| 小节[逐个大类核实]/大类表/表 | 高 | 187 | 95 | review-sample-categories |
| 小节[逐个大类核实]/大类表/行数 | 文字 | 2 | 1 | review-sample-categories |
| 小节[逐个大类核实]/大类表/第1行 | 高 | 77 | 62 | second-review-readonly |
| 小节[逐个大类核实]/大类表/第1行/第1格 | 文字 | 建筑钢材 | 管材 | review-sample-categories |
| 小节[逐个大类核实]/大类表/第1行/第1格 | 高 | 77 | 62 | second-review-readonly |
| 小节[逐个大类核实]/大类表/第1行/第2格 | 文字 | 近一年的产品质量证明书样本已查看 | 近一年的产品质量证明书样本 | second-review-readonly |
| 小节[逐个大类核实]/大类表/第1行/第2格 | 高 | 77 | 62 | second-review-readonly |
| 小节[逐个大类核实]/大类表/第1行/第2格/链接 | 存在 | 有 | 没有 | second-review-readonly |
| 小节[逐个大类核实]/大类表/第1行/第3格 | 高 | 77 | 62 | second-review-readonly |
| 小节[逐个大类核实]/大类表/第1行/第3格/下拉/不可用 | 文字 | false | true | second-review-readonly |
| 小节[逐个大类核实]/大类表/第1行/第4格 | 高 | 77 | 62 | second-review-readonly |
| 小节[逐个大类核实]/大类表/第1行/第4格/单选[登记]/按钮面 | color | rgb(255, 255, 255) | rgb(168, 171, 178) | review-sample-categories |
| 小节[逐个大类核实]/大类表/第1行/第4格/单选[登记]/按钮面 | backgroundColor | rgb(64, 158, 255) | rgb(242, 246, 252) | review-sample-categories |
| 小节[逐个大类核实]/大类表/第1行/第4格/单选[登记]/按钮面 | borderTopColor | rgb(64, 158, 255) | rgb(228, 231, 237) | review-sample-categories |
| 小节[逐个大类核实]/大类表/第1行/第4格/单选[登记]/按钮面 | borderRightColor | rgb(64, 158, 255) | rgb(228, 231, 237) | review-sample-categories |
| 小节[逐个大类核实]/大类表/第1行/第4格/单选[登记]/按钮面 | borderBottomColor | rgb(64, 158, 255) | rgb(228, 231, 237) | review-sample-categories |
| 小节[逐个大类核实]/大类表/第1行/第4格/单选[登记]/按钮面 | borderLeftColor | rgb(64, 158, 255) | rgb(228, 231, 237) | review-sample-categories |
| 小节[逐个大类核实]/大类表/第1行/第4格/单选[登记]/按钮面 | cursor | pointer | not-allowed | second-review-readonly |
| 小节[逐个大类核实]/大类表/第1行/第4格/单选[登记]/不可点 | 文字 | false | true | second-review-readonly |
| 小节[逐个大类核实]/大类表/第1行/第4格/单选[不登记]/按钮面 | color | rgb(96, 98, 102) | rgb(168, 171, 178) | review-sample-categories |
| 小节[逐个大类核实]/大类表/第1行/第4格/单选[不登记]/按钮面 | borderTopColor | rgb(96, 98, 102) | rgb(228, 231, 237) | review-sample-categories |
| 小节[逐个大类核实]/大类表/第1行/第4格/单选[不登记]/按钮面 | borderRightColor | rgb(96, 98, 102) | rgb(228, 231, 237) | review-sample-categories |
| 小节[逐个大类核实]/大类表/第1行/第4格/单选[不登记]/按钮面 | borderBottomColor | rgb(96, 98, 102) | rgb(228, 231, 237) | review-sample-categories |
| 小节[逐个大类核实]/大类表/第1行/第4格/单选[不登记]/按钮面 | borderLeftColor | rgb(96, 98, 102) | rgb(228, 231, 237) | review-sample-categories |
| 小节[逐个大类核实]/大类表/第1行/第4格/单选[不登记]/按钮面 | cursor | pointer | not-allowed | second-review-readonly |
| 小节[逐个大类核实]/大类表/第1行/第4格/单选[不登记]/不可点 | 文字 | false | true | second-review-readonly |
| 小节[逐个大类核实]/大类表/第2行 | 存在 | 有 | 没有 | review-sample-categories |
| 小节[逐个大类核实]/大类表/第2行/是小计 | 存在 | 有 | 没有 | review-sample-categories |
| 小节[逐个大类核实]/大类表/第2行/变灰 | 存在 | 有 | 没有 | review-sample-categories |
| 小节[逐个大类核实]/大类表/第2行/第1格 | 存在 | 有 | 没有 | review-sample-categories |
| 小节[逐个大类核实]/大类表/第2行/第1格/品类 | 存在 | 有 | 没有 | review-sample-categories |
| 小节[逐个大类核实]/大类表/第2行/第2格 | 存在 | 有 | 没有 | review-sample-categories |
| 小节[逐个大类核实]/大类表/第2行/第2格/链接 | 存在 | 有 | 没有 | second-review-readonly |
| 小节[逐个大类核实]/大类表/第2行/第3格 | 存在 | 有 | 没有 | review-sample-categories |
| 小节[逐个大类核实]/大类表/第2行/第3格/下拉 | 存在 | 有 | 没有 | review-sample-categories |
| 小节[逐个大类核实]/大类表/第2行/第3格/下拉/不可用 | 存在 | 有 | 没有 | review-sample-categories |
| 小节[逐个大类核实]/大类表/第2行/第4格 | 存在 | 有 | 没有 | review-sample-categories |
| 小节[逐个大类核实]/大类表/第2行/第4格/单选 | 存在 | 有 | 没有 | review-sample-categories |
| 小节[逐个大类核实]/大类表/第2行/第4格/单选[登记] | 存在 | 有 | 没有 | review-sample-categories |
| 小节[逐个大类核实]/大类表/第2行/第4格/单选[登记]/按钮面 | 存在 | 有 | 没有 | review-sample-categories |
| 小节[逐个大类核实]/大类表/第2行/第4格/单选[登记]/选中 | 存在 | 有 | 没有 | review-sample-categories |
| 小节[逐个大类核实]/大类表/第2行/第4格/单选[登记]/不可点 | 存在 | 有 | 没有 | review-sample-categories |
| 小节[逐个大类核实]/大类表/第2行/第4格/单选[不登记] | 存在 | 有 | 没有 | review-sample-categories |
| 小节[逐个大类核实]/大类表/第2行/第4格/单选[不登记]/按钮面 | 存在 | 有 | 没有 | review-sample-categories |
| 小节[逐个大类核实]/大类表/第2行/第4格/单选[不登记]/选中 | 存在 | 有 | 没有 | review-sample-categories |
| 小节[逐个大类核实]/大类表/第2行/第4格/单选[不登记]/不可点 | 存在 | 有 | 没有 | review-sample-categories |
| 小节[逐个大类核实]/第2块小字 | 位置 y | 494.13 | 402.13 | review-sample-categories |
| 小节[逐个大类核实]/提示3 | 文字 | 通过后的可见范围：建筑钢材、型钢。这家厂家只能查看这 2 个大类的聚合数据，名录只列经营这些大类的企业；其他大类不出现在… | 通过后的可见范围：管材。这家厂家只能查看这 1 个大类的聚合数据，名录只列经营这些大类的企业；其他大类不出现在它的筛选项… | review-sample-categories |
| 小节[逐个大类核实]/提示3 | 位置 y | 542.91 | 450.91 | review-sample-categories |
| 小节[通过后登记] | 位置 y | 623.09 | 531.09 | review-sample-categories |
| 小节[通过后登记]/小字 | 位置 y | 624.09 | 532.09 | review-sample-categories |
| 小节[通过后登记]/表单 | 位置 y | 647.09 | 555.09 | review-sample-categories |
| 小节[通过后登记]/表单 | 高 | 267.13 | 248.56 | brand-dictionary-text |
| 小节[通过后登记]/表单[关联品牌] | 高 | 183.13 | 164.56 | brand-dictionary-text |
| 小节[通过后登记]/表单[关联品牌]/标签 | cursor | auto | default | review-sample-registration |
| 小节[通过后登记]/表单[关联品牌]/内容 | 高 | 183.13 | 164.56 | brand-dictionary-text |
| 小节[通过后登记]/表单[关联品牌]/下面的说明 | 位置 y | 125.56 | 107 | brand-dictionary-text |
| 小节[通过后登记]/表单[关联品牌]/品牌表/位置 | 高 | 125.56 | 107 | brand-dictionary-text |
| 小节[通过后登记]/表单[关联品牌]/品牌表/表 | 高 | 125.56 | 107 | brand-dictionary-text |
| 小节[通过后登记]/表单[关联品牌]/品牌表/表头[品牌] | 宽 | 53.23 | 45 | brand-dictionary-text |
| 小节[通过后登记]/表单[关联品牌]/品牌表/表头[适用大类] | 宽 | 81.63 | 69 | brand-dictionary-text |
| 小节[通过后登记]/表单[关联品牌]/品牌表/表头[品牌主数据] | 宽 | 152.59 | 190.48 | brand-dictionary-text |
| 小节[通过后登记]/表单[关联品牌]/品牌表/表头[关联到本主体] | 宽 | 110.03 | 93 | brand-dictionary-text |
| 小节[通过后登记]/表单[关联品牌]/品牌表/行数 | 文字 | 2 | 1 | brand-dictionary-text |
| 小节[通过后登记]/表单[关联品牌]/品牌表/第1行 | 高 | 41.78 | 65 | brand-dictionary-text |
| 小节[通过后登记]/表单[关联品牌]/品牌表/第1行/第1格 | 文字 | 太行 | 苏州 | review-sample-registration |
| 小节[通过后登记]/表单[关联品牌]/品牌表/第1行/第1格 | 宽 | 53.23 | 45 | brand-dictionary-text |
| 小节[通过后登记]/表单[关联品牌]/品牌表/第1行/第1格 | 高 | 41.78 | 65 | brand-dictionary-text |
| 小节[通过后登记]/表单[关联品牌]/品牌表/第1行/第2格 | 文字 | 建筑钢材 | 管材 | review-sample-registration |
| 小节[通过后登记]/表单[关联品牌]/品牌表/第1行/第2格 | 宽 | 81.63 | 69 | brand-dictionary-text |
| 小节[通过后登记]/表单[关联品牌]/品牌表/第1行/第2格 | 高 | 41.78 | 65 | brand-dictionary-text |
| 小节[通过后登记]/表单[关联品牌]/品牌表/第1行/第3格 | 文字 | 已有记录，尚未关联 | 复核通过时关联字典里的同名品牌 | brand-dictionary-text |
| 小节[通过后登记]/表单[关联品牌]/品牌表/第1行/第3格 | 宽 | 152.59 | 190.48 | brand-dictionary-text |
| 小节[通过后登记]/表单[关联品牌]/品牌表/第1行/第3格 | 高 | 41.78 | 65 | brand-dictionary-text |
| 小节[通过后登记]/表单[关联品牌]/品牌表/第1行/第4格 | 宽 | 110.03 | 93 | brand-dictionary-text |
| 小节[通过后登记]/表单[关联品牌]/品牌表/第1行/第4格 | 高 | 41.78 | 65 | brand-dictionary-text |
| 小节[通过后登记]/表单[关联品牌]/品牌表/第1行/第4格/开关 | opacity | 1 | 0.6 | second-review-readonly |
| 小节[通过后登记]/表单[关联品牌]/品牌表/第1行/第4格/开关/不可用 | 文字 | false | true | second-review-readonly |
| 小节[通过后登记]/表单[关联品牌]/品牌表/第2行 | 存在 | 有 | 没有 | brand-dictionary-text |
| 小节[通过后登记]/表单[关联品牌]/品牌表/第2行/是小计 | 存在 | 有 | 没有 | brand-dictionary-text |
| 小节[通过后登记]/表单[关联品牌]/品牌表/第2行/变灰 | 存在 | 有 | 没有 | brand-dictionary-text |
| 小节[通过后登记]/表单[关联品牌]/品牌表/第2行/第1格 | 存在 | 有 | 没有 | brand-dictionary-text |
| 小节[通过后登记]/表单[关联品牌]/品牌表/第2行/第2格 | 存在 | 有 | 没有 | brand-dictionary-text |
| 小节[通过后登记]/表单[关联品牌]/品牌表/第2行/第3格 | 存在 | 有 | 没有 | brand-dictionary-text |
| 小节[通过后登记]/表单[关联品牌]/品牌表/第2行/第4格 | 存在 | 有 | 没有 | brand-dictionary-text |
| 小节[通过后登记]/表单[关联品牌]/品牌表/第2行/第4格/开关 | 存在 | 有 | 没有 | brand-dictionary-text |
| 小节[通过后登记]/表单[关联品牌]/品牌表/第2行/第4格/开关/开着 | 存在 | 有 | 没有 | brand-dictionary-text |
| 小节[通过后登记]/表单[关联品牌]/品牌表/第2行/第4格/开关/不可用 | 存在 | 有 | 没有 | brand-dictionary-text |
| 小节[通过后登记]/表单[关联企业] | 位置 y | 201.13 | 182.56 | brand-dictionary-text |
| 小节[通过后登记]/表单[关联企业]/标签 | 位置 y | 201.13 | 182.56 | brand-dictionary-text |
| 小节[通过后登记]/表单[关联企业]/内容 | 位置 y | 201.13 | 182.56 | brand-dictionary-text |
| 小节[通过后登记]/表单[关联企业]/下拉 | 文字 | （空） | 同一集团内的其他企业，归并为一个购买主体 | review-sample-registration |
| 小节[通过后登记]/表单[关联企业]/下拉 | 位置 y | 201.13 | 182.56 | brand-dictionary-text |
| 小节[通过后登记]/表单[关联企业]/下拉/不可用 | 文字 | false | true | second-review-readonly |
| 小节[通过后登记]/表单[有效期至] | 位置 y | 243.13 | 224.56 | brand-dictionary-text |
| 小节[通过后登记]/表单[有效期至]/标签 | 位置 y | 243.13 | 224.56 | brand-dictionary-text |
| 小节[通过后登记]/表单[有效期至]/内容 | 位置 y | 243.13 | 224.56 | brand-dictionary-text |
| 小节[通过后登记]/表单[有效期至]/输入框 | 文字 | 取值：2027-11-23 | 取值：2027-11-22 | review-sample-registration |
| 小节[通过后登记]/表单[有效期至]/输入框 | 位置 y | 243.13 | 224.56 | brand-dictionary-text |
| 小节[通过后登记]/表单[有效期至]/输入框 | cursor | auto | not-allowed | second-review-readonly |
| 小节[通过后登记]/表单[有效期至]/日期 | 文字 | 取值：2027-11-23 | 取值：2027-11-22 | review-sample-registration |
| 小节[通过后登记]/表单[有效期至]/日期 | 位置 y | 243.13 | 224.56 | brand-dictionary-text |
| 小节[通过后登记]/表单[有效期至]/日期 | cursor | auto | not-allowed | second-review-readonly |
| 小节[通过后登记]/表单[有效期至]/日期/不可用 | 文字 | false | true | second-review-readonly |
| 小节[通过后登记]/表单[有效期至]/后面的小字 | 位置 y | 243.13 | 224.56 | brand-dictionary-text |
| 小节[初审结论] | 位置 y | 932.22 | 821.66 | brand-dictionary-text |
| 小节[初审结论]/提示1 | 文字 | 初审通过 赵启明 · 2026-11-23 11:05材料齐全。排污许可证登记的生产场所与申报一致；商标“太行”注册人为… | 初审通过 赵启明 · 2026-11-22 15:00排污许可证登记的生产场所与申报一致；商标注册人为本企业 | review-sample-application |
| 小节[初审结论]/提示1 | 位置 y | 956.22 | 845.66 | brand-dictionary-text |
| 小节[初审结论]/提示1 | 高 | 86.28 | 64.19 | review-sample-application |
| 小节[复核结论] | 位置 y | 1058.5 | 925.84 | brand-dictionary-text |
| 小节[复核结论]/结论 | 位置 y | 1082.5 | 949.84 | brand-dictionary-text |
| 小节[复核结论]/结论 | 宽 | 256 | 336 | result-options |
| 小节[复核结论]/结论[退回初审] | marginRight | 0px | 30px | result-options |
| 小节[复核结论]/依据 | 位置 y | 1120.5 | 987.84 | brand-dictionary-text |
| 底栏 | 位置 y | 1238.5 | 1105.84 | brand-dictionary-text |
| 底栏/提示 | 位置 y | 1263.25 | 1130.59 | brand-dictionary-text |
| 底栏/按钮[取消] | 位置 y | 1254.5 | 1121.84 | brand-dictionary-text |
| 底栏/按钮[提交复核结论] | 位置 y | 1254.5 | 1121.84 | brand-dictionary-text |
| 小节[申报内容]/属性[企业认证]/名称 | 存在 | 没有 | 有 | certification-row |
| 小节[申报内容]/属性[企业认证]/取值 | 存在 | 没有 | 有 | certification-row |
| 小节[复核结论]/结论[驳回] | 存在 | 没有 | 有 | result-options |
| 小节[复核结论]/结论[驳回]/按钮面 | 存在 | 没有 | 有 | result-options |
| 小节[复核结论]/结论[驳回]/选中 | 存在 | 没有 | 有 | result-options |
| 小节[复核结论]/结论[驳回]/不可点 | 存在 | 没有 | 有 | result-options |

</details>

<details><summary>弹窗：暂停厂家资格：已知差异解释掉的 2 条（点开看）</summary>

| 元素 | 哪一项 | 原型 | 工程 | 归到 |
| --- | --- | --- | --- | --- |
| 属性/属性[厂家]/取值 | 文字 | 瀚阳钢铁集团有限公司 | 合肥盛达物贸有限公司 | status-sample-row |
| 属性/属性[当前状态]/取值 | 文字 | 有效 · 有效期至 2026-12-09 | 有效 · 有效期至 2026-12-29 | status-sample-row |

</details>

## 清单二：没有解释的差异

没有。

## 像素比对

已知的差异抹平以后，把各个区块和弹窗各截一张图按像素比。“明显不同”指某个颜色通道差了 32 以上；更轻微的色差是文字边缘的抗锯齿，如实列出，不算不同。

| 部分 | 区块 | 截图尺寸（原型 / 工程） | 有色差的像素 | 明显不同的像素 | 最大通道差 | 差异的范围 | 差异图 |
| --- | --- | --- | --- | --- | --- | --- | --- |
| 页面：标题区、提醒条、指标卡、“资格申请”页签、操作记录 | 标题区 | 1184×72 / 1184×72 | 0 / 85248 | 0 | 0 | — | — |
| 页面：标题区、提醒条、指标卡、“资格申请”页签、操作记录 | 提醒条 | 1184×65 / 1184×65 | 0 / 76960 | 0 | 0 | — | — |
| 页面：标题区、提醒条、指标卡、“资格申请”页签、操作记录 | 指标卡 | 1184×136 / 1184×136 | 0 / 161024 | 0 | 0 | — | — |
| 页面：标题区、提醒条、指标卡、“资格申请”页签、操作记录 | 页签栏和“资格申请”页签 | 1184×252 / 1184×252 | 8 / 298368 | 0 | 1 | x 864–985，y 232–233 | [差异图](pixel-diff/04-tab-queue.png) |
| 页面：标题区、提醒条、指标卡、“资格申请”页签、操作记录 | 操作记录 | 1184×123 / 1184×123 | 0 / 145632 | 0 | 0 | — | — |
| “到期复核与资格状态”页签 | “到期复核与资格状态”页签 | 1184×254 / 1184×254 | 15 / 300736 | 0 | 2 | x 2–1181，y 0–2 | [差异图](pixel-diff/06-tab-expiry.png) |
| “按资格品类统计”页签 | “按资格品类统计”页签 | 1184×624 / 1184×624 | 28 / 738816 | 0 | 4 | x 2–1181，y 0–41 | [差异图](pixel-diff/07-tab-stats.png) |
| “材料清单配置”页签 | “材料清单配置”页签 | 1184×524 / 1184×524 | 54 / 620416 | 0 | 4 | x 0–1183，y 2–520 | [差异图](pixel-diff/08-tab-checklist.png) |
| 弹窗：初审 | 弹窗：初审 | 1080×1036 / 1080×1036 | 28 / 1118880 | 0 | 2 | x 497–498，y 333–480 | [差异图](pixel-diff/09-dialog-first-review.png) |
| 弹窗：复核 | 弹窗：复核 | 1080×1169 / 1080×1169 | 1 / 1262520 | 0 | 3 | x 667–667，y 782–782 | [差异图](pixel-diff/10-dialog-second-review.png) |
| 弹窗：暂停厂家资格 | 弹窗：暂停厂家资格 | 520×370 / 520×370 | 0 / 192400 | 0 | 0 | — | — |
| 弹窗：编辑材料 | 弹窗：编辑材料 | 520×350 / 520×350 | 0 / 182000 | 0 | 0 | — | — |

弹窗的高度不是整数，截图最下面一行会透出弹窗后面的页面。按像素比弹窗之前把后面的页面藏起来了，只比弹窗本身。

## 没有放进比对的不同

- “全部状态”下拉框里的选项：工程比原型多一项“待补充”（下拉框是收起来比的，选项量不到）。接口的状态里有“待补充”，初审要求补充以后的申请要能筛出来。〔自行决定〕（contracts 里 listAdminQualificationApplications 的 status；页面测试“筛选栏照原型四项”）
- 资格申请、资格列表、操作记录三张表只逐格比了第一行；待复核、已通过、已驳回、待补充、资格变更的行，复核中、已暂停、撤销待确认的行没有逐格比（两边的示例对不上），看截图 04、06、16、19 和页面测试、e2e 用例。（frontend/tests/views/qualification-review*.test.ts；e2e/tests/qualification-review.spec.ts）
- 资格变更的审核弹窗（已登记的大类标“已登记，本次不变”、新增的标“本次新增”、不出品牌和有效期的表单，换成一段说明）：原型的示例里资格变更照样出品牌和有效期的表单，工程按后端的规则不出。没有逐格比，看截图 13。〔自行决定〕（contracts 里 QualificationFirstReviewRequest（资格变更不收品牌、关联企业、有效期）；T-M1-17 汇报“自行决定的事项”）
- 恢复资格：原型点“恢复”直接恢复，工程弹出通用的操作确认框，要填依据（接口必填）。撤销资格：原型提交以后直接变成“已撤销”，工程提交以后是“撤销待确认”，由另一人在通用的操作确认框里同意或不同意。看截图 17 至 20。〔自行决定〕（contracts 里 resumeAdminQualification、proposeAdminQualificationRevoke、decideAdminQualificationRevoke；T-M1-17 汇报“自行决定的事项”）
- 复核时操作人就是初审人的提醒：原型的话最后有“请在页面右上角切换操作人。”，工程没有这半句（没有切换操作人）；工程按姓名比对来提醒，是不是同一个人以后端为准。比对时两边都没有出这条提醒。（docs/prototype/admin/qualification-review.html 第 225 行；页面测试“复核人就是初审人”）
- 材料清单的增加、编辑弹窗：选了“同组任选其一”以后工程多一个“组名”输入框（接口必填）。比的是“必传”的那一项，两边一样；看截图 21。〔自行决定〕（contracts 里 QualificationMaterialItemRequest.groupName）
- 鼠标停在“—”、不可点的按钮上出来的说明（等哪个接口）、各种操作成功和失败的提示条、加载中的样子，没有放进比对。（frontend/tests/views/qualification-review*.test.ts；e2e/tests/qualification-review.spec.ts）
