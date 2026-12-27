# 作业 2：运行与演示说明


## 1. 环境

- Java 17 或更高版本、Maven 3.9+
- Node.js 18+、npm
- MySQL 8，数据库初始化脚本为 `database/bookstore.sql`
- DeepSeek API Key。模型固定使用 `deepseek-v4-flash`，代码会拒绝包含 `pro` 或不包含 `flash` 的模型名。

## 2. 启动后端

在 PowerShell 中：

```powershell
cd iteration3/bookstore-backend
$env:DB_PASSWORD = 'YOUR_DB_PASSWORD'
$env:DEEPSEEK_API_KEY = 'YOUR_DEEPSEEK_API_KEY'
mvn spring-boot:run
```

也可以把密钥直接放入环境变量 `DEEPSEEK_API_KEY`。禁止把密钥写入源码、提交记录或前端环境变量。默认模型已经是 `deepseek-v4-flash`；如需显式设置：

```powershell
$env:DEEPSEEK_MODEL = 'deepseek-v4-flash'
```

## 3. 启动前端

另开 PowerShell：

```powershell
cd iteration3/bookstore-frontend
npm ci
npm run dev
```

访问 Vite 输出的地址（默认 `http://127.0.0.1:5172`），点击左侧“AI 助手”。该页面不要求登录。

## 4. 演示用例

1. 正常的两个函数调用：

   `帮我查一下 ISBN 为 9787536692930 的书还有多少本，顺便看看别家卖多少钱`

   预期：界面显示 `check_inventory` 与 `get_competitor_price` 两条 Function Call 轨迹，随后显示模型的中文总结。库存取自 MySQL，竞品价格明确标记为模拟。

2. 错误 ISBN 与 Self-Correction：

   `ISBN 12345 还有库存吗？`

   预期：模型可在调用函数前直接识别明显错误，并提示用户改正为 10 位或 13 位 ISBN；若模型仍发起调用，本地函数会返回结构化 `INVALID_ISBN`，模型再依据错误结果完成纠正。

3. 模拟外部接口超时：

   `查一下 ISBN 9780000000002 的竞争对手价格`

   预期：函数结果为 `COMPETITOR_TIMEOUT` 且 `retryable=true`，最终回答说明模拟超时并建议稍后重试。

## 5. 辅助接口与测试

- `GET /api/v1/assistant/tools`：查看实际传给模型的两个 Function Schema。
- `POST /api/v1/assistant/chat`：对话接口，响应中的 `toolCalls` 是拦截和执行轨迹。
- 后端测试：在 `bookstore-backend` 执行 `mvn clean test`。
- 前端构建：在 `bookstore-frontend` 执行 `npm run build`。

接口请求示例：

```json
{
  "message": "帮我查 ISBN 9787536692930 的库存和别家价格",
  "history": []
}
```

## 6. 提交提示

按照作业 PDF 要求，只打包本人编写的源码、脚本和文档，不要包含 `node_modules`、`target`、`dist`、第三方 Jar、`passwd` 或 `.deepseek_key`。
