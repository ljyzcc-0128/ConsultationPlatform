#!/bin/bash
# 生产 MySQL 宿主初始化脚本（在 Rocky 宿主机执行，MySQL 已 dnf 安装、非容器）
# 背景：公司规定 MySQL 不部署在 Docker —— 改为宿主 mysql-server 8.0，
#       xxl-job-admin / ums-main-java 容器经 host.docker.internal:3306 连本机 MySQL。
# 作用（幂等，可重复执行）：
#   1) 建 cp_news 业务库 + ums_app 应用账号（仅授权容器网段访问）
#   2) 为容器网段放行 root（xxl-job-admin 以 root 连 xxl_job 库）
#   3) 导入 02-tables_xxl_job.sql（xxl_job 库与表）
#   4) 若业务表已由应用 Flyway 建好，再导入 03-admin_seed_data.sql（后台种子数据）
# 依赖：/opt/ums/.env 提供 MYSQL_ROOT_PASSWORD（宿主 root）、MYSQL_APP_PASSWORD（ums_app）
# 用法：sudo bash /opt/ums/mysql/init/host-init.sh
set -euo pipefail

ENV_FILE="${ENV_FILE:-/opt/ums/.env}"
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
# ums-net 固定网段 172.30.0.0/16，容器以 172.30.x.x 源地址连宿主 3306，故按该网段授权
APP_SUBNET="${APP_SUBNET:-172.30.0.0/255.255.0.0}"

[ -f "$ENV_FILE" ] || { echo "缺少 $ENV_FILE（需含 MYSQL_ROOT_PASSWORD / MYSQL_APP_PASSWORD）"; exit 1; }
set -a; . "$ENV_FILE"; set +a
: "${MYSQL_ROOT_PASSWORD:?MYSQL_ROOT_PASSWORD 未设置（检查 $ENV_FILE）}"
: "${MYSQL_APP_PASSWORD:?MYSQL_APP_PASSWORD 未设置（检查 $ENV_FILE）}"

MYSQL="mysql -uroot -p${MYSQL_ROOT_PASSWORD}"

# 1) 建业务库 + 应用账号；2) 为容器网段放行 root（宿主本地 root@localhost 不受影响）
"$MYSQL" -e "CREATE DATABASE IF NOT EXISTS \`cp_news\` DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;"
"$MYSQL" -e "CREATE USER IF NOT EXISTS 'ums_app'@'${APP_SUBNET}' IDENTIFIED BY '${MYSQL_APP_PASSWORD}'; ALTER USER 'ums_app'@'${APP_SUBNET}' IDENTIFIED BY '${MYSQL_APP_PASSWORD}'; GRANT ALL PRIVILEGES ON \`cp_news\`.* TO 'ums_app'@'${APP_SUBNET}';"
"$MYSQL" -e "CREATE USER IF NOT EXISTS 'root'@'${APP_SUBNET}' IDENTIFIED BY '${MYSQL_ROOT_PASSWORD}'; ALTER USER 'root'@'${APP_SUBNET}' IDENTIFIED BY '${MYSQL_ROOT_PASSWORD}'; GRANT ALL PRIVILEGES ON *.* TO 'root'@'${APP_SUBNET}' WITH GRANT OPTION; FLUSH PRIVILEGES;"

# 3) xxl_job 库与表（脚本自带 USE，可重复执行）
"$MYSQL" < "${SCRIPT_DIR}/02-tables_xxl_job.sql"

# 4) 后台种子数据依赖应用 Flyway 先建表（cp_source 等），建好后再导入；未建则提示稍后执行
if "$MYSQL" -N -e "SELECT 1 FROM information_schema.tables WHERE table_schema='cp_news' AND table_name='cp_source'" | grep -q 1; then
  "$MYSQL" < "${SCRIPT_DIR}/03-admin_seed_data.sql"
  echo "已导入 03-admin_seed_data.sql（cp_source/cp_user/cp_subscription + xxl_job_group/info）"
else
  echo "提示：cp_news 业务表尚未由应用(Flyway)创建，已跳过 03 种子导入；"
  echo "      待 ums-main-java 首次启动成功后再执行：$MYSQL < ${SCRIPT_DIR}/03-admin_seed_data.sql"
fi

echo "宿主 MySQL 初始化完成：cp_news + ums_app/root@${APP_SUBNET}，xxl_job 库就绪"
