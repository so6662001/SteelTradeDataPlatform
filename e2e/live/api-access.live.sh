#!/usr/bin/env bash
# PG-D02 ERP 接口接入页联调的预置数据：写进去（seed）、删掉（clean）、看还剩什么（count）。
# 用应用账号 sdp_biz 连测试环境的业务库（下游服务自己的账号 sdp_downstream 对这几张表没有删除权限）。
# 只动种子企业 9200011 上带着自己记号的行：名称以 E2E-T-M2-20- 开头的应用、申请标识 9680000011 的准入。
#   e2e/live/api-access.live.sh seed     跑 api-access.live.spec.ts 之前（每跑一次之前都要重新执行）
#   e2e/live/api-access.live.sh clean    跑完以后
#   e2e/live/api-access.live.sh count    每张表里这家企业一共几行、其中自己的几行
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
root=$(cd "$here/../.." && pwd)
password=$(sed -n 's/^TIDB_PW_BIZ=//p' "$root/deploy/env.defaults")
container=${SDP_SQL_CONTAINER:-sdp-test-starrocks-1}
run() {
  docker exec -i -e MYSQL_PWD="$password" "$container" \
    mysql --protocol=tcp -h tidb -P 4000 -u sdp_biz --default-character-set=utf8mb4 sdp_biz "$@"
}
mine="SELECT app_id FROM access_app WHERE enterprise_id = 9200011 AND app_name LIKE 'E2E-T-M2-20-%'"
count() {
  echo "$1 企业9200011共 $(run -N -e "SELECT COUNT(*) FROM $1 WHERE $2") 行，自己的 $(run -N -e "SELECT COUNT(*) FROM $1 WHERE $3") 行"
}
case "${1:-}" in
  seed) run < "$here/api-access.live.clean.sql"; run < "$here/api-access.live.seed.sql" ;;
  clean) run < "$here/api-access.live.clean.sql" ;;
  count)
    count access_app "enterprise_id = 9200011" "enterprise_id = 9200011 AND app_name LIKE 'E2E-T-M2-20-%'"
    count access_app_secret "enterprise_id = 9200011" "app_id IN ($mine)"
    count access_call_log "enterprise_id = 9200011" "enterprise_id = 9200011 AND app_id IN ($mine)"
    count downstream_admission "enterprise_id = 9200011" "application_id = 9680000011"
    count downstream_admission_category \
      "application_id IN (SELECT application_id FROM downstream_admission WHERE enterprise_id = 9200011)" "application_id = 9680000011"
    count enterprise_onboarding_step "enterprise_id = 9200011" \
      "enterprise_id = 9200011 AND step_code = 'APP_KEY' AND EXISTS (SELECT 1 FROM downstream_admission WHERE application_id = 9680000011)"
    ;;
  *) echo "用法：$0 seed|clean|count" >&2; exit 2 ;;
esac
