# 统计报表生成全流程说明

本文说明当前项目中统计报表从前端筛选、发送请求，到后端聚合订单数据，再返回前端表格展示的完整链路。说明均基于当前真实代码。

## 1. 统计报表包含哪些功能

当前项目有两类统计报表。

管理员统计页：

```text
路由：/admin/stats
页面：bookstore-frontend/src/pages/AdminStatsPage.jsx
```

包含：

- 热销榜：统计指定时间范围内每本书的销量和销售额。
- 消费榜：统计指定时间范围内每个用户的购书总数和累计消费金额。

顾客统计页：

```text
路由：/stats
页面：bookstore-frontend/src/pages/CustomerStatsPage.jsx
```

包含：

- 当前顾客在指定时间范围内每本书购买了多少本。
- 当前顾客购书总本数。
- 当前顾客购书总金额。

统计数据不是单独保存到一张报表表中，而是实时从订单表和订单明细表聚合出来。

## 2. 涉及的数据表

统计主要依赖两张表：

```text
orders
order_items
```

`orders` 保存订单主信息：

```text
id
order_no
user_id
status
total_amount
created_at
```

其中统计会用到：

- `user_id`：区分订单属于哪个用户。
- `status`：排除已取消订单。
- `created_at`：按时间范围过滤。

`order_items` 保存订单明细：

```text
id
order_id
book_id
title
author
unit_price
quantity
subtotal
```

其中统计会用到：

- `order_id`：关联订单主表。
- `book_id`、`title`、`author`：按书聚合。
- `quantity`：统计销量或购书本数。
- `subtotal`：统计销售额或消费金额。

`order_items` 中保存了下单时的书名、作者、单价和小计，因此即使之后图书信息被修改，历史订单统计仍以当时订单明细为准。

## 3. 前端入口

### 3.1 管理员统计页

管理员访问：

```text
/admin/stats
```

路由定义在：

```text
bookstore-frontend/src/App.jsx
```

对应页面是：

```text
bookstore-frontend/src/pages/AdminStatsPage.jsx
```

该页面由 `RequireAuth` 和 `RequireRole role="ADMIN"` 保护，所以只有登录且角色为管理员的用户能进入。

页面内部维护两个状态：

```js
const [bookStats, setBookStats] = useState([])
const [userStats, setUserStats] = useState([])
```

分别对应热销榜和消费榜。

页面加载时执行：

```js
useEffect(() => {
  loadStats()
}, [])
```

也就是说，进入页面后会默认加载一次不带时间范围的全量统计。

用户也可以通过：

```jsx
<DatePicker.RangePicker />
```

选择时间范围，然后点击“统计”按钮触发 `loadStats(values)`。

### 3.2 顾客统计页

顾客访问：

```text
/stats
```

对应页面：

```text
bookstore-frontend/src/pages/CustomerStatsPage.jsx
```

页面先通过：

```js
const currentUser = getCurrentUser()
```

从前端本地登录态中读取当前用户，然后用当前用户的 `id` 请求个人统计。

页面维护：

```js
const [stats, setStats] = useState([])
```

并通过 `useMemo` 从后端返回的每本书统计中汇总总本数和总金额：

```js
const summary = useMemo(() => ({
  quantity: stats.reduce((sum, item) => sum + item.quantity, 0),
  amount: stats.reduce((sum, item) => sum + item.amount, 0),
}), [stats])
```

所以顾客页面顶部的“购书总本数”和“购书总金额”不是后端单独返回的字段，而是前端根据每本书统计结果计算出来的。

## 4. 前端如何构造查询参数

统计接口封装在：

```text
bookstore-frontend/src/services/statsService.js
```

时间范围由 `buildStatsQuery(filters)` 转成 URL 查询参数：

```js
function buildStatsQuery(filters = {}) {
  const params = new URLSearchParams()
  if (filters.startAt) {
    params.set('startAt', filters.startAt)
  }
  if (filters.endAt) {
    params.set('endAt', filters.endAt)
  }
  const query = params.toString()
  return query ? `?${query}` : ''
}
```

如果没有选择时间范围，请求路径不带查询参数：

```http
GET /api/v1/admin/stats/books
```

如果选择了时间范围，会变成：

```http
GET /api/v1/admin/stats/books?startAt=2026-07-01T00:00:00&endAt=2026-07-31T23:59:59
```

时间格式来自页面中对 Ant Design 日期对象的格式化：

```js
range[0]?.startOf('day').format('YYYY-MM-DDTHH:mm:ss')
range[1]?.endOf('day').format('YYYY-MM-DDTHH:mm:ss')
```

这样做的效果是：

- 开始时间取所选日期的 00:00:00。
- 结束时间取所选日期的 23:59:59。
- 后端可直接解析为 `LocalDateTime`。

## 5. 前端发出的统计请求

### 5.1 管理员热销榜

前端调用：

```js
getAdminBookStats(filters)
```

实际请求：

```http
GET /api/v1/admin/stats/books
```

或带时间范围：

```http
GET /api/v1/admin/stats/books?startAt=...&endAt=...
```

返回每本书的销量和销售额。

### 5.2 管理员消费榜

前端调用：

```js
getAdminUserStats(filters)
```

实际请求：

```http
GET /api/v1/admin/stats/users
```

或带时间范围：

```http
GET /api/v1/admin/stats/users?startAt=...&endAt=...
```

返回每个用户的购书总数和累计消费。

管理员页面中这两个请求是并发发送的：

```js
const [books, users] = await Promise.all([
  getAdminBookStats(filters),
  getAdminUserStats(filters),
])
```

这样热销榜和消费榜可以同时加载，减少等待时间。

### 5.3 顾客个人购书统计

前端调用：

```js
getCustomerBookStats(currentUser.id, filters)
```

实际请求：

```http
GET /api/v1/users/{userId}/stats/books
```

例如：

```http
GET /api/v1/users/1/stats/books?startAt=2026-07-01T00:00:00&endAt=2026-07-31T23:59:59
```

返回该用户每本书的购买数量和金额。

## 6. 后端 Controller 接收请求

统计 Controller 位于：

```text
bookstore-backend/src/main/java/org/sjtu/se/bookstore/controller/StatsController.java
```

类上统一路径：

```java
@RequestMapping("/api/v1")
```

### 6.1 管理员热销榜接口

```java
@GetMapping("/admin/stats/books")
public List<BookSalesStatsResponse> getBookSales(
        @RequestParam(required = false) LocalDateTime startAt,
        @RequestParam(required = false) LocalDateTime endAt) {
    return statsService.getBookSales(null, startAt, endAt);
}
```

这里传入 `userId = null`，表示不限定用户，统计全站订单。

### 6.2 管理员消费榜接口

```java
@GetMapping("/admin/stats/users")
public List<UserSpendingStatsResponse> getUserSpending(
        @RequestParam(required = false) LocalDateTime startAt,
        @RequestParam(required = false) LocalDateTime endAt) {
    return statsService.getUserSpending(startAt, endAt);
}
```

该接口统计所有用户的消费排行。

### 6.3 顾客个人购书统计接口

```java
@GetMapping("/users/{userId}/stats/books")
public List<BookSalesStatsResponse> getCustomerBookSales(
        @PathVariable Long userId,
        @RequestParam(required = false) LocalDateTime startAt,
        @RequestParam(required = false) LocalDateTime endAt) {
    return statsService.getBookSales(userId, startAt, endAt);
}
```

这里从 URL 中读取 `userId`，并传给 Service。Service 在聚合时会限定：

```text
orders.user_id = userId
```

因此只统计该顾客自己的订单。

## 7. Service 层如何处理

接口位于：

```text
bookstore-backend/src/main/java/org/sjtu/se/bookstore/service/StatsService.java
```

定义了两个能力：

```java
List<BookSalesStatsResponse> getBookSales(Long userId, LocalDateTime startAt, LocalDateTime endAt);

List<UserSpendingStatsResponse> getUserSpending(LocalDateTime startAt, LocalDateTime endAt);
```

实现类位于：

```text
bookstore-backend/src/main/java/org/sjtu/se/bookstore/service/impl/StatsServiceImpl.java
```

它依赖：

```java
private final OrderItemRepository orderItemRepository;
```

也就是说，统计的主要数据来源是订单明细表，再通过订单明细关联订单主表。

### 7.1 图书销量统计

```java
public List<BookSalesStatsResponse> getBookSales(Long userId, LocalDateTime startAt, LocalDateTime endAt) {
    return orderItemRepository.aggregateBookSales(userId, startAt, endAt).stream()
            .map(row -> new BookSalesStatsResponse(
                    (Long) row[0],
                    (String) row[1],
                    (String) row[2],
                    ((Number) row[3]).longValue(),
                    toBigDecimal(row[4])
            ))
            .toList();
}
```

Repository 返回的是 `List<Object[]>`，每一行数组含义是：

```text
row[0] bookId
row[1] title
row[2] author
row[3] quantity sum
row[4] amount sum
```

Service 将每一行转换成更清晰的 DTO：`BookSalesStatsResponse`。

### 7.2 用户消费统计

```java
public List<UserSpendingStatsResponse> getUserSpending(LocalDateTime startAt, LocalDateTime endAt) {
    return orderItemRepository.aggregateUserSpending(startAt, endAt).stream()
            .map(row -> new UserSpendingStatsResponse(
                    (Long) row[0],
                    (String) row[1],
                    ((Number) row[2]).longValue(),
                    toBigDecimal(row[3])
            ))
            .toList();
}
```

每一行数组含义是：

```text
row[0] userId
row[1] username
row[2] quantity sum
row[3] amount sum
```

Service 将其转换为 `UserSpendingStatsResponse`。

### 7.3 金额类型转换

聚合查询中的 `sum(i.subtotal)` 返回值可能已经是 `BigDecimal`，也可能以其他 `Number` 类型返回。代码用 `toBigDecimal` 做统一处理：

```java
private BigDecimal toBigDecimal(Object value) {
    if (value instanceof BigDecimal decimal) {
        return decimal;
    }
    if (value instanceof Number number) {
        return BigDecimal.valueOf(number.doubleValue());
    }
    return BigDecimal.ZERO;
}
```

这样 DTO 中的 `amount` 始终是 `BigDecimal`，再由 Spring Boot 序列化成 JSON 数字返回前端。

## 8. Repository 如何聚合数据

统计查询位于：

```text
bookstore-backend/src/main/java/org/sjtu/se/bookstore/repository/OrderItemRepository.java
```

该 Repository 继承：

```java
JpaRepository<OrderItem, Long>
```

统计使用 JPQL 聚合查询。

### 8.1 图书销量聚合

```java
@Query("""
        select i.bookId, i.title, i.author, sum(i.quantity), sum(i.subtotal)
        from OrderItem i
        join Order o on o.id = i.orderId
        where o.status <> 'cancelled'
          and (:userId is null or o.userId = :userId)
          and (:startAt is null or o.createdAt >= :startAt)
          and (:endAt is null or o.createdAt <= :endAt)
        group by i.bookId, i.title, i.author
        order by sum(i.quantity) desc, sum(i.subtotal) desc
        """)
List<Object[]> aggregateBookSales(@Param("userId") Long userId,
                                  @Param("startAt") LocalDateTime startAt,
                                  @Param("endAt") LocalDateTime endAt);
```

这条查询做了几件事：

1. 从 `OrderItem` 订单明细出发，因为销量和金额都在明细里。
2. 通过 `join Order o on o.id = i.orderId` 关联订单主表。
3. 排除取消订单：

```text
o.status <> 'cancelled'
```

4. 如果 `userId` 为 `null`，就统计全站；如果不为 `null`，就只统计该用户：

```text
(:userId is null or o.userId = :userId)
```

5. 如果传入开始时间，就只统计开始时间之后的订单。
6. 如果传入结束时间，就只统计结束时间之前的订单。
7. 按书聚合：

```text
group by i.bookId, i.title, i.author
```

8. 计算：

```text
sum(i.quantity)  销量或购买数量
sum(i.subtotal)  销售额或购买金额
```

9. 排序：

```text
order by sum(i.quantity) desc, sum(i.subtotal) desc
```

所以热销榜优先按销量从高到低排，销量相同再按销售额从高到低排。

### 8.2 用户消费聚合

```java
@Query("""
        select o.userId, u.username, sum(i.quantity), sum(i.subtotal)
        from OrderItem i
        join Order o on o.id = i.orderId
        join User u on u.id = o.userId
        where o.status <> 'cancelled'
          and (:startAt is null or o.createdAt >= :startAt)
          and (:endAt is null or o.createdAt <= :endAt)
        group by o.userId, u.username
        order by sum(i.subtotal) desc, sum(i.quantity) desc
        """)
List<Object[]> aggregateUserSpending(@Param("startAt") LocalDateTime startAt,
                                     @Param("endAt") LocalDateTime endAt);
```

这条查询做了几件事：

1. 从 `OrderItem` 出发统计数量和金额。
2. 关联 `Order`，拿到订单用户、状态、创建时间。
3. 关联 `User`，拿到用户名。
4. 排除取消订单。
5. 按时间范围过滤。
6. 按用户聚合：

```text
group by o.userId, u.username
```

7. 计算：

```text
sum(i.quantity)  购书总数
sum(i.subtotal)  累计消费
```

8. 排序：

```text
order by sum(i.subtotal) desc, sum(i.quantity) desc
```

所以消费榜优先按累计消费金额从高到低排，金额相同再按购书总数从高到低排。

## 9. DTO 响应结构

图书销量和顾客购书统计共用：

```text
bookstore-backend/src/main/java/org/sjtu/se/bookstore/dto/BookSalesStatsResponse.java
```

字段：

```text
bookId
title
author
quantity
amount
```

示例 JSON：

```json
[
  {
    "bookId": 1,
    "title": "深入理解计算机系统",
    "author": "Randal E. Bryant",
    "quantity": 5,
    "amount": 445.00
  }
]
```

用户消费榜使用：

```text
bookstore-backend/src/main/java/org/sjtu/se/bookstore/dto/UserSpendingStatsResponse.java
```

字段：

```text
userId
username
quantity
amount
```

示例 JSON：

```json
[
  {
    "userId": 1,
    "username": "demo",
    "quantity": 8,
    "amount": 632.00
  }
]
```

## 10. 前端如何规范化响应

后端返回 JSON 后，`statsService.js` 会做一次数据规范化。

图书统计：

```js
function normalizeBookStats(item) {
  return {
    ...item,
    bookId: String(item.bookId),
    quantity: Number(item.quantity ?? 0),
    amount: Number(item.amount ?? 0),
  }
}
```

用户统计：

```js
function normalizeUserStats(item) {
  return {
    ...item,
    userId: String(item.userId),
    quantity: Number(item.quantity ?? 0),
    amount: Number(item.amount ?? 0),
  }
}
```

这样前端表格可以稳定使用字符串 id 作为 `rowKey`，并使用数字进行金额格式化和合计计算。

## 11. 前端如何渲染报表

### 11.1 管理员热销榜

管理员页面将 `bookStats` 传给 Ant Design `Table`：

```jsx
<Table
  rowKey="bookId"
  loading={loading}
  dataSource={bookStats}
  pagination={false}
  columns={[
    { title: '书名', dataIndex: 'title' },
    { title: '作者', dataIndex: 'author' },
    { title: '销量', dataIndex: 'quantity' },
    { title: '销售额', dataIndex: 'amount', render: formatCurrency },
  ]}
/>
```

表格展示：

```text
书名
作者
销量
销售额
```

### 11.2 管理员消费榜

管理员页面将 `userStats` 传给另一个 `Table`：

```jsx
<Table
  rowKey="userId"
  loading={loading}
  dataSource={userStats}
  pagination={false}
  columns={[
    { title: '用户', dataIndex: 'username' },
    { title: '购书总数', dataIndex: 'quantity' },
    { title: '累计消费', dataIndex: 'amount', render: formatCurrency },
  ]}
/>
```

表格展示：

```text
用户
购书总数
累计消费
```

### 11.3 顾客个人统计

顾客页面先展示两个 `Statistic`：

```jsx
<Statistic title="购书总本数" value={summary.quantity} loading={loading} />
<Statistic title="购书总金额" value={formatCurrency(summary.amount)} loading={loading} />
```

再展示每本书明细：

```jsx
<Table
  rowKey="bookId"
  loading={loading}
  dataSource={stats}
  columns={[
    { title: '书名', dataIndex: 'title' },
    { title: '作者', dataIndex: 'author' },
    { title: '购买数量', dataIndex: 'quantity' },
    { title: '金额', dataIndex: 'amount', render: formatCurrency },
  ]}
/>
```

金额格式化使用：

```text
bookstore-frontend/src/utils/format.js
```

中的 `formatCurrency`。

## 12. 完整数据流总结

管理员热销榜完整链路：

```text
AdminStatsPage
  -> DatePicker.RangePicker 选择时间范围
  -> loadStats()
  -> getAdminBookStats(filters)
  -> statsService.buildStatsQuery()
  -> api.js request()
  -> fetch GET /api/v1/admin/stats/books?startAt=...&endAt=...
  -> StatsController.getBookSales()
  -> StatsService.getBookSales(null, startAt, endAt)
  -> StatsServiceImpl.getBookSales()
  -> OrderItemRepository.aggregateBookSales(null, startAt, endAt)
  -> Hibernate 执行 JPQL 聚合
  -> MySQL 查询 orders + order_items
  -> 返回 Object[] 聚合行
  -> BookSalesStatsResponse DTO
  -> JSON 响应
  -> statsService.normalizeBookStats()
  -> setBookStats()
  -> Ant Design Table 渲染热销榜
```

管理员消费榜完整链路：

```text
AdminStatsPage
  -> loadStats()
  -> getAdminUserStats(filters)
  -> fetch GET /api/v1/admin/stats/users?startAt=...&endAt=...
  -> StatsController.getUserSpending()
  -> StatsService.getUserSpending(startAt, endAt)
  -> StatsServiceImpl.getUserSpending()
  -> OrderItemRepository.aggregateUserSpending(startAt, endAt)
  -> Hibernate 执行 JPQL 聚合
  -> MySQL 查询 users + orders + order_items
  -> 返回 Object[] 聚合行
  -> UserSpendingStatsResponse DTO
  -> JSON 响应
  -> statsService.normalizeUserStats()
  -> setUserStats()
  -> Ant Design Table 渲染消费榜
```

顾客个人统计完整链路：

```text
CustomerStatsPage
  -> getCurrentUser() 获取当前用户 id
  -> DatePicker.RangePicker 选择时间范围
  -> loadStats()
  -> getCustomerBookStats(currentUser.id, filters)
  -> fetch GET /api/v1/users/{userId}/stats/books?startAt=...&endAt=...
  -> StatsController.getCustomerBookSales()
  -> StatsService.getBookSales(userId, startAt, endAt)
  -> StatsServiceImpl.getBookSales()
  -> OrderItemRepository.aggregateBookSales(userId, startAt, endAt)
  -> Hibernate 执行 JPQL 聚合
  -> MySQL 查询 orders + order_items，并限定 orders.user_id
  -> 返回 Object[] 聚合行
  -> BookSalesStatsResponse DTO
  -> JSON 响应
  -> statsService.normalizeBookStats()
  -> setStats()
  -> useMemo 汇总总本数和总金额
  -> Statistic + Table 渲染个人购书统计
```

## 13. 答辩时可以这样概括

统计报表不是预先生成静态数据，也不是前端自己计算全部订单，而是前端选择时间范围后，通过 fetch 请求后端统计接口。后端 `StatsController` 接收 `startAt`、`endAt` 等参数，调用 `StatsService`。`StatsServiceImpl` 再通过 `OrderItemRepository` 中的 JPQL 聚合查询，从 `orders` 和 `order_items` 表中实时统计销量、销售额、用户消费金额。

查询会排除 `status = cancelled` 的订单，并根据时间范围过滤 `orders.created_at`。管理员热销榜不限定用户，顾客个人统计会额外限定 `orders.user_id`。Repository 返回聚合结果后，Service 将 `Object[]` 转成 DTO，Spring Boot 序列化成 JSON。前端 service 再把 id、数量、金额规范化，最后由 Ant Design 的 `Table` 和 `Statistic` 展示出来。
