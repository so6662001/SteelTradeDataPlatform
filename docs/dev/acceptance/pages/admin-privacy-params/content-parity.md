# PG-O11 防反推参数：页面内容与原型的并排比对

这份清单由 `e2e/parity/content/admin-privacy-params.spec.ts` 生成，不要手改。重新生成（只生成这一个页面的）：

```bash
cd e2e && PARITY_OUT=../docs/dev/acceptance/pages pnpm exec playwright test --project=parity-content admin-privacy-params
```

- 原型：`docs/prototype/admin/privacy-params.html`；工程：`/admin/privacy-params`（开发服务器，接口走前端的 mock，mock 的示例数据是原型页面上的那些）
- 浏览器：chromium 157.0.8103.50，视口 1440×900；工程用超级管理员（能看到全部按钮）
- 位置和尺寸相差超过 0.02 像素算不同；位置是相对于所在区块（弹窗）左上角的
- 外壳（侧栏、页头、标题、页脚）不在这里比，见同目录上一级的 `shell-parity.md`

## 结论

| 比的部分 | 量到的元素（原型 / 工程） | 比了多少项 | 原样比不同的 | 已知差异解释掉的 | 没有解释的 |
| --- | --- | --- | --- | --- | --- |
| 页面内容：标题区、指标卡、“参数配置”页签 | 718 / 730 | 39007 | 105 | 105 | 0 |
| 页签：待复核变更 | 66 / 66 | 3490 | 4 | 4 | 0 |
| 页签：变更历史 | 161 / 98 | 5438 | 82 | 82 | 0 |
| 页签：反推测试用例集 | 498 / 479 | 25834 | 234 | 234 | 0 |
| 页签：屏蔽率监控 | 136 / 52 | 2710 | 150 | 150 | 0 |
| 弹窗：修改参数 | 50 / 50 | 1850 | 2 | 2 | 0 |
| 弹窗：两项一起改 | 56 / 56 | 2165 | 2 | 2 | 0 |
| 弹窗：参数变更公告预览 | 34 / 34 | 1477 | 15 | 15 | 0 |
| 合计 | | 81971 | 594 | 594 | 0 |

**没有解释的差异：0 条。** 原样比出来的每一条不同都归到了下面“清单一”的某一条已知差异名下；抹平以后按像素比，没有明显不同的像素。

## 逐区块截图对照

原样截的图，没有做任何抹平。左边原型，右边工程。

### 页面内容：标题区、指标卡、“参数配置”页签

怎么到这个状态：原型：打开页面。工程：以超级管理员打开页面。

**标题区**

| 原型 | 工程 |
| --- | --- |
| ![原型](screenshots/01-page-head.prototype.png) | ![工程](screenshots/01-page-head.project.png) |

**指标卡**

| 原型 | 工程 |
| --- | --- |
| ![原型](screenshots/02-stat-cards.prototype.png) | ![工程](screenshots/02-stat-cards.project.png) |

**参数配置**

| 原型 | 工程 |
| --- | --- |
| ![原型](screenshots/03-tab-params.prototype.png) | ![工程](screenshots/03-tab-params.project.png) |

### 页签：待复核变更

怎么到这个状态：两边都点“待复核变更”页签。

| 原型 | 工程 |
| --- | --- |
| ![原型](screenshots/04-tab-pending.prototype.png) | ![工程](screenshots/04-tab-pending.project.png) |

### 页签：变更历史

怎么到这个状态：两边都点“变更历史”页签。

| 原型 | 工程 |
| --- | --- |
| ![原型](screenshots/05-tab-history.prototype.png) | ![工程](screenshots/05-tab-history.project.png) |

### 页签：反推测试用例集

怎么到这个状态：两边都点“反推测试用例集”页签。

| 原型 | 工程 |
| --- | --- |
| ![原型](screenshots/06-tab-tests.prototype.png) | ![工程](screenshots/06-tab-tests.project.png) |

### 页签：屏蔽率监控

怎么到这个状态：两边都点“屏蔽率监控”页签。

| 原型 | 工程 |
| --- | --- |
| ![原型](screenshots/07-tab-mask.prototype.png) | ![工程](screenshots/07-tab-mask.project.png) |

### 弹窗：修改参数

怎么到这个状态：点“价格单元格最小有价企业数”一行的“修改”。

| 原型 | 工程 |
| --- | --- |
| ![原型](screenshots/08-dialog-edit.prototype.png) | ![工程](screenshots/08-dialog-edit.project.png) |

### 弹窗：两项一起改

怎么到这个状态：点“量指标参数”标题右边的“两项一起改：k 和最小回补批量”。

| 原型 | 工程 |
| --- | --- |
| ![原型](screenshots/09-dialog-both.prototype.png) | ![工程](screenshots/09-dialog-both.project.png) |

### 弹窗：参数变更公告预览

怎么到这个状态：点标题区的“参数变更公告预览”（看的是第一条待复核的变更）。

| 原型 | 工程 |
| --- | --- |
| ![原型](screenshots/10-dialog-notice.prototype.png) | ![工程](screenshots/10-dialog-notice.project.png) |

### 工程自己加的（原型没有画）

**变更历史：已复核、待生效的一行，状态下面有“生效前撤销”**

![工程](screenshots/11-history-pending-effective.project.png)

**生效前撤销：要填撤销原因**

![工程](screenshots/12-cancel-prompt.project.png)

## 清单一：已知的差异

每一条是有意的，写明了原因和依据。“解释了几条”是把这一条抹平以后消失的不同的条数。

| 编号 | 差异 | 原因 | 依据 | 解释了几条 |
| --- | --- | --- | --- | --- |
| demo-operator | 原型标题区多一个下拉按钮“原型状态 · 当前操作人：林若彤（运营主管）”，“待复核变更”页签右上角多一句“可在页面右上角切换为另一位复核人。” | 这是原型用来演示“换一个人复核”的开关，工程不做：当前操作人就是登录的人。原型的按钮区因此宽出一截，把标题下面的说明挤成三行，标题区高 21 像素，下面的指标卡和页签卡片跟着下移。 | AGENTS.md“原型里带‘原型’‘演示’‘模拟’字样的是演示用的，不实现”；.cursor/rules/30-frontend-vue.mdc | 9 |
| operator-who | “待复核变更”页签右上角的“当前操作人”：原型是“林若彤（运营主管）”，工程是比对时登录的“开发用户（超级管理员）” | 工程显示的是登录的人的姓名和角色；比对用开发模式的身份打开，姓名是“开发用户”。两边都是“姓名（角色）”，只是人不同。 | e2e/README.md“页面内容比对”：工程用开发模式的身份打开；frontend/src/views/admin/privacy-params/PendingTab.vue | 3 |
| stat-note | 工程在指标卡下面多一行小字，说明指标卡里哪些数现在没有接口 | 指标卡里“反推测试用例集”“全平台屏蔽率”两张的数现在没有接口，工程显示“—”，并在下面写明等哪个任务。多的这一行让页签卡片下移 28.4 像素（和上一条合起来是下移 7.6 像素）。 | AGENTS.md“接口还没有的写明等哪个任务，不编数”；docs/dev/tasks 里 T-M4-13（反推测试用例集）、T-M4-14（多粒度一致性回归） | 6 |
| stats-no-api | 指标卡“反推测试用例集”“全平台屏蔽率”：原型是示例数（245 / 245、上次执行 2026-11-24 10:05、12.4%、较上月 -0.9 个百分点、最高：不锈钢 41.2%），工程是“—” | 用例集的执行结果由 T-M4-13 做，屏蔽率的统计还没有接口，也还没有任务认领（记在待确认问题里）。卡片、标签、图标、单位照原型画，数等接口。 | contracts/openapi/sdp-biz-api.yaml（没有用例集执行结果和屏蔽率统计的接口）；T-M4-15 汇报“没解决的问题” | 4 |
| run-no-api | “执行全部用例”（标题区和“反推测试用例集”页签各一个）：原型能点，工程不可点（鼠标停上去说明等哪个任务） | 执行用例集的接口由 T-M4-13 做，现在没有。按钮照原型的位置和样子放着，置灰。原型点了以后的进度条是演示，不做。 | contracts/openapi/sdp-biz-api.yaml（没有执行用例集的接口）；docs/dev/tasks 里 T-M4-13 | 11 |
| initial-config-date | 参数表“最近修改”一格：没有改过的参数，原型写“初始配置（2025-07-01）”“初始配置（2026-06-01）”，工程只写“初始配置” | 括号里是原型写死的两个上线日期。接口给的参数里没有“初始配置的日期”（参数是迁移脚本放进去的，没有对应的变更单），工程不编这个日期。 | contracts/openapi/sdp-biz-api.yaml 的 ParamItem（只有最近一次变更的时间和人）；T-M4-15 汇报“自行决定的事项” | 17 |
| compound-history | 原型的变更历史里有三条“一次配好多项”的记录（CHG-20261117-01 新增三项量指标参数、CHG-20260520-01 价格类参数首次配置、CHG-20250620-01），工程没有；参数表里“回补生效周期”“最小回补批量”的“最近修改”，原型指向 CHG-20261117-01，工程是“初始配置” | 接口里一张变更单改一项参数（或者 k 和最小回补批量两项一起改），没有“一次新增多项参数”的变更单：这些参数是上线时迁移脚本放进去的初始配置。mock 照接口能表达的给了另外三条（CHG-20261013-01、CHG-20260922-01、CHG-20260918-02）。少三行，表格和卡片矮 327 像素。 | contracts/openapi/sdp-biz-api.yaml 的 ParamChange、submitParamChange、submitParamPairChange；frontend/src/mock/handlers/params.ts 开头的说明 | 72 |
| per-category-rows | 参数表“最细规格粒度”“品名以下查询的整周期”两行：原型当成能改的平台参数（“最细规格粒度”取值“规格段”、建议默认值“规格段”），工程这两行的“修改”不可点，“最细规格粒度”写“按大类配置，最细到规格段”、建议默认值“—”，“最近修改”都是“—” | 这两项在后端不是平台参数，是分品类披露粒度里按大类配置的（规格层级跟着标准化深度走，整周期每个大类一个），在全品类主数据工作台修改，那边有自己的复核。这两行的取值是下面“分品类披露粒度”那张表的汇总，按钮置灰并说明去哪里改。 | contracts/openapi/sdp-biz-api.yaml 的 listParams（23 项里没有这两项）、listDisclosureGranularity；需求文档 PV-61、PV-63；T-M4-15 汇报“自行决定的事项” | 14 |
| grain-mask-column | “分品类披露粒度”表最后一列“近 30 日量指标屏蔽率”：原型是示例数（6.8%……41.2%），工程是“—”；表下面工程多一行说明 | 屏蔽率的统计还没有接口（同“指标卡”那一条）。列照原型留着，数等接口；多的一行说明写的是这一列等接口、以及上面两行按大类配置的参数去哪里改。 | contracts/openapi/sdp-biz-api.yaml 的 DisclosureGranularity（没有屏蔽率）；T-M4-15 汇报“没解决的问题” | 17 |
| grain-nine-categories | “分品类披露粒度”表工程多一行“配套辅材”：原型这张表只有 8 个钢材大类，工程是接口给的全部 9 个大类 | 分品类披露粒度的接口给出全部大类，配套辅材（非钢材，按数量统计）也有自己的披露粒度。“全品类主数据工作台”的比对里登记过同一件事。多一行，表格和卡片高 49 像素。 | e2e/parity/content/admin-master-category.known.ts 里“配套辅材”那一条；frontend/src/mock/handlers/disclosure.ts | 26 |
| history-name | 变更历史 CHG-20261013-01 的参数名：原型的示例写“价格单元格最小有价企业数（k_价）”，工程写“价格单元格最小有价企业数” | 原型变更历史的参数名是示例数据里手写的，这一条带了代号；工程用的是参数表里的名称（和原型的参数表、待复核列表里的写法一样）。名称短了不折行，这一行矮 20 像素。 | docs/prototype/admin/privacy-params.html 的 history 示例数据和 params 的 name；frontend/src/views/admin/privacy-params/text.ts | 17 |
| tests-no-api | “反推测试用例集”页签里的执行数据：原型是示例（共 245 条、每类的用例数、上次执行时间、“通过 n / n”、四条执行记录、引擎版本 v1.8.2、参数版本 V1.3、闸口状态“未开放”），工程是“—”，执行记录写“还没有接口”，表下面多一行说明 | 用例集的执行由 T-M4-13、T-M4-14 做，现在没有接口；价格闸口的状态由价格数据管控那边的任务给。23 类用例的类别、典型用例、期望结果是需求文档里的清单，照原型列出来了（两边一样，原样比过）。 | contracts/openapi/sdp-biz-api.yaml（没有用例集的接口）；docs/dev/tasks 里 T-M4-13、T-M4-14；frontend/tests/views/privacy-params.units.test.ts 里 23 类用例和原型逐条对过 | 230 |
| mask-no-api | “屏蔽率监控”页签：原型画了两张图（按大类的屏蔽单元格比例、全平台屏蔽率趋势）和一张 6 行的表（屏蔽率最高的“地区 × 大类”组合），工程在图的位置写“屏蔽率的统计还没有接口”，表是空的；右下“说明”里原型多一句“上游价格功能闸口当前未开放……” | 屏蔽率的统计（按大类、按周、按“地区 × 大类”）还没有接口，也还没有任务认领（记在待确认问题里）。四个区块、标题、表头、说明照原型画出来了，图和行等接口。最后一句话要用价格闸口的状态，现在也没有接口，不写。表是空的，第二排矮 46 像素。 | contracts/openapi/sdp-biz-api.yaml（没有屏蔽率统计的接口）；T-M4-15 汇报“没解决的问题” | 149 |
| today | 弹窗里默认的生效时间和“系统将于某天发送公告”的日期：原型是 2026-12-01 和 2026-11-24，工程是按比对当天算的 | 原型把“今天”写死成 2026-11-24，默认生效时间取今天加 7 天。工程用真实的今天：默认生效时间是今天加提前公告天数再加 3 天（留出复核的时间；后端要求生效时间不早于“复核通过的时刻加提前公告天数”，选今天加 7 天一定会被拒），公告日期是生效时间减提前公告天数。两边“公告日期 = 生效时间 − 提前公告天数”是一样的。 | backend/README.md“参数中心”里生效时间的要求；frontend/src/views/admin/privacy-params/model.ts 的 newCommonForm、noticeDate；T-M4-15 汇报“自行决定的事项” | 2 |
| downstream-count | 弹窗里“全部 21,386 家下游企业”“全部已入驻下游企业（21,386 家）”：原型是示例数，工程是“—” | 已入驻下游企业的家数现在没有运营后台能用的统计接口，工程写“—”（鼠标停上去说明）。公告预览里这一格的字短了，四个格子的宽度跟着重新分。 | contracts/openapi/sdp-biz-api.yaml（参数中心的接口不带下游企业数）；T-M4-15 汇报“没解决的问题” | 17 |

<details><summary>页面内容：标题区、指标卡、“参数配置”页签：已知差异解释掉的 105 条（点开看）</summary>

| 元素 | 哪一项 | 原型 | 工程 | 归到 |
| --- | --- | --- | --- | --- |
| 标题区 | 高 | 92.39 | 71.59 | demo-operator |
| 标题区/说明 | 宽 | 508.55 | 860 | demo-operator |
| 标题区/说明 | 高 | 62.39 | 41.59 | demo-operator |
| 标题区/按钮区 | 位置 x | 524.55 | 876 | demo-operator |
| 标题区/按钮区 | 宽 | 659.45 | 308 | demo-operator |
| 标题区/按钮[原型状态 · 当前操作人：林若彤（运营主管）] | 存在 | 有 | 没有 | demo-operator |
| 标题区/按钮[原型状态 · 当前操作人：林若彤（运营主管）]/不可点 | 存在 | 有 | 没有 | demo-operator |
| 标题区/按钮[原型状态 · 当前操作人：林若彤（运营主管）]/图标 | 存在 | 有 | 没有 | demo-operator |
| 标题区/按钮[执行全部用例] | backgroundColor | rgb(64, 158, 255) | rgb(160, 207, 255) | run-no-api |
| 标题区/按钮[执行全部用例] | borderTopColor | rgb(64, 158, 255) | rgb(160, 207, 255) | run-no-api |
| 标题区/按钮[执行全部用例] | borderRightColor | rgb(64, 158, 255) | rgb(160, 207, 255) | run-no-api |
| 标题区/按钮[执行全部用例] | borderBottomColor | rgb(64, 158, 255) | rgb(160, 207, 255) | run-no-api |
| 标题区/按钮[执行全部用例] | borderLeftColor | rgb(64, 158, 255) | rgb(160, 207, 255) | run-no-api |
| 标题区/按钮[执行全部用例] | cursor | pointer | not-allowed | run-no-api |
| 标题区/按钮[执行全部用例]/不可点 | 文字 | false | true | run-no-api |
| 标题区/按钮[执行全部用例]/图标 | cursor | pointer | not-allowed | run-no-api |
| 指标卡 | 位置 y | 122.39 | 101.59 | demo-operator |
| 指标卡[反推测试用例集]/数值 | 文字 | 245 / 245通过 | — / —通过 | stats-no-api |
| 指标卡[反推测试用例集]/脚注 | 文字 | 上次执行 2026-11-24 10:05 | 上次执行 — | stats-no-api |
| 指标卡[全平台屏蔽率（近 30 日，量指标）]/数值 | 文字 | 12.4% | —% | stats-no-api |
| 指标卡[全平台屏蔽率（近 30 日，量指标）]/脚注 | 文字 | 较上月 -0.9 个百分点最高：不锈钢 41.2% | 较上月 —最高：— | stats-no-api |
| 指标卡下面多出来的行 | 文字 |  /  /  | 指标卡里显示“—”的数现在没有接口：反推测试用例集的通过数和上次执行时间等“反推测试用例集”（T-M4-13）；全平台屏… | stat-note |
| 页签卡片 | 位置 y | 243.28 | 250.88 | stat-note |
| 页签卡片 | 高 | 2102.28 | 2173.28 | grain-nine-categories |
| 页签内容/高度 | 文字 | 2017 | 2088 | grain-nine-categories |
| 量指标参数/行[最小数据池企业数]/第5格 | 文字 | 初始配置（2025-07-01） | 初始配置 | initial-config-date |
| 量指标参数/行[单元格最小贡献企业数]/第5格 | 文字 | 初始配置（2025-07-01） | 初始配置 | initial-config-date |
| 量指标参数/行[优势度 1]/第5格 | 文字 | 初始配置（2025-07-01） | 初始配置 | initial-config-date |
| 量指标参数/行[优势度 2]/第5格 | 文字 | 初始配置（2025-07-01） | 初始配置 | initial-config-date |
| 量指标参数/行[最细时间粒度]/第5格 | 文字 | 初始配置（2025-07-01） | 初始配置 | initial-config-date |
| 量指标参数/行[最细地区粒度]/第5格 | 文字 | 初始配置（2025-07-01） | 初始配置 | initial-config-date |
| 量指标参数/行[最细规格粒度]/第2格 | 文字 | 规格段 | 按大类配置，最细到规格段 | per-category-rows |
| 量指标参数/行[最细规格粒度]/第2格/小件1 | 宽 | 42 | 168 | per-category-rows |
| 量指标参数/行[最细规格粒度]/第3格 | 文字 | 规格段 | — | per-category-rows |
| 量指标参数/行[最细规格粒度]/第5格 | 文字 | 初始配置（2025-07-01） | — | per-category-rows |
| 量指标参数/行[最细规格粒度]/第6格/按钮[修改] | color | rgb(64, 158, 255) | rgb(160, 207, 255) | per-category-rows |
| 量指标参数/行[最细规格粒度]/第6格/按钮[修改] | cursor | pointer | not-allowed | per-category-rows |
| 量指标参数/行[最细规格粒度]/第6格/按钮[修改]/不可点 | 文字 | false | true | per-category-rows |
| 量指标参数/行[吨位取整]/第5格 | 文字 | 初始配置（2025-07-01） | 初始配置 | initial-config-date |
| 量指标参数/行[企业数展示区间]/第5格 | 文字 | 初始配置（2025-07-01） | 初始配置 | initial-config-date |
| 量指标参数/行[池变更频率]/第5格 | 文字 | 初始配置（2025-07-01） | 初始配置 | initial-config-date |
| 量指标参数/行[最小变更批量]/第5格 | 文字 | 初始配置（2025-07-01） | 初始配置 | initial-config-date |
| 量指标参数/行[品名以下查询的整周期]/第5格 | 文字 | 2026-11-17 15:46吴靖 提交 · 林若彤 复核 | — | per-category-rows |
| 量指标参数/行[品名以下查询的整周期]/第5格/字 | 高 | 40 | 20 | per-category-rows |
| 量指标参数/行[品名以下查询的整周期]/第5格/小件1 | 存在 | 有 | 没有 | per-category-rows |
| 量指标参数/行[品名以下查询的整周期]/第5格/小件2 | 存在 | 有 | 没有 | per-category-rows |
| 量指标参数/行[品名以下查询的整周期]/第6格/按钮[修改] | color | rgb(64, 158, 255) | rgb(160, 207, 255) | per-category-rows |
| 量指标参数/行[品名以下查询的整周期]/第6格/按钮[修改] | cursor | pointer | not-allowed | per-category-rows |
| 量指标参数/行[品名以下查询的整周期]/第6格/按钮[修改]/不可点 | 文字 | false | true | per-category-rows |
| 量指标参数/行[回补生效周期]/第5格 | 文字 | 2026-11-17 15:46吴靖 提交 · 林若彤 复核 | 初始配置 | compound-history |
| 量指标参数/行[回补生效周期]/第5格/字 | 高 | 40 | 20 | compound-history |
| 量指标参数/行[回补生效周期]/第5格/小件1 | 存在 | 有 | 没有 | compound-history |
| 量指标参数/行[回补生效周期]/第5格/小件2 | 存在 | 有 | 没有 | compound-history |
| 量指标参数/行[最小回补批量]/第5格 | 文字 | 2026-11-17 15:46吴靖 提交 · 林若彤 复核 | 初始配置 | compound-history |
| 量指标参数/行[最小回补批量]/第5格/字 | 高 | 40 | 20 | compound-history |
| 量指标参数/行[最小回补批量]/第5格/小件1 | 存在 | 有 | 没有 | compound-history |
| 量指标参数/行[最小回补批量]/第5格/小件2 | 存在 | 有 | 没有 | compound-history |
| 价格类参数/行[价格优势度 1]/第5格 | 文字 | 初始配置（2026-06-01） | 初始配置 | initial-config-date |
| 价格类参数/行[价格优势度 2]/第5格 | 文字 | 初始配置（2026-06-01） | 初始配置 | initial-config-date |
| 价格类参数/行[“其他品牌”最少品牌数]/第5格 | 文字 | 初始配置（2026-06-01） | 初始配置 | initial-config-date |
| 价格类参数/行[“其他品牌”单一品牌占比上限]/第5格 | 文字 | 初始配置（2026-06-01） | 初始配置 | initial-config-date |
| 价格类参数/行[价格最细时间粒度与延迟]/第5格 | 文字 | 初始配置（2026-06-01） | 初始配置 | initial-config-date |
| 价格类参数/行[均价取整]/第5格 | 文字 | 初始配置（2026-06-01） | 初始配置 | initial-config-date |
| 价格类参数/行[价格覆盖率区间]/第5格 | 文字 | 初始配置（2026-06-01） | 初始配置 | initial-config-date |
| 分品类披露粒度/表格 | 高 | 344.58 | 393.58 | grain-nine-categories |
| 分品类披露粒度/行数 | 文字 | 8 | 9 | grain-nine-categories |
| 分品类披露粒度/行[建筑钢材]/第8格 | 文字 | 6.8% | — | grain-mask-column |
| 分品类披露粒度/行[建筑钢材]/第8格/小件1 | 宽 | 29.64 | 13 | grain-mask-column |
| 分品类披露粒度/行[热轧板卷]/第8格 | 文字 | 9.4% | — | grain-mask-column |
| 分品类披露粒度/行[热轧板卷]/第8格/小件1 | 宽 | 29.64 | 13 | grain-mask-column |
| 分品类披露粒度/行[中厚板]/第8格 | 文字 | 14.2% | — | grain-mask-column |
| 分品类披露粒度/行[中厚板]/第8格/小件1 | 宽 | 36.88 | 13 | grain-mask-column |
| 分品类披露粒度/行[冷轧及涂镀]/第8格 | 文字 | 17.5% | — | grain-mask-column |
| 分品类披露粒度/行[冷轧及涂镀]/第8格/小件1 | 宽 | 36.88 | 13 | grain-mask-column |
| 分品类披露粒度/行[管材]/第8格 | 文字 | 21.3% | — | grain-mask-column |
| 分品类披露粒度/行[管材]/第8格/小件1 | 宽 | 36.88 | 13 | grain-mask-column |
| 分品类披露粒度/行[型钢]/第8格 | 文字 | 19.6% | — | grain-mask-column |
| 分品类披露粒度/行[型钢]/第8格/小件1 | 宽 | 36.88 | 13 | grain-mask-column |
| 分品类披露粒度/行[优特钢]/第8格 | 文字 | 33.8% | — | grain-mask-column |
| 分品类披露粒度/行[优特钢]/第8格/小件1 | 宽 | 36.88 | 13 | grain-mask-column |
| 分品类披露粒度/行[不锈钢]/第8格 | 文字 | 41.2% | — | grain-mask-column |
| 分品类披露粒度/行[不锈钢]/第8格/小件1 | 宽 | 36.88 | 13 | grain-mask-column |
| 分品类披露粒度/表下说明 | 位置 y | 2003.28 | 2052.28 | grain-nine-categories |
| 分品类披露粒度/表下说明/条数 | 文字 | 1 | 2 | grain-mask-column |
| 分品类披露粒度/行[配套辅材] | 存在 | 没有 | 有 | grain-nine-categories |
| 分品类披露粒度/行[配套辅材]/第1格 | 存在 | 没有 | 有 | grain-nine-categories |
| 分品类披露粒度/行[配套辅材]/第1格/字 | 存在 | 没有 | 有 | grain-nine-categories |
| 分品类披露粒度/行[配套辅材]/第2格 | 存在 | 没有 | 有 | grain-nine-categories |
| 分品类披露粒度/行[配套辅材]/第2格/字 | 存在 | 没有 | 有 | grain-nine-categories |
| 分品类披露粒度/行[配套辅材]/第2格/标签[L4 · 规格段] | 存在 | 没有 | 有 | grain-nine-categories |
| 分品类披露粒度/行[配套辅材]/第3格 | 存在 | 没有 | 有 | grain-nine-categories |
| 分品类披露粒度/行[配套辅材]/第3格/字 | 存在 | 没有 | 有 | grain-nine-categories |
| 分品类披露粒度/行[配套辅材]/第4格 | 存在 | 没有 | 有 | grain-nine-categories |
| 分品类披露粒度/行[配套辅材]/第4格/字 | 存在 | 没有 | 有 | grain-nine-categories |
| 分品类披露粒度/行[配套辅材]/第5格 | 存在 | 没有 | 有 | grain-nine-categories |
| 分品类披露粒度/行[配套辅材]/第5格/字 | 存在 | 没有 | 有 | grain-nine-categories |
| 分品类披露粒度/行[配套辅材]/第5格/小件1 | 存在 | 没有 | 有 | grain-nine-categories |
| 分品类披露粒度/行[配套辅材]/第6格 | 存在 | 没有 | 有 | grain-nine-categories |
| 分品类披露粒度/行[配套辅材]/第6格/字 | 存在 | 没有 | 有 | grain-nine-categories |
| 分品类披露粒度/行[配套辅材]/第6格/小件1 | 存在 | 没有 | 有 | grain-nine-categories |
| 分品类披露粒度/行[配套辅材]/第7格 | 存在 | 没有 | 有 | grain-nine-categories |
| 分品类披露粒度/行[配套辅材]/第7格/字 | 存在 | 没有 | 有 | grain-nine-categories |
| 分品类披露粒度/行[配套辅材]/第8格 | 存在 | 没有 | 有 | grain-nine-categories |
| 分品类披露粒度/行[配套辅材]/第8格/字 | 存在 | 没有 | 有 | grain-nine-categories |
| 分品类披露粒度/行[配套辅材]/第8格/小件1 | 存在 | 没有 | 有 | grain-nine-categories |

</details>

<details><summary>页签：待复核变更：已知差异解释掉的 4 条（点开看）</summary>

| 元素 | 哪一项 | 原型 | 工程 | 归到 |
| --- | --- | --- | --- | --- |
| 页签卡片 | 位置 y | 243.28 | 250.88 | stat-note |
| 待复核/当前操作人 | 文字 | 当前操作人：林若彤（运营主管）。可在页面右上角切换为另一位复核人。 | 当前操作人：开发用户（超级管理员）。 | operator-who |
| 待复核/当前操作人 | 位置 x | 750 | 930 | operator-who |
| 待复核/当前操作人 | 宽 | 396 | 216 | operator-who |

</details>

<details><summary>页签：变更历史：已知差异解释掉的 82 条（点开看）</summary>

| 元素 | 哪一项 | 原型 | 工程 | 归到 |
| --- | --- | --- | --- | --- |
| 页签卡片 | 位置 y | 243.28 | 250.88 | stat-note |
| 页签卡片 | 高 | 670 | 343 | history-name |
| 页签内容/高度 | 文字 | 585 | 258 | history-name |
| 变更历史/表格 | 高 | 563 | 236 | history-name |
| 变更历史/行数 | 文字 | 6 | 3 | compound-history |
| 变更历史/行[CHG-20261117-01] | 存在 | 有 | 没有 | compound-history |
| 变更历史/行[CHG-20261117-01]/第1格 | 存在 | 有 | 没有 | compound-history |
| 变更历史/行[CHG-20261117-01]/第1格/字 | 存在 | 有 | 没有 | compound-history |
| 变更历史/行[CHG-20261117-01]/第2格 | 存在 | 有 | 没有 | compound-history |
| 变更历史/行[CHG-20261117-01]/第2格/字 | 存在 | 有 | 没有 | compound-history |
| 变更历史/行[CHG-20261117-01]/第2格/小件1 | 存在 | 有 | 没有 | compound-history |
| 变更历史/行[CHG-20261117-01]/第3格 | 存在 | 有 | 没有 | compound-history |
| 变更历史/行[CHG-20261117-01]/第3格/字 | 存在 | 有 | 没有 | compound-history |
| 变更历史/行[CHG-20261117-01]/第4格 | 存在 | 有 | 没有 | compound-history |
| 变更历史/行[CHG-20261117-01]/第4格/字 | 存在 | 有 | 没有 | compound-history |
| 变更历史/行[CHG-20261117-01]/第4格/小件1 | 存在 | 有 | 没有 | compound-history |
| 变更历史/行[CHG-20261117-01]/第5格 | 存在 | 有 | 没有 | compound-history |
| 变更历史/行[CHG-20261117-01]/第5格/字 | 存在 | 有 | 没有 | compound-history |
| 变更历史/行[CHG-20261117-01]/第5格/小件1 | 存在 | 有 | 没有 | compound-history |
| 变更历史/行[CHG-20261117-01]/第6格 | 存在 | 有 | 没有 | compound-history |
| 变更历史/行[CHG-20261117-01]/第6格/字 | 存在 | 有 | 没有 | compound-history |
| 变更历史/行[CHG-20261117-01]/第7格 | 存在 | 有 | 没有 | compound-history |
| 变更历史/行[CHG-20261117-01]/第7格/字 | 存在 | 有 | 没有 | compound-history |
| 变更历史/行[CHG-20261117-01]/第8格 | 存在 | 有 | 没有 | compound-history |
| 变更历史/行[CHG-20261117-01]/第8格/字 | 存在 | 有 | 没有 | compound-history |
| 变更历史/行[CHG-20261117-01]/第8格/标签[已生效] | 存在 | 有 | 没有 | compound-history |
| 变更历史/行[CHG-20261013-01] | 高 | 69 | 49 | history-name |
| 变更历史/行[CHG-20261013-01]/第1格 | 高 | 69 | 49 | history-name |
| 变更历史/行[CHG-20261013-01]/第2格 | 文字 | 价格单元格最小有价企业数（k_价）6 家 → 8 家 | 价格单元格最小有价企业数6 家 → 8 家 | history-name |
| 变更历史/行[CHG-20261013-01]/第2格 | 高 | 69 | 49 | history-name |
| 变更历史/行[CHG-20261013-01]/第2格/字 | 高 | 60 | 40 | history-name |
| 变更历史/行[CHG-20261013-01]/第3格 | 高 | 69 | 49 | history-name |
| 变更历史/行[CHG-20261013-01]/第4格 | 高 | 69 | 49 | history-name |
| 变更历史/行[CHG-20261013-01]/第5格 | 高 | 69 | 49 | history-name |
| 变更历史/行[CHG-20261013-01]/第6格 | 高 | 69 | 49 | history-name |
| 变更历史/行[CHG-20261013-01]/第7格 | 高 | 69 | 49 | history-name |
| 变更历史/行[CHG-20261013-01]/第8格 | 高 | 69 | 49 | history-name |
| 变更历史/行[CHG-20260520-01] | 存在 | 有 | 没有 | compound-history |
| 变更历史/行[CHG-20260520-01]/第1格 | 存在 | 有 | 没有 | compound-history |
| 变更历史/行[CHG-20260520-01]/第1格/字 | 存在 | 有 | 没有 | compound-history |
| 变更历史/行[CHG-20260520-01]/第2格 | 存在 | 有 | 没有 | compound-history |
| 变更历史/行[CHG-20260520-01]/第2格/字 | 存在 | 有 | 没有 | compound-history |
| 变更历史/行[CHG-20260520-01]/第2格/小件1 | 存在 | 有 | 没有 | compound-history |
| 变更历史/行[CHG-20260520-01]/第3格 | 存在 | 有 | 没有 | compound-history |
| 变更历史/行[CHG-20260520-01]/第3格/字 | 存在 | 有 | 没有 | compound-history |
| 变更历史/行[CHG-20260520-01]/第4格 | 存在 | 有 | 没有 | compound-history |
| 变更历史/行[CHG-20260520-01]/第4格/字 | 存在 | 有 | 没有 | compound-history |
| 变更历史/行[CHG-20260520-01]/第4格/小件1 | 存在 | 有 | 没有 | compound-history |
| 变更历史/行[CHG-20260520-01]/第5格 | 存在 | 有 | 没有 | compound-history |
| 变更历史/行[CHG-20260520-01]/第5格/字 | 存在 | 有 | 没有 | compound-history |
| 变更历史/行[CHG-20260520-01]/第5格/小件1 | 存在 | 有 | 没有 | compound-history |
| 变更历史/行[CHG-20260520-01]/第6格 | 存在 | 有 | 没有 | compound-history |
| 变更历史/行[CHG-20260520-01]/第6格/字 | 存在 | 有 | 没有 | compound-history |
| 变更历史/行[CHG-20260520-01]/第7格 | 存在 | 有 | 没有 | compound-history |
| 变更历史/行[CHG-20260520-01]/第7格/字 | 存在 | 有 | 没有 | compound-history |
| 变更历史/行[CHG-20260520-01]/第8格 | 存在 | 有 | 没有 | compound-history |
| 变更历史/行[CHG-20260520-01]/第8格/字 | 存在 | 有 | 没有 | compound-history |
| 变更历史/行[CHG-20260520-01]/第8格/标签[已生效] | 存在 | 有 | 没有 | compound-history |
| 变更历史/行[CHG-20250620-01] | 存在 | 有 | 没有 | compound-history |
| 变更历史/行[CHG-20250620-01]/第1格 | 存在 | 有 | 没有 | compound-history |
| 变更历史/行[CHG-20250620-01]/第1格/字 | 存在 | 有 | 没有 | compound-history |
| 变更历史/行[CHG-20250620-01]/第2格 | 存在 | 有 | 没有 | compound-history |
| 变更历史/行[CHG-20250620-01]/第2格/字 | 存在 | 有 | 没有 | compound-history |
| 变更历史/行[CHG-20250620-01]/第2格/小件1 | 存在 | 有 | 没有 | compound-history |
| 变更历史/行[CHG-20250620-01]/第3格 | 存在 | 有 | 没有 | compound-history |
| 变更历史/行[CHG-20250620-01]/第3格/字 | 存在 | 有 | 没有 | compound-history |
| 变更历史/行[CHG-20250620-01]/第4格 | 存在 | 有 | 没有 | compound-history |
| 变更历史/行[CHG-20250620-01]/第4格/字 | 存在 | 有 | 没有 | compound-history |
| 变更历史/行[CHG-20250620-01]/第4格/小件1 | 存在 | 有 | 没有 | compound-history |
| 变更历史/行[CHG-20250620-01]/第5格 | 存在 | 有 | 没有 | compound-history |
| 变更历史/行[CHG-20250620-01]/第5格/字 | 存在 | 有 | 没有 | compound-history |
| 变更历史/行[CHG-20250620-01]/第5格/小件1 | 存在 | 有 | 没有 | compound-history |
| 变更历史/行[CHG-20250620-01]/第6格 | 存在 | 有 | 没有 | compound-history |
| 变更历史/行[CHG-20250620-01]/第6格/字 | 存在 | 有 | 没有 | compound-history |
| 变更历史/行[CHG-20250620-01]/第7格 | 存在 | 有 | 没有 | compound-history |
| 变更历史/行[CHG-20250620-01]/第7格/字 | 存在 | 有 | 没有 | compound-history |
| 变更历史/行[CHG-20250620-01]/第8格 | 存在 | 有 | 没有 | compound-history |
| 变更历史/行[CHG-20250620-01]/第8格/字 | 存在 | 有 | 没有 | compound-history |
| 变更历史/行[CHG-20250620-01]/第8格/标签[已生效] | 存在 | 有 | 没有 | compound-history |
| 变更历史/表下说明 | 位置 y | 571 | 244 | history-name |
| 变更历史/表下说明/图标 | 位置 y | 572 | 245 | history-name |
| 变更历史/表下说明/链接 | 位置 y | 571 | 244 | history-name |

</details>

<details><summary>页签：反推测试用例集：已知差异解释掉的 234 条（点开看）</summary>

| 元素 | 哪一项 | 原型 | 工程 | 归到 |
| --- | --- | --- | --- | --- |
| 页签卡片 | 位置 y | 243.28 | 250.88 | stat-note |
| 页签卡片 | 高 | 1475.09 | 1472.84 | tests-no-api |
| 页签内容/高度 | 文字 | 1390 | 1388 | tests-no-api |
| 用例集/执行条/按钮 | backgroundColor | rgb(64, 158, 255) | rgb(160, 207, 255) | tests-no-api |
| 用例集/执行条/按钮 | borderTopColor | rgb(64, 158, 255) | rgb(160, 207, 255) | tests-no-api |
| 用例集/执行条/按钮 | borderRightColor | rgb(64, 158, 255) | rgb(160, 207, 255) | tests-no-api |
| 用例集/执行条/按钮 | borderBottomColor | rgb(64, 158, 255) | rgb(160, 207, 255) | tests-no-api |
| 用例集/执行条/按钮 | borderLeftColor | rgb(64, 158, 255) | rgb(160, 207, 255) | tests-no-api |
| 用例集/执行条/按钮 | cursor | pointer | not-allowed | run-no-api |
| 用例集/执行条/按钮/不可点 | 文字 | false | true | run-no-api |
| 用例集/执行条/按钮/图标 | cursor | pointer | not-allowed | run-no-api |
| 用例集/执行条/说明 | 文字 | 共 23 类 245 条用例。全部通过方可上线；参数或聚合引擎变更后须回归（PV-43、PV-59）。 | 共 23 类 — 条用例。全部通过方可上线；参数或聚合引擎变更后须回归（PV-43、PV-59）。 | tests-no-api |
| 用例集/执行条/说明 | 宽 | 491.14 | 483.31 | tests-no-api |
| 用例集/执行条/上次执行 | 文字 | 上次执行 2026-11-24 10:05 · 引擎版本 v1.8.2 · 参数版本 V1.3 | 上次执行 — · 引擎版本 — · 参数版本 — | tests-no-api |
| 用例集/执行条/上次执行 | 位置 x | 808.72 | 922.73 | tests-no-api |
| 用例集/执行条/上次执行 | 宽 | 322.28 | 208.27 | tests-no-api |
| 用例集/行[小池]/第5格 | 文字 | 8 | — | tests-no-api |
| 用例集/行[小池]/第5格/小件1 | 宽 | 7.23 | 13 | tests-no-api |
| 用例集/行[小池]/第6格 | 文字 | 2026-11-24 10:05 | — | tests-no-api |
| 用例集/行[小池]/第6格/小件1 | 宽 | 101.69 | 13 | tests-no-api |
| 用例集/行[小池]/第7格 | 文字 | 通过 8 / 8 | — | tests-no-api |
| 用例集/行[小池]/第7格/标签[通过 8 / 8] | 存在 | 有 | 没有 | tests-no-api |
| 用例集/行[单维穷举]/第5格 | 文字 | 14 | — | tests-no-api |
| 用例集/行[单维穷举]/第5格/小件1 | 宽 | 14.47 | 13 | tests-no-api |
| 用例集/行[单维穷举]/第6格 | 文字 | 2026-11-24 10:05 | — | tests-no-api |
| 用例集/行[单维穷举]/第6格/小件1 | 宽 | 101.69 | 13 | tests-no-api |
| 用例集/行[单维穷举]/第7格 | 文字 | 通过 14 / 14 | — | tests-no-api |
| 用例集/行[单维穷举]/第7格/标签[通过 14 / 14] | 存在 | 有 | 没有 | tests-no-api |
| 用例集/行[优势度]/第5格 | 文字 | 12 | — | tests-no-api |
| 用例集/行[优势度]/第5格/小件1 | 宽 | 14.47 | 13 | tests-no-api |
| 用例集/行[优势度]/第6格 | 文字 | 2026-11-24 10:05 | — | tests-no-api |
| 用例集/行[优势度]/第6格/小件1 | 宽 | 101.69 | 13 | tests-no-api |
| 用例集/行[优势度]/第7格 | 文字 | 通过 12 / 12 | — | tests-no-api |
| 用例集/行[优势度]/第7格/标签[通过 12 / 12] | 存在 | 有 | 没有 | tests-no-api |
| 用例集/行[合计倒推]/第5格 | 文字 | 16 | — | tests-no-api |
| 用例集/行[合计倒推]/第5格/小件1 | 宽 | 14.47 | 13 | tests-no-api |
| 用例集/行[合计倒推]/第6格 | 文字 | 2026-11-24 10:05 | — | tests-no-api |
| 用例集/行[合计倒推]/第6格/小件1 | 宽 | 101.69 | 13 | tests-no-api |
| 用例集/行[合计倒推]/第7格 | 文字 | 通过 16 / 16 | — | tests-no-api |
| 用例集/行[合计倒推]/第7格/标签[通过 16 / 16] | 存在 | 有 | 没有 | tests-no-api |
| 用例集/行[多选差分]/第5格 | 文字 | 12 | — | tests-no-api |
| 用例集/行[多选差分]/第5格/小件1 | 宽 | 14.47 | 13 | tests-no-api |
| 用例集/行[多选差分]/第6格 | 文字 | 2026-11-24 10:05 | — | tests-no-api |
| 用例集/行[多选差分]/第6格/小件1 | 宽 | 101.69 | 13 | tests-no-api |
| 用例集/行[多选差分]/第7格 | 文字 | 通过 12 / 12 | — | tests-no-api |
| 用例集/行[多选差分]/第7格/标签[通过 12 / 12] | 存在 | 有 | 没有 | tests-no-api |
| 用例集/行[时间差分]/第5格 | 文字 | 10 | — | tests-no-api |
| 用例集/行[时间差分]/第5格/小件1 | 宽 | 14.47 | 13 | tests-no-api |
| 用例集/行[时间差分]/第6格 | 文字 | 2026-11-24 10:05 | — | tests-no-api |
| 用例集/行[时间差分]/第6格/小件1 | 宽 | 101.69 | 13 | tests-no-api |
| 用例集/行[时间差分]/第7格 | 文字 | 通过 10 / 10 | — | tests-no-api |
| 用例集/行[时间差分]/第7格/标签[通过 10 / 10] | 存在 | 有 | 没有 | tests-no-api |
| 用例集/行[池变更差分]/第5格 | 文字 | 12 | — | tests-no-api |
| 用例集/行[池变更差分]/第5格/小件1 | 宽 | 14.47 | 13 | tests-no-api |
| 用例集/行[池变更差分]/第6格 | 文字 | 2026-11-24 10:05 | — | tests-no-api |
| 用例集/行[池变更差分]/第6格/小件1 | 宽 | 101.69 | 13 | tests-no-api |
| 用例集/行[池变更差分]/第7格 | 文字 | 通过 12 / 12 | — | tests-no-api |
| 用例集/行[池变更差分]/第7格/标签[通过 12 / 12] | 存在 | 有 | 没有 | tests-no-api |
| 用例集/行[分组差分]/第5格 | 文字 | 6 | — | tests-no-api |
| 用例集/行[分组差分]/第5格/小件1 | 宽 | 7.23 | 13 | tests-no-api |
| 用例集/行[分组差分]/第6格 | 文字 | 2026-11-24 10:05 | — | tests-no-api |
| 用例集/行[分组差分]/第6格/小件1 | 宽 | 101.69 | 13 | tests-no-api |
| 用例集/行[分组差分]/第7格 | 文字 | 通过 6 / 6 | — | tests-no-api |
| 用例集/行[分组差分]/第7格/标签[通过 6 / 6] | 存在 | 有 | 没有 | tests-no-api |
| 用例集/行[出口一致]/第5格 | 文字 | 18 | — | tests-no-api |
| 用例集/行[出口一致]/第5格/小件1 | 宽 | 14.47 | 13 | tests-no-api |
| 用例集/行[出口一致]/第6格 | 文字 | 2026-11-24 10:05 | — | tests-no-api |
| 用例集/行[出口一致]/第6格/小件1 | 宽 | 101.69 | 13 | tests-no-api |
| 用例集/行[出口一致]/第7格 | 文字 | 通过 18 / 18 | — | tests-no-api |
| 用例集/行[出口一致]/第7格/标签[通过 18 / 18] | 存在 | 有 | 没有 | tests-no-api |
| 用例集/行[比率屏蔽]/第5格 | 文字 | 9 | — | tests-no-api |
| 用例集/行[比率屏蔽]/第5格/小件1 | 宽 | 7.23 | 13 | tests-no-api |
| 用例集/行[比率屏蔽]/第6格 | 文字 | 2026-11-24 10:05 | — | tests-no-api |
| 用例集/行[比率屏蔽]/第6格/小件1 | 宽 | 101.69 | 13 | tests-no-api |
| 用例集/行[比率屏蔽]/第7格 | 文字 | 通过 9 / 9 | — | tests-no-api |
| 用例集/行[比率屏蔽]/第7格/标签[通过 9 / 9] | 存在 | 有 | 没有 | tests-no-api |
| 用例集/行[价格小样本]/第5格 | 文字 | 10 | — | tests-no-api |
| 用例集/行[价格小样本]/第5格/小件1 | 宽 | 14.47 | 13 | tests-no-api |
| 用例集/行[价格小样本]/第6格 | 文字 | 2026-11-24 10:05 | — | tests-no-api |
| 用例集/行[价格小样本]/第6格/小件1 | 宽 | 101.69 | 13 | tests-no-api |
| 用例集/行[价格小样本]/第7格 | 文字 | 通过 10 / 10 | — | tests-no-api |
| 用例集/行[价格小样本]/第7格/标签[通过 10 / 10] | 存在 | 有 | 没有 | tests-no-api |
| 用例集/行[价格优势度]/第5格 | 文字 | 10 | — | tests-no-api |
| 用例集/行[价格优势度]/第5格/小件1 | 宽 | 14.47 | 13 | tests-no-api |
| 用例集/行[价格优势度]/第6格 | 文字 | 2026-11-24 10:05 | — | tests-no-api |
| 用例集/行[价格优势度]/第6格/小件1 | 宽 | 101.69 | 13 | tests-no-api |
| 用例集/行[价格优势度]/第7格 | 文字 | 通过 10 / 10 | — | tests-no-api |
| 用例集/行[价格优势度]/第7格/标签[通过 10 / 10] | 存在 | 有 | 没有 | tests-no-api |
| 用例集/行[有价销量反推]/第5格 | 文字 | 9 | — | tests-no-api |
| 用例集/行[有价销量反推]/第5格/小件1 | 宽 | 7.23 | 13 | tests-no-api |
| 用例集/行[有价销量反推]/第6格 | 文字 | 2026-11-24 10:05 | — | tests-no-api |
| 用例集/行[有价销量反推]/第6格/小件1 | 宽 | 101.69 | 13 | tests-no-api |
| 用例集/行[有价销量反推]/第7格 | 文字 | 通过 9 / 9 | — | tests-no-api |
| 用例集/行[有价销量反推]/第7格/标签[通过 9 / 9] | 存在 | 有 | 没有 | tests-no-api |
| 用例集/行[其他品牌单一]/第5格 | 文字 | 7 | — | tests-no-api |
| 用例集/行[其他品牌单一]/第5格/小件1 | 宽 | 7.23 | 13 | tests-no-api |
| 用例集/行[其他品牌单一]/第6格 | 文字 | 2026-11-24 10:05 | — | tests-no-api |
| 用例集/行[其他品牌单一]/第6格/小件1 | 宽 | 101.69 | 13 | tests-no-api |
| 用例集/行[其他品牌单一]/第7格 | 文字 | 通过 7 / 7 | — | tests-no-api |
| 用例集/行[其他品牌单一]/第7格/标签[通过 7 / 7] | 存在 | 有 | 没有 | tests-no-api |
| 用例集/行[价格开关差分]/第5格 | 文字 | 8 | — | tests-no-api |
| 用例集/行[价格开关差分]/第5格/小件1 | 宽 | 7.23 | 13 | tests-no-api |
| 用例集/行[价格开关差分]/第6格 | 文字 | 2026-11-24 10:05 | — | tests-no-api |
| 用例集/行[价格开关差分]/第6格/小件1 | 宽 | 101.69 | 13 | tests-no-api |
| 用例集/行[价格开关差分]/第7格 | 文字 | 通过 8 / 8 | — | tests-no-api |
| 用例集/行[价格开关差分]/第7格/标签[通过 8 / 8] | 存在 | 有 | 没有 | tests-no-api |
| 用例集/行[闸口]/第5格 | 文字 | 12 | — | tests-no-api |
| 用例集/行[闸口]/第5格/小件1 | 宽 | 14.47 | 13 | tests-no-api |
| 用例集/行[闸口]/第6格 | 文字 | 2026-11-24 10:05 | — | tests-no-api |
| 用例集/行[闸口]/第6格/小件1 | 宽 | 101.69 | 13 | tests-no-api |
| 用例集/行[闸口]/第7格 | 文字 | 通过 12 / 12 | — | tests-no-api |
| 用例集/行[闸口]/第7格/标签[通过 12 / 12] | 存在 | 有 | 没有 | tests-no-api |
| 用例集/行[粒度筛选]/第5格 | 文字 | 5 | — | tests-no-api |
| 用例集/行[粒度筛选]/第5格/小件1 | 宽 | 7.23 | 13 | tests-no-api |
| 用例集/行[粒度筛选]/第6格 | 文字 | 2026-11-24 10:05 | — | tests-no-api |
| 用例集/行[粒度筛选]/第6格/小件1 | 宽 | 101.69 | 13 | tests-no-api |
| 用例集/行[粒度筛选]/第7格 | 文字 | 通过 5 / 5 | — | tests-no-api |
| 用例集/行[粒度筛选]/第7格/标签[通过 5 / 5] | 存在 | 有 | 没有 | tests-no-api |
| 用例集/行[多粒度一致]/第5格 | 文字 | 14 | — | tests-no-api |
| 用例集/行[多粒度一致]/第5格/小件1 | 宽 | 14.47 | 13 | tests-no-api |
| 用例集/行[多粒度一致]/第6格 | 文字 | 2026-11-24 10:05 | — | tests-no-api |
| 用例集/行[多粒度一致]/第6格/小件1 | 宽 | 101.69 | 13 | tests-no-api |
| 用例集/行[多粒度一致]/第7格 | 文字 | 通过 14 / 14 | — | tests-no-api |
| 用例集/行[多粒度一致]/第7格/标签[通过 14 / 14] | 存在 | 有 | 没有 | tests-no-api |
| 用例集/行[粒度重复]/第5格 | 文字 | 8 | — | tests-no-api |
| 用例集/行[粒度重复]/第5格/小件1 | 宽 | 7.23 | 13 | tests-no-api |
| 用例集/行[粒度重复]/第6格 | 文字 | 2026-11-24 10:05 | — | tests-no-api |
| 用例集/行[粒度重复]/第6格/小件1 | 宽 | 101.69 | 13 | tests-no-api |
| 用例集/行[粒度重复]/第7格 | 文字 | 通过 8 / 8 | — | tests-no-api |
| 用例集/行[粒度重复]/第7格/标签[通过 8 / 8] | 存在 | 有 | 没有 | tests-no-api |
| 用例集/行[品类粒度]/第5格 | 文字 | 12 | — | tests-no-api |
| 用例集/行[品类粒度]/第5格/小件1 | 宽 | 14.47 | 13 | tests-no-api |
| 用例集/行[品类粒度]/第6格 | 文字 | 2026-11-24 10:05 | — | tests-no-api |
| 用例集/行[品类粒度]/第6格/小件1 | 宽 | 101.69 | 13 | tests-no-api |
| 用例集/行[品类粒度]/第7格 | 文字 | 通过 12 / 12 | — | tests-no-api |
| 用例集/行[品类粒度]/第7格/标签[通过 12 / 12] | 存在 | 有 | 没有 | tests-no-api |
| 用例集/行[跨地区层级]/第5格 | 文字 | 12 | — | tests-no-api |
| 用例集/行[跨地区层级]/第5格/小件1 | 宽 | 14.47 | 13 | tests-no-api |
| 用例集/行[跨地区层级]/第6格 | 文字 | 2026-11-24 10:05 | — | tests-no-api |
| 用例集/行[跨地区层级]/第6格/小件1 | 宽 | 101.69 | 13 | tests-no-api |
| 用例集/行[跨地区层级]/第7格 | 文字 | 通过 12 / 12 | — | tests-no-api |
| 用例集/行[跨地区层级]/第7格/标签[通过 12 / 12] | 存在 | 有 | 没有 | tests-no-api |
| 用例集/行[整周期]/第5格 | 文字 | 11 | — | tests-no-api |
| 用例集/行[整周期]/第5格/小件1 | 宽 | 13.5 | 13 | tests-no-api |
| 用例集/行[整周期]/第6格 | 文字 | 2026-11-24 10:05 | — | tests-no-api |
| 用例集/行[整周期]/第6格/小件1 | 宽 | 101.69 | 13 | tests-no-api |
| 用例集/行[整周期]/第7格 | 文字 | 通过 11 / 11 | — | tests-no-api |
| 用例集/行[整周期]/第7格/标签[通过 11 / 11] | 存在 | 有 | 没有 | tests-no-api |
| 用例集/行[归一回补]/第5格 | 文字 | 10 | — | tests-no-api |
| 用例集/行[归一回补]/第5格/小件1 | 宽 | 14.47 | 13 | tests-no-api |
| 用例集/行[归一回补]/第6格 | 文字 | 2026-11-24 10:05 | — | tests-no-api |
| 用例集/行[归一回补]/第6格/小件1 | 宽 | 101.69 | 13 | tests-no-api |
| 用例集/行[归一回补]/第7格 | 文字 | 通过 10 / 10 | — | tests-no-api |
| 用例集/行[归一回补]/第7格/标签[通过 10 / 10] | 存在 | 有 | 没有 | tests-no-api |
| 用例集/表下说明 | 文字 | （没有） | 用例数、上次执行时间、结果和执行记录现在没有接口，显示“—”：等“反推测试用例集”（T-M4-13）、“多粒度一致性回归… | tests-no-api |
| 用例集/下面两栏 | 位置 y | 1143.09 | 1165.09 | tests-no-api |
| 用例集/下面两栏 | 高 | 247 | 222.75 | tests-no-api |
| 执行记录/标题 | 位置 y | 1143.09 | 1165.09 | tests-no-api |
| 执行记录/标题/色条 | 位置 y | 1144.09 | 1166.09 | tests-no-api |
| 执行记录/表格 | 位置 y | 1169.09 | 1191.09 | tests-no-api |
| 执行记录/表格 | 高 | 221 | 65 | tests-no-api |
| 执行记录/表头[执行时间] | 位置 y | 1169.59 | 1191.59 | tests-no-api |
| 执行记录/表头[执行时间] | 宽 | 102.67 | 131.75 | tests-no-api |
| 执行记录/表头[触发原因] | 位置 x | 103.17 | 132.25 | tests-no-api |
| 执行记录/表头[触发原因] | 位置 y | 1169.59 | 1191.59 | tests-no-api |
| 执行记录/表头[触发原因] | 宽 | 226.73 | 131.75 | tests-no-api |
| 执行记录/表头[执行人] | 位置 x | 329.91 | 264 | tests-no-api |
| 执行记录/表头[执行人] | 位置 y | 1169.59 | 1191.59 | tests-no-api |
| 执行记录/表头[执行人] | 宽 | 105.7 | 108.28 | tests-no-api |
| 执行记录/表头[用例数] | 位置 x | 435.61 | 372.28 | tests-no-api |
| 执行记录/表头[用例数] | 位置 y | 1169.59 | 1191.59 | tests-no-api |
| 执行记录/表头[用例数] | 宽 | 60 | 108.28 | tests-no-api |
| 执行记录/表头[结果] | 位置 x | 495.61 | 480.56 | tests-no-api |
| 执行记录/表头[结果] | 位置 y | 1169.59 | 1191.59 | tests-no-api |
| 执行记录/表头[结果] | 宽 | 69.89 | 84.94 | tests-no-api |
| 执行记录/行数 | 文字 | 4 | 1 | tests-no-api |
| 执行记录/第1行/第1格 | 文字 | 2026-11-24 10:05 | 执行记录还没有接口，等“反推测试用例集”（T-M4-13）。 | tests-no-api |
| 执行记录/第1行/第1格 | 位置 y | 1201.59 | 1223.59 | tests-no-api |
| 执行记录/第1行/第1格 | 宽 | 102.67 | 565 | tests-no-api |
| 执行记录/第1行/第1格 | 高 | 47 | 32 | tests-no-api |
| 执行记录/第1行/第1格 | color | rgb(31, 45, 61) | rgb(122, 134, 153) | tests-no-api |
| 执行记录/第1行/第1格 | fontFamily | "DIN Alternate", "Helvetica Neue", Arial, "PingFang SC", "Mi… | "PingFang SC", "Microsoft YaHei", "Noto Sans CJK SC", "Sourc… | tests-no-api |
| 执行记录/第1行/第1格 | textAlign | left | center | tests-no-api |
| 执行记录/第1行/第2格 | 存在 | 有 | 没有 | tests-no-api |
| 执行记录/第1行/第3格 | 存在 | 有 | 没有 | tests-no-api |
| 执行记录/第1行/第4格 | 存在 | 有 | 没有 | tests-no-api |
| 执行记录/第1行/第5格 | 存在 | 有 | 没有 | tests-no-api |
| 执行记录/第2行/第1格 | 存在 | 有 | 没有 | tests-no-api |
| 执行记录/第2行/第2格 | 存在 | 有 | 没有 | tests-no-api |
| 执行记录/第2行/第3格 | 存在 | 有 | 没有 | tests-no-api |
| 执行记录/第2行/第4格 | 存在 | 有 | 没有 | tests-no-api |
| 执行记录/第2行/第5格 | 存在 | 有 | 没有 | tests-no-api |
| 执行记录/第3行/第1格 | 存在 | 有 | 没有 | tests-no-api |
| 执行记录/第3行/第2格 | 存在 | 有 | 没有 | tests-no-api |
| 执行记录/第3行/第3格 | 存在 | 有 | 没有 | tests-no-api |
| 执行记录/第3行/第4格 | 存在 | 有 | 没有 | tests-no-api |
| 执行记录/第3行/第5格 | 存在 | 有 | 没有 | tests-no-api |
| 执行记录/第4行/第1格 | 存在 | 有 | 没有 | tests-no-api |
| 执行记录/第4行/第2格 | 存在 | 有 | 没有 | tests-no-api |
| 执行记录/第4行/第3格 | 存在 | 有 | 没有 | tests-no-api |
| 执行记录/第4行/第4格 | 存在 | 有 | 没有 | tests-no-api |
| 执行记录/第4行/第5格 | 存在 | 有 | 没有 | tests-no-api |
| 验收规则/标题 | 位置 y | 1143.09 | 1165.09 | tests-no-api |
| 验收规则/标题/色条 | 位置 y | 1144.09 | 1166.09 | tests-no-api |
| 验收规则 | 文字 | 1. 用例集是上线验收项：全部通过方可上线，任一类失败则阻断发布。 2. 参数变更复核通过、聚合引擎版本变更、分品类披露… | 1. 用例集是上线验收项：全部通过方可上线，任一类失败则阻断发布。 2. 参数变更复核通过、聚合引擎版本变更、分品类披露… | tests-no-api |
| 验收规则 | 位置 y | 1169.09 | 1191.09 | tests-no-api |
| 验收规则/加粗[全部通过方可上线] | 位置 y | 1182.09 | 1204.09 | tests-no-api |
| 验收规则/加粗[未开放] | 存在 | 有 | 没有 | tests-no-api |
| 验收规则/链接[价格数据管控] | 位置 x | 686 | 660 | tests-no-api |
| 验收规则/链接[价格数据管控] | 位置 y | 1336.75 | 1358.75 | tests-no-api |
| 用例集/行[小池]/第7格/标签[—] | 存在 | 没有 | 有 | tests-no-api |
| 用例集/行[单维穷举]/第7格/标签[—] | 存在 | 没有 | 有 | tests-no-api |
| 用例集/行[优势度]/第7格/标签[—] | 存在 | 没有 | 有 | tests-no-api |
| 用例集/行[合计倒推]/第7格/标签[—] | 存在 | 没有 | 有 | tests-no-api |
| 用例集/行[多选差分]/第7格/标签[—] | 存在 | 没有 | 有 | tests-no-api |
| 用例集/行[时间差分]/第7格/标签[—] | 存在 | 没有 | 有 | tests-no-api |
| 用例集/行[池变更差分]/第7格/标签[—] | 存在 | 没有 | 有 | tests-no-api |
| 用例集/行[分组差分]/第7格/标签[—] | 存在 | 没有 | 有 | tests-no-api |
| 用例集/行[出口一致]/第7格/标签[—] | 存在 | 没有 | 有 | tests-no-api |
| 用例集/行[比率屏蔽]/第7格/标签[—] | 存在 | 没有 | 有 | tests-no-api |
| 用例集/行[价格小样本]/第7格/标签[—] | 存在 | 没有 | 有 | tests-no-api |
| 用例集/行[价格优势度]/第7格/标签[—] | 存在 | 没有 | 有 | tests-no-api |
| 用例集/行[有价销量反推]/第7格/标签[—] | 存在 | 没有 | 有 | tests-no-api |
| 用例集/行[其他品牌单一]/第7格/标签[—] | 存在 | 没有 | 有 | tests-no-api |
| 用例集/行[价格开关差分]/第7格/标签[—] | 存在 | 没有 | 有 | tests-no-api |
| 用例集/行[闸口]/第7格/标签[—] | 存在 | 没有 | 有 | tests-no-api |
| 用例集/行[粒度筛选]/第7格/标签[—] | 存在 | 没有 | 有 | tests-no-api |
| 用例集/行[多粒度一致]/第7格/标签[—] | 存在 | 没有 | 有 | tests-no-api |
| 用例集/行[粒度重复]/第7格/标签[—] | 存在 | 没有 | 有 | tests-no-api |
| 用例集/行[品类粒度]/第7格/标签[—] | 存在 | 没有 | 有 | tests-no-api |
| 用例集/行[跨地区层级]/第7格/标签[—] | 存在 | 没有 | 有 | tests-no-api |
| 用例集/行[整周期]/第7格/标签[—] | 存在 | 没有 | 有 | tests-no-api |
| 用例集/行[归一回补]/第7格/标签[—] | 存在 | 没有 | 有 | tests-no-api |
| 验收规则/加粗[—] | 存在 | 没有 | 有 | tests-no-api |

</details>

<details><summary>页签：屏蔽率监控：已知差异解释掉的 150 条（点开看）</summary>

| 元素 | 哪一项 | 原型 | 工程 | 归到 |
| --- | --- | --- | --- | --- |
| 页签卡片 | 位置 y | 243.28 | 250.88 | stat-note |
| 页签卡片 | 高 | 692 | 645.75 | mask-no-api |
| 页签内容/高度 | 文字 | 607 | 561 | mask-no-api |
| 屏蔽率/第2排 | 高 | 269 | 222.75 | mask-no-api |
| 屏蔽率/组合 | 高 | 269 | 222.75 | mask-no-api |
| 屏蔽率/说明 | 高 | 269 | 222.75 | mask-no-api |
| 屏蔽率/按大类/图 | color | rgb(31, 45, 61) | rgb(122, 134, 153) | mask-no-api |
| 屏蔽率/按大类/图 | fontSize | 14px | 13px | mask-no-api |
| 屏蔽率/按大类/图 | lineHeight | normal | 22.1px | mask-no-api |
| 屏蔽率/按大类/图 | textAlign | start | center | mask-no-api |
| 屏蔽率/按大类/图 | paddingRight | 0px | 24px | mask-no-api |
| 屏蔽率/按大类/图 | paddingLeft | 0px | 24px | mask-no-api |
| 屏蔽率/按大类/图 | borderTopWidth | 0px | 1px | mask-no-api |
| 屏蔽率/按大类/图 | borderRightWidth | 0px | 1px | mask-no-api |
| 屏蔽率/按大类/图 | borderBottomWidth | 0px | 1px | mask-no-api |
| 屏蔽率/按大类/图 | borderLeftWidth | 0px | 1px | mask-no-api |
| 屏蔽率/按大类/图 | borderTopStyle | none | dashed | mask-no-api |
| 屏蔽率/按大类/图 | borderRightStyle | none | dashed | mask-no-api |
| 屏蔽率/按大类/图 | borderBottomStyle | none | dashed | mask-no-api |
| 屏蔽率/按大类/图 | borderLeftStyle | none | dashed | mask-no-api |
| 屏蔽率/按大类/图 | borderTopColor | rgb(31, 45, 61) | rgb(230, 233, 239) | mask-no-api |
| 屏蔽率/按大类/图 | borderRightColor | rgb(31, 45, 61) | rgb(230, 233, 239) | mask-no-api |
| 屏蔽率/按大类/图 | borderBottomColor | rgb(31, 45, 61) | rgb(230, 233, 239) | mask-no-api |
| 屏蔽率/按大类/图 | borderLeftColor | rgb(31, 45, 61) | rgb(230, 233, 239) | mask-no-api |
| 屏蔽率/按大类/图 | borderTopLeftRadius | 0px | 6px | mask-no-api |
| 屏蔽率/按大类/图 | borderTopRightRadius | 0px | 6px | mask-no-api |
| 屏蔽率/按大类/图 | borderBottomRightRadius | 0px | 6px | mask-no-api |
| 屏蔽率/按大类/图 | borderBottomLeftRadius | 0px | 6px | mask-no-api |
| 屏蔽率/按大类/图 | display | block | flex | mask-no-api |
| 屏蔽率/按大类/图 | position | relative | static | mask-no-api |
| 屏蔽率/按大类/图 | alignItems | normal | center | mask-no-api |
| 屏蔽率/按大类/图 | justifyContent | normal | center | mask-no-api |
| 屏蔽率/按大类/图/画的是 | 文字 | 图 | 说明：屏蔽率的统计（按大类、按周的趋势、按“地区 × 大类”）还没有接口，也还没有任务认领；有了以后这里按原型画两张图和… | mask-no-api |
| 屏蔽率/趋势/图 | color | rgb(31, 45, 61) | rgb(122, 134, 153) | mask-no-api |
| 屏蔽率/趋势/图 | fontSize | 14px | 13px | mask-no-api |
| 屏蔽率/趋势/图 | lineHeight | normal | 22.1px | mask-no-api |
| 屏蔽率/趋势/图 | textAlign | start | center | mask-no-api |
| 屏蔽率/趋势/图 | paddingRight | 0px | 24px | mask-no-api |
| 屏蔽率/趋势/图 | paddingLeft | 0px | 24px | mask-no-api |
| 屏蔽率/趋势/图 | borderTopWidth | 0px | 1px | mask-no-api |
| 屏蔽率/趋势/图 | borderRightWidth | 0px | 1px | mask-no-api |
| 屏蔽率/趋势/图 | borderBottomWidth | 0px | 1px | mask-no-api |
| 屏蔽率/趋势/图 | borderLeftWidth | 0px | 1px | mask-no-api |
| 屏蔽率/趋势/图 | borderTopStyle | none | dashed | mask-no-api |
| 屏蔽率/趋势/图 | borderRightStyle | none | dashed | mask-no-api |
| 屏蔽率/趋势/图 | borderBottomStyle | none | dashed | mask-no-api |
| 屏蔽率/趋势/图 | borderLeftStyle | none | dashed | mask-no-api |
| 屏蔽率/趋势/图 | borderTopColor | rgb(31, 45, 61) | rgb(230, 233, 239) | mask-no-api |
| 屏蔽率/趋势/图 | borderRightColor | rgb(31, 45, 61) | rgb(230, 233, 239) | mask-no-api |
| 屏蔽率/趋势/图 | borderBottomColor | rgb(31, 45, 61) | rgb(230, 233, 239) | mask-no-api |
| 屏蔽率/趋势/图 | borderLeftColor | rgb(31, 45, 61) | rgb(230, 233, 239) | mask-no-api |
| 屏蔽率/趋势/图 | borderTopLeftRadius | 0px | 6px | mask-no-api |
| 屏蔽率/趋势/图 | borderTopRightRadius | 0px | 6px | mask-no-api |
| 屏蔽率/趋势/图 | borderBottomRightRadius | 0px | 6px | mask-no-api |
| 屏蔽率/趋势/图 | borderBottomLeftRadius | 0px | 6px | mask-no-api |
| 屏蔽率/趋势/图 | display | block | flex | mask-no-api |
| 屏蔽率/趋势/图 | position | relative | static | mask-no-api |
| 屏蔽率/趋势/图 | alignItems | normal | center | mask-no-api |
| 屏蔽率/趋势/图 | justifyContent | normal | center | mask-no-api |
| 屏蔽率/趋势/图/画的是 | 文字 | 图 | 说明：屏蔽率的统计（按大类、按周的趋势、按“地区 × 大类”）还没有接口，也还没有任务认领；有了以后这里按原型画两张图和… | mask-no-api |
| 屏蔽率/组合/表格 | 高 | 243 | 97.19 | mask-no-api |
| 屏蔽率/组合/行数 | 文字 | 6 | 0 | mask-no-api |
| 屏蔽率/组合/行[甘肃] | 存在 | 有 | 没有 | mask-no-api |
| 屏蔽率/组合/行[甘肃]/第1格 | 存在 | 有 | 没有 | mask-no-api |
| 屏蔽率/组合/行[甘肃]/第1格/字 | 存在 | 有 | 没有 | mask-no-api |
| 屏蔽率/组合/行[甘肃]/第2格 | 存在 | 有 | 没有 | mask-no-api |
| 屏蔽率/组合/行[甘肃]/第2格/字 | 存在 | 有 | 没有 | mask-no-api |
| 屏蔽率/组合/行[甘肃]/第3格 | 存在 | 有 | 没有 | mask-no-api |
| 屏蔽率/组合/行[甘肃]/第3格/字 | 存在 | 有 | 没有 | mask-no-api |
| 屏蔽率/组合/行[甘肃]/第4格 | 存在 | 有 | 没有 | mask-no-api |
| 屏蔽率/组合/行[甘肃]/第4格/字 | 存在 | 有 | 没有 | mask-no-api |
| 屏蔽率/组合/行[甘肃]/第4格/小件1 | 存在 | 有 | 没有 | mask-no-api |
| 屏蔽率/组合/行[甘肃]/第5格 | 存在 | 有 | 没有 | mask-no-api |
| 屏蔽率/组合/行[甘肃]/第5格/字 | 存在 | 有 | 没有 | mask-no-api |
| 屏蔽率/组合/行[甘肃]/第6格 | 存在 | 有 | 没有 | mask-no-api |
| 屏蔽率/组合/行[甘肃]/第6格/字 | 存在 | 有 | 没有 | mask-no-api |
| 屏蔽率/组合/行[重庆] | 存在 | 有 | 没有 | mask-no-api |
| 屏蔽率/组合/行[重庆]/第1格 | 存在 | 有 | 没有 | mask-no-api |
| 屏蔽率/组合/行[重庆]/第1格/字 | 存在 | 有 | 没有 | mask-no-api |
| 屏蔽率/组合/行[重庆]/第2格 | 存在 | 有 | 没有 | mask-no-api |
| 屏蔽率/组合/行[重庆]/第2格/字 | 存在 | 有 | 没有 | mask-no-api |
| 屏蔽率/组合/行[重庆]/第3格 | 存在 | 有 | 没有 | mask-no-api |
| 屏蔽率/组合/行[重庆]/第3格/字 | 存在 | 有 | 没有 | mask-no-api |
| 屏蔽率/组合/行[重庆]/第4格 | 存在 | 有 | 没有 | mask-no-api |
| 屏蔽率/组合/行[重庆]/第4格/字 | 存在 | 有 | 没有 | mask-no-api |
| 屏蔽率/组合/行[重庆]/第4格/小件1 | 存在 | 有 | 没有 | mask-no-api |
| 屏蔽率/组合/行[重庆]/第5格 | 存在 | 有 | 没有 | mask-no-api |
| 屏蔽率/组合/行[重庆]/第5格/字 | 存在 | 有 | 没有 | mask-no-api |
| 屏蔽率/组合/行[重庆]/第6格 | 存在 | 有 | 没有 | mask-no-api |
| 屏蔽率/组合/行[重庆]/第6格/字 | 存在 | 有 | 没有 | mask-no-api |
| 屏蔽率/组合/行[江西] | 存在 | 有 | 没有 | mask-no-api |
| 屏蔽率/组合/行[江西]/第1格 | 存在 | 有 | 没有 | mask-no-api |
| 屏蔽率/组合/行[江西]/第1格/字 | 存在 | 有 | 没有 | mask-no-api |
| 屏蔽率/组合/行[江西]/第2格 | 存在 | 有 | 没有 | mask-no-api |
| 屏蔽率/组合/行[江西]/第2格/字 | 存在 | 有 | 没有 | mask-no-api |
| 屏蔽率/组合/行[江西]/第3格 | 存在 | 有 | 没有 | mask-no-api |
| 屏蔽率/组合/行[江西]/第3格/字 | 存在 | 有 | 没有 | mask-no-api |
| 屏蔽率/组合/行[江西]/第4格 | 存在 | 有 | 没有 | mask-no-api |
| 屏蔽率/组合/行[江西]/第4格/字 | 存在 | 有 | 没有 | mask-no-api |
| 屏蔽率/组合/行[江西]/第4格/小件1 | 存在 | 有 | 没有 | mask-no-api |
| 屏蔽率/组合/行[江西]/第5格 | 存在 | 有 | 没有 | mask-no-api |
| 屏蔽率/组合/行[江西]/第5格/字 | 存在 | 有 | 没有 | mask-no-api |
| 屏蔽率/组合/行[江西]/第6格 | 存在 | 有 | 没有 | mask-no-api |
| 屏蔽率/组合/行[江西]/第6格/字 | 存在 | 有 | 没有 | mask-no-api |
| 屏蔽率/组合/行[辽宁] | 存在 | 有 | 没有 | mask-no-api |
| 屏蔽率/组合/行[辽宁]/第1格 | 存在 | 有 | 没有 | mask-no-api |
| 屏蔽率/组合/行[辽宁]/第1格/字 | 存在 | 有 | 没有 | mask-no-api |
| 屏蔽率/组合/行[辽宁]/第2格 | 存在 | 有 | 没有 | mask-no-api |
| 屏蔽率/组合/行[辽宁]/第2格/字 | 存在 | 有 | 没有 | mask-no-api |
| 屏蔽率/组合/行[辽宁]/第3格 | 存在 | 有 | 没有 | mask-no-api |
| 屏蔽率/组合/行[辽宁]/第3格/字 | 存在 | 有 | 没有 | mask-no-api |
| 屏蔽率/组合/行[辽宁]/第4格 | 存在 | 有 | 没有 | mask-no-api |
| 屏蔽率/组合/行[辽宁]/第4格/字 | 存在 | 有 | 没有 | mask-no-api |
| 屏蔽率/组合/行[辽宁]/第4格/小件1 | 存在 | 有 | 没有 | mask-no-api |
| 屏蔽率/组合/行[辽宁]/第5格 | 存在 | 有 | 没有 | mask-no-api |
| 屏蔽率/组合/行[辽宁]/第5格/字 | 存在 | 有 | 没有 | mask-no-api |
| 屏蔽率/组合/行[辽宁]/第6格 | 存在 | 有 | 没有 | mask-no-api |
| 屏蔽率/组合/行[辽宁]/第6格/字 | 存在 | 有 | 没有 | mask-no-api |
| 屏蔽率/组合/行[陕西] | 存在 | 有 | 没有 | mask-no-api |
| 屏蔽率/组合/行[陕西]/第1格 | 存在 | 有 | 没有 | mask-no-api |
| 屏蔽率/组合/行[陕西]/第1格/字 | 存在 | 有 | 没有 | mask-no-api |
| 屏蔽率/组合/行[陕西]/第2格 | 存在 | 有 | 没有 | mask-no-api |
| 屏蔽率/组合/行[陕西]/第2格/字 | 存在 | 有 | 没有 | mask-no-api |
| 屏蔽率/组合/行[陕西]/第3格 | 存在 | 有 | 没有 | mask-no-api |
| 屏蔽率/组合/行[陕西]/第3格/字 | 存在 | 有 | 没有 | mask-no-api |
| 屏蔽率/组合/行[陕西]/第4格 | 存在 | 有 | 没有 | mask-no-api |
| 屏蔽率/组合/行[陕西]/第4格/字 | 存在 | 有 | 没有 | mask-no-api |
| 屏蔽率/组合/行[陕西]/第4格/小件1 | 存在 | 有 | 没有 | mask-no-api |
| 屏蔽率/组合/行[陕西]/第5格 | 存在 | 有 | 没有 | mask-no-api |
| 屏蔽率/组合/行[陕西]/第5格/字 | 存在 | 有 | 没有 | mask-no-api |
| 屏蔽率/组合/行[陕西]/第6格 | 存在 | 有 | 没有 | mask-no-api |
| 屏蔽率/组合/行[陕西]/第6格/字 | 存在 | 有 | 没有 | mask-no-api |
| 屏蔽率/组合/行[湖南] | 存在 | 有 | 没有 | mask-no-api |
| 屏蔽率/组合/行[湖南]/第1格 | 存在 | 有 | 没有 | mask-no-api |
| 屏蔽率/组合/行[湖南]/第1格/字 | 存在 | 有 | 没有 | mask-no-api |
| 屏蔽率/组合/行[湖南]/第2格 | 存在 | 有 | 没有 | mask-no-api |
| 屏蔽率/组合/行[湖南]/第2格/字 | 存在 | 有 | 没有 | mask-no-api |
| 屏蔽率/组合/行[湖南]/第3格 | 存在 | 有 | 没有 | mask-no-api |
| 屏蔽率/组合/行[湖南]/第3格/字 | 存在 | 有 | 没有 | mask-no-api |
| 屏蔽率/组合/行[湖南]/第4格 | 存在 | 有 | 没有 | mask-no-api |
| 屏蔽率/组合/行[湖南]/第4格/字 | 存在 | 有 | 没有 | mask-no-api |
| 屏蔽率/组合/行[湖南]/第4格/小件1 | 存在 | 有 | 没有 | mask-no-api |
| 屏蔽率/组合/行[湖南]/第5格 | 存在 | 有 | 没有 | mask-no-api |
| 屏蔽率/组合/行[湖南]/第5格/字 | 存在 | 有 | 没有 | mask-no-api |
| 屏蔽率/组合/行[湖南]/第6格 | 存在 | 有 | 没有 | mask-no-api |
| 屏蔽率/组合/行[湖南]/第6格/字 | 存在 | 有 | 没有 | mask-no-api |
| 屏蔽率/说明/内容 | 文字 | 屏蔽率 = 被屏蔽单元格数 ÷ 查询命中单元格数，只统计单元格个数，不含任何企业的销量、库存、价格数值。 屏蔽率偏高说明… | 屏蔽率 = 被屏蔽单元格数 ÷ 查询命中单元格数，只统计单元格个数，不含任何企业的销量、库存、价格数值。 屏蔽率偏高说明… | mask-no-api |
| 屏蔽率/说明/内容 | 高 | 218.84 | 196.75 | mask-no-api |
| 屏蔽率/说明/内容/加粗[未开放] | 存在 | 有 | 没有 | mask-no-api |
| 屏蔽率/组合/空表 | 存在 | 没有 | 有 | mask-no-api |

</details>

<details><summary>弹窗：修改参数：已知差异解释掉的 2 条（点开看）</summary>

| 元素 | 哪一项 | 原型 | 工程 | 归到 |
| --- | --- | --- | --- | --- |
| 提示1[blue] | 文字 | 提交后进入“待复核变更”列表，须由另一位平台人员复核通过后才会生效；系统将于 2026-11-24 向全部 21,386… | 提交后进入“待复核变更”列表，须由另一位平台人员复核通过后才会生效；系统将于 2026-12-04 向全部 — 家下游企… | downstream-count |
| 表单[生效时间]/日期1 | 文字 | 提示语：；取值：2026-12-01；不可改：false | 提示语：；取值：2026-12-11；不可改：false | today |

</details>

<details><summary>弹窗：两项一起改：已知差异解释掉的 2 条（点开看）</summary>

| 元素 | 哪一项 | 原型 | 工程 | 归到 |
| --- | --- | --- | --- | --- |
| 提示2[blue] | 文字 | 提交后进入“待复核变更”列表，是一张变更单，须由另一位平台人员复核通过后才会生效；系统将于 2026-11-24 向全部… | 提交后进入“待复核变更”列表，是一张变更单，须由另一位平台人员复核通过后才会生效；系统将于 2026-12-04 向全部… | downstream-count |
| 表单[生效时间]/日期1 | 文字 | 提示语：；取值：2026-12-01；不可改：false | 提示语：；取值：2026-12-11；不可改：false | today |

</details>

<details><summary>弹窗：参数变更公告预览：已知差异解释掉的 15 条（点开看）</summary>

| 元素 | 哪一项 | 原型 | 工程 | 归到 |
| --- | --- | --- | --- | --- |
| 属性[发送对象]/名称 | 宽 | 67 | 69.67 | downstream-count |
| 属性[发送对象]/取值 | 文字 | 全部已入驻下游企业（21,386 家）的企业管理员 | 全部已入驻下游企业（— 家）的企业管理员 | downstream-count |
| 属性[发送对象]/取值 | 位置 x | 83.5 | 86.17 | downstream-count |
| 属性[发送对象]/取值 | 宽 | 287.33 | 272.19 | downstream-count |
| 属性[发送渠道]/名称 | 位置 x | 370.83 | 358.36 | downstream-count |
| 属性[发送渠道]/名称 | 宽 | 67 | 69.67 | downstream-count |
| 属性[发送渠道]/取值 | 位置 x | 437.83 | 428.03 | downstream-count |
| 属性[发送渠道]/取值 | 宽 | 245.67 | 255.47 | downstream-count |
| 属性[发送时间]/名称 | 宽 | 67 | 69.67 | downstream-count |
| 属性[发送时间]/取值 | 位置 x | 83.5 | 86.17 | downstream-count |
| 属性[发送时间]/取值 | 宽 | 287.33 | 272.19 | downstream-count |
| 属性[发送条件]/名称 | 位置 x | 370.83 | 358.36 | downstream-count |
| 属性[发送条件]/名称 | 宽 | 67 | 69.67 | downstream-count |
| 属性[发送条件]/取值 | 位置 x | 437.83 | 428.03 | downstream-count |
| 属性[发送条件]/取值 | 宽 | 245.67 | 255.47 | downstream-count |

</details>

## 清单二：没有解释的差异

没有。

## 像素比对

已知的差异抹平以后，把内容应该一模一样的区块和弹窗各截一张图按像素比。“明显不同”指某个颜色通道差了 32 以上；更轻微的色差是文字边缘的抗锯齿，如实列出，不算不同。

| 部分 | 区块 | 截图尺寸（原型 / 工程） | 有色差的像素 | 明显不同的像素 | 最大通道差 | 差异的范围 | 差异图 |
| --- | --- | --- | --- | --- | --- | --- | --- |
| 页面内容：标题区、指标卡、“参数配置”页签 | 标题区 | 1184×72 / 1184×72 | 0 / 85248 | 0 | 0 | — | — |
| 页面内容：标题区、指标卡、“参数配置”页签 | 指标卡 | 1184×108 / 1184×108 | 0 / 127872 | 0 | 0 | — | — |
| 页面内容：标题区、指标卡、“参数配置”页签 | 参数配置 | 1184×2103 / 1184×2103 | 0 / 2489952 | 0 | 0 | — | — |
| 页签：待复核变更 | 页签：待复核变更 | 1184×290 / 1184×290 | 0 / 343360 | 0 | 0 | — | — |
| 页签：变更历史 | 页签：变更历史 | 1184×344 / 1184×344 | 0 / 407296 | 0 | 0 | — | — |
| 页签：反推测试用例集 | 页签：反推测试用例集 | 1184×1452 / 1184×1452 | 0 / 1719168 | 0 | 0 | — | — |
| 页签：屏蔽率监控 | 页签：屏蔽率监控 | 1184×647 / 1184×647 | 0 / 766048 | 0 | 0 | — | — |
| 弹窗：修改参数 | 弹窗：修改参数 | 640×492 / 640×492 | 0 / 314880 | 0 | 0 | — | — |
| 弹窗：两项一起改 | 弹窗：两项一起改 | 660×682 / 660×682 | 0 / 450120 | 0 | 0 | — | — |
| 弹窗：参数变更公告预览 | 弹窗：参数变更公告预览 | 700×638 / 700×638 | 0 / 446600 | 0 | 0 | — | — |

三个区块、四个页签、三个弹窗都按像素比了。有示例数的地方（指标卡、参数表的几格、用例集的执行数据、屏蔽率的图和表）比的是抹平以后的样子：两边是同一份内容，比的是它周围的版面和样式有没有走样。

按像素比之前做了三件事，都只为了让截图比的是内容本身：

- 外壳的顶栏吸在窗口顶上，会盖住比窗口高的卡片的最上面一截；两边都把顶栏藏起来了（顶栏由外壳的比对比）。
- 抹平是直接改画面里的文字，浏览器只重画它认为变了的那一块，字的边缘渗出去的一个像素会留着改之前的样子；所以两边都把内容区整个重画了一遍再截图。
- 弹窗的高度不是整数，截图最下面一行会透出弹窗后面的页面；按像素比弹窗之前把后面的页面藏起来了，只比弹窗本身。

## 没有放进比对的不同

