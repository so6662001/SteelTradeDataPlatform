# 钢贸上下游数据平台

货袋子平台里的“上下游数据板块”：下游企业通过接口上传销售和库存数据，平台聚合后提供给上游生产厂家。三个端：上游厂家端、下游钢贸端、平台运营后台。

后端 Java，前端 Vue 3。数据库分两套：交易库 TiDB，分析库 StarRocks。

## 目录

| 目录 | 内容 |
|---|---|
| `docs/` | 需求文档、PRD、高保真原型、开发文档。`docs/prd/`、`docs/prototype/` 和需求文档是只读的依据 |
| `contracts/` | 页面接口的契约（OpenAPI），前后端共同的依据，约定见 `contracts/README.md` |
| `backend/` | 后端工程 |
| `frontend/` | 前端工程 |
| `deploy/` | 单机测试环境和数据库脚本 |
| `perf/` | 造数工具和压测脚本 |
| `e2e/` | 端到端用例、外壳与原型的并排比对 |
| `scripts/` | 仓库结构检查、一条命令跑完全部检查 |
| `.cursor/rules/` | Cursor 规则，由 `docs/dev/cursor-rules/` 复制而来 |

## 怎么启动

各部分随开发逐步建立，下表写明现在能用的命令。还没有的，标了由哪个任务提供；任务完成时更新这张表。

| 要做什么 | 命令 | 现在能用吗 |
|---|---|---|
| 检查仓库结构和资料是否齐全 | `scripts/check-repo.sh` | 能 |
| 看进度 | `node docs/dev/tools/progress.mjs status` | 能 |
| 启动测试环境（数据库和中间件） | `deploy/env.sh up` | 能。第一次要下载约 14 GB 的镜像 |
| 检查测试环境，打印访问地址和账号 | `deploy/env.sh check` | 能 |
| 停止测试环境（数据保留）／清空重来 | `deploy/env.sh down`／`deploy/env.sh reset` | 能 |
| 启动全部（加六个后端应用和前端） | `deploy/env.sh up-all`；环境已经起着时用 `deploy/env.sh up-apps`，只停应用用 `down-apps` | 能。要 JDK 17、Node.js 22、pnpm（在本机打包再做成镜像）。起来以后打开 `check` 打印的三端地址，点“去登录”，在替身登录页点一个种子账号（清单在 `deploy/seed-accounts.txt`，没有密码，只用于开发和测试）。说明见 `deploy/README.md` |
| 编译后端并跑完后端的全部测试 | `cd backend && ./mvnw verify` | 能。约 2 分钟，含代码规范检查。其中连数据库的测试要先 `deploy/env.sh up` |
| 启动某个后端应用 | `java -jar backend/sdp-biz-api/target/sdp-biz-api-0.1.0-SNAPSHOT.jar`，六个应用和端口见 `backend/README.md` | 能。现在有健康检查、接口文档、替身登录和会话接口，还没有业务接口。有页面接口的三个应用要配身份端口和签名密钥才能启动，见 `backend/README.md`“配置项和环境变量” |
| 运行前端 | `cd frontend && pnpm install --frozen-lockfile && pnpm dev`，然后打开 `http://127.0.0.1:5173`，详见 `frontend/README.md` | 能。现在是三端的外壳、菜单和公共组件，39 个页面都是占位。默认用本机的开发会话，不连后端；要连本机起着的后端，设 `VITE_SESSION_SOURCE=api`，见 `frontend/README.md`“开发时用哪一种” |
| 跑完前端的全部检查 | `cd frontend && pnpm check` | 能。契约检查、生成比对、类型检查、ESLint、测试、生产构建、产物检查，约 1 分钟 |
| 跑端到端用例和并排比对 | `cd e2e && pnpm install --frozen-lockfile && pnpm check`，详见 `e2e/README.md` | 能。用机器上的 Google Chrome，约 3 分半 |
| 一条命令跑完全部检查（提交前跑） | `scripts/check-all.sh`，只跑一部分、跳过端到端等用法见 `scripts/README.md` | 能。仓库结构、后端、前端、端到端，约 7 分钟；要先 `deploy/env.sh up`。持续集成跑的是同一个脚本，配置在 `.github/workflows/check-all.yml`，**还没有在真的流水线上跑过** |

需要的软件：Git；测试环境需要 Docker（带 Compose 插件）和 16 GB 内存，详见 `deploy/README.md`；后端需要 JDK 17 或更新的版本（Maven 不用装，用 `backend/mvnw`）；前端需要 Node.js 22 和 pnpm 10（进度工具 `docs/dev/tools/progress.mjs` 也用 Node.js）；端到端用例需要机器上装有 Google Chrome。

## 进度

```bash
node docs/dev/tools/progress.mjs status      # 总体进度和各里程碑
node docs/dev/tools/progress.mjs next        # 接下来做什么
node docs/dev/tools/progress.mjs task T-M0-01  # 某个任务的每个勾选项
```

进度总览也在 `docs/dev/progress/STATUS.md`，开发日志在 `docs/dev/progress/journal.md`。

## 开发方式

用 Cursor 开发。对 Cursor 说“开始开发”“继续开发”“验收”“联调”“进度”即可，每条指令做什么见 `docs/dev/playbook.md`。开发总则见根目录的 `AGENTS.md`。
