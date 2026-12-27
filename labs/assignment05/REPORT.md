> 公开整理版：移除了个人标识、私人会话和本机运行证据。文中实测数字属于原开发记录；当前复现请以 README 和仓库验证说明为准。

# 作业5实现报告：Kafka 订单排队与 SSE 结果推送

写于 2026-10-26。工程目录是 `assignment5/assignment5/`，可直接压缩提交的副本是 `assignment5/private-submission-5/`。文中的耗时、offset、订单号等数字都来自同一天的一次完整运行：运行前清空了数据库和 Kafka 数据卷，原始输出保存在工程的 `docs/evidence/` 下。下文提到的文件路径，除特别说明外都相对于工程目录。

目录

1. 题目要求和对应实现
2. 基线和改动范围
3. 一次下单的完整过程
4. 单节点 Kafka
5. 生产端：POST /api/orders
6. 消费端：@KafkaListener
7. SSE 接口
8. 消费结果怎样送到浏览器
9. 数据库改动
10. 前端改动
11. 配置和脚本
12. 自动测试
13. 演示材料和数字的读法
14. 复现步骤
15. 已知局限
16. 讲解时可能被问到的问题

## 1. 题目要求和对应实现

题目背景是促销抢购：下单后要排队处理，前端不能卡住等结果。具体要求有四条：

- A. 本地启动单节点 Kafka；
- B. `POST /api/orders` 把订单 JSON 投递到 `order-events`，立即返回 202 和排队 ID；
- C. 用 `@KafkaListener` 消费并模拟扣库存的耗时；
- D. 提供 `/api/orders/{id}/stream` 这个 SSE 接口，处理完成后把成功或失败推给客户端。

评分标准五项，每项 1 分：KafkaProducer、KafkaConsumer、SseEmitter 接口、消费结果与 SSE 打通、截图或录屏。

| 要求 | 实现位置 |
| --- | --- |
| 单节点 Kafka | `docker-compose.yml`，`scripts/start-kafka.ps1` |
| 投递订单、返回 202 | `controller/OrderQueueController`、`service/impl/OrderQueueServiceImpl.submit`、`messaging/OrderEventProducer`、`config/KafkaConfig` |
| 异步消费 | `messaging/OrderEventConsumer`、`OrderQueueServiceImpl.process` |
| SSE 接口 | `OrderQueueController.stream`、`sse/OrderStreamRegistry` |
| 打通推送 | `OrderQueueServiceImpl.publish` → `OrderStreamRegistry.publish` |
| 截图和录屏 | `docs/screenshots/`、`docs/video/order-flow.webm`、`docs/evidence/` |

Java 包名前缀都是 `bookstore-backend/src/main/java/org/sjtu/se/bookstore/`，下文省略。逐项评分说明写在工程里的 `评分标准完成情况.md`，这份报告侧重解释实现思路和细节。

## 2. 基线和改动范围

### 2.1 为什么从作业4开始

作业4的书店已经具备这次需要的几样东西：

- JWT 无状态认证。新接口只需要从请求的 Principal 里取用户 ID，不需要另外做登录态。
- 订单服务里已有“条件扣库存”的 SQL，并发扣减不会把库存扣成负数。
- Java 21 虚拟线程和 Spring Boot 3.2。spring-kafka 的版本由 Boot 管理，不需要自己挑选。

开发时把作业4的开发目录整体复制过来，`target`、`node_modules`、`dist` 和旧的文档、截图没有复制。

### 2.2 去掉 Agent

作业3、4里的 AI 助手全部删除：

- 后端删除 `assistant/` 包（DeepSeek 客户端、工具调用、政策检索等 8 个类）、`AssistantController`、4 个相关 DTO、`resources/policy/store-policy.txt`，以及 6 个助手测试；
- `application.properties` 删除 `assistant.ai.*` 配置；
- 前端删除 `AssistantPage`、`assistantService.js`，以及路由和左侧菜单里的“AI 助手”；
- `scripts/common.ps1` 不再读取 `.deepseek_key`，也不再检查模型名。

删完后，在源码、SQL 和脚本里搜索 `assistant`、`deepseek`，只剩 `prepare-submission.py` 里的一处：它把 `.deepseek_key` 列为禁止复制进提交目录的文件名。

### 2.3 新增和修改的文件

后端新增：

| 文件 | 作用 |
| --- | --- |
| `config/KafkaConfig.java` | topic、生产者、消费者、错误处理器、监听容器工厂 |
| `messaging/OrderEventProducer.java` | 发送订单事件，等待 broker 确认 |
| `messaging/OrderEventConsumer.java` | `@KafkaListener` 入口 |
| `messaging/OrderQueueUnavailableException.java` | Kafka 不可用时抛出，对应 HTTP 503 |
| `service/OrderQueueService.java` 与 `impl/OrderQueueServiceImpl.java` | 提交、查询、消费处理、状态更新与推送 |
| `sse/OrderStreamRegistry.java` | 保存 SSE 连接，负责推送和心跳 |
| `controller/OrderQueueController.java` | `/api/orders` 下的三个接口 |
| `entity/OrderTicket.java`、`entity/OrderTicketStatus.java`、`repository/OrderTicketRepository.java` | 排队单 |
| `dto/OrderEvent.java`、`dto/OrderTicketResponse.java` | Kafka 消息体；202、查询和 SSE 共用的响应体 |

后端修改：

- `pom.xml` 加入 `spring-kafka` 和测试用的 `spring-kafka-test`；
- `application.properties` 改端口、库名，加入 Kafka 和订单处理的配置；
- `BookstoreApplication` 加 `@EnableScheduling`，用于 SSE 心跳；
- `CorsConfig` 把 `Location` 加入暴露头，浏览器才能读到 202 的 Location；
- `OrderController` 删除两个同步下单接口，保留订单查询和取消。

前端新增 `services/orderStream.js`、`context/OrderQueueContext.jsx`、`components/OrderQueuePanel.jsx/.css`，修改了 `api.js`、`orderService.js`、`AppLayout.jsx`、`BookDetailPanel.jsx`、`BookDetailPage.jsx`、`CartPage.jsx` 和 `OrderPage.jsx`。

其余新增：

- `database/bookstore.sql` 增加 `order_tickets` 表和一本限量促销书；
- 工程根目录的 `docker-compose.yml`；
- `scripts/` 下新增 Kafka 启停脚本、三个演示证据脚本和一个提交整理脚本。

### 2.4 和以前作业隔离

后端端口 8085，前端 5175，数据库 `bookstore_assignment5`，JWT 密钥放在 `%LOCALAPPDATA%/BookstoreAssignment5/`。和作业4的 8084/5174/`bookstore_assignment4` 互不影响，可以同时运行。

### 2.5 复查后的修改

功能完成后，又对代码做了两轮复查，一轮是逐个文件读代码，一轮是实际停掉 Kafka、换启动顺序之类的运行检查。下面这些修改都来自复查，后文在对应的位置有详细说明：

- Kafka 打开自动建 topic（默认 3 分区）。后端比 Kafka 先启动时，不必再重启后端（第 4 节）；
- 等待 broker 确认超时后，只在消费者还没处理完的情况下把排队单标为失败（第 5.4 节）；
- `cartItemIds` 里有 `null` 时返回 400，不再是 500；监听方法跳过内容为空的消息（第 5.1、6.7 节）；
- 打开 SSE 时读取状态失败，会把刚注册的连接清理掉（第 7.2 节）；
- 每个连接的发送锁从 `synchronized` 换成 `ReentrantLock`，避免占住虚拟线程的载体线程（第 8.4 节）；
- 前端遇到 5xx 会重连，收到过事件后失败计数清零，换行切分改为只按 `
`（第 10.2 节）；
- “立即购买”在等待 202 时禁用，结算后清空勾选，防止重复下单；订单页自动刷新时保留筛选条件（第 10.4、10.3 节）；
- 测试改为带 `Accept: text/event-stream` 检查错误响应，并增加 `null` 条目的检查（第 12.2 节）。

修改后 20 个测试全部通过，前端构建通过，上述场景也逐一手动验证过。

## 3. 一次下单的完整过程

以在“三体”详情页点“立即购买”为例，各步耗时取自 `docs/evidence/demo-flow.txt` 和 `backend-log-excerpt.txt`：

```text
浏览器                     后端 HTTP 线程                Kafka            消费线程 order-consumer-0-C-1
  │ POST /api/orders ───────▶│ 校验请求体
  │                          │ 写 order_tickets(QUEUED)
  │                          │ send(key=1, JSON) ─────────▶│ 写入 order-events-0@0
  │                          │◀──────────── ack ────────────│
  │◀── 202 + queueId ────────│（本次 129 ms，之后稳定在 20 ms 左右）
  │                                                        │──── poll ────▶│ 13 ms 后收到
  │ GET /stream ────────────▶│ 注册 SseEmitter，推当前状态   │               │ 改为 PROCESSING，推送 processing
  │◀── event: processing ────│                              │               │ sleep 3000 ms
  │                                                        │               │ 事务：扣库存 + 写订单 + SUCCEEDED
  │◀── event: succeeded ─────────────────────────────────────────────────────│ 提交后推送
  │（服务端关闭连接）                                                        │ 提交 offset
```

从收到 202 到收到 `succeeded`，这次用了 3152 ms，基本就是模拟的 3 秒处理时间。在这 3 秒里，浏览器可以继续请求别的接口。演示脚本在两次请求之间查了一次排队状态（47.5 ms，返回 QUEUED），又查了图书列表（21.7 ms），都正常返回。

排队单的状态只按一个方向变化：

```text
QUEUED ──▶ PROCESSING ──▶ SUCCEEDED
                     └──▶ FAILED
QUEUED ──▶ FAILED（Kafka 不可用，消息没有发出去）
```

枚举 `OrderTicketStatus` 的声明顺序也是 QUEUED、PROCESSING、SUCCEEDED、FAILED，第 8 节会用到这个顺序。

## 4. 单节点 Kafka

`docker-compose.yml` 用官方镜像 `apache/kafka:3.9.1`，以 KRaft 模式运行，不需要 ZooKeeper。下面逐项说明配置：

- `KAFKA_PROCESS_ROLES: broker,controller`：同一个进程既是 broker，又是元数据控制器。单节点只能这样配。
- `KAFKA_LISTENERS: PLAINTEXT://:9092,CONTROLLER://:9093`：两个监听器。9092 给客户端用，9093 给控制器内部通信用。
- `KAFKA_ADVERTISED_LISTENERS: PLAINTEXT://localhost:9092`：broker 告诉客户端“用这个地址连我”。后端跑在宿主机上，所以填 localhost。这一项填成容器内主机名的话，客户端拿到元数据后会连不上。
- `ports: "127.0.0.1:9092:9092"`：只绑定本机回环地址，不对局域网开放。
- `KAFKA_OFFSETS_TOPIC_REPLICATION_FACTOR: 1` 等三项：内部 topic（消费位移、事务日志）默认要求 3 个副本，单节点必须改成 1，否则消费组无法工作。
- `KAFKA_AUTO_CREATE_TOPICS_ENABLE: "true"` 和 `KAFKA_NUM_PARTITIONS: 3`：允许自动建 topic，默认 3 个分区。正常情况下 `order-events` 由后端在启动时创建（见下文），这两项用来处理后端比 Kafka 先启动的情况，下面单独说明。
- 数据放在命名卷 `kafka-data` 里。`docker compose down` 保留数据，`down -v` 会一起删掉。
- 健康检查调用 `kafka-broker-api-versions.sh`。`start-kafka.ps1` 使用 `docker compose up -d --wait`，等到健康检查通过才返回。

topic 在 `KafkaConfig.orderEventsTopic` 中声明：

```java
return TopicBuilder.name(topic).partitions(partitions).replicas(1).build();
```

Spring 的 `KafkaAdmin` 在启动时检查这个 `NewTopic` bean，topic 不存在就创建。分区数设为 3，和消费者并发数一致。`docs/evidence/kafka-broker-state.txt` 第一段是 `kafka-topics.sh --describe` 的输出：3 个分区，Leader、Replicas、Isr 都是 1 号节点。

`KafkaAdmin` 只在启动时尝试一次，broker 连不上时只打一条错误日志，之后不会重试。最初的 compose 关闭了自动建 topic，结果是：只要后端比 Kafka 先启动，这个 topic 就永远建不出来，所有下单请求都返回 503，必须重启后端。复查时打开了自动建 topic，并把默认分区数设为 3。现在先启动后端再启动 Kafka，生产者或消费者第一次请求这个 topic 的元数据时，broker 会按 3 个分区把它建出来。这个场景实际测过：后端在没有 Kafka 的情况下启动（因为连接超时，启动多花了约 40 秒），随后启动 Kafka，第一次下单就返回 202 并被正常处理，`kafka-topics.sh --describe` 显示 `PartitionCount: 3`。

仓库里以前留下的一个 Kafka 容器和它的数据卷已经删除，这次复用的只有本地的 `apache/kafka:3.9.1` 镜像。

## 5. 生产端：POST /api/orders

### 5.1 接口约定

请求体有两种写法，二选一：

```json
{"bookId": 4, "quantity": 1}
{"cartItemIds": [12, 13]}
```

两种写法都复用原来的 `CheckoutRequest` 类。两种都给、两种都不给、`quantity < 1`，或者 `cartItemIds` 里有 `null`，都直接返回 400，不发消息。`null` 这一条是复查时补上的，原先会在 `List.copyOf` 处抛空指针，变成 500。用户 ID 从 JWT 的 Principal 中取，请求体里没有用户 ID 字段，无法替别人下单。

成功时的响应（`demo-flow.txt` 里的实际返回）：

```text
HTTP/1.1 202 Accepted
Location: /api/orders/d2f690db-f7f5-4fe7-b84d-4ba127e129c4
Content-Type: application/json

{"success":true,"message":"订单已进入排队队列","data":{
  "queueId":"d2f690db-f7f5-4fe7-b84d-4ba127e129c4","status":"QUEUED",
  "message":"订单已进入排队队列","orderId":null,"orderNo":null,
  "streamUrl":"/api/orders/d2f690db-f7f5-4fe7-b84d-4ba127e129c4/stream",
  "createdAt":"2026-10-26T10:58:38.247","updatedAt":"2026-10-26T10:58:38.247"}}
```

202 的含义是“请求已接受，但还没处理完”，正好对应排队。`Location` 指向排队单的查询地址 `GET /api/orders/{queueId}`；`streamUrl` 放在响应体里，客户端不用自己拼路径。排队 ID 用随机 UUID，不连续，别人无法猜测；就算猜到了，第 7.5 节的归属检查也会拦住。

### 5.2 submit 的执行顺序

`OrderQueueServiceImpl.submit` 做四件事：

1. `toEvent` 校验请求格式，生成 `OrderEvent`；
2. 保存一条 `QUEUED` 状态的排队单；
3. `producer.send(event)` 发送消息并等待 broker 确认；
4. 返回排队单。

先写排队单、后发消息，是因为消费者处理时要更新这条记录。如果顺序反过来，消费者有可能在记录写入之前就收到消息。

这里不检查库存，也不检查书是否存在：扣库存是消费者的事，提交阶段只做不需要查业务表的格式检查。这样 HTTP 请求里只有一次插入和一次 Kafka 发送。

消息体 `OrderEvent` 是一个 record：

```java
public record OrderEvent(String queueId, Long userId, Long bookId, Integer quantity,
                         List<Long> cartItemIds, LocalDateTime submittedAt)
```

它在 topic 里的样子（`kafka-broker-state.txt` 中的一条记录，key 为 3）：

```text
Partition:2  Offset:0  3  {"queueId":"eabe50ce-…","userId":3,"bookId":4,"quantity":1,"cartItemIds":null,"submittedAt":"2026-10-26T10:58:56.807"}
```

### 5.3 生产者配置

生产者没有用 Spring Boot 的自动配置，而是在 `KafkaConfig.orderEventProducerFactory` 里自己创建，这样每个参数都能在代码里看到：

```java
props.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers);
props.put(ProducerConfig.ACKS_CONFIG, "all");
props.put(ProducerConfig.ENABLE_IDEMPOTENCE_CONFIG, true);
props.put(ProducerConfig.MAX_BLOCK_MS_CONFIG, sendTimeoutMs);          // 5000
props.put(ProducerConfig.REQUEST_TIMEOUT_MS_CONFIG, sendTimeoutMs);    // 5000
props.put(ProducerConfig.DELIVERY_TIMEOUT_MS_CONFIG, sendTimeoutMs * 2);
return new DefaultKafkaProducerFactory<>(props, new StringSerializer(),
        new JsonSerializer<OrderEvent>(objectMapper).noTypeInfo());
```

- `acks=all`：所有同步副本都写入后才确认。单节点只有一个副本，效果和 `acks=1` 一样，但换到多副本集群时不用改代码。
- `enable.idempotence=true`：网络抖动导致生产者重试时，broker 按序号去重，同一条消息不会写两次。
- `max.block.ms`：`send()` 等待元数据或缓冲区的最长时间，默认 60 秒。broker 挂掉时，默认值会让 HTTP 请求卡住一分钟，所以改成 5 秒。
- `request.timeout.ms`、`delivery.timeout.ms`：后者必须大于等于 `linger.ms + request.timeout.ms`，否则生产者启动时就会报配置错误，这里取 10 秒。
- 序列化：key 是字符串形式的用户 ID，value 是 JSON。`JsonSerializer` 用的是 Spring 容器里的 `ObjectMapper`，它已经关闭“把日期写成数组”，`submittedAt` 因此是 ISO 字符串。`noTypeInfo()` 不在消息头里写 Java 类名，其他语言的消费者也能直接读。

`orderEventKafkaTemplate` 用这个工厂创建 `KafkaTemplate<String, OrderEvent>`，注入 `OrderEventProducer` 使用。

### 5.4 为什么等 broker 确认

`OrderEventProducer.send` 中发送消息的代码：

```java
RecordMetadata metadata = kafkaTemplate.send(topic, key, event)
        .get(sendTimeoutMs, TimeUnit.MILLISECONDS)
        .getRecordMetadata();
```

`KafkaTemplate.send` 返回 `CompletableFuture`，这里用 `get` 等到 broker 确认。也可以发出去就返回 202，但那样的话，broker 宕机时用户也会拿到 202 和一个永远不会被处理的排队 ID。等确认在本机只多花几毫秒，换来的是“202 就代表消息已经在队列里”。等的只是 broker 确认，3 秒的订单处理时间不在其中。

发送失败（超时、broker 不可达）时抛出 `OrderQueueUnavailableException`，Controller 把它转成 503。`submit` 捕获这个异常后把排队单改成 FAILED，这里有一个容易漏掉的细节：`get` 等了 5 秒超时，而 `delivery.timeout.ms` 是 10 秒，消息仍可能在之后送达 broker，被消费者处理。所以失败分支调用和消费者相同的 `transition()`：它先对排队单加行锁，只有排队单还没到最终状态时才改成 FAILED。

```java
} catch (OrderQueueUnavailableException exception) {
    // The record may still reach the broker after the timeout, so only fail a ticket that no
    // consumer has finished; transition() takes the same row lock as the consumer.
    if (transition(event.queueId(), OrderTicketStatus.FAILED, exception.getMessage()) != null) {
        throw exception;
    }
}
```

如果这里先改成了 FAILED，消费者拿到锁后看到最终状态就会跳过；如果消费者先完成了订单，这里就不再改状态，正常返回 202。这个分支是写报告时复查代码发现的。最初的写法是直接 `save` 覆盖，极端情况下会把一个已经成功的单子标成失败。

“超时之后消息仍然送达”并不罕见。复查时做过一次实验：先停掉 Kafka 容器，再下单。接口在 5.05 秒后返回 503，排队单被标为 FAILED。随后重新启动 Kafka，生产者缓冲区里那条消息在 503 之后 7.6 秒成功写入 broker，被消费者收到。消费者看到排队单已经是 FAILED，在日志中记下 `already FAILED, duplicate delivery skipped`，没有生成订单。用户收到 503，系统里也确实没有这笔订单，两边一致。

### 5.5 消息 key 选用户 ID

Kafka 默认分区器用 key 的 murmur2 哈希对分区数取模，相同 key 总是落在同一个分区，而一个分区同一时刻只由一个消费线程按 offset 顺序处理。key 取用户 ID 有以下效果：

- 同一用户的订单严格按提交顺序处理。例如先下单、再结算购物车，不会被调换顺序。
- 不同用户的订单分散到 3 个分区，由 3 个线程并行处理。
- 代价是同一用户连续下 5 单，只能一单接一单处理。截图 04、05 里的排队现象就是这样来的，促销场景下这正好符合“排队”的要求。

按 murmur2 计算，用户 1（demo）落在分区 0，用户 3（演示脚本注册的 reader2）落在分区 2，`demo-flow.txt` 第 5 步就是用这两个用户演示并行处理。分区 1 这次没有消息，因为参与演示的用户都没有哈希到它（用户 4 会落在分区 1）。

### 5.6 启动时预热

`OrderEventProducer.warmUp` 监听 `ApplicationReadyEvent`，启动后调用一次 `kafkaTemplate.partitionsFor(topic)`，让生产者提前建立连接、拉取元数据。最初没有这一步时，后端启动后的第一个 POST 约 500 ms，加上之后降到约 130 ms。剩下的耗时来自 JIT、连接池等其他冷启动开销。之后的请求，终端脚本测得 13–22 ms。Kafka 没启动时，预热只打一条警告日志，不影响后端启动。

## 6. 消费端：@KafkaListener

### 6.1 消费者配置

```java
props.put(ConsumerConfig.GROUP_ID_CONFIG, groupId);               // bookstore-order-processor
props.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
props.put(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, false);
props.put(ConsumerConfig.MAX_POLL_RECORDS_CONFIG, 10);
JsonDeserializer<OrderEvent> json = new JsonDeserializer<>(OrderEvent.class, objectMapper, false);
return new DefaultKafkaConsumerFactory<>(props, new StringDeserializer(),
        new ErrorHandlingDeserializer<>(json));
```

- `auto.offset.reset=earliest`：消费组第一次启动、还没有提交过位移时，从最早的消息开始读。后端还没起来时就进入 topic 的消息也能被处理。
- 关闭 Kafka 客户端的自动提交，改由 Spring 的监听容器提交。容器工厂设置了 `AckMode.RECORD`：每处理完一条记录提交一次位移，处理中途进程崩溃的那条会被重新投递。
- `max.poll.records=10`：每单要处理 3 秒，一次拉 10 条也只要 30 秒，远低于默认的 `max.poll.interval.ms`（5 分钟），不会因为处理慢被踢出消费组。
- `JsonDeserializer` 直接指定目标类型 `OrderEvent`，第三个参数 `false` 表示不读消息头里的类型信息。这与生产端的 `noTypeInfo()` 对应。
- `ErrorHandlingDeserializer` 包在外面：遇到无法解析的消息，不在 poll 阶段抛异常，而是把错误交给错误处理器。否则一条坏消息会让消费者在同一个 offset 上反复失败，后面的消息全部堵住。

`orderListenerFactory` 设置并发度 3，也就是 3 个 KafkaConsumer 实例，每个分配到一个分区，可以在日志里看到：

```text
[order-consumer-0-C-1] bookstore-order-processor: partitions assigned: [order-events-0]
[order-consumer-1-C-1] … [order-events-1]
[order-consumer-2-C-1] … [order-events-2]
```

线程名里的 `order-consumer` 来自 `@KafkaListener(id = "order-consumer", …)`。不设 id 时，线程名是一长串 `org.springframework.kafka.KafkaListenerEndpointContainer#0-0-C-1`。

### 6.2 监听方法

```java
@KafkaListener(id = "order-consumer", topics = "${bookstore.kafka.order-topic}",
        groupId = "${bookstore.kafka.consumer-group}", containerFactory = "orderListenerFactory")
public void onOrderEvent(ConsumerRecord<String, OrderEvent> record) {
    OrderEvent event = record.value();
    log.info("Consumed order event queueId={} from {}-{}@{} on thread {}", …);
    orderQueueService.process(event);
}
```

参数用 `ConsumerRecord` 而不是只要 `OrderEvent`，是为了在日志里打印分区、offset 和线程名，方便对照生产端的日志。业务处理全部放在 Service 里。

### 6.3 process 的步骤

```java
public void process(OrderEvent event) {
    OrderTicket ticket = ticketRepository.findById(event.queueId()).orElse(null);
    if (ticket == null) { … return; }
    if (ticket.getStatus().isTerminal()) { … return; }          // 重复投递
    publish(transition(event.queueId(), OrderTicketStatus.PROCESSING, "正在扣减库存"));

    simulateSlowStockDeduction();                              // Thread.sleep(3000)

    OrderTicketResponse result;
    try {
        result = transactions.execute(status -> createOrder(event));
    } catch (IllegalArgumentException rejected) {
        result = transition(event.queueId(), OrderTicketStatus.FAILED, rejected.getMessage());
    }
    publish(result);
}
```

`createOrder` 在事务里先用 `SELECT … FOR UPDATE` 锁住排队单，再确认它不是最终状态。随后根据消息里有没有 `cartItemIds`，调用原有的 `orderService.createFromCart` 或 `createDirect`，最后把排队单改成 SUCCEEDED，并记下订单 ID。

### 6.4 事务边界

`createDirect` 和 `createFromCart` 本身标了 `@Transactional`（默认传播行为 REQUIRED）。外层用 `TransactionTemplate` 开启事务后，内层方法会加入同一个事务。所以扣库存、写 `orders` 和 `order_items`、更新排队单，要么一起提交，要么一起回滚。

库存不足时，原订单服务抛 `IllegalArgumentException("书籍库存不足")`。内层事务拦截器先把整个事务标为只能回滚，异常继续抛到 `TransactionTemplate`，后者执行回滚并把异常抛出。`process` 捕获它以后，另开一个小事务把排队单改成 FAILED，消息里写失败原因。

这里用 `TransactionTemplate` 而不在 `process` 上加 `@Transactional`，原因有三个：

- 模拟耗时的 `sleep` 要放在事务外面，否则每单要占着一个数据库连接睡 3 秒。连接池默认只有 10 个连接，并发一高就会耗尽；作业4里把阻塞等待放在获取连接之前，也是同样的考虑。
- 失败分支要在回滚之后另开事务写 FAILED，用注解很难在同一个方法里做到。
- 推送必须发生在提交之后（见第 8.1 节），用模板可以准确控制先后顺序。

### 6.5 不会超卖

原订单服务扣库存用的是条件更新：

```sql
update Book b set b.stock = b.stock - :quantity where b.id = :bookId and b.stock >= :quantity
```

返回 0 行就说明库存不够，随即抛异常。这条语句在数据库里是原子执行的，即使不同用户的订单在不同消费线程上同时扣同一本书，库存也不会变成负数。`demo-flow.txt` 第 4 步里，5 单抢 3 本，结果是 3 单成功、2 单失败，库存最后为 0。

### 6.6 重复投递

Kafka 加上“处理完再提交位移”，语义是至少投递一次：处理完了但位移还没提交时进程崩溃，这条消息会被再次投递。为了不重复下单，有三层保护：

1. `process` 开头检查排队单状态，已经是最终状态的消息直接跳过；
2. `createOrder` 在事务里对排队单加行锁后再检查一次，挡住“两个线程同时处理同一单”的情况；
3. 订单写入和排队单改成 SUCCEEDED 在同一个事务里。不会出现订单已创建、排队单仍是 PROCESSING 的状态，所以第 1 步的判断是可靠的。

测试 `redeliveredEventDoesNotCreateASecondOrder` 对一个已经成功的排队单再调用一次 `process`，断言订单数和库存都没有变。

### 6.7 两类异常

- 业务失败：库存不足、书不存在、购物车条目已被删除等。原服务抛的都是 `IllegalArgumentException`，第 6.3 节已经说明处理方式。这类失败重试也没有用，直接记为 FAILED 并告诉用户原因。
- 基础设施异常：比如数据库连不上。这类异常不在 `process` 里捕获，抛给监听容器，由 `KafkaConfig.orderEventErrorHandler` 定义的 `DefaultErrorHandler` 处理：间隔 1 秒重试 2 次，仍失败就调用恢复回调，把排队单改为“系统处理失败，请稍后重新下单”并推送。如果此时数据库仍然不可用，`markFailed` 只记录错误日志，而这条消息的位移照样会被提交，排队单停在原来的状态。这是一个已知缺口，见第 15 节。

反序列化失败的消息（`DeserializationException`）属于 `DefaultErrorHandler` 默认的不重试异常，会直接进入恢复回调。回调发现 `record.value()` 不是 `OrderEvent`，只记日志，然后跳过这条消息。还有一种格式合法但内容为空的消息：value 是 JSON 的 `null`，或者没有 `queueId`。监听方法会先检查这种情况，记一条警告后直接返回，否则会在打印日志时抛空指针，白白重试三次。

### 6.8 HTTP 线程和消费线程

作业4开启了虚拟线程，HTTP 请求跑在 `tomcat-handler-N` 虚拟线程上；消费者跑在监听容器自己的 `order-consumer-N-C-1` 平台线程上，两者没有关系。`backend-log-excerpt.txt` 里可以看到：`Produced …` 出自 `tomcat-handler-*`，`Consumed …` 和后续的状态变化出自 `order-consumer-*`。HTTP 线程发完消息就返回，3 秒的等待只占用消费线程。

## 7. SSE 接口

### 7.1 接口

```java
@GetMapping(path = "/{queueId}/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
public ResponseEntity<SseEmitter> stream(@PathVariable String queueId, HttpServletRequest http) {
    long userId = currentUserId(http);
    orderQueueService.getTicket(userId, queueId);      // 不存在或不属于当前用户 -> 404
    SseEmitter emitter = streams.open(queueId, () -> orderQueueService.getTicket(userId, queueId));
    return ResponseEntity.ok()
            .header("Cache-Control", "no-cache")
            .header("X-Accel-Buffering", "no")
            .body(emitter);
}
```

`Cache-Control: no-cache` 防止中间缓存把事件流存下来。`X-Accel-Buffering: no` 是给 Nginx 一类反向代理的提示，让它不要缓冲响应；本地运行用不上，以后部署时不必再改代码。

### 7.2 SseEmitter 的生命周期

Controller 返回 `SseEmitter` 后，Spring MVC 把请求切换到异步模式：Tomcat 处理线程立即释放，响应连接保持打开。之后任何线程调用 `emitter.send(...)`，数据都会写进这个响应。

- 创建：`new SseEmitter(timeoutMs)`，默认 10 分钟，由 `ORDER_STREAM_TIMEOUT_MS` 配置。
- 提前发送：`open` 在返回 emitter 之前就调用了一次 `send`，推送当前状态。此时 Spring 还没把 emitter 和响应绑定，`ResponseBodyEmitter` 会先把数据缓存起来，绑定后再写出，所以可以这样用。如果当前状态已经是最终状态，`send` 之后紧接着调用 `complete()`，Spring 同样会在绑定后完成响应。
- 结束：推送 SUCCEEDED 或 FAILED 后调用 `emitter.complete()`，服务端主动关闭连接。客户端读到流结束，就知道不会再有事件。
- 超时：`onTimeout` 里调用 `complete()`；`onCompletion` 和 `onError` 里把连接从注册表中移除。浏览器关闭页面后，下一次向这个连接写数据（推送或心跳）会抛 `IOException`，Servlet 容器随之触发 `onError`，连接被清理。
- 打开失败：`open` 在注册之后读取当前状态，如果这一步抛异常（例如数据库瞬时故障），emitter 根本不会交给 Spring，也就不会超时、不会被回调清理，却会一直留在注册表里，每次心跳还往它的发送缓冲区里加一行。复查时补了一个 `try/catch`，读取失败就先把这个连接移除，再把异常抛出去。

### 7.3 事件格式

一次成功下单的完整流（`demo-flow.txt` 第 3 步原文，data 行有截断）：

```text
id:d2f690db-f7f5-4fe7-b84d-4ba127e129c4:processing
event:processing
data:{"queueId":"d2f690db-…","status":"PROCESSING","message":"正在扣减库存","orderId":null,"orderNo":null,…}

id:d2f690db-f7f5-4fe7-b84d-4ba127e129c4:succeeded
event:succeeded
data:{"queueId":"d2f690db-…","status":"SUCCEEDED","message":"下单成功，库存已扣减","orderId":1,"orderNo":"ORD20261026105841184200",…}
```

- `event` 是小写的状态名，客户端可以按事件名分别处理；`data` 是完整的排队单 JSON，和 202、`GET /api/orders/{id}` 的结构相同。
- `id` 写成“排队 ID:状态”，同一排队单的同一状态 id 相同，排查时比较直观。
- Spring 输出时冒号后面没有空格，SSE 规范允许这种写法，客户端解析时要兼容（见第 10.2 节）。

这次第一条事件是 `processing` 而不是 `queued`。原因是客户端在拿到 202 约 130 ms 后才建立 SSE 连接，而消费者在消息写入 13 ms 后就开始处理了，连接建立时读到的当前状态已经是 PROCESSING。如果排队的人多，例如促销那一步，先连上的订单收到的第一条事件就是 `queued`。

### 7.4 心跳

`OrderStreamRegistry.heartbeat` 用 `@Scheduled` 每 15 秒给所有打开的连接发一行 SSE 注释 `:keep-alive`。注释行以冒号开头，客户端会忽略它。心跳有两个用途：

- 订单排在很多单后面时，连接可能几十秒没有数据，有些代理或网关会把这种空闲连接断掉；
- 向已断开的客户端写数据会失败，借此可以清掉残留的连接。

心跳是一个全局的 15 秒定时器，并不按单个连接计时，所以连接存在多久并不决定会不会收到心跳。最终那份 `demo-flow.txt` 里看不到心跳行，是因为脚本只在第 3 步打印原始行，而那条流只持续了约 3 秒，恰好没赶上定时器；第 4、5 步只打印 `event:` 和 `data:`，即使收到心跳也不会显示。更早的一次试运行里，第 3 步的流中出现过 `:keep-alive`。

### 7.5 认证、归属和错误响应

`/api/*` 下的请求都要经过作业4的 `JwtAuthenticationFilter`，所以这三个新接口同样需要有效 Token：

- 不带 Token 返回 401；
- 带 Token 但排队单属于别人，返回 404。用 404 而不是 403，是为了不让别人确认某个排队 ID 存在。

`stream` 方法声明了 `produces = text/event-stream`。出错时 `@ExceptionHandler` 返回 JSON，而客户端可能只接受 `text/event-stream`，按正常的内容协商，Spring 找不到能输出 JSON 的转换器，会变成 406 或空响应。所以 `OrderQueueController` 的几个异常处理方法都在 `ResponseEntity` 上显式设置了 `Content-Type: application/json`。Spring 发现响应已经指定了具体的 Content-Type，就直接按它输出，不再协商。测试 `requestsAreAuthenticatedValidatedAndScopedToTheOwner` 带着 `Accept: text/event-stream` 去订阅别人的排队单，断言返回 404，响应体能解析出“排队订单不存在”。最初这个测试没有带 Accept 头，即使删掉预设 Content-Type 的那几行也能通过，复查时改成了现在的样子。

SSE 流结束时，Spring 还会对同一个请求做一次 ASYNC 分派。JWT 过滤器继承自 `OncePerRequestFilter`，默认不处理异步分派，所以不会对同一个请求验第二次签。

## 8. 消费结果怎样送到浏览器

### 8.1 先提交，再推送

消费线程在 `process` 的最后调用 `publish(result)`，而 `result` 是 `transactions.execute(...)` 返回之后才得到的，那时事务已经提交。反过来，在事务里推送 succeeded 后，提交时如果数据库报错、事务回滚，用户就会看到一个并不存在的成功订单。

`publish` 先打一行日志，再调用 `OrderStreamRegistry.publish(ticket)`，把这条状态发给该排队 ID 下的所有连接。

### 8.2 注册表的结构

```java
private final Map<String, Set<Subscriber>> subscribers = new ConcurrentHashMap<>();
```

key 是排队 ID，value 是订阅这个排队单的所有连接。同一个用户在两个标签页打开同一个排队单，两边都能收到推送。`Subscriber` 是一个私有内部类，包装了 `SseEmitter`，另外记录这个连接已经推送过的最高状态。

移除连接用 `computeIfPresent`，集合空了就把整个 key 删掉，避免 Map 越积越大。

### 8.3 晚订阅不丢结果

客户端可能在订单处理完之后才连上，例如网络慢，或者刷新了页面。`open` 的顺序是：

1. 把新连接放进注册表；
2. 从数据库读出排队单的当前状态，立即推送。

假设订单正好在这两步之间完成：如果完成发生在第 1 步之后，消费线程的 `publish` 能在注册表里找到这个连接，结果会推过来；如果读取发生在提交之后，第 2 步读到的就是最终状态。两种情况客户端都能拿到结果。反过来先读后注册，就可能两头都错过：读的时候还没完成，注册的时候推送已经发完了。

测试 `lateSubscriberImmediatelyReceivesTheFinalResult` 在订单完成后再订阅，断言只收到一条 `succeeded`，然后连接被关闭。

### 8.4 推送的先后顺序

上面这种做法有一个副作用，是开发中复查代码时发现的。看下面这个时间线：

```text
请求线程：注册连接 ── 读到 QUEUED ─────────────── 推送 QUEUED
消费线程：               改为 PROCESSING 并提交 ── 推送 PROCESSING
```

两个线程交错时，客户端可能先收到 `processing`，再收到一条过期的 `queued`。为此在 `Subscriber.send` 里加了一个判断：

```java
void send(OrderTicketResponse ticket) {
    lock.lock();
    try {
        if (ticket.status().ordinal() <= lastOrdinal) {
            return;            // 旧状态或重复状态，丢弃
        }
        lastOrdinal = ticket.status().ordinal();
        …                      // emitter.send(...)，最终状态再 complete()
    } finally {
        lock.unlock();
    }
}
```

因为状态只会前进，发送顺序和枚举声明顺序一致，所以只要不比已经发过的状态更“新”，就可以安全地丢弃。锁保证两个线程不会同时往一个连接写数据。

这里最初用的是 `synchronized` 方法，复查时换成了 `ReentrantLock`。原因是调用 `send` 的线程里有虚拟线程：`open` 运行在 Tomcat 的请求线程上，作业4已经把它们换成了虚拟线程。在 Java 21 里，虚拟线程在 `synchronized` 块里做阻塞的 socket 写时，会把底层的载体线程一起占住（pinning），`ReentrantLock` 没有这个问题。这样既去掉了乱序，也去掉了“快照和推送各发一次”造成的重复。测试 `postReturns202BeforeProcessingAndSsePushesSuccess` 断言收到的事件名没有重复，并且按 queued、processing、succeeded 的顺序排列。

### 8.5 单实例假设

注册表在进程内存里，只有处理这条消息的那个后端实例知道哪些连接在等结果。本作业只运行一个后端实例，没有问题。部署多个实例时，消费者所在的实例和持有 SSE 连接的实例可能不是同一个，需要再加一层广播，第 15 节有说明。数据库里的排队单状态不依赖内存，所以多实例下客户端重连仍能读到最终结果，只是不能及时推送。

## 9. 数据库改动

`database/bookstore.sql` 新增一张表：

```sql
CREATE TABLE order_tickets (
  id VARCHAR(36) NOT NULL,              -- 排队 ID（UUID）
  user_id BIGINT NOT NULL,
  status VARCHAR(16) NOT NULL,          -- QUEUED / PROCESSING / SUCCEEDED / FAILED
  message VARCHAR(255),                 -- 给用户看的说明或失败原因
  order_id BIGINT,                      -- 成功后关联到 orders
  created_at DATETIME(3) NOT NULL,
  updated_at DATETIME(3) NOT NULL,
  PRIMARY KEY (id),
  KEY idx_order_tickets_user_created_at (user_id, created_at),
  CONSTRAINT fk_order_tickets_user FOREIGN KEY (user_id) REFERENCES users (id),
  CONSTRAINT fk_order_tickets_order FOREIGN KEY (order_id) REFERENCES orders (id)
);
```

没有直接在 `orders` 表里加一个“排队中”状态，原因是排队单和订单不是一一对应的：排队失败时根本没有订单，而 `orders.status` 原本表示付款、发货这类业务状态（pending、paid……），混在一起两边都不清楚。

时间列用 `DATETIME(3)`，精确到毫秒。Java 端写入前也截到毫秒（`OrderQueueServiceImpl.now()`）。最初没有截断时，202 响应里的时间是 7 位小数，再查询时变成了 3 位，同一个字段前后不一致，所以加了这一步。

另外新增一本促销书：id 6，“架构整洁之道（限量促销）”，库存 3，没有封面。演示脚本每次运行前都会通过管理员接口把它的库存重置为 3。

## 10. 前端改动

### 10.1 为什么不用 EventSource

浏览器自带的 `EventSource` 无法设置请求头，也就无法带上 `Authorization: Bearer …`。常见的绕法是把 Token 放进 URL 查询参数，但 Token 会因此出现在服务器访问日志、浏览器历史和代理日志里。这里改用 `fetch` 请求流接口，自己解析 `text/event-stream`，可以照常带请求头，后端的认证逻辑也不用为 SSE 开例外。

### 10.2 orderStream.js

`watchOrder(queueId, onEvent, { signal })` 的流程：

1. 用 `fetch` 请求 `/api/orders/{id}/stream`，带上 `Accept: text/event-stream` 和 JWT；
2. `response.body.pipeThrough(new TextDecoderStream())` 把字节流解码成文本流，逐块读取；
3. 按 `
` 切分，并去掉行尾的 `
`；最后一段可能不完整，留到下一块再拼接。只按 `
` 切分是复查时改的：原先用 `/

|
|
/` 切分，如果一个 `

` 恰好被拆在两个数据块里，会多出一个空行，提前触发事件。Spring 只输出 `
`，所以这个问题实际上不会出现，但改了更稳妥；
4. 空行表示一个事件结束：把这一组 `data:` 拼起来解析成 JSON，连同 `event:` 名称回调给调用方；
5. 以冒号开头的行是注释（心跳），忽略；`字段:值` 冒号后面如果有一个空格就去掉，与 Spring 不带空格的输出也兼容；
6. 收到 SUCCEEDED 或 FAILED，流结束后返回这个最终状态。

如果流在收到最终状态之前就断了（网络中断、服务端超时），或者服务端返回 5xx（例如后端正在重启），就等一会儿再重连，等待时间依次为 1、2、3、4、5 秒。连续 5 次重连都没有收到任何事件，才放弃，面板显示“推送中断”，并提示用户到“我的订单”查看。只要某次连接收到过事件，失败计数就会重置，所以排队时间再长，也不会因为几次正常的超时重连而放弃。4xx（排队单不存在、Token 失效）属于不会自己好转的错误，直接报错，不再重连。重连不会丢结果：服务端每次建立连接都会先推送当前状态。

这一段的逻辑也是复查后改的。原先任何非 2xx 都直接报错，失败计数从不重置。

### 10.3 OrderQueueContext

排队状态放在一个 React Context 里，Provider 挂在 `AppLayout` 上。登录后的所有页面共用这一份状态，用户切换页面时连接不会断，这正是“前端不被阻塞”在界面上的体现：下单后可以去看别的页面，结果出来时面板和通知都会更新。退出登录时 `AppLayout` 卸载，所有连接通过 `AbortController` 主动关闭。

`submit(payload, label)` 返回 `{ ticket, settled }`：

- `submit` 本身在 202 返回后就 resolve。“立即购买”和“结算”按钮只在这几十毫秒里处于 loading 状态，这同时也防止了双击下两单；
- `settled` 是另一个 Promise，订单处理完才 resolve。页面可以挂一个回调，比如购物车结算后刷新购物车、立即购买后刷新这本书的库存。

每个排队单在 Context 里保存一条时间线，记录 202 和每个 SSE 事件相对点击时刻的毫秒数，面板上显示的就是这些数字。最终状态到达时，`settledCount` 加 1，并弹出 antd 通知。`OrderPage` 监听 `settledCount`，停留在“我的订单”页面时，新订单也会自动出现。这次刷新按表单里当前的筛选条件静默进行，不显示加载骨架屏。最初的写法会忽略筛选条件，骨架屏还会把整个表单换掉，复查时改了。

### 10.4 页面改动

- `BookDetailPage`：“立即购买”改为排队下单，下单后留在当前页面，不再跳转到订单页。请求发出后到 202 返回前，按钮处于 loading 状态（通过 `BookDetailPanel` 新增的 `buying` 属性），双击只会下一单。
- `CartPage`：结算改为排队下单。已选条目在处理完成之前仍留在购物车里，成功后由消费者删除，前端再刷新一次购物车。提交后会清空勾选，这时再点结算只会提示“请先选择要结算的书籍”，不会把同一批条目再排一次队。
- `api.js`：新增 `requestWithStatus`，在返回数据的同时返回 HTTP 状态码，面板上的 `202 Accepted` 就是从这里来的。原来的 `request` 改为调用它，其他调用方不受影响。
- 封面：原来的 `OrderPage`、`CartPage` 直接写 `<img src={item.cover}>`，没有封面的书会显示破图。促销书没有封面，这个问题才暴露出来，现在改为显示占位图。

### 10.5 面板

`OrderQueuePanel` 固定在页面右下角，可以收起。每个排队单显示书名、状态标签（排队中、处理中、成功、失败）、排队 ID、事件时间线，成功后显示订单号链接，失败时显示原因。每个条目带有 `data-status` 属性，截图脚本靠它判断订单是否已经处理完。

## 11. 配置和脚本

`application.properties` 中与本次有关的配置：

| 配置 | 默认值 | 说明 |
| --- | --- | --- |
| `spring.kafka.bootstrap-servers` | `localhost:9092` | 环境变量 `KAFKA_BOOTSTRAP_SERVERS` |
| `bookstore.kafka.order-topic` | `order-events` | `ORDER_TOPIC` |
| `bookstore.kafka.order-topic-partitions` | 3 | 和消费者并发度保持一致 |
| `bookstore.kafka.consumer-group` | `bookstore-order-processor` | `ORDER_CONSUMER_GROUP` |
| `bookstore.kafka.consumer-concurrency` | 3 | |
| `bookstore.kafka.send-timeout-ms` | 5000 | 等待 broker 确认的上限 |
| `bookstore.order.processing-delay-ms` | 3000 | 模拟扣库存耗时，`ORDER_PROCESSING_DELAY_MS` |
| `bookstore.order.stream-timeout-ms` | 600000 | SSE 超时，`ORDER_STREAM_TIMEOUT_MS` |
| `bookstore.order.stream-heartbeat-ms` | 15000 | 心跳间隔 |

`scripts/` 下的文件：

| 脚本 | 用途 |
| --- | --- |
| `start-kafka.ps1` / `stop-kafka.ps1` | 启动并等待健康检查通过 / 停止（保留数据） |
| `init-db.py` | 初始化 `bookstore_assignment5`；库里已经有表时拒绝执行 |
| `start-backend.ps1` / `start-frontend.ps1` / `test-backend.ps1` | 沿用作业4，`common.ps1` 负责数据库密码、JWT 密钥和 JDK 版本检查 |
| `demo-flow.py` | 终端走查，只用标准库，见第 13 节 |
| `capture-evidence.py` | Playwright 截图和录屏 |
| `kafka-evidence.py` | 导出 broker 状态和后端日志摘录 |
| `prepare-submission.py` | 整理提交目录并做检查 |

这些脚本在 PowerShell 7（`pwsh`）下验证过。开发过程中也用 Windows PowerShell 5.1 跑过，遇到两个问题，已经顺手修复：

- 5.1 把不带 BOM 的 UTF-8 文件当成系统代码页（GBK）读，脚本里的中文字符串会把语法搞乱。现在所有 `.ps1` 都保存为带 BOM 的 UTF-8。
- `java -version` 输出到 stderr。在 `$ErrorActionPreference = 'Stop'` 下，5.1 会把这条输出当成错误中止脚本。现在版本检查在一个局部改为 `Continue` 的脚本块里执行。

后端要求 JDK 21。本机默认的 java 是 25，开发时 `JAVA_HOME` 指向作业4工作目录里的 JDK 21。

## 12. 自动测试

`scripts/test-backend.ps1` 运行 20 个测试，全部通过，摘要见 `docs/evidence/backend-test-summary.txt`。测试不依赖 MySQL 和 Docker：数据库用 H2，Kafka 用 spring-kafka-test 的 `@EmbeddedKafka`，在测试进程里启动一个 broker。

### 12.1 共享测试上下文

`HttpIntegrationTest` 是一个组合注解，里面包括：

- `@SpringBootTest(webEnvironment = RANDOM_PORT)`：起一个真实的 Tomcat，用真实的 HTTP 连接测试；
- 一组属性：H2 地址、测试用 JWT 密钥，处理耗时改为 1500 ms 以加快测试，`spring.kafka.bootstrap-servers=${spring.embedded.kafka.brokers}` 让应用连上内嵌 broker；
- `@EmbeddedKafka(partitions = 3, topics = "order-events")`。

新的 `OrderQueueIntegrationTest` 和作业4的 `StatelessHttpIntegrationTest` 都只使用这个注解，配置完全相同。Spring 测试框架会缓存应用上下文，两个类共用一个应用和一个 broker，只启动一次。两个类各自造的测试用户名字不同，共用一个 H2 库也不会冲突。

### 12.2 新增的 7 个测试

| 测试 | 验证内容 |
| --- | --- |
| `postReturns202BeforeProcessingAndSsePushesSuccess` | POST 返回 202、Location、streamUrl，耗时小于处理时间；SSE 依次推送且不重复，最后是 succeeded，带订单号；库存从 5 变 3；订单出现在“我的订单”里 |
| `orderEventIsPublishedAsJsonKeyedByUser` | 另起一个消费者从内嵌 broker 读回消息：key 是用户 ID，value 是 JSON，`submittedAt` 是字符串 |
| `ordersBeyondStockFailAndTheReasonIsPushed` | 库存 1 的书下两单：第一单成功，第二单收到 failed 和“书籍库存不足”；库存为 0，不会变负 |
| `cartCheckoutIsQueuedAndRemovesCartItemsOnSuccess` | 购物车结算走同一个队列，成功后条目被删除 |
| `lateSubscriberImmediatelyReceivesTheFinalResult` | 处理完再订阅，只收到一条 succeeded；`GET /api/orders/{id}` 也是 SUCCEEDED |
| `redeliveredEventDoesNotCreateASecondOrder` | 对已成功的排队单再调一次 `process`，订单数和库存不变 |
| `requestsAreAuthenticatedValidatedAndScopedToTheOwner` | 无 Token 401；空请求体、数量 0、`cartItemIds` 含 `null` 返回 400；无 Token 订阅 401；以 `Accept: text/event-stream` 订阅别人的排队单返回 404 JSON；不存在的 ID 返回 404 |

测试里读 SSE 用的是 JDK 自带的 `HttpClient` 加 `BodyHandlers.ofLines()`，逐行解析 `event:` 和 `data:`，一直读到服务端关闭连接，外面套了 20 秒超时。这个类跑完约 20–40 秒（几次运行分别是 20、27、30、39 秒，取决于机器当时的负载），主要花在每单 1.5 秒的模拟耗时上，同一用户的订单又只能依次处理。

在 Windows 上，测试结束时日志里有一行 `Error deleting %TEMP%/kafka-…`：内嵌 Kafka 关闭时，文件还被占用，删不掉临时目录。这是 Kafka 在 Windows 上的已知现象，不影响测试结果。

## 13. 演示材料和数字的读法

所有材料都在工程的 `docs/` 下，由三个脚本对正在运行的真实系统生成，没有手工编辑或伪造的数据。

这些材料是在第 2.5 节那批复查修改之前生成的。那些修改涉及异常情况、并发细节和前端的边界交互，不改变正常下单流程的请求、响应和推送内容，所以没有重新生成截图和录屏。测试摘要和前端构建摘要是修改后重新生成的。

### 13.1 demo-flow.txt

`scripts/demo-flow.py` 只用 Python 标准库，按时间戳逐行打印：

1. 单个订单：POST 返回 202（129.3 ms，后端启动后的第一个请求），打印响应头和响应体；
2. 处理期间查排队状态（QUEUED）和图书列表，都正常返回；
3. 订阅 SSE，打印原始行；从 202 到 succeeded 共 3152 ms；
4. 5 个线程用 `threading.Barrier` 同时发起请求，抢库存 3 的促销书。5 个 POST 都在 19.6–22.2 ms 内拿到 202；之后每隔约 3.03 秒完成一单，前 3 单成功，后 2 单是“书籍库存不足”；
5. demo 和 reader2 同时下单：两人在不同分区，两单共用 3078 ms，而不是 6 秒。

第 4 步里，订单的“#编号”是脚本线程的编号。订单的实际处理顺序取决于请求到达 broker 的先后，也就是 offset 的顺序，所以 #1 不一定最先处理。

### 13.2 截图和录屏

`scripts/capture-evidence.py` 用 Playwright 驱动 Edge，操作真实前端：

| 截图 | 内容 |
| --- | --- |
| 01 | 点“立即购买”后 28 ms 收到 202，面板显示排队 ID，已推送 processing |
| 02 | 订单还在处理中，已经切到书籍列表继续浏览。截图前脚本先确认面板状态不是最终状态，否则直接报错 |
| 03 | 约 3 秒后（面板记录 +3110 ms）推送 succeeded，面板显示订单号。顶部的提示条是提交时弹出的“订单已提交，正在排队处理”；处理完成的通知稍晚出现，这张截图里没有拍到 |
| 04 | 促销书连点 4 次：4 个 202，1 个处理中、3 个排队中 |
| 05 | 前 3 单成功，第 4 单失败，原因是库存不足 |
| 06 | “我的订单”自动刷新，出现这几笔新订单 |
| 07 | 原始报文观察页：202 的状态行、响应头和 JSON，以及 SSE 的原始行和到达时间 |

截图 07 来自 `docs/inspector/order-flow-inspector.html`。这个静态页面在浏览器里直接请求后端，把收到的每一行原样显示出来，相当于在页面上看到 curl 的输出。脚本临时起一个本地静态服务器来打开它，因为后端的 CORS 只允许 localhost 来源。

录屏 `docs/video/order-flow.webm`（25.7 秒）是 Playwright 在操作 01–06 时录下的。脚本每次截图时，面板里各单的状态都记在 `docs/evidence/browser-evidence.json` 里。

### 13.3 broker 状态和后端日志

`kafka-broker-state.txt`：

- topic 有 3 个分区。
- 消费组在分区 0 上的 `CURRENT-OFFSET` 和 `LOG-END-OFFSET` 都是 13，分区 2 上都是 1，`LAG` 为 0，说明消息都已经被消费并提交了位移。分区 1 的 offset 显示为 `-`，是因为这个分区从来没有收到过消息。
- 最后一段用 `kafka-console-consumer.sh` 从头读出 topic 里的 14 条原始消息：demo-flow 8 条，浏览器演示 5 条，原始报文页 1 条。其中 13 条来自用户 demo，在分区 0；1 条来自 reader2，在分区 2。

`backend-log-excerpt.txt` 从后端日志里筛出了生产、消费和状态变化的记录。以第一单为例：生产于 38.356 秒，13 ms 后被消费，38.425 秒进入 PROCESSING，41.501 秒变为 SUCCEEDED。

### 13.4 这些数字的边界

- 所有数字都来自同一台笔记本上的一次运行，后端、MySQL、Kafka 都在本机，网络延迟可以忽略。它们只能说明“HTTP 返回不等待订单处理”，不能当作性能基准。
- 后端启动后的第一个 POST 是 129 ms，之后终端脚本测得 13–22 ms。浏览器面板里的耗时从点击开始算，还包含页面自身的开销，截图中最大为 51 ms。
- 3 秒的处理时间是 `sleep` 模拟出来的，真实的扣库存只有几毫秒。

## 14. 复现步骤

需要 Docker Desktop、JDK 21、Maven 3.9、MySQL 8、Node.js、Python 3.9+ 和 pwsh。在工程目录下执行：

```powershell
pwsh scripts/start-kafka.ps1
$env:DB_PASSWORD = '<MySQL root 密码>'      # 或者把密码放进工程上一级的 passwd 文件
python scripts/init-db.py
$env:JAVA_HOME = '<JDK 21 目录>'
pwsh scripts/start-backend.ps1                # 新终端；等日志出现 "Kafka producer ready"
pwsh scripts/start-frontend.ps1               # 再开一个终端
```

浏览器打开 `http://127.0.0.1:5175`，用 `demo / 123456` 登录，在任意一本书的详情页点“立即购买”，观察右下角的面板。在促销书（id 6）的详情页连续点 4 次，就能复现截图 04、05。

重新生成演示材料（需要先 `pip install playwright`）：

```powershell
python scripts/demo-flow.py
python scripts/kafka-evidence.py --backend-log <后端日志>   # 后端要用 LOGGING_FILE_NAME=<后端日志> 启动
```

整理提交目录：

```powershell
```

这个脚本只复制源码、`package-lock.json`、SQL、脚本和 `docs/`，生成 `../private-submission-5`。复制完成后，它会检查目录里没有 `node_modules`、`target`、`dist`、jar、日志或密码文件；如果有，就报错退出。本报告放在工程目录外面，不会被复制进提交目录。

## 15. 已知局限

- 多实例推送。第 8.5 节已经说过，SSE 连接只在单个进程里。一种做法是：消费者处理完后再把结果发到一个 `order-results` topic，每个后端实例用各自独立的消费组订阅它，收到后推给自己持有的连接。也可以用 Redis 的发布订阅代替这个 topic。
- 写库和发消息不是原子的。`submit` 先写排队单再发消息。如果进程恰好在两步之间崩溃，排队单会一直停在 QUEUED。发送失败的情况已经处理了（标记 FAILED 并返回 503），进程崩溃的情况没有处理。彻底的办法是事务性发件箱（outbox）：在同一个事务里写排队单和一条“待发送”记录，由后台任务负责投递。也可以简单些，定时把超过一段时间仍是 QUEUED 的排队单重新投递。本作业没有做。
- 同一用户的订单串行处理。这是按用户分区的设计结果，见第 5.5 节。如果希望同一用户的订单也能并行，可以改成按排队 ID 做 key，代价是失去同一用户内的顺序保证。
- 面板没有显示排队位置。后端可以根据分区的 LAG 和这条消息的 offset 估算前面还有几单，这次没有实现。
- 订单状态止于“待付款”。排队只负责扣库存和建订单，付款流程保持原样。
- SSE 重连有上限。连续 5 次连接都没收到任何事件，前端就放弃，需要用户手动查看订单。
- 数据库长时间不可用时会丢消息。消费者遇到数据库异常时重试 2 次，间隔 1 秒，之后调用恢复回调；回调写不进数据库时只记日志，但位移照样提交，这条消息就丢了，排队单停在 QUEUED 或 PROCESSING。完整的做法是把处理失败的消息转发到死信 topic，等数据库恢复后再处理，同时定时巡检长时间没有结果的排队单。
- 购物车结算在消费时才读取购物车。消息里只带购物车条目 ID，数量和价格是消费者处理时读出来的。排队期间如果用户改了数量，订单会按改后的数量创建。要按提交时的内容下单，应在 `submit` 时读出条目，把书号和数量写进消息。
- 推送在消费线程里写 socket。消费者调用 `emitter.send` 时，如果某个客户端网络极差、发送缓冲区写满，写操作会阻塞，同一分区后面的订单要跟着等。事件很小，实际很难遇到；要彻底避免，可以把推送交给单独的线程池。

## 16. 讲解时可能被问到的问题

**为什么 POST 返回 202，而不是 200 或 201？**
201 表示资源已经创建，而这时订单还没有创建；200 一般表示请求已经处理完。202 的语义正好是“已接受、尚未处理完”，并且用 Location 告诉客户端去哪里查询结果。

**HTTP 线程有没有等待订单处理？**
没有。它只等 broker 的确认，本机上是几毫秒。证据有三个：测试断言 POST 耗时小于处理时间；`demo-flow` 里 202 之后 3 秒才收到结果；截图 02 里订单还在处理时，页面已经切换到了别处。

**为什么不直接在 Controller 里开一个线程去处理？**
那样任务只存在于本进程的内存里，进程一重启就丢了，也没法分散给多台机器处理。消息写进 Kafka 后是持久化的，后端重启后会从上次提交的位移继续消费。每个分区的处理顺序是确定的，消费者的数量也可以独立扩展。

**消息会不会被重复处理，导致重复下单？**
Kafka 只保证至少投递一次，同一条消息可能重复到达。重复的那条在检查排队单状态时会被跳过；订单和排队单在同一个事务里更新，再加上行锁，可以保证不会生成第二个订单。见第 6.6 节。

**库存会不会被扣成负数？**
不会。扣库存用的是带 `stock >= quantity` 条件的 UPDATE，由数据库保证原子性。演示中 5 单抢 3 本，最后成功 3 单，库存为 0。

**为什么 SSE 不用浏览器自带的 EventSource？**
EventSource 不能设置请求头，JWT 只能放进 URL，会被各种日志记录下来。用 fetch 读流可以带请求头，见第 10.1 节。

**SseEmitter 推送用的是哪个线程？**
消费线程。Controller 的请求线程注册完连接、推送当前状态后就返回了；之后的 processing、succeeded 都是 `order-consumer-*` 线程调用 `emitter.send` 写出去的。心跳由 Spring 的调度线程发送。

**用户在订单处理完之后才打开 SSE，会收不到结果吗？**
会收到。连接建立时，服务端先从数据库读当前状态推送一次，已经完成的订单会立即收到最终结果，然后连接关闭。见第 8.3 节。

**单节点 Kafka 为什么要设置那几个 replication factor？**
消费位移等内部 topic 默认要求 3 个副本，只有一个 broker 时无法创建，消费组就用不了。改成 1 之后才能在单节点上正常工作。

**为什么要 3 个分区？**
分区是 Kafka 并行处理的单位。一个消费组里，同一个分区同一时刻只能由一个消费者读取，3 个分区配 3 个消费线程，最多可以同时处理 3 个用户的订单。`demo-flow` 第 5 步展示了两个用户的订单被并行处理。
