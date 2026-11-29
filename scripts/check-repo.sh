#!/usr/bin/env bash
# 检查仓库的基本结构：资料是否齐全、规则是否已安装、目录是否就位、任务文件是否有效。
# 用法：scripts/check-repo.sh
set -u
cd "$(dirname "$0")/.."

fail=0
ok()   { printf '通过  %s\n' "$1"; }
bad()  { printf '失败  %s\n' "$1"; fail=1; }

count() { find "$1" -maxdepth "${3:-1}" -type f -name "$2" 2>/dev/null | wc -l | tr -d ' '; }

n=$(count docs/prd '*.md')
[ "$n" -eq 10 ] && ok "docs/prd 有 10 个文件" || bad "docs/prd 应有 10 个文件，实际 $n 个"

n=$(count docs/prototype '*.html' 3)
[ "$n" -eq 40 ] && ok "docs/prototype 有 40 个页面" || bad "docs/prototype 应有 40 个页面，实际 $n 个"

[ -d docs/prototype/assets ] && ok "docs/prototype/assets 存在" || bad "缺少 docs/prototype/assets"
[ -f docs/steel-trade-data-platform-requirements.md ] && ok "需求文档存在" || bad "缺少需求文档"

for f in AGENTS.md playbook.md architecture.md performance.md milestones.md tools/progress.mjs; do
  [ -f "docs/dev/$f" ] && ok "docs/dev/$f 存在" || bad "缺少 docs/dev/$f"
done
n=$(count docs/dev/tasks 'M*.md')
[ "$n" -eq 10 ] && ok "docs/dev/tasks 有 10 个里程碑文件" || bad "docs/dev/tasks 应有 10 个文件，实际 $n 个"

for f in docs/dev/cursor-rules/*.mdc; do
  name=$(basename "$f")
  if cmp -s "$f" ".cursor/rules/$name"; then ok ".cursor/rules/$name 与开发文档一致"
  else bad ".cursor/rules/$name 缺失或与 docs/dev/cursor-rules 不一致"; fi
done
for f in .cursor/rules/*.mdc; do
  name=$(basename "$f")
  [ -f "docs/dev/cursor-rules/$name" ] || bad ".cursor/rules/$name 在 docs/dev/cursor-rules 里没有对应文件"
done

[ -f AGENTS.md ] && ok "根目录有 AGENTS.md" || bad "根目录缺少 AGENTS.md"
if [ -f AGENTS.md ] && ! cmp -s AGENTS.md docs/dev/AGENTS.md; then
  printf '提示  根目录的 AGENTS.md 与 docs/dev/AGENTS.md 不一致，请确认是否有意修改\n'
fi

for d in backend frontend deploy perf e2e contracts; do
  [ -d "$d" ] && ok "目录 $d/ 存在" || bad "缺少目录 $d/"
done
[ -f README.md ] && ok "根目录有 README.md" || bad "根目录缺少 README.md"
[ -f .gitignore ] && ok "有 .gitignore" || bad "缺少 .gitignore"
git rev-parse --is-inside-work-tree >/dev/null 2>&1 && ok "是 git 仓库" || bad "不是 git 仓库"

# 后端工程：自带的 Maven 命令能用，每个模块都在父工程里登记了，每个应用都有架构测试
if [ -f backend/pom.xml ]; then
  [ -x backend/mvnw ] && ok "backend/mvnw 可执行" || bad "backend/mvnw 缺失或没有可执行权限"
  for m in backend/sdp-*/; do
    name=$(basename "$m")
    [ -f "$m/pom.xml" ] || { bad "backend/$name 缺少 pom.xml"; continue; }
    grep -q "<module>$name</module>" backend/pom.xml || bad "backend/$name 没有登记到 backend/pom.xml 的 modules"
  done
  for app in sdp-open-gateway sdp-processor sdp-aggregator sdp-upstream-api sdp-downstream-api sdp-biz-api; do
    n=$(find "backend/$app/src/test" -name '*ArchitectureTest.java' 2>/dev/null | wc -l | tr -d ' ')
    [ "$n" -ge 1 ] && ok "backend/$app 有架构测试" || bad "backend/$app 缺少架构测试（守卫测试不能去掉）"
  done
  [ -f backend/config/checkstyle/checkstyle.xml ] && ok "backend 的代码规范检查规则在" || bad "缺少 backend/config/checkstyle/checkstyle.xml"
  n=0
  for f in backend/sdp-common/src/test/java/com/sdp/common/auth/RolePermissionsMatrixTest.java \
           backend/sdp-common/src/test/java/com/sdp/common/audit/QueryAuditShapeTest.java \
           backend/sdp-audit/src/test/java/com/sdp/audit/persistence/audit/AuditAccountGrantIT.java \
           backend/sdp-biz-api/src/test/java/com/sdp/app/biz/BizApiContractTest.java \
           backend/sdp-upstream-api/src/test/java/com/sdp/app/upstream/UpstreamApiContractTest.java \
           backend/sdp-downstream-api/src/test/java/com/sdp/app/downstream/DownstreamApiContractTest.java; do
    [ -f "$f" ] || { bad "backend 缺少守卫 $f（守卫测试不能去掉）"; n=1; }
  done
  [ "$n" -eq 0 ] && ok "backend 的权限矩阵、审计、契约一致性守卫测试都在"
fi

# 前端工程：锁文件已提交，全部检查的命令在，照原型核对的守卫测试和产物检查都在
if [ -f frontend/package.json ]; then
  [ -f frontend/pnpm-lock.yaml ] && ok "frontend 的锁文件已提交" || bad "frontend 缺少 pnpm-lock.yaml"
  grep -q '"check"' frontend/package.json && ok "frontend 有 pnpm check 命令" || bad "frontend/package.json 缺少 check 命令"
  n=0
  for f in frontend/tests/prototype/menus.test.ts frontend/tests/prototype/pages.test.ts frontend/tests/prototype/styles.test.ts \
           frontend/tests/session/dev-session.test.ts frontend/tests/router/guards.test.ts frontend/scripts/check-dist.mjs; do
    [ -f "$f" ] || { bad "frontend 缺少守卫 $f（守卫测试不能去掉）"; n=1; }
  done
  [ "$n" -eq 0 ] && ok "frontend 的守卫测试和产物检查都在"
  n=0
  for f in frontend/scripts/check-contracts.mjs frontend/scripts/gen-api.mjs; do
    [ -f "$f" ] || { bad "frontend 缺少 $f（契约检查和生成不能去掉）"; n=1; }
  done
  grep -q '"check:contracts"' frontend/package.json || { bad "frontend/package.json 缺少 check:contracts 命令"; n=1; }
  grep -q '"check:api"' frontend/package.json || { bad "frontend/package.json 缺少 check:api 命令"; n=1; }
  [ "$n" -eq 0 ] && ok "frontend 的契约检查和生成比对都在"
fi

# 接口契约、端到端、一条命令的全部检查、应用容器、持续集成
if [ -d contracts ]; then
  [ -f contracts/README.md ] && ok "contracts/README.md 存在" || bad "缺少 contracts/README.md"
  n=$(find contracts/openapi -name '*.yaml' 2>/dev/null | wc -l | tr -d ' ')
  [ "$n" -ge 1 ] && ok "contracts/openapi 有 $n 个契约文件" || bad "contracts/openapi 里没有契约文件"
fi
if [ -f e2e/package.json ]; then
  [ -f e2e/pnpm-lock.yaml ] && ok "e2e 的锁文件已提交" || bad "e2e 缺少 pnpm-lock.yaml"
  grep -q '"check"' e2e/package.json && ok "e2e 有 pnpm check 命令" || bad "e2e/package.json 缺少 check 命令"
  [ -f e2e/parity/pages.spec.ts ] && ok "e2e 的外壳与原型并排比对在" || bad "e2e 缺少并排比对 e2e/parity/pages.spec.ts（守卫测试不能去掉）"
fi
if [ -f scripts/check-all.sh ]; then
  [ -x scripts/check-all.sh ] && ok "scripts/check-all.sh 可执行" || bad "scripts/check-all.sh 没有可执行权限"
  [ -f .github/workflows/check-all.yml ] && ok "持续集成配置存在" || bad "缺少 .github/workflows/check-all.yml"
fi
if [ -f deploy/docker-compose.apps.yml ]; then
  [ -f deploy/seed-accounts.txt ] && ok "应用容器的编排和种子账号清单都在" || bad "缺少 deploy/seed-accounts.txt"
fi

while IFS= read -r f; do
  if bash -n "$f" 2>/dev/null; then ok "脚本 $f 语法正确"; else bad "脚本 $f 有语法错误"; fi
  [ -x "$f" ] || bad "脚本 $f 没有可执行权限"
done < <(git ls-files -co --exclude-standard '*.sh')

if out=$(node docs/dev/tools/progress.mjs check 2>&1) && printf '%s' "$out" | grep -q '0 个错误'; then
  ok "任务文件校验通过"
else
  bad "任务文件校验没有通过：node docs/dev/tools/progress.mjs check"
fi

if [ "$fail" -eq 0 ]; then echo "全部通过"; else echo "有失败项"; fi
exit "$fail"
