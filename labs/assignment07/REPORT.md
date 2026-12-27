> 公开整理版：移除了个人标识、私人会话和本机运行证据。文中实测数字属于原开发记录；当前复现请以 README 和仓库验证说明为准。

# 作业7实现报告：图书详情缓存与接口限流


整理于 2026-11-24。工程位于本报告同级的 `assignment7/` 目录，运行记录和截图保存在工程的 `docs/` 下，记录日期为 2026-10-27。下文的代码路径均相对于工程目录。

目录

1. 题目要求和对应实现
2. 工程结构和主要改动
3. 一次详情查询的过程
4. Redis 配置和缓存数据
5. 空值缓存
6. 并发重建和分布式锁
7. 写入后的缓存失效
8. Sentinel 限流
9. 前端验证页面
10. 配置和运行脚本
11. 自动测试
12. 缓存和事务验证结果
13. JMeter 压测和截图
14. 复现步骤

## 1. 题目要求和对应实现

作业要求在图书详情接口中加入缓存，减少高并发访问对数据库的压力，并限制过于频繁的请求。具体包括四项：

- A. 使用 Redis，实现 Cache-Aside 缓存。
- B. 实现防缓存穿透或防缓存击穿的处理。
- C. 引入 Sentinel 等服务治理组件，配置接口限流规则。
- D. 使用并发压测工具触发限流，观察 HTTP 429 或降级响应。

本次实现使用空值缓存处理穿透，使用 Redis 分布式锁控制缓存重建，并通过 Sentinel 将图书详情接口的每秒请求数（QPS）阈值设为 5。超过阈值的请求返回 HTTP 429。

| 评分项 | 分值 | 对应实现 | 验证材料 |
| --- | --- | --- | --- |
| A. Redis 集成与读写缓存分离 | 1 | `BookDetailCache` 负责读取和重建缓存，`BookRepository` 在写入后删除缓存 | `docs/evidence/cache-verification.json` |
| B. 防穿透或防击穿的底层逻辑 | 1 | 空值缓存、`SET NX PX` 重建锁、Lua 脚本 | `BookDetailCacheIntegrationTest` |
| C. 引入治理组件 | 1 | 引入 `sentinel-core 1.8.8`，通过 `SphU.entry` 申请访问资源 | `pom.xml`、`BookDetailRateLimitFilter` |
| D. 配置接口限流规则 | 1 | 资源名 `book-detail`，QPS 阈值 5，超限立即拒绝 | `BookDetailGovernance`、`BookDetailRateLimitFilterTest` |
| E. 并发压测触发 429 的截图 | 1 | JMeter 20 线程、5 轮请求，并验证等待后恢复 | `docs/screenshots/03` 至 `05`，以及 JMeter 原始结果 |

题目和逐项完成情况分别见[作业7.pdf](../../assignments/assignment07.pdf)与[评分标准完成情况.md](评分标准完成情况.md)。

## 2. 工程结构和主要改动

### 2.1 继续使用作业6的书店系统

工程保留 React 前端、JWT 认证、Kafka 异步下单、SSE 结果推送，以及 Seata AT 分布式事务。业务仍由两个 Java 服务处理：

- 订单/API 服务负责对外接口、用户、购物车、订单和排队单。
- 库存服务保存图书信息和库存，使用独立的 MySQL 数据库。

图书详情缓存放在订单/API 服务中。缓存未命中时，该服务通过 HTTP 调用库存服务查询图书，再将结果写入 Redis。查询数据库并重建缓存的过程称为回源。订单创建时读取图书、校验数量和扣减库存，继续调用库存服务。

### 2.2 主要文件

后端 Java 源码的包路径为 `bookstore-backend/src/main/java/org/sjtu/se/bookstore/`，下表省略这一前缀。

| 文件 | 作用 |
| --- | --- |
| [`cache/BookDetailCache.java`](bookstore-backend/src/main/java/org/sjtu/se/bookstore/cache/BookDetailCache.java) | 读取缓存、缓存空值、获取重建锁、写回结果、删除缓存和统计次数 |
| `cache/CacheUnavailableException.java` | 表示缓存连接失败或重建等待超时 |
| [`governance/BookDetailGovernance.java`](bookstore-backend/src/main/java/org/sjtu/se/bookstore/governance/BookDetailGovernance.java) | 创建 Sentinel 规则，注册限流过滤器 |
| [`governance/BookDetailRateLimitFilter.java`](bookstore-backend/src/main/java/org/sjtu/se/bookstore/governance/BookDetailRateLimitFilter.java) | 匹配详情接口，执行限流，返回 429 |
| `controller/GovernanceController.java` | 提供管理员查看规则和缓存计数的接口 |
| `service/impl/BookServiceImpl.java` | 详情查询调用 `cache.get` |
| [`repository/BookRepository.java`](bookstore-backend/src/main/java/org/sjtu/se/bookstore/repository/BookRepository.java) | 库存 RPC，以及数据库写入后的缓存失效处理 |
| `controller/BookController.java` | 提供详情路径和别名，将缓存异常转换成 503 |
| `config/CorsConfig.java` | 向前端暴露限流响应头 |

前端增加 `src/pages/GovernanceDemoPage.jsx`，并在路由和菜单中加入“缓存与限流验证”。脚本中增加缓存验证、Redis 故障验证、JMeter 压测和截图操作。

### 2.3 本地服务

| 服务 | 地址或端口 | 用途 |
| --- | --- | --- |
| React 前端 | `127.0.0.1:5177` | 书店页面和验证页面 |
| 订单/API 服务 | `127.0.0.1:8088` | HTTP 接口、缓存和限流 |
| 库存服务 | `127.0.0.1:8089` | 图书查询、修改和库存变更 |
| Redis | `127.0.0.1:6387` | 详情缓存和重建锁 |
| Kafka | `localhost:9097` | 异步订单事件 |
| Seata TC | `127.0.0.1:8092` | 协调全局事务 |
| 本地 Seata 控制台 | `127.0.0.1:7092` | 查看 Seata 服务 |
| MySQL | `localhost:3306` | 订单库和库存库 |

两个数据库分别为 `bookstore_assignment7_order` 和 `bookstore_assignment7_inventory`，初始化文件是 `database/order.sql`、`database/inventory.sql`。

## 3. 一次详情查询的过程

以 `GET /api/v1/books/19` 为例，请求经过以下步骤：

```text
浏览器携带 JWT
  → JWT 过滤器检查身份
  → Sentinel 检查 book-detail 的访问配额
      ├─ 超限：返回 429
      └─ 通过：BookController → BookServiceImpl → BookDetailCache
                  ├─ 命中图书 JSON：返回 200
                  ├─ 命中空值标记：返回 404
                  └─ 未命中：申请 Redis 重建锁
                              ├─ 获得锁：再次查缓存
                              │           → 库存 RPC → MySQL
                              │           → 写回缓存 → 返回结果
                              └─ 未获得锁：等待后重新读取缓存
```

Sentinel 在缓存之前执行，所以命中缓存的请求也要经过限流。被拒绝的请求会在过滤器中结束。

`BookServiceImpl` 中的详情查询调用缓存类：

```java
@Override
public Optional<Book> getBookById(Long id) {
    return cache.get(id, () -> bookRepository.findById(id));
}
```

第二个参数是查询函数。`BookDetailCache` 需要重建缓存时才调用它。`BookRepository.findById` 通过 `RestClient` 请求库存服务的 `/internal/books/{id}`，由库存服务执行 MySQL 查询。

`BookController` 将查询到的 `Book` 转成 `BookResponse`，返回 200；得到 `Optional.empty()` 时返回 404。前端继续使用原有的图书详情数据格式。

## 4. Redis 配置和缓存数据

### 4.1 Redis 启动配置

[`docker-compose.yml`](docker-compose.yml) 使用 `redis:7.4-alpine`：

```yaml
redis:
  image: redis:7.4-alpine
  container_name: bookstore-assignment7-redis
  ports:
    - "127.0.0.1:6387:6379"
  command: ["redis-server", "--maxmemory", "128mb", "--maxmemory-policy", "allkeys-lru"]
```

宿主机通过 6387 端口访问容器内的 6379。Redis 内存上限为 128 MB，达到上限后按 `allkeys-lru` 策略淘汰键。健康检查执行 `redis-cli ping`。

后端引入 `spring-boot-starter-data-redis`，使用 `StringRedisTemplate` 读写字符串。图书对象通过 Jackson 序列化成 JSON。

### 4.2 缓存键和值

图书 ID 为 19 时，两个 Redis 键分别是：

```text
详情缓存：a7:book:{19}
重建锁：  a7:book:{19}:lock
```

两者使用相同的 `{19}` 部分作为 Redis hash tag，使详情键和锁键落在同一个哈希槽中，便于 Lua 脚本同时操作。

缓存中保存图书 ID、书名、作者、价格、库存等字段。一次实际读取的部分内容如下：

```json
{
  "id": 19,
  "title": "【作业7缓存验证临时书】",
  "author": "assignment7-cache-verification",
  "price": 10.0,
  "stock": 20
}
```

### 4.3 过期时间

缓存数据和重建锁都设置了过期时间（TTL）：

| 数据 | 默认过期时间 | 代码中的处理 |
| --- | --- | --- |
| 图书 JSON | 60 秒加随机的 0～20 秒 | `ttlSeconds + ThreadLocalRandom.current().nextLong(21)` |
| 不存在的图书 | 15 秒 | 使用 `nullTtlSeconds` |
| 重建锁 | 15000 ms | 获取锁时同时设置租期 |

图书缓存的实际 TTL 为 60～80 秒。增加随机时间，可以分散同一批缓存的过期时刻，减少集中重建带来的数据库访问。

## 5. 空值缓存

### 5.1 不存在的图书也保存查询结果

反复查询不存在的图书时，如果空结果没有被缓存，每次请求都会访问数据库。这就是缓存穿透。

本次实现将“不存在”保存为 Redis 字符串 `null`，有效期为 15 秒。相同 ID 在这段时间内再次被查询时，缓存直接返回空结果，详情接口随之返回 404。

代码通过以下三种状态区分读取结果：

| Redis 读取结果 | 含义 | 后续操作 |
| --- | --- | --- |
| Java `null` | 缓存键不存在 | 申请锁，准备重建 |
| 字符串 `"null"` | 已经确认图书不存在 | 返回 `Optional.empty()` |
| 图书 JSON 字符串 | 已经缓存图书 | 反序列化并返回 |

### 5.2 生成空值缓存

回源查询返回 `Optional.empty()` 时，缓存类选择空值标记和较短的 TTL：

```java
if (value.isPresent()) {
    json = mapper.writeValueAsString(value.get());
    ttl = ttlSeconds + ThreadLocalRandom.current().nextLong(21);
} else {
    json = NULL_VALUE;
    ttl = nullTtlSeconds;
}
```

`BookRepository.findById` 将库存服务的 404 转成 `Optional.empty()`。RPC 调用异常会继续抛出，重建方法退出时释放锁。

### 5.3 空值过期后的处理

空值缓存过期后，下一次请求会重新查询库存服务。管理员创建或修改图书时，也会删除对应 ID 的缓存，使后续查询能读到新数据。

测试 `negativeCacheStopsPenetrationThenExpires` 将空值 TTL 设为 1 秒：先连续读取不存在的 ID 10 次，确认查询函数只执行 1 次；等待 1.1 秒后再次查询，能读到新提供的图书数据。

## 6. 并发重建和分布式锁

### 6.1 缓存失效时怎样分配重建任务

热门图书的缓存过期时，多个请求可能同时读到“缓存不存在”。`BookDetailCache.get` 使用该图书对应的 Redis 锁，让获得锁的请求负责查询和回填，其余请求等待缓存结果。

获取锁的代码为：

```java
String owner = UUID.randomUUID().toString();
Boolean acquired = redis.opsForValue().setIfAbsent(
        lock, owner, Duration.ofMillis(lockMs));
```

对应的 Redis 命令是：

```text
SET a7:book:{19}:lock <随机 UUID> NX PX 15000
```

`NX` 表示键不存在时才写入，`PX 15000` 设置 15 秒租期。写入令牌和设置过期时间由同一条命令完成。每次获取锁使用新的 UUID，后续写回和释放操作都检查这个令牌。

锁保存在 Redis 中，使用同一个 Redis 的缓存客户端会竞争同一把锁。测试中用两个独立 Redis 连接同时访问同一本书，验证了这一点。

### 6.2 获得锁后再次检查缓存

获得锁后，代码先重新读取缓存：

```java
cached = redis.opsForValue().get(key);
if (cached != null) {
    return decode(cached);
}
```

从第一次读取缓存到获得锁之间，其他请求可能已经完成重建。再次检查可以直接使用刚写入的结果，减少一次重复查询。

缓存仍为空时，才执行传入的 `loader`，通过库存 RPC 查询 MySQL，再准备写入图书 JSON 或空值标记。

### 6.3 等待和超时

未获得锁的请求每隔 25 ms 重新尝试读取缓存、申请锁。循环设置 2 秒的重试期限，超时后抛出 `CacheUnavailableException`，由 Controller 返回 503 和 `Retry-After: 1`。

等待期间，请求继续通过缓存获取结果。这样，热点缓存过期时的并发访问可以集中等待一次重建，减少同时发往库存服务的查询。

### 6.4 用 Lua 释放自己的锁

锁有租期，原持有者执行结束时，这个锁可能已经过期并被其他请求重新获得。释放操作需要先核对 UUID：

```lua
if redis.call('get', KEYS[1]) == ARGV[1] then
  return redis.call('del', KEYS[1])
end
return 0
```

Lua 脚本把比较和删除放在一次原子操作中。当前锁中的令牌与自己的令牌一致时，才删除锁。释放代码放在 `finally` 中，查询成功、查询异常和提前返回都会执行。

### 6.5 写回缓存也检查令牌

写回缓存使用另一个 Lua 脚本：

```lua
if redis.call('get', KEYS[2]) == ARGV[1] then
  redis.call('psetex', KEYS[1], ARGV[3], ARGV[2])
  return 1
end
return 0
```

其中 `KEYS[1]` 是详情键，`KEYS[2]` 是锁键，三个参数分别为 UUID、JSON 和过期毫秒数。脚本确认请求仍持有锁后，才写入缓存并设置 TTL。

这个检查还用于处理读写并发。删除缓存时会一并删除锁，使正在重建的旧查询失去写回资格。执行过程如下：

```text
请求 A：获得重建锁，开始查询旧数据
管理员：修改数据库，删除详情键和锁键
请求 A：尝试写回，发现锁令牌已经失效
请求 A：丢弃这次查询结果，重新进入读取循环
请求 A：查询并返回更新后的数据
```

`loadAndPublish` 用 Java `null` 表示本次重建结果作废，外层循环会重试；图书不存在仍用 `Optional.empty()` 表示。测试 `concurrentWriteFencesObsoleteRebuild` 验证了旧结果被丢弃、重新查询后返回更新数据的过程。

## 7. 写入后的缓存失效

### 7.1 管理员修改图书

Cache-Aside 的写入顺序为：先写数据库，成功后删除对应缓存，后续读取再重建。

管理员新增、修改图书都经过 `BookRepository.save`：

```java
public Book save(Book book) {
    Book saved = client.post().body(book).retrieve().body(Book.class);
    cache.evictAfterWrite(saved.getId());
    return saved;
}
```

删除图书也采用相同顺序：库存服务删除成功后，再调用 `cache.evictAfterWrite(id)`。

实际删除缓存的代码同时处理详情键和锁键：

```java
public void evict(long id) {
    redis.delete(List.of(key(id), lockKey(id)));
    evictions.increment();
}
```

详情键删除后，下一次读取会获取新数据；锁键删除后，正在执行的旧重建会在写回检查中失败。

### 7.2 订单扣减和取消回补

下单会修改库存，取消订单会回补库存。这两条路径使用 Seata 全局事务，缓存失效也要跟随全局事务的完成时机。

`BookRepository.changeStock` 在发起库存 RPC 前注册钩子：

```java
TransactionHookManager.registerHook(new TransactionHookAdapter() {
    @Override
    public void afterCompletion() {
        cache.evictAfterWrite(id);
    }
});
```

Seata 全局事务提交或回滚后，`afterCompletion` 删除相应图书缓存。下一次详情查询会重新读取事务结束后的库存。

例如，库存从 8 扣到 5 后，订单入库发生异常。Seata 回滚将库存恢复为 8，完成钩子删除缓存，随后详情查询重新读到 8。正常下单和取消订单也通过这个钩子更新展示结果。

详情缓存采用最终一致性。全局事务执行期间，页面可能读到旧库存，也可能缓存库存分支本地提交后的中间值；全局事务结束后再删除这些缓存。订单校验通过 `BookRepository.findById` 查询库存服务，扣库存使用数据库条件更新：

```sql
UPDATE books SET stock = stock - ? WHERE id = ? AND stock >= ?;
```

库存不足时影响行数为 0，订单处理据此返回失败。

### 7.3 缓存访问失败的处理

`evictAfterWrite` 捕获 Redis 访问异常，记录 `CACHE_EVICTION_FAILED` 日志。此时数据库写入已经提交，业务操作继续返回成功。缓存中的旧值随 TTL 到期后失效，图书 JSON 的默认 TTL 上限为 80 秒。

详情查询连接 Redis 失败时，缓存类将异常转换成 `CacheUnavailableException`，由接口返回 503。

## 8. Sentinel 限流

### 8.1 规则定义

后端引入 `com.alibaba.csp:sentinel-core:1.8.8`。`BookDetailGovernance` 在启动时创建并加载规则：

```java
FlowRule rule = new FlowRule("book-detail");
rule.setGrade(RuleConstant.FLOW_GRADE_QPS);
rule.setCount(qps);
rule.setLimitApp(RuleConstant.LIMIT_APP_DEFAULT);
rule.setControlBehavior(RuleConstant.CONTROL_BEHAVIOR_DEFAULT);
FlowRuleManager.loadRules(List.of(rule));
```

| 配置 | 值 | 含义 |
| --- | --- | --- |
| 资源名 | `book-detail` | 所有详情请求共用这个资源 |
| 统计类型 | `FLOW_GRADE_QPS` | 按请求速率控制访问 |
| 阈值 | 默认 5 | 通过 `BOOK_DETAIL_QPS` 配置 |
| 调用来源 | `default` | 所有调用来源共用配额 |
| 控制方式 | `CONTROL_BEHAVIOR_DEFAULT` | 超过阈值立即拒绝 |

规则由当前应用进程的 `FlowRuleManager` 保存，同一后端实例内的用户和图书 ID 共享这一配额。

### 8.2 匹配路径和过滤器顺序

`BookDetailRateLimitFilter` 处理以下四个 GET 路径：

```text
/api/v1/books/{id}
/api/books/{id}
/api/v1/book/{id}
/api/book/{id}
```

这些路径统一申请 `book-detail` 资源。过滤器会跳过列表查询、管理员修改和订单接口。

过滤器执行顺序为：

```text
CORS（最高优先级）
  → JWT 认证（最高优先级 + 10）
  → Sentinel 限流（最高优先级 + 20）
  → Controller
```

JWT 认证失败的请求先返回 401，通过认证的详情请求再进入限流检查。

### 8.3 申请和释放 Sentinel 资源

过滤器调用 `SphU.entry` 申请资源。被 Sentinel 拒绝时会抛出 `BlockException`，代码将这次请求转换为 429；申请成功后，继续执行 Controller 和缓存查询。

```java
admission.lock();
try {
    entry = SphU.entry(BookDetailGovernance.RESOURCE, EntryType.IN);
} catch (BlockException blocked) {
    // entry 保持 null，后续返回 429
} finally {
    admission.unlock();
}
```

Sentinel 的阈值检查与通过数累加分为两步，并发请求可能在计数更新前同时通过检查。原先的并发验证中，20 个请求同时到达时曾出现一次通过 6～10 个的情况。因此，代码在 `SphU.entry` 外增加一把 `ReentrantLock`，让这些调用依次执行，后一个请求可以读到前一次更新后的计数。

锁在申请结束后立即释放。库存 RPC、缓存读取和响应写入都在锁外执行，已通过的请求可以继续并发处理。

正常请求结束时，用 `finally` 释放 Sentinel 资源：

```java
try {
    chain.doFilter(request, response);
} finally {
    entry.exit();
}
```

### 8.4 超限响应

超过阈值时返回：

```http
HTTP/1.1 429
Content-Type: application/json;charset=UTF-8
Retry-After: 1
X-RateLimit-Limit: 5

{"success":false,"code":"RATE_LIMITED","message":"图书详情访问过于频繁，请在 1 秒后重试","resource":"book-detail","limit":5}
```

`Retry-After` 提示客户端等待后重试，`X-RateLimit-Limit` 给出当前阈值。`CorsConfig` 将这两个响应头加入 `exposedHeaders`，前端可以通过 `response.headers.get` 读取。

### 8.5 管理员查看规则和缓存计数

管理员接口 `GET /api/admin/governance` 返回当前资源名、规则、实例范围和缓存统计。普通用户访问该接口返回 403。

缓存计数由 `LongAdder` 保存，含义如下：

| 字段 | 统计内容 |
| --- | --- |
| `hits` | 命中图书 JSON 的次数 |
| `nullHits` | 命中空值标记的次数 |
| `loads` | 调用回源函数的次数 |
| `lockWaits` | 进入等待重试的次数 |
| `evictions` | 成功执行缓存删除的次数 |

验证脚本在操作前后分别读取这些计数，再计算增量。例如，三次相同的详情查询使 `loads` 增加 1、`hits` 增加 2，就能看到首次回源和后两次缓存命中的结果。

## 9. 前端验证页面

新增页面为 [`GovernanceDemoPage.jsx`](bookstore-frontend/src/pages/GovernanceDemoPage.jsx)，路由是 `/governance`，菜单名称为“缓存与限流验证”。登录后可以直接进入。

页面默认查询图书 ID 1，并发数为 20。点击“发起并发压测”后，使用 `Promise.all` 同时发起多次 `fetch`，每次请求都携带当前登录用户的 JWT。

每条结果保存以下信息：

- 请求编号和 URL；
- HTTP 状态码；
- 从发起请求到读完响应的耗时；
- `Retry-After` 和 `X-RateLimit-Limit`；
- 响应体原文。

页面统计总请求数、200 数量、429 数量和其他响应数量。请求结束后优先选中一条 429 结果，展示原始响应；点击表格中的其他行可以切换查看。

“单次查询 / 验证恢复”按钮发起一次相同的详情查询。并发请求结束后等待至少一秒，再点击该按钮，可以观察接口恢复为 200。两次操作的结果分别见第 13 节截图。

## 10. 配置和运行脚本

### 10.1 缓存和限流配置

配置位于 [`application.properties`](bookstore-backend/src/main/resources/application.properties)。

| 配置项 | 默认值 | 环境变量 |
| --- | --- | --- |
| `spring.data.redis.host` | `127.0.0.1` | `REDIS_HOST` |
| `spring.data.redis.port` | `6387` | `REDIS_PORT` |
| `spring.data.redis.password` | 空 | `REDIS_PASSWORD` |
| `spring.data.redis.timeout` | `500ms` | — |
| `spring.data.redis.connect-timeout` | `500ms` | — |
| `bookstore.cache.ttl-seconds` | `60` | `BOOK_CACHE_TTL_SECONDS` |
| `bookstore.cache.null-ttl-seconds` | `15` | `BOOK_CACHE_NULL_TTL_SECONDS` |
| `bookstore.cache.lock-ms` | `15000` | — |
| `bookstore.cache.wait-ms` | `2000` | — |
| `bookstore.governance.book-detail-qps` | `5` | `BOOK_DETAIL_QPS` |

缓存 TTL、锁租期、重试期限和 QPS 都会检查是否为正数，配置无效时启动失败。

### 10.2 脚本用途

| 脚本 | 用途 |
| --- | --- |
| `common.ps1` | 检查 JDK 21，读取数据库密码，准备 JWT 密钥和服务间令牌 |
| `init-db.py` | 初始化订单库、库存库；已有数据表时终止初始化 |
| `start-infrastructure.ps1` | 启动本项目的 Redis 和 Kafka，可选启动 Docker Seata |
| `prepare-seata.py` / `start-seata.ps1` | 准备并启动本地 Seata TC |
| `start-inventory.ps1` / `start-backend.ps1` | 启动库存服务和订单/API 服务 |
| `start-frontend.ps1` | 安装前端依赖并启动 Vite |
| `test-backend.ps1` | 运行两个 Java 模块的测试 |
| `verify-cache.py` | 检查缓存读写、空值、接口别名、限流恢复和权限 |
| `verify-distributed.py` | 验证分布式订单，并检查事务结束后的详情库存 |
| `verify-redis-outage.py` | 暂停 Redis，检查 503 和回源计数，再恢复服务 |
| `prepare-jmeter.py` / `run-jmeter.ps1` | 准备 JMeter，运行命令行或 GUI 压测 |
| `summarize-jmeter.py` | 检查 JMeter 原始结果并生成摘要 |
| `capture-evidence.py` | 操作书店前端，保存并发限流和恢复截图 |

JWT 密钥和内部调用令牌保存在 `%LOCALAPPDATA%/BookstoreAssignment7/`，两个 Java 服务通过启动脚本读取同一份内部令牌。数据库密码从 `DB_PASSWORD` 或工程上一级的 `passwd` 文件读取。

Seata 和 JMeter 的下载、解压目录为工程上一级的 `.work/`，源码目录中保留相应的准备与运行脚本。

## 11. 自动测试

### 11.1 测试组成

`test-results.txt`（请在本机重新运行验证脚本生成） 记录了 2026-10-27 在 JDK 21 下的测试结果：两个 Java 模块共 23 项测试全部通过，失败、错误和跳过数量均为 0。

| 模块 | 测试类 | 数量 |
| --- | --- | --- |
| 订单/API 服务 | `BookDetailCacheIntegrationTest` | 6 |
| 订单/API 服务 | `BookDetailRateLimitFilterTest` | 5 |
| 订单/API 服务 | `JwtServiceTest` | 4 |
| 订单/API 服务 | `OrderServiceImplTest` | 2 |
| 订单/API 服务 | `UserServiceImplTest` | 3 |
| 库存服务 | `InternalRpcFilterTest` | 3 |
| 合计 | | 23 |

### 11.2 Redis 集成测试

[`BookDetailCacheIntegrationTest`](bookstore-backend/src/test/java/org/sjtu/se/bookstore/cache/BookDetailCacheIntegrationTest.java) 连接本地真实 Redis，并创建两个独立的 Lettuce 连接。回源函数由测试提供，通过计数器和等待信号检查缓存类的行为。

| 测试方法 | 检查内容 |
| --- | --- |
| `cacheHitSkipsLoaderAndHasExpiry` | 首次读取填入缓存，另一个客户端再次读取时命中，缓存键带有 TTL |
| `negativeCacheStopsPenetrationThenExpires` | 不存在的 ID 连续访问 10 次，回源 1 次；空值过期后重新查询 |
| `thirtyConcurrentMissesAcrossClientsLoadOnce` | 30 个并发请求通过两个客户端查询同一本尚未缓存的图书，回源 1 次，最终锁被释放 |
| `concurrentWriteFencesObsoleteRebuild` | 重建期间删除缓存和锁，旧查询结果被丢弃，调用方得到更新后的数据 |
| `loaderFailureDoesNotCreateNegativeCacheAndReleasesLock` | 回源抛出异常后，详情键和锁键均为空 |
| `timedOutWaiterDoesNotQueryDatabaseOrUnlockAnotherOwner` | 等待超时返回缓存异常，回源函数未执行，原有锁令牌保持不变 |

30 并发测试使用虚拟线程和 `CountDownLatch` 同时启动请求，并在回源函数中等待 150 ms，使其他请求有机会进入锁等待过程。最终所有调用都得到相同图书，回源计数为 1。

### 11.3 Sentinel 测试

[`BookDetailRateLimitFilterTest`](bookstore-backend/src/test/java/org/sjtu/se/bookstore/governance/BookDetailRateLimitFilterTest.java) 使用真实的 `FlowRuleManager` 和 `SphU`，HTTP 请求和响应使用 Spring 的 Mock 对象。

| 测试方法 | 检查内容 |
| --- | --- |
| `loadsQpsRuleOfFiveForBookDetail` | 资源名、QPS 类型、阈值 5 和快速拒绝配置正确 |
| `burstOfTwentyAcrossAliasesLetsFiveThroughAndRejectsTheRestWith429` | 连续发送 20 个混用四种路径的请求，5 个通过、15 个返回 429，并检查响应头和 JSON |
| `simultaneousBurstStillAdmitsAtMostFive` | 每轮启动 20 个线程同时请求，共执行 5 轮，每轮通过 5 个 |
| `quotaRecoversAfterTheOneSecondWindow` | 触发限流后等待 1.1 秒，请求恢复成功 |
| `otherEndpointsAreNotLimitedEvenWhenDetailQuotaIsExhausted` | 详情配额耗尽后，列表、管理和订单路径仍通过该过滤器 |

每个测试开始前等待 1.1 秒，使上一轮访问的统计窗口结束。

## 12. 缓存和事务验证结果

### 12.1 连续读取与空值命中

`cache-verification.json`（请在本机重新运行验证脚本生成） 保存了真实 HTTP 请求和 Redis 检查结果。验证脚本先创建临时图书，再读取管理员统计接口和 Redis 数据。

| 操作 | 计数变化或结果 |
| --- | --- |
| 连续读取同一本图书 3 次 | `loads` 从 0 增至 1，`hits` 从 0 增至 2 |
| 读取 Redis 中的图书缓存 | 保存了图书 JSON，剩余 TTL 为 69 秒 |
| 连续查询不存在的 ID 3 次 | `loads` 从 1 增至 2，`nullHits` 从 0 增至 2，接口均返回 404 |
| 读取空值缓存 | 值为 `null`，剩余 TTL 为 14 秒 |
| 管理员修改书名和库存 | 详情键被删除，下一次读取得到书名“【更新后】”和库存 17 |
| 管理员删除图书 | 详情键被删除，下一次读取返回 404 |

### 12.2 四种详情路径共用限流配额

脚本将 20 个并发请求分配到四种详情路径，记录到 5 个 200、15 个 429。429 样本包含 `RATE_LIMITED`、`Retry-After: 1` 和 `X-RateLimit-Limit: 5`。

随后查询图书列表成功；等待 1.3 秒后，详情接口恢复为 200。脚本同时检查了无 JWT 查询详情返回 401、普通用户访问治理信息接口返回 403。

### 12.3 分布式事务与缓存

[`verify-distributed.py`](scripts/verify-distributed.py) 在订单处理前先读取详情，将库存放入缓存；处理完成后再次查询详情，断言展示库存等于 MySQL 中的库存。

`distributed-verification.txt`（请在本机重新运行验证脚本生成） 中的主要结果如下：

| 场景 | 库存变化 | 订单结果 |
| --- | --- | --- |
| 正常购买 2 本 | 10 → 8 | 成功，生成 1 条订单明细 |
| 扣减 3 本后模拟订单入库异常 | 8 → 5 → 8 | 失败，原有订单明细数保持为 1 |
| 库存不足 | 8 → 8 | 失败，提示“书籍库存不足” |
| 购物车结算时模拟异常 | 10 → 8 → 10 | 失败，未留下该次订单明细 |
| 购物车正常购买 2 本 | 10 → 8 | 成功，生成 1 条订单明细 |
| 库存为 2 时并发下 4 单 | 2 → 0 | 2 单成功、2 单失败 |

取消订单验证中，库存恢复到 10；再次尝试取消后库存仍为 10。脚本还检查了延迟订阅 SSE、用户归属、数量校验，以及异常后没有孤立订单。

验证结束后，脚本清理本次创建的临时图书和相关订单。

### 12.4 Redis 停止和恢复

`redis-outage.json`（请在本机重新运行验证脚本生成） 记录了 Redis 故障验证：

| 检查项 | 结果 |
| --- | --- |
| 停止前回源计数 | 5 |
| Redis 停止期间的详情响应 | 503，提示“缓存服务暂不可用，请稍后重试” |
| 故障期间回源计数 | 仍为 5 |
| 恢复 Redis 后再次查询 | 200 |

`verify-redis-outage.py` 在 `finally` 中重新启动 Redis，再等待 `PING` 成功并验证详情请求恢复。

## 13. JMeter 压测和截图

### 13.1 压测计划

压测工具为 Apache JMeter 5.6.3，计划文件是 [`scripts/jmeter/book-detail.jmx`](scripts/jmeter/book-detail.jmx)。执行过程分为三步：

1. `Authenticate once`：登录一次，取得 JWT，通过 JMeter 属性共享给后续线程。
2. `Concurrent readers`：启动 20 个线程，循环 5 轮。每轮通过 Synchronizing Timer 等待 20 个线程到齐，再同时请求详情；一轮结束后暂停 1000 ms。
3. `Recovery after window`：等待 1500 ms，再发送一次详情请求，检查限流结束后的访问。

压测目标为 `GET /api/v1/books/1`，登录请求和恢复请求分别记录。计划包含 `View Results Tree` 和 `Summary Report` 两个监听器。

### 13.2 两次运行结果

工程保存了命令行和 GUI 两次运行的原始结果：

| 运行方式 | 结果目录 | 压测请求数 | 200 | 429 | 恢复请求 |
| --- | --- | --- | --- | --- | --- |
| 命令行 | `jmeter-20261027-171640` | 100 | 25 | 75 | 200 |
| GUI | `jmeter-20261027-171653` | 100 | 25 | 75 | 200 |

两次运行的每轮结果均为：

| 轮次 | 并发请求数 | 200 | 429 |
| --- | --- | --- | --- |
| 1 | 20 | 5 | 15 |
| 2 | 20 | 5 | 15 |
| 3 | 20 | 5 | 15 |
| 4 | 20 | 5 | 15 |
| 5 | 20 | 5 | 15 |
| 合计 | 100 | 25 | 75 |

运行摘要分别见命令行 summary.json（请在本机重新运行验证脚本生成）和GUI summary.json（请在本机重新运行验证脚本生成）。响应头和 429 响应体保存在各目录的 `responses.xml` 中，命令行运行还保存了 `results.csv`。

### 13.3 结果检查脚本

`summarize-jmeter.py` 读取 JMeter 生成的 `responses.xml`，按请求时间将压测样本分成 5 轮，并检查：

- 共 100 个压测请求，每轮 20 个；
- 压测响应只包含 200 和 429，两种状态均出现；
- 每轮通过数量在 1～5 之间；
- 恢复请求返回 200；
- 抽取的 429 样本包含 `RATE_LIMITED` 和 `Retry-After: 1`。

检查通过后生成 `summary.json`。任一断言失败，运行脚本会报告压测结果未满足要求。

### 13.4 JMeter 窗口截图

图 1 为“查看结果树”，选中的请求显示 `Response code:429`。左侧可看到通过和被拒绝的请求。

（图1：JMeter 结果树中的 429 响应；运行证据不随公开仓库提供）

图 2 显示同一请求的响应体，包含限流提示、阈值 5、资源名和 `RATE_LIMITED`。

（图2：JMeter 中的限流响应体；运行证据不随公开仓库提供）

图 3 为汇总报告。`Book detail burst` 共 100 个样本，异常率为 75%，对应 75 个 HTTP 429；`Recovery detail` 的异常率为 0%。JMeter 将 429 计入错误，图中的统计反映了本次触发限流的数量。

（图3：JMeter 汇总报告；运行证据不随公开仓库提供）

汇总报告还包括 1 次登录和 1 次恢复查询，因此总样本数为 102，总体异常率为 `75 / 102 ≈ 73.53%`。

### 13.5 浏览器中的限流和恢复

图 4 为前端验证页面的一次 20 并发请求：5 个 200、15 个 429，页面展示了一条 429 的原始响应。

（图4：浏览器同时发起 20 个详情请求；运行证据不随公开仓库提供）

图 5 为等待后发起的单次查询，接口返回 200，并显示图书详情 JSON。

（图5：等待后详情查询恢复成功；运行证据不随公开仓库提供）

## 14. 复现步骤

### 14.1 环境准备

需要 JDK 21、Maven 3.9、Node.js/npm、Python 3.12+、MySQL 8、Docker Desktop 和 PowerShell。`mysql` 命令需加入 PATH，浏览器截图脚本使用本机 Edge。

以下命令均在 `homework/assignment7/assignment7/` 目录执行。各 Java 服务终端分别设置 `JAVA_HOME` 和 `DB_PASSWORD`。

### 14.2 初始化和基础服务

```powershell
$env:JAVA_HOME = '<JDK 21 目录>'
$env:DB_PASSWORD = '<MySQL 密码>'

# 首次运行时初始化两个数据库
python scripts/init-db.py

# 启动 Kafka 和 Redis
./scripts/start-infrastructure.ps1
docker compose ps

# 准备并启动本地 Seata
python scripts/prepare-seata.py
./scripts/start-seata.ps1
```

已有数据表时，初始化脚本会终止执行。Kafka 和 Redis 显示 healthy、Seata 日志出现 `service listen port: 8092` 后，再启动业务服务。

### 14.3 启动业务服务和前端

新开终端启动库存服务：

```powershell
$env:JAVA_HOME = '<JDK 21 目录>'
$env:DB_PASSWORD = '<MySQL 密码>'
./scripts/start-inventory.ps1
```

再开终端启动订单/API 服务：

```powershell
$env:JAVA_HOME = '<JDK 21 目录>'
$env:DB_PASSWORD = '<MySQL 密码>'

# 分布式事务异常验证使用这个开关
$env:DEMO_FAILURE_ENABLED = 'true'
./scripts/start-backend.ps1
```

前端在另一个终端启动：

```powershell
./scripts/start-frontend.ps1
```

访问 `http://127.0.0.1:5177`。普通用户为 `demo / 123456`，管理员为 `admin / admin123`。登录后打开“缓存与限流验证”，发起 20 个并发请求，再等待至少一秒执行单次查询。

### 14.4 运行测试和接口验证

在设置好 JDK、数据库密码的终端中依次执行：

```powershell
./scripts/test-backend.ps1 -WithRedis
python scripts/verify-cache.py
python scripts/verify-distributed.py
python scripts/verify-redis-outage.py
```

`-WithRedis` 会启用 6 项 Redis 集成测试。接口验证和压测按顺序执行，以便每项检查单独使用详情接口的限流配额。

### 14.5 运行 JMeter 和生成截图

```powershell
python scripts/prepare-jmeter.py
./scripts/run-jmeter.ps1
./scripts/run-jmeter.ps1 -Gui
```

命令行运行生成 CSV、XML 和摘要；GUI 运行会打开 JMeter，执行同一计划并保存结果树、响应体、汇总报告截图。每次运行创建新的 `docs/evidence/jmeter-时间/` 目录。

重新生成浏览器截图：

```powershell
python -m pip install -r scripts/requirements-evidence.txt
```

前端生产构建命令：

```powershell
Push-Location bookstore-frontend
npm ci --no-audit --no-fund
npm run build
Pop-Location
```

提交材料包括源码、SQL、脚本、文档和实验截图。本报告位于工程目录外，整理提交文件时需一并放入。题目要求排除第三方 Jar 包；Seata、JMeter 运行目录以及 `target/`、`node_modules/`、`dist/` 等依赖和构建产物留在本地。
