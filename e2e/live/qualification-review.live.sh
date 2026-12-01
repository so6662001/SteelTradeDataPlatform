#!/usr/bin/env bash
# PG-O03 厂家资格审核联调的预置数据：写进去（seed）、删掉（clean）、看还剩什么（count）。
# 用应用自己的账号 sdp_biz 连测试环境的业务库，只动企业标识 9675000 至 9679999 的行，
# 和名称以 E2E-T-M1-17- 开头的材料清单项。
#   e2e/live/qualification-review.live.sh seed     跑 qualification-review.live.spec.ts 之前（每跑一次之前都要重新执行）
#   e2e/live/qualification-review.live.sh clean    跑完以后
#   e2e/live/qualification-review.live.sh count    业务库里每一张带 enterprise_id 的表在这一段里还有几行，加上种子的行数
#   e2e/live/qualification-review.live.sh objects <目录>   往对象存储替身的目录里放 12 份占位的证明材料（起应用时
#       用 -Dsdp.ports.object-storage.provider=stub -Dsdp.ports.object-storage.stub.directory=<目录> 指到同一个目录；
#       用完把目录删掉）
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
  seed) run < "$here/qualification-review.live.clean.sql"; run < "$here/qualification-review.live.seed.sql" ;;
  clean) run < "$here/qualification-review.live.clean.sql" ;;
  count)
    # 不靠记性列表名：凡是有 enterprise_id 这一列的表都数一遍，没想到的表里留了行也看得出来
    for t in $(run -N -e "SELECT table_name FROM information_schema.columns WHERE table_schema = 'sdp_biz' AND column_name = 'enterprise_id' ORDER BY table_name"); do
      n=$(run -N -e "SELECT COUNT(*) FROM \`$t\` WHERE enterprise_id BETWEEN 9675000 AND 9679999" 2>/dev/null || echo "读不了")
      if [ "$n" != "0" ]; then echo "$t $n"; fi
    done
    echo "qualification_application_category $(run -N -e "SELECT COUNT(*) FROM qualification_application_category WHERE application_id BETWEEN 9675000 AND 9679999")"
    echo "qualification_application_material $(run -N -e "SELECT COUNT(*) FROM qualification_application_material WHERE application_id BETWEEN 9675000 AND 9679999")"
    echo "notify_outbox(给运营的资格待办通知，不带企业标识) $(run -N -e "SELECT COUNT(*) FROM notify_outbox WHERE enterprise_id = 0 AND dedup_key LIKE 'qualification-app-%'")"
    echo "qualification_material_item(E2E-T-M1-17-) $(run -N -e "SELECT COUNT(*) FROM qualification_material_item WHERE name LIKE 'E2E-T-M1-17-%'")"
    echo "qualification_material_item(全部) $(run -N -e "SELECT COUNT(*) FROM qualification_material_item")"
    echo "mill_qualification(种子 9200001 等) $(run -N -e "SELECT COUNT(*) FROM mill_qualification WHERE enterprise_id BETWEEN 9200000 AND 9299999")"
    echo "mill_qualification(全部) $(run -N -e "SELECT COUNT(*) FROM mill_qualification")"
    ;;
  objects)
    dir=${2:?要给对象存储替身的目录}
    mkdir -p "$dir/objects" "$dir/meta" "$dir/tmp"
    # 替身的放法：文件名是键的 SHA-256，元信息在 meta/ 下同名的 .properties 里（StubObjectStoragePort）
    body=$'%PDF-1.4\n%% E2E-T-M1-17 联调用的占位文件，不是真的证明材料\n'
    body=${body//%%/%}
    sum=$(printf '%s' "$body" | sha256sum | cut -d' ' -f1)
    size=$(printf '%s' "$body" | wc -c)
    for i in $(seq 1 12); do
      id=$((9675200 + i)); ent=$((9675001 + (i - 1) / 4))
      key="qualification/$ent/$id"
      name=$(printf '%s' "$key" | sha256sum | cut -d' ' -f1)
      printf '%s' "$body" > "$dir/objects/$name"
      printf 'objectKey=%s\ncategory=SUPPORTING_MATERIAL\ncontentType=application/pdf\nsize=%s\nsha256=%s\nstoredAt=2026-11-30T01\\:20\\:00Z\n' "$key" "$size" "$sum" > "$dir/meta/$name.properties"
    done
    echo "写了 12 份占位文件到 $dir（每份 $size 字节，SHA-256 $sum）"
    ;;
  *) echo "用法：$0 seed|clean|count|objects <目录>" >&2; exit 2 ;;
esac
