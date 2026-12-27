# 作业 3：运行与演示

## 环境与数据

需要 Java 17+、Maven、Node.js 18+、npm、MySQL 8，以及只允许 Flash 的 DeepSeek API Key。工作目录为 `assignment3/`；已有数据库可以保留。只有新建的空数据库需要初始化 `database/bookstore.sql`，该旧脚本包含 `DROP TABLE`，**不要在有订单的数据库重新执行**。

复杂 Case 所需微服务演示书目可单独导入（幂等、不删除其他书）：

```powershell
cd assignment3
$env:MYSQL_PWD = $env:DB_PASSWORD
$script = (Resolve-Path ./database/assignment3-demo-book.sql).Path.Replace('\', '/')
mysql -h 127.0.0.1 -u root --default-character-set=utf8mb4 --execute "SOURCE $script"
Remove-Item Env:MYSQL_PWD
```

演示记录的 ISBN `9780000000019` 是明确标注的虚构书目，不是实际商品。也可以不导入：书目工具将如实返回空列表；其余政策流程照常运行。

## 启动

后端 PowerShell：

```powershell
cd assignment3/bookstore-backend
$env:DB_PASSWORD = 'YOUR_DB_PASSWORD'
$env:DEEPSEEK_API_KEY = 'YOUR_DEEPSEEK_API_KEY'
mvn spring-boot:run
```

其他环境可设置 `DEEPSEEK_API_KEY`、`DB_PASSWORD` 而不使用本地文件。默认模型为 `deepseek-v4-flash`；启动校验拒绝任何带 `pro` 或不带 `flash` 的配置。Flash thinking 模式使用受支持的 `tool_choice=auto`，状态控制负责补齐必要的工具调用。

前端另开 PowerShell：

```powershell
cd assignment3/bookstore-frontend
npm ci
npm run dev
```

打开 Vite 提示的地址并进入 `/assistant`（默认 `http://127.0.0.1:5173/assistant`，占用时自动换端口）。无需登录。可直接点击“图书与退货”，查看查书 → 政策检索 → 最终回答，并展开 Thought、Action、Observation。

## 核验与测试

- `GET http://127.0.0.1:8080/api/v1/assistant/policy/index`：原文分块数、向量维度、章节。
- `GET http://127.0.0.1:8080/api/v1/assistant/tools`：两个带 JSON Schema 的工具。
- 后端 `cd assignment3/bookstore-backend; mvn clean test`。
- 前端 `cd assignment3/bookstore-frontend; npm run build`。
- 实际请求、参数、匹配片段和答复参见 `docs/assignment3-run-log.md`。

不要提交 `.deepseek_key`、`passwd`、`target`、`node_modules`、`dist` 或数据库转储。`docs/assignment2-run-guide.md` 只是上次作业的历史记录，本次按本文件运行。
