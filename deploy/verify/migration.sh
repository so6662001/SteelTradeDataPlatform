#!/usr/bin/env bash
# 验证 T-M0-04 在部署侧做的三件事：交易库的迁移、月分区维护、分析库的建表脚本执行器。
# 先用 deploy/env.sh up 把测试环境起起来，再运行这个脚本。约 1 分钟。
# 验证用的表都以 it_ 开头，跑完删掉；不动正式的表和正式的版本记录。
#
# 用法：deploy/verify/migration.sh

set -uo pipefail
cd "$(dirname "$0")/.."
# shellcheck source=../lib.sh
. ./lib.sh
load_env

FAILED=0
pass() { printf '通过  %s\n' "$1"; }
fail() { printf '失败  %s\n' "$1"; FAILED=$((FAILED + 1)); }

WORK=$(mktemp -d)
RULES="$WORK/partitions.conf"
DDL="$WORK/ddl"
LOG="$WORK/last.log"
mkdir -p "$DDL"

tidb() { tidb_root -N "$@"; }
sr() { starrocks_root -N "$@"; }

cleanup() {
  tidb -e "DROP TABLE IF EXISTS sdp_detail.it_part_drop, sdp_audit.it_part_archive, sdp_biz.it_part_plain" >/dev/null 2>&1
  sr -e "DROP TABLE IF EXISTS sdp_fact.it_schema_history FORCE; DROP TABLE IF EXISTS sdp_fact.it_ddl_a FORCE;
         DROP TABLE IF EXISTS sdp_fact.it_ddl_b FORCE; DROP TABLE IF EXISTS sdp_fact.it_ddl_c FORCE" >/dev/null 2>&1
  rm -rf "$WORK"
}
trap cleanup EXIT
cleanup
mkdir -p "$DDL"

# 用法：run 期望(0 或 nonzero) 命令...   输出留在 $LOG
run() {
  local want=$1 rc; shift
  "$@" >"$LOG" 2>&1
  rc=$?
  if [ "$want" = 0 ]; then [ "$rc" = 0 ]; else [ "$rc" != 0 ]; fi
}
said() { grep -q -- "$1" "$LOG"; }
show_log() { sed 's/^/      /' "$LOG"; }

partitions_of() { tidb -e "SELECT IFNULL(GROUP_CONCAT(partition_name ORDER BY partition_ordinal_position), '') FROM information_schema.partitions WHERE table_schema = '$1' AND table_name = '$2'"; }
regions_of() { tidb -e "SHOW TABLE $1 PARTITION ($2) REGIONS" | awk -F'\t' '$2 !~ /_i_/' | wc -l | tr -d ' '; }
merge_denied() { tidb -e "SELECT COUNT(*) FROM information_schema.attributes WHERE id = 'schema/$1/$2/$3' AND attributes LIKE '%merge_option=deny%'"; }

# ------------------------------------------------------------ 1
step "1. 交易库的迁移"

if run 0 ./migrate.sh migrate && said 'sdp_biz：.*up to date' && said 'sdp_detail：.*up to date'; then
  pass "重复执行迁移：不重复执行已经执行过的版本"
else
  fail "重复执行迁移"; show_log
fi
if run 0 ./migrate.sh validate; then pass "校验通过：已执行的脚本没有被改动"; else fail "校验"; show_log; fi

by=$(tidb -e "SELECT GROUP_CONCAT(DISTINCT installed_by) FROM (
  SELECT installed_by FROM sdp_biz.flyway_schema_history UNION ALL
  SELECT installed_by FROM sdp_detail.flyway_schema_history) t")
if [ "$by" = sdp_migrator ]; then
  pass "迁移是用 sdp_migrator 账号执行的，每个库各有自己的历史表"
else
  fail "迁移应当用 sdp_migrator 执行，历史表里记的是：$by"
fi

for db in biz audit detail pool; do
  for f in migration/tidb/$db/V*.sql; do
    [ -f "$f" ] || continue
    table=$(grep -ioE 'CREATE TABLE +[a-z0-9_]+' "$f" | head -1 | awk '{print $3}')
    [ -n "$table" ] || continue
    n=$(tidb -e "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = 'sdp_$db' AND table_name = '$table'")
    if [ "$n" = 1 ]; then pass "$(basename "$f") 建的表 sdp_$db.$table 在它该在的库里"; else fail "sdp_$db.$table 不存在"; fi
  done
done

# 同一台机器上第二个迁移进程会被拒绝。占住锁的是当前这个脚本的进程号，一定活着
mkdir -p .runtime/migrate.lock && echo $$ >.runtime/migrate.lock/pid
if run nonzero ./migrate.sh migrate && said '另一个 migrate.sh 正在执行'; then
  pass "已经有一个迁移在执行时，第二个被拒绝（迁移只由一个地方执行）"
else
  fail "第二个迁移进程没有被拒绝"; show_log
fi
rm -rf .runtime/migrate.lock

if run nonzero tidb_sql sdp_processor "$TIDB_PW_PROCESSOR" -e "CREATE TABLE sdp_detail.it_part_plain (id INT PRIMARY KEY)"; then
  pass "应用账号（sdp_processor）不能建表"
else
  fail "应用账号（sdp_processor）不应该能建表"
fi

# ------------------------------------------------------------ 2
step "2. 月分区维护（用 it_ 开头的临时表和临时规则文件，日期固定）"

tidb -e "
  CREATE TABLE sdp_detail.it_part_drop (
    enterprise_id BIGINT NOT NULL, biz_date DATE NOT NULL, row_id BIGINT NOT NULL, qty DECIMAL(18,3) NOT NULL,
    PRIMARY KEY (enterprise_id, biz_date, row_id) CLUSTERED
  ) PARTITION BY RANGE COLUMNS (biz_date) (
    PARTITION p202601 VALUES LESS THAN ('2026-02-01'),
    PARTITION p202602 VALUES LESS THAN ('2026-03-01'),
    PARTITION p202603 VALUES LESS THAN ('2026-04-01'));
  INSERT INTO sdp_detail.it_part_drop VALUES (1, '2026-01-15', 1, 1), (1, '2026-02-15', 2, 1), (1, '2026-03-15', 3, 1);
  CREATE TABLE sdp_audit.it_part_archive (
    enterprise_id BIGINT NOT NULL, biz_date DATE NOT NULL, row_id BIGINT NOT NULL,
    PRIMARY KEY (enterprise_id, biz_date, row_id) CLUSTERED
  ) PARTITION BY RANGE COLUMNS (biz_date) (
    PARTITION p202601 VALUES LESS THAN ('2026-02-01'),
    PARTITION p202602 VALUES LESS THAN ('2026-03-01'),
    PARTITION p202603 VALUES LESS THAN ('2026-04-01'));
  CREATE TABLE sdp_biz.it_part_plain (id INT PRIMARY KEY);" || { echo "准备临时表失败"; exit 2; }

cat >"$RULES" <<'EOF'
# 表                       提前  保留  过期处理  预切分
sdp_detail.it_part_drop     2     1     drop      0:1000000:4
sdp_audit.it_part_archive   1     1     archive   -
EOF
P=(./migrate.sh partitions)
R=(--rules "$RULES")

before=$(partitions_of sdp_detail it_part_drop)
if run 0 "${P[@]}" plan "${R[@]}" --today 2026-03-15 && said '计划    ALTER TABLE `sdp_detail`.`it_part_drop` ADD PARTITION' \
    && [ "$(partitions_of sdp_detail it_part_drop)" = "$before" ]; then
  pass "plan 只打印要做的事，不改表"
else
  fail "plan 不应该改表"; show_log
fi

if run nonzero "${P[@]}" check "${R[@]}" --today 2026-03-15 && said '没建    sdp_detail.it_part_drop 的分区 p202604'; then
  pass "check 能发现分区没有提前建好，并指出是哪张表哪个分区"
else
  fail "check 没有发现缺的分区"; show_log
fi

if run 0 "${P[@]}" apply "${R[@]}" --today 2026-03-15; then
  pass "apply 成功"
else
  fail "apply"; show_log
fi
got=$(partitions_of sdp_detail it_part_drop)
if [ "$got" = "p202602,p202603,p202604,p202605" ]; then
  pass "按 2026-03-15 算：提前建了 4、5 月的分区，过了保留期的 1 月分区整分区删除，2 月留着（实际：$got）"
else
  fail "分区应为 p202602,p202603,p202604,p202605，实际 $got"; show_log
fi
left=$(tidb -e "SELECT COUNT(*) FROM sdp_detail.it_part_drop")
[ "$left" = 2 ] && pass "删掉的只是过期分区里的数据，别的分区的数据还在" || fail "删分区以后剩 $left 行，应为 2"
r4=$(regions_of sdp_detail.it_part_drop p202604); r5=$(regions_of sdp_detail.it_part_drop p202605)
if [ "$r4" -ge 4 ] && [ "$r5" -ge 4 ]; then
  pass "新分区已按企业标识的范围预切分（4 月 $r4 块，5 月 $r5 块）"
else
  fail "新分区没有预切分（4 月 $r4 块，5 月 $r5 块）"; show_log
fi
if [ "$(merge_denied sdp_detail it_part_drop p202604)" = 1 ] && [ "$(merge_denied sdp_detail it_part_drop p202603)" = 0 ]; then
  pass "新分区标了“空的数据块不合并”，已经在写的当月分区没有动"
else
  fail "合并标记不对"
fi
got=$(partitions_of sdp_audit it_part_archive)
if [ "$got" = "p202601,p202602,p202603,p202604" ] && said '待归档  sdp_audit.it_part_archive 的分区 p202601'; then
  pass "过期处理是 archive 的表：过期分区只列出来，不删"
else
  fail "archive 的表不应该被删分区，实际 $got"; show_log
fi

if run 0 "${P[@]}" apply "${R[@]}" --today 2026-03-15 && ! said '已执行' && [ "$(partitions_of sdp_detail it_part_drop)" = "p202602,p202603,p202604,p202605" ]; then
  pass "重复执行：没有要做的事，不报错"
else
  fail "重复执行"; show_log
fi
if run 0 "${P[@]}" check "${R[@]}" --today 2026-03-15; then pass "apply 之后 check 通过"; else fail "apply 之后 check 应当通过"; show_log; fi

if run 0 "${P[@]}" apply "${R[@]}" --today 2026-05-02 && [ "$(partitions_of sdp_detail it_part_drop)" = "p202604,p202605,p202606,p202607" ] \
    && [ "$(merge_denied sdp_detail it_part_drop p202604)" = 0 ] && [ "$(merge_denied sdp_detail it_part_drop p202607)" = 1 ]; then
  pass "日期走到 2026-05-02：再往后建两个月，删掉过期的 2、3 月，已经过去的 4 月去掉“不合并”标记"
else
  fail "日期推进以后的结果不对：$(partitions_of sdp_detail it_part_drop)"; show_log
fi

if run nonzero "${P[@]}" drop-archived sdp_audit.it_part_archive p202604 "${R[@]}" --today 2026-05-02 && said '还没过保留期'; then
  pass "drop-archived 拒绝删除没过保留期的分区"
else
  fail "drop-archived 不应该删没过保留期的分区"; show_log
fi
if run nonzero "${P[@]}" drop-archived sdp_detail.it_part_drop p202604 "${R[@]}" --today 2026-12-02 && said '不是 archive'; then
  pass "drop-archived 只用于过期处理是 archive 的表"
else
  fail "drop-archived 对非 archive 的表应当拒绝"; show_log
fi
if run 0 "${P[@]}" drop-archived sdp_audit.it_part_archive p202601 "${R[@]}" --today 2026-05-02 \
    && [[ "$(partitions_of sdp_audit it_part_archive)" != *p202601* ]]; then
  pass "归档完成以后，drop-archived 删除指定的过期分区"
else
  fail "drop-archived"; show_log
fi

echo 'sdp_biz.it_part_plain 2 1 drop -' >"$RULES"
if run nonzero "${P[@]}" apply "${R[@]}" --today 2026-03-15 && said '不是分区表'; then
  pass "规则里登记了不是分区表的表：报错，不执行"
else
  fail "规则里登记了不是分区表的表应当报错"; show_log
fi
echo 'sdp_detail.it_part_drop 2 0 drop -' >"$RULES"
if run nonzero "${P[@]}" plan "${R[@]}" --today 2026-05-02 && said '保留月数至少是 1'; then
  pass "保留月数写成 0：报错，不执行（防止写错一个数把当月以前的分区全删掉）"
else
  fail "保留月数写成 0 应当报错"; show_log
fi
echo 'mysql.user 2 1 drop -' >"$RULES"
if run nonzero "${P[@]}" plan "${R[@]}" --today 2026-05-02 && said '表名不对'; then
  pass "规则里写了四个业务库以外的表：报错，不执行"
else
  fail "规则里写了别的库的表应当报错"; show_log
fi
if run nonzero tidb_sql sdp_processor "$TIDB_PW_PROCESSOR" -e "ALTER TABLE sdp_detail.it_part_drop ADD PARTITION (PARTITION p202608 VALUES LESS THAN ('2026-09-01'))" \
   && run nonzero tidb_sql sdp_processor "$TIDB_PW_PROCESSOR" -e "ALTER TABLE sdp_detail.it_part_drop DROP PARTITION p202604"; then
  pass "应用账号（sdp_processor）不能加分区、删分区"
else
  fail "应用账号不应该能加分区、删分区"
fi
if run 0 ./migrate.sh partitions check; then
  pass "正式的规则文件（migration/tidb/partitions.conf）检查通过"
else
  fail "正式的规则文件检查"; show_log
fi

# ------------------------------------------------------------ 3
step "3. 分析库的建表脚本执行器（用临时目录和 it_ 开头的版本记录表）"

D=(./starrocks-ddl.sh)
T=(--dir "$DDL" --table it_schema_history)
cat >"$DDL/V001__history.sql" <<'EOF'
CREATE TABLE IF NOT EXISTS sdp_fact.it_schema_history (
  version INT NOT NULL, script VARCHAR(255) NOT NULL, checksum VARCHAR(64) NOT NULL, executed_at DATETIME NOT NULL
) PRIMARY KEY (version) DISTRIBUTED BY HASH (version) BUCKETS {{STARROCKS_BUCKETS_TINY}}
PROPERTIES ('replication_num' = '{{STARROCKS_REPLICATION_NUM}}');
EOF
cat >"$DDL/V002__table_a.sql" <<'EOF'
-- 说明里出现 BUCKETS 8 不算写死
CREATE TABLE IF NOT EXISTS sdp_fact.it_ddl_a (id INT NOT NULL, v INT) PRIMARY KEY (id)
DISTRIBUTED BY HASH (id) BUCKETS {{STARROCKS_BUCKETS_TINY}} PROPERTIES ('replication_num' = '{{STARROCKS_REPLICATION_NUM}}');
EOF

if run nonzero "${D[@]}" status "${T[@]}" && said '没执行  V001__history.sql' && said '没执行  V002__table_a.sql'; then
  pass "status 能发现没执行的脚本"
else
  fail "status 应当报告没执行的脚本"; show_log
fi
if run 0 "${D[@]}" apply "${T[@]}" && [ "$(sr -e 'SELECT GROUP_CONCAT(version ORDER BY version) FROM sdp_fact.it_schema_history')" = "1,2" ]; then
  pass "第一次执行：按版本号顺序执行了两个脚本，版本记录表里记了 1、2"
else
  fail "第一次执行"; show_log
fi
replicas=$(sr -e "SHOW CREATE TABLE sdp_fact.it_ddl_a" | grep -o '"replication_num" = "[0-9]*"')
if [ "$replicas" = "\"replication_num\" = \"${STARROCKS_REPLICATION_NUM}\"" ]; then
  pass "副本数取的是环境的值（$replicas），脚本里没有写死"
else
  fail "副本数应当取环境的值，实际 $replicas"
fi
first_time=$(sr -e 'SELECT MAX(executed_at) FROM sdp_fact.it_schema_history')
cat >"$DDL/V003__table_b.sql" <<'EOF'
CREATE TABLE IF NOT EXISTS sdp_fact.it_ddl_b (id INT NOT NULL, v INT) PRIMARY KEY (id)
DISTRIBUTED BY HASH (id) BUCKETS {{STARROCKS_BUCKETS_TINY}} PROPERTIES ('replication_num' = '{{STARROCKS_REPLICATION_NUM}}');
EOF
sleep 1
if run 0 "${D[@]}" apply "${T[@]}" && said '已执行 V003__table_b.sql' && ! said '已执行 V001' && ! said '已执行 V002' \
    && [ "$(sr -e "SELECT COUNT(*) FROM sdp_fact.it_schema_history WHERE version <= 2 AND executed_at <= '$first_time'")" = 2 ]; then
  pass "新加一个版本：只执行新加的，已执行过的不再执行"
else
  fail "增量执行"; show_log
fi
if run 0 "${D[@]}" apply "${T[@]}" && said '没有新的要执行' && run 0 "${D[@]}" status "${T[@]}"; then
  pass "重复执行：不报错，不重复执行；status 通过"
else
  fail "重复执行"; show_log
fi

cp "$DDL/V002__table_a.sql" "$WORK/V002.bak"
echo '-- 改了一行' >>"$DDL/V002__table_a.sql"
if run nonzero "${D[@]}" apply "${T[@]}" && said 'V002__table_a.sql 在执行以后被改动了' && run nonzero "${D[@]}" status "${T[@]}"; then
  pass "已执行的脚本被改动：apply 和 status 都报错"
else
  fail "已执行的脚本被改动应当报错"; show_log
fi
mv "$DDL/V002__table_a.sql" "$WORK/V002.changed"
if run nonzero "${D[@]}" apply "${T[@]}" && said '脚本文件不见了'; then
  pass "已执行的脚本被删掉：报错"
else
  fail "已执行的脚本被删掉应当报错"; show_log
fi
cp "$WORK/V002.bak" "$DDL/V002__table_a.sql"

sr -e "DELETE FROM sdp_fact.it_schema_history WHERE version = 2" >/dev/null
if run nonzero "${D[@]}" apply "${T[@]}" && said '比已执行到的版本 3 小'; then
  pass "版本号比已执行到的版本小的新脚本：报错，不执行（版本号必须递增）"
else
  fail "版本号倒退应当报错"; show_log
fi
sr -e "INSERT INTO sdp_fact.it_schema_history VALUES (2, 'V002__table_a.sql', '$(file_sha256 "$DDL/V002__table_a.sql")', NOW())" >/dev/null

cat >"$DDL/V004__table_c.sql" <<'EOF'
CREATE TABLE IF NOT EXISTS sdp_fact.it_ddl_c (id INT NOT NULL, v INT) PRIMARY KEY (id)
DISTRIBUTED BY HASH (id) BUCKETS 4 PROPERTIES ('replication_num' = '1');
EOF
if run nonzero "${D[@]}" apply "${T[@]}" && said '副本数写死了' && said '分桶数写死了' \
    && [ "$(sr -e "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = 'sdp_fact' AND table_name = 'it_ddl_c'")" = 0 ]; then
  pass "脚本里把副本数、分桶数写死：报错，一个脚本都不执行"
else
  fail "写死副本数、分桶数应当报错"; show_log
fi
cat >"$DDL/V004__table_c.sql" <<'EOF'
CREATE EXTERNAL CATALOG it_tidb PROPERTIES ("type" = "jdbc", "jdbc_uri" = "jdbc:mysql://tidb:4000");
EOF
if run nonzero "${D[@]}" apply "${T[@]}" && said '不建外部目录' && [ -z "$(sr -e 'SHOW CATALOGS' | awk '{print $1}' | grep -x it_tidb)" ]; then
  pass "脚本里建指向交易库的外部目录：报错，不执行"
else
  fail "建外部目录应当报错"; show_log
  starrocks_root -e 'DROP CATALOG IF EXISTS it_tidb' >/dev/null 2>&1
fi
rm -f "$DDL/V004__table_c.sql"
cp "$WORK/V002.bak" "$DDL/V2__table_d.sql"
if run nonzero "${D[@]}" apply "${T[@]}" && said '文件名要写成'; then
  pass "文件名不合约定：报错"
else
  fail "文件名不合约定应当报错"; show_log
fi
rm -f "$DDL/V2__table_d.sql"

if run 0 ./starrocks-ddl.sh status; then
  pass "正式的建表脚本（init/starrocks/ddl）：已执行到最新，没有被改动"
else
  fail "正式的建表脚本检查"; show_log
fi

printf '\n'
if [ "$FAILED" -eq 0 ]; then
  echo "验证全部通过"
else
  echo "有 $FAILED 项没有通过"
  exit 1
fi
