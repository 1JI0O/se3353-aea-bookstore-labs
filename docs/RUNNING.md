# 复现指南

各作业是独立快照，请先选择一个目录运行。多个版本有重复端口、容器名和共享的本机数据库服务，不建议同时启动。

## 环境

| 范围 | 环境 |
| --- | --- |
| 作业 1 | 任意 OpenAPI 3.0.3 查看器 |
| 作业 2、3 | Java 17+、Maven、Node.js 18+、MySQL 8；AI 演示需自己的 DeepSeek API 凭据 |
| 作业 4～11 | JDK 21、Maven、Node.js 18+、Python 3.10+、MySQL 8；基础组件见下表 |
| 作业 12 | 已启动的 Docker Engine / Docker Desktop、Compose v2；使用提供的初始化脚本需 PowerShell |

`scripts/common.ps1` 会查找 `JAVA_HOME`、PATH 和常见 JDK 安装目录。可以显式将 `JAVA_HOME` 指向自己的 JDK 21。仓库不包含 JDK、Maven、Seata、JMeter 等第三方工具发行包。

## 各版本依赖与端口

| 作业 | 后端 | 前端 | 额外组件 |
| --- | --- | --- | --- |
| 2 | 8082 | 5172 | DeepSeek API |
| 3 | 8080 | 5173 | DeepSeek API |
| 4 | 8084 | 5174 | AI 功能可选 DeepSeek API |
| 5 | 8085 | 5175 | Kafka |
| 6 | 8086；库存 8087 | 5176 | Kafka、Seata |
| 7 | 8088；库存 8089 | 5177 | Kafka、Seata、Redis |
| 8 | 8098；库存 8099 | 5178 | Kafka、Seata、Redis |
| 9 | 8089 | 5179 | MongoDB |
| 10 | 8090 | 5180 | Neo4j |
| 11 | 8091 | 5181 | Milvus、Ollama、Attu |
| 12 | 8092 | 无 | Compose 内置 MySQL、Redis |

作业 2～11 另需本机 MySQL，默认连接 `localhost:3306`。数据库名、容器映射端口和启动命令以各目录配置与 README 为准。历史版本之间采用不同的数据库或独立数据卷，仍请先检查初始化脚本再执行。

## 凭据配置

在仓库根目录、每个需要数据库的 PowerShell 终端执行：

```powershell
. ./scripts/use-local-env.ps1
# 作业 2～4 需要 AI 演示时使用 -WithAi
```

脚本交互读取数据库密码，并为当前进程生成 JWT 签名密钥；不会写入文件或回显输入。也可自行设置 `DB_PASSWORD`、`DB_USERNAME`、`JWT_SECRET`、`DEEPSEEK_API_KEY`。多实例需要使用相同的 `JWT_SECRET`。

示例 SQL 中的 `demo / 123456` 和 `admin / admin123` 是教学登录账号。邮箱统一使用 `example.com`，电话和地址为占位数据，不对应真实用户。

各作业原 README 中关于读取上级 `passwd` 的说明属于历史开发流程，公开版请统一使用 `DB_PASSWORD`。如需文件形式的 API 密钥，可显式设置 `DEEPSEEK_API_KEY_FILE` 指向仓库之外的文件。

## 原生服务启动

1. 设置本机凭据，进入所选 `labs/assignmentXX/`。
2. 为该作业准备空的教学数据库，按该目录说明运行 `scripts/init-db.py` 或导入 `database/` 下的 SQL。
3. 按 README 启动 Kafka、Seata、Redis、MongoDB、Neo4j 或 Milvus 等所需组件。
4. 如有库存服务，先启动库存服务，再启动订单/API 服务；最后启动前端。

作业 2、3 的旧 SQL 包含 `DROP TABLE`，仅用于空的教学数据库。后续初始化脚本通常拒绝覆盖已有表，部分版本提供显式 `--reset`，会重建该作业自己的数据库。

后端可在 `bookstore-backend/` 运行 `mvn spring-boot:run`；作业 4～11 也提供 `scripts/start-backend.ps1`。前端进入 `bookstore-frontend/` 后运行 `npm ci`、`npm run dev`，或使用相应启动脚本。

## 作业 12：容器化运行

```powershell
cd labs/assignment12
./scripts/init-local-env.ps1
docker compose up -d --build
docker compose ps
curl.exe http://127.0.0.1:8092/api/health
```

初始化脚本使用密码学随机数生成本机数据库密码和 JWT 密钥，并通过独占创建方式写入被 Git 忽略的 `.env`；已有文件时拒绝覆盖。`.env.example` 只提供字段模板。Compose 在未配置必要凭据时明确报错。

停止并保留数据：`docker compose down`。`docker compose down -v` 会删除该工程的数据卷；需要重新初始化教学数据时再使用。

## 验证

- 后端单元测试：在各 Java 服务目录执行 `mvn test`。涉及真实 Redis、Neo4j、Milvus 等组件的测试是否执行，以对应测试条件和脚本开关为准。
- 前端构建：在各前端目录执行 `npm ci`、`npm run build`。
- 端到端验证：按各 README 使用 `scripts/verify-*.py`，需先启动相应服务。
- 发布检查：在仓库根目录执行 `python scripts/check_publication.py`。

运行生成的 `target/`、`dist/`、`evidence/`、`screenshots/` 和日志均被忽略。公开仓库不保留原始运行证据；报告中的历史测试数字与本次验证记录分别说明。
