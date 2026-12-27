# SE3353 · 应用系统体系架构：在线书店实验

以在线书店为共同业务场景，整理 12 次课程作业：从 API 契约和 AI 工具调用，到并发、消息队列、分布式事务、缓存、多种数据库与容器化部署。

每次作业保留独立源码快照、依赖声明、初始化脚本及实现说明，方便逐项阅读和复现。12 份原始作业 PDF 完整保留在 [`assignments/`](assignments/README.md)。

## 作业导航

| 作业 | 主题与入口 | 核心内容 | 原始要求 |
| --- | --- | --- | --- |
| 01 | [OpenAPI 与 Prompt 设计](labs/assignment01/README.md) | OpenAPI 3.0.3、RESTful API、Few-Shot | [PDF](assignments/assignment01.pdf) |
| 02 | [Function Calling 库存助手](labs/assignment02/README.md) | DeepSeek 工具调用、Spring Boot、React | [PDF](assignments/assignment02.pdf) |
| 03 | [RAG 与 ReAct 导购 Agent](labs/assignment03/README.md) | 政策分块与向量检索、工具编排 | [PDF](assignments/assignment03.pdf) |
| 04 | [Java 21 虚拟线程与无状态认证](labs/assignment04/README.md) | Virtual Threads、JWT、HTTP 集成测试 | [PDF](assignments/assignment04.pdf) |
| 05 | [异步订单与服务器推送](labs/assignment05/README.md) | Kafka、SSE、事件驱动 | [PDF](assignments/assignment05.pdf) |
| 06 | [分布式订单与库存事务](labs/assignment06/README.md) | Seata AT、独立库存服务、RPC | [PDF](assignments/assignment06.pdf) |
| 07 | [缓存治理与限流](labs/assignment07/README.md) | Redis Cache-Aside、重建锁、Sentinel | [PDF](assignments/assignment07.pdf) |
| 08 | [关系数据库性能优化](labs/assignment08/README.md) | 反范式、10 万条模拟数据、复合索引、EXPLAIN | [PDF](assignments/assignment08.pdf) |
| 09 | [MongoDB 嵌套评论与聚合](labs/assignment09/README.md) | 文档建模、嵌套回复、聚合管道 | [PDF](assignments/assignment09.pdf) |
| 10 | [Neo4j 图书推荐](labs/assignment10/README.md) | Spring Data Neo4j、1～2 度好友、多跳遍历 | [PDF](assignments/assignment10.pdf) |
| 11 | [Milvus 语义搜书](labs/assignment11/README.md) | 向量检索、元数据过滤、Ollama bge-m3、Attu | [PDF](assignments/assignment11.pdf) |
| 12 | [微服务容器化与一键编排](labs/assignment12/README.md) | 多阶段 Docker 构建、Compose、健康检查 | [PDF](assignments/assignment12.pdf) |

## 仓库结构

```text
assignments/             12 份原始作业要求 PDF
labs/assignment01/      OpenAPI JSON 与技术提示词
labs/assignment02-11/   各次作业的独立前后端工程、SQL、脚本和报告
labs/assignment12/      Docker Compose 容器化工程（仅后端）
docs/                   复现指南、隐私处理说明、验证记录
scripts/                本地环境配置与发布内容检查
```

作业 1 是接口契约设计，不单独提供服务。作业 2～8 逐步扩展书店功能；作业 9 回到较轻的同步订单基线，作业 10、11 分别切换到图推荐和向量检索。作业 12 选择核心后端完成容器化，并未把全部历史组件放进一个 Compose。

## 开始使用

仅阅读时，直接打开上方各作业入口及原始 PDF。运行前请阅读 [复现指南](docs/RUNNING.md)，选择一个作业并准备它需要的组件。

最快体验容器化后端（在仓库根目录使用 PowerShell）：

```powershell
cd labs/assignment12
./scripts/init-local-env.ps1
docker compose up -d --build
curl.exe http://127.0.0.1:8092/api/health
```

初始化脚本在本机生成随机数据库密码和 JWT 密钥，并写入被 Git 忽略的 `.env`。已有 `.env` 时拒绝覆盖。示例登录账号为 `demo / 123456`、`admin / admin123`，属于人工构造的教学数据。

原生运行作业 2～11 时，可在每个服务终端先执行：

```powershell
. ./scripts/use-local-env.ps1           # 交互读取本机数据库密码，生成当前终端的 JWT 密钥
# 作业 2～4 如需 AI 功能，改用：. ./scripts/use-local-env.ps1 -WithAi
cd labs/assignment05                   # 按需选择作业，再依该目录 README 启动
```

## 发布与验证

公开版使用全新的 Git 历史，已移除私人凭据、学号、个人路径、对话记录、提交压缩包、运行截图、日志和依赖缓存；技术提示词与模拟业务数据保留。详见 [隐私处理说明](docs/PRIVACY.md)。

```powershell
python scripts/check_publication.py
```

当前检查结果及复现范围见 [验证记录](docs/VALIDATION.md)。实现报告中的历史实测数字不代表本次重新执行的结果。
