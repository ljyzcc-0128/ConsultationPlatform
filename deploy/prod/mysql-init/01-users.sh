#!/bin/bash
# MySQL 初始化：建 cp_news 业务库 + ums_app 应用账号（docker-entrypoint-initdb.d 首次启动执行）
# 修复两项生产问题（2026-11-18）：
#   1. cp_news 库此前无人创建，ums-main 启动即 Unknown database —— 现在此处预建
#      （Flyway 只建表不建库，且 JDBC URL 未开 createDatabaseIfNotExist）
#   2. ums_app 密码原先硬编码在本文件、compose 却传 root 密码导致认证失败 ——
#      现统一由 /opt/ums/.env 的 MYSQL_APP_PASSWORD 提供，仓库不再存明文密码
# 依赖容器环境变量（compose mysql 服务已透传）：MYSQL_ROOT_PASSWORD / MYSQL_APP_PASSWORD
set -euo pipefail

: "${MYSQL_ROOT_PASSWORD:?MYSQL_ROOT_PASSWORD 未设置（检查 /opt/ums/.env）}"
: "${MYSQL_APP_PASSWORD:?MYSQL_APP_PASSWORD 未设置（检查 /opt/ums/.env）}"

mysql -uroot -p"${MYSQL_ROOT_PASSWORD}" <<-SQL
CREATE DATABASE IF NOT EXISTS \`cp_news\` DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
CREATE USER IF NOT EXISTS 'ums_app'@'%' IDENTIFIED BY '${MYSQL_APP_PASSWORD}';
-- 仅授权业务库（xxl_job 库由 xxl-job-admin 以 root 访问，ums_app 不需要）
GRANT ALL PRIVILEGES ON \`cp_news\`.* TO 'ums_app'@'%';
FLUSH PRIVILEGES;
SQL

echo "01-users.sh: cp_news 库与 ums_app 账号初始化完成"
