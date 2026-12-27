# 应用系统体系架构 · 作业9：MongoDB 存储图书评论（嵌套回复 + 聚合管道）

[原始作业要求](../../assignments/assignment09.pdf) · [实现报告](REPORT.md) · [统一复现指南](../../docs/RUNNING.md)

> 公开整理版：本机运行证据、截图和提交打包流程未公开。先按统一复现指南配置自己的凭据；以下历史说明中如提到 `passwd`，请改用 `DB_PASSWORD` 环境变量。

本作业以作业5的书店（Spring Boot 3.2 / Java 21 / JWT 无状态认证 / React + Vite）为基础，用 MongoDB 存储图书评论。作业5中的 Kafka 订单排队和 SSE 推送已经去掉，下单恢复为同步接口，运行时只需要 MySQL 和 MongoDB。

- **文档结构**：集合 `reviews` 中每条评论包含评论人 `reviewer`、打分 `rating`、文本 `content`，以及嵌套数组 `replies`。结构由 `$jsonSchema` 校验器约束。
- **测试数据**：插入 11 条评论，其中 10 条带嵌套回复，合计 19 条回复。
- **聚合管道**：先用 `$match` 筛选某本书，再用 `$unwind` 展开 `replies`，然后两次 `$group` 分别计算总平均分和回复总数，最后 `$project` 整理输出。
- **接入业务**：图书详情页展示评分统计、评论和楼中楼回复，用户可以评论和回复；管理员可以在“评论聚合分析”页查看实际执行的管道和执行计划。

逐项评分对照、管道解读与截图见 [评分标准完成情况.md](评分标准完成情况.md)；评分项对应的源码位置见 [源码导航.md](源码导航.md)。

```text
浏览器 React :5179
  ├─ 书籍 / 购物车 / 订单 ──▶ Spring Boot :8089 ──JPA──▶ MySQL     bookstore_assignment9
  └─ 评论 / 回复 / 统计   ──▶ Spring Boot :8089 ──Spring Data MongoDB──▶ MongoDB :27019  bookstore_assignment9.reviews
```

## 目录

| 路径 | 用途 |
| --- | --- |
| `database/mongo/01-init-reviews.js` | 创建 `reviews` 集合、`$jsonSchema` 校验器和两个索引，插入 11 条示例评论 |
| `database/mongo/02-aggregate-book-stats.js` | **聚合管道**：计算总平均分并统计回复总数（`$match` / `$unwind` / `$group`） |
| `database/mongo/03-pipeline-checks.js` | 核对脚本：中间结果、`$size` 交叉验证、错误写法对比、explain、全部图书概览、校验器拒绝 |
| `database/bookstore.sql` | MySQL 建库建表、演示用户（含示例评论的评论人）和 6 本图书 |
| `docker-compose.yml` | 单节点 MongoDB 8.0，宿主机端口 27019 |
| `bookstore-backend/` | 评论文档映射 `document/`、聚合管道 `repository/ReviewAggregations`、`ReviewServiceImpl`、`ReviewController` |
| `bookstore-frontend/` | `components/BookReviewSection`（详情页评论区）、`pages/AdminReviewPipelinePage`（聚合分析页） |
| `scripts/` | 启动、初始化、运行聚合、截图和测试脚本 |
| `docs/screenshots/`、`docs/evidence/` | 运行截图和运行输出 |
| `评分标准完成情况.md`、`源码导航.md` | 逐项评分对照；评分项对应的源码文件、行号与调用链 |

## 运行

需要 Docker Desktop、JDK **21**、Maven 3.9、MySQL 8（`mysql` 命令可用）、Node.js/npm、Python 3.9+，以及 PowerShell。以下命令都在本目录执行：

```powershell
cd "labs/assignment09"
```

```powershell
# 1. 启动 MongoDB（127.0.0.1:27019），等待健康检查通过
./scripts/start-mongo.ps1

# 2. MongoDB：创建集合、校验器、索引，插入示例评论
python scripts/init-mongo.py            # 已有数据时拒绝执行；重建为示例数据：--reset

# 3. MySQL：仅首次运行时初始化（先在当前终端设置 $env:DB_PASSWORD）
python scripts/init-db.py

# 4. 启动后端 http://localhost:8089（自动查找 JDK 21）
./scripts/start-backend.ps1

# 5. 另开终端启动前端 http://127.0.0.1:5179
./scripts/start-frontend.ps1
```

演示账号：`demo / 123456`（顾客）、`admin / admin123`（管理员）。示例评论的评论人 `alice`、`bob`、`carol`、`dave`、`erin`、`frank` 的密码都是 `123456`。

本机没有安装 mongosh 也可以运行：所有 mongosh 脚本都通过容器内自带的 mongosh 执行。`docker-compose.yml` 把 `database/mongo` 以只读方式挂载到容器的 `/scripts` 目录。

## 运行聚合管道

```powershell
docker exec bookstore-assignment9-mongo mongosh --quiet --eval "var bookId = 4" /scripts/02-aggregate-book-stats.js
```

```js
db.reviews.aggregate([
  { $match: { bookId: 4 } },
  { $unwind: { path: '$replies', preserveNullAndEmptyArrays: true } },
  { $group: { _id: '$_id', rating: { $first: '$rating' },
              replyCount: { $sum: { $cond: { if: { $eq: [{ $type: '$replies' }, 'object'] }, then: 1, else: 0 } } } } },
  { $group: { _id: null, reviewCount: { $sum: 1 }, averageRating: { $avg: '$rating' }, totalReplies: { $sum: '$replyCount' } } },
  { $project: { _id: 0, bookId: { $literal: 4 }, reviewCount: 1, averageRating: { $round: ['$averageRating', 2] }, totalReplies: 1 } }
])
// 结果：[ { reviewCount: 6, totalReplies: 12, bookId: 4, averageRating: 3.83 } ]
```

`$unwind` 之后先按评论 `_id` 分组，再按书汇总。这样每条评论的评分只参与一次平均。如果展开后直接求平均，有 n 条回复的评论会被计算 n 次，没有回复的评论会被丢弃。核对脚本中的错误写法会得到 4.0，而正确结果是 3.83。

## 接口（均需 `Authorization: Bearer <JWT>`）

| 接口 | 说明 |
| --- | --- |
| `GET /api/v1/books/{bookId}/reviews` | 某本书的评论及嵌套回复，按时间倒序 |
| `GET /api/v1/books/{bookId}/reviews/stats` | 执行聚合管道，返回 `{bookId, reviewCount, averageRating, totalReplies}` |
| `POST /api/v1/books/{bookId}/reviews` | `{"rating":5,"content":"..."}`；评分为 1~5，同一用户对同一本书只能评价一次（重复评价返回 409） |
| `POST /api/v1/reviews/{reviewId}/replies` | `{"content":"...","replyTo":"alice"}`；用 `$push` 原子追加到 `replies` 数组，`replyTo` 可省略 |
| `DELETE /api/v1/reviews/{reviewId}` | 删除评论（作者或管理员） |
| `DELETE /api/v1/reviews/{reviewId}/replies/{replyId}` | 用 `$pull` 删除一条回复（回复人或管理员） |
| `GET /api/v1/admin/reviews/pipeline?bookId=4` | 管理员：实际发送的管道阶段、原始结果、耗时和 explain 摘要 |
| `POST /api/v1/users/{id}/orders`、`.../orders/direct` | 同步下单（购物车结算 / 立即购买），替代作业5的 Kafka 排队 |

## 测试与证据

```powershell
./scripts/test-backend.ps1                   # 21 个测试；MongoDB 已启动并初始化时，6 个评论端到端测试会执行，否则跳过
python scripts/run-aggregation.py            # 运行 02/03 脚本，输出保存到 docs/evidence/，并检查 $unwind 与 $size 的结果是否一致
python -m pip install -r scripts/requirements-evidence.txt
```

评论端到端测试使用独立数据库 `bookstore_assignment9_test`。测试会从正式集合复制校验器和索引，因此应用写入的每个文档都要经过服务端 `$jsonSchema` 校验；测试结束后删除该测试库。

## 配置

| 环境变量 | 默认值 / 用途 |
| --- | --- |
| `MONGODB_URI` | `mongodb://localhost:27019/bookstore_assignment9?serverSelectionTimeoutMS=3000` |
| `MONGODB_TEST_URI` | 测试用，默认指向 `bookstore_assignment9_test` |
| `DB_URL`、`DB_USERNAME`、`DB_PASSWORD` | 默认连接本机 MySQL `bookstore_assignment9`，用户 root |
| `JWT_SECRET`、`JWT_TTL_SECONDS` | Base64 签名密钥（启动脚本自动生成在 `%LOCALAPPDATA%/BookstoreAssignment9/`）；Token 有效期 3600 秒 |
| `SERVER_PORT` / `FRONTEND_PORT` / `VITE_API_BASE_URL` | 8089 / 5179 / `http://localhost:8089` |

停止 MongoDB：`./scripts/stop-mongo.ps1`（保留数据）。`docker compose down -v` 会同时删除数据卷。
