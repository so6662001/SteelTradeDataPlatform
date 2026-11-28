#!/usr/bin/env bash
# 测试环境的自测：把 deploy/env.sh 的几条命令真的跑一遍，看它是不是说到做到。
# 会清空测试环境的数据。大约 4 分钟。
#
#   1. reset 以后检查全部通过
#   2. down 再 up，数据还在，过一会儿再查也没有容器异常重启
#   3. 环境在运行时再 up 一次，不报错，账号和权限不变
#   4. 故意多给一个账号权限，check 要能查出来；再 up 一次，权限恢复
#
# 用法：deploy/verify/selftest.sh

set -uo pipefail
cd "$(dirname "$0")/.."

set -a
# shellcheck disable=SC1091
. ./env.defaults
# shellcheck disable=SC1091
if [ -f ./.env ]; then . ./.env; fi
set +a

FAILED=0
pass() { printf '通过  %s\n' "$1"; }
fail() { printf '失败  %s\n' "$1"; FAILED=$((FAILED + 1)); }
step() { printf '\n== %s\n' "$*"; }

compose() { docker compose -f docker-compose.yml "$@"; }
tidb() {
  compose exec -T -e MYSQL_PWD="$TIDB_ROOT_PASSWORD" starrocks \
    mysql --protocol=tcp -h tidb -P 4000 -u root --default-character-set=utf8mb4 "$@"
}
starrocks() {
  compose exec -T -e MYSQL_PWD="$STARROCKS_ROOT_PASSWORD" starrocks \
    mysql --protocol=tcp -h 127.0.0.1 -P 9030 -u root --default-character-set=utf8mb4 "$@"
}
redis() { compose exec -T -e REDISCLI_AUTH="$REDIS_PASSWORD" redis redis-cli "$@"; }
minio() {
  compose exec -T -e MC_HOST_local="http://${MINIO_ROOT_USER}:${MINIO_ROOT_PASSWORD}@127.0.0.1:9000" minio mc "$@"
}
mqadmin() { compose exec -T rocketmq-broker sh mqadmin "$@"; }

run_env() { # 说明 期望的退出码(0 或 nonzero) 子命令
  local what=$1 want=$2 cmd=$3 log rc
  log=/tmp/selftest-$cmd-$RANDOM.log
  ./env.sh "$cmd" >"$log" 2>&1
  rc=$?
  LAST_LOG=$log
  if { [ "$want" = 0 ] && [ "$rc" = 0 ]; } || { [ "$want" != 0 ] && [ "$rc" != 0 ]; }; then
    pass "$what"
  else
    fail "$what（退出码 $rc，日志 $log）"
  fi
}

# ------------------------------------------------------------ 1
step "1. reset 以后检查全部通过"
SECONDS=0
run_env "reset 成功，检查全部通过" 0 reset
printf '      用时 %s 秒\n' "$SECONDS"

# ------------------------------------------------------------ 2
step "2. down 再 up，数据还在"
prepare() { # 说明 命令...   准备步骤失败就直接退出，后面的结论没有意义
  local what=$1; shift
  if ! "$@" >/tmp/selftest-prepare.log 2>&1; then
    printf '准备步骤失败：%s（输出在 /tmp/selftest-prepare.log）\n' "$what"
    exit 2
  fi
}
prepare "在 TiDB 里写标记" tidb -e "CREATE TABLE sdp_biz._selftest (id INT PRIMARY KEY, v VARCHAR(20)); INSERT INTO sdp_biz._selftest VALUES (1, 'tidb-kept');"
prepare "在 StarRocks 里写标记" starrocks -e "CREATE TABLE sdp_fact._selftest (id INT, v VARCHAR(20)) PRIMARY KEY(id) DISTRIBUTED BY HASH(id) BUCKETS 1 PROPERTIES ('replication_num' = '1'); INSERT INTO sdp_fact._selftest VALUES (1, 'starrocks-kept');"
prepare "在 Redis 里写标记" redis SET _selftest redis-kept
prepare "在对象存储里建桶" minio mb local/selftest
prepare "在对象存储里写标记" bash -c "printf 'minio-kept' | docker compose -f docker-compose.yml exec -T -e MC_HOST_local='http://${MINIO_ROOT_USER}:${MINIO_ROOT_PASSWORD}@127.0.0.1:9000' minio mc pipe local/selftest/marker.txt"
prepare "在 RocketMQ 里建主题" mqadmin updateTopic -n rocketmq-namesrv:9876 -c sdp-test -t _selftest

run_env "down 成功" 0 down
if [ -z "$(compose ps -q 2>/dev/null)" ]; then pass "down 以后没有容器在运行"; else fail "down 以后还有容器在运行"; fi
SECONDS=0
run_env "up 成功，检查全部通过" 0 up
printf '      用时 %s 秒\n' "$SECONDS"

[ "$(tidb -N -e 'SELECT v FROM sdp_biz._selftest WHERE id = 1' 2>/dev/null)" = tidb-kept ] \
  && pass "TiDB 的数据还在" || fail "TiDB 的数据还在"
[ "$(starrocks -N -e 'SELECT v FROM sdp_fact._selftest WHERE id = 1' 2>/dev/null)" = starrocks-kept ] \
  && pass "StarRocks 的数据还在" || fail "StarRocks 的数据还在"
[ "$(redis GET _selftest 2>/dev/null | tr -d '\r')" = redis-kept ] \
  && pass "Redis 的数据还在" || fail "Redis 的数据还在"
[ "$(minio cat local/selftest/marker.txt 2>/dev/null)" = minio-kept ] \
  && pass "对象存储的数据还在" || fail "对象存储的数据还在"
mqadmin topicList -n rocketmq-namesrv:9876 2>/dev/null | grep -qx '_selftest' \
  && pass "RocketMQ 的主题还在" || fail "RocketMQ 的主题还在"

# 有的毛病要过一会儿才露出来（容器启动后崩溃、反复重启），所以隔一会儿再查一次
printf '等 45 秒再检查一次 '
for _ in 1 2 3 4 5 6 7 8 9; do sleep 5; printf '.'; done
printf '\n'
run_env "up 之后过 45 秒再检查，仍然全部通过，没有容器异常重启" 0 check

# ------------------------------------------------------------ 3
step "3. 环境在运行时再 up 一次"
run_env "重复 up 成功，检查全部通过" 0 up
[ "$(tidb -N -e 'SELECT v FROM sdp_biz._selftest WHERE id = 1' 2>/dev/null)" = tidb-kept ] \
  && pass "重复初始化没有动已有的数据" || fail "重复初始化没有动已有的数据"
users=$(tidb -N -e "SELECT COUNT(*) FROM mysql.user WHERE user LIKE 'sdp\\_%' OR user = 'xxl_job'" 2>/dev/null)
[ "$users" = 8 ] && pass "TiDB 上的账号还是 8 个（六个应用账号、迁移账号、调度账号），没有重复" \
  || fail "TiDB 上的账号数是 $users，应为 8"

# ------------------------------------------------------------ 4
step "4. 故意多给权限，check 要能查出来"
prepare "给 sdp_upstream 多授权" tidb -e "GRANT SELECT ON sdp_detail.* TO 'sdp_upstream'@'%'"
run_env "给上游查询服务的账号加上明细库的查询权限以后，check 报失败" nonzero check
if grep -q '失败  账号 sdp_upstream' "$LAST_LOG" && grep -q '失败  边界：上游查询服务的账号看不到明细库' "$LAST_LOG"; then
  pass "check 指出了是哪个账号、哪条边界"
else
  fail "check 没有指出是哪个账号、哪条边界（日志 $LAST_LOG）"
fi
prepare "给 sdp_fact_reader 多授权" starrocks -e "GRANT INSERT ON ALL TABLES IN DATABASE sdp_fact TO USER 'sdp_fact_reader'@'%'"
run_env "给分析库的只读账号加上写入权限以后，check 报失败" nonzero check
grep -q '失败  账号 sdp_fact_reader 不能写入事实库' "$LAST_LOG" \
  && pass "check 指出了只读账号能写入" || fail "check 没有指出只读账号能写入（日志 $LAST_LOG）"
run_env "再 up 一次，多给的权限被收回，检查全部通过" 0 up

# ------------------------------------------------------------ 收尾
tidb -e "DROP TABLE IF EXISTS sdp_biz._selftest" >/dev/null 2>&1
starrocks -e "DROP TABLE IF EXISTS sdp_fact._selftest FORCE" >/dev/null 2>&1
redis DEL _selftest >/dev/null 2>&1
minio rb --force local/selftest >/dev/null 2>&1
mqadmin deleteTopic -n rocketmq-namesrv:9876 -c sdp-test -t _selftest >/dev/null 2>&1

printf '\n'
if [ "$FAILED" -eq 0 ]; then
  echo "自测全部通过"
else
  echo "有 $FAILED 项没有通过"
  exit 1
fi
