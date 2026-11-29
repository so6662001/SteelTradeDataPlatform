#!/usr/bin/env bash
# 交易库（TiDB）的迁移和月分区维护。全系统只有这一处执行建表、改表，用 sdp_migrator 账号。
# 应用启动时不执行迁移，应用的账号也没有建表、改表的权限。说明见 deploy/README.md。
#
#   deploy/migrate.sh                    先迁移，再做一遍月分区维护（deploy/env.sh up 调的就是这个）
#   deploy/migrate.sh migrate [库]       执行迁移。库是 biz、audit、detail、pool 之一，不写就是全部
#   deploy/migrate.sh info [库]          看每个版本的执行情况
#   deploy/migrate.sh validate [库]      校验已执行的脚本有没有被改动
#   deploy/migrate.sh repair 库          迁移脚本执行到一半失败、手工清理以后，修复历史表
#   deploy/migrate.sh partitions plan    只打印月分区维护要做什么，不执行
#   deploy/migrate.sh partitions apply   执行月分区维护：提前建分区、预切分、处理过期分区
#   deploy/migrate.sh partitions check   检查月分区是不是都提前建好了（有没建的就返回非零）
#   deploy/migrate.sh partitions drop-archived 库名.表名 分区名   归档完成以后，删除一个已过期的分区
#
# partitions 后面可以加（测试用）：--today 2026-11-28 把这一天当作今天；--rules 文件 换一份规则文件
#
# 几份代码（几个 git 工作区）共用一套测试环境并行开发时，各自只带着自己那几个迁移脚本，
# 库里却已经有别人执行过的版本。这时设 SDP_MIGRATE_PARALLEL=1：允许补执行比库里最新版本小的版本，
# 本地没有而库里已经执行的版本不算错，并且整台机器上只让一个 migrate.sh 在执行。
# 只给并行开发用：合并以后在主目录不带这个开关再校验一遍；deploy/env.sh 不认这个开关。

set -euo pipefail

START_DIR=$PWD
DEPLOY_DIR="$(cd "$(dirname "$0")" && pwd)"
cd "$DEPLOY_DIR"
# shellcheck source=lib.sh
. ./lib.sh

MIGRATION_DIR="$DEPLOY_DIR/migration/tidb"
DATABASES=(biz audit detail pool)
LOCK_DIR="$DEPLOY_DIR/.runtime/migrate.lock"

usage() { sed -n '2,15p' "$0" | sed 's/^# \{0,1\}//'; }

# ---------------------------------------------------------------- 同一台机器上不许两个同时跑
# Flyway 在 TiDB 上挡不住两个进程同时迁移（OQ-007）。这把锁只管得了同一台机器；
# 上线时由部署流程保证只有一个地方在执行。

acquire_lock() {
  mkdir -p "$(dirname "$LOCK_DIR")"
  if ! mkdir "$LOCK_DIR" 2>/dev/null; then
    local owner
    owner=$(cat "$LOCK_DIR/pid" 2>/dev/null || true)
    if [ -n "$owner" ] && kill -0 "$owner" 2>/dev/null; then
      die "另一个 migrate.sh 正在执行（进程号 $owner）。迁移只能由一个地方执行，等它结束再来"
    fi
    # 上一次没有正常退出，留下了锁
    rm -rf "$LOCK_DIR"
    mkdir "$LOCK_DIR" || die "拿不到迁移锁 $LOCK_DIR"
  fi
  echo $$ >"$LOCK_DIR/pid"
  trap 'rm -rf "$LOCK_DIR"' EXIT
}

# ---------------------------------------------------------------- 迁移（Flyway）

has_migrations() { compgen -G "$MIGRATION_DIR/$1/V*.sql" >/dev/null; }

check_database_name() {
  local db
  for db in "${DATABASES[@]}"; do
    [ "$db" = "$1" ] && return 0
  done
  die "不认识的库：$1（只能是 ${DATABASES[*]}）"
}

# 用法：flyway_run 库 命令 [其他参数]。Flyway 在容器里运行，本机不用装。密码走环境变量，不出现在命令行里。
flyway_run() {
  local db=$1; shift
  docker run --rm --network "${MIGRATE_NETWORK}" \
    -v "$MIGRATION_DIR/$db:/flyway/sql:ro" \
    -e FLYWAY_USER=sdp_migrator -e FLYWAY_PASSWORD="$TIDB_PW_MIGRATOR" \
    "flyway/flyway:${FLYWAY_VERSION}" \
    -url="jdbc:mysql://${MIGRATE_TIDB_ADDRESS}/sdp_${db}" \
    -locations=filesystem:/flyway/sql -table=flyway_schema_history \
    -connectRetries=3 -cleanDisabled=true -validateMigrationNaming=true \
    -baselineOnMigrate=false -mixed=false -group=false \
    "${FLYWAY_ORDER_ARGS[@]}" \
    "$@"
}

flyway_each() {
  local command=$1 only=${2:-} db log rc
  [ -z "$only" ] || check_database_name "$only"
  for db in "${DATABASES[@]}"; do
    [ -z "$only" ] || [ "$db" = "$only" ] || continue
    if ! has_migrations "$db"; then
      say "sdp_$db：还没有迁移脚本，跳过"
      continue
    fi
    log=$(mktemp)
    rc=0
    flyway_run "$db" "$command" >"$log" 2>&1 || rc=$?
    if [ "$rc" -ne 0 ]; then
      cat "$log" >&2
      rm -f "$log"
      die "sdp_$db 的 $command 失败。TiDB 的建表改表不能回滚：先看上面的输出，手工清理执行了一半的内容，再运行 deploy/migrate.sh repair $db"
    fi
    case $command in
      migrate)
        grep -E 'Successfully applied|is up to date|No migration necessary|Migrating schema' "$log" \
          | sed "s/^/sdp_$db：/" || true
        ;;
      validate) say "sdp_$db：校验通过，已执行的脚本没有被改动" ;;
      *) cat "$log" ;;
    esac
    rm -f "$log"
  done
}

cmd_migrate() {
  step "执行交易库的迁移（账号 sdp_migrator，Flyway ${FLYWAY_VERSION}）"
  flyway_each migrate "${1:-}"
}

# ---------------------------------------------------------------- 月分区维护
# 规则文件每行一张表：库名.表名  提前建几个月  保留几个月  过期处理  预切分
# 规则放在版本库的文件里而不放在数据库表里：应用的账号对库里的表有写权限，规则放在表里，
# 应用就能通过改规则间接触发删分区，等于绕过了“应用没有建表改表权限”这条边界。

RULES_FILE="$MIGRATION_DIR/partitions.conf"
TODAY=""
MODE=plan
PENDING_ADD=0
ACTIONS=0

# 只用 -e 给 SQL，标准输入接到空设备：不然在 while read 循环里调用时会把循环的输入吃掉
sql_migrator() { tidb_migrator -N --raw "$@" </dev/null; }

month_index() { echo $(( 10#${1:0:4} * 12 + 10#${1:4:2} - 1 )); }
index_month() { printf '%04d%02d' $(( $1 / 12 )) $(( $1 % 12 + 1 )); }
index_first_day() { printf '%04d-%02d-01' $(( $1 / 12 )) $(( $1 % 12 + 1 )); }

# 做一件事：plan 时只打印，apply 时执行
act() {
  local sql=$1
  ACTIONS=$((ACTIONS + 1))
  if [ "$MODE" = apply ]; then
    sql_migrator -e "$sql" >/dev/null || die "执行失败：$sql"
    say "已执行  $sql"
  else
    say "计划    $sql"
  fi
}

# 预切分要给出主键每一列的值。企业标识以外的列填各自类型的最小值
split_tuple() {
  local schema=$1 table=$2 first=$3 columns tuple="" name type n=0
  columns=$(sql_migrator -e "
    SELECT s.column_name, c.data_type FROM information_schema.statistics s
    JOIN information_schema.columns c
      ON c.table_schema = s.table_schema AND c.table_name = s.table_name AND c.column_name = s.column_name
    WHERE s.table_schema = '$schema' AND s.table_name = '$table' AND s.index_name = 'PRIMARY'
    ORDER BY s.seq_in_index")
  [ -n "$columns" ] || die "$schema.$table 没有主键，不能预切分"
  while IFS=$'\t' read -r name type; do
    n=$((n + 1))
    if [ "$n" = 1 ]; then
      case $type in
        bigint|int) tuple="$first" ;;
        *) die "$schema.$table 的主键第一列 $name 不是整数（应当是企业标识），不能按企业标识的范围预切分" ;;
      esac
      continue
    fi
    case $type in
      tinyint|smallint|mediumint|int|bigint|decimal) tuple+=", 0" ;;
      date) tuple+=", '1970-01-01'" ;;
      datetime|timestamp) tuple+=", '1970-01-01 00:00:00'" ;;
      char|varchar|binary|varbinary) tuple+=", ''" ;;
      *) die "$schema.$table 的主键列 $name 的类型 $type 不支持预切分" ;;
    esac
  done <<<"$columns"
  say "$tuple"
}

region_count() {
  sql_migrator -e "SHOW TABLE \`$1\`.\`$2\` PARTITION (\`$3\`) REGIONS" | awk -F'\t' '$2 !~ /_i_/' | wc -l | tr -d ' '
}

merge_denied() {
  local n
  n=$(sql_migrator -e "SELECT COUNT(*) FROM information_schema.attributes
    WHERE id = 'schema/$1/$2/$3' AND attributes LIKE '%merge_option=deny%'")
  [ "$n" != 0 ]
}

# 处理一张表。参数：库名.表名 提前月数 保留月数 过期处理 预切分
maintain_table() {
  local qualified=$1 ahead=$2 retain=$3 action=$4 presplit=$5
  [[ $qualified =~ ^(sdp_(biz|audit|detail|pool))\.([a-z][a-z0-9_]*)$ ]] \
    || die "规则里的表名不对：$qualified（要写成 库名.表名，库名是 sdp_biz、sdp_audit、sdp_detail、sdp_pool 之一）"
  local schema=${BASH_REMATCH[1]} table=${BASH_REMATCH[3]}
  [[ $ahead =~ ^[0-9]+$ ]] && [ "$ahead" -ge 1 ] && [ "$ahead" -le 24 ] \
    || die "$qualified：提前建的月数要在 1 到 24 之间，现在是 $ahead"
  [[ $retain =~ ^([0-9]+|-)$ ]] || die "$qualified：保留月数要写数字，不过期写 -，现在是 $retain"
  [ "$retain" = - ] || [ "$retain" -ge 1 ] || die "$qualified：保留月数至少是 1"
  case $action in
    drop|archive|keep) ;;
    *) die "$qualified：过期处理只能是 drop（直接删）、archive（归档以后再删）、keep（不处理），现在是 $action" ;;
  esac
  [ "$retain" != - ] || [ "$action" = keep ] || die "$qualified：不过期的表，过期处理要写 keep"
  local split_low="" split_high="" split_regions=0
  if [ "$presplit" != - ]; then
    [[ $presplit =~ ^([0-9]+):([0-9]+):([0-9]+)$ ]] \
      || die "$qualified：预切分要写成 企业标识下限:企业标识上限:块数，不预切分写 -，现在是 $presplit"
    split_low=${BASH_REMATCH[1]} split_high=${BASH_REMATCH[2]} split_regions=${BASH_REMATCH[3]}
    [ "$split_regions" -ge 2 ] && [ "$split_regions" -le 1024 ] || die "$qualified：预切分的块数要在 2 到 1024 之间"
  fi

  local rows
  rows=$(sql_migrator -e "
    SELECT partition_name, REPLACE(partition_description, '''', ''), partition_method
    FROM information_schema.partitions
    WHERE table_schema = '$schema' AND table_name = '$table' AND partition_name IS NOT NULL
    ORDER BY partition_ordinal_position")
  [ -n "$rows" ] || die "$qualified 不存在，或者不是分区表。规则文件里登记的表必须先由迁移脚本建好"

  local name bound method index existing=() min_index="" max_index=""
  while IFS=$'\t' read -r name bound method; do
    [ "$method" = "RANGE COLUMNS" ] || die "$qualified 不是按 RANGE COLUMNS 分区的（实际是 $method）"
    [[ $name =~ ^p([0-9]{6})$ ]] || die "$qualified 的分区 $name 不符合命名约定（pYYYYMM）"
    index=$(month_index "${BASH_REMATCH[1]}")
    [ "$bound" = "$(index_first_day $((index + 1)))" ] \
      || die "$qualified 的分区 $name 的上界是 $bound，应当是下个月的第一天 $(index_first_day $((index + 1)))"
    [ -z "$max_index" ] || [ "$index" = $((max_index + 1)) ] \
      || die "$qualified 的分区不连续：$(index_month "$max_index") 后面是 ${BASH_REMATCH[1]}"
    existing+=("$index")
    [ -n "$min_index" ] || min_index=$index
    max_index=$index
  done <<<"$rows"

  local current=$CURRENT_INDEX target=$((CURRENT_INDEX + ahead)) i part created=()

  # 1. 提前建分区
  for (( i = max_index + 1; i <= target; i++ )); do
    part="p$(index_month "$i")"
    PENDING_ADD=$((PENDING_ADD + 1))
    [ "$MODE" = check ] && { say "没建    $qualified 的分区 $part"; continue; }
    act "ALTER TABLE \`$schema\`.\`$table\` ADD PARTITION (PARTITION \`$part\` VALUES LESS THAN ('$(index_first_day $((i + 1)))'))"
    created+=("$i")
  done
  [ "$MODE" != check ] || return 0

  # 2. 预切分：还没开始写的分区（下个月及以后，以及这次新建的）先标成“空的数据块不合并”，再按企业标识的范围切开。
  #    不标的话，空的数据块过一会儿就被调度合并回去，等于没切。月份过去以后把标记去掉。
  if [ "$split_regions" -gt 0 ]; then
    local tuple_low="" tuple_high="" is_new
    for (( i = current; i <= target; i++ )); do
      part="p$(index_month "$i")"
      is_new=0
      [[ " ${created[*]:-} " == *" $i "* ]] && is_new=1
      # 当月的分区已经在写，只有这次新建的才切
      [ "$i" -gt "$current" ] || [ "$is_new" = 1 ] || continue
      if [ "$is_new" = 0 ]; then
        [[ " ${existing[*]} " == *" $i "* ]] || continue
        if merge_denied "$schema" "$table" "$part" && [ "$(region_count "$schema" "$table" "$part")" -ge "$split_regions" ]; then
          continue
        fi
      fi
      if [ -z "$tuple_low" ]; then
        tuple_low=$(split_tuple "$schema" "$table" "$split_low")
        tuple_high=$(split_tuple "$schema" "$table" "$split_high")
      fi
      act "ALTER TABLE \`$schema\`.\`$table\` PARTITION \`$part\` ATTRIBUTES 'merge_option=deny'"
      act "SPLIT TABLE \`$schema\`.\`$table\` PARTITION (\`$part\`) BETWEEN ($tuple_low) AND ($tuple_high) REGIONS $split_regions"
    done
    for index in "${existing[@]}"; do
      [ "$index" -lt "$current" ] || continue
      part="p$(index_month "$index")"
      if merge_denied "$schema" "$table" "$part"; then
        act "ALTER TABLE \`$schema\`.\`$table\` PARTITION \`$part\` ATTRIBUTES DEFAULT"
      fi
    done
  fi

  # 3. 过期分区
  if [ "$retain" != - ] && [ "$action" != keep ]; then
    local remaining=${#existing[@]}
    for index in "${existing[@]}"; do
      [ "$index" -lt $((current - retain)) ] || continue
      part="p$(index_month "$index")"
      if [ "$action" = archive ]; then
        say "待归档  $qualified 的分区 $part 已过保留期（$retain 个月）。归档完成以后运行：deploy/migrate.sh partitions drop-archived $qualified $part"
        continue
      fi
      # 无论如何留一个分区
      [ "$remaining" -gt 1 ] || break
      act "ALTER TABLE \`$schema\`.\`$table\` DROP PARTITION \`$part\`"
      remaining=$((remaining - 1))
    done
  fi
  return 0
}

read_rules() {
  [ -f "$RULES_FILE" ] || die "找不到分区规则文件 $RULES_FILE"
  local line fields
  while IFS= read -r line || [ -n "$line" ]; do
    line=${line%%#*}
    read -r -a fields <<<"$line"
    [ "${#fields[@]}" -gt 0 ] || continue
    [ "${#fields[@]}" = 5 ] || die "$RULES_FILE 里这一行要有 5 列：$line"
    say "${fields[*]}"
  done <"$RULES_FILE"
}

resolve_today() {
  if [ -z "$TODAY" ]; then
    TODAY=$(sql_migrator -e "SELECT DATE_FORMAT(CONVERT_TZ(UTC_TIMESTAMP(), '+00:00', '+08:00'), '%Y-%m-%d')")
  fi
  [[ $TODAY =~ ^([0-9]{4})-([0-9]{2})-[0-9]{2}$ ]] || die "日期要写成 2026-11-28 这样，现在是 $TODAY"
  CURRENT_INDEX=$(month_index "${BASH_REMATCH[1]}${BASH_REMATCH[2]}")
}

cmd_partitions() {
  local sub=${1:-}
  [ -n "$sub" ] || die "partitions 后面要写 plan、apply、check 或 drop-archived"
  shift
  local positional=()
  while [ $# -gt 0 ]; do
    case $1 in
      --today) TODAY=${2:-}; shift 2 ;;
      --rules) RULES_FILE=${2:-}; shift 2 ;;
      *) positional+=("$1"); shift ;;
    esac
  done
  case $RULES_FILE in /*) ;; *) RULES_FILE="$START_DIR/$RULES_FILE" ;; esac

  case $sub in
    plan|apply|check)
      MODE=$sub
      resolve_today
      local rules rule rule_list=()
      rules=$(read_rules)
      [ "$MODE" = check ] || step "月分区维护（$MODE，今天按 $TODAY 算，规则 ${RULES_FILE#"$DEPLOY_DIR"/}）"
      if [ -z "$rules" ]; then
        [ "$MODE" = check ] || say "规则文件里还没有登记分区表"
        return 0
      fi
      mapfile -t rule_list <<<"$rules"
      for rule in "${rule_list[@]}"; do
        # shellcheck disable=SC2086
        maintain_table $rule
      done
      if [ "$MODE" = check ]; then
        [ "$PENDING_ADD" = 0 ] || die "有 $PENDING_ADD 个月分区没有提前建好。运行 deploy/migrate.sh partitions apply"
      elif [ "$ACTIONS" = 0 ]; then
        say "没有要做的事：分区都已提前建好，没有要处理的过期分区"
      fi
      ;;
    drop-archived)
      [ "${#positional[@]}" = 2 ] || die "用法：deploy/migrate.sh partitions drop-archived 库名.表名 分区名"
      drop_archived "${positional[0]}" "${positional[1]}"
      ;;
    *) die "不认识的 partitions 子命令：$sub" ;;
  esac
}

# 归档完成以后删除一个过期分区。只删规则里写了 archive、并且确实已过保留期的分区
drop_archived() {
  local qualified=$1 part=$2 rules rule found="" fields
  resolve_today
  rules=$(read_rules)
  while IFS= read -r rule; do
    read -r -a fields <<<"$rule"
    [ "${fields[0]:-}" = "$qualified" ] && found=$rule
  done <<<"$rules"
  [ -n "$found" ] || die "$qualified 没有登记在分区规则文件里"
  read -r -a fields <<<"$found"
  [ "${fields[3]}" = archive ] || die "$qualified 的过期处理不是 archive，不用这个命令"
  [[ $part =~ ^p([0-9]{6})$ ]] || die "分区名要写成 pYYYYMM，现在是 $part"
  local index
  index=$(month_index "${BASH_REMATCH[1]}")
  [ "$index" -lt $((CURRENT_INDEX - fields[2])) ] \
    || die "$qualified 的分区 $part 还没过保留期（${fields[2]} 个月），不能删"
  local schema=${qualified%%.*} table=${qualified#*.} count
  count=$(sql_migrator -e "SELECT COUNT(*), SUM(partition_name = '$part') FROM information_schema.partitions
    WHERE table_schema = '$schema' AND table_name = '$table' AND partition_name IS NOT NULL")
  [ "$(awk '{print $2}' <<<"$count")" = 1 ] || die "$qualified 没有分区 $part"
  [ "$(awk '{print $1}' <<<"$count")" -gt 1 ] || die "$qualified 只剩一个分区，不能删"
  MODE=apply
  act "ALTER TABLE \`$schema\`.\`$table\` DROP PARTITION \`$part\`"
}

# ---------------------------------------------------------------- 入口

main() {
  local cmd=${1:-all}
  case $cmd in
    -h|--help|help) usage; return 0 ;;
  esac
  load_env
  : "${FLYWAY_VERSION:?env.defaults 里没有 FLYWAY_VERSION}"
  MIGRATE_NETWORK=${MIGRATE_NETWORK:-sdp-test_default}
  MIGRATE_TIDB_ADDRESS=${MIGRATE_TIDB_ADDRESS:-tidb:4000}
  FLYWAY_ORDER_ARGS=(-outOfOrder=false)
  if [ "${SDP_MIGRATE_PARALLEL:-0}" = 1 ]; then
    FLYWAY_ORDER_ARGS=(-outOfOrder=true '-ignoreMigrationPatterns=*:missing,*:future')
    say "注意：并行开发模式（SDP_MIGRATE_PARALLEL=1）。本地没有的已执行版本不算错，允许补执行较小的版本"
    exec 9>"${SDP_MIGRATE_PARALLEL_LOCK:-/tmp/sdp-migrate.lock}"
    flock 9
  fi
  preflight
  case $cmd in
    all)
      acquire_lock
      cmd_migrate
      cmd_partitions apply
      ;;
    migrate)
      acquire_lock
      cmd_migrate "${2:-}"
      ;;
    info|validate)
      flyway_each "$cmd" "${2:-}"
      ;;
    repair)
      [ -n "${2:-}" ] || die "repair 要写明是哪个库"
      acquire_lock
      flyway_each repair "$2"
      ;;
    partitions)
      shift
      case ${1:-} in apply|drop-archived) acquire_lock ;; esac
      cmd_partitions "$@"
      ;;
    *)
      usage
      die "不认识的命令：$cmd"
      ;;
  esac
}

main "$@"
