# frontend

钢贸上下游数据平台的前端。一个工程，三端是三组路由：上游厂家端 `/upstream/…`、下游钢贸端 `/downstream/…`、平台运营后台 `/admin/…`。

技术栈：Vue 3、TypeScript、Vite、Pinia、Vue Router、Element Plus、ECharts。页面对照 `docs/prototype/` 的 HTML 做，页面规格见 `docs/prd/07-page-specs.md`。

现在有的是工程骨架和公共组件（T-M0-07）：三端的路由和菜单、原型的样式、11 个公共组件、会话、路由守卫、请求层和统一的错误处理。39 个业务页面都有路由，页面内容还是统一的占位视图，由后面的页面任务逐个实现。登录、接口契约和 mock 还没有接入（T-M0-05、T-M0-08）。

## 需要的软件

- Node.js 22（`^20.19.0` 或 `>=22.12.0` 都可以）
- pnpm 10（`package.json` 的 `packageManager` 写的是 `pnpm@10.33.4`；装了 corepack 的话 `corepack enable` 即可）

不需要浏览器驱动，不需要 Docker。

## 命令

都在 `frontend/` 目录下运行。

| 要做什么 | 命令 | 说明 |
|---|---|---|
| 安装依赖 | `pnpm install --frozen-lockfile` | 版本以 `pnpm-lock.yaml` 为准 |
| 开发启动 | `pnpm dev` | 地址 `http://127.0.0.1:5173/`，只绑本机；端口被占用时直接报错，不换端口 |
| 跑完全部检查 | `pnpm check` | 依次做类型检查、ESLint、测试、生产构建、产物检查，约 50 秒；任何一步失败就停 |
| 类型检查 | `pnpm typecheck` | vue-tsc，包括测试代码和配置文件 |
| 代码检查 | `pnpm lint` | ESLint |
| 测试 | `pnpm test` | Vitest，最多 2 个工作进程。跑单个文件：`pnpm exec vitest run tests/router/guards.test.ts` |
| 生产构建 | `pnpm build` | 产物在 `dist/` |
| 产物检查 | `pnpm check:dist` | 先构建再运行。检查产物里没有开发会话、没有原型演示用的文字、首屏脚本压缩后不超过 500 KB、页面按需加载，并打印产物大小 |
| 预览生产构建 | `pnpm preview` | 地址 `http://127.0.0.1:4173/` |

环境变量见 `.env.example`，复制成 `.env.local` 后修改（`.env.local` 不提交）：

| 变量 | 作用 | 不设时 |
|---|---|---|
| `VITE_API_BASE` | 后端接口的地址前缀 | `/api` |
| `VITE_API_TIMEOUT` | 请求超时的毫秒数 | 30000 |
| `VITE_LOGIN_URL` | 货袋子平台的登录入口 | 未登录页上点“去登录”只提示“登录入口尚未接入” |
| `VITE_HDZ_MSG_URL`、`VITE_HDZ_MEMBER_URL`、`VITE_HDZ_PROFILE_URL` | 货袋子平台的消息中心、成员与角色、企业认证信息的入口 | 点击只提示“入口尚未接入” |

## 目录结构

```
frontend/
├── index.html                 入口 HTML
├── vite.config.ts             Vite 和 Vitest 的配置
├── eslint.config.js           ESLint 的配置
├── scripts/check-dist.mjs     生产构建产物的检查
├── src/
│   ├── main.ts                启动：装会话、状态、路由、错误处理
│   ├── App.vue                Element Plus 的中文语言包 + 路由出口
│   ├── styles/app.css         原型的样式，从 docs/prototype/assets/css/app.css 原样复制，不要改
│   ├── config/
│   │   ├── roles.ts           三个端和各端的角色
│   │   ├── menus.ts           三端的侧栏菜单
│   │   ├── pages.ts           全部页面的登记表：页面编号、标题、能进入的角色、是否带水印
│   │   └── qual-lock.ts       资格拦截页上的文字
│   ├── router/
│   │   ├── routes.ts          路由表，由 pages.ts 生成
│   │   ├── guards.ts          路由守卫：没登录、没权限、没资格分别拦到哪里
│   │   ├── access.ts          菜单显不显示、首页是哪个的规则
│   │   └── index.ts           建路由
│   ├── session/
│   │   ├── types.ts           会话的内容，以及“会话来源”接口
│   │   ├── source.ts          当前用哪个会话来源
│   │   ├── store.ts           会话的 Pinia store
│   │   └── dev/               仅开发用的本地会话和切换面板，生产构建不带
│   ├── request/
│   │   ├── index.ts           请求层：统一响应结构、超时、取消、错误归类
│   │   └── error-handler.ts   统一的错误处理
│   ├── stores/scope.ts        上游的可见范围（服务端给的结果）
│   ├── components/            公共组件
│   ├── charts/echarts.ts      ECharts 的按需引入
│   ├── utils/                 数值格式、图表选项、水印、图标、整页跳转
│   └── views/
│       ├── PagePlaceholder.vue  统一的占位视图
│       ├── upstream/、downstream/、admin/   每个页面一个文件，文件名与原型的文件名一致
│       └── system/            未登录页、无权限页、页面不存在、资格拦截页
└── tests/                     测试，目录与 src/ 对应；prototype/ 下是对照原型的守卫检查
```

## 三端的路由和菜单

要改菜单、加页面，只动 `src/config/` 下的两个文件：

- **菜单**：`src/config/menus.ts` 的 `PORTALS`。分组、名称、顺序、图标照原型 `docs/prototype/assets/js/app.js` 的 `PORTALS` 搬运。`tests/prototype/menus.test.ts` 每次都读原型逐项比对，原型有的不能少，原型没有的不能加。菜单要改，先改原型。
- **页面**：`src/config/pages.ts` 的 `PAGES`。每个页面一行：所属端、页面标识（与原型文件名一致）、PRD 07 的页面编号、标题、能进入的角色、是否带水印。路由表 `src/router/routes.ts` 由它生成，不用手写路由。

路由的规则：

| 地址 | 是什么 |
|---|---|
| `/` | 入口。按当前会话转到所在端的首页（对应原型的 `index.html`，那是原型自己的导航页，不是产品页面） |
| `/upstream`、`/downstream`、`/admin` | 三端的入口，转到这个端的首页 |
| `/<端>/<页面标识>` | 39 个业务页面，例如 `/upstream/dashboard`。路由名是 `<端>-<页面标识>`，例如 `upstream-dashboard` |
| `/upstream/locked/<页面标识>` | 资格拦截页 |
| `/login` | 未登录页 |
| `/403` | 无权限页 |
| 其他 | 页面不存在 |

每个页面对应 `src/views/<端>/<页面标识>.vue`，按路由懒加载，构建后每个页面是单独的文件。

路由的 `meta` 里有：`portal`、`key`、`pageId`、`title`、`menuTitle`、`proto`（原型文件）、`roles`、`free`（没有厂家资格也能用）、`watermark`。

## 公共组件

都在 `src/components/`，照原型 `assets/js/app.js` 的同名组件搬运，属性、插槽、事件、显示的文字和样式类与原型一致。组件不做全局注册，用到时引入。

| 组件 | 原型里的名字 | 用途 |
|---|---|---|
| `AppLayout.vue` | `app-layout` | 页面布局：侧栏菜单、页头、标题区、水印、资格拦截、页脚 |
| `MaskCell.vue` | `mask-cell` | 屏蔽单元格：灰色的“—”，悬停提示“样本不足，不予披露” |
| `VNum.vue` | `v-num` | 数值单元格：值为 `null` 显示屏蔽单元格，否则显示千分位数值 |
| `ContribTag.vue` | `contrib-tag` | 贡献企业数标签，只展示区间 |
| `CoverTag.vue` | `cover-tag` | 价格覆盖率标签，只展示区间 |
| `StatCard.vue` | `stat-card` | 指标卡 |
| `DimTable.vue` | `dim-table` | 分品类统计维度表 |
| `SampleNote.vue` | `sample-note` | 样本说明条：数据日期和口径 |
| `ScopeNote.vue` | `scope-note` | 可见范围说明 |
| `VeChart.vue` | `ve-chart` | ECharts 图表 |
| `OpDialog.vue` + `op-dialog.ts` | `op-dialog`、`STP.openOp` | 通用操作弹窗 |

原型里的 `STP.fmt`、`STP.pct`、`STP.band`、`STP.coverBand` 在 `src/utils/format.ts`，`STP.chart` 在 `src/utils/chart.ts`。

### 屏蔽单元格的规矩

要不要屏蔽、合并、上卷，由服务端判定，前端只展示。被屏蔽的值服务端给 `null`（没有区间的给空），前端显示成屏蔽单元格：不显示 0，不留空白。被屏蔽的值不参与前端的合计和排序；合计由服务端给。

### 用法

```vue
<script setup lang="ts">
import AppLayout from '@/components/AppLayout.vue'
import StatCard from '@/components/StatCard.vue'
import VNum from '@/components/VNum.vue'
import ContribTag from '@/components/ContribTag.vue'
import VeChart from '@/components/VeChart.vue'
import { chart } from '@/utils/chart'
import { openOp } from '@/components/op-dialog'
</script>

<template>
  <!-- portal、active、title、watermark 不用传，取当前路由在 pages.ts 里的登记 -->
  <AppLayout desc="页面标题下面的一句说明">
    <template #actions><ElButton type="primary">页面右上角的按钮</ElButton></template>

    <StatCard label="近 7 日日均销量" :value="12345" unit="吨/日" :mom="1.2" :yoy="null" mom-label="周环比" icon="TrendCharts" />
    <VNum :v="row.qty" />                  <!-- row.qty 为 null 时显示屏蔽单元格 -->
    <VNum :v="row.mom" :d="1" suffix="%" signed />
    <ContribTag band="10–19" />            <!-- 没有区间时显示屏蔽单元格 -->
    <VeChart :option="chart.line({ x: days, series: [{ name: '销量', data: qty }], unit: '吨' })" height="320px" @chart-click="onClick" />
  </AppLayout>
</template>
```

各组件的属性：

- **AppLayout**：`portal`、`active`（当前页面标识，侧栏高亮）、`title`、`desc`、`watermark`、`user`、`role`。前四个不传时取路由的登记，`user`、`role` 不传时取会话。插槽：默认插槽放页面内容，`actions` 放标题右边的按钮。
- **MaskCell**：`tip`（悬停提示，不传用统一的提示语）、`lg`（大号）。
- **VNum**：`v`、`d`（小数位数）、`suffix`、`tip`、`signed`（带正负号并按涨跌着色）。
- **ContribTag**：`band`（区间文案）、`label`（区间前面的字）。还有一个 `n`（家数），只为与原型用法一致而保留；正式接口应当直接给区间，传了 `band` 就不看 `n`。
- **CoverTag**：`band`。`r`（覆盖率的数值）同上，只为与原型一致而保留。
- **StatCard**：`label`、`value`（`null` 显示大号屏蔽单元格）、`unit`、`d`、`mom`、`yoy`（不传不显示这一项，传 `null` 显示屏蔽单元格）、`momLabel`（默认“环比”）、`tip`、`icon`（图标名称或图标组件）、`note`。默认插槽在底部一行的最后。图标名称只认 `src/utils/icons.ts` 里登记的（原型的指标卡用到的 35 个）；要用别的图标，把图标组件直接传给 `icon`。
- **DimTable**：`name`（品名）、`metric`（指标名称，默认“销量”）、`dims`（这个品名的统计维度）、`tree`（服务端给出的披露结果）、`segFilter`、`d2Filter`、`v1Filter`、`v2Filter`（只收窄展示的行和列，合计不随筛选变化）、`note`（是否显示表格下方的说明，默认显示）、`compact`、`segOnly`（只看某个规格段之下的单规格）、`drill`（规格段可点击下钻）。事件：`drill`，参数是规格段的名称。`dims`、`tree` 的结构见 `src/components/dim-table.ts`。原型里表格的数据是页面上现算的；这里由服务端给，组件只展示。
- **SampleNote**：`date`（数据日期）、`pool`（数据池企业数）、`region`（默认“仓库所在地”）、`demo`（演示看板用）、`price`（显示价格口径）。`date`、`pool` 没有默认值，由页面从接口取来传入。
- **ScopeNote**：`what`（这段说明讲的是哪里，默认“本页”）、`plain`（不带卡片的边框）。范围从 `useScopeStore()`（`src/stores/scope.ts`）取，页面拿到服务端的结果后调用 `setScope(...)`。
- **VeChart**：`option`（ECharts 的选项对象）、`height`（默认 `300px`）。事件：`chart-click`。
- **OpDialog**：弹窗本身由 `AppLayout` 挂载，页面不用放。页面调用 `openOp({...})` 打开：

  ```ts
  openOp({
    title: '退回申请',
    desc: '退回后企业需要重新提交。',
    info: [['企业', '某某贸易有限公司'], ['提交时间', '2026-11-20 10:12']],
    fields: [
      { k: 'reason', label: '退回原因', type: 'select', options: ['材料不全', '信息不一致'], required: true },
      { k: 'note', label: '补充说明', type: 'textarea', show: (f) => f.reason === '信息不一致' },
    ],
    tip: '这个操作会写入审计日志。',
    okText: '确认退回',
    danger: true,
    onOk(f) { /* f.reason、f.note；返回 false 则不关闭弹窗 */ },
  })
  ```

  字段类型：`text`（默认）、`textarea`、`select`、`radio`、`checks`、`date`、`number`、`file`。必填的字段没填时，确认按钮不可用，并提示还差哪几项。`file` 字段的值是选中的 `File` 对象。

### 图表

ECharts 按需引入，在 `src/charts/echarts.ts` 里只注册了折线、柱状、饼图和网格、提示框、图例、标线。页面要用别的（例如聚合看板的地图、视觉映射），在页面里从 `echarts/charts`、`echarts/components` 引入后调用 `use([...])` 注册。不要写 `import * as echarts from 'echarts'`，那样会把整个 ECharts 打进产物。

## 样式

`src/styles/app.css` 是原型 `docs/prototype/assets/css/app.css` 的原样复制，`tests/prototype/styles.test.ts` 检查每个 CSS 变量都在而且取值相同、每一条样式规则与原型相同。不要直接改它；原型的样式变了，重新复制一份。页面自己的样式写在页面的单文件组件里，颜色、间距用 `app.css` 里的变量（`var(--stp-…)`）和已有的类（`card`、`muted`、`small`、`num` 等）。

Element Plus 的样式是整份引入的（`element-plus/dist/index.css`），与原型一致；组件按名字引入（`import { ElButton } from 'element-plus'`），没有用自动引入的插件。

## 会话和权限

### 会话是什么

会话 = 当前是谁、哪家企业、在哪个端、什么角色、厂家资格是什么状态（`src/session/types.ts` 的 `SessionInfo`）。放在 Pinia 的 `useSessionStore()` 里（`src/session/store.ts`），页面这样用：

```ts
import { useSessionStore } from '@/session/store'
const session = useSessionStore()
session.userName      // 姓名
session.portal        // 所在的端
session.roles         // 角色编码
session.hasAnyRole(['UP_ADMIN', 'UP_FINANCE'])
session.noQual        // 上游身份并且厂家资格不是“已通过”
session.priceViewOn   // 量价视图的入口是否出现
session.watermarkText // 水印的文字
```

**会话只用来决定页面上显示什么**（菜单、按钮、水印、拦截页），不是权限的依据。两条规矩：

1. 前端不靠隐藏来做权限。没有权限的数据，服务端不返回；菜单不显示、按钮不显示只是体验。
2. 企业标识、角色不作为参数传给后端。请求层不带任何身份参数，后端从登录态自己取。

### 会话从哪里来

会话由“会话来源”提供（`SessionSource` 接口，三个方法）：

```ts
interface SessionSource {
  load(): Promise<SessionInfo | null>                  // 取当前会话，没有登录返回 null
  switchPortal(portal: Portal): Promise<SessionInfo | null>  // 显式切换身份
  login(redirect: string): boolean                     // 去登录；返回 false 表示登录入口还没接入
}
```

现在有两个实现：

- **默认的**（`src/session/source.ts` 的 `pendingSessionSource`）：登录还没有接入，一律当作没有登录。生产构建用的就是它，所以现在的生产构建打开只有“未登录”页。
- **仅开发用的本地会话**（`src/session/dev/`）：不连后端，身份存在浏览器的 localStorage 里。`pnpm dev` 时页面右下角有一个“开发会话”的小面板，可以切换登录状态、所在的端、角色，上游还可以切换厂家资格状态、价格闸口、资格大类里有没有钢材。

开发会话不会进生产构建：`src/main.ts` 只在 `import.meta.env.DEV` 为真时才动态加载 `src/session/dev/`，生产构建时这个分支连同整个目录被去掉；即使被误用，`createDevSessionSource()` 在非开发模式下直接报错。`pnpm check:dist` 每次检查产物里没有它；`tests/session/dev-session.test.ts` 检查除了 `main.ts` 没有别的地方引用它。**不要在 `src/session/dev/` 之外引用这个目录里的东西。**

### 以后怎么换成真的

登录和身份由 T-M0-05 提供，接口契约由 T-M0-08 提供。接入时：

1. 新建 `src/session/api-source.ts`，实现 `SessionSource`：`load()` 调后端“当前会话”的接口（用 `http.get(..., { cancelOnLeave: false, silent: true })`，返回 1101 时返回 `null`）；`switchPortal()` 调切换身份的接口；`login()` 跳到货袋子平台的登录入口。
2. 把 `src/session/source.ts` 里的 `defaultSource` 换成它。
3. `src/config/roles.ts` 的角色编码现在是前端暂定的（`UP_ADMIN`、`DN_DATA`、`OP_SUPER` 等），按后端定下的编码改这一个文件。
4. `SessionInfo` 的字段与后端的返回对不上时，在 `api-source.ts` 里转换，不要改 `SessionInfo` 去迁就接口。
5. 开发会话可以留着（不连后端也能看页面），也可以删掉 `src/session/dev/` 和 `main.ts` 里的那个分支。

### 路由守卫

`src/router/guards.ts`。每次进入页面：

| 情况 | 去哪里 |
|---|---|
| 没有登录 | 未登录页 `/login?redirect=原来要去的地址` |
| 页面属于另一个端 | 无权限页 `/403` |
| 当前角色不能进这个页面（`pages.ts` 的 `roles`） | 无权限页 `/403` |
| 上游身份、厂家资格不是“已通过”，进的不是“厂家资格认证”和“模拟数据演示看板” | 资格拦截页 `/upstream/locked/<页面标识>` |
| 已经登录还去 `/login` | `redirect` 指的地址（只接受站内地址），没有就回首页 |

菜单按同样的规则显示（`src/router/access.ts` 的 `menuVisible`）：当前角色能进的页面才列出；“量价视图”还要价格闸口已开放、资格大类里有钢材。

### 水印

带水印的页面在 `pages.ts` 里标了 `watermark: true`（与原型一致，上游的 8 个数据页）。水印的文字来自会话：企业（有简称用简称）、账号、当天日期，不写死。样子照原型：平铺、倾斜、淡蓝灰色。

### 资格前置拦截

上游没有取得厂家资格时（`session.noQual`），除“厂家资格认证”和“模拟数据演示看板”外的页面都进不去：守卫把它转到资格拦截页，布局照常，内容区是一张卡片，说明原因，给出“去申请厂家资格”和“看演示看板”两个去向；侧栏里不能用的菜单项带一个锁的图标。卡片上的文字在 `src/config/qual-lock.ts`。

## 请求层和错误处理

`src/request/index.ts`。后端的统一响应结构是 `{ code, message, requestId, data }`，`code` 为 0 是成功。

```ts
import { http, isApiError } from '@/request'

const list = await http.get<Row[]>('/upstream/pool', { query: { page: 1 } })   // 成功返回 data
await http.post('/upstream/orders', { items })

try {
  await http.post('/x', body, { silent: true })    // silent：不做统一提示，自己处理
} catch (e) {
  if (isApiError(e) && e.kind === 'biz') { /* e.code、e.message、e.requestId */ }
}
```

失败时抛出 `ApiError`，并且已经按下面的规则统一处理过，页面一般不用再写 `catch`：

| 情况 | `kind` | 怎么处理 |
|---|---|---|
| `code` 不为 0（业务失败） | `biz` | 提示后端给的提示语，后面带“（请求追踪号：req-…）” |
| 1101 未登录或登录已失效 | `unauthenticated` | 清掉本地会话，提示，转到未登录页并记下当前地址 |
| 1102 没有权限 | `forbidden` | 查询类请求（GET）转到无权限页，页面上显示请求追踪号；提交类请求只提示，页面留在原处。可以用 `onForbidden: 'page' \| 'message'` 指定 |
| 5xxx，或 HTTP 5xx | `server` | 有后端的提示语就用后端的，没有就提示“服务暂时不可用，请稍后重试”；有追踪号就带上 |
| 网络不通 | `network` | 提示“网络连接失败，请检查网络后重试” |
| 超时（默认 30 秒） | `timeout` | 提示“请求超时，请稍后重试” |
| 响应不是统一结构 | `http` | 按 HTTP 状态提示 |
| 被取消 | `canceled` | 不提示 |

其他规则：

- **切换页面时取消未完成的请求**：路由切到另一个页面时，上一个页面还没返回的请求自动取消。跨页面的请求（例如取会话）加 `cancelOnLeave: false`。
- 请求追踪号取响应体里的 `requestId`，没有就取响应头 `X-Request-Id`。
- 页面脚本出错、没人处理的异步错误、页面文件加载失败，统一提示一句（`src/request/error-handler.ts`），细节只进浏览器控制台。
- 请求层只发 JSON。接口的类型定义和 mock 不在这里，由 T-M0-08 提供；开发服务器现在没有配接口代理。

## 怎么新加页面

做一个原型里已有的页面（39 个都已经有路由和占位）：

1. 打开 `src/views/<端>/<页面标识>.vue`，把 `<PagePlaceholder />` 换成页面内容，外面包一层 `<AppLayout>`。路由、菜单、标题、水印都不用动。
2. 页面用到的数据通过 `http` 取；被屏蔽的值按上面“屏蔽单元格的规矩”展示。
3. 给页面写测试，放在 `tests/views/` 下。`tests/views/views.test.ts` 里“占位视图”那一组只检查还在用 `<PagePlaceholder />` 的页面，页面做好以后自动不再检查它，不用改。
4. 文件开头的注释里保留页面编号和原型文件的路径（测试会检查）。
5. `pnpm check`。

加一个原型里没有的页面：先改原型和 PRD（由业务方确认），然后：

1. `src/config/pages.ts` 加一行；要进菜单的话 `src/config/menus.ts` 加一项。
2. 新建 `src/views/<端>/<页面标识>.vue`。
3. `pnpm check`。`tests/prototype/` 下的检查会核对菜单、页面与原型一致，原型没有改的话会失败。

## 测试是怎么对照原型的

`tests/helpers/prototype.ts` 在测试环境里直接运行原型自己的脚本（`docs/prototype/assets/lib/` 下的 Vue、Element Plus，以及 `assets/js/mock.js`、`app.js`），把原型的组件画出来，再把工程里的组件用同样的属性画出来，比较两边的 HTML。所以组件测试比的是“与原型画出来一样”，而不是照着自己的实现写的断言。原型的文件只读，不会被改。

`tests/prototype/` 下是三个守卫检查：菜单与原型逐项一致（`menus.test.ts`）、原型的 40 个页面每个都有路由（`pages.test.ts`）、`app.css` 的变量逐个存在且取值相同（`styles.test.ts`）。

没有做浏览器里的截图比对，也没有端到端测试；那些在 `e2e/` 里做。
