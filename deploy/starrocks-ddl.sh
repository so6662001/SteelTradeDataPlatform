#!/usr/bin/env bash
# 分析库（StarRocks）的建表脚本执行器：按版本号顺序执行 init/starrocks/ddl/ 下的脚本，并记录已执行到哪个版本。
# 用管理员账号执行（分析库的两个应用账号都不能建表、删表）。deploy/env.sh up 会调用。说明见 deploy/README.md。
#
#   deploy/starrocks-ddl.sh apply    执行还没执行过的脚本
#   deploy/starrocks-ddl.sh status   只检查：有没有没执行的、已执行的有没有被改动。有问题返回非零
#
# 后面可以加（测试用）：--dir 目录 换一个脚本目录；--table 表名 换一张版本记录表

set -euo pipefail

START_DIR=$PWD
DEPLOY_DIR="$(cd "$(dirname "$0")" && pwd)"
cd "$DEPLOY_DIR"
# shellcheck source=lib.sh
. ./lib.sh

DDL_DIR="$DEPLOY_DIR/init/starrocks/ddl"
HISTORY_TABLE=schema_history

usage() { sed -n '2,8p' "$0" | sed 's/^# \{0,1\}//'; }

# 脚本里不许出现的写法。返回非零表示有问题
lint_script() {
  local file=$1 name body problems=0
  name=$(basename "$file")
  # 去掉注释再查
  body=$(sed -e 's/--.*$//' "$file")
  if grep -qiE "replication_num['\"]?[[:space:]]*=[[:space:]]*['\"]?[0-9]" <<<"$body"; then
    say "不合规  $name：副本数写死了。要写成 '{{STARROCKS_REPLICATION_NUM}}'，按环境取值"; problems=1
  fi
  if grep -qiE 'BUCKETS[[:space:]]+[0-9]' <<<"$body"; then
    say "不合规  $name：分桶数写死了。要写成 BUCKETS {{变量名}}，变量在 deploy/env.defaults 里按环境取值"; problems=1
  fi
  if grep -qiE 'CREATE[[:space:]]+EXTERNAL|EXTERNAL[[:space:]]+(CATALOG|TABLE|RESOURCE)|ENGINE[[:space:]]*=[[:space:]]*(MYSQL|JDBC|HIVE|ICEBERG|HUDI|ELASTICSEARCH)|CREATE[[:space:]]+RESOURCE' <<<"$body"; then
    say "不合规  $name：分析库里不建外部目录、外部表、外部资源（建了以后分析库的账号就能直接查到交易库的明细）"; problems=1
  fi
  return "$problems"
}

history_exists() {
  local found
  found=$(starrocks_root -N -e "SELECT COUNT(*) FROM information_schema.tables
    WHERE table_schema = 'sdp_fact' AND table_name = '$HISTORY_TABLE'")
  [ "$found" = 1 ]
}

main() {
  local cmd=${1:-}
  case $cmd in
    apply|status) shift ;;
    -h|--help|help|"") usage; [ -n "$cmd" ] || exit 1; return 0 ;;
    *) usage; die "不认识的命令：$cmd" ;;
  esac
  while [ $# -gt 0 ]; do
    case $1 in
      --dir) DDL_DIR=${2:-}; shift 2 ;;
      --table) HISTORY_TABLE=${2:-}; shift 2 ;;
      *) die "不认识的参数：$1" ;;
    esac
  done
  case $DDL_DIR in /*) ;; *) DDL_DIR="$START_DIR/$DDL_DIR" ;; esac
  [[ $HISTORY_TABLE =~ ^[a-z_][a-z0-9_]*$ ]] || die "版本记录表的名字不对：$HISTORY_TABLE"
  [ -d "$DDL_DIR" ] || die "找不到分析库建表脚本的目录 $DDL_DIR"
  load_env
  preflight

  # 1. 读脚本清单：文件名 V三位数字__说明.sql，版本号不能重复
  local files=() versions=() file name version bad=0
  while IFS= read -r file; do
    [ -n "$file" ] || continue
    name=$(basename "$file")
    if [[ ! $name =~ ^V([0-9]{3})__[a-z0-9_]+\.sql$ ]]; then
      say "不合规  $name：文件名要写成 V001__说明.sql（三位版本号，说明用小写字母、数字、下划线）"; bad=1
      continue
    fi
    version=$((10#${BASH_REMATCH[1]}))
    if [[ " ${versions[*]:-} " == *" $version "* ]]; then
      say "不合规  $name：版本号 $version 重复了"; bad=1
      continue
    fi
    lint_script "$file" || bad=1
    files+=("$file")
    versions+=("$version")
  done < <(find "$DDL_DIR" -maxdepth 1 -type f -name '*.sql' | LC_ALL=C sort)
  [ "$bad" = 0 ] || die "分析库的建表脚本有不合规的地方，见上面。没有执行任何脚本"

  # 2. 读已执行的版本，和文件逐个对照
  local applied="" max_applied=0 recorded_script recorded_sum i found
  if history_exists; then
    applied=$(starrocks_root -N -e "SELECT version, script, checksum FROM sdp_fact.$HISTORY_TABLE ORDER BY version")
  fi
  if [ -n "$applied" ]; then
    while IFS=$'\t' read -r version recorded_script recorded_sum; do
      found=""
      for i in "${!versions[@]}"; do
        [ "${versions[$i]}" = "$version" ] && found=${files[$i]}
      done
      [ -n "$found" ] || die "版本 $version（$recorded_script）已经执行过，但脚本文件不见了。已执行的脚本不能删"
      [ "$(basename "$found")" = "$recorded_script" ] \
        || die "版本 $version 执行时的文件名是 $recorded_script，现在是 $(basename "$found")。已执行的脚本不能改名"
      [ "$(file_sha256 "$found")" = "$recorded_sum" ] \
        || die "脚本 $recorded_script 在执行以后被改动了。已执行的脚本不能改，要改表结构请新加一个版本"
      max_applied=$version
    done <<<"$applied"
  fi

  # 3. 没执行过的按版本号顺序执行
  local pending=0 sum
  for i in "${!versions[@]}"; do
    version=${versions[$i]} file=${files[$i]} name=$(basename "${files[$i]}")
    grep -q "^${version}	" <<<"$applied" && continue
    [ "$version" -gt "$max_applied" ] \
      || die "脚本 $name 的版本号 $version 比已执行到的版本 $max_applied 小。新脚本的版本号必须比已有的都大"
    pending=$((pending + 1))
    if [ "$cmd" = status ]; then
      say "没执行  $name"
      continue
    fi
    render_sql "$file" | starrocks_root \
      || die "执行 $name 失败。分析库的建表语句不能回滚：看上面的报错，确认脚本可以重复执行（IF NOT EXISTS）以后再运行一次"
    sum=$(file_sha256 "$file")
    starrocks_root -e "INSERT INTO sdp_fact.$HISTORY_TABLE (version, script, checksum, executed_at)
      VALUES ($version, '$name', '$sum', NOW())" \
      || die "$name 已执行，但版本记录没有写进去。请检查 sdp_fact.$HISTORY_TABLE 是否存在"
    say "已执行 $name"
    max_applied=$version
  done

  if [ "$cmd" = status ]; then
    [ "$pending" = 0 ] || die "分析库有 $pending 个建表脚本没有执行。运行 deploy/starrocks-ddl.sh apply"
    say "分析库的建表脚本已执行到版本 $max_applied（共 ${#versions[@]} 个），已执行的脚本没有被改动"
  elif [ "$pending" = 0 ]; then
    say "分析库的建表脚本没有新的要执行，已执行到版本 $max_applied"
  fi
}

main "$@"
