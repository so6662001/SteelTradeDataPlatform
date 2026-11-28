#!/usr/bin/env bash
# 单机测试环境的统一入口。开发也用这一套。说明见 deploy/README.md。
#
#   deploy/env.sh up      启动数据库和中间件，并完成初始化
#   deploy/env.sh down    停止，数据保留
#   deploy/env.sh reset   清空数据，重新初始化
#   deploy/env.sh check   逐项检查，打印访问地址和账号
#   deploy/env.sh status  看各容器的状态和内存占用
#   deploy/env.sh logs [容器名]   看日志，例如 deploy/env.sh logs tidb

set -euo pipefail

DEPLOY_DIR="$(cd "$(dirname "$0")" && pwd)"
cd "$DEPLOY_DIR"

INFRA_SERVICES=(pd tikv tidb starrocks redis rocketmq-namesrv rocketmq-broker minio)
ALL_SERVICES=("${INFRA_SERVICES[@]}" xxl-job)
TIDB_DATABASES=(sdp_biz sdp_audit sdp_detail sdp_pool)
TIDB_APP_ACCOUNTS=(sdp_gateway sdp_processor sdp_aggregator sdp_upstream sdp_downstream sdp_biz)

# ---------------------------------------------------------------- 基础

say()  { printf '%s\n' "$*"; }
step() { printf '\n== %s\n' "$*"; }
die()  { printf '错误：%s\n' "$*" >&2; exit 1; }

load_env() {
  set -a
  # shellcheck disable=SC1091
  . ./env.defaults
  # shellcheck disable=SC1091
  if [ -f ./.env ]; then . ./.env; fi
  set +a

  local name
  for name in TIDB_ROOT_PASSWORD STARROCKS_ROOT_PASSWORD REDIS_PASSWORD MINIO_ROOT_USER MINIO_ROOT_PASSWORD \
              XXL_JOB_ACCESS_TOKEN TIDB_PW_GATEWAY TIDB_PW_PROCESSOR TIDB_PW_AGGREGATOR TIDB_PW_UPSTREAM \
              TIDB_PW_DOWNSTREAM TIDB_PW_BIZ TIDB_PW_MIGRATOR TIDB_PW_XXL_JOB \
              STARROCKS_PW_FACT_WRITER STARROCKS_PW_FACT_READER; do
    [[ "${!name:-}" =~ ^[A-Za-z0-9_.@%+=-]+$ ]] \
      || die "$name 没有设置，或者含有不允许的字符（只能用字母、数字和 _ . @ % + = -）"
  done
}

preflight() {
  command -v docker >/dev/null 2>&1 || die "没有找到 docker。请先安装 Docker（含 Compose 插件）"
  docker compose version >/dev/null 2>&1 || die "没有找到 docker compose。请安装 Docker 的 Compose 插件（2.24 或更新）"
  docker info >/dev/null 2>&1 || die "连不上 Docker。请确认 Docker 已经启动，并且当前用户有权限使用"
}

compose() { docker compose -f docker-compose.yml "$@"; }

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

# ---------------------------------------------------------------- 执行 SQL
# 两套数据库都兼容 MySQL 协议。这里用分析库容器里自带的命令行客户端，本机不用另装客户端。
# SQL 从标准输入读，或者用 -e 给出。

sql_client() {
  local host=$1 port=$2 user=$3 password=$4; shift 4
  compose exec -T -e MYSQL_PWD="$password" starrocks \
    mysql --protocol=tcp -h "$host" -P "$port" -u "$user" --default-character-set=utf8mb4 "$@"
}
tidb_sql()      { sql_client tidb 4000 "$@"; }
starrocks_sql() { sql_client 127.0.0.1 9030 "$@"; }

tidb_root()      { tidb_sql root "$TIDB_ROOT_PASSWORD" "$@"; }
starrocks_root() { starrocks_sql root "$STARROCKS_ROOT_PASSWORD" "$@"; }

# 把 SQL 文件里的 {{变量名}} 换成变量的值，输出到标准输出
render_sql() {
  local content name
  content=$(<"$1")
  while [[ $content =~ \{\{([A-Z0-9_]+)\}\} ]]; do
    name=${BASH_REMATCH[1]}
    [ -n "${!name:-}" ] || die "$1 用到了 {{$name}}，但这个变量没有设置"
    content=${content//"{{$name}}"/${!name}}
  done
  printf '%s\n' "$content"
}

# 在容器网络里发 HTTP 请求，返回状态码
http_code() {
  compose exec -T starrocks curl -s -o /dev/null -m 5 -w '%{http_code}' "$1" 2>/dev/null || true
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

# 数据库迁移和迁移之后的表级授权。迁移由 T-M0-04 接入，在那之前这一步什么都不做。
migrate_tidb() {
  if [ -x ./migrate.sh ]; then
    step "执行交易库的迁移"
    ./migrate.sh
  fi
  local f
  for f in init/tidb/9*.sql; do
    [ -f "$f" ] || continue
    render_sql "$f" | tidb_root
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
}

xxl_job_up() { [[ "$(http_code http://xxl-job:8080/xxl-job-admin/)" =~ ^(200|302)$ ]]; }

cmd_up() {
  preflight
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

  step "启动任务调度（XXL-Job）"
  compose up -d xxl-job
  wait_for "XXL-Job 就绪" 180 xxl_job_up \
    || die "XXL-Job 没有起来。看日志：deploy/env.sh logs xxl-job"

  cmd_check
}

cmd_down() {
  preflight
  step "停止（数据保留）"
  compose down
}

cmd_reset() {
  preflight
  step "清空数据"
  compose down --volumes
  cmd_up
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

  check_tidb_accounts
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
    for acct in "${TIDB_APP_ACCOUNTS[@]}"; do
      seed+="INSERT INTO ${db}._env_check_w VALUES ('${acct}-u', 0);"
      seed+="INSERT INTO ${db}._env_check_d VALUES ('${acct}');"
    done
    cleanup+="DROP TABLE IF EXISTS ${db}._env_check_w, ${db}._env_check_d;"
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

  # 三条必须卡住的边界，单独再列一遍，方便一眼看到
  op=$(tidb_sql sdp_upstream "$TIDB_PW_UPSTREAM" -N -e 'SHOW DATABASES' 2>/dev/null || true)
  expect_not "边界：上游查询服务的账号看不到明细库" grep -qx sdp_detail <<<"$op"
  op=$(tidb_sql sdp_biz "$TIDB_PW_BIZ" -N -e 'SHOW DATABASES' 2>/dev/null || true)
  expect_not "边界：业务服务（含渠道带动）的账号看不到明细库" grep -qx sdp_detail <<<"$op"
  expect_not "边界：业务服务（含渠道带动）的账号看不到数据池结果库" grep -qx sdp_pool <<<"$op"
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
  cluster=$(compose exec -T rocketmq-broker sh mqadmin clusterList -n rocketmq-namesrv:9876 2>/dev/null || true)
  expect "RocketMQ 的消息服务已注册到名称服务" grep -q 'broker-a' <<<"$cluster"
  expect "RocketMQ 的代理端口在监听" bash -c "exec 3<>/dev/tcp/${BIND_ADDR/0.0.0.0/127.0.0.1}/${ROCKETMQ_PROXY_PORT}"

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
XXL-Job            http://${host}:${XXL_JOB_PORT}/xxl-job-admin  账号 admin，初始密码 123456

各应用用各自的数据库账号（docs/dev/architecture.md 第 3.2 节）：
  sdp-open-gateway   TiDB：sdp_gateway
  sdp-processor      TiDB：sdp_processor
  sdp-aggregator     TiDB：sdp_aggregator      StarRocks：sdp_fact_writer
  sdp-upstream-api   TiDB：sdp_upstream        StarRocks：sdp_fact_reader
  sdp-downstream-api TiDB：sdp_downstream
  sdp-biz-api        TiDB：sdp_biz
密码在 deploy/env.defaults（本机改过的在 deploy/.env）。三端的页面地址和种子账号，等应用接进来以后在这里打印。
EOF
}

cmd_check() {
  preflight
  FAILED=0
  check_containers
  check_tidb
  check_starrocks
  check_middleware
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
  sed -n '2,10p' "$0" | sed 's/^# \{0,1\}//'
}

main() {
  local cmd=${1:-}
  case $cmd in
    up|down|reset|check|status)
      load_env
      "cmd_$cmd"
      ;;
    logs)
      shift
      load_env
      cmd_logs "$@"
      ;;
    up-all)
      die "up-all 还没有：六个后端应用和前端的容器由 T-M0-09 加进来。现在请用 up"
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
