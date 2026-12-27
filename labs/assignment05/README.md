# 应用系统体系架构 · 作业5：Kafka 订单排队 + SSE 结果推送

[原始作业要求](../../assignments/assignment05.pdf) · [实现报告](REPORT.md) · [统一复现指南](../../docs/RUNNING.md)

> 公开整理版：本机运行证据、截图和提交打包流程未公开。先按统一复现指南配置自己的凭据；以下历史说明中如提到 `passwd`，请改用 `DB_PASSWORD` 环境变量。

基于作业4的书店（Spring Boot 3.2 / Java 21 虚拟线程 / JWT 无状态认证）实现，去掉了作业3–4的 AI 助手（Agent）功能。

促销场景下，用户提交订单后不再同步等待扣库存，流程如下：

```text
浏览器 ──POST /api/orders──▶ OrderQueueController ──KafkaTemplate──▶ Kafka topic order-events（3 分区）
   ◀── 202 Accepted + 排队 ID（几十毫秒）                                   │
   │                                                                      ▼
   │                                          @KafkaListener OrderEventConsumer（3 个消费线程）
   │                                                 │ 模拟耗时 3 s → 事务内扣库存、建订单、更新排队单
   │                                                 ▼
   └──GET /api/orders/{id}/stream ◀── SseEmitter ◀── OrderStreamRegistry.publish（成功 / 失败）
```

逐项评分对照、截图与录屏说明见 [评分标准完成情况.md](评分标准完成情况.md)。

## 目录

```text
assignment5/
├── bookstore-backend/      Spring Boot 3.2.4，Java 21，spring-kafka，JJWT
├── bookstore-frontend/     React/Vite 前端；下单改为排队，右下角面板实时显示 SSE 推送
├── database/               独立库 bookstore_assignment5（含 order_tickets 表、限量 3 本的促销书）
├── docker-compose.yml      单节点 Kafka 3.9（KRaft 模式，无需 ZooKeeper）
├── scripts/                启动 Kafka/后端/前端、初始化数据库、测试、生成演示证据
├── docs/                   截图、录屏、运行记录、原始报文观察页
├── README.md
└── 评分标准完成情况.md
```

## 新增的接口

均需 `Authorization: Bearer <JWT>`（登录接口 `POST /api/v1/users/login` 签发）。

| 接口 | 说明 |
| --- | --- |
| `POST /api/orders` | 请求体 `{"bookId":4,"quantity":1}` 或 `{"cartItemIds":[1,2]}`。校验格式后写入排队单、把订单 JSON 发送到 `order-events`，收到 broker 确认即返回 **202 Accepted**，响应体含 `queueId`、`streamUrl`，响应头 `Location: /api/orders/{queueId}`。Kafka 不可用时返回 503。 |
| `GET /api/orders/{queueId}/stream` | `text/event-stream`。连接后先推送当前状态，之后由消费者推送 `processing`、`succeeded`（含订单号）或 `failed`（含原因，如“书籍库存不足”）；推送最终结果后服务端关闭连接。只能订阅自己的排队单，否则 404。 |
| `GET /api/orders/{queueId}` | 查询排队单当前状态，不需要 SSE 连接也能查到结果。 |

原同步下单接口 `POST /api/v1/users/{id}/orders`、`.../orders/direct` 已移除，下单统一走队列；订单查询、取消接口不变。

## 运行

前提：Docker Desktop、JDK **21**、Maven 3.9、MySQL 8、Node.js/npm、Python 3.9+，以及 PowerShell 7（`pwsh`；脚本也兼容 Windows PowerShell 5.1）。以下命令在本目录执行。

每次新开终端时，先执行以下命令进入本作业目录，再执行后续命令：

```powershell
cd "labs/assignment05"
```

```powershell
# 1. 单节点 Kafka（localhost:9092），等待健康检查通过
./scripts/start-kafka.ps1

python scripts/init-db.py

# 3. 启动后端 http://localhost:8085（自动寻找已有 JDK 21）
./scripts/start-backend.ps1

# 4. 另开终端启动前端 http://127.0.0.1:5175
./scripts/start-frontend.ps1
```

后端和测试脚本优先使用 `JAVA_HOME` 或 `PATH` 中的 JDK 21，也会自动查找作业4工作目录里的 JDK 21，以及 Microsoft、Java、Eclipse Adoptium、Amazon Corretto 和用户 `.jdks` 安装目录。找到后仅为当前终端设置 `JAVA_HOME` 和 `PATH`；系统默认 Java 可以保留其他版本。

`order-events` topic 由后端启动时通过 `NewTopic` 创建（3 分区、1 副本）；如果后端比 Kafka 先启动，broker 会在第一次收发消息时按 3 分区自动建出这个 topic，不需要重启后端。JWT 签名密钥由脚本生成在 `%LOCALAPPDATA%/BookstoreAssignment5/`，不在源码目录中。演示账号：`demo / 123456`（顾客）、`admin / admin123`（管理员）。

停止 Kafka：`./scripts/stop-kafka.ps1`（保留数据）；`docker compose down -v` 会同时删除已排队的消息。

## 用 curl 体验

```powershell
$token = (Invoke-RestMethod -Method Post -Uri http://localhost:8085/api/v1/users/login `
  -ContentType 'application/json' -Body '{"username":"demo","password":"123456"}').data.accessToken

# 立即返回 202 + queueId
curl.exe -i -X POST http://localhost:8085/api/orders -H "Authorization: Bearer $token" `
  -H "Content-Type: application/json" -d '{\"bookId\":4,\"quantity\":1}'

# 约 3 秒后依次收到 processing、succeeded 事件，随后连接关闭
curl.exe -N -H "Authorization: Bearer $token" http://localhost:8085/api/orders/<queueId>/stream
```

## 测试与演示证据

```powershell
./scripts/test-backend.ps1                     # 20 个测试：H2 + 内嵌 Kafka，无需 MySQL/Docker
python scripts/demo-flow.py                    # 终端走查：202 计时、处理中的其他请求、SSE 原始行、5 单并发抢 3 本
python -m pip install playwright
python scripts/kafka-evidence.py --backend-log <日志文件>   # topic 布局、消费组位移/LAG、topic 中的原始消息
```

`kafka-evidence.py` 的 `--backend-log` 需要后端以 `LOGGING_FILE_NAME=<日志文件>` 启动。`docs/inspector/order-flow-inspector.html` 也可以手动打开（通过 `python -m http.server` 在 localhost 提供），在浏览器里直接观察 202 与 SSE 原始报文。

## 配置

| 环境变量 | 默认值 / 用途 |
| --- | --- |
| `KAFKA_BOOTSTRAP_SERVERS` | `localhost:9092` |
| `ORDER_TOPIC` / `ORDER_CONSUMER_GROUP` | `order-events` / `bookstore-order-processor` |
| `ORDER_PROCESSING_DELAY_MS` | 消费者模拟扣库存耗时，默认 3000 |
| `ORDER_STREAM_TIMEOUT_MS` | SSE 连接超时，默认 600000（10 分钟）；前端断线后会自动重连 |
| `DB_URL`、`DB_USERNAME`、`DB_PASSWORD` | 默认连接本机 `bookstore_assignment5`，用户 root |
| `JWT_SECRET`、`JWT_TTL_SECONDS` | Base64 签名密钥（启动脚本自动生成）；Token 有效期 3600 秒 |
| `SERVER_PORT` / `FRONTEND_PORT` / `VITE_API_BASE_URL` | 8085 / 5175 / `http://localhost:8085` |
