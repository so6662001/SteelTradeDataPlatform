# e2e

用浏览器跑的端到端测试（Playwright），以及三端外壳与原型的并排比对。

这里是一个独立的 Node 工程，有自己的 `package.json` 和锁文件，不往 `frontend/` 里加依赖。

## 先准备好

- Node.js 22 和 pnpm（版本和 `frontend/` 用的一样）
- `frontend/` 已经装过依赖（`cd frontend && pnpm install --frozen-lockfile`）：测试会用它的开发服务器
- 机器上有 Google Chrome。没有的话见下面“换浏览器”
- 至少 1.5 GB 可用内存（开发服务器加两个浏览器进程）

```bash
cd e2e
pnpm install --frozen-lockfile
```

不需要先起前端：测试自己会在 5183 端口起前端的开发服务器、在 5190 端口起一个只读的静态服务来打开原型，跑完自己关掉。
这两个端口被别的程序占着时，测试直接报错，不会去用别人起的服务。

现在的用例不访问后端，测试环境没起也能跑。

## 怎么跑

| 命令 | 做什么 | 这台机器上大约多久 |
| --- | --- | --- |
| `pnpm test` | 三端外壳的端到端用例（`tests/`） | 2 分钟 |
| `pnpm parity` | 三端外壳与原型的并排比对（`parity/`），生成截图和差异清单 | 2 分钟 |
| `pnpm check` | 类型检查，加上面两项。`scripts/check-all.sh` 调的就是它 | 3.5 分钟；机器上同时在跑别的任务时 5 到 6 分钟 |
| `pnpm typecheck` | 只做类型检查 | 几秒 |

只跑一部分：`pnpm test tests/roles.spec.ts`，或者 `pnpm test -g "资格"`。

跑完以后：

- `playwright-report/`：网页版的报告，`pnpm exec playwright show-report` 打开
- `test-results/`：失败用例的截图和操作记录（`trace.zip`），还有 `junit.xml`
- `out/parity/`：并排比对的截图和差异清单

这三个目录都不进版本库。

### 可以调的环境变量

| 变量 | 默认 | 含义 |
| --- | --- | --- |
| `E2E_FRONTEND_PORT` | 5183 | 前端开发服务器的端口 |
| `E2E_PROTOTYPE_PORT` | 5190 | 原型静态服务的端口 |
| `E2E_WORKERS` | 2 | 同时开几个浏览器。机器上还跑着数据库，不要开多 |
| `E2E_BROWSER` | `chrome` | `chrome` 用机器上装好的 Google Chrome；`chromium` 用 Playwright 自己下载的 Chromium |
| `E2E_CHROME_PATH` | 无 | Chrome 不在默认位置时，写它的完整路径 |
| `PARITY_OUT` | `out/parity` | 并排比对的截图和差异清单放哪 |

### 换浏览器

默认用机器上的 Google Chrome，不下载浏览器。没有 Chrome 的机器（比如持续集成的机器）二选一：

```bash
pnpm exec playwright install --with-deps chrome      # 装 Google Chrome
# 或者
pnpm exec playwright install --with-deps chromium && export E2E_BROWSER=chromium
```

## 用例测了什么

用例登录用的是前端的“开发会话”（只在开发模式有）：测试开始前往浏览器里写一份身份，等于在右下角的开发会话面板里选好了。
换成真的登录以后要改的地方见最后一节。

| 文件 | 内容 |
| --- | --- |
| `tests/entry.spec.ts` | 三个端的入口各自进到首页；点标志回首页 |
| `tests/menus.spec.ts` | 每个端的侧栏和登记的一致；每个菜单项点得开，地址、页面标题、面包屑、浏览器标题、当前项高亮、页脚、水印都对 |
| `tests/roles.spec.ts` | 每个角色只看得到能进的菜单，能进的页面进得去，不能进的页面直接输地址是无权限页；跨端进不去；价格闸口关着时没有量价视图 |
| `tests/qualification.spec.ts` | 没有厂家资格的上游被拦到资格拦截页，八种资格状态各自的说明文字对；不受限制的两个页面照常进 |
| `tests/login.spec.ts` | 没登录被带到未登录页，登录后回到原来要去的页面；不认外部的跳转地址；不存在的地址是“页面不存在” |

期望值不写死在用例里：菜单、页面、角色、拦截页的文字都从 `frontend/src/config/` 的登记里读（`support/registry.ts`），
“谁能看到什么”的规则在 `support/registry.ts` 里照文档重新写了一遍，不借用前端自己的判断函数——这样前端的判断写错了，用例能发现。
登记本身和原型对不对得上，由并排比对负责。

每个用例还自动盯着：页面有没有抛错、控制台有没有报错、有没有失败的请求。有就算失败（`support/fixtures.ts`）。
现在放过的只有一项：`/favicon.ico` 找不到（前端还没有站点图标）。

## 怎么加用例

1. 在 `tests/` 下新建或者打开一个 `*.spec.ts`。从 `../support/fixtures` 引入 `test` 和 `expect`，不要直接从 `@playwright/test` 引入，否则上面说的自动检查就没有了。
2. 用 `shell.signInAs(...)` 选身份，再 `page.goto(...)`：

   ```ts
   import { expectPath, test } from '../support/fixtures'
   import { pagePath } from '../support/registry'

   test('只读成员进不了“暂停与退出”', async ({ page, shell }) => {
     await shell.signInAs({ portal: 'downstream', role: 'DN_READONLY' })
     await page.goto(pagePath('downstream', 'pause-exit'))
     await expectPath(page, '/403')
   })
   ```

   有哪些端、角色、页面，看 `frontend/src/config/`。`signInAs(null)` 是没登录。
3. 期望值尽量从登记里取（`support/registry.ts` 里有 `pagesOf`、`expectedMenu`、`roleCanEnter` 等）。原型或登记改了，用例跟着变，不用逐个改数字。
4. 找元素优先用看得见的文字和角色（`getByRole`、`getByText`），其次用外壳的类名（`.stp-side`、`.stp-header` 这些是照原型来的，不会随便改）。
5. 跑一遍 `pnpm test <文件>`，再跑 `pnpm typecheck`。

页面的任务做完以后，这个页面的端到端用例也放在 `tests/` 下，一个页面一个文件，文件名用页面的名字。

## 并排比对

`pnpm parity` 把原型的页面和工程的页面放在同一个浏览器、同一个视口（1440×900）里各打开一遍：

1. 原样各截一张图（每个端的首页、菜单最后一项、菜单名称最长的一项，再加“没有厂家资格”时的一对）。
2. 量两边外壳上的每个元素（侧栏、分组标题、菜单项、当前项、页头、面包屑、标题区、页脚等）的位置、宽高、文字和 56 个计算样式，逐项对比。三个端登记的全部页面都量。
3. 把已知的、有意的差异一条一条抹平（只改浏览器里的画面），看每一条造成了哪些不同；全部抹平以后还剩下的，是没有解释的差异。
4. 抹平以后把侧栏、页头、标题区、页脚按像素再比一遍；再比鼠标悬停和两个下拉菜单。

结果在 `out/parity/`（或者 `PARITY_OUT` 指的目录）：

| 文件 | 内容 |
| --- | --- |
| `shell-parity.md` | 差异清单：截图对照、已知的差异（清单一）、没有解释的差异（清单二）、像素比对 |
| `shell-parity.json` | 同样的内容，给程序读 |
| `screenshots/` | 成对的截图，`<页面>.prototype.png` 和 `<页面>.project.png` |
| `pixel-diff/` | 像素有差别的地方的差异图 |
| `data/` | 每个页面量到的全部不同 |

把结果直接生成到别处：`PARITY_OUT=/别的目录 pnpm parity`。

留作验收证据的那一份放在 `docs/dev/acceptance/pages/`（进版本库）。外壳或公共样式改过以后重新生成并提交：`PARITY_OUT=../docs/dev/acceptance/pages pnpm parity`。

### 比对什么时候不通过

没有解释的差异，必须和 `parity/open-differences.ts` 里登记的一模一样：

- 多出一条没登记的 → 不通过。看 `shell-parity.md` 的“清单二”。是前端走样了就改前端；是原型改了外壳，前端跟着改。
- 登记的某一条已经没有了 → 也不通过，把它从 `open-differences.ts` 里删掉。

两个文件的分工：

- `parity/known-differences.ts`：已知的、有意的差异（原型里演示用的开关、示例数据等）。每一条都要有依据。**不能为了让比对通过往里加东西。**
- `parity/open-differences.ts`：已经报上去、还没有结论的差异。每一条都要有人处理，处理完就删。

像素比对里，只有“明显不同”（某个颜色通道差了 32 以上）才算不通过；更轻微的色差如实写在清单里，不拦。

### 页面做出来以后

现在工程的页面内容是占位视图，所以“页面内容”整个算已知的差异。某个页面做完以后，它和原型的对照由那个页面自己的任务负责
（`docs/dev/playbook.md` 里页面任务的完成标准），外壳的比对不用改。

做出来的页面这样登记（第一个是“地区与仓库”，照它的样子做）：

- `support/mock-pages.ts`：把页面的路由名加进去。跑测试时开发服务器只对登记的页面开前端的 mock（`VITE_MOCK`），
  外壳用例走到这个页面才不会去连没有起的后端。要接真实接口时自己设 `VITE_MOCK` 盖掉它。
- `tests/<页面>.spec.ts`：页面的端到端用例（接口走 mock）。
- `parity/content/<端>-<页面>.spec.ts`、`.measure.ts`、`.known.ts`：页面内容和原型的并排比对，办法和外壳的一样
  （逐区块截图、逐元素量、已知差异一条一条抹平、剩下的必须和登记的一模一样、最后按像素比）。
  `playwright test --project=parity-content` 跑它，`pnpm check` 也会跑。结果在 `out/parity/<端>-<页面>/`；
  留作证据的那一份：`PARITY_OUT=../docs/dev/acceptance/pages pnpm exec playwright test --project=parity-content`。

## 对着真实接口跑（联调）

`live/` 下的用例不走 mock：前端用后端会话，接口转给一个已经起好的 `sdp-biz-api`，登录走后端的替身登录页（种子账号见 `deploy/seed-accounts.txt`）。
平时没有这一组，`pnpm check` 不会跑到它；设了 `E2E_LIVE` 才有，而且这时只有这一组：

```bash
# 1. 起 sdp-biz-api（测试环境的应用已经用 deploy/env.sh up-all 起来了的话，跳过这一步，下面的地址用 http://127.0.0.1:8106）
cd backend && export MAVEN_OPTS=-Xmx768m && flock /tmp/sdp-mvn.lock ./mvnw -B -o -pl sdp-biz-api -am package -DskipTests
bash -c 'TZ=Asia/Shanghai SERVER_PORT=19081 SDP_TIDB_ADDRESS=127.0.0.1:4000 SDP_TIDB_PASSWORD=<deploy/env.defaults 里的 TIDB_PW_BIZ> \
  SDP_PORTS_IDENTITY_PROVIDER=stub SDP_PORTS_IDENTITY_STUB_SIGNINGKEY=<deploy/env.defaults 里的同名变量> \
  SDP_NOTIFY_DISPATCHER_SCHEDULING=false SDP_PARAMS_ACTIVATION_ENABLED=false \
  exec java -Xmx256m -jar sdp-biz-api/target/sdp-biz-api-0.1.0-SNAPSHOT.jar'
# 2. 跑
cd e2e && E2E_LIVE=http://127.0.0.1:19081 pnpm exec playwright test --project=live
```

第 1 步里关掉的两个定时线程（通知投递、参数到时间生效）是为了不去动别人正在共用的数据库里测的数据；页面用不到它们。

现在有的：`live/master-region.live.spec.ts`（地区与仓库）。它往业务库写两个名称以 `E2E-T-M1-15-` 开头的标准仓库（放在三沙市），
结束时把还启用着的停用掉；行政区划的同步只做到比对，不生效。后端没有删除仓库的接口，要删干净用应用自己的账号 `sdp_biz`：

```sql
DELETE FROM md_region_change_log WHERE object_type = 'WAREHOUSE'
  AND object_id IN (SELECT CAST(warehouse_id AS CHAR) FROM md_warehouse WHERE name LIKE 'E2E-T-M1-15-%' AND city_code = '460300');
DELETE FROM md_warehouse_alias WHERE city_code = '460300'
  AND warehouse_id IN (SELECT warehouse_id FROM md_warehouse WHERE name LIKE 'E2E-T-M1-15-%' AND city_code = '460300');
DELETE FROM md_warehouse WHERE name LIKE 'E2E-T-M1-15-%' AND city_code = '460300';
```

审计库里每次登录、每次变更各有记录，审计只能追加，删不了。

`live/enterprises.live.spec.ts`（企业管理）。后端没有“新建一家企业”的接口，它用到的四家测试企业（名称以 `E2E-T-M1-19-` 开头，
企业标识 9596001 至 9596004）要先用脚本直接写进业务库，跑完删掉；用例会改这几家的状态、配额、关联关系和准入申请，
所以每跑一次之前都要重新写一遍：

```bash
e2e/live/enterprises.live.sh seed     # 先删再写，用应用自己的账号 sdp_biz，只动企业标识 9596000 至 9599999 的行
cd e2e && E2E_LIVE=http://127.0.0.1:19081 pnpm exec playwright test --project=live enterprises
e2e/live/enterprises.live.sh clean    # 删干净；e2e/live/enterprises.live.sh count 看还剩几行
```

`live/qualification-review.live.spec.ts`（厂家资格审核）。它用到的三家测试企业（企业标识 9675001 至 9675003，名称以 `E2E-T-M1-17-` 开头）
同样先用脚本写进业务库，跑完删掉。这一页起应用时比第 1 步多三件事：

```bash
# 起应用时多加（都用 -D 给）：
#   -Dsdp.enterprise.status-event.redispatch-interval=0      关掉“板块状态变更事件补发”（默认 30 秒一次）
#   -Dsdp.ports.object-storage.provider=stub -Dsdp.ports.object-storage.stub.directory=<目录>   对象存储换成替身并指到自己的目录，两个都要
e2e/live/qualification-review.live.sh objects <目录>   # 先在替身目录里放占位文件
e2e/live/qualification-review.live.sh seed
cd e2e && E2E_LIVE=http://127.0.0.1:19081 pnpm exec playwright test --project=live qualification-review
e2e/live/qualification-review.live.sh clean            # 删干净；count 看还剩几行
```

没有走的一步：“复核通过，资格生效”。测试环境没接企业认证，后端在这一步报 5660；走下去还会建企业档案、购买主体、名录匿名编号，共用库里收拾不干净。

`live/api-access.live.spec.ts`（ERP 接口接入，下游经销端）。这一页的接口在 `sdp-downstream-api` 上，会话和替身登录页在 `sdp-biz-api` 上，
所以要起两个应用；没有设 `DEV_PROXY_DOWNSTREAM` 时这一组整个跳过。预置数据写在种子企业 9200011 上（名称以 `E2E-T-M2-20-` 开头的应用、
申请标识 9680000011 的准入），清理用应用账号 `sdp_biz`：

```bash
# 另起一个 sdp-downstream-api（例如 19089），sdp-biz-api 照第 1 步起（例如 19090，定时任务都关）
e2e/live/api-access.live.sh seed      # 每跑一次之前都要重新执行
cd e2e && E2E_LIVE=http://127.0.0.1:19090 DEV_PROXY_DOWNSTREAM=http://127.0.0.1:19089 pnpm exec playwright test --project=live api-access
e2e/live/api-access.live.sh clean     # 删干净；count 看还剩几行
```

这一页的用例拿到的是后端真的生成的密钥：只在内存里比对，不留截图和录像；从窗口里读走的同时把页面上那一格换成占位的字。
Playwright 给失败用例写的 `test-results/<用例>/error-context.md` 带页面快照，关掉截图、录像、trace 也照写，
别的页面的用例如果把敏感的字显示在页面上要自己照这个办法处理（OQ-319）。

`live/upload-rules.live.spec.ts`（上传条件规则，下游经销端）。和上一个一样要起两个应用（接口在 `sdp-downstream-api` 上，会话和替身登录页在 `sdp-biz-api` 上），
没有设 `DEV_PROXY_DOWNSTREAM` 时整个跳过。不用预置数据，但种子企业 9200011 在规则版本表 `upload_rule_version` 里不能有行：替身登录的账号固定在这家企业上，
用例写的销售规则版本和草稿都在它名下，草稿没有地方做记号，清理是按企业删（应用账号 `sdp_biz`）。后端的 `DownstreamUploadRuleApiTest` 也清这家企业的行，
两边不能同时跑，跑联调时占着 `/tmp/sdp-mvn.lock`：

```bash
e2e/live/upload-rules.live.sh count    # 先看：企业 9200011 不是 0 行就不要跑，先问是谁的
cd e2e && E2E_LIVE=http://127.0.0.1:19091 DEV_PROXY_DOWNSTREAM=http://127.0.0.1:19090 pnpm exec playwright test --project=live upload-rules
e2e/live/upload-rules.live.sh clean    # 删干净，再 count 看一遍
```

九条用例是接着走的（前一条留下的规则是后一条的开头），中间失败了要 clean 以后从头跑。真的后端现在试算一律是“算不了”，用例看的是页面写明“现在算不了”、
一个数都不显示；“算得出来”的样子只在 mock 上看（`tests/upload-rules.spec.ts`）。保存时的变更说明以 `E2E-T-M2-22-` 开头。审计库里每次登录、每次改草稿、
保存、撤销、回滚各一条（审计只能追加，删不了）。

几个页面的联调用例互不相干，可以只跑一个（命令末尾带文件名里的词）；不带就是都跑，这时也要先把各自的 seed 都执行一遍。

`live/master-category.live.spec.ts`（全品类主数据工作台，T-M1-13、T-M1-14）。不用先准备数据。只读的部分期望值是用同一个登录态直接问后端得到的，
只在开头核对一次库里的初始数据（9 个大类 38 个品名、23 个牌号、7 个生产厂家 9 个品牌），别的任务改了这些初始数据以后要跟着改这几个数；
别的线的后端测试临时往品类树里加东西的时候，这几个数会对不上，等它跑完再跑。

往业务库写的是三张主数据变更单：统计维度模板少归属一个大类（存草稿、影响评估、提交复核、撤回、放弃），标准取值表加一个取值
（存草稿、影响评估、放弃），新建方矩管规格合并组（提交复核、撤回、放弃）。提交了的变更原因以 `E2E-T-M1-14-` 开头，生效日期是页面默认的
提交后第 7 日。放弃就是后端把单子删掉，跑完业务库里不剩东西；都不走到复核通过，主数据不变。用例中途失败时自己会把这一轮的单子撤回并放弃，
万一没收干净，用主数据管理员登录在页面“草稿与待复核的变更”里撤回、放弃。分品类披露粒度只看不提交。审计库里每次登录各一条，
变更单的每一步后端也各记一条（审计只能追加，删不了）。

起应用时除了上面两个开关，还要关掉主数据变更的生效任务（`SDP_MASTERDATA_CHANGE_ACTIVATION_ENABLED=false`），免得它去动别人在共用库里测的变更单：

```bash
cd e2e && E2E_LIVE=http://127.0.0.1:19081 pnpm exec playwright test --project=live master-category
```

主数据管理员没有“防反推参数”的查看权限，取分品类披露粒度得 403（业务码 1102），页面写“没有权限查看”。联调用例把任何失败的请求都算用例失败，
这一个是按“方法 路径 状态码”写全了单独放行的（用例里的 `tolerate`），而且要求它真的出现过。

`live/privacy-params.live.spec.ts`（防反推参数，T-M4-15）。提交人是安全审计员（`op_auditor`），复核人是超级管理员（`op_super`），只读的是运营（`op_operator`）。
它**不让任何参数变更生效**，只走这几条路：提交 → 提交人撤回；提交 → 另一个人驳回；提交 → 另一个人复核通过（生效时间在 35 天以后）→
申请撤销 → 另一个人驳回撤销 → 再申请 → 另一个人通过撤销。单项的（k_价调大 1）、一起改两项的（k、最小回补批量）、一起改三项的（k、k_价、最小回补批量）
各走一遍；收紧类关闭提前公告须填原因走“提交 → 撤回”。“复核通过后即生效”、公告已经发出以后的撤销不在真库上走。每条用例走完都核对参数的取值、
修订号、在途的变更和开跑前一样。起应用时三个定时任务都要关（通知投递、参数到时间生效、主数据变更生效）。

生效前撤销只是申请：调了 `…/cancel` 以后变更是“撤销待复核”，要申请人以外的另一个账号调 `…/cancel/approve` 才算撤掉，复核以前仍按原定时间生效。
用例的收尾对待生效的变更就是这样两步，最后核对这一轮写的变更没有在途的（待复核、待生效、撤销待复核）。

写进业务库的是 9 条变更（原因以 `E2E-T-M4-15-` 开头，跑完都是已撤回或已驳回）。每次提交后端给平台人员发一条“参数变更待复核”的通知，每次申请撤销再发一条
“撤销申请待复核”的（企业标识都记 0，幂等键是 `param-review-<变更标识>`、`param-cancel-review-<变更标识>-<申请时刻>`）。
后端没有删除变更的接口，跑完用脚本删（应用自己的账号 `sdp_biz`，只删这些行和它们带出来的通知；还有没撤掉的就不删）：

```bash
e2e/live/privacy-params.live.sh count    # 跑之前看一眼
cd e2e && E2E_LIVE=http://127.0.0.1:19091 pnpm exec playwright test --project=live privacy-params
e2e/live/privacy-params.live.sh clean    # 删干净，并打印删完以后各表还剩几行
```

审计库里每次登录、变更的每一步各有记录（审计只能追加，删不了）。

`live/ns-downstream.live.spec.ts`（非钢材下游准入与申报核对，T-M1-20）。后端没有“替企业提交准入申请”“写核对结果”的运营接口，它用到的六家测试企业
（企业标识 9676001 至 9676006，名称以 `E2E-T-M1-20-` 开头：三份待审核的准入申请、三条待跟进的核对结果）是预置脚本直接写进业务库的。
用例会改它们的状态（退回、暂缓、已提醒、已说明），所以**每跑一次之前都要重新 seed**。规模档的调整**不让它生效**，只走两条路：
提交（生效日期 30 天以后）→ 提交人撤回；提交 → 超级管理员复核通过 → 申请撤销 → 另一个账号驳回 → 再申请 → 另一个账号复核通过撤销
（须复核的变更只调“生效前撤销”不算撤掉，变更还在途；用例最后核对后端没有留下在途的变更，`count` 也单列一行在途的）。
申报核对的两个阈值不提交。起应用时通知投递、参数到时间生效这些定时任务都要关。

```bash
e2e/live/ns-downstream.live.sh seed      # 先删再写，用应用自己的账号 sdp_biz，只动企业标识 9675000 至 9679999 的行
cd e2e && E2E_LIVE=http://127.0.0.1:19088 pnpm exec playwright test --project=live ns-downstream
e2e/live/ns-downstream.live.sh clean     # 删干净（连同原因以 E2E-T-M1-20- 开头的规模档变更，和它们带出来的“待复核”“撤销待复核”通知）；count 看还剩几行
```

没有走的：准入“通过”（测试环境没接企业认证）、“登记意向”和后面的通知（业务库里没有不在受理范围内的大类，造不出这样的申请）、
暂缓以后“放回待审核”成功（加工企业没有纳入，后端拒绝，用例看的就是被拒绝）。预置数据里丁、戊配了画像，己没有画像：
后端以前在要返回的企业都没有画像时报 5001（OQ-361，已经修了），用例对己记录一次说明来核对；“列表这一页的企业都没有画像”在共用库里造不出来，核对不到。
审计库里每次登录、每次查看申请、每次变更各有记录，还有一条“申请撤销的人复核自己的撤销申请，已拒绝”（审计只能追加，删不了）。

## 以后要改的地方

- **登录**：现在靠开发会话。身份桩的登录页接进来以后，`support/fixtures.ts` 里的 `signInAs` 要改成走登录页，用例本身不用动。
  到那时测试要对着起好的应用跑，`playwright.config.ts` 里起开发服务器的那一段也要跟着改。
- **站点图标**：前端加了 `favicon.ico` 以后，把 `support/fixtures.ts` 里 `KNOWN_MISSING` 的那一项删掉。
