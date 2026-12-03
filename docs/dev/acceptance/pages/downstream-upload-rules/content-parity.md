# PG-D04 上传条件规则：页面内容与原型的并排比对

这份清单由 `e2e/parity/content/downstream-upload-rules.spec.ts` 生成，不要手改。重新生成：

```bash
cd e2e && PARITY_OUT=../docs/dev/acceptance/pages pnpm exec playwright test --project=parity-content downstream-upload-rules
```

- 原型：`docs/prototype/downstream/upload-rules.html`；工程：`/downstream/upload-rules`（开发服务器，接口走前端的 mock，mock 的示例数据是原型页面上的那些）
- 浏览器：chromium 157.0.8103.50，视口 1440×900；工程用企业管理员（能改规则的人看到的样子）；工程的浏览器时间固定在 mock 的“今天”（2026-11-24T10:00:00+08:00）
- 位置和尺寸相差超过 0.02 像素算不同；位置是相对于所在区块（弹窗）左上角的
- 外壳（侧栏、页头、标题、页脚）不在这里比，见同目录上一级的 `shell-parity.md`
- 这一页没有密钥一类的敏感内容，截图没有盖住的地方

## 结论

| 比的部分 | 量到的元素（原型 / 工程） | 比了多少项 | 原样比不同的 | 已知差异解释掉的 | 没有解释的 |
| --- | --- | --- | --- | --- | --- |
| 页面内容（销售数据规则，SRC-HQ） | 300 / 274 | 14214 | 122 | 122 | 0 |
| 库存数据规则页签 | 85 / 85 | 4201 | 30 | 30 | 0 |
| 来源系统 SRC-WX（日汇总模式） | 120 / 107 | 5297 | 44 | 44 | 0 |
| 有未保存的修改 | 121 / 108 | 5200 | 43 | 43 | 0 |
| 有待生效的版本 | 297 / 273 | 13939 | 297 | 297 | 0 |
| 弹窗：添加条件 | 38 / 38 | 1364 | 0 | 0 | 0 |
| 弹窗：试算预览与保存 · 试算预览 | 110 / 110 | 4661 | 6 | 6 | 0 |
| 弹窗：试算预览与保存 · 生效时间 | 42 / 43 | 1351 | 3 | 3 | 0 |
| 弹窗：试算预览与保存 · 生成新版本 | 19 / 19 | 601 | 2 | 2 | 0 |
| 合计 | | 50828 | 547 | 547 | 0 |

**没有解释的差异：0 条。** 原样比出来的每一条不同都归到了下面“清单一”的某一条已知差异名下；抹平以后按像素比，没有明显不同的像素。

## 逐区块截图对照

原样截的图，没有做任何抹平。左边原型，右边工程。

### 页面内容（销售数据规则，SRC-HQ）

怎么到这个状态：原型：打开页面。工程：以企业管理员打开页面。两边都是“销售数据规则”页签、来源系统 SRC-HQ。

**标题区**

| 原型 | 工程 |
| --- | --- |
| ![原型](screenshots/01-page-head.prototype.png) | ![工程](screenshots/01-page-head.project.png) |

**来源系统、当前生效版本、页签**

| 原型 | 工程 |
| --- | --- |
| ![原型](screenshots/02-overview.prototype.png) | ![工程](screenshots/02-overview.project.png) |

**上传条件**

| 原型 | 工程 |
| --- | --- |
| ![原型](screenshots/03-rules.prototype.png) | ![工程](screenshots/03-rules.project.png) |

**规则模式**

| 原型 | 工程 |
| --- | --- |
| ![原型](screenshots/04-modes.prototype.png) | ![工程](screenshots/04-modes.project.png) |

**双层执行**

| 原型 | 工程 |
| --- | --- |
| ![原型](screenshots/05-layers.prototype.png) | ![工程](screenshots/05-layers.project.png) |

**规则模板**

| 原型 | 工程 |
| --- | --- |
| ![原型](screenshots/06-templates.prototype.png) | ![工程](screenshots/06-templates.project.png) |

**版本历史**

| 原型 | 工程 |
| --- | --- |
| ![原型](screenshots/07-history.prototype.png) | ![工程](screenshots/07-history.project.png) |

### 库存数据规则页签

怎么到这个状态：两边都点“库存数据规则”。

**来源系统、当前生效版本、页签**

| 原型 | 工程 |
| --- | --- |
| ![原型](screenshots/08-stock-overview.prototype.png) | ![工程](screenshots/08-stock-overview.project.png) |

**上传条件**

| 原型 | 工程 |
| --- | --- |
| ![原型](screenshots/09-stock-rules.prototype.png) | ![工程](screenshots/09-stock-rules.project.png) |

### 来源系统 SRC-WX（日汇总模式）

怎么到这个状态：两边都点来源系统 SRC-WX（销售数据规则页签）。

**来源系统、当前生效版本、页签**

| 原型 | 工程 |
| --- | --- |
| ![原型](screenshots/10-daily-overview.prototype.png) | ![工程](screenshots/10-daily-overview.project.png) |

**上传条件**

| 原型 | 工程 |
| --- | --- |
| ![原型](screenshots/11-daily-rules.prototype.png) | ![工程](screenshots/11-daily-rules.project.png) |

### 有未保存的修改

怎么到这个状态：两边都点“添加条件”，选“排除（黑名单）”、维度“大类”、取值“热轧板卷”，点“添加到规则”。

**标题区**

| 原型 | 工程 |
| --- | --- |
| ![原型](screenshots/12-dirty-page-head.prototype.png) | ![工程](screenshots/12-dirty-page-head.project.png) |

**上传条件**

| 原型 | 工程 |
| --- | --- |
| ![原型](screenshots/13-dirty-rules.prototype.png) | ![工程](screenshots/13-dirty-rules.project.png) |

### 有待生效的版本

怎么到这个状态：接着上一个状态：两边都点“试算并保存”→“下一步：选择生效时间”→（默认的“次日 00:00 生效”）“确认并生成新版本”→“完成”。

**标题区**

| 原型 | 工程 |
| --- | --- |
| ![原型](screenshots/14-pending-page-head.prototype.png) | ![工程](screenshots/14-pending-page-head.project.png) |

**来源系统、当前生效版本、页签**

| 原型 | 工程 |
| --- | --- |
| ![原型](screenshots/15-pending-overview.prototype.png) | ![工程](screenshots/15-pending-overview.project.png) |

**覆盖声明的提醒**

| 原型 | 工程 |
| --- | --- |
| ![原型](screenshots/16-pending-cover-alert.prototype.png) | ![工程](screenshots/16-pending-cover-alert.project.png) |

**上传条件**

| 原型 | 工程 |
| --- | --- |
| ![原型](screenshots/17-pending-rules.prototype.png) | ![工程](screenshots/17-pending-rules.project.png) |

**规则模板**

| 原型 | 工程 |
| --- | --- |
| ![原型](screenshots/18-pending-templates.prototype.png) | ![工程](screenshots/18-pending-templates.project.png) |

**版本历史**

| 原型 | 工程 |
| --- | --- |
| ![原型](screenshots/19-pending-history.prototype.png) | ![工程](screenshots/19-pending-history.project.png) |

### 弹窗：添加条件

怎么到这个状态：点标题区的“添加条件”，选“排除（黑名单）”、维度“大类”（默认）、取值“热轧板卷”。

| 原型 | 工程 |
| --- | --- |
| ![原型](screenshots/20-dialog-add.prototype.png) | ![工程](screenshots/20-dialog-add.project.png) |

### 弹窗：试算预览与保存 · 试算预览

怎么到这个状态：添加“排除 大类 为 热轧板卷”以后，点标题区的“试算并保存”。销售规则的试算在 mock 里是算得出来的样子。

| 原型 | 工程 |
| --- | --- |
| ![原型](screenshots/21-dialog-trial.prototype.png) | ![工程](screenshots/21-dialog-trial.project.png) |

### 弹窗：试算预览与保存 · 生效时间

怎么到这个状态：接着上一个：点“下一步：选择生效时间”。

| 原型 | 工程 |
| --- | --- |
| ![原型](screenshots/22-dialog-effective.prototype.png) | ![工程](screenshots/22-dialog-effective.project.png) |

### 弹窗：试算预览与保存 · 生成新版本

怎么到这个状态：接着上一个：（默认的“次日 00:00 生效”）点“确认并生成新版本”。

| 原型 | 工程 |
| --- | --- |
| ![原型](screenshots/23-dialog-done.prototype.png) | ![工程](screenshots/23-dialog-done.project.png) |

## 清单一：已知的差异

每一条是有意的，写明了原因和依据。“解释了几条”是把这一条抹平以后消失的不同的条数。

| 编号 | 差异 | 原因 | 依据 | 解释了几条 |
| --- | --- | --- | --- | --- |
| code-exclusion-phase2 | 原型的销售规则多一个条件“排除 ERP 客户编码 命中清单 3 个编码”，版本历史多一行（原型的 v6“新增按 ERP 客户编码排除”），添加条件的维度里多一项“按 ERP 内部编码排除”；工程没有这个条件，销售规则是 5 个条件、6 个版本。日汇总模式下的说明里，原型写“‘单笔吨位上下限’‘按内部编码排除’标为仅 ERP 端执行”，工程写的是后端给的两个只在 ERP 端执行的条件“单笔吨位上下限”“单笔数量上下限（非钢材）” | 按 ERP 内部编码（客户、部门、业务员）排除是需求 DN-23（P1，PRD 01 的功能清单标为二期）。后端（T-M2-04）的 18 个条件维度里没有它：listDownstreamUploadRuleDimensions 不给，存草稿时也不认。页面这条线不改后端和契约，不画一个存不了的条件。抹平的办法：在原型的画面上把这个条件和它那一行版本历史拿掉（改的是原型页面在浏览器里的数据，不改原型文件），日汇总的那段说明把原型的字抄到工程上。 | docs/prd/01-product-overview.md 的功能清单（DN-23、DN-27、DN-28：P1、二期）；docs/dev/tasks/M2.md T-M2-04 的记录（维度 18 个）；contracts 里 UploadRuleDim；T-M2-22.oq.md | 212 |
| version-per-type | 版本号：原型销售、库存共用一串版本号（当前 v7，两个页签看到的是同一个版本、同一张版本历史）；工程销售规则、库存规则各排各的（销售当前 v6，库存当前 v4，版本历史只列当前页签这一种规则的版本）。所以“当前生效版本”、版本历史第一列、保存以后“已生成新版本 vN”“在此之前仍按 vN 执行”里的版本号都和原型差着；库存页签上生效时间、修改人也是库存规则自己那一版的 | 后端的版本是按“企业 + 数据类型”排的（OQ-332）：销售规则和库存规则分别存草稿、分别试算、分别保存，各有各的版本号和生效时间，回滚、撤销也只动一种。页面显示接口给的版本号。抹平的办法：把原型上的版本号、生效时间和修改人抄到工程的画面上。 | OQ-332；docs/dev/tasks/M2.md T-M2-04 的记录；contracts 里 UploadRuleVersion.versionNo（“同一企业同一数据类型内从 1 递增”） | 22 |
| summary-generated | 版本历史的“变更摘要”：原型是人写的话（“销售：新增排除……”“销售、库存：限定仓库为……（不含常州新北库）；销售：业务日期不早于 2025-10-01”“入驻时套用模板‘全量上传’”），工程是后端按两版条件的增减自动生成的（“新增排除‘单笔吨位 大于 500 吨’”“新增只上传‘仓库 属于 ……’；新增只上传‘业务日期 不早于 2025-10-01’”），不带“销售：”的开头 | 变更摘要由后端在保存时按条件的增减生成，页面不能改；保存时填的“变更说明”接在摘要后面（“（说明：……）”）。版本历史只列一种规则的版本，所以不用“销售：”“库存：”区分。抹平的办法：把原型的摘要抄到工程的画面上。 | docs/dev/tasks/M2.md T-M2-04 的记录（changeSummary 由后端生成）；contracts 里 UploadRuleVersion.changeSummary | 17 |
| source-volume-no-api | 来源系统卡片的第二行：原型写“行级模式 · 日约 260 行”“日汇总模式（自 2026-10-01 业务日期起） · 日约 40 条汇总记录”，工程只写粒度，没有“日约 N” | 每个来源系统每天大约上传多少，没有接口给（上传粒度的接口 listDownstreamUploadSettingGrains 只给粒度和起始日期）。不编一个数。抹平的办法：把原型的这一行字抄到工程的画面上。 | contracts 里 UploadSettingGrainSource；RULES-BATCH7 第 7 节；T-M2-22.oq.md | 52 |
| filtered-no-api | 双层执行下面的说明：原型写“昨日（2026-11-23）规则过滤 31 条”，工程写“昨日规则过滤 — 条”，鼠标停在“—”上说明在等什么 | 被规则过滤的条数要开放接入网关在入口过滤时记下来、再由每日汇总的接口给页面，现在都还没有。写“—”，不编一个数，也不写日期。抹平的办法：把原型的这一段抄到工程的画面上。 | docs/dev/tasks/M2.md T-M2-22 的 12-01 记录；T-M2-22.oq.md | 16 |
| values-sorted | 一个条件里多个取值的先后：原型“大类 属于 建筑钢材 热轧板卷 配套辅材”，工程“大类 属于 配套辅材 建筑钢材 热轧板卷” | 后端保存时把一组取值按编码排好（选的先后不一样、内容一样的两份规则算同一份），页面照接口给的先后显示。抹平的办法：把原型上每个小方块的字抄到工程的画面上。 | backend/sdp-access 的 UploadRuleConditions.normalize（“一组编码按编码排好”）；docs/dev/tasks/M2.md T-M2-04 的记录 | 20 |
| template-defaults | 规则模板“仅指定仓库”的说明：原型写“套用后默认为苏州望亭库，可再调整”，工程写“套用时填写仓库编码，可再调整” | 仓库是企业 ERP 自己的编码，平台没有“本企业有哪些仓库”的清单可以取（OQ-337：品名、材质、仓库这三种条件的可选项从哪里来还没有定），所以没有可以默认的仓库：套用时打开窗口让人填编码。“仅指定品牌”的默认品牌两边一样，取的是企业画像里的代理品牌。抹平的办法：把原型的说明抄到工程的画面上。 | OQ-337；T-M2-22.oq.md | 2 |
| pending-blocks-edit | 有待生效的版本时：原型照样能添加条件、删除条件、套用模板、回滚；工程这些入口点不了（鼠标停上去有说明），条件上面多一条橙色的说明“vN 待生效……要再修改销售规则，先在版本历史里撤销它” | 后端规定一种规则同时只能有一个待生效的版本，有待生效的版本时不能再存草稿（返回 3965），要先撤销它（OQ-333）。页面先拦住，不让人点了才看到报错。抹平的办法：在工程的画面上把这些按钮改成能点的样子，把那条说明拿掉。 | OQ-333；docs/prd/04 的 SM-09；错误码 3965；docs/dev/tasks/M2.md T-M2-04 的记录 | 197 |
| no-data-std-no-api | 试算窗口里“对报送达标的影响”那一段的最后：原型写“这 30 日里有 22 个应报送日（每日）”，工程写“这 30 日里有 22 个应报送日”，没有括号里的应报送日类型 | 应报送日是哪一种（每日、工作日……）是平台的达标参数，试算的接口不给，下游经销端也没有读达标参数的接口。不把原型的示例参数写进页面。抹平的办法：把原型的这一句抄到工程的画面上。 | contracts 里 UploadRuleTrialNoData；T-M2-22.oq.md | 1 |
| file-trial-no-api | 试算窗口最下面的“上传样例文件试算”：原型是一个链接（点了在浏览器里拿样例文件试算），工程是点不了的字，鼠标停上去说明还没有做 | 样例文件试算要在浏览器里解析上传模板的文件、按草稿的条件逐行判断，文件的格式和判断的口径要和后端入库时一致，这一块还没有定（T-M2-22.oq.md）。先写出来、点不了，不做一个结果对不上的工具。抹平的办法：在工程的画面上把这几个字换成和原型一样的链接。 | docs/dev/tasks/M2.md T-M2-22 的 12-01 记录；T-M2-22.oq.md | 5 |
| no-notify | 选生效时间那一步下面蓝色的说明，最后一句：原型是“变更写入审计日志并通知企业管理员。”，工程是“变更写入审计日志。” | 后端现在保存规则只留痕、不发通知：PRD 08 第 8 节没有上传条件规则的通知事件，要不要发还没有答复（OQ-338）。页面不写实际不会发生的事，所以去掉“并通知企业管理员”；答复要发通知、后端做了以后再把这半句加回来。抹平的办法：把原型上这段说明抄到工程的画面上。 | OQ-338；docs/prd/08 第 8 节；backend/README.md“上传条件规则”的“不发通知” | 1 |
| note-not-prefilled | 选生效时间那一步的“变更说明”：原型的输入框里预先填好了一句摘要（“新增排除‘大类 为 热轧板卷’”）；工程的输入框是空的，里面有提示语“选填。增减了哪些条件由平台自动记进变更摘要，这里写原因”，右下角有字数“0 / 200” | 增减了哪些条件由后端在保存时自动写进变更摘要，变更说明是接在摘要后面的（“（说明：……）”）：页面再预填一遍同样的话，版本历史里会重复。所以留空，只让人写原因，并加了一句提示语。后端规定变更说明最多 200 个字（超了按请求格式不对拒绝），页面先限住并显示字数。抹平的办法：在工程的画面上把原型预填的那句话填进去（只改显示），把提示语和字数拿掉。 | contracts 里 UploadRuleSaveRequest.note（maxLength 200）、UploadRuleVersion.changeSummary；docs/dev/tasks/M2.md T-M2-04 的记录；T-M2-22.oq.md | 2 |

<details><summary>页面内容（销售数据规则，SRC-HQ）：已知差异解释掉的 122 条（点开看）</summary>

| 元素 | 哪一项 | 原型 | 工程 | 归到 |
| --- | --- | --- | --- | --- |
| 概览 | 高 | 145 | 133.59 | source-volume-no-api |
| 概览/来源系统一排 | 高 | 69 | 57.59 | source-volume-no-api |
| 概览/来源[SRC-HQ] | 高 | 69 | 57.59 | source-volume-no-api |
| 概览/来源[SRC-HQ]/粒度 | 文字 | 行级模式 · 日约 260 行 | 行级模式 | source-volume-no-api |
| 概览/来源[SRC-WX] | 高 | 69 | 57.59 | source-volume-no-api |
| 概览/来源[SRC-WX]/粒度 | 文字 | 日汇总模式（自 2026-10-01 业务日期起） · 日约 40 条汇总记录 | 日汇总模式（自 2026-10-01 业务日期起） | source-volume-no-api |
| 概览/来源[SRC-WX]/粒度 | 高 | 28 | 14 | source-volume-no-api |
| 概览/版本 | 高 | 69 | 57.59 | source-volume-no-api |
| 概览/版本/第1行 | 文字 | 当前生效版本 v7 | 当前生效版本 v6 | version-per-type |
| 概览/版本/版本号 | 文字 | v7 | v6 | version-per-type |
| 概览/页签一行 | 位置 y | 98 | 86.59 | source-volume-no-api |
| 概览/页签[销售数据规则] | 位置 y | 98 | 86.59 | source-volume-no-api |
| 概览/页签[销售数据规则]/字 | 位置 y | 98 | 86.59 | source-volume-no-api |
| 概览/页签[库存数据规则] | 位置 y | 98 | 86.59 | source-volume-no-api |
| 概览/页签[库存数据规则]/字 | 位置 y | 98 | 86.59 | source-volume-no-api |
| 概览/页签说明 | 位置 y | 106 | 94.59 | source-volume-no-api |
| 条件和说明 | 位置 y | 260.59 | 249.19 | source-volume-no-api |
| 条件和说明 | 高 | 526.19 | 481.55 | filtered-no-api |
| 上传条件 | 位置 y | 260.59 | 249.19 | source-volume-no-api |
| 上传条件 | 高 | 526.19 | 481.55 | filtered-no-api |
| 上传条件/标题/小字 | 文字 | SRC-HQ · 行级模式 · 共 6 个条件 | SRC-HQ · 行级模式 · 共 5 个条件 | code-exclusion-phase2 |
| 上传条件/条数 | 文字 | 6 | 5 | code-exclusion-phase2 |
| 上传条件/第1条/内容 | 文字 | 只上传：大类属于建筑钢材热轧板卷配套辅材 | 只上传：大类属于配套辅材建筑钢材热轧板卷 | values-sorted |
| 上传条件/第1条/方块2 | 文字 | 建筑钢材 | 配套辅材 | values-sorted |
| 上传条件/第1条/方块3 | 文字 | 热轧板卷 | 建筑钢材 | values-sorted |
| 上传条件/第1条/方块4 | 文字 | 配套辅材 | 热轧板卷 | values-sorted |
| 上传条件/第6条 | 存在 | 有 | 没有 | code-exclusion-phase2 |
| 上传条件/第6条/新增 | 存在 | 有 | 没有 | code-exclusion-phase2 |
| 上传条件/第6条/内容 | 存在 | 有 | 没有 | code-exclusion-phase2 |
| 上传条件/第6条/开头 | 存在 | 有 | 没有 | code-exclusion-phase2 |
| 上传条件/第6条/方块1 | 存在 | 有 | 没有 | code-exclusion-phase2 |
| 上传条件/第6条/方块2 | 存在 | 有 | 没有 | code-exclusion-phase2 |
| 上传条件/第6条/字1 | 存在 | 有 | 没有 | code-exclusion-phase2 |
| 上传条件/第6条/字2 | 存在 | 有 | 没有 | code-exclusion-phase2 |
| 上传条件/第6条/执行位置 | 存在 | 有 | 没有 | code-exclusion-phase2 |
| 上传条件/第6条/执行位置/图标 | 存在 | 有 | 没有 | code-exclusion-phase2 |
| 上传条件/第6条/删除 | 存在 | 有 | 没有 | code-exclusion-phase2 |
| 上传条件/第6条/删除/不可点 | 存在 | 有 | 没有 | code-exclusion-phase2 |
| 上传条件/第6条/删除/图标 | 存在 | 有 | 没有 | code-exclusion-phase2 |
| 上传条件/执行位置说明 | 位置 y | 405 | 347 | code-exclusion-phase2 |
| 上传条件/执行位置说明/加粗[行级模式下全部条件为“ERP 端与平台双重执行”：] | 位置 y | 418 | 360 | code-exclusion-phase2 |
| 上传条件/去别处设置 | 位置 y | 481.19 | 423.19 | code-exclusion-phase2 |
| 上传条件/去别处设置/链接[上传设置 · 价格与金额上传] | 位置 y | 481.19 | 423.19 | code-exclusion-phase2 |
| 上传条件/去别处设置/链接[已上传数据自查] | 位置 y | 495.19 | 437.19 | code-exclusion-phase2 |
| 规则模式 | 位置 y | 260.59 | 249.19 | source-volume-no-api |
| 双层执行 | 位置 y | 481.59 | 470.19 | source-volume-no-api |
| 双层执行 | 高 | 282.64 | 260.55 | filtered-no-api |
| 双层执行/说明 | 文字 | 被过滤的数据不落盘，平台只记录被过滤的条数，用于每日汇总展示。昨日（2026-11-23）规则过滤 31 条。查看每日汇… | 被过滤的数据不落盘，平台只记录被过滤的条数，用于每日汇总展示。昨日规则过滤 — 条。查看每日汇总 › | filtered-no-api |
| 双层执行/说明 | 高 | 86.28 | 64.19 | filtered-no-api |
| 双层执行/说明/加粗[31] | 存在 | 有 | 没有 | filtered-no-api |
| 双层执行/说明/链接[查看每日汇总 ›] | 位置 x | 34 | 235.78 | filtered-no-api |
| 双层执行/说明/链接[查看每日汇总 ›] | 宽 | 320.75 | 85.13 | filtered-no-api |
| 双层执行/说明/链接[查看每日汇总 ›] | 高 | 37.09 | 15 | filtered-no-api |
| 双层执行/审计 | 位置 y | 251.64 | 229.55 | filtered-no-api |
| 双层执行/审计/锁 | 位置 y | 252.64 | 230.55 | filtered-no-api |
| 规则模板 | 位置 y | 800.78 | 744.73 | filtered-no-api |
| 规则模板[仅指定仓库]/说明 | 文字 | 只上传指定仓库的数据。套用后默认为苏州望亭库，可再调整。 | 只上传指定仓库的数据。套用时填写仓库编码，可再调整。 | template-defaults |
| 版本历史 | 位置 y | 1035.06 | 979.02 | filtered-no-api |
| 版本历史 | 高 | 338.58 | 309.06 | summary-generated |
| 版本历史/表格 | 高 | 274.58 | 245.06 | summary-generated |
| 版本历史/行数 | 文字 | 7 | 6 | code-exclusion-phase2 |
| 版本历史/第1行/第1格 | 文字 | v7 | v6 | version-per-type |
| 版本历史/第1行/第5格 | 文字 | 销售：新增排除“单笔吨位 大于 500 吨” | 新增排除“单笔吨位 大于 500 吨” | summary-generated |
| 版本历史/第2行 | 高 | 49 | 29.52 | code-exclusion-phase2 |
| 版本历史/第2行/第1格 | 文字 | v6 | v5 | code-exclusion-phase2 |
| 版本历史/第2行/第1格 | 高 | 49 | 29.52 | code-exclusion-phase2 |
| 版本历史/第2行/第2格 | 高 | 49 | 29.52 | code-exclusion-phase2 |
| 版本历史/第2行/第3格 | 文字 | 2026-09-28 10:15 | 2026-06-22 09:30 | code-exclusion-phase2 |
| 版本历史/第2行/第3格 | 高 | 49 | 29.52 | code-exclusion-phase2 |
| 版本历史/第2行/第4格 | 文字 | 2026-10-01 00:00 | 2026-06-23 00:00 | code-exclusion-phase2 |
| 版本历史/第2行/第4格 | 高 | 49 | 29.52 | code-exclusion-phase2 |
| 版本历史/第2行/第5格 | 文字 | 销售：新增按 ERP 客户编码排除（3 个编码）；配合 SRC-WX 切换为日汇总模式 | 新增排除“品牌 为 北辰” | summary-generated |
| 版本历史/第2行/第5格 | 高 | 49 | 29.52 | code-exclusion-phase2 |
| 版本历史/第2行/第6格 | 高 | 49 | 29.52 | code-exclusion-phase2 |
| 版本历史/第2行/第7格 | 高 | 49 | 29.52 | code-exclusion-phase2 |
| 版本历史/第3行 | 位置 y | 154.52 | 135.03 | code-exclusion-phase2 |
| 版本历史/第3行 | 高 | 29.52 | 49 | code-exclusion-phase2 |
| 版本历史/第3行/第1格 | 文字 | v5 | v4 | code-exclusion-phase2 |
| 版本历史/第3行/第1格 | 位置 y | 154.52 | 135.03 | code-exclusion-phase2 |
| 版本历史/第3行/第1格 | 高 | 29.52 | 49 | code-exclusion-phase2 |
| 版本历史/第3行/第2格 | 文字 | 刘雯 数据管理员 | 陈海峰 企业管理员 | code-exclusion-phase2 |
| 版本历史/第3行/第2格 | 位置 y | 154.52 | 135.03 | code-exclusion-phase2 |
| 版本历史/第3行/第2格 | 高 | 29.52 | 49 | code-exclusion-phase2 |
| 版本历史/第3行/第3格 | 文字 | 2026-06-22 09:30 | 2026-03-16 14:08 | code-exclusion-phase2 |
| 版本历史/第3行/第3格 | 位置 y | 154.52 | 135.03 | code-exclusion-phase2 |
| 版本历史/第3行/第3格 | 高 | 29.52 | 49 | code-exclusion-phase2 |
| 版本历史/第3行/第4格 | 文字 | 2026-06-23 00:00 | 2026-03-17 00:00 | code-exclusion-phase2 |
| 版本历史/第3行/第4格 | 位置 y | 154.52 | 135.03 | code-exclusion-phase2 |
| 版本历史/第3行/第4格 | 高 | 29.52 | 49 | code-exclusion-phase2 |
| 版本历史/第3行/第5格 | 文字 | 销售、库存：新增排除“品牌 为 北辰” | 新增只上传“仓库 属于 苏州望亭库、上海宝山库、无锡惠山库”；新增只上传“业务日期 不早于 2025-10-01” | summary-generated |
| 版本历史/第3行/第5格 | 位置 y | 154.52 | 135.03 | code-exclusion-phase2 |
| 版本历史/第3行/第5格 | 高 | 29.52 | 49 | code-exclusion-phase2 |
| 版本历史/第3行/第6格 | 位置 y | 154.52 | 135.03 | code-exclusion-phase2 |
| 版本历史/第3行/第6格 | 高 | 29.52 | 49 | code-exclusion-phase2 |
| 版本历史/第3行/第7格 | 位置 y | 154.52 | 135.03 | code-exclusion-phase2 |
| 版本历史/第3行/第7格 | 高 | 29.52 | 49 | code-exclusion-phase2 |
| 版本历史/第4行/第1格 | 文字 | v4 | v3 | code-exclusion-phase2 |
| 版本历史/第4行/第3格 | 文字 | 2026-03-16 14:08 | 2025-12-02 11:20 | code-exclusion-phase2 |
| 版本历史/第4行/第4格 | 文字 | 2026-03-17 00:00 | 2025-12-03 00:00 | code-exclusion-phase2 |
| 版本历史/第4行/第5格 | 文字 | 销售、库存：限定仓库为苏州望亭库、上海宝山库、无锡惠山库（不含常州新北库）；销售：业务日期不早于 2025-10-01 | 新增只上传“大类 属于 配套辅材、建筑钢材、热轧板卷”；移除只上传“大类 属于 建筑钢材” | summary-generated |
| 版本历史/第5行/第1格 | 文字 | v3 | v2 | code-exclusion-phase2 |
| 版本历史/第5行/第3格 | 文字 | 2025-12-02 11:20 | 2025-10-08 15:46 | code-exclusion-phase2 |
| 版本历史/第5行/第4格 | 文字 | 2025-12-03 00:00 | 2025-10-09 00:00 | code-exclusion-phase2 |
| 版本历史/第5行/第5格 | 文字 | 销售、库存：大类增加“热轧板卷”“配套辅材”（非钢材，按数量） | 新增只上传“大类 属于 建筑钢材” | summary-generated |
| 版本历史/第6行/第1格 | 文字 | v2 | v1 | code-exclusion-phase2 |
| 版本历史/第6行/第3格 | 文字 | 2025-10-08 15:46 | 2025-09-25 16:02 | code-exclusion-phase2 |
| 版本历史/第6行/第4格 | 文字 | 2025-10-09 00:00 | 2025-09-25 16:02 | code-exclusion-phase2 |
| 版本历史/第6行/第5格 | 文字 | 套用模板“仅建材”：只上传大类为建筑钢材 | 首次设置：全量上传 | summary-generated |
| 版本历史/第7行 | 存在 | 有 | 没有 | code-exclusion-phase2 |
| 版本历史/第7行/第1格 | 存在 | 有 | 没有 | code-exclusion-phase2 |
| 版本历史/第7行/第2格 | 存在 | 有 | 没有 | code-exclusion-phase2 |
| 版本历史/第7行/第3格 | 存在 | 有 | 没有 | code-exclusion-phase2 |
| 版本历史/第7行/第4格 | 存在 | 有 | 没有 | code-exclusion-phase2 |
| 版本历史/第7行/第5格 | 存在 | 有 | 没有 | code-exclusion-phase2 |
| 版本历史/第7行/第6格 | 存在 | 有 | 没有 | code-exclusion-phase2 |
| 版本历史/第7行/第7格 | 存在 | 有 | 没有 | code-exclusion-phase2 |
| 版本历史/第7行/版本号 | 存在 | 有 | 没有 | code-exclusion-phase2 |
| 版本历史/第7行/角色 | 存在 | 有 | 没有 | code-exclusion-phase2 |
| 版本历史/第7行/状态 | 存在 | 有 | 没有 | code-exclusion-phase2 |
| 版本历史/第7行/操作 | 存在 | 有 | 没有 | code-exclusion-phase2 |
| 版本历史/第7行/操作/不可点 | 存在 | 有 | 没有 | code-exclusion-phase2 |
| 双层执行/说明/加粗[—] | 存在 | 没有 | 有 | filtered-no-api |

</details>

<details><summary>库存数据规则页签：已知差异解释掉的 30 条（点开看）</summary>

| 元素 | 哪一项 | 原型 | 工程 | 归到 |
| --- | --- | --- | --- | --- |
| 概览 | 高 | 145 | 133.59 | source-volume-no-api |
| 概览/来源系统一排 | 高 | 69 | 57.59 | source-volume-no-api |
| 概览/来源[SRC-HQ] | 高 | 69 | 57.59 | source-volume-no-api |
| 概览/来源[SRC-HQ]/粒度 | 文字 | 行级模式 · 日约 260 行 | 行级模式 | source-volume-no-api |
| 概览/来源[SRC-WX] | 高 | 69 | 57.59 | source-volume-no-api |
| 概览/来源[SRC-WX]/粒度 | 文字 | 日汇总模式（自 2026-10-01 业务日期起） · 日约 40 条汇总记录 | 日汇总模式（自 2026-10-01 业务日期起） | source-volume-no-api |
| 概览/来源[SRC-WX]/粒度 | 高 | 28 | 14 | source-volume-no-api |
| 概览/版本 | 位置 x | 935.94 | 947.94 | version-per-type |
| 概览/版本 | 宽 | 229.06 | 217.06 | version-per-type |
| 概览/版本 | 高 | 69 | 57.59 | source-volume-no-api |
| 概览/版本 | marginLeft | 260.938px | 272.938px | version-per-type |
| 概览/版本/第1行 | 文字 | 当前生效版本 v7 | 当前生效版本 v4 | version-per-type |
| 概览/版本/第1行 | 位置 x | 935.94 | 947.94 | version-per-type |
| 概览/版本/第1行 | 宽 | 229.06 | 217.06 | version-per-type |
| 概览/版本/第2行 | 文字 | 生效时间 2026-11-10 00:00 · 修改人 陈海峰 | 生效时间 2026-06-23 00:00 · 修改人 刘雯 | version-per-type |
| 概览/版本/第2行 | 位置 x | 935.94 | 947.94 | version-per-type |
| 概览/版本/第2行 | 宽 | 229.06 | 217.06 | version-per-type |
| 概览/版本/版本号 | 文字 | v7 | v4 | version-per-type |
| 概览/页签一行 | 位置 y | 98 | 86.59 | source-volume-no-api |
| 概览/页签[销售数据规则] | 位置 y | 98 | 86.59 | source-volume-no-api |
| 概览/页签[销售数据规则]/字 | 位置 y | 98 | 86.59 | source-volume-no-api |
| 概览/页签[库存数据规则] | 位置 y | 98 | 86.59 | source-volume-no-api |
| 概览/页签[库存数据规则]/字 | 位置 y | 98 | 86.59 | source-volume-no-api |
| 概览/页签说明 | 位置 y | 106 | 94.59 | source-volume-no-api |
| 上传条件 | 位置 y | 260.59 | 249.19 | source-volume-no-api |
| 上传条件 | 高 | 503.64 | 481.55 | filtered-no-api |
| 上传条件/第1条/内容 | 文字 | 只上传：大类属于建筑钢材热轧板卷配套辅材 | 只上传：大类属于配套辅材建筑钢材热轧板卷 | values-sorted |
| 上传条件/第1条/方块2 | 文字 | 建筑钢材 | 配套辅材 | values-sorted |
| 上传条件/第1条/方块3 | 文字 | 热轧板卷 | 建筑钢材 | values-sorted |
| 上传条件/第1条/方块4 | 文字 | 配套辅材 | 热轧板卷 | values-sorted |

</details>

<details><summary>来源系统 SRC-WX（日汇总模式）：已知差异解释掉的 44 条（点开看）</summary>

| 元素 | 哪一项 | 原型 | 工程 | 归到 |
| --- | --- | --- | --- | --- |
| 概览 | 高 | 145 | 133.59 | source-volume-no-api |
| 概览/来源系统一排 | 高 | 69 | 57.59 | source-volume-no-api |
| 概览/来源[SRC-HQ] | 高 | 69 | 57.59 | source-volume-no-api |
| 概览/来源[SRC-HQ]/粒度 | 文字 | 行级模式 · 日约 260 行 | 行级模式 | source-volume-no-api |
| 概览/来源[SRC-WX] | 高 | 69 | 57.59 | source-volume-no-api |
| 概览/来源[SRC-WX]/粒度 | 文字 | 日汇总模式（自 2026-10-01 业务日期起） · 日约 40 条汇总记录 | 日汇总模式（自 2026-10-01 业务日期起） | source-volume-no-api |
| 概览/来源[SRC-WX]/粒度 | 高 | 28 | 14 | source-volume-no-api |
| 概览/版本 | 高 | 69 | 57.59 | source-volume-no-api |
| 概览/版本/第1行 | 文字 | 当前生效版本 v7 | 当前生效版本 v6 | version-per-type |
| 概览/版本/版本号 | 文字 | v7 | v6 | version-per-type |
| 概览/页签一行 | 位置 y | 98 | 86.59 | source-volume-no-api |
| 概览/页签[销售数据规则] | 位置 y | 98 | 86.59 | source-volume-no-api |
| 概览/页签[销售数据规则]/字 | 位置 y | 98 | 86.59 | source-volume-no-api |
| 概览/页签[库存数据规则] | 位置 y | 98 | 86.59 | source-volume-no-api |
| 概览/页签[库存数据规则]/字 | 位置 y | 98 | 86.59 | source-volume-no-api |
| 概览/页签说明 | 位置 y | 106 | 94.59 | source-volume-no-api |
| 上传条件 | 位置 y | 260.59 | 249.19 | source-volume-no-api |
| 上传条件 | 高 | 548.28 | 490.28 | filtered-no-api |
| 上传条件/标题/小字 | 文字 | SRC-WX · 日汇总模式 · 共 6 个条件 | SRC-WX · 日汇总模式 · 共 5 个条件 | code-exclusion-phase2 |
| 上传条件/条数 | 文字 | 6 | 5 | code-exclusion-phase2 |
| 上传条件/第1条/内容 | 文字 | 只上传：大类属于建筑钢材热轧板卷配套辅材 | 只上传：大类属于配套辅材建筑钢材热轧板卷 | values-sorted |
| 上传条件/第1条/方块2 | 文字 | 建筑钢材 | 配套辅材 | values-sorted |
| 上传条件/第1条/方块3 | 文字 | 热轧板卷 | 建筑钢材 | values-sorted |
| 上传条件/第1条/方块4 | 文字 | 配套辅材 | 热轧板卷 | values-sorted |
| 上传条件/第6条 | 存在 | 有 | 没有 | code-exclusion-phase2 |
| 上传条件/第6条/新增 | 存在 | 有 | 没有 | code-exclusion-phase2 |
| 上传条件/第6条/内容 | 存在 | 有 | 没有 | code-exclusion-phase2 |
| 上传条件/第6条/开头 | 存在 | 有 | 没有 | code-exclusion-phase2 |
| 上传条件/第6条/方块1 | 存在 | 有 | 没有 | code-exclusion-phase2 |
| 上传条件/第6条/方块2 | 存在 | 有 | 没有 | code-exclusion-phase2 |
| 上传条件/第6条/字1 | 存在 | 有 | 没有 | code-exclusion-phase2 |
| 上传条件/第6条/字2 | 存在 | 有 | 没有 | code-exclusion-phase2 |
| 上传条件/第6条/执行位置 | 存在 | 有 | 没有 | code-exclusion-phase2 |
| 上传条件/第6条/执行位置/图标 | 存在 | 有 | 没有 | code-exclusion-phase2 |
| 上传条件/第6条/删除 | 存在 | 有 | 没有 | code-exclusion-phase2 |
| 上传条件/第6条/删除/不可点 | 存在 | 有 | 没有 | code-exclusion-phase2 |
| 上传条件/第6条/删除/图标 | 存在 | 有 | 没有 | code-exclusion-phase2 |
| 上传条件/执行位置说明 | 文字 | 日汇总模式下的执行位置：“单笔吨位上下限”“按内部编码排除”标为仅 ERP 端执行。原因：日汇总记录是多张单据按维度汇总… | 日汇总模式下的执行位置：“单笔吨位上下限”“单笔数量上下限”标为仅 ERP 端执行。原因：日汇总记录是多张单据按维度汇总… | code-exclusion-phase2 |
| 上传条件/执行位置说明 | 位置 y | 405 | 347 | code-exclusion-phase2 |
| 上传条件/执行位置说明/加粗[日汇总模式下的执行位置：] | 位置 y | 418 | 360 | code-exclusion-phase2 |
| 上传条件/执行位置说明/加粗[仅 ERP 端执行] | 位置 y | 418 | 360 | code-exclusion-phase2 |
| 上传条件/去别处设置 | 位置 y | 503.28 | 445.28 | code-exclusion-phase2 |
| 上传条件/去别处设置/链接[上传设置 · 价格与金额上传] | 位置 y | 503.28 | 445.28 | code-exclusion-phase2 |
| 上传条件/去别处设置/链接[已上传数据自查] | 位置 y | 517.28 | 459.28 | code-exclusion-phase2 |

</details>

<details><summary>有未保存的修改：已知差异解释掉的 43 条（点开看）</summary>

| 元素 | 哪一项 | 原型 | 工程 | 归到 |
| --- | --- | --- | --- | --- |
| 上传条件 | 位置 y | 260.59 | 249.19 | source-volume-no-api |
| 上传条件 | 高 | 638.28 | 580.28 | code-exclusion-phase2 |
| 上传条件/标题/小字 | 文字 | SRC-HQ · 行级模式 · 共 7 个条件 | SRC-HQ · 行级模式 · 共 6 个条件 | code-exclusion-phase2 |
| 上传条件/条数 | 文字 | 7 | 6 | code-exclusion-phase2 |
| 上传条件/第1条/内容 | 文字 | 只上传：大类属于建筑钢材热轧板卷配套辅材 | 只上传：大类属于配套辅材建筑钢材热轧板卷 | values-sorted |
| 上传条件/第1条/方块2 | 文字 | 建筑钢材 | 配套辅材 | values-sorted |
| 上传条件/第1条/方块3 | 文字 | 热轧板卷 | 建筑钢材 | values-sorted |
| 上传条件/第1条/方块4 | 文字 | 配套辅材 | 热轧板卷 | values-sorted |
| 上传条件/第6条 | backgroundColor | rgb(255, 255, 255) | rgb(247, 251, 255) | code-exclusion-phase2 |
| 上传条件/第6条 | borderTopColor | rgb(230, 233, 239) | rgb(156, 197, 247) | code-exclusion-phase2 |
| 上传条件/第6条 | borderRightColor | rgb(230, 233, 239) | rgb(156, 197, 247) | code-exclusion-phase2 |
| 上传条件/第6条 | borderBottomColor | rgb(230, 233, 239) | rgb(156, 197, 247) | code-exclusion-phase2 |
| 上传条件/第6条 | borderLeftColor | rgb(230, 233, 239) | rgb(156, 197, 247) | code-exclusion-phase2 |
| 上传条件/第6条/新增 | 文字 | false | true | code-exclusion-phase2 |
| 上传条件/第6条/内容 | 文字 | 排除：ERP 客户编码命中清单3 个编码（平台只保存不可逆摘要，不接收名称） | 排除：大类为热轧板卷新增，未保存 | code-exclusion-phase2 |
| 上传条件/第6条/方块1 | 文字 | ERP 客户编码 | 大类 | code-exclusion-phase2 |
| 上传条件/第6条/方块1 | 宽 | 93.41 | 42 | code-exclusion-phase2 |
| 上传条件/第6条/方块2 | 文字 | 3 个编码 | 热轧板卷 | code-exclusion-phase2 |
| 上传条件/第6条/方块2 | 位置 x | 261.41 | 168 | code-exclusion-phase2 |
| 上传条件/第6条/方块2 | 宽 | 65.55 | 68 | code-exclusion-phase2 |
| 上传条件/第6条/字1 | 文字 | 命中清单 | 为 | code-exclusion-phase2 |
| 上传条件/第6条/字1 | 位置 x | 197.41 | 146 | code-exclusion-phase2 |
| 上传条件/第6条/字1 | 宽 | 56 | 14 | code-exclusion-phase2 |
| 上传条件/第6条/字2 | 存在 | 有 | 没有 | code-exclusion-phase2 |
| 上传条件/第7条 | 存在 | 有 | 没有 | code-exclusion-phase2 |
| 上传条件/第7条/新增 | 存在 | 有 | 没有 | code-exclusion-phase2 |
| 上传条件/第7条/内容 | 存在 | 有 | 没有 | code-exclusion-phase2 |
| 上传条件/第7条/开头 | 存在 | 有 | 没有 | code-exclusion-phase2 |
| 上传条件/第7条/方块1 | 存在 | 有 | 没有 | code-exclusion-phase2 |
| 上传条件/第7条/方块2 | 存在 | 有 | 没有 | code-exclusion-phase2 |
| 上传条件/第7条/字1 | 存在 | 有 | 没有 | code-exclusion-phase2 |
| 上传条件/第7条/新增标记 | 存在 | 有 | 没有 | code-exclusion-phase2 |
| 上传条件/第7条/执行位置 | 存在 | 有 | 没有 | code-exclusion-phase2 |
| 上传条件/第7条/执行位置/图标 | 存在 | 有 | 没有 | code-exclusion-phase2 |
| 上传条件/第7条/删除 | 存在 | 有 | 没有 | code-exclusion-phase2 |
| 上传条件/第7条/删除/不可点 | 存在 | 有 | 没有 | code-exclusion-phase2 |
| 上传条件/第7条/删除/图标 | 存在 | 有 | 没有 | code-exclusion-phase2 |
| 上传条件/执行位置说明 | 位置 y | 517.09 | 459.09 | code-exclusion-phase2 |
| 上传条件/执行位置说明/加粗[行级模式下全部条件为“ERP 端与平台双重执行”：] | 位置 y | 530.09 | 472.09 | code-exclusion-phase2 |
| 上传条件/去别处设置 | 位置 y | 593.28 | 535.28 | code-exclusion-phase2 |
| 上传条件/去别处设置/链接[上传设置 · 价格与金额上传] | 位置 y | 593.28 | 535.28 | code-exclusion-phase2 |
| 上传条件/去别处设置/链接[已上传数据自查] | 位置 y | 607.28 | 549.28 | code-exclusion-phase2 |
| 上传条件/第6条/新增标记 | 存在 | 没有 | 有 | code-exclusion-phase2 |

</details>

<details><summary>有待生效的版本：已知差异解释掉的 297 条（点开看）</summary>

| 元素 | 哪一项 | 原型 | 工程 | 归到 |
| --- | --- | --- | --- | --- |
| 标题区/按钮[添加条件] | color | rgb(96, 98, 102) | rgb(168, 171, 178) | pending-blocks-edit |
| 标题区/按钮[添加条件] | borderTopColor | rgb(220, 223, 230) | rgb(228, 231, 237) | pending-blocks-edit |
| 标题区/按钮[添加条件] | borderRightColor | rgb(220, 223, 230) | rgb(228, 231, 237) | pending-blocks-edit |
| 标题区/按钮[添加条件] | borderBottomColor | rgb(220, 223, 230) | rgb(228, 231, 237) | pending-blocks-edit |
| 标题区/按钮[添加条件] | borderLeftColor | rgb(220, 223, 230) | rgb(228, 231, 237) | pending-blocks-edit |
| 标题区/按钮[添加条件] | cursor | pointer | not-allowed | pending-blocks-edit |
| 标题区/按钮[添加条件]/不可点 | 文字 | false | true | pending-blocks-edit |
| 标题区/按钮[添加条件]/图标 | color | rgb(96, 98, 102) | rgb(168, 171, 178) | pending-blocks-edit |
| 标题区/按钮[添加条件]/图标 | borderTopColor | rgb(96, 98, 102) | rgb(168, 171, 178) | pending-blocks-edit |
| 标题区/按钮[添加条件]/图标 | borderRightColor | rgb(96, 98, 102) | rgb(168, 171, 178) | pending-blocks-edit |
| 标题区/按钮[添加条件]/图标 | borderBottomColor | rgb(96, 98, 102) | rgb(168, 171, 178) | pending-blocks-edit |
| 标题区/按钮[添加条件]/图标 | borderLeftColor | rgb(96, 98, 102) | rgb(168, 171, 178) | pending-blocks-edit |
| 标题区/按钮[添加条件]/图标 | cursor | pointer | not-allowed | pending-blocks-edit |
| 概览/来源[SRC-HQ]/粒度 | 文字 | 行级模式 · 日约 260 行 | 行级模式 | source-volume-no-api |
| 概览/来源[SRC-WX]/粒度 | 文字 | 日汇总模式（自 2026-10-01 业务日期起） · 日约 40 条汇总记录 | 日汇总模式（自 2026-10-01 业务日期起） | source-volume-no-api |
| 概览/来源[SRC-WX]/粒度 | 高 | 28 | 14 | source-volume-no-api |
| 概览/版本/第1行 | 文字 | 当前生效版本 v7 | 当前生效版本 v6 | version-per-type |
| 概览/版本/第3行 | 文字 | v8 待生效，将于 2026-11-25 00:00 生效 | v7 待生效，将于 2026-11-25 00:00 生效 | version-per-type |
| 概览/版本/版本号 | 文字 | v7 | v6 | version-per-type |
| 上传条件 | 高 | 584.19 | 580.28 | pending-blocks-edit |
| 上传条件/标题/小字 | 文字 | SRC-HQ · 行级模式 · 共 7 个条件 | SRC-HQ · 行级模式 · 共 6 个条件 | code-exclusion-phase2 |
| 上传条件/按钮[添加条件] | color | rgb(96, 98, 102) | rgb(168, 171, 178) | pending-blocks-edit |
| 上传条件/按钮[添加条件] | borderTopColor | rgb(220, 223, 230) | rgb(228, 231, 237) | pending-blocks-edit |
| 上传条件/按钮[添加条件] | borderRightColor | rgb(220, 223, 230) | rgb(228, 231, 237) | pending-blocks-edit |
| 上传条件/按钮[添加条件] | borderBottomColor | rgb(220, 223, 230) | rgb(228, 231, 237) | pending-blocks-edit |
| 上传条件/按钮[添加条件] | borderLeftColor | rgb(220, 223, 230) | rgb(228, 231, 237) | pending-blocks-edit |
| 上传条件/按钮[添加条件] | cursor | pointer | not-allowed | pending-blocks-edit |
| 上传条件/按钮[添加条件]/不可点 | 文字 | false | true | pending-blocks-edit |
| 上传条件/按钮[添加条件]/图标 | color | rgb(96, 98, 102) | rgb(168, 171, 178) | pending-blocks-edit |
| 上传条件/按钮[添加条件]/图标 | borderTopColor | rgb(96, 98, 102) | rgb(168, 171, 178) | pending-blocks-edit |
| 上传条件/按钮[添加条件]/图标 | borderRightColor | rgb(96, 98, 102) | rgb(168, 171, 178) | pending-blocks-edit |
| 上传条件/按钮[添加条件]/图标 | borderBottomColor | rgb(96, 98, 102) | rgb(168, 171, 178) | pending-blocks-edit |
| 上传条件/按钮[添加条件]/图标 | borderLeftColor | rgb(96, 98, 102) | rgb(168, 171, 178) | pending-blocks-edit |
| 上传条件/按钮[添加条件]/图标 | cursor | pointer | not-allowed | pending-blocks-edit |
| 上传条件/条数 | 文字 | 7 | 6 | code-exclusion-phase2 |
| 上传条件/第1条 | 位置 y | 53 | 107.09 | pending-blocks-edit |
| 上传条件/第1条/内容 | 文字 | 只上传：大类属于建筑钢材热轧板卷配套辅材 | 只上传：大类属于配套辅材建筑钢材热轧板卷 | values-sorted |
| 上传条件/第1条/内容 | 位置 y | 64 | 118.09 | pending-blocks-edit |
| 上传条件/第1条/开头 | 位置 y | 66 | 120.09 | pending-blocks-edit |
| 上传条件/第1条/方块1 | 位置 y | 64 | 118.09 | pending-blocks-edit |
| 上传条件/第1条/方块2 | 文字 | 建筑钢材 | 配套辅材 | values-sorted |
| 上传条件/第1条/方块2 | 位置 y | 64 | 118.09 | pending-blocks-edit |
| 上传条件/第1条/方块3 | 文字 | 热轧板卷 | 建筑钢材 | values-sorted |
| 上传条件/第1条/方块3 | 位置 y | 64 | 118.09 | pending-blocks-edit |
| 上传条件/第1条/方块4 | 文字 | 配套辅材 | 热轧板卷 | values-sorted |
| 上传条件/第1条/方块4 | 位置 y | 64 | 118.09 | pending-blocks-edit |
| 上传条件/第1条/字1 | 位置 y | 66 | 120.09 | pending-blocks-edit |
| 上传条件/第1条/执行位置 | 位置 y | 64 | 118.09 | pending-blocks-edit |
| 上传条件/第1条/执行位置/图标 | 位置 y | 69 | 123.09 | pending-blocks-edit |
| 上传条件/第1条/删除 | 位置 y | 65 | 119.09 | pending-blocks-edit |
| 上传条件/第1条/删除 | color | rgb(144, 147, 153) | rgb(200, 201, 204) | pending-blocks-edit |
| 上传条件/第1条/删除 | cursor | pointer | not-allowed | pending-blocks-edit |
| 上传条件/第1条/删除/不可点 | 文字 | false | true | pending-blocks-edit |
| 上传条件/第1条/删除/图标 | 位置 y | 68 | 122.09 | pending-blocks-edit |
| 上传条件/第1条/删除/图标 | color | rgb(144, 147, 153) | rgb(200, 201, 204) | pending-blocks-edit |
| 上传条件/第1条/删除/图标 | borderTopColor | rgb(144, 147, 153) | rgb(200, 201, 204) | pending-blocks-edit |
| 上传条件/第1条/删除/图标 | borderRightColor | rgb(144, 147, 153) | rgb(200, 201, 204) | pending-blocks-edit |
| 上传条件/第1条/删除/图标 | borderBottomColor | rgb(144, 147, 153) | rgb(200, 201, 204) | pending-blocks-edit |
| 上传条件/第1条/删除/图标 | borderLeftColor | rgb(144, 147, 153) | rgb(200, 201, 204) | pending-blocks-edit |
| 上传条件/第1条/删除/图标 | cursor | pointer | not-allowed | pending-blocks-edit |
| 上传条件/第2条 | 位置 y | 111 | 165.09 | pending-blocks-edit |
| 上传条件/第2条/内容 | 位置 y | 122 | 176.09 | pending-blocks-edit |
| 上传条件/第2条/开头 | 位置 y | 124 | 178.09 | pending-blocks-edit |
| 上传条件/第2条/方块1 | 位置 y | 122 | 176.09 | pending-blocks-edit |
| 上传条件/第2条/方块2 | 位置 y | 122 | 176.09 | pending-blocks-edit |
| 上传条件/第2条/方块3 | 位置 y | 122 | 176.09 | pending-blocks-edit |
| 上传条件/第2条/方块4 | 位置 y | 122 | 176.09 | pending-blocks-edit |
| 上传条件/第2条/字1 | 位置 y | 124 | 178.09 | pending-blocks-edit |
| 上传条件/第2条/执行位置 | 位置 y | 122 | 176.09 | pending-blocks-edit |
| 上传条件/第2条/执行位置/图标 | 位置 y | 127 | 181.09 | pending-blocks-edit |
| 上传条件/第2条/删除 | 位置 y | 123 | 177.09 | pending-blocks-edit |
| 上传条件/第2条/删除 | color | rgb(144, 147, 153) | rgb(200, 201, 204) | pending-blocks-edit |
| 上传条件/第2条/删除 | cursor | pointer | not-allowed | pending-blocks-edit |
| 上传条件/第2条/删除/不可点 | 文字 | false | true | pending-blocks-edit |
| 上传条件/第2条/删除/图标 | 位置 y | 126 | 180.09 | pending-blocks-edit |
| 上传条件/第2条/删除/图标 | color | rgb(144, 147, 153) | rgb(200, 201, 204) | pending-blocks-edit |
| 上传条件/第2条/删除/图标 | borderTopColor | rgb(144, 147, 153) | rgb(200, 201, 204) | pending-blocks-edit |
| 上传条件/第2条/删除/图标 | borderRightColor | rgb(144, 147, 153) | rgb(200, 201, 204) | pending-blocks-edit |
| 上传条件/第2条/删除/图标 | borderBottomColor | rgb(144, 147, 153) | rgb(200, 201, 204) | pending-blocks-edit |
| 上传条件/第2条/删除/图标 | borderLeftColor | rgb(144, 147, 153) | rgb(200, 201, 204) | pending-blocks-edit |
| 上传条件/第2条/删除/图标 | cursor | pointer | not-allowed | pending-blocks-edit |
| 上传条件/第3条 | 位置 y | 169 | 223.09 | pending-blocks-edit |
| 上传条件/第3条/内容 | 位置 y | 180 | 234.09 | pending-blocks-edit |
| 上传条件/第3条/开头 | 位置 y | 182 | 236.09 | pending-blocks-edit |
| 上传条件/第3条/方块1 | 位置 y | 180 | 234.09 | pending-blocks-edit |
| 上传条件/第3条/方块2 | 位置 y | 180 | 234.09 | pending-blocks-edit |
| 上传条件/第3条/字1 | 位置 y | 182 | 236.09 | pending-blocks-edit |
| 上传条件/第3条/执行位置 | 位置 y | 180 | 234.09 | pending-blocks-edit |
| 上传条件/第3条/执行位置/图标 | 位置 y | 185 | 239.09 | pending-blocks-edit |
| 上传条件/第3条/删除 | 位置 y | 181 | 235.09 | pending-blocks-edit |
| 上传条件/第3条/删除 | color | rgb(144, 147, 153) | rgb(200, 201, 204) | pending-blocks-edit |
| 上传条件/第3条/删除 | cursor | pointer | not-allowed | pending-blocks-edit |
| 上传条件/第3条/删除/不可点 | 文字 | false | true | pending-blocks-edit |
| 上传条件/第3条/删除/图标 | 位置 y | 184 | 238.09 | pending-blocks-edit |
| 上传条件/第3条/删除/图标 | color | rgb(144, 147, 153) | rgb(200, 201, 204) | pending-blocks-edit |
| 上传条件/第3条/删除/图标 | borderTopColor | rgb(144, 147, 153) | rgb(200, 201, 204) | pending-blocks-edit |
| 上传条件/第3条/删除/图标 | borderRightColor | rgb(144, 147, 153) | rgb(200, 201, 204) | pending-blocks-edit |
| 上传条件/第3条/删除/图标 | borderBottomColor | rgb(144, 147, 153) | rgb(200, 201, 204) | pending-blocks-edit |
| 上传条件/第3条/删除/图标 | borderLeftColor | rgb(144, 147, 153) | rgb(200, 201, 204) | pending-blocks-edit |
| 上传条件/第3条/删除/图标 | cursor | pointer | not-allowed | pending-blocks-edit |
| 上传条件/第4条 | 位置 y | 227 | 281.09 | pending-blocks-edit |
| 上传条件/第4条/内容 | 位置 y | 238 | 292.09 | pending-blocks-edit |
| 上传条件/第4条/开头 | 位置 y | 240 | 294.09 | pending-blocks-edit |
| 上传条件/第4条/方块1 | 位置 y | 238 | 292.09 | pending-blocks-edit |
| 上传条件/第4条/方块2 | 位置 y | 238 | 292.09 | pending-blocks-edit |
| 上传条件/第4条/字1 | 位置 y | 240 | 294.09 | pending-blocks-edit |
| 上传条件/第4条/执行位置 | 位置 y | 238 | 292.09 | pending-blocks-edit |
| 上传条件/第4条/执行位置/图标 | 位置 y | 243 | 297.09 | pending-blocks-edit |
| 上传条件/第4条/删除 | 位置 y | 239 | 293.09 | pending-blocks-edit |
| 上传条件/第4条/删除 | color | rgb(144, 147, 153) | rgb(200, 201, 204) | pending-blocks-edit |
| 上传条件/第4条/删除 | cursor | pointer | not-allowed | pending-blocks-edit |
| 上传条件/第4条/删除/不可点 | 文字 | false | true | pending-blocks-edit |
| 上传条件/第4条/删除/图标 | 位置 y | 242 | 296.09 | pending-blocks-edit |
| 上传条件/第4条/删除/图标 | color | rgb(144, 147, 153) | rgb(200, 201, 204) | pending-blocks-edit |
| 上传条件/第4条/删除/图标 | borderTopColor | rgb(144, 147, 153) | rgb(200, 201, 204) | pending-blocks-edit |
| 上传条件/第4条/删除/图标 | borderRightColor | rgb(144, 147, 153) | rgb(200, 201, 204) | pending-blocks-edit |
| 上传条件/第4条/删除/图标 | borderBottomColor | rgb(144, 147, 153) | rgb(200, 201, 204) | pending-blocks-edit |
| 上传条件/第4条/删除/图标 | borderLeftColor | rgb(144, 147, 153) | rgb(200, 201, 204) | pending-blocks-edit |
| 上传条件/第4条/删除/图标 | cursor | pointer | not-allowed | pending-blocks-edit |
| 上传条件/第5条 | 位置 y | 285 | 339.09 | pending-blocks-edit |
| 上传条件/第5条/内容 | 位置 y | 296 | 350.09 | pending-blocks-edit |
| 上传条件/第5条/开头 | 位置 y | 298 | 352.09 | pending-blocks-edit |
| 上传条件/第5条/方块1 | 位置 y | 296 | 350.09 | pending-blocks-edit |
| 上传条件/第5条/方块2 | 位置 y | 296 | 350.09 | pending-blocks-edit |
| 上传条件/第5条/字1 | 位置 y | 298 | 352.09 | pending-blocks-edit |
| 上传条件/第5条/执行位置 | 位置 y | 296 | 350.09 | pending-blocks-edit |
| 上传条件/第5条/执行位置/图标 | 位置 y | 301 | 355.09 | pending-blocks-edit |
| 上传条件/第5条/删除 | 位置 y | 297 | 351.09 | pending-blocks-edit |
| 上传条件/第5条/删除 | color | rgb(144, 147, 153) | rgb(200, 201, 204) | pending-blocks-edit |
| 上传条件/第5条/删除 | cursor | pointer | not-allowed | pending-blocks-edit |
| 上传条件/第5条/删除/不可点 | 文字 | false | true | pending-blocks-edit |
| 上传条件/第5条/删除/图标 | 位置 y | 300 | 354.09 | pending-blocks-edit |
| 上传条件/第5条/删除/图标 | color | rgb(144, 147, 153) | rgb(200, 201, 204) | pending-blocks-edit |
| 上传条件/第5条/删除/图标 | borderTopColor | rgb(144, 147, 153) | rgb(200, 201, 204) | pending-blocks-edit |
| 上传条件/第5条/删除/图标 | borderRightColor | rgb(144, 147, 153) | rgb(200, 201, 204) | pending-blocks-edit |
| 上传条件/第5条/删除/图标 | borderBottomColor | rgb(144, 147, 153) | rgb(200, 201, 204) | pending-blocks-edit |
| 上传条件/第5条/删除/图标 | borderLeftColor | rgb(144, 147, 153) | rgb(200, 201, 204) | pending-blocks-edit |
| 上传条件/第5条/删除/图标 | cursor | pointer | not-allowed | pending-blocks-edit |
| 上传条件/第6条 | 位置 y | 343 | 397.09 | pending-blocks-edit |
| 上传条件/第6条/内容 | 文字 | 排除：ERP 客户编码命中清单3 个编码（平台只保存不可逆摘要，不接收名称） | 排除：大类为热轧板卷 | code-exclusion-phase2 |
| 上传条件/第6条/内容 | 位置 y | 354 | 408.09 | pending-blocks-edit |
| 上传条件/第6条/开头 | 位置 y | 356 | 410.09 | pending-blocks-edit |
| 上传条件/第6条/方块1 | 文字 | ERP 客户编码 | 大类 | code-exclusion-phase2 |
| 上传条件/第6条/方块1 | 位置 y | 354 | 408.09 | pending-blocks-edit |
| 上传条件/第6条/方块1 | 宽 | 93.41 | 42 | code-exclusion-phase2 |
| 上传条件/第6条/方块2 | 文字 | 3 个编码 | 热轧板卷 | code-exclusion-phase2 |
| 上传条件/第6条/方块2 | 位置 x | 261.41 | 168 | code-exclusion-phase2 |
| 上传条件/第6条/方块2 | 位置 y | 354 | 408.09 | pending-blocks-edit |
| 上传条件/第6条/方块2 | 宽 | 65.55 | 68 | code-exclusion-phase2 |
| 上传条件/第6条/字1 | 文字 | 命中清单 | 为 | code-exclusion-phase2 |
| 上传条件/第6条/字1 | 位置 x | 197.41 | 146 | code-exclusion-phase2 |
| 上传条件/第6条/字1 | 位置 y | 356 | 410.09 | pending-blocks-edit |
| 上传条件/第6条/字1 | 宽 | 56 | 14 | code-exclusion-phase2 |
| 上传条件/第6条/字2 | 存在 | 有 | 没有 | code-exclusion-phase2 |
| 上传条件/第6条/执行位置 | 位置 y | 354 | 408.09 | pending-blocks-edit |
| 上传条件/第6条/执行位置/图标 | 位置 y | 359 | 413.09 | pending-blocks-edit |
| 上传条件/第6条/删除 | 位置 y | 355 | 409.09 | pending-blocks-edit |
| 上传条件/第6条/删除 | color | rgb(144, 147, 153) | rgb(200, 201, 204) | pending-blocks-edit |
| 上传条件/第6条/删除 | cursor | pointer | not-allowed | pending-blocks-edit |
| 上传条件/第6条/删除/不可点 | 文字 | false | true | pending-blocks-edit |
| 上传条件/第6条/删除/图标 | 位置 y | 358 | 412.09 | pending-blocks-edit |
| 上传条件/第6条/删除/图标 | color | rgb(144, 147, 153) | rgb(200, 201, 204) | pending-blocks-edit |
| 上传条件/第6条/删除/图标 | borderTopColor | rgb(144, 147, 153) | rgb(200, 201, 204) | pending-blocks-edit |
| 上传条件/第6条/删除/图标 | borderRightColor | rgb(144, 147, 153) | rgb(200, 201, 204) | pending-blocks-edit |
| 上传条件/第6条/删除/图标 | borderBottomColor | rgb(144, 147, 153) | rgb(200, 201, 204) | pending-blocks-edit |
| 上传条件/第6条/删除/图标 | borderLeftColor | rgb(144, 147, 153) | rgb(200, 201, 204) | pending-blocks-edit |
| 上传条件/第6条/删除/图标 | cursor | pointer | not-allowed | pending-blocks-edit |
| 上传条件/第7条 | 存在 | 有 | 没有 | code-exclusion-phase2 |
| 上传条件/第7条/新增 | 存在 | 有 | 没有 | code-exclusion-phase2 |
| 上传条件/第7条/内容 | 存在 | 有 | 没有 | code-exclusion-phase2 |
| 上传条件/第7条/开头 | 存在 | 有 | 没有 | code-exclusion-phase2 |
| 上传条件/第7条/方块1 | 存在 | 有 | 没有 | code-exclusion-phase2 |
| 上传条件/第7条/方块2 | 存在 | 有 | 没有 | code-exclusion-phase2 |
| 上传条件/第7条/字1 | 存在 | 有 | 没有 | code-exclusion-phase2 |
| 上传条件/第7条/执行位置 | 存在 | 有 | 没有 | code-exclusion-phase2 |
| 上传条件/第7条/执行位置/图标 | 存在 | 有 | 没有 | code-exclusion-phase2 |
| 上传条件/第7条/删除 | 存在 | 有 | 没有 | code-exclusion-phase2 |
| 上传条件/第7条/删除/不可点 | 存在 | 有 | 没有 | code-exclusion-phase2 |
| 上传条件/第7条/删除/图标 | 存在 | 有 | 没有 | code-exclusion-phase2 |
| 上传条件/执行位置说明 | 位置 y | 463 | 459.09 | pending-blocks-edit |
| 上传条件/执行位置说明/加粗[行级模式下全部条件为“ERP 端与平台双重执行”：] | 位置 y | 476 | 472.09 | pending-blocks-edit |
| 上传条件/去别处设置 | 位置 y | 539.19 | 535.28 | pending-blocks-edit |
| 上传条件/去别处设置/链接[上传设置 · 价格与金额上传] | 位置 y | 539.19 | 535.28 | pending-blocks-edit |
| 上传条件/去别处设置/链接[已上传数据自查] | 位置 y | 553.19 | 549.28 | pending-blocks-edit |
| 规则模板 | 位置 y | 922.97 | 919.06 | pending-blocks-edit |
| 规则模板[全量上传]/套用 | color | rgb(96, 98, 102) | rgb(168, 171, 178) | pending-blocks-edit |
| 规则模板[全量上传]/套用 | borderTopColor | rgb(220, 223, 230) | rgb(228, 231, 237) | pending-blocks-edit |
| 规则模板[全量上传]/套用 | borderRightColor | rgb(220, 223, 230) | rgb(228, 231, 237) | pending-blocks-edit |
| 规则模板[全量上传]/套用 | borderBottomColor | rgb(220, 223, 230) | rgb(228, 231, 237) | pending-blocks-edit |
| 规则模板[全量上传]/套用 | borderLeftColor | rgb(220, 223, 230) | rgb(228, 231, 237) | pending-blocks-edit |
| 规则模板[全量上传]/套用 | cursor | pointer | not-allowed | pending-blocks-edit |
| 规则模板[全量上传]/套用/不可点 | 文字 | false | true | pending-blocks-edit |
| 规则模板[仅建材]/套用 | color | rgb(96, 98, 102) | rgb(168, 171, 178) | pending-blocks-edit |
| 规则模板[仅建材]/套用 | borderTopColor | rgb(220, 223, 230) | rgb(228, 231, 237) | pending-blocks-edit |
| 规则模板[仅建材]/套用 | borderRightColor | rgb(220, 223, 230) | rgb(228, 231, 237) | pending-blocks-edit |
| 规则模板[仅建材]/套用 | borderBottomColor | rgb(220, 223, 230) | rgb(228, 231, 237) | pending-blocks-edit |
| 规则模板[仅建材]/套用 | borderLeftColor | rgb(220, 223, 230) | rgb(228, 231, 237) | pending-blocks-edit |
| 规则模板[仅建材]/套用 | cursor | pointer | not-allowed | pending-blocks-edit |
| 规则模板[仅建材]/套用/不可点 | 文字 | false | true | pending-blocks-edit |
| 规则模板[仅指定品牌]/套用 | color | rgb(96, 98, 102) | rgb(168, 171, 178) | pending-blocks-edit |
| 规则模板[仅指定品牌]/套用 | borderTopColor | rgb(220, 223, 230) | rgb(228, 231, 237) | pending-blocks-edit |
| 规则模板[仅指定品牌]/套用 | borderRightColor | rgb(220, 223, 230) | rgb(228, 231, 237) | pending-blocks-edit |
| 规则模板[仅指定品牌]/套用 | borderBottomColor | rgb(220, 223, 230) | rgb(228, 231, 237) | pending-blocks-edit |
| 规则模板[仅指定品牌]/套用 | borderLeftColor | rgb(220, 223, 230) | rgb(228, 231, 237) | pending-blocks-edit |
| 规则模板[仅指定品牌]/套用 | cursor | pointer | not-allowed | pending-blocks-edit |
| 规则模板[仅指定品牌]/套用/不可点 | 文字 | false | true | pending-blocks-edit |
| 规则模板[仅指定仓库]/说明 | 文字 | 只上传指定仓库的数据。套用后默认为苏州望亭库，可再调整。 | 只上传指定仓库的数据。套用时填写仓库编码，可再调整。 | template-defaults |
| 规则模板[仅指定仓库]/套用 | color | rgb(96, 98, 102) | rgb(168, 171, 178) | pending-blocks-edit |
| 规则模板[仅指定仓库]/套用 | borderTopColor | rgb(220, 223, 230) | rgb(228, 231, 237) | pending-blocks-edit |
| 规则模板[仅指定仓库]/套用 | borderRightColor | rgb(220, 223, 230) | rgb(228, 231, 237) | pending-blocks-edit |
| 规则模板[仅指定仓库]/套用 | borderBottomColor | rgb(220, 223, 230) | rgb(228, 231, 237) | pending-blocks-edit |
| 规则模板[仅指定仓库]/套用 | borderLeftColor | rgb(220, 223, 230) | rgb(228, 231, 237) | pending-blocks-edit |
| 规则模板[仅指定仓库]/套用 | cursor | pointer | not-allowed | pending-blocks-edit |
| 规则模板[仅指定仓库]/套用/不可点 | 文字 | false | true | pending-blocks-edit |
| 版本历史 | 位置 y | 1157.25 | 1153.34 | pending-blocks-edit |
| 版本历史 | 高 | 368.09 | 338.58 | summary-generated |
| 版本历史/表格 | 高 | 304.09 | 274.58 | summary-generated |
| 版本历史/行数 | 文字 | 8 | 7 | code-exclusion-phase2 |
| 版本历史/第1行/第1格 | 文字 | v8 | v7 | version-per-type |
| 版本历史/第1行/第5格 | 文字 | 销售：新增排除“大类 为 热轧板卷” | 新增排除“大类 为 热轧板卷” | summary-generated |
| 版本历史/第2行/第1格 | 文字 | v7 | v6 | version-per-type |
| 版本历史/第2行/第5格 | 文字 | 销售：新增排除“单笔吨位 大于 500 吨” | 新增排除“单笔吨位 大于 500 吨” | summary-generated |
| 版本历史/第3行 | 高 | 49 | 29.52 | code-exclusion-phase2 |
| 版本历史/第3行/第1格 | 文字 | v6 | v5 | code-exclusion-phase2 |
| 版本历史/第3行/第1格 | 高 | 49 | 29.52 | code-exclusion-phase2 |
| 版本历史/第3行/第2格 | 高 | 49 | 29.52 | code-exclusion-phase2 |
| 版本历史/第3行/第3格 | 文字 | 2026-09-28 10:15 | 2026-06-22 09:30 | code-exclusion-phase2 |
| 版本历史/第3行/第3格 | 高 | 49 | 29.52 | code-exclusion-phase2 |
| 版本历史/第3行/第4格 | 文字 | 2026-10-01 00:00 | 2026-06-23 00:00 | code-exclusion-phase2 |
| 版本历史/第3行/第4格 | 高 | 49 | 29.52 | code-exclusion-phase2 |
| 版本历史/第3行/第5格 | 文字 | 销售：新增按 ERP 客户编码排除（3 个编码）；配合 SRC-WX 切换为日汇总模式 | 新增排除“品牌 为 北辰” | summary-generated |
| 版本历史/第3行/第5格 | 高 | 49 | 29.52 | code-exclusion-phase2 |
| 版本历史/第3行/第6格 | 高 | 49 | 29.52 | code-exclusion-phase2 |
| 版本历史/第3行/第7格 | 高 | 49 | 29.52 | code-exclusion-phase2 |
| 版本历史/第3行/操作 | color | rgb(64, 158, 255) | rgb(160, 207, 255) | pending-blocks-edit |
| 版本历史/第3行/操作 | cursor | pointer | not-allowed | pending-blocks-edit |
| 版本历史/第3行/操作/不可点 | 文字 | false | true | pending-blocks-edit |
| 版本历史/第4行 | 位置 y | 184.03 | 164.55 | code-exclusion-phase2 |
| 版本历史/第4行 | 高 | 29.52 | 49 | code-exclusion-phase2 |
| 版本历史/第4行/第1格 | 文字 | v5 | v4 | code-exclusion-phase2 |
| 版本历史/第4行/第1格 | 位置 y | 184.03 | 164.55 | code-exclusion-phase2 |
| 版本历史/第4行/第1格 | 高 | 29.52 | 49 | code-exclusion-phase2 |
| 版本历史/第4行/第2格 | 文字 | 刘雯 数据管理员 | 陈海峰 企业管理员 | code-exclusion-phase2 |
| 版本历史/第4行/第2格 | 位置 y | 184.03 | 164.55 | code-exclusion-phase2 |
| 版本历史/第4行/第2格 | 高 | 29.52 | 49 | code-exclusion-phase2 |
| 版本历史/第4行/第3格 | 文字 | 2026-06-22 09:30 | 2026-03-16 14:08 | code-exclusion-phase2 |
| 版本历史/第4行/第3格 | 位置 y | 184.03 | 164.55 | code-exclusion-phase2 |
| 版本历史/第4行/第3格 | 高 | 29.52 | 49 | code-exclusion-phase2 |
| 版本历史/第4行/第4格 | 文字 | 2026-06-23 00:00 | 2026-03-17 00:00 | code-exclusion-phase2 |
| 版本历史/第4行/第4格 | 位置 y | 184.03 | 164.55 | code-exclusion-phase2 |
| 版本历史/第4行/第4格 | 高 | 29.52 | 49 | code-exclusion-phase2 |
| 版本历史/第4行/第5格 | 文字 | 销售、库存：新增排除“品牌 为 北辰” | 新增只上传“仓库 属于 苏州望亭库、上海宝山库、无锡惠山库”；新增只上传“业务日期 不早于 2025-10-01” | summary-generated |
| 版本历史/第4行/第5格 | 位置 y | 184.03 | 164.55 | code-exclusion-phase2 |
| 版本历史/第4行/第5格 | 高 | 29.52 | 49 | code-exclusion-phase2 |
| 版本历史/第4行/第6格 | 位置 y | 184.03 | 164.55 | code-exclusion-phase2 |
| 版本历史/第4行/第6格 | 高 | 29.52 | 49 | code-exclusion-phase2 |
| 版本历史/第4行/第7格 | 位置 y | 184.03 | 164.55 | code-exclusion-phase2 |
| 版本历史/第4行/第7格 | 高 | 29.52 | 49 | code-exclusion-phase2 |
| 版本历史/第4行/操作 | color | rgb(64, 158, 255) | rgb(160, 207, 255) | pending-blocks-edit |
| 版本历史/第4行/操作 | cursor | pointer | not-allowed | pending-blocks-edit |
| 版本历史/第4行/操作/不可点 | 文字 | false | true | pending-blocks-edit |
| 版本历史/第5行/第1格 | 文字 | v4 | v3 | code-exclusion-phase2 |
| 版本历史/第5行/第3格 | 文字 | 2026-03-16 14:08 | 2025-12-02 11:20 | code-exclusion-phase2 |
| 版本历史/第5行/第4格 | 文字 | 2026-03-17 00:00 | 2025-12-03 00:00 | code-exclusion-phase2 |
| 版本历史/第5行/第5格 | 文字 | 销售、库存：限定仓库为苏州望亭库、上海宝山库、无锡惠山库（不含常州新北库）；销售：业务日期不早于 2025-10-01 | 新增只上传“大类 属于 配套辅材、建筑钢材、热轧板卷”；移除只上传“大类 属于 建筑钢材” | summary-generated |
| 版本历史/第5行/操作 | color | rgb(64, 158, 255) | rgb(160, 207, 255) | pending-blocks-edit |
| 版本历史/第5行/操作 | cursor | pointer | not-allowed | pending-blocks-edit |
| 版本历史/第5行/操作/不可点 | 文字 | false | true | pending-blocks-edit |
| 版本历史/第6行/第1格 | 文字 | v3 | v2 | code-exclusion-phase2 |
| 版本历史/第6行/第3格 | 文字 | 2025-12-02 11:20 | 2025-10-08 15:46 | code-exclusion-phase2 |
| 版本历史/第6行/第4格 | 文字 | 2025-12-03 00:00 | 2025-10-09 00:00 | code-exclusion-phase2 |
| 版本历史/第6行/第5格 | 文字 | 销售、库存：大类增加“热轧板卷”“配套辅材”（非钢材，按数量） | 新增只上传“大类 属于 建筑钢材” | summary-generated |
| 版本历史/第6行/操作 | color | rgb(64, 158, 255) | rgb(160, 207, 255) | pending-blocks-edit |
| 版本历史/第6行/操作 | cursor | pointer | not-allowed | pending-blocks-edit |
| 版本历史/第6行/操作/不可点 | 文字 | false | true | pending-blocks-edit |
| 版本历史/第7行/第1格 | 文字 | v2 | v1 | code-exclusion-phase2 |
| 版本历史/第7行/第3格 | 文字 | 2025-10-08 15:46 | 2025-09-25 16:02 | code-exclusion-phase2 |
| 版本历史/第7行/第4格 | 文字 | 2025-10-09 00:00 | 2025-09-25 16:02 | code-exclusion-phase2 |
| 版本历史/第7行/第5格 | 文字 | 套用模板“仅建材”：只上传大类为建筑钢材 | 首次设置：全量上传 | summary-generated |
| 版本历史/第7行/操作 | color | rgb(64, 158, 255) | rgb(160, 207, 255) | pending-blocks-edit |
| 版本历史/第7行/操作 | cursor | pointer | not-allowed | pending-blocks-edit |
| 版本历史/第7行/操作/不可点 | 文字 | false | true | pending-blocks-edit |
| 版本历史/第8行 | 存在 | 有 | 没有 | code-exclusion-phase2 |
| 版本历史/第8行/第1格 | 存在 | 有 | 没有 | code-exclusion-phase2 |
| 版本历史/第8行/第2格 | 存在 | 有 | 没有 | code-exclusion-phase2 |
| 版本历史/第8行/第3格 | 存在 | 有 | 没有 | code-exclusion-phase2 |
| 版本历史/第8行/第4格 | 存在 | 有 | 没有 | code-exclusion-phase2 |
| 版本历史/第8行/第5格 | 存在 | 有 | 没有 | code-exclusion-phase2 |
| 版本历史/第8行/第6格 | 存在 | 有 | 没有 | code-exclusion-phase2 |
| 版本历史/第8行/第7格 | 存在 | 有 | 没有 | code-exclusion-phase2 |
| 版本历史/第8行/版本号 | 存在 | 有 | 没有 | code-exclusion-phase2 |
| 版本历史/第8行/角色 | 存在 | 有 | 没有 | code-exclusion-phase2 |
| 版本历史/第8行/状态 | 存在 | 有 | 没有 | code-exclusion-phase2 |
| 版本历史/第8行/操作 | 存在 | 有 | 没有 | code-exclusion-phase2 |
| 版本历史/第8行/操作/不可点 | 存在 | 有 | 没有 | code-exclusion-phase2 |
| 上传条件/上方提示1 | 存在 | 没有 | 有 | pending-blocks-edit |
| 上传条件/上方提示1/颜色 | 存在 | 没有 | 有 | pending-blocks-edit |

</details>

<details><summary>弹窗：试算预览与保存 · 试算预览：已知差异解释掉的 6 条（点开看）</summary>

| 元素 | 哪一项 | 原型 | 工程 | 归到 |
| --- | --- | --- | --- | --- |
| 小字2/入口 | color | rgb(64, 158, 255) | rgb(122, 134, 153) | file-trial-no-api |
| 小字2/入口 | borderTopColor | rgb(64, 158, 255) | rgb(122, 134, 153) | file-trial-no-api |
| 小字2/入口 | borderLeftColor | rgb(64, 158, 255) | rgb(122, 134, 153) | file-trial-no-api |
| 小字2/入口 | cursor | pointer | not-allowed | file-trial-no-api |
| 小字2/入口/能点 | 文字 | true | false | file-trial-no-api |
| 提示2 | 文字 | 对报送达标的影响：此规则下有多少天没有可报送的数据估算 只有本企业可见 按新规则估算，近 30 日（2026-10-25… | 对报送达标的影响：此规则下有多少天没有可报送的数据估算 只有本企业可见 按新规则估算，近 30 日（2026-10-25… | no-data-std-no-api |

</details>

<details><summary>弹窗：试算预览与保存 · 生效时间：已知差异解释掉的 3 条（点开看）</summary>

| 元素 | 哪一项 | 原型 | 工程 | 归到 |
| --- | --- | --- | --- | --- |
| 表单[变更说明]/输入框1 | 文字 | 提示语：；取值：新增排除“大类 为 热轧板卷”；不可改：false | 提示语：选填。增减了哪些条件由平台自动记进变更摘要，这里写原因；取值：；不可改：false | note-not-prefilled |
| 提示1 | 文字 | 生效后 ERP 下次调用规则拉取接口即可获得新版本，平台入口同时按新版本过滤。规则变更只影响生效后上传的数据，已上传的历… | 生效后 ERP 下次调用规则拉取接口即可获得新版本，平台入口同时按新版本过滤。规则变更只影响生效后上传的数据，已上传的历… | no-notify |
| 表单[变更说明]/输入框1/字数 | 存在 | 没有 | 有 | note-not-prefilled |

</details>

<details><summary>弹窗：试算预览与保存 · 生成新版本：已知差异解释掉的 2 条（点开看）</summary>

| 元素 | 哪一项 | 原型 | 工程 | 归到 |
| --- | --- | --- | --- | --- |
| 结果/标题 | 文字 | 已生成新版本 v8 | 已生成新版本 v7 | version-per-type |
| 结果/说明 | 文字 | 新版本将于 2026-11-25 00:00 生效，在此之前仍按 v7 执行 | 新版本将于 2026-11-25 00:00 生效，在此之前仍按 v6 执行 | version-per-type |

</details>

## 清单二：没有解释的差异

没有。

## 像素比对

已知的差异抹平以后，把内容应该一模一样的区块和弹窗各截一张图按像素比。“明显不同”指某个颜色通道差了 32 以上；更轻微的色差是文字边缘的抗锯齿，如实列出，不算不同。

| 部分 | 区块 | 截图尺寸（原型 / 工程） | 有色差的像素 | 明显不同的像素 | 最大通道差 | 差异的范围 | 差异图 |
| --- | --- | --- | --- | --- | --- | --- | --- |
| 页面内容（销售数据规则，SRC-HQ） | 标题区 | 1184×72 / 1184×72 | 0 / 85248 | 0 | 0 | — | — |
| 页面内容（销售数据规则，SRC-HQ） | 来源系统、当前生效版本、页签 | 1184×146 / 1184×146 | 16 / 172864 | 0 | 2 | x 0–1183，y 140–143 | [差异图](pixel-diff/02-overview.png) |
| 页面内容（销售数据规则，SRC-HQ） | 上传条件 | 780×505 / 780×505 | 16 / 393900 | 0 | 1 | x 0–2，y 3–501 | [差异图](pixel-diff/03-rules.png) |
| 页面内容（销售数据规则，SRC-HQ） | 规则模式 | 390×208 / 390×208 | 23 / 81120 | 0 | 2 | x 0–389，y 3–205 | [差异图](pixel-diff/04-modes.png) |
| 页面内容（销售数据规则，SRC-HQ） | 双层执行 | 390×284 / 390×284 | 23 / 110760 | 0 | 2 | x 0–389，y 3–280 | [差异图](pixel-diff/05-layers.png) |
| 页面内容（销售数据规则，SRC-HQ） | 规则模板 | 1184×221 / 1184×221 | 31 / 261664 | 0 | 2 | x 0–1183，y 2–218 | [差异图](pixel-diff/06-templates.png) |
| 页面内容（销售数据规则，SRC-HQ） | 版本历史 | 1184×291 / 1184×291 | 15 / 344544 | 0 | 2 | x 0–1183，y 3–6 | [差异图](pixel-diff/07-history.png) |
| 库存数据规则页签 | 来源系统、当前生效版本、页签 | 1184×146 / 1184×146 | 59 / 172864 | 0 | 2 | x 0–1183，y 3–143 | [差异图](pixel-diff/08-stock-overview.png) |
| 库存数据规则页签 | 上传条件 | 780×505 / 780×505 | 8 / 393900 | 0 | 1 | x 0–2，y 498–501 | [差异图](pixel-diff/09-stock-rules.png) |
| 来源系统 SRC-WX（日汇总模式） | 来源系统、当前生效版本、页签 | 1184×146 / 1184×146 | 23 / 172864 | 0 | 2 | x 0–1183，y 3–143 | [差异图](pixel-diff/10-daily-overview.png) |
| 来源系统 SRC-WX（日汇总模式） | 上传条件 | 780×505 / 780×505 | 8 / 393900 | 0 | 1 | x 0–2，y 498–501 | [差异图](pixel-diff/11-daily-rules.png) |
| 有未保存的修改 | 标题区 | 1184×72 / 1184×72 | 0 / 85248 | 0 | 0 | — | — |
| 有未保存的修改 | 上传条件 | 780×581 / 780×581 | 8 / 453180 | 0 | 1 | x 0–2，y 575–578 | [差异图](pixel-diff/13-dirty-rules.png) |
| 有待生效的版本 | 标题区 | 1184×72 / 1184×72 | 0 / 85248 | 0 | 0 | — | — |
| 有待生效的版本 | 来源系统、当前生效版本、页签 | 1184×156 / 1184×156 | 0 / 184704 | 0 | 0 | — | — |
| 有待生效的版本 | 覆盖声明的提醒 | 1184×41 / 1184×41 | 0 / 48544 | 0 | 0 | — | — |
| 有待生效的版本 | 上传条件 | 780×527 / 780×527 | 32 / 411060 | 0 | 2 | x 573–779，y 3–125 | [差异图](pixel-diff/17-pending-rules.png) |
| 有待生效的版本 | 规则模板 | 1184×222 / 1184×222 | 62 / 262848 | 0 | 2 | x 0–976，y 141–218 | [差异图](pixel-diff/18-pending-templates.png) |
| 有待生效的版本 | 版本历史 | 1184×320 / 1184×320 | 24 / 378880 | 0 | 2 | x 0–1183，y 2–316 | [差异图](pixel-diff/19-pending-history.png) |
| 弹窗：添加条件 | 弹窗：添加条件 | 600×389 / 600×389 | 0 / 233400 | 0 | 0 | — | — |
| 弹窗：试算预览与保存 · 试算预览 | 弹窗：试算预览与保存 · 试算预览 | 780×911 / 780×911 | 0 / 710580 | 0 | 0 | — | — |
| 弹窗：试算预览与保存 · 生效时间 | 弹窗：试算预览与保存 · 生效时间 | 780×511 / 780×511 | 0 / 398580 | 0 | 0 | — | — |
| 弹窗：试算预览与保存 · 生成新版本 | 弹窗：试算预览与保存 · 生成新版本 | 780×426 / 780×426 | 0 / 332280 | 0 | 0 | — | — |

弹窗的高度不是整数，截图最下面一行会透出弹窗后面的页面。按像素比弹窗之前把后面的页面藏起来了，只比弹窗本身；页面在前面几部分比。

## 没有放进比对的不同

- 库存数据规则页签上的版本历史：原型还是那一张销售、库存共用的表（v7 到 v1），工程换成库存规则自己的四个版本（v4 到 v1）。两张表的行数、每一行的内容都不一样，没有逐格去比；库存页签只比了概览、上传条件和模板的标题（清单一的 version-per-type（OQ-332）；frontend/tests/views/upload-rules.test.ts“切到库存数据规则”）
- 撤销待生效的版本：原型点“撤销”直接把那一版删掉，回到上一版的条件；工程先弹确认框，撤销以后那一版的内容留在草稿里（有未保存的修改），可以接着改或者放弃修改（docs/prd/04 的 SM-09；docs/dev/tasks/M2.md T-M2-04 的记录（撤销后回到草稿）；e2e/tests/upload-rules.spec.ts）
- 回滚：原型点“回滚到此版本”确认以后直接生成一个次日生效的新版本；工程确认以后是按那一版的内容生成草稿，试算并保存以后才生成新版本（docs/prd/04 的 SM-09；docs/dev/tasks/M2.md T-M2-04 的记录；e2e/tests/upload-rules.spec.ts“回滚”）
- 添加条件窗口刚打开的样子：原型是空的；工程选到规则里已经有的那一格（默认的“只上传 · 大类”就是）时带出原来的取值，下面多一条蓝色的说明，按钮写“替换原条件”——后端规定同一种条件类型下同一个维度的同一种运算只能有一条，原型可以重复加。比的是两边都选“排除 · 大类 · 热轧板卷”以后的样子（backend/sdp-access 的 UploadRuleConditions.normalize；frontend/tests/views/upload-rules.test.ts“选到规则里已经有的那一格”）
- 添加条件窗口里维度的下拉点开以后：原型有“规格范围”（再选直径、厚度、宽度）和“按 ERP 内部编码排除”；工程是后端给的 18 个维度，直径、厚度、宽度各是一项（“直径范围（建材）”等），没有内部编码。品名、材质、仓库的取值原型是下拉里选，工程是自己填编码（OQ-337）；流向地原型是一个下拉，工程先选省再选市。收起来的样子比了（OQ-337；contracts 里 UploadRuleDimension；frontend/tests/views/upload-rules.test.ts“改条件”）
- 库存规则的试算：原型算得出数；工程照后端现在的样子写“现在算不了”和原因，不显示数（后端还没有接上已上传数据的来源，试算接口返回 available=false）。销售规则的试算在 mock 里是算得出来的样子，比的是这一种（docs/dev/tasks/M2.md T-M2-04 的记录；frontend/tests/views/upload-rules.test.ts“库存规则（后端现在真实的样子）”）
- 试算结果里“两者都没有的有 N 天”大于 0 时：原型接着写“按示例参数（应报送日为每日、及时率不低于 95%……）估算，这样的月份将评为未达标”；工程只写“可能影响报送达标……”，没有按示例参数估算的那一句（达标参数没有接口给）。比对的状态里这个数是 0，两边都没有这一段（清单一的 no-data-std-no-api；T-M2-22.oq.md）
- 样例文件试算的结果框：原型画了，工程没有做（见清单一的 file-trial-no-api）（T-M2-22.oq.md）
- 规则模板套用以后的样子、“仅指定仓库”打开的窗口：原型套用后直接是苏州望亭库，工程打开窗口让人填仓库编码（见清单一的 template-defaults）。确认框的文字在端到端用例里逐字核对过（OQ-337；e2e/tests/upload-rules.spec.ts“规则模板”）
- 只读的接口对接员看到的样子（没有添加、试算、删除、模板、回滚的入口，条件上面有一条说明）、加载中、出错、从来没有设过规则：原型没有画这几种，在视图测试和端到端用例里核对（docs/prd/01 第 3.4 节权限矩阵；frontend/tests/views/upload-rules.test.ts；e2e/tests/upload-rules.spec.ts）
- 工程的浏览器时间固定在 mock 的“今天”（2026-11-24 10:00，北京时间），和原型写死的日期是同一天：“次日 00:00 生效（2026-11-25 00:00，推荐）”、指定时间默认的 2026-11-26 00:00 才对得上。实际使用时这两个日期跟着当天走（frontend/src/mock/data.ts 的 TODAY；e2e/parity/content/admin-qualification-review.spec.ts 同样的做法）
- 只在开发模式出现的两个面板（右下角“开发会话”、左下角“开发设置”）截图和比对时隐藏了；操作以后顶上弹出来的提示（“条件已添加到规则草稿……”）在截图和比对之前拿掉了（frontend/README.md“会话从哪里来”）
