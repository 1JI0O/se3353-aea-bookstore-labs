> 公开整理版：移除了个人标识、私人会话和本机运行证据。文中实测数字属于原开发记录；当前复现请以 README 和仓库验证说明为准。

# 应用系统体系架构——作业 2 实现报告

> 项目：电子书城客服 AI 助手
>
> 实现目录：`assignment2/iteration3`
>
> 报告依据：作业 2 PDF、当前前后端源码、数据库初始化脚本与自动化测试
>
> 本次复核日期：2026 年 10 月 21 日

## 1. 作业目标与实现范围

本次作业在已有电子书城中加入一个能够查询业务数据的客服 AI 助手。用户以自然语言描述问题，模型根据后端提供的 Function Schema 选择工具并生成参数；后端接收 Tool Call，执行本地 Java 函数，将执行结果回传给模型；模型再依据结果组织中文回答，最终由前端同时展示回答与函数调用轨迹。

例如，用户输入：

> 帮我查一下 ISBN 为 9787536692930 的书还有多少本，顺便看看别家卖多少钱。

系统需要识别出“库存查询”和“竞争对手价格查询”两个意图，分别调用 `check_inventory(isbn)` 与 `get_competitor_price(isbn)`，取得数据后再生成答复。

### 1.1 作业要求与实现对应

| 作业要求 | 本项目实现 | 主要依据 |
| --- | --- | --- |
| 用 Python 或 Java 定义两个 Function/Skill | 使用 Java 实现库存查询与竞品价格查询，通过统一入口分发 | `BookstoreToolService.java` |
| 配置大模型的 Tool 列表 | 构造带描述、参数类型及必填约束的 JSON Schema，随模型请求发送 | `ToolSchemas.java`、`DeepSeekClient.java` |
| 前端自然语言对话 | 新增 `/assistant` 页面，支持发送问题和携带历史消息 | `AssistantPage.jsx`、`assistantService.js` |
| 拦截并打印函数名与参数 | 解析 `tool_calls`，生成执行轨迹，以前端 Function Call 卡片显示 | `AssistantService.java`、`ToolExecutionTrace.java` |
| 本地执行并回传模型 | 执行函数，将结果作为带有对应 `tool_call_id` 的 `tool` 消息追加到上下文 | `AssistantService.handleToolCall` |
| 显示模型最终回答 | 继续请求模型，取得自然语言回答并返回前端 | `AssistantService.chat`、`MessageBubble` |
| 异常处理与 Self-Correction | 结构化返回错误 ISBN、图书不存在、模拟超时等错误，让模型解释或请求更正 | 工具服务、编排服务与 System Prompt |

### 1.2 数据来源与功能边界

本次实现中的数据来源与处理职责如下：

- **库存来自业务数据库。** 运行时通过 Spring Data JPA 查询 MySQL 的 `books` 表，返回查询时的库存，不在助手代码中写死库存数值。
- **竞品价格来自本地确定性模拟。** 根据本店价格和 ISBN 计算模拟价格，结果中包含 `simulated: true`。
- **自然语言回答由模型生成。** 后端提供数据和调用协议，正常完成时的最终答复取自模型返回的 `content`。
- **工具错误也进入对话上下文。** 模型可以依据错误解释失败原因或请求更正参数。

这里的 Skill 指作业要求的业务函数，其运行形式是模型 API 中的 Function Calling。Java 函数在 Spring Boot 后端执行，数据库凭据和模型 API key 也由后端持有。

## 2. 项目基础与总体架构

### 2.1 技术选型

| 层次 | 技术 | 在本作业中的作用 |
| --- | --- | --- |
| 前端 | React 18、React Router 6 | 管理对话状态、页面组件和 `/assistant` 路由 |
| 页面组件 | Ant Design 5、Ant Design Icons | 实现输入框、按钮、状态提示与消息展示 |
| 前端开发与构建 | Vite 5、npm | 本地开发服务和生产资源构建 |
| 后端 | Java 17、Spring Boot 3.2.4、Spring Web | 提供 REST 接口，组织模型调用和业务函数执行 |
| 数据访问 | Spring Data JPA、MySQL Connector/J | 复用图书实体及 Repository 查询库存 |
| JSON 处理 | Jackson `ObjectMapper`、`JsonNode` | 构造 Schema、解析参数、序列化执行结果 |
| 模型接入 | Java 标准 `HttpClient` | 发送兼容 Chat Completions 格式的请求 |
| 测试 | JUnit 5、Mockito、AssertJ | 验证工具定义、业务函数、编排闭环与模型配置检查 |

模型名在工程配置中默认为 `deepseek-v4-flash`。这是当前工程采用的配置；本报告描述源码行为，不据此推断外部服务的最新模型目录。

### 2.2 模块关系

```mermaid
flowchart TD
    U[用户输入自然语言问题] --> P[React AssistantPage]
    P --> A[assistantService / fetch]
    A --> C[AssistantController]
    C --> S[AssistantService 对话编排]
    T[ToolSchemas 工具定义] --> S
    S --> M[DeepSeekClient / AiModelClient]
    M <--> L[模型 API]
    S --> B[BookstoreToolService]
    B --> R[BookRepository]
    R --> D[(MySQL books 表)]
    B --> F[竞品价格模拟算法]
    S --> O[回答 / 模型名 / 调用轨迹]
    O --> P
```

系统沿用原工程的前后端分离方式。前端访问书城后端，后端访问模型服务。模型提出工具调用请求后，真正的数据读取与函数分发由后端控制。

### 2.3 各模块职责

| 模块 | 主要职责 |
| --- | --- |
| `AssistantController` | 暴露聊天和 Schema 接口，统一包装响应，映射输入异常与模型异常 |
| `AssistantService` | 构造上下文、调用模型、识别 Tool Call、执行工具循环、收集轨迹 |
| `ToolSchemas` | 集中维护两个工具的名称、用途描述和参数约束 |
| `BookstoreToolService` | 规范化 ISBN、检查参数、分发函数、查询库存与计算模拟价格 |
| `AiModelClient` | 抽象模型调用接口，提供 `complete` 和 `modelName` |
| `DeepSeekClient` | 实现 HTTP 协议、配置读取、密钥读取、超时和响应处理 |
| `AiProviderException` | 表达模型服务失败，携带供控制器选择 HTTP 状态的布尔标记 |
| `AssistantPage` | 管理消息与输入状态，展示回答、参数、执行结果和异常提示 |

`AssistantService` 依赖 `AiModelClient` 接口，测试时可以注入假模型客户端，确定性验证“模型提出调用—本地执行—结果回传—模型回答”的过程，无需消耗真实 API 额度。

## 3. Function Schema 的设计与注册

### 3.1 工具定义

`ToolSchemas` 在构造时生成两个工具。以下 JSON 与源码定义一致：

```json
[
  {
    "type": "function",
    "function": {
      "name": "check_inventory",
      "description": "按 ISBN 查询电子书城数据库中的实时库存。用户询问库存、余量、是否有货时必须调用。",
      "parameters": {
        "type": "object",
        "properties": {
          "isbn": {
            "type": "string",
            "description": "10 位或 13 位 ISBN，可含连字符；不要传书名或其他文字。",
            "pattern": "^[0-9\\- ]{10,17}$"
          }
        },
        "required": ["isbn"],
        "additionalProperties": false
      }
    }
  },
  {
    "type": "function",
    "function": {
      "name": "get_competitor_price",
      "description": "按 ISBN 调用模拟竞争对手接口查询价格。用户询问别家、竞品或竞争对手价格时必须调用。",
      "parameters": {
        "type": "object",
        "properties": {
          "isbn": {
            "type": "string",
            "description": "10 位或 13 位 ISBN，可含连字符；不要传书名或其他文字。",
            "pattern": "^[0-9\\- ]{10,17}$"
          }
        },
        "required": ["isbn"],
        "additionalProperties": false
      }
    }
  }
]
```

`name` 用于后端精确分发，`description` 为模型提供选工具的语义依据，`parameters` 描述入参结构，`required` 表明 ISBN 不可省略，`additionalProperties: false` 告知模型不要附加未声明字段。

ISBN 使用字符串，便于保留前导零和连字符。Schema 正则提供字符与长度提示，后端还会进行规范化与业务校验。当前代码没有在本地执行完整 JSON Schema 校验，因此 Schema 声明与 Java 实际校验需要分别理解。

### 3.2 注册与检查方式

每次调用模型时，`DeepSeekClient.complete` 将定义放入请求的 `tools` 字段，同时设置 `tool_choice: "auto"`。模型可以根据问题选择工具，也可以在取得结果后直接回答。

`GET /api/v1/assistant/tools` 返回与模型请求共用的 `ToolSchemas.get()` 结果，便于现场检查。`get()` 返回 `deepCopy()`，避免调用方修改内部保存的工具定义。

## 4. 模型接入与上下文组织

### 4.1 模型请求协议

`DeepSeekClient` 使用 Java 标准 `HttpClient` 发送 POST 请求。默认 Base URL 为 `https://api.deepseek.com`；配置地址已经以 `/chat/completions` 结尾时直接使用，否则去掉末尾斜杠并追加该路径。

请求通过 `Authorization: Bearer ...` 传递后端读取的密钥，正文和响应均按 UTF-8 处理。请求体包含以下字段：

| 字段 | 值或来源 | 用途 |
| --- | --- | --- |
| `model` | 配置的模型名 | 选择模型 |
| `messages` | 系统提示、历史、当前问题及本轮工具消息 | 提供完整上下文 |
| `tools` | `ToolSchemas.get()` | 向模型注册两个函数 |
| `tool_choice` | `auto` | 允许模型判断是否调用工具 |
| `temperature` | `0.1` | 减少输出随机性 |

低温度不能保证每次调用顺序、数量和回答措辞完全一致。客户端从响应中读取 `choices[0].message`，将该消息交给编排服务继续处理。

### 4.2 System Prompt

固定的 `AssistantService.SYSTEM_PROMPT` 主要约束如下：

1. 使用简洁、友好的中文纯文本，不使用 Markdown 标记。
2. 询问库存时调用 `check_inventory`，询问竞品价时调用 `get_competitor_price`。
3. 同一问题需要两类数据时，同时提出两个调用，不编造库存或价格。
4. 工具返回 `success=false` 时说明原因，不把错误包装成成功结果。
5. ISBN 错误时请求用户更正；超时时说明模拟超时并建议重试。
6. 在最终回答中明确标注竞品价格是模拟数据。

提示词约束模型行为，后端执行参数检查和函数白名单分发。当前实现没有对最终自然语言再进行事实一致性校验。

### 4.3 历史消息与输入检查

请求结构为 `AssistantChatRequest(String message, List<AssistantHistoryMessage> history)`。服务拒绝空消息，并检查去除首尾空白后的当前消息长度，超过 2000 个字符时抛出输入异常。

上下文按以下顺序构造：

```text
后端固定 system 消息
→ history 中最后 12 条候选消息里的有效项
→ 本次 user 消息
→ 本轮模型和工具消息（调用过程中继续追加）
```

历史只允许 `user`、`assistant` 两种角色，无效角色、空内容和空条目会被过滤。截取发生在过滤之前，因此最终加入的有效历史可能少于 12 条。客户端传入的 `system` 或 `tool` 消息不会被直接采用。

多轮对话依靠前端回传历史文本。工具调用和结果保留在当前 HTTP 请求的模型上下文内；下一次前端请求只回传用户与助手的自然语言消息，不回传过去的完整工具协议记录。后端没有保存独立的会话数据库。

### 4.4 配置、密钥与模型名检查

| 环境变量 | 默认值或行为 | 用途 |
| --- | --- | --- |
| `DEEPSEEK_BASE_URL` | `https://api.deepseek.com` | 模型服务地址 |
| `DEEPSEEK_MODEL` | `deepseek-v4-flash` | 请求模型名 |
| `DEEPSEEK_API_KEY` | 空 | 直接提供密钥 |
| `DEEPSEEK_API_KEY_FILE` | 空 | 指定 UTF-8 密钥文件 |
| `DEEPSEEK_CONNECT_TIMEOUT_SECONDS` | `10` | HTTP 连接超时 |
| `DEEPSEEK_REQUEST_TIMEOUT_SECONDS` | `45` | 单次模型请求超时 |

密钥读取优先级为：非空直接配置值 → 显式配置的文件 → 从进程工作目录开始、最多检查 5 层目录中的 `.deepseek_key`。客户端构造时读取密钥，文件变化后需要重启。未找到密钥时可以构造客户端，但实际模型请求会返回配置错误。

客户端还在构造时检查模型名：去除首尾空白后不能为空；忽略大小写后，包含 `pro` 或不包含 `flash` 都会抛出异常。这是工程自行实现的名称约束，只检查字符串，不查询远程模型是否存在；作业 PDF 本身没有指定该模型名称。

## 5. Tool Call 编排与完整消息闭环

### 5.1 正常调用时序

```mermaid
sequenceDiagram
    participant U as 用户 / 前端
    participant S as AssistantService
    participant M as 模型 API
    participant T as BookstoreToolService
    participant D as MySQL
    U->>S: 问题 + 历史消息
    S->>M: messages + 两个 tools
    M-->>S: assistant.tool_calls（库存、竞品价）
    S->>T: execute(check_inventory, 参数)
    T->>D: findByIsbn(isbn)
    D-->>T: Book 当前数据
    T-->>S: 库存 JSON
    S->>T: execute(get_competitor_price, 参数)
    T->>D: 查询本店价格作为模拟基准
    D-->>T: Book 或空结果
    T-->>S: 模拟竞品价格 JSON
    S->>M: 原 assistant 消息 + 两条 tool 消息
    M-->>S: 最终中文回答
    S-->>U: reply + model + toolCalls
```

模型一次返回多个 Tool Call 时，后端通过 `for` 循环按顺序逐个执行。本次实现支持一条模型消息包含两个调用，本地函数没有使用多线程并行执行。

### 5.2 识别并解析模型返回值

编排服务先将模型返回的完整 assistant 消息复制进上下文，再检查 `tool_calls`。以下是双工具响应的协议示例；调用 ID 由模型服务产生，实际值不固定：

```json
{
  "role": "assistant",
  "content": null,
  "tool_calls": [
    {
      "id": "call_inventory_1",
      "type": "function",
      "function": {
        "name": "check_inventory",
        "arguments": "{\"isbn\":\"9787536692930\"}"
      }
    },
    {
      "id": "call_competitor_1",
      "type": "function",
      "function": {
        "name": "get_competitor_price",
        "arguments": "{\"isbn\":\"9787536692930\"}"
      }
    }
  ]
}
```

`function.arguments` 是**包含 JSON 文本的字符串**。代码读取后使用 `objectMapper.readTree(rawArguments)` 解析为 JSON 节点，再交给工具服务，避免用字符串截取处理参数。

每次调用读取三个关键字段：`id` 关联结果，`function.name` 选择函数，`function.arguments` 提供入参。模型生成的名称只进入 `switch` 分发，不作为 Java 方法名进行任意反射执行。

### 5.3 回传函数结果

每个函数执行后生成两种记录：`ToolExecutionTrace` 用于前端展示，`role: "tool"` 消息用于模型上下文。库存工具的回传示例为：

```json
{
  "role": "tool",
  "tool_call_id": "call_inventory_1",
  "content": "{\"success\":true,\"isbn\":\"9787536692930\",\"title\":\"三体\",\"stock\":88,\"available\":true,\"source\":\"bookstore_mysql\"}"
}
```

`tool_call_id` 保留原始调用 ID，`content` 是函数结果序列化后的 JSON 字符串。此前包含 `tool_calls` 的 assistant 消息也已加入上下文，因此模型能够将请求和结果配对。

两个工具执行后，第二次请求的上下文为：

```text
system
历史 user / assistant 消息
当前 user 问题
assistant：包含两个 tool_calls
 tool：库存结果，对应第一个调用 ID
 tool：竞品价格结果，对应第二个调用 ID
```

再次调用相同客户端后，如果模型不再请求工具，服务读取非空 `content`，返回 `AssistantChatResponse(reply, model, traces)`；如果仍有工具请求，则继续执行和追加结果。

### 5.4 次数限制的准确含义

源码设置 `MAX_TOOL_ROUNDS = 4`，但每次循环首先执行一次 `modelClient.complete`，因此准确含义是：**一次聊天最多进行 4 次模型请求，取得最终回答也计入其中。**

正常双工具查询通常只需 2 次模型请求：第一次提出两个调用，第二次根据结果回答。若前 3 次都请求工具，第 4 次必须直接生成回答才能成功结束；第 4 次仍请求工具时，代码执行完这些调用后抛出上限异常，不会再进行第 5 次模型请求。

该上限限制模型循环次数，不限制单条响应的调用数量，也不是整次聊天的总耗时限制。每次模型请求分别受到默认 45 秒请求超时的约束。

## 6. 本地业务函数的实现

### 6.1 统一分发入口与 ISBN 处理

统一入口为 `BookstoreToolService.execute(String functionName, JsonNode arguments)`，处理顺序如下：

1. 参数为空或不是 JSON 对象时，返回 `INVALID_ARGUMENTS`。
2. 读取 `isbn`，缺失时按空字符串处理。
3. 执行 `trim()`，删除半角连字符 `-` 和普通空格。
4. 检查规范化结果是否匹配 `(?:\d{10}|\d{13})`。
5. 校验通过后按函数名分发，未注册名称返回 `UNKNOWN_FUNCTION`。

例如，`978-7-5366-9293-0` 会转换为 `9787536692930`，`12345` 则返回 `INVALID_ISBN`。由于 ISBN 校验先于函数分发，未知函数同时带有错误 ISBN 时，会先得到 ISBN 错误。

当前校验检查数字和长度，没有实现 ISBN 校验位算法，也不支持末位为 `X` 的 ISBN-10。后端使用 `asText` 读取字段，没有严格拒绝所有非字符串类型；`additionalProperties: false` 也没有在本地再次强制执行。

### 6.2 `check_inventory(isbn)`：库存查询

库存函数调用新增的 Repository 方法：

```java
Optional<Book> findByIsbn(String isbn);
```

Spring Data JPA 根据方法名查询 `Book` 实体，实体映射到 `books` 表。助手复用已有的 `isbn`、`title`、`stock` 字段，没有单独增加库存表。

成功结果示例：

```json
{
  "success": true,
  "isbn": "9787536692930",
  "title": "三体",
  "stock": 88,
  "available": true,
  "source": "bookstore_mysql"
}
```

`88` 来自初始化数据，仅用于说明，运行时取数据库当前值。`available` 根据 `stock != null && stock > 0` 计算；库存为零时仍是成功查询，只是 `available=false`。找不到记录时返回 `BOOK_NOT_FOUND`，与库存为零区分。

“实时库存”指工具执行时读取业务数据库，不包含库存预占或购买承诺。当前 DDL 没有给 ISBN 建立唯一约束，演示依赖种子数据中的 ISBN 唯一。

### 6.3 `get_competitor_price(isbn)`：价格模拟

竞品工具先检查保留 ISBN `9780000000002`，命中则立即返回模拟超时；否则从本店读取该书价格作为基准，查不到时根据 ISBN 派生兜底基准价。

设 `h` 为规范化 ISBN 的 Java `String.hashCode()`，算法为：

```text
若本店存在该书：basePrice = 本店当前价格
否则：basePrice = (2000 + floorMod(h, 18001)) / 100

adjustmentPercent = floorMod(h, 17) - 8
multiplier = (100 + adjustmentPercent) / 100
competitorPrice = basePrice × multiplier，保留 2 位小数，HALF_UP
```

兜底基准价范围是 20.00～200.00 元，调整比例范围是 -8%～+8%。金额使用 `BigDecimal` 计算并舍入，避免二进制浮点误差。

数据库中《三体》价格为 49.00 元时，该 ISBN 对应 -6% 调整，模拟竞品价为 `49.00 × 0.94 = 46.06` 元：

```json
{
  "success": true,
  "isbn": "9787536692930",
  "title": "三体",
  "competitor": "模拟竞争书店",
  "price": 46.06,
  "currency": "CNY",
  "simulated": true
}
```

同一 ISBN 在**本店基准价格不变**时得到相同结果，便于复现；本店价格变化时，模拟价格也会变化。查不到本店图书仍能返回兜底模拟价，但结果不含 `title`，不代表验证了其他书店真实存在该书。

## 7. 后端 API 与数据结构

### 7.1 聊天接口

```http
POST /api/v1/assistant/chat
Content-Type: application/json
```

请求示例：

```json
{
  "message": "帮我查 ISBN 9787536692930 的库存和别家价格",
  "history": []
}
```

`history` 可以省略或为 `null`，多轮时每项包含 `role` 和 `content`。当前消息单独放在 `message`，前端发送时的历史来自本次用户消息加入界面之前的列表，因此不会在这一步重复加入当前问题。

以下是完整响应示例。回答措辞与调用 ID 用于协议说明，数值按初始化数据推导，不是本次复核保存的真实模型响应：

```json
{
  "success": true,
  "message": "AI 助手回答成功",
  "data": {
    "reply": "《三体》当前库存 88 本，有货。模拟竞争书店的价格为 46.06 元，此价格为模拟数据。",
    "model": "deepseek-v4-flash",
    "toolCalls": [
      {
        "callId": "call_inventory_1",
        "functionName": "check_inventory",
        "arguments": { "isbn": "9787536692930" },
        "result": {
          "success": true,
          "isbn": "9787536692930",
          "title": "三体",
          "stock": 88,
          "available": true,
          "source": "bookstore_mysql"
        },
        "status": "success"
      },
      {
        "callId": "call_competitor_1",
        "functionName": "get_competitor_price",
        "arguments": { "isbn": "9787536692930" },
        "result": {
          "success": true,
          "isbn": "9787536692930",
          "title": "三体",
          "competitor": "模拟竞争书店",
          "price": 46.06,
          "currency": "CNY",
          "simulated": true
        },
        "status": "success"
      }
    ]
  }
}
```

最外层 `success` 表示聊天接口是否正常完成，工具自己的 `result.success` 表示业务函数是否成功。即使工具失败，只要模型成功解释并给出答复，聊天仍可返回 HTTP 200、外层 `success=true`，对应工具轨迹则为 `status: "error"`。

### 7.2 工具定义接口

```http
GET /api/v1/assistant/tools
```

响应使用 `ApiResponse` 包装，`message` 为“Function Schema 查询成功”，`data` 为两个工具对象组成的数组，与模型请求共用同一工具定义来源。

### 7.3 DTO 设计

| DTO | 字段 | 用途 |
| --- | --- | --- |
| `AssistantChatRequest` | `message`、`history` | 接收问题与历史 |
| `AssistantHistoryMessage` | `role`、`content` | 表达一条精简历史消息 |
| `AssistantChatResponse` | `reply`、`model`、`toolCalls` | 返回回答、配置模型名和轨迹 |
| `ToolExecutionTrace` | `callId`、`functionName`、`arguments`、`result`、`status` | 表达一次解析与执行结果 |
| `ApiResponse<T>` | `success`、`message`、`data` | 复用原工程的统一响应格式 |

前四个 DTO 使用 Java `record`。轨迹参数是解析后的原始模型参数，工具内部规范化后的 ISBN 体现在执行结果中。返回的 `model` 来自配置的 `modelName()`，没有独立校验远程响应中的模型标识。

## 8. 前端界面与交互实现

### 8.1 路由与页面入口

`App.jsx` 新增 `/assistant` 路由，位于 `AppLayout` 下，没有放入 `RequireAuth` 或 `RequireRole` 分支。普通用户和管理员的侧栏菜单都加入“AI 助手”，未登录用户也可直接访问。

页面复用书城导航布局，包含标题、对话区域和输入区域，与原有业务页面集成。

### 8.2 消息状态与发送过程

`AssistantPage` 使用四组主要状态：`messages` 保存消息，`input` 保存输入，`loading` 表示正在请求，`error` 保存接口错误。

发送流程为：

1. 对输入执行 `trim()`，空输入或正在发送时返回。
2. 清除旧错误和输入框，将用户问题立即加入消息列表。
3. 设置加载状态，调用 `sendAssistantMessage(content, history)`。
4. 从响应 `data` 取出 `reply`、`model` 和 `toolCalls`，加入助手消息。
5. 请求失败时显示错误，在 `finally` 中结束加载状态。

输入框上限为 2000 字符，Enter 发送、Shift+Enter 换行。请求中禁用输入并显示加载文字，避免重复发送。空白页提供“库存与竞品价”“错误 ISBN”“模拟超时”三个快捷示例，点击即发送。

`history` 用 `useMemo` 从当前消息提取，只保留 `role` 和 `content`。轨迹和模型标签用于展示，不会作为下一次聊天的独立字段回传。消息保存在组件内存中，刷新或卸载页面后不会保留。

### 8.3 函数调用轨迹

`MessageBubble` 区分用户与助手。助手消息先展示 `ToolTrace` 卡片，再展示回答，最后显示配置模型名。

每个工具卡片使用默认展开的 `<details>`，包含：

- Function Call 序号和函数名。
- 根据 `trace.status` 显示的“执行成功”或“执行异常”标签。
- 通过 `JSON.stringify(..., null, 2)` 排版的调用参数。
- 本地函数结果，以及“已回传模型”的说明。

通过这些内容，可以核对模型选择了什么工具、传入了什么参数、后端返回了什么结果。`callId` 随 API 返回并用于组件 key，卡片没有单独打印该 ID。

聊天采用一次性 HTTP 响应：请求期间显示加载文字，后端取得最终回答后才将回答和全部轨迹一起返回。当前没有逐 token 流式输出，也没有在函数刚执行时即时推送轨迹。

### 8.4 样式与后端连接

`AssistantPage.css` 实现消息滚动、两类气泡、成功绿色卡片、失败红色卡片与 JSON 横向滚动。宽度小于 800px 时，工具参数和结果改为单列，输入区改为纵向排列。

`assistantService.js` 复用通用 `request`，向 `/api/v1/assistant/chat` 发 JSON 请求。API 地址默认 `http://localhost:8080`，可用 `VITE_API_BASE_URL` 改写。开发环境由后端 `CorsConfig` 允许本机 `localhost`、`127.0.0.1` 来源跨域访问，未配置 Vite API 代理。

## 9. 异常处理与 Self-Correction

### 9.1 工具错误分类

| 错误码 | 触发条件 | 后续处理 |
| --- | --- | --- |
| `INVALID_ARGUMENTS` | 参数不是 JSON 对象 | 回传模型解释 |
| `INVALID_ISBN` | 规范化后不是 10 位或 13 位数字 | 请求用户更正 ISBN |
| `BOOK_NOT_FOUND` | 库存查询无匹配记录 | 说明没有找到图书 |
| `COMPETITOR_TIMEOUT` | 竞品查询命中保留 ISBN | 标记可重试，说明模拟超时 |
| `UNKNOWN_FUNCTION` | ISBN 合法，但函数名未注册 | 拒绝执行并返回错误 |
| `MALFORMED_TOOL_ARGUMENTS` | 参数字符串不能解析为 JSON | 保留原文，允许模型修正 |
| `TOOL_EXECUTION_ERROR` | 本地执行发生未预期运行时异常 | 返回通用失败信息 |

工具服务产生的错误包含 `success`、`errorCode`、`message`、`retryable`、`suggestedAction`。编排层产生的后两类错误包含前四个字段，不带 `suggestedAction`。解析失败的参数在轨迹中以 `{ "raw": "原始参数文本" }` 保存。

### 9.2 错误 ISBN 的处理路径

输入 `ISBN 12345 还有库存吗？` 时可能有两条路径：模型先发现位数错误，直接请求有效 ISBN；或者模型仍调用工具，由工具返回：

```json
{
  "success": false,
  "errorCode": "INVALID_ISBN",
  "message": "ISBN 格式错误，请提供 10 位或 13 位数字 ISBN（可包含空格或连字符）",
  "retryable": false,
  "suggestedAction": "请用户检查并更正 ISBN"
}
```

后一条路径将错误作为 `tool` 消息回传模型，再由模型解释并请求更正。模型预检查直接回复时，`toolCalls` 可以为空；因此，前端出现纠正文字并不能单独证明执行过函数。现有工具单元测试能够确定性验证本地错误分支。

`retryable=false` 表示直接用原参数重试没有意义，用户更正后仍可重新查询。

### 9.3 模拟超时与部分成功

保留 ISBN `9780000000002` 的竞品结果为：

```json
{
  "success": false,
  "errorCode": "COMPETITOR_TIMEOUT",
  "message": "模拟竞争对手接口请求超时，请稍后重试",
  "retryable": true,
  "suggestedAction": "建议用户稍后重试"
}
```

这是立即返回预设错误的故障注入，没有真正发出竞品 HTTP 请求或等待网络超时，用来稳定演示“依赖失败—错误回传—模型解释”。

每个调用有独立的结果和轨迹，一次响应里的两个工具可以分别成功或失败。某个工具返回 `success=false` 不阻止后续工具执行。`retryable=true` 只是提示，后端没有固定次数的自动重试、指数退避或等待机制；是否继续调用由模型响应和循环上限共同决定。

### 9.4 模型服务与 HTTP 异常

控制器将 `IllegalArgumentException` 映射为 400，将 `AiProviderException` 按 `isTimeout()` 映射为 504 或 502。失败响应仍用 `ApiResponse.fail`，`data` 为 `null`。

| 情况 | 当前代码的处理 |
| --- | --- |
| 当前消息为空或过长 | HTTP 400 |
| API key 未配置 | HTTP 502 |
| 请求超时、线程中断、`IOException` | HTTP 504；中断时恢复线程中断标志 |
| 模型返回 HTTP 408、429 或 5xx | 被视为可重试，复用异常布尔标记后映射为 504 |
| 模型返回其他非 2xx 状态 | HTTP 502 |
| 响应缺少 `choices[0].message` | HTTP 502 |
| 没有工具调用且回答为空 | HTTP 502 |
| 达到次数上限仍没有最终回答 | HTTP 502 |

当前异常字段叫 `timeout`，HTTP 错误处理还用它传递“可重试”含义，所以 429 和部分 5xx 也会映射到 504。响应 JSON 解析失败属于 `IOException` 处理范围，同样可能走到 504。这是现有实现的分类方式，不能概括为只有网络超时才返回 504。

业务工具错误通常交给模型继续解释；模型服务本身失败时，后端无法继续生成回答，前端通过可关闭的错误提示显示原因。若后续模型请求失败，此前收集的轨迹也不会通过成功响应返回。

## 10. 测试设计、执行结果与证据边界

### 10.1 现有自动化测试

助手相关测试共 8 项，分布在 4 个类中：

| 测试类 | 数量 | 验证内容 |
| --- | --- | --- |
| `ToolSchemasTest` | 1 | 工具名称、非空描述、参数对象类型、ISBN 字符串类型及必填项 |
| `BookstoreToolServiceTest` | 4 | ISBN 规范化与库存读取、非法 ISBN、保留 ISBN 超时、价格稳定性与模拟标记 |
| `AssistantServiceTest` | 1 | 解析参数、执行函数、保留调用 ID、回传库存结果、返回最终答复 |
| `DeepSeekClientTest` | 2 | 拒绝 Pro 模型名与不含 Flash 的模型名 |

原有 `UserServiceImplTest` 另有 3 项，覆盖注册成功、重复用户名与登录密码错误。整个后端合计 **11 项，其中助手新增测试 8 项**。

库存测试使用 Mockito 提供 Repository 结果；编排测试用 `StubModelClient` 返回两阶段确定响应。库存 88 本是测试夹具，不是测试期间访问真实 MySQL 得到的值。

### 10.2 关键闭环测试如何验证回传

`AssistantServiceTest` 的假模型第一次返回 `check_inventory` 调用，第二次返回“《三体》当前库存 88 本。”。测试客户端保存各次上下文快照，检查第二次请求的最后一条消息：

- `role` 必须为 `tool`。
- `tool_call_id` 必须为原来的 `call_inventory_1`。
- `content` 必须包含序列化后的 `"stock":88`。
- 返回轨迹包含正确函数名和 ISBN，最终回答与第二次模型响应一致。

这直接验证了结果进入下一次模型请求。现有编排测试使用单工具，尚未单独覆盖双工具、非法 JSON、第四次仍请求工具等全部分支。

### 10.3 本次重新执行结果

本次修订在 `assignment2/iteration3/bookstore-backend` 实际执行：

```powershell
mvn -o test
```

`-o` 表示使用本机已缓存依赖离线运行，执行结果为：

```text
Tests run: 11, Failures: 0, Errors: 0, Skipped: 0
BUILD SUCCESS
```

报告位于 `bookstore-backend/target/surefire-reports/`。本次只完善文档并复核测试，没有修改业务代码。

### 10.4 既有记录与本次验证的区别

原实现说明及[评分标准完成情况](评分标准完成情况.md)记录过 `mvn clean test` 通过、`npm run build` 成功，以及真实模型双工具调用、错误 ISBN 纠正和模拟超时的端到端验证。

这些作为项目已有验证记录保留。本次重新执行了后端测试，没有重新安装前端依赖、构建前端，也没有重新启动数据库或调用真实模型。因此本文接口 JSON 与回答示例均用于说明结构，不作为本次真实 API 响应或最新端到端运行证据。复现步骤如下。

## 11. 环境准备、启动与演示

以下命令以仓库根目录 `homework` 为起点，适用于 PowerShell。也可参阅[运行与演示说明](docs/assignment2-run-guide.md)。

### 11.1 依赖与数据库

需要 Java 17 或更高版本、Maven、Node.js 18 或更高版本、npm、MySQL 8，以及可访问模型服务的 API key。工程依赖版本以 `pom.xml`、`package.json` 为准。

数据库结构和种子数据在 `assignment2/iteration3/database/bookstore.sql`。该脚本包含 `DROP TABLE`，应在演示数据库中初始化，已有需要保留的数据时不应直接重复导入。应用配置 `ddl-auto=none`、`spring.sql.init.mode=never`，启动时不会自动建表或导入脚本。

初始化数据包含《三体》的 ISBN `9787536692930`、价格 49.00 元、库存 88 本，可用于演示两个函数。

### 11.2 启动后端

```powershell
Set-Location assignment2/iteration3/bookstore-backend

# 使用已有本地文件提供凭据，按 UTF-8 读取。
$env:DB_PASSWORD = 'YOUR_DB_PASSWORD'
$env:DEEPSEEK_API_KEY = 'YOUR_DEEPSEEK_API_KEY'
$env:DEEPSEEK_MODEL = 'deepseek-v4-flash'

mvn spring-boot:run
```

文件读取命令要求文件存在；没有文件时，在终端或运行配置中直接提供 `DB_PASSWORD`、`DEEPSEEK_API_KEY` 即可。数据库用户名默认 `root`，地址默认本机 3306 的 `bookstore` 库，可用 `DB_USERNAME`、`DB_URL` 覆盖。后端端口默认 8080，可用 `SERVER_PORT` 覆盖。

### 11.3 启动前端

另开一个从仓库根目录开始的 PowerShell：

```powershell
Set-Location assignment2/iteration3/bookstore-frontend
npm ci
npm run dev
```

访问 Vite 显示的地址，默认可进入 `http://127.0.0.1:5173/assistant`。后端地址变化时，在前端启动前设置 `VITE_API_BASE_URL`，该变量仅用于业务后端地址，不保存模型密钥。

### 11.4 独立检查接口

```powershell
# 查看运行时工具定义
Invoke-RestMethod -Uri 'http://localhost:8080/api/v1/assistant/tools'

# UTF-8 发送问题，展开完整响应
$assistantBody = @{
    message = '帮我查 ISBN 9787536692930 的库存和别家价格'
    history = @()
} | ConvertTo-Json -Depth 10

$assistantResponse = Invoke-RestMethod `
    -Uri 'http://localhost:8080/api/v1/assistant/chat' `
    -Method Post `
    -ContentType 'application/json; charset=utf-8' `
    -Body ([System.Text.Encoding]::UTF8.GetBytes($assistantBody))

$assistantResponse | ConvertTo-Json -Depth 20
```

### 11.5 演示用例与检查点

| 场景 | 输入或操作 | 检查点 |
| --- | --- | --- |
| 双工具正常查询 | “帮我查一下 ISBN 为 9787536692930 的书还有多少本，顺便看看别家卖多少钱” | 两个函数轨迹；库存来自数据库；竞品价格标记模拟；回答包含两类结果 |
| 连字符 ISBN | “查 ISBN 978-7-5366-9293-0 的库存” | 规范化后查询同一本书 |
| 错误 ISBN | “ISBN 12345 还有库存吗？” | 模型直接请求更正，或返回 `INVALID_ISBN` 后再请求更正 |
| 模拟超时 | “查一下 ISBN 9780000000002 的竞争对手价格” | `COMPETITOR_TIMEOUT` 轨迹；说明模拟超时并建议重试 |
| 多轮补充查询 | 首轮查某 ISBN 库存，再问“那别家卖多少钱？” | 携带历史文本，由模型结合上下文发起竞品调用 |
| 数据一致性 | 在原有管理功能修改库存后重新查询 | 返回新库存，记录操作前后数据库实际值 |

多轮意图理解和工具组织由模型决定，应检查实际 `toolCalls`。若只验证本地逻辑，可先运行无需数据库与真实模型的单元测试。

### 11.6 常用验证命令

后端目录执行：

```powershell
mvn clean test
```

前端目录执行：

```powershell
npm run build
```

Maven 依赖已经缓存时，也可使用本次复核的 `mvn -o test`。首次搭建则需要联网获取依赖。

## 12. 源码位置与改动关系

以下路径相对 `assignment2/iteration3`。工程保留其他阶段的书城功能，本报告聚焦作业 2 的 AI 助手增量。

| 路径 | 作用 |
| --- | --- |
| `bookstore-backend/src/main/java/org/sjtu/se/bookstore/assistant/AiModelClient.java` | 模型接口抽象 |
| `bookstore-backend/src/main/java/org/sjtu/se/bookstore/assistant/AiProviderException.java` | 模型异常 |
| `bookstore-backend/src/main/java/org/sjtu/se/bookstore/assistant/DeepSeekClient.java` | HTTP 接入与配置读取 |
| `bookstore-backend/src/main/java/org/sjtu/se/bookstore/assistant/ToolSchemas.java` | Function Schema |
| `bookstore-backend/src/main/java/org/sjtu/se/bookstore/assistant/BookstoreToolService.java` | 参数检查、库存查询、模拟价格 |
| `bookstore-backend/src/main/java/org/sjtu/se/bookstore/assistant/AssistantService.java` | 对话编排与轨迹生成 |
| `bookstore-backend/src/main/java/org/sjtu/se/bookstore/controller/AssistantController.java` | 对外接口 |
| `bookstore-backend/src/main/java/org/sjtu/se/bookstore/dto/Assistant*.java` | 请求、历史、回答 DTO |
| `bookstore-backend/src/main/java/org/sjtu/se/bookstore/dto/ToolExecutionTrace.java` | 工具轨迹 DTO |
| `bookstore-backend/src/main/java/org/sjtu/se/bookstore/repository/BookRepository.java` | 增加 ISBN 查询 |
| `bookstore-backend/src/main/resources/application.properties` | 模型和超时配置 |
| `bookstore-backend/src/test/java/org/sjtu/se/bookstore/assistant/` | 四组助手测试 |
| `bookstore-frontend/src/pages/AssistantPage.jsx`、`AssistantPage.css` | 对话页面和样式 |
| `bookstore-frontend/src/services/assistantService.js` | 后端聊天请求 |
| `bookstore-frontend/src/App.jsx` | 助手路由 |
| `bookstore-frontend/src/components/AppLayout.jsx` | 两类用户菜单入口 |
| `docs/assignment2-run-guide.md` | 简版运行说明 |

核心入口：[对话编排](bookstore-backend/src/main/java/org/sjtu/se/bookstore/assistant/AssistantService.java)、[本地工具](bookstore-backend/src/main/java/org/sjtu/se/bookstore/assistant/BookstoreToolService.java)、[模型客户端](bookstore-backend/src/main/java/org/sjtu/se/bookstore/assistant/DeepSeekClient.java)、[前端页面](bookstore-frontend/src/pages/AssistantPage.jsx)。

## 13. 评分点逐项说明

| 评分点 | 实现依据 | 可核验方式 |
| --- | --- | --- |
| A：Function Schema，1 分 | 两个工具含描述、对象参数、字符串 ISBN 和必填约束 | 查看 `ToolSchemas`、访问 `/tools`、运行 Schema 测试 |
| B：接收并解析 Tool Call，1 分 | 读取 `tool_calls`，Jackson 解析参数，保留调用 ID | 查看 `handleToolCall`、前端参数卡片与编排测试 |
| C：本地函数模拟逻辑，1 分 | 库存复用数据库，竞品采用确定性算法与故障注入 | 查看工具服务、运行 4 项工具测试 |
| D：结果回传并生成回答，1 分 | 追加关联 ID 的 `tool` 消息，再次调用模型 | 检查测试捕获的第二次请求，真实运行核对回答 |
| E：异常与 Self-Correction，1 分 | 处理错误 ISBN、模拟超时、非法参数和模型失败 | 演示错误路径，检查错误轨迹与解释 |

这些对应关系说明代码覆盖了五类要求；单元测试通过并不表示已验证所有真实模型与网络场景。

## 14. 实现边界与后续改进

当前已经完成自然语言提问、模型选工具、本地执行、结果回传和最终回答的闭环，后续可继续完善：

1. **参数校验：** 支持 ISBN-10 的 `X`、校验位，严格检查参数类型和额外字段。
2. **协议校验：** 检查 Tool Call ID 非空、类型及结构，避免异常响应进入后续协议。
3. **异常分类：** 分开超时与可重试标记，区分连接失败、解析错误、限流和服务端错误。
4. **调用预算：** 在次数上限之外，增加单次工具数量与整次聊天总耗时限制。
5. **测试覆盖：** 补充双工具、非法 JSON、未知函数、图书不存在、历史过滤及上限测试，保存真实端到端请求响应记录。
6. **对话与展示：** 根据需要增加会话持久化、流式回答和分阶段轨迹；部署时按访问范围加入身份校验与调用配额。
7. **数据约束：** 确认历史数据无重复后，为 ISBN 增加相应数据库约束。

这些是现有实现的改进方向，不计作已完成功能。

## 15. 提交说明

作业 PDF 要求提交本人编写的源码、脚本与文档，不压缩整个工程或附带第三方 Jar。提交材料应包含新增与修改的前后端源码、测试、必要配置说明、本报告和[评分标准完成情况](评分标准完成情况.md)。

打包时排除 `node_modules`、`target`、`dist`、第三方 Jar、本地缓存、`.deepseek_key` 与 `passwd`，通过环境变量或独立本地文件提供凭据。本报告没有包含实际密钥或数据库口令。

本次修订更新 `assignment2/作业2实现说明.md`，既有提交目录与 ZIP 不会随 Markdown 自动同步；使用新报告提交时，应将本文件加入重新生成的提交包。
