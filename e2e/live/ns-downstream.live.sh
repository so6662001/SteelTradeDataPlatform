#!/usr/bin/env bash
# PG-O05 非钢材下游准入与申报核对联调的预置数据：写进去（seed）、删掉（clean）、看还剩什么（count）。
# 用应用自己的账号 sdp_biz 连测试环境的业务库，只动企业标识 9675000 至 9679999 的行，
# 和原因以 E2E-T-M1-20- 开头的规模档（非钢材）变更。
#   e2e/live/ns-downstream.live.sh seed     跑 ns-downstream.live.spec.ts 之前（每跑一次之前都要重新执行）
#   e2e/live/ns-downstream.live.sh clean    跑完以后
#   e2e/live/ns-downstream.live.sh count    业务库里每一张带 enterprise_id 的表在这一段里还有几行，加上参数变更和不带企业标识的通知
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
  seed) run < "$here/ns-downstream.live.clean.sql"; run < "$here/ns-downstream.live.seed.sql" ;;
  clean) run < "$here/ns-downstream.live.clean.sql" ;;
  count)
    # 不靠记性列表名：凡是有 enterprise_id 这一列的表都数一遍，没想到的表里留了行也看得出来
    for t in $(run -N -e "SELECT table_name FROM information_schema.columns WHERE table_schema = 'sdp_biz' AND column_name = 'enterprise_id' ORDER BY table_name"); do
      n=$(run -N -e "SELECT COUNT(*) FROM \`$t\` WHERE enterprise_id BETWEEN 9675000 AND 9679999" 2>/dev/null || echo "读不了")
      if [ "$n" != "0" ]; then echo "$t $n"; fi
    done
    echo "downstream_admission_category $(run -N -e "SELECT COUNT(*) FROM downstream_admission_category WHERE application_id BETWEEN 9675000 AND 9679999")"
    echo "param_change(NS_SCALE_BAND，原因以 E2E-T-M1-20- 开头) $(run -N -e "SELECT COUNT(*) FROM param_change WHERE param_type = 'NS_SCALE_BAND' AND reason LIKE 'E2E-T-M1-20-%'")"
    echo "param_change(NS_SCALE_BAND，原因以 E2E-T-M1-20- 开头，在途：待复核、待生效、撤销待复核) $(run -N -e "SELECT COUNT(*) FROM param_change WHERE param_type = 'NS_SCALE_BAND' AND reason LIKE 'E2E-T-M1-20-%' AND status IN ('IN_REVIEW', 'PENDING_EFFECTIVE', 'CANCEL_REVIEW')")"
    echo "param_change(全部，在途) $(run -N -e "SELECT COUNT(*) FROM param_change WHERE status IN ('IN_REVIEW', 'PENDING_EFFECTIVE', 'CANCEL_REVIEW')")"
    echo "param_change(NS_SCALE_BAND，全部) $(run -N -e "SELECT COUNT(*) FROM param_change WHERE param_type = 'NS_SCALE_BAND'")"
    echo "param_change(全部) $(run -N -e "SELECT COUNT(*) FROM param_change")"
    echo "param_effective(全部) $(run -N -e "SELECT COUNT(*) FROM param_effective")"
    echo "param_rule_effective(全部) $(run -N -e "SELECT COUNT(*) FROM param_rule_effective")"
    echo "notify_outbox(不带企业标识的) $(run -N -e "SELECT COUNT(*) FROM notify_outbox WHERE enterprise_id = 0")"
    echo "notify_event(不带企业标识的) $(run -N -e "SELECT COUNT(*) FROM notify_event WHERE enterprise_id = 0")"
    echo "notify_outbox(全部) $(run -N -e "SELECT COUNT(*) FROM notify_outbox")"
    echo "downstream_admission(全部) $(run -N -e "SELECT COUNT(*) FROM downstream_admission")"
    echo "listing_declaration_check(全部) $(run -N -e "SELECT COUNT(*) FROM listing_declaration_check")"
    echo "enterprise(全部) $(run -N -e "SELECT COUNT(*) FROM enterprise")"
    ;;
  *) echo "用法：$0 seed|clean|count" >&2; exit 2 ;;
esac
