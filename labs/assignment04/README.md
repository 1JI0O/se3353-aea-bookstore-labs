# 应用系统体系架构 · 作业4

[原始作业要求](../../assignments/assignment04.pdf) · [实现报告](REPORT.md) · [统一复现指南](../../docs/RUNNING.md)

> 公开整理版：本机运行证据、截图和提交打包流程未公开。先按统一复现指南配置自己的凭据；以下历史说明中如提到 `passwd`，请改用 `DB_PASSWORD` 环境变量。


基于作业3的书店，实现 **Java 21 虚拟线程 + JWT 无状态认证**。


## 先看这些文件

- [评分标准完成情况.md](评分标准完成情况.md)：逐项对应 A–E 五项评分标准，以及测试截图。
- [详细实现说明.md](详细实现说明.md)：继承关系、具体修改、认证流程、虚拟线程、测试结果与适用边界。
- 401/200 实际请求截图（请在本机重新运行验证脚本生成）。
- Java 21 虚拟线程与 Session 状态截图（请在本机重新运行验证脚本生成）。
- 前端登录后的图书详情截图（请在本机重新运行验证脚本生成）。

## 目录

```text
assignment4/
├── bookstore-backend/      Spring Boot 3.2.4，Java 21，JJWT 0.12.6
├── bookstore-frontend/     作业3 React/Vite 前端，已适配 JWT
├── database/               独立 bookstore_assignment4 数据库与演示书目
├── scripts/                初始化、启动、测试、HTTP 验证、截图、提交检查
├── docs/                   测试截图、真实请求记录、测试摘要和验证页面
├── README.md
├── 评分标准完成情况.md
└── 详细实现说明.md
```

## 启动

前提：JDK **21**、Maven 3.9、MySQL 8、Node.js/npm、Python 3.9+；将 `java`、`mvn`、`mysql`、`node`、`npm`、`python` 加入 PATH。以下命令在交付目录 `assignment4` 中执行。

1. 设置 JDK 21 和 MySQL 密码：

   ```powershell
   $env:JAVA_HOME = '你的 JDK 21 安装目录'
   $env:DB_PASSWORD = '你的 MySQL root 密码'
   python scripts/init-db.py
   ```

   初始化创建 `bookstore_assignment4`，不会修改作业3的 `bookstore`。已有表时脚本拒绝重复初始化，避免覆盖数据。若保留当前工作区布局，脚本也会以 UTF-8 读取交付目录上一级的 `passwd`，无需再次填写密码。非 root 用户使用 `DB_USERNAME`；远程 MySQL 需设置 `DB_HOST`、`DB_PORT`，并给后端设置对应的 `DB_URL`。

2. 启动后端：

   ```powershell
   ./scripts/start-backend.ps1
   ```

   默认监听 `http://localhost:8084`。启动脚本在 `%LOCALAPPDATA%/BookstoreAssignment4/jwt-secret.txt` 创建并复用随机 32 字节 JWT 签名密钥，密钥位于提交目录之外。已有 `JWT_SECRET` 环境变量时优先使用它；其值须是至少 32 字节随机数据的 Base64 编码。多个后端实例必须使用同一个密钥。

3. 另开终端启动前端：

   ```powershell
   ./scripts/start-frontend.ps1
   ```

   默认访问 `http://127.0.0.1:5174`。脚本使用锁文件执行 `npm ci`。若 PowerShell 限制脚本执行，可使用 `powershell -ExecutionPolicy Bypass -File scripts/start-backend.ps1` 等方式启动。

演示账号来自 SQL：普通用户 `demo / 123456`，管理员 `admin / admin123`。这两个密码仅为课程演示数据。

## 最小鉴权演示

在后端已启动的情况下：

```powershell
# 不带 Token：HTTP 401
curl.exe -i http://localhost:8084/api/books/1

# 登录并签发 JWT
$login = Invoke-RestMethod -Method Post -Uri http://localhost:8084/api/v1/users/login `
  -ContentType 'application/json' -Body '{"username":"demo","password":"123456"}'
$token = $login.data.accessToken

# 携带有效 Token：HTTP 200 + 图书 JSON
curl.exe -i -H "Authorization: Bearer $token" http://localhost:8084/api/books/1

# 实际请求线程：virtual=true，sessionCreated=false，javaVersion=21...
Invoke-RestMethod -Uri http://localhost:8084/api/v1/runtime -Headers @{Authorization="Bearer $token"}
```

`GET /api/v1/books/{id}` 同样可用，旧的 `GET /api/v1/book/{id}` 保留兼容。查询不存在的图书，在认证通过后返回 404。

## 自动验证

```powershell
# 不需要 MySQL 或真实大模型密钥；测试用 H2，真实嵌入式 Tomcat
./scripts/test-backend.ps1

# 需要已初始化的 MySQL 和正在运行的后端；默认 100 请求、100 客户端并发
python scripts/verify-http.py

# 前端生产构建
Push-Location bookstore-frontend
npm ci --no-audit --no-fund
npm run build
Pop-Location
```

重新生成浏览器截图及前端验证记录：

```powershell
python -m pip install playwright
# 默认使用已安装的 Microsoft Edge；也可 --browser-channel chrome
# 需要 Vite 前端也在运行
python scripts/verify-frontend.py
```

没有 Edge/Chrome 时，先执行 `python -m playwright install chromium`，再给这两个脚本添加 `--browser-channel chromium`。截图脚本启动临时本地文档服务器，直接请求真实后端，确认结果后截图；不会使用预填的模拟响应。`docs/verification.html` 也可通过 localhost 静态服务器访问进行人工检查。

整理并检查提交目录：

```powershell
```

脚本只复制源码、依赖声明与锁文件、SQL、复现脚本和测试记录，自动排除 `target`、`node_modules`、`dist`、第三方 JAR、真实密钥和 `详细实现说明.md`。输出已存在时拒绝覆盖；需要再次整理时使用 `--output` 指定新的目录。最终压缩 `private-submission-4`，无需压缩开发目录。

```text
private-submission-4/
├── 评分标准完成情况.md
└── assignment4/
    ├── bookstore-backend/
    ├── bookstore-frontend/
    ├── database/
    ├── scripts/
    ├── docs/
    └── README.md
```

## 配置

| 环境变量 | 用途 / 默认值 |
| --- | --- |
| `DB_URL` | 默认 `jdbc:mysql://localhost:3306/bookstore_assignment4?useUnicode=true&characterEncoding=UTF-8&serverTimezone=Asia/Shanghai` |
| `DB_USERNAME`、`DB_PASSWORD` | MySQL 用户，默认用户 root；密码由启动环境提供 |
| `JWT_SECRET` | Base64 签名密钥；启动脚本自动创建提交目录外的随机密钥 |
| `JWT_TTL_SECONDS` | Token 有效期，默认 3600 秒 |
| `BOOK_QUERY_DELAY_MS` | 图书详情查询的阻塞 I/O 模拟时长，默认 200 ms；0 关闭模拟 |
| `SERVER_PORT` | 后端端口，默认 8084 |
| `VITE_API_BASE_URL` | 前端后端地址，默认 `http://localhost:8084` |
| `DEEPSEEK_API_KEY` / `DEEPSEEK_API_KEY_FILE` | 原作业3 AI 助手密钥；可使用交付目录外的 `.deepseek_key` |
| `DEEPSEEK_MODEL` | 默认 `deepseek-v4-flash`；代码拒绝 pro 和任何非 flash 模型 |

作业4的图书查询、JWT 和虚拟线程验证无需调用大模型。保留的 AI 助手功能需要另行提供密钥，真实 API Key 不随作业提交。
