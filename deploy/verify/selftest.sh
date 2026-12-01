#!/usr/bin/env bash
# 测试环境的自测：把 deploy/env.sh 的几条命令真的跑一遍，看它是不是说到做到。
# 会清空测试环境的数据。大约 6 分钟。
#
#   1. reset 以后检查全部通过；迁移和分析库的建表脚本从零执行到了最新
#   2. down 再 up，数据还在，过一会儿再查也没有容器异常重启
#   3. 环境在运行时再 up 一次，不报错，账号和权限不变，迁移没有重复执行
#   4. 故意多给一个账号权限（库级的、表级的、建表改表的），check 要能查出来；再 up 一次，权限恢复
#   5. 迁移入口、月分区维护、分析库建表脚本执行器的验证（deploy/verify/migration.sh）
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

# 两个编排文件一起用，和 lib.sh 里的一样：down 以后“没有容器在运行”要把六个后端应用和前端也算进去
compose() { docker compose -f docker-compose.yml -f docker-compose.apps.yml "$@"; }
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
# 不用镜像自带的 mqadmin 脚本：它把堆写死成 1 GB，占的内存算在消息服务容器的上限里（见 env.sh 的 mq_admin）
mqadmin() {
  compose exec -T rocketmq-broker sh -c 'exec java -Xms32m -Xmx96m -XX:+UseSerialGC -XX:TieredStopAtLevel=1 \
    -cp "$ROCKETMQ_HOME/conf:$ROCKETMQ_HOME/lib/*" -Drocketmq.home.dir="$ROCKETMQ_HOME" \
    -Drmq.logback.configurationFile="$ROCKETMQ_HOME/conf/rmq.tools.logback.xml" \
    org.apache.rocketmq.tools.command.MQAdminStartup "$@"' mqadmin "$@"
}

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

# 从空库开始：迁移由部署步骤执行到最新，表是迁移建出来的，不是别的地方建的
history() { # 库名（不带 sdp_ 前缀）：版本:脚本:是否成功:执行的账号，按执行顺序
  tidb -N -e "SELECT CONCAT(version, ':', script, ':', success, ':', installed_by) FROM sdp_$1.flyway_schema_history WHERE version IS NOT NULL ORDER BY installed_rank" 2>/dev/null
}
for db in biz detail; do
  want=$(find "migration/tidb/$db" -maxdepth 1 -type f -name 'V*.sql' | wc -l | tr -d ' ')
  got=$(history "$db" | grep -c ':1:sdp_migrator$' || true)
  [ "$want" -gt 0 ] && [ "$got" = "$want" ] \
    && pass "从空库开始，库 sdp_$db 的 $want 个迁移脚本都由 sdp_migrator 执行成功" \
    || fail "从空库开始，库 sdp_$db 的迁移脚本有 $want 个，由 sdp_migrator 执行成功的有 $got 个"
done
[ "$(tidb -N -e "SELECT COUNT(*) FROM information_schema.tables WHERE (table_schema, table_name) IN (('sdp_biz', 'sys_worker_lease'), ('sdp_detail', 'enterprise_data_key'))" 2>/dev/null)" = 2 ] \
  && pass "迁移建的两张表都在（机器号租约表、企业数据密钥表）" || fail "迁移建的两张表都在（机器号租约表、企业数据密钥表）"
ddl_want=$(find init/starrocks/ddl -maxdepth 1 -type f -name 'V*.sql' | wc -l | tr -d ' ')
ddl_got=$(starrocks -N -e "SELECT COUNT(*) FROM sdp_fact.schema_history" 2>/dev/null)
[ "$ddl_want" -gt 0 ] && [ "$ddl_got" = "$ddl_want" ] \
  && pass "从空库开始，分析库的 $ddl_want 个建表脚本都执行了，版本记录在 sdp_fact.schema_history" \
  || fail "分析库的建表脚本有 $ddl_want 个，版本记录里有 ${ddl_got:-读不到} 个"
HISTORY_BEFORE="$(history biz)|$(history detail)|$(tidb -N -e "SELECT CONCAT(installed_rank, ':', installed_on) FROM sdp_biz.flyway_schema_history ORDER BY installed_rank" 2>/dev/null)"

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
HISTORY_AFTER="$(history biz)|$(history detail)|$(tidb -N -e "SELECT CONCAT(installed_rank, ':', installed_on) FROM sdp_biz.flyway_schema_history ORDER BY installed_rank" 2>/dev/null)"
[ -n "$HISTORY_BEFORE" ] && [ "$HISTORY_BEFORE" = "$HISTORY_AFTER" ] \
  && pass "down、up、再 up 以后，迁移的版本记录没有变（执行过的脚本没有再执行）" \
  || fail "迁移的版本记录变了：之前 $HISTORY_BEFORE，之后 $HISTORY_AFTER"
[ "$(starrocks -N -e "SELECT COUNT(*) FROM sdp_fact.schema_history" 2>/dev/null)" = "$ddl_got" ] \
  && pass "分析库建表脚本的版本记录没有变" || fail "分析库建表脚本的版本记录变了"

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

# 表级的多授权、建表改表的权限，也要查得出来（T-M0-04）
prepare "给 sdp_gateway 多授一条表级权限" tidb -e "GRANT DELETE ON sdp_biz.sys_worker_lease TO 'sdp_gateway'@'%'"
run_env "给接入网关的账号多授一条表级的删除权限以后，check 报失败" nonzero check
if grep -q '失败  账号 sdp_gateway 的授权与授权脚本不一致' "$LAST_LOG" \
    && grep -q '失败  表级授权：账号 sdp_gateway 对机器号租约表的权限是 RWUD' "$LAST_LOG"; then
  pass "check 指出了是哪个账号多了表级权限，实测它确实能删"
else
  fail "check 没有指出表级的多授权（日志 $LAST_LOG）"
fi
prepare "给 sdp_processor 建表改表的权限" tidb -e "GRANT CREATE, ALTER, INDEX, DROP ON sdp_detail.* TO 'sdp_processor'@'%'"
run_env "给数据处理服务的账号加上建表改表的权限以后，check 报失败" nonzero check
grep -q '失败  账号 sdp_processor 不应该有建表改表的权限' "$LAST_LOG" \
  && pass "check 指出了应用账号能建表改表" || fail "check 没有指出应用账号能建表改表（日志 $LAST_LOG）"
prepare "在审计库给 sdp_biz 更新权限" tidb -e "GRANT UPDATE, DELETE ON sdp_audit.* TO 'sdp_biz'@'%'"
run_env "给业务服务的账号加上审计库的更新、删除权限以后，check 报失败" nonzero check
grep -q '失败  账号 sdp_biz 的库级权限与清单不一致' "$LAST_LOG" \
  && pass "check 指出了审计库不再是只追加" || fail "check 没有指出审计库不再是只追加（日志 $LAST_LOG）"
prepare "给 sdp_fact_writer 建表权限" starrocks -e "GRANT CREATE TABLE ON DATABASE sdp_fact TO USER 'sdp_fact_writer'@'%'"
run_env "给分析库的写入账号加上建表权限以后，check 报失败" nonzero check
grep -q '失败  账号 sdp_fact_writer 不能建表' "$LAST_LOG" \
  && pass "check 指出了分析库的写入账号能建表" || fail "check 没有指出分析库的写入账号能建表（日志 $LAST_LOG）"
run_env "再 up 一次，这些多给的权限都被收回，检查全部通过" 0 up

# ------------------------------------------------------------ 5
step "5. 迁移入口、月分区维护、分析库建表脚本执行器"
if ./verify/migration.sh >/tmp/selftest-migration.log 2>&1; then
  pass "deploy/verify/migration.sh 全部通过（$(grep -c '^通过' /tmp/selftest-migration.log) 项）"
else
  fail "deploy/verify/migration.sh 有没通过的项（日志 /tmp/selftest-migration.log）"
fi
left=$(tidb -N -e "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema LIKE 'sdp\\_%' AND table_name LIKE 'it\\_%'" 2>/dev/null)
[ "$left" = 0 ] && pass "验证用的 it_ 表都清掉了" || fail "交易库里还留着 $left 张 it_ 开头的表"
run_env "验证跑完以后，检查仍然全部通过" 0 check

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
