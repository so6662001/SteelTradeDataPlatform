#!/usr/bin/env bash
# 单机测试环境的统一入口。开发也用这一套。说明见 deploy/README.md。
#
#   deploy/env.sh up         启动数据库和中间件，并完成初始化，最后逐项自检（有不通过的以 1 退出）
#   deploy/env.sh start      只做 up 的启动和初始化，不自检。给流水线用：自检另作一步 check，环境起来了自检失败也能看到后面各步的结果
#   deploy/env.sh up-all     up 做的事都做，再把六个后端应用和前端打成容器一起启动
#   deploy/env.sh up-apps    只构建并启动六个后端应用和前端（数据库和中间件要已经在运行，不会动它们）
#   deploy/env.sh down-apps  只停掉并删除六个后端应用和前端的容器
#   deploy/env.sh down       全部停止，数据保留
#   deploy/env.sh reset      清空数据，重新初始化（应用和前端的容器会一并删除，不会自动再起）
#   deploy/env.sh check      逐项检查，打印访问地址和账号
#   deploy/env.sh status     看各容器的状态和内存占用
#   deploy/env.sh logs [容器名]   看日志，例如 deploy/env.sh logs tidb

set -euo pipefail

DEPLOY_DIR="$(cd "$(dirname "$0")" && pwd)"
cd "$DEPLOY_DIR"

INFRA_SERVICES=(pd tikv tidb starrocks redis rocketmq-namesrv rocketmq-broker minio)
ALL_SERVICES=("${INFRA_SERVICES[@]}" xxl-job)
APP_SERVICES=(sdp-open-gateway sdp-processor sdp-aggregator sdp-upstream-api sdp-downstream-api sdp-biz-api)
WEB_SERVICE=frontend
APPS_AND_WEB=("${APP_SERVICES[@]}" "$WEB_SERVICE")
TIDB_DATABASES=(sdp_biz sdp_audit sdp_detail sdp_pool)
TIDB_APP_ACCOUNTS=(sdp_gateway sdp_processor sdp_aggregator sdp_upstream sdp_downstream sdp_biz)

# ---------------------------------------------------------------- 基础
# say、step、die、load_env、preflight、compose、执行 SQL 的函数在 lib.sh 里，和 migrate.sh、starrocks-ddl.sh 共用

# shellcheck source=lib.sh
. ./lib.sh

# 并行开发模式只给直接调用 migrate.sh 的人用，这里一律按正式的规矩迁移和校验
unset SDP_MIGRATE_PARALLEL

# 等某个条件成立。用法：wait_for "说明" 秒数 命令...
wait_for() {
  local what=$1 timeout=$2; shift 2
  local start=$SECONDS
  printf '等待 %s ' "$what"
  until "$@" >/dev/null 2>&1; do
    if (( SECONDS - start >= timeout )); then
      printf ' 超时（%s 秒）\n' "$timeout"
      return 1
    fi
    printf '.'
    sleep 3
  done
  printf ' 好了（%s 秒）\n' "$((SECONDS - start))"
}

# 在容器网络里发 HTTP 请求，返回状态码
http_code() {
  compose exec -T starrocks curl -s -o /dev/null -m 5 -w '%{http_code}' "$1" 2>/dev/null || true
}
# 在容器网络里发 HTTP 请求，返回响应体；加 -i 连响应头一起返回
http_get() {
  compose exec -T starrocks curl -s -m 5 "$@" 2>/dev/null || true
}

# 对象存储镜像里自带的命令行客户端。用法：minio_client ls local/
minio_client() {
  compose exec -T -e MC_HOST_local="http://${MINIO_ROOT_USER}:${MINIO_ROOT_PASSWORD}@127.0.0.1:9000" minio mc "$@"
}

# ---------------------------------------------------------------- 初始化

tidb_answers() { tidb_sql root "$1" -e 'SELECT 1'; }
tidb_up() { tidb_answers "$TIDB_ROOT_PASSWORD" || tidb_answers ''; }

starrocks_answers() { starrocks_sql root "$1" -e 'SHOW BACKENDS\G' | grep -q 'Alive: true'; }
starrocks_up() { starrocks_answers "$STARROCKS_ROOT_PASSWORD" || starrocks_answers ''; }

init_tidb() {
  step "初始化交易库（TiDB）"
  # 新装的 TiDB 管理员没有密码，先设上
  if ! tidb_answers "$TIDB_ROOT_PASSWORD" >/dev/null 2>&1; then
    tidb_sql root '' -e "ALTER USER 'root'@'%' IDENTIFIED BY '${TIDB_ROOT_PASSWORD}'"
    say "已设置管理员密码"
  fi
  local f
  for f in init/tidb/0*.sql; do
    render_sql "$f" | tidb_root
    say "已执行 $f"
  done
}

# 数据库迁移、月分区维护，以及迁移之后的表级授权。
# 迁移和分区维护都在 migrate.sh 里，用 sdp_migrator 账号；全系统只有这一处建表、改表。
migrate_tidb() {
  [ -x ./migrate.sh ] || die "找不到 deploy/migrate.sh，或者它没有可执行权限"
  ./migrate.sh
  step "交易库的表级授权"
  local f
  for f in init/tidb/9*.sql; do
    [ -f "$f" ] || continue
    render_sql "$f" | tidb_root
    say "已执行 $f"
  done
  seed_tidb
  seed_datagen
}

# 造数数据：种子数据之后用测试数据生成器（deploy/datagen.sh seed）灌 S 档，已经灌过就什么都不做。
# 造数工具在宿主机上运行，要 JDK 17 或更新。环境本身只要 Docker 就能起来，所以宿主机没有 JDK 时提示一句然后跳过，
# 不让 up、reset 停在这里；有 JDK 而灌入失败才算失败。不想要造数数据时在 .env 里设 SEED_DATAGEN=0。
seed_datagen() {
  [ "${SEED_DATAGEN:-1}" = 1 ] || { say "跳过造数数据（SEED_DATAGEN=${SEED_DATAGEN}）"; return 0; }
  [ -x ./datagen.sh ] || return 0
  if ! command -v java >/dev/null 2>&1; then
    say "跳过造数数据：这台机器上没有 java（造数工具要 JDK 17 或更新）。装好以后运行 deploy/datagen.sh seed 补灌"
    return 0
  fi
  ./datagen.sh seed || die "测试数据生成器灌 S 档失败。不想要造数数据时在 .env 里设 SEED_DATAGEN=0"
}

# 测试环境的种子数据：登录替身的种子账号所在的那些虚构企业，在业务库里要有对应的行，登录以后页面才对得上。
# 只属于测试环境：种子不是迁移脚本，生产环境的部署不经过这里。脚本可以重复执行，不会冲掉测试时改过的状态。
# 库名取自目录：seed/tidb/ 下的脚本都在业务库 sdp_biz 里执行。不想要种子数据时在 .env 里设 SEED_TEST_DATA=0。
seed_tidb() {
  [ "${SEED_TEST_DATA:-1}" = 1 ] || { say "跳过种子数据（SEED_TEST_DATA=${SEED_TEST_DATA}）"; return 0; }
  compgen -G "seed/tidb/*.sql" >/dev/null || return 0
  step "测试环境的种子数据"
  local f
  for f in seed/tidb/*.sql; do
    tidb_root sdp_biz <"$f" || die "种子脚本 $f 执行失败"
    say "已执行 $f"
  done
}

init_starrocks() {
  step "初始化分析库（StarRocks）"
  if ! starrocks_answers "$STARROCKS_ROOT_PASSWORD" >/dev/null 2>&1; then
    starrocks_sql root '' -e "SET PASSWORD FOR 'root' = PASSWORD('${STARROCKS_ROOT_PASSWORD}')"
    say "已设置管理员密码"
  fi
  # 标记“管理员已有密码”，容器下次启动时据此把密码交给镜像里的自检进程（见 docker-compose.yml）
  compose exec -T starrocks touch /data/deploy/starrocks/fe/meta/.root_password_set
  local f
  for f in init/starrocks/*.sql; do
    render_sql "$f" | starrocks_root
    say "已执行 $f"
  done
  # 建表脚本：按版本号顺序执行，记录已执行到哪个版本
  ./starrocks-ddl.sh apply
}

# 消息队列的主题：broker 不允许发送时自动创建，这里显式建。重复执行不会出错，也不会动已有的消息。
#   SDP_INGEST、SDP_INGEST_SANDBOX：开放接入网关受理的上传数据（正式、沙箱各一个），后面的上传处理任务收
#   SDP_ACCESS_CALL_LOG：网关的调用记录，数据处理服务收下来写进调用日志表（T-M2-02）
# 同一家企业的消息进同一个队列，队列数决定一个主题最多几个消费线程并行；4 是测试环境的取值
MQ_TOPICS=(SDP_INGEST SDP_INGEST_SANDBOX SDP_ACCESS_CALL_LOG)
MQ_TOPIC_QUEUES=4

# 管理工具在消息服务的容器里跑，占的内存算在这个容器的上限里。镜像自带的 mqadmin 脚本把堆写死成 1 GB，
# 消息服务自己占到 590 MB 左右时再起一个就会超过上限，被杀的是消息服务（2026-12-01 遇到过一次）。
# 所以这里不用那个脚本，直接起同一个入口类，堆最多 96 MB。
mq_admin() {
  compose exec -T rocketmq-broker sh -c 'exec java -Xms32m -Xmx96m -XX:+UseSerialGC -XX:TieredStopAtLevel=1 \
    -cp "$ROCKETMQ_HOME/conf:$ROCKETMQ_HOME/lib/*" -Drocketmq.home.dir="$ROCKETMQ_HOME" \
    -Drmq.logback.configurationFile="$ROCKETMQ_HOME/conf/rmq.tools.logback.xml" \
    org.apache.rocketmq.tools.command.MQAdminStartup "$@"' mqadmin "$@" -n rocketmq-namesrv:9876 2>/dev/null
}
mq_broker_registered() { mq_admin clusterList | grep -q 'broker-a'; }
mq_topic_queues() { mq_admin topicRoute -t "$1" | grep -o '"writeQueueNums":[0-9]*' | head -1 | cut -d: -f2; }

init_rocketmq() {
  step "初始化消息队列（RocketMQ）"
  wait_for "消息服务已注册到名称服务" 120 mq_broker_registered \
    || die "RocketMQ 的消息服务没有注册到名称服务。看日志：deploy/env.sh logs rocketmq-namesrv rocketmq-broker"
  local t
  for t in "${MQ_TOPICS[@]}"; do
    mq_admin updateTopic -c sdp-test -t "$t" -r "$MQ_TOPIC_QUEUES" -w "$MQ_TOPIC_QUEUES" >/dev/null \
      || die "建主题 $t 失败"
    say "主题 $t 已就绪（$MQ_TOPIC_QUEUES 个队列）"
  done
}

xxl_job_up() { [[ "$(http_code http://xxl-job:8080/xxl-job-admin/)" =~ ^(200|302)$ ]]; }

# 启动数据库和中间件并完成初始化。up 和 up-all 共用
infra_up() {
  step "启动数据库和中间件"
  compose up -d "${INFRA_SERVICES[@]}"

  wait_for "分析库容器里的客户端可用" 60 compose exec -T starrocks mysql --version \
    || die "分析库的容器没有起来。看日志：deploy/env.sh logs starrocks"
  wait_for "交易库 TiDB 就绪" 240 tidb_up \
    || die "TiDB 没有起来。看日志：deploy/env.sh logs pd tikv tidb"
  wait_for "分析库 StarRocks 就绪" 300 starrocks_up \
    || die "StarRocks 没有起来。看日志：deploy/env.sh logs starrocks"

  init_tidb
  migrate_tidb
  init_starrocks
  init_rocketmq

  step "启动任务调度（XXL-Job）"
  compose up -d xxl-job
  wait_for "XXL-Job 就绪" 180 xxl_job_up \
    || die "XXL-Job 没有起来。看日志：deploy/env.sh logs xxl-job"
}

cmd_up() {
  preflight
  guard_same_checkout up
  infra_up
  cmd_check
}

# 流水线把“起环境”和“自检”分成两步（.github/workflows/check-all.yml）：环境没起来照旧在这里中止，
# 自检失败由 check 那一步报出来，不挡住后面的检查。本机用 up 即可，行为不变。
cmd_start() {
  preflight
  guard_same_checkout start
  infra_up
  say
  say "数据库和中间件已经启动。自检：deploy/env.sh check"
}

cmd_up_all() {
  preflight
  guard_same_checkout up-all
  infra_up
  apps_up
  cmd_check
}

cmd_up_apps() {
  preflight
  { tidb_up && starrocks_up; } >/dev/null 2>&1 \
    || die "数据库没有在运行。先运行 deploy/env.sh up，或者直接用 deploy/env.sh up-all"
  apps_up
  FAILED=0
  check_apps
  print_app_access
  say
  if [ "$FAILED" -eq 0 ]; then
    say "应用和前端已经启动。整套环境的检查：deploy/env.sh check"
  else
    say "有 $FAILED 项没有通过"
    return 1
  fi
}

cmd_down_apps() {
  preflight
  step "停掉并删除六个后端应用和前端的容器（数据库和中间件不动）"
  compose rm --stop --force "${APPS_AND_WEB[@]}"
}

cmd_down() {
  preflight
  guard_same_checkout down
  step "停止（数据保留）"
  compose down
}

cmd_reset() {
  preflight
  guard_same_checkout reset
  local had_apps
  had_apps=$(compose ps -a -q "${APPS_AND_WEB[@]}" 2>/dev/null || true)
  step "清空数据"
  compose down --volumes
  if [ -n "$had_apps" ]; then
    say "六个后端应用和前端的容器已经一并删除。环境重新起来以后，要它们的话再运行：deploy/env.sh up-apps"
  fi
  cmd_up
}

# ---------------------------------------------------------------- 六个后端应用和前端
# 镜像在本机构建：后端用宿主机上打好的 jar，前端用宿主机上构建好的产物，镜像里不编译（做法见 deploy/apps/）。
# 启动、重建只针对这七个服务（--no-deps），不会碰数据库和中间件的容器。

RUNTIME_DIR="$DEPLOY_DIR/.runtime"

# 把 384m、1g 这样的写法换算成 MB
to_mb() {
  case $1 in
    *[gG]) say "$(( ${1%[gG]} * 1024 ))" ;;
    *[mM]) say "${1%[mM]}" ;;
    *) die "看不懂的内存大小：$1（写成 384m 或 1g 这样）" ;;
  esac
}

# 启动之前看一眼内存够不够。应用容器已经在运行时不看（重建它们不会多占内存）
check_free_memory() {
  [ "${APPS_SKIP_MEM_CHECK:-}" != 1 ] || return 0
  [ -r /proc/meminfo ] || return 0
  [ -z "$(compose ps -q "${APP_SERVICES[@]}" 2>/dev/null || true)" ] || return 0
  local need avail
  need=$(( $(to_mb "$MEM_APP") * ${#APP_SERVICES[@]} + $(to_mb "$MEM_WEB") ))
  avail=$(awk '/^MemAvailable:/ { print int($2 / 1024) }' /proc/meminfo)
  if [ "$avail" -lt "$need" ]; then
    die "可用内存只有 ${avail} MB，六个应用和前端的内存上限加起来是 ${need} MB。先关掉别的程序再试。
      确认没有问题也可以跳过这项检查：APPS_SKIP_MEM_CHECK=1 deploy/env.sh up-apps"
  fi
  say "可用内存 ${avail} MB，六个应用和前端的内存上限合计 ${need} MB"
}

# 构建一个镜像。用法：build_image 镜像名 Dockerfile 构建参数 构建目录。构建的输出只在失败时打印
build_image() {
  local image=$1 file=$2 arg=$3 ctx=$4 out
  if ! out=$(docker build -f "$file" --build-arg "$arg" -t "$image" "$ctx" 2>&1); then
    say "$out"
    die "镜像 $image 构建失败"
  fi
  say "已构建 $image"
}

app_jar() {
  local app=$1 jars
  jars=$(find "../backend/$app/target" -maxdepth 1 -type f -name "$app-*.jar" 2>/dev/null)
  [ "$(grep -c . <<<"$jars")" = 1 ] \
    || die "backend/$app/target 下应该正好有一个 $app-*.jar。先打包：cd backend && ./mvnw -DskipTests package"
  say "$jars"
}

build_backend() {
  if [ "${APPS_SKIP_BUILD:-}" = 1 ]; then
    step "后端：不重新打包，用现有的 jar（APPS_SKIP_BUILD=1）"
  else
    step "后端：打包（不跑测试，测试由 scripts/check-all.sh 跑）"
    # 这台机器上所有的 Maven 命令都排队，一次只跑一个（锁的位置和 scripts/check-all.sh 用的是同一个）
    local lock=${SDP_MVN_LOCK:-/tmp/sdp-mvn.lock} run=()
    if command -v flock >/dev/null 2>&1; then run=(flock "$lock"); fi
    ( cd ../backend && MAVEN_OPTS=${MAVEN_OPTS:--Xmx768m} "${run[@]}" ./mvnw -B -q -DskipTests -Dcheckstyle.skip=true package ) \
      || die "后端打包失败"
  fi
  step "后端：构建六个应用的镜像"
  local app ctx
  for app in "${APP_SERVICES[@]}"; do
    ctx="$RUNTIME_DIR/apps/$app"
    rm -rf "$ctx" && mkdir -p "$ctx"
    cp "$(app_jar "$app")" "$ctx/app.jar"
    build_image "sdp-test/$app:$APP_IMAGE_TAG" apps/backend/Dockerfile "JRE_IMAGE=$APP_JRE_IMAGE" "$ctx"
  done
}

build_frontend() {
  local ctx="$RUNTIME_DIR/frontend"
  if [ "${APPS_SKIP_BUILD:-}" = 1 ] && [ -f "$ctx/dist/index.html" ]; then
    step "前端：不重新构建，用上一次的产物（APPS_SKIP_BUILD=1）"
  else
    step "前端：构建（登录入口 $WEB_LOGIN_URL）"
    command -v pnpm >/dev/null 2>&1 || die "没有找到 pnpm。前端的构建要用它，见 frontend/README.md"
    mkdir -p "$ctx"
    # 产物直接生成到构建目录里，不动 frontend/dist（那是 pnpm check 用的）
    (
      cd ../frontend
      [ -d node_modules ] || pnpm install --frozen-lockfile
      VITE_LOGIN_URL="$WEB_LOGIN_URL" pnpm exec vite build --outDir "$ctx/dist" --emptyOutDir --logLevel warn
      node scripts/check-dist.mjs "$ctx/dist"
    ) || die "前端构建失败，或者产物没有通过检查"
  fi
  step "前端：构建镜像"
  cp apps/frontend/default.conf.template apps/frontend/security-headers.conf "$ctx/"
  build_image "sdp-test/frontend:$APP_IMAGE_TAG" apps/frontend/Dockerfile "NGINX_IMAGE=$WEB_NGINX_IMAGE" "$ctx"
}

# 重新构建以后，上一次构建的镜像就没有名字了，白占磁盘。只清理带我们自己标记、又没有名字的镜像
prune_old_images() {
  docker image prune -f --filter "label=sdp.test-env.build=true" >/dev/null 2>&1 || true
}

container_healthy() {
  local id
  id=$(compose ps -q "$1" 2>/dev/null)
  [ -n "$id" ] && [ "$(docker inspect --format '{{.State.Health.Status}}' "$id" 2>/dev/null)" = healthy ]
}

apps_up() {
  check_free_memory
  build_backend
  build_frontend
  step "启动六个后端应用和前端"
  # --no-deps：只动这七个服务。--force-recreate：镜像刚重新构建过，容器要换成新的
  compose up -d --no-deps --force-recreate "${APPS_AND_WEB[@]}"
  wait_apps_healthy 300
  prune_old_images
}

# 等七个容器都通过健康检查。有哪个启动失败（退出了，或者在反复重启）就马上停下来说明，不等到超时：
# 应用缺配置时会一直重启，干等只会白等五分钟
wait_apps_healthy() {
  local timeout=$1 start=$SECONDS svc id state restarts pending
  printf '等待六个后端应用和前端就绪 '
  while :; do
    pending=()
    for svc in "${APPS_AND_WEB[@]}"; do
      container_healthy "$svc" && continue
      id=$(compose ps -a -q "$svc" 2>/dev/null || true)
      state=missing; restarts=0
      if [ -n "$id" ]; then
        read -r state restarts < <(docker inspect --format '{{.State.Status}} {{.RestartCount}}' "$id" 2>/dev/null || echo "missing 0")
      fi
      case "$state" in restarting|exited|dead|missing) restarts=$((restarts + 1)) ;; esac
      if [ "$restarts" -gt 0 ]; then
        printf ' 失败\n'
        say "$svc 启动失败（容器状态 $state）。日志的最后 40 行："
        compose logs --no-log-prefix --tail 40 "$svc" 2>&1 | sed 's/^/    /'
        # 启动失败的应用会一直重启下去，而且往往不止一个（缺的是同一项配置）。七个都停掉；容器还在，日志还能看
        compose stop "${APPS_AND_WEB[@]}" >/dev/null 2>&1 || true
        die "$svc 没有起来。六个后端应用和前端的容器都已经停掉（没有删，日志还能看：deploy/env.sh logs $svc）。改好以后重新运行 deploy/env.sh up-apps"
      fi
      pending+=("$svc")
    done
    if [ "${#pending[@]}" -eq 0 ]; then
      printf ' 好了（%s 秒）\n' "$((SECONDS - start))"
      return 0
    fi
    if (( SECONDS - start >= timeout )); then
      printf ' 超时（%s 秒）\n' "$timeout"
      die "这些还没有就绪：${pending[*]}。看日志：deploy/env.sh logs <名字>"
    fi
    printf '.'
    sleep 3
  done
}

cmd_status() {
  preflight
  compose ps --format 'table {{.Service}}\t{{.State}}\t{{.Status}}'
  say
  local ids
  ids=$(compose ps -q)
  if [ -n "$ids" ]; then
    # shellcheck disable=SC2086
    docker stats --no-stream --format 'table {{.Name}}\t{{.MemUsage}}\t{{.MemPerc}}\t{{.CPUPerc}}' $ids
  fi
}

cmd_logs() {
  preflight
  compose logs --tail "${LOG_LINES:-200}" "$@"
}

# ---------------------------------------------------------------- 检查

FAILED=0
pass() { printf '通过  %s\n' "$1"; }
fail() { printf '失败  %s\n' "$1"; FAILED=$((FAILED + 1)); }
# 用法：expect "说明" 命令...   命令成功算通过
expect() {
  local what=$1; shift
  if "$@" >/dev/null 2>&1; then pass "$what"; else fail "$what"; fi
}
# 用法：expect_not "说明" 命令...   命令失败算通过
expect_not() {
  local what=$1; shift
  if "$@" >/dev/null 2>&1; then fail "$what"; else pass "$what"; fi
}

account_password() {
  case $1 in
    sdp_gateway)    say "$TIDB_PW_GATEWAY" ;;
    sdp_processor)  say "$TIDB_PW_PROCESSOR" ;;
    sdp_aggregator) say "$TIDB_PW_AGGREGATOR" ;;
    sdp_upstream)   say "$TIDB_PW_UPSTREAM" ;;
    sdp_downstream) say "$TIDB_PW_DOWNSTREAM" ;;
    sdp_biz)        say "$TIDB_PW_BIZ" ;;
    *) die "不认识的账号 $1" ;;
  esac
}

# 每个账号在每个库上应有的库级权限，照 docs/dev/architecture.md 第 3.2 节。
# R 查询，W 插入，U 更新，D 删除，- 没有任何权限。表级授权不在这里。
expected_perms() {
  case "$1/$2" in
    sdp_processor/sdp_audit)   say W ;;
    sdp_processor/sdp_detail)  say RWUD ;;
    sdp_aggregator/sdp_biz)    say R ;;
    sdp_aggregator/sdp_audit)  say W ;;
    sdp_aggregator/sdp_detail) say R ;;
    sdp_aggregator/sdp_pool)   say RWUD ;;
    sdp_upstream/sdp_audit)    say W ;;
    sdp_upstream/sdp_pool)     say R ;;
    sdp_downstream/sdp_audit)  say W ;;
    sdp_downstream/sdp_detail) say R ;;
    sdp_biz/sdp_biz)           say RWUD ;;
    sdp_biz/sdp_audit)         say RW ;;
    *)                         say - ;;
  esac
}

check_containers() {
  step "容器"
  local running svc mem id restarts
  running=$(compose ps --status running --services 2>/dev/null || true)
  for svc in "${ALL_SERVICES[@]}"; do
    if ! grep -qx "$svc" <<<"$running"; then
      fail "容器 $svc 在运行"
      continue
    fi
    id=$(compose ps -q "$svc")
    mem=$(docker inspect --format '{{.HostConfig.Memory}}' "$id")
    restarts=$(docker inspect --format '{{.RestartCount}}' "$id")
    if [ "$mem" -le 0 ]; then
      fail "容器 $svc 没有设内存上限"
    elif [ "$restarts" -gt 0 ]; then
      # 多半是内存不够被杀掉，或者启动后崩溃。原因查清以后，down 再 up 可以把计数清零
      fail "容器 $svc 启动以来异常重启了 $restarts 次（看日志：deploy/env.sh logs $svc）"
    else
      pass "容器 $svc 在运行，没有异常重启，内存上限 $((mem / 1024 / 1024)) MB"
    fi
  done

  local images
  images=$(compose config --images)
  if grep -qiE 'mysql|mariadb|percona' <<<"$images"; then
    fail "整套环境里没有 MySQL（镜像清单里出现了 MySQL 一类的镜像）"
  else
    pass "整套环境里没有 MySQL（镜像清单：$(tr '\n' ' ' <<<"$images" | sed 's/@sha256:[0-9a-f]*//g'))"
  fi
  if grep -qE ':latest$|^[^:@]+$' <<<"$images"; then
    fail "镜像都写明了版本号"
  else
    pass "镜像都写明了版本号"
  fi
}

check_tidb() {
  step "交易库（TiDB）"
  if ! tidb_root -e 'SELECT 1' >/dev/null 2>&1; then
    fail "用管理员账号连得上 TiDB"
    return
  fi
  local version
  version=$(tidb_root -N -e 'SELECT VERSION()')
  if [[ $version == *TiDB* ]]; then pass "连上的是 TiDB（$version）"; else fail "连上的是 TiDB（实际是 $version）"; fi

  local dbs db
  dbs=$(tidb_root -N -e 'SHOW DATABASES')
  for db in "${TIDB_DATABASES[@]}" xxl_job; do
    expect "库 $db 存在" grep -qx "$db" <<<"$dbs"
  done

  local stores replicas
  stores=$(tidb_root -N -e 'SELECT COUNT(*) FROM information_schema.TIKV_STORE_STATUS')
  replicas=$(tidb_root -N -e "SHOW CONFIG WHERE type='pd' AND name='replication.max-replicas'" | awk '{print $NF}')
  if [ "$stores" = 1 ] && [ "$replicas" = 1 ]; then
    pass "单机单副本（存储节点 1 个，副本数 1）"
  else
    fail "单机单副本（存储节点 $stores 个，副本数 $replicas）"
  fi

  check_tidb_migration
  check_tidb_accounts
  check_tidb_grants
  check_tidb_worker_lease
}

# 迁移是不是执行到了最新；月分区是不是都提前建好了
check_tidb_migration() {
  local db files applied
  for db in biz audit detail pool; do
    files=$(find "migration/tidb/$db" -maxdepth 1 -type f -name 'V*.sql' 2>/dev/null | wc -l | tr -d ' ')
    [ "$files" != 0 ] || continue
    applied=$(tidb_root -N -e "SELECT CONCAT(COUNT(*), '/', IFNULL(SUM(success), 0)) FROM sdp_${db}.flyway_schema_history WHERE version IS NOT NULL" 2>/dev/null || true)
    if [ "$applied" = "$files/$files" ]; then
      pass "库 sdp_$db 的迁移已执行到最新（$files 个版本，都成功）"
    else
      fail "库 sdp_$db 的迁移已执行到最新（脚本 $files 个，历史表里的 条数/成功数 是 ${applied:-读不到}）"
    fi
  done
  expect "按月分区的表都已提前建好分区（deploy/migrate.sh partitions check）" ./migrate.sh partitions check
  check_seed
}

# 种子账号里有上游或下游身份的企业，在企业表里都要有档案（seed/tidb/ 的种子脚本灌的）
check_seed() {
  [ "${SEED_TEST_DATA:-1}" = 1 ] || { say "跳过  种子数据：SEED_TEST_DATA=${SEED_TEST_DATA}，没有灌"; return 0; }
  [ -f seed/tidb/10-enterprise.sql ] || return 0
  local want have
  want=$(grep -oE '^ +\((92[0-9]{5}), ' seed/tidb/10-enterprise.sql | grep -oE '92[0-9]{5}' | sort -u | wc -l | tr -d ' ')
  have=$(tidb_root -N -e "SELECT COUNT(*) FROM sdp_biz.enterprise WHERE enterprise_id BETWEEN 9200001 AND 9299999" 2>/dev/null || true)
  if [ -n "$have" ] && [ "$want" -gt 0 ] && [ "$have" -ge "$want" ]; then
    pass "种子企业已经在企业表里（脚本里 $want 家，库里 $have 家）"
  else
    fail "种子企业已经在企业表里（脚本里 $want 家，库里 ${have:-读不到} 家）。重新执行：deploy/env.sh up"
  fi
}

# 把 GRANT 语句规范成 “权限,权限 ON 库.表”，权限按字母排序。从标准输入读，每行一条；$1 是账号
normalize_grants() {
  local acct=$1 line privs object
  while IFS= read -r line; do
    line=${line//\`/}
    [[ $line =~ ^[[:space:]]*GRANT[[:space:]]+(.+)[[:space:]]+ON[[:space:]]+([^[:space:]]+)[[:space:]]+TO[[:space:]]+\'${acct}\'@ ]] || continue
    privs=${BASH_REMATCH[1]} object=${BASH_REMATCH[2]}
    [ "$privs" != USAGE ] || continue
    privs=$(tr ',' '\n' <<<"$privs" | tr -d ' ' | LC_ALL=C sort | paste -sd, -)
    say "$privs ON $object"
  done | LC_ALL=C sort
}

# 每个应用账号实际的授权，和授权脚本（02-accounts.sql、90-table-grants.sql）逐条对照。
# 多一条（包括表级的）少一条都算失败。
check_tidb_grants() {
  local acct expected actual
  for acct in "${TIDB_APP_ACCOUNTS[@]}"; do
    expected=$(cat init/tidb/0*.sql init/tidb/9*.sql 2>/dev/null | normalize_grants "$acct")
    actual=$(tidb_root -N -e "SHOW GRANTS FOR '${acct}'@'%'" 2>/dev/null | normalize_grants "$acct")
    if [ "$expected" = "$actual" ]; then
      pass "账号 $acct 的授权与授权脚本逐条一致（$(grep -c . <<<"$expected" || true) 条，含表级授权）"
    else
      fail "账号 $acct 的授权与授权脚本不一致。多出来或缺少的：$(diff <(say "$expected") <(say "$actual") | grep '^[<>]' | tr '\n' ' ')"
    fi
  done
}

# 表级授权实测：六个应用账号都能查询、占用、续租机器号租约表；除了对业务库有库级权限的 sdp_biz，都不能删。
# 探测用负数的机器号，应用只用 0 到 1023。
check_tidb_worker_lease() {
  local acct i=0 seed="DELETE FROM sdp_biz.sys_worker_lease WHERE worker_id < 0;"
  seed+="INSERT INTO sdp_biz.sys_worker_lease VALUES (-100, '_env_check', '_env_check', NOW(3), 0, NOW(3));"
  for acct in "${TIDB_APP_ACCOUNTS[@]}"; do
    i=$((i + 1))
    seed+="INSERT INTO sdp_biz.sys_worker_lease VALUES (-$((200 + i)), '_env_check', '${acct}', NOW(3), 0, NOW(3));"
  done
  if ! tidb_root -e "$seed" >/dev/null 2>&1; then
    fail "机器号租约表 sdp_biz.sys_worker_lease 存在（迁移建的）"
    return
  fi
  local read_ok="" sql
  i=0
  for acct in "${TIDB_APP_ACCOUNTS[@]}"; do
    i=$((i + 1))
    sql="SELECT CONCAT('R:${acct}') FROM sdp_biz.sys_worker_lease WHERE worker_id = -100;"
    sql+="INSERT INTO sdp_biz.sys_worker_lease VALUES (-$i, '_env_check', '${acct}', NOW(3), 0, NOW(3));"
    sql+="UPDATE sdp_biz.sys_worker_lease SET last_ts_ms = 1 WHERE worker_id = -$i;"
    sql+="DELETE FROM sdp_biz.sys_worker_lease WHERE worker_id = -$((200 + i));"
    read_ok+=$(tidb_sql "$acct" "$(account_password "$acct")" -N --force <<<"$sql" 2>/dev/null || true)
    read_ok+=$'\n'
  done
  local facts
  facts=$(tidb_root -N -e "
    SELECT CONCAT('W:', app_name) FROM sdp_biz.sys_worker_lease WHERE worker_id BETWEEN -99 AND -1;
    SELECT CONCAT('U:', app_name) FROM sdp_biz.sys_worker_lease WHERE worker_id BETWEEN -99 AND -1 AND last_ts_ms = 1;
    SELECT CONCAT('KEPT:', app_name) FROM sdp_biz.sys_worker_lease WHERE worker_id < -200;")
  tidb_root -e "DELETE FROM sdp_biz.sys_worker_lease WHERE worker_id < 0" >/dev/null 2>&1 || true
  local actual expected
  for acct in "${TIDB_APP_ACCOUNTS[@]}"; do
    actual=""
    grep -qx "R:${acct}" <<<"$read_ok" && actual+=R
    grep -qx "W:${acct}" <<<"$facts" && actual+=W
    grep -qx "U:${acct}" <<<"$facts" && actual+=U
    grep -qx "KEPT:${acct}" <<<"$facts" || actual+=D
    expected=RWU
    [ "$acct" != sdp_biz ] || expected=RWUD
    if [ "$actual" = "$expected" ]; then
      pass "表级授权：账号 $acct 对机器号租约表的权限是 $actual"
    else
      fail "表级授权：账号 $acct 对机器号租约表的权限是 ${actual:--}，应为 $expected"
    fi
  done
}

# 真的用每个账号去读、写、改、删每个库里的探测表，再用管理员核对结果，跟第 3.2 节的清单逐格对照。
# 说明：改和删的语句带 WHERE，数据库要求同时有查询权限；清单里有 U、D 的格子都有 R，所以不影响判断。
check_tidb_accounts() {
  local db acct sql seed="" cleanup=""
  for db in "${TIDB_DATABASES[@]}"; do
    seed+="DROP TABLE IF EXISTS ${db}._env_check_w, ${db}._env_check_d;"
    seed+="CREATE TABLE ${db}._env_check_w (who VARCHAR(64) PRIMARY KEY, v INT NOT NULL);"
    seed+="CREATE TABLE ${db}._env_check_d (who VARCHAR(64) PRIMARY KEY);"
    seed+="INSERT INTO ${db}._env_check_w VALUES ('seed', 0);"
    seed+="DROP TABLE IF EXISTS ${db}._env_check_ddl;"
    seed+="CREATE TABLE ${db}._env_check_ddl (id INT PRIMARY KEY);"
    cleanup+="DROP TABLE IF EXISTS ${db}._env_check_w, ${db}._env_check_d, ${db}._env_check_ddl;"
    for acct in "${TIDB_APP_ACCOUNTS[@]}"; do
      seed+="INSERT INTO ${db}._env_check_w VALUES ('${acct}-u', 0);"
      seed+="INSERT INTO ${db}._env_check_d VALUES ('${acct}');"
      # 建表、改表、删表的探测：每个账号一张专门给它删的表
      seed+="DROP TABLE IF EXISTS ${db}._env_check_new_${acct}, ${db}._env_check_drop_${acct};"
      seed+="CREATE TABLE ${db}._env_check_drop_${acct} (id INT PRIMARY KEY);"
      cleanup+="DROP TABLE IF EXISTS ${db}._env_check_new_${acct}, ${db}._env_check_drop_${acct};"
    done
  done
  if ! tidb_root -e "$seed" >/dev/null 2>&1; then
    fail "建立账号权限的探测表"
    return
  fi

  local read_ok=""
  for acct in "${TIDB_APP_ACCOUNTS[@]}"; do
    sql=""
    for db in "${TIDB_DATABASES[@]}"; do
      sql+="SELECT CONCAT('R:${acct}:${db}') FROM ${db}._env_check_w WHERE who = 'seed';"
      sql+="INSERT INTO ${db}._env_check_w VALUES ('${acct}-w', 0);"
      sql+="UPDATE ${db}._env_check_w SET v = 1 WHERE who = '${acct}-u';"
      sql+="DELETE FROM ${db}._env_check_d WHERE who = '${acct}';"
      sql+="CREATE TABLE ${db}._env_check_new_${acct} (id INT PRIMARY KEY);"
      sql+="ALTER TABLE ${db}._env_check_ddl ADD COLUMN c_${acct} INT;"
      sql+="CREATE INDEX i_${acct} ON ${db}._env_check_w (v);"
      sql+="DROP TABLE ${db}._env_check_drop_${acct};"
    done
    if ! tidb_sql "$acct" "$(account_password "$acct")" -e 'SELECT 1' >/dev/null 2>&1; then
      fail "账号 $acct 能登录"
      continue
    fi
    # --force：一条语句被拒绝以后接着执行后面的。它只对从标准输入读的 SQL 起作用，对 -e 不起作用
    read_ok+=$(tidb_sql "$acct" "$(account_password "$acct")" -N --force <<<"$sql" 2>/dev/null || true)
    read_ok+=$'\n'
  done

  local facts=""
  for db in "${TIDB_DATABASES[@]}"; do
    facts+=$(tidb_root -N -e "
      SELECT CONCAT('W:', SUBSTRING_INDEX(who, '-w', 1), ':${db}') FROM ${db}._env_check_w WHERE who LIKE '%-w';
      SELECT CONCAT('U:', SUBSTRING_INDEX(who, '-u', 1), ':${db}') FROM ${db}._env_check_w WHERE who LIKE '%-u' AND v = 1;
      SELECT CONCAT('KEPT:', who, ':${db}') FROM ${db}._env_check_d;")
    facts+=$'\n'
  done
  # 建表、改表、建索引、删表有没有成功：看探测留下的痕迹
  local ddl_facts
  ddl_facts=$(tidb_root -N -e "
    SELECT CONCAT('DDL:', SUBSTRING(table_name, 16), ':建表') FROM information_schema.tables
      WHERE table_schema LIKE 'sdp\\_%' AND table_name LIKE '\\_env\\_check\\_new\\_%';
    SELECT CONCAT('DDL:', SUBSTRING(column_name, 3), ':改表') FROM information_schema.columns
      WHERE table_schema LIKE 'sdp\\_%' AND table_name = '_env_check_ddl' AND column_name LIKE 'c\\_%';
    SELECT CONCAT('DDL:', SUBSTRING(index_name, 3), ':建索引') FROM information_schema.statistics
      WHERE table_schema LIKE 'sdp\\_%' AND table_name = '_env_check_w' AND index_name LIKE 'i\\_%';
    SELECT CONCAT('DROPKEPT:', SUBSTRING(table_name, 17), ':', table_schema) FROM information_schema.tables
      WHERE table_schema LIKE 'sdp\\_%' AND table_name LIKE '\\_env\\_check\\_drop\\_%';" 2>/dev/null || true)
  # 查询权限的两个绕过口（T-M0-02 验收发现，上游 pingcap/tidb#71495）：一列都不引用的查询、列只出现在 GROUP BY 里的查询。
  # 没有授权的账号对别的库的表发这两种语句都应当被拒（错误 1142）。探测表还在，趁删表前用它试。
  # 两条都在拿不到授权的那一格里试：sdp_upstream 对明细库是“-”。
  local bypass_count bypass_group
  bypass_count=$(tidb_sql sdp_upstream "$TIDB_PW_UPSTREAM" -N -e 'SELECT COUNT(*) FROM sdp_detail._env_check_w' 2>/dev/null || true)
  bypass_group=$(tidb_sql sdp_upstream "$TIDB_PW_UPSTREAM" -N -e "SELECT COUNT(*) FROM sdp_detail._env_check_w GROUP BY (who = 'seed')" 2>/dev/null || true)
  tidb_root -e "$cleanup" >/dev/null 2>&1 || true

  local op actual expected line wrong
  for acct in "${TIDB_APP_ACCOUNTS[@]}"; do
    line="" wrong=0
    for db in "${TIDB_DATABASES[@]}"; do
      actual=""
      grep -qx "R:${acct}:${db}" <<<"$read_ok" && actual+=R
      grep -qx "W:${acct}:${db}" <<<"$facts" && actual+=W
      grep -qx "U:${acct}:${db}" <<<"$facts" && actual+=U
      grep -qx "KEPT:${acct}:${db}" <<<"$facts" || actual+=D
      [ -n "$actual" ] || actual=-
      expected=$(expected_perms "$acct" "$db")
      line+="${db#sdp_}=${actual} "
      if [ "$actual" != "$expected" ]; then
        wrong=1
        line+="(应为 ${expected}) "
      fi
    done
    if [ "$wrong" = 0 ]; then pass "账号 $acct 的库级权限与清单一致：$line"; else fail "账号 $acct 的库级权限与清单不一致：$line"; fi
  done

  # 应用账号都不能建表、改表、建索引、删表。这些事只有迁移账号能做
  local could
  for acct in "${TIDB_APP_ACCOUNTS[@]}"; do
    could=$(grep "^DDL:${acct}:" <<<"$ddl_facts" | cut -d: -f3 | sort -u | tr '\n' ' ' || true)
    for db in "${TIDB_DATABASES[@]}"; do
      grep -qx "DROPKEPT:${acct}:${db}" <<<"$ddl_facts" || could+="删表(${db}) "
    done
    if [ -z "$could" ]; then
      pass "账号 $acct 在四个库里都不能建表、改表、建索引、删表"
    else
      fail "账号 $acct 不应该有建表改表的权限，但它能：$could"
    fi
  done

  # 三条必须卡住的边界，单独再列一遍，方便一眼看到
  op=$(tidb_sql sdp_upstream "$TIDB_PW_UPSTREAM" -N -e 'SHOW DATABASES' 2>/dev/null || true)
  expect_not "边界：上游查询服务的账号看不到明细库" grep -qx sdp_detail <<<"$op"
  op=$(tidb_sql sdp_biz "$TIDB_PW_BIZ" -N -e 'SHOW DATABASES' 2>/dev/null || true)
  expect_not "边界：业务服务（含渠道带动）的账号看不到明细库" grep -qx sdp_detail <<<"$op"
  expect_not "边界：业务服务（含渠道带动）的账号看不到数据池结果库" grep -qx sdp_pool <<<"$op"

  # 上面两个绕过口的结论。放行时把数出来的值也打出来，方便对照
  if [ -z "$bypass_count" ]; then
    pass "边界：没有授权的账号数不出别的库的表有多少行（SELECT COUNT(*) 被拒）"
  else
    fail "边界：没有授权的账号数出了别的库的表有多少行（SELECT COUNT(*) 放行，得到 ${bypass_count//$'\n'/ }）。TiDB 的查询权限检查有洞，见 deploy/README.md“账号”一节、OQ-064"
  fi
  if [ -z "$bypass_group" ]; then
    pass "边界：没有授权的账号不能用 GROUP BY (列 = 值) 探别的库的表的内容（被拒）"
  else
    fail "边界：没有授权的账号用 GROUP BY (列 = 值) 探出了别的库的表的内容（放行，得到 ${bypass_group//$'\n'/ }）。TiDB 的查询权限检查有洞，见 deploy/README.md“账号”一节、OQ-064"
  fi
}

# 往探测表导入一行。走容器里的导入代理端口，应用导入数据走的也是这个端口
stream_load() {
  local user=$1 password=$2 row=$3
  compose exec -T starrocks curl -s -m 20 --location-trusted -u "$user:$password" \
    -H 'Expect: 100-continue' -H "label: env-check-$user-$(date +%s)-$RANDOM" -H 'column_separator: ,' \
    -X PUT -d "$row" http://127.0.0.1:8080/api/sdp_fact/_env_check/_stream_load | grep -q '"Status": "Success"'
}

check_starrocks() {
  step "分析库（StarRocks）"
  if ! starrocks_root -e 'SELECT 1' >/dev/null 2>&1; then
    fail "用管理员账号连得上 StarRocks"
    return
  fi
  local version backends
  version=$(starrocks_root -N -e 'SELECT current_version()')
  pass "连上的是 StarRocks（$version）"
  backends=$(starrocks_root -e 'SHOW BACKENDS\G' | grep -c 'Alive: true' || true)
  if [ "$backends" = 1 ]; then pass "单机单副本（计算存储节点 1 个，在线）"; else fail "单机单副本（在线的计算存储节点 $backends 个）"; fi
  expect "库 sdp_fact 存在" grep -qx sdp_fact <<<"$(starrocks_root -N -e 'SHOW DATABASES')"

  # 探测表是在授权之后才建的，顺带验证了授权对以后新建的表也生效
  if ! starrocks_root -e "
      DROP TABLE IF EXISTS sdp_fact._env_check;
      CREATE TABLE sdp_fact._env_check (id INT, v INT) DUPLICATE KEY(id)
        DISTRIBUTED BY HASH(id) BUCKETS 1 PROPERTIES ('replication_num' = '1');
      INSERT INTO sdp_fact._env_check VALUES (1, 0);" >/dev/null 2>&1; then
    fail "建立账号权限的探测表"
    return
  fi
  local w=(starrocks_sql sdp_fact_writer "$STARROCKS_PW_FACT_WRITER") r=(starrocks_sql sdp_fact_reader "$STARROCKS_PW_FACT_READER")
  expect     "账号 sdp_fact_writer 能查询事实库" "${w[@]}" -e 'SELECT * FROM sdp_fact._env_check'
  expect     "账号 sdp_fact_writer 能写入事实库" "${w[@]}" -e 'INSERT INTO sdp_fact._env_check VALUES (2, 0)'
  expect_not "账号 sdp_fact_writer 不能建表"     "${w[@]}" -e "CREATE TABLE sdp_fact._env_check2 (id INT) DISTRIBUTED BY HASH(id) BUCKETS 1 PROPERTIES ('replication_num' = '1')"
  expect_not "账号 sdp_fact_writer 不能删表"     "${w[@]}" -e 'DROP TABLE sdp_fact._env_check'
  expect     "账号 sdp_fact_writer 能导入（Stream Load）" stream_load sdp_fact_writer "$STARROCKS_PW_FACT_WRITER" '9,0'
  expect     "账号 sdp_fact_reader 能查询事实库" "${r[@]}" -e 'SELECT * FROM sdp_fact._env_check'
  expect_not "账号 sdp_fact_reader 不能导入（Stream Load）" stream_load sdp_fact_reader "$STARROCKS_PW_FACT_READER" '8,0'
  expect_not "账号 sdp_fact_reader 不能写入事实库" "${r[@]}" -e 'INSERT INTO sdp_fact._env_check VALUES (3, 0)'
  expect_not "账号 sdp_fact_reader 不能删表"     "${r[@]}" -e 'DROP TABLE sdp_fact._env_check'
  local acct
  for acct in "${TIDB_APP_ACCOUNTS[@]}"; do
    if starrocks_sql "$acct" "$(account_password "$acct")" -e 'SELECT 1' >/dev/null 2>&1; then
      fail "交易库的账号 $acct 登录不了分析库"
      return
    fi
  done
  pass "交易库的六个账号都登录不了分析库"
  expect "分析库的建表脚本已执行到最新，已执行的脚本没有被改动（deploy/starrocks-ddl.sh status）" ./starrocks-ddl.sh status
  local catalogs
  catalogs=$(starrocks_root -N -e 'SHOW CATALOGS' | awk '{print $1}' | grep -vx default_catalog || true)
  if [ -z "$catalogs" ]; then pass "分析库里没有外部目录"; else fail "分析库里没有外部目录（发现：$catalogs）"; fi
  starrocks_root -e 'DROP TABLE IF EXISTS sdp_fact._env_check FORCE; DROP TABLE IF EXISTS sdp_fact._env_check2 FORCE' >/dev/null 2>&1 || true
}

check_middleware() {
  step "中间件"
  expect "Redis 可用（带密码）" bash -c "docker compose -f docker-compose.yml exec -T -e REDISCLI_AUTH='$REDIS_PASSWORD' redis redis-cli ping | grep -q PONG"
  expect_not "Redis 不带密码连不上" bash -c "docker compose -f docker-compose.yml exec -T redis redis-cli ping | grep -q PONG"

  local cluster
  cluster=$(mq_admin clusterList || true)
  expect "RocketMQ 的消息服务已注册到名称服务" grep -q 'broker-a' <<<"$cluster"
  expect "RocketMQ 的代理端口在监听" bash -c "exec 3<>/dev/tcp/${BIND_ADDR/0.0.0.0/127.0.0.1}/${ROCKETMQ_PROXY_PORT}"
  local t queues
  for t in "${MQ_TOPICS[@]}"; do
    queues=$(mq_topic_queues "$t" || true)
    if [ "$queues" = "$MQ_TOPIC_QUEUES" ]; then pass "消息队列的主题 $t 已建（$MQ_TOPIC_QUEUES 个队列）"
    else fail "消息队列的主题 $t 已建（$MQ_TOPIC_QUEUES 个队列）。实际：${queues:-没有这个主题}。补建：deploy/env.sh up"; fi
  done

  if [ "$(http_code http://minio:9000/minio/health/live)" = 200 ]; then pass "对象存储在运行"; else fail "对象存储在运行"; fi
  expect "对象存储的 S3 接口可用（带密钥）" minio_client ls local/
  local s3
  s3=$(http_code http://minio:9000/)
  if [ "$s3" = 403 ]; then pass "对象存储不带密钥访问被拒绝"; else fail "对象存储不带密钥访问被拒绝，返回 $s3"; fi

  if xxl_job_up; then pass "XXL-Job 的管理页面可以访问"; else fail "XXL-Job 的管理页面可以访问"; fi
  local lock
  lock=$(tidb_sql xxl_job "$TIDB_PW_XXL_JOB" -N -e "SELECT COUNT(*) FROM xxl_job.xxl_job_lock WHERE lock_name = 'schedule_lock'" 2>/dev/null || true)
  if [ "$lock" = 1 ]; then pass "XXL-Job 的调度库在 TiDB 上（xxl_job 库）"; else fail "XXL-Job 的调度库在 TiDB 上（xxl_job 库）"; fi
}

# ---------------------------------------------------------------- 检查：六个后端应用和前端

app_port() {
  case $1 in
    sdp-open-gateway)   say 8101 ;;
    sdp-processor)      say 8102 ;;
    sdp-aggregator)     say 8103 ;;
    sdp-upstream-api)   say 8104 ;;
    sdp-downstream-api) say 8105 ;;
    sdp-biz-api)        say 8106 ;;
    *) die "不认识的应用 $1" ;;
  esac
}
app_host_port() {
  case $1 in
    sdp-open-gateway)   say "$APP_PORT_GATEWAY" ;;
    sdp-processor)      say "$APP_PORT_PROCESSOR" ;;
    sdp-aggregator)     say "$APP_PORT_AGGREGATOR" ;;
    sdp-upstream-api)   say "$APP_PORT_UPSTREAM" ;;
    sdp-downstream-api) say "$APP_PORT_DOWNSTREAM" ;;
    sdp-biz-api)        say "$APP_PORT_BIZ" ;;
    *) die "不认识的应用 $1" ;;
  esac
}

apps_exist() { [ -n "$(compose ps -a -q "${APPS_AND_WEB[@]}" 2>/dev/null || true)" ]; }

# 经前端容器请求一个后端上不存在的地址，核对两件事：请求转给了该转的那个应用（看前端容器日志里记的后端端口）；
# 应答是接口的统一格式（有 code）。应答的 code 是多少不在这里判断：没有这个地址是 2101，以后加了登录也可能是别的。
check_proxy() {
  local prefix=$1 app=$2 tag path body code upstream id
  tag="_env_check_${RANDOM}${RANDOM}"
  path="${prefix}${tag}"
  body=$(http_get "http://frontend:8080${path}")
  code=$(sed -n 's/.*"code"[[:space:]]*:[[:space:]]*\([0-9][0-9]*\).*/\1/p' <<<"$body" | head -1)
  id=$(compose ps -q "$WEB_SERVICE")
  upstream=$(docker logs --since 60s "$id" 2>&1 | grep -F "$tag" | sed -n 's/.* upstream=\([^ ]*\) .*/\1/p' | tail -1)
  if [ -n "$code" ] && [ "${upstream##*:}" = "$(app_port "$app")" ]; then
    pass "前端把 ${prefix} 开头的请求原样转给了 ${app}（后端 ${upstream}，应答是统一格式，code=${code}）"
  else
    fail "前端把 ${prefix} 开头的请求原样转给 ${app}（实际转给了 ${upstream:-没有转发}，应答：${body:0:120}）"
  fi
}

check_apps() {
  step "六个后端应用和前端"
  if ! apps_exist; then
    say "跳过  六个后端应用和前端的容器没有启动，这一组不检查。要启动：deploy/env.sh up-apps（或者 up-all）"
    return 0
  fi
  local svc id state health mem restarts oom port
  for svc in "${APPS_AND_WEB[@]}"; do
    id=$(compose ps -a -q "$svc" 2>/dev/null || true)
    if [ -z "$id" ]; then
      fail "容器 $svc 在运行"
      continue
    fi
    state=$(docker inspect --format '{{.State.Status}}' "$id")
    health=$(docker inspect --format '{{if .State.Health}}{{.State.Health.Status}}{{else}}没有健康检查{{end}}' "$id")
    mem=$(docker inspect --format '{{.HostConfig.Memory}}' "$id")
    restarts=$(docker inspect --format '{{.RestartCount}}' "$id")
    oom=$(docker inspect --format '{{.State.OOMKilled}}' "$id")
    if [ "$state" != running ] || [ "$health" != healthy ]; then
      fail "容器 $svc 在运行并且健康（状态 $state，健康检查 $health。看日志：deploy/env.sh logs $svc）"
    elif [ "$mem" -le 0 ]; then
      fail "容器 $svc 没有设内存上限"
    elif [ "$restarts" -gt 0 ] || [ "$oom" = true ]; then
      fail "容器 $svc 启动以来异常重启了 $restarts 次（因内存不够被杀：$oom。看日志：deploy/env.sh logs $svc）"
    else
      pass "容器 $svc 在运行，健康，没有异常重启，内存上限 $((mem / 1024 / 1024)) MB"
    fi
  done

  local host=${BIND_ADDR/0.0.0.0/127.0.0.1}
  for svc in "${APP_SERVICES[@]}"; do
    port=$(app_port "$svc")
    if [ "$(http_code "http://$svc:$port/actuator/health/readiness")" = 200 ]; then
      pass "应用 $svc 的就绪检查通过（它的数据库账号连得上该连的库）"
    else
      fail "应用 $svc 的就绪检查通过"
    fi
    if [ "$(http_code "http://$svc:$port/v3/api-docs")" = 200 ]; then
      pass "应用 $svc 的接口文档已打开（/v3/api-docs）"
    else
      fail "应用 $svc 的接口文档已打开（/v3/api-docs）"
    fi
    expect "应用 $svc 的端口在本机监听（${host}:$(app_host_port "$svc")）" bash -c "exec 3<>/dev/tcp/${host}/$(app_host_port "$svc")"
  done

  # ---- 前端容器
  expect "前端的端口在本机监听（${host}:${WEB_PORT}）" bash -c "exec 3<>/dev/tcp/${host}/${WEB_PORT}"
  local index page headers asset path
  index=$(http_get http://frontend:8080/index.html)
  if grep -q '<div id="app"' <<<"$index"; then pass "前端的首页能打开"; else fail "前端的首页能打开"; fi
  for path in /upstream /downstream /admin /upstream/dashboard /login; do
    page=$(http_get "http://frontend:8080${path}")
    if [ -n "$index" ] && [ "$page" = "$index" ]; then
      pass "前端：页面地址 ${path} 回的是 index.html（由前端的路由决定显示什么）"
    else
      fail "前端：页面地址 ${path} 回的是 index.html"
    fi
  done
  headers=$(http_get -o /dev/null -D - http://frontend:8080/upstream | tr -d '\r')
  expect "前端：index.html 不长期缓存（Cache-Control: no-cache）" grep -qi '^cache-control: no-cache$' <<<"$headers"
  expect "前端：带安全响应头（X-Content-Type-Options、X-Frame-Options、Referrer-Policy、Content-Security-Policy）" \
    bash -c 'for h in "x-content-type-options: nosniff" "x-frame-options: DENY" "referrer-policy:" "content-security-policy:"; do grep -qi "^$h" <<<"$1" || exit 1; done' _ "$headers"
  asset=$(grep -o '/assets/[^"]*\.js' <<<"$index" | head -1)
  if [ -n "$asset" ]; then
    headers=$(http_get -o /dev/null -D - "http://frontend:8080${asset}" | tr -d '\r')
    expect "前端：文件名带哈希的静态文件长期缓存（${asset}，immutable）" grep -qi '^cache-control: .*max-age=31536000, immutable' <<<"$headers"
  else
    fail "前端：index.html 里找得到入口脚本"
  fi
  if [ "$(http_code http://frontend:8080/assets/_env_check_missing.js)" = 404 ]; then
    pass "前端：不存在的静态文件回 404，不回页面"
  else
    fail "前端：不存在的静态文件回 404，不回页面"
  fi
  check_proxy /api/biz/        sdp-biz-api
  check_proxy /api/upstream/   sdp-upstream-api
  check_proxy /api/downstream/ sdp-downstream-api
  check_proxy /stub/           sdp-biz-api
  page=$(http_get http://frontend:8080/api/_env_check_unknown/x)
  if grep -q '"code":2101' <<<"$page"; then
    pass "前端：/api/ 下没有对应后端的前缀，回统一格式的“地址不存在”，不回页面"
  else
    fail "前端：/api/ 下没有对应后端的前缀，回统一格式的“地址不存在”（实际：${page:0:120}）"
  fi
  check_stub_login
}

# 登录（本地替身）：经前端容器，用种子账号清单里的第一个账号真的登录一次，再取会话。
# 种子账号清单由身份任务提供；清单还没有、或者身份端口没配成替身时，这一组不检查
check_stub_login() {
  if [ ! -f seed-accounts.txt ]; then
    say "跳过  登录：deploy/seed-accounts.txt 还没有（由身份任务 T-M0-05 提供），登录这一组不检查"
    return 0
  fi
  if [ "${APP_IDENTITY_PROVIDER:-}" != stub ]; then
    say "跳过  登录：身份端口配的不是本地替身（APP_IDENTITY_PROVIDER=${APP_IDENTITY_PROVIDER:-没有配}），登录这一组不检查"
    return 0
  fi
  local login="http://frontend:8080${WEB_LOGIN_URL}" account headers cookie body
  if [ "$(http_code "$login")" = 200 ]; then
    pass "登录页（本地替身）经前端打得开（${WEB_LOGIN_URL}）"
  else
    fail "登录页（本地替身）经前端打得开（${WEB_LOGIN_URL}）"
  fi
  # 清单里不是注释的第一行是表头，第二行是第一个账号；列之间用“ | ”分开
  account=$(grep -v '^#' seed-accounts.txt | grep -F ' | ' | sed -n '2p' | sed 's/ | .*//')
  if [ -z "$account" ]; then
    fail "deploy/seed-accounts.txt 里找得到账号"
    return 0
  fi
  headers=$(http_get -o /dev/null -D - -X POST --data-urlencode "account=${account}" "$login" | tr -d '\r')
  cookie=$(sed -n 's/^[Ss]et-[Cc]ookie: \([^;]*\).*/\1/p' <<<"$headers" | head -1)
  if [ -n "$cookie" ]; then
    pass "种子账号 ${account} 经前端登录成功，拿到登录 Cookie（${cookie%%=*}）"
  else
    fail "种子账号 ${account} 经前端登录成功，拿到登录 Cookie"
    return 0
  fi
  body=$(http_get -H "Cookie: ${cookie}" http://frontend:8080/api/biz/session)
  if grep -q '"code":0' <<<"$body" && grep -qF "\"account\":\"${account}\"" <<<"$body"; then
    pass "带着登录 Cookie 经前端取会话（/api/biz/session），回的是 ${account} 的会话"
  else
    fail "带着登录 Cookie 经前端取会话（/api/biz/session）回的是 ${account} 的会话（实际：${body:0:120}）"
  fi
  body=$(http_get http://frontend:8080/api/biz/session)
  if grep -q '"code":1101' <<<"$body"; then
    pass "不带登录 Cookie 取会话，回“未登录”（1101）"
  else
    fail "不带登录 Cookie 取会话，回“未登录”（1101）（实际：${body:0:120}）"
  fi
}

# 三个端的页面地址、后端应用的地址、种子账号
print_app_access() {
  local host=${BIND_ADDR/0.0.0.0/127.0.0.1} svc
  step "三个端的页面和后端应用"
  apps_exist || say "（六个后端应用和前端的容器现在没有启动，下面的地址要先运行 deploy/env.sh up-apps 才打得开）"
  cat <<EOF
上游厂家端         http://${host}:${WEB_PORT}/upstream
下游经销端         http://${host}:${WEB_PORT}/downstream
平台运营后台       http://${host}:${WEB_PORT}/admin
登录（本地替身）   http://${host}:${WEB_PORT}${WEB_LOGIN_URL}

后端应用（接口文档在 /v3/api-docs，健康检查在 /actuator/health）：
EOF
  for svc in "${APP_SERVICES[@]}"; do
    printf '  %-18s http://%s:%s\n' "$svc" "$host" "$(app_host_port "$svc")"
  done
  say
  if [ -f seed-accounts.txt ]; then
    say "种子账号（deploy/seed-accounts.txt）："
    cat seed-accounts.txt
  else
    say "种子账号：deploy/seed-accounts.txt 还没有。这个文件由身份任务（T-M0-05）提供，有了以后在这里打印。"
  fi
}

print_access() {
  local host=${BIND_ADDR/0.0.0.0/127.0.0.1}
  step "访问地址"
  cat <<EOF
交易库 TiDB        ${host}:${TIDB_PORT}（MySQL 协议）  库：sdp_biz、sdp_audit、sdp_detail、sdp_pool
分析库 StarRocks   ${host}:${STARROCKS_QUERY_PORT}（MySQL 协议）  库：sdp_fact
                   导入（Stream Load）走 http://${host}:${STARROCKS_LOAD_PORT}，管理页面 http://${host}:${STARROCKS_HTTP_PORT}
Redis              ${host}:${REDIS_PORT}
RocketMQ           代理 ${host}:${ROCKETMQ_PROXY_PORT}（应用连这个），名称服务 ${host}:${ROCKETMQ_NAMESRV_PORT}
对象存储 MinIO     http://${host}:${MINIO_PORT}，管理页面 http://${host}:${MINIO_CONSOLE_PORT}
XXL-Job            http://${host}:${XXL_JOB_PORT}/xxl-job-admin  登录账号见 deploy/README.md“账号”一节

各应用用各自的数据库账号（docs/dev/architecture.md 第 3.2 节）：
  sdp-open-gateway   TiDB：sdp_gateway
  sdp-processor      TiDB：sdp_processor
  sdp-aggregator     TiDB：sdp_aggregator      StarRocks：sdp_fact_writer
  sdp-upstream-api   TiDB：sdp_upstream        StarRocks：sdp_fact_reader
  sdp-downstream-api TiDB：sdp_downstream
  sdp-biz-api        TiDB：sdp_biz
密码在 deploy/env.defaults（本机改过的在 deploy/.env）。
EOF
  print_app_access
}

cmd_check() {
  preflight
  FAILED=0
  check_containers
  check_tidb
  check_starrocks
  check_middleware
  check_apps
  step "内存占用"
  cmd_status | sed -n '/NAME/,$p'
  print_access
  say
  if [ "$FAILED" -eq 0 ]; then
    say "检查全部通过"
  else
    say "有 $FAILED 项没有通过"
    return 1
  fi
}

usage() {
  sed -n '2,13p' "$0" | sed 's/^# \{0,1\}//'
}

main() {
  local cmd=${1:-}
  case $cmd in
    up|start|down|reset|check|status)
      load_env
      "cmd_$cmd"
      ;;
    up-all|up-apps|down-apps)
      load_env
      "cmd_${cmd//-/_}"
      ;;
    logs)
      shift
      load_env
      cmd_logs "$@"
      ;;
    ""|-h|--help|help)
      usage
      ;;
    *)
      usage
      die "不认识的命令：$cmd"
      ;;
  esac
}

main "$@"
