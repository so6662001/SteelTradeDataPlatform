#!/usr/bin/env bash
# PG-O02 企业管理联调的预置数据：写进去（seed）、删掉（clean）、看还剩什么（count）。
# 用应用自己的账号 sdp_biz 连测试环境的业务库，只动企业标识 9596000 至 9599999 的行。
#   e2e/live/enterprises.live.sh seed     跑 enterprises.live.spec.ts 之前（每跑一次之前都要重新执行）
#   e2e/live/enterprises.live.sh clean    跑完以后
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
root=$(cd "$here/../.." && pwd)
password=$(sed -n 's/^TIDB_PW_BIZ=//p' "$root/deploy/env.defaults")
container=${SDP_SQL_CONTAINER:-sdp-test-starrocks-1}
run() {
  docker exec -i -e MYSQL_PWD="$password" "$container" \
    mysql --protocol=tcp -h tidb -P 4000 -u sdp_biz --default-character-set=utf8mb4 sdp_biz "$@"
}
case "${1:-}" in
  seed) run < "$here/enterprises.live.clean.sql"; run < "$here/enterprises.live.seed.sql" ;;
  clean) run < "$here/enterprises.live.clean.sql" ;;
  count)
    for t in enterprise enterprise_downstream_status enterprise_status_event enterprise_ingest_quota buyer_member \
      downstream_admission agreement_signing enterprise_onboarding_step \
      notify_outbox notify_send_queue notify_delivery_attempt notify_delivery notify_inbox notify_event; do
      echo "$t $(run -N -e "SELECT COUNT(*) FROM $t WHERE enterprise_id BETWEEN 9596000 AND 9599999")"
    done
    echo "buyer $(run -N -e "SELECT COUNT(*) FROM buyer WHERE buyer_id BETWEEN 9596000 AND 9599999")"
    ;;
  *) echo "用法：$0 seed|clean|count" >&2; exit 2 ;;
esac
