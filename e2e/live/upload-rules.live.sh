#!/usr/bin/env bash
# PG-D04 上传条件规则页联调（upload-rules.live.spec.ts）留在业务库里的数据：删掉（clean）、看还剩什么（count）。
# 用应用账号 sdp_biz 连测试环境的业务库（下游服务自己的账号 sdp_downstream 对规则版本表没有删除权限）。
# 替身登录的账号固定在种子企业 9200011 上，联调写的行都在这家企业名下；草稿没有地方做记号，所以这里按企业删：
# 跑联调之前先 count，这家企业在规则版本表里已经有行就不要跑（不是这个用例留下的，先问是谁的）。
# 这家企业没有通过的准入时后端不写入驻进度；count 把入驻进度里“上传条件规则”这一步也数出来，应该是 0。
#   e2e/live/upload-rules.live.sh count    跑之前、clean 之后各看一次
#   e2e/live/upload-rules.live.sh clean    跑完以后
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
  clean) run -e "DELETE FROM upload_rule_version WHERE enterprise_id = 9200011" ;;
  count)
    echo "upload_rule_version 企业9200011共 $(run -N -e "SELECT COUNT(*) FROM upload_rule_version WHERE enterprise_id = 9200011") 行，其中变更说明带 E2E-T-M2-22- 的 $(run -N -e "SELECT COUNT(*) FROM upload_rule_version WHERE enterprise_id = 9200011 AND change_note LIKE 'E2E-T-M2-22-%'") 行"
    echo "upload_rule_version 企业号段9685000至9689999共 $(run -N -e "SELECT COUNT(*) FROM upload_rule_version WHERE enterprise_id BETWEEN 9685000 AND 9689999") 行"
    echo "upload_rule_version 全表共 $(run -N -e "SELECT COUNT(*) FROM upload_rule_version") 行"
    echo "enterprise_onboarding_step 企业9200011共 $(run -N -e "SELECT COUNT(*) FROM enterprise_onboarding_step WHERE enterprise_id = 9200011") 行"
    ;;
  *) echo "用法：$0 count|clean" >&2; exit 2 ;;
esac
