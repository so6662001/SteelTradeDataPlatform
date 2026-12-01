#!/usr/bin/env bash
# PG-O11 防反推参数联调（privacy-params.live.spec.ts）写进业务库的东西：看还剩什么（count）、删掉（clean）。
# 用应用自己的账号 sdp_biz 连测试环境的业务库。只认变更原因以 E2E-T-M4-15- 开头的变更行，和这些变更带出来的通知
# （幂等键是 param-review-<变更标识>、param-announce-<变更标识>）。
#   e2e/live/privacy-params.live.sh count    跑之前、跑之后各看一眼
#   e2e/live/privacy-params.live.sh clean    跑完以后。还有待复核、待生效、已生效的行就不删，先到页面上撤回或撤销
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
root=$(cd "$here/../.." && pwd)
password=$(sed -n 's/^TIDB_PW_BIZ=//p' "$root/deploy/env.defaults")
container=${SDP_SQL_CONTAINER:-sdp-test-starrocks-1}
run() {
  docker exec -i -e MYSQL_PWD="$password" "$container" \
    mysql --protocol=tcp -h tidb -P 4000 -u sdp_biz --default-character-set=utf8mb4 sdp_biz "$@"
}
MINE="reason LIKE 'E2E-T-M4-15-%'"
KEYS="SELECT CONCAT('param-review-', change_id) FROM param_change WHERE $MINE UNION ALL SELECT CONCAT('param-announce-', change_id) FROM param_change WHERE $MINE"
EVENTS="SELECT event_id FROM notify_event WHERE dedup_key IN ($KEYS)"
DELIVERIES="SELECT delivery_id FROM notify_delivery WHERE event_id IN ($EVENTS)"
count() {
  echo "param_change（全部） $(run -N -e "SELECT COUNT(*) FROM param_change")"
  echo "param_change（原因以 E2E-T-M4-15- 开头） $(run -N -e "SELECT COUNT(*) FROM param_change WHERE $MINE")"
  echo "param_change（原因以 E2E-T-M4-15- 开头，按状态） $(run -N -e "SELECT CONCAT(status, '=', COUNT(*)) FROM param_change WHERE $MINE GROUP BY status ORDER BY status" | tr '\n' ' ')"
  echo "param_effective（全部） $(run -N -e "SELECT COUNT(*) FROM param_effective")"
  echo "param_rule_effective（全部） $(run -N -e "SELECT COUNT(*) FROM param_rule_effective")"
  echo "notify_outbox（这些变更的） $(run -N -e "SELECT COUNT(*) FROM notify_outbox WHERE dedup_key IN ($KEYS)")"
  echo "notify_event（这些变更的） $(run -N -e "SELECT COUNT(*) FROM notify_event WHERE dedup_key IN ($KEYS)")"
  echo "notify_inbox（这些变更的） $(run -N -e "SELECT COUNT(*) FROM notify_inbox WHERE event_id IN ($EVENTS)")"
  echo "notify_delivery（这些变更的） $(run -N -e "SELECT COUNT(*) FROM notify_delivery WHERE event_id IN ($EVENTS)")"
  echo "notify_delivery_attempt（这些变更的） $(run -N -e "SELECT COUNT(*) FROM notify_delivery_attempt WHERE delivery_id IN ($DELIVERIES)")"
  echo "notify_send_queue（这些变更的） $(run -N -e "SELECT COUNT(*) FROM notify_send_queue WHERE delivery_id IN ($DELIVERIES)")"
}
case "${1:-}" in
  count) count ;;
  clean)
    open=$(run -N -e "SELECT COUNT(*) FROM param_change WHERE $MINE AND status NOT IN ('WITHDRAWN', 'REJECTED')")
    if [ "$open" != "0" ]; then
      echo "还有 $open 条原因以 E2E-T-M4-15- 开头的变更不是已撤回、已驳回，不删。先到页面上撤回或做生效前撤销。" >&2
      run -e "SELECT change_no, object_key, status, reason FROM param_change WHERE $MINE AND status NOT IN ('WITHDRAWN', 'REJECTED')" >&2
      exit 1
    fi
    # 先删通知（要靠变更行找到它们），最后删变更行
    run -e "DELETE FROM notify_send_queue WHERE delivery_id IN (SELECT delivery_id FROM (${DELIVERIES}) d)"
    run -e "DELETE FROM notify_delivery_attempt WHERE delivery_id IN (SELECT delivery_id FROM (${DELIVERIES}) d)"
    run -e "DELETE FROM notify_inbox WHERE event_id IN (SELECT event_id FROM (${EVENTS}) e)"
    run -e "DELETE FROM notify_delivery WHERE event_id IN (SELECT event_id FROM (${EVENTS}) e)"
    run -e "DELETE FROM notify_event WHERE dedup_key IN ($KEYS)"
    run -e "DELETE FROM notify_outbox WHERE dedup_key IN ($KEYS)"
    run -e "DELETE FROM param_change WHERE $MINE AND status IN ('WITHDRAWN', 'REJECTED')"
    count
    ;;
  *) echo "用法：$0 count|clean" >&2; exit 2 ;;
esac
