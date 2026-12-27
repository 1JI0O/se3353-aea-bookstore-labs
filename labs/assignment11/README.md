# 作业11：引入 Milvus 向量数据库实现在线书城“AI 语义搜书 / 灵感找书”

[原始作业要求](../../assignments/assignment11.pdf) · [实现报告](REPORT.md) · [统一复现指南](../../docs/RUNNING.md)

> 公开整理版：本机运行证据、截图和提交打包流程未公开。先按统一复现指南配置自己的凭据；以下历史说明中如提到 `passwd`，请改用 `DB_PASSWORD` 环境变量。

本工程位于 `homework/assignment11/assignment11/`，在在线书城单体系统（Spring Boot 3.2.4 + React 18 + MySQL 8.0）基础上移除作业 10 的 Neo4j 图推荐模块，引入 **Milvus Standalone 向量数据库**、**Attu 可视化管理工具**与 **Ollama `bge-m3` Embedding 模型**，实现自然语言“AI 语义搜书 / 灵感找书”与标量元数据过滤（Metadata Filtering）。

- 完整实现报告：[REPORT.md](REPORT.md)
- 评分标准完成情况：[评分标准完成情况.md](评分标准完成情况.md)
- 源码导航（行号索引与调用链）：[源码导航.md](源码导航.md)

## 环境要求

- JDK 21（`scripts/common.ps1` 自动探测本地 JDK 21）、Maven 3.9+
- Node.js 18+ / npm
- MySQL 8.0（运行在 `127.0.0.1:3306`，使用独立库 `bookstore_assignment11`）
- Docker Desktop（用于运行 Milvus `v2.4.15`、Attu `v2.4.12` 与 Ollama `bge-m3`）
- Python 3.10+（运行初始化/验证脚本需 `requests`，截图取证脚本另需 `playwright`）

## 快速启动与复现

从仓库根目录打开 PowerShell，执行以下命令：

```powershell
cd "labs/assignment11"

# 1. 初始化 MySQL 独立数据库（若 ../passwd 已存在可省略 DB_PASSWORD）
python scripts/init-db.py

# 2. 启动 Milvus、Attu 与 Ollama，自动准备 bge-m3 并导入图书向量
./scripts/start-milvus.ps1
python scripts/init-milvus.py        # 重建集合时可加 --recreate
python scripts/verify-milvus.py      # 验证集合结构、HNSW/COSINE 索引与语义检索

# 3. 运行后端测试（20 项：含真实 Milvus + Ollama 端到端校验）
./scripts/test-backend.ps1

# 4. 启动后端 (:8091)
./scripts/start-backend.ps1
```

从仓库根目录另开一个 PowerShell 终端，启动前端 (:5181)：

```powershell
cd "labs/assignment11"
./scripts/start-frontend.ps1
```

浏览器打开 `http://127.0.0.1:5181`，使用 `demo / 123456`（普通读者）或 `admin / admin123`（管理员）登录，即可在顶部搜索栏切换 **“AI 语义搜书”** 或进入侧边栏 **“AI 语义搜书”** 页面体验自然语言灵感找书与分类/价格标量过滤。

如需更换前端端口，在启动前设置 `$env:FRONTEND_PORT = '5182'`，访问地址也使用对应端口。

后端默认地址为 `http://127.0.0.1:8091`，前端 API 请求与截图脚本均使用该端口。作业 9、10、11、12 的后端默认宿主机端口分别为 `8089`、`8090`、`8091`、`8092`，可以同时运行。作业 12 容器内部仍使用 `8080`，不占用宿主机的 `8080`。

如需自定义后端端口，在后端启动终端设置 `$env:SERVER_PORT = '新端口'`，并在前端启动终端设置 `$env:VITE_API_BASE_URL = 'http://localhost:新端口'` 后重启前后端；截图脚本使用 `--backend http://localhost:新端口` 指定对应地址。

启动后可访问：

- Milvus gRPC / REST：`127.0.0.1:19530`（健康检查 `http://127.0.0.1:9091/healthz`）
- Attu 可视化控制台：`http://127.0.0.1:8000`（连接地址 `milvus:19530`）
- Ollama Embedding API：`http://127.0.0.1:11434/api/embed`

如需切换至 OpenAI / 阿里云百炼 / 硅基流动等在线 Embedding API，可设置环境变量：`EMBEDDING_PROVIDER=openai`、`EMBEDDING_BASE_URL`、`EMBEDDING_MODEL`、`EMBEDDING_API_KEY`。

停止 Milvus、Attu 与 Ollama 容器：`./scripts/stop-milvus.ps1`（保留数据）。
