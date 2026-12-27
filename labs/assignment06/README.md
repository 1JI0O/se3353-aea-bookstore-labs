# 应用系统体系架构 · 作业6

[原始作业要求](../../assignments/assignment06.pdf) · [实现报告](REPORT.md) · [统一复现指南](../../docs/RUNNING.md)

> 公开整理版：本机运行证据、截图和提交打包流程未公开。先按统一复现指南配置自己的凭据；以下历史说明中如提到 `passwd`，请改用 `DB_PASSWORD` 环境变量。

以 `assignment5/assignment5` 为基线，保留书店前端、JWT、Kafka 排队、SSE 推送，新增独立库存服务和 **Seata 2.2.0 AT 分布式事务**。

评分逐项说明见 [评分标准完成情况.md](评分标准完成情况.md)，另提供同内容的 Word 文档。实测数据、控制台日志摘录和截图在 `docs/`。

## 结构和事务流程

```text
React :5176 ── POST /api/orders ── 订单服务 :8086 ── Kafka :9096
      ◀── 202 + queueId                              │
      │                                     @KafkaListener
      │                                             ↓
      │                             DistributedOrderTransaction
      │                                @GlobalTransactional
      │                                             │
      │                   ① HTTP RPC + TX_XID ──────┼──▶ 库存服务 :8087
      │                                             │       ↓ AT 本地提交
      │                                             │   inventory 库 / books + undo_log
      │                   ② 订单 INSERT + 条目      ↓
      │                                      order 库 / orders + undo_log
      │                                             │
      └── SSE succeeded / failed ◀──── 全局提交或全局回滚
                                  Seata TC :8091 协调两个 RM
```

异常按钮在第②步 `saveAndFlush` 后抛出 `SimulatedOrderFailureException extends RuntimeException`。第①步已提交的库存，由 Seata 使用 before image 自动恢复；业务代码没有手动补偿库存。演示故障的 2 秒观察窗口可从独立 MySQL 连接看到中间库存和 `undo_log`。

| 目录 | 内容 |
| --- | --- |
| `bookstore-backend/` | 作业5订单服务改造，Java 21 / Spring Boot 3.2.4 / Kafka / Seata |
| `inventory-service/` | 新进程，HTTP RPC、JDBC、XID 绑定、Seata AT |
| `bookstore-frontend/` | 原书店和新增“分布式事务验证”页面 |
| `database/order.sql` | 用户、购物车、订单、排队单、订单库 undo_log |
| `database/inventory.sql` | 唯一的书籍/库存表及库存库 undo_log |
| `config/seata-server.yml` | 本地 TC 配置，file 注册/配置/事务存储 |
| `scripts/` | 初始化、运行、真实验证、截图、整理提交材料 |
| `docs/evidence/`、`docs/screenshots/` | 本次真实执行结果 |

两个库分别是 `bookstore_assignment6_order` 和 `bookstore_assignment6_inventory`，位于同一 MySQL 实例。订单库不保留 books 表，不做跨库 SQL 或 ORM 关联；书籍读写统一走库存 RPC，订单条目保存书名和价格快照。

## 启动（Windows PowerShell）

需要 JDK **21**、Maven 3.9、MySQL 8（含 mysql 命令）、Node/npm、Python **3.12+**、Docker Desktop。命令均在本目录运行，多个服务请使用不同终端。

每次新开终端时，先执行以下命令进入本作业目录，再执行后续命令：

```powershell
cd "labs/assignment06"
```

Java 启动和测试脚本会自动查找已有 JDK 21，并为当前终端设置 `JAVA_HOME` 和 `PATH`。优先检查 `JAVA_HOME`、`PATH`，再查找作业4工作目录及常见 JDK 安装目录，无需每次手动设置；系统默认 Java 可以保留其他版本。

```powershell
$env:DB_PASSWORD = '你的MySQL密码'

# 仅首次执行：已存在表时拒绝初始化，保护已有数据
python scripts/init-db.py

# Kafka：与作业5的9092隔离，使用9096
./scripts/start-infrastructure.ps1

# Seata：官方发行包保存在上级 .work，绝不放入提交包
python scripts/prepare-seata.py
./scripts/start-seata.ps1
```

等待 Kafka 显示 healthy、Seata 显示 `service listen port: 8091`，然后：

```powershell
# 终端2：库存服务
./scripts/start-inventory.ps1

# 终端3：订单服务；只有课程故障演示需要此开关
# 超时15秒，方便查看和调试
$env:DEMO_FAILURE_ENABLED = 'true'
$env:DEMO_FAILURE_PAUSE_MS = '15000'
./scripts/start-backend.ps1

# 终端4：前端
./scripts/start-frontend.ps1
```

访问 http://127.0.0.1:5176 。登录 `demo / 123456`，打开“分布式事务验证”，分别点击“正常下单”和“模拟订单入库异常”。管理员为 `admin / admin123`。

可选：能拉取 Docker Hub 镜像时，使用 `./scripts/start-infrastructure.ps1 -WithDockerSeata` 同时启动 Kafka 和 Seata，此时不用运行本地 Seata；两种方式不要同时占用 8091。本次验证使用官方原生 Seata 发行包，Kafka 使用 Docker。

停止：对前台 Java/Vite 终端按 Ctrl+C，执行 `docker compose stop` 停止容器并保留消息与事务数据。数据库初始化脚本不提供清库开关；验证脚本只使用自己创建的临时书目并在结束时清理，可重复执行。

## 接口与故障注入

统一下单入口仍是 `POST /api/orders`，JWT 放在 `Authorization: Bearer ...`，用户由令牌确定，不能代其他用户下单。

```json
{"bookId": 4, "quantity": 2}
```

```json
{"bookId": 4, "quantity": 2, "simulateOrderFailure": true}
```

购物车也走同一链路：`{"cartItemIds":[1,2],"simulateOrderFailure":true}`。格式校验通过、消息经 broker 确认后返回 **202** 和 `data.queueId`；结果从 `GET /api/orders/{queueId}` 或 `GET /api/orders/{queueId}/stream` 获取。202 表示接受排队，不表示事务成功。故障开关默认关闭，未开启时注入请求返回 400。

库存内部接口：`GET /internal/books`、`GET /internal/books/{id}`、`POST /internal/books`、`DELETE /internal/books/{id}`、`POST /internal/books/{id}/stock`。最后一个接口的请求为 `{"quantity":2,"decrease":true}`。内部接口都要求 `X-Internal-Token`，库存增减还必须有 Seata `TX_XID`；库存服务默认只监听 127.0.0.1。

## 验证与证据

```powershell
./scripts/test-backend.ps1                  # 订单服务9项 + 库存服务3项单元测试
python scripts/verify-distributed.py         # 真实MySQL、Kafka、Seata、两个Java进程
python -m pip install playwright python-docx
python scripts/build-report.py               # 生成Word文档及数据库状态对比截图
```

`verify-distributed.py` 验证正常下单、故障回滚、中间库存/undo_log、库存不足、SSE、认证/所有权/参数、取消幂等、购物车成功/回滚、并发不超卖及无孤立订单。它需要 `DB_PASSWORD`、运行中的所有服务、开启故障注入；运行时临时创建书名带“【测试】”、作者为“作业6验证脚本（临时数据）”、不填 ISBN 的书目，结束（含中途失败）时连同其订单、排队单、购物车条目一起删除，不改动原有书目和订单。数据库前/中/后的 mysql 原始输出保存在 `docs/evidence/database-states.txt`。

日志建议：启动两个 Java 服务前分别设置 `$env:LOGGING_FILE_NAME = '绝对路径/服务日志.txt'`。本次控制台摘录见 `docs/evidence/*console.txt`，含同一 XID 对应的库存分支提交、故障注入、Seata 回滚完成。`collect-evidence.py` 可以从重跑日志重新提取。

## 配置

| 环境变量 | 默认 / 用途 |
| --- | --- |
| `DB_URL` | 订单库 JDBC URL，默认 localhost:3306/bookstore_assignment6_order |
| `DB_USERNAME`、`DB_PASSWORD` | 数据库用户 root / 必须自行提供密码 |
| `INVENTORY_DB_URL` | 默认 localhost:3306/bookstore_assignment6_inventory |
| `INVENTORY_DB_USERNAME`、`INVENTORY_DB_PASSWORD` | 可独立配置；默认使用 DB_USERNAME / DB_PASSWORD |
| `INVENTORY_URL` / `INVENTORY_PORT` | http://127.0.0.1:8087 / 8087 |
| `SERVER_PORT` / `FRONTEND_PORT` | 8086 / 5176 |
| `SEATA_SERVER` | 127.0.0.1:8091 |
| `KAFKA_BOOTSTRAP_SERVERS` | localhost:9096 |
| `DEMO_FAILURE_ENABLED` | false；演示时设 true |
| `DEMO_FAILURE_PAUSE_MS` | 2000；注入异常前的观察窗口，便于从外部读到已提交的库存分支 |
| `ORDER_PROCESSING_DELAY_MS` | 3000，继承作业5的消费者模拟处理时间 |
| `JWT_SECRET` / `INTERNAL_TOKEN` | 启动脚本自动在 `%LOCALAPPDATA%/BookstoreAssignment6/` 生成；两个服务必须共享 INTERNAL_TOKEN |

`DB_HOST` / `DB_PORT` 仅用于 Python 的 mysql CLI。非默认数据库地址还需同时设置 Java 的两个 JDBC URL。`passwd` 是可选本地密码文件，放在上级目录，脚本按 UTF-8 读取，不加入提交包。
