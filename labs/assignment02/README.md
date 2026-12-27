# 作业 2：Function Calling 库存助手

- [原始作业要求](../../assignments/assignment02.pdf)
- [实现报告](REPORT.md)
- [运行与演示说明](docs/assignment2-run-guide.md)
- [评分标准完成情况](评分标准完成情况.md)

工程包括 Spring Boot 后端、React 前端和 MySQL 初始化脚本。AI 功能通过环境变量 `DEEPSEEK_API_KEY` 使用读者自己的 API 凭据；本仓库不包含密钥。后端测试使用模拟模型响应。

## 启动

在仓库根目录，先为当前 PowerShell 会话设置本机凭据：

```powershell
. ./scripts/use-local-env.ps1 -WithAi
cd labs/assignment02/bookstore-backend
mvn spring-boot:run
```

另一个终端启动前端：

```powershell
cd labs/assignment02/bookstore-frontend
npm ci
npm run dev
```

需要 Java 17+、Maven、Node.js 和 MySQL 8。首次使用前在空的教学数据库导入 `database/bookstore.sql`；该脚本包含删表语句，具体操作和演示步骤见上方运行说明。

## 验证

后端目录运行 `mvn test`，前端目录运行 `npm run build`。
