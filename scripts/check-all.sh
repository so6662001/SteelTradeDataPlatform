#!/usr/bin/env bash
# 一条命令跑完全部检查。提交前在本机跑，持续集成流水线里跑的也是它。
#
# 用法：scripts/check-all.sh [选项]
#
# 依次跑五步，每一步的输出同时写到 out/check-all/<步骤>.log：
#   repo      仓库结构检查                scripts/check-repo.sh
#   backend   后端：编译、代码规范（Checkstyle）、单元测试、集成测试、架构测试和守卫测试，
#             不含执行计划类的集成测试    cd backend && ./mvnw clean verify -Dsdp.planTests=exclude
#   backend-plan
#             后端：执行计划类的集成测试（类名以 PlanIT 结尾：造数、ANALYZE TABLE、EXPLAIN 核对），
#             接在 backend 后面单独串行跑，这时没有别的测试在打测试环境
#                                         cd backend && ./mvnw test -Dsdp.planTests=only
#             这一步是必跑项，不能单独跳过（--skip backend 才把两步一起跳过）；失败即整体失败。
#             为什么拆开：共用一个 TiDB 时它们和别的测试一起跑会被 8176（内存上限）取消，业务方 2026-12-04 定
#             拆成串行必跑的一步、不调 TiDB 内存（OQ-264、T-M0-10）。清单：cd backend && find . -name '*PlanIT.java'
#   frontend  前端：类型检查、代码规范（ESLint）、单元测试、构建、构建产物检查
#                                         cd frontend && pnpm check
#   e2e       端到端：类型检查、三端外壳的用例、外壳与原型的并排比对
#                                         cd e2e && pnpm check
#
# 选项：
#   --only 步骤[,步骤]   只跑这几步，例如 --only backend 或 --only frontend,e2e（选 backend 就连 backend-plan 一起）
#   --skip 步骤[,步骤]   跳过这几步（backend-plan 不能单独跳过）
#   --skip-e2e           跳过端到端（等于 --skip e2e）
#   --fail-fast          有一步失败就停，后面的步骤记为“未执行”（默认是失败了也接着跑完，一次看全）
#   -h, --help           显示这段说明
#
# 结果：最后打印每一步的结果（通过、失败、跳过、未执行）、耗时和测试数。
#   全部跑了并且全部通过，退出码 0；有一步失败或未执行，退出码 1。
#   跳过的步骤在汇总里写明“跳过”，不算失败，但汇总会提醒这不是一次完整的检查。
#
# 前提：
#   - 后端的集成测试连 deploy/env.sh up 起好的测试环境（真的 TiDB、StarRocks）。环境没起来时脚本开头会说，
#     后端那一步照跑，集成测试会失败并提示，不会跳过。
#   - 端到端用机器上的 Google Chrome，会自己起前端开发服务器（5183）和原型的静态服务（5190），跑完关掉。
#   - 前端和 e2e 的依赖按锁文件安装（pnpm install --frozen-lockfile），已经装好时几乎不花时间。
#
# 环境变量：
#   SDP_MVN_LOCK   Maven 排队用的锁文件，默认 /tmp/sdp-mvn.lock。同一台机器上的 Maven 命令都排这一把锁，
#                  不同时跑；锁被占着时这里会等，等了多久在汇总里写出来
#   MAVEN_OPTS     没设置时用 -Xmx768m
#   PARITY_OUT     并排比对的截图和差异清单放哪，默认 e2e/out/parity
#   E2E_* 见 e2e/README.md
set -u

cd "$(dirname "$0")/.."
ROOT=$(pwd)
LOG_DIR="$ROOT/out/check-all"
ALL_STEPS=(repo backend backend-plan frontend e2e)

declare -A TITLE=(
  [repo]="仓库结构检查"
  [backend]="后端 ./mvnw clean verify（不含执行计划类集成测试）"
  [backend-plan]="后端 执行计划类集成测试（*PlanIT）单独串行跑"
  [frontend]="前端 pnpm check"
  [e2e]="端到端 pnpm check"
)

usage() { sed -n '2,/^set -u$/p' "$0" | sed '$d' | sed 's/^# \{0,1\}//'; }
die() { printf '错误：%s\n' "$1" >&2; exit 2; }

is_step() { local s; for s in "${ALL_STEPS[@]}"; do [ "$s" = "$1" ] && return 0; done; return 1; }

only=""; skip=""; fail_fast=0
while [ $# -gt 0 ]; do
  case "$1" in
    --only) [ $# -ge 2 ] || die "--only 后面要写步骤名"; only="$2"; shift 2 ;;
    --only=*) only="${1#*=}"; shift ;;
    --skip) [ $# -ge 2 ] || die "--skip 后面要写步骤名"; skip="${skip:+$skip,}$2"; shift 2 ;;
    --skip=*) skip="${skip:+$skip,}${1#*=}"; shift ;;
    --skip-e2e) skip="${skip:+$skip,}e2e"; shift ;;
    --fail-fast) fail_fast=1; shift ;;
    -h|--help) usage; exit 0 ;;
    *) die "不认识的参数：$1（scripts/check-all.sh --help 看用法）" ;;
  esac
done

declare -A SELECTED=()
if [ -n "$only" ]; then
  IFS=',' read -r -a names <<<"$only"
  [ "${#names[@]}" -gt 0 ] || die "--only 后面要写步骤名"
  for s in "${names[@]}"; do
    is_step "$s" || die "没有这个步骤：$s（可选：${ALL_STEPS[*]}）"
    SELECTED[$s]=1
    [ "$s" = backend ] && SELECTED[backend-plan]=1
  done
else
  for s in "${ALL_STEPS[@]}"; do SELECTED[$s]=1; done
fi
if [ -n "$skip" ]; then
  IFS=',' read -r -a names <<<"$skip"
  for s in "${names[@]}"; do
    is_step "$s" || die "没有这个步骤：$s（可选：${ALL_STEPS[*]}）"
    [ "$s" = backend-plan ] && die "backend-plan 是必跑项，不能单独跳过；要跳过后端就 --skip backend"
    unset "SELECTED[$s]"
    [ "$s" = backend ] && unset "SELECTED[backend-plan]"
  done
fi

declare -A RESULT=() SECS=() DETAIL=()

fmt_secs() {
  local s=$1
  if [ "$s" -ge 60 ]; then printf '%d 分 %02d 秒' $((s / 60)) $((s % 60)); else printf '%d 秒' "$s"; fi
}

# ---------------------------------------------------------------- 开始前看一眼

# 取一项测试环境的配置，顺序和后端测试取连接信息的顺序一样：环境变量，deploy/.env，deploy/env.defaults。
# 两个文件只读不执行
env_value() {
  local name=$1 f line
  if [ -n "${!name:-}" ]; then printf '%s' "${!name}"; return 0; fi
  for f in deploy/.env deploy/env.defaults; do
    [ -f "$f" ] || continue
    line=$(grep -E "^${name}=" "$f" | tail -n 1) || true
    if [ -n "$line" ]; then
      line=${line#*=}; line=${line%\"}; line=${line#\"}
      printf '%s' "$line"; return 0
    fi
  done
  return 1
}

port_open() { (exec 3<>"/dev/tcp/127.0.0.1/$1") 2>/dev/null; }

ENV_NOTE=""
preflight() {
  local missing=() t
  for t in git; do command -v "$t" >/dev/null 2>&1 || missing+=("$t"); done
  if [ -n "${SELECTED[backend]:-}" ] || [ -n "${SELECTED[backend-plan]:-}" ]; then
    for t in java flock; do command -v "$t" >/dev/null 2>&1 || missing+=("$t"); done
  fi
  if [ -n "${SELECTED[frontend]:-}" ] || [ -n "${SELECTED[e2e]:-}" ]; then
    for t in node pnpm; do command -v "$t" >/dev/null 2>&1 || missing+=("$t"); done
  fi
  [ "${#missing[@]}" -eq 0 ] || die "缺少命令：${missing[*]}"

  if [ -n "${SELECTED[backend]:-}" ] || [ -n "${SELECTED[backend-plan]:-}" ]; then
    local tidb sr down=()
    tidb=$(env_value TIDB_PORT) || tidb=4000
    sr=$(env_value STARROCKS_QUERY_PORT) || sr=9030
    port_open "$tidb" || down+=("TiDB（127.0.0.1:$tidb）")
    port_open "$sr" || down+=("StarRocks（127.0.0.1:$sr）")
    if [ "${#down[@]}" -gt 0 ]; then
      ENV_NOTE="测试环境没起来：连不上 ${down[*]}。后端的集成测试会失败。先运行 deploy/env.sh up"
      printf '注意  %s\n' "$ENV_NOTE"
    else
      printf '测试环境：TiDB（127.0.0.1:%s）和 StarRocks（127.0.0.1:%s）连得上\n' "$tidb" "$sr"
    fi
  fi

  if command -v free >/dev/null 2>&1; then
    local avail
    avail=$(free -m | awk '/^Mem:/ {print $7}')
    printf '可用内存：%s MB\n' "$avail"
    if [ -n "${SELECTED[e2e]:-}" ] && [ "${avail:-0}" -lt 1500 ]; then
      printf '注意  可用内存不到 1500 MB，端到端要起浏览器，可能会慢或者失败\n'
    fi
  fi
}

# ---------------------------------------------------------------- 测试数

# 把一批 JUnit 格式的报告加起来。输出：文件数 用例数 失败数 出错数 跳过数
junit_totals() {
  awk '
    function attr(line, name,   m) {
      if (match(line, "[ \t]" name "=\"[0-9]+\"")) {
        m = substr(line, RSTART, RLENGTH); gsub(/[^0-9]/, "", m); return m + 0
      }
      return 0
    }
    FNR == 1 { files++; seen = 0 }
    !seen && /<testsuite[ \t>]/ {
      seen = 1
      tests += attr($0, "tests"); failures += attr($0, "failures")
      errors += attr($0, "errors"); skipped += attr($0, "skipped")
    }
    END { printf "%d %d %d %d %d\n", files, tests, failures, errors, skipped }
  ' "$@" </dev/null
}

# $1 为 plan 时只算执行计划类（*PlanIT）的报告，否则只算其余的；两步各报各的数，不混在一起
backend_detail() {
  local which=${1:-main} files=()
  if [ "$which" = plan ]; then
    mapfile -t files < <(find backend -path '*/target/surefire-reports/TEST-*PlanIT.xml' 2>/dev/null | sort)
  else
    mapfile -t files < <(find backend -path '*/target/surefire-reports/TEST-*.xml' -not -name 'TEST-*PlanIT.xml' 2>/dev/null | sort)
  fi
  [ "${#files[@]}" -gt 0 ] || { printf '没有找到测试报告'; return; }
  local n t f e s
  read -r n t f e s < <(junit_totals "${files[@]}")
  printf '%d 个测试类，%d 个测试，失败 %d，出错 %d，跳过 %d' "$n" "$t" "$f" "$e" "$s"
}

# Vitest 结尾的汇总行，例如 “Tests  429 passed (429)”
frontend_detail() {
  local line
  line=$(sed 's/\x1b\[[0-9;]*m//g' "$LOG_DIR/frontend.log" 2>/dev/null | grep -E '^[[:space:]]*Tests[[:space:]]' | tail -n 1 | sed -E 's/^[[:space:]]*Tests[[:space:]]+//')
  [ -n "$line" ] && printf '单元测试 %s' "$line" || printf '没有找到单元测试的汇总行'
}

# Playwright 的 JUnit 报告：根元素 <testsuites> 上有总数
e2e_detail() {
  local f=e2e/test-results/junit.xml line
  [ -f "$f" ] && [ "$f" -nt "$LOG_DIR/.e2e-start" ] || { printf '没有找到测试报告'; return; }
  line=$(grep -m 1 '<testsuites' "$f")
  local t fl s e
  t=$(printf '%s' "$line" | sed -nE 's/.*[[:space:]]tests="([0-9]+)".*/\1/p')
  fl=$(printf '%s' "$line" | sed -nE 's/.*[[:space:]]failures="([0-9]+)".*/\1/p')
  s=$(printf '%s' "$line" | sed -nE 's/.*[[:space:]]skipped="([0-9]+)".*/\1/p')
  e=$(printf '%s' "$line" | sed -nE 's/.*[[:space:]]errors="([0-9]+)".*/\1/p')
  printf '%s 个用例，失败 %s，出错 %s，跳过 %s' "${t:-?}" "${fl:-?}" "${e:-?}" "${s:-?}"
}

# ---------------------------------------------------------------- 四个步骤

step_repo() { scripts/check-repo.sh; }

MVN_WAIT=0
# 排着 Maven 的锁跑一条 mvnw 命令；等了多久记到 $1
mvn_locked() {
  local wait_file=$1; shift
  local lock=${SDP_MVN_LOCK:-/tmp/sdp-mvn.lock}
  export MAVEN_OPTS=${MAVEN_OPTS:--Xmx768m}
  (
    cd backend || exit 1
    exec 9>"$lock" || exit 1
    if ! flock -n 9; then
      printf '别的 Maven 命令正占着 %s，排队等它结束……\n' "$lock"
      waited=$SECONDS
      flock 9 || exit 1
      printf '%d' $((SECONDS - waited)) >"$wait_file"
    fi
    ./mvnw -B "$@"
  )
}

step_backend() {
  # 旧报告先删掉：编译就失败的时候，不能把上一次的测试数当成这一次的
  find backend -type d -path '*/target/surefire-reports' -prune -exec rm -rf {} + 2>/dev/null
  mvn_locked "$LOG_DIR/.mvn-wait" clean verify -Dsdp.planTests=exclude
}

# 执行计划类的集成测试，接在 backend 之后单独跑：不 clean（用上一步编好的类），只跑 *PlanIT，一个 JVM 顺着来
step_backend-plan() {
  find backend -path '*/target/surefire-reports/TEST-*PlanIT.xml' -delete 2>/dev/null
  if [ "${RESULT[backend]:-}" = "跳过" ] || [ "${RESULT[backend]:-}" = "未执行" ] || [ -z "${RESULT[backend]:-}" ]; then
    printf '注意  backend 这一步没有跑，这里会先编译再跑执行计划类测试\n'
  fi
  mvn_locked "$LOG_DIR/.mvn-wait-plan" test -Dsdp.planTests=only -Dsurefire.failIfNoSpecifiedTests=false
}

step_frontend() {
  (
    cd frontend || exit 1
    pnpm install --frozen-lockfile --prefer-offline && pnpm check
  )
}

step_e2e() {
  : >"$LOG_DIR/.e2e-start"
  # 端到端要起前端的开发服务器；只跑这一步时前端的依赖可能还没装
  if [ ! -d frontend/node_modules ]; then
    (cd frontend && pnpm install --frozen-lockfile --prefer-offline) || return 1
  fi
  (
    cd e2e || exit 1
    pnpm install --frozen-lockfile --prefer-offline && pnpm check
  )
}

run_step() {
  local step=$1 log="$LOG_DIR/$1.log" started=$SECONDS rc
  printf '\n━━━━ %s：%s ━━━━\n' "$step" "${TITLE[$step]}"
  "step_$step" 2>&1 | tee "$log"
  rc=${PIPESTATUS[0]}
  SECS[$step]=$((SECONDS - started))
  if [ "$rc" -eq 0 ]; then RESULT[$step]="通过"; else RESULT[$step]="失败"; fi
  case "$step" in
    backend)
      DETAIL[$step]=$(backend_detail main)
      if [ -s "$LOG_DIR/.mvn-wait" ]; then
        MVN_WAIT=$(cat "$LOG_DIR/.mvn-wait")
        DETAIL[$step]="${DETAIL[$step]}；其中排队等 Maven 锁 $(fmt_secs "$MVN_WAIT")"
      fi
      ;;
    backend-plan)
      DETAIL[$step]=$(backend_detail plan)
      if [ -s "$LOG_DIR/.mvn-wait-plan" ]; then
        DETAIL[$step]="${DETAIL[$step]}；其中排队等 Maven 锁 $(fmt_secs "$(cat "$LOG_DIR/.mvn-wait-plan")")"
      fi
      ;;
    frontend) DETAIL[$step]=$(frontend_detail) ;;
    e2e) DETAIL[$step]=$(e2e_detail) ;;
    *) DETAIL[$step]="" ;;
  esac
  return "$rc"
}

# ---------------------------------------------------------------- 主流程

[ "${#SELECTED[@]}" -gt 0 ] || die "所有步骤都被跳过了，没有可跑的"

mkdir -p "$LOG_DIR"
rm -f "$LOG_DIR"/*.log "$LOG_DIR"/.mvn-wait "$LOG_DIR"/.mvn-wait-plan "$LOG_DIR"/.e2e-start

printf '全部检查：%s\n' "$(date '+%Y-%m-%d %H:%M:%S')"
printf '代码目录：%s\n' "$ROOT"
preflight

total_started=$SECONDS
failed=0; stopped=0
for step in "${ALL_STEPS[@]}"; do
  if [ -z "${SELECTED[$step]:-}" ]; then RESULT[$step]="跳过"; continue; fi
  if [ "$stopped" -eq 1 ]; then RESULT[$step]="未执行"; continue; fi
  if ! run_step "$step"; then
    failed=1
    [ "$fail_fast" -eq 1 ] && stopped=1
  fi
done

printf '\n━━━━ 汇总 ━━━━\n'
skipped=0; not_run=0
for step in "${ALL_STEPS[@]}"; do
  r=${RESULT[$step]}
  case "$r" in
    跳过) skipped=1; printf '%s  %-8s  %s\n' "$r" "$step" "${TITLE[$step]}" ;;
    未执行) not_run=1; printf '%s  %-8s  %s（前面有步骤失败，加了 --fail-fast）\n' "$r" "$step" "${TITLE[$step]}" ;;
    *)
      printf '%s  %-8s  %s，耗时 %s' "$r" "$step" "${TITLE[$step]}" "$(fmt_secs "${SECS[$step]}")"
      [ -n "${DETAIL[$step]:-}" ] && printf '；%s' "${DETAIL[$step]}"
      printf '\n'
      [ "$r" = "失败" ] && printf '      输出在 %s\n' "out/check-all/$step.log"
      ;;
  esac
done
printf '总耗时 %s\n' "$(fmt_secs $((SECONDS - total_started)))"
[ -n "$ENV_NOTE" ] && printf '注意  %s\n' "$ENV_NOTE"

if [ "$failed" -eq 1 ] || [ "$not_run" -eq 1 ]; then
  printf '结论：有检查没通过\n'
  exit 1
fi
if [ "$skipped" -eq 1 ]; then
  printf '结论：跑了的步骤都通过了；有步骤被跳过，这不是一次完整的检查\n'
else
  printf '结论：全部通过\n'
fi
exit 0
