# 应用系统体系架构 · 作业7

[原始作业要求](../../assignments/assignment07.pdf) · [实现报告](REPORT.md) · [统一复现指南](../../docs/RUNNING.md)

> 公开整理版：本机运行证据、截图和提交打包流程未公开。先按统一复现指南配置自己的凭据；以下历史说明中如提到 `passwd`，请改用 `DB_PASSWORD` 环境变量。

在作业6书店系统基础上开发，保留 React、JWT、Kafka 异步订单、SSE 和 Seata AT 分布式事务，新增 **Redis Cache-Aside、空值缓存、分布式缓存重建锁、Sentinel 图书详情 5 QPS 限流**。

评分逐项说明及截图见 [评分标准完成情况.md](评分标准完成情况.md)。本次交付为源码、脚本、SQL、文档及实测证据，未生成作业压缩包。

## 目录与链路

```text
React :5177
  └─ GET /api/v1/books/{id}
       └─ JWT → Sentinel book-detail（所有详情别名共享 5 QPS）
            ├─ 超限 → HTTP 429 + Retry-After: 1
            └─ 通过 → BookDetailCache → Redis :6387
                       ├─ 命中图书 JSON → HTTP 200
                       ├─ 命中 null → HTTP 404
                       └─ 未命中 → SET NX PX 获取重建锁 → 再次检查缓存
                                    → 库存 RPC :8089 → MySQL → 回填缓存

写入路径：管理员改书 / 订单扣库存 / 取消订单
  └─ 真实库存数据库写入 → 成功后删除详情缓存
  └─ Seata 全局事务完成（提交或回滚）→ 再次读取时重建缓存

订单服务 :8088 → Kafka :9097 → Seata TC :8092 → 订单库 + 库存库
```

| 路径 | 用途 |
| --- | --- |
| `bookstore-backend/` | 订单 API、Redis 缓存、Sentinel、认证与全局事务 |
| `inventory-service/` | 作业6库存服务，MySQL 权威数据和 AT 分支 |
| `bookstore-frontend/` | 原书店与新增“缓存与限流验证”页 |
| `database/` | 两个独立的作业7数据库初始化 SQL |
| `scripts/jmeter/book-detail.jmx` | 可直接导入 JMeter 的真实并发压测计划 |
| `scripts/` | 启动、初始化、测试、压测及截图脚本 |
| `docs/evidence/`、`docs/screenshots/` | 实际运行记录、JMeter 原始结果、JMeter GUI 与浏览器截图 |

作业7使用 `bookstore_assignment7_order`、`bookstore_assignment7_inventory` 两个库，Kafka/Redis/Seata 及应用端口均与作业6隔离。作业6源目录未改动。

## 启动

需要 JDK **21**、Maven 3.9、Node.js/npm、Python **3.12+**、MySQL 8（`mysql` 命令可用）、Docker Desktop。以下命令在本 README 所在目录执行。

每次新开终端时，先执行以下命令进入本作业目录，再执行后续命令：

```powershell
cd "labs/assignment07"
```

Java 启动、测试和 JMeter 脚本会自动查找已有 JDK 21，并为当前终端设置 `JAVA_HOME` 和 `PATH`。优先检查 `JAVA_HOME`、`PATH`，再查找作业4工作目录及常见 JDK 安装目录，无需每次手动设置；系统默认 Java 可以保留其他版本。

```powershell
$env:DB_PASSWORD = '你的MySQL密码'
# 若 mysql 不在 PATH：
$env:Path = 'C:\Program Files\MySQL\MySQL Server 8.0\bin;' + $env:Path

# 仅首次初始化；已存在表时拒绝覆盖
python scripts/init-db.py

# 启动本项目的 Kafka 和 Redis
./scripts/start-infrastructure.ps1

# 下载 Seata 运行依赖到上级 .work；不会放进源码交付目录
python scripts/prepare-seata.py
./scripts/start-seata.ps1
```

等待 Kafka/Redis healthy、Seata 日志出现 `service listen port: 8092` 后，再启动业务服务，避免 Seata 尚未就绪导致客户端启动失败。

```powershell
# 新终端：库存服务
./scripts/start-inventory.ps1

# 新终端：订单/API 服务
$env:DEMO_FAILURE_ENABLED = 'true' # 仅运行作业6事务回归/故障演示时需要
./scripts/start-backend.ps1

# 新终端：前端，自动 npm ci
./scripts/start-frontend.ps1
```

访问 <http://127.0.0.1:5177>，普通用户 `demo / 123456`，管理员 `admin / admin123`。进入“缓存与限流验证”，点击“发起并发压测”，查看 200/429 数量和原始响应。等待至少一秒，再点击“单次查询 / 验证恢复”。

`JWT_SECRET` 和 `INTERNAL_TOKEN` 由 `common.ps1` 在 `%LOCALAPPDATA%/BookstoreAssignment7/` 自动生成；两个 Java 服务需共享内部令牌。密码可由 `DB_PASSWORD` 提供，也可保存在交付目录外的 `../passwd`，按 UTF-8 读取。

可选 Docker Seata：`./scripts/start-infrastructure.ps1 -WithDockerSeata`，此时不再启动本地 Seata。停止前台服务按 Ctrl+C，`docker compose stop` 停止本项目容器并保留 Kafka 数据。

## 验证与复现

如果只想在 JMeter GUI 中手动演示并发限流，先按上文启动作业7服务，再执行：

```powershell
cd "labs/assignment07"
./scripts/start-jmeter.ps1
```

脚本自动配置 JDK 21、准备 JMeter（缺少时下载），并加载现有测试计划：自动登录、20 线程并发、5 轮请求及恢复验证。打开后点击绿色开始按钮，在 **View Results Tree** 中选择返回 **429** 的请求查看响应，在 **Summary Report** 中查看汇总。窗口保持打开，不自动截图。默认后端端口为 8088、图书 ID 为 1，可通过 `./scripts/start-jmeter.ps1 -Port 8088 -BookId 1` 指定。仅演示此项时，无需执行下方其他验证步骤；运行期间暂停其他压测和事务验证。

以下步骤**依次**执行，不要同时进行压测和事务验证，因为它们共享图书详情限流配额。

```powershell
# Java 测试：9 个原有测试 + 6 个真实 Redis 测试 + 5 个 Sentinel 测试 + 3 个库存测试
# -WithRedis 要求本项目 Redis 已启动；不加此开关则跳过 6 个 Redis 集成测试
./scripts/test-backend.ps1 -WithRedis

# Cache-Aside、空值、写入/删除失效、四种详情路径共享限流、恢复、权限
python scripts/verify-cache.py

# 原分布式订单回归；同时断言全局提交/回滚后的缓存展示库存正确
# 需要 mysql 命令、DB_PASSWORD，后端开启 DEMO_FAILURE_ENABLED=true
python scripts/verify-distributed.py

# 可选：短暂停止本项目 Redis，验证 503、不回源，再恢复 Redis
python scripts/verify-redis-outage.py

# JMeter：官方运行工具放到 ../.work，不放入源码目录
python scripts/prepare-jmeter.py
./scripts/run-jmeter.ps1        # 命令行模式，输出 results.csv / responses.xml / summary.json
./scripts/run-jmeter.ps1 -Gui   # 在 JMeter GUI 中运行同一计划，自动截取结果树和汇总报告

# 实际操作书店网页并截图，需要本机 Edge
python -m pip install -r scripts/requirements-evidence.txt

# 前端生产构建
Push-Location bookstore-frontend
npm ci --no-audit --no-fund
npm run build
Pop-Location
```

JMeter 计划先登录获取临时 token，再由 20 个线程分 5 轮发起详情请求：每轮用同步定时器同时发出 20 个请求，两轮间隔 1 秒；最后等待 1.5 秒验证恢复。也可以直接在 JMeter GUI 中打开 `scripts/jmeter/book-detail.jmx` 手动运行，结果在“View Results Tree / Summary Report”中查看。

每次运行生成新的 `docs/evidence/jmeter-时间/`，`summarize-jmeter.py` 从 JMeter 写出的 `responses.xml` 校验：每轮 20 个请求、每轮至多 5 个 200、只出现 200/429、429 响应体为 `RATE_LIMITED`、恢复请求为 200，任一不满足即失败。`-Gui` 模式通过 JMeter 的 `jsr223.init.file` 加载 `scripts/jmeter/gui-screenshots.groovy`，自动点击启动、选中 429 样本并截取 JMeter 窗口，截图保存到 `docs/screenshots/03~05`。GUI 运行期间会弹出约 15 秒的 JMeter 窗口。

本次实测：100 次压测请求中 **25 次 200、75 次 429**，每轮恰好 5 次 200；恢复请求为 200。429 是预期的限流结果，在 JMeter 中按错误统计（汇总报告异常率 75%）。

验证脚本只创建并清理自己的临时书目和相关订单，不修改原有书目库存；真实 Redis 测试使用独立随机测试 key。Redis 故障验证通过 `finally` 恢复容器。

## 接口与配置

详情接口 `GET /api/v1/books/{id}`，兼容 `/api/books/{id}`、`/api/v1/book/{id}`、`/api/book/{id}`。所有详情 ID、所有登录用户、所有别名共享同一后端实例的 Sentinel `book-detail` 资源。列表、订单、管理接口不使用该限流规则；详情接口保留 JWT 认证，先认证再限流。

超过阈值的响应示例：

```http
HTTP/1.1 429
Content-Type: application/json;charset=UTF-8
Retry-After: 1
X-RateLimit-Limit: 5

{"success":false,"code":"RATE_LIMITED","message":"图书详情访问过于频繁，请在 1 秒后重试","resource":"book-detail","limit":5}
```

管理员可调用 `GET /api/admin/governance` 查看实际加载的规则和进程内 `hits / nullHits / loads / lockWaits / evictions` 计数。普通用户返回 403。该接口只读，不提供关闭限流或清缓存的公共接口。

| 环境变量 | 默认值 / 含义 |
| --- | --- |
| `SERVER_PORT` / `INVENTORY_PORT` / `FRONTEND_PORT` | `8088` / `8089` / `5177` |
| `DB_USERNAME` / `DB_PASSWORD` | `root` / 自行提供 |
| `DB_URL` / `INVENTORY_DB_URL` | localhost:3306 下的两个 `bookstore_assignment7_*` 库 |
| `INVENTORY_URL` | `http://127.0.0.1:8089` |
| `REDIS_HOST` / `REDIS_PORT` / `REDIS_PASSWORD` | `127.0.0.1` / `6387` / 本地默认无密码，仅绑定回环地址 |
| `BOOK_CACHE_TTL_SECONDS` | `60`，实际图书 TTL 再随机加 0–20 秒 |
| `BOOK_CACHE_NULL_TTL_SECONDS` | `15`，不存在的图书缓存 JSON `null` |
| `BOOK_DETAIL_QPS` | `5`，启动时加载 Sentinel QPS 快速拒绝规则 |
| `KAFKA_BOOTSTRAP_SERVERS` | `localhost:9097` |
| `SEATA_SERVER` | `127.0.0.1:8092`；控制台 `7092` |
| `DEMO_FAILURE_ENABLED` | `false`，作业6回归时改为 `true` |
| `JMETER_HOME` / `SEATA_HOME` | 可指定本机已安装的第三方工具目录 |

数据库主机/端口变化时，Java 的 JDBC URL 和 Python 脚本的 `DB_HOST` / `DB_PORT` 需同步设置。前端 API 地址可通过 `VITE_API_BASE_URL` 配置。

## 一致性与范围

- 缓存只用于详情展示；订单校验、扣减和回补库存始终走真实库存 RPC 和数据库条件更新。
- 管理员创建、更新、删除先写数据库，再删缓存；扣减/回补在 Seata **全局**事务完成时删除缓存，覆盖正常提交和异常回滚。失效同时撤销旧重建者的发布令牌，防止并发旧读重新填入缓存。
- 展示缓存采用最终一致性：全局事务进行中可能短暂展示旧库存或 AT 本地提交的中间库存；正常全局完成后失效。Redis 失效操作异常会记录错误并依赖最长 80 秒 TTL 收敛，不会把已提交的订单误报失败。它不提供与数据库原子提交的强一致缓存。
- Redis 不可用或锁等待超过 2 秒时返回 503，不绕过缓存直接冲击数据库；这与 Sentinel 超限的 429 有明确区别。
- 重建锁采用 Redis 单节点 `SET NX PX`、15 秒租期、随机所有者令牌、Lua 原子发布和释放；它不是多节点共识锁。限流为单后端实例范围，多副本要另配 Sentinel 集群限流/网关。

没有独立增加断路器规则；本作业按“限流/熔断”和“429 或降级”中的**限流 + HTTP 429**路径完成要求。
