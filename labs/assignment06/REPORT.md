> 公开整理版：移除了个人标识、私人会话和本机运行证据。文中实测数字属于原开发记录；当前复现请以 README 和仓库验证说明为准。

# 作业6实现报告：订单与库存的 Seata 分布式事务

工程目录为 `assignment6/assignment6/`。本报告结合源码和 2026-10-27 保存的实验记录，说明数据库拆分、库存 RPC、Seata AT 事务、异常回滚及验证过程。文中代码路径均相对于工程目录；原始记录保存在 `docs/evidence/`，截图保存在 `docs/screenshots/`。

目录

1. 题目要求和对应实现
2. 在作业5上做了哪些改动
3. 一次下单的完整过程
4. 订单库和库存库
5. 库存 RPC 与 XID 传递
6. Seata AT 的配置和作用
7. 全局事务与本地事务的执行顺序
8. 订单入库异常与自动回滚
9. 购物车结算和取消订单
10. Kafka 排队和 SSE 推送
11. 前端验证页面
12. 自动测试
13. 实验记录与截图
14. 配置和脚本
15. 复现步骤和提交材料

## 1. 题目要求和对应实现

作业6将订单中心和库存中心拆到两个数据库中。下单时，订单服务先远程扣减库存，再写入订单；订单写入发生异常时，需要自动恢复已经扣减的库存。

题目要求分为四项：

- A. 建立库存库和订单库，允许在同一个 MySQL 实例中创建两个 Database。
- B. 集成 Apache Seata AT 模式或 Saga 框架。
- C. 提供统一下单接口，通过 RPC 先扣库存、后建订单。
- D. 在订单入库时抛出 `RuntimeException`，验证库存能否自动回滚。

本次选择 Seata 2.2.0 AT 模式。订单服务和库存服务分别运行在两个 Java 进程中，各自连接一个 MySQL 数据库，服务之间通过 HTTP 调用。

| 评分项 | 对应实现 | 验证材料 |
| --- | --- | --- |
| A. 多数据源或微服务 RPC，1 分 | 两个服务、两个数据库；订单服务通过 `BookRepository` 调用库存接口 | `database/order.sql`、`database/inventory.sql`、`inventory-service/` |
| B. 分布式事务组件，1 分 | 两个数据源启用 Seata AT 代理；订单处理使用 `@GlobalTransactional` | 两服务的 `application.properties`、`config/seata-server.yml`、`DistributedOrderTransaction.java` |
| C. 正常流程，1 分 | 购买 2 本后库存由 10 变为 8，新增一条订单条目 | `docs/evidence/distributed-results.json` 第 1 项 |
| D. 异常流程，1 分 | 购买 3 本后库存先由 8 变为 5，订单入库抛出异常，库存恢复为 8 | 同一文件第 2 项、两服务及 Seata 日志 |
| E. 日志或状态截图，1 分 | 保存异常日志、数据库查询结果和浏览器截图 | `docs/evidence/`、`docs/screenshots/` |

订单服务 Java 包的路径前缀为 `bookstore-backend/src/main/java/org/sjtu/se/bookstore/`，库存服务为 `inventory-service/src/main/java/org/sjtu/se/inventory/`。后文用包内路径说明代码位置。

## 2. 在作业5上做了哪些改动

### 2.1 保留的功能

作业5已经实现 JWT 登录、Kafka 排队、订单状态查询和 SSE 推送。这些功能继续使用：浏览器提交订单后取得排队 ID，消费者处理订单，再把结果推送给浏览器。

本次主要修改消费者内部的下单过程。原来扣库存和写订单都使用同一个数据库连接，现在库存通过独立服务访问，两个数据库的事务由 Seata 协调。

### 2.2 主要文件

| 文件或目录 | 改动内容 |
| --- | --- |
| `inventory-service/` | 新增库存服务，提供图书查询、管理和库存增减接口 |
| `transaction/DistributedOrderTransaction.java` | 新增全局事务入口，包含订单库本地事务的完整执行过程 |
| `transaction/SimulatedOrderFailureException.java` | 新增订单入库异常，用于验证回滚 |
| `repository/BookRepository.java` | 改为 HTTP 客户端，统一访问库存服务 |
| `entity/Book.java` | 改为接收库存 RPC 数据的普通 Java 对象 |
| `entity/CartItem.java` | 保留 `bookId`，删除指向图书实体的 JPA 关联 |
| `service/impl/OrderServiceImpl.java` | 远程扣库存后保存订单，加入故障注入和取消订单的全局事务 |
| `service/impl/OrderQueueServiceImpl.java` | 在消费者中调用全局事务入口，再记录失败或推送结果 |
| `dto/CheckoutRequest.java`、`dto/OrderEvent.java` | 增加 `simulateOrderFailure` 字段，将故障参数传到消费者 |
| `service/impl/CartServiceImpl.java` | 通过 RPC 读取图书信息，组装购物车响应 |
| `bookstore-frontend/src/pages/TransactionDemoPage.jsx` | 新增“分布式事务验证”页面 |
| `database/order.sql`、`database/inventory.sql` | 分别初始化订单库和库存库，并创建 `undo_log` |
| `config/seata-server.yml` | 新增 Seata 服务端配置 |
| `scripts/` | 增加库存服务启动、Seata 准备、分布式验证及材料整理脚本 |

订单服务继续使用 JPA 操作订单数据；库存服务使用 `JdbcTemplate` 操作 `books` 表。两边都引入 `org.apache.seata:seata-spring-boot-starter:2.2.0`。

### 2.3 运行端口和数据库

| 组件 | 地址或名称 |
| --- | --- |
| 前端 | `http://127.0.0.1:5176` |
| 订单服务 | `http://127.0.0.1:8086` |
| 库存服务 | `http://127.0.0.1:8087` |
| Kafka | `localhost:9096` |
| Seata 事务协调端口 | `127.0.0.1:8091` |
| Seata 控制台端口 | `7091` |
| 订单库 | `bookstore_assignment6_order` |
| 库存库 | `bookstore_assignment6_inventory` |

JWT 密钥和内部 RPC 令牌由启动脚本保存在 `%LOCALAPPDATA%/BookstoreAssignment6/`。这些配置与作业5分开，便于分别启动和验证。

## 3. 一次下单的完整过程

各组件的关系如下：

```mermaid
flowchart LR
    UI[浏览器 :5176] -->|POST /api/orders| Order[订单服务 :8086]
    Order -->|订单事件| Kafka[Kafka :9096]
    Kafka -->|消费者处理| Tx[全局事务入口]
    Tx -->|HTTP + TX_XID| Inventory[库存服务 :8087]
    Inventory --> StockDB[(库存库)]
    Tx --> OrderDB[(订单库)]
    Tx --- TC[Seata TC :8091]
    Inventory --- TC
    Tx -->|处理结果| Order
    Order -->|SSE| UI
```

以立即购买 2 本书为例，执行顺序如下：

1. 浏览器向 `POST /api/orders` 提交 `bookId` 和 `quantity`，并携带 JWT。
2. 订单服务校验请求，在订单库中保存 `QUEUED` 排队单，再向 Kafka 的 `order-events` 发送消息。
3. Kafka 确认消息写入后，接口返回 `202 Accepted` 和 `queueId`。浏览器随后订阅该排队单的 SSE。
4. 消费者收到消息，将排队单改为 `PROCESSING`，推送处理中的状态，并执行继承自作业5的 3 秒模拟等待。
5. 消费者调用 `DistributedOrderTransaction.execute`，开启全局事务和订单库本地事务。
6. 订单服务读取图书信息，计算订单金额，再通过 HTTP 请求库存服务扣减库存，请求头携带当前 XID。
7. 库存服务执行条件更新，将库存修改和 `undo_log` 一起提交本地事务，然后返回更新行数。
8. 订单服务保存订单头和订单条目，将排队单改为 `SUCCEEDED`，提交订单库本地事务。
9. Seata 完成全局提交后，消费者推送 `succeeded`，浏览器显示订单号。

发生模拟异常时，第 8 步在订单 SQL 执行后抛出异常。订单库本地事务随即回滚，Seata 再通知库存服务恢复已提交的库存修改，最后消费者记录 `FAILED` 并推送 `failed`。

202 响应在排队阶段返回；`SUCCEEDED` 和 `FAILED` 表示后续订单处理的结果。

## 4. 订单库和库存库

### 4.1 两个库分别保存什么

两个数据库使用同一个 MySQL 实例，表均采用 InnoDB。

| 数据库 | 表 | 用途 |
| --- | --- | --- |
| 订单库 | `users` | 用户与角色 |
| 订单库 | `carts`、`cart_items` | 购物车及条目 |
| 订单库 | `orders`、`order_items` | 订单头及购买明细 |
| 订单库 | `order_tickets` | Kafka 排队任务和处理结果 |
| 订单库 | `undo_log` | 订单分支的 AT 回滚记录 |
| 库存库 | `books` | 图书信息和库存数量 |
| 库存库 | `undo_log` | 库存分支的 AT 回滚记录 |

订单服务的数据源连接订单库，库存服务的数据源连接库存库。图书列表、详情、管理和库存增减都经过库存 RPC。

### 4.2 拆分图书关联

图书表迁到库存库后，订单库中的 `cart_items.book_id` 和 `order_items.book_id` 保存图书 ID。原来指向 `books` 的数据库外键和 JPA 图书关联随之移除。

订单服务的 `Book` 类保留书名、价格、库存等字段，用于接收 HTTP 返回的数据。购物车响应由 `CartServiceImpl` 读取本地条目，再将库存服务返回的图书按 ID 整理成 Map，补上书名、价格和当前库存。

订单条目保存购买时的书名、作者、封面、单价、数量和小计。订单查询直接读取这些字段，因此之后修改图书价格时，历史订单仍显示购买时的价格。

### 4.3 `undo_log` 表

两个建库脚本都创建了同样结构的 `undo_log`：

```sql
CREATE TABLE undo_log (
  branch_id BIGINT NOT NULL,
  xid VARCHAR(128) NOT NULL,
  context VARCHAR(128) NOT NULL,
  rollback_info LONGBLOB NOT NULL,
  log_status INT NOT NULL,
  log_created DATETIME(6) NOT NULL,
  log_modified DATETIME(6) NOT NULL,
  UNIQUE KEY ux_undo_log (xid, branch_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
```

`xid` 标识全局事务，`branch_id` 标识其中的一个分支。`rollback_info` 保存 Seata 恢复数据所需的记录，包括 SQL 执行前后的数据。库存分支本地提交时，库存修改和相应回滚记录一起落库；全局回滚时，库存服务据此恢复数据。

### 4.4 初始化

`scripts/init-db.py` 先检查两个库是否已有表，再依次执行 `order.sql` 和 `inventory.sql`。任一库已有表时，脚本会停止并提示，方便在已有实验数据的环境中使用。

初始用户包含 `demo / 123456` 和 `admin / admin123`；库存库保留原书店的六本图书。验证脚本会另建临时书目进行测试。

## 5. 库存 RPC 与 XID 传递

### 5.1 订单服务的 HTTP 客户端

`repository/BookRepository.java` 封装库存 RPC。业务服务仍调用 `findById`、`decreaseStock` 等方法，这些方法通过 Spring `RestClient` 请求库存服务。

客户端的基础地址为 `http://127.0.0.1:8087/internal/books`，连接超时为 3 秒，读取超时为 10 秒。每次请求带上共享的 `X-Internal-Token`。

| 库存接口 | 作用 | 返回值 |
| --- | --- | --- |
| `GET /internal/books` | 查询图书列表 | 图书数组 |
| `GET /internal/books/{id}` | 查询图书详情 | 图书对象 |
| `POST /internal/books` | 创建或修改图书 | 保存后的图书 |
| `DELETE /internal/books/{id}` | 删除图书 | 空响应 |
| `POST /internal/books/{id}/stock` | 增减库存 | 更新行数 |

扣减库存的请求体为：

```json
{"quantity": 2, "decrease": true}
```

取消订单时，使用相同接口并将 `decrease` 设为 `false`。

### 5.2 把全局事务 ID 传给库存服务

全局事务开启后，Seata 将 XID 放在当前线程的 `RootContext` 中。HTTP 调用时需要把这个值传到库存服务，才能让库存分支加入同一事务。

`BookRepository` 的请求拦截器负责添加请求头：

```java
String xid = RootContext.getXID();
if (xid != null) {
    request.getHeaders().set(RootContext.KEY_XID, xid);
}
return execution.execute(request, body);
```

`RootContext.KEY_XID` 对应请求头 `TX_XID`。库存服务的 `InternalRpcFilter` 先验证内部令牌，再读取并绑定 XID：

```java
String xid = request.getHeader(RootContext.KEY_XID);
try {
    if (xid != null && !xid.isBlank()) {
        RootContext.bind(xid);
    }
    chain.doFilter(request, response);
} finally {
    RootContext.unbind();
}
```

绑定后，库存服务的数据源代理可以用该 XID 注册 AT 分支。请求结束时在 `finally` 中解绑，成功和异常路径都会清理线程上的事务信息。这一调用方式与 [Seata 2.2 的事务上下文 API](https://seata.apache.org/zh-cn/docs/v2.2/user/api/)一致。

### 5.3 库存更新

库存服务的 `InventoryService.changeStock` 使用 `@Transactional`，并检查当前 XID 和购买数量。扣减 SQL 为：

```sql
UPDATE books
SET stock = stock - ?
WHERE id = ? AND stock >= ?;
```

库存足够时更新一行，库存不足时更新零行。库存检查和扣减由同一条 SQL 完成，因此并发请求竞争同一本书时，数据库会按实际库存决定能否扣减。

订单服务读到的库存用于提前校验，最终扣减结果由这条 UPDATE 的返回值确定。返回零行时，订单服务抛出“书籍库存不足”，停止创建订单。

`InventoryController.stock` 在 `changeStock` 返回后记录 `INVENTORY_BRANCH_COMMITTED`。此时库存服务的本地事务已经提交，日志包含 XID、图书 ID、更新前后库存和更新行数，便于与回滚日志对应。

### 5.4 内部接口鉴权

库存服务默认监听 `127.0.0.1`。`InternalRpcFilter` 要求请求携带正确的 `X-Internal-Token`，校验失败返回 403。

库存增减还要求存在全局事务上下文。`BookRepository.changeStock` 和 `InventoryService.changeStock` 分别在调用端与服务端检查 XID。两个服务通过启动脚本读取同一个内部令牌。

## 6. Seata AT 的配置和作用

### 6.1 事务中的三个角色

| 角色 | 本工程中的位置 | 工作 |
| --- | --- | --- |
| TM，事务管理器 | 订单服务中的全局事务入口 | 发起全局事务，申请提交或回滚 |
| RM，资源管理器 | 两个服务的数据源代理 | 管理数据库分支，记录并执行数据回滚 |
| TC，事务协调器 | 独立运行的 Seata Server | 记录全局事务和分支状态，协调提交与回滚 |

一次下单使用一个 XID。库存扣减和订单写入作为分支参与其中，TC 通过 XID 将它们归到同一个全局事务。

### 6.2 两个客户端的共同配置

订单服务和库存服务都配置：

```properties
seata.tx-service-group=assignment6_tx_group
seata.enable-auto-data-source-proxy=true
seata.data-source-proxy-mode=AT
seata.registry.type=file
seata.config.type=file
seata.service.vgroup-mapping.assignment6_tx_group=default
seata.service.grouplist.default=${SEATA_SERVER:127.0.0.1:8091}
```

`assignment6_tx_group` 是事务组名，通过 `vgroup-mapping` 映射到 `default` 集群，再由 `grouplist.default` 指定 TC 地址。两个服务的应用 ID 分别为 `assignment6-order` 和 `assignment6-inventory`。

自动数据源代理启用后，Seata 可以拦截业务 SQL、生成回滚记录、注册分支并申请全局锁。订单库的 JPA 和库存库的 JDBC 都通过各自的代理数据源访问数据库。

### 6.3 库存已经本地提交后怎样回滚

AT 分为两个阶段。第一阶段执行业务 SQL，将业务修改和 `undo_log` 一起提交到本地数据库。第二阶段由 TC 决定全局结果：成功时异步清理回滚记录，失败时根据回滚记录恢复数据。这个过程对应 [Seata 2.2 的 AT 模式说明](https://seata.apache.org/zh-cn/docs/v2.2/user/mode/at/)。

例如库存从 8 扣到 5，回滚记录会保存更新前的 8 和更新后的 5。订单写入失败后，TC 通知库存 RM 回滚，RM 根据记录校验并恢复库存。这部分机制见 [AT 模式开发者指南](https://seata.apache.org/zh-cn/docs/v2.2/dev/mode/at-mode/)。

全局提交后的 `undo_log` 由异步任务删除。因此实验中正常订单已经成功时，紧接着查询仍读到一条回滚记录；后续记录显示它已被清理。

### 6.4 Seata 服务端

`config/seata-server.yml` 使用 `file` 注册、配置和事务存储，事务端口为 8091，控制台端口为 7091。服务端负责保存协调状态；两个业务数据库中的 `undo_log` 分别由各自的 RM 使用。

本地准备脚本下载 Apache Seata 2.2.0 官方发行包，放到 `assignment6/.work/seata-server/`。`start-seata.ps1` 用 Java 运行其中的 `seata-server.jar`，并加载工程内的配置文件。

`docker-compose.yml` 也提供 Seata 容器配置，可通过 `start-infrastructure.ps1 -WithDockerSeata` 启动。已有实验记录采用本地发行包运行 Seata，Kafka 采用 Docker 容器。

## 7. 全局事务与本地事务的执行顺序

### 7.1 单独设置全局事务入口

全局事务入口位于独立的 Spring Bean：`transaction/DistributedOrderTransaction.java`。

```java
@GlobalTransactional(
    name = "bookstore-place-order",
    rollbackFor = Exception.class,
    timeoutMills = 60000
)
public OrderTicketResponse execute(OrderEvent event) {
    return transactions.execute(tx -> {
        var ticket = tickets.findByIdForUpdate(event.queueId()).orElseThrow();
        if (ticket.getStatus().isTerminal()) return null;
        var order = event.fromCart()
                ? orders.createFromCart(event.userId(), event.toCheckoutRequest())
                : orders.createDirect(event.userId(), event.toCheckoutRequest());
        ticket.setStatus(OrderTicketStatus.SUCCEEDED);
        ticket.setMessage("下单成功，库存与订单已提交");
        ticket.setOrderId(order.getId());
        ticket.setUpdatedAt(LocalDateTime.now().truncatedTo(ChronoUnit.MILLIS));
        return OrderTicketResponse.from(ticket, order.getOrderNo());
    });
}
```

消费者通过注入的 `distributedOrder` 调用该方法，经过 Seata 的 Spring 代理。代理开启全局事务后，方法内部再通过 `TransactionTemplate` 开启订单库本地事务。

执行层次如下：

```text
Seata 代理：开启全局事务
  DistributedOrderTransaction.execute
    TransactionTemplate：开启订单库本地事务
      锁定排队单
      调用库存 RPC，库存分支本地提交
      写入订单头和订单条目
      更新排队单成功状态
    提交订单库本地事务
Seata 代理：提交全局事务
OrderQueueServiceImpl：推送 succeeded
```

`TransactionTemplate.execute` 返回时，订单库本地事务已经完成提交。全局事务因此覆盖本地事务的提交阶段；本地提交过程中出现异常，也会沿调用栈传到 Seata 代理。

### 7.2 排队单和订单一起提交

`execute` 进入本地事务后，调用 `findByIdForUpdate` 锁定排队单。这个查询使用 `PESSIMISTIC_WRITE` 行锁。

若排队单已经为最终状态，方法直接返回。否则根据消息内容调用 `createDirect` 或 `createFromCart`，创建订单后更新以下字段：

- `status = SUCCEEDED`；
- 成功说明；
- `orderId`；
- `updatedAt`。

订单、订单条目和排队单成功状态在同一个订单库事务中提交。Kafka 再次投递相同消息时，处理逻辑会读取排队单状态并跳过已完成任务。

### 7.3 下单时先执行哪些 SQL

`OrderServiceImpl.createOrder` 先读取图书，生成待保存的订单条目并计算总金额。随后按以下顺序写数据：

1. 遍历订单条目，调用库存 RPC 扣减每本书的库存。
2. 所有库存调用成功后，调用 `orderRepository.saveAndFlush(order)` 写入订单头。
3. 为各条目设置 `orderId`，逐条保存，并调用 `orderItemRepository.flush()`。
4. 检查是否注入异常。
5. 正常返回，交由外层事务继续更新排队单并提交。

`flush` 会把待执行的 SQL 发给数据库，事务提交仍由外层 `TransactionTemplate` 完成。故障注入安排在两次 flush 之后，因此异常出现时，订单头和订单条目的 INSERT 都已执行。

订单金额使用 `BigDecimal` 计算：单价乘购买数量得到条目小计，各条目小计相加得到总金额。新订单状态为 `pending`，表示待付款。

## 8. 订单入库异常与自动回滚

### 8.1 如何触发异常

普通立即购买请求为：

```json
{"bookId": 4, "quantity": 2}
```

验证订单入库异常时，增加一个字段：

```json
{"bookId": 4, "quantity": 3, "simulateOrderFailure": true}
```

`CheckoutRequest` 接收这个字段，`OrderEvent` 将它写入 Kafka 消息，消费者再通过 `toCheckoutRequest()` 恢复到下单参数中。

故障演示开关为 `DEMO_FAILURE_ENABLED`，默认 `false`。开启后可提交上述异常请求；未开启时，接口返回 400，提示开启演示开关。

### 8.2 异常发生的位置

`createOrder` 在订单头与条目 flush 后执行：

```java
if (simulateFailure) {
    log.error("INJECT_ORDER_FAILURE xid={} orderId={} items={} "
            + "(order rows flushed; remote inventory already committed)",
            RootContext.getXID(), savedOrder.getId(), orderItems.size());
    pauseBeforeFailure();
    throw new SimulatedOrderFailureException();
}
```

`SimulatedOrderFailureException` 继承 `RuntimeException`，异常消息为“模拟订单入库异常，已触发 Seata 全局回滚”。

`pauseBeforeFailure()` 默认等待 2 秒，由 `DEMO_FAILURE_PAUSE_MS` 配置。这段等待留出数据库查询时间：验证脚本可以在库存已提交、订单事务尚未结束时，从独立连接读取库存和 `undo_log`。

消费者原有的 3 秒处理等待发生在全局事务开启前；这里的 2 秒等待发生在库存扣减、订单 SQL 执行后。两处等待分别用于展示排队处理和采集回滚前的数据库状态。

### 8.3 异常怎样传到 Seata

异常沿以下顺序传播：

```text
createOrder 抛出 SimulatedOrderFailureException
  → createDirect / createFromCart 退出
  → 订单库本地事务回滚，撤销订单头和条目
  → Seata 代理接收到异常，申请全局回滚
  → TC 通知库存 RM 回滚
  → 库存 RM 根据 undo_log 恢复库存
  → 异常返回消费者，记录 FAILED 并推送 failed
```

在这次异常中，订单库通过本地事务撤销尚未提交的 INSERT；库存分支已经提交，由 Seata 根据 `undo_log` 恢复。

`OrderQueueServiceImpl.process` 在全局事务调用外捕获业务异常：

```java
try {
    result = distributedOrder.execute(event);
} catch (IllegalArgumentException | SimulatedOrderFailureException rejected) {
    result = transition(event.queueId(), OrderTicketStatus.FAILED,
            rejected.getMessage());
}
publish(result);
```

失败状态由 `transition` 在另一个本地事务中保存。这样，订单写入回滚后，排队单仍能记录这次失败，并供浏览器查询。

### 8.4 一次异常实验的完整记录

`distributed-results.json` 第 2 项对应购买 3 本的异常实验。排队 ID 为 `7beada69-fd2f-4629-9f1e-4da10a08d351`，XID 为 `192.168.227.1:8091:8062281487298101252`。

| 时间（2026-10-27） | 记录 | 结果 |
| --- | --- | --- |
| 08:59:25.650 | 创建排队单 | 请求随后在约 31 ms 内收到 202 |
| 08:59:28.669 | `GLOBAL_BEGIN` | 开启全局事务 |
| 08:59:28.707 | `INVENTORY_BRANCH_COMMITTED` | 图书 14 的库存由 8 扣到 5，更新 1 行 |
| 08:59:28.713 | `INJECT_ORDER_FAILURE` | 订单 ID 为 16，订单头和 1 个条目已 flush，随后等待 2 秒 |
| 08:59:28.766 | 独立 MySQL 连接查询 | 库存为 5，已有订单条目数为 1，库存库存在该 XID 的回滚记录 |
| 08:59:30.721 | 库存 RM 收到分支回滚请求 | 开始恢复库存 |
| 08:59:30.747 | `branch rollback success` | 库存分支回滚成功，相应回滚记录被删除 |
| 08:59:30.751 | `rollback status: Rollbacked` | 全局回滚完成 |
| 08:59:30.758 | 排队单转为 `FAILED` 的日志 | 记录失败并推送 SSE |
| 08:59:31.008 | 再次查询数据库 | 库存恢复为 8，订单条目数仍为 1，库存库回滚记录数为 0 |

表中的订单条目数按图书 14 统计。这本书在前一笔正常订单中已有一条明细，所以异常发生前、中、后的计数均为 1。脚本还查询整个订单库，确认没有只保留订单头、缺少条目的订单。

`INJECT_ORDER_FAILURE` 日志中的订单 ID 16 是 INSERT 后分配的 ID。异常结果中的 `orderId` 和 `orderNo` 均为 `null`，数据库中该订单已经回滚。

## 9. 购物车结算和取消订单

### 9.1 购物车结算

购物车使用同一个下单入口，请求示例如下：

```json
{"cartItemIds": [12, 13], "simulateOrderFailure": true}
```

消费者处理时，`createFromCart` 根据当前用户查找购物车，检查所选条目是否属于该购物车，再将各条目转换成图书 ID 和数量，交给 `createOrder`。

库存扣减、订单写入和成功状态更新的处理方式与立即购买相同。`createOrder` 正常返回后，服务删除已结算的购物车条目；这些删除和订单写入共用外层订单库事务。

发生注入异常时，执行过程在 `createOrder` 内中止，购物车条目会保留，库存通过全局回滚恢复。实验中，购物车购买 2 本的结果为：

| 场景 | 执行前库存 | 扣减后库存 | 最终库存 | 最终订单条目数 | 购物车条目 |
| --- | --- | --- | --- | --- | --- |
| 异常结算 | 10 | 8 | 10 | 0 | 保留 |
| 随后正常结算 | 10 | 8 | 8 | 1 | 已删除 |

Kafka 消息保存所选购物车条目的 ID，数量在消费者读取购物车时取得。因此排队期间修改条目数量，会影响该次结算的数量。

### 9.2 取消订单

取消订单会同时修改订单状态和远程库存，`cancelOrder` 因此也使用 `@GlobalTransactional` 和 `@Transactional`：

1. 根据订单 ID 加行锁，并检查订单所属用户。
2. 确认状态为 `pending`。
3. 遍历订单条目，通过库存 RPC 加回购买数量。
4. 将订单状态改为 `cancelled`，完成事务。

重复取消时，方法读到 `cancelled` 后返回错误。行锁使并发取消请求按顺序检查状态，避免重复加库存。

验证脚本取消前面的正常订单后，库存由 8 恢复为 10。再次取消返回 400，库存保持 10。

### 9.3 管理员修改图书

库存服务的 `save` 和 `delete` 使用 `@GlobalLock` 与本地事务。管理员修改图书时会检查 Seata 全局锁，使这些写操作遵守 AT 的锁规则。

订单服务在删除图书前，还会检查本地购物车和订单条目是否引用该书。存在引用时返回提示，管理员可通过将库存设为 0 下架。

## 10. Kafka 排队和 SSE 推送

### 10.1 提交阶段

统一接口仍为 `POST /api/orders`，用户 ID 从 JWT Principal 获取。请求支持 `bookId + quantity` 或 `cartItemIds`，服务会检查两类参数的选择关系、购买数量和购物车 ID 中的空值。

`submit` 按顺序完成格式检查、保存排队单、发送 Kafka 消息和返回响应。消息 key 继续使用用户 ID，topic 为 `order-events`，共 3 个分区，消费者组为 `bookstore-a6-order-processor`，并发数为 3。

生产者开启 `acks=all` 和幂等发送，并等待 broker 确认后返回 202。发送失败由接口转为 503，并通过带行锁的状态更新保存排队单失败。

全局事务在消费者中开启，包含库存与订单处理。HTTP 提交阶段的排队单保存和 Kafka 发送在此之前完成。

### 10.2 消费和状态变化

排队单状态沿用作业5：

```text
QUEUED → PROCESSING → SUCCEEDED
                   ↘ FAILED
QUEUED → FAILED（消息发送失败）
```

消费者在初次读取和进入订单事务后都会检查最终状态。进入订单事务时还会锁定排队单，保证订单创建和成功状态更新一起完成。

业务异常在 `process` 中转成失败结果。其他运行异常交给 Kafka 的 `DefaultErrorHandler`，间隔 1 秒重试 2 次，仍失败时调用 `markFailed`。消费者关闭自动提交 offset，采用 `AckMode.RECORD`，逐条处理后由监听容器提交位移。

### 10.3 在事务结束后推送结果

正常路径在 `distributedOrder.execute` 返回后调用 `publish`。已有日志中的顺序为：

```text
08:59:25.366  commit status: Committed
08:59:25.368  queueId=... -> SUCCEEDED
```

异常路径先从全局事务调用中返回异常，再保存失败状态、推送结果。本次异常日志对应：

```text
08:59:30.747  库存分支回滚成功
08:59:30.751  rollback status: Rollbacked
08:59:30.758  queueId=... -> FAILED
```

### 10.4 SSE 连接

接口为 `GET /api/orders/{queueId}/stream`。`OrderQueueController` 先验证排队单归属，再通过 `OrderStreamRegistry` 注册连接。建立连接时立即读取并推送当前状态；已经结束的任务会直接推送最终结果并关闭连接。

浏览器沿用作业5的 fetch 流式读取，以请求头携带 JWT。页面右下角面板显示排队 ID、202 响应和 SSE 事件，用户切换页面后仍可查看处理进度。

`docs/evidence/failure-sse.txt` 保存了异常任务结束后再订阅的返回：

```text
id:7beada69-fd2f-4629-9f1e-4da10a08d351:failed
event:failed
data:{"queueId":"7beada69-fd2f-4629-9f1e-4da10a08d351","status":"FAILED","message":"模拟订单入库异常，已触发 Seata 全局回滚","orderId":null,"orderNo":null,"streamUrl":"/api/orders/7beada69-fd2f-4629-9f1e-4da10a08d351/stream","createdAt":"2026-10-27T08:59:25.65","updatedAt":"2026-10-27T08:59:30.756"}
```

## 11. 前端验证页面

### 11.1 页面内容

新增的 `TransactionDemoPage.jsx` 在菜单中显示为“分布式事务验证”。页面提供图书选择、购买数量以及“正常下单”“模拟订单入库异常”两个按钮。

每次操作按以下顺序取得展示数据：

1. 查询所选图书，保存执行前库存。
2. 调用全局 `OrderQueueContext.submit`，提交普通或异常订单。
3. 取得排队 ID，并等待 `settled` 返回最终 SSE 结果。
4. 再次查询图书，读取完成后库存。
5. 将书名、场景、前后库存、结果、订单号和处理说明加入结果表。

这些结果来自本次请求和完成后的查询。`history` 保存在页面组件状态中，用于展示当前会话的操作记录。

### 11.2 等待期间的交互

操作开始后将 `busy` 设为 `true`，禁用图书、数量和操作按钮。最终结果到达后，页面更新表格并解除禁用。

`OrderQueueContext.submit` 在收到 202 后返回 `{ ticket, settled }`。`ticket` 保存排队信息，`settled` 随最终 SSE 事件完成。验证页面等待后者，再查询库存。

原有排队面板同时展示事件时间线；成功时显示订单号，失败时显示后端返回的原因。订单完成计数仍用于触发原订单页刷新。

## 12. 自动测试

### 12.1 单元测试

`scripts/test-backend.ps1` 依次执行两个 Java 模块的 Maven 测试。保存于 `docs/evidence/unit-tests.txt` 的结果如下：

| 模块 | 测试类 | 数量 | 检查内容 |
| --- | --- | --- | --- |
| 订单服务 | `JwtServiceTest` | 4 | 令牌签发、身份解析、签名与有效期校验 |
| 订单服务 | `UserServiceImplTest` | 3 | 用户服务行为 |
| 订单服务 | `OrderServiceImplTest` | 2 | 异常注入的执行顺序、库存不足时停止写订单 |
| 库存服务 | `InternalRpcFilterTest` | 3 | 鉴权失败、XID 绑定和成功或异常后的解绑 |
| 合计 |  | 12 | 失败、错误、跳过数量均为 0 |

`OrderServiceImplTest` 使用 Mockito 的 `InOrder` 检查库存 RPC、订单头保存、条目保存和 flush 的先后关系，并断言随后抛出注入异常。它还检查异常处理过程中没有调用 `increaseStock`。

库存过滤器的三项测试分别验证：未通过内部鉴权的请求返回 403；有效请求在执行期间能读到 XID，结束后已解绑；下游抛出异常时也会解绑。

### 12.2 两个服务的集成验证

`scripts/verify-distributed.py` 通过 HTTP 请求运行中的订单服务，并使用 `mysql` 命令行独立查询两个数据库。订单事件经过 Kafka，由消费者调用库存服务和 Seata。

| 场景 | 断言或查询结果 |
| --- | --- |
| 正常立即购买 | 购买 2 本，库存 10→8，订单条目数 0→1，最终 `SUCCEEDED` |
| 订单入库异常 | 购买 3 本，观察到库存 8→5，再恢复到 8，订单条目数保持 1 |
| 库存不足 | 购买 999 本，最终 `FAILED`，库存和订单条目数保持不变 |
| 延迟订阅 SSE | 已失败的排队单立即返回 `failed` 事件 |
| 认证、归属和参数 | 无 JWT 返回 401，其他用户查询返回 404，数量 0 返回 400 |
| 取消订单 | 远程库存恢复一次，重复取消返回 400 |
| 购物车异常结算 | 库存恢复，所选购物车条目保留 |
| 购物车正常结算 | 创建订单，扣减库存，删除所选条目 |
| 并发下单 | 4 个请求购买库存为 2 的图书，2 单成功、2 单失败，最终库存为 0 |
| 订单完整性 | 订单库中缺少条目的订单数量为 0 |

异常场景在 2 秒观察窗口中轮询库存，读到库存减少后记录中间状态，并检查此时库存库存在 `undo_log`。这样可以将本地扣减成功和后续恢复分别记录下来。

临时图书的作者统一为“作业6验证脚本（临时数据）”。脚本在开始时清理上次遗留的测试书目，结束时清理本次书目及其关联数据，并写出验证结果文件。

### 12.3 前端构建和页面操作

保存的 `frontend-build.txt` 显示 Vite 生产构建成功，处理了 3074 个模块，耗时 6.66 秒。构建同时提示 JavaScript 包超过 500 kB。

`capture-evidence.py` 使用 Playwright 启动 Edge，依次登录、进入验证页、正常下单、异常下单，并在读到 `SUCCEEDED` 和 `FAILED` 后截图。脚本还收集浏览器 `pageerror`，结束前检查列表为空。

## 13. 实验记录与截图

### 13.1 数据库状态

下面的数据取自 distributed-results.json（请在本机重新运行验证脚本生成） 和 database-states.txt（请在本机重新运行验证脚本生成）。正常与异常实验都使用临时图书 14。

| 阶段 | 库存 | 该书订单条目数 | 库存库 `undo_log` 行数 |
| --- | --- | --- | --- |
| 正常下单前 | 10 | 0 | 0 |
| 正常下单后 | 8 | 1 | 1 |
| 异常下单前 | 8 | 1 | 1 |
| 异常下单中，库存分支已提交 | 5 | 1 | 1 |
| 异常下单后，全局回滚完成 | 8 | 1 | 0 |

正常下单成功后的回滚记录 XID 为 `192.168.227.1:8091:8062281487298101249`。异常中间状态中的记录为 `192.168.227.1:8091:8062281487298101252`：前一事务的记录已清理，当前事务的记录已写入，所以两次查询行数都为 1。

正常订单的排队 ID 为 `e014f0ab-f350-4391-88c4-e449c42dde86`，订单 ID 为 15，订单号为 `ORD20261027085925161699`，接口约 94 ms 返回 202。异常订单约 31 ms 返回 202，最终转为 `FAILED`。

（数据库查询的前、中、后状态；运行证据不随公开仓库提供）

数据库截图由 `build-report.py` 读取 `database-states.txt`，将保存的 MySQL 查询输出整理成 HTML 后截图，HTML 文件为 `docs/evidence/database-comparison.html`。

### 13.2 同一事务的日志

定位异常事务时，可在以下三个文件中搜索 XID `192.168.227.1:8091:8062281487298101252`：

| 文件 | 主要记录 |
| --- | --- |
| order-console.txt（请在本机重新运行验证脚本生成） | 全局事务开始、订单入库故障注入、`Rollbacked`、排队单失败 |
| inventory-console.txt（请在本机重新运行验证脚本生成） | 库存本地提交、收到分支回滚请求、回滚成功和删除回滚记录 |
| seata-console.txt（请在本机重新运行验证脚本生成） | 全局事务及库存分支注册、回滚请求和全局回滚成功 |

数据库中间状态的 `undo_log.xid` 与这些日志一致，可以将库存由 8 变为 5、订单异常和库存恢复对应到同一次下单。

### 13.3 浏览器截图

（正常下单的页面结果；运行证据不随公开仓库提供）

正常截图显示页面查询到的前后库存和成功订单号。

（订单入库异常后的页面结果；运行证据不随公开仓库提供）

异常截图显示前后库存相同，订单结果为失败，并展示 SSE 返回的异常说明。

浏览器截图使用页面默认选中的原有图书；数据库验证脚本使用临时图书。两组材料分别记录了页面操作和自动验证过程。

### 13.4 证据文件

| 文件 | 保存内容 |
| --- | --- |
| `distributed-results.json` | 五个主要下单场景的前、中、后状态和最终响应 |
| `distributed-verification.txt` | 验证过程及 `ALL DISTRIBUTED CHECKS PASSED` |
| `database-states.txt` | 独立 MySQL 连接的查询语句、时间、库存、订单条目数和 XID |
| `failure-sse.txt` | 延迟订阅失败排队单时收到的 SSE 原文 |
| `order-console.txt`、`inventory-console.txt`、`seata-console.txt` | 三个进程的事务日志摘录 |
| `unit-tests.txt` | 两个 Java 模块的测试摘要 |
| `frontend-build.txt` | 前端生产构建输出 |

## 14. 配置和脚本

### 14.1 常用环境变量

| 环境变量 | 默认值或用途 |
| --- | --- |
| `DB_URL` | 订单库 JDBC URL，默认连接本机 `bookstore_assignment6_order` |
| `DB_USERNAME`、`DB_PASSWORD` | MySQL 用户和密码，用户默认 `root` |
| `INVENTORY_DB_URL` | 库存库 JDBC URL，默认连接本机 `bookstore_assignment6_inventory` |
| `INVENTORY_DB_USERNAME`、`INVENTORY_DB_PASSWORD` | 库存库账号，默认沿用订单库账号配置 |
| `SERVER_PORT` | 订单服务端口，默认 8086 |
| `INVENTORY_URL`、`INVENTORY_PORT` | 库存服务地址与端口，默认 `http://127.0.0.1:8087`、8087 |
| `FRONTEND_PORT` | 前端端口，默认 5176 |
| `VITE_API_BASE_URL` | 前端请求订单服务的地址，默认 `http://localhost:8086` |
| `KAFKA_BOOTSTRAP_SERVERS` | 默认 `localhost:9096` |
| `SEATA_SERVER` | 默认 `127.0.0.1:8091` |
| `DEMO_FAILURE_ENABLED` | 是否接受故障注入请求，默认 `false` |
| `DEMO_FAILURE_PAUSE_MS` | 异常前观察时间，默认 2000 ms |
| `ORDER_PROCESSING_DELAY_MS` | 消费者模拟处理等待，默认 3000 ms |
| `JWT_SECRET` | JWT 签名密钥，由启动脚本读取或生成 |
| `INTERNAL_TOKEN` | 两个服务共享的内部 RPC 令牌，由启动脚本读取或生成 |
| `DB_HOST`、`DB_PORT` | Python 脚本调用 MySQL 命令行时使用的地址，默认 `127.0.0.1:3306` |

Java 服务使用各自的 JDBC URL。修改 MySQL 地址时，需要同时配置 Java 的 URL 和 Python 脚本使用的 `DB_HOST`、`DB_PORT`。

### 14.2 脚本分工

| 脚本 | 作用 |
| --- | --- |
| `common.ps1` | 读取数据库密码，准备 JWT 密钥和内部令牌，检查 Java 21 |
| `init-db.py` | 检查数据库并初始化表和样例数据 |
| `start-infrastructure.ps1` | 启动 Kafka，可选同时启动 Docker Seata |
| `prepare-seata.py` | 下载并解压本地 Seata 发行包 |
| `start-seata.ps1` | 加载工程配置，启动本地 Seata |
| `start-inventory.ps1` | 通过 Maven 启动库存服务 |
| `start-backend.ps1` | 通过 Maven 启动订单服务 |
| `start-frontend.ps1` | 执行 `npm ci` 并启动 Vite |
| `test-backend.ps1` | 依次运行两个 Java 模块的单元测试 |
| `verify-distributed.py` | 执行分布式下单验证，保存数据库和响应记录 |
| `capture-evidence.py` | 操作浏览器完成正常、异常下单并截图 |
| `collect-evidence.py` | 从运行日志中提取相关事务记录 |
| `build-report.py` | 生成评分说明的 Markdown、Word 和数据库查询截图 |
| `prepare-submission.py` | 按指定目录和文件清单生成提交压缩包 |

`common.ps1` 优先使用环境变量中的数据库密码，也支持读取工程上一级的 `passwd` 文件。密码文件按 UTF-8 读取。

## 15. 复现步骤和提交材料

### 15.1 环境准备

需要 JDK 21、Maven 3.9、MySQL 8 及 `mysql` 命令、Node.js/npm、Python 3.12+ 和 Docker Desktop。重新生成截图和评分文档还需要 Playwright、python-docx 及本机 Edge。

以下命令均在 `homework/assignment6/assignment6/` 目录执行。各个 Java 服务终端都需设置 `JAVA_HOME` 和数据库密码：

```powershell
$env:JAVA_HOME = 'C:\你的路径\jdk-21'
$env:DB_PASSWORD = '你的MySQL密码'
```

首次运行时初始化两个数据库：

```powershell
python scripts/init-db.py
```

### 15.2 启动基础服务

启动 Kafka，准备本地 Seata：

```powershell
./scripts/start-infrastructure.ps1
python scripts/prepare-seata.py
./scripts/start-seata.ps1
```

`start-seata.ps1` 在当前终端持续运行。等待 Kafka 健康状态为 `healthy`，Seata 日志显示 `service listen port: 8091`。

如果选择 Docker Seata，使用下面的命令启动基础服务，并跳过本地 Seata 的准备与启动：

```powershell
./scripts/start-infrastructure.ps1 -WithDockerSeata
```

### 15.3 启动业务服务和前端

打开库存服务终端，设置环境变量后执行：

```powershell
./scripts/start-inventory.ps1
```

打开订单服务终端，设置环境变量和故障演示开关后执行：

```powershell
$env:DEMO_FAILURE_ENABLED = 'true'
./scripts/start-backend.ps1
```

另开前端终端：

```powershell
./scripts/start-frontend.ps1
```

浏览器访问 `http://127.0.0.1:5176`，用 `demo / 123456` 登录，打开“分布式事务验证”。先执行正常下单，再执行模拟订单入库异常，查看前后库存、订单号和右下角 SSE 事件。

### 15.4 运行验证和重新采集材料

在设置了 JDK 和数据库密码的终端执行：

```powershell
./scripts/test-backend.ps1
python scripts/verify-distributed.py
```

验证脚本需要 Kafka、Seata、两个 Java 服务均已启动，并已开启故障演示。脚本完成后会更新 `docs/evidence/` 中的结果。

重新生成截图和评分说明：

```powershell
python -m pip install playwright python-docx
python scripts/build-report.py
```

重新采集日志时，在启动订单服务和库存服务前，分别将 `LOGGING_FILE_NAME` 设为各自日志文件的绝对路径。Seata 日志保存在运行目录的 `logs/` 下。随后指定三个日志文件，提取事务记录：

```powershell
python scripts/collect-evidence.py `
  --order-log 'C:\日志目录\order.log' `
  --inventory-log 'C:\日志目录\inventory.log' `
  --seata-log 'C:\日志目录\seata.log'
```

停止时，对 Java 和前端终端按 Ctrl+C，并执行：

```powershell
docker compose stop
```

### 15.5 整理提交包

题目要求提交自己编写的源码、脚本和文档，并排除第三方 JAR。整理命令为：

```powershell
```

脚本收集两个 Java 服务的源码和 `pom.xml`、前端源码与依赖声明、SQL、配置、脚本、文档和截图，生成上一级目录的 `private-submission-6.zip`。打包清单排除了 `target`、`node_modules`、`dist`、Seata 发行包和个人密码密钥文件。
