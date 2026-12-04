# scripts

| 脚本 | 做什么 |
|---|---|
| `scripts/check-repo.sh` | 检查仓库的基本结构：资料齐不齐、规则装没装、目录在不在、任务文件对不对。几秒钟 |
| `scripts/check-all.sh` | 一条命令跑完全部检查：编译、代码规范、单元测试、集成测试、端到端测试。提交前在本机跑；持续集成流水线跑的也是它 |

## 全部检查：check-all.sh

```bash
deploy/env.sh up          # 先把测试环境起起来（已经起着就不用）
scripts/check-all.sh      # 全部检查
```

依次跑五步：

| 步骤 | 命令 | 里面有什么 |
|---|---|---|
| `repo` | `scripts/check-repo.sh` | 仓库结构 |
| `backend` | `cd backend && ./mvnw clean verify -Dsdp.planTests=exclude` | 编译、代码规范（Checkstyle）、单元测试、集成测试（连测试环境里真的 TiDB、StarRocks）、架构测试和守卫测试；**不含**执行计划类的集成测试 |
| `backend-plan` | `cd backend && ./mvnw test -Dsdp.planTests=only` | 执行计划类的集成测试（类名以 `PlanIT` 结尾：造一批数据、`ANALYZE TABLE`、`EXPLAIN` 核对执行计划），接在 `backend` 后面单独串行跑，这时没有别的测试在打测试环境。必跑项，不能单独跳过，失败即整体失败，汇总里单列它的测试数。拆开的原因：共用一个 TiDB 时它们和别的测试一起跑会被 8176（内存上限）取消；业务方 2026-12-04 定拆成串行必跑的一步，不调 TiDB 内存（OQ-264、T-M0-10）。清单：`cd backend && find . -name '*PlanIT.java'`（2026-12-04 共 21 个类，见 docs/dev/tasks/M0.md T-M0-10 的记录） |
| `frontend` | `cd frontend && pnpm check` | 类型检查、代码规范（ESLint）、单元测试（Vitest）、构建、构建产物检查 |
| `e2e` | `cd e2e && pnpm check` | 类型检查、三端外壳的端到端用例（Playwright）、外壳与原型的并排比对 |

跑完打印汇总：每一步是通过、失败、跳过还是未执行，花了多久，跑了多少个测试。有一步失败，退出码就不是 0。每一步的完整输出在 `out/check-all/<步骤>.log`（不进版本库）。

常用的几种跑法：

```bash
scripts/check-all.sh --skip-e2e               # 不跑端到端，汇总里会写明“跳过”
scripts/check-all.sh --only backend           # 只跑后端（backend 和 backend-plan 两步）
scripts/check-all.sh --only frontend,e2e      # 只跑前端和端到端
scripts/check-all.sh --fail-fast              # 有一步失败就停（默认是接着跑完，一次看全）
scripts/check-all.sh --help                   # 全部选项和环境变量
```

几点说明：

- **测试环境没起来**时，脚本开头和汇总里都会说。后端那一步照跑，集成测试会失败并提示“先运行 deploy/env.sh up”，不会悄悄跳过。
- **后端那一步要排队**。同一台机器上的 Maven 命令都排一把锁（默认 `/tmp/sdp-mvn.lock`，用 `SDP_MVN_LOCK` 改），不同时跑。锁被占着时脚本会等，等了多久写在汇总里。
- **端到端**用机器上的 Google Chrome，自己起前端开发服务器（端口 5183）和原型的静态服务（5190），跑完关掉。换浏览器、换端口见 `e2e/README.md`。
- 前端和 e2e 的依赖按锁文件安装，已经装好时几乎不花时间。
- 加了新的检查，放进对应那一步自己的命令里（后端进 Maven 的构建，前端进 `pnpm check`，端到端进 `e2e` 的 `pnpm check`），不要在 `check-all.sh` 里另写。

## 持续集成

配置在 `.github/workflows/check-all.yml`（GitHub Actions）。它只做四件事：准备环境（JDK 17、Node.js 22、pnpm、浏览器）、`deploy/env.sh up` 起测试环境、调用 `scripts/check-all.sh`、把报告和截图收上来（`out/check-all/`、后端的测试报告、Playwright 的报告、并排比对的截图和差异清单）。合并请求、主分支有新提交、手工触发时运行。

对运行机器的要求写在那个文件的开头：Linux x86-64、Docker 带 Compose 插件、16 GB 内存、约 30 GB 空闲磁盘、4 核。

**这份配置还没有在真的流水线上跑过**，只做过 YAML 语法检查和 `actionlint` 检查。第一次跑要有人盯着，尤其是：机器的内存和磁盘够不够、第一次下载约 14 GB 镜像要多久、机器上有没有 Google Chrome。
