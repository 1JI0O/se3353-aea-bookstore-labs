# 作业10：基于 Neo4j 图数据库的在线书城“好友在读 / 猜你喜欢”图书推荐系统

[原始作业要求](../../assignments/assignment10.pdf) · [实现报告](REPORT.md) · [统一复现指南](../../docs/RUNNING.md)

> 公开整理版：本机运行证据、截图和提交打包流程未公开。先按统一复现指南配置自己的凭据；以下历史说明中如提到 `passwd`，请改用 `DB_PASSWORD` 环境变量。

本工程在作业9（单体 Spring Boot 3.2 + React 18 书城）基础上移除了 MongoDB 评论模块，引入 **Neo4j 5.26 图数据库** 与 **Spring Data Neo4j (SDN)**，利用图的多跳遍历能力实现 1~2 度好友购书推荐（推荐 1~2 度好友买过、当前用户尚未购买的图书，并按好友购买次数降序展示）。

- 评分标准逐项完成说明：[评分标准完成情况.md](评分标准完成情况.md)
- 源码位置与调用链导航：[源码导航.md](源码导航.md)
- 完整实现报告：[REPORT.md](REPORT.md)

## 运行端口与组件

| 组件 | 地址 / 端口 | 说明 |
| --- | --- | --- |
| Neo4j Browser (HTTP) | `http://127.0.0.1:7474` | Docker 单机 `neo4j:5.26-community`，账号 `neo4j / bookstore123456` |
| Neo4j Bolt 协议 | `bolt://localhost:7687` | Spring Data Neo4j 后端连接协议 |
| MySQL 8.0 | `127.0.0.1:3306` | 独立数据库 `bookstore_assignment10`（用户、图书、购物车、订单） |
| Spring Boot 后端 | `http://localhost:8090` | Java 21、Spring Boot 3.2.4、Spring Data JPA + Spring Data Neo4j |
| React + Ant Design 前端 | `http://127.0.0.1:5180` | Vite 5，首页推荐栏目 + 独立“猜你喜欢”页 + 图书详情页联动 |

## 核心推荐 API

所有接口受 JWT 鉴权保护（`Authorization: Bearer <token>`）：

| 方法与路径 | 说明 |
| --- | --- |
| `GET /api/recommend/books`（别名 `/api/v1/recommend/books`） | 返回当前登录用户的 1~2 度好友推荐图书列表（含好友购买次数、1度/2度好友列表及 MySQL 图书详情）；支持 `?limit=10`，管理员可传 `?username=alice` 切换读者视角 |
| `GET /api/recommend/overview`（别名 `/api/v1/recommend/overview`） | 返回当前用户的 1 度/2 度好友圈、已被 `WHERE NOT` 过滤的已购图书列表、推荐书单及后端执行的 Cypher 查询语句 |

## 快速启动与复现

从仓库根目录打开 PowerShell，执行以下命令：

```powershell
cd "labs/assignment10"

# 1. 启动 Neo4j 并初始化唯一性约束与测试图谱
./scripts/start-neo4j.ps1
python scripts/init-neo4j.py          # 重建时可加 --reset
python scripts/verify-neo4j.py        # 验证 MERGE 幂等性、约束拦截与推荐查询

# 2. 初始化 MySQL 独立数据库（若 ../passwd 已存在可省略 DB_PASSWORD）
python scripts/init-db.py

# 3. 运行后端测试（17 项：含真实 Neo4j 多跳推荐端到端测试）
./scripts/test-backend.ps1

# 4. 启动后端 (:8090)
./scripts/start-backend.ps1
```

从仓库根目录另开一个 PowerShell 终端，启动前端 (:5180)：

```powershell
cd "labs/assignment10"
./scripts/start-frontend.ps1
```

访问 `http://127.0.0.1:5180`，使用 `demo / 123456` 登录即可在首页查看 **“好友在读 / 猜你喜欢”** 推荐栏目，或点击左侧 **“猜你喜欢”** 查看完整社交图谱推荐并跳转图书详情页；使用 `admin / admin123` 登录后可在推荐页切换不同读者视角。
