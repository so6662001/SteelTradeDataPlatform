# frontend

钢贸上下游数据平台的前端。一个工程，三端是三组路由：上游厂家端 `/upstream/…`、下游经销端 `/downstream/…`、平台运营后台 `/admin/…`。

技术栈：Vue 3、TypeScript、Vite、Pinia、Vue Router、Element Plus、ECharts。页面对照 `docs/prototype/` 的 HTML 做，页面规格见 `docs/prd/07-page-specs.md`。

现在有的是工程骨架和公共组件（T-M0-07），以及接口契约这一套（T-M0-08）：三端的路由和菜单、原型的样式、12 个公共组件、会话、路由守卫、请求层和统一的错误处理；由契约生成的接口类型和请求方法、契约检查、开发时用的 mock、开发服务器的接口转发。39 个业务页面都有路由，页面内容还是统一的占位视图，由后面的页面任务逐个实现。会话来自后端的会话接口（`contracts/openapi/sdp-biz-api.yaml`）。

## 需要的软件

- Node.js 22（`^20.19.0` 或 `>=22.12.0` 都可以）
- pnpm 10（`package.json` 的 `packageManager` 写的是 `pnpm@10.33.4`；装了 corepack 的话 `corepack enable` 即可）

不需要浏览器驱动，不需要 Docker。

## 命令

都在 `frontend/` 目录下运行。

| 要做什么 | 命令 | 说明 |
|---|---|---|
| 安装依赖 | `pnpm install --frozen-lockfile` | 版本以 `pnpm-lock.yaml` 为准 |
| 开发启动 | `pnpm dev` | 地址 `http://127.0.0.1:5173/`，只绑本机；端口被占用时直接报错，不换端口。`/api/…`、`/stub/…` 的请求转给本机的后端，见“开发服务器的接口转发” |
| 跑完全部检查 | `pnpm check` | 依次做契约检查、生成代码比对、类型检查、ESLint、测试、生产构建、产物检查，约 80 秒；任何一步失败就停 |
| 由契约生成接口代码 | `pnpm gen:api` | 读 `contracts/openapi/*.yaml`，写 `src/api/`。改了契约以后运行，结果一起提交 |
| 契约检查 | `pnpm check:contracts` | 检查契约符合 `contracts/README.md` 的约定，见“契约检查” |
| 生成代码比对 | `pnpm check:api` | 重新生成一遍，和已经提交的 `src/api/` 比对，不一样就失败 |
| 类型检查 | `pnpm typecheck` | vue-tsc，包括测试代码和配置文件 |
| 代码检查 | `pnpm lint` | ESLint |
| 测试 | `pnpm test` | Vitest，最多 2 个工作进程。跑单个文件：`pnpm exec vitest run tests/router/guards.test.ts` |
| 生产构建 | `pnpm build` | 产物在 `dist/` |
| 产物检查 | `pnpm check:dist` | 先构建再运行。检查产物里没有开发会话、没有原型演示用的文字、没有 mock 和原型的示例数据、会话来自后端接口、首屏脚本压缩后不超过 500 KB、页面按需加载，并打印产物大小 |
| 预览生产构建 | `pnpm preview` | 地址 `http://127.0.0.1:4173/`，接口转发和 `pnpm dev` 一样 |

环境变量见 `.env.example`，复制成 `.env.local` 后修改（`.env.local` 不提交）：

| 变量 | 作用 | 不设时 |
|---|---|---|
| `VITE_API_BASE` | 后端接口的地址前缀 | `/api` |
| `VITE_API_TIMEOUT` | 请求超时的毫秒数 | 30000 |
| `VITE_LOGIN_URL` | 货袋子平台的登录入口。本机联调时填 `/stub/identity/login`（后端的替身登录页） | 未登录页上点“去登录”只提示“登录入口尚未接入” |
| `VITE_HDZ_MSG_URL`、`VITE_HDZ_MEMBER_URL`、`VITE_HDZ_PROFILE_URL` | 货袋子平台的消息中心、成员与角色、企业认证信息的入口 | 点击只提示“入口尚未接入” |
| `VITE_SESSION_SOURCE` | 只在开发模式下有用。会话从哪里来：`dev` 本地开发会话，`api` 后端会话 | `dev` |
| `VITE_MOCK` | 只在开发模式下有用。mock 的开关：`off`、`all`，或逗号分隔的页面路由名（加 `session` 表示会话接口也走 mock） | `off` |
| `DEV_PROXY_BIZ`、`DEV_PROXY_UPSTREAM`、`DEV_PROXY_DOWNSTREAM` | 开发服务器把接口请求转给哪里 | `http://127.0.0.1:8106`、`:8104`、`:8105` |

只在开发模式下有用的几项，生产构建不看：生产构建的会话一律来自后端接口，不带 mock。

## 目录结构

```
frontend/
├── index.html                 入口 HTML
├── vite.config.ts             Vite 和 Vitest 的配置
├── eslint.config.js           ESLint 的配置
├── scripts/
│   ├── gen-api.mjs            由契约生成接口代码（pnpm gen:api、pnpm check:api）
│   ├── check-contracts.mjs    契约检查（pnpm check:contracts）
│   ├── contract/              上面两个脚本和测试共用的部分：读契约、检查规则、生成、按契约校验一个值
│   ├── dev-proxy.mjs          开发服务器的接口转发规则
│   └── check-dist.mjs         生产构建产物的检查
├── src/
│   ├── main.ts                启动：装会话来源、状态、路由、错误处理；开发模式下再装开发设置
│   ├── api/                   由契约生成的类型和请求方法，不要手改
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
│   │   ├── api-source.ts      调后端会话接口的会话来源，生产构建用的就是它
│   │   ├── store.ts           会话的 Pinia store
│   │   └── dev/               仅开发用的本地会话和切换面板，生产构建不带
│   ├── mock/                  仅开发用的 mock 层，生产构建不带
│   │   ├── handlers/          每个接口的 mock，按页面或业务分文件
│   │   ├── prototype.ts       从原型取示例数据
│   │   └── …                  登记表、开关、设置、装在请求层上的那一层
│   ├── devtools/              仅开发用的“开发设置”面板，生产构建不带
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
└── tests/                     测试，目录与 src/ 对应；prototype/ 下是对照原型的守卫检查；
                               fixtures/api/ 是由夹具契约（contracts/fixtures/）生成的代码，只给测试用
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
| `GeoHold.vue` + `geo.ts` | `geo-hold`、`STP.GEO` | 分省、分市、销售大区的数暂不提供的说明 |
| `VeChart.vue` | `ve-chart` | ECharts 图表 |
| `OpDialog.vue` + `op-dialog.ts` | `op-dialog`、`STP.openOp` | 通用操作弹窗 |

原型里的 `STP.fmt`、`STP.pct`、`STP.band`、`STP.coverBand` 在 `src/utils/format.ts`，`STP.chart` 在 `src/utils/chart.ts`。

### 分地区的数暂不提供

分省、分市、销售大区的出数现在一律不提供，全国的数照常（需求文档 21.24 第三部分、21.25，PRD 09 第 6.4 节第 28 条；补法已定为整张表联立检查，还没有实现；仍待确认 N-103（3）/OQ-448、N-105（3）/OQ-454）。这是披露上的限制，不是界面开关：

- `src/components/geo.ts` 的 `GEO.open` 是写死的常量 `false`，对象是冻结的。不做成参数、配置项、环境变量、本地存储或接口字段，不提供任何把它打开的入口。
- 原型里 `GEO.open` 为 true 的那一支是以前“分地区只出到品名”的画法，只留作参考。`SampleNote`、`DimTable` 里保留了同样的分支，只为和原型的模板一一对应，页面上走不到；`tests/components/geo-open.test.ts` 在测试里替换常量来对照这一支。
- 放开要等整张表联立检查做完、反推测试通过、业务方再次确认，并按那时定下来的补法重画页面，不能把常量改成 true 就当成放开。`tests/components/geo.test.ts` 守着“现在是 false、没有入口”。
- 现在的样子：`SampleNote` 的销量口径写“全国合计”（传了 `region` 也不显示）；`DimTable` 下方的说明只写“放宽时间范围”；上游各页原来放分地区出数的地方由页面任务换成 `GeoHold`。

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
- **SampleNote**：`date`（数据日期）、`pool`（数据池企业数）、`region`（默认“仓库所在地”；分地区的数暂不提供期间不显示，销量口径写“全国合计”）、`demo`（演示看板用）、`price`（显示价格口径）。`date`、`pool` 没有默认值，由页面从接口取来传入。
- **ScopeNote**：`what`（这段说明讲的是哪里，默认“本页”）、`plain`（不带卡片的边框）。范围从 `useScopeStore()`（`src/stores/scope.ts`）取，页面拿到服务端的结果后调用 `setScope(...)`。
- **GeoHold**：`what`（这一块原来放的内容，例如“地区分布地图、省级排行、地级市下钻”，写在结论前面）、`brief`（同一页里已经有一处完整说明时，其余各处只写结论）、`to`（只写结论时，指到完整说明在哪一块）。默认插槽接在“全国的数照常提供”后面。文字在 `src/components/geo.ts` 的 `GEO` 里，和原型一字不差。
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

- **后端会话**（`src/session/api-source.ts`）：调后端的会话接口。应用启动时 `src/main.ts` 一律先装上它，生产构建只有它。
  - 取会话：`GET /api/biz/session`。接口返回 1101 就是没有登录；返回 1102 是已经登录、但账号没有开通本板块的任何身份（`session.denied` 里记着原因，所有页面都转到无权限页）；别的失败（后端不可用、网络不通）不当作没有登录，而是提示出错。
  - 切换身份：`POST /api/biz/session/switch-portal`。
  - 去登录：跳到 `VITE_LOGIN_URL`，后面带上 `redirect=登录后要回到的站内地址`。
  - 登录态由同源的 Cookie 携带。前端不保存、不传任何令牌，也不传企业标识、用户标识、角色。
- **仅开发用的本地会话**（`src/session/dev/`）：不连后端，身份存在浏览器的 localStorage 里。页面右下角有一个“开发会话”的小面板，可以切换登录状态、所在的端、角色，上游还可以切换厂家资格状态、价格闸口、资格大类里有没有钢材。

### 开发时用哪一种

`pnpm dev` 时可以选，默认是本地开发会话（不起后端也能看页面，和以前一样）：

| 怎么选 | 效果 |
|---|---|
| 不设，或 `VITE_SESSION_SOURCE=dev` | 本地开发会话。右下角有“开发会话”面板 |
| `VITE_SESSION_SOURCE=api` | 后端会话，和生产构建走的是同一条路。要起后端（见“开发服务器的接口转发”），或者把会话接口交给 mock：`VITE_MOCK=all`，或 `VITE_MOCK=session` |

也可以不改环境变量，在页面左下角的“开发设置”面板里选“会话来源”，选了以后存在浏览器里，以面板为准；点“恢复默认”回到环境变量的设置。

开发会话、开发设置、mock 都不会进生产构建：`src/main.ts` 只在 `import.meta.env.DEV` 为真时才动态加载 `src/devtools/` 和 `src/session/dev/`，生产构建时这个分支连同这几个目录被去掉；即使被误用，它们在非开发模式下直接报错。`pnpm check:dist` 每次检查产物里没有它们；`tests/session/dev-session.test.ts`、`tests/devtools/devtools.test.ts` 检查除了 `main.ts` 没有别的地方引用它们。**不要在 `src/session/dev/`、`src/devtools/`、`src/mock/` 之外引用这三个目录里的东西。**

### 角色编码

`src/config/roles.ts` 里的 15 个角色编码（`UP_ADMIN`、`DN_DATA`、`OP_SUPER` 等）是正式的，前后端共用：会话接口返回的 `roles` 就是它们。`SessionInfo` 的字段与会话接口的返回对不上时，在 `api-source.ts` 里转换，不要改 `SessionInfo` 去迁就接口。

### 路由守卫

`src/router/guards.ts`。每次进入页面：

| 情况 | 去哪里 |
|---|---|
| 没有登录 | 未登录页 `/login?redirect=原来要去的地址` |
| 已经登录，但账号没有开通本板块的任何身份（会话接口返回 1102） | 无权限页 `/403`，显示后端给的原因和请求追踪号，去向是“换一个账号登录” |
| 页面属于另一个端 | 无权限页 `/403` |
| 当前角色不能进这个页面（`pages.ts` 的 `roles`） | 无权限页 `/403` |
| 上游身份、厂家资格不是“已通过”，进的不是“厂家资格认证”和“模拟数据演示看板” | 资格拦截页 `/upstream/locked/<页面标识>` |
| 已经登录还去 `/login` | `redirect` 指的地址（只接受站内地址），没有就回首页 |

菜单按同样的规则显示（`src/router/access.ts` 的 `menuVisible`）：当前角色能进的页面才列出；“量价视图”还要价格闸口已开放、资格大类里有钢材。

### 水印

带水印的页面在 `pages.ts` 里标了 `watermark: true`（与原型一致，上游的 8 个数据页）。水印的文字来自会话：企业（有简称用简称）、账号、当天日期，不写死。样子照原型：平铺、倾斜、淡蓝灰色。

被资格拦截时水印跟着要去的那个页面走（与原型一致）：要去的页面登记了水印，拦截页也铺水印，文字规则不变；没登记的没有。页面做出来以后不用为拦截页另外处理水印。

### 资格前置拦截

上游没有取得厂家资格时（`session.noQual`），除“厂家资格认证”和“模拟数据演示看板”外的页面都进不去：守卫把它转到资格拦截页，布局照常，内容区是一张卡片，说明原因，给出“去申请厂家资格”和“看演示看板”两个去向；侧栏里不能用的菜单项带一个锁的图标。卡片上的文字在 `src/config/qual-lock.ts`。

## 请求层和错误处理

`src/request/index.ts`。后端的统一响应结构是 `{ code, message, requestId, data }`，`code` 为 0 是成功。

页面发请求用 `src/api/` 下由契约生成的请求方法（见“接口契约、生成和 mock”），它们底层调这里的 `request`：成功返回解开以后的 `data`，失败走下面的统一处理。

```ts
import { getSession, switchPortal } from '@/api/sdp-biz-api'
import { isApiError } from '@/request'

const session = await getSession()                     // 成功返回 data
await switchPortal({ portal: 'downstream' })

try {
  await switchPortal({ portal: 'admin' }, { silent: true })   // 最后一个参数是选项。silent：不做统一提示，自己处理
} catch (e) {
  if (isApiError(e) && e.kind === 'biz') { /* e.code、e.message、e.requestId */ }
}
```

选项有：`timeout`、`signal`、`cancelOnLeave`、`silent`、`onForbidden`、`headers`。方法、地址、参数、请求体由生成的方法填，选项改不了它们。`http.get`、`http.post` 这些手写地址的方法还在，但页面接口不要用它们：契约里没有的接口，后端的一致性测试和 mock 都管不到。

失败时抛出 `ApiError`，并且已经按下面的规则统一处理过，页面一般不用再写 `catch`：

| 情况 | `kind` | 怎么处理 |
|---|---|---|
| `code` 不为 0（业务失败） | `biz` | 提示后端给的提示语，后面带“（请求追踪号：req-…）” |
| 1101 未登录或登录已失效 | `unauthenticated` | 清掉本地会话，提示，转到未登录页并记下当前地址 |
| 1102 没有权限 | `forbidden` | 查询类请求（GET）转到无权限页，页面上显示请求追踪号；提交类请求只提示，页面留在原处。可以用 `onForbidden: 'page' \| 'message'` 指定。两种情况都会重新取一次会话：在另一个标签页切换了身份以后，原来那一端的接口都返回 1102，重新取了身份和菜单才对 |
| 1301 请求来源不是本站 | `crossSite` | 只提示（后端的提示语加一句“请从平台的正式地址重新打开页面后再操作”，带请求追踪号），页面留在原处，会话不动。HTTP 状态也是 403，但它不是没有权限，不转无权限页，`onForbidden` 对它不起作用 |
| 5xxx，或 HTTP 5xx | `server` | 有后端的提示语就用后端的，没有就提示“服务暂时不可用，请稍后重试”；有追踪号就带上 |
| 网络不通 | `network` | 提示“网络连接失败，请检查网络后重试” |
| 超时（默认 30 秒） | `timeout` | 提示“请求超时，请稍后重试” |
| 响应不是统一结构 | `http` | 按 HTTP 状态提示 |
| 被取消 | `canceled` | 不提示 |

其他规则：

- **切换页面时取消未完成的请求**：路由切到另一个页面时，上一个页面还没返回的请求自动取消。跨页面的请求（例如取会话）加 `cancelOnLeave: false`。
- 请求追踪号取响应体里的 `requestId`，没有就取响应头 `X-Request-Id`。
- **改数据的请求必须同源、请求体用 JSON**。后端对 GET 以外的请求检查来源（`backend/README.md`“跨站请求的防护”），不是本站页面发出的返回 1301。请求层发的地址是相对地址（`VITE_API_BASE` 默认 `/api`），请求体一律是 JSON，所以正常使用碰不到；`VITE_API_BASE` 不要配成别的域名，部署时的反向代理也不要改写 `Host`（改了的话后端要配 `sdp.auth.trusted-origins`）。开发服务器的转发不改 `Host`，本机联调没有这个问题。
- 页面脚本出错、没人处理的异步错误、页面文件加载失败，统一提示一句（`src/request/error-handler.ts`），细节只进浏览器控制台。
- 请求层只发 JSON，不加任何身份参数。
- 请求层留了一个“拦截器”的接口（`setRequestInterceptor`），只有开发时的 mock 层装在上面；生产构建里没有人装它，请求一律发给后端。

## 接口契约、生成和 mock

### 契约在哪，谁说了算

页面接口的契约在仓库根目录的 `contracts/openapi/`，一个后端应用一个 YAML 文件（OpenAPI 3.1），约定见 `contracts/README.md`。**契约是唯一的源头**：先改契约，再改两边的实现。

- 前端：类型和请求方法由契约生成（`pnpm gen:api`），不手写。
- 后端：每个应用有一个契约一致性测试，启动应用、取它的接口文档和契约比对（`backend/README.md`“契约一致性测试”）。
- mock：每个 mock 的返回由测试按契约核对。

### 生成

```bash
pnpm gen:api
```

读 `contracts/openapi/*.yaml`，在 `src/api/` 下生成：

| 文件 | 内容 |
|---|---|
| `<应用名>.ts`，例如 `sdp-biz-api.ts` | 契约里 `components.schemas` 的类型；每个操作一个请求方法，方法名就是 `operationId`；每个操作的参数类型（`<OperationId>Params`） |
| `operations.ts` | 全部操作的清单（应用、方法、地址、标签），mock 层和测试用 |

生成的规则：

- 请求方法的参数依次是：参数对象（路径参数和查询参数合在一起，没有参数就没有这一项）、请求体（没有就没有这一项）、选项。
- 返回的是解开统一响应以后的 `data`；统一响应结构本身（`XxxResponse`）不生成类型。
- 契约里必有的字段（`required`）是必填，其余是可选（`?`）；可以是 `null` 的写成 `| null`；`enum` 写成字面量的联合。
- 标识（名字以 `Id` 结尾）是 `string`，日期和时间也是 `string`。
- 契约里的 `description`、`summary` 带进注释。

生成的文件提交进仓库，文件头写着“由契约生成，不要手改”。`pnpm check` 里的 `check:api` 每次重新生成一遍和已提交的比对：改了契约忘了生成、或者手改了生成的文件，都会失败。

生成器是自己写的（`scripts/contract/generate.mjs`，只依赖读 YAML 的 `yaml` 库），只认下面“契约检查”放行的写法。

### 契约检查

```bash
pnpm check:contracts
```

规则在 `scripts/contract/lint.mjs`，每条规则在 `tests/contract/lint.test.ts` 里都有故意写错的例子。

| 规则 | 查什么 |
|---|---|
| 每个操作有唯一的 `operationId` | 都有；同一个文件里、各个文件之间都不重复；能当方法名（小写字母开头，只有字母和数字） |
| 地址以应用的前缀开头 | `sdp-biz-api` 的地址以 `/api/biz/` 开头，`sdp-upstream-api` 是 `/api/upstream/`，`sdp-downstream-api` 是 `/api/downstream/` |
| 替身专用的地址不进契约 | 地址里不出现 `/stub/` |
| 响应是统一结构 | 每个响应（成功和失败）都是 JSON，正好 `code`、`message`、`requestId`、`data` 四个字段；成功的响应有且只有一个；出错的响应 `data` 是 `null` |
| 标识一律是字符串 | 名字以 `Id` 结尾的字段和参数类型是 `string`，以 `Ids` 结尾的是字符串数组。请求和响应都查 |
| 请求里不带企业标识、用户标识、角色 | 见下面 |
| 请求里不带令牌 | 参数、请求体字段、请求头的名字不能是 `token`、`accessToken`、`Authorization`、`Cookie`、`sessionId` 这一类 |
| 引用找得到 | `$ref` 只引用本文件的 `#/components/schemas/…`，并且存在 |
| 路径参数与地址对得上 | 地址里的 `{…}` 都声明了，声明的都在地址里，都是必填 |
| 文件名就是应用名、OpenAPI 的版本、YAML 的写法 | 文件名是已登记的应用，`info.title` 和它一致；`openapi` 是 3.1.x；不用锚点和别名；`yes`、`no`、`2026-11-29`、`12:30`、`0777` 这类不加引号时不同解析器读出来不一样的值要加引号（前端的工具和后端的测试用的是两种 YAML 解析器，要读出一样的内容） |
| 工具不支持的写法 | 见下面 |

**身份字段怎么判断。** 查的是请求：查询参数、请求体里的字段（包括引用进来的、嵌在数组和对象里的）、请求头。路径参数不查——路径里的标识指的是被操作的对象，比如运营人员审核某一家企业。响应不查。

名字先拆成单词（`userId`、`user_id`、`X-User-Id` 拆出来都是 user、id），以下面某一组单词结尾就算，所以 `currentUserId`、`ownerEnterpriseId` 也会被拦下：

- 企业标识：`enterpriseId`、`enterpriseIds`、`enterpriseCode`、`enterpriseNo`、`entId`、`entIds`、`orgId`、`orgIds`、`orgCode`、`organizationId`、`companyId`、`corpId`、`tenantId`
- 用户标识：`userId`、`userIds`、`userCode`、`userAccount`、`uid`、`accountId`、`operatorId`、`loginName`、`loginId`，以及整个名字就是 `account`
- 角色：`role`、`roles`、`roleCode`、`roleCodes`、`roleId`、`roleIds`、`roleName`、`roleNames`

清单是保守的，宁可多拦。`portal`（要切到哪个端）不在清单里：切换身份的接口要用它，而且能不能切由服务端按登录态判断。

确实指的是被操作的对象、而不是“我是谁”的（比如企业管理员把某个成员移出企业，请求体里要有那个成员的 `userId`），在那个参数或字段上加一行说明就放行：

```yaml
userId:
  type: string
  x-sdp-target: 被移出企业的那名成员，不是当前登录的人
```

每次检查都会把这些放行的地方连同说明列出来，评审契约时看一眼。

**工具不支持的写法。** 生成器、mock 的校验、后端的一致性比对三处都只认一个范围内的写法，超出的直接报出来，而不是悄悄生成出不对的东西：

- 类型：`string`、`number`、`integer`、`boolean`、`object`、`array`，可以是 `null` 写成 `type: [string, 'null']`；`enum` 只支持字符串和数值；对象用 `properties` 加 `required`，或者 `additionalProperties`（键值表）；`oneOf`、`anyOf` 只支持“某个类型或 null”。不支持 `allOf`、几种类型的联合、`additionalProperties: true`。
- 参数只支持查询参数和路径参数，写在各个操作里；路径参数是 `string`；查询参数是字符串、数值、布尔或它们的数组。不支持请求头参数、Cookie 参数。
- 请求体和响应只支持 `application/json`；请求体要写 `required: true`；响应要写具体的状态码。**文件上传、文件下载这类接口现在生成不了**，做到的时候先扩展工具。

### mock

开发时可以让请求不发后端，由 mock 按契约返回示例数据。mock 装在请求层的拦截器上，返回的是和后端一样的东西（HTTP 状态加统一结构的响应体），所以后面解开 `data`、出错归类、统一提示走的是同一条路。

**开关。** 环境变量 `VITE_MOCK`（写在 `.env.local` 里，或者 `VITE_MOCK=all pnpm dev`）：

| 写法 | 效果 |
|---|---|
| `off`，或不设 | 不用 mock，请求都发给后端 |
| `all` | 全部走 mock，包括会话接口 |
| `upstream-dashboard,downstream-home` | 只对这几个页面开：这些页面发出的请求走 mock，别的页面照常发给后端。页面名是路由名 `<端>-<页面标识>` |
| `upstream-dashboard,session` | 同上，并且会话接口也走 mock |

- “页面发出的请求”按发请求时所在的页面算。
- 会话接口（契约里带 `session` 标签的操作）每个页面都要用，不属于哪个页面，只看清单里有没有 `session`。
- 会话接口走不走 mock，只在会话来源是后端会话（`VITE_SESSION_SOURCE=api`）时有意义；用本地开发会话时根本不调会话接口。
- 也可以在页面左下角的“开发设置”面板里开关：整体开、整体关、只对某些页面开（可以直接把当前页面加进去或拿掉）。面板里改过以后存在浏览器里，以面板为准。
- 开关里写了工程里没有的页面名，浏览器控制台会提醒。

常用的几种组合：

```bash
pnpm dev                                              # 本地开发会话，不用 mock（默认）
VITE_MOCK=upstream-dashboard pnpm dev                 # 本地开发会话；只有上游看板的接口走 mock
VITE_SESSION_SOURCE=api VITE_MOCK=all pnpm dev        # 后端会话加全部 mock：不起后端，用原型的示例身份走完整的流程
VITE_SESSION_SOURCE=api pnpm dev                      # 后端会话，不用 mock：全部请求转给本机的后端
```

**开了 mock 以后：**

- 请求不发后端。接口在契约里但还没有登记 mock，或者请求的地址契约里根本没有，都会明确报错（提示里写着是哪个接口），不会悄悄发给后端。
- 会话的 mock 用的是原型的三个示例身份：示例厂家（上游厂家端）、示例经销企业（下游经销端）、运营人员（平台运营后台）。在“开发设置”面板里切换 mock 的登录状态和身份。
- 模拟出错：“开发设置”面板里选 1101（登录已失效）、1102（没有权限）、1301（请求来源不是本站）、5001（系统内部错误）、5002（服务暂不可用），可以让全部页面接口出错，也可以只让某一个接口出错；还可以设延迟，看加载中的样子。 想看“已经登录但账号没有开通本板块身份”的样子：选 1102，只让 `getSession` 出错。
- 浏览器控制台里每个 mock 的请求有一行 `[mock] 操作名 → 状态`。

**示例数据取自原型。** `src/mock/prototype.ts` 把原型的 `docs/prototype/assets/js/mock.js` 和 `app.js` 原样读进来执行，拿到原型页面用的同一份数据，不另外抄一份；原型只读不改。取数用 `proto()`：

```ts
import { proto } from '../prototype'

proto<number>('M.KPI.sales')                                    // 原型 mock.js 里的 window.M
proto<string>('M.DATA_DATE')
proto<(name: string) => string>('M.unitOf')('螺纹钢')            // 原型的取数函数也能直接用
proto<(n: number) => string | null>('STP.band')(12)             // 原型 app.js 里的 window.STP
```

路径写错了直接报错。

**生产构建不带 mock。** mock 的代码、“开发设置”面板、原型的示例数据都不进生产构建，`pnpm check:dist` 每次检查。不提供“带 mock 的演示包”：要演示就起开发服务器。生产构建时设了 `VITE_MOCK` 不起作用，构建时会提醒一句。

**每个 mock 的返回符合契约。** `tests/mock/conformance.test.ts` 拿每个 mock 登记的示例请求去调它，按契约核对返回的字段、类型、必填与否、能不能是 `null`、枚举，多返回一个字段也算错。契约改了而 mock 没跟上，这个测试就失败。契约里的每个操作都要有 mock；暂时没有的写进那个测试文件的 `PENDING` 并说明原因。

### 开发服务器的接口转发

`pnpm dev` 和 `pnpm preview` 时，页面发到开发服务器的接口请求按地址前缀转给本机的后端，地址原样转过去，不改写：

| 前缀 | 转给 | 默认地址 | 用哪个环境变量改 |
|---|---|---|---|
| `/api/biz/` | `sdp-biz-api` | `http://127.0.0.1:8106` | `DEV_PROXY_BIZ` |
| `/api/upstream/` | `sdp-upstream-api` | `http://127.0.0.1:8104` | `DEV_PROXY_UPSTREAM` |
| `/api/downstream/` | `sdp-downstream-api` | `http://127.0.0.1:8105` | `DEV_PROXY_DOWNSTREAM` |
| `/stub/` | `sdp-biz-api`（替身登录页等，不进契约） | 同 `/api/biz/` | `DEV_PROXY_BIZ` |

这样浏览器看到的始终是同一个来源，登录态的 Cookie 才带得上。环境变量写成 `http://主机:端口`，不带路径。规则在 `scripts/dev-proxy.mjs`。

### 做新页面时：加契约、生成、加 mock

以“上游看板要一个取指标的接口”为例。

1. **写契约。** 在 `contracts/openapi/<应用名>.yaml` 的 `paths` 下加这个操作：地址带应用的前缀，起一个 `operationId`（例如 `getUpstreamDashboardKpi`），参数、请求体、响应都写全；响应是统一结构，`data` 的类型放在 `components.schemas` 里。照着文件里已有的操作写，约定见 `contracts/README.md`。
2. **检查并生成。**

   ```bash
   pnpm check:contracts    # 契约写得合不合约定
   pnpm gen:api            # 生成 src/api/ 下的类型和请求方法
   ```

3. **加 mock。** 在 `src/mock/handlers/` 下加一个文件（按页面或业务分），写一个“把 mock 登记进去”的函数，再在 `src/mock/handlers/index.ts` 里调用它：

   ```ts
   // src/mock/handlers/upstream-dashboard.ts
   import type { OperationTypes } from '@/api/operations'
   import { proto } from '../prototype'
   import { mockError, type MockRegistry } from '../registry'

   export function upstreamDashboardMocks(mocks: MockRegistry<OperationTypes>): void {
     mocks.define('getUpstreamDashboardKpi', {
       // params 是路径参数和查询参数，body 是请求体；类型都来自契约。返回值就是契约里的 data
       handler({ params }) {
         if (params.category === '不存在的大类') throw mockError(2002, '没有这个大类')   // 要返回出错就抛 mockError
         return { dataDate: proto<string>('M.DATA_DATE'), sales: proto<number>('M.KPI.sales') }
       },
       // 示例请求：一致性测试拿它们去调 handler，核对返回符合契约。至少一个；预期出错的写上 error
       examples: [
         { name: '建筑钢材', params: { category: '建筑钢材' } },
         { name: '没有这个大类', params: { category: '不存在的大类' }, error: 2002 },
       ],
     })
   }
   ```

   示例数据用 `proto()` 从原型取。被屏蔽的值给 `null`，贡献企业数、覆盖率只给区间文案（原型的 `STP.band`、`STP.coverBand` 可以直接用）。带查询参数的列表、提交类操作、路径参数的写法，可以参考 `tests/mock/fixture-mocks.ts`。
4. **页面里用。**

   ```ts
   import { getUpstreamDashboardKpi } from '@/api/sdp-upstream-api'
   const kpi = await getUpstreamDashboardKpi({ category: '建筑钢材' })
   ```

   开发时把这个页面的 mock 打开：`VITE_MOCK=upstream-dashboard pnpm dev`，或者在“开发设置”面板里点“当前页面 打开”。
5. **`pnpm check`。** 契约检查、生成代码比对、mock 的一致性测试都在里面。后端实现这个接口以后，后端的契约一致性测试保证它和契约一致，这时把 mock 关掉联调。

以后契约改了：改 YAML → `pnpm gen:api` → 按类型检查和一致性测试报的错改 mock 和页面。

## 怎么新加页面

做一个原型里已有的页面（39 个都已经有路由和占位）：

1. 打开 `src/views/<端>/<页面标识>.vue`，把 `<PagePlaceholder />` 换成页面内容，外面包一层 `<AppLayout>`。路由、菜单、标题、水印都不用动。
2. 页面用到的数据用 `src/api/` 下生成的请求方法取（接口还没有的话，先按“做新页面时：加契约、生成、加 mock”把契约和 mock 加上）；被屏蔽的值按上面“屏蔽单元格的规矩”展示。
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
