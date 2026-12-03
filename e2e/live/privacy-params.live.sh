#!/usr/bin/env bash
# PG-O11 防反推参数联调（privacy-params.live.spec.ts）写进业务库的东西：看还剩什么（count）、删掉（clean）。
# 用应用自己的账号 sdp_biz 连测试环境的业务库。只认变更原因以 E2E-T-M4-15- 开头的变更行，和这些变更带出来的通知。
# 通知按变更标识找（幂等键）：param-review-<变更标识>（给平台人员的“参数变更待复核”，企业标识记 0）、
# param-cancel-review-<变更标识>-<申请时刻>（撤销申请待复核，同样记 0）、param-announce-、param-effective-、param-announce-void-<变更标识>。
#   e2e/live/privacy-params.live.sh count    跑之前、跑之后各看一眼
#   e2e/live/privacy-params.live.sh clean    跑完以后。还有待复核、待生效、撤销待复核、已生效的行就不删：
#                                            待复核的由提交人撤回；待生效的要“申请撤销 + 另一个账号复核通过”才算撤掉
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
# 表 $1 的幂等键是不是这些变更的
match() {
  echo "($1.dedup_key IN (CONCAT('param-review-', c.change_id), CONCAT('param-announce-', c.change_id), CONCAT('param-effective-', c.change_id), CONCAT('param-announce-void-', c.change_id)) OR $1.dedup_key LIKE CONCAT('param-cancel-review-', c.change_id, '-%'))"
}
# 这些变更带出来的通知：待发的（notify_outbox）和已经发布的事件（notify_event）的标识，逗号隔开；没有就是 0（标识从 1 起，0 谁也不是）
ids() {
  local found
  found=$(run -N -e "$1" | paste -sd, -)
  echo "${found:-0}"
}
outbox_ids() { ids "SELECT o.outbox_id FROM notify_outbox o JOIN param_change c ON $(match o) WHERE c.$MINE"; }
event_ids() { ids "SELECT e.event_id FROM notify_event e JOIN param_change c ON $(match e) WHERE c.$MINE"; }
delivery_ids() { ids "SELECT delivery_id FROM notify_delivery WHERE event_id IN ($1)"; }
count() {
  local outbox events deliveries
  outbox=$(outbox_ids)
  events=$(event_ids)
  deliveries=$(delivery_ids "$events")
  echo "param_change（全部） $(run -N -e "SELECT COUNT(*) FROM param_change")"
  echo "param_change（在途：待复核、待生效、撤销待复核） $(run -N -e "SELECT COUNT(*) FROM param_change WHERE status IN ('IN_REVIEW', 'PENDING_EFFECTIVE', 'CANCEL_REVIEW')")"
  echo "param_change（原因以 E2E-T-M4-15- 开头） $(run -N -e "SELECT COUNT(*) FROM param_change WHERE $MINE")"
  echo "param_change（原因以 E2E-T-M4-15- 开头，按状态） $(run -N -e "SELECT CONCAT(status, '=', COUNT(*)) FROM param_change WHERE $MINE GROUP BY status ORDER BY status" | tr '\n' ' ')"
  echo "param_effective（全部） $(run -N -e "SELECT COUNT(*) FROM param_effective")"
  echo "param_rule_effective（全部） $(run -N -e "SELECT COUNT(*) FROM param_rule_effective")"
  echo "notify_outbox（这些变更的） $(run -N -e "SELECT COUNT(*) FROM notify_outbox WHERE outbox_id IN ($outbox)")"
  echo "notify_outbox（这些变更的，企业标识记 0） $(run -N -e "SELECT COUNT(*) FROM notify_outbox WHERE outbox_id IN ($outbox) AND enterprise_id = 0")"
  echo "notify_event（这些变更的） $(run -N -e "SELECT COUNT(*) FROM notify_event WHERE event_id IN ($events)")"
  echo "notify_inbox（这些变更的） $(run -N -e "SELECT COUNT(*) FROM notify_inbox WHERE event_id IN ($events)")"
  echo "notify_delivery（这些变更的） $(run -N -e "SELECT COUNT(*) FROM notify_delivery WHERE event_id IN ($events)")"
  echo "notify_delivery_attempt（这些变更的） $(run -N -e "SELECT COUNT(*) FROM notify_delivery_attempt WHERE delivery_id IN ($deliveries)")"
  echo "notify_send_queue（这些变更的） $(run -N -e "SELECT COUNT(*) FROM notify_send_queue WHERE delivery_id IN ($deliveries)")"
  echo "notify_outbox（幂等键以 param- 开头，全部） $(run -N -e "SELECT COUNT(*) FROM notify_outbox WHERE dedup_key LIKE 'param-%'")"
  echo "notify_event（幂等键以 param- 开头，全部） $(run -N -e "SELECT COUNT(*) FROM notify_event WHERE dedup_key LIKE 'param-%'")"
}
case "${1:-}" in
  count) count ;;
  clean)
    open=$(run -N -e "SELECT COUNT(*) FROM param_change WHERE $MINE AND status NOT IN ('WITHDRAWN', 'REJECTED')")
    if [ "$open" != "0" ]; then
      echo "还有 $open 条原因以 E2E-T-M4-15- 开头的变更不是已撤回、已驳回，不删。待复核的由提交人撤回；待生效的要申请撤销、再由另一个账号复核通过。" >&2
      run -e "SELECT change_no, object_key, status, cancel_status, reason FROM param_change WHERE $MINE AND status NOT IN ('WITHDRAWN', 'REJECTED')" >&2
      exit 1
    fi
    # 先删通知（要靠变更行找到它们），最后删变更行
    outbox=$(outbox_ids)
    events=$(event_ids)
    deliveries=$(delivery_ids "$events")
    run -e "DELETE FROM notify_send_queue WHERE delivery_id IN ($deliveries)"
    run -e "DELETE FROM notify_delivery_attempt WHERE delivery_id IN ($deliveries)"
    run -e "DELETE FROM notify_inbox WHERE event_id IN ($events)"
    run -e "DELETE FROM notify_delivery WHERE event_id IN ($events)"
    run -e "DELETE FROM notify_event WHERE event_id IN ($events)"
    run -e "DELETE FROM notify_outbox WHERE outbox_id IN ($outbox)"
    run -e "DELETE FROM param_change WHERE $MINE AND status IN ('WITHDRAWN', 'REJECTED')"
    count
    ;;
  *) echo "用法：$0 count|clean" >&2; exit 2 ;;
esac
