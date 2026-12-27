> 公开整理版：移除了个人标识、私人会话和本机运行证据。文中实测数字属于原开发记录；当前复现请以 README 和仓库验证说明为准。

# 作业12实现报告：核心 Java 微服务两阶段容器化与 Docker Compose 一键编排

工程目录为 `homework/assignment12/assignment12/`。本次针对在线书城核心 Java API 微服务（`bookstore-backend`，Spring Boot `3.2.4` + Java `21` + Spring Data JPA + Spring Data Redis + Spring Boot Actuator + JWT）完成 **两阶段 Docker 镜像构建优化** 与 **Docker Compose 一键编排部署**，在单份 `docker-compose.yml` 中统一编排 **MySQL 8.0**、**Redis 7.4-alpine** 与自构建的 **`bookstore-api`** 微服务容器，实现容器间通过内部服务名（`mysql:3306`、`redis:6379`）自动通信与零手工依赖的一键启动。

文中代码路径均相对于 `homework/assignment12/assignment12/` 工程目录。所有镜像体积、网络拓扑、日志与 API 响应截图均来自本机实测（2026 年 12 月 16 日，Docker Engine `29.6.2`，Docker Compose `v5.3.1`），原始验证证据保存在 `docs/evidence/`，实测截图保存在 `docs/screenshots/`。

目录

1. 题目要求与评分标准对照
2. 基线选择与精简权衡（Trade-off）
3. 两阶段 Dockerfile 设计与镜像瘦身实测
4. Docker Compose 编排与内部网络依赖设计
5. 容器间 MySQL / Redis 通信与对外 API 实现
6. 自动化测试与端到端实测验证
7. 实测截图说明
8. 一键复现步骤

---

## 1. 题目要求与评分标准对照

作业 12 要求围绕核心 Java 微服务完成两阶段 Dockerfile、包含 MySQL / Redis / 微服务的完整 `docker-compose.yml` 以及容器间网络通信与对外 API 响应验证，覆盖以下 5 项评分标准（每项 1 分，共 5 分）：

| 评分项 | 实现位置 | 对应章节 |
| --- | --- | --- |
| A. Dockerfile 语法正确，基础运行镜像选择合理（slim/alpine） | [Dockerfile](bookstore-backend/Dockerfile)、[.dockerignore](bookstore-backend/.dockerignore) | 第 3 节 |
| B. Dockerfile 实现两阶段构建优化，剥离源码与构建环境 | [Dockerfile](bookstore-backend/Dockerfile)、compose-verify.txt（请在本机重新运行验证脚本生成） | 第 3 节 |
| C. `docker-compose.yml` 正确编排数据库/缓存容器与微服务容器 | [docker-compose.yml](docker-compose.yml)、[bookstore.sql](database/bookstore.sql) | 第 4 节 |
| D. 成功配置容器间内部网络访问依赖（`depends_on` / 自定义 `network`） | [docker-compose.yml](docker-compose.yml)、[application.properties](bookstore-backend/src/main/resources/application.properties) | 第 4 节 |
| E. 提供服务成功启动并对外提供 API 响应的证明截图 | 截图 01～05、compose-verify.txt（请在本机重新运行验证脚本生成）、api-responses.json（请在本机重新运行验证脚本生成） | 第 6、7 节 |

逐项评分核对详见 [评分标准完成情况.md](评分标准完成情况.md)，精确源码行号与调用链见 [源码导航.md](源码导航.md)。

---

## 2. 基线选择与精简权衡（Trade-off）

本次作业聚焦“核心 Java 微服务容器化 + MySQL/Redis 一键编排 + 容器间服务名通信”。在基线选择上做了如下工程权衡：

- **以作业 11 的简洁单体 `bookstore-backend` 为骨架**：保留完整的用户登录鉴权（无状态 JWT + Java 21 虚拟线程）、图书目录、购物车、订单与统计等核心业务接口，避免了作业 7/8 中 Seata、Kafka 与独立 `inventory-service` 带来的额外多服务耦合；
- **剥离作业 11 的向量检索依赖**：移除 `milvus-sdk-java`、Milvus/Ollama 配置与前端工程，使 Fat JAR 体积由百兆级精简至 **57 MB**，启动时间缩短至 **4.4 秒**，无外部重型向量库依赖；
- **引入作业 7 的 Redis Cache-Aside 核心能力与实时健康探针**：新增 `spring-boot-starter-data-redis` 与 `spring-boot-starter-actuator`，集成 [BookDetailCache.java](bookstore-backend/src/main/java/org/sjtu/se/bookstore/cache/BookDetailCache.java)（图书详情读写缓存、互斥重建锁、防穿透空值缓存、写后主动失效）与 [HealthController.java](bookstore-backend/src/main/java/org/sjtu/se/bookstore/controller/HealthController.java)（`/api/health` 实时探测 `mysql:3306` 与 `redis:6379` 连通性），使编排中的 MySQL 与 Redis 容器均被微服务真实调用且可直观验证。

整体容器化架构如下：

```text
宿主机 / 客户端
   │  HTTP :8092
   ▼
┌────────────────────────────────────────────────────────────────────────┐
│ Docker 自定义桥接网络: bookstore-assignment12-net (bridge)              │
│                                                                        │
│   ┌─────────────────────────────┐                                      │
│   │ bookstore-api (:8080)       │   eclipse-temurin:21-jre-alpine      │
│   │ IP: 172.25.0.4              │   non-root appuser, 仅含 /app/app.jar│
│   └──┬───────────────────────┬──┘                                      │
│      │ jdbc:mysql://mysql:3306│ REDIS_HOST=redis:6379                  │
│      ▼                       ▼                                         │
│   ┌───────────────────┐   ┌───────────────────┐                        │
│   │ mysql (:3306)     │   │ redis (:6379)     │                        │
│   │ mysql:8.0         │   │ redis:7.4-alpine  │                        │
│   │ IP: 172.25.0.2    │   │ IP: 172.25.0.3    │                        │
│   │ 自动初始化 16 本书 │   │ Cache-Aside 缓存  │                        │
│   └───────────────────┘   └───────────────────┘                        │
└────────────────────────────────────────────────────────────────────────┘
```

---

## 3. 两阶段 Dockerfile 设计与镜像瘦身实测

### 3.1 Dockerfile 关键设计

[bookstore-backend/Dockerfile](bookstore-backend/Dockerfile) 采用标准两阶段构建（Multi-stage Build）：

1. **Stage 1 — 构建阶段（`FROM maven:3.9.9-eclipse-temurin-21-alpine AS builder`）**：
   - 先执行 `COPY pom.xml ./` 与 `RUN mvn -B -q dependency:go-offline`，将所有 Maven 依赖固化在独立镜像层中；后续仅修改 Java 源码时直接命中 BuildKit 缓存，二次构建仅需约 10 秒；
   - 再执行 `COPY src ./src` 与 `RUN mvn -B clean package -DskipTests && cp target/bookstore-backend-*.jar /build/app.jar` 完成编译打包。
2. **Stage 2 — 运行阶段（`FROM eclipse-temurin:21-jre-alpine AS runtime`）**：
   - 切换为仅包含 JRE 21 的 Alpine 极简基础镜像；
   - 通过 `addgroup -S appgroup && adduser -S appuser -G appgroup` 创建最小权限非 root 用户；
   - 仅执行 `COPY --from=builder --chown=appuser:appgroup /build/app.jar /app/app.jar`，彻底剥离 `src/` 源码、`pom.xml`、Maven 工具、`/root/.m2` 缓存与 JDK 编译器；
   - 内置 `HEALTHCHECK` 使用 Alpine 自带 `wget` 周期性探测 `http://127.0.0.1:8080/api/health`；
   - 配合 [.dockerignore](bookstore-backend/.dockerignore) 排除宿主机 `target/` 与 IDE 元数据，构建上下文仅 `140.88 KB`。

### 3.2 镜像瘦身与构建环境剥离实测

通过 `docker build --target builder` 对比构建阶段镜像与最终运行镜像，并在运行中的 `bookstore-assignment12-api` 容器内实测文件系统与命令（详见 compose-verify.txt（请在本机重新运行验证脚本生成） 与截图 02）：

| 指标 | Stage 1（`builder-stage`） | Stage 2（最终运行镜像 `latest`） | 对比结果 |
| --- | --- | --- | --- |
| 镜像虚拟体积（`docker image inspect .Size`） | `409.6 MB`（`429,531,062 bytes`） | `123.6 MB`（`129,613,906 bytes`） | **体积缩减 69.8%** |
| Docker Desktop 展开磁盘占用 | `1.1 GB` | `407 MB` | **体积缩减 63.0%** |
| 容器 `/app` 内容 | `/build` 含完整源码、Maven 缓存与中间产物 | 仅 `app.jar`（`57 MB`） | 源码 100% 剥离 |
| `which mvn` / `which javac` / `test -d /build` | 均存在 | 全部 `NOT FOUND (stripped)` | 构建工具链 100% 剥离 |
| 容器运行身份（`id`） | `root` | `uid=100(appuser) gid=101(appgroup)` | 非 root 安全运行 |

---

## 4. Docker Compose 编排与内部网络依赖设计

[docker-compose.yml](docker-compose.yml) 完整编排三个服务，无需外部前置环境或手工导库即可一键启动：

1. **`mysql`（`mysql:8.0`）**：
   - 使用 `utf8mb4` 字符集与 `utf8mb4_unicode_ci` 排序规则，映射宿主机 `127.0.0.1:3312 → 3306`（避免与宿主机本地 MySQL 冲突）；
   - 将 [database/bookstore.sql](database/bookstore.sql) 只读挂载至 `/docker-entrypoint-initdb.d/01-bookstore.sql`，容器首次初始化时自动建库 `bookstore_assignment12`、创建 6 张核心表并导入 2 个账号与 16 本图书；
   - 通过 `mysqladmin ping` 健康检查确保数据库与初始化脚本彻底就绪。
2. **`redis`（`redis:7.4-alpine`）**：
   - 开启 AOF 持久化（`--appendonly yes`）与 `128mb` `allkeys-lru` 内存淘汰策略，数据持久化至命名卷 `redis-data`，映射宿主机 `127.0.0.1:6392 → 6379`；
   - 通过 `redis-cli ping` 提供轻量级健康检查。
3. **`bookstore-api`（本地两阶段构建）**：
   - 通过 `depends_on` 声明同时等待 `mysql` 与 `redis` 达到 `condition: service_healthy` 后才启动；
   - 通过环境变量注入内部服务名：`DB_HOST=mysql`、`DB_PORT=3306`、`REDIS_HOST=redis`、`REDIS_PORT=6379`，宿主机映射 `8092 → 8080`。
4. **自定义桥接网络 `bookstore-net`（`bookstore-assignment12-net`）**：
   - 三个容器均接入该独立桥接网络，获得自动 DNS 解析能力。实测在 `bookstore-assignment12-api` 内执行 `getent hosts mysql redis` 直接解析出 `172.25.0.2 mysql` 与 `172.25.0.3 redis`。

---

## 5. 容器间 MySQL / Redis 通信与对外 API 实现

1. **实时依赖连通性探针（[HealthController.java](bookstore-backend/src/main/java/org/sjtu/se/bookstore/controller/HealthController.java)）**：
   - 在 [JwtAuthenticationFilter.java](bookstore-backend/src/main/java/org/sjtu/se/bookstore/security/JwtAuthenticationFilter.java) 中将 `GET /api/health` 与 `GET /api/v1/health` 设为公开只读端点，供 Docker `HEALTHCHECK` 与外部运维探测；
   - 实时执行 MySQL `SELECT 1` 与 `SELECT COUNT(*) FROM books`、Redis `PING`，汇总返回数据库 URL、图书总数（`16`）、Redis `PONG` 及缓存命中统计，任一依赖异常时返回 HTTP `503`。
2. **图书详情 Redis Cache-Aside 缓存（[BookDetailCache.java](bookstore-backend/src/main/java/org/sjtu/se/bookstore/cache/BookDetailCache.java)、[BookController.java](bookstore-backend/src/main/java/org/sjtu/se/bookstore/controller/BookController.java)）**：
   - `GET /api/books/{id}` 先查 Redis 键 `a12:book:{id}`；首次请求未命中时持分布式互斥锁回源 MySQL 并以 `120~140s` 随机抖动 TTL 回填 Redis，响应头返回 `X-Cache-Status: MISS`；二次请求直接命中 Redis，返回 `X-Cache-Status: HIT`；
   - 管理端更新或删除图书时调用 `evictAfterWrite(id)` 主动失效缓存；在 [Book.java](bookstore-backend/src/main/java/org/sjtu/se/bookstore/entity/Book.java) 的懒加载集合字段添加 `@JsonIgnore`，确保在 `spring.jpa.open-in-view=false` 下安全完成 JSON 缓存序列化。

---

## 6. 自动化测试与端到端实测验证

1. **后端单元与集成测试（`mvn -B test`）**：共 **17 项测试全部通过（0 失败，0 错误，0 跳过）**，包含：
   - [BookDetailCacheTest.java](bookstore-backend/src/test/java/org/sjtu/se/bookstore/cache/BookDetailCacheTest.java)（3 项）：验证 `MISS → HIT`、写后失效、空值防穿透缓存与旁路模式；
   - [HealthEndpointTest.java](bookstore-backend/src/test/java/org/sjtu/se/bookstore/controller/HealthEndpointTest.java)（1 项）：验证公开 `/api/health` 响应格式与数据库探测；
   - `JwtServiceTest`（4 项）、`StatelessHttpIntegrationTest`（6 项）、`UserServiceImplTest`（3 项）：验证无状态 JWT、RBAC 权限隔离、虚拟线程与 CORS。
2. **Docker Compose 端到端实测（`python scripts/verify-compose.py`）**：
   - 三个容器全部 `Up ... (healthy)`；
   - `GET /api/health` 返回 `HTTP 200 OK`：`mysql.endpoint = jdbc:mysql://mysql:3306/bookstore_assignment12`（`bookCount: 16`）、`redis.endpoint = redis:6379`（`ping: PONG`）；
   - `GET /actuator/health` 返回 `HTTP 200 OK`：`db = UP (MySQL)`、`redis = UP (7.4.12)`；
   - `POST /api/v1/users/login` 成功签发 JWT，`GET /api/books` 返回 16 本图书；
   - `GET /api/books/4` 首次返回 `X-Cache-Status: MISS`（《三体》），二次返回 `X-Cache-Status: HIT`，`docker exec bookstore-assignment12-redis redis-cli KEYS "a12:*"` 与 `TTL` 实测检出键 `a12:book:{4}`（TTL `128s`～`140s`）。

---

## 7. 实测截图说明

| 编号 | 截图文件 | 对应评分项 | 展示内容 |
| --- | --- | --- | --- |
| 01 | `docs/screenshots/01-docker-compose-up-ps.png` | C、E | 控制台执行 `docker compose up -d` 与 `docker compose ps`，3 个容器均呈 `(healthy)` 状态及端口映射 |
| 02 | `docs/screenshots/02-multistage-image-strip.png` | A、B | `builder-stage`（`409.6 MB`）与最终运行镜像（`123.6 MB`，缩减 `69.8%`）对比及容器内 `mvn`/`javac`/`/build` 剥离实测 |
| 03 | `docs/screenshots/03-network-dns-logs.png` | D | 自定义桥接网络 `bookstore-assignment12-net`、容器内 `getent hosts mysql redis` 解析与微服务启动/缓存日志 |
| 04 | `docs/screenshots/04-api-health-and-cache.png` | D、E | 实时调用 `/api/health`、`/actuator/health`、JWT 登录、`/api/books`、`/api/books/4`（`MISS → HIT`）与 Redis 键值校验 |
| 05 | `docs/screenshots/05-powershell-curl-api.png` | E | Windows PowerShell 执行原始 `curl.exe -i` 返回的 `HTTP/1.1 200` 完整响应头（`X-Cache-Status: MISS → HIT`、`X-Thread-Virtual`）与 JSON 响应体 |

（图01 一键启动与容器健康状态；运行证据不随公开仓库提供）

（图02 两阶段镜像瘦身与构建环境剥离验证；运行证据不随公开仓库提供）

（图03 自定义网络 DNS 解析与容器启动日志；运行证据不随公开仓库提供）

（图04 实时 REST API 响应与 Redis 缓存命中验证；运行证据不随公开仓库提供）

（图05 Windows PowerShell 原始 curl.exe -i 实测 HTTP 响应头与 JSON；运行证据不随公开仓库提供）

---

## 8. 一键复现步骤

```powershell
# 1. 进入作业12工程目录
cd homework\assignment12\assignment12

# 2. 一键构建镜像并启动 MySQL、Redis 与 Java 微服务
docker compose up -d --build

# 3. 查看容器运行状态
docker compose ps

# 4. 运行自动化端到端验证（同时生成 docs/evidence/ 原始日志）
python scripts\verify-compose.py

# 5. （可选）运行后端 17 项 Maven 单元与集成测试
.\scripts\test-backend.ps1

# 6. （可选）停止并清理容器（加 -v 同步清理持久化数据卷）
docker compose down
```
