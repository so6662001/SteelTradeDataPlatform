#!/usr/bin/env bash
# 测试数据生成器的入口（T-M0-13）。造什么、怎么加一个域，见 backend/README.md 的“测试数据生成器”一节。
#
#   deploy/datagen.sh plan [S|M|L]...   只算不写：每一档每个域要造多少行。不连数据库
#   deploy/datagen.sh load S [选项]     往测试环境灌入 S 档现在能造的数据；断了以后原样再执行一次会接着造
#   deploy/datagen.sh clean [选项]      把造数工具造的数据清掉（只清它自己的标识段，种子数据和测试数据不动）
#   deploy/datagen.sh status            库里现在有多少造数的行、断点文件记着什么
#   deploy/datagen.sh seed              环境初始化完以后调用：灌入 S 档；已经灌过就什么都不做。SEED_DATAGEN=0 时跳过
#
# M、L 两档在共用的测试环境上只许 plan：TiKV 的内存上限只有 3 GB，数据一多会被撑爆。
# 确认连的是自己单独的压测环境时，load M、load L 要加 --not-shared-env。
# load、clean 的其他选项（--seed、--as-of、--batch-rows、--threads、--rows-per-second）：deploy/datagen.sh help
#
# 环境变量：
#   SEED_DATAGEN=0          seed 什么都不做。写在 deploy/.env 里；默认是 1
#   DATAGEN_SKIP_BUILD=1    不重新打包，用现有的 jar
#   DATAGEN_JAVA_OPTS       造数工具的 JVM 参数，默认 -Xmx256m -XX:+UseSerialGC
#   MAVEN_ARGS=-o           打包时不联网（Maven 自己认这个变量）
#
# 造数工具在宿主机上运行（要 JDK 17 以上），用业务后台服务的数据库账号 sdp_biz 连交易库，地址和密码取自
# deploy/env.defaults 和 deploy/.env。断点文件在 deploy/.runtime/datagen/ 下。

set -euo pipefail

DEPLOY_DIR="$(cd "$(dirname "$0")" && pwd)"
cd "$DEPLOY_DIR"

# shellcheck source=lib.sh
. ./lib.sh

BACKEND_DIR="$DEPLOY_DIR/../backend"
MODULE=sdp-datagen
# 造数工具自己和它用到的库模块。这些目录里的代码比 jar 新，就重新打包
SOURCE_MODULES=(sdp-common sdp-ports sdp-masterdata sdp-enterprise "$MODULE")
CHECKPOINT_FILE="$DEPLOY_DIR/.runtime/datagen/checkpoint.properties"
NOT_SHARED_FLAG=--not-shared-env

usage() {
  sed -n '2,21p' "$DEPLOY_DIR/datagen.sh" | sed 's/^# \{0,1\}//'
}

# 用法不对，或者被拦住了：退出码 2，和造数工具自己的一样（1 是执行失败）
refuse() { printf '错误：%s\n' "$*" >&2; exit 2; }

# 打好的可执行 jar（spring-boot 重新打包以后的那个；*.jar.original 不是）
jar_path() {
  # 还没有打过包时 target 目录不存在，find 会报错：这不算失败，就是“没有 jar”
  [ -d "$BACKEND_DIR/$MODULE/target" ] || return 0
  find "$BACKEND_DIR/$MODULE/target" -maxdepth 1 -type f -name "$MODULE-*.jar" | sort | head -n 1
}

jar_is_stale() {
  local jar=$1 paths=("$BACKEND_DIR/pom.xml") m
  for m in "${SOURCE_MODULES[@]}"; do
    paths+=("$BACKEND_DIR/$m/pom.xml" "$BACKEND_DIR/$m/src/main")
  done
  [ -n "$(find "${paths[@]}" -newer "$jar" -print -quit 2>/dev/null)" ]
}

# 保证有一个不比代码旧的 jar，把它的路径放进 DATAGEN_JAR
ensure_jar() {
  command -v java >/dev/null 2>&1 \
    || die "这台机器上没有 java。造数工具在宿主机上运行，要 JDK 17 以上。不想灌造数数据，在 deploy/.env 里设 SEED_DATAGEN=0"
  DATAGEN_JAR=$(jar_path)
  if [ "${DATAGEN_SKIP_BUILD:-}" = 1 ]; then
    [ -n "$DATAGEN_JAR" ] || die "backend/$MODULE/target 下没有打好的 jar。去掉 DATAGEN_SKIP_BUILD=1 再执行，会自动打包"
    return 0
  fi
  if [ -n "$DATAGEN_JAR" ] && ! jar_is_stale "$DATAGEN_JAR"; then
    return 0
  fi
  say "造数工具：打包（不跑测试）……"
  # 这台机器上所有的 Maven 命令都排队，一次只跑一个（锁的位置和 deploy/env.sh、scripts/check-all.sh 用的是同一个）
  local lock=${SDP_MVN_LOCK:-/tmp/sdp-mvn.lock} run=()
  if command -v flock >/dev/null 2>&1; then run=(flock "$lock"); fi
  ( cd "$BACKEND_DIR" && MAVEN_OPTS=${MAVEN_OPTS:--Xmx768m} "${run[@]}" \
      ./mvnw -B -q -DskipTests -Dcheckstyle.skip=true package -pl "$MODULE" -am ) \
    || die "造数工具打包失败"
  DATAGEN_JAR=$(jar_path)
  [ -n "$DATAGEN_JAR" ] || die "打包以后 backend/$MODULE/target 下还是没有 jar"
}

# 运行造数工具。密码走环境变量，不出现在命令行里
run_cli() {
  local host=$BIND_ADDR
  [ "$host" != 0.0.0.0 ] || host=127.0.0.1
  local opts=()
  read -r -a opts <<<"${DATAGEN_JAVA_OPTS:--Xmx256m -XX:+UseSerialGC}"
  SDP_TIDB_ADDRESS="$host:$TIDB_PORT" SDP_DATAGEN_BIZ_PASSWORD="$TIDB_PW_BIZ" \
  SDP_DATAGEN_CHECKPOINT="$CHECKPOINT_FILE" \
    java "${opts[@]}" -jar "$DATAGEN_JAR" "$@"
}

# M、L 两档没有加开关就在这里拦住，连包都不打。造数工具自己还会再拦一道
guard_tier() {
  local tier=${1:-} arg
  case $tier in
    S|s) return 0 ;;
    M|m|L|l) ;;
    *) refuse "load 后面要写档位：S、M 或 L" ;;
  esac
  shift
  for arg in "$@"; do
    [ "$arg" != "$NOT_SHARED_FLAG" ] || return 0
  done
  refuse "${tier^^} 档不许灌进共用的测试环境：那里的 TiKV 内存上限只有 3 GB，数据一多就会被撑爆，别人的测试也跟着失败。
      只想看要造多少行：deploy/datagen.sh plan ${tier^^}
      确认连的是自己单独的压测环境，加上 $NOT_SHARED_FLAG 再执行"
}

cmd_seed() {
  if [ "${SEED_DATAGEN:-1}" != 1 ]; then
    say "跳过造数数据（SEED_DATAGEN=${SEED_DATAGEN}）"
    return 0
  fi
  step "测试数据生成器：灌入 S 档（不想要时在 .env 里设 SEED_DATAGEN=0）"
  ensure_jar
  run_cli load S
}

main() {
  local cmd=${1:-}
  case $cmd in
    plan|help)
      ensure_jar
      # 只算不写、看用法：不连数据库，也就不用读测试环境的配置
      java -Xmx128m -XX:+UseSerialGC -jar "$DATAGEN_JAR" "$@"
      ;;
    load)
      shift
      guard_tier "$@"
      load_env
      ensure_jar
      run_cli load "$@"
      ;;
    clean|status)
      load_env
      ensure_jar
      run_cli "$@"
      ;;
    seed)
      [ $# -eq 1 ] || refuse "seed 不带参数"
      load_env
      cmd_seed
      ;;
    ""|-h|--help)
      usage
      ;;
    *)
      usage
      refuse "不认识的命令：$cmd"
      ;;
  esac
}

main "$@"
