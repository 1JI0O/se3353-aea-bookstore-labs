> 公开整理版：移除了个人标识、私人会话和本机运行证据。文中实测数字属于原开发记录；当前复现请以 README 和仓库验证说明为准。

# 作业10实现报告：引入 Neo4j 图数据库实现“好友在读 / 猜你喜欢”图书推荐

工程目录为 `homework/assignment10/assignment10/`。本次在在线书城单体系统（Spring Boot 3.2 + React 18）中引入 **Neo4j 5.26 图数据库** 与 **Spring Data Neo4j (SDN)**，利用图的多跳遍历能力实现“好友在读 / 猜你喜欢”个性化图书推荐模块：实时查找当前用户 1~2 度好友买过、但当前用户尚未购买的图书，并按好友购买次数降序展示。

文中代码路径均相对于工程目录。运行结果与截图来自 `docs/evidence/` 和 `docs/screenshots/` 中的本机实测记录（2026年12月9日），Neo4j 为 5.26 Community，MySQL 为 8.0。

目录

1. 题目要求与评分标准对照
2. 基线选择与系统架构
3. Neo4j 部署、图模型与图谱初始化
4. Spring Boot 集成 Spring Data Neo4j
5. 自定义 `@Query` 多跳推荐查询与 REST API
6. 前端推荐栏目、独立推荐页与详情页联动
7. 配置、脚本与测试验证记录
8. 截图说明
9. 复现步骤

---

## 1. 题目要求与评分标准对照

作业10要求在现有在线书城系统中引入 Neo4j 图数据库，覆盖以下 5 项评分标准（每项 1 分，共 5 分）：

| 评分项 | 实现位置 | 对应章节 |
| --- | --- | --- |
| A. 部署 Neo4j、设计图模型与唯一性约束、使用 `MERGE` 录入无重复数据 | [docker-compose.yml](docker-compose.yml)、`01-init-graph.cypher`（原本机材料，公开版未包含）、neo4j-verify.txt（请在本机重新运行验证脚本生成） | 第 3 节 |
| B. Spring Boot 集成 SDN，完成 `@Node`、`@Relationship` 实体建模与 `Neo4jRepository` 配置 | [pom.xml](bookstore-backend/pom.xml)、[UserNode.java](bookstore-backend/src/main/java/org/sjtu/se/bookstore/graph/node/UserNode.java)、[BookNode.java](bookstore-backend/src/main/java/org/sjtu/se/bookstore/graph/node/BookNode.java)、[BookGraphRepository.java](bookstore-backend/src/main/java/org/sjtu/se/bookstore/graph/repository/BookGraphRepository.java)、[UserGraphRepository.java](bookstore-backend/src/main/java/org/sjtu/se/bookstore/graph/repository/UserGraphRepository.java) | 第 4 节 |
| C. 使用 `@Query` 编写参数化 Cypher 多跳推荐查询（含 `[*1..2]`、`WHERE NOT`、聚合排序）并暴露 REST API | [BookGraphRepository.java](bookstore-backend/src/main/java/org/sjtu/se/bookstore/graph/repository/BookGraphRepository.java)、[RecommendationServiceImpl.java](bookstore-backend/src/main/java/org/sjtu/se/bookstore/service/impl/RecommendationServiceImpl.java)、[RecommendationController.java](bookstore-backend/src/main/java/org/sjtu/se/bookstore/controller/RecommendationController.java) | 第 5 节 |
| D. 书城前端对接推荐接口、渲染推荐书单并与详情页流畅联动 | [recommendService.js](bookstore-frontend/src/services/recommendService.js)、[BookRecommendationSection.jsx](bookstore-frontend/src/components/BookRecommendationSection.jsx)、[RecommendationPage.jsx](bookstore-frontend/src/pages/RecommendationPage.jsx)、[BookListPage.jsx](bookstore-frontend/src/pages/BookListPage.jsx) | 第 6 节 |
| E. 提交材料规范完整（核心源码、初始化脚本、Neo4j Browser 与前端截图） | 完整源码与脚本、截图 01～05、[评分标准完成情况.md](评分标准完成情况.md)、[源码导航.md](源码导航.md) | 第 8 节 |

逐项评分核对详见 [评分标准完成情况.md](评分标准完成情况.md)，源码文件与行号索引详见 [源码导航.md](源码导航.md)。

---

## 2. 基线选择与系统架构

### 2.1 基线选择与精简策略

作业9已将作业5的在线书城精简为干净的单体架构（去除了 Kafka 订单队列与 SSE，恢复同步下单）。本次以作业9为基线，**移除与本作业无关的 MongoDB 评论模块**（`spring-boot-starter-data-mongodb`、`MongoConfig`、`Review*` 及相关前端评论组件），使运行时环境仅需 **MySQL + Neo4j**，聚焦于图数据库多跳推荐的核心能力，同时完整保留用户登录（JWT）、图书浏览与详情、购物车、订单与后台管理功能。

### 2.2 MySQL + Neo4j 双存储数据分工

```text
浏览器 React :5180
  ├─ 登录 / 图书详情 / 购物车 / 订单 ──▶ Spring Boot :8090 ──Spring Data JPA───▶ MySQL :3306  bookstore_assignment10
  └─ 好友在读 / 猜你喜欢推荐         ──▶ Spring Boot :8090 ──Spring Data Neo4j──▶ Neo4j :7687  (User, Book, FRIEND_OF, PURCHASED)
                                                             └─ 按 bookId 关联 MySQL 补全封面、价格、作者、库存
```

- **MySQL**：作为图书目录、用户账户、库存与订单交易的权威数据源（强事务与外键约束）。
- **Neo4j**：保存社交关系 `(:User)-[:FRIEND_OF]->(:User)` 与购书行为图谱 `(:User)-[:PURCHASED]->(:Book)`，通过 `User.username` 和 `Book.bookId` 与 MySQL 记录精确对应，承担多跳图遍历计算。
- **增量同步**：当用户在书城下单（`OrderServiceImpl.createOrder`）或管理员维护图书信息（`BookController`）时，后端尽力将新的 `PURCHASED` 边或图书元数据同步写入 Neo4j，确保推荐结果随购书行为动态更新。

---

## 3. Neo4j 部署、图模型与图谱初始化

### 3.1 Docker 单机部署

[docker-compose.yml](docker-compose.yml) 使用官方 `neo4j:5.26-community` 镜像部署单机实例：

- 宿主机 `127.0.0.1:7474` 映射 Neo4j Browser HTTP 界面，`127.0.0.1:7687` 映射 Bolt 协议端口；
- 命名卷 `neo4j-data` 持久化图数据，`./database/neo4j` 只读挂载至容器 `/scripts`；
- 通过 `cypher-shell -u neo4j -p ... 'RETURN 1'` 配置健康检查，`./scripts/start-neo4j.ps1` 等待健康就绪后返回。

### 3.2 图模型与唯一性约束

- **节点**：
  - `User`：`username`（唯一键）、`userId`、`displayName`
  - `Book`：`bookId`（唯一键，与 MySQL `books.id` 一致）、`title`、`author`、`category`
- **关系**：
  - `FRIEND_OF`：好友关系
  - `PURCHASED`：用户购书记录

在 `01-init-graph.cypher`（原本机材料，公开版未包含） 开头创建两条唯一性约束（幂等 `IF NOT EXISTS`）：

```cypher
CREATE CONSTRAINT user_username_unique IF NOT EXISTS
FOR (u:User) REQUIRE u.username IS UNIQUE;

CREATE CONSTRAINT book_bookId_unique IF NOT EXISTS
FOR (b:Book) REQUIRE b.bookId IS UNIQUE;
```

### 3.3 测试社交购书图谱设计（`MERGE` 幂等录入）

脚本使用 `MERGE` 录入 **7 个用户节点**、**6 本图书节点**、**7 条 `FRIEND_OF` 边**和 **13 条 `PURCHASED` 边**，以默认登录账号 `demo` 为中心构造清晰的 1~3 度社交层次：

| 相对 `demo` 跳数 | 用户 | 好友连接路径 | 已购图书（`PURCHASED`） |
| --- | --- | --- | --- |
| 0 度（本人） | `demo` | — | Book 1《深入理解计算机系统》 |
| 1 度好友 | `alice` | `demo — alice` | Book 1、Book 2《小王子》、Book 3《算法导论》、Book 4《三体》 |
| 1 度好友 | `bob` | `demo — bob` | Book 3《算法导论》、Book 4《三体》、Book 5《人类简史》 |
| 2 度好友 | `carol` | `demo — alice — carol` | Book 4《三体》 |
| 2 度好友（双路径） | `dave` | `demo — alice — dave` 且 `demo — bob — dave` | Book 3《算法导论》、Book 4《三体》 |
| 2 度好友 | `erin` | `demo — bob — erin` | Book 5《人类简史》 |
| 3 度好友（边界对照） | `frank` | `demo — alice — carol — frank` | Book 6《架构整洁之道》 |

该拓扑同时检验了五个关键性质：

1. **已购过滤**：Book 1《深入理解计算机系统》虽被 1 度好友 `alice` 买过，但 `demo` 已买，必须被 `WHERE NOT` 过滤；
2. **多路径好友去重**：`dave` 经 `alice`、`bob` 两条 2 跳路径均可达，去重后只计数 1 次；
3. **严格 1~2 跳边界**：Book 6《架构整洁之道》仅被 3 度好友 `frank` 购买，不出现在 `demo` 的推荐中，但在 `alice`（`frank` 为其 2 度好友）的推荐中正常出现；
4. **无向对称遍历**：`alice` 可反向经 `FRIEND_OF` 遍历到 `demo` 与 2 度好友 `bob`；
5. **明确降序排行**：`demo` 的推荐书单热度严格递减：Book 4《三体》(4) > Book 3《算法导论》(3) > Book 5《人类简史》(2) > Book 2《小王子》(1)。

执行 `python scripts/verify-neo4j.py` 验证结果（neo4j-verify.txt（请在本机重新运行验证脚本生成））：连续两次运行 `01-init-graph.cypher` 后计数恒为 `7, 6, 7, 13`；尝试 `CREATE (:User {username: 'demo'})` 和 `CREATE (:Book {bookId: 4})` 均被唯一性约束拒绝。

---

## 4. Spring Boot 集成 Spring Data Neo4j

1. **依赖与配置**：[pom.xml](bookstore-backend/pom.xml) 引入 `spring-boot-starter-data-neo4j`（Spring Data Neo4j 7.2.4 + Neo4j Java Driver 5.18.0），[application.properties](bookstore-backend/src/main/resources/application.properties) 配置 `spring.neo4j.uri=bolt://localhost:7687` 与认证凭据。
2. **实体建模**：
   - [UserNode.java](bookstore-backend/src/main/java/org/sjtu/se/bookstore/graph/node/UserNode.java) 使用 `@Node("User")`、`@Id`（`username`）与 `@Relationship(type = "FRIEND_OF")`、`@Relationship(type = "PURCHASED")` 建模用户及其好友、购书关系；
   - [BookNode.java](bookstore-backend/src/main/java/org/sjtu/se/bookstore/graph/node/BookNode.java) 使用 `@Node("Book")`、`@Id`（`bookId`）建模图书节点。
3. **仓储接口**：
   - [BookGraphRepository.java](bookstore-backend/src/main/java/org/sjtu/se/bookstore/graph/repository/BookGraphRepository.java) 继承 `Neo4jRepository<BookNode, Long>`；
   - [UserGraphRepository.java](bookstore-backend/src/main/java/org/sjtu/se/bookstore/graph/repository/UserGraphRepository.java) 继承 `Neo4jRepository<UserNode, String>`。
4. **JPA 与 Neo4j 双存储事务协调**：由于 JPA 与 SDN 各自注册 `transactionManager` 和 `neo4jTransactionManager`，[DualStoreTransactionConfig.java](bookstore-backend/src/main/java/org/sjtu/se/bookstore/config/DualStoreTransactionConfig.java) 实现 `TransactionManagementConfigurer` 指定 JPA 事务管理器作为普通 `@Transactional` 的默认项，避免多 Bean 歧义；同时配置 Cypher-DSL 使用 `Dialect.NEO4J_5`。

---

## 5. 自定义 `@Query` 多跳推荐查询与 REST API

### 5.1 参数化 Cypher 多跳查询

[BookGraphRepository.java](bookstore-backend/src/main/java/org/sjtu/se/bookstore/graph/repository/BookGraphRepository.java) 定义参数化查询 `findRecommendedBooksByUsername(@Param("username") String username, @Param("limit") int limit)`，映射至 Java record [BookRecommendationRow.java](bookstore-backend/src/main/java/org/sjtu/se/bookstore/graph/repository/BookRecommendationRow.java)：

```cypher
MATCH (me:User {username: $username})-[:FRIEND_OF*1..2]-(friend:User)-[:PURCHASED]->(book:Book)
WHERE friend <> me
  AND NOT (me)-[:PURCHASED]->(book)
WITH me, book, collect(DISTINCT friend) AS friends
WITH book,
     size(friends) AS purchaseCount,
     [f IN friends | f.username] AS friendUsernames,
     [f IN friends WHERE EXISTS { (me)-[:FRIEND_OF]-(f) } | f.username] AS directFriendUsernames
RETURN book.bookId AS bookId,
       book.title AS title,
       purchaseCount,
       size(directFriendUsernames) AS directFriendCount,
       purchaseCount - size(directFriendUsernames) AS secondDegreeFriendCount,
       friendUsernames,
       directFriendUsernames
ORDER BY purchaseCount DESC, directFriendCount DESC, book.bookId ASC
LIMIT $limit
```

### 5.2 RESTful 接口与业务融合

[RecommendationServiceImpl.java](bookstore-backend/src/main/java/org/sjtu/se/bookstore/service/impl/RecommendationServiceImpl.java) 将 Neo4j 推荐结果与 MySQL `BookRepository` 图书详情（作者、ISBN、价格、封面、分类、库存）合并，由 [RecommendationController.java](bookstore-backend/src/main/java/org/sjtu/se/bookstore/controller/RecommendationController.java) 暴露以下接口（均受 JWT 过滤器保护）：

| 接口 | 权限 | 返回内容 |
| --- | --- | --- |
| `GET /api/recommend/books`（及 `/api/v1/recommend/books`） | 已登录用户（管理员可传 `username`） | 按好友购买次数降序的 `RecommendedBookResponse` 列表 |
| `GET /api/recommend/overview`（及 `/api/v1/recommend/overview`） | 已登录用户（管理员可传 `username`） | 1 度/2 度好友列表、已购过滤图书、推荐书单及后端 Cypher 语句 |

若 Neo4j 暂不可用，Controller 统一捕获 `DataAccessException` / `Neo4jException` 返回 HTTP 503，避免影响书城其余核心浏览和下单功能。

---

## 6. 前端推荐栏目、独立推荐页与详情页联动

1. **接口封装**：[recommendService.js](bookstore-frontend/src/services/recommendService.js) 调用 `/api/recommend/books` 与 `/api/recommend/overview`，自动携带 JWT Token。
2. **首页“好友在读 / 猜你喜欢”栏目**：[BookRecommendationSection.jsx](bookstore-frontend/src/components/BookRecommendationSection.jsx) 集成在书城首页 [BookListPage.jsx](bookstore-frontend/src/pages/BookListPage.jsx) 顶部，展示 TOP 1～4 推荐图书封面、排名角标、推荐热度（`X 位好友买过`）、1 度/2 度好友来源标签与价格，点击任意卡片即跳转至 `/books/:id`。
3. **独立“猜你喜欢”页**：在 [AppLayout.jsx](bookstore-frontend/src/components/AppLayout.jsx) 侧边栏新增“猜你喜欢”菜单（路由 `/recommendations`，[RecommendationPage.jsx](bookstore-frontend/src/pages/RecommendationPage.jsx)），展示当前用户的 1 度/2 度好友统计、被 `WHERE NOT` 过滤的已购图书、带热度进度条的推荐排行榜以及后端执行的 Cypher 查询，点击书名或“查看详情”按钮直接进入图书详情页；管理员还可在右上角切换读者视角（如切换至 `alice` 查看 2 度好友 `frank` 推荐的《架构整洁之道》）。

---

## 7. 配置、脚本与测试验证记录

### 7.1 运行配置

| 项目 | 配置 |
| --- | --- |
| Java / Spring Boot | Java 21、Spring Boot 3.2.4、Spring Data Neo4j 7.2.4、Neo4j Java Driver 5.18.0 |
| 前端 | React 18、Ant Design 5、Vite 5，`http://127.0.0.1:5180` |
| 后端 | `http://localhost:8090` |
| MySQL | 本机 3306，独立数据库 `bookstore_assignment10` |
| Neo4j | Docker `neo4j:5.26-community`，Browser `127.0.0.1:7474`，Bolt `bolt://localhost:7687` |

### 7.2 测试与验证结果

| 验证项目 | 结果与证据 |
| --- | --- |
| Neo4j 图谱初始化与校验 (`verify-neo4j.py`) | 通过：两次 `MERGE` 计数恒定（7/6/7/13）；两条唯一性约束均成功拦截重复 `CREATE`；`demo` 与 `alice` 推荐结果与人工推演完全一致 —— neo4j-verify.txt（请在本机重新运行验证脚本生成） |
| 后端单元测试与真实 Neo4j 集成测试 (`./scripts/test-backend.ps1`) | **17 个测试全部通过**（0 失败、0 错误、0 跳过），覆盖 `RecommendationHttpIntegrationTest`（4 项）、`StatelessHttpIntegrationTest`（6 项）、`JwtServiceTest`（4 项）、`UserServiceImplTest`（3 项） —— backend-test-summary.txt（请在本机重新运行验证脚本生成） |
| 前端生产构建 (`npm run build`) | 通过 —— frontend-build-summary.txt（请在本机重新运行验证脚本生成） |
| 端到端浏览器运行与截图取证 (`capture-frontend.py`、`capture-neo4j-browser.py`) | 通过：真实界面渲染与详情页跳转均验证通过 —— browser-evidence.json（请在本机重新运行验证脚本生成） |

---

## 8. 截图说明

### 8.1 Neo4j Browser 社交购书图谱可视化

在 Neo4j Browser（`http://127.0.0.1:7474`）执行 `MATCH (n) OPTIONAL MATCH (n)-[r]->(m) RETURN n, r, m`，右侧概览显示 13 个节点（7 个绿色 `User`、6 个紫色 `Book`）与 20 条关系（7 条 `FRIEND_OF`、13 条 `PURCHASED`），清晰呈现 `demo` 的 1~3 度好友关系与购书记录。

（Neo4j Browser 社交购书图谱可视化；运行证据不随公开仓库提供）

### 8.2 Neo4j Browser 多跳推荐查询与唯一性约束

上方结果表展示针对 `demo` 执行 `-[:FRIEND_OF*1..2]-` 与 `WHERE NOT (me)-[:PURCHASED]->(book)` 后的 4 条降序推荐记录（《三体》4、《算法导论》3、《人类简史》2、《小王子》1）；下方结果表展示 `SHOW CONSTRAINTS` 返回的 `book_bookId_unique` 与 `user_username_unique` 两条唯一性约束。

（Neo4j Browser 多跳推荐查询与唯一性约束；运行证据不随公开仓库提供）

### 8.3 书城首页“好友在读 / 猜你喜欢”推荐栏目

使用 `demo / 123456` 登录书城，首页顶部即渲染“好友在读 / 猜你喜欢”栏目，按好友购买次数降序展示 TOP 1～4 推荐图书卡片、热度角标与 1 度/2 度好友来源标签。

（书城首页好友在读猜你喜欢推荐栏目；运行证据不随公开仓库提供）

### 8.4 独立“猜你喜欢”推荐页

点击侧边栏“猜你喜欢”进入 `/recommendations`，完整呈现 `demo` 的 1 度好友（`alice`、`bob`）、2 度好友（`carol`、`dave`、`erin`）、已被 `WHERE NOT` 过滤的已购图书《深入理解计算机系统》、带热度进度条的推荐排行榜以及后端执行的 Cypher 语句。

（独立猜你喜欢推荐页面；运行证据不随公开仓库提供）

### 8.5 推荐书单跳转图书详情页联动

点击推荐书单中排名第一的《三体》，页面平滑跳转至 `/books/4` 图书详情页，可直接查看库存、加入购物车或立即购买。

（点击推荐图书跳转至图书详情页；运行证据不随公开仓库提供）

---

## 9. 复现步骤

在 `homework/assignment10/assignment10/` 目录下依次执行：

```powershell
# 1. 启动 Neo4j 并初始化、校验图谱数据
./scripts/start-neo4j.ps1
python scripts/init-neo4j.py          # 如需重建：python scripts/init-neo4j.py --reset
python scripts/verify-neo4j.py

# 2. 初始化 MySQL 独立数据库（若 ../passwd 不存在请先设置 $env:DB_PASSWORD）
python scripts/init-db.py

# 3. 运行后端全部测试（含真实 Neo4j 多跳推荐集成测试）
./scripts/test-backend.ps1

# 4. 启动后端与前端
./scripts/start-backend.ps1
./scripts/start-frontend.ps1          # 另开终端

# 5. （可选）重新截取 Neo4j Browser 与前端页面截图
```
