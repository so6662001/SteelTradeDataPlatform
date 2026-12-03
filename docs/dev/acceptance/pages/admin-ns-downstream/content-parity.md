# PG-O05 非钢材下游准入与申报核对：页面内容与原型的并排比对

这份清单由 `e2e/parity/content/admin-ns-downstream.spec.ts` 生成，不要手改。重新生成：

```bash
cd e2e && PARITY_OUT=../docs/dev/acceptance/pages pnpm exec playwright test --project=parity-content admin-ns-downstream
```

- 原型：`docs/prototype/admin/ns-downstream.html`；工程：`/admin/ns-downstream`（开发服务器，接口走前端的 mock）
- 浏览器：chromium 157.0.8103.50，视口 1440×900；工程用运营角色（能看到全部按钮），浏览器的钟定在 mock 示例数据的“今天”（2026-11-24 10:00）
- 位置和尺寸相差超过 0.02 像素算不同；位置是相对于所在区块（页签卡片、弹窗）左上角的
- 外壳（侧栏、页头、标题、页脚）不在这里比，见同目录上一级的 `shell-parity.md`

## 结论

| 比的部分 | 量到的元素（原型 / 工程） | 比了多少项 | 原样比不同的 | 已知差异解释掉的 | 没有解释的 |
| --- | --- | --- | --- | --- | --- |
| 页面：标题区、指标卡、“准入审核”页签 | 235 / 233 | 12420 | 180 | 180 | 0 |
| “意向登记”页签 | 137 / 60 | 2956 | 96 | 96 | 0 |
| “申报核对”页签 | 137 / 137 | 7398 | 28 | 28 | 0 |
| “按大类统计”页签 | 279 / 43 | 2317 | 257 | 257 | 0 |
| “非钢材规模档”页签 | 61 / 61 | 3052 | 10 | 10 | 0 |
| “非钢材规模档”页签：有一条待复核的调整 | 65 / 64 | 3232 | 19 | 19 | 0 |
| 弹窗：准入审核 | 40 / 40 | 2008 | 15 | 15 | 0 |
| 弹窗：通知企业可以接入 | 40 / 22 | 1053 | 42 | 42 | 0 |
| 弹窗：受理范围扩大后批量通知 | 29 / 19 | 869 | 20 | 20 | 0 |
| 弹窗：提醒企业更正经营大类申报 | 41 / 41 | 2013 | 9 | 9 | 0 |
| 弹窗：记录企业的说明 | 37 / 37 | 1773 | 5 | 5 | 0 |
| 弹窗：调整非钢材规模档 | 39 / 39 | 1893 | 0 | 0 | 0 |
| 合计 | | 40984 | 681 | 681 | 0 |

**没有解释的差异：0 条。** 原样比出来的每一条不同都归到了下面“清单一”的某一条已知差异名下；抹平以后按像素比，没有明显不同的像素。

## 逐区块截图对照

原样截的图，没有做任何抹平。左边原型，右边工程。

### 页面：标题区、指标卡、“准入审核”页签

怎么到这个状态：两边都是打开页面的样子（“准入审核”页签）。

**标题区**

| 原型 | 工程 |
| --- | --- |
| ![原型](screenshots/01-page-head.prototype.png) | ![工程](screenshots/01-page-head.project.png) |

**指标卡**

| 原型 | 工程 |
| --- | --- |
| ![原型](screenshots/02-stat-cards.prototype.png) | ![工程](screenshots/02-stat-cards.project.png) |

**页签栏和“准入审核”页签**

| 原型 | 工程 |
| --- | --- |
| ![原型](screenshots/03-tab-admission.prototype.png) | ![工程](screenshots/03-tab-admission.project.png) |

### “意向登记”页签

怎么到这个状态：两边都点“意向登记”页签。

| 原型 | 工程 |
| --- | --- |
| ![原型](screenshots/04-tab-intent.prototype.png) | ![工程](screenshots/04-tab-intent.project.png) |

### “申报核对”页签

怎么到这个状态：两边都点“申报核对”页签。

| 原型 | 工程 |
| --- | --- |
| ![原型](screenshots/05-tab-check.prototype.png) | ![工程](screenshots/05-tab-check.project.png) |

### “按大类统计”页签

怎么到这个状态：两边都点“按大类统计”页签。

| 原型 | 工程 |
| --- | --- |
| ![原型](screenshots/06-tab-stat.prototype.png) | ![工程](screenshots/06-tab-stat.project.png) |

### “非钢材规模档”页签

怎么到这个状态：两边都点“非钢材规模档”页签。

| 原型 | 工程 |
| --- | --- |
| ![原型](screenshots/07-tab-band.prototype.png) | ![工程](screenshots/07-tab-band.project.png) |

### “非钢材规模档”页签：有一条待复核的调整

怎么到这个状态：两边都点“非钢材规模档”页签，点“调整档位”，三个分界填 300、1000、5000，生效日期填 2026-12-24，原因填“第 1 档企业占比过高，区分度不够”，点“提交复核”。

| 原型 | 工程 |
| --- | --- |
| ![原型](screenshots/08-tab-band-pending.prototype.png) | ![工程](screenshots/08-tab-band-pending.project.png) |

### 弹窗：准入审核

怎么到这个状态：点第一份待审核申请的“审核”（原型：无锡恒固紧固件销售有限公司；工程：潍坊兴盛金属材料有限公司）。两边都是企业认证已通过、协议已签、申报的大类都在受理范围内的贸易企业。

| 原型 | 工程 |
| --- | --- |
| ![原型](screenshots/09-dialog-review.prototype.png) | ![工程](screenshots/09-dialog-review.project.png) |

### 弹窗：通知企业可以接入

怎么到这个状态：点“意向登记”页签，点第一家的“通知可以接入”。

| 原型 | 工程 |
| --- | --- |
| ![原型](screenshots/10-dialog-notify-one.prototype.png) | ![工程](screenshots/10-dialog-notify-one.project.png) |

### 弹窗：受理范围扩大后批量通知

怎么到这个状态：点“意向登记”页签，点“受理范围扩大后批量通知”。

| 原型 | 工程 |
| --- | --- |
| ![原型](screenshots/11-dialog-notify-batch.prototype.png) | ![工程](screenshots/11-dialog-notify-batch.project.png) |

### 弹窗：提醒企业更正经营大类申报

怎么到这个状态：点“申报核对”页签，点第一家（昆山正大钢铁有限公司）的“提醒企业”。

| 原型 | 工程 |
| --- | --- |
| ![原型](screenshots/12-dialog-remind.prototype.png) | ![工程](screenshots/12-dialog-remind.project.png) |

### 弹窗：记录企业的说明

怎么到这个状态：点“申报核对”页签，点第一家（昆山正大钢铁有限公司）的“记录说明”。

| 原型 | 工程 |
| --- | --- |
| ![原型](screenshots/13-dialog-explain.prototype.png) | ![工程](screenshots/13-dialog-explain.project.png) |

### 弹窗：调整非钢材规模档

怎么到这个状态：点“非钢材规模档”页签，点“调整档位”。两边都是刚打开、什么都没改的样子。

| 原型 | 工程 |
| --- | --- |
| ![原型](screenshots/14-dialog-band.prototype.png) | ![工程](screenshots/14-dialog-band.project.png) |

### 只截图留档的（不比）

**原型的“登记意向”弹窗。工程没有登记意向的接口，页头的“登记意向”按钮灰着（鼠标停上去有说明），没有这个弹窗**

| 原型 | 工程 |
| --- | --- |
| ![原型](screenshots/15-dialog-add-intent.prototype.png) | ![工程](screenshots/15-dialog-add-intent.project.png) |

**原型的“调整申报核对的参数”弹窗。工程里“调整核对参数”灰着：原型要求调整须另一人复核，后端现在把这两个参数登记成不须复核（提交即生效），要不要复核等业务方确认**

| 原型 | 工程 |
| --- | --- |
| ![原型](screenshots/16-dialog-edit-check.prototype.png) | ![工程](screenshots/16-dialog-edit-check.project.png) |

**原型的“排入非钢材品名字典建设”弹窗。工程的“按大类统计”页签没有接口，表是空的，没有这个弹窗**

![原型](screenshots/17-dialog-plan.prototype.png)

**审核：申报的大类部分不在受理范围内（上面有一句说明）**

![工程](screenshots/18-dialog-review-partial.project.png)

**审核：申报的大类全部不在受理范围内，协议没签。结论是“登记意向（暂不接入）”或“退回补充”**

![工程](screenshots/19-dialog-review-none.project.png)

**审核：加工企业。结论是“暂缓（待业务方确认）”或“退回补充”**

![工程](screenshots/20-dialog-review-processor.project.png)

**提交“暂缓”以后：这一行多一个“放回待审核”；不是待审核的行操作列是“查看”（原型是“重新审核”，接口不让改已经下过的结论）**

![工程](screenshots/21-tab-admission-deferred.project.png)

**放回待审核：要写原因（公共的操作弹窗）。原型没有画**

![工程](screenshots/22-dialog-reopen.project.png)

**查看已退回的申请：只能看，没有表单**

![工程](screenshots/23-dialog-view-returned.project.png)

**别人提交的档位调整：复核人看到“复核通过”“驳回”。原型是“原型：模拟赵启明复核通过”**

![工程](screenshots/24-tab-band-to-approve.project.png)

**复核通过档位调整（公共的操作弹窗）。原型没有画**

![工程](screenshots/25-dialog-band-approve.project.png)

**驳回档位调整：要写原因（公共的操作弹窗）。原型没有画**

![工程](screenshots/26-dialog-band-reject.project.png)

**档位调整复核通过以后“待生效”：后面是“申请撤销”（须复核的变更撤销只是申请）。原型没有画**

![工程](screenshots/27-tab-band-pending-effective.project.png)

**申请生效前撤销：原因必填，写明另一人复核通过才算撤销、复核以前仍按原定时间生效（公共的操作弹窗）。原型没有画**

![工程](screenshots/28-dialog-band-cancel-request.project.png)

**申请以后“撤销待复核”：申请人自己没有复核的操作，“调整档位”灰着。原型没有画**

![工程](screenshots/29-tab-band-cancel-review-applicant.project.png)

**别人申请的撤销：另一人看到“复核通过撤销”“驳回撤销”。原型没有画**

![工程](screenshots/30-tab-band-cancel-review.project.png)

**复核通过撤销：通过以后变更才算撤销（公共的操作弹窗）。原型没有画**

![工程](screenshots/31-dialog-band-cancel-approve.project.png)

**驳回撤销：意见必填（公共的操作弹窗）。原型没有画**

![工程](screenshots/32-dialog-band-cancel-reject.project.png)

**驳回撤销以后回到“待生效”：写明撤销申请被谁驳回、仍按原定时间生效，可以再申请。原型没有画**

![工程](screenshots/33-tab-band-cancel-rejected.project.png)

## 清单一：已知的差异

每一条是有意的，写明了原因和依据。“解释了几条”是把这一条抹平以后消失的不同的条数。

| 编号 | 差异 | 原因 | 依据 | 解释了几条 |
| --- | --- | --- | --- | --- |
| add-intent-no-api | 标题区的“登记意向”按钮：原型能点（弹出登记意向的表单），工程灰着不能点 | 运营手工登记一家意向企业现在没有接口：意向只能由准入申请审核时“登记意向”转入。按钮照原型留着，灰着，鼠标停上去说明等什么。原型的弹窗见“只截图留档的”第 15 张。 | contracts 里 /api/biz/admin/admissions 一组接口（没有新建意向的操作）；OQ-353；第七批规则“页面线不改接口契约” | 8 |
| stat-ns-enterprises-no-api | 指标卡“经营非钢材的下游企业”：原型是示例数（1,260 家，只经营非钢材 412、两类都经营 848），工程写“—” | 已接入企业里经营非钢材的有多少家，现在没有接口（准入申请的接口只有申请，没有已接入企业按经营大类的统计）。卡片照原型画出来，取值写“—”，鼠标停在名称旁的提示上说明等什么。原型这张卡的脚注数字位数多、折成两行，五张卡跟着高了 28 像素，下面的页签卡片位置也跟着变。 | contracts 里没有这个统计；OQ-354 | 21 |
| stat-backlog-no-api | 指标卡“非钢材待映射积压”：原型是示例数（14.7 万行，“原型展示前 6 个原文品名，共 12.4 万行”），工程写“—”，脚注写“等数据接入以后才有” | 待映射积压要等数据接入（M2）有了上传数据才有，现在没有接口。卡片照原型画出来，取值写“—”。原型的脚注是对自己示例数据的说明。 | contracts 里没有这个统计；OQ-354；AGENTS.md“原型里带‘原型’字样的是演示用的” | 7 |
| stat-demo-footnote | 指标卡“待审核的准入申请”的脚注：原型写“原型展示 6 条示例”，工程写“全部申请 6 份” | 原型这句话是对自己示例数据的说明。工程在这个位置写接口取到的申请总数。〔自行决定〕 | AGENTS.md“原型里带‘原型’字样的是演示用的”；contracts 里 listAdminAdmissions | 2 |
| stat-card-numbers | 指标卡“待审核的准入申请”“登记意向”上的数和“准入审核”页签上的角标：原型 5 家、3 家（已通知 1）、角标 5，工程 4 家、1 家（已通知 0）、角标 4 | 数是从接口取到的申请里数出来的，mock 的示例申请（frontend/src/mock/handlers/admission.ts，后端任务按契约写的）和原型的示例不一样：mock 是 4 份待审核、1 份已退回、1 份登记意向。 | frontend/src/mock/handlers/admission.ts；AGENTS.md“原型里的数字是示例数据” | 9 |
| application-no | 申请列表的“申请”一格：原型是申请编号（NA-20261124-006），工程是申请标识（19 位数字），一行放不下折成两行，这一行高 69 像素（原型 58） | 接口没有给人看的申请编号，只有申请标识（雪花号）。列宽照原型的 138 像素没有改，19 位数字放不下。要不要出申请编号等后端和业务方定。 | contracts 里 AdmissionListItem（只有 applicationId）；OQ-358 | 45 |
| admission-view-not-rereview | 申请列表的操作：不是待审核的申请，原型是“重新审核”，工程是“查看” | 接口的状态机不让改已经下过的结论：已通过、已退回、已登记意向的申请运营不能再审（退回、登记意向以后由企业重新提交，才回到待审核）；暂缓的可以“放回待审核”（另有按钮，见“只截图留档的”第 21、22 张）。所以这里只能看。 | contracts 里 reviewAdminAdmission 的说明（申请不在待审核报 3641）、reopenAdminAdmission；PRD 04 的 SM-03；OQ-356 | 3 |
| admission-sample-rows | 申请列表的行：两边都是 6 份示例申请，企业、所在地、申报的大类、规模档、状态都不一样；mock 的申请没有所在地（写“—”）和规模档（空着） | mock 的申请是后端任务按契约写的（frontend/src/mock/handlers/admission.ts），和原型的示例对不上，其中没有填所在地和规模档。两边第一行都是一份待审核、认证已通过、协议已签的申请，结构一样：抹平的办法是两边只留第一行，再把原型这一行里的示例内容（企业、大类、规模档）搬到工程上；企业认证、授权协议、状态、操作四格不搬，照样比。别的状态的行看截图和页面测试。 | frontend/src/mock/handlers/admission.ts；AGENTS.md“原型里的企业名、数字、日期是示例数据”；frontend/tests/views/ns-downstream.test.ts | 95 |
| intent-source-line | 意向列表的“来源”一格：原型是“准入申请转入”“厂家邀请”“自行登记”几种，工程都是“准入申请转入”，下面多一行小字“企业来源：自行登记” | 接口里的意向只有一种来路：准入申请审核时登记意向（没有运营手工登记、企业自行登记意向的接口）。申请上带的是企业的入驻来源（厂家带动、自主注册……），不是意向的来源，另写一行小字。〔自行决定〕 | contracts 里 AdmissionListItem.source 的说明；OQ-353、OQ-355 | 2 |
| intent-contact-phone | 意向列表的“联系人”一格：原型是姓名加打了码的手机号（郑经理 138****2207），工程只有姓名 | 接口只给申请提交人的姓名（contactName），没有手机号。 | contracts 里 AdmissionListItem.contactName；OQ-355 | 1 |
| intent-sample-rows | 意向列表的行：原型 4 家示例（3 家等待、1 家已通知），mock 1 家（等待）；企业、所在地、登记日期不一样 | mock 的示例申请里只有一份登记了意向（frontend/src/mock/handlers/admission.ts），没有所在地。两边第一行都是一家等待受理范围扩大的企业，结构一样：抹平的办法是去掉原型后三行，把原型第一行的企业、登记日期搬到工程上；经营的货物、来源、状态、操作四格照样比。已通知的行看页面测试。 | frontend/src/mock/handlers/admission.ts；AGENTS.md“原型里的企业名、日期是示例数据”；frontend/tests/views/ns-downstream.test.ts“通知以后” | 57 |
| intent-rank-sample | “意向里出现最多的货物”：原型 5 行（水泥 52 家……），工程 1 行（电线电缆 1 家） | 原型的家数是在示例意向上加了一组写死的底数（水泥 52、五金工具 44……）算出来的演示数。工程按接口取到的、还在等的意向数出来；mock 里只有一家。抹平的办法是去掉原型后四行，把原型第一行的货物和家数搬到工程上。 | docs/prototype/admin/ns-downstream.html 的 goodsRank（base 那一组数）；AGENTS.md“原型里的数字是示例数据” | 34 |
| check-edit-blocked | 说明框里的“调整核对参数”：原型是能点的链接（弹出调整的表单，提交复核），工程是灰字，不能点 | 原型写“调整须另一人复核”；后端现在把这两个参数（连续月数、占比下限）登记成不须复核，提交就生效。要不要复核是业务问题，没有定以前取最保守的做法：不让从这里提交，灰着，鼠标停上去说明原因。接口改成须复核以后，页面照原型弹出表单、提交复核（页面测试里走过这条路）。原型的弹窗见“只截图留档的”第 16 张。 | contracts 里 listParams 返回的 reviewRequired；后端 sdp-common 的 PlatformParams 里 OTHER_DECLARATION_CHECK_MONTHS、OTHER_DECLARATION_CHECK_SHARE_PERCENT 的登记（没有写 reviewRequired）；OQ-352；frontend/tests/views/ns-downstream.tabs.test.ts“调整核对参数” | 7 |
| check-city-name | 核对列表里企业名称下面的所在地：原型是“江苏 · 苏州”，工程是“苏州市” | 接口只给所在城市的名称（cityName），没有省。 | contracts 里 ListingCheck.cityName；OQ-358 | 4 |
| check-ns-colour | 核对列表“申报的经营大类”里的非钢材大类（配套辅材）：原型是绿色的标签，工程是蓝色的（和钢材的一样） | 核对结果的接口只给大类的编码、名称和“有没有数据”，没有给这个大类是不是钢材，页面分不出来，不猜。申报了没有数据的大类标红，两边一样。 | contracts 里 ListingCheckCategory（categoryCode、name、noData）；OQ-359 | 12 |
| check-mismatch-text | “不符的地方”的写法：原型是示例的句子（“连续 4 个月上传了没有申报的‘配套辅材’（钢筋连接套筒）”“原来只申报……，上传里有……”），工程按接口的字段拼（“连续 3 个月上传了没有申报的‘配套辅材’”），已更正的那一家写“—” | 接口给的是：看的是连续几个月、哪些大类上传了没有申报、哪些申报了没有数据；没有品名（括号里的“钢筋连接套筒”），也没有“原来申报的是什么”。月数用的是接口给的这一家自己的月数，mock 的四家都是 3 个月。已更正的企业现在已经对得上，接口里没有不符的大类，写“—”，更正的经过在状态下面的说明里。 | contracts 里 ListingCheck（months、declared[].noData、distribution[].declared、note）；OQ-359；frontend/tests/views/ns-downstream.units.test.ts“不符的地方” | 17 |
| stat-demo-mark | 表上面那句话最后的“数字为示例。”：工程没有 | 这半句是原型对自己示例数据的说明。 | AGENTS.md“原型里的数字是示例数据” | 1 |
| stat-tab-no-api | “按大类统计”整个页签：原型是 9 个大类的示例数（申报企业、在传企业、待映射积压）和 6 个待映射的原文品名（可以“排入字典建设”），工程两张表都只有表头，表里说明等什么 | 各大类的申报企业数、在传企业数、待映射积压和待映射的原文品名，都要等数据接入（M2）有了上传数据才有，现在没有接口；“排入字典建设”也没有接口。两张表的表头照原型画出来，表里写明等什么，不编数。抹平的办法是把原型两张表的行去掉，工程的说明也去掉，比表头和上下的文字。原型的“排入字典建设”弹窗见“只截图留档的”第 17 张。 | contracts 里没有这些统计；docs/dev/tasks/M1.md 的 T-M1-20；OQ-354 | 254 |
| band-count-no-api | 四档下面的“申报企业 486 家（39%）”：工程写“申报企业 — 家” | 每一档有多少家企业申报，现在没有接口。位置照原型留着，取值写“—”，鼠标停上去说明等什么。 | contracts 里没有这个统计；OQ-354 | 16 |
| band-demo-approve | 待复核的调整后面：原型有一个“原型：模拟赵启明复核通过”的链接，工程没有 | 这个链接是原型演示用的（自己写着“原型：模拟……”）。工程里复核由另一个登录的人做：提交人自己只看到“撤回”，别人看到“复核通过”“驳回”（见“只截图留档的”第 24 至 26 张）。链接后面那个全角空格是它和“撤回”之间的分隔，一起去掉。 | AGENTS.md“原型里带‘原型’字样的是演示用的”；contracts 里 ParamChange 的 canApprove、canWithdraw | 1 |
| band-label-format | 待复核的调整里第 3 档的写法：原型“1000 万–5000 万元”，工程“1000–5000 万元” | 档位的写法按后端的规则（NonSteelBand.label：两头都不到 1 亿元时只在后面写一次“万元”），和接口返回的写法、上游名录里的筛选项一致。原型自己的写法前后不一样：第 2 档“300–1000 万元”，第 3 档“1000 万–5000 万元”。用原型现行的分界值（500、2000、10000）时两边一字不差（见“非钢材规模档”页签的比对）。〔自行决定〕 | 后端 sdp-enterprise 的 NonSteelBand.label；frontend/tests/views/ns-downstream.units.test.ts“一档的写法和后端 NonSteelBand.label 的六个例子一样” | 1 |
| band-edit-blocked-inflight | 有一条待复核的调整时，“调整档位”按钮：原型还能点，工程灰着 | 后端规定同一个对象同时只能有一条在途的变更（再提交报 3531）。所以有在途的调整时按钮灰着，鼠标停上去说明“已有一条在途的调整，处理完才能再提交”。原型里再提交一次会把前一条直接盖掉。 | contracts 里 submitParamChange 的 409（3531 已有在途的变更）；ParamObject.inFlight | 7 |
| review-sample | 准入审核弹窗里的企业：原型是“无锡恒固紧固件销售有限公司”（只经营非钢材，配套辅材，规模档“非钢材 500–2000 万元”），工程是“潍坊兴盛金属材料有限公司”（钢材和非钢材都经营，建筑钢材、配套辅材，规模档“—”） | 两边各自示例里第一份待审核的申请，企业不一样；mock 的申请没有填规模档。属性表的列宽跟着内容变。抹平的办法是把原型的标题和这三项取值搬到工程上；结论、说明、提示、按钮照样比。 | frontend/src/mock/handlers/admission.ts；AGENTS.md“原型里的企业名是示例数据” | 15 |
| notify-one-no-fields | “通知企业可以接入”弹窗：原型有两项要填（“已开放受理的”多选、“通知方式”多选），工程没有表单；“已开放受理的”是属性表里的一行（后端算出来的），提示多一句“通知经通知中心发给企业，这里不选通知方式。” | 接口不带参数：它申报的大类里哪些已经在受理范围内由后端判断（都不在的报 3650，通知发不出去），不由运营选；通知走通知中心，按事件配置的渠道发，接口没有通知方式。所以这两项不让填，把后端的判断结果写在属性表里。抹平的办法是去掉原型的两项、去掉工程属性表里多的一行，提示用工程的文字。 | contracts 里 notifyAdminAdmissionScopeOpened（没有请求体，3650）；OQ-355 | 40 |
| notify-one-sample | “通知企业可以接入”弹窗里的企业和登记日期：两边各自示例里的第一家意向企业 | 示例数据不同（原型：宁波海曙电缆销售有限公司，2026-11-19；mock：邯郸盛达钢铁贸易有限公司，2026-11-24）。属性表的列宽跟着内容变。 | frontend/src/mock/handlers/admission.ts；AGENTS.md“原型里的企业名、日期是示例数据” | 2 |
| notify-batch-no-channel | “受理范围扩大后批量通知”弹窗：原型有“通知方式”（短信、邮件），工程没有，多一段提示“只能选已经在受理范围内的大类，还没有开放的后端会拒绝。通知经通知中心发给企业，这里不选通知方式。” | 接口只收大类的编码：通知走通知中心，按事件配置的渠道发，没有通知方式；选的大类还不在受理范围内的后端拒绝（3650），所以加一段提示。 | contracts 里 notifyAdminAdmissionScopeOpenedByCategories（categoryCodes，3650）；OQ-355 | 20 |

<details><summary>页面：标题区、指标卡、“准入审核”页签：已知差异解释掉的 180 条（点开看）</summary>

| 元素 | 哪一项 | 原型 | 工程 | 归到 |
| --- | --- | --- | --- | --- |
| 标题区/按钮[登记意向] | backgroundColor | rgb(64, 158, 255) | rgb(160, 207, 255) | add-intent-no-api |
| 标题区/按钮[登记意向] | borderTopColor | rgb(64, 158, 255) | rgb(160, 207, 255) | add-intent-no-api |
| 标题区/按钮[登记意向] | borderRightColor | rgb(64, 158, 255) | rgb(160, 207, 255) | add-intent-no-api |
| 标题区/按钮[登记意向] | borderBottomColor | rgb(64, 158, 255) | rgb(160, 207, 255) | add-intent-no-api |
| 标题区/按钮[登记意向] | borderLeftColor | rgb(64, 158, 255) | rgb(160, 207, 255) | add-intent-no-api |
| 标题区/按钮[登记意向] | cursor | pointer | not-allowed | add-intent-no-api |
| 标题区/按钮[登记意向]/不可点 | 文字 | false | true | add-intent-no-api |
| 标题区/按钮[登记意向]/图标 | cursor | pointer | not-allowed | add-intent-no-api |
| 指标卡 | 高 | 134.89 | 106.89 | stat-ns-enterprises-no-api |
| 指标卡1 | 高 | 134.89 | 106.89 | stat-ns-enterprises-no-api |
| 指标卡1/数值 | 文字 | 1,260家 | —家 | stat-ns-enterprises-no-api |
| 指标卡1/单位 | 位置 x | 86.08 | 47 | stat-ns-enterprises-no-api |
| 指标卡1/脚注 | 高 | 42 | 14 | stat-ns-enterprises-no-api |
| 指标卡1/脚注1 | 文字 | 只经营非钢材 412 | 只经营非钢材 — | stat-ns-enterprises-no-api |
| 指标卡1/脚注1 | 宽 | 94.95 | 87.13 | stat-ns-enterprises-no-api |
| 指标卡1/脚注2 | 文字 | 两类都经营 848 | 两类都经营 — | stat-ns-enterprises-no-api |
| 指标卡1/脚注2 | 位置 x | 17 | 118.13 | stat-ns-enterprises-no-api |
| 指标卡1/脚注2 | 位置 y | 105.89 | 77.89 | stat-ns-enterprises-no-api |
| 指标卡1/脚注2 | 宽 | 82.95 | 75.13 | stat-ns-enterprises-no-api |
| 指标卡2 | 高 | 134.89 | 106.89 | stat-ns-enterprises-no-api |
| 指标卡2/数值 | 文字 | 5家 | 4家 | stat-card-numbers |
| 指标卡2/脚注1 | 文字 | 原型展示 6 条示例 | 全部申请 6 份 | stat-demo-footnote |
| 指标卡2/脚注1 | 宽 | 96.86 | 72.86 | stat-demo-footnote |
| 指标卡3 | 高 | 134.89 | 106.89 | stat-ns-enterprises-no-api |
| 指标卡3/数值 | 文字 | 3家 | 1家 | stat-card-numbers |
| 指标卡3/脚注1 | 文字 | 已通知 1 | 已通知 0 | stat-card-numbers |
| 指标卡4 | 高 | 134.89 | 106.89 | stat-ns-enterprises-no-api |
| 指标卡5 | 高 | 134.89 | 106.89 | stat-ns-enterprises-no-api |
| 指标卡5/数值 | 文字 | 14.7万行 | —万行 | stat-backlog-no-api |
| 指标卡5/单位 | 位置 x | 71.61 | 47 | stat-backlog-no-api |
| 指标卡5/脚注 | 高 | 28 | 14 | stat-backlog-no-api |
| 指标卡5/脚注1 | 文字 | 原型展示前 6 个原文品名，共 12.4 万行 | 等数据接入以后才有 | stat-backlog-no-api |
| 指标卡5/脚注1 | 宽 | 191.61 | 108 | stat-backlog-no-api |
| 指标卡5/脚注1 | 高 | 28 | 14 | stat-backlog-no-api |
| 指标卡5/脚注1/数 | 存在 | 有 | 没有 | stat-backlog-no-api |
| 页签卡片 | 位置 y | 250.48 | 222.48 | stat-ns-enterprises-no-api |
| 页签卡片 | 高 | 600.16 | 655.16 | application-no |
| 页签[准入审核]/角标 | 文字 | 5 | 4 | stat-card-numbers |
| 申请表 | 高 | 388.52 | 443.52 | application-no |
| 申请表/表 | 高 | 388.52 | 443.52 | application-no |
| 申请表/第1行 | 高 | 58 | 69 | application-no |
| 申请表/第1行/第1格 | 文字 | NA-20261124-0062026-11-24 09:12 | 74000000000000000012026-11-24 09:30 | application-no |
| 申请表/第1行/第1格 | 高 | 58 | 69 | application-no |
| 申请表/第1行/第2格 | 文字 | 无锡恒固紧固件销售有限公司江苏 · 无锡 · 只经营非钢材 | 潍坊兴盛金属材料有限公司— · 钢材和非钢材都经营 | admission-sample-rows |
| 申请表/第1行/第2格 | 高 | 58 | 69 | application-no |
| 申请表/第1行/第3格 | 文字 | 配套辅材全部在受理范围内 | 建筑钢材配套辅材全部在受理范围内 | admission-sample-rows |
| 申请表/第1行/第3格 | 高 | 58 | 69 | application-no |
| 申请表/第1行/第3格/大类[配套辅材] | 宽 | 92 | 66 | admission-sample-rows |
| 申请表/第1行/第3格/大类[配套辅材] | 高 | 25 | 24 | admission-sample-rows |
| 申请表/第1行/第3格/大类[配套辅材]/主营 | 文字 | true | false | admission-sample-rows |
| 申请表/第1行/第4格 | 文字 | 非钢材 500–2000 万元 | （空） | admission-sample-rows |
| 申请表/第1行/第4格 | 高 | 58 | 69 | application-no |
| 申请表/第1行/第5格 | 高 | 58 | 69 | application-no |
| 申请表/第1行/第6格 | 高 | 58 | 69 | application-no |
| 申请表/第1行/第7格 | 高 | 58 | 69 | application-no |
| 申请表/第1行/第8格 | 高 | 58 | 69 | application-no |
| 申请表/第2行 | 高 | 58 | 69 | application-no |
| 申请表/第2行/第1格 | 文字 | NA-20261124-0042026-11-24 08:40 | 74000000000000000022026-11-23 09:30 | application-no |
| 申请表/第2行/第1格 | 高 | 58 | 69 | application-no |
| 申请表/第2行/第2格 | 文字 | 常州凯盛钢管扣件有限公司江苏 · 常州 · 钢材和非钢材都经营 | 南京鼎力实业有限公司— · 只经营非钢材 | admission-sample-rows |
| 申请表/第2行/第2格 | 高 | 58 | 69 | application-no |
| 申请表/第2行/第3格 | 文字 | 管材配套辅材全部在受理范围内 | 配套辅材五金工具部分不在受理范围内，只接收范围内的 | admission-sample-rows |
| 申请表/第2行/第3格 | 高 | 58 | 69 | application-no |
| 申请表/第2行/第3格/大类[管材] | 存在 | 有 | 没有 | admission-sample-rows |
| 申请表/第2行/第3格/大类[管材]/主营 | 存在 | 有 | 没有 | admission-sample-rows |
| 申请表/第2行/第3格/大类[配套辅材] | 宽 | 66 | 92 | admission-sample-rows |
| 申请表/第2行/第3格/大类[配套辅材] | 高 | 24 | 25 | admission-sample-rows |
| 申请表/第2行/第3格/大类[配套辅材]/主营 | 文字 | false | true | admission-sample-rows |
| 申请表/第2行/第4格 | 文字 | 非钢材 500 万元以下钢材 5–10 万吨 | （空） | admission-sample-rows |
| 申请表/第2行/第4格 | 高 | 58 | 69 | application-no |
| 申请表/第2行/第5格 | 高 | 58 | 69 | application-no |
| 申请表/第2行/第6格 | 高 | 58 | 69 | application-no |
| 申请表/第2行/第7格 | 高 | 58 | 69 | application-no |
| 申请表/第2行/第8格 | 高 | 58 | 69 | application-no |
| 申请表/第3行 | 高 | 58 | 69 | application-no |
| 申请表/第3行/第1格 | 文字 | NA-20261123-0112026-11-23 16:25 | 74000000000000000032026-11-22 09:30 | application-no |
| 申请表/第3行/第1格 | 高 | 58 | 69 | application-no |
| 申请表/第3行/第2格 | 文字 | 徐州广厦建材有限公司江苏 · 徐州 · 只经营非钢材 | 南京广源金属材料有限公司— · 只经营非钢材 | admission-sample-rows |
| 申请表/第3行/第2格 | 高 | 58 | 69 | application-no |
| 申请表/第3行/第3格 | 文字 | 配套辅材水泥部分不在受理范围内，只接收范围内的 | 水泥砂石全部不在受理范围内 | admission-sample-rows |
| 申请表/第3行/第3格 | 高 | 58 | 69 | application-no |
| 申请表/第3行/第3格/大类[配套辅材] | 存在 | 有 | 没有 | admission-sample-rows |
| 申请表/第3行/第3格/大类[配套辅材]/主营 | 存在 | 有 | 没有 | admission-sample-rows |
| 申请表/第3行/第3格/大类[水泥] | 宽 | 42 | 68 | admission-sample-rows |
| 申请表/第3行/第3格/大类[水泥] | 高 | 24 | 25 | admission-sample-rows |
| 申请表/第3行/第3格/大类[水泥]/主营 | 文字 | false | true | admission-sample-rows |
| 申请表/第3行/第4格 | 文字 | 非钢材 2000 万–1 亿元 | （空） | admission-sample-rows |
| 申请表/第3行/第4格 | 高 | 58 | 69 | application-no |
| 申请表/第3行/第5格 | 高 | 58 | 69 | application-no |
| 申请表/第3行/第6格 | 高 | 58 | 69 | application-no |
| 申请表/第3行/第7格 | 高 | 58 | 69 | application-no |
| 申请表/第3行/第8格 | 高 | 58 | 69 | application-no |
| 申请表/第4行 | 高 | 58 | 69 | application-no |
| 申请表/第4行/第1格 | 文字 | NA-20261123-0072026-11-23 11:03 | 74000000000000000042026-11-21 09:30 | application-no |
| 申请表/第4行/第1格 | 高 | 58 | 69 | application-no |
| 申请表/第4行/第2格 | 文字 | 南通瑞达五金机电有限公司江苏 · 南通 · 只经营非钢材 | 成都裕丰实业有限公司— · 加工企业 | admission-sample-rows |
| 申请表/第4行/第2格 | 高 | 58 | 69 | application-no |
| 申请表/第4行/第3格 | 文字 | 五金工具电线电缆全部不在受理范围内 | 中厚板全部在受理范围内 | admission-sample-rows |
| 申请表/第4行/第3格 | 高 | 58 | 69 | application-no |
| 申请表/第4行/第3格/大类[五金工具] | 存在 | 有 | 没有 | admission-sample-rows |
| 申请表/第4行/第3格/大类[五金工具]/主营 | 存在 | 有 | 没有 | admission-sample-rows |
| 申请表/第4行/第3格/大类[电线电缆] | 存在 | 有 | 没有 | admission-sample-rows |
| 申请表/第4行/第3格/大类[电线电缆]/主营 | 存在 | 有 | 没有 | admission-sample-rows |
| 申请表/第4行/第4格 | 文字 | 非钢材 500–2000 万元 | （空） | admission-sample-rows |
| 申请表/第4行/第4格 | 高 | 58 | 69 | application-no |
| 申请表/第4行/第5格 | 高 | 58 | 69 | application-no |
| 申请表/第4行/第6格 | 高 | 58 | 69 | application-no |
| 申请表/第4行/第7格 | 高 | 58 | 69 | application-no |
| 申请表/第4行/第8格 | 高 | 58 | 69 | application-no |
| 申请表/第5行 | 高 | 58 | 69.52 | admission-sample-rows |
| 申请表/第5行/第1格 | 文字 | NA-20261122-0032026-11-22 14:48 | 74000000000000000052026-11-20 09:30 | application-no |
| 申请表/第5行/第1格 | 高 | 58 | 69.52 | admission-sample-rows |
| 申请表/第5行/第2格 | 文字 | 扬州金桥金属加工厂江苏 · 扬州 · 加工企业 | 天津汇通物资有限公司— · 只经营钢材 | admission-sample-rows |
| 申请表/第5行/第2格 | 高 | 58 | 69.52 | admission-sample-rows |
| 申请表/第5行/第3格 | 文字 | 热轧板卷配套辅材全部在受理范围内 | 管材全部在受理范围内 | admission-sample-rows |
| 申请表/第5行/第3格 | 高 | 58 | 69.52 | admission-sample-rows |
| 申请表/第5行/第3格/大类[热轧板卷] | 存在 | 有 | 没有 | admission-sample-rows |
| 申请表/第5行/第3格/大类[热轧板卷]/主营 | 存在 | 有 | 没有 | admission-sample-rows |
| 申请表/第5行/第3格/大类[配套辅材] | 存在 | 有 | 没有 | admission-sample-rows |
| 申请表/第5行/第3格/大类[配套辅材]/主营 | 存在 | 有 | 没有 | admission-sample-rows |
| 申请表/第5行/第4格 | 文字 | 非钢材 500 万元以下钢材 1–5 万吨 | （空） | admission-sample-rows |
| 申请表/第5行/第4格 | 高 | 58 | 69.52 | admission-sample-rows |
| 申请表/第5行/第5格 | 文字 | 已通过 | 未通过 | admission-sample-rows |
| 申请表/第5行/第5格 | 高 | 58 | 69.52 | admission-sample-rows |
| 申请表/第5行/第5格/标签 | color | rgb(103, 194, 58) | rgb(245, 108, 108) | admission-sample-rows |
| 申请表/第5行/第5格/标签 | borderTopColor | rgb(179, 225, 157) | rgb(250, 182, 182) | admission-sample-rows |
| 申请表/第5行/第5格/标签 | borderRightColor | rgb(179, 225, 157) | rgb(250, 182, 182) | admission-sample-rows |
| 申请表/第5行/第5格/标签 | borderBottomColor | rgb(179, 225, 157) | rgb(250, 182, 182) | admission-sample-rows |
| 申请表/第5行/第5格/标签 | borderLeftColor | rgb(179, 225, 157) | rgb(250, 182, 182) | admission-sample-rows |
| 申请表/第5行/第6格 | 高 | 58 | 69.52 | admission-sample-rows |
| 申请表/第5行/第7格 | 文字 | 待审核 | 已退回2026-11-24 退回，等企业补充 | admission-sample-rows |
| 申请表/第5行/第7格 | 高 | 58 | 69.52 | admission-sample-rows |
| 申请表/第5行/第7格/标签 | color | rgb(230, 162, 60) | rgb(144, 147, 153) | admission-sample-rows |
| 申请表/第5行/第7格/标签 | backgroundColor | rgb(253, 246, 236) | rgb(244, 244, 245) | admission-sample-rows |
| 申请表/第5行/第7格/标签 | borderTopColor | rgb(250, 236, 216) | rgb(233, 233, 235) | admission-sample-rows |
| 申请表/第5行/第7格/标签 | borderRightColor | rgb(250, 236, 216) | rgb(233, 233, 235) | admission-sample-rows |
| 申请表/第5行/第7格/标签 | borderBottomColor | rgb(250, 236, 216) | rgb(233, 233, 235) | admission-sample-rows |
| 申请表/第5行/第7格/标签 | borderLeftColor | rgb(250, 236, 216) | rgb(233, 233, 235) | admission-sample-rows |
| 申请表/第5行/第8格 | 文字 | 审核 | 查看 | admission-sample-rows |
| 申请表/第5行/第8格 | 高 | 58 | 69.52 | admission-sample-rows |
| 申请表/第5行/第8格/按钮[审核] | 存在 | 有 | 没有 | admission-sample-rows |
| 申请表/第6行 | 高 | 69.52 | 69 | admission-sample-rows |
| 申请表/第6行/第1格 | 文字 | NA-20261120-0092026-11-20 10:17 | 74000000000000000062026-11-19 09:30 | application-no |
| 申请表/第6行/第1格 | 高 | 69.52 | 69 | admission-sample-rows |
| 申请表/第6行/第2格 | 文字 | 苏州固联建筑配件有限公司江苏 · 苏州 · 只经营非钢材 | 邯郸盛达钢铁贸易有限公司— · 只经营非钢材 | admission-sample-rows |
| 申请表/第6行/第2格 | 高 | 69.52 | 69 | admission-sample-rows |
| 申请表/第6行/第3格 | 文字 | 配套辅材全部在受理范围内 | 电线电缆全部不在受理范围内 | admission-sample-rows |
| 申请表/第6行/第3格 | 高 | 69.52 | 69 | admission-sample-rows |
| 申请表/第6行/第3格/大类[配套辅材] | 存在 | 有 | 没有 | admission-sample-rows |
| 申请表/第6行/第3格/大类[配套辅材]/主营 | 存在 | 有 | 没有 | admission-sample-rows |
| 申请表/第6行/第4格 | 文字 | 非钢材 2000 万–1 亿元 | （空） | admission-sample-rows |
| 申请表/第6行/第4格 | 高 | 69.52 | 69 | admission-sample-rows |
| 申请表/第6行/第5格 | 高 | 69.52 | 69 | admission-sample-rows |
| 申请表/第6行/第6格 | 高 | 69.52 | 69 | admission-sample-rows |
| 申请表/第6行/第7格 | 文字 | 已通过2026-08-05 入驻（示例企业） | 已登记意向已转入意向登记 | admission-sample-rows |
| 申请表/第6行/第7格 | 高 | 69.52 | 69 | admission-sample-rows |
| 申请表/第6行/第7格/标签 | color | rgb(103, 194, 58) | rgb(144, 147, 153) | admission-sample-rows |
| 申请表/第6行/第7格/标签 | backgroundColor | rgb(240, 249, 235) | rgb(244, 244, 245) | admission-sample-rows |
| 申请表/第6行/第7格/标签 | borderTopColor | rgb(225, 243, 216) | rgb(233, 233, 235) | admission-sample-rows |
| 申请表/第6行/第7格/标签 | borderRightColor | rgb(225, 243, 216) | rgb(233, 233, 235) | admission-sample-rows |
| 申请表/第6行/第7格/标签 | borderBottomColor | rgb(225, 243, 216) | rgb(233, 233, 235) | admission-sample-rows |
| 申请表/第6行/第7格/标签 | borderLeftColor | rgb(225, 243, 216) | rgb(233, 233, 235) | admission-sample-rows |
| 申请表/第6行/第8格 | 文字 | 重新审核 | 查看 | admission-view-not-rereview |
| 申请表/第6行/第8格 | 高 | 69.52 | 69 | admission-sample-rows |
| 申请表/第6行/第8格/按钮[重新审核] | 存在 | 有 | 没有 | admission-view-not-rereview |
| 申请表/第1行/第3格/大类[建筑钢材] | 存在 | 没有 | 有 | admission-sample-rows |
| 申请表/第1行/第3格/大类[建筑钢材]/主营 | 存在 | 没有 | 有 | admission-sample-rows |
| 申请表/第2行/第3格/大类[五金工具] | 存在 | 没有 | 有 | admission-sample-rows |
| 申请表/第2行/第3格/大类[五金工具]/主营 | 存在 | 没有 | 有 | admission-sample-rows |
| 申请表/第3行/第3格/大类[砂石] | 存在 | 没有 | 有 | admission-sample-rows |
| 申请表/第3行/第3格/大类[砂石]/主营 | 存在 | 没有 | 有 | admission-sample-rows |
| 申请表/第4行/第3格/大类[中厚板] | 存在 | 没有 | 有 | admission-sample-rows |
| 申请表/第4行/第3格/大类[中厚板]/主营 | 存在 | 没有 | 有 | admission-sample-rows |
| 申请表/第5行/第3格/大类[管材] | 存在 | 没有 | 有 | admission-sample-rows |
| 申请表/第5行/第3格/大类[管材]/主营 | 存在 | 没有 | 有 | admission-sample-rows |
| 申请表/第5行/第7格/小字 | 存在 | 没有 | 有 | admission-sample-rows |
| 申请表/第5行/第8格/按钮[查看] | 存在 | 没有 | 有 | admission-sample-rows |
| 申请表/第6行/第3格/大类[电线电缆] | 存在 | 没有 | 有 | admission-sample-rows |
| 申请表/第6行/第3格/大类[电线电缆]/主营 | 存在 | 没有 | 有 | admission-sample-rows |
| 申请表/第6行/第8格/按钮[查看] | 存在 | 没有 | 有 | admission-view-not-rereview |

</details>

<details><summary>“意向登记”页签：已知差异解释掉的 96 条（点开看）</summary>

| 元素 | 哪一项 | 原型 | 工程 | 归到 |
| --- | --- | --- | --- | --- |
| 页签卡片 | 位置 y | 250.48 | 222.48 | stat-ns-enterprises-no-api |
| 页签卡片 | 高 | 607.52 | 308 | intent-rank-sample |
| 页签[准入审核]/角标 | 文字 | 5 | 4 | stat-card-numbers |
| 意向表 | 高 | 251.52 | 80 | intent-sample-rows |
| 意向表/表 | 高 | 251.52 | 80 | intent-sample-rows |
| 意向表/行数 | 文字 | 4 | 1 | intent-sample-rows |
| 意向表/第1行/第1格 | 文字 | 宁波海曙电缆销售有限公司浙江 · 宁波 | 邯郸盛达钢铁贸易有限公司— | intent-sample-rows |
| 意向表/第1行/第3格 | 文字 | 准入申请转入 | 准入申请转入企业来源：自行登记 | intent-source-line |
| 意向表/第1行/第4格 | 文字 | 2026-11-19 | 2026-11-24 | intent-sample-rows |
| 意向表/第1行/第5格 | 文字 | 郑经理 138****2207 | 联系人6 | intent-contact-phone |
| 意向表/第2行 | 存在 | 有 | 没有 | intent-sample-rows |
| 意向表/第2行/第1格 | 存在 | 有 | 没有 | intent-sample-rows |
| 意向表/第2行/第1格/名称 | 存在 | 有 | 没有 | intent-sample-rows |
| 意向表/第2行/第1格/名称下面的小字 | 存在 | 有 | 没有 | intent-sample-rows |
| 意向表/第2行/第2格 | 存在 | 有 | 没有 | intent-sample-rows |
| 意向表/第2行/第2格/大类[水泥] | 存在 | 有 | 没有 | intent-sample-rows |
| 意向表/第2行/第2格/大类[水泥]/主营 | 存在 | 有 | 没有 | intent-sample-rows |
| 意向表/第2行/第2格/大类[砂石] | 存在 | 有 | 没有 | intent-sample-rows |
| 意向表/第2行/第2格/大类[砂石]/主营 | 存在 | 有 | 没有 | intent-sample-rows |
| 意向表/第2行/第3格 | 存在 | 有 | 没有 | intent-sample-rows |
| 意向表/第2行/第4格 | 存在 | 有 | 没有 | intent-sample-rows |
| 意向表/第2行/第4格/数字 | 存在 | 有 | 没有 | intent-sample-rows |
| 意向表/第2行/第5格 | 存在 | 有 | 没有 | intent-sample-rows |
| 意向表/第2行/第6格 | 存在 | 有 | 没有 | intent-sample-rows |
| 意向表/第2行/第6格/标签 | 存在 | 有 | 没有 | intent-sample-rows |
| 意向表/第2行/第7格 | 存在 | 有 | 没有 | intent-sample-rows |
| 意向表/第2行/第7格/按钮[通知可以接入] | 存在 | 有 | 没有 | intent-sample-rows |
| 意向表/第3行 | 存在 | 有 | 没有 | intent-sample-rows |
| 意向表/第3行/第1格 | 存在 | 有 | 没有 | intent-sample-rows |
| 意向表/第3行/第1格/名称 | 存在 | 有 | 没有 | intent-sample-rows |
| 意向表/第3行/第1格/名称下面的小字 | 存在 | 有 | 没有 | intent-sample-rows |
| 意向表/第3行/第2格 | 存在 | 有 | 没有 | intent-sample-rows |
| 意向表/第3行/第2格/大类[五金工具] | 存在 | 有 | 没有 | intent-sample-rows |
| 意向表/第3行/第2格/大类[五金工具]/主营 | 存在 | 有 | 没有 | intent-sample-rows |
| 意向表/第3行/第2格/大类[焊材] | 存在 | 有 | 没有 | intent-sample-rows |
| 意向表/第3行/第2格/大类[焊材]/主营 | 存在 | 有 | 没有 | intent-sample-rows |
| 意向表/第3行/第3格 | 存在 | 有 | 没有 | intent-sample-rows |
| 意向表/第3行/第4格 | 存在 | 有 | 没有 | intent-sample-rows |
| 意向表/第3行/第4格/数字 | 存在 | 有 | 没有 | intent-sample-rows |
| 意向表/第3行/第5格 | 存在 | 有 | 没有 | intent-sample-rows |
| 意向表/第3行/第6格 | 存在 | 有 | 没有 | intent-sample-rows |
| 意向表/第3行/第6格/标签 | 存在 | 有 | 没有 | intent-sample-rows |
| 意向表/第3行/第7格 | 存在 | 有 | 没有 | intent-sample-rows |
| 意向表/第3行/第7格/按钮[通知可以接入] | 存在 | 有 | 没有 | intent-sample-rows |
| 意向表/第4行 | 存在 | 有 | 没有 | intent-sample-rows |
| 意向表/第4行/第1格 | 存在 | 有 | 没有 | intent-sample-rows |
| 意向表/第4行/第1格/名称 | 存在 | 有 | 没有 | intent-sample-rows |
| 意向表/第4行/第1格/名称下面的小字 | 存在 | 有 | 没有 | intent-sample-rows |
| 意向表/第4行/第2格 | 存在 | 有 | 没有 | intent-sample-rows |
| 意向表/第4行/第2格/大类[紧固件] | 存在 | 有 | 没有 | intent-sample-rows |
| 意向表/第4行/第2格/大类[紧固件]/主营 | 存在 | 有 | 没有 | intent-sample-rows |
| 意向表/第4行/第3格 | 存在 | 有 | 没有 | intent-sample-rows |
| 意向表/第4行/第4格 | 存在 | 有 | 没有 | intent-sample-rows |
| 意向表/第4行/第4格/数字 | 存在 | 有 | 没有 | intent-sample-rows |
| 意向表/第4行/第5格 | 存在 | 有 | 没有 | intent-sample-rows |
| 意向表/第4行/第6格 | 存在 | 有 | 没有 | intent-sample-rows |
| 意向表/第4行/第6格/小字 | 存在 | 有 | 没有 | intent-sample-rows |
| 意向表/第4行/第6格/标签 | 存在 | 有 | 没有 | intent-sample-rows |
| 意向表/第4行/第7格 | 存在 | 有 | 没有 | intent-sample-rows |
| 意向表/第4行/第7格/灰字 | 存在 | 有 | 没有 | intent-sample-rows |
| 货物排行的标题 | 位置 y | 373.52 | 202 | intent-sample-rows |
| 货物排行 | 位置 y | 397.52 | 226 | intent-sample-rows |
| 货物排行 | 高 | 193 | 65 | intent-rank-sample |
| 货物排行/表 | 高 | 193 | 65 | intent-rank-sample |
| 货物排行/行数 | 文字 | 5 | 1 | intent-rank-sample |
| 货物排行/第1行/第1格 | 文字 | 水泥 | 电线电缆 | intent-rank-sample |
| 货物排行/第1行/第2格 | 文字 | 52 家 | 1 家 | intent-rank-sample |
| 货物排行/第2行 | 存在 | 有 | 没有 | intent-rank-sample |
| 货物排行/第2行/第1格 | 存在 | 有 | 没有 | intent-rank-sample |
| 货物排行/第2行/第1格/跨几列 | 存在 | 有 | 没有 | intent-rank-sample |
| 货物排行/第2行/第2格 | 存在 | 有 | 没有 | intent-rank-sample |
| 货物排行/第2行/第2格/跨几列 | 存在 | 有 | 没有 | intent-rank-sample |
| 货物排行/第2行/第3格 | 存在 | 有 | 没有 | intent-rank-sample |
| 货物排行/第2行/第3格/跨几列 | 存在 | 有 | 没有 | intent-rank-sample |
| 货物排行/第3行 | 存在 | 有 | 没有 | intent-rank-sample |
| 货物排行/第3行/第1格 | 存在 | 有 | 没有 | intent-rank-sample |
| 货物排行/第3行/第1格/跨几列 | 存在 | 有 | 没有 | intent-rank-sample |
| 货物排行/第3行/第2格 | 存在 | 有 | 没有 | intent-rank-sample |
| 货物排行/第3行/第2格/跨几列 | 存在 | 有 | 没有 | intent-rank-sample |
| 货物排行/第3行/第3格 | 存在 | 有 | 没有 | intent-rank-sample |
| 货物排行/第3行/第3格/跨几列 | 存在 | 有 | 没有 | intent-rank-sample |
| 货物排行/第4行 | 存在 | 有 | 没有 | intent-rank-sample |
| 货物排行/第4行/第1格 | 存在 | 有 | 没有 | intent-rank-sample |
| 货物排行/第4行/第1格/跨几列 | 存在 | 有 | 没有 | intent-rank-sample |
| 货物排行/第4行/第2格 | 存在 | 有 | 没有 | intent-rank-sample |
| 货物排行/第4行/第2格/跨几列 | 存在 | 有 | 没有 | intent-rank-sample |
| 货物排行/第4行/第3格 | 存在 | 有 | 没有 | intent-rank-sample |
| 货物排行/第4行/第3格/跨几列 | 存在 | 有 | 没有 | intent-rank-sample |
| 货物排行/第5行 | 存在 | 有 | 没有 | intent-rank-sample |
| 货物排行/第5行/第1格 | 存在 | 有 | 没有 | intent-rank-sample |
| 货物排行/第5行/第1格/跨几列 | 存在 | 有 | 没有 | intent-rank-sample |
| 货物排行/第5行/第2格 | 存在 | 有 | 没有 | intent-rank-sample |
| 货物排行/第5行/第2格/跨几列 | 存在 | 有 | 没有 | intent-rank-sample |
| 货物排行/第5行/第3格 | 存在 | 有 | 没有 | intent-rank-sample |
| 货物排行/第5行/第3格/跨几列 | 存在 | 有 | 没有 | intent-rank-sample |
| 意向表/第1行/第3格/小字 | 存在 | 没有 | 有 | intent-source-line |

</details>

<details><summary>“申报核对”页签：已知差异解释掉的 28 条（点开看）</summary>

| 元素 | 哪一项 | 原型 | 工程 | 归到 |
| --- | --- | --- | --- | --- |
| 页签卡片 | 位置 y | 250.48 | 222.48 | stat-ns-enterprises-no-api |
| 页签[准入审核]/角标 | 文字 | 5 | 4 | stat-card-numbers |
| 核对口径/链接[调整核对参数] | color | rgb(64, 158, 255) | rgb(168, 171, 178) | check-edit-blocked |
| 核对口径/链接[调整核对参数] | borderTopColor | rgb(64, 158, 255) | rgb(168, 171, 178) | check-edit-blocked |
| 核对口径/链接[调整核对参数] | borderRightColor | rgb(64, 158, 255) | rgb(168, 171, 178) | check-edit-blocked |
| 核对口径/链接[调整核对参数] | borderBottomColor | rgb(64, 158, 255) | rgb(168, 171, 178) | check-edit-blocked |
| 核对口径/链接[调整核对参数] | borderLeftColor | rgb(64, 158, 255) | rgb(168, 171, 178) | check-edit-blocked |
| 核对口径/链接[调整核对参数] | cursor | pointer | not-allowed | check-edit-blocked |
| 核对口径/链接[调整核对参数]/是链接 | 文字 | true | false | check-edit-blocked |
| 核对表/第1行/第1格 | 文字 | 昆山正大钢铁有限公司江苏 · 苏州 | 昆山正大钢铁有限公司苏州市 | check-city-name |
| 核对表/第1行/第4格 | 文字 | 连续 4 个月上传了没有申报的“配套辅材”（钢筋连接套筒） | 连续 3 个月上传了没有申报的“配套辅材” | check-mismatch-text |
| 核对表/第2行/第1格 | 文字 | 泰州华东五金有限公司江苏 · 泰州 | 泰州华东五金有限公司泰州市 | check-city-name |
| 核对表/第2行/第2格/大类[配套辅材] | color | rgb(28, 122, 71) | rgb(43, 95, 184) | check-ns-colour |
| 核对表/第2行/第2格/大类[配套辅材] | backgroundColor | rgb(240, 250, 244) | rgb(238, 244, 255) | check-ns-colour |
| 核对表/第2行/第2格/大类[配套辅材] | borderTopColor | rgb(207, 234, 217) | rgb(213, 227, 251) | check-ns-colour |
| 核对表/第2行/第2格/大类[配套辅材] | borderRightColor | rgb(207, 234, 217) | rgb(213, 227, 251) | check-ns-colour |
| 核对表/第2行/第2格/大类[配套辅材] | borderBottomColor | rgb(207, 234, 217) | rgb(213, 227, 251) | check-ns-colour |
| 核对表/第2行/第2格/大类[配套辅材] | borderLeftColor | rgb(207, 234, 217) | rgb(213, 227, 251) | check-ns-colour |
| 核对表/第3行/第1格 | 文字 | 嘉兴永信物资有限公司浙江 · 嘉兴 | 嘉兴永信物资有限公司嘉兴市 | check-city-name |
| 核对表/第3行/第4格 | 文字 | 申报的“配套辅材”连续 5 个月没有任何数据 | 申报的“配套辅材”连续 3 个月没有任何数据 | check-mismatch-text |
| 核对表/第4行/第1格 | 文字 | 镇江鼎盛建筑配件有限公司江苏 · 镇江 | 镇江鼎盛建筑配件有限公司镇江市 | check-city-name |
| 核对表/第4行/第2格/大类[配套辅材] | color | rgb(28, 122, 71) | rgb(43, 95, 184) | check-ns-colour |
| 核对表/第4行/第2格/大类[配套辅材] | backgroundColor | rgb(240, 250, 244) | rgb(238, 244, 255) | check-ns-colour |
| 核对表/第4行/第2格/大类[配套辅材] | borderTopColor | rgb(207, 234, 217) | rgb(213, 227, 251) | check-ns-colour |
| 核对表/第4行/第2格/大类[配套辅材] | borderRightColor | rgb(207, 234, 217) | rgb(213, 227, 251) | check-ns-colour |
| 核对表/第4行/第2格/大类[配套辅材] | borderBottomColor | rgb(207, 234, 217) | rgb(213, 227, 251) | check-ns-colour |
| 核对表/第4行/第2格/大类[配套辅材] | borderLeftColor | rgb(207, 234, 217) | rgb(213, 227, 251) | check-ns-colour |
| 核对表/第4行/第4格 | 文字 | 原来只申报“配套辅材”，上传里有“建筑钢材” | — | check-mismatch-text |

</details>

<details><summary>“按大类统计”页签：已知差异解释掉的 257 条（点开看）</summary>

| 元素 | 哪一项 | 原型 | 工程 | 归到 |
| --- | --- | --- | --- | --- |
| 页签卡片 | 位置 y | 250.48 | 222.48 | stat-ns-enterprises-no-api |
| 页签卡片 | 高 | 763.09 | 366 | stat-tab-no-api |
| 页签[准入审核]/角标 | 文字 | 5 | 4 | stat-card-numbers |
| 上面的说明/文字 | 文字 | 下游各大类的申报企业数、在传企业数和待映射积压。非钢材品名字典先建哪些，按待映射积压排序（待确认 N-48）。数字为示例… | 下游各大类的申报企业数、在传企业数和待映射积压。非钢材品名字典先建哪些，按待映射积压排序（待确认 N-48）。 | stat-demo-mark |
| 统计表 | 高 | 404 | 64 | stat-tab-no-api |
| 统计表/表 | 高 | 404 | 64 | stat-tab-no-api |
| 统计表/行数 | 文字 | 9 | 1 | stat-tab-no-api |
| 统计表/第1行 | 高 | 39 | 31 | stat-tab-no-api |
| 统计表/第1行/第1格 | 文字 | 建筑钢材 | 按大类统计（申报企业数、在传企业数、待映射积压）和待映射的原文品名要等数据接入（M2）有了上传数据以后才有，接口还没有。 | stat-tab-no-api |
| 统计表/第1行/第1格 | 宽 | 130 | 1145 | stat-tab-no-api |
| 统计表/第1行/第1格 | 高 | 39 | 31 | stat-tab-no-api |
| 统计表/第1行/第1格 | color | rgb(31, 45, 61) | rgb(122, 134, 153) | stat-tab-no-api |
| 统计表/第1行/第1格 | fontSize | 13px | 12px | stat-tab-no-api |
| 统计表/第1行/第1格/跨几列 | 文字 | 1 | 7 | stat-tab-no-api |
| 统计表/第1行/第2格 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第1行/第2格/跨几列 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第1行/第2格/计量 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第1行/第3格 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第1行/第3格/跨几列 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第1行/第3格/条 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第1行/第4格 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第1行/第4格/跨几列 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第1行/第4格/条 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第1行/第5格 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第1行/第5格/跨几列 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第1行/第6格 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第1行/第6格/跨几列 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第1行/第7格 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第1行/第7格/跨几列 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第2行 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第2行/第1格 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第2行/第1格/跨几列 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第2行/第2格 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第2行/第2格/跨几列 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第2行/第2格/计量 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第2行/第3格 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第2行/第3格/跨几列 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第2行/第3格/条 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第2行/第4格 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第2行/第4格/跨几列 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第2行/第4格/条 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第2行/第5格 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第2行/第5格/跨几列 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第2行/第6格 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第2行/第6格/跨几列 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第2行/第7格 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第2行/第7格/跨几列 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第3行 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第3行/第1格 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第3行/第1格/跨几列 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第3行/第2格 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第3行/第2格/跨几列 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第3行/第2格/计量 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第3行/第3格 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第3行/第3格/跨几列 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第3行/第3格/条 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第3行/第4格 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第3行/第4格/跨几列 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第3行/第4格/条 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第3行/第5格 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第3行/第5格/跨几列 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第3行/第6格 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第3行/第6格/跨几列 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第3行/第7格 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第3行/第7格/跨几列 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第4行 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第4行/第1格 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第4行/第1格/跨几列 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第4行/第2格 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第4行/第2格/跨几列 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第4行/第2格/计量 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第4行/第3格 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第4行/第3格/跨几列 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第4行/第3格/条 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第4行/第4格 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第4行/第4格/跨几列 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第4行/第4格/条 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第4行/第5格 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第4行/第5格/跨几列 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第4行/第6格 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第4行/第6格/跨几列 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第4行/第7格 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第4行/第7格/跨几列 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第5行 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第5行/第1格 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第5行/第1格/跨几列 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第5行/第2格 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第5行/第2格/跨几列 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第5行/第2格/计量 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第5行/第3格 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第5行/第3格/跨几列 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第5行/第3格/条 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第5行/第4格 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第5行/第4格/跨几列 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第5行/第4格/条 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第5行/第5格 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第5行/第5格/跨几列 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第5行/第6格 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第5行/第6格/跨几列 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第5行/第7格 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第5行/第7格/跨几列 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第6行 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第6行/第1格 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第6行/第1格/跨几列 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第6行/第2格 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第6行/第2格/跨几列 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第6行/第2格/计量 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第6行/第3格 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第6行/第3格/跨几列 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第6行/第3格/条 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第6行/第4格 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第6行/第4格/跨几列 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第6行/第4格/条 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第6行/第5格 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第6行/第5格/跨几列 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第6行/第6格 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第6行/第6格/跨几列 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第6行/第7格 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第6行/第7格/跨几列 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第7行 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第7行/第1格 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第7行/第1格/跨几列 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第7行/第2格 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第7行/第2格/跨几列 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第7行/第2格/计量 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第7行/第3格 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第7行/第3格/跨几列 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第7行/第3格/条 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第7行/第4格 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第7行/第4格/跨几列 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第7行/第4格/条 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第7行/第5格 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第7行/第5格/跨几列 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第7行/第6格 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第7行/第6格/跨几列 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第7行/第7格 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第7行/第7格/跨几列 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第8行 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第8行/第1格 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第8行/第1格/跨几列 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第8行/第2格 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第8行/第2格/跨几列 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第8行/第2格/计量 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第8行/第3格 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第8行/第3格/跨几列 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第8行/第3格/条 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第8行/第4格 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第8行/第4格/跨几列 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第8行/第4格/条 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第8行/第5格 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第8行/第5格/跨几列 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第8行/第6格 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第8行/第6格/跨几列 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第8行/第7格 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第8行/第7格/跨几列 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第9行 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第9行/第1格 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第9行/第1格/跨几列 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第9行/第2格 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第9行/第2格/跨几列 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第9行/第2格/计量 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第9行/第3格 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第9行/第3格/跨几列 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第9行/第3格/条 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第9行/第4格 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第9行/第4格/跨几列 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第9行/第4格/条 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第9行/第5格 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第9行/第5格/跨几列 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第9行/第6格 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第9行/第6格/跨几列 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第9行/第7格 | 存在 | 有 | 没有 | stat-tab-no-api |
| 统计表/第9行/第7格/跨几列 | 存在 | 有 | 没有 | stat-tab-no-api |
| 原文品名的标题 | 位置 y | 516 | 176 | stat-tab-no-api |
| 原文品名表 | 位置 y | 540 | 200 | stat-tab-no-api |
| 原文品名表 | 高 | 206.09 | 149 | stat-tab-no-api |
| 原文品名表/表 | 高 | 206.09 | 149 | stat-tab-no-api |
| 原文品名表/行数 | 文字 | 6 | 0 | stat-tab-no-api |
| 原文品名表/第1行 | 存在 | 有 | 没有 | stat-tab-no-api |
| 原文品名表/第1行/第1格 | 存在 | 有 | 没有 | stat-tab-no-api |
| 原文品名表/第1行/第2格 | 存在 | 有 | 没有 | stat-tab-no-api |
| 原文品名表/第1行/第3格 | 存在 | 有 | 没有 | stat-tab-no-api |
| 原文品名表/第1行/第3格/数字 | 存在 | 有 | 没有 | stat-tab-no-api |
| 原文品名表/第1行/第4格 | 存在 | 有 | 没有 | stat-tab-no-api |
| 原文品名表/第1行/第4格/数字 | 存在 | 有 | 没有 | stat-tab-no-api |
| 原文品名表/第1行/第5格 | 存在 | 有 | 没有 | stat-tab-no-api |
| 原文品名表/第1行/第6格 | 存在 | 有 | 没有 | stat-tab-no-api |
| 原文品名表/第1行/第6格/小字 | 存在 | 有 | 没有 | stat-tab-no-api |
| 原文品名表/第1行/第7格 | 存在 | 有 | 没有 | stat-tab-no-api |
| 原文品名表/第1行/第7格/按钮[排入字典建设] | 存在 | 有 | 没有 | stat-tab-no-api |
| 原文品名表/第1行/第7格/按钮[去品类树] | 存在 | 有 | 没有 | stat-tab-no-api |
| 原文品名表/第2行 | 存在 | 有 | 没有 | stat-tab-no-api |
| 原文品名表/第2行/第1格 | 存在 | 有 | 没有 | stat-tab-no-api |
| 原文品名表/第2行/第2格 | 存在 | 有 | 没有 | stat-tab-no-api |
| 原文品名表/第2行/第3格 | 存在 | 有 | 没有 | stat-tab-no-api |
| 原文品名表/第2行/第3格/数字 | 存在 | 有 | 没有 | stat-tab-no-api |
| 原文品名表/第2行/第4格 | 存在 | 有 | 没有 | stat-tab-no-api |
| 原文品名表/第2行/第4格/数字 | 存在 | 有 | 没有 | stat-tab-no-api |
| 原文品名表/第2行/第5格 | 存在 | 有 | 没有 | stat-tab-no-api |
| 原文品名表/第2行/第6格 | 存在 | 有 | 没有 | stat-tab-no-api |
| 原文品名表/第2行/第6格/小字 | 存在 | 有 | 没有 | stat-tab-no-api |
| 原文品名表/第2行/第7格 | 存在 | 有 | 没有 | stat-tab-no-api |
| 原文品名表/第2行/第7格/按钮[排入字典建设] | 存在 | 有 | 没有 | stat-tab-no-api |
| 原文品名表/第2行/第7格/按钮[去品类树] | 存在 | 有 | 没有 | stat-tab-no-api |
| 原文品名表/第3行 | 存在 | 有 | 没有 | stat-tab-no-api |
| 原文品名表/第3行/第1格 | 存在 | 有 | 没有 | stat-tab-no-api |
| 原文品名表/第3行/第2格 | 存在 | 有 | 没有 | stat-tab-no-api |
| 原文品名表/第3行/第3格 | 存在 | 有 | 没有 | stat-tab-no-api |
| 原文品名表/第3行/第3格/数字 | 存在 | 有 | 没有 | stat-tab-no-api |
| 原文品名表/第3行/第4格 | 存在 | 有 | 没有 | stat-tab-no-api |
| 原文品名表/第3行/第4格/数字 | 存在 | 有 | 没有 | stat-tab-no-api |
| 原文品名表/第3行/第5格 | 存在 | 有 | 没有 | stat-tab-no-api |
| 原文品名表/第3行/第6格 | 存在 | 有 | 没有 | stat-tab-no-api |
| 原文品名表/第3行/第6格/小字 | 存在 | 有 | 没有 | stat-tab-no-api |
| 原文品名表/第3行/第7格 | 存在 | 有 | 没有 | stat-tab-no-api |
| 原文品名表/第3行/第7格/按钮[排入字典建设] | 存在 | 有 | 没有 | stat-tab-no-api |
| 原文品名表/第3行/第7格/按钮[去品类树] | 存在 | 有 | 没有 | stat-tab-no-api |
| 原文品名表/第4行 | 存在 | 有 | 没有 | stat-tab-no-api |
| 原文品名表/第4行/第1格 | 存在 | 有 | 没有 | stat-tab-no-api |
| 原文品名表/第4行/第2格 | 存在 | 有 | 没有 | stat-tab-no-api |
| 原文品名表/第4行/第3格 | 存在 | 有 | 没有 | stat-tab-no-api |
| 原文品名表/第4行/第3格/数字 | 存在 | 有 | 没有 | stat-tab-no-api |
| 原文品名表/第4行/第4格 | 存在 | 有 | 没有 | stat-tab-no-api |
| 原文品名表/第4行/第4格/数字 | 存在 | 有 | 没有 | stat-tab-no-api |
| 原文品名表/第4行/第5格 | 存在 | 有 | 没有 | stat-tab-no-api |
| 原文品名表/第4行/第6格 | 存在 | 有 | 没有 | stat-tab-no-api |
| 原文品名表/第4行/第6格/小字 | 存在 | 有 | 没有 | stat-tab-no-api |
| 原文品名表/第4行/第7格 | 存在 | 有 | 没有 | stat-tab-no-api |
| 原文品名表/第4行/第7格/按钮[排入字典建设] | 存在 | 有 | 没有 | stat-tab-no-api |
| 原文品名表/第4行/第7格/按钮[去品类树] | 存在 | 有 | 没有 | stat-tab-no-api |
| 原文品名表/第5行 | 存在 | 有 | 没有 | stat-tab-no-api |
| 原文品名表/第5行/第1格 | 存在 | 有 | 没有 | stat-tab-no-api |
| 原文品名表/第5行/第2格 | 存在 | 有 | 没有 | stat-tab-no-api |
| 原文品名表/第5行/第3格 | 存在 | 有 | 没有 | stat-tab-no-api |
| 原文品名表/第5行/第3格/数字 | 存在 | 有 | 没有 | stat-tab-no-api |
| 原文品名表/第5行/第4格 | 存在 | 有 | 没有 | stat-tab-no-api |
| 原文品名表/第5行/第4格/数字 | 存在 | 有 | 没有 | stat-tab-no-api |
| 原文品名表/第5行/第5格 | 存在 | 有 | 没有 | stat-tab-no-api |
| 原文品名表/第5行/第6格 | 存在 | 有 | 没有 | stat-tab-no-api |
| 原文品名表/第5行/第6格/小字 | 存在 | 有 | 没有 | stat-tab-no-api |
| 原文品名表/第5行/第7格 | 存在 | 有 | 没有 | stat-tab-no-api |
| 原文品名表/第5行/第7格/按钮[排入字典建设] | 存在 | 有 | 没有 | stat-tab-no-api |
| 原文品名表/第5行/第7格/按钮[去品类树] | 存在 | 有 | 没有 | stat-tab-no-api |
| 原文品名表/第6行 | 存在 | 有 | 没有 | stat-tab-no-api |
| 原文品名表/第6行/第1格 | 存在 | 有 | 没有 | stat-tab-no-api |
| 原文品名表/第6行/第2格 | 存在 | 有 | 没有 | stat-tab-no-api |
| 原文品名表/第6行/第3格 | 存在 | 有 | 没有 | stat-tab-no-api |
| 原文品名表/第6行/第3格/数字 | 存在 | 有 | 没有 | stat-tab-no-api |
| 原文品名表/第6行/第4格 | 存在 | 有 | 没有 | stat-tab-no-api |
| 原文品名表/第6行/第4格/数字 | 存在 | 有 | 没有 | stat-tab-no-api |
| 原文品名表/第6行/第5格 | 存在 | 有 | 没有 | stat-tab-no-api |
| 原文品名表/第6行/第6格 | 存在 | 有 | 没有 | stat-tab-no-api |
| 原文品名表/第6行/第6格/小字 | 存在 | 有 | 没有 | stat-tab-no-api |
| 原文品名表/第6行/第7格 | 存在 | 有 | 没有 | stat-tab-no-api |
| 原文品名表/第6行/第7格/按钮[排入字典建设] | 存在 | 有 | 没有 | stat-tab-no-api |
| 原文品名表/第6行/第7格/按钮[去品类树] | 存在 | 有 | 没有 | stat-tab-no-api |
| 原文品名表/空状态 | 存在 | 没有 | 有 | stat-tab-no-api |

</details>

<details><summary>“非钢材规模档”页签：已知差异解释掉的 10 条（点开看）</summary>

| 元素 | 哪一项 | 原型 | 工程 | 归到 |
| --- | --- | --- | --- | --- |
| 页签卡片 | 位置 y | 250.48 | 222.48 | stat-ns-enterprises-no-api |
| 页签[准入审核]/角标 | 文字 | 5 | 4 | stat-card-numbers |
| 四档/第1档/申报企业 | 文字 | 申报企业 486 家（39%） | 申报企业 — 家 | band-count-no-api |
| 四档/第1档/申报企业 | 宽 | 133.19 | 78.23 | band-count-no-api |
| 四档/第2档/申报企业 | 文字 | 申报企业 421 家（33%） | 申报企业 — 家 | band-count-no-api |
| 四档/第2档/申报企业 | 宽 | 133.19 | 78.23 | band-count-no-api |
| 四档/第3档/申报企业 | 文字 | 申报企业 268 家（21%） | 申报企业 — 家 | band-count-no-api |
| 四档/第3档/申报企业 | 宽 | 133.19 | 78.23 | band-count-no-api |
| 四档/第4档/申报企业 | 文字 | 申报企业 85 家（7%） | 申报企业 — 家 | band-count-no-api |
| 四档/第4档/申报企业 | 宽 | 119.97 | 78.23 | band-count-no-api |

</details>

<details><summary>“非钢材规模档”页签：有一条待复核的调整：已知差异解释掉的 19 条（点开看）</summary>

| 元素 | 哪一项 | 原型 | 工程 | 归到 |
| --- | --- | --- | --- | --- |
| 页签卡片 | 位置 y | 250.48 | 222.48 | stat-ns-enterprises-no-api |
| 页签[准入审核]/角标 | 文字 | 5 | 4 | stat-card-numbers |
| 上面一行/调整档位 | color | rgb(64, 158, 255) | rgb(160, 207, 255) | band-edit-blocked-inflight |
| 上面一行/调整档位 | borderTopColor | rgb(160, 207, 255) | rgb(217, 236, 255) | band-edit-blocked-inflight |
| 上面一行/调整档位 | borderRightColor | rgb(160, 207, 255) | rgb(217, 236, 255) | band-edit-blocked-inflight |
| 上面一行/调整档位 | borderBottomColor | rgb(160, 207, 255) | rgb(217, 236, 255) | band-edit-blocked-inflight |
| 上面一行/调整档位 | borderLeftColor | rgb(160, 207, 255) | rgb(217, 236, 255) | band-edit-blocked-inflight |
| 上面一行/调整档位 | cursor | pointer | not-allowed | band-edit-blocked-inflight |
| 上面一行/调整档位/不可点 | 文字 | false | true | band-edit-blocked-inflight |
| 四档/第1档/申报企业 | 文字 | 申报企业 486 家（39%） | 申报企业 — 家 | band-count-no-api |
| 四档/第1档/申报企业 | 宽 | 133.19 | 78.23 | band-count-no-api |
| 四档/第2档/申报企业 | 文字 | 申报企业 421 家（33%） | 申报企业 — 家 | band-count-no-api |
| 四档/第2档/申报企业 | 宽 | 133.19 | 78.23 | band-count-no-api |
| 四档/第3档/申报企业 | 文字 | 申报企业 268 家（21%） | 申报企业 — 家 | band-count-no-api |
| 四档/第3档/申报企业 | 宽 | 133.19 | 78.23 | band-count-no-api |
| 四档/第4档/申报企业 | 文字 | 申报企业 85 家（7%） | 申报企业 — 家 | band-count-no-api |
| 四档/第4档/申报企业 | 宽 | 119.97 | 78.23 | band-count-no-api |
| 在途的调整/文字 | 文字 | 待复核的调整：300 万元以下 / 300–1000 万元 / 1000 万–5000 万元 / 5000 万元以上，2… | 待复核的调整：300 万元以下 / 300–1000 万元 / 1000–5000 万元 / 5000 万元以上，202… | band-label-format |
| 在途的调整/链接[原型：模拟赵启明复核通过] | 存在 | 有 | 没有 | band-demo-approve |

</details>

<details><summary>弹窗：准入审核：已知差异解释掉的 15 条（点开看）</summary>

| 元素 | 哪一项 | 原型 | 工程 | 归到 |
| --- | --- | --- | --- | --- |
| 弹窗/标题 | 文字 | 准入审核 · 无锡恒固紧固件销售有限公司 | 准入审核 · 潍坊兴盛金属材料有限公司 | review-sample |
| 弹窗/标题 | 宽 | 320.19 | 302.19 | review-sample |
| 属性/属性[类型]/名称 | 宽 | 258.02 | 209.81 | review-sample |
| 属性/属性[类型]/取值 | 文字 | 只经营非钢材 | 钢材和非钢材都经营 | review-sample |
| 属性/属性[类型]/取值 | 宽 | 348.98 | 397.19 | review-sample |
| 属性/属性[申报的经营大类]/名称 | 宽 | 258.02 | 209.81 | review-sample |
| 属性/属性[申报的经营大类]/取值 | 文字 | 配套辅材；主营 配套辅材 | 建筑钢材、配套辅材；主营 建筑钢材 | review-sample |
| 属性/属性[申报的经营大类]/取值 | 宽 | 348.98 | 397.19 | review-sample |
| 属性/属性[规模档]/名称 | 宽 | 258.02 | 209.81 | review-sample |
| 属性/属性[规模档]/取值 | 文字 | 非钢材 500–2000 万元 | — | review-sample |
| 属性/属性[规模档]/取值 | 宽 | 348.98 | 397.19 | review-sample |
| 属性/属性[货袋子企业认证]/名称 | 宽 | 258.02 | 209.81 | review-sample |
| 属性/属性[货袋子企业认证]/取值 | 宽 | 348.98 | 397.19 | review-sample |
| 属性/属性[《数据授权协议》]/名称 | 宽 | 258.02 | 209.81 | review-sample |
| 属性/属性[《数据授权协议》]/取值 | 宽 | 348.98 | 397.19 | review-sample |

</details>

<details><summary>弹窗：通知企业可以接入：已知差异解释掉的 42 条（点开看）</summary>

| 元素 | 哪一项 | 原型 | 工程 | 归到 |
| --- | --- | --- | --- | --- |
| 弹窗/水平居中 | 高 | 424.38 | 337.19 | notify-one-no-fields |
| 弹窗 | 高 | 424.38 | 337.19 | notify-one-no-fields |
| 弹窗/内容 | 高 | 304.38 | 217.19 | notify-one-no-fields |
| 属性表/位置 | 高 | 97 | 129 | notify-one-no-fields |
| 属性/属性表 | 高 | 97 | 129 | notify-one-no-fields |
| 属性/属性[企业]/名称 | 宽 | 181.72 | 115.78 | notify-one-no-fields |
| 属性/属性[企业]/取值 | 文字 | 宁波海曙电缆销售有限公司 | 邯郸盛达钢铁贸易有限公司 | notify-one-sample |
| 属性/属性[企业]/取值 | 宽 | 385.28 | 451.22 | notify-one-no-fields |
| 属性/属性[经营的货物]/名称 | 宽 | 181.72 | 115.78 | notify-one-no-fields |
| 属性/属性[经营的货物]/取值 | 宽 | 385.28 | 451.22 | notify-one-no-fields |
| 属性/属性[登记日期]/名称 | 宽 | 181.72 | 115.78 | notify-one-no-fields |
| 属性/属性[登记日期]/取值 | 文字 | 2026-11-19 | 2026-11-24 | notify-one-sample |
| 属性/属性[登记日期]/取值 | 宽 | 385.28 | 451.22 | notify-one-no-fields |
| 表单/位置 | 位置 y | 177 | 209 | notify-one-no-fields |
| 表单/位置 | 高 | 101.19 | 0 | notify-one-no-fields |
| 表单[已开放受理的] | 存在 | 有 | 没有 | notify-one-no-fields |
| 表单[已开放受理的]/必填 | 存在 | 有 | 没有 | notify-one-no-fields |
| 表单[已开放受理的]/标签 | 存在 | 有 | 没有 | notify-one-no-fields |
| 表单[已开放受理的]/内容 | 存在 | 有 | 没有 | notify-one-no-fields |
| 表单[已开放受理的]/下拉 | 存在 | 有 | 没有 | notify-one-no-fields |
| 表单[已开放受理的]/下面的说明 | 存在 | 有 | 没有 | notify-one-no-fields |
| 表单[通知方式] | 存在 | 有 | 没有 | notify-one-no-fields |
| 表单[通知方式]/必填 | 存在 | 有 | 没有 | notify-one-no-fields |
| 表单[通知方式]/标签 | 存在 | 有 | 没有 | notify-one-no-fields |
| 表单[通知方式]/内容 | 存在 | 有 | 没有 | notify-one-no-fields |
| 表单[通知方式]/选项 | 存在 | 有 | 没有 | notify-one-no-fields |
| 表单[通知方式]/选项[短信] | 存在 | 有 | 没有 | notify-one-no-fields |
| 表单[通知方式]/选项[短信]/文字 | 存在 | 有 | 没有 | notify-one-no-fields |
| 表单[通知方式]/选项[短信]/选中 | 存在 | 有 | 没有 | notify-one-no-fields |
| 表单[通知方式]/选项[邮件] | 存在 | 有 | 没有 | notify-one-no-fields |
| 表单[通知方式]/选项[邮件]/文字 | 存在 | 有 | 没有 | notify-one-no-fields |
| 表单[通知方式]/选项[邮件]/选中 | 存在 | 有 | 没有 | notify-one-no-fields |
| 表单[通知方式]/选项[电话回访] | 存在 | 有 | 没有 | notify-one-no-fields |
| 表单[通知方式]/选项[电话回访]/文字 | 存在 | 有 | 没有 | notify-one-no-fields |
| 表单[通知方式]/选项[电话回访]/选中 | 存在 | 有 | 没有 | notify-one-no-fields |
| 提示1 | 文字 | 通知只说明“贵企业经营的货物已开放受理，可以提交准入申请”。企业仍要按正常流程认证、签协议、申报经营大类。 | 通知只说明“贵企业经营的货物已开放受理，可以提交准入申请”。企业仍要按正常流程认证、签协议、申报经营大类。通知经通知中心… | notify-one-no-fields |
| 提示1 | 位置 y | 296.19 | 209 | notify-one-no-fields |
| 底栏 | 位置 y | 360.38 | 273.19 | notify-one-no-fields |
| 底栏/按钮[取消] | 位置 y | 376.38 | 289.19 | notify-one-no-fields |
| 底栏/按钮[发送通知] | 位置 y | 376.38 | 289.19 | notify-one-no-fields |
| 属性/属性[已开放受理的]/名称 | 存在 | 没有 | 有 | notify-one-no-fields |
| 属性/属性[已开放受理的]/取值 | 存在 | 没有 | 有 | notify-one-no-fields |

</details>

<details><summary>弹窗：受理范围扩大后批量通知：已知差异解释掉的 20 条（点开看）</summary>

| 元素 | 哪一项 | 原型 | 工程 | 归到 |
| --- | --- | --- | --- | --- |
| 弹窗/水平居中 | 高 | 290.59 | 304.78 | notify-batch-no-channel |
| 弹窗 | 高 | 290.59 | 304.78 | notify-batch-no-channel |
| 弹窗/内容 | 高 | 152.59 | 184.78 | notify-batch-no-channel |
| 表单/位置 | 高 | 82 | 32 | notify-batch-no-channel |
| 表单[通知方式] | 存在 | 有 | 没有 | notify-batch-no-channel |
| 表单[通知方式]/必填 | 存在 | 有 | 没有 | notify-batch-no-channel |
| 表单[通知方式]/标签 | 存在 | 有 | 没有 | notify-batch-no-channel |
| 表单[通知方式]/内容 | 存在 | 有 | 没有 | notify-batch-no-channel |
| 表单[通知方式]/选项 | 存在 | 有 | 没有 | notify-batch-no-channel |
| 表单[通知方式]/选项[短信] | 存在 | 有 | 没有 | notify-batch-no-channel |
| 表单[通知方式]/选项[短信]/文字 | 存在 | 有 | 没有 | notify-batch-no-channel |
| 表单[通知方式]/选项[短信]/选中 | 存在 | 有 | 没有 | notify-batch-no-channel |
| 表单[通知方式]/选项[邮件] | 存在 | 有 | 没有 | notify-batch-no-channel |
| 表单[通知方式]/选项[邮件]/文字 | 存在 | 有 | 没有 | notify-batch-no-channel |
| 表单[通知方式]/选项[邮件]/选中 | 存在 | 有 | 没有 | notify-batch-no-channel |
| 底栏 | 位置 y | 226.59 | 240.78 | notify-batch-no-channel |
| 底栏/提示 | 位置 y | 251.34 | 265.53 | notify-batch-no-channel |
| 底栏/按钮[取消] | 位置 y | 242.59 | 256.78 | notify-batch-no-channel |
| 底栏/按钮[发送通知] | 位置 y | 242.59 | 256.78 | notify-batch-no-channel |
| 提示1 | 存在 | 没有 | 有 | notify-batch-no-channel |

</details>

<details><summary>弹窗：提醒企业更正经营大类申报：已知差异解释掉的 9 条（点开看）</summary>

| 元素 | 哪一项 | 原型 | 工程 | 归到 |
| --- | --- | --- | --- | --- |
| 属性/属性[企业]/名称 | 宽 | 132.42 | 169.5 | check-mismatch-text |
| 属性/属性[企业]/取值 | 宽 | 454.58 | 417.5 | check-mismatch-text |
| 属性/属性[申报的经营大类]/名称 | 宽 | 132.42 | 169.5 | check-mismatch-text |
| 属性/属性[申报的经营大类]/取值 | 宽 | 454.58 | 417.5 | check-mismatch-text |
| 属性/属性[不符的地方]/名称 | 宽 | 132.42 | 169.5 | check-mismatch-text |
| 属性/属性[不符的地方]/取值 | 文字 | 连续 4 个月上传了没有申报的“配套辅材”（钢筋连接套筒） | 连续 3 个月上传了没有申报的“配套辅材” | check-mismatch-text |
| 属性/属性[不符的地方]/取值 | 宽 | 454.58 | 417.5 | check-mismatch-text |
| 属性/属性[已提醒]/名称 | 宽 | 132.42 | 169.5 | check-mismatch-text |
| 属性/属性[已提醒]/取值 | 宽 | 454.58 | 417.5 | check-mismatch-text |

</details>

<details><summary>弹窗：记录企业的说明：已知差异解释掉的 5 条（点开看）</summary>

| 元素 | 哪一项 | 原型 | 工程 | 归到 |
| --- | --- | --- | --- | --- |
| 属性/属性[企业]/名称 | 宽 | 102.5 | 133.36 | check-mismatch-text |
| 属性/属性[企业]/取值 | 宽 | 464.5 | 433.64 | check-mismatch-text |
| 属性/属性[不符的地方]/名称 | 宽 | 102.5 | 133.36 | check-mismatch-text |
| 属性/属性[不符的地方]/取值 | 文字 | 连续 4 个月上传了没有申报的“配套辅材”（钢筋连接套筒） | 连续 3 个月上传了没有申报的“配套辅材” | check-mismatch-text |
| 属性/属性[不符的地方]/取值 | 宽 | 464.5 | 433.64 | check-mismatch-text |

</details>

## 清单二：没有解释的差异

没有。

## 像素比对

已知的差异抹平以后，把各个区块和弹窗各截一张图按像素比。“明显不同”指某个颜色通道差了 32 以上；更轻微的色差是文字边缘的抗锯齿，如实列出，不算不同。

| 部分 | 区块 | 截图尺寸（原型 / 工程） | 有色差的像素 | 明显不同的像素 | 最大通道差 | 差异的范围 | 差异图 |
| --- | --- | --- | --- | --- | --- | --- | --- |
| 页面：标题区、指标卡、“准入审核”页签 | 标题区 | 1184×72 / 1184×72 | 0 / 85248 | 0 | 0 | — | — |
| 页面：标题区、指标卡、“准入审核”页签 | 指标卡 | 1184×136 / 1184×136 | 0 / 161024 | 0 | 0 | — | — |
| 页面：标题区、指标卡、“准入审核”页签 | 页签栏和“准入审核”页签 | 1184×300 / 1184×300 | 0 / 355200 | 0 | 0 | — | — |
| “意向登记”页签 | “意向登记”页签 | 1184×309 / 1184×309 | 8 / 365856 | 0 | 4 | x 26–1183，y 2–169 | [差异图](pixel-diff/04-tab-intent.png) |
| “申报核对”页签 | “申报核对”页签 | 1184×416 / 1184×416 | 1 / 492544 | 0 | 4 | x 26–26，y 372–372 | [差异图](pixel-diff/05-tab-check.png) |
| “按大类统计”页签 | “按大类统计”页签 | 1184×231 / 1184×231 | 31 / 273504 | 0 | 2 | x 0–1183，y 2–227 | [差异图](pixel-diff/06-tab-stat.png) |
| “非钢材规模档”页签 | “非钢材规模档”页签 | 1184×416 / 1184×416 | 58 / 492544 | 0 | 3 | x 0–1183，y 2–415 | [差异图](pixel-diff/07-tab-band.png) |
| “非钢材规模档”页签：有一条待复核的调整 | “非钢材规模档”页签：有一条待复核的调整 | 1184×470 / 1184×470 | 32 / 556480 | 0 | 3 | x 0–1183，y 2–90 | [差异图](pixel-diff/08-tab-band-pending.png) |
| 弹窗：准入审核 | 弹窗：准入审核 | 640×468 / 640×468 | 0 / 299520 | 0 | 0 | — | — |
| 弹窗：通知企业可以接入 | 弹窗：通知企业可以接入 | 600×306 / 600×306 | 605 / 183600 | 0 | 20 | x 0–599，y 0–305 | [差异图](pixel-diff/10-dialog-notify-one.png) |
| 弹窗：受理范围扩大后批量通知 | 弹窗：受理范围扩大后批量通知 | 600×241 / 600×241 | 19 / 144600 | 0 | 20 | x 0–599，y 0–240 | [差异图](pixel-diff/11-dialog-notify-batch.png) |
| 弹窗：提醒企业更正经营大类申报 | 弹窗：提醒企业更正经营大类申报 | 620×458 / 620×458 | 0 / 283960 | 0 | 0 | — | — |
| 弹窗：记录企业的说明 | 弹窗：记录企业的说明 | 600×329 / 600×329 | 0 / 197400 | 0 | 0 | — | — |
| 弹窗：调整非钢材规模档 | 弹窗：调整非钢材规模档 | 600×501 / 600×501 | 0 / 300600 | 0 | 0 | — | — |

弹窗的高度不是整数，截图最下面一行会透出弹窗后面的页面。按像素比弹窗之前把后面的页面藏起来了，只比弹窗本身。

## 没有放进比对的不同

- 原型的三个弹窗工程没有：“登记意向”（没有接口，按钮灰着）、“调整申报核对的参数”（要不要复核没定，入口灰着）、“排入非钢材品名字典建设”（没有接口）。原型的样子留了截图（15、16、17），没有可比的。（OQ-352、OQ-353、OQ-354）
- 准入审核弹窗只逐项比了“认证通过、协议已签、大类都在受理范围内的贸易企业”这一种。部分不受理（上面多一句说明）、全部不受理（结论是“登记意向（暂不接入）”“退回补充”）、加工企业（“暂缓（待业务方确认）”“退回补充”）、认证没过或协议没签（只能“退回补充”）这几种的文字和原型一样，结论有哪几项听接口的（allowedConclusions），没有逐项比，看截图 18 至 20 和页面测试。（frontend/tests/views/ns-downstream.test.ts“审核弹窗”一组；contracts 里 AdmissionDetail.allowedConclusions、approveBlockers）
- 工程多出来的弹窗和状态原型没有画：暂缓的申请“放回待审核”（要写依据）、不是待审核的申请“查看”（只读，写明结论、要补充什么）、档位调整的“复核通过”“驳回”（公共的操作弹窗）。看截图 21 至 26 和页面测试。〔自行决定〕（contracts 里 reopenAdminAdmission、approveParamChange、rejectParamChange；frontend/tests/views/ns-downstream.tabs.test.ts）
- 原型没有、后端有的：档位调整生效前撤销要另一人复核。调整复核通过以后“待生效”，后面是“申请撤销”（弹窗“申请生效前撤销”，原因必填，写明“另一人复核通过才算撤销，复核以前仍按原定时间生效”）；申请以后是“撤销待复核”，那句话后面写明谁申请的、“等另一人复核；复核以前仍按原定时间生效”，申请人自己没有操作，别人（接口给的 canReviewCancel）看到“复核通过撤销”“驳回撤销”（两个弹窗，驳回意见必填）；驳回以后回到“待生效”，写明撤销申请被谁驳回、仍按原定时间生效，可以再申请；撤销待复核期间“调整档位”灰着。不须复核的变更（现在是申报核对的两个阈值）还是一个人“生效前撤销”。原型连复核都只是演示链接，这些都没有画，没有可比的；样子是照这一页“复核通过”“驳回变更”定的。看截图 27 至 33 和页面测试。〔自行决定〕（backend/README.md“参数中心与双人复核”；contracts 里 cancelParamChange、approveParamChangeCancel、rejectParamChangeCancel、ParamChange 的 canReviewCancel 和 cancel 开头的几个字段；frontend/tests/views/ns-downstream.tabs.test.ts；e2e/tests/ns-downstream.spec.ts）
- 申请列表、意向列表只逐格比了第一行；核对列表四行都比了。申请的所在地：原型写“江苏 · 无锡”，工程按行政区划代码查行政区划的全称（真实环境里是“江苏省 · 苏州市”，省的写法比原型多一个“省”字）；mock 的申请没有所在地，比对里看不到这一处，页面测试里有。规模档：接口给的是档位编码，钢材的档位页面写成文字，非钢材的档位现在没有名称的接口，原样显示编码；mock 的申请没有规模档，比对里看不到，页面测试里有。（frontend/tests/views/ns-downstream.test.ts“所在地写行政区划的名称”；OQ-357、OQ-358）
- 意向列表“已通知”的行：原型下面的小字是“2026-11-18 ‘配套辅材’开放受理后通知，已提交准入申请”，工程是“2026-11-24 通知可以接入，等企业重新提交”（接口只有最近一次通知的时间，没有通知的是哪些大类）。mock 的示例里没有已通知的行，没有比，页面测试里有。（contracts 里 AdmissionListItem.scopeNoticedAt；frontend/tests/views/ns-downstream.test.ts）
- 申报核对的说明框里参数有在途调整时后面的那句话（原型：“待复核：连续 4 个月、占比不低于 10%（提交人 林若彤）”；工程：两个参数各一句，带“撤回”或“复核通过”“驳回”）。入口现在灰着，走不到，没有比；页面测试里用“接口说须复核”的 mock 走过。（frontend/tests/views/ns-downstream.tabs.test.ts“调整核对参数（接口说须复核时）”）
- 档位调整记录：两边都是一行（NSB-2026.11，林若彤 / 赵启明），逐格比过，一样。工程的记录来自参数中心的生效版本，编号是后端发的（NSB-年月日-序号），mock 里特意写成和原型一样的编号。（frontend/src/mock/handlers/ns-downstream.ts 的 PROTO_BAND）
- 鼠标停在“—”、灰着的按钮和链接上出来的说明（等哪个接口）、各种操作成功和失败的提示条、加载中和取不到的样子、只读角色的样子，没有放进比对。（frontend/tests/views/ns-downstream*.test.ts；e2e/tests/ns-downstream.spec.ts）
