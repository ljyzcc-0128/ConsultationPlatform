# 储能资讯平台 — Docker 完整部署步骤手册

> 适用场景：全新服务器从零部署（也可用于重装/迁移）
> 部署形态：Docker Compose 应用容器化 + **MySQL 宿主安装（不进 Docker）**
> 文档版本：2026-12-15 v1.2（**MySQL 改为宿主 dnf 安装 mysql-server 8.0**：应用容器经 `host.docker.internal:3306` 连宿主，去掉 ums-mysql 容器，新增宿主初始化脚本 `mysql-init/host-init.sh`；上一版 v1.1 已合并 V1~V14 迁移并修复 cp_news 建库/ums_app 密码）
> 配套文件（均在 `deploy/prod/` 下）：`docker-compose.prod.yml`、`mysql-init/`、`nginx/default.conf`、`.env.example`、`app.env.example`、各服务 `Dockerfile`

> **架构变更（2026-11-24）：放弃 RabbitMQ**。爬虫采集结果改为 HTTP 直推 Java
> `POST /internal/ingest`（3 次重试），AI 加工改 Java 进程内异步，死信队列管理由
> 管理后台「爬虫日志」（cp_crawler_log，V8 迁移）替代。本手册下文所有 RabbitMQ /
> UMS_MQ_* / UMS_MGMT_* 相关步骤已作废。

> **架构变更（2026-12-15）：MySQL 宿主化**。按公司规定 MySQL 不部署在 Docker，
> 改为宿主 `dnf install mysql-server`（8.0）。容器内的 xxl-job-admin / ums-main-java
> 经 `extra_hosts: host.docker.internal:host-gateway` 连宿主 3306；账号与防火墙按容器网段
> `172.30.0.0/16` 授权；容器数据目录 `/opt/ums/mysql/data` 不再使用（保留 `/opt/ums/mysql/init` 放宿主初始化脚本）。

---

## 1. 部署架构总览

| 容器 | 镜像 | 端口（宿主机） | 作用 |
|---|---|---|---|
| ums-xxl-job | xuxueli/xxl-job-admin:2.4.0 | 8088→8080 | 定时任务调度中心（连宿主 MySQL 的 xxl_job 库） |
| ums-main-java | local/ums-main-java:latest | 8080 / 9999 | Spring Boot 后端（Flyway 自动执行合并版 V1 迁移，连宿主 MySQL） |
| ums-crawler-py | local/ums-crawler-py:latest | 8100 | Playwright 爬虫（FastAPI 触发接口，采集结果 HTTP 直推 Java） |
| ums-web | local/ums-web:latest | 80 | Nginx 前端（/api 反代 8080，/crawler 反代 8100） |

**宿主（非容器）**：MySQL Server 8.0（监听 3306）—— `cp_news` 业务库（Flyway 建表）+ `xxl_job` 调度库。

数据链路：xxl-job 定时触发 → ums-main 调爬虫（`UMS_CRAWLER_URL`）→ 爬虫抓信源 → HTTP 直推 ums-main `POST /internal/ingest` → ums-main 入库（宿主 MySQL cp_news）→ AI 加工（公司 AI 网关）→ 前端展示 / 晶彩钉钉卡片按部门推送。

网络注意（重要）：compose 中 `ums-net` 固定网段 `172.30.0.0/16`，必须避开公司内网 `172.18.0.0/16`（GitLab=172.18.2.4 所在段），否则服务器访问 GitLab 的流量会被容器桥吞掉；同时容器连宿主 MySQL 也依赖该网段授权。

---

## 2. 前置条件

### 2.1 服务器要求

- Rocky Linux 9.x（或 RHEL/CentOS 同系），≥ 8G 内存、≥ 100G 数据盘
- root/sudo 权限，DNS 可解析公网域名，NTP 对时正常

### 2.2 网络开通（最小集，详见《网络开通申请表.xlsx》）

| 类别 | 域名 | 用途 |
|---|---|---|
| CI/系统 | docker.m.daocloud.io | Docker 镜像加速 |
| CI/系统 | maven.aliyun.com、registry.npmmirror.com、mirrors.ustc.edu.cn | 构建（Java/Node/pip）依赖源 |
| CI/系统 | mcr.microsoft.com | Playwright 爬虫基础镜像 |
| AI | ai.ctaigw.cn | 公司 AI 网关（OpenAI 兼容协议） |
| 国内信源 | escn / gdshe / in-en / eraes / sungrow / hyperstrong / catl / cnas / samr 等 | 爬虫出口 |
| 海外信源 | utilitydive / energy-storage.news 等 12 域 | 或改走 HTTP_PROXY |

### 2.3 软件版本

- Docker Engine ≥ 24（含 docker compose 插件）
- MySQL Server 8.0（**宿主 dnf 安装，非容器**）
- 若走"服务器源码构建"方式：Maven 3.9 + JDK 17 + Node 18

---

## 3. 步骤一：安装 Docker 与宿主 MySQL

### 3.1 在线安装 Docker

（离线安装见 3.2）

```bash
sudo dnf install -y dnf-plugins-core
sudo dnf config-manager --add-repo https://download.docker.com/linux/rhel/docker-ce.repo
sudo dnf install -y docker-ce docker-ce-cli containerd.io docker-buildx-plugin docker-compose-plugin
sudo systemctl enable --now docker
```

### 3.2 离线安装（服务器无外网时）

```bash
tar -xzvf docker-offline-rpms.tar.gz && cd docker-offline-rpms
sudo dnf install ./*.rpm --disablerepo='*'
sudo systemctl enable --now docker
```

### 3.3 配置国内镜像加速 + 验证

```bash
sudo tee /etc/docker/daemon.json > /dev/null <<'EOF'
{ "registry-mirrors": ["https://docker.m.daocloud.io"] }
EOF
sudo systemctl restart docker

docker version && docker compose version
```

### 3.4 预热基础镜像（避免构建时拉取超时）

```bash
docker pull xuxueli/xxl-job-admin:2.4.0
docker pull eclipse-temurin:17-jre-alpine
docker pull nginx:alpine
docker pull mcr.microsoft.com/playwright/python:v1.40.0-jammy
```

### 3.5 安装并配置宿主 MySQL 8.0（不进 Docker）

```bash
# 安装（Rocky 9 AppStream 自带 mysql-server 8.0）
sudo dnf install -y mysql-server
sudo systemctl enable --now mysqld

# 设置 root 密码（须与 /opt/ums/.env 的 MYSQL_ROOT_PASSWORD 一致）
sudo mysql_secure_installation

sudo tee /etc/my.cnf.d/ums.cnf > /dev/null <<'EOF'
[mysqld]
bind-address = 0.0.0.0
character-set-server = utf8mb4
collation-server = utf8mb4_0900_ai_ci
default-time-zone = '+08:00'
EOF
sudo systemctl restart mysqld

# 防火墙：仅对容器网段 172.30.0.0/16 放行 3306
sudo firewall-cmd --permanent --add-rich-rule='rule family="ipv4" source address="172.30.0.0/16" port port="3306" protocol="tcp" accept'
sudo firewall-cmd --reload

mysql -uroot -p'<root密码>' -e "SELECT VERSION(), @@bind_address;"
```

---

## 4. 步骤二：部署目录与配置文件

### 4.1 建目录

```bash
sudo mkdir -p /opt/ums/{mysql/init,nginx/conf,app}
```

### 4.2 上传初始化脚本

把仓库文件复制到服务器（scp / GitLab clone 均可；若已配置 CI 流水线，deploy 阶段会自动同步下列文件，无需手工拷贝）：

| 仓库文件 | 服务器路径 |
|---|---|
| `deploy/prod/mysql-init/host-init.sh` | `/opt/ums/mysql/init/host-init.sh`（宿主 MySQL 初始化脚本） |
| `deploy/prod/mysql-init/02-tables_xxl_job.sql` | `/opt/ums/mysql/init/02-tables_xxl_job.sql` |
| `deploy/prod/mysql-init/03-admin_seed_data.sql` | `/opt/ums/mysql/init/03-admin_seed_data.sql` |
| `deploy/prod/nginx/default.conf` | `/opt/ums/nginx/conf/default.conf` |
| `deploy/prod/docker-compose.prod.yml` | `/opt/ums/docker-compose.yml` |

> **注意**：MySQL 已宿主化，不再使用 `/opt/ums/mysql/data` 容器数据目录；数据库初始化改为在宿主执行 `host-init.sh`（见 4.7）。

### 4.3 密钥文件 `/opt/ums/.env`（chmod 600）

按 `deploy/prod/.env.example` 模板填写：

```bash
sudo tee /opt/ums/.env > /dev/null <<'EOF'
MYSQL_ROOT_PASSWORD=<root强密码>
MYSQL_APP_PASSWORD=<ums_app强密码>     # host-init.sh 建号与 ums-main-java 连接同源
EOF
sudo chmod 600 /opt/ums/.env
```

### 4.4 应用环境变量 `/opt/ums/app/app.env`（compose 通过 env_file 继承）

完整模板见 `deploy/prod/app.env.example`（安全 JWT / AI / SSO / 晶彩推送 / IAM 同步 / xxl-job / 爬虫凭据），按占位符填真实值：

```bash
sudo tee /opt/ums/app/app.env > /dev/null <<'EOF'
# ==================== 安全与 JWT ====================
UMS_JWT_SECRET=<32字节以上随机串>

# ==================== AI（公司 AI 网关，OpenAI 兼容协议）====================
UMS_AI_ENABLED=true
UMS_AI_API_KEY=<网关 AppKey>
UMS_AI_BASE_URL=https://ai.ctaigw.cn/v1
UMS_AI_MODEL=deepseek-v4.1-flash
# LLM 统一接入层（维度每日综述 / 竞对事件 AI 抽取依赖，与 UMS_AI_* 共用同一把网关 AppKey）
UMS_LLM_BASE_URL=https://ai.ctaigw.cn/v1
UMS_LLM_API_KEY=<网关 AppKey>
UMS_LLM_MODEL=deepseek-v4.1-flash
# 注：当前使用公司 AI 网关模型 deepseek-v4.1-flash；如需切换模型，改上面两个 *_MODEL 即可，代码零改动
UMS_LLM_TIMEOUT_SECONDS=180

# ==================== 晶彩单点登录（OAuth2.0）====================
UMS_SECURITY_SSO_ENABLED=true
UMS_SECURITY_SSO_AUTHORIZEURL=https://iam.jinkosolar.com/sso/oidc1/dAuthorize
UMS_SECURITY_SSO_TOKENURL=<IAM getToken 地址>
UMS_SECURITY_SSO_USERINFOURL=<IAM getUserInfo 地址>
UMS_SECURITY_SSO_LOGOUTURL=<IAM 注销地址>
UMS_SECURITY_SSO_CLIENTID=<IAM 应用 client_id>
UMS_SECURITY_SSO_CLIENTSECRET=<IAM 应用 client_secret>
UMS_SECURITY_SSO_CALLBACKURL=http://<服务器IP>/api/auth/sso/callback
UMS_SECURITY_SSO_FRONTENDLANDINGURL=http://<服务器IP>/sso/landing
UMS_SECURITY_SSO_DEBUGBYPASS=false
# JIP 网关 JWT 鉴权（方案二）
UMS_SECURITY_SSO_GATEWAYAUTHMODE=JWT
UMS_SECURITY_SSO_GATEWAYUSERNAME=<JIP 租户 jwtKey>
UMS_SECURITY_SSO_GATEWAYSECRET=<HMAC256 签名密钥>

# ==================== 晶彩钉钉卡片推送（按部门分组）====================
UMS_JINGCAI_ENABLED=true
UMS_JINGCAI_APP_KEY=<钉钉应用 appKey>
UMS_JINGCAI_APP_SECRET=<钉钉应用 appSecret，仅环境变量>
UMS_JINGCAI_AGENT_ID=<钉钉 agentId>
UMS_JINGCAI_RECEIVERS=<额外接收人工号，逗号分隔，可空>
# 卡片按钮链接（供应链=看板单按钮；市场部/产品部=资讯中心+分析中心双按钮）
UMS_JINGCAI_CARD_LINK=http://<服务器IP>/supply-chain
UMS_JINGCAI_NEWSCARDLINK=http://<服务器IP>/news
UMS_JINGCAI_ANALYSISCARDLINK=http://<服务器IP>/analysis

# ==================== 每日精选互动卡片推送（正式配置：按部门单聊投递）====================
# 卡片消息模式：STD_CARD = 互动卡片·普通版（内置模板 StandardCard，头图+序号资讯+底部原生真按钮），
# 逐人单聊投递；无需卡片平台模板，PC 端按钮可点击跳转
UMS_JINGCAI_CARD_MODE=STD_CARD
# 【测试阶段专用】部门推送固定接收人（逗号分隔 userid/工号）：
# 测试环境 cp_user 数据不可投递，非空时所有分组只推给固定用户；正式上线必须置空
UMS_JINGCAI_CARD_TEST_USERIDS=971880798
# ==================== IAM 数据同步（登录部门补全，按部门推送的前置）====================
# IAM4_Sys_getToken_JWT 应用账号 + IAM4_Org_getOrg_JWT 网关 JWT 凭证由 IAM 负责人提供
UMS_SECURITY_IAMORG_ENABLED=false          # 凭证填齐后改 true
UMS_SECURITY_IAMORG_USERNAME=<IAM数据同步应用账号>
UMS_SECURITY_IAMORG_PASSWORD=<应用密码>
UMS_SECURITY_IAMORG_GATEWAYUSERNAME=<数据同步接口组 jwtKey>
UMS_SECURITY_IAMORG_GATEWAYSECRET=<网关签名密钥>

# ==================== 爬虫外部数据源凭据（ums-crawler-py 使用）====================
# SMM 上海有色网（未配置前对应采集任务保持停用/失败）
# SMM_USERNAME=<SMM账号>
# SMM_PASSWORD=<SMM密码>
# 卓创资讯（氮气早间提示）
# SCI99_USERNAME=<卓创会员账号>
# SCI99_PASSWORD=<卓创会员密码>
# S&P Global Connect（P-09 会员门户，Okta SSO）：会话级 cookie <1 天失效，配置账密后
# 会话失效（401）自动 headless 重登并重试，遇 Okta Verify 推送确认需手机点按（默认等 90s）。
# state 文件留容器内即可（每次失效自动现登现导）。未配置时退回人工模式：
# 本机跑 scripts/spg_login.py 生成 state 后同步到服务器 UMS_SPG_STATE 指定路径。
# UMS_SPG_USERNAME=<S&P会员账号>
# UMS_SPG_PASSWORD=<S&P会员密码>
EOF
sudo chmod 600 /opt/ums/app/app.env
```

说明：
- `UMS_MYSQL_*`、`UMS_CRAWLER_URL`、`UMS_XXL_ADMIN` 等连接地址已在 compose 的 `environment:` 块中覆盖（MySQL 指向宿主 `host.docker.internal`，爬虫/调度指向容器服务名），**不要**在 app.env 里写宿主机 IP 覆盖它们。
- 晶彩推送前置：钉钉应用已在晶彩注册、服务器出口 IP 已加钉钉接口白名单；用户 SSO 登录后自动进入部门分组接收名单。

### 4.5 Nginx 配置 `/opt/ums/nginx/conf/default.conf`

仓库已含配置文件 `deploy/prod/nginx/default.conf`（含 AI/爬虫接口的代理超时设置），直接复制：

```bash
sudo cp deploy/prod/nginx/default.conf /opt/ums/nginx/conf/default.conf
```

历史参考（手工创建时的等价内容）：

```bash
sudo tee /opt/ums/nginx/conf/default.conf > /dev/null <<'EOF'
server {
    listen 80;
    server_name _;
    client_max_body_size 20m;

    location / {
        root /usr/share/nginx/html;
        index index.html;
        try_files $uri $uri/ /index.html;
    }
    location /api/ {
        proxy_pass http://ums-main-java:8080/api/;
        proxy_set_header Host $host;
        proxy_set_header X-Real-IP $remote_addr;
    }
    location /crawler/ {
        proxy_pass http://ums-crawler-py:8100/;
        proxy_set_header Host $host;
    }
}
EOF
```

### 4.6 防火墙放行

```bash
sudo firewall-cmd --zone=public --add-port=80/tcp --permanent
sudo firewall-cmd --reload
```

> 3306 不对公网开放，仅按 3.5 的 rich-rule 对容器网段 `172.30.0.0/16` 放行。

### 4.7 宿主 MySQL 初始化（首次部署必做，宿主机执行）

```bash
# 幂等，可重复执行；依赖 /opt/ums/.env 已填 MYSQL_ROOT_PASSWORD / MYSQL_APP_PASSWORD
sudo bash /opt/ums/mysql/init/host-init.sh
```

脚本动作：建 `cp_news` 库 + `ums_app`（仅授权容器网段、cp_news.*）→ 为容器网段放行 root（xxl-job-admin 用）→ 导入 `02-tables_xxl_job.sql`（xxl_job 库与表）→ 若业务表已由 Flyway 建好则导入 `03-admin_seed_data.sql`（未建则自动跳过，待应用首次启动成功后再执行一次）。

---

## 5. 步骤三：构建三个应用镜像

三种方式任选：**A 服务器源码构建**（服务器需 Maven/JDK17/Node18）、**B 本地构建导出上传**（推荐，服务器只需 Docker）、**C GitLab CI 流水线**（见第 10 节）。

### 5.1 构建 ums-main-java（后端）

```bash
cd <仓库>/services/ums-main-java
mvn -q package -DskipTests          # 产物 target/ums-main-0.1.0-SNAPSHOT.jar
docker build -t local/ums-main-java:latest .
```

Dockerfile 要点：`eclipse-temurin:17-jre-alpine` 基础镜像，`COPY target/ums-main-*.jar app.jar`，暴露 8080（HTTP）+ 9999（xxl-job 执行器）。

### 5.2 构建 ums-web（前端）

```bash
cd <仓库>/services/ums-web
npm ci                              # 或 npm install
npm run build                       # 产物 dist/
docker build -t local/ums-web:latest .
```

### 5.3 构建 ums-crawler-py（爬虫）

```bash
cd <仓库>/services/ums-crawler-py
docker build -t local/ums-crawler-py:latest .
```

Dockerfile 要点：基础镜像 `mcr.microsoft.com/playwright/python:v1.40.0-jammy`（含全套浏览器），pip 走 USTC 源装 requirements.txt，`uvicorn api.trigger:app --port 8100` 启动。
**注意**：requirements.txt 中 Playwright 版本必须与基础镜像 1.40.0 一致，否则容器内报浏览器缺失。

### 5.4 方式 B：本地构建后离线传服务器

```bash
# 本地（有 Docker 的开发机）
docker save local/ums-main-java:latest | gzip > ums-main-java.tar.gz
docker save local/ums-web:latest        | gzip > ums-web.tar.gz
docker save local/ums-crawler-py:latest | gzip > ums-crawler-py.tar.gz

# scp 上传服务器后
docker load < ums-main-java.tar.gz
docker load < ums-web.tar.gz
docker load < ums-crawler-py.tar.gz

# 验证
docker images | grep local/
```

---

## 6. 步骤四：启动全栈

```bash
cd /opt/ums
sudo bash /opt/ums/mysql/init/host-init.sh   # 首次：先在宿主初始化 MySQL（建库建号 + xxl_job 表）
docker compose up -d
docker compose ps          # 四个容器全部 Up（MySQL 在宿主，不在此列）
```

首次启动会自动完成：
1. 宿主 `mysql-init/host-init.sh`（4.7）建 cp_news 库 + ums_app 账号（密码取自 .env 的 MYSQL_APP_PASSWORD）+ xxl_job 库表；
2. ums-main-java 的 **Flyway 自动执行合并版 V1__init.sql 迁移**（原 V1~V14 已合并为单一迁移：全部建表 + 31 条信源种子 + 默认 admin 用户；演示数据已按生产要求移除），以及 V8 爬虫日志表；

   ```bash
   docker logs ums-main-java 2>&1 | grep -i flyway   # 应看到 V1 success（合并迁移仅一条）与 V8__crawler_log
   ```
3. xxl-job 执行器（ums-main 9999 端口）自动注册到调度中心（xxl-job-admin 经 `host.docker.internal` 连宿主 MySQL）。

海外信源走代理时，在 compose 的 `ums-crawler-py.environment` 追加：

```yaml
      HTTP_PROXY: http://<proxy>:<port>
```

---

## 7. 步骤五：启动后手工配置

### 7.1 xxl-job 调度中心（xxl_job 为新库，必须手工配置）

1. 登录 `http://<服务器IP>:8088/xxl-job-admin`（默认 admin/123456）→ **立即改密码**
2. 执行器管理 → 新建执行器（AppName=`ums-main-executor`，与 Java 端一致），等待自动注册出现
3. 任务管理 → 重建定时任务（老库配置不迁移）：

| 任务 | JobHandler | 建议 Cron | 说明 |
|---|---|---|---|
| 资讯信源总采集 | crawlScheduledJob | `0 0 6 * * ?` | 每日 06:00 全量信源抓取 |
| 晶彩卡片部门推送 | jingcaiDigestJob | `0 0 8 * * ?`（工作日） | 供应链→日报；市场部/产品部→每日精选 |
| SMM 日/周/月度 | smm* | 按官网更新频率 | 凭据未配置前保持停用 |

### 7.2 IAM SSO 回调白名单

让 IAM 负责人把 `http://<服务器IP>/api/auth/sso/callback` 加入应用回调登记，SSO 登录才能走通。

### 7.3 晶彩推送与部门分组启用顺序

1. 钉钉 appKey/appSecret/agentId 填入 app.env（钉钉 IP 白名单已加服务器出口 IP）
2. 用户至少 SSO 登录一次 → 落库 external_id（工号=钉钉 userid）
3. `UMS_SECURITY_IAMORG_*` 凭证到位后 `UMS_SECURITY_IAMORG_ENABLED=true` → 后续登录自动补全部门
4. 手动验证一次部门推送：

   ```bash
   curl -X POST http://127.0.0.1:8080/api/v1/admin/push/jingcai/digest
   # 返回 {"groups":{"市场部":n,"产品部":n,"供应链":n},"taskIds":{...}}
   ```

### 7.4 平台账号

首次访问 `http://<服务器IP>` → 注册首个账号（或按《管理员初始化指南》配置 ADMIN 角色）。

---

## 8. 步骤六：端到端验收清单

```bash
# 1. 四容器全部 Up（MySQL 宿主化，不在此列）
docker compose -f /opt/ums/docker-compose.yml ps

# 1.1 宿主 MySQL 在监听
systemctl is-active mysqld

# 2. Flyway 合并版 V1 迁移执行成功
docker logs ums-main-java 2>&1 | grep -i flyway

# 3. 信源种子就位（应为 31 条；宿主 mysql 客户端直连）
mysql -uroot -p'<root密码>' cp_news -e "SELECT COUNT(*) FROM cp_source;"

# 4. 手动触发一次抓取（平台"信源管理"页 → 触发抓取，选国内信源如 ESCN）

# 5. 链路日志无报错
docker logs ums-crawler-py --tail 50
docker logs ums-main-java --tail 50

# 6. 入库 + AI 加工
mysql -uroot -p'<root密码>' cp_news \
  -e "SELECT COUNT(*) FROM cp_news; SELECT COUNT(*) FROM cp_news_analysis;"

# 7. 部门分组推送（见 7.3 第 4 步 curl 验证，手机钉钉应收到对应卡片）

# 8. 浏览器访问 http://<服务器IP>：情报中心有数据、AI 分析四维度展示正常
```

全部通过后，xxl-job 任务次日自动执行；观察一轮无报错即部署完成。

---

## 9. 日常运维

### 9.1 更新发布（代码变更后）

```bash
# 重新构建变更服务的镜像（同第 5 节），然后：
cd /opt/ums
docker compose up -d --force-recreate ums-main-java ums-crawler-py ums-web
docker image prune -f        # 清理悬空旧镜像
```

### 9.2 日志

```bash
docker logs -f ums-main-java --tail 200
docker logs -f ums-crawler-py --tail 200
```

### 9.3 宿主 MySQL 备份 / 恢复

```bash
# 备份（建议 crontab 每日执行，保留 7 天；宿主直接 mysqldump，不经容器）
sudo mkdir -p /opt/ums/backup
mysqldump -uroot -p'<root密码>' --all-databases | gzip > /opt/ums/backup/ums_$(date +%F).sql.gz

# 恢复
gunzip < /opt/ums/backup/ums_<日期>.sql.gz | mysql -uroot -p'<root密码>'
```

### 9.4 回滚

```bash
# 优先：git revert 后重新构建发布（走正常流水线）
# 紧急：docker compose down 后用旧镜像 tag 手工 docker compose up -d
```

---

## 10. 方式 C：GitLab CI/CD 流水线发布（可选项）

若配置了 GitLab Runner（docker executor，挂载 docker.sock 与 /opt/ums），push 到 dev/main 后流水线自动执行：

1. `backend:build-test` / `frontend:build-test` / `crawler:test`（测试）
2. `package:images`：自动构建 `local/ums-web|ums-main-java|ums-crawler-py:latest`
3. `deploy:local`：`docker compose up -d --force-recreate` 三个应用容器

Runner 注册要点：必须用**项目级** registration token；`config.toml` 补 `run_untagged = true`；其他机器的 runner 一律 unregister 防抢任务。

---

## 11. 故障排查速查表

| 现象 | 排查 |
|---|---|
| compose up 后容器异常 | `docker compose logs <服务名>`；`.env` 是否含 MYSQL_ROOT_PASSWORD / MYSQL_APP_PASSWORD |
| 容器连不上宿主 MySQL | 容器内 `getent hosts host.docker.internal` 是否有值（compose 需 `extra_hosts: host-gateway`）；宿主 `ss -lntp \| grep 3306` 是否监听 0.0.0.0；账号是否按容器网段 `172.30.0.0/16` 授权；防火墙 rich-rule 是否放行 |
| 宿主 MySQL 未启动 | `systemctl status mysqld`；`journalctl -u mysqld -n 50` |
| Java 容器起不来 | `docker logs ums-main-java`；常见：UMS_JWT_SECRET 缺失、UMS_MYSQL_USER/PASSWORD 与 .env 不一致、AI Key 占位符未替换 |
| Flyway 校验失败 | 宿主库与迁移版本不匹配 → 备份数据后按需重建 cp_news 库（Drop 后重跑 `host-init.sh` + 应用启动）再 init |
| xxl-job 执行器不注册 | 9999 端口映射在；xxl-job-admin 地址用容器名 `http://xxl-job-admin:8080/xxl-job-admin`；xxl-job-admin 需能连宿主 MySQL（见上行） |
| 爬虫报浏览器缺失 | requirements 与基础镜像版本必须同为 Playwright 1.40.0 |
| 海外信源抓取失败 | 网管出口未开通 → compose 加 HTTP_PROXY |
| 晶彩卡片发送失败 | app.env 三件套（appKey/appSecret/agentId）+ 服务器出口 IP 未加钉钉白名单；errcode 见 `docker logs ums-main-java` |
| 部门分组全为 0 人 | 用户未 SSO 登录过（无 external_id），或 `UMS_SECURITY_IAMORG_ENABLED=false` 部门未补全（登录后落库 department_name） |
| SSO 回调 401/白名单错 | IAM 负责人未登记回调地址；网关 JWT 凭证未在 APP 注册 |
| 服务器访问 GitLab 超时 | 检查 ums-net 是否误用 172.18 网段 → 改 172.30.0.0/16 重建网络 |
| 拉镜像超时 | `docker info` 确认 registry-mirrors 含 daocloud；提前预热基础镜像 |
