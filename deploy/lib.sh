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

# 两个编排文件一起用：docker-compose.yml 是数据库和中间件，docker-compose.apps.yml 是六个后端应用和前端。
# 它们是同一套环境。只想动其中几个容器时，在命令后面写明服务名。
compose() { docker compose -f docker-compose.yml -f docker-compose.apps.yml "$@"; }

# 编排文件里写的项目名（docker-compose.yml 的 name）
COMPOSE_PROJECT=sdp-test
# 数据库和中间件的九个服务
INFRA_ALL_SERVICES=(pd tikv tidb starrocks redis rocketmq-namesrv rocketmq-broker minio xxl-job)

# 数据库和中间件的容器如果是从别的目录启动的，打印那个目录；不是就什么都不打印。
# 为什么要管：配置文件是按绝对路径挂进容器的，换一个目录执行 up，Docker 会认为配置变了，把 pd、tikv、tidb、
# rocketmq-broker 重建一遍；数据库账号和授权也会按那个目录里的脚本重建。同一台机器上有几份代码时（比如几个
# git 工作区共用一套环境），在错的目录里执行一次 up，正在用这套环境的人就会受影响。
env_started_elsewhere() {
  local here service dir
  here=$(pwd -P)
  docker ps -a --filter "label=com.docker.compose.project=$COMPOSE_PROJECT" \
      --format '{{.Label "com.docker.compose.service"}} {{.Label "com.docker.compose.project.working_dir"}}' 2>/dev/null \
  | while read -r service dir; do
      case " ${INFRA_ALL_SERVICES[*]} " in *" $service "*) ;; *) continue ;; esac
      [ "$(cd "$dir" 2>/dev/null && pwd -P)" = "$here" ] || say "$dir"
    done | sort -u | head -1
}

# 会重建、停止、清空数据库和中间件的命令，执行之前先过这一关。用法：guard_same_checkout 命令名
guard_same_checkout() {
  local other
  other=$(env_started_elsewhere)
  [ -n "$other" ] || return 0
  if [ "${SDP_ENV_TAKEOVER:-}" = 1 ]; then
    say "注意：这套环境原来是从 $other 启动的。设了 SDP_ENV_TAKEOVER=1，改成从这里管理。"
    return 0
  fi
  die "这套测试环境是从 $other 启动的，不是从这里（$(pwd -P)）。这里不执行 $1。
      在这里执行 up、up-all 会重建数据库和消息队列的容器，还会按这里的脚本重建数据库账号和授权；
      down、reset 会把整套环境停掉或清空。正在用这套环境的人都会受影响。
      请到 $other 去执行。只启停应用和前端的 up-apps、down-apps，以及 check、status、logs 不受这个限制。
      确实要改成从这里管理（比如那个目录已经不用了），加上环境变量 SDP_ENV_TAKEOVER=1 再执行。"
}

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
