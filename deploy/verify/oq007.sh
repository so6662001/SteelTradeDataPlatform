#!/usr/bin/env bash
# 验证 OQ-007：XXL-Job 的调度库和 Flyway 的迁移，放在 TiDB 上能不能正常工作。
# 先用 deploy/env.sh up 把测试环境起起来，再运行这个脚本。验证用的表和任务跑完会删掉。
# 升级 TiDB、XXL-Job 或 Flyway 的版本以后，重新跑一遍。
#
# 用法：deploy/verify/oq007.sh

set -euo pipefail
cd "$(dirname "$0")/.."

set -a
# shellcheck disable=SC1091
. ./env.defaults
# shellcheck disable=SC1091
if [ -f ./.env ]; then . ./.env; fi
set +a

# 与后端用的 Flyway 版本保持一致（Spring Boot 3.5 管理的版本）
FLYWAY_IMAGE=flyway/flyway:11.7.2-alpine
HISTORY=_env_verify_flyway_history

FAILED=0
pass() { printf '通过  %s\n' "$1"; }
fail() { printf '失败  %s\n' "$1"; FAILED=$((FAILED + 1)); }
step() { printf '\n== %s\n' "$*"; }

tidb() {
  docker compose -f docker-compose.yml exec -T -e MYSQL_PWD="$TIDB_ROOT_PASSWORD" starrocks \
    mysql --protocol=tcp -h tidb -P 4000 -u root --default-character-set=utf8mb4 "$@"
}

flyway() {
  docker run --rm --network sdp-test_default -v "$PWD/verify/flyway-sql:/flyway/sql:ro" "$FLYWAY_IMAGE" \
    -url="jdbc:mysql://tidb:4000/sdp_biz" -user=sdp_migrator -password="$TIDB_PW_MIGRATOR" \
    -table="$HISTORY" -locations=filesystem:/flyway/sql "$@"
}

cleanup() {
  tidb -e "
    DROP TABLE IF EXISTS sdp_biz._env_verify_plain, sdp_biz._env_verify_partitioned, sdp_biz.${HISTORY};
    DELETE FROM xxl_job.xxl_job_log WHERE job_id IN (SELECT id FROM xxl_job.xxl_job_info WHERE author = 'env-verify');
    DELETE FROM xxl_job.xxl_job_info WHERE author = 'env-verify';
    DELETE FROM xxl_job.xxl_job_group WHERE app_name = 'sdp-env-verify';" >/dev/null 2>&1 || true
}
trap cleanup EXIT
cleanup

# ------------------------------------------------------------ Flyway
step "Flyway 在 TiDB 上执行迁移（账号 sdp_migrator，Flyway 镜像 $FLYWAY_IMAGE）"

applied() { tidb -N -e "SELECT COUNT(*) FROM sdp_biz.${HISTORY} WHERE success = 1 AND version IS NOT NULL" 2>/dev/null || echo 0; }

if flyway -target=2 migrate >/tmp/oq007-flyway-1.log 2>&1 && [ "$(applied)" = 2 ]; then
  pass "第一次迁移：执行了 2 个版本，历史表里记了 2 条成功"
else
  fail "第一次迁移（日志 /tmp/oq007-flyway-1.log）"
fi

regions=$(tidb -N -e "SHOW TABLE sdp_biz._env_verify_partitioned REGIONS" 2>/dev/null | wc -l | tr -d ' ')
if [ "$regions" -ge 8 ]; then
  pass "迁移脚本里的 TiDB 专有写法生效：聚簇主键、月分区、预切分（两个分区共 $regions 个数据块）"
else
  fail "预切分没有生效（数据块 $regions 个）"
fi

if flyway -target=2 migrate >/tmp/oq007-flyway-2.log 2>&1 && grep -q 'up to date' /tmp/oq007-flyway-2.log && [ "$(applied)" = 2 ]; then
  pass "重复执行：不重复迁移"
else
  fail "重复执行（日志 /tmp/oq007-flyway-2.log）"
fi

if flyway migrate >/tmp/oq007-flyway-3.log 2>&1 && [ "$(applied)" = 3 ]; then
  pass "增量迁移：只执行新增的第 3 个版本（加分区、加列、加索引）"
else
  fail "增量迁移（日志 /tmp/oq007-flyway-3.log）"
fi

if flyway validate >/tmp/oq007-flyway-4.log 2>&1; then
  pass "校验（validate）通过"
else
  fail "校验（日志 /tmp/oq007-flyway-4.log）"
fi

# 两个进程同时迁移。这一项只报告现象，不算通过或失败：
# 已知 Flyway 在 TiDB 上挡不住两个进程同时迁移，所以规定迁移只能由一个地方执行（见 deploy/README.md）。
tidb -e "DROP TABLE IF EXISTS sdp_biz._env_verify_plain, sdp_biz._env_verify_partitioned, sdp_biz.${HISTORY}" >/dev/null
flyway -target=2 migrate >/dev/null 2>&1 || true
flyway migrate >/tmp/oq007-flyway-5a.log 2>&1 &
pid_a=$!
flyway migrate >/tmp/oq007-flyway-5b.log 2>&1 &
pid_b=$!
rc=0
wait "$pid_a" || rc=1
wait "$pid_b" || rc=1
records=$(tidb -N -e "SELECT COUNT(*) FROM sdp_biz.${HISTORY} WHERE version = '3'" 2>/dev/null || echo '?')
if [ "$rc" = 0 ] && [ "$records" = 1 ]; then
  printf '提示  两个进程同时迁移：这次都成功了，第 3 个版本只记了一次。与之前的结论不同，可以重新评估“迁移只能由一个地方执行”这条规定\n'
else
  printf '提示  两个进程同时迁移：不安全（已知）。第 3 个版本在历史表里记了 %s 次，有进程报错退出。迁移只能由一个地方执行\n' "$records"
fi

# ------------------------------------------------------------ XXL-Job
step "XXL-Job 用 TiDB 做调度库（版本 $XXL_JOB_VERSION）"

tidb -e "
  INSERT INTO xxl_job.xxl_job_group (app_name, name, address_type, address_list, update_time)
  VALUES ('sdp-env-verify', '环境验证', 1, 'http://127.0.0.1:1', NOW());
  INSERT INTO xxl_job.xxl_job_info (job_group, name, add_time, update_time, author, schedule_type, schedule_conf,
      misfire_strategy, executor_route_strategy, executor_handler, executor_param, executor_block_strategy,
      executor_timeout, executor_fail_retry_count, glue_type, glue_source, glue_remark, glue_updatetime, child_jobid,
      trigger_status, trigger_last_time, trigger_next_time)
  SELECT id, '环境验证任务', NOW(), NOW(), 'env-verify', 'CRON', '0/5 * * * * ?',
      'DO_NOTHING', 'FIRST', 'envVerifyHandler', '', 'SERIAL_EXECUTION',
      0, 0, 'BEAN', '', '', NOW(), '',
      1, 0, (FLOOR(UNIX_TIMESTAMP(NOW()) / 5) + 2) * 5 * 1000
  FROM xxl_job.xxl_job_group WHERE app_name = 'sdp-env-verify';"

since=$(date '+%Y-%m-%d %H:%M:%S')
printf '任务设成每 5 秒调度一次，等 40 秒 '
for _ in 1 2 3 4 5 6 7 8; do sleep 5; printf '.'; done
printf '\n'

triggers=$(tidb -N -e "SELECT COUNT(*) FROM xxl_job.xxl_job_log l JOIN xxl_job.xxl_job_info j ON j.id = l.job_id WHERE j.author = 'env-verify'")
gaps=$(tidb -N -e "
  SELECT COUNT(*) FROM (
    SELECT TIMESTAMPDIFF(SECOND, LAG(l.trigger_time) OVER (ORDER BY l.id), l.trigger_time) AS gap
    FROM xxl_job.xxl_job_log l JOIN xxl_job.xxl_job_info j ON j.id = l.job_id WHERE j.author = 'env-verify') t
  WHERE gap IS NOT NULL AND gap NOT BETWEEN 4 AND 6")
advanced=$(tidb -N -e "SELECT COUNT(*) FROM xxl_job.xxl_job_info WHERE author = 'env-verify' AND trigger_last_time > 0 AND trigger_next_time > trigger_last_time")

if [ "$triggers" -ge 5 ] && [ "$triggers" -le 9 ] && [ "$gaps" = 0 ]; then
  pass "按时调度：40 秒里触发了 $triggers 次，间隔都是 5 秒，没有漏触发和重复触发"
else
  fail "按时调度：40 秒里触发了 $triggers 次，间隔不是 5 秒的有 $gaps 次"
fi
if [ "$advanced" = 1 ]; then pass "调度时间在 TiDB 里正常推进"; else fail "调度时间没有推进"; fi

sql_errors=$(docker compose -f docker-compose.yml logs --since "$(date -d "$since" '+%Y-%m-%dT%H:%M:%S' 2>/dev/null || echo 1m)" xxl-job 2>/dev/null \
  | grep -ciE 'SQLException|SQLSyntax|BadSqlGrammar|Deadlock|Lock wait timeout' || true)
if [ "$sql_errors" = 0 ]; then
  pass "调度期间 XXL-Job 的日志里没有数据库报错"
else
  fail "调度期间 XXL-Job 的日志里有 $sql_errors 处数据库报错（deploy/env.sh logs xxl-job）"
fi

printf '\n说明：这里的任务指向一个不存在的执行器，所以每次触发的结果都是“执行器连不上”，这是预期的。\n'
printf '验证的是调度一侧（取锁、读任务、算下次时间、写日志）。执行器执行任务并回写结果，要等后端工程接入执行器以后再验证。\n\n'

if [ "$FAILED" -eq 0 ]; then
  echo "OQ-007 验证全部通过"
else
  echo "有 $FAILED 项没有通过"
  exit 1
fi
