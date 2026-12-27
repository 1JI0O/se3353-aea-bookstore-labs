> 公开整理版：移除了个人标识、私人会话和本机运行证据。文中实测数字属于原开发记录；当前复现请以 README 和仓库验证说明为准。

# 作业9实现报告：用 MongoDB 存储带嵌套回复的图书评论

工程目录为 `homework/assignment9/assignment9/`。本次在作业5书店系统的基础上，把图书评论存入 MongoDB：评论文档内嵌回复数组，并用聚合管道统计某本书的总平均分和回复总数。

文中代码路径均相对于工程目录。运行结果来自 `docs/evidence/` 和 `docs/screenshots/` 中保存的2026年11月29日运行记录，MongoDB 版本为 8.0.38，MySQL 为 8.0。

目录

1. 题目要求和对应实现
2. 工程基础和主要改动
3. MongoDB 部署
4. 评论文档结构
5. 插入测试数据
6. 聚合管道
7. 管道的核对
8. 后端实现
9. 前端页面
10. 配置和脚本
11. 测试与验证记录
12. 截图说明
13. 复现步骤

## 1. 题目要求和对应实现

作业9的背景是：商品评论带有层级嵌套回复，不适合存在 MySQL。题目要求：

- A. 本地或云端部署 MongoDB，用它存储图书评价（Review）。评价文档包含评论人、打分、文本，以及存放回复的嵌套数组 `replies`。
- B. 插入至少5条带有嵌套回复的评论文档。
- C. 编写聚合管道，计算某本书的总平均分，并用 `$unwind` 展开回复列表，统计所有回复的总数量；提交管道语句和运行结果截图。

评分标准共5项，每项1分。对应实现如下：

| 评分项 | 实现位置 | 报告对应章节 |
| --- | --- | --- |
| A. 构建符合要求的嵌套 Document 结构 | `database/mongo/01-init-reviews.js` 中的 `$jsonSchema` 校验器；后端 `document/Review.java`、`ReviewReply.java`、`UserRef.java` | 第4节 |
| B. 成功向 MongoDB 插入测试数据 | `01-init-reviews.js` 的 `insertMany`：11条评论，其中10条带回复 | 第5节 |
| C. 用 `$match` 筛选特定书籍 | 管道第1阶段 `{ $match: { bookId: 4 } }`，命中索引 `idx_reviews_book_created` | 第6.2、7.3节 |
| D. 用 `$group` 计算平均分 | 管道第3、4阶段，两次 `$group`，第二次用 `$avg` 计算总平均分 | 第6.2、6.3节 |
| E. 用 `$unwind` 或数组操作符统计嵌套元素数量 | 管道第2阶段 `$unwind`（保留无回复的评论），第3、4阶段计数并累加；另用 `$size` 交叉验证 | 第6.2、7.1节 |

管道语句和运行结果的截图为 `docs/screenshots/02-mongosh-aggregate.png`，见第12.2节。工程的逐项评分说明见 [评分标准完成情况.md](评分标准完成情况.md)。

## 2. 工程基础和主要改动

### 2.1 基线选择

作业5～8中，作业5是单体应用（一个 Spring Boot 服务 + React 前端），作业6～8逐步加入了服务拆分、Seata、Redis 和10万条图书数据。本次只需要在书店中增加评论存储和统计，单体结构最简单，因此选用作业5作为基线。

作业5的主要功能是 Kafka 订单排队和 SSE 结果推送，与本次作业无关，而且运行时需要额外启动 Kafka。本次删除了这部分：

- 后端删除 `KafkaConfig`、`messaging/`、`sse/`、`OrderQueueController`、`OrderQueueService`、`OrderTicket` 等类，以及 `spring-kafka` 依赖；
- `OrderController` 恢复同步下单接口 `POST /api/v1/users/{id}/orders` 和 `.../orders/direct`；
- 前端删除排队面板、`OrderQueueContext` 和 `orderStream.js`，购物车结算和“立即购买”改为直接调用同步接口；
- 数据库删除 `order_tickets` 表，`docker-compose.yml` 只保留 MongoDB。

用户、图书、购物车、订单、统计报表等其他功能保持不变。运行环境由“MySQL + Kafka”变为“MySQL + MongoDB”。

### 2.2 数据分工

```text
浏览器 React :5179
  ├─ 书籍 / 购物车 / 订单 ──▶ Spring Boot :8089 ──JPA──────────────▶ MySQL   bookstore_assignment9
  └─ 评论 / 回复 / 统计   ──▶ Spring Boot :8089 ──Spring Data MongoDB──▶ MongoDB :27019 bookstore_assignment9.reviews
```

用户、图书和订单需要事务和外键约束，仍然存放在 MySQL。评论及其回复的数量和层次不固定，而且总是一起读取，适合作为一个文档存放在 MongoDB。评论中的 `bookId`、`userId` 分别对应 MySQL 中的 `books.id` 和 `users.id`。

### 2.3 主要文件

| 文件或目录 | 本次作用 |
| --- | --- |
| `docker-compose.yml` | 单节点 MongoDB 8.0，宿主机端口27019，挂载 `database/mongo` 为只读目录 `/scripts` |
| `database/mongo/01-init-reviews.js` | 创建集合、`$jsonSchema` 校验器和索引，插入示例评论 |
| `database/mongo/02-aggregate-book-stats.js` | 聚合管道：总平均分和回复总数 |
| `database/mongo/03-pipeline-checks.js` | 中间结果、`$size` 交叉验证、错误写法对比、explain、全部图书概览、校验器拒绝 |
| `database/bookstore.sql` | MySQL 建表和演示数据，新增示例评论中的6个读者账号 |
| 后端 `document/Review.java`、`ReviewReply.java`、`UserRef.java` | 评论文档、回复子文档和用户快照的映射 |
| 后端 `config/MongoConfig.java` | 写入时不加 `_class` 字段，使存储结构与校验器一致 |
| 后端 `repository/ReviewRepository.java` | 按书查询评论、检查重复评价 |
| 后端 `repository/ReviewAggregations.java` | 用 Spring Data MongoDB 构建聚合管道 |
| 后端 `service/impl/ReviewServiceImpl.java` | 评论、回复、删除、统计和执行计划 |
| 后端 `controller/ReviewController.java` | 评论相关 REST 接口 |
| 前端 `components/BookReviewSection.jsx` | 图书详情页的评分统计、评论表单和嵌套回复 |
| 前端 `pages/AdminReviewPipelinePage.jsx` | 管理员“评论聚合分析”页 |
| `scripts/init-mongo.py`、`run-aggregation.py`、`capture-mongosh.py`、`capture-evidence.py` | 初始化、运行管道、控制台截图、页面截图 |

表中后端路径的前缀为 `bookstore-backend/src/main/java/org/sjtu/se/bookstore/`，前端路径的前缀为 `bookstore-frontend/src/`。

## 3. MongoDB 部署

MongoDB 使用 Docker 在本地部署，配置见 [docker-compose.yml](docker-compose.yml)：

```yaml
services:
  mongo:
    image: mongo:8.0
    container_name: bookstore-assignment9-mongo
    ports:
      - "127.0.0.1:27019:27017"
    volumes:
      - mongo-data:/data/db
      - ./database/mongo:/scripts:ro
    healthcheck:
      test: ["CMD", "mongosh", "--quiet", "--eval", "db.adminCommand('ping').ok"]
```

- 端口只绑定到 `127.0.0.1`，宿主机使用27019，避免与本机可能存在的默认27017冲突；
- 数据保存在命名卷 `mongo-data` 中，`docker compose down` 不会删除数据；
- `database/mongo` 以只读方式挂载到容器的 `/scripts`，因此可以直接用容器自带的 mongosh 执行脚本，本机不需要安装 mongosh；
- 健康检查用 `ping` 判断服务可用，`scripts/start-mongo.ps1` 使用 `docker compose up -d --wait` 等待检查通过。

后端连接串为 `mongodb://localhost:27019/bookstore_assignment9?serverSelectionTimeoutMS=3000`。MongoDB 不可用时，请求在3秒后失败，评论接口返回503，而不是长时间等待。

## 4. 评论文档结构

### 4.1 文档示例

下面是《三体》的一条评论，用 mongosh 的 `findOne` 读出（截图01，完整数据见 reviews-export.json（请在本机重新运行验证脚本生成））：

```js
{
  _id: ObjectId('6b0c1c21352e001f3da29cce'),
  bookId: Long('4'),                                  // MySQL books.id
  bookTitle: '三体',                                   // 书名快照
  reviewer: { userId: Long('4'), username: 'bob' },   // 评论人
  rating: 4,                                          // 打分 1~5（int32）
  content: '设定宏大，科学细节扎实；人物塑造略显单薄，但瑕不掩瑜。',   // 文本
  createdAt: ISODate('2026-11-21T12:40:00.000Z'),
  replies: [                                          // 嵌套的回复数组
    {
      replyId: ObjectId('6b0c1c21352e001f3da29cbd'),
      replier: { userId: Long('5'), username: 'carol' },
      content: '程心这个角色争议确实很大。',
      createdAt: ISODate('2026-11-21T13:15:00.000Z')
    },
    {
      replyId: ObjectId('6b0c1c21352e001f3da29cbe'),
      replier: { userId: Long('4'), username: 'bob' },
      content: '是的，不过她代表了另一种价值选择。',
      createdAt: ISODate('2026-11-21T13:32:00.000Z'),
      replyTo: 'carol'                                // 楼中楼：回复 carol
    }
  ]
}
```

### 4.2 字段说明

| 字段 | BSON 类型 | 说明 |
| --- | --- | --- |
| `_id` | ObjectId | 评论主键 |
| `bookId` | long | 对应 MySQL `books.id`，聚合管道 `$match` 的筛选字段 |
| `bookTitle` | string | 书名快照，列出评论时不必再查 MySQL；管理员改书名时同步更新 |
| `reviewer` | object | 评论人子文档 `{ userId: long, username: string }` |
| `rating` | int | 打分，1～5 |
| `content` | string | 评论文本，1～2000字 |
| `createdAt` | date | 评论时间 |
| `replies` | array | 回复数组，元素为子文档 |
| `replies[].replyId` | ObjectId | 回复 ID，删除单条回复时用 |
| `replies[].replier` | object | 回复人子文档，结构同 `reviewer` |
| `replies[].replyTo` | string，可省略 | 被回复者的用户名；省略表示直接回复评论 |
| `replies[].content` | string | 回复文本，1～1000字 |
| `replies[].createdAt` | date | 回复时间 |

### 4.3 为什么把回复嵌在评论里

如果使用 MySQL，评论和回复需要拆成两张表，展示一本书的评论时还要关联查询回复表。评论和它的回复总是一起显示，回复数量通常不大，因此本次把回复嵌入评论文档：

- 读取一本书的评论只需按 `bookId` 查一次 `reviews` 集合，每个文档已包含全部回复；
- 新增回复是对父文档执行一次 `$push`，删除回复是一次 `$pull`，都是单文档原子操作；
- 回复可以带 `replyTo`，后续增加点赞数、图片等字段时，不需要修改表结构。

层级回复采用“两层结构”：第一层是评论，第二层是评论下的回复，回复之间的指向关系用 `replyTo` 表示，即常见的“楼中楼”形式。这样 `replies` 只有一层数组，`$unwind` 一次就能展开全部回复。如果把回复做成无限递归嵌套，统计回复总数需要 `$graphLookup` 或多次展开，页面展示也会过深。

### 4.4 用 `$jsonSchema` 固定结构

MongoDB 本身不要求同一集合中的文档结构一致。为了让文档结构确定、可检查，`01-init-reviews.js` 在创建集合时设置了校验器（节选）：

```js
db.createCollection('reviews', {
  validator: { $jsonSchema: {
    bsonType: 'object',
    required: ['bookId', 'bookTitle', 'reviewer', 'rating', 'content', 'createdAt', 'replies'],
    properties: {
      bookId:   { bsonType: 'long' },
      reviewer: userRef,                                         // { userId: long, username: string }
      rating:   { bsonType: 'int', minimum: 1, maximum: 5 },
      content:  { bsonType: 'string', minLength: 1, maxLength: 2000 },
      createdAt:{ bsonType: 'date' },
      replies:  { bsonType: 'array', items: {
        bsonType: 'object',
        required: ['replyId', 'replier', 'content', 'createdAt'],
        additionalProperties: false,
        properties: { replyId: { bsonType: 'objectId' }, replier: userRef,
                      replyTo: { bsonType: 'string' }, content: { ... }, createdAt: { bsonType: 'date' } } } },
    } } },
  validationLevel: 'strict',
  validationAction: 'error',
});
```

`validationLevel: 'strict'` 和 `validationAction: 'error'` 表示所有插入和更新都要经过校验，不合规的写入直接失败。第7.4节验证了评分为6、缺少 `replies`、回复缺少 `replier` 的文档都会被拒绝。

### 4.5 索引

| 索引 | 字段 | 用途 |
| --- | --- | --- |
| `idx_reviews_book_created` | `{ bookId: 1, createdAt: -1 }` | 聚合管道的 `$match`；按书查询评论并按时间倒序 |
| `uk_reviews_book_reviewer` | `{ bookId: 1, 'reviewer.userId': 1 }`，唯一 | 同一用户对同一本书只能评价一次 |

## 5. 插入测试数据

### 5.1 数据内容

`01-init-reviews.js` 用 `insertMany` 一次插入11条评论，涉及4本书和8位用户。评论人和回复人都是 MySQL `users` 表中的账号（`bookstore.sql` 新增了 alice～frank 六个读者）。

| bookId | 书名 | 评论数 | 带回复的评论 | 回复数 | 评分 |
| --- | --- | --- | --- | --- | --- |
| 1 | 深入理解计算机系统 | 2 | 2 | 3 | 5、4 |
| 2 | 小王子 | 2 | 2 | 3 | 5、4 |
| 3 | 算法导论 | 1 | 1 | 1 | 4 |
| 4 | 三体 | 6 | 5 | 12 | 5、4、5、3、4、2 |
| 合计 | | 11 | 10 | 19 | |

《三体》作为聚合示例，特意包含一条没有回复的评论（frank，2分），以及回复数从1到4不等的评论。这两种情况可以检验管道是否正确处理“无回复”和“多条回复”。

脚本中的数值使用 `NumberLong` 和 `NumberInt` 写入，保证 `bookId`、`userId` 为 long，`rating` 为 int，与 Java 端写入的类型一致，也满足校验器。

### 5.2 插入结果

脚本执行后输出（截图01）：

```text
insertMany acknowledged=true, insertedCount=11
reviews total=11, with nested replies=10
indexes: _id_, idx_reviews_book_created, uk_reviews_book_reviewer
validator: $jsonSchema, validationLevel=strict, validationAction=error
```

“with nested replies=10”由 `countDocuments({ 'replies.0': { $exists: true } })` 统计，即 `replies` 数组至少有一个元素的评论有10条，满足“至少5条带有嵌套回复的评论文档”。

脚本可以重复执行：每次先删除并重建 `reviews` 集合，再插入相同的示例数据。`scripts/init-mongo.py` 在集合已有数据时拒绝执行，需要加 `--reset` 才会重建。

## 6. 聚合管道

### 6.1 管道语句

[02-aggregate-book-stats.js](database/mongo/02-aggregate-book-stats.js) 中的管道如下，`bookId` 默认为4（《三体》）：

```js
db.reviews.aggregate([
  // ① 只保留目标图书的评论
  { $match: { bookId: 4 } },

  // ② 展开回复数组：一条回复一行；没有回复的评论也保留一行
  { $unwind: { path: '$replies', preserveNullAndEmptyArrays: true } },

  // ③ 按评论分组：收拢回一条评论，取回评分，并数出这条评论展开出的回复行数
  { $group: {
      _id: '$_id',
      rating: { $first: '$rating' },
      replyCount: { $sum: { $cond: { if: { $eq: [{ $type: '$replies' }, 'object'] }, then: 1, else: 0 } } }
  } },

  // ④ 按书汇总：每条评论的评分只参与一次平均；累加回复数
  { $group: {
      _id: null,
      reviewCount: { $sum: 1 },
      averageRating: { $avg: '$rating' },
      totalReplies: { $sum: '$replyCount' }
  } },

  // ⑤ 整理输出，平均分保留两位小数
  { $project: { _id: 0, bookId: { $literal: 4 }, reviewCount: 1,
                averageRating: { $round: ['$averageRating', 2] }, totalReplies: 1 } }
])
```

运行结果：

```js
[ { reviewCount: 6, totalReplies: 12, bookId: 4, averageRating: 3.83 } ]
```

人工核算：6条评论的评分为5、4、5、3、4、2，合计23，平均 23 / 6 = 3.833…，保留两位为3.83；回复数为3、2、1、4、2、0，合计12。管道结果与人工核算一致。

### 6.2 各阶段的作用

| 阶段 | 输入 → 输出 | 说明 |
| --- | --- | --- |
| ① `$match` | 11条评论 → 6条 | 按 `bookId` 筛选《三体》的评论。放在第一阶段，可以使用索引，并让后续阶段只处理这本书的数据 |
| ② `$unwind` | 6条 → 13行 | 有 n 条回复的评论展开成 n 行，每行的 `replies` 变为单个回复子文档；frank 的评论没有回复，因 `preserveNullAndEmptyArrays: true` 保留为1行，此时 `replies` 字段不存在。5条有回复的评论展开为12行，加上 frank 的1行，共13行 |
| ③ `$group`（按评论） | 13行 → 6行 | 以评论 `_id` 分组，`$first` 取回评分；`$type` 为 `object` 的行是真实回复，计1；被保留的空行 `$type` 为 `missing`，计0。得到每条评论的回复数 |
| ④ `$group`（按书） | 6行 → 1行 | `_id: null` 把所有行归为一组：`$sum: 1` 统计评论数，`$avg` 计算总平均分，`$sum` 累加回复数 |
| ⑤ `$project` | 1行 → 1行 | 去掉 `_id`，加入 `bookId`，平均分用 `$round` 保留两位小数 |

第③阶段的中间结果（截图03）：

| 评论人 | 评分 | 回复数 |
| --- | --- | --- |
| alice | 5 | 3 |
| bob | 4 | 2 |
| carol | 5 | 1 |
| dave | 3 | 4 |
| erin | 4 | 2 |
| frank | 2 | 0 |

### 6.3 为什么需要两次 `$group`

题目要求在同一个管道里既用 `$unwind` 展开回复，又计算平均分。展开后，一条评论变成多行，评分也随之复制了多份。如果展开后直接按书 `$group` 求平均，会出现两个问题：

1. 有 n 条回复的评论，评分被计算 n 次，回复多的评论权重更大；
2. 默认的 `$unwind` 会丢弃 `replies` 为空数组的文档，没有回复的评论不参与平均。

第7.2节运行了这种错误写法，《三体》得到4.0，正确值是3.83。差异来自 frank 的2分被丢弃，以及 dave 的3分被计算了4次。

因此本管道在展开时保留空数组，展开后先按评论 `_id` 分组，把每条评论还原成一行，再按书汇总。这样平均分按评论计算，回复数也来自展开后的行。

### 6.4 统计其他图书

管道中只有 `$match` 和 `$literal` 使用了 `bookId`。运行时可以通过 `--eval` 传入其他 ID：

```powershell
docker exec bookstore-assignment9-mongo mongosh --quiet --eval "var bookId = 1" /scripts/02-aggregate-book-stats.js
```

没有评论的图书在 `$match` 后为空，管道返回空数组。后端把这种情况转换为评论数0、平均分 `null`、回复数0。

## 7. 管道的核对

[03-pipeline-checks.js](database/mongo/03-pipeline-checks.js) 用不同方法核对第6节的结果，输出保存在 pipeline-checks.txt（请在本机重新运行验证脚本生成）。

### 7.1 用 `$size` 交叉验证

评分标准E允许使用 `$unwind` 或数组操作符。核对脚本还用 `$size` 直接计算数组长度，不展开数组：

```js
db.reviews.aggregate([
  { $match: { bookId: 4 } },
  { $group: { _id: '$bookId', reviewCount: { $sum: 1 }, averageRating: { $avg: '$rating' },
              totalReplies: { $sum: { $size: '$replies' } } } },
  ...
])
// [ { reviewCount: 6, totalReplies: 12, bookId: Long('4'), averageRating: 3.83 } ]
```

两种写法的评论数、平均分和回复数完全一致。`scripts/run-aggregation.py` 每次运行都会比较这两组结果，不一致时报错退出。

### 7.2 错误写法对比

```js
db.reviews.aggregate([
  { $match: { bookId: 4 } },
  { $unwind: '$replies' },
  { $group: { _id: '$bookId', rowsAfterUnwind: { $sum: 1 }, wrongAverageRating: { $avg: '$rating' } } }
])
// [ { rowsAfterUnwind: 12, wrongAverageRating: 4 } ]
```

展开后只有12行（frank 的评论被丢弃），按行求平均得到 (5×3 + 4×2 + 5×1 + 3×4 + 4×2) / 12 = 48 / 12 = 4.0。这说明第6.3节的处理是必要的。

### 7.3 `$match` 使用索引

用 `explain('executionStats')` 查看管道前两个阶段的执行计划，winningPlan 中的阶段为：

```text
winningPlanStages: [ 'FETCH', 'IXSCAN' ]
indexName: 'idx_reviews_book_created'
totalKeysExamined: 6
totalDocsExamined: 6
documentsInCollection: 11
```

`IXSCAN` 表示 `$match` 通过索引 `idx_reviews_book_created` 定位文档。集合共11条评论，只扫描了6个索引键、读取了6个文档，即《三体》的评论，没有全集合扫描。

### 7.4 校验器拒绝不合规的文档

核对脚本尝试插入3个不合规的文档：

```text
rating = 6（超出 1~5）: 被拒绝，code=121，Document failed validation
缺少 replies 数组: 被拒绝，code=121，Document failed validation
回复缺少 replier: 被拒绝，code=121，Document failed validation
```

错误码121为 `DocumentValidationFailure`。这说明第4.4节的结构约束由 MongoDB 服务端强制执行。

### 7.5 全部图书概览

去掉 `$match` 后按 `bookId` 分组，可以得到所有图书的评分概览：

| bookId | 书名 | 评论数 | 平均分 | 回复数 |
| --- | --- | --- | --- | --- |
| 1 | 深入理解计算机系统 | 2 | 4.5 | 3 |
| 2 | 小王子 | 2 | 4.5 | 3 |
| 3 | 算法导论 | 1 | 4 | 1 |
| 4 | 三体 | 6 | 3.83 | 12 |

结果与第5.1节的数据表一致。

## 8. 后端实现

### 8.1 文档映射

`Review` 用 `@Document(collection = "reviews")` 映射集合，`reviewer` 和 `replies` 分别映射为 `UserRef` 和 `List<ReviewReply>`。`ReviewReply` 的 `replyId` 直接使用 `ObjectId` 类型，存储为 BSON ObjectId。

Spring Data MongoDB 默认会在文档中写入 `_class` 字段，而校验器对 `reviewer`、`replies` 子文档设置了 `additionalProperties: false`，多出的 `_class` 会导致写入失败。`MongoConfig` 把类型映射器设置为 `DefaultMongoTypeMapper(null)`，后端写入的文档与 mongosh 插入的示例数据结构相同。

工程同时使用 Spring Data JPA 和 Spring Data MongoDB。`ReviewRepository` 继承 `MongoRepository`，其他仓库继承 `JpaRepository`，Spring 按父接口把仓库分配给对应的存储。

### 8.2 用 Spring Data MongoDB 构建同一个管道

[ReviewAggregations.java](bookstore-backend/src/main/java/org/sjtu/se/bookstore/repository/ReviewAggregations.java)：

```java
return Aggregation.newAggregation(
        Aggregation.match(Criteria.where("bookId").is(bookId)),                 // ① $match
        Aggregation.unwind("replies", true),                                    // ② $unwind，保留空数组
        Aggregation.group("_id")                                                // ③ 按评论分组
                .first("rating").as("rating")
                .sum(ConditionalOperators
                        .when(ComparisonOperators.valueOf(DataTypeOperators.Type.typeOf("replies"))
                                .equalToValue("object"))
                        .then(1).otherwise(0)).as("replyCount"),
        Aggregation.group()                                                     // ④ 按书汇总
                .count().as("reviewCount")
                .avg("rating").as("averageRating")
                .sum("replyCount").as("totalReplies"),
        Aggregation.project()                                                   // ⑤ 整理输出
                .andExclude("_id")
                .and(LiteralOperators.Literal.asLiteral(bookId)).as("bookId")
                .andInclude("reviewCount")
                .and(ArithmeticOperators.Round.roundValueOf("averageRating").place(2)).as("averageRating")
                .andInclude("totalReplies"));
```

`ReviewAggregationsTest` 把这段代码生成的5个阶段与 mongosh 脚本的管道逐个比较，字段顺序和取值都相同。因此网页上的统计和 mongosh 中的结果来自同一个管道。

`ReviewServiceImpl.getStats` 执行管道，`getUniqueMappedResult()` 取得唯一的结果行。结果为空时，返回评论数0、平均分 `null`、回复数0。

### 8.3 评论和回复的写入

| 操作 | 实现 | 说明 |
| --- | --- | --- |
| 发表评论 | `reviewRepository.insert` | 先在 MySQL 中确认图书存在并取得书名；评分须为1～5，内容去掉首尾空白后不能为空；已评价过返回409 |
| 回复 | `findAndModify` + `$push` | 原子地向 `replies` 追加一个元素，并直接返回更新后的文档；并发回复不会互相覆盖 |
| 删除回复 | `findAndModify` + `$pull` | 按 `replyId` 从数组中移除一个元素 |
| 删除评论 | `deleteById` | 回复随评论文档一起删除 |

重复评价有两层检查：先用 `existsByBookIdAndReviewerUserId` 返回友好提示；若两个请求同时通过检查，唯一索引 `uk_reviews_book_reviewer` 会让第二次插入抛出 `DuplicateKeyException`，同样转换为409。

`replyTo` 只能是本条评论的评论人或已有回复人，否则返回400。删除评论或回复时，只有作者本人或管理员可以操作，其他用户返回403。

时间使用 `Instant.now().truncatedTo(MILLIS)`。BSON 日期精度为毫秒，截断后接口返回的时间与数据库保存的值一致。

### 8.4 与 MySQL 的一致性

MySQL 是图书数据的权威来源，评论中的 `bookTitle` 是冗余副本。管理员修改书名后，`BookController` 调用 `syncBookTitle`，用 `updateMulti` 更新该书全部评论的 `bookTitle`；删除图书后，调用 `deleteReviewsOfBook` 删除其评论。

两个数据库之间没有分布式事务，这两步在 MySQL 操作成功后执行。MongoDB 暂时不可用时只记录警告，不影响图书的修改和删除。评论读取以 `bookId` 为准，即使书名副本暂时没有同步，也不会关联到错误的图书。

### 8.5 接口

| 接口 | 权限 | 说明 |
| --- | --- | --- |
| `GET /api/v1/books/{bookId}/reviews` | 登录用户 | 评论及嵌套回复，按时间倒序（使用索引 `idx_reviews_book_created`） |
| `GET /api/v1/books/{bookId}/reviews/stats` | 登录用户 | 聚合管道结果 |
| `POST /api/v1/books/{bookId}/reviews` | 登录用户 | 发表评论，成功返回201 |
| `POST /api/v1/reviews/{reviewId}/replies` | 登录用户 | 回复，成功返回201 |
| `DELETE /api/v1/reviews/{reviewId}` | 作者或管理员 | 删除评论 |
| `DELETE /api/v1/reviews/{reviewId}/replies/{replyId}` | 作者或管理员 | 删除回复 |
| `GET /api/v1/admin/reviews/pipeline?bookId=` | 管理员 | 实际发送的管道阶段、原始结果、耗时和 explain 摘要 |

所有接口都经过原有的 JWT 过滤器。`/api/v1/admin/` 下的接口只允许管理员访问。

## 9. 前端页面

### 9.1 图书详情页的读者评价

`BookReviewSection` 放在图书详情页的图书信息下方：

- 顶部显示聚合管道返回的总平均分、评价数和回复总数；
- 未评价过的用户可以选择星级并填写评论；已评价过的用户看到提示，不再显示表单；
- 每条评论显示评论人、星级、时间和内容，下方以浅色区域显示嵌套回复；
- 点击评论的“回复”是直接回复评论；点击某条回复的“回复”会带上 `replyTo`，显示为“demo 回复 @alice”；
- 评论人自己的回复带“楼主”标签；作者和管理员可以看到“删除”按钮。

发表评论、回复或删除后，页面重新读取评论列表和统计，评分和回复数随之更新。

### 9.2 管理员“评论聚合分析”页

管理员菜单新增“评论聚合分析”。选择图书并点击“执行聚合”后，页面显示：

- 评价数、总平均分、回复总数和服务端耗时；
- 5个管道阶段及每个阶段的作用；
- 后端实际发送给 MongoDB 的管道语句（由 `Aggregation.toPipeline` 生成，按 mongosh 格式每阶段一行）；
- 原始运行结果；
- `$match` 的执行计划：winningPlan 中的阶段、使用的索引、扫描的索引键和读取的文档数。

## 10. 配置和脚本

### 10.1 运行配置

| 项目 | 配置 |
| --- | --- |
| Java、Spring Boot | Java 21、Spring Boot 3.2.4、Spring Data MongoDB 4.2、MongoDB Java Driver 4.11 |
| 前端 | React 18、Ant Design 5、Vite 5，`127.0.0.1:5179` |
| 后端 | `localhost:8089` |
| MySQL | 本机3306，数据库 `bookstore_assignment9` |
| MongoDB | `mongo:8.0`（8.0.38），宿主机端口27019，数据库 `bookstore_assignment9`，集合 `reviews` |

数据库名和端口都与之前的作业不同，不影响其他作业的数据。MySQL 密码从环境变量或工程外一层的 `passwd` 文件读取，JWT 密钥保存在 `%LOCALAPPDATA%/BookstoreAssignment9/`，都不在源码目录中。

### 10.2 脚本

| 脚本 | 用途 |
| --- | --- |
| `start-mongo.ps1`、`stop-mongo.ps1` | 启动 MongoDB 并等待健康检查；停止容器但保留数据 |
| `init-mongo.py` | 在容器中执行 `01-init-reviews.js`；集合已有数据时需要 `--reset` |
| `init-db.py` | 初始化 MySQL；库中已有表时拒绝执行 |
| `start-backend.ps1`、`start-frontend.ps1` | 启动后端和前端，自动查找 JDK 21 |
| `test-backend.ps1` | 执行后端测试 |
| `run-aggregation.py` | 执行 02、03 脚本并导出全部文档，保存到 `docs/evidence/`；检查 `$unwind` 与 `$size` 结果一致、`$match` 使用索引、校验器拒绝3个不合规文档 |
| `capture-mongosh.py` | 打开控制台运行 mongosh 并截图（截图01～04） |
| `capture-evidence.py` | 用 Playwright 和 Edge 打开真实页面截图（截图05～07），结束时删除演示中新增的评论 |

## 11. 测试与验证记录

### 11.1 Java 测试

backend-test-summary.txt（请在本机重新运行验证脚本生成） 保存了 `mvn test` 的结果，共21个测试，失败、错误和跳过数量均为0：

| 测试类 | 数量 | 内容 |
| --- | --- | --- |
| `ReviewAggregationsTest` | 2 | Java 生成的5个阶段与 mongosh 管道逐阶段相同；`$match` 使用传入的 `bookId` |
| `ReviewHttpIntegrationTest` | 6 | 连接真实 MongoDB 的评论接口端到端测试 |
| `StatelessHttpIntegrationTest` | 6 | 原有 JWT 认证、权限和虚拟线程测试 |
| `JwtServiceTest` | 4 | 原有 JWT 签发和校验 |
| `UserServiceImplTest` | 3 | 原有用户服务 |
| 合计 | 21 | |

`ReviewHttpIntegrationTest` 使用独立数据库 `bookstore_assignment9_test`。测试开始时，从正式集合复制 `$jsonSchema` 校验器和索引，因此后端写入的每个文档都要经过服务端校验；测试结束后删除该测试库。测试覆盖：

- 发表评论返回201，存储的 `bookId`、`userId` 为 long，`rating` 为 int，文档中没有 `_class`；
- 两次回复通过 `$push` 追加到同一文档，`replyTo` 指向非本楼用户时返回400；
- 一条带2条回复的5分评论和一条无回复的2分评论，统计结果为评论数2、平均分3.5、回复数2，说明无回复的评论没有被丢弃；没有评论的图书返回0、`null`、0；
- 重复评价返回409，评分为6或内容为空返回400，图书不存在或评论 ID 无效返回404，未登录返回401；
- 普通用户访问管理员管道接口返回403；管理员得到5个阶段，执行计划使用 `idx_reviews_book_created`；
- 他人不能删除评论或回复（403），本人和管理员可以删除。

MongoDB 未启动或未初始化时，这6个测试跳过，其余15个测试只依赖 H2，可以单独运行。

### 11.2 数据库与页面验证

| 记录 | 验证内容 | 结果 |
| --- | --- | --- |
| aggregation-output.txt（请在本机重新运行验证脚本生成） | 聚合管道语句和结果 | 《三体》评论数6、平均分3.83、回复数12 |
| pipeline-checks.txt（请在本机重新运行验证脚本生成） | 中间结果、`$size` 交叉验证、错误写法、explain、全部图书、校验器 | 两种写法一致；错误写法得4.0；`IXSCAN`；3个不合规文档被拒绝 |
| reviews-export.json（请在本机重新运行验证脚本生成） | 全部11条评论，Canonical Extended JSON | 可以看到 `$numberLong`、`$numberInt`、`$oid`、`$date` 等 BSON 类型 |
| browser-evidence.json（请在本机重新运行验证脚本生成） | 页面操作前后的统计 | 《人类简史》新增1条评论和2条回复后统计为1、4.0、2；清理后《三体》统计不变 |
| frontend-build-summary.txt（请在本机重新运行验证脚本生成） | 前端生产构建 | 构建成功 |

此外，用接口手工检查了同步下单和取消订单：“立即购买”直接返回订单，取消后状态为 `cancelled`。

## 12. 截图说明

### 12.1 插入数据和嵌套文档

截图01执行 `01-init-reviews.js`，输出插入11条、带回复10条、两个索引和校验器设置；随后用 `findOne` 读出 bob 对《三体》的评论，可以看到 `reviewer` 子文档和含2个元素的 `replies` 数组，第二条回复带 `replyTo: 'carol'`。

（插入示例评论并读出一条嵌套文档；运行证据不随公开仓库提供）

### 12.2 聚合管道语句及运行结果

截图02执行 `02-aggregate-book-stats.js`，上方为完整的管道语句（`$match`、`$unwind`、两次 `$group`、`$project`），下方为运行结果：评论数6、回复总数12、平均分3.83。

（聚合管道语句及运行结果；运行证据不随公开仓库提供）

### 12.3 中间结果和交叉验证

截图03为第③阶段后每条评论的评分和回复数，以及 `$size` 交叉验证的结果。

（第③阶段中间结果与 $size 交叉验证；运行证据不随公开仓库提供）

### 12.4 错误写法、执行计划和校验器

截图04依次为错误写法得到的4.0、`$match` 的执行计划（`IXSCAN`，扫描6个键），以及校验器拒绝3个不合规文档。

（错误写法对比、explain 与校验器；运行证据不随公开仓库提供）

### 12.5 图书详情页的评论

截图05为 demo 用户打开《三体》详情页。评分区显示3.83、6条评价、12条回复，与 mongosh 结果相同；下面按时间倒序列出评论和嵌套回复。

（《三体》详情页的评论和嵌套回复；运行证据不随公开仓库提供）

### 12.6 发表评论和楼中楼回复

截图06为《人类简史》页面：demo 发表4星评论，alice 回复，demo 再回复 @alice。统计变为平均分4.00、1条评价、2条回复。

（发表评论和楼中楼回复；运行证据不随公开仓库提供）

### 12.7 管理员聚合分析页

截图07为管理员页面，显示后端实际发送的5个阶段、运行结果和执行计划。

（管理员评论聚合分析页；运行证据不随公开仓库提供）

`capture-evidence.py` 在截图06中新增的评论会在脚本结束时删除，因此示例数据和截图01～04保持一致。

## 13. 复现步骤

以下命令在 `homework/assignment9/assignment9/` 目录执行。需要 Docker Desktop、JDK 21、Maven 3.9、MySQL 8、Node.js/npm 和 Python 3.9及以上。

### 13.1 启动 MongoDB 并插入示例数据

```powershell
./scripts/start-mongo.ps1
python scripts/init-mongo.py          # 已有数据时：python scripts/init-mongo.py --reset
```

### 13.2 运行聚合管道

```powershell
docker exec bookstore-assignment9-mongo mongosh --quiet --eval "var bookId = 4" /scripts/02-aggregate-book-stats.js
docker exec bookstore-assignment9-mongo mongosh --quiet /scripts/03-pipeline-checks.js
python scripts/run-aggregation.py     # 保存输出并自动核对
```

### 13.3 启动书店系统

```powershell
$env:DB_PASSWORD = '你的MySQL密码'     # 已有工程外的 ../passwd 时可省略
python scripts/init-db.py
./scripts/start-backend.ps1
./scripts/start-frontend.ps1           # 另开终端
```

访问 <http://127.0.0.1:5179>，用 `demo / 123456` 登录后打开《三体》查看评论；用 `admin / admin123` 登录后打开“评论聚合分析”。

### 13.4 测试和截图

```powershell
./scripts/test-backend.ps1
python -m pip install -r scripts/requirements-evidence.txt
```

`capture-mongosh.py` 的第一个场景会重建示例数据，应在页面演示之前运行。
