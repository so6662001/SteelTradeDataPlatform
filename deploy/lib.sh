#!/usr/bin/env bash
# deploy 下各脚本共用的函数：读配置、调容器、执行 SQL。由 env.sh、migrate.sh、starrocks-ddl.sh 引入，不单独运行。
# 引入前要先 cd 到 deploy 目录。

if [ "${BASH_SOURCE[0]}" = "$0" ]; then
  printf '这个文件只供别的脚本引入，不单独运行\n' >&2
  exit 1
fi

say()  { printf '%s\n' "$*"; }
step() { printf '\n== %s\n' "$*"; }
die()  { printf '错误：%s\n' "$*" >&2; exit 1; }

load_env() {
  set -a
  # shellcheck disable=SC1091
  . ./env.defaults
  # shellcheck disable=SC1091
  if [ -f ./.env ]; then . ./.env; fi
  set +a

  local name
  for name in TIDB_ROOT_PASSWORD STARROCKS_ROOT_PASSWORD REDIS_PASSWORD MINIO_ROOT_USER MINIO_ROOT_PASSWORD \
              XXL_JOB_ACCESS_TOKEN TIDB_PW_GATEWAY TIDB_PW_PROCESSOR TIDB_PW_AGGREGATOR TIDB_PW_UPSTREAM \
              TIDB_PW_DOWNSTREAM TIDB_PW_BIZ TIDB_PW_MIGRATOR TIDB_PW_XXL_JOB \
              STARROCKS_PW_FACT_WRITER STARROCKS_PW_FACT_READER; do
    [[ "${!name:-}" =~ ^[A-Za-z0-9_.@%+=-]+$ ]] \
      || die "$name 没有设置，或者含有不允许的字符（只能用字母、数字和 _ . @ % + = -）"
  done
}

preflight() {
  command -v docker >/dev/null 2>&1 || die "没有找到 docker。请先安装 Docker（含 Compose 插件）"
  docker compose version >/dev/null 2>&1 || die "没有找到 docker compose。请安装 Docker 的 Compose 插件（2.24 或更新）"
  docker info >/dev/null 2>&1 || die "连不上 Docker。请确认 Docker 已经启动，并且当前用户有权限使用"
}

compose() { docker compose -f docker-compose.yml "$@"; }

# ---------------------------------------------------------------- 执行 SQL
# 两套数据库都兼容 MySQL 协议。这里用分析库容器里自带的命令行客户端，本机不用另装客户端。
# SQL 从标准输入读，或者用 -e 给出。

sql_client() {
  local host=$1 port=$2 user=$3 password=$4; shift 4
  compose exec -T -e MYSQL_PWD="$password" starrocks \
    mysql --protocol=tcp -h "$host" -P "$port" -u "$user" --default-character-set=utf8mb4 "$@"
}
tidb_sql()      { sql_client tidb 4000 "$@"; }
starrocks_sql() { sql_client 127.0.0.1 9030 "$@"; }

tidb_root()      { tidb_sql root "$TIDB_ROOT_PASSWORD" "$@"; }
tidb_migrator()  { tidb_sql sdp_migrator "$TIDB_PW_MIGRATOR" "$@"; }
starrocks_root() { starrocks_sql root "$STARROCKS_ROOT_PASSWORD" "$@"; }

# 把 SQL 文件里的 {{变量名}} 换成变量的值，输出到标准输出
render_sql() {
  local content name
  content=$(<"$1")
  while [[ $content =~ \{\{([A-Z0-9_]+)\}\} ]]; do
    name=${BASH_REMATCH[1]}
    [ -n "${!name:-}" ] || die "$1 用到了 {{$name}}，但这个变量没有设置"
    content=${content//"{{$name}}"/${!name}}
  done
  printf '%s\n' "$content"
}

# 文件内容的 SHA-256
file_sha256() {
  if command -v sha256sum >/dev/null 2>&1; then
    sha256sum "$1" | awk '{print $1}'
  else
    shasum -a 256 "$1" | awk '{print $1}'
  fi
}
