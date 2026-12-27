> 公开整理版：移除了个人标识、私人会话和本机运行证据。文中实测数字属于原开发记录；当前复现请以 README 和仓库验证说明为准。

# 作业 3 实现报告：把书店 AI 助手改造成能查书、查政策的导购 Agent

> 阅读对象：自己。本文用来理解工程、回看代码和继续修改，不按提交材料的口吻堆砌“已完成”。
>
> 整理与核验日期：2026-10-21。依据是当前源码、作业原题、与作业 2 的文件差异，以及本次执行的后端单元测试。历史运行记录单独标明，不当作本次重新联调的结果。

## 1. 先说明这个项目究竟实现了什么

作业 3 在已有在线书店里实现了一个导购 Agent。用户可以用一句话同时问两类事情：一类是“有什么书、多少钱、还有多少库存”，另一类是“拆封后能不能退、积分怎么算”。后端让大模型调用本地工具取得数据，再根据工具返回的结果组织回答。

题目给出的典型问题是：

> 我想买一本关于微服务的书，另外如果我买了不喜欢，拆了塑封还能退吗？

当前工程对这个问题的预期处理过程是：

1. 从 MySQL 现有书目里搜索“微服务”。
2. 把查到的书名、价格、库存作为工具结果交给模型。
3. 检索本地退换货政策，取出与“拆封、不喜欢、退货”相关的原文片段。
4. 再把政策原文交给模型，由模型生成一份同时回答购书和退货问题的中文回复。
5. 将工具名称、参数、返回结果和公开的动作说明一起显示在页面上。

这里有三个需要先分清的概念：

| 概念 | 在这个工程里具体是什么 |
| --- | --- |
| Function Calling | 模型返回工具名和 JSON 参数，Java 代码执行对应函数，再把结果返回模型 |
| RAG | 将政策文本预先切块、向量化；提问时找相关片段，再让模型依据片段回答 |
| ReAct 循环 | 模型提出动作 → 本地执行 → 返回 Observation → 模型继续选择动作或给出答案 |

三个概念在一次请求里配合工作。RAG 是政策工具内部的实现方式，Function Calling 是模型与 Java 工具之间的协议，ReAct 是把多轮模型调用和工具执行组织起来的流程。

**这套实现的重点是数据取得和执行过程。** 它没有训练自己的大模型，也没有引入 LangChain、LangGraph 或外部向量数据库；主要靠 Spring 管理的 Java 对象、Jackson JSON 和一个有界循环完成编排。

### 1.1 这份报告里的目录约定

外层 `assignment3/` 存放作业 PDF 和说明文档，里面还有一层同名目录，才是真正工程：

```text
assignment3/                          ← 本报告所在目录
├── 作业3_AEA.pdf                      ← 本次 Agent 作业原题
├── 作业3实现报告.md                   ← 本文
├── 作业3_详细工作说明.md              ← 原有工作说明
├── 评分标准完成情况.md                ← 原有评分核对
└── assignment3/                       ← 工程根目录，下文记为 P
    ├── bookstore-backend/             ← 下文记为 B
    ├── bookstore-frontend/            ← 下文记为 F
    ├── database/
    └── docs/
```

下文的 `B/src/main/java/.../assistant/` 中，省略部分都是 `org/sjtu/se/bookstore`。文末提供可点击的源码索引。

还要区分两个“3”：工程里带有“迭代 3”的旧 PDF 和旧说明，讲的是在线书店综合验收；外层的 `作业3_AEA.pdf` 才是这次 RAG + Agent 作业要求。不能因为名称相近就把整个书店系统都算成本次新增功能。

### 1.2 相比作业 2，哪些东西真的变了

本次阅读对 `assignment2/iteration3/` 与 `assignment3/assignment3/` 的源码、构建配置和 SQL 做了内容比较。主要变化如下：

| 部分 | 作业 2 的实现 | 作业 3 的实现 |
| --- | --- | --- |
| 助手任务 | 按 ISBN 查库存、查模拟竞品价 | 按模糊主题找书、检索本店政策 |
| 工具执行类 | `BookstoreToolService` | 新增 `GuideToolService`，当前助手改为使用它 |
| 对模型注册的工具 | `check_inventory`、`get_competitor_price` | `search_book_catalog`、`query_store_policy` |
| 工具关系 | 同一问题可以请求两类数据 | 对识别出的复合问题要求先查书，再查政策 |
| Agent 状态 | 通用工具循环 | 增加必需步骤判断、执行完成标志、当前工具限制 |
| 循环预算 | 4 次循环 | 6 次循环 |
| 政策知识 | 没有本次政策索引 | 新增 `store-policy.txt` 和 `PolicyIndex` |
| 轨迹 | 工具名、参数、结果等 | 增加 `round`、`thought` 和逐轮 INFO 日志 |
| 前端 | 已有 AI 聊天页、路由和服务封装 | 调整问题示例、导购文案和轨迹展示 |
| 演示数据 | 基础书目 | 新增可重复执行的微服务演示书目脚本 |
| 图书显示 | 直接使用封面字段 | 封面为空时显示“暂无封面”占位 |

`DeepSeekClient`、`AiModelClient`、聊天 DTO、`/assistant` 路由和前端请求封装都已有基础，本次是在这些代码上继续改造。模型名称限制和密钥读取也属于沿用能力。

旧的 `BookstoreToolService` 仍然保留，也仍有测试，但当前 `AssistantService` 不再依赖它；仅保留一个 Spring Bean 并不等于把它的函数开放给了模型。

## 2. 整体结构与一次请求经过的组件

### 2.1 技术栈与职责

| 位置 | 使用的技术 | 实际职责 |
| --- | --- | --- |
| 页面 | React 18、React Router 6、Ant Design 5 | 路由、聊天状态、输入和轨迹展示 |
| 开发与构建 | Vite 5、npm | 开发服务器和前端打包 |
| HTTP 通信 | 浏览器原生 `fetch` | 前端调用本地 Spring Boot API |
| 后端 | Java 17 项目配置、Spring Boot 3.2.4 | REST 接口、依赖注入、业务服务 |
| JSON | Jackson `ObjectMapper` / `JsonNode` | 构造模型请求、读取工具参数、保存轨迹 |
| 数据库访问 | Spring Data JPA、MySQL | 查询真实书目，支持原有购物业务 |
| 模型访问 | Java `HttpClient` | 调用配置的 Chat Completions 接口 |
| 政策检索 | Java 内存数组和 Map | 文档分块、TF-IDF 哈希向量、相似度计算 |
| 测试 | JUnit 5、Mockito、AssertJ | 假模型、假 Repository 与真实本地政策索引的组合测试 |

`pom.xml` 没有新增 Agent 或向量检索框架依赖。整个 RAG 算法就在 `PolicyIndex.java` 中，适合直接沿着方法阅读。

### 2.2 架构图

```mermaid
flowchart TD
    U[用户输入] --> FE[AssistantPage.jsx]
    FE --> FS[assistantService.js / api.js]
    FS --> C[AssistantController]
    C --> A[AssistantService：状态与循环]
    A --> M[接口 AiModelClient]
    M --> D[DeepSeekClient]
    D --> L[外部模型服务]
    A --> S[ToolSchemas：本轮可用工具]
    A --> T[GuideToolService：本地工具执行]
    T --> R[BookRepository]
    R --> DB[(MySQL books)]
    T --> I[PolicyIndex：内存向量检索]
    TXT[store-policy.txt] --> I
    T --> O[Observation JSON]
    O --> A
    A --> OUT[最终回复与 toolCalls]
    OUT --> FE
```

图里最值得理解的是：**模型本身不连接 MySQL，也不打开政策文件。** 模型只知道工具说明，并返回“请调用这个函数，参数是这些”；后端才决定是否允许执行、如何执行、如何回传。

### 2.3 为什么分成这几个类

`AssistantController` 负责 HTTP 边界；`AssistantService` 负责请求内的上下文与步骤；`GuideToolService` 负责工具参数检查和数据组织；`PolicyIndex` 负责检索算法；`DeepSeekClient` 负责外部模型协议。将它们分开后，换政策检索算法不需要重写聊天页面，测试步骤顺序也不需要真的请求模型。

`AssistantService` 依赖 `AiModelClient` 接口。Spring 在运行时注入 `DeepSeekClient`，测试则传入 `StubModelClient`。这是接口与实现分离在这个模块中最直接的用途。

原有用户、订单、购物车等模块采用 `Service` 接口加 `impl` 实现类。新助手模块没有为每个类都增加同名接口；不能把“原有服务有接口”扩展成“工程中所有服务都做了接口分离”。

本地循环变量、消息列表和轨迹列表都在 `chat()` 方法内创建，不存在一个所有用户共用的聊天历史字段。政策索引则在构造后供请求重复读取。

## 3. 前端：用户输入如何变成后端请求

### 3.1 路由与入口

`F/src/App.jsx` 将 `/assistant` 挂在 `AppLayout` 下面、`RequireAuth` 外面，因此这个页面无需登录。顾客与管理员菜单都提供“AI 助手”入口。

这也与工具职责相符：它只查询公共书目和演示政策，不查询个人订单或进行购买操作。

### 3.2 页面维护的四个状态

`AssistantPage` 用四个 `useState` 保存：

| 状态 | 含义 |
| --- | --- |
| `messages` | 当前页面里的用户消息、助手答复及每条答复附带的轨迹 |
| `input` | 正在编辑的输入 |
| `loading` | 本次请求是否还在执行 |
| `error` | 最近一次请求错误，显示在输入区的 Alert 中 |

`history` 用 `useMemo` 从 `messages` 派生，只保留 `{role, content}`。模型名称、工具轨迹和 Observation 都不会作为下一次请求的历史直接提交。

对话只放在 React 内存状态里，没有聊天记录表，也没有写入 localStorage。刷新页面或者离开后重新挂载组件，会失去这段会话。

### 3.3 点击发送后的实际顺序

`handleSend(preset)` 同时服务于输入框发送和示例按钮：

1. 取示例文本或当前输入，去除两端空白。
2. 内容为空或正在请求时，直接返回。
3. 清空错误与输入框，把用户问题追加到页面消息中。
4. 设置 `loading=true`。
5. 调用 `sendAssistantMessage(content, history)`。
6. 成功后取 `response.data`，追加助手消息及其 `reply`、`model`、`toolCalls`。
7. 失败则显示错误；最后恢复 `loading=false`。

这里有一个容易疑惑的地方：先 `setMessages` 追加了用户问题，为什么请求里还要单独传 `message`？因为本次事件函数拿到的 `history` 仍来自上一次渲染，它不包含刚刚追加的这条用户消息。后端会在历史后追加当前 `message`，所以正常发送时没有重复这一条问题。

如果请求失败，已显示的用户消息不会删除；用户再次发送时，失败问题也可能进入后续历史。页面没有专门的失败消息重试状态。

### 3.4 请求封装

`assistantService.js` 发出：

```http
POST /api/v1/assistant/chat
Content-Type: application/json
```

```json
{
  "message": "我想买一本关于微服务的书，拆了塑封还能退吗？",
  "history": [
    {"role": "user", "content": "你好"},
    {"role": "assistant", "content": "你好，请问需要找什么书？"}
  ]
}
```

上面的 JSON 是格式示例，不是本次真实模型调用记录。

通用 `api.js` 默认请求 `http://localhost:8080`，可通过 `VITE_API_BASE_URL` 覆盖。它检查 HTTP 状态，尽量读取错误 JSON 中的 `message`，成功时返回解析后的 JSON。

前端没有使用 Vite 代理去转发 `/api`；这里是浏览器直接访问后端地址，因此跨域由后端 `CorsConfig` 允许本机 `localhost` 和 `127.0.0.1` 的不同端口。

### 3.5 聊天与轨迹怎样呈现

助手消息先显示若干 `ToolTrace`，然后显示最终回复和模型名。每条轨迹用原生 `<details open>`，默认展开，可以收起：

- 顶部显示轮数、函数名、成功或异常状态。
- Thought 显示后端生成的公开动作说明。
- Action 区显示实际参数 JSON。
- Observation 区显示实际工具结果 JSON。

回复按普通 React 文本渲染，CSS 使用 `white-space: pre-wrap` 保留换行，没有 Markdown 渲染器。系统提示词因此要求模型返回中文纯文本。

输入支持 Enter 发送、Shift+Enter 换行，文本框上限为 2000，加载时禁用输入。小屏幕下轨迹由两列改为一列，但整个站点仍沿用固定宽度侧栏布局。

**这些轨迹不是实时逐步推送。** 后端完成全部模型轮次以后，才一次返回答复和完整轨迹；前端的 loading 期间只显示“正在检索书目与政策…”。工程没有 SSE、WebSocket、流式 token 或中途取消请求的实现。

## 4. HTTP 接口与返回数据

`AssistantController` 提供三个接口：

| 方法与路径 | 返回什么 | 用途 |
| --- | --- | --- |
| `POST /api/v1/assistant/chat` | 最终答复、模型名、本次工具轨迹 | 正常聊天 |
| `GET /api/v1/assistant/tools` | 两个完整函数 Schema | 检查向模型注册了什么 |
| `GET /api/v1/assistant/policy/index` | 来源、向量算法名、维度、块数、各块原文 | 检查政策是否成功加载 |

聊天响应外层采用 `ApiResponse<T>`：

```json
{
  "success": true,
  "message": "AI 助手回答成功",
  "data": {
    "reply": "这里是最终中文答复",
    "model": "deepseek-v4-flash",
    "toolCalls": [
      {
        "round": 1,
        "thought": "先核实在售书目，再决定推荐哪些图书",
        "callId": "example_call_book",
        "functionName": "search_book_catalog",
        "arguments": {"query": "微服务"},
        "result": {
          "success": true,
          "query": "微服务",
          "source": "bookstore_mysql",
          "books": []
        },
        "status": "success"
      }
    ]
  }
}
```

这是结构示例，`example_call_book` 是示意编号，空列表用来说明“执行成功”与“命中数据”是两回事。

外层 `success` 表示整个聊天处理成功，轨迹内 `result.success` 表示那一次本地工具执行是否成功；工具检索成功但无匹配时，内层仍是 `true`。

三个主要 DTO 是 Java record：

```java
AssistantChatRequest(String message, List<AssistantHistoryMessage> history)
AssistantChatResponse(String reply, String model, List<ToolExecutionTrace> toolCalls)
ToolExecutionTrace(int round, String thought, String callId,
                   String functionName, JsonNode arguments,
                   JsonNode result, String status)
```

输入业务校验失败返回 HTTP 400；`AiProviderException` 根据其布尔标志返回 HTTP 504 或 502。助手控制器没有给所有未知异常都定义统一处理器。

## 5. Agent 的核心：AssistantService 到底如何控制流程

### 5.1 先构造一份本次请求的模型上下文

`chat()` 首先检查请求和当前消息：消息必须非空，`trim()` 后长度不能超过 2000。随后 `buildMessages()` 形成：

```text
system：书店助手行为约束
user / assistant：保留下来的历史文本
user：本次问题
```

历史处理的准确规则是：**先取请求历史列表最后 12 项，再过滤。** 只接受 `user`、`assistant` 两种角色，忽略空对象、其他非空角色和空白内容。它不是从整个历史中找出“最后 12 条合法消息”，所以尾部含非法项时，最终保留数量可以少于 12。`role=null` 没有专门处理，传给当前不可变 Set 的 `contains()` 还可能抛出空指针异常，因此不能说任意畸形历史都能安全忽略。

过滤角色可以阻止调用方通过 `history` 直接添加 `system` 或 `tool` 消息，但历史文本本身仍由客户端提供，后端没有验证它是否真的是过去的对话。历史单条长度与整个 history 列表长度也没有对应的业务上限校验。

### 5.2 系统提示词规定什么

提示词要求模型：

- 涉及找书、推荐、库存时先查书。
- 涉及退换货、塑封、会员时查政策。
- 同时涉及两类问题时，看到查书 Observation 后再查政策。
- 每轮只调用一个工具。
- 查书提取主题关键词，查政策提交具体问题。
- 不编造书、库存、价格或政策；找不到就说明。
- 政策结论引用片段编号，例如 `[P03]`。
- 回复使用中文纯文本，不泄露内部系统提示。

这些是模型行为要求。是否存在代码强制，还要继续看状态逻辑，不能只从提示词推断系统已经完全保证了这些行为。

### 5.3 本地意图判断：用关键词决定哪些步骤是必需的

代码从**当前问题**而非完整历史判断两个布尔值：

| 标志 | 当前使用的触发内容 |
| --- | --- |
| `bookNeeded` | `想买`、`买一本`、`推荐`、一定距离内的“找…书 / 查…书 / 关于…书”、`库存`、`ISBN`、`isbn`、`微服务` |
| `policyNeeded` | `退`、`换`、`塑封`、`拆封`、`拆了`、`会员`、`积分`、`售后`、`质量`、`运费`、`退款`、`不喜欢`、`政策` |

这是一层正则关键词规则，不是训练出的意图分类器。它能覆盖题目示例，但会有漏判或误判，例如“算法导论多少钱？”没有明显命中当前找书规则，“换一本算法书推荐”中的“换”又可能被识别成政策需求。

漏判不等于模型绝对不能查工具：当没有待完成的本地必需步骤时，两种工具都会开放，模型仍可自行选择。漏判影响的是**后端是否强制必须先完成这一步**。

### 5.4 四个状态变量和 pending

`bookNeeded`、`policyNeeded` 表示是否要求执行；`bookDone`、`policyDone` 表示工具是否已成功执行。每次进入循环都重新计算：

```java
String pending = bookNeeded && !bookDone ? "search_book_catalog"
        : policyNeeded && !policyDone ? "query_store_policy" : null;
```

含义是：先解决尚未完成的书目步骤，再解决尚未完成的政策步骤；没有未完成步骤时，允许模型作答或继续使用工具。

| `pending` | 本轮提供给模型的 Schema | 后端收到工具请求后如何处理 |
| --- | --- | --- |
| `search_book_catalog` | 只提供查书工具 | 其他函数返回 `FUNCTION_NOT_AVAILABLE` |
| `query_store_policy` | 只提供政策工具 | 其他函数返回 `FUNCTION_NOT_AVAILABLE` |
| `null` | 两个工具都提供 | 交给 `GuideToolService` 路由，未知函数返回错误 |

复合问题的正常状态流可以画成：

```mermaid
flowchart LR
    Q[识别出书目与政策需求] --> B[只开放查书工具]
    B -->|查书成功| P[只开放政策工具]
    B -->|失败或未调用| B
    P -->|政策检索成功| F[无待完成步骤]
    P -->|失败或未调用| P
    F -->|模型返回正文| R[结束并返回]
    F -->|模型继续调用工具| F
```

所有回路都受外层六次循环预算约束。

### 5.5 每次模型响应有两种分支

**分支一：模型没有返回 `tool_calls`。**

若 `pending != null`，说明还有必需工具没调用。后端不会把这个提前生成的答案返回前端，而是追加一条 system 提醒“回答前必须先调用当前提供的工具”，进入下一次模型调用。

若 `pending == null`，后端读取 `content`。内容非空则返回 `AssistantChatResponse`，空内容则抛出异常。

**分支二：模型返回 `tool_calls`。**

后端将这条模型消息加入上下文，遍历调用数组。每次取出调用 ID、函数名和参数字符串，解析 JSON，检查当前是否允许调用，执行工具，记录轨迹并追加 `role=tool` 消息。工具返回 `success=true` 时，才将对应的 Done 标志置为真。

失败结果不会把步骤标为完成。后续轮次仍要求执行该工具，直到成功或耗尽预算。

### 5.6 代码真正保证了什么，又没有保证什么

有几处行为比旧说明更细：

1. **工具先后顺序有代码限制，但“每轮恰好一个调用”没有硬性限制。** `pending` 在一轮开始时确定，本轮会遍历模型返回的整个调用数组。若一轮同时返回查书和查政策，在待查书阶段，查书可以执行，政策会被拒绝；下一轮才重新计算 `pending`。同一轮多个相同允许工具调用则可能都被执行。
2. **六轮指六次外层模型调用。** 没有调用工具而被提醒的轮次也计入预算，最终生成答案的模型调用也占一次。它不严格等于“最多六个工具调用”。
3. **检索成功但零命中也算该步骤完成。** `books=[]` 或 `matches=[]` 仍是 `success=true`，模型应据此说明没有查到；系统不强制一直换词查到结果。
4. **完成必需步骤后，模型仍可继续调用两种工具。** 后端没有把工具集改为空，也没有把 `tool_choice` 改成 `none`。
5. **最终答案没有程序化事实核验。** 引用 `[P03]`、正确复述价格、不编造政策，主要依赖提示词和模型对证据的使用。代码不会逐句验证最终答复是否与 Observation 一致。

这些边界不影响理解正常演示，但继续扩展时应该知道它们在哪里。

### 5.7 Observation 如何真正回到模型

模型请求函数时的参数是 JSON **字符串**，例如：

```json
{
  "role": "assistant",
  "content": null,
  "tool_calls": [{
    "id": "example_call_book",
    "type": "function",
    "function": {
      "name": "search_book_catalog",
      "arguments": "{\"query\":\"微服务\"}"
    }
  }]
}
```

本地执行后，`handleToolCall()` 加入下面这种消息：

```json
{
  "role": "tool",
  "tool_call_id": "example_call_book",
  "content": "{\"success\":true,\"query\":\"微服务\",\"source\":\"bookstore_mysql\",\"books\":[]}"
}
```

`tool_call_id` 用于对应模型之前的动作。`content` 是序列化后的工具结果字符串；下一次 `complete()` 会带着它一起请求模型。

因此工具结果确实参与下一次模型生成，而不是仅仅在前端显示了一段与模型上下文无关的“调用日志”。

### 5.8 Thought 是公开动作说明

`thought` 由 Java 按函数名生成固定说明：查书时是“先核实在售书目，再决定推荐哪些图书”，查政策时是“检索政策原文，核对退换货或会员条件”。

它不是从模型隐藏推理中提取的内容，也不是模型逐字生成的思考过程。更准确地说，这是面向用户和验收者的动作理由摘要。查看日志时，可信的执行证据是函数名、参数和真实返回结果；Thought 帮助解释动作的用途。

后端日志格式为：

```text
ReAct round=... Thought: ... -> Action: functionName(arguments) -> Observation: result
```

前端展示和日志使用同一套实际轨迹数据。若整次聊天最终失败，已经产生的轨迹仍可能在后端日志中，但失败响应不会把这些中间轨迹返回页面。

## 6. 工具定义与执行边界

### 6.1 ToolSchemas 注册了什么

模型能看到的工具只有两个，参数都是一个必填字符串 `query`：

```json
{
  "type": "function",
  "function": {
    "name": "search_book_catalog",
    "description": "在书店实时书目中根据书名、主题或 ISBN 查找可推荐的图书、价格和库存；不可编造不存在的书。",
    "parameters": {
      "type": "object",
      "properties": {
        "query": {"type": "string", "description": "书名、主题关键词或 ISBN"}
      },
      "required": ["query"],
      "additionalProperties": false
    }
  }
}
```

上面省略了完整参数描述，结构与代码一致。`query_store_policy` 的结构相同，描述改成政策问题。

Schema 是给模型看的使用契约；当前后端没有使用 JSON Schema 验证器，也没有在这里配置严格模式开关。`additionalProperties=false` 并不意味着 Java 会主动拒绝所有额外字段：本地执行逻辑检查对象和 `query`，但会忽略未使用的其他字段。

### 6.2 GuideToolService 的公共校验

`execute(functionName, arguments)` 先要求参数是 JSON 对象，再按函数名路由。两种工具都通过 `readQuery()` 检查查询：

1. 必须是 JSON 字符串。
2. 去除首尾空白并转为小写。
3. 长度必须在 2 到 120 之间。

所以页面可以输入 2000 字，但模型给工具的检索词最多 120 字，两者限制对象不同。一个字的查询，例如只传“退”，会被拒绝。

未知函数只会得到错误 JSON，不会通过反射调用任意 Java 方法。这两个工具也都只读，不会下单、扣库存或修改会员数据。

## 7. 查书工具：真实数据库加本地相关性打分

### 7.1 查询的数据来源

`search_book_catalog` 调用 `BookRepository.findAllBooks()`，对应 JPQL：

```java
@Query("select b from Book b order by b.id")
List<Book> findAllBooks();
```

当前做法是**先读取所有书籍，再在 Java 内存中排序筛选**。没有让模型写 SQL，也没有在数据库中做全文检索。

它返回现有实体中的 `id`、`title`、`author`、`isbn`、`category`、`description`、`price`、`stock`，来源标记为 `bookstore_mysql`。

作者虽然作为结果返回，却不参与这套工具的相关性打分；不能据此宣称已支持按作者检索。

### 7.2 相关性规则

`relevance(book, query)` 将书名、ISBN、简介和分类转成小写，然后按下列规则评分：

| 条件 | 返回或累加的分值 |
| --- | --- |
| ISBN 与整个查询相等，或书名包含整个查询 | 直接返回 20 |
| 简介或分类包含整个查询 | 直接返回 12 |
| 上面未命中：查询每个连续二字符片段命中书名 | 每个片段加 4 |
| 该片段未命中书名、命中分类 | 加 3 |
| 该片段也未命中分类、命中简介 | 加 2 |

例如查询“微服务”，二字符片段是“微服”“服务”。查询“分布式系统”，会拆成“分布”“布式”“式系”“系统”。这种方式可以容忍整句不完全匹配，但仍属于词面匹配，不具备真正理解主题同义词的能力。

二字符分支是累加分，长查询的总分可能超过 20。因此“完整书名包含查询得 20”不代表它在所有输入下都一定排第一；该算法没有做查询长度归一化。

最终保留分值至少为 2 的记录，按分值降序、ID 升序排序，最多返回 5 条。没有匹配时返回空数组。

### 7.3 库存与书目范围

查询没有增加 `stock > 0` 过滤，所以零库存书也可能进入结果。工具说明中使用“实时书目”，准确理解应是“每次请求读取当前数据库值”，并不代表预留库存，也不保证用户读完回复后库存仍不变。

对于演示规模的几本书，全表读取和 Java 打分容易理解。若书目很多，主要扩展方向是把过滤和分页下推数据库，或建立专门搜索索引，而不是把所有实体反复加载到内存。

### 7.4 演示图书的作用

基础数据库只有计算机系统、算法、文学等五本书，不含微服务主题。`P/database/assignment3-demo-book.sql` 因此加入：

| 字段 | 值 |
| --- | --- |
| 书名 | 微服务设计（作业演示书目） |
| ISBN | `9780000000019` |
| 价格 | 69.00 |
| 初始库存 | 16 |
| 作者 / 出版社 | 演示资料 / 演示书店 |
| 封面 | `NULL` |

简介明确标注这不是实际出版物。脚本通过 `WHERE NOT EXISTS` 检查相同 ISBN，重复顺序执行不会再插入，不会重置已有记录的价格或库存。

基础 `books` 表没有 ISBN 唯一约束，因此这个脚本的去重逻辑不等于数据库层面对并发重复插入的强保证。

封面为空也解释了为什么本次同时修改 `BookCard` 和 `BookDetailPanel`：在无封面时渲染占位内容。这里处理的是空字段；有 URL 但加载失败的情况没有新增同样的兜底逻辑。

## 8. 政策 RAG：从文本到片段，再到检索结果

### 8.1 文档内容与六个片段

政策文件是 `B/src/main/resources/policy/store-policy.txt`。内容使用 Markdown 风格标题，但由普通 UTF-8 文本文件保存。

当前文件构建出的六个片段是：

| 编号 | 章节 | 内容用途 |
| --- | --- | --- |
| `P01` | 适用范围 | 说明只适用于演示书店，具体订单以人工审核为准 |
| `P02` | 未拆封图书退货 | 收货后 7 个自然日、原塑封与图书完整等条件 |
| `P03` | 拆封、质量问题与换货 | 个人原因拆封不支持无理由退货，质量问题有例外 |
| `P04` | 运费和退款 | 区分运费承担方，说明退款处理时间 |
| `P05` | 会员与积分 | 积分获取、抵扣、退款扣回和使用限制 |
| `P06` | 会员等级 | 银卡、金卡门槛及折扣规则 |

这些规则只是本地演示数据，不是对现实商家规则的法律判断。

更关键的是：**政策文本中写了积分、会员折扣和售后申请，不代表书店代码已经实现了这些业务。** 当前实体中没有会员积分或等级字段，订单服务没有按银卡、金卡打折，也没有本次政策描述的退换货申请流程。助手能够检索并解释文档，业务系统并未把全部文档规则落成可执行功能。

### 8.2 索引在什么时候建立

`PolicyIndex` 是 Spring `@Component`，通过构造函数接收资源位置，默认是：

```text
classpath:policy/store-policy.txt
```

构造时执行完整索引流程：读文件 → 切块 → 统计 IDF → 生成每块向量。文档无法读取，或切完没有正文块，都会抛异常，导致这个 Bean 初始化失败；正常应用也无法完成启动。

索引只保存在后端进程内存中。没有写入 MySQL，没有向量数据库，也没有持久化索引文件。更新政策后需要重新构建索引，当前使用方式就是重启后端。

### 8.3 分块规则：保留章节，按句子拼接

`split()` 的逻辑是：

1. 以空行分隔段落，即 `content.split("\\R\\s*\\R")`。
2. 去掉空段落，忽略以 `# ` 开头的文档大标题。
3. 遇到以 `## ` 开头的段落，更新当前章节名，不将标题本身变成正文块。
4. 普通段落按照 `。！？；` 后的位置拆为句子。
5. 按顺序拼接句子；若继续添加会使已有缓冲区超过 180 字符，就先输出当前缓冲区。
6. 依输出顺序编号为 `P01`、`P02`……。

这样切块的好处是，像“个人喜好拆封不退”和“质量问题可退换”这类相邻条件可以尽量保留在同一段证据里，减少模型只看到半条规则的可能。

有三个细节：

- 180 是**软限制**。单个句子本身超过 180 时，代码不会继续从句子中间硬切。
- 这是顺序编号，原文前面插入新段落可能改变后面所有编号；`P03` 只适合作为当前文档版本内的引用。
- 目前文档将标题与正文用空行隔开。解析器按“整个段落以标题开头”处理，修改文件格式时应保留这一约定。

没有设置 chunk overlap。对于当前短文档比较直观；文档变长、条件跨段落时，可能需要重叠或按完整规则组织片段。

### 8.4 Token：中文单字与双字，英文按连续词

`tokens()` 先转小写，将汉字、英文字母和数字以外的内容替换成空格，再处理每个连续片段。

纯英文数字片段直接作为一个 token，例如 `isbn`、`100`。含中文的片段则提取每个单字符及相邻双字符。例如“拆封退货”会产生：

```text
拆、拆封、封、封退、退、退货、货
```

这不需要中文分词库，也能让“拆开塑封”和“拆封”通过部分字符获得相似性。不过它靠的是重合字符，无法像语义模型那样自然理解完全不同的表达。

### 8.5 IDF：在少数片段出现的词权重更大

构造索引时，对每个正文片段的 token 去重，统计有多少片段包含该 token。设片段总数为 `N`，包含 token `t` 的片段数为 `df(t)`，代码使用：

```text
idf(t) = ln(1 + (N + 1) / (df(t) + 1))
```

一个词若在每个片段都出现，区分度较低；只在一两个片段出现时，通常更能帮助定位主题。

当前实现统计 IDF 时使用正文 `chunk.text()`，生成块向量时使用 `section + " " + text`，所以标题也影响检索。如果标题里出现了正文中没有的 token，就会使用默认 IDF：

```text
defaultIdf = ln(1 + N)
```

这是代码实际采用的平滑公式和默认策略，不必将它误记成某个教科书公式的逐字实现。

### 8.6 向量：将词频权重哈希到 2048 个位置

`embed()` 为输入文本创建一个长度 2048 的 `double[]`。对每个 token 统计词频 `tf(t)`，计算：

```text
weight(t) = (1 + ln(tf(t))) × idf(t)
position(t) = floorMod(t.hashCode(), 2048)
vector[position(t)] += weight(t)
```

最后做 L2 归一化：

```text
norm = sqrt(sum(vector[i]²))
vector[i] = vector[i] / norm
```

因此模型名里的 `hashed-character-tfidf` 可以拆开理解为：按字符片段取特征、TF-IDF 加权、用哈希映射到固定维度。

这里的 Embedding 是本地词法向量表示，没有调用外部 Embedding API，也没有使用预训练神经网络。它满足“文本转换成向量，再按向量检索”的实现结构，但语义泛化能力有限。

哈希维度固定，省掉维护显式词表到维度的映射；代价是不同 token 可能落在同一维度。这种哈希冲突会把本来无关的文本拉近，不能把检索分数理解成严格的语义相似概率。

### 8.7 查询：同样编码，计算相似度，再加少量规则分

`search(query, limit)` 用同一个 `embed()` 编码查询，逐块计算点积：

```text
similarity(query, chunk) = sum(queryVector[i] × chunkVector[i])
```

由于向量已经归一化，点积对应余弦相似度。随后增加两个与拆封相关的排序规则：

| 查询条件 | 对哪些片段加分 |
| --- | --- |
| 不含“未拆”，且含“拆”或“开封” | 章节以“拆封”开头的片段加 0.12 |
| 含“未拆” | 章节以“未拆”开头的片段加 0.12 |

最终分数至少 0.08 的片段才进入候选，分数保留四位小数，再按分数降序取前 `limit` 个。政策工具固定传入 `limit=3`。

所以返回的 `score` 是**余弦分数加规则加分后的排序分**，不一定限制在 0 到 1 之间，也不是答案正确率。

规则能帮助题目的拆封场景稳定排出 `P03`，但也可能让原本词面相关性很低的拆封查询越过 0.08 阈值。这是一种面向短政策集的简单检索增强，需要与纯向量检索区分。

### 8.8 政策工具返回什么

`query_store_policy` 将每个匹配片段组织成：

```json
{
  "chunkId": "P03",
  "section": "拆封、质量问题与换货",
  "text": "这里保存该片段的完整政策原文",
  "source": "store-policy.txt",
  "score": 0.413
}
```

这个 JSON 用来解释字段；`0.413` 来自旧运行记录中特定查询，不代表所有拆封问题都会得到相同分值。

返回原文和来源比只返回“可以退 / 不能退”更有价值：模型能看到条件和例外，使用者也能核对结论依据。最终回复里的 `[P03]` 正是对应这里的 `chunkId`。

检索对每块逐个计算 2048 维点积，时间复杂度约为 `O(N × 2048)`，六块文本的规模很小。文档库扩大后才有必要考虑倒排、稀疏表示或专用近邻索引。

## 9. 模型客户端：配置、请求和错误是怎么处理的

### 9.1 接口与 HTTP 请求

`AiModelClient` 暴露 `complete(messages, tools)`、带 `requireTool` 的重载以及 `modelName()`。`DeepSeekClient` 是实际 HTTP 实现。

它将配置的 Base URL 去掉末尾斜杠；若已经以 `/chat/completions` 结尾则直接使用，否则追加该路径。请求体包含：

```json
{
  "model": "deepseek-v4-flash",
  "messages": [],
  "tools": [],
  "tool_choice": "auto",
  "temperature": 0.1
}
```

这里展示固定字段，实际数组由当前上下文与 Schema 填充。HTTP 头携带 Bearer Key，正文和响应都使用 UTF-8。客户端读取响应中的 `choices[0].message`，交给 Agent 处理。

本文只说明仓库的配置和现有实现，不对外部服务当前的模型清单或兼容性作新的验证。

### 9.2 requireTool 不等于 API 的强制工具选项

`AssistantService` 在存在 `pending` 时传 `requireTool=true`，单元测试也检查了这个标志。不过当前 `DeepSeekClient` 无论标志真假，都发送 `tool_choice="auto"`，没有把它转换为 API 的 `required`。

代码注释给出的原因是已有 Flash thinking 调用对 `required` 的兼容限制。当前落地策略是：API 允许自动选择，后端通过只开放当前工具、拒绝越序工具、发现提前回答就补发提醒来保证必需步骤。

所以读测试时不能从 `required=true` 推断外部 HTTP 请求一定含有 `tool_choice=required`。

### 9.3 模型配置限制

默认配置是 `deepseek-v4-flash`。构造时检查模型名：不能为空；转小写后必须包含 `flash`，并且不能包含 `pro`。

这是字符串级别的配置限制，不是向服务商请求模型列表做校验，也不是精确名称白名单。是否真有该模型、账号能否调用，仍由实际服务响应决定。

### 9.4 API Key 的读取顺序

1. 显式配置 `assistant.ai.api-key`，通常来自 `DEEPSEEK_API_KEY`。
2. 显式配置 `assistant.ai.api-key-file`，通常来自 `DEEPSEEK_API_KEY_FILE`。
3. 从进程当前工作目录开始，最多检查当前目录及向上的四级父目录，寻找 `.deepseek_key`。
4. 都没有则保存空字符串，在真正请求模型时抛出“未配置 API Key”。

显式文件无法读取会报错，不会悄悄回退到其他文件。Key 在客户端构造时读取并保存在字段里，运行中改文件不会自动换 Key。

代码没有把 Key 放进聊天响应或正常工具日志。数据库密码则从 `DB_PASSWORD` 等配置读取；配置里存在演示用途的默认密码，应理解为本地默认值，不能说“没有任何密码默认值”。

### 9.5 超时与异常处理

默认连接超时 10 秒，单次模型请求超时 45 秒。注意这是**每次 HTTP 调用**的超时，不是整次聊天总超时；六次调用会累积耗时。前端也没有单独设置 `AbortController` 超时。

| 情况 | 客户端行为 |
| --- | --- |
| 请求超时 | 转为带 `true` 标志的 `AiProviderException` |
| 线程中断 | 恢复线程中断标志，转换业务异常 |
| 网络或响应解析相关 `IOException` | 转为连接类错误 |
| 非 2xx HTTP | 解析错误 JSON 中的 `error.message`，附在异常消息中 |
| 缺少 `choices[0].message` 对象 | 抛出无效模型响应异常 |

有两个实现细节值得单独记住：

- `AiProviderException` 的布尔字段叫 `timeout`，但 HTTP 408、429、5xx 也会以“可重试”的意思传入 `true`，控制器最终都映射为 504。它在语义上混用了“超时”和“可重试”，不能据此把所有 504 都诊断为网络超时。
- 客户端避免直接回传整份原始错误响应，但会回传解析出的 `error.message`，网络异常也会带原异常说明。它不是一个完整的敏感信息脱敏器。

客户端没有自动重试机制，也没有降级为硬编码答案。工具层的错误修正靠后续 Agent 轮次尝试，模型 HTTP 调用本身失败则会结束这次聊天。

## 10. 用题目复合问题走完一次完整链路

下面结合实际代码解释正常执行。假设数据库已经导入微服务演示书目，模型按预期调用工具。

### 10.1 第一次模型调用：先取得书目

本地规则从问题中识别出“想买 / 微服务”和“退 / 塑封 / 不喜欢”，于是两个 Needed 标志都为真。初始 Done 标志都为假，`pending=search_book_catalog`。

后端发给模型的上下文包含 system、历史和当前问题，工具列表只含查书。模型生成：

```text
search_book_catalog({"query":"微服务"})
```

Java 从 `books` 读取书目，找到演示图书，将价格和库存等字段组织成 Observation。轨迹标记为第 1 轮、`success`；上下文追加同一调用 ID 对应的 tool 消息；`bookDone=true`。

### 10.2 第二次模型调用：在已知书目的基础上查政策

下一轮 `pending=query_store_policy`。上下文中已经包含上一轮书目结果，工具列表只含政策检索。模型可将问题改写为较具体的查询，例如：

```text
query_store_policy({"query":"图书拆开塑封后还能无理由退货吗？"})
```

`PolicyIndex` 将查询向量化，计算相似度及规则加分，通常把 `P03` 排到前面。工具返回原文、来源、编号和分数；后端记录第 2 轮轨迹，回传 Observation，并将 `policyDone=true`。

### 10.3 第三次模型调用：综合回答

现在 `pending=null`，两类必需证据已取得。模型如果返回非空正文，后端结束循环。

一个符合当前政策的回答需要同时说明：

- 找到了哪本书，读取时的价格和库存是多少。
- “买了不喜欢”属于个人原因；已经拆开塑封时不支持无理由退货。
- 缺页、印刷错误、破损等质量问题属于另一种情形，文档允许在收货后 7 个自然日内凭订单号及照片申请退换。
- 政策依据是 `[P03]`，不能只笼统说“拆封一概不能退”。

这个正常过程是三次模型请求、两次本地工具执行。若中间补发提醒、工具失败或模型追加检索，则请求次数会增加。

### 10.4 顺序图

```mermaid
sequenceDiagram
    participant U as 用户 / 前端
    participant A as AssistantService
    participant M as 模型服务
    participant B as 书目工具 / MySQL
    participant P as 政策工具 / PolicyIndex
    U->>A: POST message + history
    A->>M: 当前问题，只开放查书
    M-->>A: search_book_catalog 的 tool_call
    A->>B: 执行主题搜索
    B-->>A: 书名、价格、库存
    A->>M: 附书目 Observation，只开放政策工具
    M-->>A: query_store_policy 的 tool_call
    A->>P: 编码查询并检索
    P-->>A: P03 等政策原文
    A->>M: 附政策 Observation
    M-->>A: 最终答复
    A-->>U: reply + model + 两轮 toolCalls
```

### 10.5 已有运行记录能证明到什么程度

`P/docs/assignment3-run-log.md` 保存了作者标注的真实接口响应节选：先查微服务书目，再查政策；书目记录中的价格为 69.0、库存为 16；政策首条命中 `P03`，给定查询的排序分为 0.413。还记录了单问积分时只调用政策工具的复测结论。

它是一份手工整理的关键字段记录，没有完整 HTTP 抓包、全部响应正文或本次重新调用的证据。本报告保留其作为历史演示材料的价值，不将其称为本次 2026-10-21 的端到端验证。

记录开头标注日期为 2026-09-30，而当前作业 PDF 页首日期为 2026-10-16，时间早晚关系存在疑点。仅凭现有文件不能确定原因，也不能据此倒推代码实际完成日期；后续若要提供严谨的验收证据，应重新运行并保存当天的完整记录。

## 11. 出错时会发生什么

### 11.1 工具错误会变成 Observation

`handleToolCall()` 尽量把工具执行问题变成结构化 JSON，让模型有机会调整，而不是让整个请求立即抛错。

| 错误码 | 触发条件 | 后续含义 |
| --- | --- | --- |
| `MALFORMED_TOOL_ARGUMENTS` | `arguments` 不是合法 JSON | 模型应修正 JSON 后再调用 |
| `INVALID_ARGUMENTS` | 参数不是 JSON 对象 | 模型应提交对象参数 |
| `INVALID_QUERY` | 缺少 query、类型错误、太短或太长 | 调整检索词 |
| `UNKNOWN_FUNCTION` | 工具名没有在执行器中实现 | 改用支持的函数 |
| `FUNCTION_NOT_AVAILABLE` | 调用了当前 pending 之外的函数 | 按后端规定顺序执行 |
| `TOOL_EXECUTION_ERROR` | 本地工具执行抛出其他运行时异常 | 返回通用提示，可在预算内继续尝试 |

部分错误含 `retryable=true`，另一些错误没有此字段。`AssistantService` 不依赖该字段控制循环，而是统一以 `success` 判断是否完成。

### 11.2 没查到与执行失败不同

```text
success=true, books=[]      → 查书完成，但没有匹配
success=true, matches=[]    → 检索完成，但没有达到阈值的政策
success=false              → 本次工具调用失败
```

空结果不应该被模型补成一本现实中知名但本店没有的书，也不应该被补成“通常商家都这样”的政策。当前对此使用提示词约束，没有额外的最终答案校验器。

### 11.3 重复失败直到预算耗尽

若必需工具一直失败或模型一直提前作答，状态就一直未完成，最终抛出“工具调用轮次超过安全上限，已停止处理”。这是防止无限循环的边界。

但是它没有向前端返回“已查书成功但政策失败”的部分结果，也没有最后一次无工具总结。页面最终显示错误，具体已经走到哪一步需要查后端日志。

## 12. 原有书店系统：助手依托了哪些业务基础

这一节帮助理解整个工程，但其中大部分是作业 2 继承内容。

### 12.1 数据库的六张表

| 表 | 存什么 | 与助手的关系 |
| --- | --- | --- |
| `users` | 用户、角色、启用状态和联系方式 | 助手本身不查询个人用户 |
| `books` | 书目、价格、库存和简介 | 查书工具直接使用 |
| `carts` | 每个用户的购物车 | 助手不修改 |
| `cart_items` | 购物车书籍与数量 | 助手不修改 |
| `orders` | 订单号、用户、状态、总额和时间 | 助手不读取个人订单 |
| `order_items` | 下单时的书籍信息、单价、数量和小计快照 | 助手不读取 |

政策并不是第七张表，而是 classpath 文本和内存索引。当前导购也没有“按已购历史推荐”的能力。

### 12.2 JPA 实体关系

实体 ID 使用 `GenerationType.IDENTITY`，对应 MySQL 自增主键。外键一方面保存成 `userId`、`bookId` 等标量字段，另一方面通过 `@ManyToOne` 声明关联对象；关联上的 `insertable=false, updatable=false` 避免同一列重复写入，实际外键值由标量字段维护。

`Cart -> CartItem`、`Order -> OrderItem` 使用 `CascadeType.REMOVE` 和 `orphanRemoval=true`；并不是所有关联都开启 `CascadeType.ALL`。数据库脚本里，购物车项到购物车、订单项到订单还有 `ON DELETE CASCADE`。JPA 级联和数据库外键级联分别发生在 ORM 和数据库层，阅读时应区分。

外层 API 通过 DTO 返回需要的字段，避免把包含双向 LAZY 关联的完整实体图直接序列化给前端。

### 12.3 订单与库存

`OrderServiceImpl` 的购物车结算、直接购买、取消订单都由事务包住。创建订单时从当前数据库价格计算金额，再创建订单和明细；扣库存用条件更新：

```sql
update Book b
set b.stock = b.stock - :quantity
where b.id = :bookId and b.stock >= :quantity
```

更新行数为 0 则认为库存不足并抛异常，让当前事务回滚。购物车结算只删除勾选的条目；取消待付款订单会补回库存。

这与助手查询形成边界：助手只是读取库存，真正购买仍走订单服务。聊天中提到“想买”不会直接创建订单。

### 12.4 登录、角色和统计的实际范围

前端用 localStorage 保存当前用户，路由守卫区分登录状态和角色；后端当前没有 Spring Security、JWT 或会话认证链。用户管理、管理员统计等控制器也没有对应的服务端角色校验。前端隐藏菜单和限制路由不能当作完整的后端权限控制。

`UserServiceImpl` 当前按明文密码存储和比较。这里说明的是实际演示工程边界，不应在实现报告里写成“已实现生产级安全认证”。

统计服务根据订单明细聚合销量与金额，排除 `cancelled`，但会包含 `pending`。因此当前“消费榜”的准确含义是非取消订单金额排名，而非严格的已支付收入排名。

这些基础模块和局限与本次 RAG 的正确性是不同问题，但会影响将来把政策中的付款、退款、积分描述接入真实业务。

## 13. 测试：现有证据覆盖了什么

### 13.1 本次实际执行结果

2026-10-21 在 `B` 目录执行：

```powershell
mvn test
```

结果：`BUILD SUCCESS`，**16 项测试，0 失败，0 错误，0 跳过**。这是本次重新执行的结果，命令没有使用 `clean`。

| 测试类 | 数量 | 实际检查重点 |
| --- | --- | --- |
| `AssistantServiceTest` | 2 | 复合问题的工具顺序、分轮 Schema、Observation 进入下轮消息；政策单问只查政策 |
| `PolicyIndexTest` | 2 | 文档可加载、维度 2048、编号无重复、拆封与积分检索、空政策抛错 |
| `GuideToolServiceTest` | 2 | 从模拟 Repository 查到已有书、无匹配不造书、查政策、缺少 query 拒绝 |
| `ToolSchemasTest` | 1 | 两个函数、描述、参数类型、必填 query、单工具筛选 |
| `DeepSeekClientTest` | 2 | 拒绝 Pro 和非 Flash 配置 |
| `BookstoreToolServiceTest` | 4 | 旧工具的 ISBN 归一化、库存、模拟竞品超时和稳定模拟价格 |
| `UserServiceImplTest` | 3 | 新用户注册、重复用户名、错误密码 |

### 13.2 为什么不需要真实模型和数据库也能跑

`AssistantServiceTest` 注入的是 `StubModelClient`，它按调用次数返回事先构造的模型消息；书目 Repository 使用 Mockito。政策索引则真的读取本地文件并检索。

所以这个测试能证明：当模型依次发出指定调用时，后端确实限制工具、执行检索、将 Observation 放进下一轮上下文，并返回正确的轨迹顺序。

它不能证明真实模型对所有用户问法都会做同样的选择。测试中的最终回复也是 Stub 写好的字符串，`reply` 包含 `[P03]` 证明的是该字符串被返回，不等于验证了真实模型引用证据的能力。

### 13.3 现有测试还没有覆盖的关键场景

没有看到对以下行为的专门测试：模型越序调用、连续提前作答、六次预算耗尽、同轮多个调用、历史过滤边界、HTTP 超时/429/5xx、额外参数字段、真实数据库集成和浏览器端到端交互。

因此“16 项通过”应解释为现有单元测试通过，不能扩展成“所有异常分支与真实模型集成都已完整验证”。`PolicyIndexTest` 也只要求块数至少 5，并未精确锁定当前一定为 6。

### 13.4 前端和真实服务的验证边界

旧说明记录过 `npm run build` 成功及一次 Vite 包体积提示；本次工作只新增文档，没有重新安装前端依赖或重跑构建。当前 F 目录未安装 `node_modules`。

本次没有启动 MySQL、导入演示数据或调用付费模型服务。真实调用的已有材料见前述历史日志，测试与历史记录应分开看。

## 14. 怎么启动、怎么验证、出问题先看哪里

### 14.1 运行所需依赖

后端按 Java 17 编译目标配置，需要 Maven；前端运行指南使用 Node.js 18+ 与 npm；业务数据来自 MySQL。模型调用另需可用的 API Key 和网络。

配置声明 `spring.jpa.hibernate.ddl-auto=none`、`spring.sql.init.mode=never`，所以后端**不会自动创建表，也不会自动执行演示 SQL**。

数据库初始化脚本 `P/database/bookstore.sql` 包含 `DROP TABLE`，仅在准备重建演示数据库时使用；已有数据只缺微服务书目时，使用增量演示脚本即可。

### 14.2 主要环境变量

| 变量 | 当前默认值或作用 |
| --- | --- |
| `DB_URL` | 本机 3306 的 `bookstore`，包含 UTF-8 与 Asia/Shanghai 参数 |
| `DB_USERNAME` | `root` |
| `DB_PASSWORD` | 默认 `password`，运行时应设置为本地实际值 |
| `SERVER_PORT` | `8080` |
| `DEEPSEEK_BASE_URL` | `https://api.deepseek.com` |
| `DEEPSEEK_MODEL` | `deepseek-v4-flash` |
| `DEEPSEEK_API_KEY` | 直接提供 Key，默认空 |
| `DEEPSEEK_API_KEY_FILE` | 指定 UTF-8 Key 文件路径，默认空 |
| `DEEPSEEK_CONNECT_TIMEOUT_SECONDS` | `10` |
| `DEEPSEEK_REQUEST_TIMEOUT_SECONDS` | `45` |
| `VITE_API_BASE_URL` | 前端构建或开发时的后端地址，默认 `http://localhost:8080` |

政策资源位置使用 Spring 属性 `assistant.policy.resource`，未在 `application.properties` 单独列出，构造器有 classpath 默认值。若通过其他 Spring 配置覆盖它，状态接口仍把来源名称写成 `store-policy.txt`，目前不反映自定义文件名。

### 14.3 后端启动示例

以下命令以**本报告所在的外层 assignment3 目录**为起点；配置值用占位文字，不包含本地真实密码或 Key：

```powershell
Set-Location ./assignment3/bookstore-backend
$env:DB_PASSWORD = 'YOUR_DB_PASSWORD'
$env:DEEPSEEK_API_KEY = 'YOUR_DEEPSEEK_API_KEY'
mvn spring-boot:run
```

也可以设置 `DEEPSEEK_API_KEY` 而不用文件。缺少 Key 时后端未必在启动时报错，因为当前代码在请求模型时才检查空 Key；政策文件缺失则会影响启动。

### 14.4 前端启动示例

另开终端，同样从外层 assignment3 目录出发：

```powershell
Set-Location ./assignment3/bookstore-frontend
npm ci
npm run dev
```

打开 Vite 实际输出的地址进入 `/assistant`，默认端口 5173。端口被占用时应看终端输出，不能假定仍在原端口。

### 14.5 不消耗模型调用的检查

后端已启动后，可以先检查索引和工具：

```powershell
$index = Invoke-RestMethod 'http://127.0.0.1:8080/api/v1/assistant/policy/index'
$index.data | Select-Object source, embedding, dimensions, chunkCount

$schema = Invoke-RestMethod 'http://127.0.0.1:8080/api/v1/assistant/tools'
$schema.data.function.name
```

当前政策文件预期显示 2048 维、6 个片段；工具预期是 `search_book_catalog` 和 `query_store_policy`。这些接口能检查本地配置和索引，但不验证 Key 是否可用。

### 14.6 发出完整聊天请求

下面是手动联调命令，会真正调用配置的模型服务：

```powershell
$body = @{
  message = '我想买一本关于微服务的书，另外如果我买了不喜欢，拆了塑封还能退吗？'
  history = @()
} | ConvertTo-Json -Depth 5

$reply = Invoke-RestMethod `
  -Method Post `
  -Uri 'http://127.0.0.1:8080/api/v1/assistant/chat' `
  -ContentType 'application/json; charset=utf-8' `
  -Body ([System.Text.Encoding]::UTF8.GetBytes($body))

$reply.data.reply
$reply.data.toolCalls | Select-Object round, functionName, status
```

明确把 JSON 转为 UTF-8 字节，避免 Windows PowerShell 不同版本的默认编码造成中文请求问题。若需要留证，可将 `$reply | ConvertTo-Json -Depth 30` 用 UTF-8 写入新文件，并记录实际执行日期。

### 14.7 常见现象和对应位置

| 现象 | 优先检查 |
| --- | --- |
| 后端连不上数据库 | MySQL 服务、库表是否存在、DB_URL / 用户名 / 密码 |
| 启动提示政策无法加载 | classpath 资源、文件路径及正文是否为空 |
| 页面能打开但请求失败 | 浏览器网络请求地址、后端端口、VITE_API_BASE_URL、CORS |
| 没找到微服务图书 | 是否导入增量 SQL，当前 books 是否有该记录 |
| 能看索引但不能聊天 | Key 来源、外部服务响应、模型配置与网络 |
| HTTP 504 | 同时看后端错误消息，可能是超时，也可能是 429 或服务端错误 |
| 政策答非所问 | 工具实际 query、匹配片段和分数，而非只看最终文本 |
| 一直循环后失败 | 当前 pending 是否完成、工具是否返回错误、模型是否持续提前回答 |
| 刷新后聊天没了 | 当前设计仅保留页面内存，没有会话持久化 |

## 15. 目前实现的取舍与继续改进的顺序

### 15.1 当前方案为什么适合这个作业

政策只有六块，书目也很少，用 Java 内存遍历即可把流程讲清楚。本地 TF-IDF 不需要额外 Embedding 服务，单元测试能离线复现；手写循环能明确看到每次消息回传与状态更新，而不会把核心行为藏进框架配置。

后端对识别到的复合问题施加顺序限制，也比单靠一句提示词更容易测试。原文片段与完整工具结果能直接展示，方便查出“是检索错了，还是模型总结错了”。

### 15.2 影响理解和使用的限制

| 限制 | 实际影响 |
| --- | --- |
| 意图只看当前问题的关键词 | 简短追问、不同措辞可能失去必需步骤控制 |
| 书目检索是词面规则 | 同义主题、作者查询、预算约束等支持有限 |
| 政策向量没有语义模型 | 同义改写弱，通用汉字和哈希冲突可能带来噪声 |
| 没有同轮调用数硬限制 | 模型一次返回多个允许调用时都会执行 |
| 六次预算同时覆盖取证和最终生成 | 第六次才完成工具时，也可能没有预算生成最终答复 |
| 最终回答不做事实校验 | 工具执行成功仍不能完全排除错误复述或错误引用 |
| 会话历史只带文本 | 上一轮的结构化证据不会自动带入下一轮；后端也不保存会话 |
| 异常时不返回部分轨迹 | 前端无法直接看到失败前完成了哪些步骤 |
| 文档政策未全部接业务 | 助手解释积分或售后，不等于用户能在系统里实际使用这些功能 |
| 没有服务端认证、限流和调用额度控制 | 当前部署边界仍是本地演示工程 |

### 15.3 如果接着做，先改什么

如果目标仍是把课程演示做扎实，可以优先做三件事：给越序、提前回答、超限、多调用补上行为测试；明确每轮是否只允许一个工具以及最终生成的预算；重新生成一份日期清楚、含完整响应的真实运行记录。

如果目标是让导购更好用，下一步才是增强意图理解、支持多轮指代、优化书目搜索和政策检索，并在前端提供失败重试或流式进度。

如果要把它发展成真实商店功能，则需要先补服务端认证、密码处理、付费模型调用控制，并决定会员、积分和售后政策如何与实际订单业务一致。单独换成更大的模型不能解决这些边界问题。

## 16. 作业要求、源码入口与建议阅读顺序

### 16.1 五个评分点如何落到实现

| 原题评分项 | 当前对应实现 | 需要准确表述的边界 |
| --- | --- | --- |
| 文档加载、切分、Embedding | `store-policy.txt`、`PolicyIndex` 构造器、`split`、`embed` | 本地词法向量，无神经网络 Embedding 调用 |
| 可用 RAG 检索工具 | `PolicyIndex.search`、`GuideToolService.searchPolicy` | 余弦相似度加拆封章节规则 |
| ReAct 循环或状态图 | `AssistantService.chat`、`handleToolCall` | 手写有界循环，六次模型调用预算 |
| 根据意图先后调用工具 | 关键词 Needed 标志、pending、单工具 Schema、越序拒绝 | 对规则识别出的需求强制；规则并不覆盖所有表达 |
| Thought → Action → Observation 日志 | `ToolExecutionTrace`、INFO 日志、前端 ToolTrace、旧运行记录 | Thought 是系统公开说明；旧记录不是本次重跑证据 |

### 16.2 主要文件索引

| 文件 | 看它主要解决什么问题 |
| --- | --- |
| [作业3_AEA.pdf](../../assignments/assignment03.pdf) | 原题的任务与评分要求 |
| [AssistantPage.jsx](bookstore-frontend/src/pages/AssistantPage.jsx) | 用户输入、历史整理、答复与轨迹展示 |
| [assistantService.js](bookstore-frontend/src/services/assistantService.js) | 聊天请求路径和 body |
| [api.js](bookstore-frontend/src/services/api.js) | 后端地址与通用 fetch 错误处理 |
| [AssistantController.java](bookstore-backend/src/main/java/org/sjtu/se/bookstore/controller/AssistantController.java) | 三个 HTTP 接口及错误状态 |
| [AssistantService.java](bookstore-backend/src/main/java/org/sjtu/se/bookstore/assistant/AssistantService.java) | 整个 Agent 的状态、循环、消息回传与轨迹 |
| [ToolSchemas.java](bookstore-backend/src/main/java/org/sjtu/se/bookstore/assistant/ToolSchemas.java) | 模型看到的两个工具及参数契约 |
| [GuideToolService.java](bookstore-backend/src/main/java/org/sjtu/se/bookstore/assistant/GuideToolService.java) | 本地校验、查书打分、政策结果组织 |
| [PolicyIndex.java](bookstore-backend/src/main/java/org/sjtu/se/bookstore/assistant/PolicyIndex.java) | 分块、token、IDF、向量、排序分 |
| [store-policy.txt](bookstore-backend/src/main/resources/policy/store-policy.txt) | 助手回答政策的原始依据 |
| [AiModelClient.java](bookstore-backend/src/main/java/org/sjtu/se/bookstore/assistant/AiModelClient.java) | 模型实现与测试替身共用的接口 |
| [DeepSeekClient.java](bookstore-backend/src/main/java/org/sjtu/se/bookstore/assistant/DeepSeekClient.java) | 模型 HTTP 协议、Key、超时、错误转换 |
| [application.properties](bookstore-backend/src/main/resources/application.properties) | 数据库与模型默认配置 |
| [BookRepository.java](bookstore-backend/src/main/java/org/sjtu/se/bookstore/repository/BookRepository.java) | 查书来源与库存更新语句 |
| [assignment3-demo-book.sql](database/assignment3-demo-book.sql) | 微服务演示书目的增量数据 |
| [AssistantServiceTest.java](bookstore-backend/src/test/java/org/sjtu/se/bookstore/assistant/AssistantServiceTest.java) | 用假模型观察三次请求的上下文变化 |
| [PolicyIndexTest.java](bookstore-backend/src/test/java/org/sjtu/se/bookstore/assistant/PolicyIndexTest.java) | 直接理解本地政策检索的可复现行为 |
| `assignment3-run-log.md`（原本机材料，公开版未包含） | 已有历史调用字段与复测说明 |
| [assignment3-run-guide.md](docs/assignment3-run-guide.md) | 原有启动和导入步骤 |

### 16.3 按什么顺序读代码最容易理解

第一次读建议从 `AssistantServiceTest` 开始：它把“第一轮查书、第二轮查政策、第三轮回答”写成可直接观察的例子。再回到 `AssistantService.chat()` 看状态控制，接着读 `handleToolCall()` 看 Observation 如何加入上下文。

第二遍读 `GuideToolService`，将两个工具的输入输出对上；然后沿 `PolicyIndex` 的构造器 → `split()` → `tokens()` → `embed()` → `search()` 理解 RAG。最后读 `DeepSeekClient` 对上真实 HTTP 协议，再回看前端 `handleSend()` 和 `ToolTrace`，就能把整个链路连接起来。

调试时也沿这条链分段判断：先确认模型请求了什么，再确认本地工具返回了什么，最后看模型怎样使用 Observation。这样能明确问题发生在意图、检索、协议还是答复组织环节。
