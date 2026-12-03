#!/usr/bin/env bash
# PG-D08 名称可见性设置页联调的预置数据：写进去（seed）、删掉（clean）、看还剩什么（count）。
# 用应用账号 sdp_biz 连测试环境的业务库（下游服务自己的账号 sdp_downstream 对这几张表没有删除权限）。
# 替身登录的下游账号固定在种子企业 9200011 上，所以动的是这家企业名下的行：上架各表的行、幂等键是 listing-9200011-… 的通知、
# 申请标识 9680001 的准入（7J 线自己的号段）。上架各表的行只在准入是自己放的那一条时才删。
#   e2e/live/visibility.live.sh seed     跑 visibility.live.spec.ts 之前（每跑一次之前都要重新执行）。
#                                        这家企业已经有上架的行、或者有别人放的准入时不往下做，退出码 3
#   e2e/live/visibility.live.sh clean    跑完以后
#   e2e/live/visibility.live.sh count    每张表里这家企业一共几行、其中自己的几行
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
root=$(cd "$here/../.." && pwd)
password=$(sed -n 's/^TIDB_PW_BIZ=//p' "$root/deploy/env.defaults")
container=${SDP_SQL_CONTAINER:-sdp-test-starrocks-1}
run() {
  docker exec -i -e MYSQL_PWD="$password" "$container" \
    mysql --protocol=tcp -h tidb -P 4000 -u sdp_biz --default-character-set=utf8mb4 sdp_biz "$@"
}
tables="listing listing_target listing_anonymous_code listing_profile_version listing_category_declaration listing_change_log listing_declaration_check"
notify="notify_outbox notify_event"
rows() { run -N -e "SELECT COUNT(*) FROM $1 WHERE $2"; }
count() {
  for t in $tables; do echo "$t 企业9200011共 $(rows "$t" "enterprise_id = 9200011") 行"; done
  echo "downstream_admission 企业9200011共 $(rows downstream_admission "enterprise_id = 9200011") 行，自己的 $(rows downstream_admission "application_id = 9680001") 行"
  echo "downstream_admission_category 自己的 $(rows downstream_admission_category "application_id = 9680001") 行"
  for t in $notify; do echo "$t 幂等键 listing-9200011-… 的 $(rows "$t" "enterprise_id IN (0, 9200011) AND dedup_key LIKE 'listing-9200011-%'") 行"; done
}
case "${1:-}" in
  seed)
    run < "$here/visibility.live.clean.sql"
    for t in $tables; do
      n=$(rows "$t" "enterprise_id = 9200011")
      if [ "$n" != "0" ]; then echo "$t 里企业 9200011 已经有 $n 行，不是这个联调放的：先问是谁的，不往下做" >&2; exit 3; fi
    done
    n=$(rows downstream_admission "enterprise_id = 9200011")
    if [ "$n" != "0" ]; then echo "企业 9200011 已经有别人放的准入（$n 行）：先问是谁的，不往下做" >&2; exit 3; fi
    run < "$here/visibility.live.seed.sql"
    ;;
  clean) run < "$here/visibility.live.clean.sql" ;;
  count) count ;;
  *) echo "用法：$0 seed|clean|count" >&2; exit 2 ;;
esac
