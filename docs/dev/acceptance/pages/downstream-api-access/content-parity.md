# PG-D02 ERP 接口接入：页面内容与原型的并排比对

这份清单由 `e2e/parity/content/downstream-api-access.spec.ts` 生成，不要手改。重新生成：

```bash
cd e2e && PARITY_OUT=../docs/dev/acceptance/pages pnpm exec playwright test --project=parity-content downstream-api-access
```

- 原型：`docs/prototype/downstream/api-access.html`；工程：`/downstream/api-access`（开发服务器，接口走前端的 mock，mock 的示例数据是原型页面上的那些）
- 浏览器：chromium 157.0.8103.50，视口 1440×900；工程用企业管理员（能看到全部按钮，“去申报”是链接）
- 位置和尺寸相差超过 0.02 像素算不同；位置是相对于所在区块（弹窗）左上角的
- 外壳（侧栏、页头、标题、页脚）不在这里比，见同目录上一级的 `shell-parity.md`
- “请保存密钥”窗口里完整的密钥：截图里盖住了（粉色的一块），比对不量它的文字，按像素比之前两边换成了同一串圆点

- 签名校验工具的“密钥”一格：两边填的是同一个示例值，截图里盖住了；按像素比之前两边显示的字换成了同一串圆点，差异图里读不出这一格原来的字。算出来的签名串和签名在换之前已经比过

## 结论

| 比的部分 | 量到的元素（原型 / 工程） | 比了多少项 | 原样比不同的 | 已知差异解释掉的 | 没有解释的 |
| --- | --- | --- | --- | --- | --- |
| 页面内容（正式环境） | 469 / 470 | 25062 | 208 | 208 | 0 |
| 签名校验工具 | 47 / 47 | 2448 | 2 | 2 | 0 |
| 沙箱环境 | 198 / 198 | 10475 | 74 | 74 | 0 |
| 弹窗：创建应用 | 37 / 39 | 1332 | 20 | 20 | 0 |
| 弹窗：轮换密钥 | 25 / 25 | 864 | 0 | 0 | 0 |
| 弹窗：密钥已轮换 · 请保存新密钥 | 24 / 24 | 858 | 0 | 0 | 0 |
| 弹窗：IP 白名单 | 25 / 25 | 823 | 0 | 0 | 0 |
| 合计 | | 41862 | 304 | 304 | 0 |

**没有解释的差异：0 条。** 原样比出来的每一条不同都归到了下面“清单一”的某一条已知差异名下；抹平以后按像素比，没有明显不同的像素。

## 逐区块截图对照

原样截的图，没有做任何抹平。左边原型，右边工程。

### 页面内容（正式环境）

怎么到这个状态：原型：打开页面。工程：以企业管理员打开页面。两边都是正式环境、“在线调试（沙箱）”页签。

**标题区**

| 原型 | 工程 |
| --- | --- |
| ![原型](screenshots/01-page-head.prototype.png) | ![工程](screenshots/01-page-head.project.png) |

**环境条**

| 原型 | 工程 |
| --- | --- |
| ![原型](screenshots/02-env-bar.prototype.png) | ![工程](screenshots/02-env-bar.project.png) |

**应用管理**

| 原型 | 工程 |
| --- | --- |
| ![原型](screenshots/03-apps.prototype.png) | ![工程](screenshots/03-apps.project.png) |

**联调状态清单**

| 原型 | 工程 |
| --- | --- |
| ![原型](screenshots/04-checklist.prototype.png) | ![工程](screenshots/04-checklist.project.png) |

**接口文档中心**

| 原型 | 工程 |
| --- | --- |
| ![原型](screenshots/05-docs.prototype.png) | ![工程](screenshots/05-docs.project.png) |

**接入约定速查**

| 原型 | 工程 |
| --- | --- |
| ![原型](screenshots/06-quick-ref.prototype.png) | ![工程](screenshots/06-quick-ref.project.png) |

**在线调试（沙箱）**

| 原型 | 工程 |
| --- | --- |
| ![原型](screenshots/07-debug.prototype.png) | ![工程](screenshots/07-debug.project.png) |

**接口调用日志**

| 原型 | 工程 |
| --- | --- |
| ![原型](screenshots/08-call-logs.prototype.png) | ![工程](screenshots/08-call-logs.project.png) |

### 签名校验工具

怎么到这个状态：两边都点“签名校验工具”页签，填同样的时间戳、随机串、请求体、密钥（原型预填的那一组示例值，工程不预填，由比对脚本填进去），点“计算签名”；再把算出来的签名填到“ERP 端签名”里，再点一次。

**刚打开（密钥一格盖住了）**

| 原型 | 工程 |
| --- | --- |
| ![原型](screenshots/09-sign-empty.prototype.png) | ![工程](screenshots/09-sign-empty.project.png) |

**算出签名，和 ERP 端的一致（密钥一格盖住了）**

| 原型 | 工程 |
| --- | --- |
| ![原型](screenshots/10-sign-result.prototype.png) | ![工程](screenshots/10-sign-result.project.png) |

### 沙箱环境

怎么到这个状态：两边都在环境条上点“沙箱环境”。

**环境条**

| 原型 | 工程 |
| --- | --- |
| ![原型](screenshots/11-sandbox-env-bar.prototype.png) | ![工程](screenshots/11-sandbox-env-bar.project.png) |

**应用管理**

| 原型 | 工程 |
| --- | --- |
| ![原型](screenshots/12-sandbox-apps.prototype.png) | ![工程](screenshots/12-sandbox-apps.project.png) |

**接口调用日志**

| 原型 | 工程 |
| --- | --- |
| ![原型](screenshots/13-sandbox-call-logs.prototype.png) | ![工程](screenshots/13-sandbox-call-logs.project.png) |

### 弹窗：创建应用

怎么到这个状态：点标题区的“创建应用”，应用名称填“上海分公司上传”。工程的“来源系统”默认是“登记新的来源系统”，下面多出来的一行里填编码 SRC-SH、名称“上海分公司 ERP”（不填的话“创建并生成密钥”点不了）。

| 原型 | 工程 |
| --- | --- |
| ![原型](screenshots/20-dialog-create.prototype.png) | ![工程](screenshots/20-dialog-create.project.png) |

### 弹窗：轮换密钥

怎么到这个状态：点“总部 ERP 上传”一行的“轮换密钥”。

| 原型 | 工程 |
| --- | --- |
| ![原型](screenshots/21-dialog-rotate.prototype.png) | ![工程](screenshots/21-dialog-rotate.project.png) |

### 弹窗：密钥已轮换 · 请保存新密钥

怎么到这个状态：点“总部 ERP 上传”一行的“轮换密钥”，再点“确认轮换”。截图里完整的密钥盖住了。

| 原型 | 工程 |
| --- | --- |
| ![原型](screenshots/22-dialog-secret.prototype.png) | ![工程](screenshots/22-dialog-secret.project.png) |

### 弹窗：IP 白名单

怎么到这个状态：点“总部 ERP 上传”一行的“白名单”。

| 原型 | 工程 |
| --- | --- |
| ![原型](screenshots/23-dialog-whitelist.prototype.png) | ![工程](screenshots/23-dialog-whitelist.project.png) |

## 清单一：已知的差异

每一条是有意的，写明了原因和依据。“解释了几条”是把这一条抹平以后消失的不同的条数。

| 编号 | 差异 | 原因 | 依据 | 解释了几条 |
| --- | --- | --- | --- | --- |
| handover-no-api | 标题区的“转交给接口对接员”：原型点开是一个弹窗（选成员、转交范围、留言），工程的按钮点不了，鼠标停上去说明在等什么 | 转交要有“本企业成员”的清单和“转交”的接口，现在都没有（成员与角色管理是另一个页面的任务，转交写不写审计、通不通知也还没有定）。按钮照原型画出来，点不了，不做一个点了没有效果的弹窗。 | RULES-BATCH7“页面需要的数据接口没有的，写‘—’加说明、按钮点不了并写明在等什么”；T-M2-20 汇报“等接口的”；OQ（T-M2-20.oq.md） | 13 |
| address-no-api | 环境条：原型写着接口地址（正式、沙箱各一个示例域名）和“当前接口版本 v1.1”，工程两处都写“—”，“复制”点不了 | 开放接口的对外地址是部署时才定的，现在没有接口把它给页面（开放接入网关 T-M2-06 以后才有对外地址）；原型的域名是示例。接口版本同样没有来源。写“—”，不把示例域名写进页面。 | AGENTS.md“原型里的企业名、数字、日期是示例数据，不要写死在代码里”；OQ-188；T-M2-20 汇报“等接口的” | 36 |
| grain-from-upload-setting | 沙箱环境里来源系统 SRC-WX 的上传粒度：原型写“日汇总模式”，工程写“行级模式”（联调状态清单的列头、沙箱环境应用管理里“无锡分公司联调”名字下面那一行） | 上传粒度不是这个页面的数据，是“上传设置”的接口给的（listDownstreamUploadSettingGrains）。它的 mock 是照“上传设置”原型做的，那里沙箱环境的两个来源系统都是行级；这个页面的原型在这一处和“上传设置”的原型不一致。工程显示接口给的。 | contracts 里 listDownstreamUploadSettingGrains；frontend/src/mock/handlers/upload-setting.ts；docs/prototype/downstream/upload-settings.html | 5 |
| quota-per-minute | 应用管理的“限流”一栏：原型每个应用写“20 次/秒”，栏宽 82；工程写“1,200 次/分钟”，栏宽 110，“应用 / 来源系统”一栏最窄让到 166（原型 180） | 后端的限流配额是按企业、按分钟定的（AccessQuota.ratePerMinute，运营后台改的也是这个数），不是按应用、按秒。页面显示接口给的数和单位，和运营后台“企业名录与入驻”里写的一致；折成“次/秒”会出现小数，也和超限时返回的口径对不上。字比原型长，这一栏加宽 28，前面两栏各窄 7，后面两栏右移 14。 | contracts 里 AccessQuota、AccessAppList.quota；backend/README.md“接入应用、密钥与沙箱”；T-M2-20 汇报“和原型不同、照后端的” | 76 |
| rotating-no-rotate | 正在轮换的应用（“无锡分公司上传”，新旧并行至 2026-11-27）：原型的“轮换密钥”能点，工程点不了，鼠标停上去说明“并行期结束后才能再次轮换” | 后端规定并行期内不能再轮换（SM-06：只有“启用”状态能轮换，轮换中再轮换返回 3841）。按钮先拦住，不让人点了才看到报错。 | docs/prd/04 的 SM-06；backend/README.md“接入应用、密钥与沙箱”；错误码 3841 | 3 |
| checklist-no-api | 联调状态清单：原型每一格写“通过 + 时间”“不适用”“未联调 去调试”，右上角“已通过 17 / 18 项”，下面是橙色的提示；工程每一格写“—”，右上角“已通过 — / — 项”，下面是灰色的说明“联调状态还没有接口……” | 哪一项联调通过了，要由开放接入网关按沙箱环境的调用结果记下来再给页面，现在没有这个接口，也没有数据。清单的十个联调项、每个来源系统一列照原型画出来了，通过没有写“—”，不编一个状态。 | OQ-188；RULES-BATCH7“页面需要的数据接口没有的，写‘—’加说明”；T-M2-20 汇报“等接口的” | 27 |
| docs-version-no-api | 接口文档中心卡片：原型写“最近更新 v1.1（2026-09-15）”，工程写“最近更新 —” | 文档的版本和更新日期由接口文档中心（PG-D03，T-M2-21）给，现在没有来源；原型的是示例。 | T-M2-21；AGENTS.md“原型里的数字、日期是示例数据” | 2 |
| debug-no-api | 在线调试（沙箱）：原型的请求地址带示例域名、时间戳和幂等键是写好的示例值、请求报文框里是示例报文、“发送请求”“恢复示例报文”能点；工程请求地址的域名写“—”、时间戳和幂等键写“发送时生成”、报文框空着不能改、两个按钮点不了，右边多一段说明“在线调试还没有接口……” | 在线调试要平台拿沙箱密钥替人签名再把请求发出去（平台不存密钥明文，这件事怎么做还没有定，OQ-188），上传接口本身从 T-M2-06 起才有；示例报文里是原型的示例数据，不能写进页面。接口和调用应用两个下拉、请求头的表照原型画出来了，能看每个接口要带哪些请求头。区块比原型矮 12 像素（请求地址短了，不折行），后面的“接口调用日志”跟着上移。 | OQ-188；T-M2-06、T-M2-14；frontend/scripts/check-dist.mjs（示例数据不许进产物）；T-M2-20 汇报“等接口的” | 46 |
| batch-no-api | 接口调用日志的批次号：原型里处理完成的批次是链接，点开是“批次处理结果”抽屉；工程的批次号是普通的字，表下面写“批次的逐行处理结果还没有接口，批次号暂时不能点开”（原型写“点击批次号查看逐行处理结果统计”） | 批次的逐行处理结果（受理多少行、拒收多少行、各是什么原因）是上传批次的接口给的，从 T-M2-06、T-M2-14 起才有；调用日志的接口只有批次号。抽屉没有做，不做一个点开是空的抽屉。 | contracts 里 AccessCallLog（只有 batchNo）；T-M2-06、T-M2-14；T-M2-20 汇报“等接口的” | 74 |
| sign-no-prefill | 签名校验工具：原型打开时各项已经填好一组示例值（时间戳、随机串、请求体、一个写着 demo 的密钥），工程打开时除了请求路径都是空的，X-Timestamp、X-Nonce 两个输入框里多了提示语 | 预填的是示例数据，其中一项是密钥的样子，不写进页面（OQ-201 的做法是密钥样子的字符串不进代码）。不预填以后，这两个输入框空着看不出该填什么，加了提示语。比对时由脚本把原型的那一组值填进工程，两边算出来的签名串和签名一个字不差。 | OQ-201；frontend/scripts/check-dist.mjs；T-M2-20 汇报“自行决定的事项” | 2 |
| create-source-real | 创建应用弹窗的“来源系统”：原型的下拉里是写死的三项（SRC-HQ、SRC-WX、“登记新的来源系统 SRC-SH 上海分公司 ERP”），默认选 SRC-HQ；工程的下拉是“另一个环境里已经登记、这个环境里还没有应用的来源系统”加“登记新的来源系统”，选“登记新的”时下面多一行，填来源系统的编码和名称 | 一个环境里一个来源系统只能有一个应用（后端 3846），原型默认选中的 SRC-HQ 在正式环境里已经有应用，照做会一点就报错；“登记新的来源系统”在原型里是一个写死的示例，真的登记要让人填编码和名称（接口要这两项）。多出来的一行让弹窗高 40 像素，下面的各项跟着下移；这一项里有三个输入控件，标签就不再和某一个输入框绑在一起，鼠标停在标签上的样子跟着不同。 | contracts 里 AccessAppCreateRequest（sourceSystem、sourceSystemName 必填）；错误码 3845、3846；T-M2-20 汇报“和原型不同、照后端的” | 20 |
| secret-generated | “请保存密钥”窗口里完整的密钥：两边都是现生成的一串，每次都不一样 | 密钥是随机生成的，本来就对不上。比对不量它的文字（只量它占多大、什么样子），截图里盖住；按像素比之前两边换成同一串圆点。 | RULES-BATCH7 的底线“密钥明文不落任何存储、日志、快照、截图、汇报” | 0 |

<details><summary>页面内容（正式环境）：已知差异解释掉的 208 条（点开看）</summary>

| 元素 | 哪一项 | 原型 | 工程 | 归到 |
| --- | --- | --- | --- | --- |
| 标题区/按钮[转交给接口对接员] | color | rgb(96, 98, 102) | rgb(168, 171, 178) | handover-no-api |
| 标题区/按钮[转交给接口对接员] | borderTopColor | rgb(220, 223, 230) | rgb(228, 231, 237) | handover-no-api |
| 标题区/按钮[转交给接口对接员] | borderRightColor | rgb(220, 223, 230) | rgb(228, 231, 237) | handover-no-api |
| 标题区/按钮[转交给接口对接员] | borderBottomColor | rgb(220, 223, 230) | rgb(228, 231, 237) | handover-no-api |
| 标题区/按钮[转交给接口对接员] | borderLeftColor | rgb(220, 223, 230) | rgb(228, 231, 237) | handover-no-api |
| 标题区/按钮[转交给接口对接员] | cursor | pointer | not-allowed | handover-no-api |
| 标题区/按钮[转交给接口对接员]/不可点 | 文字 | false | true | handover-no-api |
| 标题区/按钮[转交给接口对接员]/图标 | color | rgb(96, 98, 102) | rgb(168, 171, 178) | handover-no-api |
| 标题区/按钮[转交给接口对接员]/图标 | borderTopColor | rgb(96, 98, 102) | rgb(168, 171, 178) | handover-no-api |
| 标题区/按钮[转交给接口对接员]/图标 | borderRightColor | rgb(96, 98, 102) | rgb(168, 171, 178) | handover-no-api |
| 标题区/按钮[转交给接口对接员]/图标 | borderBottomColor | rgb(96, 98, 102) | rgb(168, 171, 178) | handover-no-api |
| 标题区/按钮[转交给接口对接员]/图标 | borderLeftColor | rgb(96, 98, 102) | rgb(168, 171, 178) | handover-no-api |
| 标题区/按钮[转交给接口对接员]/图标 | cursor | pointer | not-allowed | handover-no-api |
| 环境条/接口地址 | 宽 | 415.05 | 76.59 | address-no-api |
| 环境条/接口地址/地址 | 文字 | https://openapi.huodaizi-data.example/openapi/v1 | — | address-no-api |
| 环境条/接口地址/地址 | 宽 | 359.66 | 21.2 | address-no-api |
| 环境条/复制 | 位置 x | 634.05 | 295.59 | address-no-api |
| 环境条/复制 | color | rgb(64, 158, 255) | rgb(160, 207, 255) | address-no-api |
| 环境条/复制 | cursor | pointer | not-allowed | address-no-api |
| 环境条/复制/不可点 | 文字 | false | true | address-no-api |
| 环境条/复制/图标 | 位置 x | 637.05 | 298.59 | address-no-api |
| 环境条/复制/图标 | color | rgb(64, 158, 255) | rgb(160, 207, 255) | address-no-api |
| 环境条/复制/图标 | borderTopColor | rgb(64, 158, 255) | rgb(160, 207, 255) | address-no-api |
| 环境条/复制/图标 | borderRightColor | rgb(64, 158, 255) | rgb(160, 207, 255) | address-no-api |
| 环境条/复制/图标 | borderBottomColor | rgb(64, 158, 255) | rgb(160, 207, 255) | address-no-api |
| 环境条/复制/图标 | borderLeftColor | rgb(64, 158, 255) | rgb(160, 207, 255) | address-no-api |
| 环境条/复制/图标 | cursor | pointer | not-allowed | address-no-api |
| 环境条/协议和版本 | 文字 | TLS 1.2 及以上 · REST · JSON · UTF-8 · 当前接口版本 v1.1 | TLS 1.2 及以上 · REST · JSON · UTF-8 · 当前接口版本 — | address-no-api |
| 环境条/协议和版本 | 位置 x | 873 | 883.19 | address-no-api |
| 环境条/协议和版本 | 宽 | 296 | 285.81 | address-no-api |
| 环境条/协议和版本 | marginLeft | 180.953px | 529.594px | address-no-api |
| 应用管理/表头[应用 / 来源系统] | 宽 | 187 | 166 | quota-per-minute |
| 应用管理/表头[应用 / 来源系统]/字 | 宽 | 186 | 165 | quota-per-minute |
| 应用管理/表头[应用标识 AppKey] | 位置 x | 206 | 185 | quota-per-minute |
| 应用管理/表头[应用标识 AppKey]/字 | 位置 x | 206 | 185 | quota-per-minute |
| 应用管理/表头[密钥] | 位置 x | 356 | 335 | quota-per-minute |
| 应用管理/表头[密钥] | 宽 | 197 | 190 | quota-per-minute |
| 应用管理/表头[密钥]/字 | 位置 x | 356 | 335 | quota-per-minute |
| 应用管理/表头[密钥]/字 | 宽 | 196 | 189 | quota-per-minute |
| 应用管理/表头[状态] | 位置 x | 553 | 525 | quota-per-minute |
| 应用管理/表头[状态]/字 | 位置 x | 553 | 525 | quota-per-minute |
| 应用管理/表头[IP 白名单] | 位置 x | 625 | 597 | quota-per-minute |
| 应用管理/表头[IP 白名单]/字 | 位置 x | 625 | 597 | quota-per-minute |
| 应用管理/表头[限流] | 位置 x | 747 | 719 | quota-per-minute |
| 应用管理/表头[限流] | 宽 | 82 | 110 | quota-per-minute |
| 应用管理/表头[限流]/字 | 位置 x | 747 | 719 | quota-per-minute |
| 应用管理/表头[限流]/字 | 宽 | 81 | 109 | quota-per-minute |
| 应用管理/行[总部 ERP 上传]/第1格 | 宽 | 187 | 166 | quota-per-minute |
| 应用管理/行[总部 ERP 上传]/第2格 | 位置 x | 206 | 185 | quota-per-minute |
| 应用管理/行[总部 ERP 上传]/第3格 | 位置 x | 356 | 335 | quota-per-minute |
| 应用管理/行[总部 ERP 上传]/第3格 | 宽 | 197 | 190 | quota-per-minute |
| 应用管理/行[总部 ERP 上传]/第4格 | 位置 x | 553 | 525 | quota-per-minute |
| 应用管理/行[总部 ERP 上传]/第5格 | 位置 x | 625 | 597 | quota-per-minute |
| 应用管理/行[总部 ERP 上传]/第6格 | 文字 | 20 次/秒 | 1,200 次/分钟 | quota-per-minute |
| 应用管理/行[总部 ERP 上传]/第6格 | 位置 x | 747 | 719 | quota-per-minute |
| 应用管理/行[总部 ERP 上传]/第6格 | 宽 | 82 | 110 | quota-per-minute |
| 应用管理/行[总部 ERP 上传]/来源系统 | 宽 | 162 | 141 | quota-per-minute |
| 应用管理/行[总部 ERP 上传]/到期 | 宽 | 172 | 165 | quota-per-minute |
| 应用管理/行[无锡分公司上传]/第1格 | 宽 | 187 | 166 | quota-per-minute |
| 应用管理/行[无锡分公司上传]/第2格 | 位置 x | 206 | 185 | quota-per-minute |
| 应用管理/行[无锡分公司上传]/第3格 | 位置 x | 356 | 335 | quota-per-minute |
| 应用管理/行[无锡分公司上传]/第3格 | 宽 | 197 | 190 | quota-per-minute |
| 应用管理/行[无锡分公司上传]/第4格 | 位置 x | 553 | 525 | quota-per-minute |
| 应用管理/行[无锡分公司上传]/第5格 | 位置 x | 625 | 597 | quota-per-minute |
| 应用管理/行[无锡分公司上传]/第6格 | 文字 | 20 次/秒 | 1,200 次/分钟 | quota-per-minute |
| 应用管理/行[无锡分公司上传]/第6格 | 位置 x | 747 | 719 | quota-per-minute |
| 应用管理/行[无锡分公司上传]/第6格 | 宽 | 82 | 110 | quota-per-minute |
| 应用管理/行[无锡分公司上传]/来源系统 | 宽 | 162 | 141 | quota-per-minute |
| 应用管理/行[无锡分公司上传]/到期 | 宽 | 172 | 165 | quota-per-minute |
| 应用管理/行[无锡分公司上传]/按钮[轮换密钥] | color | rgb(64, 158, 255) | rgb(160, 207, 255) | rotating-no-rotate |
| 应用管理/行[无锡分公司上传]/按钮[轮换密钥] | cursor | pointer | not-allowed | rotating-no-rotate |
| 应用管理/行[无锡分公司上传]/按钮[轮换密钥]/不可点 | 文字 | false | true | rotating-no-rotate |
| 联调状态清单/已通过 | 文字 | 已通过 17 / 18 项 | 已通过 — / — 项 | checklist-no-api |
| 联调状态清单/已通过 | 位置 x | 662 | 664.64 | checklist-no-api |
| 联调状态清单/已通过 | 宽 | 99 | 96.36 | checklist-no-api |
| 联调状态清单/表头[SRC-WX（日汇总模式）] | 存在 | 有 | 没有 | grain-from-upload-setting |
| 联调状态清单/表头[SRC-WX（日汇总模式）]/字 | 存在 | 有 | 没有 | grain-from-upload-setting |
| 联调状态清单/第1行/第3格 | 文字 | 通过 2025-09-22 14:06 | — | checklist-no-api |
| 联调状态清单/第1行/第4格 | 文字 | 通过 2026-09-21 10:12 | — | checklist-no-api |
| 联调状态清单/第2行/第3格 | 文字 | 通过 2025-09-22 14:06 | — | checklist-no-api |
| 联调状态清单/第2行/第4格 | 文字 | 通过 2026-09-21 10:12 | — | checklist-no-api |
| 联调状态清单/第3行/第3格 | 文字 | 通过 2025-09-23 16:31 | — | checklist-no-api |
| 联调状态清单/第3行/第4格 | 文字 | 不适用（日汇总模式） | — | checklist-no-api |
| 联调状态清单/第4行/第3格 | 文字 | 不适用（行级模式） | — | checklist-no-api |
| 联调状态清单/第4行/第4格 | 文字 | 通过 2026-09-24 11:20 | — | checklist-no-api |
| 联调状态清单/第5行/第3格 | 文字 | 通过 2025-09-24 09:48 | — | checklist-no-api |
| 联调状态清单/第5行/第4格 | 文字 | 通过 2026-09-24 11:36 | — | checklist-no-api |
| 联调状态清单/第6行/第3格 | 文字 | 通过 2025-09-24 09:52 | — | checklist-no-api |
| 联调状态清单/第6行/第4格 | 文字 | 通过 2026-09-24 11:38 | — | checklist-no-api |
| 联调状态清单/第7行/第3格 | 文字 | 通过 2025-09-25 10:15 | — | checklist-no-api |
| 联调状态清单/第7行/第4格 | 文字 | 通过 2026-09-24 14:02 | — | checklist-no-api |
| 联调状态清单/第8行/第3格 | 文字 | 未联调 去调试 | — | checklist-no-api |
| 联调状态清单/第8行/第4格 | 文字 | 通过 2026-09-24 14:05 | — | checklist-no-api |
| 联调状态清单/第9行/第3格 | 文字 | 通过 2025-09-25 10:40 | — | checklist-no-api |
| 联调状态清单/第9行/第4格 | 文字 | 通过 2026-09-25 09:30 | — | checklist-no-api |
| 联调状态清单/第10行/第3格 | 文字 | 通过 2026-10-14 15:20 | — | checklist-no-api |
| 联调状态清单/第10行/第4格 | 文字 | 通过 2026-09-26 16:44 | — | checklist-no-api |
| 联调状态清单/说明 | 文字 | “上传设置查询”在 SRC-HQ 上尚未联调。该接口返回来源系统当前的上传粒度与价格上传开关，ERP 端据此组织报文；切… | 联调状态还没有接口：逐项是否通过要等开放接入网关按调用结果给出（OQ-188），现在各项写“—”。在沙箱环境调通以后再切… | checklist-no-api |
| 联调状态清单/说明 | backgroundColor | rgb(255, 248, 235) | rgb(246, 248, 250) | checklist-no-api |
| 联调状态清单/说明 | borderLeftColor | rgb(240, 160, 32) | rgb(200, 208, 219) | checklist-no-api |
| 联调状态清单/说明/颜色 | 文字 | orange | 灰 | checklist-no-api |
| 接口文档中心/最近更新 | 文字 | 最近更新 v1.1（2026-09-15） | 最近更新 — | docs-version-no-api |
| 接口文档中心/最近更新 | 宽 | 157.91 | 63.13 | docs-version-no-api |
| 调试和签名 | 高 | 664.63 | 656.63 | debug-no-api |
| 在线调试（沙箱）/两栏 | 高 | 579.63 | 571.63 | debug-no-api |
| 在线调试（沙箱）/请求头表 | 高 | 143 | 135 | debug-no-api |
| 在线调试（沙箱）/请求头[请求地址]/名称 | 高 | 39 | 25 | debug-no-api |
| 在线调试（沙箱）/请求头[请求地址]/取值 | 文字 | POST https://sandbox-openapi.huodaizi-data.example/openapi/v… | POST —/sales/batch | debug-no-api |
| 在线调试（沙箱）/请求头[请求地址]/取值 | 高 | 39 | 25 | debug-no-api |
| 在线调试（沙箱）/请求头[X-App-Key]/名称 | 位置 y | 191.5 | 177.5 | debug-no-api |
| 在线调试（沙箱）/请求头[X-App-Key]/取值 | 位置 y | 191.5 | 177.5 | debug-no-api |
| 在线调试（沙箱）/请求头[X-Timestamp / X-Nonce]/名称 | 位置 y | 216.5 | 202.5 | debug-no-api |
| 在线调试（沙箱）/请求头[X-Timestamp / X-Nonce]/名称 | 高 | 25 | 28 | debug-no-api |
| 在线调试（沙箱）/请求头[X-Timestamp / X-Nonce]/取值 | 文字 | 1795501800000 / 9f2c41d7a6b84e03 | 发送时生成 | debug-no-api |
| 在线调试（沙箱）/请求头[X-Timestamp / X-Nonce]/取值 | 位置 y | 216.5 | 202.5 | debug-no-api |
| 在线调试（沙箱）/请求头[X-Timestamp / X-Nonce]/取值 | 高 | 25 | 28 | debug-no-api |
| 在线调试（沙箱）/请求头[X-Signature]/名称 | 位置 y | 241.5 | 230.5 | debug-no-api |
| 在线调试（沙箱）/请求头[X-Signature]/取值 | 位置 y | 241.5 | 230.5 | debug-no-api |
| 在线调试（沙箱）/请求头[X-Idempotency-Key]/名称 | 位置 y | 269.5 | 258.5 | debug-no-api |
| 在线调试（沙箱）/请求头[X-Idempotency-Key]/名称 | 高 | 25 | 28 | debug-no-api |
| 在线调试（沙箱）/请求头[X-Idempotency-Key]/取值 | 文字 | B-SBX-20261124-001 | 发送时生成 | debug-no-api |
| 在线调试（沙箱）/请求头[X-Idempotency-Key]/取值 | 位置 y | 269.5 | 258.5 | debug-no-api |
| 在线调试（沙箱）/请求头[X-Idempotency-Key]/取值 | 高 | 25 | 28 | debug-no-api |
| 在线调试（沙箱）/左栏小字1 | 位置 y | 303 | 295 | debug-no-api |
| 在线调试（沙箱）/请求报文 | 文字 | 取值：{   "items": [     {       "sourceSystem": "SRC-HQ",     … | 取值：；不可改：true | debug-no-api |
| 在线调试（沙箱）/请求报文 | 位置 y | 325 | 317 | debug-no-api |
| 在线调试（沙箱）/按钮行 | 位置 y | 615.63 | 607.63 | debug-no-api |
| 在线调试（沙箱）/按钮[发送请求] | 位置 y | 615.63 | 607.63 | debug-no-api |
| 在线调试（沙箱）/按钮[发送请求] | backgroundColor | rgb(64, 158, 255) | rgb(160, 207, 255) | debug-no-api |
| 在线调试（沙箱）/按钮[发送请求] | borderTopColor | rgb(64, 158, 255) | rgb(160, 207, 255) | debug-no-api |
| 在线调试（沙箱）/按钮[发送请求] | borderRightColor | rgb(64, 158, 255) | rgb(160, 207, 255) | debug-no-api |
| 在线调试（沙箱）/按钮[发送请求] | borderBottomColor | rgb(64, 158, 255) | rgb(160, 207, 255) | debug-no-api |
| 在线调试（沙箱）/按钮[发送请求] | borderLeftColor | rgb(64, 158, 255) | rgb(160, 207, 255) | debug-no-api |
| 在线调试（沙箱）/按钮[发送请求] | cursor | pointer | not-allowed | debug-no-api |
| 在线调试（沙箱）/按钮[发送请求]/不可点 | 文字 | false | true | debug-no-api |
| 在线调试（沙箱）/按钮[发送请求]/图标 | 位置 y | 624.63 | 616.63 | debug-no-api |
| 在线调试（沙箱）/按钮[发送请求]/图标 | cursor | pointer | not-allowed | debug-no-api |
| 在线调试（沙箱）/按钮[恢复示例报文] | 位置 y | 615.63 | 607.63 | debug-no-api |
| 在线调试（沙箱）/按钮[恢复示例报文] | color | rgb(96, 98, 102) | rgb(168, 171, 178) | debug-no-api |
| 在线调试（沙箱）/按钮[恢复示例报文] | borderTopColor | rgb(220, 223, 230) | rgb(228, 231, 237) | debug-no-api |
| 在线调试（沙箱）/按钮[恢复示例报文] | borderRightColor | rgb(220, 223, 230) | rgb(228, 231, 237) | debug-no-api |
| 在线调试（沙箱）/按钮[恢复示例报文] | borderBottomColor | rgb(220, 223, 230) | rgb(228, 231, 237) | debug-no-api |
| 在线调试（沙箱）/按钮[恢复示例报文] | borderLeftColor | rgb(220, 223, 230) | rgb(228, 231, 237) | debug-no-api |
| 在线调试（沙箱）/按钮[恢复示例报文] | cursor | pointer | not-allowed | debug-no-api |
| 在线调试（沙箱）/按钮[恢复示例报文]/不可点 | 文字 | false | true | debug-no-api |
| 在线调试（沙箱）/按钮行/小字 | 位置 y | 624.63 | 616.63 | debug-no-api |
| 调用日志 | 位置 y | 1679.08 | 1671.08 | debug-no-api |
| 调用日志/第1行/批次号 | color | rgb(64, 158, 255) | rgb(96, 98, 102) | batch-no-api |
| 调用日志/第1行/批次号 | borderTopColor | rgb(64, 158, 255) | rgb(96, 98, 102) | batch-no-api |
| 调用日志/第1行/批次号 | borderRightColor | rgb(64, 158, 255) | rgb(96, 98, 102) | batch-no-api |
| 调用日志/第1行/批次号 | borderBottomColor | rgb(64, 158, 255) | rgb(96, 98, 102) | batch-no-api |
| 调用日志/第1行/批次号 | borderLeftColor | rgb(64, 158, 255) | rgb(96, 98, 102) | batch-no-api |
| 调用日志/第1行/批次号 | cursor | pointer | auto | batch-no-api |
| 调用日志/第1行/批次号/能点开 | 文字 | true | false | batch-no-api |
| 调用日志/第3行/批次号 | color | rgb(64, 158, 255) | rgb(96, 98, 102) | batch-no-api |
| 调用日志/第3行/批次号 | borderTopColor | rgb(64, 158, 255) | rgb(96, 98, 102) | batch-no-api |
| 调用日志/第3行/批次号 | borderRightColor | rgb(64, 158, 255) | rgb(96, 98, 102) | batch-no-api |
| 调用日志/第3行/批次号 | borderBottomColor | rgb(64, 158, 255) | rgb(96, 98, 102) | batch-no-api |
| 调用日志/第3行/批次号 | borderLeftColor | rgb(64, 158, 255) | rgb(96, 98, 102) | batch-no-api |
| 调用日志/第3行/批次号 | cursor | pointer | auto | batch-no-api |
| 调用日志/第3行/批次号/能点开 | 文字 | true | false | batch-no-api |
| 调用日志/第4行/批次号 | color | rgb(64, 158, 255) | rgb(96, 98, 102) | batch-no-api |
| 调用日志/第4行/批次号 | borderTopColor | rgb(64, 158, 255) | rgb(96, 98, 102) | batch-no-api |
| 调用日志/第4行/批次号 | borderRightColor | rgb(64, 158, 255) | rgb(96, 98, 102) | batch-no-api |
| 调用日志/第4行/批次号 | borderBottomColor | rgb(64, 158, 255) | rgb(96, 98, 102) | batch-no-api |
| 调用日志/第4行/批次号 | borderLeftColor | rgb(64, 158, 255) | rgb(96, 98, 102) | batch-no-api |
| 调用日志/第4行/批次号 | cursor | pointer | auto | batch-no-api |
| 调用日志/第4行/批次号/能点开 | 文字 | true | false | batch-no-api |
| 调用日志/第5行/批次号 | color | rgb(64, 158, 255) | rgb(96, 98, 102) | batch-no-api |
| 调用日志/第5行/批次号 | borderTopColor | rgb(64, 158, 255) | rgb(96, 98, 102) | batch-no-api |
| 调用日志/第5行/批次号 | borderRightColor | rgb(64, 158, 255) | rgb(96, 98, 102) | batch-no-api |
| 调用日志/第5行/批次号 | borderBottomColor | rgb(64, 158, 255) | rgb(96, 98, 102) | batch-no-api |
| 调用日志/第5行/批次号 | borderLeftColor | rgb(64, 158, 255) | rgb(96, 98, 102) | batch-no-api |
| 调用日志/第5行/批次号 | cursor | pointer | auto | batch-no-api |
| 调用日志/第5行/批次号/能点开 | 文字 | true | false | batch-no-api |
| 调用日志/第8行/批次号 | color | rgb(64, 158, 255) | rgb(96, 98, 102) | batch-no-api |
| 调用日志/第8行/批次号 | borderTopColor | rgb(64, 158, 255) | rgb(96, 98, 102) | batch-no-api |
| 调用日志/第8行/批次号 | borderRightColor | rgb(64, 158, 255) | rgb(96, 98, 102) | batch-no-api |
| 调用日志/第8行/批次号 | borderBottomColor | rgb(64, 158, 255) | rgb(96, 98, 102) | batch-no-api |
| 调用日志/第8行/批次号 | borderLeftColor | rgb(64, 158, 255) | rgb(96, 98, 102) | batch-no-api |
| 调用日志/第8行/批次号 | cursor | pointer | auto | batch-no-api |
| 调用日志/第8行/批次号/能点开 | 文字 | true | false | batch-no-api |
| 调用日志/第9行/批次号 | color | rgb(64, 158, 255) | rgb(96, 98, 102) | batch-no-api |
| 调用日志/第9行/批次号 | borderTopColor | rgb(64, 158, 255) | rgb(96, 98, 102) | batch-no-api |
| 调用日志/第9行/批次号 | borderRightColor | rgb(64, 158, 255) | rgb(96, 98, 102) | batch-no-api |
| 调用日志/第9行/批次号 | borderBottomColor | rgb(64, 158, 255) | rgb(96, 98, 102) | batch-no-api |
| 调用日志/第9行/批次号 | borderLeftColor | rgb(64, 158, 255) | rgb(96, 98, 102) | batch-no-api |
| 调用日志/第9行/批次号 | cursor | pointer | auto | batch-no-api |
| 调用日志/第9行/批次号/能点开 | 文字 | true | false | batch-no-api |
| 调用日志/第11行/批次号 | color | rgb(64, 158, 255) | rgb(96, 98, 102) | batch-no-api |
| 调用日志/第11行/批次号 | borderTopColor | rgb(64, 158, 255) | rgb(96, 98, 102) | batch-no-api |
| 调用日志/第11行/批次号 | borderRightColor | rgb(64, 158, 255) | rgb(96, 98, 102) | batch-no-api |
| 调用日志/第11行/批次号 | borderBottomColor | rgb(64, 158, 255) | rgb(96, 98, 102) | batch-no-api |
| 调用日志/第11行/批次号 | borderLeftColor | rgb(64, 158, 255) | rgb(96, 98, 102) | batch-no-api |
| 调用日志/第11行/批次号 | cursor | pointer | auto | batch-no-api |
| 调用日志/第11行/批次号/能点开 | 文字 | true | false | batch-no-api |
| 调用日志/第12行/批次号 | color | rgb(64, 158, 255) | rgb(96, 98, 102) | batch-no-api |
| 调用日志/第12行/批次号 | borderTopColor | rgb(64, 158, 255) | rgb(96, 98, 102) | batch-no-api |
| 调用日志/第12行/批次号 | borderRightColor | rgb(64, 158, 255) | rgb(96, 98, 102) | batch-no-api |
| 调用日志/第12行/批次号 | borderBottomColor | rgb(64, 158, 255) | rgb(96, 98, 102) | batch-no-api |
| 调用日志/第12行/批次号 | borderLeftColor | rgb(64, 158, 255) | rgb(96, 98, 102) | batch-no-api |
| 调用日志/第12行/批次号 | cursor | pointer | auto | batch-no-api |
| 调用日志/第12行/批次号/能点开 | 文字 | true | false | batch-no-api |
| 调用日志/表下说明[1] | 文字 | 共 13 条 · 点击批次号查看逐行处理结果统计 | 共 13 条 · 批次的逐行处理结果还没有接口，批次号暂时不能点开 | batch-no-api |
| 调用日志/表下说明[1] | 宽 | 232.91 | 340.91 | batch-no-api |
| 联调状态清单/表头[SRC-WX（行级模式）] | 存在 | 没有 | 有 | grain-from-upload-setting |
| 联调状态清单/表头[SRC-WX（行级模式）]/字 | 存在 | 没有 | 有 | grain-from-upload-setting |
| 在线调试（沙箱）/右栏提示1 | 存在 | 没有 | 有 | debug-no-api |

</details>

<details><summary>签名校验工具：已知差异解释掉的 2 条（点开看）</summary>

| 元素 | 哪一项 | 原型 | 工程 | 归到 |
| --- | --- | --- | --- | --- |
| 签名校验工具/表单[X-Timestamp]/输入框 | 文字 | 提示语：；取值：1795501800000；不可改：false | 提示语：毫秒时间戳，例如 1795501800000；取值：1795501800000；不可改：false | sign-no-prefill |
| 签名校验工具/表单[X-Nonce]/输入框 | 文字 | 提示语：；取值：9f2c41d7a6b84e03；不可改：false | 提示语：随机串；取值：9f2c41d7a6b84e03；不可改：false | sign-no-prefill |

</details>

<details><summary>沙箱环境：已知差异解释掉的 74 条（点开看）</summary>

| 元素 | 哪一项 | 原型 | 工程 | 归到 |
| --- | --- | --- | --- | --- |
| 环境条/接口地址 | 宽 | 472.66 | 76.59 | address-no-api |
| 环境条/接口地址/地址 | 文字 | https://sandbox-openapi.huodaizi-data.example/openapi/v1 | — | address-no-api |
| 环境条/接口地址/地址 | 宽 | 417.27 | 21.2 | address-no-api |
| 环境条/复制 | 位置 x | 691.66 | 295.59 | address-no-api |
| 环境条/复制 | color | rgb(64, 158, 255) | rgb(160, 207, 255) | address-no-api |
| 环境条/复制 | cursor | pointer | not-allowed | address-no-api |
| 环境条/复制/不可点 | 文字 | false | true | address-no-api |
| 环境条/复制/图标 | 位置 x | 694.66 | 298.59 | address-no-api |
| 环境条/复制/图标 | color | rgb(64, 158, 255) | rgb(160, 207, 255) | address-no-api |
| 环境条/复制/图标 | borderTopColor | rgb(64, 158, 255) | rgb(160, 207, 255) | address-no-api |
| 环境条/复制/图标 | borderRightColor | rgb(64, 158, 255) | rgb(160, 207, 255) | address-no-api |
| 环境条/复制/图标 | borderBottomColor | rgb(64, 158, 255) | rgb(160, 207, 255) | address-no-api |
| 环境条/复制/图标 | borderLeftColor | rgb(64, 158, 255) | rgb(160, 207, 255) | address-no-api |
| 环境条/复制/图标 | cursor | pointer | not-allowed | address-no-api |
| 环境条/协议和版本 | 文字 | TLS 1.2 及以上 · REST · JSON · UTF-8 · 当前接口版本 v1.1 | TLS 1.2 及以上 · REST · JSON · UTF-8 · 当前接口版本 — | address-no-api |
| 环境条/协议和版本 | 位置 x | 873 | 883.19 | address-no-api |
| 环境条/协议和版本 | 宽 | 296 | 285.81 | address-no-api |
| 环境条/协议和版本 | marginLeft | 123.344px | 529.594px | address-no-api |
| 应用管理/表头[应用 / 来源系统] | 宽 | 187 | 166 | quota-per-minute |
| 应用管理/表头[应用 / 来源系统]/字 | 宽 | 186 | 165 | quota-per-minute |
| 应用管理/表头[应用标识 AppKey] | 位置 x | 206 | 185 | quota-per-minute |
| 应用管理/表头[应用标识 AppKey]/字 | 位置 x | 206 | 185 | quota-per-minute |
| 应用管理/表头[密钥] | 位置 x | 356 | 335 | quota-per-minute |
| 应用管理/表头[密钥] | 宽 | 197 | 190 | quota-per-minute |
| 应用管理/表头[密钥]/字 | 位置 x | 356 | 335 | quota-per-minute |
| 应用管理/表头[密钥]/字 | 宽 | 196 | 189 | quota-per-minute |
| 应用管理/表头[状态] | 位置 x | 553 | 525 | quota-per-minute |
| 应用管理/表头[状态]/字 | 位置 x | 553 | 525 | quota-per-minute |
| 应用管理/表头[IP 白名单] | 位置 x | 625 | 597 | quota-per-minute |
| 应用管理/表头[IP 白名单]/字 | 位置 x | 625 | 597 | quota-per-minute |
| 应用管理/表头[限流] | 位置 x | 747 | 719 | quota-per-minute |
| 应用管理/表头[限流] | 宽 | 82 | 110 | quota-per-minute |
| 应用管理/表头[限流]/字 | 位置 x | 747 | 719 | quota-per-minute |
| 应用管理/表头[限流]/字 | 宽 | 81 | 109 | quota-per-minute |
| 应用管理/行[总部 ERP 联调]/第1格 | 宽 | 187 | 166 | quota-per-minute |
| 应用管理/行[总部 ERP 联调]/第2格 | 位置 x | 206 | 185 | quota-per-minute |
| 应用管理/行[总部 ERP 联调]/第3格 | 位置 x | 356 | 335 | quota-per-minute |
| 应用管理/行[总部 ERP 联调]/第3格 | 宽 | 197 | 190 | quota-per-minute |
| 应用管理/行[总部 ERP 联调]/第4格 | 位置 x | 553 | 525 | quota-per-minute |
| 应用管理/行[总部 ERP 联调]/第5格 | 位置 x | 625 | 597 | quota-per-minute |
| 应用管理/行[总部 ERP 联调]/第6格 | 文字 | 20 次/秒 | 1,200 次/分钟 | quota-per-minute |
| 应用管理/行[总部 ERP 联调]/第6格 | 位置 x | 747 | 719 | quota-per-minute |
| 应用管理/行[总部 ERP 联调]/第6格 | 宽 | 82 | 110 | quota-per-minute |
| 应用管理/行[总部 ERP 联调]/来源系统 | 宽 | 162 | 141 | quota-per-minute |
| 应用管理/行[总部 ERP 联调]/到期 | 宽 | 172 | 165 | quota-per-minute |
| 应用管理/行[无锡分公司联调]/第1格 | 文字 | 无锡分公司联调SRC-WX 无锡分公司进销存 · 日汇总模式 | 无锡分公司联调SRC-WX 无锡分公司进销存 · 行级模式 | grain-from-upload-setting |
| 应用管理/行[无锡分公司联调]/第1格 | 宽 | 187 | 166 | quota-per-minute |
| 应用管理/行[无锡分公司联调]/第2格 | 位置 x | 206 | 185 | quota-per-minute |
| 应用管理/行[无锡分公司联调]/第3格 | 位置 x | 356 | 335 | quota-per-minute |
| 应用管理/行[无锡分公司联调]/第3格 | 宽 | 197 | 190 | quota-per-minute |
| 应用管理/行[无锡分公司联调]/第4格 | 位置 x | 553 | 525 | quota-per-minute |
| 应用管理/行[无锡分公司联调]/第5格 | 位置 x | 625 | 597 | quota-per-minute |
| 应用管理/行[无锡分公司联调]/第6格 | 文字 | 20 次/秒 | 1,200 次/分钟 | quota-per-minute |
| 应用管理/行[无锡分公司联调]/第6格 | 位置 x | 747 | 719 | quota-per-minute |
| 应用管理/行[无锡分公司联调]/第6格 | 宽 | 82 | 110 | quota-per-minute |
| 应用管理/行[无锡分公司联调]/来源系统 | 宽 | 162 | 141 | quota-per-minute |
| 应用管理/行[无锡分公司联调]/到期 | 宽 | 172 | 165 | quota-per-minute |
| 调用日志 | 位置 y | 1678.3 | 1670.3 | debug-no-api |
| 调用日志/第2行/批次号 | color | rgb(64, 158, 255) | rgb(96, 98, 102) | batch-no-api |
| 调用日志/第2行/批次号 | borderTopColor | rgb(64, 158, 255) | rgb(96, 98, 102) | batch-no-api |
| 调用日志/第2行/批次号 | borderRightColor | rgb(64, 158, 255) | rgb(96, 98, 102) | batch-no-api |
| 调用日志/第2行/批次号 | borderBottomColor | rgb(64, 158, 255) | rgb(96, 98, 102) | batch-no-api |
| 调用日志/第2行/批次号 | borderLeftColor | rgb(64, 158, 255) | rgb(96, 98, 102) | batch-no-api |
| 调用日志/第2行/批次号 | cursor | pointer | auto | batch-no-api |
| 调用日志/第2行/批次号/能点开 | 文字 | true | false | batch-no-api |
| 调用日志/第3行/批次号 | color | rgb(64, 158, 255) | rgb(96, 98, 102) | batch-no-api |
| 调用日志/第3行/批次号 | borderTopColor | rgb(64, 158, 255) | rgb(96, 98, 102) | batch-no-api |
| 调用日志/第3行/批次号 | borderRightColor | rgb(64, 158, 255) | rgb(96, 98, 102) | batch-no-api |
| 调用日志/第3行/批次号 | borderBottomColor | rgb(64, 158, 255) | rgb(96, 98, 102) | batch-no-api |
| 调用日志/第3行/批次号 | borderLeftColor | rgb(64, 158, 255) | rgb(96, 98, 102) | batch-no-api |
| 调用日志/第3行/批次号 | cursor | pointer | auto | batch-no-api |
| 调用日志/第3行/批次号/能点开 | 文字 | true | false | batch-no-api |
| 调用日志/表下说明[1] | 文字 | 共 5 条 · 点击批次号查看逐行处理结果统计 | 共 5 条 · 批次的逐行处理结果还没有接口，批次号暂时不能点开 | batch-no-api |
| 调用日志/表下说明[1] | 宽 | 226.3 | 334.3 | batch-no-api |

</details>

<details><summary>弹窗：创建应用：已知差异解释掉的 20 条（点开看）</summary>

| 元素 | 哪一项 | 原型 | 工程 | 归到 |
| --- | --- | --- | --- | --- |
| 弹窗/水平居中 | 高 | 404.09 | 444.09 | create-source-real |
| 弹窗 | 高 | 404.09 | 444.09 | create-source-real |
| 弹窗/内容 | 高 | 284.09 | 324.09 | create-source-real |
| 表单[来源系统] | 高 | 64 | 104 | create-source-real |
| 表单[来源系统]/标签 | cursor | default | auto | create-source-real |
| 表单[来源系统]/内容 | 高 | 64 | 104 | create-source-real |
| 表单[来源系统]/下拉 | 文字 | SRC-HQ 总部 ERP（行级模式） | 登记新的来源系统 | create-source-real |
| 表单[来源系统]/小字 | 位置 y | 198 | 238 | create-source-real |
| 表单[密钥有效期] | 位置 y | 248 | 288 | create-source-real |
| 表单[密钥有效期]/标签 | 位置 y | 248 | 288 | create-source-real |
| 表单[密钥有效期]/内容 | 位置 y | 248 | 288 | create-source-real |
| 表单[密钥有效期]/单选[1 年] | 位置 y | 248 | 288 | create-source-real |
| 表单[密钥有效期]/单选[2 年] | 位置 y | 248 | 288 | create-source-real |
| 提示1 | 位置 y | 298 | 338 | create-source-real |
| 提示1/加粗[只完整展示一次] | 位置 y | 311 | 351 | create-source-real |
| 底栏 | 位置 y | 340.09 | 380.09 | create-source-real |
| 底栏/按钮[取消] | 位置 y | 356.09 | 396.09 | create-source-real |
| 底栏/按钮[创建并生成密钥] | 位置 y | 356.09 | 396.09 | create-source-real |
| 表单[来源系统]/输入框1 | 存在 | 没有 | 有 | create-source-real |
| 表单[来源系统]/输入框2 | 存在 | 没有 | 有 | create-source-real |

</details>

## 清单二：没有解释的差异

没有。

## 像素比对

已知的差异抹平以后，把内容应该一模一样的区块和弹窗各截一张图按像素比。“明显不同”指某个颜色通道差了 32 以上；更轻微的色差是文字边缘的抗锯齿，如实列出，不算不同。

| 部分 | 区块 | 截图尺寸（原型 / 工程） | 有色差的像素 | 明显不同的像素 | 最大通道差 | 差异的范围 | 差异图 |
| --- | --- | --- | --- | --- | --- | --- | --- |
| 页面内容（正式环境） | 标题区 | 1184×51 / 1184×51 | 0 / 60384 | 0 | 0 | — | — |
| 页面内容（正式环境） | 环境条 | 1184×107 / 1184×107 | 0 / 126688 | 0 | 0 | — | — |
| 页面内容（正式环境） | 应用管理 | 1184×291 / 1184×291 | 8 / 344544 | 0 | 1 | x 0–2，y 285–288 | [差异图](pixel-diff/03-apps.png) |
| 页面内容（正式环境） | 联调状态清单 | 780×483 / 780×483 | 8 / 376740 | 0 | 1 | x 0–2，y 3–6 | [差异图](pixel-diff/04-checklist.png) |
| 页面内容（正式环境） | 接口文档中心 | 390×132 / 390×132 | 0 / 51480 | 0 | 0 | — | — |
| 页面内容（正式环境） | 接入约定速查 | 390×338 / 390×338 | 0 / 131820 | 0 | 0 | — | — |
| 页面内容（正式环境） | 在线调试（沙箱） | 1184×666 / 1184×666 | 0 / 788544 | 0 | 0 | — | — |
| 页面内容（正式环境） | 接口调用日志 | 1184×573 / 1184×573 | 0 / 678432 | 0 | 0 | — | — |
| 签名校验工具 | 签名校验工具 | 1184×509 / 1184×509 | 13 / 602656 | 0 | 16 | x 0–598，y 2–451 | [差异图](pixel-diff/10-sign-result.png) |
| 沙箱环境 | 环境条 | 1184×107 / 1184×107 | 0 / 126688 | 0 | 0 | — | — |
| 沙箱环境 | 应用管理 | 1184×290 / 1184×290 | 0 / 343360 | 0 | 0 | — | — |
| 沙箱环境 | 接口调用日志 | 1184×276 / 1184×276 | 0 / 326784 | 0 | 0 | — | — |
| 弹窗：创建应用 | 弹窗：创建应用 | 540×405 / 540×405 | 0 / 218700 | 0 | 0 | — | — |
| 弹窗：轮换密钥 | 弹窗：轮换密钥 | 540×328 / 540×328 | 0 / 177120 | 0 | 0 | — | — |
| 弹窗：密钥已轮换 · 请保存新密钥 | 弹窗：密钥已轮换 · 请保存新密钥 | 600×406 / 600×406 | 0 / 243600 | 0 | 0 | — | — |
| 弹窗：IP 白名单 | 弹窗：IP 白名单 | 540×292 / 540×292 | 0 / 157680 | 0 | 0 | — | — |

每个区块、每个弹窗都按像素比了。“请保存密钥”窗口比之前两边的密钥换成了同一串圆点；签名校验工具的“密钥”一格比之前两边显示的字也换成了同一串圆点。

弹窗的高度不是整数，截图最下面一行会透出弹窗后面的页面。按像素比弹窗之前把后面的页面藏起来了，只比弹窗本身；页面在“页面内容”那一部分比。

## 没有放进比对的不同

- “转交给接口对接员”弹窗、“批次处理结果”抽屉：原型画了，工程没有做（没有接口，见清单一的 handover-no-api、batch-no-api），没有可以比的（T-M2-20 汇报“等接口的”）
- “非钢材接入引导”区块：原型里只经营非钢材的企业才显示（原型默认的企业经营钢材，不显示，比对的两边都没有这一块）。工程现在不画这一块：会话和接口里没有“这家企业只经营非钢材”的标志，引导里的示例报文也是原型的示例数据（docs/prd/07 PG-D02“非钢材接入引导：只经营非钢材的企业显示”；T-M2-20 汇报“等接口的”；OQ（T-M2-20.oq.md））
- 在线调试点“发送请求”以后的样子（返回结果、耗时、下一步的提示）：工程发不了请求，没有可以比的（清单一的 debug-no-api）
- 下拉点开以后的选项：创建应用的“来源系统”原型是写死的三项，工程是真的来源系统；调用日志的“来源系统”筛选原型写死 SRC-HQ、SRC-WX，工程取这个环境里的应用登记的来源系统。收起来的样子比了（清单一的 create-source-real；contracts 里 listDownstreamAccessCallLogs）
- 创建应用成功以后的“应用已创建 · 请保存密钥”窗口：和“密钥已轮换”是同一个窗口，只少一段“旧密钥继续有效至……”的提示；比的是轮换以后的那一个。创建出来的应用标识两边都是现生成的（frontend/src/views/downstream/api-access/SecretDialog.vue）
- 停用、启用的确认框：两边都是组件库的确认框，标题和正文的文字在端到端用例里逐字核对过，没有放进这里量（e2e/tests/api-access.spec.ts“停用和启用”）
- 提示码 PRICE_DROPPED 鼠标停上去的说明：原型按“价格上传开关关着”和“超出上传范围”写了两种说明，工程只有一种（“价格字段未接收。销量照常入库”）——调用日志的接口只给提示码，不给是哪一种原因（contracts 里 AccessCallLog.hintCodes）
- 调用日志超过 20 条时表下面出现“加载更多”（接口是一页一页给的）；原型的示例只有 13 条，没有翻页。比对的状态里两边都没有这个按钮（contracts 里 listDownstreamAccessCallLogs（cursor、pageSize））
- 平台停用的应用，“启用”点不了并说明“须由平台重新启用”；数据管理员只能看，没有创建应用的按钮，操作一栏写“—”。原型没有这两种情况；比对用的是企业管理员、示例数据里没有平台停用的应用（错误码 3854；docs/prd/01 第 3.4 节权限矩阵）
- IP 白名单添加时工程也认 IPv6 地址和网段（后端认），写错时的提示是“请输入正确的 IP 地址或 CIDR 网段”，原型是“……IPv4 地址或 CIDR 网段”（backend/README.md“接入应用、密钥与沙箱”（白名单认 IPv4、IPv6、CIDR））
- 只在开发模式出现的两个面板（右下角“开发会话”、左下角“开发设置”）截图和比对时隐藏了（frontend/README.md“会话从哪里来”）
