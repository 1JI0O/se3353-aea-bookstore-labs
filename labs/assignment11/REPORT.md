> 公开整理版：移除了个人标识、私人会话和本机运行证据。文中实测数字属于原开发记录；当前复现请以 README 和仓库验证说明为准。

# 作业11实现报告：引入 Milvus 向量数据库实现“AI 语义搜书 / 灵感找书”

工程目录为 `homework/assignment11/assignment11/`。本次在在线书城单体系统（Spring Boot 3.2.4 + React 18 + MySQL 8.0）中引入 **Milvus v2.4.15 向量数据库**（搭配可视化工具 **Attu v2.4.12**）与本地 **Ollama `bge-m3`（1024 维）Embedding 模型**，基于官方 `milvus-sdk-java` 实现“AI 语义搜书 / 灵感找书”模块：支持将用户自然语言意图实时向量化，在 Milvus 中执行 `HNSW + COSINE` 近似最近邻（ANN）检索并叠加分类/价格标量元数据过滤（Metadata Filtering），即使查询词与书名、简介**零字面重合**也能精准召回目标图书。

文中代码路径均相对于 `homework/assignment11/assignment11/` 工程目录。运行结果与截图来自 `docs/evidence/` 和 `docs/screenshots/` 中的本机实测记录（2026 年 12 月 16 日），Milvus 为 `v2.4.15` Standalone，Attu 为 `v2.4.12`，Ollama 模型为 `bge-m3`，MySQL 为 8.0。

目录

1. 题目要求与评分标准对照
2. 基线选择与系统架构
3. Milvus 部署、数据结构规划与 HNSW/COSINE 索引
4. 图书语义向量化与批量入库（Upsert）
5. Spring Boot 后端语义检索与标量元数据过滤
6. 前端“AI 语义搜书”集成与详情页联动
7. 自动化测试与实测验证记录
8. 截图说明
9. 复现步骤

---

## 1. 题目要求与评分标准对照

作业 11 要求引入向量数据库实现在线书城“AI 语义搜书 / 灵感找书”模块，覆盖以下 5 项评分标准（每项 1 分，共 5 分）：

| 评分项 | 实现位置 | 对应章节 |
| --- | --- | --- |
| A. 准备 Milvus 环境，规划 `book_vectors` Schema/元数据与向量维度，配置 HNSW 索引与 COSINE 度量 | [docker-compose.yml](docker-compose.yml)、[embedEtcd.yaml](database/milvus/embedEtcd.yaml)、[init-milvus.py](scripts/init-milvus.py)、[MilvusSdkVectorStore.java](bookstore-backend/src/main/java/org/sjtu/se/bookstore/vector/MilvusSdkVectorStore.java) | 第 3 节 |
| B. 调用 Embedding 模型完成书城测试图书向量化，批量 Upsert 写入 Milvus | [bookstore.sql](database/bookstore.sql)、[init-milvus.py](scripts/init-milvus.py)、[HttpEmbeddingClient.java](bookstore-backend/src/main/java/org/sjtu/se/bookstore/vector/HttpEmbeddingClient.java)、[SemanticSearchServiceImpl.java](bookstore-backend/src/main/java/org/sjtu/se/bookstore/service/impl/SemanticSearchServiceImpl.java) | 第 4 节 |
| C. Spring Boot 对接 Milvus 实现“实时向量化 + Top-K 语义检索 + 标量元数据过滤”并暴露 REST API | [pom.xml](bookstore-backend/pom.xml)、[MilvusSdkVectorStore.java](bookstore-backend/src/main/java/org/sjtu/se/bookstore/vector/MilvusSdkVectorStore.java)、[SemanticSearchServiceImpl.java](bookstore-backend/src/main/java/org/sjtu/se/bookstore/service/impl/SemanticSearchServiceImpl.java)、[SemanticSearchController.java](bookstore-backend/src/main/java/org/sjtu/se/bookstore/controller/SemanticSearchController.java) | 第 5 节 |
| D. 书城前端对接语义检索接口，展示召回图书与相似度得分，与图书详情页流畅联动 | [semanticSearchService.js](bookstore-frontend/src/services/semanticSearchService.js)、[AppLayout.jsx](bookstore-frontend/src/components/AppLayout.jsx)、[SemanticSearchPanel.jsx](bookstore-frontend/src/components/SemanticSearchPanel.jsx)、[BookListPage.jsx](bookstore-frontend/src/pages/BookListPage.jsx)、[SemanticSearchPage.jsx](bookstore-frontend/src/pages/SemanticSearchPage.jsx) | 第 6 节 |
| E. 提交材料规范完整（核心源码、初始化脚本、Attu 与前端运行截图） | 完整源码与脚本、截图 01～05、[评分标准完成情况.md](评分标准完成情况.md)、[源码导航.md](源码导航.md) | 第 8 节 |

逐项评分核对详见 [评分标准完成情况.md](评分标准完成情况.md)，源码文件与精确行号索引详见 [源码导航.md](源码导航.md)。

---

## 2. 基线选择与系统架构

### 2.1 基线选择与精简权衡

本次以作业 10 的简洁单体书城（Spring Boot 3.2.4 + React 18 + JWT + MySQL 8.0）为基线，**移除与本作业无关的 Neo4j 图数据库推荐模块**（`spring-boot-starter-data-neo4j`、`graph/`、`Recommendation*`、`DualStoreTransactionConfig` 及对应前端推荐组件），使运行时基础设施聚焦于 **MySQL + Milvus (+ Attu) + Ollama Embedding**，同时完整保留登录鉴权、图书目录与详情、购物车、订单与后台管理功能，避免多余依赖干扰部署与评分验证。

### 2.2 MySQL + Milvus + Embedding 协同架构

```text
浏览器 React :5181
  ├─ 传统书名检索 / 详情 / 购物车 / 订单 ──▶ Spring Boot :8091 ──Spring Data JPA───▶ MySQL :3306 (bookstore_assignment11)
  └─ AI 语义搜书 / 灵感找书               ──▶ Spring Boot :8091
                                                ├─ 1) RestClient /api/embed ───────▶ Ollama :11434 (bge-m3, 1024d)
                                                ├─ 2) milvus-sdk-java gRPC ────────▶ Milvus :19530 (book_vectors, HNSW/COSINE + Filter)
                                                └─ 3) BookRepository.findAllById ──▶ MySQL 补全封面、ISBN、库存、出版社与简介

可视化管理：Attu :8000 ──gRPC──▶ Milvus :19530
```

- **MySQL (`bookstore_assignment11`)**：作为图书目录、库存、用户与交易订单的权威数据源；
- **Milvus (`book_vectors`)**：存储图书主键 `book_id`、用于过滤的标量元数据（`title`、`author`、`category`、`price`）以及 1024 维 `embedding` 浮点向量，承担毫秒级 `HNSW + COSINE` 语义检索与元数据过滤；
- **增量同步**：当管理员在后台新增、编辑或删除图书（[BookController.java](bookstore-backend/src/main/java/org/sjtu/se/bookstore/controller/BookController.java)）时，后端尽力自动向量化并 Upsert / Delete 对应 Milvus 记录，并支持 `POST /api/admin/books/vectors/sync` 全量重建。

---

## 3. Milvus 部署、数据结构规划与 HNSW/COSINE 索引

### 3.1 Docker 单机部署（方案 A）

[docker-compose.yml](docker-compose.yml) 采用官方单容器嵌入式 Standalone 方案（`ETCD_USE_EMBED=true` + `COMMON_STORAGETYPE=local`，配合 [embedEtcd.yaml](database/milvus/embedEtcd.yaml)），在一个 compose 文件中编排三项服务：

1. **`milvus`（`milvusdb/milvus:v2.4.15`）**：映射 `127.0.0.1:19530`（gRPC / REST v2）与 `127.0.0.1:9091`（`/healthz` 健康检查），数据持久化于 `milvus-data` 卷；
2. **`attu`（`zilliz/attu:v2.4.12`）**：映射 `127.0.0.1:8000`，默认预填连接地址 `milvus:19530`，可视化查看集合 Schema、索引状态与实体数据；
3. **`ollama`（`ollama/ollama:latest`）**：映射 `127.0.0.1:11434`，通过 [start-milvus.ps1](scripts/start-milvus.ps1) 与 [pull-ollama-model.py](scripts/pull-ollama-model.py) 自动准备中英双语高精向量模型 `bge-m3`（1024 维，无需外部 API Key）。

### 3.2 `book_vectors` Schema 与索引设计

- **主键**：`book_id`（`Int64`，`autoId=false`，与 MySQL `books.id` 一一对应）；
- **标量元数据字段**：`title`（`VarChar(256)`）、`author`（`VarChar(256)`）、`category`（`VarChar(128)`）、`price`（`Double`）；
- **向量字段**：`embedding`（`FloatVector(1024)`，与 `bge-m3` 输出维度严格一致）；
- **索引配置**：`idx_book_embedding_hnsw`，索引类型 **`HNSW`**（构建参数 `M=16, efConstruction=200`，检索参数 `ef=64`），距离度量 **`COSINE`**（余弦相似度，得分越高语义越相近）。

---

## 4. 图书语义向量化与批量入库（Upsert）

### 4.1 16 本多分类测试书目

在原有 6 本测试图书基础上，[bookstore.sql](database/bookstore.sql) 扩充至 **16 本图书**，覆盖 5 大分类（`计算机科学` 5 本、`科幻小说` 3 本、`文学小说` 3 本、`历史社科` 3 本、`商业心理` 2 本），价格横跨 ¥8.89 ～ ¥138.90，便于验证分类筛选与价格上限过滤。同时特意设计简介措辞以检验“无字面重合”的真实语义理解能力，例如：

- 《三体》（`id=4`，¥49.00）：简介仅描述“人类文明与外星文明的接触与冲突”，**不包含**“宇宙”“生存”“博弈”“硬核”；
- 《数据密集型应用系统设计》（`id=7`，¥128.00）：简介描述“存储引擎、数据编码、多副本复制、分片分区、事务一致性与流式批处理”，**不包含**“分布式”“底层原理”“经典技术书”；
- 《思考，快与慢》（`id=15`，¥69.00）：简介描述“大脑双系统运作机制、感性反应与分析思维、行为误差”，**不包含**“直觉”“偏见”“理性”“决策”“心理学”。

### 4.2 文本拼接与批量 Upsert

[init-milvus.py](scripts/init-milvus.py) 从 MySQL 读取全部 16 本图书，按 `书名 + 作者 + 分类 + 简介` 拼接语义文本，调用 `ollama/bge-m3` 生成 16 条 1024 维向量（耗时约 2.7 秒），创建 `book_vectors` 集合与 HNSW/COSINE 索引并批量 Upsert 入库。后端同步接口 `POST /api/admin/books/vectors/sync` 执行 `MilvusClientV2.upsert` + `flush` 后，Milvus 立即将段刷盘并建立索引，milvus-verify.txt（请在本机重新运行验证脚本生成） 显示 `rowCount = 16`、`indexedRows = 16`、`LoadStateLoaded`。

---

## 5. Spring Boot 后端语义检索与标量元数据过滤

1. **客户端与配置**：
   - [pom.xml](bookstore-backend/pom.xml) 引入 `io.milvus:milvus-sdk-java:2.4.10`；
   - [MilvusSdkVectorStore.java](bookstore-backend/src/main/java/org/sjtu/se/bookstore/vector/MilvusSdkVectorStore.java) 懒加载初始化 `MilvusClientV2`，封装 `ensureCollectionAndIndex`、`upsertBooks`、`deleteBook`、`search` 与 `getCollectionStatus`；
   - [HttpEmbeddingClient.java](bookstore-backend/src/main/java/org/sjtu/se/bookstore/vector/HttpEmbeddingClient.java) 使用 Spring Boot 3.2 `RestClient` 实时向量化查询文本，默认对接本地 Ollama `/api/embed`，并可通过环境变量无缝切换 OpenAI / 阿里云百炼 / 硅基流动 `/v1/embeddings`。
2. **核心检索与过滤逻辑**：
   - [SemanticSearchController.java](bookstore-backend/src/main/java/org/sjtu/se/bookstore/controller/SemanticSearchController.java) 暴露：
     - `GET /api/books/semantic-search?query=...&topK=6&category=...&minPrice=...&maxPrice=...`
     - `GET /api/books/semantic-search/status`
     - `POST /api/admin/books/vectors/sync`（受 `JwtAuthenticationFilter` 管理员权限保护）
   - [SemanticSearchServiceImpl.java](bookstore-backend/src/main/java/org/sjtu/se/bookstore/service/impl/SemanticSearchServiceImpl.java) 的执行步骤：
     1. 校验 `query`、`topK (1..20)` 与价格区间合法性；
     2. 通过 `buildFilterExpression` 对分类值做引号转义并拼接 Milvus 布尔过滤表达式（如 `category == "计算机科学" and price <= 130`）；
     3. 调用 `EmbeddingClient.embed(query)` 实时获取 1024 维查询向量；
     4. 调用 `MilvusVectorStore.search(queryVector, topK, filterExpression)` 执行 Top-K ANN 检索与标量过滤；
     5. 按召回 `book_id` 批量回查 MySQL 补全封面、ISBN、库存、出版社与完整简介，按相似度降序封装 `SemanticSearchResponse`（含原始 `score`、百分比 `matchPercent`、检索耗时 `latencyMs` 与 `literalMatch` 标记）。

---

## 6. 前端“AI 语义搜书”集成与详情页联动

1. **双入口无缝切换**：
   - 顶部搜索栏（[AppLayout.jsx](bookstore-frontend/src/components/AppLayout.jsx)）右侧新增 **“AI 语义搜书”开关**，开启后直接支持自然语言提交；
   - 书城首页（[BookListPage.jsx](bookstore-frontend/src/pages/BookListPage.jsx)）Banner 提供 **关键词检索 / AI 语义搜书** 切换控件；若传统关键词搜索无结果，空状态提示还支持一键改用 AI 语义搜书；
   - 侧边栏提供独立 **“AI 语义搜书”** 页面（[SemanticSearchPage.jsx](bookstore-frontend/src/pages/SemanticSearchPage.jsx)），顶部实时展示 Milvus Collection 名称、索引/度量、Embedding 模型及已入库向量数（管理员可一键触发全量向量同步）。
2. **交互体验与详情页联动**：
   - [SemanticSearchPanel.jsx](bookstore-frontend/src/components/SemanticSearchPanel.jsx) 集成自然语言输入框、4 组一键灵感示例、分类下拉框、最高价格输入框与 `Top-K` 选择器；
   - 结果区展示 Milvus 透视条（集合、索引、模型维度、实际标量过滤表达式与耗时）与双列语义召回卡片，呈现封面、排名徽章、分类标签、`无字面重合精准召回` 标签、简介、价格及 **COSINE 相似度数值与可视化进度条**；
   - 整张卡片通过 `<Link to="/books/:id">` 与现有图书详情页（[BookDetailPage.jsx](bookstore-frontend/src/pages/BookDetailPage.jsx)）流畅联动，支持查看完整信息、加入购物车与立即购买。

---

## 7. 自动化测试与实测验证记录

1. **Milvus + `bge-m3` 语义检索脚本验证（`python scripts/verify-milvus.py`）**：完整输出见 milvus-verify.txt（请在本机重新运行验证脚本生成），6 组场景全部断言通过：
   - `讲述宇宙文明生存博弈的硬核科幻`（无过滤）→ TOP 1 **《三体》**（`cosine=0.5900`），TOP 2 《银河帝国：基地》（`0.5568`），TOP 3 《沙丘》（`0.5490`）；
   - `想看一本关于分布式系统底层原理的经典技术书`（无过滤）→ TOP 1 **《数据密集型应用系统设计》**（`cosine=0.6505`），TOP 2 《深入理解计算机系统》（`0.5947`）；
   - 同上查询 + `category == "计算机科学" and price <= 100` → 仅召回《架构整洁之道》（¥79.00，`0.5644`）与《代码整洁之道》（¥59.00，`0.5169`），高价书全部被 Milvus 过滤；
   - `星际帝国与外星文明冲突` + `category == "科幻小说" and price <= 60` → 召回《银河帝国：基地》（¥58.00，`0.5310`）与《三体》（¥49.00，`0.4645`），自动排除 ¥68.00 的《沙丘》；
   - `探讨人类直觉偏见与理性决策的心理学著作` → TOP 1 **《思考，快与慢》**（`cosine=0.6039`）；
   - `拉丁美洲魔幻现实主义家族兴衰史诗` → TOP 1 **《百年孤独》**（`cosine=0.4416`）。
2. **Spring Boot 后端测试（`./scripts/test-backend.ps1`）**：`Tests run: 20, Failures: 0, Errors: 0, Skipped: 0`，包含 4 项 `SemanticSearchServiceTest` 单元测试与 3 项连接真实 Milvus + Ollama 的 `SemanticSearchHttpIntegrationTest` 端到端 HTTP 集成测试。
3. **前端生产构建与 Playwright 端到端取证**：`npm run build` 构建通过；`capture-attu.py` 与 `capture-frontend.py` 自动化校验接口响应并生成 5 张实测截图与 browser-evidence.json（请在本机重新运行验证脚本生成）。

---

## 8. 截图说明

### 8.1 Attu 向量库控制台截图

- **截图 01（Schema 与 HNSW/COSINE 索引状态）**：清晰呈现 `book_vectors` 已加载、Entity 数量 `16`、主键 `book_id`、标量字段 `title/author/category/price` 与 `embedding FloatVector(1024)` 的 `HNSW (metric_type: COSINE, M: 16, efConstruction: 200)` 索引配置。

（Attu book_vectors Schema 与索引状态；运行证据不随公开仓库提供）

- **截图 02（集合数据记录）**：展示 `book_vectors` 中实际落盘的 16 条书城图书记录。

（Attu book_vectors 数据记录；运行证据不随公开仓库提供）

### 8.2 书城前端自然语言语义搜书与详情页联动截图

- **截图 03（无字面重合精准召回）**：书城首页开启“AI 语义搜书”，查询“讲述宇宙文明生存博弈的硬核科幻”，耗时 45 ms，TOP 1 精准召回《三体》（COSINE 相似度 `0.5900 / 59.0%`），紧随其后为《银河帝国：基地》与《沙丘》。

（首页 AI 语义搜书召回三体；运行证据不随公开仓库提供）

- **截图 04（标量元数据过滤联合检索）**：独立“AI 语义搜书”页面展示 Milvus 运行状态（`book_vectors`、`HNSW / COSINE`、`bge-m3 (1024d)`、`16 已加载`），输入“想看一本关于分布式系统底层原理的经典技术书”并设定 `category=计算机科学`、`maxPrice=130`，透视条展示 `Metadata Filter: category == "计算机科学" and price <= 130`，TOP 1 召回《数据密集型应用系统设计》（`0.6505 / 65.1%`），并准确过滤 ¥138.90 的《深入理解计算机系统》。

（独立语义搜书页与元数据过滤；运行证据不随公开仓库提供）

- **截图 05（与图书详情页流畅联动）**：点击召回结果卡片《数据密集型应用系统设计》，平滑跳转至 `/books/7` 详情页。

（跳转图书详情页；运行证据不随公开仓库提供）

---

## 9. 复现步骤

在 `homework/assignment11/assignment11/` 目录下依次执行：

```powershell
# 1. 初始化 MySQL 书城数据库（16 本测试图书）
python scripts/init-db.py

# 2. 启动 Milvus Standalone + Attu + Ollama，并自动准备 bge-m3 模型
powershell -ExecutionPolicy Bypass -File scripts/start-milvus.ps1

# 3. 向量化图书文本并批量 Upsert 至 Milvus `book_vectors`，随后执行检索验证
python scripts/init-milvus.py --recreate
python scripts/verify-milvus.py

# 4. 运行后端单元测试与 Milvus 集成测试
powershell -ExecutionPolicy Bypass -File scripts/test-backend.ps1

# 5. 分别启动 Spring Boot 后端 (:8091) 与 React 前端 (:5181)
powershell -ExecutionPolicy Bypass -File scripts/start-backend.ps1
powershell -ExecutionPolicy Bypass -File scripts/start-frontend.ps1
```
