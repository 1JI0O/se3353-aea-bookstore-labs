# 应用系统体系架构 · 作业8

[原始作业要求](../../assignments/assignment08.pdf) · [实现报告](REPORT.md) · [统一复现指南](../../docs/RUNNING.md)

> 公开整理版：本机运行证据、截图和提交打包流程未公开。先按统一复现指南配置自己的凭据；以下历史说明中如提到 `passwd`，请改用 `DB_PASSWORD` 环境变量。

在作业7书店系统（React + JWT + Kafka 异步订单 + Seata AT 分布式事务 + Redis 缓存 + Sentinel 限流）基础上开发，完成**库表性能优化**：

- 一份完整的 MySQL 建表 DDL：用户表、图书表、订单主表、订单详情表（及配套表）
- 反范式化：订单主表冗余存储**用户昵称快照**和**图书 JSON 快照**，订单列表只读一张表
- 图书表插入 **10 万条**模拟数据，建立复合索引 `idx_books_category_price (category, price)`，用 EXPLAIN 分析
- 索引接入真实业务：书单改为服务端分页 + 分类/价格筛选；管理员页面实时展示执行计划

**评分逐项说明、截图与执行计划解读见 [评分标准完成情况.md](评分标准完成情况.md)。** 本次交付为源码、脚本、SQL、文档及实测证据，未生成压缩包。

## 目录

| 路径 | 用途 |
| --- | --- |
| `database/schema.sql` | **建表 DDL**（两个库、全部表、主键/索引/约束/注释） |
| `database/seed-demo.sql` | 演示账号与 6 本真实图书 |
| `database/seed-books-100k.sql` | 纯 SQL 生成 100,000 本模拟图书，结束时 `ANALYZE TABLE` |
| `database/explain-category-price.sql` | EXPLAIN / EXPLAIN ANALYZE 分析脚本 |
| `bookstore-backend/` | 订单服务：用户、订单（写入反范式字段）、书单分页、执行计划接口 |
| `inventory-service/` | 库存服务：图书表唯一访问者，分页查询走复合索引、固定 SQL 的 EXPLAIN |
| `bookstore-frontend/` | 书单筛选分页、“索引与执行计划”页、订单昵称快照展示、昵称修改 |
| `scripts/` | 初始化、启动、测试、验证与截图脚本 |
| `docs/evidence/`、`docs/screenshots/` | 实测输出与截图 |

两个库 `bookstore_assignment8_order`、`bookstore_assignment8_inventory` 以及 Kafka/Redis/Seata/应用端口都与作业7隔离，作业7目录未改动。

```text
React :5178 ─ GET /api/v1/books?category=&minPrice=&maxPrice=&page=&size=
   └─ 订单服务 :8098 ──RPC──> 库存服务 :8099 ──> MySQL books  (idx_books_category_price)
   └─ GET /api/v1/users/{id}/orders ──> MySQL orders 单表（user_nickname + book_snapshot）
订单服务 → Kafka :9098 → Seata TC :8093 → 订单库 + 库存库；Redis :6388 缓存图书详情
```

## 启动

需要 JDK **21**、Maven 3.9、Node.js/npm、Python **3.12+**、MySQL 8.0.16+（`mysql` 命令可用）、Docker Desktop。以下命令在本 README 所在目录执行。

每次新开终端时，先执行以下命令进入本作业目录，再执行后续命令：

```powershell
cd "labs/assignment08"
```

Java 启动、测试和 JMeter 脚本会自动查找已有 JDK 21，并为当前终端设置 `JAVA_HOME` 和 `PATH`。优先检查 `JAVA_HOME`、`PATH`，再查找作业4工作目录及常见 JDK 安装目录，无需每次手动设置；系统默认 Java 可以保留其他版本。

```powershell
$env:Path = 'C:\Program Files\MySQL\MySQL Server 8.0\bin;' + $env:Path   # 若 mysql 不在 PATH

# 建库建表 + 演示数据 + 10 万本模拟图书（约 10 秒）；库中已有表时拒绝执行
python scripts/init-db.py
# 重新初始化（只删除作业8的两个库）：python scripts/init-db.py --reset

./scripts/start-infrastructure.ps1      # Kafka + Redis
python scripts/prepare-seata.py         # 下载 Seata 到上级 .work（已有可设 SEATA_HOME）
./scripts/start-seata.ps1               # 等日志出现 service listen port: 8093
```

再分别在新终端启动（JDK 21 自动配置；数据库密码使用 `../passwd`，或在各 Java 终端设置 `DB_PASSWORD`）：

```powershell
./scripts/start-inventory.ps1
$env:DEMO_FAILURE_ENABLED = 'true'      # 仅分布式事务回归需要
./scripts/start-backend.ps1
./scripts/start-frontend.ps1
```

访问 <http://127.0.0.1:5178>：普通用户 `demo / 123456`（昵称“书虫小明”），管理员 `admin / admin123`（昵称“店长”）。管理员菜单“索引与执行计划”可现场执行 EXPLAIN。

## 验证与复现

```powershell
python scripts/run-explain.py              # mysql 客户端执行 EXPLAIN 脚本 → docs/evidence/explain-output.txt，并断言关键指标
python scripts/verify-denormalization.py   # 下单→改名改价→历史订单快照不变 → docs/evidence/denormalization-verification.txt
python -m pip install -r scripts/requirements-evidence.txt
./scripts/test-backend.ps1 -WithRedis      # 29 个测试（含 Redis 集成测试）
python scripts/verify-cache.py             # 作业7缓存/限流回归
python scripts/verify-distributed.py       # 作业6/7 分布式事务回归（需 DEMO_FAILURE_ENABLED=true）
```

验证脚本只创建并清理自己的临时书目与订单，结束时恢复 demo 昵称。`capture-evidence.py` 会下一笔《三体》×2 的示例订单用于截图，结束时取消（库存回补）。

## 接口变化（相对作业7）

| 接口 | 说明 |
| --- | --- |
| `GET /api/v1/books?category=&minPrice=&maxPrice=&keyword=&page=1&size=20` | 返回 `{content,total,page,size}`；`size` ≤ 100。带分类时按 `price, id` 升序（与索引顺序一致） |
| `GET /api/v1/book-categories` | 分类列表（松散索引扫描 `Using index for group-by`）；不放在 `/books/` 下以免占用详情限流配额 |
| `GET /api/v1/admin/db/books-explain?category=&minPrice=&maxPrice=` | 管理员：4 条固定 SQL 的 EXPLAIN、EXPLAIN ANALYZE 与耗时；参数绑定，不接受任意 SQL |
| `PUT /api/v1/users/{id}/profile` `{"nickname":"…"}` | 本人修改昵称；历史订单的 `user_nickname` 不变 |
| 订单响应 | 新增 `userId / userNickname / itemCount / totalQuantity`；`items` 来自 `orders.book_snapshot` |

图书表有 10 万行后，作业7的“一次返回全部图书”不再可行：书单、管理员书籍管理改为服务端分页；购物车只按 ID 批量取所需图书（`/internal/books/batch`）。

## 一致性与范围

- 快照字段在下单时与订单、订单行同一本地事务写入，并处于 Seata 全局事务内；注入异常回滚时三者一起撤销（`verify-distributed.py` 验证无孤儿订单）。
- 快照**有意不同步**：改昵称、改书名或调价不会改写历史订单，这是订单作为历史凭证的业务语义。需要实时昵称的场景（如用户管理）仍读 `users`。
- `order_items` 仍是权威明细：取消订单回补库存、销量统计、按书名搜索订单都使用它；列表展示不再逐单查询它。
- 模拟数据 ISBN 使用 `979` 前缀，与真实书目 `978` 前缀不冲突；InnoDB 批量插入会预分配自增值，之后新建图书的 ID 可能出现跳号，属正常现象。
