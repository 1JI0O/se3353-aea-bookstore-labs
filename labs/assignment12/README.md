# 作业12：核心微服务容器化与 Docker Compose 一键编排

[原始作业要求](../../assignments/assignment12.pdf) · [实现报告](REPORT.md) · [统一复现指南](../../docs/RUNNING.md)

> 公开整理版：本机运行证据、截图和提交打包流程未公开。先按统一复现指南配置自己的凭据；以下历史说明中如提到 `passwd`，请改用 `DB_PASSWORD` 环境变量。

本目录为《应用系统体系架构》作业 12 工程代码，将在线书城核心 Java 微服务（`bookstore-backend`，Spring Boot 3.2.4 + Java 21 + MySQL 8.0 + Redis 7.4）完成两阶段 Docker 镜像构建优化，并通过一份 `docker-compose.yml` 实现 **MySQL + Redis + Java 微服务** 的一键部署与容器间服务名通信。

- 评分标准逐项核对：[评分标准完成情况.md](评分标准完成情况.md)
- 源码文件与精确行号索引：[源码导航.md](源码导航.md)
- 完整实现报告：[REPORT.md](REPORT.md)

## 目录结构

```text
assignment12/
├── docker-compose.yml          # MySQL + Redis + bookstore-api 完整编排（含自定义网络与健康依赖）
├── .env.example                # 环境变量模板（使用初始化脚本生成本机随机凭据）
├── bookstore-backend/
│   ├── Dockerfile              # 两阶段构建（Maven JDK21 Alpine -> Eclipse Temurin JRE21 Alpine）
│   ├── .dockerignore           # 排除 target/ 与本地文件，精简构建上下文
│   ├── pom.xml                 # Spring Boot 3.2.4 + JPA + Redis + Actuator + JWT
│   └── src/                    # 核心微服务源码与 17 项单元/集成测试
├── database/
│   └── bookstore.sql           # MySQL 首次启动自动执行的建表与 16 本图书初始化脚本
├── scripts/
│   ├── init-local-env.ps1      # 首次运行时生成本机随机凭据（已有 .env 时拒绝覆盖）
│   ├── up.ps1                  # 一键构建并启动（docker compose up -d --build --wait）
│   ├── down.ps1                # 停止并清理容器（加 -Volumes 同步清理数据卷）
│   ├── test-backend.ps1        # 运行后端 Maven 单元测试与集成测试
│   ├── verify-compose.py       # 端到端自动化校验并输出 docs/evidence/
│   ├── api-demo.py             # 实时镜像、网络与 API 演示辅助脚本
└── docs/
    ├── evidence/               # 实测验证日志与 API 原始 JSON 响应
    └── screenshots/            # 本机生成的截图（Git 忽略，不公开）
```

## 快速一键启动

前置条件：本机已安装并启动 Docker Desktop（含 Docker Compose v2）。

```powershell
# 1. 进入工程目录并一键构建与启动（自动完成镜像构建、建库初始化与健康检查）
cd labs/assignment12
./scripts/init-local-env.ps1
docker compose up -d --build

# 2. 查看三个容器的运行与健康状态
docker compose ps

# 3. 验证健康探针（同时检测容器内 mysql:3306 与 redis:6379 连通性）
curl http://127.0.0.1:8092/api/health
```

或直接运行自动化验证脚本（会验证容器健康、镜像体积瘦身、DNS 解析与 Redis Cache-Aside 缓存命中）：

```powershell
python scripts\verify-compose.py
```

## 默认服务端口与测试账号

| 服务 | 容器内地址（微服务调用） | 宿主机映射端口 | 说明 |
| --- | --- | --- | --- |
| `bookstore-api` | `bookstore-api:8080` | `http://127.0.0.1:8092` | 核心 REST API 微服务 |
| `mysql` | `mysql:3306` | `127.0.0.1:3312` | 库名 `bookstore_assignment12`，用户 `bookstore` / 本机 `.env` 中随机生成的密码 |
| `redis` | `redis:6379` | `127.0.0.1:6392` | 图书详情 Cache-Aside 缓存（键前缀 `a12:book:`） |

- 普通用户：`demo` / `123456`
- 管理员用户：`admin` / `admin123`

## 停止与清理

```powershell
# 停止并移除容器（保留数据库与缓存持久化卷）
docker compose down

# 如需连同持久化卷一并清理并重新初始化
docker compose down -v
```
