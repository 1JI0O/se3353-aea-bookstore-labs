> 公开整理版：移除了个人标识、私人会话和本机运行证据。文中实测数字属于原开发记录；当前复现请以 README 和仓库验证说明为准。

# 作业8实现报告：数据库表设计、订单快照与复合索引

工程目录为 `homework/assignment8/assignment8/`。本次在作业7书店系统的基础上，完成数据库表设计、订单信息的反范式化存储，以及10万条图书数据下的复合索引分析。

文中代码路径均相对于工程目录。实验数据来自 `docs/evidence/` 中保存的2026年10月27日运行记录，执行计划的数据库版本为 MySQL 8.0.45。

目录

1. 题目要求和对应实现
2. 工程基础和主要改动
3. 数据库表设计
4. 订单中保存哪些冗余信息
5. 订单快照的写入和读取
6. 修改昵称、书名和价格后的验证
7. 10万条图书数据的生成
8. 复合索引的设计
9. 业务查询的执行计划
10. 覆盖索引、分页排序和补充查询
11. 实际执行时间
12. 前后端的配套修改
13. 配置和脚本
14. 测试与验证记录
15. 截图说明
16. 复现步骤

## 1. 题目要求和对应实现

作业8要求对书店系统的商品、用户和订单库表进行性能优化，具体包括三部分：

- A. 提交 MySQL 建表 DDL，包含用户表、图书表、订单主表和订单详情表。
- B. 在表设计中体现反范式化，例如在订单主表中冗余保存用户昵称和图书快照，并解释这样设计的原因。
- C. 向图书表插入10万条模拟数据，建立复合索引，使用 `EXPLAIN` 分析查询，提交截图并解释 `type`、`key`、`Extra`。其中 `Extra` 要出现 `Using index condition` 或 `Using index`。

评分标准共5项，每项1分。对应实现如下：

| 评分项 | 实现位置 | 报告对应章节 |
| --- | --- | --- |
| 主键、数据类型和建表语句合理 | `database/schema.sql` | 第3节 |
| 指出冗余字段并解释业务原因 | `OrderServiceImpl`、`OrderBookSnapshot`、`Order` | 第4～6节 |
| 正确创建复合索引 | `books.idx_books_category_price (category, price)` | 第7、8节 |
| 提交执行计划截图 | `docs/screenshots/01-mysql-cli-explain.png`、`02-mysql-cli-explain-analyze.png`、`04-web-admin-explain.png` | 第15节 |
| 解释执行计划，判断索引是否生效 | `database/explain-category-price.sql`、`docs/evidence/explain-output.txt` | 第9～11节 |

题目还要求压缩提交自己编写的源码、脚本和文档，排除第三方 Jar 包等依赖。工程的逐项评分说明见 [评分标准完成情况.md](评分标准完成情况.md)。

## 2. 工程基础和主要改动

### 2.1 沿用作业7的服务划分

作业7已经将书店拆成订单服务和库存服务。订单服务管理用户、购物车和订单，库存服务管理图书和库存，两个服务分别访问自己的数据库。异步下单使用 Kafka，处理结果通过 SSE 返回浏览器；跨服务的库存与订单操作由 Seata AT 全局事务协调。图书详情还保留了 Redis 缓存和 Sentinel 限流。

作业8沿用这些功能，主要修改数据库结构、订单展示数据的保存方式和图书列表的查询方式：

```text
浏览器 React :5178
  │
  ├─ 图书筛选、分页
  │    → 订单服务 :8098
  │    → 库存服务 :8099
  │    → bookstore_assignment8_inventory.books
  │
  ├─ 我的订单、后台订单管理
  │    → 订单服务 :8098
  │    → bookstore_assignment8_order.orders
  │
  └─ 提交订单
       → Kafka :9098
       → 消费者创建订单
       → Seata TC :8093 协调订单库与库存库
```

图书详情的 Redis 端口为6388。作业8使用独立的数据库名、应用端口和容器名。

### 2.2 主要文件

| 文件或目录 | 本次作用 |
| --- | --- |
| `database/schema.sql` | 两个数据库的完整建表 DDL，包含列注释、主键、索引和约束 |
| `database/seed-demo.sql` | 演示账号和6本图书 |
| `database/seed-books-100k.sql` | 生成100,000条模拟图书记录，并更新统计信息 |
| `database/explain-category-price.sql` | 执行计划及实际执行时间分析 |
| 后端 `entity/Order.java`、`entity/OrderItem.java`、`entity/User.java` | 映射订单快照、订单明细和昵称字段 |
| 后端 `dto/OrderBookSnapshot.java`、`dto/OrderResponse.java` | 定义快照内容和订单响应 |
| 后端 `service/impl/OrderServiceImpl.java` | 创建快照，用快照生成订单展示数据 |
| 后端 `dto/BookQuery.java`、`dto/PageResponse.java` | 图书筛选条件和分页响应 |
| 后端 `repository/BookRepository.java` | 经 HTTP 调用库存服务，传递分页、批量查询和执行计划请求 |
| 库存服务 `InventoryService.java` | 执行分页 SQL、批量查询和 `EXPLAIN` |
| 前端 `pages/BookListPage.jsx`、`pages/AdminBookPage.jsx` | 图书列表和管理页面的服务端分页 |
| 前端 `pages/AdminDbExplainPage.jsx` | 展示执行计划和计时结果 |
| 前端 `pages/OrderPage.jsx`、`pages/AdminOrderPage.jsx` | 显示昵称快照、图书快照和数量摘要 |
| `scripts/verify-denormalization.py` | 验证改名、调价后的订单内容 |
| `scripts/run-explain.py` | 执行 SQL 并检查执行计划中的关键结果 |

表中后端 Java 路径的前缀为 `bookstore-backend/src/main/java/org/sjtu/se/bookstore/`，库存服务 Java 路径的前缀为 `inventory-service/src/main/java/org/sjtu/se/inventory/`，前端路径的前缀为 `bookstore-frontend/src/`。

## 3. 数据库表设计

### 3.1 两个数据库的分工

完整 DDL 位于 [database/schema.sql](database/schema.sql)。库存库包含 `books` 和 `undo_log`；订单库包含 `users`、`orders`、`order_items`、`carts`、`cart_items`、`order_tickets` 和 `undo_log`。

所有表使用 InnoDB，字符集为 `utf8mb4`。业务表使用 `utf8mb4_unicode_ci` 排序规则。订单服务通过库存服务的内部接口读取图书、扣减或恢复库存。

同库内通过外键维护用户、订单、明细和购物车之间的关系。订单库中的 `book_id` 记录库存库图书的 ID，由服务接口检查对应图书。

### 3.2 用户表 users

下面的 DDL 省略了列注释，字段和约束与 `schema.sql` 一致：

```sql
CREATE TABLE users (
  id         BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  username   VARCHAR(64)     NOT NULL,
  nickname   VARCHAR(64)     NOT NULL,
  password   VARCHAR(255)    NOT NULL,
  role       VARCHAR(16)     NOT NULL DEFAULT 'CUSTOMER',
  enabled    TINYINT(1)      NOT NULL DEFAULT 1,
  email      VARCHAR(255)    NULL,
  phone      VARCHAR(32)     NULL,
  address    VARCHAR(512)    NULL,
  created_at DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP
                                        ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_users_username (username),
  CONSTRAINT ck_users_role CHECK (role IN ('CUSTOMER', 'ADMIN'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
```

`username` 用于登录，通过唯一索引防止重名；`nickname` 用于展示，用户可以在个人信息页修改。创建订单时，将当时的 `nickname` 复制到 `orders.user_nickname`。

注册接口支持填写昵称。昵称留空时，后端将用户名作为默认昵称。昵称保存前会去掉首尾空白，并检查内容非空、长度不超过64个 Unicode 码点。

### 3.3 图书表 books

```sql
CREATE TABLE books (
  id          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  title       VARCHAR(255)    NOT NULL,
  author      VARCHAR(255)    NOT NULL,
  isbn        VARCHAR(17)     NULL,
  price       DECIMAL(10,2)   NOT NULL,
  cover       VARCHAR(512)    NULL,
  category    VARCHAR(64)     NOT NULL DEFAULT '未分类',
  publisher   VARCHAR(128)    NULL,
  stock       INT             NOT NULL DEFAULT 0,
  description TEXT            NULL,
  created_at  DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at  DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP
                                         ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_books_isbn (isbn),
  KEY idx_books_category_price (category, price),
  CONSTRAINT ck_books_price CHECK (price >= 0),
  CONSTRAINT ck_books_stock CHECK (stock >= 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
```

`id` 是自增主键，`isbn` 是可空的唯一业务标识。保存图书时，库存服务会将空白 ISBN 转成 `NULL`，因此可以保存多本尚未填写 ISBN 的图书。

售价使用 `DECIMAL(10,2)`，Java 中使用 `BigDecimal` 计算金额。库存使用 `INT`，由 `CHECK (stock >= 0)` 限制为非负数。下单扣库存还使用带库存条件的更新：

```sql
UPDATE books
SET stock = stock - ?
WHERE id = ? AND stock >= ?;
```

SQL 更新行数为0时，订单创建流程返回库存不足。库存条件与扣减在同一条语句中执行，并发下单时由数据库判断是否还有足够库存。

`category` 和 `price` 是本次复合索引的两个字段。简介保存在 `TEXT` 列中，索引只包含分类、价格及 InnoDB 隐含保存的主键。

### 3.4 订单主表 orders

```sql
CREATE TABLE orders (
  id             BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  order_no       VARCHAR(32)     NOT NULL,
  user_id        BIGINT UNSIGNED NOT NULL,
  user_nickname  VARCHAR(64)     NOT NULL,
  status         VARCHAR(16)     NOT NULL DEFAULT 'pending',
  total_amount   DECIMAL(12,2)   NOT NULL,
  item_count     INT             NOT NULL,
  total_quantity INT             NOT NULL,
  book_snapshot  JSON            NOT NULL,
  created_at     DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_orders_order_no (order_no),
  KEY idx_orders_user_created_at (user_id, created_at),
  KEY idx_orders_created_at (created_at),
  CONSTRAINT fk_orders_user FOREIGN KEY (user_id) REFERENCES users (id),
  CONSTRAINT ck_orders_status
    CHECK (status IN ('pending', 'paid', 'shipped', 'cancelled')),
  CONSTRAINT ck_orders_amount CHECK (total_amount >= 0),
  CONSTRAINT ck_orders_counts
    CHECK (item_count > 0 AND total_quantity >= item_count)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
```

`id` 用于数据库内部关联，`order_no` 是展示给用户的订单号，并单独建立唯一索引。订单总额使用 `DECIMAL(12,2)`，为多本图书累加后的金额留出位数。

本次新增的冗余信息集中在 `user_nickname`、`item_count`、`total_quantity` 和 `book_snapshot` 四列。订单卡片需要的下单人、图书名称、封面、成交单价、册数和总额，都可以从订单主表取得。

`idx_orders_user_created_at (user_id, created_at)` 用于按用户查订单、按时间排序；`idx_orders_created_at` 用于按创建时间查订单。按书名筛选订单时，查询还会使用 `order_items` 中保存的书名。

### 3.5 订单详情表 order_items

```sql
CREATE TABLE order_items (
  id         BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  order_id   BIGINT UNSIGNED NOT NULL,
  book_id    BIGINT UNSIGNED NOT NULL,
  title      VARCHAR(255)    NOT NULL,
  author     VARCHAR(255)    NULL,
  isbn       VARCHAR(17)     NULL,
  cover      VARCHAR(512)    NULL,
  unit_price DECIMAL(10,2)   NOT NULL,
  quantity   INT             NOT NULL,
  subtotal   DECIMAL(12,2)   NOT NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_order_items_order_book (order_id, book_id),
  KEY idx_order_items_book_id (book_id),
  CONSTRAINT fk_order_items_order
    FOREIGN KEY (order_id) REFERENCES orders (id) ON DELETE CASCADE,
  CONSTRAINT ck_order_items_quantity CHECK (quantity > 0),
  CONSTRAINT ck_order_items_price CHECK (unit_price >= 0 AND subtotal >= 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
```

一条详情记录对应订单中的一种图书。`quantity` 表示购买册数，`subtotal` 由成交单价乘以册数得到。唯一索引 `(order_id, book_id)` 保证同一订单中一本书对应一条明细，也支持按订单查询明细。

详情中保存书名、作者、ISBN、封面和成交单价。图书信息发生变化后，订单仍然能够显示购买时的内容。`order_id` 外键设置了级联删除，删除订单时会一起删除明细。

### 3.6 配套表和类型选择

| 表 | 作用 | 主要约束 |
| --- | --- | --- |
| `carts` | 保存用户的购物车 | `user_id` 唯一，一个用户对应一个购物车 |
| `cart_items` | 保存购物车中的图书和数量 | `(cart_id, book_id)` 唯一，数量大于0 |
| `order_tickets` | 保存 Kafka 排队请求及处理结果 | UUID `CHAR(36)` 主键，关联用户和成功创建的订单 |
| 两个库中的 `undo_log` | 保存 Seata AT 分支事务的回滚信息 | `(xid, branch_id)` 唯一 |

各类字段的类型选择如下：

| 数据 | 类型 | 选择原因 |
| --- | --- | --- |
| 用户、图书、订单等业务记录的 ID | `BIGINT UNSIGNED` 自增主键 | 主键长度固定，便于关联和按新增顺序写入 |
| 单价 | `DECIMAL(10,2)` | 按十进制定点数保存到分 |
| 小计、订单总额 | `DECIMAL(12,2)` | 为累加后的金额预留更多整数位 |
| 库存、购买数量、种数 | `INT` | 直接进行整数加减和数量检查 |
| 用户名、昵称、分类等 | 按用途设置长度的 `VARCHAR` | 限制字段长度；分类长度也影响索引大小 |
| 图书简介 | `TEXT` | 保存较长的说明文字 |
| 订单图书快照 | `JSON` | 一笔订单可以保存多种图书，MySQL 会检查 JSON 格式 |
| 创建和更新时间 | `DATETIME` | 保存业务时间；排队票据使用 `DATETIME(3)` 保留毫秒 |

表结构由 SQL 文件管理。后端配置 `spring.jpa.hibernate.ddl-auto=none` 和 `spring.sql.init.mode=never`，应用启动时使用已经初始化好的表。

## 4. 订单中保存哪些冗余信息

### 4.1 冗余字段及来源

本次反范式化的做法是在创建订单时，复制并计算订单展示需要的信息，随订单一起保存：

| 字段 | 来源 | 保存内容 | 读取用途 |
| --- | --- | --- | --- |
| `orders.user_nickname` | `users.nickname` | 创建订单时的用户昵称 | 普通用户和管理员的订单列表 |
| `orders.book_snapshot` | 当前图书信息及本次购买明细 | 每种图书的名称、作者、ISBN、封面、单价、册数、小计 | 订单卡片和后台展开明细 |
| `orders.item_count` | 本次订单明细条数 | 购买了多少种图书 | “共 N 种” |
| `orders.total_quantity` | 本次明细的数量之和 | 一共购买多少册 | “共 M 册” |
| `order_items.title / author / isbn / cover / unit_price` | 图书信息 | 每条订单明细对应的图书资料和成交单价 | 订单搜索、统计和明细处理 |

`book_snapshot` 是 JSON 数组，数组中的一项由 `OrderBookSnapshot` 定义：

```java
public record OrderBookSnapshot(
        Long bookId, String title, String author, String isbn, String cover,
        BigDecimal unitPrice, Integer quantity, BigDecimal subtotal) {
}
```

例如购买两册单价66.60元的图书，快照内容如下：

```json
[
  {
    "bookId": 131081,
    "title": "反范式快照验证书（原书名）",
    "author": "作业8反范式验证（临时数据）",
    "isbn": "9790999999999",
    "cover": null,
    "unitPrice": 66.6,
    "quantity": 2,
    "subtotal": 133.2
  }
]
```

### 4.2 为什么把这些信息放进订单主表

订单列表需要同时显示下单人、图书和金额。将这些信息保存在订单主表后，后端取得订单记录，就可以直接生成卡片内容，减少查询关联表和逐单加载明细的工作。`item_count` 和 `total_quantity` 也随订单保存，列表展示时可以直接读取。

订单服务与库存服务分别管理自己的数据。图书快照保存到订单库后，读取历史订单就可以在订单服务内完成，减少为展示图书资料而调用库存服务的次数。

快照还保留了成交时的信息。管理员修改书名或价格后，已创建订单的商品名称、成交价和总额保持原值；用户修改昵称后，历史订单继续显示创建时的昵称。后续订单会读取更新后的资料。

### 4.3 存储和维护方式

每笔订单会增加一份图书 JSON 和昵称，JSON 大小随图书种数、书名及其他字段长度增长。创建订单时，也会多出快照序列化和冗余字段写入的工作。相应地，订单展示可以直接读取这些已经保存好的内容。

`OrderServiceImpl` 从同一批 `OrderItem` 对象生成 JSON、计算总额和数量，并写入订单详情表。订单主表和详情表在同一个本地事务中保存，保证一笔订单的各部分一起提交。

系统保留 `order_items`：取消订单时根据它恢复库存，统计服务使用它计算销量，按书名筛选订单也使用其中的书名。个人资料页读取 `users.nickname`，订单页读取 `orders.user_nickname`，分别对应当前资料和历史订单。

## 5. 订单快照的写入和读取

### 5.1 从排队请求到订单创建

下单仍然使用作业5以来的异步处理流程：

1. 浏览器调用 `POST /api/orders`，后端保存排队票据并发送 Kafka 消息。
2. 接口返回202，浏览器订阅排队结果的 SSE。
3. Kafka 消费者处理消息，调用 `DistributedOrderTransaction.execute`。
4. 该方法开启 Seata 全局事务，并在 `TransactionTemplate` 中锁定排队票据。
5. 根据购买方式调用 `createDirect` 或 `createFromCart`，读取用户和图书信息，创建订单快照。
6. 订单创建成功后，票据记为 `SUCCEEDED` 并关联订单 ID。事务完成后，处理结果通过 SSE 推给浏览器。

昵称和图书资料在消费者实际创建订单时读取，快照也在这一步生成。

### 5.2 先生成订单明细

`OrderServiceImpl.createOrder` 根据图书 ID 和购买数量生成尚未入库的 `OrderItem`。核心过程是：

```java
List<OrderItem> orderItems = lines.stream()
        .map(line -> toUnsavedOrderItem(
                line, bookRepository.findById(line.bookId()).orElse(null)))
        .toList();

BigDecimal total = orderItems.stream()
        .map(OrderItem::getSubtotal)
        .reduce(BigDecimal.ZERO, BigDecimal::add);
```

`toUnsavedOrderItem` 检查图书和数量，将当前书名、作者、ISBN、封面及价格复制到明细，再计算小计。随后逐项调用库存服务执行条件扣减：

```java
for (OrderItem item : orderItems) {
    if (bookRepository.decreaseStock(item.getBookId(), item.getQuantity()) == 0) {
        throw new IllegalArgumentException("书籍库存不足");
    }
}
```

### 5.3 把昵称、数量和 JSON 写入主表

扣库存成功后，创建订单主表对象。本次增加的代码如下：

```java
order.setUserNickname(user.getNickname());
order.setItemCount(orderItems.size());
order.setTotalQuantity(
        orderItems.stream().mapToInt(OrderItem::getQuantity).sum());
order.setBookSnapshot(writeSnapshot(orderItems));
```

`writeSnapshot` 将 `OrderItem` 映射为 `OrderBookSnapshot`，再用 Jackson 序列化成 JSON 字符串。JPA 的 `Order.bookSnapshot` 字段通过 `columnDefinition = "json"` 映射到数据库的 JSON 列。

保存顺序为：

```java
Order savedOrder = orderRepository.saveAndFlush(order);
for (OrderItem item : orderItems) {
    item.setOrderId(savedOrder.getId());
    orderItemRepository.save(item);
}
orderItemRepository.flush();
```

先保存主表并取得自增 ID，再写入带有该 ID 的详情。JSON 在保存主表前已经生成，其中包含图书 ID 和购买信息。

### 5.4 用快照生成订单响应

`toOrderResponse` 读取 `order.getBookSnapshot()`，将 JSON 解析为 `List<OrderBookSnapshot>`，然后生成前端使用的 `OrderItemResponse` 列表。订单响应还增加了 `userId`、`userNickname`、`itemCount` 和 `totalQuantity`。

这段转换只使用已经读取的 `Order` 对象，生成展示明细时不再逐单调用 `findByOrderIdOrderById`。快照生成的响应项没有数据库明细行 ID，前端展开行使用 `bookId` 作为 `rowKey`。

订单查询由 `OrderRepository.searchOrders` 完成。按用户和时间查询时，从订单主表取出记录；传入书名条件时，通过 `EXISTS` 子查询筛选 `order_items.title`：

```java
and (:bookTitle is null or exists (
      select 1 from OrderItem i
      where i.orderId = o.id
        and lower(i.title) like lower(concat('%', :bookTitle, '%'))))
```

用户订单接口还会调用 `userService.getUserById` 检查用户。列表中每笔订单的昵称和图书展示内容来自订单快照。

### 5.5 异常时怎样回滚

订单创建处于 `DistributedOrderTransaction.execute` 的 Seata 全局事务内，订单主表、快照、明细以及排队票据的成功状态处于同一个订单库本地事务内。库存服务携带同一个 XID 执行库存分支。

演示异常发生在订单与明细 `flush` 之后：方法暂停一段时间，便于验证脚本读取数据库状态，随后抛出 `SimulatedOrderFailureException`。订单库本地事务回滚，Seata 根据库存库的 `undo_log` 恢复已提交分支的库存。消费者再记录失败结果并推送 SSE。

因此，失败请求的 JSON 快照随订单主表一起撤销。验证记录还检查了异常后遗留的订单，结果为 `PASS no orphan orders after failure injection`。

## 6. 修改昵称、书名和价格后的验证

### 6.1 验证步骤

`scripts/verify-denormalization.py` 创建一本临时图书，通过实际接口下单、修改资料，再查询订单。完整输出见 denormalization-verification.txt（请在本机重新运行验证脚本生成）。

| 步骤 | 操作 | 记录中的结果 |
| --- | --- | --- |
| 1 | demo 用户购买临时图书2册，单价66.60元 | 创建订单7，总额133.20元 |
| 2 | 查询订单主表 | 昵称“书虫小明”，`item_count=1`，`total_quantity=2`，JSON 中保存原书名和66.6元单价 |
| 3 | 管理员修改图书名称，价格改为99.90元 | 图书表保存新书名、新价格 |
| 4 | 用户修改昵称为“改名后的书虫” | 用户表保存新昵称 |
| 5 | 调用用户订单查询接口 | 订单7仍显示“书虫小明”、原书名和66.60元成交单价 |
| 6 | 同一用户再次购买1册 | 创建订单8，使用新昵称、新书名和99.90元单价 |

两笔订单的数据库结果为：

| 订单 ID | 昵称快照 | 总额 | 图书快照中的书名 |
| --- | --- | --- | --- |
| 7 | 书虫小明 | 133.20 | 反范式快照验证书（原书名） |
| 8 | 改名后的书虫 | 99.90 | 反范式快照验证书（改名后） |

这些结果说明，已有订单保留创建时的资料，新订单采用更新后的资料。脚本结束时恢复原昵称，删除本次验证创建的临时图书、订单和票据。

### 6.2 订单展示查询的执行计划

验证脚本还分析了从主表读取展示字段的 SQL：

```sql
EXPLAIN
SELECT id, order_no, user_nickname, item_count, total_quantity, book_snapshot
FROM bookstore_assignment8_order.orders
WHERE user_id = 1
ORDER BY created_at DESC;
```

结果如下：

| table | type | key | key_len | rows | Extra |
| --- | --- | --- | --- | --- | --- |
| orders | ref | idx_orders_user_created_at | 8 | 2 | Backward index scan |

查询通过 `user_id` 等值定位订单，再沿索引按创建时间反向读取。执行计划中的 `Backward index scan` 对应这一读取方向。

记录中用于比较的三表查询连接了 `orders`、`users` 和 `order_items`，出现 `Using temporary; Using filesort`。上面的快照查询只有一张表，展示所需字段已经保存在订单记录中。

## 7. 10万条图书数据的生成

### 7.1 初始化顺序

`scripts/init-db.py` 依次执行：

1. `schema.sql`：创建两个数据库及全部表。
2. `seed-demo.sql`：插入演示账号和6本图书。
3. `seed-books-100k.sql`：插入100,000本模拟图书。

已有实验记录中的图书总数为100,006，分类总数为10。初始化脚本先检查两个库是否已有表，有表时会停止执行；显式传入 `--reset` 时，脚本会删除并重建作业8的两个数据库。

### 7.2 用数字表生成序号

模拟数据通过一条 `INSERT ... SELECT` 生成。SQL 准备5份0～9的数字表，做笛卡尔积，得到100,000组组合，再计算序号：

```sql
d1.d
+ d2.d * 10
+ d3.d * 100
+ d4.d * 1000
+ d5.d * 10000
+ 1 AS n
```

每个组合对应一个1～100,000的整数。插入语句按 `n` 排序，图书名称、作者、ISBN、分类、价格和库存都根据 `n` 计算。完整 SQL 见 [seed-books-100k.sql](database/seed-books-100k.sql)。

### 7.3 数据分布

| 字段 | 生成方法 |
| --- | --- |
| 分类 | `ELT(1 + n % 10, ...)`，10个分类轮流分配，每类模拟数据10,000条 |
| 书名 | 分类名、8种标题词和序号组合 |
| 作者 | `模拟作者` 加 `n % 5000` 的补零编号 |
| ISBN | `979` 加10位补零序号 |
| 价格 | `5.00 + ((n * 7919) % 19500) / 100`，范围5.00～199.99元 |
| 库存 | `10 + (n * 37) % 491`，范围10～500册 |
| 出版社 | 从6个名称中轮流选择 |
| 封面 | `NULL`，前端显示默认封面 |

10个分类为计算机科学、文学小说、科幻小说、历史社科、经济管理、少儿读物、艺术设计、外语学习、哲学宗教和医学健康。

生成规则固定，便于按同样的数据重复执行查询。插入结束后执行：

```sql
ANALYZE TABLE books;

SELECT COUNT(*) AS total_books,
       SUM(isbn LIKE '979%') AS mock_books,
       COUNT(DISTINCT category) AS categories
FROM books;
```

`ANALYZE TABLE` 更新优化器使用的统计信息。数据量检查分别确认总图书数、模拟图书数和分类数。后文的分类与价格查询实际返回2569条记录。

## 8. 复合索引的设计

### 8.1 索引定义和字段顺序

图书表在建表时创建以下索引：

```sql
KEY idx_books_category_price (category, price)
```

`SHOW INDEX` 中对应的两行记录为：

| Key_name | Seq_in_index | Column_name | Index_type |
| --- | --- | --- | --- |
| idx_books_category_price | 1 | category | BTREE |
| idx_books_category_price | 2 | price | BTREE |

这个索引用于“查询某个分类中，价格在指定区间内的图书”。查询条件先固定分类，再限定价格范围，因此将 `category` 放在第一列，`price` 放在第二列。

索引按分类、价格依次排序。同一分类的条目集中在一起，其中的价格按顺序排列。对于 `category = '计算机科学' AND price BETWEEN 50 AND 100`，数据库可以定位到该分类内50～100元的索引区间，并沿这个区间读取。

### 8.2 索引与页面排序

选择分类后，图书分页查询使用：

```sql
ORDER BY price, id
LIMIT ? OFFSET ?
```

价格相同时按图书 ID 排序，分页结果有固定的顺序。InnoDB 的二级索引还会保存主键，因此这里的索引包含用于排序的 `price` 和 `id`。分类固定后，能够按索引顺序读取所需结果。[MySQL 索引扩展说明](https://dev.mysql.com/doc/refman/8.0/en/index-extensions.html)

实验中，带 `ORDER BY price, id LIMIT 20` 的查询仍使用 `idx_books_category_price`，`Extra` 为 `Using index condition`，排序由索引顺序完成。

### 8.3 分类列表也使用前导列

分类下拉框的 SQL 为：

```sql
SELECT DISTINCT category
FROM books
ORDER BY category;
```

`category` 是复合索引的第一列，分类列表可以利用这部分索引取得去重后的分类。图书列表和执行计划页面都通过这个接口读取可选分类。

## 9. 业务查询的执行计划

### 9.1 分析的 SQL

本次主要分析以下查询：

```sql
EXPLAIN
SELECT id, title, author, price, stock
FROM books
WHERE category = '计算机科学'
  AND price BETWEEN 50 AND 100;
```

这条 SQL 对应题目给出的分类与价格区间查询。`BETWEEN` 包含50和100两个端点。

`docs/evidence/explain-output.txt` 中保存的执行计划如下：

| 字段 | 实际结果 |
| --- | --- |
| id | 1 |
| select_type | SIMPLE |
| table | books |
| partitions | NULL |
| type | range |
| possible_keys | idx_books_category_price |
| key | idx_books_category_price |
| key_len | 263 |
| ref | NULL |
| rows | 2569 |
| filtered | 100.00 |
| Extra | Using index condition |

### 9.2 type 和 key

`type=range` 表示使用索引范围扫描。数据库按分类和价格条件确定一个索引区间，再读取区间中的条目。

`possible_keys` 列出优化器考虑的候选索引，`key` 给出实际选中的索引。两列在本查询中都为 `idx_books_category_price`，说明优化器选择了本次建立的复合索引。

`id=1` 表示该 `SELECT` 的编号；`select_type=SIMPLE` 表示查询是一个简单 `SELECT`；`table=books` 表示这行计划描述图书表的访问方式。图书表没有分区，`partitions` 显示 `NULL`。

### 9.3 key_len 为什么是263

`key_len` 是执行计划使用的索引键长度，可以结合字段定义判断复合索引使用了哪些列。

本表的两个索引列均为 `NOT NULL`，计算如下：

| 索引列 | 计算 | 字节数 |
| --- | --- | --- |
| `category VARCHAR(64)` | `utf8mb4` 每字符最多4字节，`64 × 4` 加2字节长度信息 | 258 |
| `price DECIMAL(10,2)` | 8位整数部分占4字节，2位小数部分占1字节 | 5 |
| 合计 | `258 + 5` | 263 |

计划中的 `key_len=263` 与两列合计一致。结合 `EXPLAIN ANALYZE` 给出的 `category = '计算机科学' AND 50.00 <= price <= 100.00` 区间，可以确认分类和价格都参与了范围定位。

`ref=NULL` 对应该查询的范围访问，具体范围可从 SQL 条件和 `EXPLAIN ANALYZE` 输出中查看。

### 9.4 rows 和 filtered

`rows=2569` 是优化器估计需要检查的行数。后面的实际执行记录也返回2569行，约占图书总数100,006的2.57%。

`filtered=100.00` 表示优化器估计，经过表条件过滤后会保留100%的行。本查询的分类与价格条件已经体现在索引范围中。

执行计划中的 `rows` 和 `filtered` 用于估算查询工作量；实际扫描和返回数量由 `EXPLAIN ANALYZE` 的 `actual` 部分记录。

### 9.5 Extra 中的 Using index condition

`Using index condition` 表示使用索引条件下推，简称 ICP。InnoDB 读取索引条目后，先检查能够在索引列上判断的条件，再读取符合条件的完整记录。[MySQL 索引条件下推说明](https://dev.mysql.com/doc/refman/8.0/en/index-condition-pushdown-optimization.html)

本查询需要返回 `title`、`author` 和 `stock`，这些字段保存在图书记录中。因此读取过程是：

```text
定位 category='计算机科学'、price 在50～100之间的索引区间
  → 读取索引条目并检查索引条件
  → 根据主键 id 读取图书记录
  → 返回 id、title、author、price、stock
```

根据主键从二级索引取得完整记录的过程称为回表。本查询的计划包含索引范围扫描和后续回表，实际索引扫描返回2569条结果。

## 10. 覆盖索引、分页排序和补充查询

`database/explain-category-price.sql` 还包含四条查询，用于观察返回字段、排序和查询条件对执行计划的影响。

### 10.1 只读取索引中的字段

```sql
EXPLAIN
SELECT id, category, price
FROM books
WHERE category = '计算机科学'
  AND price BETWEEN 50 AND 100;
```

结果为：

| type | key | key_len | rows | filtered | Extra |
| --- | --- | --- | --- | --- | --- |
| range | idx_books_category_price | 263 | 2569 | 100.00 | Using where; Using index |

`category` 和 `price` 是索引列，`id` 是二级索引保存的主键。索引已经包含这条查询要返回的全部字段，因此形成覆盖索引，`Extra` 中显示 `Using index`。查询读取索引就能取得所需字段，省去了回表读取图书记录的步骤。

`Using where` 表示查询还会按条件过滤读取到的结果。两项同时出现，说明这条查询使用索引取得字段，并执行条件检查。`Extra` 各项的定义可参见 [MySQL EXPLAIN 输出说明](https://dev.mysql.com/doc/refman/8.0/en/explain-output.html)。

### 10.2 按价格分页

```sql
EXPLAIN
SELECT id, title, author, price, stock
FROM books
WHERE category = '计算机科学'
  AND price BETWEEN 50 AND 100
ORDER BY price, id
LIMIT 20;
```

实际结果为 `type=range`、`key=idx_books_category_price`、`key_len=263`、`Extra=Using index condition`。执行计划没有 `Using filesort`，这条查询按索引顺序取得前20条结果。

真实分页接口还会单独执行同条件的 `COUNT(*)`，用于返回总条数。`LIMIT 20` 限制本页返回的记录数，`EXPLAIN` 中的 `rows=2569` 则是访问行数估计。

### 10.3 忽略复合索引

```sql
EXPLAIN
SELECT id, title, author, price, stock
FROM books IGNORE INDEX (idx_books_category_price)
WHERE category = '计算机科学'
  AND price BETWEEN 50 AND 100;
```

结果为：

| type | possible_keys | key | key_len | rows | filtered | Extra |
| --- | --- | --- | --- | --- | --- | --- |
| ALL | NULL | NULL | NULL | 98756 | 1.11 | Using where |

`type=ALL` 表示全表扫描，`key=NULL` 表示没有选择索引。MySQL 扫描图书记录，再执行分类和价格过滤。

`rows=98756` 是优化器对表记录数的估算，实际表中有100,006条记录。`filtered=1.11` 是估计保留比例；`EXPLAIN ANALYZE` 中实际扫描100,006行、返回2569行，实际保留比例约为2.57%。

### 10.4 只按价格筛选

```sql
EXPLAIN
SELECT id, title, author, price, stock
FROM books
WHERE price BETWEEN 50 AND 100;
```

这次执行计划为 `type=ALL`、`key=NULL`、`rows=98756`、`filtered=11.11`、`Extra=Using where`。

`(category, price)` 索引先按分类排列，各分类内部再按价格排列。只给价格区间时，符合条件的记录分散在多个分类中。已有执行计划为这条查询选择了全表扫描，页面截图中的实际返回数量为25,647。

### 10.5 五条查询的结果

| 查询 | type | key | Extra | 读取方式 |
| --- | --- | --- | --- | --- |
| 分类、价格区间，返回图书资料 | range | idx_books_category_price | Using index condition | 范围扫描后回表 |
| 分类、价格区间，只返回 `id/category/price` | range | idx_books_category_price | Using where; Using index | 覆盖索引 |
| 分类、价格区间，按 `price,id` 取前20条 | range | idx_books_category_price | Using index condition | 利用索引筛选和排序 |
| 显式忽略复合索引 | ALL | NULL | Using where | 全表扫描后过滤 |
| 只按价格区间查询 | ALL | NULL | Using where | 本次计划选择全表扫描 |

前三条查询均实际使用了 `idx_books_category_price`。业务查询和覆盖索引查询分别出现了题目要求的 `Using index condition`、`Using index`。

## 11. 实际执行时间

### 11.1 EXPLAIN ANALYZE 的输出

`EXPLAIN ANALYZE` 会执行查询，并在计划中记录实际时间、行数和循环次数。[MySQL EXPLAIN 语句说明](https://dev.mysql.com/doc/refman/8.0/en/explain.html)

文本记录中，使用复合索引的主要输出为：

```text
Index range scan on books using idx_books_category_price
over (category = '计算机科学' AND 50.00 <= price <= 100.00),
with index condition: ...
(cost=1156 rows=2569)
(actual time=0.244..14.6 rows=2569 loops=1)
```

`actual time=0.244..14.6` 的单位为毫秒，两个数分别表示该算子返回第一行和全部行所花的时间；`rows=2569` 表示算子实际返回的行数；`loops=1` 表示执行一次。`cost` 是优化器估算的成本值。

忽略复合索引时，主要输出为：

```text
Filter: category 和 price 条件
  (cost=10220 rows=1097)
  (actual time=0.0354..65.1 rows=2569 loops=1)
  → Table scan on books
      (actual time=0.0223..51.4 rows=100006 loops=1)
```

先扫描100,006行，再过滤得到2569行。顶层 `Filter` 算子的65.1毫秒包含下层表扫描和本层过滤的时间。

### 11.2 文本记录和截图中的结果

`explain-output.txt` 与截图02记录了两次执行，结果分别列出如下：

| 材料 | 使用复合索引 | 忽略复合索引 | 本次耗时比 |
| --- | --- | --- | --- |
| `docs/evidence/explain-output.txt` | 14.6 ms | 65.1 ms | 约4.46倍 |
| `02-mysql-cli-explain-analyze.png` | 12.2 ms | 112 ms | 约9.18倍 |

两次查询的输出数量均为2569条。使用索引后，范围扫描读取2569个匹配条目，再回表取得图书资料；全表扫描需要检查100,006条图书记录。按这组数量计算，范围扫描的条目数约为全表记录数的2.57%。

### 11.3 管理页面的 JDBC 计时

管理员“索引与执行计划”页面还显示 `elapsedMs`。库存服务先执行一次查询，再执行5次并取最短时间。这个时间包含 JDBC 执行查询、接收结果和构造结果列表的过程。

截图04中，同一分类和价格条件的 JDBC 计时为：

| 查询 | 实际返回行数 | JDBC 耗时 |
| --- | --- | --- |
| 业务查询 | 2569 | 15.82 ms |
| 覆盖索引查询 | 2569 | 9.53 ms |
| 忽略复合索引 | 2569 | 36.95 ms |

页面分别展示 JDBC 计时和 MySQL 的 `EXPLAIN ANALYZE` 原文，查看时可以直接对应各自的测量过程。

## 12. 前后端的配套修改

### 12.1 图书列表接口改为服务端分页

图书表扩充到10万条后，列表接口按页查询并返回结果。接口为：

```text
GET /api/v1/books
    ?category=计算机科学
    &minPrice=50
    &maxPrice=100
    &keyword=
    &page=1
    &size=20
```

响应字段为：

| 字段 | 内容 |
| --- | --- |
| `content` | 本页图书对象的数组 |
| `total` | 符合当前筛选条件的总记录数，本例为2569 |
| `page` | 当前页码，本例为1 |
| `size` | 每页条数，本例为20 |

`BookController` 接收参数，`BookServiceImpl` 检查页码、每页条数及价格范围，再通过 `BookRepository.findPage` 调用库存服务。页码从1开始，默认每页20条，允许范围为1～100条。价格需要非负，最低价需要小于或等于最高价。

库存服务先执行同条件的 `COUNT(*)`，再执行带 `LIMIT/OFFSET` 的列表查询。选择分类时按 `price, id` 排序，未选择分类时按 `id` 排序。第3页、每页20条对应 `OFFSET 40`。

可选条件按需加入 SQL，所有参数通过占位符绑定。书名包含查询使用 `LIKE`，输入中的 `%`、`_` 和反斜杠会先转义，使它们按输入字符参与匹配。

### 12.2 分类和筛选条件的传递

分类列表接口为 `GET /api/v1/book-categories`。这个路径单独放在 `/books/` 前缀之外，与已有图书详情限流路径分开。

`BookRepository.findPage` 通过 URI 模板传递中文分类、关键词和其他参数，正确编码中文、`&` 和 `+`。库存服务接收这些参数后，生成与前端条件对应的 SQL。

前端 `BookListPage` 将分类、最低价、最高价、关键词和页码保存到 URL 查询参数中。用户进入详情再返回，页面能够恢复原来的条件和页码。应用新的筛选条件时，页码回到第1页。

列表每页展示20本书，分页控件使用接口返回的 `total` 计算页数。输入的最低价大于最高价时，“筛选”按钮禁用；后端也会检查该条件。

### 12.3 购物车按 ID 批量读取图书

`CartServiceImpl.buildCartResponse` 先取得购物车条目中的图书 ID，然后调用 `BookRepository.findByIds`。库存服务通过 `/internal/books/batch` 执行：

```sql
SELECT id, title, author, isbn, price, cover,
       category, publisher, stock, description
FROM books
WHERE id IN (...);
```

`IN` 中的占位符按 ID 数量生成，每个 ID 都作为参数传入。后端将返回图书整理成以 ID 为键的 Map，再生成购物车响应。因此读取一个购物车时，只查询该购物车涉及的图书。

### 12.4 管理员执行计划页面

前端新增 `/admin/db-explain` 页面，菜单名称为“索引与执行计划”。页面默认查询“计算机科学”分类、50～100元区间，也可以修改分类和价格后重新执行。

对应接口是：

```text
GET /api/v1/admin/db/books-explain
    ?category=计算机科学&minPrice=50&maxPrice=100
```

JWT 过滤器检查管理员角色。订单服务转发请求，库存服务执行4组固定 SQL：

| 名称 | 查询内容 |
| --- | --- |
| `business` | 分类与价格区间，返回图书资料 |
| `covering` | 相同条件，只返回 `id/category/price` |
| `ignoreIndex` | 相同条件，使用 `IGNORE INDEX` |
| `noLeadingColumn` | 只按价格区间查询 |

SQL 文本保存在 `InventoryService.explain` 中，分类和价格通过参数绑定。每组结果包含 `sql`、`params`、`plan`、`analyze`、`rowsReturned` 和 `elapsedMs`。页面据此显示 SQL、执行计划表、实际执行信息及计时结果，并突出 `type`、`key` 和 `Extra`。

### 12.5 昵称和订单页面

`PUT /api/v1/users/{id}/profile` 接收 `{"nickname":"新昵称"}`，调用 `UserServiceImpl.updateNickname` 修改用户表。JWT 过滤器检查请求中的用户 ID，用户只能修改自己的资料。保存成功后，前端更新当前用户信息。

“我的订单”使用 `userNickname`、`itemCount` 和 `totalQuantity` 显示“下单人：书虫小明 · 共1种2册”。后台订单管理增加“下单用户（昵称快照）”列，并显示图书种数、总册数；展开订单后，图书名称、封面、单价和数量来自 `book_snapshot`。

## 13. 配置和脚本

### 13.1 运行配置

| 项目 | 配置 |
| --- | --- |
| Java、Spring Boot | Java 21、Spring Boot 3.2.4 |
| 前端 | React 18、Ant Design 5、Vite 5 |
| 订单服务 | `127.0.0.1:8098`，数据库 `bookstore_assignment8_order` |
| 库存服务 | `127.0.0.1:8099`，数据库 `bookstore_assignment8_inventory` |
| 前端开发服务器 | `127.0.0.1:5178` |
| Kafka | `apache/kafka:3.9.1`，宿主机端口9098 |
| Redis | `redis:7.4-alpine`，宿主机端口6388 |
| Seata | 2.2.0，TC 端口8093，事务组 `assignment8_tx_group` |

`docker-compose.yml` 定义 Kafka、Redis 和可选的 Seata 容器。默认 `start-infrastructure.ps1` 启动 Kafka 与 Redis，Seata 可通过本地脚本启动；传入 `-WithDockerSeata` 时，基础服务脚本同时启动 Seata 容器。

`scripts/common.ps1` 读取环境变量中的数据库密码。密码还可以保存在工程外一层的 `passwd` 文件。JWT 密钥和内部 RPC token 保存在 `%LOCALAPPDATA%/BookstoreAssignment8/`，两个 Java 服务启动时读取同一份内部 token。

### 13.2 数据、启动和验证脚本

| 脚本 | 用途 |
| --- | --- |
| `init-db.py` | 按顺序执行 DDL、演示数据和10万条模拟数据 SQL |
| `start-infrastructure.ps1` | 启动 Kafka、Redis，可选启动 Seata 容器 |
| `prepare-seata.py`、`start-seata.ps1` | 准备并启动本地 Seata Server |
| `start-inventory.ps1`、`start-backend.ps1` | 启动库存服务和订单服务 |
| `start-frontend.ps1` | 安装前端依赖并启动 Vite |
| `run-explain.py` | 用 MySQL 客户端执行分析脚本，保存文本并检查关键计划结果 |
| `verify-denormalization.py` | 下单、改昵称、改书名和价格，再检查历史订单 |
| `capture-explain-cli.py` | 执行 MySQL 命令并保存控制台截图 |
| `capture-evidence.py` | 用 Playwright 和 Edge 保存系统页面截图 |
| `test-backend.ps1` | 执行两个 Java 模块的测试，`-WithRedis` 开启 Redis 集成测试 |
| `verify-distributed.py` | 检查跨库下单、回滚、并发扣减和取消回补 |
| `verify-cache.py` | 检查图书详情缓存和限流功能 |

`run-explain.py` 使用 MySQL 客户端的 `-t -v` 参数，输出执行语句和表格结果，写入 `docs/evidence/explain-output.txt`。脚本检查范围扫描、`key_len=263`、`Using index condition`、`Using where; Using index` 和 `ALL` 结果，并检查分页计划中的排序信息。

## 14. 测试与验证记录

### 14.1 Java 测试

`docs/evidence/test-results.txt` 保存了 `scripts/test-backend.ps1 -WithRedis` 的结果，共29个测试，失败、错误和跳过数量均为0：

| 模块 | 测试类 | 数量 |
| --- | --- | --- |
| 订单服务 | `BookDetailCacheIntegrationTest` | 6 |
| 订单服务 | `BookDetailRateLimitFilterTest` | 5 |
| 订单服务 | `JwtServiceTest` | 4 |
| 订单服务 | `OrderServiceImplTest` | 4 |
| 订单服务 | `UserServiceImplTest` | 4 |
| 库存服务 | `InternalRpcFilterTest` | 3 |
| 库存服务 | `InventoryServiceTest` | 3 |
| 合计 |  | 29 |

与本次修改直接相关的检查包括：

- 订单主表保存正确的昵称、种数、总册数和 JSON，成交金额按明细计算。
- 订单响应从快照生成，转换过程中不再逐单查询详情表。
- 已保存的快照能够解析出原书名和成交价。
- 库存不足时，订单创建在写入订单前结束。
- 注册时默认昵称为用户名；修改昵称时去掉首尾空白，拒绝空昵称和超过64个码点的昵称。
- 分类、价格、页码和每页条数正确转换为分页 SQL 参数；第3页、每页20条的偏移量为40。
- 无效分页和价格区间会被拒绝；关键词中的 `%` 和 `_` 被转义。

### 14.2 数据库与接口验证

| 记录 | 验证内容 | 结果 |
| --- | --- | --- |
| explain-output.txt（请在本机重新运行验证脚本生成） | 数据量、索引定义、5条查询计划和实际执行时间 | 图书100,006条；业务查询使用目标索引，返回2569行 |
| denormalization-verification.txt（请在本机重新运行验证脚本生成） | 实际下单后修改用户和图书，再查询订单 | 历史订单保留原资料，新订单采用新资料 |
| distributed-verification.txt（请在本机重新运行验证脚本生成） | 正常下单、注入异常、库存不足、购物车结算、取消和并发请求 | 全部检查通过 |
| cache-verification.json（请在本机重新运行验证脚本生成） | 缓存命中、空值缓存、写后失效、限流和删除后查询 | 6项检查全部通过 |
| test-results.txt（请在本机重新运行验证脚本生成） | 两个 Java 模块测试 | 29个通过 |

分布式事务记录中，正常下单购买2册，库存由10减至8。异常请求购买3册时，脚本在暂停窗口观察到库存由8减至5；异常完成后恢复为8，订单明细数量保持原值。

并发验证提交4个请求，最终2个成功、2个失败，库存为0。取消订单检查确认库存只回补一次；异常注入检查确认没有遗留孤立订单。这些结果覆盖了增加 JSON 快照后原有订单流程的主要操作。

缓存记录中，同一本书连续读取3次，只增加1次实际加载，随后2次命中缓存；不存在的 ID 使用空值缓存；修改图书后删除缓存，下次读取取得更新内容。20个并发详情请求还验证了 Sentinel 限流，列表接口保持可访问。

## 15. 截图说明

### 15.1 MySQL 命令行执行计划

截图01包含图书总数、复合索引字段顺序，以及业务查询、覆盖索引查询、忽略索引查询的执行计划。可以直接看到：

- `total_books=100006`；
- 索引第一列为 `category`，第二列为 `price`；
- 业务查询 `type=range`、`key_len=263`、`Extra=Using index condition`；
- 覆盖索引查询 `Extra=Using where; Using index`；
- 忽略索引查询 `type=ALL`、`key=NULL`。

（MySQL 命令行中的数据量、索引定义和执行计划；运行证据不随公开仓库提供）

### 15.2 MySQL 实际执行时间

截图02包含两条 `EXPLAIN ANALYZE`。使用索引的查询返回2569行，完成时间为12.2毫秒；忽略索引的查询扫描100,006行，过滤后返回2569行，完成时间为112毫秒。

（MySQL EXPLAIN ANALYZE 输出；运行证据不随公开仓库提供）

### 15.3 图书筛选页面

截图03选择“计算机科学”分类，价格区间为50～100元。页面显示“共找到2569本相关书籍”，并按价格升序分页展示。

（分类和价格区间筛选后的图书列表；运行证据不随公开仓库提供）

### 15.4 管理员执行计划页面

截图04显示4组 SQL 的执行计划、`EXPLAIN ANALYZE` 和 JDBC 耗时。管理员可以在页面上修改分类、价格区间并重新执行。

（管理员索引与执行计划页面；运行证据不随公开仓库提供）

### 15.5 用户和管理员订单页面

截图05显示昵称快照以及图书种数、册数。截图06显示管理员订单列表中的昵称快照列和展开后的图书明细。

（我的订单中的昵称和图书快照；运行证据不随公开仓库提供）

（后台订单管理中的昵称快照和图书明细；运行证据不随公开仓库提供）

`capture-evidence.py` 会通过下单接口创建一笔《三体》2册的示例订单，等待成功后截图，最后取消该订单以恢复库存。

## 16. 复现步骤

以下命令在 `homework/assignment8/assignment8/` 目录执行。需要 JDK 21、Maven 3.9、Node.js/npm、Python 3.12及以上、MySQL 8.0.18及以上和 Docker Desktop。`mysql`、`mvn`、`python`、`npm` 需要能够从终端调用。

### 16.1 初始化数据库

在 PowerShell 中配置 Java 路径和数据库密码：

```powershell
$env:JAVA_HOME = 'C:\你的路径\jdk-21'
$env:DB_PASSWORD = '你的MySQL密码'
$env:Path = 'C:\Program Files\MySQL\MySQL Server 8.0\bin;' + $env:Path

python scripts/init-db.py
```

脚本执行后，图书表包含6条演示记录和100,000条模拟记录。

### 16.2 启动基础服务

```powershell
./scripts/start-infrastructure.ps1
python scripts/prepare-seata.py
./scripts/start-seata.ps1
```

等待 Kafka 和 Redis 的健康检查通过，Seata 日志出现 `service listen port: 8093` 后，再启动两个业务服务。本地 Seata 启动脚本会占用当前终端。

### 16.3 启动应用

分别打开终端启动库存服务、订单服务和前端。两个 Java 终端都需要设置 `JAVA_HOME`；数据库密码可通过 `DB_PASSWORD` 或脚本支持的 `passwd` 文件提供。

库存服务：

```powershell
./scripts/start-inventory.ps1
```

订单服务：

```powershell
./scripts/start-backend.ps1
```

前端：

```powershell
./scripts/start-frontend.ps1
```

打开 `http://127.0.0.1:5178`，普通账号为 `demo / 123456`，管理员账号为 `admin / admin123`。

### 16.4 生成执行计划并验证快照

在新的终端执行：

```powershell
python scripts/run-explain.py
python scripts/verify-denormalization.py
./scripts/test-backend.ps1 -WithRedis
```

第一个脚本保存数据库执行计划，第二个脚本验证改名调价后的订单，第三个命令运行两个 Java 模块的测试。

页面检查可以按以下顺序进行：

1. 用 demo 登录，在书籍列表中选择“计算机科学”和50～100元价格区间，检查总数和分页。
2. 购买图书后打开“我的订单”，检查下单昵称、书名、单价和册数。
3. 在个人信息页修改昵称，再查询历史订单。
4. 用管理员登录，打开“索引与执行计划”，查看 `type`、`key`、`key_len` 和 `Extra`。
5. 打开后台订单管理，查看昵称快照列和展开明细。

### 16.5 保存截图和运行其他验证

保存页面截图前，安装截图脚本依赖：

```powershell
python -m pip install -r scripts/requirements-evidence.txt
python -m pip install Pillow
```

页面截图脚本使用本机 Edge。生成的图片保存在 `docs/screenshots/`。

继续验证分布式事务时，在启动订单服务的终端设置 `$env:DEMO_FAILURE_ENABLED = 'true'`，重新启动订单服务，再执行：

```powershell
python scripts/verify-distributed.py
python scripts/verify-cache.py
```

分布式事务脚本会创建临时图书和订单，验证正常提交、异常回滚、并发扣减及取消回补。缓存脚本检查详情缓存、修改后失效及限流，运行输出保存在 `docs/evidence/`。
